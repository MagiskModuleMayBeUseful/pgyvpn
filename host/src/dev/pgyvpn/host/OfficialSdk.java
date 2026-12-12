package dev.pgyvpn.host;

import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.lang.reflect.InvocationHandler;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

final class OfficialSdk {
    private static final String PKG = "com.oray.vpnnativelib.";

    final ClassLoader loader;
    final Class<?> clientClass;
    final Class<?> listenerClass;
    final Class<?> protectClass;
    final Class<?> internalClass;
    final Class<?> internalListenerClass;
    final Class<?> sessionClass;
    final Class<?> groupClass;
    final Class<?> memberClass;
    final Class<?> bypassClass;
    final Class<?> tokenInfoClass;

    private final Log log;
    private final Map<String, Method> methodCache = new HashMap<String, Method>();
    private final Constructor<?> clientConstructor;

    private OfficialSdk(ClassLoader loader, Log log) throws ReflectiveOperationException {
        this.loader = loader;
        this.log = log;
        this.clientClass = Class.forName(PKG + "PgySdwanClient", false, loader);
        this.listenerClass = Class.forName(PKG + "PgySdwanClientListener", false, loader);
        this.protectClass = Class.forName(PKG + "PgySdwanClient$PgySdwanSocketProtectHandler", false, loader);
        this.internalClass = Class.forName(PKG + "internal.PgySdwanClientInternal", false, loader);
        this.internalListenerClass = Class.forName(
                PKG + "internal.PgySdwanClientInternalListener", false, loader);
        Class.forName(PKG + "PgySdwanDefs", false, loader);
        this.sessionClass = Class.forName(PKG + "PgySdwanDefs$PgySdwanCliSession", false, loader);
        this.groupClass = Class.forName(PKG + "PgySdwanDefs$PgySdwanGroup", false, loader);
        this.memberClass = Class.forName(PKG + "PgySdwanDefs$PgySdwanMember", false, loader);
        this.bypassClass = Class.forName(PKG + "PgySdwanDefs$PgySdwanBypassRoute", false, loader);
        this.tokenInfoClass = Class.forName(PKG + "PgySdwanDefs$PgySdwanTokenInfo", false, loader);
        this.clientConstructor = clientClass.getConstructor(
                String.class, int.class, int.class, listenerClass);
    }

    static OfficialSdk load(String sdkLibPath, Log log) throws ReflectiveOperationException {
        System.setProperty("pgy.sdk.lib", sdkLibPath);
        ClassLoader loader = OfficialSdk.class.getClassLoader();
        OfficialSdk sdk = new OfficialSdk(loader, log);
        Class.forName(PKG + "PgySdwanClientNative", true, loader);
        String version = String.valueOf(sdk.callStatic("GetVersion"));
        String commit = String.valueOf(sdk.callStatic("GetGitCommit"));
        log.info("official sdk loaded: version=" + version + " commit=" + commit
                + ", lib=" + sdkLibPath);
        return sdk;
    }

    Object newListener(InvocationHandler handler) {
        return Proxy.newProxyInstance(listenerClass.getClassLoader(),
                new Class<?>[]{listenerClass}, handler);
    }

    Object newProtectHandler(InvocationHandler handler) {
        return Proxy.newProxyInstance(protectClass.getClassLoader(),
                new Class<?>[]{protectClass}, handler);
    }

    Object newInternalListener(InvocationHandler handler) {
        return Proxy.newProxyInstance(internalListenerClass.getClassLoader(),
                new Class<?>[]{internalListenerClass}, handler);
    }

    Object newClient(int port, Object listener) throws ReflectiveOperationException {
        try {
            return clientConstructor.newInstance("127.0.0.1", port, port + 1, listener);
        } catch (InstantiationException e) {
            throw new ReflectiveOperationException(e);
        } catch (IllegalAccessException e) {
            throw new ReflectiveOperationException(e);
        } catch (InvocationTargetException e) {
            throw new ReflectiveOperationException(e.getCause());
        }
    }

    int handleOf(Object client) throws ReflectiveOperationException {
        Object value = call(client, "getNativeHandle");
        return value instanceof Integer ? (Integer) value : 0;
    }

    Object call(Object target, String name, Object... args) throws ReflectiveOperationException {
        Method method = findMethod(target.getClass(), name, args.length);
        try {
            return method.invoke(target, args);
        } catch (IllegalAccessException e) {
            throw new ReflectiveOperationException(e);
        } catch (InvocationTargetException e) {
            throw new ReflectiveOperationException(e.getCause());
        }
    }

