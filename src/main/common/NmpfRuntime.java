package io.github.that1tg.nmpf.core;

import io.github.that1tg.nmpflib.*;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.logging.Logger;

/** Shared port-mapping lifecycle used by every NMPF platform adapter. */
public final class NmpfRuntime {
    public static volatile boolean hideWanIp;
    public static volatile boolean enabledOption = true;
    public static volatile boolean closePortsOnStopOption = true;
    public static volatile String gatewayOption = "automatic";
    public static volatile String protocolOption = "automatic";
    public static volatile String javaPortOption = "25565";
    public static volatile String otherServicesOption = "TCP 8100; UDP 19132; UDP 24454";
    public static volatile String motdLine1Option = "A Minecraft Server";
    public static volatile String motdLine2Option = "";
    public static volatile String[] servicePortOptions = new String[25];
    // Compatibility alias for older platform adapters; entries are generic TCP/UDP pairs.
    public static volatile String tcpPortsOption = "25565";
    private static final int GUI_SERVICE_PORT_LIMIT = 25;
    private static final String DEFAULT_TCP_PORTS = "8100";
    private static final String DEFAULT_UDP_PORTS = "19132,24454";
    private static final String DEFAULT_MOTD = "";
    private static List<ServicePort> overflowServicePorts = new ArrayList<ServicePort>();
    private static Path clientOptionsFile;
    private static Path serverOptionsFile;
    private static String configurationError;

    /** Load the exact config.txt values used by both the GUI and the running mapper. */
    public static synchronized void loadClientOptions(Path directory) {
        if (directory == null) return;
        serverOptionsFile = directory.resolve("config.txt");
        clientOptionsFile = directory.resolve("client.cfg");
        enabledOption = true;
        closePortsOnStopOption = true;
        gatewayOption = "automatic";
        protocolOption = "automatic";
        javaPortOption = "25565";
        motdLine1Option = "";
        motdLine2Option = "";
        hideWanIp = false;
        configurationError = null;

        Map<String, String> values = new LinkedHashMap<String, String>();
        try {
            if (Files.isRegularFile(serverOptionsFile)) {
                for (String line : Files.readAllLines(serverOptionsFile, StandardCharsets.UTF_8)) {
                    String raw = withoutYamlComment(line).trim();
                    int colon = raw.indexOf(':');
                    if (colon <= 0) continue;
                    String key = raw.substring(0, colon).trim().toLowerCase(Locale.ROOT);
                    if (!key.isEmpty()) values.put(key, parseYamlScalar(raw.substring(colon + 1)));
                }
            }
        } catch (IOException error) {
            configurationError = "Could not read config.txt: " + error.getMessage();
        }

        String enabled = values.containsKey("nmpf-enabled")
                ? values.get("nmpf-enabled") : values.get("enabled");
        if (enabled != null) enabledOption = Boolean.parseBoolean(enabled);
        String close = values.get("close-ports-on-stop");
        if (close != null) {
            if ("true".equalsIgnoreCase(close)) closePortsOnStopOption = true;
            else if ("false".equalsIgnoreCase(close)) closePortsOnStopOption = false;
            else configurationError = "close-ports-on-stop must be true or false";
        }
        String gateway = values.get("gateway");
        if (gateway != null && !gateway.trim().isEmpty()) gatewayOption = gateway.trim();
        String protocol = values.get("protocol");
        if (protocol != null && !protocol.trim().isEmpty()) protocolOption = protocol.trim();
        String java = values.get("java");
        if (java != null) javaPortOption = java.trim();

        String motd = values.get("motd");
        if (motd != null) {
            int newline = motd.indexOf('\n');
            if (newline < 0) motdLine1Option = motd.trim();
            else {
                motdLine1Option = motd.substring(0, newline).trim();
                motdLine2Option = motd.substring(newline + 1).replace("\r", "").trim();
            }
        }

        List<ServicePort> services = new ArrayList<ServicePort>();
        String tcp = values.get("tcp");
        String udp = values.get("udp");
        String legacyOther = values.get("other-services");
        String legacyGeyser = values.get("geyser");
        boolean hasPortSettings = values.containsKey("tcp") || values.containsKey("udp")
                || values.containsKey("other-services") || values.containsKey("geyser");
        boolean legacyTcpLayout = tcp != null && java == null && !values.containsKey("nmpf-enabled");

        if (!hasPortSettings) {
            addCsvPorts(services, DEFAULT_TCP_PORTS, TransportProtocol.TCP);
            addCsvPorts(services, DEFAULT_UDP_PORTS, TransportProtocol.UDP);
        } else {
            if (tcp != null) {
                if (legacyTcpLayout) {
                    String[] old = tcp.split(",");
                    if (old.length > 0) javaPortOption = old[0].trim();
                    for (int i = 1; i < old.length; i++)
                        addCsvPorts(services, old[i], TransportProtocol.TCP);
                } else addCsvPorts(services, tcp, TransportProtocol.TCP);
            }
            if (udp != null) addCsvPorts(services, udp, TransportProtocol.UDP);
            if (legacyOther != null) addGenericServices(services, legacyOther);
            if (legacyGeyser != null) addCsvPorts(services, legacyGeyser, TransportProtocol.UDP);
        }

        setServicePortOptions(services);
        otherServicesOption = genericServiceText(collectConfiguredServices());
        tcpPortsOption = javaPortOption;

        try {
            int flags = Integer.parseInt(new String(Files.readAllBytes(clientOptionsFile),
                    StandardCharsets.US_ASCII).trim());
            hideWanIp = (flags & 4) != 0;
        } catch (Exception ignored) {}

        // Rewrite older layouts immediately so the GUI, config file, and runtime share one schema.
        if (Files.isRegularFile(serverOptionsFile) && !values.containsKey("nmpf-enabled")
                && configurationError == null) saveClientOptions();
    }

    /** Reload config.txt when the user opens the settings screen. */
    public static synchronized void reloadClientOptions() {
        if (serverOptionsFile != null) loadClientOptions(serverOptionsFile.getParent());
    }

    private static String withoutYamlComment(String line) {
        if (line == null) return "";
        boolean single = false, doubled = false, escaped = false;
        for (int i = 0; i < line.length(); i++) {
            char ch = line.charAt(i);
            if (escaped) { escaped = false; continue; }
            if (doubled && ch == '\\') { escaped = true; continue; }
            if (ch == '\'' && !doubled) single = !single;
            else if (ch == '"' && !single) doubled = !doubled;
            else if (ch == '#' && !single && !doubled) return line.substring(0, i);
        }
        return line;
    }

    private static String parseYamlScalar(String value) {
        String result = value == null ? "" : value.trim();
        if (result.length() >= 2 && result.charAt(0) == '\'' && result.charAt(result.length() - 1) == '\'')
            return result.substring(1, result.length() - 1).replace("''", "'");
        if (result.length() >= 2 && result.charAt(0) == '"' && result.charAt(result.length() - 1) == '"') {
            StringBuilder decoded = new StringBuilder();
            boolean escaped = false;
            for (int i = 1; i < result.length() - 1; i++) {
                char ch = result.charAt(i);
                if (escaped) {
                    if (ch == 'n') decoded.append('\n');
                    else if (ch == 'r') decoded.append('\r');
                    else if (ch == 't') decoded.append('\t');
                    else decoded.append(ch);
                    escaped = false;
                } else if (ch == '\\') escaped = true;
                else decoded.append(ch);
            }
            if (escaped) decoded.append('\\');
            return decoded.toString();
        }
        return result;
    }

