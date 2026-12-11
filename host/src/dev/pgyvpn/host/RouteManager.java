package dev.pgyvpn.host;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

final class RouteManager {
    private static final Pattern RULE_LINE = Pattern.compile("^(\\d+):\\s+(.*)$");
    private static final Pattern TO_SPEC = Pattern.compile("\\bto\\s+(\\S+)");

    private final Config config;
    private final Log log;
    private final Set<String> tableRoutes = new LinkedHashSet<String>();
    private final Set<String> mainRoutes = new LinkedHashSet<String>();
    private boolean ruleMode;
    private boolean ruleFallbackWarned;

    RouteManager(Config config, Log log) {
        this.config = config;
        this.log = log;
        this.ruleMode = "rule".equals(config.routeMode);
    }

    synchronized void apply(Set<String> desired) {
        Set<String> wanted = new LinkedHashSet<String>(desired);
        for (String cidr : new ArrayList<String>(tableRoutes)) {
            if (!wanted.contains(cidr)) {
                removeFromTable(cidr);
            }
        }
        for (String cidr : new ArrayList<String>(mainRoutes)) {
            if (!wanted.contains(cidr)) {
                removeFromMain(cidr);
            }
        }
        for (String cidr : wanted) {
            if (tableRoutes.contains(cidr) || mainRoutes.contains(cidr)) {
                continue;
            }
            if (ruleMode) {
                boolean routeAdded = addToTable(cidr);
                if (routeAdded && addRule(cidr)) {
                    tableRoutes.add(cidr);
                    continue;
                }
                if (routeAdded) {
                    ip("route", "del", cidr, "dev", config.ifname,
                            "table", String.valueOf(config.tableId));
                }
                log.warn("policy-routing setup failed for " + cidr
                        + ", falling back to main table (main VPN coexistence unsupported)");
                switchToMain();
            }
            addToMain(cidr);
        }
        log.info("routes active: table=" + tableRoutes.size() + ", main=" + mainRoutes.size()
                + (ruleMode ? "" : " (main fallback)"));
    }

    private void switchToMain() {
        ruleMode = false;
        for (String cidr : new ArrayList<String>(tableRoutes)) {
            removeFromTable(cidr);
            addToMain(cidr);
        }
    }

    private boolean addToTable(String cidr) {
        CmdResult result = ip("route", "add", cidr, "dev", config.ifname,
                "table", String.valueOf(config.tableId));
        if (result.code != 0) {
            log.debug("route add table failed: " + result.output.trim());
            return false;
        }
        return true;
    }

    private void removeFromTable(String cidr) {
        delRuleVariants(cidr);
        ip("route", "del", cidr, "dev", config.ifname, "table", String.valueOf(config.tableId));
        tableRoutes.remove(cidr);
    }

    private boolean addRule(String cidr) {
        String table = String.valueOf(config.tableId);
        String priority = String.valueOf(config.rulePriority);
        CmdResult result = ip("rule", "add", "to", cidr, "lookup", table, "pref", priority);
        if (result.code == 0) {
            return true;
        }
        result = ip("rule", "add", "to", cidr, "lookup", table, "priority", priority);
        if (result.code == 0) {
            return true;
        }
        result = ip("rule", "add", "to", cidr, "lookup", table);
        if (result.code == 0) {
            return true;
        }
        if (!ruleFallbackWarned) {
            ruleFallbackWarned = true;
            log.warn("ip rule add failed: " + result.output.trim());
        }
        return false;
    }

    private void delRuleVariants(String cidr) {
        String table = String.valueOf(config.tableId);
        String priority = String.valueOf(config.rulePriority);
        if (ip("rule", "del", "to", cidr, "lookup", table, "pref", priority).code == 0) {
            return;
        }
        if (ip("rule", "del", "to", cidr, "lookup", table, "priority", priority).code == 0) {
            return;
        }
        ip("rule", "del", "to", cidr, "lookup", table);
    }

    private void addToMain(String cidr) {
        CmdResult result = ip("route", "add", cidr, "dev", config.ifname);
        if (result.code == 0) {
            mainRoutes.add(cidr);
        } else {
            log.warn("main route add failed for " + cidr + ": " + result.output.trim());
        }
    }

