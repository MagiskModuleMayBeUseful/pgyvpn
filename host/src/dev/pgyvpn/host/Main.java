package dev.pgyvpn.host;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;

public final class Main {
    private static final int PORT_BASE = 50001;
    private static final long LOGOUT_GRACE_MS = 120_000;

    private static Config config;
    private static Log log;
    private static OfficialSdk sdk;
    private static HostListener listener;
    private static RouteManager routes;
    private static ProtectResolver protectResolver;
    private static ExecutorService worker;
    private static volatile Object client;
    private static volatile OfficialSdk.SessionInfo sessionInfo;
    private static volatile int tunFd = -1;

    private static final AtomicBoolean shuttingDown = new AtomicBoolean();
    private static final AtomicBoolean refreshQueued = new AtomicBoolean();
    private static final AtomicBoolean tokenRefreshQueued = new AtomicBoolean();
    private static final AtomicBoolean membersRefreshQueued = new AtomicBoolean();
    private static final AtomicLong lastRelogin = new AtomicLong();
    private static final AtomicLong lastTokenRefresh = new AtomicLong();
    private static boolean tokenFromAccount;
    private static volatile PrefsTokens tokenCache;
    private static File dataDir;
    private static File statusFile;
    private static File membersFile;
    private static File modulePropFile;
    private static boolean moduleDescFailed;
    private static String sdkLibPath;
    private static long connectedAt;
    private static volatile String underlay;

    public static void main(String[] args) {
        int code;
        try {
            code = run(args);
        } catch (Throwable t) {
            if (log != null) {
                log.error("fatal: " + Log.stack(t));
            } else {
                t.printStackTrace();
            }
            code = 1;
        }
        System.exit(code);
    }

