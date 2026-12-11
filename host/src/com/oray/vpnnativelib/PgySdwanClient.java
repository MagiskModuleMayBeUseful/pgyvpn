package com.oray.vpnnativelib;

import com.oray.vpnnativelib.internal.PgySdwanClientInternalListener;

public class PgySdwanClient {
    public interface PgySdwanSocketProtectHandler {
        boolean protect(int fd);
    }

    private int handle;
    private final PgySdwanClientListener listener;
    private final PgySdwanClientNative nativeInstance;
    private PgySdwanClientInternalListener internalListener;

    public PgySdwanClient(PgySdwanClientListener listener) {
        this.handle = 0;
        this.listener = listener;
        this.nativeInstance = new PgySdwanClientNative();
        this.handle = this.nativeInstance.CreatePgySdwanClientHandle(this);
    }

    public PgySdwanClient(String host, int port, int port2, PgySdwanClientListener listener) {
        this.handle = 0;
        this.listener = listener;
        this.nativeInstance = new PgySdwanClientNative();
        this.handle = this.nativeInstance.CreateRpcPgySdwanClientHandle(host, port, port2, this);
    }

    public static String GetGitCommit() {
        return PgySdwanClientNative.GetGitCommit();
    }

    public static String GetVersion() {
        return PgySdwanClientNative.GetVersion();
    }

    public static void InitHttpCall() {
        PgySdwanClientNative.InitHttpCall();
    }

    public static void SetSdkLicense(String appId, String appKey) {
        PgySdwanClientNative.SetSdkLicense(appId, appKey);
    }

    public static boolean SetupDnsCached(String host, int port, int ttl) {
        return PgySdwanClientNative.SetupDnsCached(host, port, ttl);
    }

    public static void SetupLog(String name, String dir, long level, int maxSize, int maxFiles) {
        PgySdwanClientNative.SetupLog(name, dir, level, maxSize, maxFiles);
    }

    public static void UninitHttpCall() {
        PgySdwanClientNative.UninitHttpCall();
    }

    public int getNativeHandle() {
        return this.handle;
    }

    public void Destroy() {
        this.nativeInstance.DestroyPgySdwanClient(this.handle);
    }

    public PgySdwanDefs.PgySdwanBypassRoute[] GetBypassRoutes() {
        return this.nativeInstance.GetBypassRoutes(this.handle);
    }

    public String GetDebugDumpString() {
        return this.nativeInstance.GetDebugDumpString(this.handle);
    }

    public PgySdwanDefs.PgySdwanMember[] GetGroupMembers(long groupId) {
        return this.nativeInstance.GetGroupMembers(this.handle, groupId);
    }

    public PgySdwanDefs.PgySdwanGroup[] GetGroups() {
        return this.nativeInstance.GetGroups(this.handle);
    }

    public PgySdwanDefs.PgySdwanCliSession GetSession() {
        return this.nativeInstance.GetSession(this.handle);
    }

    public PgySdwanDefs.PgySdwanCliStage GetStage() {
        return this.nativeInstance.GetStage(this.handle);
    }

    public String GetStatus() {
        return this.nativeInstance.GetStatus(this.handle);
    }

    public PgySdwanDefs.PgySdwanSubGroup[] GetSubGroups(long groupId) {
        return this.nativeInstance.GetSubGroups(this.handle, groupId);
    }

    public PgySdwanDefs.PgySdwanMemberTraffic GetTraffics(long memberId, long groupId) {
        return this.nativeInstance.GetTraffics(this.handle, memberId, groupId);
    }

    public boolean IsValid() {
        return this.nativeInstance.IsValid(this.handle);
    }

    public void LoginByAccount(String account, String password, String extra, boolean flag) {
        this.nativeInstance.LoginByAccount(this.handle, account, password, extra, flag);
    }

    public void Logout() {
        this.nativeInstance.Logout(this.handle);
    }

    public void Relogin(boolean a, boolean b) {
        this.nativeInstance.Relogin(this.handle, a, b);
    }

    public void SetAutoReconnect(boolean enabled) {
        this.nativeInstance.SetAutoReconnect(this.handle, enabled);
    }

    public void SetBroadcastSupport(boolean enabled) {
        this.nativeInstance.SetBroadcastSupport(this.handle, enabled);
    }

    public void SetDeviceCode(String code) {
        this.nativeInstance.SetDeviceCode(this.handle, code);
    }

    public void SetLoginMemo(String memo) {
        this.nativeInstance.SetLoginMemo(this.handle, memo);
    }

    public void SetSocketProtectHandler(PgySdwanSocketProtectHandler handler) {
        this.nativeInstance.SetSocketProtectHandler(this.handle, handler);
    }

    // The official Java wrapper exposes the lowercase name; keep it for callers
    // that reflect on the SDK API.
    public void setSocketProtectHandler(PgySdwanSocketProtectHandler handler) {
        this.nativeInstance.SetSocketProtectHandler(this.handle, handler);
    }