    Object callStatic(String name, Object... args) throws ReflectiveOperationException {
        return callStatic(clientClass, name, args);
    }

    Object callStatic(Class<?> owner, String name, Object... args) throws ReflectiveOperationException {
        Method method = findMethod(owner, name, args.length);
        try {
            return method.invoke(null, args);
        } catch (IllegalAccessException e) {
            throw new ReflectiveOperationException(e);
        } catch (InvocationTargetException e) {
            throw new ReflectiveOperationException(e.getCause());
        }
    }

    Object newTokenInfo(String token, String refreshToken, long createTime, long refreshTimeout)
            throws ReflectiveOperationException {
        Object info = tokenInfoClass.getDeclaredConstructor().newInstance();
        setField(info, "token", token);
        setField(info, "refreshToken", refreshToken);
        setField(info, "createTokenTime", Long.valueOf(createTime));
        setField(info, "refreshTimeoutTime", Long.valueOf(refreshTimeout));
        return info;
    }

    void loginByToken(Object client, String accessToken, String refreshToken,
            long issueTime, long expireTime) throws ReflectiveOperationException {
        Object internal = callStatic(internalClass, "asInternal", client);
        Object primary = newTokenInfo(accessToken, refreshToken, issueTime, expireTime - issueTime);
        Object secondary = newTokenInfo("", "", 0, 0);
        log.info("loginByToken: primary create=" + longField(primary, "createTokenTime")
                + ", timeout=" + longField(primary, "refreshTimeoutTime")
                + ", tokenLen=" + stringField(primary, "token").length()
                + ", refreshLen=" + stringField(primary, "refreshToken").length());
        call(internal, "loginByToken", "pgy-api.oray.com", primary, secondary,
                Boolean.TRUE, Boolean.TRUE, Boolean.TRUE);
    }

    void changeTokenInfo(Object client, PrefsTokens tokens) throws ReflectiveOperationException {
        Object internal = callStatic(internalClass, "asInternal", client);
        Object primary = newTokenInfo(tokens.accessToken, tokens.refreshToken,
                tokens.issueTime, tokens.expireTime - tokens.issueTime);
        Object secondary = newTokenInfo("", "", 0, 0);
        log.info("changeTokenInfo: create=" + longField(primary, "createTokenTime")
                + ", timeout=" + longField(primary, "refreshTimeoutTime")
                + ", tokenLen=" + stringField(primary, "token").length()
                + ", refreshLen=" + stringField(primary, "refreshToken").length());
        call(internal, "changeTokenInfo", primary, secondary);
    }

    SessionInfo sessionInfo(Object session) throws ReflectiveOperationException {
        SessionInfo info = new SessionInfo();
        info.srvState = enumName(field(session, "srvState"));
        info.memberId = longField(session, "memberId");
        info.groupId = longField(session, "groupId");
        info.enabledGroup = boolField(session, "enabledGroup");
        info.expireDate = stringField(session, "expireDate");
        info.nick = stringField(session, "nick");
        info.groupName = stringField(session, "groupName");
        info.virtualIp = Ip.fromLeLong(longField(session, "virtualIp"));
        info.prefix = Ip.prefixFromMask(Ip.fromLeLong(longField(session, "virtualMask")));
        Object networkExport = field(session, "networkExport");
        info.exportOpened = networkExport != null && boolField(networkExport, "opened");
        return info;
    }

    Set<String> buildRoutes(Object client, boolean defaultRoute, Log logger) {
        Set<String> result = new LinkedHashSet<String>();
        try {
            Object[] groups = (Object[]) call(client, "GetGroups");
            if (groups != null) {
                for (Object group : groups) {
                    long groupId = longField(group, "groupId");
                    Object[] members = (Object[]) call(client, "GetGroupMembers", Long.valueOf(groupId));
                    if (members == null) {
                        continue;
                    }
                    for (Object member : members) {
                        addMemberRoutes(result, member, logger);
                    }
                }
            }
        } catch (ReflectiveOperationException e) {
            logger.warn("read groups failed: " + e);
        }
        try {
            Object[] bypass = (Object[]) call(client, "GetBypassRoutes");
            if (bypass != null) {
                for (Object route : bypass) {
                    addBypassRoute(result, route, logger);
                }
            }
        } catch (ReflectiveOperationException e) {
            logger.warn("read bypass routes failed: " + e);
        }
        if (defaultRoute) {
            result.add("0.0.0.0/0");
        }
        return result;
    }

