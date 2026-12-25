package io.github.that1tg.nmpflib.internal;

import java.io.IOException;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.*;
import java.util.concurrent.TimeUnit;

/** Compact default-route discovery for Windows, macOS and Linux. */
final class DefaultGatewayResolver {
    private DefaultGatewayResolver() {}

    static List<GatewayRoute> discover(int timeout) {
        String os = System.getProperty("os.name", "").toLowerCase(Locale.ENGLISH);
        List<GatewayRoute> routes = new ArrayList<GatewayRoute>();
        if (isWindows(os)) {
            routes.addAll(parseWindowsRoutes(run(new String[] {"route", "PRINT", "-4"}, timeout)));
            routes.addAll(parseWindowsIPv6Routes(run(new String[] {"route", "PRINT", "-6"}, timeout)));
        } else if (os.contains("mac") || os.contains("darwin")) {
            routes.addAll(parseMacRoute(run(new String[] {"route", "-n", "get", "default"}, timeout)));
            routes.addAll(parseMacRoute(run(new String[] {"route", "-n", "get", "-inet6", "default"}, timeout)));
        } else if (os.contains("linux")) {
            routes.addAll(parseLinuxRoutes(run(new String[] {"ip", "-4", "route", "show", "default"}, timeout)));
            routes.addAll(parseLinuxRoutes(run(new String[] {"ip", "-6", "route", "show", "default"}, timeout)));
            boolean ipv4 = false;
            for (GatewayRoute route : routes) if (route.gateway instanceof Inet4Address) {
                ipv4 = true;
                break;
            }
            if (!ipv4) routes.addAll(parseProc(readProcRoutes()));
        }
        return unique(routes);
    }

    static boolean isWindows(String os) { return os != null && os.startsWith("windows"); }

    static GatewayRoute forGateway(InetAddress gateway) { return new GatewayRoute(gateway); }

    static List<GatewayRoute> parseLinuxRoutes(String output) {
        List<GatewayRoute> result = new ArrayList<GatewayRoute>();
        if (output == null) return result;
        for (String line : output.split("\\r?\\n")) {
            String[] parts = line.trim().split("\\s+");
            if (parts.length < 3 || !"default".equals(parts[0])) continue;
            String via = null, device = null;
            for (int i = 1; i < parts.length - 1; i++) {
                if ("via".equals(parts[i])) via = parts[++i];
                else if ("dev".equals(parts[i])) device = parts[++i];
            }
            if (via != null) try {
                result.add(new GatewayRoute(address(via, device)));
            } catch (Exception ignored) {}
        }
        return result;
    }

    static List<GatewayRoute> parseWindowsRoutes(String output) {
        List<GatewayRoute> result = new ArrayList<GatewayRoute>();
        if (output == null) return result;
        for (String line : output.split("\\r?\\n")) {
            String[] parts = line.trim().split("\\s+");
            if (parts.length < 5 || !"0.0.0.0".equals(parts[0]) || !"0.0.0.0".equals(parts[1])) continue;
            try {
                result.add(new GatewayRoute(InetAddress.getByName(parts[2])));
            } catch (Exception ignored) {}
        }
        return result;
    }

    static List<GatewayRoute> parseWindowsIPv6Routes(String output) {
        List<GatewayRoute> result = new ArrayList<GatewayRoute>();
        if (output == null) return result;
        for (String line : output.split("\\r?\\n")) {
            String[] parts = line.trim().split("\\s+");
            if (parts.length < 4 || !"::/0".equals(parts[2])) continue;
            try {
                int index = Integer.parseInt(parts[0]);
                InetAddress parsed = InetAddress.getByName(parts[3]);
                if (!(parsed instanceof Inet6Address) || parsed.isAnyLocalAddress()
                        || parsed.isMulticastAddress()) continue;
                result.add(new GatewayRoute(Inet6Address.getByAddress(null, parsed.getAddress(), index)));
            } catch (Exception ignored) {}
        }
        return result;
    }

