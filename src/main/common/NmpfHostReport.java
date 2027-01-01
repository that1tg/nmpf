package io.github.that1tg.nmpf.core;

import io.github.that1tg.nmpflib.TransportProtocol;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.net.DatagramSocket;
import java.net.HttpURLConnection;
import java.net.Inet6Address;
import java.net.InetAddress;
import java.net.URL;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.logging.Logger;

/** Reports router mapping results and independently probes public Minecraft endpoints. */
final class NmpfHostReport {
    private static final Pattern ONLINE = Pattern.compile("\\\"online\\\"\\s*:\\s*(true|false)");
    private static final long MIN_PROBE_INTERVAL_MS = 250L;
    private static final ExecutorService CHAT_DELIVERY = Executors.newSingleThreadExecutor(task -> {
        Thread thread = new Thread(task, "NMPF-Chat-Delivery");
        thread.setDaemon(true);
        return thread;
    });

    private NmpfHostReport() {}

    static final class PortStatus {
        final NmpfRuntime.PortAttempt attempt;
        final String state;
        final boolean cached;
        final String detail;

        PortStatus(NmpfRuntime.PortAttempt attempt, String state, boolean cached) {
            this(attempt, state, cached, "");
        }

        PortStatus(NmpfRuntime.PortAttempt attempt, String state, boolean cached, String detail) {
            this.attempt = attempt;
            this.state = state;
            this.cached = cached;
            this.detail = detail == null ? "" : detail;
        }
    }

    private static final class ProbeResult {
        final String state;
        final boolean cached;
        final String detail;
        ProbeResult(String state, boolean cached, String detail) {
            this.state = state;
            this.cached = cached;
            this.detail = detail == null ? "" : detail;
        }
    }

    static void publishStarting(Object server, Logger log) {
        publishLines(server, java.util.Collections.singletonList(
                "[NMPF] Starting port mapping and listener checks..."), log);
    }

    static void publishLoading(Object server, List<String> targets, Logger log) {
        publishLines(server, formatLoading(targets), log, true);
    }

    static List<String> formatLoading(List<String> targets) {
        String line = "[NMPF] State Loading...";
        if (targets == null || targets.isEmpty())
            line += " No ports are configured.";
        else
            line += " Preparing to open: " + joinSimple(targets) + ".";
        return java.util.Collections.singletonList(line);
    }

    static void publishMappingDetails(Object server, List<NmpfRuntime.PortAttempt> attempts, Logger log) {
        publishLines(server, formatMappingDetails(attempts), log);
    }

    static List<String> formatMappingDetails(List<NmpfRuntime.PortAttempt> attempts) {
        List<String> lines = new ArrayList<String>();
        if (attempts == null || attempts.isEmpty()) return lines;
        final int maxLength = 300;
        String normalPrefix = "[NMPF] Protocol attempts: ";
        String continuedPrefix = "[NMPF] Protocol attempts continued: ";
        String currentPrefix = normalPrefix;
        StringBuilder line = new StringBuilder(currentPrefix);
        for (NmpfRuntime.PortAttempt attempt : attempts) {
            String trace = attempt.mappingTrace == null || attempt.mappingTrace.isEmpty()
                    ? "not attempted" : attempt.mappingTrace;
            String entry = attempt.mappingLabel() + ": " + trace;
            int extra = entry.length() + (line.length() == currentPrefix.length() ? 0 : 2);
            if (line.length() > currentPrefix.length() && line.length() + extra > maxLength) {
                lines.add(line.append('.').toString());
                currentPrefix = continuedPrefix;
                line = new StringBuilder(currentPrefix);
                extra = entry.length();
            }
            if (line.length() > currentPrefix.length()) line.append(", ");
            line.append(entry);
        }
        if (line.length() > currentPrefix.length()) lines.add(line.append('.').toString());
        return lines;
    }

    static void publishProgress(Object server, String line, Logger log) {
        publishLines(server, java.util.Collections.singletonList(line), log);
    }

    static void publishOpening(Object server, List<NmpfRuntime.PortAttempt> attempts, Logger log) {
        String summary = formatPortSummary(attempts);
        if (summary.endsWith(".")) summary = summary.substring(0, summary.length() - 1);
        publishLines(server, java.util.Collections.singletonList(summary + "; State Ready."), log);
    }