    List<MemberInfo> buildMembers(Object client, SessionInfo session, Log logger) {
        Map<Long, String> groups = new LinkedHashMap<Long, String>();
        try {
            Object[] groupArray = (Object[]) call(client, "GetGroups");
            if (groupArray != null) {
                for (Object group : groupArray) {
                    try {
                        groups.put(Long.valueOf(longField(group, "groupId")),
                                stringField(group, "name"));
                    } catch (ReflectiveOperationException e) {
                        logger.debug("read group for members failed: " + e);
                    }
                }
            }
        } catch (ReflectiveOperationException e) {
            logger.debug("read groups for members failed: " + e);
        }
        if (session != null && session.groupId != 0 && !groups.containsKey(session.groupId)) {
            groups.put(Long.valueOf(session.groupId), session.groupName);
        }
        // The same member can appear under more than one group entry, and
        // groups can share a name. Keep one card per member, preferring the
        // session group for its label.
        Map<Long, MemberInfo> unique = new LinkedHashMap<Long, MemberInfo>();
        for (Map.Entry<Long, String> entry : groups.entrySet()) {
            long groupId = entry.getKey().longValue();
            if (groupId == 0) {
                continue;
            }
            try {
                Object[] members = (Object[]) call(client, "GetGroupMembers", entry.getKey());
                if (members == null) {
                    continue;
                }
                for (Object member : members) {
                    try {
                        MemberInfo info = memberInfo(member, groupId, entry.getValue(), session);
                        MemberInfo existing = unique.get(Long.valueOf(info.id));
                        if (existing == null
                                || (session != null && info.groupId == session.groupId
                                        && existing.groupId != session.groupId)) {
                            unique.put(Long.valueOf(info.id), info);
                        }
                    } catch (ReflectiveOperationException e) {
                        logger.debug("read member failed: " + e);
                    }
                }
            } catch (ReflectiveOperationException e) {
                logger.debug("read members for group " + groupId + " failed: " + e);
            }
        }
        return new ArrayList<MemberInfo>(unique.values());
    }

    private MemberInfo memberInfo(Object member, long groupId, String groupName,
            SessionInfo session) throws ReflectiveOperationException {
        MemberInfo info = new MemberInfo();
        info.id = longField(member, "id");
        info.groupId = groupId;
        info.groupName = groupName == null ? "" : groupName;
        info.name = stringField(member, "name");
        info.nick = stringField(member, "nick");
        info.mac = stringField(member, "mac");
        info.online = boolField(member, "online");
        String virtualIp = Ip.fromLeLong(longField(member, "virtualIp"));
        info.virtualIp = Ip.isIPv4(virtualIp) && !"0.0.0.0".equals(virtualIp) ? virtualIp : "";
        info.type = enumName(field(member, "tp"));
        info.role = enumName(field(member, "role"));
        info.platform = enumName(field(member, "platform"));
        info.tunnelType = enumName(field(member, "tunnelType"));
        info.tunnelPreset = enumName(field(member, "tunnelPresets"));
        info.subGroupId = longField(member, "subGroupId");
        String lanIp = Ip.fromLeLong(longField(member, "lanIp"));
        String lanMask = Ip.fromLeLong(longField(member, "lanMask"));
        if (Ip.isIPv4(lanIp) && !"0.0.0.0".equals(lanIp)) {
            info.lanIp = lanIp;
            int prefix = Ip.prefixFromMask(lanMask);
            info.lanPrefix = prefix > 0 ? prefix : 0;
        }
        info.self = session != null && session.memberId != 0 && info.id == session.memberId;
        return info;
    }

    private void addMemberRoutes(Set<String> result, Object member, Log logger)
            throws ReflectiveOperationException {
        String virtualIp = Ip.fromLeLong(longField(member, "virtualIp"));
        if (Ip.isIPv4(virtualIp) && !"0.0.0.0".equals(virtualIp)) {
            result.add(Ip.cidr(virtualIp, 32));
        }
        String type = enumName(field(member, "tp"));
        if (!type.endsWith("_ROUTER")) {
            return;
        }
        String lanIp = Ip.fromLeLong(longField(member, "lanIp"));
        String lanMask = Ip.fromLeLong(longField(member, "lanMask"));
        if (!Ip.isIPv4(lanIp) || "0.0.0.0".equals(lanIp)) {
            logger.debug("router member without lan ip: " + stringField(member, "nick"));
            return;
        }
        int prefix = Ip.prefixFromMask(lanMask);
        String network = Ip.networkAddress(lanIp, lanMask);
        if (prefix <= 0) {
            prefix = 24;
            network = lanIp;
        }
        if (!"0.0.0.0".equals(network)) {
            result.add(Ip.cidr(network, prefix));
        }
    }

