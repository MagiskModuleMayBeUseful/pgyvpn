package com.oray.vpnnativelib.internal;

import com.oray.vpnnativelib.PgySdwanDefs;

/**
 * JNI entry points for token login. The native library is already loaded by
 * PgySdwanClientNative in the same class loader.
 */
public class PgySdwanClientInternalNative {
    public native void ChangeOrayToken(int handle, String token);

    public native void ChangeTokenInfo(int handle, PgySdwanDefs.PgySdwanTokenInfo primary,
            PgySdwanDefs.PgySdwanTokenInfo secondary);

    public native void LoginByToken(int handle, String host,
            PgySdwanDefs.PgySdwanTokenInfo primary, PgySdwanDefs.PgySdwanTokenInfo secondary,
            boolean a, boolean b, boolean c);
}
