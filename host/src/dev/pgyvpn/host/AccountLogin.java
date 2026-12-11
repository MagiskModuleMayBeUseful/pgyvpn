package dev.pgyvpn.host;

import android.os.Build;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.NetworkInterface;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.security.KeyFactory;
import java.security.PublicKey;
import java.security.spec.X509EncodedKeySpec;
import java.util.Base64;
import java.util.Enumeration;

import javax.crypto.Cipher;

/**
 * Official account login flow: fetch the RSA public key, encrypt the password,
 * POST /client/v2/visitor/login, then hand the returned tokens to the SDK's
 * token login (the SDK's own LoginByAccount path is rejected by the service).
 */
final class AccountLogin {
    private static final String API = "https://pgy-api.oray.com";
    private static final int CONNECT_TIMEOUT_MS = 15000;
    private static final int READ_TIMEOUT_MS = 20000;

    private AccountLogin() {
    }

    static PrefsTokens login(Config config, Log log) {
        if (config.account.isEmpty() || config.password.isEmpty()) {
            log.error("login_mode=account but account/password is empty in config.env");
            return null;
        }
        try {
            String publicKey = fetchPublicKey(log);
            JSONObject body = new JSONObject();
            body.put("account", config.account);
            body.put("password", encryptPassword(config.password, publicKey));
            body.put("isrsa", true);
            if (!config.loginExtra.isEmpty()) {
                body.put("account_identity", config.loginExtra);
            }
            fillDevice(body);
            JSONObject resp = request(API + "/client/v2/visitor/login", body, log);
            String access = resp.optString("access_token", "");
            String refresh = resp.optString("refresh_token", "");
            if (access.isEmpty()) {
                log.error("account login: no access_token in response " + describe(resp));
                return null;
            }
            PrefsTokens tokens = PrefsTokens.fromTokens(access, refresh);
            log.info("account login ok: expire=" + tokens.expireTime
                    + ", refresh=" + (tokens.refreshToken.isEmpty() ? "-" : "yes"));
            return tokens;
        } catch (Throwable t) {
            log.error("account login failed: " + t);
            return null;
        }
    }

    private static String fetchPublicKey(Log log) throws Exception {
        JSONObject resp = request(API + "/authorization/loginpublickey", null, log);
        String field = resp.optString("publickey", "");
        if (field.isEmpty()) {
            throw new IOException("publickey missing: " + describe(resp));
        }
        return normalizePem(field);
    }

    /**
     * The API returns base64(PEM). Tolerate both that and a bare PEM/base64 key.
     */
    private static String normalizePem(String field) {
        String text = field;
        try {
            byte[] decoded = Base64.getMimeDecoder().decode(field);
            String candidate = new String(decoded, StandardCharsets.UTF_8);
            if (candidate.contains("BEGIN")) {
                text = candidate;
            }
        } catch (IllegalArgumentException ignored) {
            // not nested base64; use the field as-is
        }
        StringBuilder b64 = new StringBuilder();
        for (String line : text.split("\n")) {
            String trimmed = line.trim();
            if (trimmed.isEmpty() || trimmed.startsWith("-----")) {
                continue;
            }
            b64.append(trimmed);
        }
        return b64.toString();
    }

    private static String encryptPassword(String password, String keyB64) throws Exception {
        byte[] der = Base64.getMimeDecoder().decode(keyB64);
        PublicKey key = KeyFactory.getInstance("RSA")
                .generatePublic(new X509EncodedKeySpec(der));
        Cipher cipher = Cipher.getInstance("RSA/ECB/PKCS1Padding");
        cipher.init(Cipher.ENCRYPT_MODE, key);
        return Base64.getEncoder().encodeToString(
                cipher.doFinal(password.getBytes(StandardCharsets.UTF_8)));
    }