    private static int run(String[] args) throws Exception {
        if (args.length < 3) {
            System.err.println("usage: Main <data-dir> <sdk-so> <host-lib> [module-dir]");
            return 1;
        }
        dataDir = new File(args[0]);
        sdkLibPath = args[1];
        String hostLib = args[2];
        if (args.length >= 4) {
            modulePropFile = new File(args[3], "module.prop");
        }
        if (!new File(sdkLibPath).isFile()) {
            System.err.println("sdk library not found: " + sdkLibPath);
            return 1;
        }
        if (!dataDir.isDirectory() && !dataDir.mkdirs()) {
            System.err.println("cannot create data dir " + dataDir);
            return 1;
        }
        log = Log.open(new File(dataDir, "pgy-host.log"));
        statusFile = new File(new File(dataDir, "run"), "status.json");
        membersFile = new File(new File(dataDir, "run"), "members.json");
        config = Config.load(new File(dataDir, "config.env"), log);
        writeStatus("starting", null);
        membersFile.delete();
        log.info("pgy-host starting: data=" + dataDir + ", sdkLib=" + sdkLibPath
                + ", ifname=" + config.ifname + ", routeMode=" + config.routeMode);
        try {
            FileOutputStream oom = new FileOutputStream("/proc/self/oom_score_adj");
            try {
                oom.write("-1000\n".getBytes(StandardCharsets.UTF_8));
            } finally {
                oom.close();
            }
        } catch (Throwable t) {
            log.warn("cannot lower oom score: " + t);
        }
        Runtime.getRuntime().addShutdownHook(new Thread(new Runnable() {
            @Override
            public void run() {
                shutdown();
            }
        }, "pgy-shutdown"));

        try {
            System.load(hostLib);
        } catch (Throwable t) {
            log.error("load host jni failed (" + hostLib + "): " + t);
            return 1;
        }

        routes = new RouteManager(config, log);
        routes.cleanupStale();
        protectResolver = new ProtectResolver(config, log);
        String startUnderlay = protectResolver.probeDefaultIface();
        underlay = startUnderlay;
        log.info("underlay at login: " + (startUnderlay == null ? "unknown" : startUnderlay));

        try {
            sdk = OfficialSdk.load(sdkLibPath, log);
        } catch (Throwable t) {
            log.error("load official sdk failed: " + Log.stack(t));
            return 1;
        }

        File nativeLogDir = new File(dataDir, "native-logs");
        if (!nativeLogDir.isDirectory() && !nativeLogDir.mkdirs()) {
            log.warn("cannot create native log dir " + nativeLogDir);
        }
        sdk.callStatic("SetupLog", "pgylog", nativeLogDir.getAbsolutePath(),
                Long.valueOf(config.nativeLogLevel), Integer.valueOf(10 * 1024 * 1024),
                Integer.valueOf(10));
        sdk.callStatic("SetSdkLicense", config.sdkAppId, config.sdkAppKey);

        if ("token".equals(config.loginMode)) {
            tokenCache = PrefsTokens.read(config, log);
            if (tokenCache == null) {
                log.error("token login requested but official app tokens are unavailable");
                return 4;
            }
            tokenCache = refreshIfNeeded(tokenCache);
        } else {
            tokenCache = AccountLogin.login(config, log);
            tokenFromAccount = tokenCache != null;
            if (tokenCache == null && config.loginFallbackToken) {
                tokenCache = PrefsTokens.read(config, log);
                if (tokenCache != null) {
                    log.info("account login failed, falling back to configured tokens");
                    tokenCache = refreshIfNeeded(tokenCache);
                }
            }
            if (tokenCache == null) {
                return 4;
            }
        }
        if (!tokenCache.deviceToken.isEmpty()) {
            if (Native.setMachineCode(sdkLibPath, tokenCache.deviceToken)) {
                log.info("sdk machine code set to " + tokenCache.deviceToken);
            } else {
                log.warn("sdk machine code set failed: " + Native.lastError());
            }
        }

        worker = Executors.newSingleThreadExecutor(new ThreadFactory() {
            @Override
            public Thread newThread(Runnable runnable) {
                Thread thread = new Thread(runnable, "pgy-route");
                thread.setDaemon(true);
                return thread;
            }
        });
        listener = new HostListener(sdk, log, new Runnable() {
            @Override
            public void run() {
                requestRouteRefresh();
            }
        }, new Runnable() {
            @Override
            public void run() {
                requestRelogin();
            }
        }, new Runnable() {
            @Override
            public void run() {
                requestMembersRefresh();
            }
        });

        client = createConfiguredClient();
        if (client == null) {
            log.error("create sdwan client failed");
            return 1;
        }

        if (!login()) {
            return 4;
        }
        if (tokenFromAccount) {
            config.persistTokens(tokenCache, log);
        }
        sessionInfo = sdk.sessionInfo(listener.session());
        log.info("session: " + sessionInfo.describe());
        String invalid = validateSession(sessionInfo);
        if (invalid != null) {
            log.error("login rejected: " + invalid);
            return 4;
        }
        if (sessionInfo.exportOpened && "off".equals(config.networkExport)) {
            log.warn("account has unified network export enabled, but network_export=off;"
                    + " set network_export=on to take over the default route (conflicts with a main VPN)");
        }

        if (!listener.awaitMembers(config.memberTimeoutSec)) {
            log.warn("no member update within " + config.memberTimeoutSec + "s, continuing");
        }

        int fd = Native.createTun(config.ifname, sessionInfo.virtualIp, sessionInfo.prefix, config.mtu);
        if (fd <= 0) {
            log.error("create tun failed: " + Native.lastError());
            return 5;
        }
        tunFd = fd;
        log.info("tun " + config.ifname + " created, fd=" + fd + ", addr="
                + sessionInfo.virtualIp + "/" + sessionInfo.prefix + ", mtu=" + config.mtu);
        sdk.call(client, "UseExternalTuntapFd", Integer.valueOf(fd));

        connectedAt = System.currentTimeMillis();
        refreshRoutesNow();
        writeStatus("connected", null);
        if (config.netFollowSwitch) {
            log.info("underlay follow enabled, checking every " + config.netCheckSec + "s");
            startUnderlayWatch(startUnderlay);
        }

        while (!shuttingDown.get()) {
            Thread.sleep(15000);
            if (shuttingDown.get()) {
                break;
            }
            maybeRefreshToken();
            boolean valid;
            try {
                valid = Boolean.TRUE.equals(sdk.call(client, "IsValid"));
            } catch (Throwable t) {
                log.warn("IsValid failed: " + t);
                valid = false;
            }
            if (!valid) {
                log.error("sdwan client became invalid, exiting for supervisor restart");
                return 2;
            }
            if (listener.loggedOutLongerThan(LOGOUT_GRACE_MS)) {
                log.error("logged out for more than " + LOGOUT_GRACE_MS + "ms, exiting for restart");
                return 2;
            }
            if (listener.restartRequested()) {
                log.error("repeated login errors, exiting for supervisor restart");
                return 2;
            }
        }
        return 0;
    }

