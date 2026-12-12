package dev.pgyvpn.host;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

final class Config {
    private File configFile;
    String enabled = "1";
    String account = "";
    String password = "";
    String loginMode = "account";
    String loginExtra = "";
    boolean loginFlag = true;
    boolean loginFallbackToken = true;
    String accessToken = "";
    String refreshToken = "";
    String deviceToken = "";
    String sdkAppId = "";
    String sdkAppKey = "";
    String tokenPrefs = "";
    String ifname = "oray_vnc";
    int mtu = 1300;
    int tableId = 40000;
    int rulePriority = 9000;
    String routeMode = "rule";
    String networkExport = "off";
    String protectMode = "none";
    String protectIface = "";
    String protectProbe = "223.5.5.5";
    String protectMark = "";
    int nativeLogLevel = -9;
    int restartDelay = 15;
    boolean netFollowSwitch = true;
    int netCheckSec = 5;
    int loginTimeoutSec = 90;
    int memberTimeoutSec = 90;
    String ipBin = "/system/bin/ip";

    static Config load(File file, Log log) throws IOException {
        Config config = new Config();
        config.configFile = file;
        Map<String, String> values = new HashMap<String, String>();
        if (file.isFile()) {
            BufferedReader reader = new BufferedReader(new InputStreamReader(
                    new FileInputStream(file), StandardCharsets.UTF_8));
            try {
                String line;
                while ((line = reader.readLine()) != null) {
                    String trimmed = line.trim();
                    if (trimmed.isEmpty() || trimmed.startsWith("#")) {
                        continue;
                    }
                    if (trimmed.startsWith("export ")) {
                        trimmed = trimmed.substring("export ".length()).trim();
                    }
                    int eq = trimmed.indexOf('=');
                    if (eq <= 0) {
                        continue;
                    }
                    String key = trimmed.substring(0, eq).trim();
                    String value = trimmed.substring(eq + 1).trim();
                    if (value.length() >= 2
                            && ((value.startsWith("\"") && value.endsWith("\""))
                            || (value.startsWith("'") && value.endsWith("'")))) {
                        value = value.substring(1, value.length() - 1);
                    }
                    values.put(key, value);
                }
            } finally {
                reader.close();
            }
        } else {
            log.warn("config file missing: " + file);
        }

        config.enabled = str(values, "enabled", config.enabled);
        config.account = str(values, "account", config.account);
        config.password = str(values, "password", config.password);
        config.loginMode = str(values, "login_mode", config.loginMode);
        config.loginExtra = str(values, "login_extra", config.loginExtra);
        config.loginFlag = bool(values, "login_flag", config.loginFlag);
        config.loginFallbackToken = bool(values, "login_fallback_token", config.loginFallbackToken);
        config.accessToken = str(values, "access_token", config.accessToken);
        config.refreshToken = str(values, "refresh_token", config.refreshToken);
        config.deviceToken = str(values, "device_token", config.deviceToken);
        config.sdkAppId = str(values, "sdk_appid", config.sdkAppId);
        config.sdkAppKey = str(values, "sdk_appkey", config.sdkAppKey);
        config.tokenPrefs = str(values, "token_prefs", config.tokenPrefs);
        config.ifname = str(values, "ifname", config.ifname);
        config.mtu = integer(values, "mtu", config.mtu);
        config.tableId = integer(values, "table_id", config.tableId);
        config.rulePriority = integer(values, "rule_priority", config.rulePriority);
        config.routeMode = str(values, "route_mode", config.routeMode);
        config.networkExport = str(values, "network_export", config.networkExport);
        config.protectMode = str(values, "protect_mode", config.protectMode);
        config.protectIface = str(values, "protect_iface", config.protectIface);
        config.protectProbe = str(values, "protect_iface_probe", config.protectProbe);
        config.protectMark = str(values, "protect_mark", config.protectMark);
        config.nativeLogLevel = integer(values, "native_log_level", config.nativeLogLevel);
        config.restartDelay = integer(values, "restart_delay", config.restartDelay);
        config.netFollowSwitch = bool(values, "net_follow_switch", config.netFollowSwitch);
        config.netCheckSec = integer(values, "net_check_sec", config.netCheckSec);
        config.loginTimeoutSec = integer(values, "login_timeout_sec", config.loginTimeoutSec);
        config.memberTimeoutSec = integer(values, "member_timeout_sec", config.memberTimeoutSec);
        config.ipBin = str(values, "ip_bin", config.ipBin);

        if (!"account".equals(config.loginMode) && !"token".equals(config.loginMode)) {
            log.warn("unknown login_mode=" + config.loginMode + ", falling back to account");
            config.loginMode = "account";
        }
        if (!"rule".equals(config.routeMode) && !"main".equals(config.routeMode)) {
            log.warn("unknown route_mode=" + config.routeMode + ", falling back to rule");
            config.routeMode = "rule";
        }
        if (config.netCheckSec < 3) {
            config.netCheckSec = 3;
        }
        return config;
    }

