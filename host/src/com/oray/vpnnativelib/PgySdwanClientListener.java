package com.oray.vpnnativelib;

public interface PgySdwanClientListener {
    void onBypassChanged(PgySdwanDefs.PgySdwanBypassRoute[] routes);

    void onError(String message);

    void onForceRelogin();

    void onGroupDisconnect(int code, boolean a, boolean b, int extra);

    void onGroupInfoUpdate(PgySdwanDefs.PgySdwanGroup[] groups);

    void onGroupNameChanged(String name);

    void onGroupSuccess();

    void onLogin(PgySdwanDefs.PgySdwanCliSession session);

    void onLoginError(String message, int code, boolean flag, int extraCode);

    void onLogout(String reason);

    void onMemberAdd(PgySdwanDefs.PgySdwanMember member);

    void onMemberConnectTypeChanged(long memberId, int type, int preset);

    void onMemberDel(PgySdwanDefs.PgySdwanMember member);

    void onMemberModify(PgySdwanDefs.PgySdwanMember member, long id, boolean b);

    void onMemberUpdate(PgySdwanDefs.PgySdwanMember[] members);

    void onPasswdChanged();

    void onSubGroupAdd(PgySdwanDefs.PgySdwanSubGroup subGroup);

    void onSubGroupDel(PgySdwanDefs.PgySdwanSubGroup subGroup);

    void onSubGroupModify(PgySdwanDefs.PgySdwanSubGroup subGroup, long id, boolean b);

    void onSubGroupUpdate(PgySdwanDefs.PgySdwanSubGroup[] subGroups);

    void onUpdateResource(String resource);

    void onVncLoad(boolean load);

    void onVncLoading();
}
