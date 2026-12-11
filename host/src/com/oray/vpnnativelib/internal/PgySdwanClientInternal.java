package com.oray.vpnnativelib.internal;

import com.oray.vpnnativelib.PgySdwanClient;
import com.oray.vpnnativelib.PgySdwanDefs;

public final class PgySdwanClientInternal {
    private final PgySdwanClient client;
    private final PgySdwanClientInternalNative nativeInstance =
            new PgySdwanClientInternalNative();

    private PgySdwanClientInternal(PgySdwanClient client) {
        this.client = client;
    }

    public static PgySdwanClientInternal asInternal(PgySdwanClient client) {
        if (client == null) {
            return null;
        }
        return new PgySdwanClientInternal(client);
    }

    public void changeOrayToken(String token) {
        nativeInstance.ChangeOrayToken(client.getNativeHandle(), token);
    }

    public void changeTokenInfo(PgySdwanDefs.PgySdwanTokenInfo primary,
            PgySdwanDefs.PgySdwanTokenInfo secondary) {
        nativeInstance.ChangeTokenInfo(client.getNativeHandle(), primary, secondary);
    }

    public void loginByToken(String host, PgySdwanDefs.PgySdwanTokenInfo primary,
            PgySdwanDefs.PgySdwanTokenInfo secondary, boolean a, boolean b, boolean c) {
        nativeInstance.LoginByToken(client.getNativeHandle(), host, primary, secondary, a, b, c);
    }

    public void setInternalListener(PgySdwanClientInternalListener listener) {
        client.attachInternalListener(listener);
    }
}
