package com.oray.vpnnativelib;

/**
 * Minimal reimplementation of the official SDK's Java data classes.
 * JNI calls setValue(...) on these objects and reads the token fields by
 * name, so field names, method names and signatures must match the SDK.
 */
public class PgySdwanDefs {

    public static class PgySdwanBypassRoute {
        public boolean enabled;
        public long gateway;
        public String gatewayMemberName;
        public long netmask;
        public long target;

        public void setValue(String gatewayMemberName, boolean enabled, long target,
                long netmask, long gateway) {
            this.gatewayMemberName = gatewayMemberName;
            this.enabled = enabled;
            this.target = target;
            this.netmask = netmask;
            this.gateway = gateway;
        }
    }

    public enum PgySdwanCliRetType {
        PGY_SDWAN_CLI_RET_TYPE_RPC_ERROR(-1),
        PGY_SDWAN_CLI_RET_TYPE_PARAM_ERROR(-2),
        PGY_SDWAN_CLI_RET_TYPE_UNKNOWN(-1000000),
        PGY_SDWAN_CLI_RET_TYPE_OK(0),
        PGY_SDWAN_CLI_RET_TYPE_FAILURE(1);

        private final int value;

        PgySdwanCliRetType(int value) {
            this.value = value;
        }

        public int getValue() {
            return value;
        }

        public static PgySdwanCliRetType valueOf(int value) {
            for (PgySdwanCliRetType item : values()) {
                if (item.value == value) {
                    return item;
                }
            }
            throw new IllegalArgumentException("Unknown enum value: " + value);
        }
    }

    public static class PgySdwanCliSession {
        public long memberId = 0;
        public long userId = 0;
        public String account = "";
        public String uid = "";
        public String nick = "";
        public PgySdwanServiceState srvState = PgySdwanServiceState.PGY_SDWAN_SERVICE_STATE_OK;
        public PgySdwanServiceLevel srvLevel = PgySdwanServiceLevel.PGY_SDWAN_SERVICE_LEVEL_FREE;
        public String expireDate = "";
        public boolean enabledGroup = false;
        public long virtualIp = 0;
        public long virtualMask = 0;
        public long groupId = 0;
        public String groupName = "";
        public PgySdwanNetworkExport networkExport = new PgySdwanNetworkExport();

        public void setValue(long memberId, long userId, String account, String uid, String nick,
                int srvState, int srvLevel, String expireDate, boolean enabledGroup,
                long virtualIp, long virtualMask, long groupId, String groupName,
                boolean networkExceed, boolean exportOpened, String deviceSn) {
            this.memberId = memberId;
            this.userId = userId;
            this.account = account;
            this.uid = uid;
            this.nick = nick;
            this.srvState = PgySdwanServiceState.valueOf(srvState);
            this.srvLevel = PgySdwanServiceLevel.valueOf(srvLevel);
            this.expireDate = expireDate;
            this.enabledGroup = enabledGroup;
            this.virtualIp = virtualIp;
            this.virtualMask = virtualMask;
            this.groupId = groupId;
            this.groupName = groupName;
            if (this.networkExport == null) {
                this.networkExport = new PgySdwanNetworkExport();
            }
            this.networkExport.networkExceed = networkExceed;
            this.networkExport.opened = exportOpened;
            this.networkExport.deviceSn = deviceSn != null ? deviceSn : "";
        }
    }

    public enum PgySdwanCliStage {
        PGY_SDWAN_CLI_STAGE_UNKNOWN(0),
        PGY_SDWAN_CLI_STAGE_LOGIN_START(1),
        PGY_SDWAN_CLI_STAGE_LOGIN_END(2),
        PGY_SDWAN_CLI_STAGE_GROUP_START(3),
        PGY_SDWAN_CLI_STAGE_GROUP_END(4);

        private final int value;

        PgySdwanCliStage(int value) {
            this.value = value;
        }

        public int getValue() {
            return value;
        }

        public static PgySdwanCliStage valueOf(int value) {
            for (PgySdwanCliStage item : values()) {
                if (item.value == value) {
                    return item;
                }
            }
            throw new IllegalArgumentException("Unknown enum value: " + value);
        }
    }

    public enum PgySdwanForwardType {
        PGY_SDWAN_FORWARD_TYPE_AUTO(0),
        PGY_SDWAN_FORWARD_TYPE_UDP(1),
        PGY_SDWAN_FORWARD_TYPE_TCP(2);

        private final int value;

        PgySdwanForwardType(int value) {
            this.value = value;
        }

        public int getValue() {
            return value;
        }
    }

    public static class PgySdwanGroup {
        public long groupId;
        public String name;
        public boolean supportBroadcast;
        public boolean supportMulticast;
        public PgySdwanGroupType tp;
        public long userId;

        public void setValue(int tp, long groupId, long userId, String name,
                boolean supportBroadcast, boolean supportMulticast) {
            this.tp = PgySdwanGroupType.valueOf(tp);
            this.groupId = groupId;
            this.userId = userId;
            this.name = name;
            this.supportBroadcast = supportBroadcast;
            this.supportMulticast = supportMulticast;
        }
    }

