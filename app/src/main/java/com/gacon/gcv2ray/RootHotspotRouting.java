package com.gacon.gcv2ray;

import android.os.Process;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;

/** Routes confirmed Android tethering interfaces to the running root core's TUN. */
final class RootHotspotRouting {
    static final String TUN = "xraytun0";
    // Before the root core's mark-based rule (1010) and Android's tethering rules.
    private static final String LOOKUP_PRIORITY = "1008";
    private static final String REJECT_PRIORITY = "1009";
    private static final String TABLE = "100";
    private static final String OFFLOAD = "tether_offload_disabled";
    private static final Pattern INTERFACE = Pattern.compile("[A-Za-z0-9_][A-Za-z0-9_.-]{0,14}");
    private static final Pattern DEFAULT_TUN = Pattern.compile("(?m)^default dev " + TUN + "(?: |$)");

    private final List<String[]> installed = new ArrayList<>();
    private final Set<String> interfaces = new LinkedHashSet<>();
    private String previousOffload;
    private boolean ipv6;

    void prepare() throws IOException {
        if (Process.myUid() != 0) throw new IOException("root access is required for kernel routing");
        if (!hasTunRoute("-4")) throw new IOException("the root core has no IPv4 tunnel route");
        // The core already redirects the clients' IPv4 DNS (including the hotspot gateway)
        // in this mode. Keep that behavior and ensure its ingress marking is in place.
        String rules = command("iptables", "-t", "mangle", "-S", "HOTSPOT_PREROUTING");
        if (!rules.contains("-j MARK ")) {
            throw new IOException("enable sharing through the proxy and restart the root core");
        }
        ipv6 = hasTunRoute("-6");
        String old = command("settings", "get", "global", OFFLOAD);
        if (!"1".equals(old)) {
            if (!"0".equals(old) && !"null".equals(old)) {
                throw new IOException("cannot read Android's tethering offload setting");
            }
            previousOffload = old;
            command("settings", "put", "global", OFFLOAD, "1");
        }
        verifyOffload();
    }

    void attach(Set<String> downstream) throws IOException {
        if (downstream.isEmpty()) throw new IOException("Android did not report a tethering interface");
        for (String name : downstream) {
            if (!INTERFACE.matcher(name).matches() || TUN.equals(name) || "lo".equals(name)) {
                throw new IOException("invalid downstream interface");
            }
        }
        for (String family : new String[]{"-4", "-6"}) {
            String rules = command("ip", family, "rule", "show");
            if (Pattern.compile("(?m)^(?:" + LOOKUP_PRIORITY + "|" + REJECT_PRIORITY + "):").matcher(rules).find()) {
                throw new IOException("the kernel routing priorities are already in use");
            }
        }
        for (String name : downstream) {
            // Keep the reject rules if the TUN disappears during a core restart.
            addRule("-4", name, REJECT_PRIORITY, "unreachable");
            addRule("-6", name, REJECT_PRIORITY, "unreachable");
            addRule("-4", name, LOOKUP_PRIORITY, "lookup", TABLE);
            if (ipv6) addRule("-6", name, LOOKUP_PRIORITY, "lookup", TABLE);
            interfaces.add(name);
        }
        verify(downstream);
    }

    void verify(Set<String> downstream) throws IOException {
        if (!interfaces.equals(downstream)) throw new IOException("Android changed the tethering interfaces");
        verifyOffload();
        if (!hasTunRoute("-4") || (ipv6 && !hasTunRoute("-6"))) {
            throw new IOException("the tunnel route disappeared");
        }
        String v4 = command("ip", "-4", "rule", "show");
        String v6 = command("ip", "-6", "rule", "show");
        for (String[] rule : installed) {
            if (!present("-4".equals(rule[1]) ? v4 : v6, rule)) {
                throw new IOException("the kernel lost a tethering rule for " + rule[5]);
            }
        }
    }

    Set<String> downstreams() {
        return new LinkedHashSet<>(interfaces);
    }

    /** Called after Android confirms the app's downstreams are stopped, including on Binder death. */
    void release() throws IOException {
        for (int i = installed.size() - 1; i >= 0; i--) {
            String[] rule = installed.get(i);
            String current = command("ip", rule[1], "rule", "show");
            if (present(current, rule)) command(rule);
            installed.remove(i);
        }
        interfaces.clear();
        if (previousOffload != null) {
            if ("1".equals(command("settings", "get", "global", OFFLOAD))) {
                if ("null".equals(previousOffload)) command("settings", "delete", "global", OFFLOAD);
                else command("settings", "put", "global", OFFLOAD, previousOffload);
            }
            previousOffload = null;
        }
    }

    private void verifyOffload() throws IOException {
        if (!"1".equals(command("settings", "get", "global", OFFLOAD))) {
            throw new IOException("Android did not disable tethering hardware offload");
        }
    }

    private static boolean hasTunRoute(String family) throws IOException {
        try {
            String routes = command("ip", family, "route", "show", "table", TABLE);
            if (!DEFAULT_TUN.matcher(routes).find()) return false;
            for (String route : routes.split("\n")) {
                if (!DEFAULT_TUN.matcher(route).find() && !route.startsWith("blackhole default")) return false;
            }
            return true;
        } catch (IOException e) {
            if ("-4".equals(family)) throw e;
            return false;
        }
    }

    private void addRule(String family, String name, String priority, String... action) throws IOException {
        String[] args = Arrays.copyOf(new String[]{"ip", family, "rule", "add", "iif", name, "pref", priority}, 8 + action.length);
        System.arraycopy(action, 0, args, 8, action.length);
        String[] undo = args.clone();
        undo[3] = "del";
        installed.add(undo);
        command(args);
    }

    private static boolean present(String rules, String[] rule) {
        String action = rule.length == 10 ? "lookup " + TABLE : "unreachable";
        Pattern entry = Pattern.compile("(?m)^" + rule[7] + ":\\s+from all iif " + Pattern.quote(rule[5])
                + "(?: \\[detached\\])? " + action + "(?: |$)");
        return entry.matcher(rules).find();
    }

    private static String command(String... args) throws IOException {
        java.lang.Process process = new ProcessBuilder(args).redirectErrorStream(true).start();
        StringBuilder output = new StringBuilder();
        Thread reader = new Thread(() -> {
            try (BufferedReader lines = new BufferedReader(new InputStreamReader(process.getInputStream()))) {
                String line;
                while ((line = lines.readLine()) != null) {
                    if (output.length() < 256_000) output.append(line).append('\n');
                }
            } catch (IOException ignored) { }
        }, "gc-hotspot-command");
        reader.setDaemon(true);
        reader.start();
        try {
            if (!process.waitFor(3, TimeUnit.SECONDS)) throw new IOException(args[0] + " timed out");
            reader.join(500);
            if (reader.isAlive()) throw new IOException(args[0] + " did not close its output");
            String text = output.toString().trim();
            if (process.exitValue() != 0) throw new IOException(args[0] + ": " + text);
            return text;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IOException("tethering command interrupted", e);
        } finally {
            process.destroy();
        }
    }
}