    private static Object createClient(Object listenerProxy) throws Exception {
        int port = PORT_BASE;
        for (int attempt = 0; attempt < 6; attempt++) {
            try {
                Object candidate = sdk.newClient(port, listenerProxy);
                int handle = sdk.handleOf(candidate);
                if (handle != 0) {
                    log.info("sdwan client created on ports " + port + "/" + (port + 1));
                    return candidate;
                }
                log.warn("sdwan client handle is 0 on port " + port);
            } catch (Throwable t) {
                log.warn("sdwan client create failed on port " + port + ": " + t);
            }
            port += 2;
            Thread.sleep(500);
        }
        return null;
    }

    private static Object createConfiguredClient() throws Exception {
        Object candidate = createClient(listener.proxy());
        if (candidate == null) {
            return null;
        }
        final java.lang.reflect.InvocationHandler handler = new java.lang.reflect.InvocationHandler() {
            @Override
            public Object invoke(Object proxy, java.lang.reflect.Method method, Object[] callArgs) {
                if ("protect".equals(method.getName()) && callArgs != null && callArgs.length == 1) {
                    int fd = callArgs[0] instanceof Integer ? (Integer) callArgs[0] : -1;
                    return Boolean.valueOf(protectResolver.protect(fd));
                }
                return null;
            }
        };
        sdk.call(candidate, "setSocketProtectHandler", sdk.newProtectHandler(handler));
        sdk.call(candidate, "attachInternalListener", sdk.newInternalListener(
                new java.lang.reflect.InvocationHandler() {
                    @Override
                    public Object invoke(Object proxy, java.lang.reflect.Method method,
                            Object[] callArgs) {
                        String name = method.getName();
                        if ("onTokenStaleDated".equals(name)) {
                            log.warn("sdk reports stale token; refreshing in background");
                            requestTokenRefresh(true);
                        } else {
                            log.info("sdk internal callback " + name
                                    + (callArgs == null ? "" : " " + callArgs.length + " args"));
                        }
                        return null;
                    }
                }));
        try {
            sdk.call(candidate, "SetAutoReconnect", Boolean.TRUE);
        } catch (Throwable t) {
            log.warn("SetAutoReconnect failed: " + t);
        }
        return candidate;
    }

    private static void destroyClient() {
        Object old = client;
        client = null;
        if (old == null || sdk == null) {
            return;
        }
        try {
            sdk.call(old, "Logout");
        } catch (Throwable ignored) {
            // best effort
        }
        try {
            sdk.call(old, "Destroy");
        } catch (Throwable t) {
            log.warn("destroy old client failed: " + t);
        }
    }

    private static boolean login() throws Exception {
        listener.beginAttempt();
        if (!tokenLogin()) {
            return false;
        }
        if (listener.awaitLogin(config.loginTimeoutSec)) {
            if (listener.loginOk()) {
                return true;
            }
            log.error("login failed: " + listener.loginError());
        } else {
            log.error("login timed out after " + config.loginTimeoutSec + "s");
        }
        if (!"account".equals(config.loginMode) || !config.loginFallbackToken || !tokenFromAccount) {
            return false;
        }
        PrefsTokens fallback = PrefsTokens.read(config, log);
        if (fallback == null || fallback.accessToken.equals(tokenCache.accessToken)) {
            return false;
        }
        log.info("account tokens rejected by sdk, falling back to configured tokens");
        tokenCache = fallback;
        tokenFromAccount = false;
        destroyClient();
        listener.beginAttempt();
        client = createConfiguredClient();
        if (client == null) {
            log.error("recreate sdwan client for token fallback failed");
            return false;
        }
        if (!tokenLogin()) {
            return false;
        }
        if (!listener.awaitLogin(config.loginTimeoutSec)) {
            log.error("fallback token login timed out");
            return false;
        }
        if (listener.loginOk()) {
            return true;
        }
        log.error("fallback token login failed: " + listener.loginError());
        return false;
    }

    private static PrefsTokens refreshIfNeeded(PrefsTokens tokens) {
        if (!TokenRefresh.needsRefresh(tokens)) {
            return tokens;
        }
        log.info("access token expired or near expiry; refreshing");
        PrefsTokens refreshed = TokenRefresh.refresh(tokens, log);
        if (refreshed == null) {
            log.warn("token refresh failed; using the stored token");
            return tokens;
        }
        config.persistTokens(refreshed, log);
        return refreshed;
    }