    private void addBypassRoute(Set<String> result, Object route, Log logger)
            throws ReflectiveOperationException {
        if (!boolField(route, "enabled")) {
            return;
        }
        String target = Ip.fromLeLong(longField(route, "target"));
        String netmask = Ip.fromLeLong(longField(route, "netmask"));
        if (!Ip.isIPv4(target) || "0.0.0.0".equals(target)) {
            return;
        }
        int prefix = Ip.prefixFromMask(netmask);
        String network = Ip.networkAddress(target, netmask);
        if (prefix <= 0) {
            prefix = 24;
            network = target;
        }
        if (!"0.0.0.0".equals(network)) {
            result.add(Ip.cidr(network, prefix));
            logger.debug("bypass route: " + network + "/" + prefix);
        }
    }

    Object field(Object target, String name) throws ReflectiveOperationException {
        try {
            Field field = target.getClass().getField(name);
            return field.get(target);
        } catch (NoSuchFieldException e) {
            throw new ReflectiveOperationException(e);
        } catch (IllegalAccessException e) {
            throw new ReflectiveOperationException(e);
        }
    }

    long longField(Object target, String name) throws ReflectiveOperationException {
        Object value = field(target, name);
        return value instanceof Number ? ((Number) value).longValue() : 0L;
    }

    boolean boolField(Object target, String name) throws ReflectiveOperationException {
        Object value = field(target, name);
        return value instanceof Boolean && (Boolean) value;
    }

    String stringField(Object target, String name) throws ReflectiveOperationException {
        Object value = field(target, name);
        return value == null ? "" : String.valueOf(value);
    }

    static String enumName(Object value) {
        if (value instanceof Enum<?>) {
            return ((Enum<?>) value).name();
        }
        return value == null ? "" : String.valueOf(value);
    }

    private void setField(Object target, String name, Object value)
            throws ReflectiveOperationException {
        try {
            Field field = target.getClass().getField(name);
            field.set(target, value);
        } catch (NoSuchFieldException e) {
            throw new ReflectiveOperationException(e);
        } catch (IllegalAccessException e) {
            throw new ReflectiveOperationException(e);
        }
    }

    private Method findMethod(Class<?> owner, String name, int argumentCount)
            throws ReflectiveOperationException {
        String key = owner.getName() + "#" + name + "/" + argumentCount;
        synchronized (methodCache) {
            Method cached = methodCache.get(key);
            if (cached != null) {
                return cached;
            }
        }
        for (Method method : owner.getMethods()) {
            if (method.getName().equals(name) && method.getParameterTypes().length == argumentCount) {
                synchronized (methodCache) {
                    methodCache.put(key, method);
                }
                return method;
            }
        }
        throw new NoSuchMethodException(key);
    }

    static final class MemberInfo {
        long id;
        long groupId;
        String groupName = "";
        String name = "";
        String nick = "";
        String virtualIp = "";
        boolean online;
        String mac = "";
        String type = "";
        String role = "";
        String platform = "";
        String tunnelType = "";
        String tunnelPreset = "";
        long subGroupId;
        String lanIp = "";
        int lanPrefix;
        boolean self;
    }

    static final class SessionInfo {
        String srvState = "";
        long memberId;
        long groupId;
        boolean enabledGroup;
        String expireDate = "";
        String nick = "";
        String groupName = "";
        String virtualIp = "";
        int prefix;
        boolean exportOpened;

        String describe() {
            return "srvState=" + srvState
                    + ", memberId=" + memberId
                    + ", groupId=" + groupId
                    + ", group=" + groupName
                    + ", nick=" + nick
                    + ", enabledGroup=" + enabledGroup
                    + ", expireDate=" + expireDate
                    + ", virtualIp=" + virtualIp + "/" + prefix
                    + ", exportOpened=" + exportOpened;
        }
    }
}