    private static void addCsvPorts(List<ServicePort> target, String value, TransportProtocol protocol) {
        if (value == null || value.trim().isEmpty()) return;
        for (String part : value.split(",")) {
            String token = part.trim();
            try { addServicePort(target, Integer.parseInt(token), protocol); }
            catch (NumberFormatException ignored) {}
        }
    }

    private static void addGenericServices(List<ServicePort> target, String value) {
        if (value == null || value.trim().isEmpty()) return;
        for (String entry : value.split("[;,]")) {
            java.util.regex.Matcher matcher = java.util.regex.Pattern
                    .compile("(?i)^\\s*(TCP|UDP)\\s+([0-9]{1,5})(?:\\s+.*)?$")
                    .matcher(entry.trim());
            if (!matcher.matches()) continue;
            TransportProtocol transport = "TCP".equalsIgnoreCase(matcher.group(1))
                    ? TransportProtocol.TCP : TransportProtocol.UDP;
            try { addServicePort(target, Integer.parseInt(matcher.group(2)), transport); }
            catch (NumberFormatException ignored) {}
        }
    }

    private static void addServicePort(List<ServicePort> target, int port, TransportProtocol protocol) {
        if (port < 1 || port > 65535 || protocol == null) return;
        for (ServicePort current : target)
            if (current.port == port && current.protocol == protocol) return;
        target.add(new ServicePort(port, protocol, "Service"));
    }

    private static synchronized void setServicePortOptions(List<ServicePort> services) {
        String[] slots = new String[GUI_SERVICE_PORT_LIMIT];
        Arrays.fill(slots, "");
        overflowServicePorts = new ArrayList<ServicePort>();
        for (int i = 0; i < services.size(); i++) {
            ServicePort service = services.get(i);
            String value = service.protocol.name() + " " + service.port;
            if (i < slots.length) slots[i] = value;
            else overflowServicePorts.add(service);
        }
        servicePortOptions = slots;
        otherServicesOption = genericServiceText(services);
    }

    public static synchronized String getServicePortOption(int index) {
        return index < 0 || index >= GUI_SERVICE_PORT_LIMIT ? "" : servicePortOptions[index];
    }

    public static synchronized void setServicePortOption(int index, String value) {
        if (index < 0 || index >= GUI_SERVICE_PORT_LIMIT) return;
        String[] updated = Arrays.copyOf(servicePortOptions, GUI_SERVICE_PORT_LIMIT);
        updated[index] = value == null ? "" : value.trim();
        servicePortOptions = updated;
        refreshOtherServicesOption();
    }

    /** Compatibility bridge for older Forge single-field service editors. */
    public static synchronized void setAdditionalPortsFromText(String value) {
        List<ServicePort> services = new ArrayList<ServicePort>();
        addGenericServices(services, value);
        setServicePortOptions(services);
    }

    public static synchronized void refreshOtherServicesOption() {
        otherServicesOption = genericServiceText(collectConfiguredServices());
    }

    private static synchronized List<ServicePort> collectConfiguredServices() {
        List<ServicePort> result = new ArrayList<ServicePort>();
        String[] slots = servicePortOptions == null ? new String[0] : servicePortOptions;
        for (String entry : slots) addGenericServices(result, entry);
        for (ServicePort service : overflowServicePorts)
            addServicePort(result, service.port, service.protocol);
        return result;
    }

    private static String genericServiceText(List<ServicePort> services) {
        StringBuilder result = new StringBuilder();
        for (ServicePort service : services) {
            if (result.length() > 0) result.append("; ");
            result.append(service.protocol.name()).append(' ').append(service.port);
        }
        return result.toString();
    }

    private static String csvPorts(List<ServicePort> services, TransportProtocol protocol) {
        StringBuilder result = new StringBuilder();
        for (ServicePort service : services) {
            if (service.protocol != protocol) continue;
            if (result.length() > 0) result.append(',');
            result.append(service.port);
        }
        return result.toString();
    }

    private static String yamlQuoted(String value) {
        return "\"" + (value == null ? "" : value).replace("\\", "\\\\")
                .replace("\"", "\\\"").replace("\r", "\\r")
                .replace("\n", "\\n").replace("\t", "\\t") + "\"";
    }

    /** Save the same source of truth used by the mapper and the settings GUI. */
    public static synchronized void saveClientOptions() {
        if (serverOptionsFile != null) try {
            List<ServicePort> services = collectConfiguredServices();
            otherServicesOption = genericServiceText(services);
            Files.createDirectories(serverOptionsFile.getParent());
            String config = "nmpf-enabled: " + enabledOption + "\n"
                    + "close-ports-on-stop: " + closePortsOnStopOption + "\n"
                    + "gateway: " + configValue(gatewayOption, "automatic") + "\n"
                    + "protocol: " + configValue(protocolOption, "automatic") + "\n"
                    + "ports:\n"
                    + "  java: '" + configValue(javaPortOption, "25565") + "'\n"
                    + "  tcp: '" + csvPorts(services, TransportProtocol.TCP) + "'\n"
                    + "  udp: '" + csvPorts(services, TransportProtocol.UDP) + "'\n"
                    + "motd: " + yamlQuoted((motdLine1Option == null ? "" : motdLine1Option.trim())
                            + ((motdLine2Option == null || motdLine2Option.trim().isEmpty()) ? ""
                            : "\n" + motdLine2Option.trim())) + "\n";
            Files.write(serverOptionsFile, config.getBytes(StandardCharsets.UTF_8));
        } catch (Exception error) {
            System.err.println("[NMPF] Could not save config.txt: " + error.getMessage());
        }
        if (clientOptionsFile != null) try {
            Files.createDirectories(clientOptionsFile.getParent());
            int flags = hideWanIp ? 4 : 0;
            Files.write(clientOptionsFile, Integer.toString(flags).getBytes(StandardCharsets.US_ASCII));
        } catch (Exception error) {
            System.err.println("[NMPF] Could not save client options: " + error.getMessage());
        }
    }

    /**
     * Persist edited settings, then refresh the active runtime off the UI thread.
     * The bootstrap removes existing router mappings before starting a fresh
     * runtime against the same server and the newly saved configuration.
     */
    public static void saveClientOptionsAndRefresh() {
        saveClientOptions();
        refreshClientRuntime();
    }

    public static void refreshClientRuntime() {
        Thread refresh = new Thread(() -> {
            try {
                String bootstrapName = "io.github.that1tg.nmpf.bootstrap.NmpfBootstrap";
                ClassLoader runtimeLoader = NmpfRuntime.class.getClassLoader();
                ClassLoader contextLoader = Thread.currentThread().getContextClassLoader();
                ClassLoader parentLoader = runtimeLoader == null ? null : runtimeLoader.getParent();
                Class<?> bootstrap = null;
                ClassNotFoundException missing = null;
                for (ClassLoader loader : new ClassLoader[] { contextLoader, runtimeLoader, parentLoader }) {
                    if (loader == null) continue;
                    try {
                        bootstrap = Class.forName(bootstrapName, true, loader);
                        break;
                    } catch (ClassNotFoundException error) {
                        missing = error;
                    }
                }
                if (bootstrap == null)
                    throw new ClassNotFoundException("NMPF bootstrap is unavailable to the configuration screen", missing);
                Object refreshed = bootstrap.getMethod("refresh").invoke(null);
                if (Boolean.FALSE.equals(refreshed)) {
                    System.out.println("[NMPF] Configuration saved; no active server runtime was available to refresh.");
                } else {
                    System.out.println("[NMPF] Configuration saved; active port mappings are being refreshed.");
                }
            } catch (Exception error) {
                Throwable cause = error instanceof java.lang.reflect.InvocationTargetException
                        && ((java.lang.reflect.InvocationTargetException) error).getCause() != null
                        ? ((java.lang.reflect.InvocationTargetException) error).getCause() : error;
                System.err.println("[NMPF] Could not refresh port mappings after saving settings: "
                        + message(cause));
            }
        }, "NMPF-Config-Refresh");
        refresh.setDaemon(true);
        refresh.start();
    }