    private static void fillDevice(JSONObject body) throws org.json.JSONException {
        String androidId = androidId();
        String mac = macAddress();
        body.put("memo", Build.MODEL == null ? "Android" : Build.MODEL);
        body.put("token", androidId);
        body.put("deviceid", androidId);
        body.put("mac", mac);
        body.put("device_brand", Build.BRAND == null ? "" : Build.BRAND);
        body.put("os", "Android " + Build.VERSION.RELEASE);
        body.put("local_net_ip", localIpv4());
    }

    private static String androidId() {
        String id = exec("/system/bin/settings", "get", "secure", "android_id");
        if (id.isEmpty() || "null".equals(id)) {
            return "pgyvpn";
        }
        return id;
    }

    private static String exec(String... cmd) {
        try {
            Process p = new ProcessBuilder(cmd).redirectErrorStream(true).start();
            try (InputStream in = p.getInputStream()) {
                String out = readAll(in).trim();
                p.waitFor();
                int nl = out.indexOf('\n');
                return nl < 0 ? out : out.substring(0, nl).trim();
            }
        } catch (Throwable ignored) {
            return "";
        }
    }

    private static String macAddress() {
        String mac = readLine("/sys/class/net/wlan0/address");
        if (mac.isEmpty()) {
            java.io.File[] dirs = new java.io.File("/sys/class/net").listFiles();
            if (dirs != null) {
                for (java.io.File dir : dirs) {
                    mac = readLine(dir.getPath() + "/address");
                    if (!mac.isEmpty() && !"00:00:00:00:00:00".equals(mac)) {
                        break;
                    }
                    mac = "";
                }
            }
        }
        return mac.isEmpty() ? "02:00:00:00:00:00" : mac.toUpperCase();
    }

    private static String readLine(String path) {
        try (FileInputStream in = new FileInputStream(path)) {
            return readAll(in).trim();
        } catch (Throwable ignored) {
            return "";
        }
    }

    private static String localIpv4() {
        try {
            Enumeration<NetworkInterface> ifaces = NetworkInterface.getNetworkInterfaces();
            while (ifaces != null && ifaces.hasMoreElements()) {
                NetworkInterface iface = ifaces.nextElement();
                if (!iface.isUp() || iface.isLoopback()) {
                    continue;
                }
                Enumeration<java.net.InetAddress> addrs = iface.getInetAddresses();
                while (addrs.hasMoreElements()) {
                    java.net.InetAddress addr = addrs.nextElement();
                    if (!addr.isLoopbackAddress() && !addr.getHostAddress().contains(":")) {
                        return addr.getHostAddress();
                    }
                }
            }
        } catch (Throwable ignored) {
            // fall through
        }
        return "";
    }

    private static JSONObject request(String url, JSONObject body, Log log) throws Exception {
        HttpURLConnection conn = (HttpURLConnection) new URL(url).openConnection();
        try {
            conn.setConnectTimeout(CONNECT_TIMEOUT_MS);
            conn.setReadTimeout(READ_TIMEOUT_MS);
            conn.setRequestProperty("Accept", "application/json");
            conn.setRequestProperty("Content-Type", "application/json; charset=utf-8");
            conn.setRequestProperty("X-Funcs", "otp");
            conn.setRequestProperty("X-2FA", "1");
            conn.setRequestProperty("User-Agent", "pgyvpn/0.2.0");
            if (body != null) {
                byte[] payload = body.toString().getBytes(StandardCharsets.UTF_8);
                conn.setRequestMethod("POST");
                conn.setDoOutput(true);
                conn.setFixedLengthStreamingMode(payload.length);
                try (OutputStream out = conn.getOutputStream()) {
                    out.write(payload);
                }
            }
            int code = conn.getResponseCode();
            InputStream stream = code >= 400 ? conn.getErrorStream() : conn.getInputStream();
            String text = stream == null ? "" : readAll(stream);
            log.info("http " + (body == null ? "GET " : "POST ") + new URL(url).getHost()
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

    /**
     * Log only non-secret error fields; never echo the response body or tokens.
     */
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
