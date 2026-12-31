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
    public static volatile String otherServicesOption =
            "UDP 19132 Geyser; UDP 24454 Simple Voice Chat; TCP 8100 BlueMap";
    // Legacy TCP-only UI alias is retained for migration compatibility.
    public static volatile String tcpPortsOption = "25565";
    private static final String DEFAULT_OTHER_SERVICES =
            "UDP 19132 Geyser; UDP 24454 Simple Voice Chat; TCP 8100 BlueMap";
    private static Path clientOptionsFile;
    private static Path serverOptionsFile;

    /** Load the same persistent settings shown in the client configuration screen. */
    public static synchronized void loadClientOptions(Path directory) {
        serverOptionsFile = directory.resolve("config.txt");
        clientOptionsFile = directory.resolve("client.cfg");
        enabledOption = true;
        closePortsOnStopOption = true;
        gatewayOption = "automatic";
        protocolOption = "automatic";
        javaPortOption = "25565";
        otherServicesOption = DEFAULT_OTHER_SERVICES;
        String legacyTcp = null, legacyUdp = null, configuredJava = null, configuredGeyser = null;
        String configuredOther = null;
        try {
            if (Files.isRegularFile(serverOptionsFile)) {
                for (String line : Files.readAllLines(serverOptionsFile, StandardCharsets.UTF_8)) {
                    int comment = line.indexOf('#');
                    String raw = (comment < 0 ? line : line.substring(0, comment)).trim();
                    int colon = raw.indexOf(':');
                    if (colon < 0) continue;
                    String key = raw.substring(0, colon).trim().toLowerCase(Locale.ROOT);
                    String value = raw.substring(colon + 1).replace("'", "").replace("\"", "").trim();
                    if ("enabled".equals(key)) {
                        enabledOption = Boolean.parseBoolean(value);
                    } else if ("close-ports-on-stop".equals(key)) {
                        closePortsOnStopOption = Boolean.parseBoolean(value);
                    } else if ("gateway".equals(key)) {
                        gatewayOption = value.isEmpty() ? "automatic" : value;
                    } else if ("protocol".equals(key)) {
                        protocolOption = value.isEmpty() ? "automatic" : value;
                    } else if ("java".equals(key)) {
                        configuredJava = value;
                    } else if ("geyser".equals(key)) {
                        configuredGeyser = value;
                    } else if ("other-services".equals(key)) {
                        configuredOther = value;
                    } else if ("tcp".equals(key)) {
                        legacyTcp = value;
                    } else if ("udp".equals(key)) {
                        legacyUdp = value;
                    }
                }
            }
        } catch (Exception ignored) {}
        if (configuredJava != null) javaPortOption = configuredJava;
        else if (legacyTcp != null) javaPortOption = firstLegacyPort(legacyTcp);
        otherServicesOption = configuredOther == null ? DEFAULT_OTHER_SERVICES : configuredOther;
        if (configuredGeyser != null) {
            otherServicesOption = migrateLegacyGeyserService(otherServicesOption, configuredGeyser);
        } else if (legacyUdp != null) {
            otherServicesOption = migrateLegacyGeyserService(
                    otherServicesOption, firstLegacyPort(legacyUdp));
            otherServicesOption = appendLegacyServices(
                    otherServicesOption, legacyUdp, TransportProtocol.UDP);
        }
        if (configuredJava == null && legacyTcp != null)
            otherServicesOption = appendLegacyServices(otherServicesOption, legacyTcp, TransportProtocol.TCP);
        tcpPortsOption = javaPortOption;
        hideWanIp = false;
        try {
            int flags = Integer.parseInt(new String(Files.readAllBytes(clientOptionsFile),
                    StandardCharsets.US_ASCII).trim());
            hideWanIp = (flags & 4) != 0;
        } catch (Exception ignored) {}
    }

    private static String firstLegacyPort(String value) {
        for (String part : value.split(",")) {
            String token = part.trim();
            try {
                int port = Integer.parseInt(token);
                if (port >= 1 && port <= 65535) return Integer.toString(port);
            } catch (NumberFormatException ignored) {}
        }
        return "";
    }

    private static String migrateLegacyGeyserService(String current, String legacyPort) {
        StringBuilder result = new StringBuilder();
        boolean duplicatePort = false;
        for (String item : (current == null ? "" : current).split(";")) {
            String entry = item.trim();
            if (entry.isEmpty() || entry.matches("(?i)^UDP\\s+[0-9]{1,5}\\s+Geyser$")) continue;
            java.util.regex.Matcher matcher = java.util.regex.Pattern
                    .compile("(?i)^UDP\\s+([0-9]{1,5})(?:\\s+.*)?$").matcher(entry);
            if (matcher.matches() && matcher.group(1).equals(legacyPort)) duplicatePort = true;
            if (result.length() > 0) result.append("; ");
            result.append(entry);
        }
        int port = 0;
        try { port = Integer.parseInt(legacyPort == null ? "" : legacyPort.trim()); }
        catch (NumberFormatException ignored) {}
        if (port >= 1 && port <= 65535 && !duplicatePort) {
            if (result.length() > 0) result.append("; ");
            result.append("UDP ").append(port).append(" Geyser");
        }
        return result.toString();
    }

    /**
     * Move the former Forge/NeoForge ModConfigSpec geyserPort value into the
     * generic otherServices list before the new config specification is registered.
     */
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

            String currentServices = configuredServices == null ? otherServicesOption : configuredServices;
            String migratedServices = migrateLegacyGeyserService(currentServices, legacyPort);
            List<String> migrated = new ArrayList<String>();
            boolean wroteServices = false;
            for (String line : lines) {
                String key = tomlStringKey(line);
                if ("geyserPort".equalsIgnoreCase(key)) continue;
                if ("otherServices".equalsIgnoreCase(key)) {
                    migrated.add("otherServices = \"" + escapeTomlString(migratedServices) + "\"");
                    wroteServices = true;
                } else {
                    migrated.add(line);
                }
            }
            if (!wroteServices) migrated.add("otherServices = \"" + escapeTomlString(migratedServices) + "\"");
            Files.write(file, migrated, StandardCharsets.UTF_8);
            otherServicesOption = migratedServices;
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
            } else if (ch == '\\') {
                escaped = true;
            } else if (ch == '"') {
                return result.toString();
            } else {
                result.append(ch);
            }
        }
        return null;
    }

    private static String escapeTomlString(String value) {
        return (value == null ? "" : value).replace("\\", "\\\\")
                .replace("\"", "\\\"").replace("\r", "\\r")
                .replace("\n", "\\n").replace("\t", "\\t");
    }

    private static String appendLegacyServices(String current, String legacy, TransportProtocol protocol) {
        StringBuilder result = new StringBuilder(current == null ? "" : current.trim());
        boolean skippedPrimary = false;
        for (String part : legacy.split(",")) {
            String token = part.trim();
            int port;
            try { port = Integer.parseInt(token); }
            catch (NumberFormatException ignored) { continue; }
            if (port < 1 || port > 65535) continue;
            if (!skippedPrimary) {
                skippedPrimary = true;
                continue;
            }
            if (result.length() > 0) result.append("; ");
            result.append(protocol.name()).append(' ').append(port)
                    .append(" Legacy ").append(protocol.name()).append(" service");
        }
        return result.toString();
    }

    /** Persist all config.txt values and the client-only WAN privacy preference. */
    public static synchronized void saveClientOptions() {
        if (serverOptionsFile != null) try {
            Files.createDirectories(serverOptionsFile.getParent());
            String config = "enabled: " + enabledOption + "\n"
                    + "close-ports-on-stop: " + closePortsOnStopOption + "\n"
                    + "gateway: '" + configValue(gatewayOption, "automatic") + "'\n"
                    + "protocol: '" + configValue(protocolOption, "automatic") + "'\n"
                    + "ports:\n"
                    + "  java: '" + configValue(javaPortOption, "") + "'\n"
                    + "other-services: '" + configValue(otherServicesOption, "") + "'\n";
            Files.write(serverOptionsFile, config.getBytes(StandardCharsets.UTF_8));
        } catch (Exception ignored) {}
        if (clientOptionsFile != null) try {
            Files.createDirectories(clientOptionsFile.getParent());
            int flags = hideWanIp ? 4 : 0;
            Files.write(clientOptionsFile, Integer.toString(flags).getBytes(StandardCharsets.US_ASCII));
        } catch (Exception ignored) {}
    }

    private static String configValue(String value, String fallback) {
        if (value == null) return fallback;
        String safe = value.trim().replace("\r", "").replace("\n", "").replace("'", "")
                .replace("\"", "");
        return safe.isEmpty() && !"".equals(fallback) ? fallback : safe;
    }

    private static String portList(int[] ports) {
        StringBuilder value = new StringBuilder();
        for (int port : ports) {
            if (value.length() > 0) value.append(',');
            value.append(port);
        }
        return value.toString();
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
    private ScheduledExecutorService executor;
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
        synchronized (this) {
            if (stopped) { service.shutdownNow(); return; }
            executor = service;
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

    public void stop() {
        ScheduledExecutorService service;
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
        }
        try {
            shutdownLog("Shutdown requested.");
            if (shutdownHook != null) {
                try { Runtime.getRuntime().removeShutdownHook(shutdownHook); }
                catch (RuntimeException ignored) {}
            }
            if (service != null) {
                service.shutdown();
                if (Thread.currentThread() != networkThread) try {
                    if (!service.awaitTermination(5, TimeUnit.SECONDS)) {
                        shutdownLog("Network worker exceeded the shutdown window; interrupting it.");
                        service.shutdownNow();
                        if (!service.awaitTermination(10, TimeUnit.SECONDS))
                            shutdownLog("Network worker did not terminate after interruption; late mapping results remain guarded by the shutdown path.");
                    }
                } catch (InterruptedException e) {
                    interrupted = true;
                    service.shutdownNow();
                }
            }
            List<MappedPort> remaining;
            synchronized (this) {
                remaining = mappings;
                mappings = Collections.emptyList();
            }
            shutdownLog("Shutdown: closing " + remaining.size() + " mapped ports.");
            if (closeOnStop) {
                for (int i = remaining.size() - 1; i >= 0; i--) unmap(remaining.get(i));
            } else {
                shutdownLog("Leaving mappings open.");
            }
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
        if (!Files.exists(config)) Files.write(config,
                ("close-ports-on-stop: true\n"
                + "gateway: automatic\nprotocol: automatic\nports:\n"
                + "  java: '25565'\n"
                + "other-services: '" + DEFAULT_OTHER_SERVICES + "'\n").getBytes(StandardCharsets.UTF_8));

        boolean configuredEnabled = true;
        String configuredGateway = null;
        String javaValue = null, legacyGeyserValue = null, legacyTcpValue = null, legacyUdpValue = null;
        String servicesValue = null;
        MappingProtocol configuredProtocol = null;
        for (String line : Files.readAllLines(config, StandardCharsets.UTF_8)) {
            int comment = line.indexOf('#');
            String raw = (comment < 0 ? line : line.substring(0, comment)).trim();
            int colon = raw.indexOf(':');
            if (colon < 0) continue;
            String key = raw.substring(0, colon).trim();
            String value = raw.substring(colon + 1).replace("'", "").replace("\"", "").trim();
            if ("enabled".equalsIgnoreCase(key)) {
                configuredEnabled = "true".equalsIgnoreCase(value);
            } else if ("close-ports-on-stop".equalsIgnoreCase(key)) {
                if ("true".equalsIgnoreCase(value)) closeOnStop = true;
                else if ("false".equalsIgnoreCase(value)) closeOnStop = false;
                else throw new IOException("close-ports-on-stop must be true or false");
            } else if ("gateway".equalsIgnoreCase(key)) {
                configuredGateway = value.isEmpty() || "automatic".equalsIgnoreCase(value)
                        || "auto".equalsIgnoreCase(value) ? null : value;
            } else if ("protocol".equalsIgnoreCase(key)) {
                if (value.isEmpty() || "automatic".equalsIgnoreCase(value) || "auto".equalsIgnoreCase(value)) {
                    configuredProtocol = null;
                } else if ("upnp".equalsIgnoreCase(value) || "upnp-igd".equalsIgnoreCase(value)) {
                    configuredProtocol = MappingProtocol.UPNP_IGD;
                } else if ("natpmp".equalsIgnoreCase(value) || "nat-pmp".equalsIgnoreCase(value)) {
                    configuredProtocol = MappingProtocol.NAT_PMP;
                } else if ("pcp".equalsIgnoreCase(value)) {
                    configuredProtocol = MappingProtocol.PCP;
                } else {
                    throw new IOException("Unknown protocol " + value);
                }
            } else if ("java".equalsIgnoreCase(key)) {
                javaValue = value;
            } else if ("geyser".equalsIgnoreCase(key)) {
                legacyGeyserValue = value;
            } else if ("other-services".equalsIgnoreCase(key)) {
                servicesValue = value;
            } else if ("tcp".equalsIgnoreCase(key)) {
                legacyTcpValue = value;
            } else if ("udp".equalsIgnoreCase(key)) {
                legacyUdpValue = value;
            }
        }

        if (javaValue != null) javaPort = parseSinglePort(javaValue, "Java");
        else if (legacyTcpValue != null) {
            int[] old = parsePorts(legacyTcpValue);
            javaPort = old.length == 0 ? 0 : old[0];
        } else javaPort = 25565;

        if (configuredGateway != null) client = NmpfClient.forGateway(configuredGateway);
        mappingProtocol = configuredProtocol;
        otherServices = parseOtherServices(servicesValue == null ? DEFAULT_OTHER_SERVICES : servicesValue);
        if (legacyGeyserValue != null) {
            removeNamedOtherService("Geyser");
            int legacyGeyserPort = parseSinglePort(legacyGeyserValue, "Legacy Geyser");
            if (legacyGeyserPort > 0)
                addOtherService(new ServicePort(legacyGeyserPort, TransportProtocol.UDP, "Geyser"));
        } else if (legacyUdpValue != null) {
            removeNamedOtherService("Geyser");
            int[] old = parsePorts(legacyUdpValue);
            if (old.length > 0)
                addOtherService(new ServicePort(old[0], TransportProtocol.UDP, "Geyser"));
            for (int i = 1; i < old.length; i++)
                addOtherService(new ServicePort(old[i], TransportProtocol.UDP, "Legacy UDP service"));
        }
        if (javaValue == null && legacyTcpValue != null) {
            int[] old = parsePorts(legacyTcpValue);
            for (int i = 1; i < old.length; i++)
                addOtherService(new ServicePort(old[i], TransportProtocol.TCP, "Legacy TCP service"));
        }

        enabledOption = configuredEnabled;
        closePortsOnStopOption = closeOnStop;
        gatewayOption = configuredGateway == null ? "automatic" : configuredGateway;
        protocolOption = configuredProtocol == null ? "automatic" : configuredProtocol.name().toLowerCase(Locale.ROOT)
                .replace("_igd", "").replace("nat_pmp", "natpmp");
        javaPortOption = javaPort == 0 ? "" : Integer.toString(javaPort);
        tcpPortsOption = javaPortOption;
        otherServicesOption = serviceList(otherServices);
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

    private List<ServicePort> parseOtherServices(String value) {
        List<ServicePort> parsed = new ArrayList<ServicePort>();
        if (value == null || value.trim().isEmpty()) return parsed;
        for (String item : value.split(";")) {
            String entry = item.trim();
            if (entry.isEmpty()) continue;
            java.util.regex.Matcher matcher = java.util.regex.Pattern
                    .compile("(?i)^(TCP|UDP)\\s+([0-9]{1,5})(?:\\s+(.+))?$")
                    .matcher(entry);
            if (!matcher.matches()) {
                writeLog(1, "Bad other-services entry '" + entry + "'; expected TCP/UDP PORT NAME.");
                continue;
            }
            TransportProtocol transport = "TCP".equalsIgnoreCase(matcher.group(1))
                    ? TransportProtocol.TCP : TransportProtocol.UDP;
            int port = parseSinglePort(matcher.group(2), "Other service");
            if (port == 0) continue;
            String name = matcher.group(3) == null ? "Other service" : matcher.group(3).trim();
            if (name.isEmpty()) name = "Other service";
            if (name.length() > 48) name = name.substring(0, 48);
            addOtherService(parsed, new ServicePort(port, transport, name));
        }
        return parsed;
    }

    private void addOtherService(ServicePort service) {
        addOtherService(otherServices, service);
    }

    private void removeNamedOtherService(String name) {
        for (Iterator<ServicePort> iterator = otherServices.iterator(); iterator.hasNext();) {
            if (name.equalsIgnoreCase(iterator.next().name)) iterator.remove();
        }
    }

    private void addOtherService(List<ServicePort> target, ServicePort service) {
        if (service.protocol == TransportProtocol.TCP && service.port == javaPort) {
            writeLog(1, "Other service duplicates the configured Java TCP port " + service.port + "; ignoring it.");
            return;
        }
        for (ServicePort existing : target) {
            if (existing.protocol == service.protocol && existing.port == service.port) {
                writeLog(1, "Duplicate other service " + service.protocol + " port " + service.port + "; ignoring it.");
                return;
            }
        }
        target.add(service);
    }

    private static String serviceList(List<ServicePort> services) {
        StringBuilder out = new StringBuilder();
        for (ServicePort service : services) {
            if (out.length() > 0) out.append("; ");
            out.append(service.protocol.name()).append(' ').append(service.port).append(' ').append(service.name);
        }
        return out.toString();
    }

    private int[] parsePorts(String value) {
        if (value.isEmpty()) return new int[0];
        String[] parts = value.split(",");
        int[] result = new int[parts.length];
        int count = 0;
        for (String part : parts) {
            String token = part.trim();
            int port = 0;
            try { port = Integer.parseInt(token); }
            catch (NumberFormatException ignored) {}
            if (port < 1 || port > 65535) {
                writeLog(1, "Bad port " + token);
                continue;
            }
            boolean duplicate = false;
            for (int i = 0; i < count; i++) if (result[i] == port) { duplicate = true; break; }
            if (!duplicate) result[count++] = port;
        }
        return Arrays.copyOf(result, count);
    }

    private void mapConfiguredPorts() {
        List<PortAttempt> attempts = new ArrayList<PortAttempt>();
        List<PortAttempt> gameAttempts = new ArrayList<PortAttempt>();
        NmpfHostReport.publishStarting(reportServer, log);
        try {
            if (stopped) return;
            boolean integrated = isIntegratedServer();
            if (javaPort > 0) {
                int internalPort = integrated ? openIntegratedServer(javaPort) : dedicatedServerPort(javaPort);
                if (internalPort < 1) {
                    PortMappingRequest request = PortMappingRequest.of(javaPort, TransportProtocol.TCP, "NMPF Java");
                    PortAttempt failed = new PortAttempt(request, null,
                            integrated ? "Integrated server could not open its Java listener"
                                    : "No local Java TCP listener is available on port " + javaPort,
                            PortAttempt.Endpoint.JAVA, "Java");
                    attempts.add(failed);
                    gameAttempts.add(failed);
                } else if (!integrated && !awaitTcpListener(internalPort, 6000L)) {
                    PortMappingRequest request = PortMappingRequest.of(internalPort, TransportProtocol.TCP, "NMPF Java");
                    if (javaPort != internalPort) request = request.withExternalPort(javaPort);
                    PortAttempt failed = new PortAttempt(request, null,
                            "No local Minecraft TCP listener accepted connections on " + internalPort
                                    + "; a router mapping alone cannot make the server reachable.",
                            PortAttempt.Endpoint.JAVA, "Java");
                    attempts.add(failed);
                    gameAttempts.add(failed);
                    writeLog(2, failed.failure);
                } else {
                    if (!integrated) configureServerMotd(internalPort);
                    PortAttempt javaAttempt = map(internalPort, javaPort, TransportProtocol.TCP,
                            PortAttempt.Endpoint.JAVA, "Java");
                    attempts.add(javaAttempt);
                    gameAttempts.add(javaAttempt);
                }
            }
            for (ServicePort service : otherServices) {
                if (stopped) break;
                attempts.add(map(service.port, service.port, service.protocol,
                        PortAttempt.Endpoint.OTHER, service.name));
            }
        } finally {
            writeLog(0, "Port mapping attempts finished.");
            if (!stopped) {
                NmpfHostReport.publishOpening(reportServer, attempts, log);
                startStatusReport(gameAttempts);
            }
        }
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
            if (!awaitIntegratedHost()) return -1;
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
            NmpfHostReport.configureMotd(reportServer, port, log);
            return Boolean.TRUE;
        });
        try {
            reportServer.getClass().getMethod("execute", Runnable.class).invoke(reportServer, task);
            task.get(5, TimeUnit.SECONDS);
        } catch (NoSuchMethodException unavailable) {
            NmpfHostReport.configureMotd(reportServer, port, log);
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
        NmpfHostReport.publishChecking(reportServer, attempts, log);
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

    private PortAttempt map(int internalPort, int externalPort, TransportProtocol transport,
                            PortAttempt.Endpoint endpoint, String serviceName) {
        String description = "NMPF " + (serviceName == null ? "service" : serviceName);
        if (description.length() > 64) description = description.substring(0, 64);
        PortMappingRequest request = PortMappingRequest.of(internalPort, transport, description);
        if (externalPort != internalPort) request = request.withExternalPort(externalPort);
        try {
            PortMappingResult result = mappingProtocol == null
                    ? client.map(request) : client.mapWithProtocol(request, mappingProtocol);
            MappedPort mapped = new MappedPort(request, result);
            boolean shuttingDown;
            synchronized (this) {
                shuttingDown = stopped;
                if (!shuttingDown) mappings.add(mapped);
            }
            if (shuttingDown) {
                if (closeOnStop) unmap(mapped);
                return new PortAttempt(request, null, "Server stopped before mapping completed", endpoint, serviceName);
            }
            String external = result.getExternalAddress() == null ? ""
                    : " (external " + result.getExternalAddress().getHostAddress() + ")";
            writeLog(0, "Mapped " + transport + " port " + externalPort
                    + " to " + internalPort + " via " + result.getProtocol() + external + ".");
            scheduleRenewal(mapped);
            return new PortAttempt(request, mapped, null, endpoint, serviceName);
        } catch (Exception error) {
            String detail = message(error);
            writeLog(2, "Map: " + transport + " port " + externalPort + ": " + detail);
            return new PortAttempt(request, null, detail, endpoint, serviceName);
        }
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

    private void unmap(MappedPort mapped) {
        Throwable failure = null;
        for (int attempt = 0; attempt < 2; attempt++) {
            try {
                client.unmap(mapped.request, mapped.result);
                shutdownLog("Closed " + mapped.request.getProtocol() + " port "
                        + mapped.request.getExternalPort() + ".");
                return;
            } catch (Exception e) {
                failure = e;
            }
        }
        shutdownLog("Close port " + mapped.request.getExternalPort() + ": " + message(failure));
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
            this.name = name == null || name.trim().isEmpty() ? "Other service" : name.trim();
        }
    }

    static final class PortAttempt {
        enum Endpoint { JAVA, OTHER }

        final PortMappingRequest request;
        final MappedPort mapping;
        final String failure;
        final Endpoint endpoint;
        final String serviceName;

        PortAttempt(PortMappingRequest request, MappedPort mapping, String failure) {
            this(request, mapping, failure, Endpoint.OTHER, "Other service");
        }

        PortAttempt(PortMappingRequest request, MappedPort mapping, String failure,
                    Endpoint endpoint, String serviceName) {
            this.request = request;
            this.mapping = mapping;
            this.failure = failure;
            this.endpoint = endpoint == null ? Endpoint.OTHER : endpoint;
            this.serviceName = serviceName == null ? "Other service" : serviceName;
        }

        boolean isOpened() { return mapping != null; }
        boolean isGameEndpoint() { return endpoint == Endpoint.JAVA; }

        String displayLabel() {
            if (endpoint == Endpoint.JAVA) return "Java TCP " + getExternalPort();
            return request.getProtocol().name() + " " + getExternalPort() + " (" + serviceName + ")";
        }

        int getExternalPort() {
            return mapping == null ? request.getExternalPort() : mapping.result.getExternalPort();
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