    /** Shared command implementation used by all platform adapters. */
    public void executeCommand(Object sender, String[] arguments) {
        String[] args = arguments == null ? new String[0] : arguments;
        if (!hasNmpfPermission(sender)) {
            NmpfHostReport.reply(sender, "[NMPF] No permission.");
            return;
        }
        if (args.length == 1 && "reload".equalsIgnoreCase(args[0])) {
            refreshClientRuntime();
            return;
        }
        if (args.length == 4 && "port".equalsIgnoreCase(args[0])
                && "java".equalsIgnoreCase(args[1]) && "set".equalsIgnoreCase(args[2])) {
            Integer port = commandPort(args[3]);
            if (port == null) {
                NmpfHostReport.reply(sender, "[NMPF] Port must be 1-65535.");
                return;
            }
            for (ServicePort service : collectConfiguredServices()) {
                if (service.protocol == TransportProtocol.TCP && service.port == port.intValue()) {
                    NmpfHostReport.reply(sender, "[NMPF] TCP " + port + " is already an additional port.");
                    return;
                }
            }
            javaPortOption = Integer.toString(port.intValue());
            tcpPortsOption = javaPortOption;
            saveClientOptions();
            refreshClientRuntime();
            return;
        }
        if (args.length == 5 && "port".equalsIgnoreCase(args[0])
                && "set".equalsIgnoreCase(args[2])) {
            int slot;
            try { slot = Integer.parseInt(args[1]); }
            catch (NumberFormatException invalid) { slot = -1; }
            String protocol = args[3].toUpperCase(Locale.ROOT);
            Integer port = commandPort(args[4]);
            if (slot < 1 || slot > GUI_SERVICE_PORT_LIMIT
                    || !("TCP".equals(protocol) || "UDP".equals(protocol)) || port == null) {
                NmpfHostReport.reply(sender,
                        "[NMPF] Use /nmpf port <1-25> set <TCP|UDP> <port>.");
                return;
            }
            if ("TCP".equals(protocol) && port.intValue() == parseConfiguredJavaPort()) {
                NmpfHostReport.reply(sender, "[NMPF] That duplicates the Java port.");
                return;
            }
            String[] slots = servicePortOptions == null ? new String[0] : servicePortOptions;
            for (int i = 0; i < slots.length; i++) {
                if (i == slot - 1 || slots[i] == null) continue;
                java.util.regex.Matcher existing = java.util.regex.Pattern
                        .compile("(?i)^\\s*(TCP|UDP)\\s+([0-9]{1,5})$")
                        .matcher(slots[i].trim());
                if (existing.matches() && protocol.equalsIgnoreCase(existing.group(1))
                        && port.toString().equals(existing.group(2))) {
                    NmpfHostReport.reply(sender, "[NMPF] That port is already configured.");
                    return;
                }
            }
            for (ServicePort extra : overflowServicePorts) {
                if (extra.port == port.intValue() && extra.protocol.name().equals(protocol)) {
                    NmpfHostReport.reply(sender, "[NMPF] That port is already configured.");
                    return;
                }
            }
            setServicePortOption(slot - 1, protocol + " " + port);
            saveClientOptions();
            refreshClientRuntime();
            return;
        }
        NmpfHostReport.reply(sender,
                "[NMPF] Usage: /nmpf reload | /nmpf port java set <port> | /nmpf port <1-25> set <TCP|UDP> <port>.");
    }

    private static Integer commandPort(String value) {
        try {
            int port = Integer.parseInt(value);
            return port >= 1 && port <= 65535 ? Integer.valueOf(port) : null;
        } catch (Exception invalid) {
            return null;
        }
    }

    private static int parseConfiguredJavaPort() {
        try { return Integer.parseInt(javaPortOption.trim()); }
        catch (Exception invalid) { return -1; }
    }

    private static boolean hasNmpfPermission(Object sender) {
        if (sender == null) return false;
        for (java.lang.reflect.Method method : sender.getClass().getMethods()) {
            String name = method.getName();
            Class<?>[] parameters = method.getParameterTypes();
            try {
                if ("hasPermission".equals(name) && parameters.length == 1
                        && parameters[0] == String.class)
                    return Boolean.TRUE.equals(method.invoke(sender, "nmpf.admin"));
                if ("hasPermission".equals(name) && parameters.length == 1
                        && (parameters[0] == int.class || parameters[0] == Integer.class))
                    return Boolean.TRUE.equals(method.invoke(sender, 2));
                if ("canCommandSenderUseCommand".equals(name) && parameters.length == 2
                        && (parameters[0] == int.class || parameters[0] == Integer.class)
                        && parameters[1] == String.class)
                    return Boolean.TRUE.equals(method.invoke(sender, 2, "nmpf.admin"));
            } catch (Exception ignored) {}
        }
        for (String methodName : new String[] {"isOp", "isConsole"}) try {
            Object value = sender.getClass().getMethod(methodName).invoke(sender);
            if (Boolean.TRUE.equals(value)) return true;
        } catch (Exception ignored) {}
        String type = sender.getClass().getName().toLowerCase(Locale.ROOT);
        return type.contains("console") || type.contains("dedicatedserversource");
    }

    private static String configValue(String value, String fallback) {
        if (value == null) return fallback;
        String safe = value.trim().replace("\r", "").replace("\n", "")
                .replace("'", "").replace("\"", "");
        return safe.isEmpty() && !"".equals(fallback) ? fallback : safe;
    }

    /** Add one unobtrusive watermark in the first available MOTD line. */
    public static synchronized String effectiveMotd() {
        String first = motdLine1Option == null ? "" : motdLine1Option.trim();
        String second = motdLine2Option == null ? "" : motdLine2Option.trim();
        String watermark = "\u00a7bThis instance uses NMPF";
        if (first.isEmpty() && second.isEmpty()) return watermark;
        if (first.isEmpty()) return watermark + "\n" + second;
        if (second.isEmpty()) return first + "\n" + watermark;
        return first + "\n" + second;
    }

    private static String migrateLegacyGeyserService(String current, String legacyPort) {
        List<ServicePort> services = new ArrayList<ServicePort>();
        addGenericServices(services, current);
        addCsvPorts(services, legacyPort, TransportProtocol.UDP);
        return genericServiceText(services);
    }