    static void publishChecking(Object server, List<NmpfRuntime.PortAttempt> attempts, Logger log) {
        List<String> labels = new ArrayList<String>();
        for (NmpfRuntime.PortAttempt attempt : filterGameEndpoints(attempts))
            labels.add(attempt.displayLabel());
        if (!labels.isEmpty())
            publishLines(server, java.util.Collections.singletonList(
                    "[NMPF] Checking external reachability through mcstatus.io: " + joinSimple(labels) + "."), log);
    }

    static String colorizeForChat(String line) {
        String value = line == null ? "" : line;
        if (value.startsWith("[NMPF] "))
            value = "\u00a78[\u00a7bNMPF\u00a78] \u00a77" + value.substring(7);
        else if (value.startsWith("Listen port:"))
            value = "\u00a7bListen port\u00a78:" + value.substring(12);
        return value.replace("PASSED", "\u00a7aPASSED\u00a77")
                .replace("FAILED", "\u00a7cFAILED\u00a77")
                .replace("UNVERIFIED", "\u00a7eUNVERIFIED\u00a77")
                .replace("State Loading...", "State \u00a76Loading...\u00a77")
                .replace("State Ready.", "State \u00a7aReady.\u00a77")
                .replace("OPENED", "\u00a7aOPENED\u00a77")
                .replace("Joinable addresses:", "\u00a7bJoinable addresses:\u00a77")
                .replace("WAN STATE:", "\u00a7bWAN status:\u00a77")
                .replace("LAN: ", "LAN: \u00a7a")
                .replace("WAN: ", "WAN: \u00a7a")
                .replace(" (click to copy)", "\u00a77 (click to copy)");
    }

    static void configureMotd(Object server, int port, String motdText, Logger log) {
        if (server == null || port < 1 || port > 65535) return;
        String configuredMotd = motdText == null || motdText.trim().isEmpty()
                ? "\u00a7bThis instance uses NMPF" : motdText;
        List<Object> motdTargets = new ArrayList<Object>();
        motdTargets.add(server);
        Object platformServer = invokeOptional(server, "getServer");
        if (platformServer != null && platformServer != server) motdTargets.add(platformServer);
        Object minecraftServer = platformServer == null ? null : invokeOptional(platformServer, "getServer");
        if (minecraftServer != null && !motdTargets.contains(minecraftServer)) motdTargets.add(minecraftServer);
        try {
            Object motdTarget = null;
            boolean motdApplied = false;
            for (Object candidate : motdTargets) {
                for (Method method : candidate.getClass().getMethods()) {
                if (!(method.getName().equals("setMotd") || method.getName().equals("setMOTD")
                        || method.getName().equals("setServerMotd") || method.getName().equals("setServerMOTD")
                        || method.getName().equals("method_3834"))
                        || method.getParameterTypes().length != 1
                        || method.getParameterTypes()[0] != String.class) continue;
                    method.invoke(candidate, configuredMotd);
                    motdTarget = candidate;
                    motdApplied = true;
                    break;
                }
                if (motdApplied) break;
                Field motd = findField(candidate.getClass(),
                        "motd", "field_4564", "serverMotd", "serverMOTD", "motdText");
                if (motd != null) {
                    motd.setAccessible(true);
                    motd.set(candidate, configuredMotd);
                    motdTarget = candidate;
                    motdApplied = true;
                    break;
                }
            }
            if (!motdApplied) {
                publishProgress(server,
                        "[NMPF] MOTD could not be updated through this server's API.", log);
                return;
            }
            invokeOptional(motdTarget, "invalidateStatus", "method_3856", "forcePlayerSampleUpdate");
            Object metadata = invokeOptional(motdTarget, "getStatus", "method_3765", "getServerMetadata");
            if (metadata != null) {
                Object replacement = withMotdDescription(metadata, configuredMotd);
                Field status = findField(motdTarget.getClass(), "status", "field_4593", "metadata");
                if (replacement != null && status != null) {
                    status.setAccessible(true);
                    status.set(motdTarget, replacement);
                }
            }
            replaceLanPinger(motdTarget, port, configuredMotd);
            publishProgress(server,
                    "[NMPF] Server-list MOTD and LAN announcement updated.", log);
        } catch (Exception error) {
            publishProgress(server,
                    "[NMPF] MOTD update failed: " + error.getClass().getSimpleName() + ".", log);
        }
    }