    private static void maybeRefreshToken() {
        if (tokenRefreshQueued.get()) {
            return;
        }
        if (TokenRefresh.needsRefresh(tokenCache)) {
            requestTokenRefresh(false);
        }
    }

    private static void requestTokenRefresh(final boolean force) {
        if (shuttingDown.get() || client == null || connectedAt == 0) {
            return;
        }
        PrefsTokens current = tokenCache;
        if (!force && !TokenRefresh.needsRefresh(current)) {
            return;
        }
        long now = System.currentTimeMillis();
        long previous = lastTokenRefresh.get();
        if (now - previous < 60_000 || !lastTokenRefresh.compareAndSet(previous, now)) {
            return;
        }
        if (!tokenRefreshQueued.compareAndSet(false, true)) {
            return;
        }
        Thread thread = new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    PrefsTokens active = tokenCache;
                    if (active == null) {
                        active = PrefsTokens.read(config, log);
                    }
                    if (active == null) {
                        return;
                    }
                    PrefsTokens refreshed = TokenRefresh.refresh(active, log);
                    if (refreshed == null) {
                        log.warn("token refresh failed; keeping the current token");
                        return;
                    }
                    tokenCache = refreshed;
                    config.persistTokens(refreshed, log);
                    Object activeClient = client;
                    if (activeClient != null && !shuttingDown.get()) {
                        sdk.changeTokenInfo(activeClient, refreshed);
                        log.info("sdk token info updated after refresh");
                    }
                } catch (Throwable t) {
                    log.error("token refresh task failed: " + t);
                } finally {
                    tokenRefreshQueued.set(false);
                }
            }
        }, "pgy-token-refresh");
        thread.setDaemon(true);
        thread.start();
    }

    private static boolean tokenLogin() {
        try {
            PrefsTokens tokens = tokenCache != null ? tokenCache : PrefsTokens.read(config, log);
            if (tokens == null) {
                return false;
            }
            sdk.loginByToken(client, tokens.accessToken, tokens.refreshToken,
                    tokens.issueTime, tokens.expireTime);
            return true;
        } catch (Throwable t) {
            log.error("token login call failed: " + t);
            return false;
        }
    }

    private static String validateSession(OfficialSdk.SessionInfo info) {
        if (!"PGY_SDWAN_SERVICE_STATE_OK".equals(info.srvState)) {
            return "service state is " + info.srvState;
        }
        if (info.memberId == 0 && info.groupId == 0) {
            return "member has not joined a network";
        }
        if (!info.enabledGroup && info.groupId != 0) {
            return "member vpn is disabled";
        }
        if (expired(info.expireDate)) {
            return "service expired on " + info.expireDate;
        }
        if (!Ip.isIPv4(info.virtualIp) || "0.0.0.0".equals(info.virtualIp) || info.prefix <= 0) {
            return "invalid virtual ip " + info.virtualIp + "/" + info.prefix;
        }
        return null;
    }

    private static boolean expired(String date) {
        if (date == null || date.isEmpty() || "0".equals(date)) {
            return false;
        }
        try {
            SimpleDateFormat format = new SimpleDateFormat("yyyy-MM-dd", Locale.US);
            format.setLenient(false);
            Date expire = format.parse(date);
            Date today = format.parse(format.format(new Date()));
            return expire.before(today);
        } catch (Exception e) {
            return false;
        }
    }

    private static void requestRouteRefresh() {
        if (client == null || tunFd <= 0) {
            return;
        }
        if (!refreshQueued.compareAndSet(false, true)) {
            return;
        }
        worker.submit(new Runnable() {
            @Override
            public void run() {
                try {
                    Thread.sleep(500);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
                refreshQueued.set(false);
                refreshRoutesNow();
            }
        });
    }

    private static void requestMembersRefresh() {
        if (shuttingDown.get() || client == null || tunFd <= 0) {
            return;
        }
        if (!membersRefreshQueued.compareAndSet(false, true)) {
            return;
        }
        worker.submit(new Runnable() {
            @Override
            public void run() {
                try {
                    Thread.sleep(500);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
                membersRefreshQueued.set(false);
                writeMembers();
            }
        });
    }

    private static void refreshRoutesNow() {
        if (shuttingDown.get() || tunFd <= 0 || client == null) {
            return;
        }
        try {
            OfficialSdk.SessionInfo info = sessionInfo;
            boolean defaultRoute = "on".equals(config.networkExport)
                    || ("auto".equals(config.networkExport) && info != null && info.exportOpened);
            Set<String> cidrs = sdk.buildRoutes(client, defaultRoute, log);
            if (info != null && info.virtualIp != null && Ip.isIPv4(info.virtualIp)
                    && !"0.0.0.0".equals(info.virtualIp)) {
                cidrs.add(Ip.cidr(info.virtualIp, 32));
            }
            routes.apply(cidrs);
            writeStatus("connected", null);
            writeMembers();
        } catch (Throwable t) {
            log.error("refresh routes failed: " + Log.stack(t));
        }
    }

    private static void requestRelogin() {
        long now = System.currentTimeMillis();
        long previous = lastRelogin.get();
        if (now - previous < 60_000 || !lastRelogin.compareAndSet(previous, now)) {
            return;
        }
        log.warn("force relogin requested by sdk");
        worker.submit(new Runnable() {
            @Override
            public void run() {
                try {
                    sdk.call(client, "Relogin", Boolean.TRUE, Boolean.TRUE);
                } catch (Throwable t) {
                    log.error("Relogin failed: " + t);
                }
            }
        });
    }

    private static boolean isPhysicalDev(String dev) {
        return dev.startsWith("wlan") || dev.startsWith("rmnet") || dev.startsWith("eth")
                || dev.startsWith("ccmni") || dev.startsWith("radio") || dev.startsWith("usb")
                || dev.startsWith("pdp") || dev.startsWith("wwan") || dev.startsWith("v4-");
    }

    private static void startUnderlayWatch(final String pinnedDev) {
        Thread thread = new Thread(new Runnable() {
            @Override
            public void run() {
                String baseline = pinnedDev;
                String candidate = null;
                int count = 0;
                long intervalMs = Math.max(3, config.netCheckSec) * 1000L;
                while (!shuttingDown.get()) {
                    try {
                        Thread.sleep(intervalMs);
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                        return;
                    }
                    if (shuttingDown.get()) {
                        return;
                    }
                    String dev = protectResolver.probeDefaultIface();
                    if (dev == null) {
                        continue;
                    }
                    underlay = dev;
                    if (baseline == null) {
                        baseline = dev;
                        continue;
                    }
                    if (dev.equals(baseline) || !isPhysicalDev(dev)) {
                        candidate = null;
                        count = 0;
                        continue;
                    }
                    if (dev.equals(candidate)) {
                        count++;
                    } else {
                        candidate = dev;
                        count = 1;
                    }
                    if (count >= 2) {
                        log.warn("underlay switched " + baseline + " -> " + dev
                                + ", exiting for supervisor restart");
                        System.exit(3);
                    }
                }
            }
        }, "pgy-underlay");
        thread.setDaemon(true);
        thread.start();
    }

    private static synchronized void writeStatus(String state, String error) {
        if (statusFile == null) {
            return;
        }
        try {
            File runDir = statusFile.getParentFile();
            if (runDir != null && !runDir.isDirectory() && !runDir.mkdirs()) {
                return;
            }
            OfficialSdk.SessionInfo info = sessionInfo;
            StringBuilder json = new StringBuilder();
            json.append('{');
            json.append("\"state\":\"").append(state).append("\"");
            if (error != null) {
                json.append(",\"error\":\"").append(error.replace("\"", "'")).append("\"");
            }
            if (info != null) {
                json.append(",\"virtual_ip\":\"").append(info.virtualIp).append("\"");
                json.append(",\"prefix\":").append(info.prefix);
                json.append(",\"member_id\":").append(info.memberId);
                json.append(",\"group_id\":").append(info.groupId);
                json.append(",\"group\":\"").append(escape(info.groupName)).append("\"");
                json.append(",\"nick\":\"").append(escape(info.nick)).append("\"");
                json.append(",\"export_opened\":").append(info.exportOpened);
            }
            if (connectedAt > 0) {
                json.append(",\"uptime_sec\":")
                        .append((System.currentTimeMillis() - connectedAt) / 1000);
            }
            if (underlay != null) {
                json.append(",\"underlay\":\"").append(escape(underlay)).append("\"");
            }
            json.append(",\"updated\":").append(System.currentTimeMillis());
            json.append('}');
            File tmp = new File(statusFile.getPath() + ".tmp");
            FileOutputStream output = new FileOutputStream(tmp);
            try {
                output.write(json.toString().getBytes(StandardCharsets.UTF_8));
            } finally {
                output.close();
            }
            if (!tmp.renameTo(statusFile)) {
                statusFile.delete();
                tmp.renameTo(statusFile);
            }
            updateModuleDesc(state, info);
        } catch (Throwable t) {
            log.warn("write status failed: " + t);
        }
    }

    private static synchronized void writeMembers() {
        if (membersFile == null || sdk == null || client == null || sessionInfo == null) {
            return;
        }
        try {
            List<OfficialSdk.MemberInfo> members = sdk.buildMembers(client, sessionInfo, log);
            StringBuilder json = new StringBuilder();
            json.append('{');
            json.append("\"updated\":").append(System.currentTimeMillis());
            json.append(",\"self_id\":").append(sessionInfo.memberId);
            json.append(",\"group_id\":").append(sessionInfo.groupId);
            json.append(",\"group\":\"").append(escape(sessionInfo.groupName)).append("\"");
            json.append(",\"members\":[");
            for (int i = 0; i < members.size(); i++) {
                OfficialSdk.MemberInfo member = members.get(i);
                if (i > 0) {
                    json.append(',');
                }
                json.append('{');
                json.append("\"id\":").append(member.id);
                json.append(",\"group_id\":").append(member.groupId);
                json.append(",\"group\":\"").append(escape(member.groupName)).append("\"");
                json.append(",\"name\":\"").append(escape(member.name)).append("\"");
                json.append(",\"nick\":\"").append(escape(member.nick)).append("\"");
                json.append(",\"virtual_ip\":\"").append(escape(member.virtualIp)).append("\"");
                json.append(",\"online\":").append(member.online);
                json.append(",\"mac\":\"").append(escape(member.mac)).append("\"");
                json.append(",\"type\":\"").append(escape(member.type)).append("\"");
                json.append(",\"role\":\"").append(escape(member.role)).append("\"");
                json.append(",\"platform\":\"").append(escape(member.platform)).append("\"");
                json.append(",\"tunnel_type\":\"").append(escape(member.tunnelType)).append("\"");
                json.append(",\"tunnel_preset\":\"").append(escape(member.tunnelPreset)).append("\"");
                json.append(",\"sub_group_id\":").append(member.subGroupId);
                json.append(",\"lan_ip\":\"").append(escape(member.lanIp)).append("\"");
                json.append(",\"lan_prefix\":").append(member.lanPrefix);
                json.append(",\"self\":").append(member.self);
                json.append('}');
            }
            json.append("]}");
            File runDir = membersFile.getParentFile();
            if (runDir != null && !runDir.isDirectory() && !runDir.mkdirs()) {
                return;
            }
            File tmp = new File(membersFile.getPath() + ".tmp");
            FileOutputStream output = new FileOutputStream(tmp);
            try {
                output.write(json.toString().getBytes(StandardCharsets.UTF_8));
            } finally {
                output.close();
            }
            tmp.setReadable(false, false);
            tmp.setWritable(false, false);
            tmp.setExecutable(false, false);
            tmp.setReadable(true, true);
            tmp.setWritable(true, true);
            if (!tmp.renameTo(membersFile)) {
                membersFile.delete();
                tmp.renameTo(membersFile);
            }
        } catch (Throwable t) {
            log.warn("write members failed: " + t);
        }
    }

    private static void updateModuleDesc(String state, OfficialSdk.SessionInfo info) {
        String desc;
        if ("connected".equals(state)) {
            StringBuilder text = new StringBuilder("已连接");
            if (info != null && info.virtualIp != null && !info.virtualIp.isEmpty()) {
                text.append(" · ").append(info.virtualIp);
            }
            String net = underlayLabel(underlay);
            if (!net.isEmpty()) {
                text.append(" · ").append(net);
            }
            desc = text.toString();
        } else if ("stopped".equals(state)) {
            desc = "已停止";
        } else {
            return;
        }
        setModuleDescription(desc);
    }

    private static String underlayLabel(String dev) {
        if (dev == null || dev.isEmpty()) {
            return "";
        }
        if (dev.startsWith("wlan")) {
            return "Wi-Fi";
        }
        if (dev.startsWith("rmnet") || dev.startsWith("ccmni")
                || dev.startsWith("pdp") || dev.startsWith("v4-")) {
            return "蜂窝";
        }
        if (dev.startsWith("eth")) {
            return "以太网";
        }
        return dev;
    }

    private static void setModuleDescription(String desc) {
        if (modulePropFile == null || moduleDescFailed) {
            return;
        }
        try {
            FileInputStream input = new FileInputStream(modulePropFile);
            String text;
            try {
                ByteArrayOutputStream buffer = new ByteArrayOutputStream();
                byte[] chunk = new byte[4096];
                int n;
                while ((n = input.read(chunk)) > 0) {
                    buffer.write(chunk, 0, n);
                }
                text = new String(buffer.toByteArray(), StandardCharsets.UTF_8);
            } finally {
                input.close();
            }
            StringBuilder out = new StringBuilder(text.length() + 32);
            String current = null;
            boolean replaced = false;
            for (String line : text.split("\n", -1)) {
                if (line.startsWith("description=")) {
                    if (replaced) {
                        continue;
                    }
                    if (current == null) {
                        current = line.substring("description=".length());
                    }
                    line = "description=" + desc;
                    replaced = true;
                }
                if (out.length() > 0) {
                    out.append('\n');
                }
                out.append(line);
            }
            if (!replaced) {
                out.append('\n').append("description=").append(desc);
            }
            if (desc.equals(current)) {
                return;
            }
            File tmp = new File(modulePropFile.getPath() + ".tmp");
            FileOutputStream output = new FileOutputStream(tmp);
            try {
                output.write(out.toString().getBytes(StandardCharsets.UTF_8));
            } finally {
                output.close();
            }
            if (!tmp.renameTo(modulePropFile)) {
                modulePropFile.delete();
                tmp.renameTo(modulePropFile);
            }
            log.info("module description: " + desc);
        } catch (Throwable t) {
            moduleDescFailed = true;
            log.warn("update module description failed: " + t);
        }
    }

    private static String escape(String value) {
        if (value == null) {
            return "";
        }
        StringBuilder out = new StringBuilder(value.length() + 8);
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            switch (c) {
                case '\\':
                    out.append("\\\\");
                    break;
                case '"':
                    out.append("\\\"");
                    break;
                case '\n':
                    out.append("\\n");
                    break;
                case '\r':
                    out.append("\\r");
                    break;
                case '\t':
                    out.append("\\t");
                    break;
                case '\b':
                    out.append("\\b");
                    break;
                case '\f':
                    out.append("\\f");
                    break;
                default:
                    if (c < 0x20) {
                        out.append(String.format("\\u%04x", (int) c));
                    } else {
                        out.append(c);
                    }
            }
        }
        return out.toString();
    }

    private static void shutdown() {
        if (!shuttingDown.compareAndSet(false, true)) {
            return;
        }
        if (log != null) {
            log.info("shutting down");
        }
        try {
            if (routes != null) {
                routes.cleanup();
            }
        } catch (Throwable t) {
            if (log != null) {
                log.warn("route cleanup failed: " + t);
            }
        }
        if (tunFd > 0) {
            Native.closeFd(tunFd);
            tunFd = -1;
        }
        if (routes != null) {
            routes.removeLink();
        }
        closeSdk(3000);
        if (worker != null) {
            worker.shutdownNow();
        }
        writeStatus("stopped", null);
        if (log != null) {
            log.info("shutdown complete");
        }
    }

    private static void closeSdk(long timeoutMs) {
        final Object oldClient = client;
        client = null;
        if (oldClient == null || sdk == null) {
            return;
        }
        Thread thread = new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    sdk.call(oldClient, "Logout");
                } catch (Throwable ignored) {
                    // best effort
                }
                try {
                    sdk.call(oldClient, "Destroy");
                } catch (Throwable t) {
                    log.warn("destroy sdwan client failed: " + t);
                }
            }
        }, "pgy-sdk-close");
        thread.setDaemon(true);
        thread.start();
        try {
            thread.join(timeoutMs);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        if (thread.isAlive()) {
            log.warn("sdk close still running after " + timeoutMs + "ms, exiting anyway");
        }
    }
}