    /** Move the old Forge/NeoForge Geyser port setting into the generic TCP/UDP list. */
    public static synchronized void migrateLegacySpecConfig(Path configDirectory) {
        if (configDirectory == null) return;
        Path file = configDirectory.resolve("nmpf-client.toml");
        if (!Files.isRegularFile(file)) return;
        try {
            List<String> lines = Files.readAllLines(file, StandardCharsets.UTF_8);
            String legacyPort = null;
            String configuredServices = null;
            for (String line : lines) {
                String key = tomlStringKey(line);
                if ("geyserPort".equalsIgnoreCase(key)) legacyPort = tomlStringValue(line);
                else if ("otherServices".equalsIgnoreCase(key)) configuredServices = tomlStringValue(line);
            }
            if (legacyPort == null) return;

            String migratedServices = migrateLegacyGeyserService(
                    configuredServices == null ? otherServicesOption : configuredServices, legacyPort);
            List<String> migrated = new ArrayList<String>();
            boolean wroteServices = false;
            for (String line : lines) {
                String key = tomlStringKey(line);
                if ("geyserPort".equalsIgnoreCase(key)) continue;
                if ("otherServices".equalsIgnoreCase(key)) {
                    migrated.add("otherServices = \"" + escapeTomlString(migratedServices) + "\"");
                    wroteServices = true;
                } else migrated.add(line);
            }
            if (!wroteServices)
                migrated.add("otherServices = \"" + escapeTomlString(migratedServices) + "\"");
            Files.write(file, migrated, StandardCharsets.UTF_8);
            setAdditionalPortsFromText(migratedServices);
            saveClientOptions();
        } catch (IOException error) {
            throw new IllegalStateException("Could not migrate legacy Geyser settings in " + file, error);
        }
    }

    private static String tomlStringKey(String line) {
        String value = line == null ? "" : line.trim();
        if (value.isEmpty() || value.charAt(0) == '#') return "";
        int equals = value.indexOf('=');
        return equals < 0 ? "" : value.substring(0, equals).trim();
    }

    private static String tomlStringValue(String line) {
        String value = line.trim();
        int equals = value.indexOf('=');
        if (equals < 0) return null;
        value = value.substring(equals + 1).trim();
        if (value.length() < 2 || value.charAt(0) != '"') return null;
        StringBuilder result = new StringBuilder();
        boolean escaped = false;
        for (int i = 1; i < value.length(); i++) {
            char ch = value.charAt(i);
            if (escaped) {
                if (ch == 'n') result.append('\n');
                else if (ch == 'r') result.append('\r');
                else if (ch == 't') result.append('\t');
                else result.append(ch);
                escaped = false;
            } else if (ch == '\\') escaped = true;
            else if (ch == '"') return result.toString();
            else result.append(ch);
        }
        return null;
    }

    private static String escapeTomlString(String value) {
        return (value == null ? "" : value).replace("\\", "\\\\")
                .replace("\"", "\\\"").replace("\r", "\\r")
                .replace("\n", "\\n").replace("\t", "\\t");
    }

    private final Path directory;
    private final Logger log;
    private final Object reportServer;
    private NmpfClient client = NmpfClient.create();
    private MappingProtocol mappingProtocol;
    private List<MappedPort> mappings = new ArrayList<MappedPort>();
    private int javaPort = 25565;
    private List<ServicePort> otherServices = new ArrayList<ServicePort>();
    private boolean closeOnStop = true, started;
    private volatile boolean stopped;
    private volatile boolean forceCloseOnStop;
    private volatile List<String> lastClosedMappings = Collections.emptyList();
    private volatile List<String> lastFailedClosures = Collections.emptyList();
    private ScheduledExecutorService executor;
    private ExecutorService mappingExecutor;
    private Thread shutdownHook, networkThread, cleanupThread;
    private volatile Thread statusThread;

    public NmpfRuntime(Path directory, Logger log) {
        this(directory, log, null);
    }

    public NmpfRuntime(Path directory, Logger log, Object server) {
        if (directory == null || log == null) throw new IllegalArgumentException("directory and log required");
        this.directory = directory;
        this.log = log;
        this.reportServer = server;
    }

    public static NmpfRuntime start(Path directory) {
        return start(directory, null);
    }

    public static NmpfRuntime start(Path directory, Object server) {
        NmpfRuntime runtime = new NmpfRuntime(directory, Logger.getLogger("NMPF"), server);
        runtime.start();
        return runtime;
    }

    public void start() {
        synchronized (this) {
            if (started || stopped) return;
            started = true;
        }
        try { readConfig(); }
        catch (Exception e) {
            writeLog(2, "Config: " + message(e));
            return;
        }
        ScheduledExecutorService service = Executors.newSingleThreadScheduledExecutor(task -> {
            Thread thread = new Thread(task, "NMPF-Network");
            thread.setDaemon(true);
            networkThread = thread;
            return thread;
        });
        int configuredMappings = otherServices.size() + (javaPort > 0 ? 1 : 0);
        int mapperCount = Math.max(1, Math.min(8, configuredMappings));
        java.util.concurrent.atomic.AtomicInteger mapperIds = new java.util.concurrent.atomic.AtomicInteger();
        ExecutorService mapper = Executors.newFixedThreadPool(mapperCount, task -> {
            Thread thread = new Thread(task, "NMPF-Port-Mapper-" + mapperIds.incrementAndGet());
            thread.setDaemon(true);
            return thread;
        });
        synchronized (this) {
            if (stopped) {
                service.shutdownNow();
                mapper.shutdownNow();
                return;
            }
            executor = service;
            mappingExecutor = mapper;
        }
        try {
            shutdownHook = new Thread(this::stop, "NMPF-Shutdown");
            Runtime.getRuntime().addShutdownHook(shutdownHook);
        } catch (IllegalStateException ignored) {
        } catch (SecurityException e) {
            writeLog(1, "Shutdown: " + message(e));
        }
        if (!enabledOption) {
            writeLog(0, "NMPF is disabled in config.");
            return;
        }
        writeLog(0, "NMPF starting.");
        synchronized (this) {
            if (stopped || executor != service) return;
            service.execute(this::mapConfiguredPorts);
        }
    }

    /** Log the refresh without putting a message ahead of the next Loading state. */
    public void announceConfigurationRefresh() {
        writeLog(0, "[NMPF] Configuration saved; refreshing port mappings and server MOTD.");
    }

    /** Force-remove mappings and report exactly which removals succeeded. */
    public int stopAndUnmap() {
        forceCloseOnStop = true;
        stop();
        NmpfHostReport.publishClosed(reportServer, lastClosedMappings, lastFailedClosures, log);
        return lastClosedMappings.size();
    }

