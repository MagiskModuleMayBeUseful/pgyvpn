package dev.pgyvpn.host;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

final class ProtectResolver {
    private static final Pattern ROUTE_DEV = Pattern.compile("\\bdev\\s+(\\S+)");

    private final Config config;
    private final Log log;
    private volatile String cachedIface;
    private volatile long cachedAt;

    ProtectResolver(Config config, Log log) {
        this.config = config;
        this.log = log;
    }

    boolean protect(int fd) {
        if (fd < 0) {
            return false;
        }
        String mode = config.protectMode;
        if ("none".equals(mode)) {
            return true;
        }
        boolean ok = true;
        if ("mark".equals(mode) || "both".equals(mode)) {
            int mark = parseMark(config.protectMark, log);
            if (mark != 0) {
                ok &= Native.protectFd(fd, null, mark);
            }
        }
        if ("iface".equals(mode) || "both".equals(mode)) {
            String iface = resolveIface();
            if (iface != null && !iface.isEmpty()) {
                ok &= Native.protectFd(fd, iface, 0);
            } else {
                log.warn("no protect interface available");
                ok = false;
            }
        }
        if (!ok) {
            log.warn("protect fd " + fd + " failed (" + mode + "): " + Native.lastError());
        }
        return ok;
    }

    private int parseMark(String value, Log logger) {
        if (value == null || value.isEmpty()) {
            return 0;
        }
        try {
            if (value.startsWith("0x") || value.startsWith("0X")) {
                return (int) Long.parseLong(value.substring(2), 16);
            }
            return Integer.parseInt(value);
        } catch (NumberFormatException e) {
            logger.warn("invalid protect_mark: " + value);
            return 0;
        }
    }

    private String resolveIface() {
        String configured = config.protectIface;
        if (configured != null && !configured.isEmpty() && !"auto".equals(configured)) {
            return configured;
        }
        long now = System.currentTimeMillis();
        String cached = cachedIface;
        if (cached != null && now - cachedAt < 30_000) {
            return cached;
        }
        String detected = detectDefaultIface();
        if (detected != null) {
            cachedIface = detected;
            cachedAt = now;
        }
        return detected;
    }

    private String detectDefaultIface() {
        return detectDefaultIface(true);
    }

    String probeDefaultIface() {
        return detectDefaultIface(false);
    }

    private String detectDefaultIface(boolean verbose) {
        Process process = null;
        try {
            ProcessBuilder builder = new ProcessBuilder(config.ipBin, "route", "get",
                    config.protectProbe);
            builder.redirectErrorStream(true);
            process = builder.start();
            String output = readAll(process.getInputStream());
            if (!process.waitFor(5, TimeUnit.SECONDS)) {
                process.destroy();
                if (verbose) {
                    log.warn("ip route get timed out");
                }
                return null;
            }
            Matcher matcher = ROUTE_DEV.matcher(output);
            if (matcher.find()) {
                if (verbose) {
                    log.info("protect iface auto-detected: " + matcher.group(1));
                }
                return matcher.group(1);
            }
            if (verbose) {
                log.warn("cannot detect default iface: " + output.trim());
            }
        } catch (Throwable t) {
            if (verbose) {
                log.warn("detect default iface failed: " + t);
            }
        } finally {
            if (process != null) {
                process.destroy();
            }
        }
        return null;
    }

    private static String readAll(InputStream input) throws Exception {
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        byte[] buffer = new byte[4096];
        int read;
        while ((read = input.read(buffer)) > 0) {
            output.write(buffer, 0, read);
        }
        return new String(output.toByteArray(), "UTF-8");
    }
}