    private void removeFromMain(String cidr) {
        ip("route", "del", cidr, "dev", config.ifname);
        mainRoutes.remove(cidr);
    }

    synchronized void cleanup() {
        for (String cidr : new ArrayList<String>(tableRoutes)) {
            removeFromTable(cidr);
        }
        for (String cidr : new ArrayList<String>(mainRoutes)) {
            removeFromMain(cidr);
        }
    }

    void removeLink() {
        ip("link", "del", config.ifname);
    }

    void cleanupStale() {
        ip("link", "del", config.ifname);
        // The table is shared with other VPN apps: delete only routes that
        // point at our interface.
        String table = String.valueOf(config.tableId);
        CmdResult tableShow = ip("route", "show", "table", table);
        if (tableShow.code == 0) {
            for (String line : tableShow.output.split("\n")) {
                String route = line.trim();
                if (route.isEmpty() || !route.contains("dev " + config.ifname)) {
                    continue;
                }
                String cidr = route.split("\\s+")[0];
                ip("route", "del", cidr, "dev", config.ifname, "table", table);
            }
        }
        CmdResult show = ip("rule", "show");
        if (show.code != 0) {
            log.debug("ip rule show failed: " + show.output.trim());
            return;
        }
        for (String line : show.output.split("\n")) {
            Matcher lineMatcher = RULE_LINE.matcher(line.trim());
            if (!lineMatcher.matches()) {
                continue;
            }
            String priority = lineMatcher.group(1);
            String rest = lineMatcher.group(2);
            if (!rest.contains("lookup " + table)) {
                continue;
            }
            // Rule without a destination (for example another VPN app's
            // fwmark rule) is not ours.
            Matcher toMatcher = TO_SPEC.matcher(rest);
            if (!toMatcher.find()) {
                continue;
            }
            String cidr = toMatcher.group(1);
            log.info("removing stale rule: " + line.trim());
            if (ip("rule", "del", "to", cidr, "lookup", table, "pref", priority).code == 0) {
                continue;
            }
            ip("rule", "del", "to", cidr, "lookup", table);
        }
    }

    private CmdResult ip(String... args) {
        List<String> command = new ArrayList<String>();
        command.add(config.ipBin);
        for (String arg : args) {
            command.add(arg);
        }
        Process process = null;
        try {
            ProcessBuilder builder = new ProcessBuilder(command);
            builder.redirectErrorStream(true);
            process = builder.start();
            String output = readAll(process.getInputStream());
            boolean finished = process.waitFor(5, TimeUnit.SECONDS);
            if (!finished) {
                process.destroy();
                return new CmdResult(-1, "timeout: " + join(command));
            }
            int code = process.exitValue();
            String text = output.trim();
            if (text.length() > 300) {
                text = text.substring(0, 300) + "...(" + text.length() + " chars)";
            }
            log.debug("ip " + joinTail(command) + " -> " + code
                    + (text.isEmpty() ? "" : " [" + text + "]"));
            return new CmdResult(code, output);
        } catch (Exception e) {
            return new CmdResult(-1, e.toString());
        } finally {
            if (process != null) {
                process.destroy();
            }
        }
    }

    private static String readAll(InputStream input) throws Exception {
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        byte[] buffer = new byte[4096];
        int total = 0;
        int read;
        while ((read = input.read(buffer)) > 0) {
            if (total < 64 * 1024) {
                output.write(buffer, 0, read);
                total += read;
            }
        }
        return new String(output.toByteArray(), "UTF-8");
    }

    private static String join(List<String> command) {
        StringBuilder builder = new StringBuilder();
        for (String part : command) {
            if (builder.length() > 0) {
                builder.append(' ');
            }
            builder.append(part);
        }
        return builder.toString();
    }

    private static String joinTail(List<String> command) {
        StringBuilder builder = new StringBuilder();
        for (int i = 1; i < command.size(); i++) {
            if (builder.length() > 0) {
                builder.append(' ');
            }
            builder.append(command.get(i));
        }
        return builder.toString();
    }

    private static final class CmdResult {
        final int code;
        final String output;

        CmdResult(int code, String output) {
            this.code = code;
            this.output = output;
        }
    }
}
