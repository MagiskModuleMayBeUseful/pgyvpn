package dev.pgyvpn.host;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;

/**
 * Refreshes the visitor token through the official /authorize/refreshing API.
 * The endpoint host comes from the token's "ser" claim; the app id is the
 * public one embedded in PgyVisitor 6.17.1.
 */
final class TokenRefresh {
    private static final String APP_ID = "aG1gXODJV4xH0KN3HbrW";
    private static final int CONNECT_TIMEOUT_MS = 15000;
    private static final int READ_TIMEOUT_MS = 20000;
    private static final long REFRESH_MARGIN_SEC = 300;

    private TokenRefresh() {
    }

    static boolean needsRefresh(PrefsTokens tokens) {
        if (tokens == null || tokens.accessToken.isEmpty()
                || tokens.refreshToken.isEmpty() || tokens.expireTime <= 0) {
            return false;
        }
        return System.currentTimeMillis() / 1000 + REFRESH_MARGIN_SEC >= tokens.expireTime;
    }

    static PrefsTokens refresh(PrefsTokens current, Log log) {
        if (current.refreshToken.isEmpty()) {
            log.warn("token refresh skipped: no refresh token");
            return null;
        }
        if (current.authHost.isEmpty()) {
            log.warn("token refresh skipped: access token has no ser host");
            return null;
        }
        String base = current.authHost;
        if (!base.startsWith("http://") && !base.startsWith("https://")) {
            base = "https://" + base;
        }
        String url = base + "/authorize/refreshing";
        try {
            JSONObject body = new JSONObject();
            body.put("refresh_token", current.refreshToken);
            JSONObject resp = request(url, current.accessToken, body, log);
            String access = resp.optString("access_token", "");
            String refresh = resp.optString("refresh_token", "");
            if (access.isEmpty()) {
                log.error("token refresh: no access_token in response " + describe(resp));
                return null;
            }
            if (refresh.isEmpty()) {
                refresh = current.refreshToken;
            }
            PrefsTokens tokens = PrefsTokens.fromTokens(access, refresh);
            log.info("token refresh ok: expire=" + tokens.expireTime
                    + ", refresh=" + (tokens.refreshToken.isEmpty() ? "-" : "yes"));
            return tokens;
        } catch (Throwable t) {
            log.error("token refresh failed: " + t);
            return null;
        }
    }

    private static JSONObject request(String url, String accessToken, JSONObject body, Log log)
            throws Exception {
        HttpURLConnection conn = (HttpURLConnection) new URL(url).openConnection();
        try {
            conn.setConnectTimeout(CONNECT_TIMEOUT_MS);
            conn.setReadTimeout(READ_TIMEOUT_MS);
            conn.setRequestMethod("POST");
            conn.setRequestProperty("Authorization", "Bearer " + accessToken);
            conn.setRequestProperty("X-AppId", APP_ID);
            conn.setRequestProperty("Accept", "application/json");
            conn.setRequestProperty("Content-Type", "application/json; charset=utf-8");
            conn.setRequestProperty("User-Agent", "pgyvpn/0.2.0");
            byte[] payload = body.toString().getBytes(StandardCharsets.UTF_8);
            conn.setDoOutput(true);
            conn.setFixedLengthStreamingMode(payload.length);
            try (OutputStream out = conn.getOutputStream()) {
                out.write(payload);
            }
            int code = conn.getResponseCode();
            InputStream stream = code >= 400 ? conn.getErrorStream() : conn.getInputStream();
            String text = stream == null ? "" : readAll(stream);
            log.info("http POST " + new URL(url).getHost()
                    + new URL(url).getPath() + " -> " + code);
            if (code >= 400) {
                JSONObject err = tryJson(text);
                throw new IOException("HTTP " + code
                        + (err == null ? "" : " " + describe(err)));
            }
            JSONObject resp = tryJson(text);
            if (resp == null) {
                throw new IOException("invalid JSON response");
            }
            return resp;
        } finally {
            conn.disconnect();
        }
    }

    private static JSONObject tryJson(String text) {
        try {
            return new JSONObject(text);
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static String readAll(InputStream in) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int n;
        while ((n = in.read(buf)) > 0) {
            out.write(buf, 0, n);
        }
        return new String(out.toByteArray(), StandardCharsets.UTF_8);
    }

    private static String describe(JSONObject resp) {
        StringBuilder sb = new StringBuilder("{");
        String[] keys = {"code", "errno", "error", "message", "msg", "reason", "error_code"};
        boolean first = true;
        for (String key : keys) {
            if (!resp.has(key)) {
                continue;
            }
            if (!first) {
                sb.append(", ");
            }
            sb.append(key).append('=').append(resp.optString(key));
            first = false;
        }
        return sb.append('}').toString();
    }
}