    public enum PgySdwanGroupType {
        PGY_SDWAN_GROUP_TYPE_MESH(0),
        PGY_SDWAN_GROUP_TYPE_CS(1),
        PGY_SDWAN_GROUP_TYPE_FREE(2),
        PGY_SDWAN_GROUP_TYPE_MULTI(3),
        PGY_SDWAN_GROUP_TYPE_ZERO_TRUST(4),
        PGY_SDWAN_GROUP_TYPE_UNKNOWN(65535);

        private final int value;

        PgySdwanGroupType(int value) {
            this.value = value;
        }

        public int getValue() {
            return value;
        }

        public static PgySdwanGroupType valueOf(int value) {
            for (PgySdwanGroupType item : values()) {
                if (item.value == value) {
                    return item;
                }
            }
            return PGY_SDWAN_GROUP_TYPE_UNKNOWN;
        }
    }

    public static class PgySdwanMember {
        public long lanIp;
        public long lanMask;
        public PgySdwanPlatform platform;
        public long subGroupId;
        public PgySdwanTunnelType tunnelPresets;
        public PgySdwanTunnelType tunnelType;

        public long id = 0;
        public String name = "";
        public String nick = "";
        public String mac = "";
        public long virtualIp = 0;
        public boolean online = false;
        public PgySdwanMemberType tp = PgySdwanMemberType.PGY_SDWAN_MEMBER_TYPE_UNKNOWN;
        public PgySdwanMemberRole role = PgySdwanMemberRole.PGY_SDWAN_MEMBER_ROLE_UNKNOWN;

        public PgySdwanMember() {
            PgySdwanTunnelType unknown = PgySdwanTunnelType.PGY_SDWAN_TUNNEL_TYPE_UNKNOWN;
            this.tunnelPresets = unknown;
            this.tunnelType = unknown;
            this.platform = PgySdwanPlatform.PGY_SDWAN_PLATFORM_UNKNOWN;
        }

        public void setValue(long id, String mac, String name, String nick, long virtualIp,
                boolean online, int tp, int role, int tunnelPresets, int tunnelType, int platform,
                long subGroupId, long lanIp, long lanMask) {
            this.id = id;
            this.mac = mac;
            this.name = name;
            this.nick = nick;
            this.virtualIp = virtualIp;
            this.online = online;
            this.tp = PgySdwanMemberType.valueOf(tp);
            this.role = PgySdwanMemberRole.valueOf(role);
            this.tunnelPresets = PgySdwanTunnelType.valueOf(tunnelPresets);
            this.tunnelType = PgySdwanTunnelType.valueOf(tunnelType);
            this.platform = PgySdwanPlatform.valueOf(platform);
            this.subGroupId = subGroupId;
            this.lanIp = lanIp;
            this.lanMask = lanMask;
        }
    }

    public enum PgySdwanMemberRole {
        PGY_SDWAN_MEMBER_ROLE_NORMAL(0),
        PGY_SDWAN_MEMBER_ROLE_CS(1),
        PGY_SDWAN_MEMBER_ROLE_UNKNOWN(65535);

        private final int value;

        PgySdwanMemberRole(int value) {
            this.value = value;
        }

        public int getValue() {
            return value;
        }

        public static PgySdwanMemberRole valueOf(int value) {
            for (PgySdwanMemberRole item : values()) {
                if (item.value == value) {
                    return item;
                }
            }
            throw new IllegalArgumentException("Unknown enum value: " + value);
        }
    }

    public static class PgySdwanMemberTraffic {
        public long intervalRecvBytes;
        public int intervalSecond;
        public long intervalSendBytes;
        public long recvBytes;
        public long sendBytes;
        public long totalRecvBytes;
        public long totalSendBytes;

        public void setValue(long totalRecvBytes, long totalSendBytes, long recvBytes,
                long sendBytes, long intervalRecvBytes, long intervalSendBytes, int intervalSecond) {
            this.totalRecvBytes = totalRecvBytes;
            this.totalSendBytes = totalSendBytes;
            this.recvBytes = recvBytes;
            this.sendBytes = sendBytes;
            this.intervalRecvBytes = intervalRecvBytes;
            this.intervalSendBytes = intervalSendBytes;
            this.intervalSecond = intervalSecond;
        }
    }

    public enum PgySdwanMemberType {
        PGY_SDWAN_MEMBER_TYPE_ROUTER(0),
        PGY_SDWAN_MEMBER_TYPE_CLIENT(1),
        PGY_SDWAN_MEMBER_TYPE_GATEWAY(2),
        PGY_SDWAN_MEMBER_TYPE_UNKNOWN(65535);

        private final int value;

        PgySdwanMemberType(int value) {
            this.value = value;
        }

        public int getValue() {
            return value;
        }

        public static PgySdwanMemberType valueOf(int value) {
            for (PgySdwanMemberType item : values()) {
                if (item.value == value) {
                    return item;
                }
            }
            throw new IllegalArgumentException("Unknown enum value: " + value);
        }
    }

    public static class PgySdwanNetworkExport {
        public boolean networkExceed = false;
        public boolean opened = false;
        public String deviceSn = "";
    }

