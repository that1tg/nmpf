package io.github.that1tg.nmpf.core;

import io.github.that1tg.nmpflib.TransportProtocol;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.lang.reflect.Constructor;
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
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.logging.Logger;

/** Reports router mapping results and independently probes public Minecraft endpoints. */
final class NmpfHostReport {
    private static final Pattern ONLINE = Pattern.compile("\\\"online\\\"\\s*:\\s*(true|false)");
    private static final long MIN_PROBE_INTERVAL_MS = 250L;

    private NmpfHostReport() {}

    static final class PortStatus {
        final NmpfRuntime.PortAttempt attempt;
        final String state;
        final boolean cached;

        PortStatus(NmpfRuntime.PortAttempt attempt, String state, boolean cached) {
            this.attempt = attempt;
            this.state = state;
            this.cached = cached;
        }
    }

    private static final class ProbeResult {
        final String state;
        final boolean cached;
        ProbeResult(String state, boolean cached) {
            this.state = state;
            this.cached = cached;
        }
    }

    static void publishStarting(Object server, Logger log) {
        publishLines(server, java.util.Collections.singletonList("[NMPF] Starting port mappings..."), log);
    }

    static void publishOpening(Object server, List<NmpfRuntime.PortAttempt> attempts, Logger log) {
        publishLines(server, java.util.Arrays.asList(
                formatPortSummary(attempts),
                "[NMPF] State Loading..."), log);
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
                statuses.add(new PortStatus(attempt, "FAILED", false));
                continue;
            }
            if (Thread.currentThread().isInterrupted()) {
                statuses.add(new PortStatus(attempt, "UNVERIFIED", false));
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
                        statuses.add(new PortStatus(attempt, "UNVERIFIED", false));
                        continue;
                    }
                }
            }
            lastRequest = System.currentTimeMillis();
            ProbeResult result = probe(attempt);
            statuses.add(new PortStatus(attempt, result.state, result.cached));
        }
        return statuses;
    }

    static void publishFinal(Object server, List<PortStatus> statuses, boolean hideWanIp, Logger log) {
        List<String> lines = new ArrayList<String>();
        lines.add(formatWanState(statuses));
        lines.add("[NMPF] LAN IP: " + localAddress());
        lines.add("[NMPF] Global Joinable addresses:");
        if (hideWanIp) {
            lines.add("[NMPF] Public addresses hidden because Hide WAN IP is enabled.");
        } else {
            String geyserAddress = null;
            String javaAddress = null;
            for (PortStatus status : statuses) {
                if (!"PASSED".equals(status.state) || !status.attempt.isOpened()) continue;
                NmpfRuntime.MappedPort mapped = status.attempt.mapping;
                InetAddress address = mapped.result.getExternalAddress();
                if (address == null || address.isAnyLocalAddress()) continue;
                if (status.attempt.endpoint == NmpfRuntime.PortAttempt.Endpoint.GEYSER) {
                    geyserAddress = formatAddress(address, mapped.result.getExternalPort(), TransportProtocol.UDP);
                } else if (status.attempt.endpoint == NmpfRuntime.PortAttempt.Endpoint.JAVA) {
                    javaAddress = formatAddress(address, mapped.result.getExternalPort(), TransportProtocol.TCP);
                }
            }
            if (geyserAddress != null) lines.add(addressLine("Geyser", geyserAddress));
            lines.add(addressLine("Java", javaAddress));
        }
        publishLines(server, lines, log);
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
        if (statuses.isEmpty()) return "[NMPF] WAN STATE: No configured Minecraft ports to check.";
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
        // Only Java's conventional TCP port omits its suffix. Geyser always shows its UDP port.
        return protocol == TransportProtocol.TCP && port == 25565 ? host : host + ":" + port;
    }

    private static String addressLine(String label, String address) {
        return label + ": " + (address == null ? "none verified" : address);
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
            return new ProbeResult("UNVERIFIED", false);
        HttpURLConnection connection = null;
        try {
            boolean javaEndpoint = attempt.endpoint == NmpfRuntime.PortAttempt.Endpoint.JAVA;
            String host = external.getHostAddress();
            int zone = host.indexOf('%');
            if (zone >= 0) host = host.substring(0, zone);
            if (external instanceof Inet6Address) host = "[" + host + "]";
            String edition = javaEndpoint ? "java" : "bedrock";
            String query = javaEndpoint ? "?query=false&timeout=3" : "?timeout=3";
            URL url = new URL("https://api.mcstatus.io/v2/status/" + edition + "/"
                    + host + ":" + mapped.result.getExternalPort() + query);
            connection = (HttpURLConnection) url.openConnection();
            connection.setRequestMethod("GET");
            connection.setInstanceFollowRedirects(false);
            connection.setConnectTimeout(3500);
            connection.setReadTimeout(3500);
            connection.setRequestProperty("Accept", "application/json");
            connection.setRequestProperty("User-Agent", "NMPF-WAN-Status/1.0");
            connection.setRequestProperty("Connection", "close");
            int response = connection.getResponseCode();
            if (response != 200) return new ProbeResult("UNVERIFIED", false);
            StringBuilder body = new StringBuilder();
            try (InputStream input = connection.getInputStream();
                 ByteArrayOutputStream output = new ByteArrayOutputStream()) {
                byte[] buffer = new byte[1024];
                int count;
                int total = 0;
                while ((count = input.read(buffer)) != -1 && total < 8192) {
                    int allowed = Math.min(count, 8192 - total);
                    output.write(buffer, 0, allowed);
                    total += allowed;
                }
                body.append(new String(output.toByteArray(), "UTF-8"));
            }
            Matcher matcher = ONLINE.matcher(body);
            if (!matcher.find()) return new ProbeResult("UNVERIFIED", false);
            String cacheHeader = connection.getHeaderField("X-Cache-Hit");
            boolean cached = "true".equalsIgnoreCase(cacheHeader)
                    || "1".equals(cacheHeader) || "hit".equalsIgnoreCase(cacheHeader);
            return new ProbeResult(Boolean.parseBoolean(matcher.group(1)) ? "PASSED" : "FAILED", cached);
        } catch (Exception unavailable) {
            return new ProbeResult("UNVERIFIED", false);
        } finally {
            if (connection != null) connection.disconnect();
        }
    }

    private static void publishLines(final Object server, final List<String> lines, final Logger log) {
        String name = server == null ? "" : server.getClass().getName();
        if (!name.contains("IntegratedServer") && !name.endsWith(".class_1132")) {
            for (String line : lines) log.info(line);
            return;
        }
        try {
            server.getClass().getMethod("execute", Runnable.class).invoke(server, (Runnable) () -> {
                try {
                    Object manager = call(server, "getPlayerList", "getPlayerManager", "method_3760");
                    Object players = call(manager, "getPlayers", "method_14571", "getPlayerList");
                    if (!(players instanceof Collection) || ((Collection<?>) players).isEmpty())
                        throw new IllegalStateException("host is not online");
                    Object player = ((Collection<?>) players).iterator().next();
                    for (String line : lines) {
                        try {
                            Class<?> componentType = textType();
                            Object message = literal(componentType, line);
                            String copyValue = null;
                            int prefix = line.startsWith("Geyser: ") ? 8 : (line.startsWith("Java: ") ? 6 : -1);
                            if (prefix >= 0) copyValue = line.substring(prefix);
                            if (copyValue != null && !copyValue.isEmpty()) {
                                Object clickable = withCopyToClipboard(componentType, message, copyValue);
                                if (clickable != null) message = clickable;
                            }
                            sendChat(player, componentType, message);
                        } catch (Exception lineError) {
                            log.warning("NMPF could not send a chat line: " + lineError.getMessage());
                        }
                    }
                    log.info("NMPF status messages delivered to the integrated-server host.");
                } catch (Exception error) {
                    log.warning("NMPF private host report failed: " + error.getMessage());
                }
            });
        } catch (Exception error) {
            log.warning("NMPF could not schedule its private host report: " + error.getMessage());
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