    private static Object withMotdDescription(Object metadata, String motd) {
        try {
            Method description = findMethod(metadata.getClass(), "description", "comp_1273", "getDescription");
            Method players = findMethod(metadata.getClass(), "players", "comp_1274");
            Method version = findMethod(metadata.getClass(), "version", "comp_1275");
            Method favicon = findMethod(metadata.getClass(), "favicon", "comp_1276");
            Method secure = findMethod(metadata.getClass(), "enforcesSecureChat", "comp_1277");
            if (description == null || players == null || version == null || favicon == null || secure == null)
                return null;
            Object styled = legacyText(description.getReturnType(), motd);
            Object oldPlayers = players.invoke(metadata);
            Object oldVersion = version.invoke(metadata);
            Object oldFavicon = favicon.invoke(metadata);
            Object secureChat = secure.invoke(metadata);
            for (Constructor<?> constructor : metadata.getClass().getConstructors()) {
                Class<?>[] types = constructor.getParameterTypes();
                if (types.length == 5 && types[0].isInstance(styled)
                        && types[1].isInstance(oldPlayers) && types[2].isInstance(oldVersion)
                        && types[3].isInstance(oldFavicon) && types[4] == boolean.class) {
                    return constructor.newInstance(styled, oldPlayers, oldVersion, oldFavicon,
                            Boolean.TRUE.equals(secureChat));
                }
            }
        } catch (Exception ignored) {}
        return null;
    }

    private static void replaceLanPinger(Object server, int port, String motd) {
        String name = server.getClass().getName();
        if (!name.contains("IntegratedServer") && !name.endsWith(".class_1132")) return;
        try {
            Field field = findField(server.getClass(), "lanPinger", "field_5519");
            if (field == null || !Thread.class.isAssignableFrom(field.getType())) return;
            field.setAccessible(true);
            Object old = field.get(server);
            if (old instanceof Thread) ((Thread) old).interrupt();
            Constructor<?> constructor = field.getType().getConstructor(String.class, String.class);
            Thread pinger = (Thread) constructor.newInstance(motd, Integer.toString(port));
            pinger.setName("NMPF-LAN-MOTD");
            pinger.setDaemon(true);
            field.set(server, pinger);
            pinger.start();
        } catch (Exception ignored) {}
    }

    private static Field findField(Class<?> type, String... names) {
        for (Class<?> current = type; current != null; current = current.getSuperclass())
            for (String name : names) try { return current.getDeclaredField(name); }
            catch (NoSuchFieldException ignored) {}
        return null;
    }

    private static Method findMethod(Class<?> type, String... names) {
        for (String name : names) try { return type.getMethod(name); }
        catch (NoSuchMethodException ignored) {}
        return null;
    }

    private static Object invokeOptional(Object target, String... names) {
        Method method = findMethod(target.getClass(), names);
        if (method == null) return null;
        try { return method.invoke(target); }
        catch (Exception ignored) { return null; }
    }

    private static Object legacyText(Class<?> type, String value) throws Exception {
        Object root = literal(type, "");
        List<Object> formats = new ArrayList<Object>();
        StringBuilder segment = new StringBuilder();
        for (int i = 0; i < value.length(); i++) {
            char current = value.charAt(i);
            if (current == '\u00a7' && i + 1 < value.length()) {
                appendStyled(root, type, segment.toString(), formats);
                segment.setLength(0);
                char code = Character.toLowerCase(value.charAt(++i));
                Object format = formatting(type.getClassLoader(), code);
                if (format == null) continue;
                if (code == 'r') formats.clear();
                else {
                    if (isColorCode(code)) formats.clear();
                    formats.add(format);
                }
            } else segment.append(current);
        }
        appendStyled(root, type, segment.toString(), formats);
        return root;
    }

    private static boolean isColorCode(char code) {
        return "0123456789abcdef".indexOf(code) >= 0;
    }

    private static Object formatting(ClassLoader loader, char code) {
        String name = null;
        switch (code) {
            case '0': name = "BLACK"; break;
            case '1': name = "DARK_BLUE"; break;
            case '2': name = "DARK_GREEN"; break;
            case '3': name = "DARK_AQUA"; break;
            case '4': name = "DARK_RED"; break;
            case '5': name = "DARK_PURPLE"; break;
            case '6': name = "GOLD"; break;
            case '7': name = "GRAY"; break;
            case '8': name = "DARK_GRAY"; break;
            case '9': name = "BLUE"; break;
            case 'a': name = "GREEN"; break;
            case 'b': name = "AQUA"; break;
            case 'c': name = "RED"; break;
            case 'd': name = "LIGHT_PURPLE"; break;
            case 'e': name = "YELLOW"; break;
            case 'f': name = "WHITE"; break;
            case 'k': name = "OBFUSCATED"; break;
            case 'l': name = "BOLD"; break;
            case 'm': name = "STRIKETHROUGH"; break;
            case 'n': name = "UNDERLINE"; break;
            case 'o': name = "ITALIC"; break;
            case 'r': name = "RESET"; break;
            default: return null;
        }
        String[] classes = {"net.minecraft.ChatFormatting", "net.minecraft.util.Formatting",
                "net.minecraft.util.EnumChatFormatting", "net.minecraft.class_124"};
        for (String className : classes) try {
            Class<?> formatType = Class.forName(className, false, loader);
            if (!formatType.isEnum()) continue;
            for (Object constant : formatType.getEnumConstants())
                if (name.equals(((Enum<?>) constant).name())) return constant;
        } catch (Exception ignored) {}
        return null;
    }