    public enum PgySdwanPlatform {
        PGY_SDWAN_PLATFORM_UNKNOWN(0),
        PGY_SDWAN_PLATFORM_WINDOWS(1),
        PGY_SDWAN_PLATFORM_LINUX(2),
        PGY_SDWAN_PLATFORM_ANDROID(3),
        PGY_SDWAN_PLATFORM_IOS(4),
        PGY_SDWAN_PLATFORM_MAC(5);

        private final int value;

        PgySdwanPlatform(int value) {
            this.value = value;
        }

        public int getValue() {
            return value;
        }

        public static PgySdwanPlatform valueOf(int value) {
            for (PgySdwanPlatform item : values()) {
                if (item.value == value) {
                    return item;
                }
            }
            throw new IllegalArgumentException("Unknown enum value: " + value);
        }
    }

    public enum PgySdwanServiceLevel {
        PGY_SDWAN_SERVICE_LEVEL_FREE(0),
        PGY_SDWAN_SERVICE_LEVEL_UNKNOWN(1);

        private final int value;

        PgySdwanServiceLevel(int value) {
            this.value = value;
        }

        public int getValue() {
            return value;
        }

        public static PgySdwanServiceLevel valueOf(int value) {
            for (PgySdwanServiceLevel item : values()) {
                if (item.value == value) {
                    return item;
                }
            }
            return PGY_SDWAN_SERVICE_LEVEL_UNKNOWN;
        }
    }

    public enum PgySdwanServiceState {
        PGY_SDWAN_SERVICE_STATE_OK(0),
        PGY_SDWAN_SERVICE_STATE_EXPIRE(1),
        PGY_SDWAN_SERVICE_STATE_DISABLED(2);

        private final int value;

        PgySdwanServiceState(int value) {
            this.value = value;
        }

        public int getValue() {
            return value;
        }

        public static PgySdwanServiceState valueOf(int value) {
            for (PgySdwanServiceState item : values()) {
                if (item.value == value) {
                    return item;
                }
            }
            throw new IllegalArgumentException("Unknown enum value: " + value);
        }
    }

    public static class PgySdwanSubGroup {
        public long subGroupId = 0;
        public long parentSubGroupId = 0;
        public int sort = 0;
        public String name = "";

        public void setValue(long subGroupId, long parentSubGroupId, int sort, String name) {
            this.subGroupId = subGroupId;
            this.parentSubGroupId = parentSubGroupId;
            this.sort = sort;
            this.name = name;
        }
    }

    public static class PgySdwanTokenInfo {
        public String token = "";
        public String refreshToken = "";
        public long createTokenTime = 0;
        public long refreshTimeoutTime = 0;

        public void setValue(String token, String refreshToken, long createTokenTime,
                long refreshTimeoutTime) {
            this.token = token;
            this.refreshToken = refreshToken;
            this.createTokenTime = createTokenTime;
            this.refreshTimeoutTime = refreshTimeoutTime;
        }
    }

    public enum PgySdwanTunnelEncryption {
        PGY_SDWAN_TUNNEL_ENCRYPTION_NONE(0),
        PGY_SDWAN_TUNNEL_ENCRYPTION_TLS(1),
        PGY_SDWAN_TUNNEL_ENCRYPTION_AES(2),
        PGY_SDWAN_TUNNEL_ENCRYPTION_CHACHA20(3);

        private final int value;

        PgySdwanTunnelEncryption(int value) {
            this.value = value;
        }

        public int getValue() {
            return value;
        }

        public static PgySdwanTunnelEncryption valueOf(int value) {
            for (PgySdwanTunnelEncryption item : values()) {
                if (item.value == value) {
                    return item;
                }
            }
            throw new IllegalArgumentException("Unknown enum value: " + value);
        }
    }

    public enum PgySdwanTunnelType {
        PGY_SDWAN_TUNNEL_TYPE_FORWARD(0),
        PGY_SDWAN_TUNNEL_TYPE_P2P_UDP(1),
        PGY_SDWAN_TUNNEL_TYPE_P2P_TCP(2),
        PGY_SDWAN_TUNNEL_TYPE_P2P_STAR(3),
        PGY_SDWAN_TUNNEL_TYPE_FORWARD_UDP(4),
        PGY_SDWAN_TUNNEL_TYPE_FORWARD_TCP(5),
        PGY_SDWAN_TUNNEL_TYPE_FORWARD_STAR(6),
        PGY_SDWAN_TUNNEL_TYPE_UNKNOWN(65535);

        private final int value;

        PgySdwanTunnelType(int value) {
            this.value = value;
        }

        public int getValue() {
            return value;
        }

        public static PgySdwanTunnelType valueOf(long value) {
            for (PgySdwanTunnelType item : values()) {
                if (item.value == value) {
                    return item;
                }
            }
            throw new IllegalArgumentException("Unknown enum value: " + value);
        }
    }

    public static String SmallEndianIpLongToIpString(long value) {
        return String.format("%d.%d.%d.%d",
                (int) (value & 255), (int) ((value >> 8) & 255),
                (int) ((value >> 16) & 255), (int) ((value >> 24) & 255));
    }
}
