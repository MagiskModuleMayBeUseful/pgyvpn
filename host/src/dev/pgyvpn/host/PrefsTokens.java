package dev.pgyvpn.host;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

final class PrefsTokens {
    private static final Pattern STRING_ENTRY = Pattern.compile(
            "<string name=\"([^\"]+)\">([^<]*)</string>");
    private static final Pattern NUMBER_CLAIM = Pattern.compile(
            "\"(isa|exp)\"\\s*:\\s*(\\d+)");
    private static final Pattern DEVICE_CLAIM = Pattern.compile(
            "\"(?:device_token|deviceid)\"\\s*:\\s*\"([^\"]+)\"");
    private static final Pattern SER_CLAIM = Pattern.compile(
            "\"ser\"\\s*:\\s*\"([^\"]+)\"");

    final String accessToken;
    final String refreshToken;
    final long issueTime;
    final long expireTime;
    final String deviceToken;
    final String authHost;

    private PrefsTokens(String accessToken, String refreshToken, long issueTime, long expireTime,
            String deviceToken, String authHost) {
        this.accessToken = accessToken;
        this.refreshToken = refreshToken;
        this.issueTime = issueTime;
        this.expireTime = expireTime;
        this.deviceToken = deviceToken;
        this.authHost = authHost;
    }

    static PrefsTokens fromTokens(String accessToken, String refreshToken) {
        long[] times = parseJwtTimes(accessToken);
        long issue = times == null ? System.currentTimeMillis() / 1000 : times[0];
        long expire = times == null ? 0 : times[1];
        String device = parseJwtDevice(accessToken);
        return new PrefsTokens(accessToken, refreshToken == null ? "" : refreshToken,
                issue, expire, device, parseJwtClaim(accessToken, SER_CLAIM));
    }

    static PrefsTokens read(Config config, Log log) {
        if (config.accessToken != null && !config.accessToken.isEmpty()) {
            String access = config.accessToken;
            long[] times = parseJwtTimes(access);
            long issue = times == null ? 0 : times[0];
            long expire = times == null ? 0 : times[1];
            String device = config.deviceToken;
            if (device == null || device.isEmpty()) {
                device = parseJwtDevice(access);
            }
            log.info("token login from config: issue=" + issue + ", expire=" + expire
                    + ", refresh=" + (config.refreshToken != null && !config.refreshToken.isEmpty())
                    + ", device=" + (device.isEmpty() ? "-" : device));
            return new PrefsTokens(access,
                    config.refreshToken == null ? "" : config.refreshToken,
                    issue, expire, device == null ? "" : device,
                    parseJwtClaim(access, SER_CLAIM));
        }
        if (config.tokenPrefs == null || config.tokenPrefs.isEmpty()) {
            log.error("login_mode=token but access_token is empty in config.env");
            return null;
        }
        File file = new File(config.tokenPrefs);
        if (!file.isFile()) {
            log.error("token source not found: " + file
                    + " (set access_token in config.env, or use login_mode=account)");
            return null;
        }
        try {
            String xml = readFile(file);
            String access = findString(xml, "access_token");
            String refresh = findString(xml, "refresh_token");
            if (access == null || access.isEmpty()) {
                log.error("access_token missing in " + file);
                return null;
            }
            long issue = 0;
            long expire = 0;
            long[] times = parseJwtTimes(access);
            if (times != null) {
                issue = times[0];
                expire = times[1];
            }
            String deviceToken = parseJwtDevice(access);
            log.info("token login: issue=" + issue + ", expire=" + expire
                    + ", refresh=" + (refresh != null && !refresh.isEmpty())
                    + ", device=" + (deviceToken.isEmpty() ? "-" : deviceToken));
            return new PrefsTokens(access, refresh == null ? "" : refresh, issue, expire,
                    deviceToken, parseJwtClaim(access, SER_CLAIM));
        } catch (Throwable t) {
            log.error("read official app prefs failed: " + t);
            return null;
        }
    }

    private static String findString(String xml, String name) {
        Matcher matcher = STRING_ENTRY.matcher(xml);
        while (matcher.find()) {
            if (name.equals(matcher.group(1))) {
                return unescape(matcher.group(2));
            }
        }
        return null;
    }

    private static String unescape(String value) {
        return value.replace("&lt;", "<")
                .replace("&gt;", ">")
                .replace("&quot;", "\"")
                .replace("&apos;", "'")
                .replace("&amp;", "&");
    }

    private static long[] parseJwtTimes(String jwt) {
        try {
            String[] parts = jwt.split("\\.");
            if (parts.length < 2) {
                return null;
            }
            byte[] payload = Base64.getUrlDecoder().decode(parts[1]);
            String json = new String(payload, StandardCharsets.UTF_8);
            Matcher matcher = NUMBER_CLAIM.matcher(json);
            long issue = 0;
            long expire = 0;
            boolean found = false;
            while (matcher.find()) {
                found = true;
                if ("isa".equals(matcher.group(1))) {
                    issue = Long.parseLong(matcher.group(2));
                } else {
                    expire = Long.parseLong(matcher.group(2));
                }
            }
            return found ? new long[]{issue, expire} : null;
        } catch (Throwable t) {
            return null;
        }
    }

    private static String parseJwtDevice(String jwt) {
        return parseJwtClaim(jwt, DEVICE_CLAIM);
    }

    private static String parseJwtClaim(String jwt, Pattern pattern) {
        try {
            String[] parts = jwt.split("\\.");
            if (parts.length < 2) {
                return "";
            }
            String json = new String(Base64.getUrlDecoder().decode(parts[1]),
                    StandardCharsets.UTF_8);
            Matcher matcher = pattern.matcher(json);
            return matcher.find() ? matcher.group(1) : "";
        } catch (Throwable t) {
            return "";
        }
    }

    private static String readFile(File file) throws IOException {
        FileInputStream input = new FileInputStream(file);
        try {
            ByteArrayOutputStream output = new ByteArrayOutputStream();
            byte[] buffer = new byte[8192];
            int read;
            while ((read = input.read(buffer)) > 0) {
                output.write(buffer, 0, read);
            }
            return new String(output.toByteArray(), StandardCharsets.UTF_8);
        } finally {
            input.close();
        }
    }
}