    private static void appendStyled(Object root, Class<?> type, String value, List<Object> formats) throws Exception {
        if (value.isEmpty()) return;
        Object part = literal(type, value);
        for (Object format : formats) {
            boolean applied = false;
            for (String method : new String[] {"formatted", "withStyle", "method_27692", "func_150255_a"}) {
                try {
                    Object updated = part.getClass().getMethod(method, format.getClass()).invoke(part, format);
                    if (updated != null) part = updated;
                    applied = true;
                    break;
                } catch (NoSuchMethodException ignored) {}
            }
            if (!applied) break;
        }
        for (Method method : root.getClass().getMethods()) {
            String name = method.getName();
            if (!(name.equals("append") || name.equals("appendSibling") || name.equals("method_10852"))
                    || method.getParameterTypes().length != 1
                    || !method.getParameterTypes()[0].isInstance(part)) continue;
            method.invoke(root, part);
            return;
        }
    }

    static List<NmpfRuntime.PortAttempt> filterGameEndpoints(List<NmpfRuntime.PortAttempt> attempts) {
        List<NmpfRuntime.PortAttempt> targets = new ArrayList<NmpfRuntime.PortAttempt>();
        for (NmpfRuntime.PortAttempt attempt : attempts)
            if (attempt.isGameEndpoint()) targets.add(attempt);
        return targets;
    }

    static List<PortStatus> verify(List<NmpfRuntime.PortAttempt> attempts) {
        List<PortStatus> statuses = new ArrayList<PortStatus>();
        long lastRequest = 0L;
        for (NmpfRuntime.PortAttempt attempt : filterGameEndpoints(attempts)) {
            if (!attempt.isOpened()) {
                statuses.add(new PortStatus(attempt, "FAILED", false,
                        attempt.failure == null ? "no mapping result" : "mapping/listener failed: " + attempt.failure));
                continue;
            }
            if (Thread.currentThread().isInterrupted()) {
                statuses.add(new PortStatus(attempt, "UNVERIFIED", false, "reachability request interrupted"));
                continue;
            }
            long now = System.currentTimeMillis();
            if (lastRequest != 0L) {
                long wait = MIN_PROBE_INTERVAL_MS - (now - lastRequest);
                if (wait > 0L) {
                    try {
                        Thread.sleep(wait);
                    } catch (InterruptedException interrupted) {
                        Thread.currentThread().interrupt();
                        statuses.add(new PortStatus(attempt, "UNVERIFIED", false, "interrupted while waiting to probe"));
                        continue;
                    }
                }
            }
            lastRequest = System.currentTimeMillis();
            ProbeResult result = probe(attempt);
            statuses.add(new PortStatus(attempt, result.state, result.cached, result.detail));
        }
        return statuses;
    }

    static void publishFinal(Object server, List<PortStatus> statuses, boolean hideWanIp, Logger log) {
        String summary = formatWanState(statuses);
        if (summary.endsWith(".")) summary = summary.substring(0, summary.length() - 1);
        int listenPort = 25565;
        try { listenPort = Integer.parseInt(NmpfRuntime.javaPortOption); } catch (Exception ignored) {}
        String lanHost = localAddress();
        if (lanHost.indexOf(':') >= 0 && !lanHost.startsWith("[")) lanHost = "[" + lanHost + "]";
        StringBuilder line = new StringBuilder(summary)
                .append("; Joinable addresses: LAN ").append(lanHost).append(':').append(listenPort);
        if (hideWanIp) {
            line.append("; WAN hidden");
        } else {
            String javaAddress = null;
            for (PortStatus status : statuses) {
                if (!"PASSED".equals(status.state) || !status.attempt.isOpened()
                        || status.attempt.endpoint != NmpfRuntime.PortAttempt.Endpoint.JAVA) continue;
                NmpfRuntime.MappedPort mapped = status.attempt.mapping;
                InetAddress address = mapped.result.getExternalAddress();
                if (address == null || address.isAnyLocalAddress()) continue;
                javaAddress = formatAddress(address, mapped.result.getExternalPort(), TransportProtocol.TCP);
            }
            line.append("; WAN ").append(javaAddress == null ? "No public address verified" : javaAddress);
        }
        publishLines(server, java.util.Collections.singletonList(line.append('.').toString()), log);
    }