    public void stop() {
        ScheduledExecutorService service;
        ExecutorService mapper;
        boolean interrupted = false;
        synchronized (this) {
            if (stopped) {
                while (cleanupThread != null && cleanupThread != Thread.currentThread()) {
                    try { wait(); }
                    catch (InterruptedException e) { interrupted = true; }
                }
                if (interrupted) Thread.currentThread().interrupt();
                return;
            }
            stopped = true;
            Thread reportWorker = statusThread;
            if (reportWorker != null && reportWorker != Thread.currentThread()) reportWorker.interrupt();
            cleanupThread = Thread.currentThread();
            service = executor;
            executor = null;
            mapper = mappingExecutor;
            mappingExecutor = null;
        }
        try {
            shutdownLog("Shutdown requested.");
            if (shutdownHook != null) {
                try { Runtime.getRuntime().removeShutdownHook(shutdownHook); }
                catch (RuntimeException ignored) {}
            }
            if (mapper != null) mapper.shutdownNow();
            if (service != null) service.shutdownNow();

            if (service != null && Thread.currentThread() != networkThread) try {
                if (!service.awaitTermination(10, TimeUnit.SECONDS))
                    shutdownLog("Network worker did not terminate; late mapping results remain guarded by the shutdown path.");
            } catch (InterruptedException e) {
                interrupted = true;
                service.shutdownNow();
            }
            if (mapper != null
                    && !Thread.currentThread().getName().startsWith("NMPF-Port-Mapper-")) try {
                if (!mapper.awaitTermination(10, TimeUnit.SECONDS))
                    shutdownLog("Some mapping workers did not terminate; late mapping results remain guarded by the shutdown path.");
            } catch (InterruptedException e) {
                interrupted = true;
                mapper.shutdownNow();
            }

            List<MappedPort> remaining;
            synchronized (this) {
                remaining = mappings;
                mappings = Collections.emptyList();
            }
            shutdownLog("Shutdown: closing " + remaining.size() + " mapped ports.");
            List<String> closed = new ArrayList<String>();
            List<String> failedClosures = new ArrayList<String>();
            if (closeOnStop || forceCloseOnStop) {
                for (int i = remaining.size() - 1; i >= 0; i--) {
                    MappedPort mapped = remaining.get(i);
                    String label = mapped.request.getProtocol().name() + " "
                            + mapped.result.getExternalPort();
                    if (unmap(mapped)) closed.add(label);
                    else failedClosures.add(label);
                }
            } else {
                shutdownLog("Leaving mappings open.");
            }
            lastClosedMappings = Collections.unmodifiableList(closed);
            lastFailedClosures = Collections.unmodifiableList(failedClosures);
        } finally {
            shutdownLog("Cleanup done.");
            synchronized (this) {
                cleanupThread = null;
                notifyAll();
            }
            if (interrupted) Thread.currentThread().interrupt();
        }
    }

    private void readConfig() throws IOException {
        Files.createDirectories(directory);
        Path config = directory.resolve("config.txt");
        Path parent = directory.getParent();
        if (!Files.exists(config) && parent != null) {
            Path previous = parent.resolve("UPnP").resolve("config.txt");
            if (Files.isRegularFile(previous)) Files.copy(previous, config);
        }
        loadClientOptions(directory);
        if (!Files.exists(config)) saveClientOptions();
        if (configurationError != null) throw new IOException(configurationError);

        closeOnStop = closePortsOnStopOption;
        javaPort = parseSinglePort(javaPortOption, "Java");
        String configuredGateway = gatewayOption == null ? "" : gatewayOption.trim();
        if (configuredGateway.isEmpty() || "automatic".equalsIgnoreCase(configuredGateway)
                || "auto".equalsIgnoreCase(configuredGateway)) client = NmpfClient.create();
        else client = NmpfClient.forGateway(configuredGateway);

        String configuredProtocol = protocolOption == null ? "automatic" : protocolOption.trim();
        if (configuredProtocol.isEmpty() || "automatic".equalsIgnoreCase(configuredProtocol)
                || "auto".equalsIgnoreCase(configuredProtocol)) mappingProtocol = null;
        else if ("upnp".equalsIgnoreCase(configuredProtocol) || "upnp-igd".equalsIgnoreCase(configuredProtocol))
            mappingProtocol = MappingProtocol.UPNP_IGD;
        else if ("natpmp".equalsIgnoreCase(configuredProtocol) || "nat-pmp".equalsIgnoreCase(configuredProtocol))
            mappingProtocol = MappingProtocol.NAT_PMP;
        else if ("pcp".equalsIgnoreCase(configuredProtocol)) mappingProtocol = MappingProtocol.PCP;
        else throw new IOException("Unknown protocol " + configuredProtocol);

        otherServices = collectConfiguredServices();
        for (Iterator<ServicePort> iterator = otherServices.iterator(); iterator.hasNext();) {
            ServicePort service = iterator.next();
            if (service.protocol == TransportProtocol.TCP && service.port == javaPort) {
                writeLog(1, "Additional TCP port duplicates the configured Java port " + service.port
                        + "; ignoring the duplicate.");
                iterator.remove();
            }
        }
        tcpPortsOption = javaPortOption;
        otherServicesOption = genericServiceText(otherServices);
        writeLog(0, "Config: " + config.toAbsolutePath());
    }

    private int parseSinglePort(String value, String label) {
        String token = value == null ? "" : value.trim();
        if (token.isEmpty()) return 0;
        try {
            int port = Integer.parseInt(token);
            if (port >= 1 && port <= 65535) return port;
        } catch (NumberFormatException ignored) {}
        writeLog(1, "Bad " + label + " port " + token + "; disabling that endpoint.");
        return 0;
    }

    private void mapConfiguredPorts() {
        List<PortAttempt> attempts = new ArrayList<PortAttempt>();
        List<PortAttempt> gameAttempts = new ArrayList<PortAttempt>();
        List<MappingTask> pending = new ArrayList<MappingTask>();
        try {
            if (stopped) return;
            if (stopped) return;
            boolean integrated = isIntegratedServer();
            boolean integratedHostReady = !integrated || awaitIntegratedHost();
            if (integrated && !integratedHostReady) {
                if (!stopped && javaPort > 0) {
                    PortMappingRequest request = PortMappingRequest.of(
                            javaPort, TransportProtocol.TCP, "NMPF Java");
                    PortAttempt failed = new PortAttempt(request, null,
                            "Timed out waiting for the integrated-server host to join.",
                            PortAttempt.Endpoint.JAVA, "Java",
                            "not attempted (integrated server was not ready)");
                    attempts.add(failed);
                    gameAttempts.add(failed);
                }
                writeLog(2, "Integrated server was not ready; no router mappings were attempted.");
            } else {
                if (javaPort > 0) {
                    int internalPort = integrated ? openIntegratedServer(javaPort) : dedicatedServerPort(javaPort);
                    if (internalPort < 1) {
                        PortMappingRequest request = PortMappingRequest.of(
                                javaPort, TransportProtocol.TCP, "NMPF Java");
                        PortAttempt failed = new PortAttempt(request, null,
                                integrated ? "Integrated server could not open its Java listener"
                                        : "No local Java TCP listener is available on port " + javaPort,
                                PortAttempt.Endpoint.JAVA, "Java",
                                "not attempted (local Java listener unavailable)");
                        attempts.add(failed);
                        gameAttempts.add(failed);
                        writeLog(2, "Could not prepare Java TCP " + javaPort
                                + "; skipping its router mapping.");
                    } else if (!integrated && !awaitTcpListener(internalPort, 6000L)) {
                        PortMappingRequest request = PortMappingRequest.of(
                                internalPort, TransportProtocol.TCP, "NMPF Java");
                        if (javaPort != internalPort) request = request.withExternalPort(javaPort);
                        PortAttempt failed = new PortAttempt(request, null,
                                "No local Minecraft TCP listener accepted connections on " + internalPort
                                        + "; a router mapping alone cannot make the server reachable.",
                                PortAttempt.Endpoint.JAVA, "Java",
                                "not attempted (local Minecraft listener unavailable)");
                        attempts.add(failed);
                        gameAttempts.add(failed);
                        writeLog(2, failed.failure);
                    } else {
                        if (!integrated) configureServerMotd(internalPort);
                        PortMappingRequest request = PortMappingRequest.of(
                                internalPort, TransportProtocol.TCP, "NMPF Java");
                        if (javaPort != internalPort) request = request.withExternalPort(javaPort);
                        MappingTask task = queueMapping(request, PortAttempt.Endpoint.JAVA, "Java", true);
                        if (task != null) pending.add(task);
                    }
                }

                // Queue all independent service requests before waiting on any one port.
                for (ServicePort service : otherServices) {
                    if (stopped) break;
                    String description = "NMPF " + service.protocol.name() + " " + service.port;
                    if (description.length() > 64) description = description.substring(0, 64);
                    PortMappingRequest request = PortMappingRequest.of(
                            service.port, service.protocol, description);
                    MappingTask task = queueMapping(request, PortAttempt.Endpoint.OTHER, "Service", false);
                    if (task != null) pending.add(task);
                }

                // Collect in config order so the aggregated report is deterministic.
                for (MappingTask task : pending) {
                    if (stopped) {
                        cancelPending(pending);
                        break;
                    }
                    try {
                        PortAttempt attempt = task.future.get();
                        attempts.add(attempt);
                        if (task.gameEndpoint) gameAttempts.add(attempt);
                    } catch (InterruptedException interrupted) {
                        cancelPending(pending);
                        Thread.currentThread().interrupt();
                        break;
                    } catch (ExecutionException | CancellationException failure) {
                        PortAttempt attempt = new PortAttempt(task.request, null, message(failure),
                                task.endpoint, task.serviceName, "mapping task did not complete");
                        attempts.add(attempt);
                        if (task.gameEndpoint) gameAttempts.add(attempt);
                    }
                }
            }
        } catch (RuntimeException error) {
            if (!stopped) writeLog(2, "Port mapping startup failed: " + message(error));
        } finally {
            writeLog(0, "Port mapping attempts finished.");
            if (!stopped) {
                NmpfHostReport.publishOpening(reportServer, attempts, log);
                startStatusReport(gameAttempts);
            }
        }
    }