    public void UseExternalTuntapFd(int fd) {
        this.nativeInstance.UseExternalTuntapFd(this.handle, fd);
    }

    public void attachInternalListener(PgySdwanClientInternalListener listener) {
        this.internalListener = listener;
    }

    // Called by the native SDK on a single argument callback.
    public void callFromCppSingleParam(String name, Object arg) {
        try {
            if ("onTokenStaleDated".equals(name)) {
                if (internalListener != null) {
                    internalListener.onTokenStaleDated();
                }
                return;
            }
            if ("onUpdateStrategies".equals(name)) {
                if (internalListener != null) {
                    internalListener.onUpdateStrategies((String) arg);
                }
                return;
            }
            if (listener == null) {
                return;
            }
            switch (name) {
                case "onSubGroupAdd":
                    listener.onSubGroupAdd((PgySdwanDefs.PgySdwanSubGroup) arg);
                    break;
                case "onSubGroupDel":
                    listener.onSubGroupDel((PgySdwanDefs.PgySdwanSubGroup) arg);
                    break;
                case "onBypassChanged":
                    listener.onBypassChanged((PgySdwanDefs.PgySdwanBypassRoute[]) arg);
                    break;
                case "onError":
                    listener.onError((String) arg);
                    break;
                case "onLogin":
                    listener.onLogin((PgySdwanDefs.PgySdwanCliSession) arg);
                    break;
                case "onVncLoading":
                    listener.onVncLoading();
                    break;
                case "onGroupInfoUpdate":
                    listener.onGroupInfoUpdate((PgySdwanDefs.PgySdwanGroup[]) arg);
                    break;
                case "onForceRelogin":
                    listener.onForceRelogin();
                    break;
                case "onGroupSuccess":
                    listener.onGroupSuccess();
                    break;
                case "onPasswdChanged":
                    listener.onPasswdChanged();
                    break;
                case "onSubGroupUpdate":
                    listener.onSubGroupUpdate((PgySdwanDefs.PgySdwanSubGroup[]) arg);
                    break;
                case "onLogout":
                    listener.onLogout((String) arg);
                    break;
                case "onMemberAdd":
                    listener.onMemberAdd((PgySdwanDefs.PgySdwanMember) arg);
                    break;
                case "onMemberDel":
                    listener.onMemberDel((PgySdwanDefs.PgySdwanMember) arg);
                    break;
                case "onUpdateResource":
                    listener.onUpdateResource((String) arg);
                    break;
                case "onGroupNameChanged":
                    listener.onGroupNameChanged((String) arg);
                    break;
                case "onMemberUpdate":
                    listener.onMemberUpdate((PgySdwanDefs.PgySdwanMember[]) arg);
                    break;
                case "onVncLoad":
                    listener.onVncLoad(((Boolean) arg).booleanValue());
                    break;
                default:
                    System.out.println("unhandled sdk callback: " + name + " " + arg);
                    break;
            }
        } catch (Throwable t) {
            System.out.println("sdk callback " + name + " failed: " + t);
        }
    }

    // Direct JNI callbacks: the native event processor looks these up on this
    // class with the signatures below.
    public void onBypassChanged(PgySdwanDefs.PgySdwanBypassRoute[] routes) {
        if (listener != null) {
            listener.onBypassChanged(routes);
        }
    }

    public void onGroupInfoUpdate(PgySdwanDefs.PgySdwanGroup[] groups) {
        if (listener != null) {
            listener.onGroupInfoUpdate(groups);
        }
    }

    public void onMemberUpdate(PgySdwanDefs.PgySdwanMember[] members) {
        if (listener != null) {
            listener.onMemberUpdate(members);
        }
    }

    public void onSubGroupUpdate(PgySdwanDefs.PgySdwanSubGroup[] subGroups) {
        if (listener != null) {
            listener.onSubGroupUpdate(subGroups);
        }
    }

    public void onLoginError(String message, int code, boolean flag, int extraCode) {
        if (listener != null) {
            listener.onLoginError(message, code, flag, extraCode);
        }
    }

    public void onGroupDisconnect(int code, boolean a, boolean b, int extra) {
        if (listener != null) {
            listener.onGroupDisconnect(code, a, b, extra);
        }
    }

    public void onMemberConnectTypeChanged(long memberId, int type, int preset) {
        if (listener != null) {
            listener.onMemberConnectTypeChanged(memberId, type, preset);
        }
    }

    public void onMemberModify(PgySdwanDefs.PgySdwanMember member, long id, boolean b) {
        if (listener != null) {
            listener.onMemberModify(member, id, b);
        }
    }

    public void onSubGroupModify(PgySdwanDefs.PgySdwanSubGroup subGroup, long id, boolean b) {
        if (listener != null) {
            listener.onSubGroupModify(subGroup, id, b);
        }
    }

    public void onPromptMessage(int code, String title, String content, int a, int b) {
        if (internalListener != null) {
            internalListener.onPromptMessage(code, title, content, a, b);
        }
    }
}