    synchronized void persistTokens(PrefsTokens tokens, Log log) {
        if (configFile == null || tokens.accessToken.isEmpty()) {
            return;
        }
        accessToken = tokens.accessToken;
        refreshToken = tokens.refreshToken;
        List<String> lines = new ArrayList<String>();
        boolean haveAccess = false;
        boolean haveRefresh = false;
        try {
            if (configFile.isFile()) {
                BufferedReader reader = new BufferedReader(new InputStreamReader(
                        new FileInputStream(configFile), StandardCharsets.UTF_8));
                try {
                    String line;
                    while ((line = reader.readLine()) != null) {
                        String trimmed = line.trim();
                        String prefix = "";
                        String body = trimmed;
                        if (body.startsWith("export ")) {
                            prefix = "export ";
                            body = body.substring("export ".length()).trim();
                        }
                        int eq = body.indexOf('=');
                        String key = eq <= 0 ? "" : body.substring(0, eq).trim();
                        if ("access_token".equals(key)) {
                            lines.add(prefix + "access_token=" + tokens.accessToken);
                            haveAccess = true;
                        } else if ("refresh_token".equals(key)) {
                            lines.add(prefix + "refresh_token=" + tokens.refreshToken);
                            haveRefresh = true;
                        } else {
                            lines.add(line);
                        }
                    }
                } finally {
                    reader.close();
                }
            }
            if (!haveAccess) {
                lines.add("access_token=" + tokens.accessToken);
            }
            if (!haveRefresh) {
                lines.add("refresh_token=" + tokens.refreshToken);
            }
            File parent = configFile.getParentFile();
            File tmp = new File(parent == null ? new File(".") : parent,
                    configFile.getName() + ".tmp");
            BufferedWriter writer = new BufferedWriter(new OutputStreamWriter(
                    new FileOutputStream(tmp), StandardCharsets.UTF_8));
            try {
                for (String line : lines) {
                    writer.write(line);
                    writer.newLine();
                }
            } finally {
                writer.close();
            }
            tmp.setReadable(false, false);
            tmp.setWritable(false, false);
            tmp.setExecutable(false, false);
            tmp.setReadable(true, true);
            tmp.setWritable(true, true);
            if (!tmp.renameTo(configFile)) {
                log.warn("persist tokens: rename " + tmp + " -> " + configFile + " failed");
            } else {
                log.info("tokens persisted to config.env");
            }
        } catch (Throwable t) {
            log.warn("persist tokens failed: " + t);
        }
    }

    private static String str(Map<String, String> values, String key, String fallback) {
        String value = values.get(key);
        return value == null ? fallback : value;
    }

    private static boolean bool(Map<String, String> values, String key, boolean fallback) {
        String value = values.get(key);
        if (value == null) {
            return fallback;
        }
        return "1".equals(value) || "true".equalsIgnoreCase(value) || "yes".equalsIgnoreCase(value);
    }

    private static int integer(Map<String, String> values, String key, int fallback) {
        String value = values.get(key);
        if (value == null || value.isEmpty()) {
            return fallback;
        }
        try {
            return Integer.parseInt(value);
        } catch (NumberFormatException e) {
            return fallback;
        }
    }
}