    private MappingTask queueMapping(PortMappingRequest request, PortAttempt.Endpoint endpoint,
                                     String serviceName, boolean gameEndpoint) {
        synchronized (this) {
            if (stopped) return null;
            if (mappingExecutor == null)
                throw new IllegalStateException("Port-mapping workers are unavailable");
            Future<PortAttempt> future = mappingExecutor.submit(
                    () -> map(request, endpoint, serviceName));
            return new MappingTask(request, endpoint, serviceName, gameEndpoint, future);
        }
    }

    private static void cancelPending(List<MappingTask> pending) {
        for (MappingTask task : pending) task.future.cancel(true);
    }

    private List<String> configuredPortLabels() {
        List<String> labels = new ArrayList<String>();
        if (javaPort > 0) labels.add("Java TCP " + javaPort);
        for (ServicePort service : otherServices)
            labels.add(service.protocol.name() + " " + service.port);
        return labels;
    }

    private boolean isIntegratedServer() {
        String name = reportServer == null ? "" : reportServer.getClass().getName();
        return name.contains("IntegratedServer") || name.endsWith(".class_1132");
    }

    private int openIntegratedServer(int preferredPort) {
        try {
            if (Boolean.TRUE.equals(invokeNoArgs(reportServer, "isPublished", "method_3860"))) {
                int existingPort = ((Number) invokeNoArgs(reportServer, "getPort", "method_3756")).intValue();
                if (existingPort > 0 && awaitTcpListener(existingPort, 3000L)) {
                    configureServerMotd(existingPort);
                    return existingPort;
                }
                writeLog(2, "Integrated server is marked published, but no TCP listener accepts connections on its port.");
                return -1;
            }
            Object minecraft = minecraftClient();
            if (minecraft == null || !awaitClientConnection(minecraft)) {
                writeLog(2, "Integrated server cannot be published yet: Minecraft's client connection is not ready.");
                return -1;
            }

            // publishServer reads the client packet listener to prepare the profile key.
            // It must run on Minecraft's client thread after the in-world connection exists.
            FutureTask<Boolean> task = new FutureTask<>(() -> publishIntegratedServer(preferredPort));
            minecraft.getClass().getMethod("execute", Runnable.class).invoke(minecraft, task);
            if (!task.get(15, TimeUnit.SECONDS)) {
                writeLog(2, "Minecraft declined to publish the integrated server on TCP " + preferredPort + ".");
                return -1;
            }
            int port = ((Number) invokeNoArgs(reportServer, "getPort", "method_3756")).intValue();
            if (port < 1) {
                writeLog(2, "Integrated server reported an invalid published TCP port: " + port);
                return -1;
            }
            if (!awaitTcpListener(port, 6000L)) {
                writeLog(2, "Minecraft reported LAN publication on TCP " + port
                        + ", but no local TCP listener accepted a connection.");
                return -1;
            }
            configureServerMotd(port);
            writeLog(0, "Verified integrated Minecraft TCP listener on port " + port + ".");
            return port;
        } catch (Exception error) {
            writeLog(2, "Integrated server listener: " + message(error));
            return -1;
        }
    }

    private Object minecraftClient() {
        String[] names = {"net.minecraft.client.Minecraft", "net.minecraft.class_310",
                "net.minecraft.client.MinecraftClient"};
        for (String name : names) try {
            Class<?> type = Class.forName(name);
            for (String method : new String[] {"getInstance", "method_1551"}) try {
                return type.getMethod(method).invoke(null);
            } catch (NoSuchMethodException ignored) {}
        } catch (Exception ignored) {}
        return null;
    }

    private boolean awaitClientConnection(Object minecraft) {
        long deadline = System.currentTimeMillis() + 20000L;
        Throwable lastError = null;
        while (!stopped && System.currentTimeMillis() < deadline) {
            try {
                if (invokeNoArgs(minecraft, "getConnection", "method_1562", "getNetHandler") != null)
                    return true;
            } catch (Exception error) {
                lastError = rootCause(error);
            }
            try { Thread.sleep(100L); }
            catch (InterruptedException error) {
                Thread.currentThread().interrupt();
                return false;
            }
        }
        if (lastError != null)
            writeLog(1, "Minecraft client connection check: " + message(lastError));
        return false;
    }

    private int dedicatedServerPort(int configuredPort) {
        if (reportServer == null) return configuredPort;
        try {
            Object value = invokeNoArgs(reportServer, "getPort", "getServerPort", "method_3756");
            if (value instanceof Number) {
                int port = ((Number) value).intValue();
                if (port > 0 && port <= 65535) return port;
            }
        } catch (Exception ignored) {}
        return configuredPort;
    }

    private boolean awaitTcpListener(int port, long timeoutMillis) {
        long deadline = System.currentTimeMillis() + Math.max(0L, timeoutMillis);
        do {
            if (hasTcpListener(port)) return true;
            if (System.currentTimeMillis() >= deadline) break;
            try { Thread.sleep(150L); }
            catch (InterruptedException error) {
                Thread.currentThread().interrupt();
                return false;
            }
        } while (!stopped);
        return hasTcpListener(port);
    }