    static String formatPortSummary(List<NmpfRuntime.PortAttempt> attempts) {
        List<String> opened = new ArrayList<String>();
        List<String> failed = new ArrayList<String>();
        for (NmpfRuntime.PortAttempt attempt : attempts) {
            if (attempt.isOpened()) opened.add(attempt.displayLabel());
            else failed.add(attempt.displayLabel());
        }
        if (opened.isEmpty() && failed.isEmpty()) return "[NMPF] Ports: no ports configured.";
        StringBuilder out = new StringBuilder("[NMPF] Ports: ");
        if (opened.isEmpty()) {
            out.append("no ports were opened");
        } else {
            out.append(joinSimple(opened));
            out.append(opened.size() == 1 ? " was opened" : " were opened");
        }
        if (!failed.isEmpty()) out.append("; failed: ").append(joinSimple(failed));
        out.append('.');
        return out.toString();
    }

    static String formatWanState(List<PortStatus> statuses) {
        if (statuses.isEmpty()) return "[NMPF] WAN STATE: No configured listen port to check.";
        List<String> passed = new ArrayList<String>();
        List<String> failed = new ArrayList<String>();
        List<String> unverified = new ArrayList<String>();
        for (PortStatus status : statuses) {
            String value = status.attempt.displayLabel();
            if (status.cached) value += " (cached)";
            if ("PASSED".equals(status.state)) passed.add(value);
            else if ("FAILED".equals(status.state)) failed.add(value);
            else unverified.add(value);
        }
        List<String> groups = new ArrayList<String>();
        if (!passed.isEmpty()) groups.add("Ports: " + joinSimple(passed) + " PASSED");
        if (!failed.isEmpty()) groups.add("Ports: " + joinSimple(failed) + " FAILED");
        if (!unverified.isEmpty()) groups.add("Ports: " + joinSimple(unverified) + " UNVERIFIED");
        StringBuilder out = new StringBuilder("[NMPF] WAN STATE: ");
        for (int i = 0; i < groups.size(); i++) {
            if (i > 0) out.append(" and ");
            out.append(groups.get(i));
        }
        return out.append('.').toString();
    }

    static String formatAddress(InetAddress address, int port, TransportProtocol protocol) {
        if (address == null || port < 1 || port > 65535 || protocol == null) return null;
        String host = address.getHostAddress();
        int zone = host.indexOf('%');
        if (zone >= 0) host = host.substring(0, zone);
        if (address instanceof Inet6Address) host = "[" + host + "]";
        return host + ":" + port;
    }

    private static String addressLine(String label, String address) {
        return "[NMPF] " + label + ": " + (address == null ? "No public address verified" : address + " (click to copy)");
    }

