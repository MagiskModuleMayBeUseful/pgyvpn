package com.oray.vpnnativelib;

/**
 * JNI declarations for the official libpgysdwanclient.so. The library path is
 * provided through the pgy.sdk.lib system property before this class loads;
 * the module ships the library, the official app is not required.
 */
public class PgySdwanClientNative {
    static {
        String lib = System.getProperty("pgy.sdk.lib", "libpgysdwanclient.so");
        if (lib.indexOf('/') >= 0) {
            System.load(lib);
        } else {
            System.loadLibrary(lib);
        }
    }

    public static native String GetGitCommit();

    public static native String GetVersion();

    public static native void InitHttpCall();

    public static native void SetSdkLicense(String appId, String appKey);

    public static native boolean SetupDnsCached(String host, int port, int ttl);

    public static native void SetupLog(String name, String dir, long level, int maxSize,
            int maxFiles);

    public static native void UninitHttpCall();

    public native int CreatePgySdwanClientHandle(PgySdwanClient client);

    public native int CreateRpcPgySdwanClientHandle(String host, int port, int port2,
            PgySdwanClient client);

    public native int CreateRpcPgySdwanClientHandleEx(PgySdwanClient client);

    public native void DestroyPgySdwanClient(int handle);

    public native PgySdwanDefs.PgySdwanBypassRoute[] GetBypassRoutes(int handle);

    public native String GetDebugDumpString(int handle);

    public native PgySdwanDefs.PgySdwanMember[] GetGroupMembers(int handle, long groupId);

    public native PgySdwanDefs.PgySdwanGroup[] GetGroups(int handle);

    public native PgySdwanDefs.PgySdwanCliSession GetSession(int handle);

    public native PgySdwanDefs.PgySdwanCliStage GetStage(int handle);

    public native String GetStatus(int handle);

    public native PgySdwanDefs.PgySdwanSubGroup[] GetSubGroups(int handle, long groupId);

    public native PgySdwanDefs.PgySdwanMemberTraffic GetTraffics(int handle, long memberId,
            long groupId);

    public native boolean IsValid(int handle);

    public native void LoginByAccount(int handle, String account, String password, String extra,
            boolean flag);

    public native void Logout(int handle);

    public native void Relogin(int handle, boolean a, boolean b);

    public native void SetAutoReconnect(int handle, boolean enabled);

    public native void SetBroadcastSupport(int handle, boolean enabled);

    public native void SetDeviceCode(int handle, String code);

    public native void SetLoginMemo(int handle, String memo);

    public native void SetSocketProtectHandler(int handle,
            PgySdwanClient.PgySdwanSocketProtectHandler handler);

    public native void UseExternalTuntapFd(int handle, int fd);
}