    static boolean hasTcpListener(int port) {
        if (port < 1 || port > 65535) return false;
        List<java.net.InetAddress> addresses = new ArrayList<java.net.InetAddress>();
        try { addresses.add(java.net.InetAddress.getByName("127.0.0.1")); }
        catch (Exception ignored) {}
        try { addresses.add(java.net.InetAddress.getByName("::1")); }
        catch (Exception ignored) {}
        try {
            java.util.Enumeration<java.net.NetworkInterface> interfaces =
                    java.net.NetworkInterface.getNetworkInterfaces();
            while (interfaces != null && interfaces.hasMoreElements()) {
                java.net.NetworkInterface network = interfaces.nextElement();
                try { if (!network.isUp() || network.isLoopback()) continue; }
                catch (java.net.SocketException ignored) { continue; }
                java.util.Enumeration<java.net.InetAddress> local = network.getInetAddresses();
                while (local.hasMoreElements()) {
                    java.net.InetAddress address = local.nextElement();
                    if (!address.isAnyLocalAddress() && !address.isMulticastAddress()
                            && !addresses.contains(address)) addresses.add(address);
                }
            }
        } catch (Exception ignored) {}
        for (java.net.InetAddress address : addresses) {
            try (java.net.Socket socket = new java.net.Socket()) {
                socket.connect(new java.net.InetSocketAddress(address, port), 350);
                return true;
            } catch (Exception ignored) {}
        }
        return false;
    }

    private void configureServerMotd(final int port) {
        if (reportServer == null) return;
        FutureTask<Boolean> task = new FutureTask<>(() -> {
            NmpfHostReport.configureMotd(reportServer, port, effectiveMotd(), log);
            return Boolean.TRUE;
        });
        try {
            reportServer.getClass().getMethod("execute", Runnable.class).invoke(reportServer, task);
            task.get(5, TimeUnit.SECONDS);
        } catch (NoSuchMethodException unavailable) {
            NmpfHostReport.configureMotd(reportServer, port, effectiveMotd(), log);
        } catch (Exception error) {
            writeLog(1, "Could not schedule the NMPF server MOTD: " + message(error));
        }
    }

    /** Wait until the integrated server has finished admitting its local host. */
    private boolean awaitIntegratedHost() {
        long deadline = System.currentTimeMillis() + 20000L;
        Throwable lastError = null;
        while (!stopped && System.currentTimeMillis() < deadline) {
            FutureTask<Boolean> task = new FutureTask<>(() -> {
                Object playerList = invokeNoArgs(reportServer,
                        "getPlayerList", "getPlayerManager", "method_3760");
                Object players = invokeNoArgs(playerList, "getPlayers", "method_14571", "getPlayerList");
                return players instanceof Collection && !((Collection<?>) players).isEmpty();
            });
            try {
                reportServer.getClass().getMethod("execute", Runnable.class).invoke(reportServer, task);
                if (Boolean.TRUE.equals(task.get(2, TimeUnit.SECONDS))) return true;
            } catch (TimeoutException timeout) {
                task.cancel(false);
            } catch (Exception error) {
                lastError = rootCause(error);
            }
            try { Thread.sleep(250L); }
            catch (InterruptedException error) {
                Thread.currentThread().interrupt();
                return false;
            }
        }
        writeLog(2, "Timed out waiting for the integrated-server host to join"
                + (lastError == null ? "." : ": " + message(lastError)));
        return false;
    }

    private boolean publishIntegratedServer(int port) throws Exception {
        for (java.lang.reflect.Method method : reportServer.getClass().getMethods()) {
            Class<?>[] types = method.getParameterTypes();
            if (!(method.getName().equals("publishServer") || method.getName().equals("method_3763"))
                    || types.length != 3 || types[1] != boolean.class || types[2] != int.class
                    || !types[0].isEnum()) continue;
            Object scope = null;
            for (Object value : types[0].getEnumConstants()) {
                String name = ((Enum<?>) value).name();
                if ("LAN".equals(name) || "field_1_6417".equals(name)) scope = value;
            }
            if (scope == null) continue;
            boolean commands = false;
            try {
                commands = Boolean.TRUE.equals(invokeNoArgs(reportServer,
                        "getGuestCommandAccess", "method_1_9195"));
            } catch (Exception ignored) {}
            return Boolean.TRUE.equals(method.invoke(reportServer, scope, commands, port));
        }
        throw new NoSuchMethodException("LAN publish API");
    }

    private static Object invokeNoArgs(Object target, String... names) throws Exception {
        for (String name : names) try {
            return target.getClass().getMethod(name).invoke(target);
        } catch (NoSuchMethodException ignored) {}
        throw new NoSuchMethodException(names[0]);
    }

    private void startStatusReport(final List<PortAttempt> attempts) {
        final boolean hideWan = hideWanIp;
        Thread worker = new Thread(() -> {
            try {
                List<NmpfHostReport.PortStatus> statuses = NmpfHostReport.verify(attempts);
                for (NmpfHostReport.PortStatus status : statuses) {
                    writeLog("PASSED".equals(status.state) ? 0 : 1,
                            "WAN probe " + status.attempt.displayLabel() + ": " + status.state
                                    + (status.detail == null || status.detail.isEmpty() ? "" : " (" + status.detail + ")"));
                }
                if (!stopped) NmpfHostReport.publishFinal(reportServer, statuses, hideWan, log);
            } catch (RuntimeException error) {
                if (!stopped) writeLog(1, "WAN status report failed: " + message(error));
            } finally {
                if (statusThread == Thread.currentThread()) statusThread = null;
            }
        }, "NMPF-WAN-Status");
        worker.setDaemon(true);
        statusThread = worker;
        worker.start();
    }

    private PortAttempt map(PortMappingRequest request, PortAttempt.Endpoint endpoint,
                            String serviceName) {
        MappingOutcome outcome = mapWithFallback(request, endpoint);
        if (outcome.result == null) {
            writeLog(2, "Map: " + request.getProtocol() + " port "
                    + request.getExternalPort() + ": " + outcome.failure);
            return new PortAttempt(request, null, outcome.failure, endpoint, serviceName, outcome.trace);
        }

        MappedPort mapped = new MappedPort(request, outcome.result);
        boolean shuttingDown;
        synchronized (this) {
            shuttingDown = stopped;
            if (!shuttingDown) mappings.add(mapped);
        }
        if (shuttingDown) {
            if (closeOnStop || forceCloseOnStop) unmap(mapped);
            return new PortAttempt(request, null, "Server stopped before mapping completed",
                    endpoint, serviceName, outcome.trace);
        }
        String external = outcome.result.getExternalAddress() == null ? ""
                : " (external " + outcome.result.getExternalAddress().getHostAddress() + ")";
        writeLog(0, "Mapped " + request.getProtocol() + " port " + request.getExternalPort()
                + " to " + request.getInternalPort() + " via " + outcome.result.getProtocol() + external + ".");
        scheduleRenewal(mapped);
        return new PortAttempt(request, mapped, null, endpoint, serviceName, outcome.trace);
    }