    private static String joinSimple(List<String> values) {
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < values.size(); i++) {
            if (i > 0) out.append(", ");
            out.append(values.get(i));
        }
        return out.toString();
    }

    private static String joinWithAnd(List<String> values) {
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < values.size(); i++) {
            if (i > 0) out.append(i == values.size() - 1 ? " and " : ", ");
            out.append(values.get(i));
        }
        return out.toString();
    }

    private static ProbeResult probe(NmpfRuntime.PortAttempt attempt) {
        NmpfRuntime.MappedPort mapped = attempt.mapping;
        InetAddress external = mapped.result.getExternalAddress();
        if (external == null || external.isAnyLocalAddress())
            return new ProbeResult("UNVERIFIED", false, "router did not return a public external address");
        HttpURLConnection connection = null;
        long started = System.currentTimeMillis();
        try {
            String host = external.getHostAddress();
            int zone = host.indexOf('%');
            if (zone >= 0) host = host.substring(0, zone);
            if (external instanceof Inet6Address) host = "[" + host + "]";
            String edition = "java";
            String query = "?query=false&timeout=3";
            URL url = new URL("https://api.mcstatus.io/v2/status/" + edition + "/"
                    + host + ":" + mapped.result.getExternalPort() + query);
            connection = (HttpURLConnection) url.openConnection();
            connection.setRequestMethod("GET");
            connection.setInstanceFollowRedirects(false);
            connection.setConnectTimeout(5000);
            connection.setReadTimeout(5000);
            connection.setRequestProperty("Accept", "application/json");
            connection.setRequestProperty("User-Agent", "NMPF-WAN-Status/1.0");
            connection.setRequestProperty("Connection", "close");
            int response = connection.getResponseCode();
            if (response != 200) {
                String body = readProbeBody(connection.getErrorStream());
                return new ProbeResult("UNVERIFIED", false, "mcstatus.io HTTP " + response
                        + (body.isEmpty() ? "" : ": " + body) + " after "
                        + (System.currentTimeMillis() - started) + " ms");
            }
            String body = readProbeBody(connection.getInputStream());
            Matcher matcher = ONLINE.matcher(body);
            if (!matcher.find())
                return new ProbeResult("UNVERIFIED", false, "mcstatus.io HTTP 200 response had no online field"
                        + " after " + (System.currentTimeMillis() - started) + " ms");
            String cacheHeader = connection.getHeaderField("X-Cache-Hit");
            boolean cached = "true".equalsIgnoreCase(cacheHeader)
                    || "1".equals(cacheHeader) || "hit".equalsIgnoreCase(cacheHeader);
            boolean online = Boolean.parseBoolean(matcher.group(1));
            return new ProbeResult(online ? "PASSED" : "FAILED", cached,
                    "mcstatus.io HTTP 200 online=" + online + " after "
                            + (System.currentTimeMillis() - started) + " ms");
        } catch (Exception unavailable) {
            String detail = unavailable.getClass().getSimpleName();
            if (unavailable.getMessage() != null && !unavailable.getMessage().isEmpty())
                detail += ": " + unavailable.getMessage();
            return new ProbeResult("UNVERIFIED", false, "mcstatus.io request failed: " + detail
                    + " after " + (System.currentTimeMillis() - started) + " ms");
        } finally {
            if (connection != null) connection.disconnect();
        }
    }

    private static String readProbeBody(InputStream input) {
        if (input == null) return "";
        try (InputStream in = input; ByteArrayOutputStream output = new ByteArrayOutputStream()) {
            byte[] buffer = new byte[1024];
            int count, total = 0;
            while ((count = in.read(buffer)) != -1 && total < 8192) {
                int allowed = Math.min(count, 8192 - total);
                output.write(buffer, 0, allowed);
                total += allowed;
            }
            String value = new String(output.toByteArray(), "UTF-8").trim();
            return value.length() > 180 ? value.substring(0, 180) : value;
        } catch (Exception ignored) {
            return "";
        }
    }



    private static void publishLines(final Object server, final List<String> lines, final Logger log) {
        publishLines(server, lines, log, false);
    }

    private static void publishLines(final Object server, final List<String> lines,
                                     final Logger log, boolean waitForDelivery) {
        String name = server == null ? "" : server.getClass().getName();
        boolean integrated = name.contains("IntegratedServer") || name.endsWith(".class_1132");
        boolean minecraftDedicated = !integrated && server != null
                && invokeOptional(server, "getPlayerList", "getPlayerManager", "method_3760") != null;
        if (!integrated && !minecraftDedicated) {
            for (String line : lines) {
                if (!broadcastBukkit(server, line, log, waitForDelivery)) log.info(line);
            }
            return;
        }
        final CountDownLatch delivered = waitForDelivery ? new CountDownLatch(1) : null;
        try {
            CHAT_DELIVERY.execute(() -> {
                try {
                    for (String line : lines) {
                        FutureTask<Void> task = new FutureTask<Void>(() -> {
                            sendOneLine(server, line, log);
                            return null;
                        });
                        try {
                            server.getClass().getMethod("execute", Runnable.class).invoke(server, task);
                            task.get(3, TimeUnit.SECONDS);
                        } catch (Exception error) {
                            log.warning("NMPF could not schedule a chat line: " + error.getMessage());
                        }
                        try { Thread.sleep(350L); }
                        catch (InterruptedException interrupted) {
                            Thread.currentThread().interrupt();
                            return;
                        }
                    }
                } finally {
                    if (delivered != null) delivered.countDown();
                }
            });
            if (waitForDelivery && !delivered.await(8, TimeUnit.SECONDS))
                log.warning("NMPF loading messages were queued but not confirmed in chat before mapping started.");
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        } catch (RuntimeException error) {
            log.warning("NMPF chat delivery queue is unavailable: " + error.getMessage());
        }
    }

    private static boolean broadcastBukkit(Object plugin, String line, Logger log,
                                           boolean waitForDelivery) {
        if (plugin == null) return false;
        Object server = invokeOptional(plugin, "getServer");
        if (server == null) return false;
        final CountDownLatch delivered = waitForDelivery ? new CountDownLatch(1) : null;
        Runnable task = () -> {
            try {
                server.getClass().getMethod("broadcastMessage", String.class)
                        .invoke(server, colorizeForChat(line));
                log.info("NMPF delivered chat line: " + line);
            } catch (Exception error) {
                log.warning("NMPF Bukkit chat delivery failed: " + error.getMessage());
            } finally {
                if (delivered != null) delivered.countDown();
            }
        };
        Object scheduler = invokeOptional(server, "getScheduler");
        boolean scheduled = false;
        if (scheduler != null) {
            for (Method method : scheduler.getClass().getMethods()) {
                Class<?>[] types = method.getParameterTypes();
                if (!"runTask".equals(method.getName()) || types.length != 2
                        || !types[0].isInstance(plugin) || types[1] != Runnable.class) continue;
                try {
                    method.invoke(scheduler, plugin, task);
                    scheduled = true;
                    break;
                } catch (Exception error) {
                    log.warning("NMPF could not schedule Bukkit chat delivery: " + error.getMessage());
                }
            }
        }
        if (!scheduled) return false;
        if (waitForDelivery && delivered != null) try {
            if (!delivered.await(5, TimeUnit.SECONDS))
                log.warning("NMPF Bukkit loading messages were scheduled but not confirmed before mapping started.");
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        }
        return true;
    }

    private static void sendOneLine(Object server, String line, Logger log) {
        try {
            Object manager = call(server, "getPlayerList", "getPlayerManager", "method_3760");
            Object players = call(manager, "getPlayers", "method_14571", "getPlayerList");
            if (!(players instanceof Collection) || ((Collection<?>) players).isEmpty()) {
                log.warning("NMPF could not send a chat line because the integrated-server host is offline.");
                return;
            }
            Class<?> componentType = textType();
            Object message;
            try { message = legacyText(componentType, colorizeForChat(line)); }
            catch (Exception unsupportedFormatting) { message = literal(componentType, colorizeForChat(line)); }
            String plain = line.replaceAll("\\u00a7.", "");
            String copyValue = null;
            for (String prefix : new String[] {"[NMPF] LAN: ", "[NMPF] WAN: "}) {
                if (plain.startsWith(prefix)) {
                    copyValue = plain.substring(prefix.length()).replace(" (click to copy)", "").trim();
                    if (copyValue.startsWith("No public address")) copyValue = null;
                    break;
                }
            }
            if (copyValue != null && !copyValue.isEmpty()) {
                Object clickable = withCopyToClipboard(componentType, message, copyValue);
                if (clickable != null) message = clickable;
            }
            int delivered = 0;
            for (Object player : (Collection<?>) players) {
                try {
                    sendChat(player, componentType, message);
                    delivered++;
                } catch (Exception playerError) {
                    log.warning("NMPF could not deliver a chat line to one player: " + playerError.getMessage());
                }
            }
            if (delivered > 0) log.info("NMPF delivered chat line to " + delivered + " player(s): " + plain);
        } catch (Exception error) {
            log.warning("NMPF could not send a chat line: " + error.getMessage());
        }
    }

    private static Class<?> textType() throws ClassNotFoundException {
        String[] names = {
                "net.minecraft.network.chat.Component",
                "net.minecraft.class_2561",
                "net.minecraft.text.Text",
                "net.minecraft.util.IChatComponent"
        };
        ClassLoader loader = NmpfHostReport.class.getClassLoader();
        for (String name : names) try {
            return Class.forName(name, false, loader);
        } catch (ClassNotFoundException ignored) {}
        throw new ClassNotFoundException("Minecraft chat text component type");
    }

    private static Object literal(Class<?> type, String value) throws Exception {
        for (String method : new String[] {
                "literal", "of", "method_30163", "method_43470", "method_10851"
        }) try {
            return type.getMethod(method, String.class).invoke(null, value);
        } catch (NoSuchMethodException ignored) {}
        if ("net.minecraft.util.IChatComponent".equals(type.getName())) {
            Class<?> legacy = Class.forName("net.minecraft.util.ChatComponentText");
            Constructor<?> constructor = legacy.getConstructor(String.class);
            return constructor.newInstance(value);
        }
        throw new NoSuchMethodException("Minecraft text literal factory");
    }

    private static void sendChat(Object player, Class<?> type, Object text) throws Exception {
        Exception last = null;
        for (String method : new String[] {
                "sendSystemMessage", "sendMessage", "addChatMessage", "method_7353"
        }) {
            for (Class<?>[] signature : new Class<?>[][] {
                    {type}, {type, boolean.class}, {type, UUID.class}
            }) {
                try {
                    Object[] args = signature.length == 1 ? new Object[] {text}
                            : new Object[] {text, signature[1] == boolean.class ? false : null};
                    player.getClass().getMethod(method, signature).invoke(player, args);
                    return;
                } catch (NoSuchMethodException ignored) {
                } catch (Exception error) {
                    last = error;
                }
            }
        }
        if (last != null) throw last;
        throw new NoSuchMethodException("Minecraft player chat API");
    }

    private static Object withCopyToClipboard(Class<?> textType, Object text, String value) {
        String pkg = textType.getPackage() == null ? "" : textType.getPackage().getName();
        String[] clickNames = {
                pkg + ".ClickEvent",
                "net.minecraft.class_2558",
                "net.minecraft.network.chat.ClickEvent"
        };
        ClassLoader loader = textType.getClassLoader();
        for (String clickName : clickNames) try {
            Class<?> clickType = Class.forName(clickName, false, loader);
            Object event = createCopyEvent(clickType, value, loader);
            if (event == null) continue;
            Object style = invokeNoArgs(text, "getStyle", "getChatStyle", "method_10866");
            if (style == null) continue;
            Object updated = invokeOneArg(style, event,
                    "withClickEvent", "setClickEvent", "setChatClickEvent", "method_10958");
            if (updated == null) continue;
            if (updated == style) return text;
            Object styledText = invokeOneArg(text, updated,
                    "withStyle", "setStyle", "setChatStyle", "method_10862");
            if (styledText != null) return styledText;
        } catch (Exception ignored) {}
        return null;
    }

    private static Object createCopyEvent(Class<?> clickType, String value, ClassLoader loader) {
        for (String nested : new String[] {"$CopyToClipboard", "$class_10606"}) try {
            Class<?> record = Class.forName(clickType.getName() + nested, false, loader);
            return record.getConstructor(String.class).newInstance(value);
        } catch (Exception ignored) {}
        for (String nested : new String[] {"$Action", "$class_2559"}) try {
            Class<?> actionType = Class.forName(clickType.getName() + nested, false, loader);
            Object action = null;
            try { action = actionType.getField("COPY_TO_CLIPBOARD").get(null); }
            catch (Exception ignored) {
                try { action = actionType.getField("field_21462").get(null); }
                catch (Exception unavailable) {}
            }
            if (action == null && actionType.isEnum()) {
                Object[] constants = actionType.getEnumConstants();
                if (constants != null) for (Object candidate : constants)
                    if ("COPY_TO_CLIPBOARD".equals(String.valueOf(candidate))) action = candidate;
            }
            if (action == null) continue;
            return clickType.getConstructor(actionType, String.class).newInstance(action, value);
        } catch (Exception ignored) {}
        return null;
    }

    private static Object invokeOneArg(Object target, Object argument, String... names) {
        for (Method method : target.getClass().getMethods()) {
            boolean match = false;
            for (String name : names) if (name.equals(method.getName())) match = true;
            if (!match || method.getParameterTypes().length != 1
                    || !method.getParameterTypes()[0].isInstance(argument)) continue;
            try {
                Object result = method.invoke(target, argument);
                return result == null ? target : result;
            } catch (Exception ignored) {}
        }
        return null;
    }

    private static Object invokeNoArgs(Object target, String... names) {
        for (String name : names) try {
            return target.getClass().getMethod(name).invoke(target);
        } catch (Exception ignored) {}
        return null;
    }

    private static Object call(Object target, String... names) throws Exception {
        for (String name : names) try {
            return target.getClass().getMethod(name).invoke(target);
        } catch (NoSuchMethodException ignored) {}
        throw new NoSuchMethodException(names[0]);
    }

    private static String localAddress() {
        try (DatagramSocket socket = new DatagramSocket()) {
            socket.connect(InetAddress.getByName("1.1.1.1"), 53);
            return socket.getLocalAddress().getHostAddress();
        } catch (Exception ignored) {
            return "unavailable";
        }
    }
}