    static List<GatewayRoute> parseMacRoute(String output) {
        List<GatewayRoute> result = new ArrayList<GatewayRoute>();
        if (output == null) return result;
        String gateway = null, device = null;
        for (String line : output.split("\\r?\\n")) {
            String value = line.trim();
            if (value.startsWith("gateway:")) gateway = value.substring(8).trim();
            else if (value.startsWith("interface:")) device = value.substring(10).trim();
        }
        if (gateway != null) try {
            result.add(new GatewayRoute(address(gateway, device)));
        } catch (Exception ignored) {}
        return result;
    }

    private static List<GatewayRoute> parseProc(String output) {
        List<GatewayRoute> result = new ArrayList<GatewayRoute>();
        if (output == null) return result;
        String[] lines = output.split("\\r?\\n");
        for (int i = 1; i < lines.length; i++) {
            String[] parts = lines[i].trim().split("\\s+");
            if (parts.length < 8 || !"00000000".equals(parts[1])) continue;
            try {
                if ((Long.parseLong(parts[3], 16) & 1) == 0 || parts[2].length() != 8) continue;
                String hex = parts[2];
                InetAddress gateway = InetAddress.getByAddress(new byte[] {
                    (byte)Integer.parseInt(hex.substring(6, 8), 16),
                    (byte)Integer.parseInt(hex.substring(4, 6), 16),
                    (byte)Integer.parseInt(hex.substring(2, 4), 16),
                    (byte)Integer.parseInt(hex.substring(0, 2), 16)});
                result.add(new GatewayRoute(gateway));
            } catch (Exception ignored) {}
        }
        return result;
    }

    private static String readProcRoutes() {
        try {
            return new String(Files.readAllBytes(Paths.get("/proc/net/route")), StandardCharsets.US_ASCII);
        } catch (IOException e) {
            return "";
        }
    }

    private static InetAddress address(String value, String device) throws Exception {
        InetAddress parsed = InetAddress.getByName(value);
        if (parsed instanceof Inet6Address && parsed.isLinkLocalAddress() && device != null) {
            NetworkInterface network = NetworkInterface.getByName(device);
            if (network != null)
                return Inet6Address.getByAddress(null, parsed.getAddress(), network);
        }
        return parsed;
    }

    private static List<GatewayRoute> unique(List<GatewayRoute> routes) {
        Map<String, GatewayRoute> result = new LinkedHashMap<String, GatewayRoute>();
        for (GatewayRoute route : routes) result.putIfAbsent(route.gateway.getHostAddress(), route);
        return new ArrayList<GatewayRoute>(result.values());
    }

    static String run(String[] command, int timeout) {
        Process process = null;
        java.nio.file.Path output = null;
        try {
            if (Thread.currentThread().isInterrupted()) return "";
            output = Files.createTempFile("nmpf-route-", ".txt");
            process = new ProcessBuilder(command).redirectErrorStream(true).redirectOutput(output.toFile()).start();
            if (!process.waitFor(timeout, TimeUnit.MILLISECONDS)) {
                process.destroyForcibly();
                process.waitFor(250, TimeUnit.MILLISECONDS);
                return "";
            }
            if (Files.size(output) > 1048576L) return "";
            return new String(Files.readAllBytes(output), StandardCharsets.UTF_8);
        } catch (InterruptedException e) {
            if (process != null) {
                process.destroyForcibly();
                try { process.waitFor(250, TimeUnit.MILLISECONDS); }
                catch (InterruptedException ignored) {}
            }
            Thread.currentThread().interrupt();
            return "";
        } catch (Exception e) {
            if (process != null) process.destroyForcibly();
            return "";
        } finally {
            if (output != null) try { Files.deleteIfExists(output); }
            catch (IOException ignored) {}
        }
    }

    static final class GatewayRoute {
        final InetAddress gateway;
        GatewayRoute(InetAddress gateway) { this.gateway = gateway; }
    }
}