    private MappingOutcome mapWithFallback(PortMappingRequest request, PortAttempt.Endpoint endpoint) {
        MappingProtocol[] protocols = mappingProtocol == null
                ? NmpfClient.automaticProtocolOrder() : new MappingProtocol[] { mappingProtocol };
        String target = (endpoint == PortAttempt.Endpoint.JAVA ? "Java " : "")
                + request.getProtocol().name() + " " + request.getExternalPort();
        NmpfException failures = new NmpfException("No mapping protocol succeeded for " + target);
        StringBuilder trace = new StringBuilder();
        for (MappingProtocol protocol : protocols) {
            if (stopped || Thread.currentThread().isInterrupted())
                return new MappingOutcome(null, trace.toString(), "Mapping cancelled for " + target);
            String name = protocolLabel(protocol);
            try {
                PortMappingResult result = client.mapWithProtocol(request, protocol);
                appendTrace(trace, name + " OPENED");
                return new MappingOutcome(result, trace.toString(), null);
            } catch (Exception error) {
                if (stopped || Thread.currentThread().isInterrupted())
                    return new MappingOutcome(null, trace.toString(), "Mapping cancelled for " + target);
                failures.addSuppressed(error);
                appendTrace(trace, name + " FAILED");
                writeLog(1, name + " failed for " + target + ": " + message(error));
            }
        }
        return new MappingOutcome(null, trace.toString(), message(failures));
    }

    private static void appendTrace(StringBuilder trace, String entry) {
        if (trace.length() > 0) trace.append(" → ");
        trace.append(entry);
    }

    private static String protocolLabel(MappingProtocol protocol) {
        if (protocol == MappingProtocol.UPNP_IGD) return "UPnP";
        if (protocol == MappingProtocol.NAT_PMP) return "NAT-PMP";
        if (protocol == MappingProtocol.PCP) return "PCP";
        return String.valueOf(protocol);
    }

    private void scheduleRenewal(MappedPort mapped) {
        int lease = mapped.result.getLifetimeSeconds();
        long delay = lease <= 0 ? 1800L : Math.max(30L, (long)lease * 3L / 4L);
        schedule(mapped, Math.max(30L, (long)(delay * (0.90 + Math.random() * 0.10))));
    }

    private void schedule(MappedPort mapped, long delay) {
        ScheduledExecutorService service;
        synchronized (this) {
            if (stopped || !mappings.contains(mapped)) return;
            service = executor;
        }
        if (service != null) try { service.schedule(() -> renewMapping(mapped), delay, TimeUnit.SECONDS); }
        catch (RejectedExecutionException ignored) {}
    }

    private void renewMapping(MappedPort mapped) {
        if (stopped) return;
        try {
            PortMappingResult renewed = client.renew(mapped.request, mapped.result);
            mapped.result = renewed;
            if (!stopped) {
                writeLog(0, "Renewed " + mapped.request.getProtocol() + " port "
                        + mapped.request.getExternalPort() + " via " + renewed.getProtocol() + ".");
                scheduleRenewal(mapped);
            }
        } catch (Exception e) {
            writeLog(1, "Renew port " + mapped.request.getExternalPort() + ": " + message(e));
            schedule(mapped, 30L);
        }
    }

    private boolean unmap(MappedPort mapped) {
        Throwable failure = null;
        for (int attempt = 0; attempt < 2; attempt++) {
            try {
                client.unmap(mapped.request, mapped.result);
                shutdownLog("Closed " + mapped.request.getProtocol() + " port "
                        + mapped.request.getExternalPort() + ".");
                return true;
            } catch (Exception e) {
                failure = e;
            }
        }
        shutdownLog("Close port " + mapped.request.getExternalPort() + ": " + message(failure));
        return false;
    }

    private void shutdownLog(String message) {
        String line = "[NMPF] " + message;
        writeLog(0, line);
        if ("true".equalsIgnoreCase(System.getenv("NMPF_SHUTDOWN_TRACE"))) {
            try {
                Path trace = Paths.get(System.getProperty("java.io.tmpdir"), "nmpf-shutdown.log");
                Files.write(trace, (line + System.lineSeparator()).getBytes(StandardCharsets.UTF_8),
                        StandardOpenOption.CREATE, StandardOpenOption.APPEND);
            } catch (Exception ignored) {
            }
        }
    }

    private void writeLog(int level, String message) {
        try {
            if (level == 0) log.info(message);
            else if (level == 1) log.warning(message);
            else log.severe(message);
        } catch (RuntimeException ignored) {}
    }

    private static Throwable rootCause(Throwable error) {
        Throwable current = error;
        while (current != null && current.getCause() != null
                && (current instanceof java.lang.reflect.InvocationTargetException
                    || current instanceof ExecutionException
                    || current instanceof CompletionException)) {
            current = current.getCause();
        }
        return current == null ? error : current;
    }

    private static String message(Throwable error) {
        Throwable cause = rootCause(error);
        String detail = cause.getMessage();
        return cause.getClass().getSimpleName() + (detail == null || detail.isEmpty() ? "" : ": " + detail);
    }

    static final class ServicePort {
        final int port;
        final TransportProtocol protocol;
        final String name;

        ServicePort(int port, TransportProtocol protocol, String name) {
            this.port = port;
            this.protocol = protocol;
            this.name = "Service";
        }
    }

    static final class PortAttempt {
        enum Endpoint { JAVA, OTHER }

        final PortMappingRequest request;
        final MappedPort mapping;
        final String failure;
        final Endpoint endpoint;
        final String serviceName;
        final String mappingTrace;

        PortAttempt(PortMappingRequest request, MappedPort mapping, String failure) {
            this(request, mapping, failure, Endpoint.OTHER, "Other service", "");
        }

        PortAttempt(PortMappingRequest request, MappedPort mapping, String failure,
                    Endpoint endpoint, String serviceName) {
            this(request, mapping, failure, endpoint, serviceName, "");
        }

        PortAttempt(PortMappingRequest request, MappedPort mapping, String failure,
                    Endpoint endpoint, String serviceName, String mappingTrace) {
            this.request = request;
            this.mapping = mapping;
            this.failure = failure;
            this.endpoint = endpoint == null ? Endpoint.OTHER : endpoint;
            this.serviceName = serviceName == null ? "Other service" : serviceName;
            this.mappingTrace = mappingTrace == null ? "" : mappingTrace;
        }

        String mappingLabel() {
            return (endpoint == Endpoint.JAVA ? "Java " : "")
                    + request.getProtocol().name() + " " + getExternalPort();
        }

        boolean isOpened() { return mapping != null; }
        boolean isGameEndpoint() { return endpoint == Endpoint.JAVA; }

        String displayLabel() {
            if (endpoint == Endpoint.JAVA) return "Java TCP " + getExternalPort();
            return request.getProtocol().name() + " " + getExternalPort();
        }

        int getExternalPort() {
            return mapping == null ? request.getExternalPort() : mapping.result.getExternalPort();
        }
    }

    private static final class MappingTask {
        final PortMappingRequest request;
        final PortAttempt.Endpoint endpoint;
        final String serviceName;
        final boolean gameEndpoint;
        final Future<PortAttempt> future;

        MappingTask(PortMappingRequest request, PortAttempt.Endpoint endpoint,
                    String serviceName, boolean gameEndpoint, Future<PortAttempt> future) {
            this.request = request;
            this.endpoint = endpoint;
            this.serviceName = serviceName;
            this.gameEndpoint = gameEndpoint;
            this.future = future;
        }
    }

    private static final class MappingOutcome {
        final PortMappingResult result;
        final String trace;
        final String failure;

        MappingOutcome(PortMappingResult result, String trace, String failure) {
            this.result = result;
            this.trace = trace == null ? "" : trace;
            this.failure = failure;
        }
    }

    static final class MappedPort {
        final PortMappingRequest request;
        volatile PortMappingResult result;
        MappedPort(PortMappingRequest request, PortMappingResult result) {
            this.request = request;
            this.result = result;
        }
    }
}
