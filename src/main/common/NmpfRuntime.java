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
    public static volatile boolean closePortsOnStopOption = true;
    public static volatile String gatewayOption = "automatic";
    public static volatile String protocolOption = "automatic";
    public static volatile String tcpPortsOption = "25565";
    public static volatile String udpPortsOption = "19132";
    private static Path clientOptionsFile;
    private static Path serverOptionsFile;

    /** Load the same persistent settings shown in the client configuration screen. */
    public static synchronized void loadClientOptions(Path directory) {
        serverOptionsFile = directory.resolve("config.txt");
        clientOptionsFile = directory.resolve("client.cfg");
        closePortsOnStopOption = true;
        gatewayOption = "automatic";
        protocolOption = "automatic";
        tcpPortsOption = "25565";
        udpPortsOption = "19132";
        try {
            if (Files.isRegularFile(serverOptionsFile)) {
                for (String line : Files.readAllLines(serverOptionsFile, StandardCharsets.UTF_8)) {
                    int comment = line.indexOf('#');
                    String raw = (comment < 0 ? line : line.substring(0, comment)).trim();
                    int colon = raw.indexOf(':');
                    if (colon < 0) continue;
                    String key = raw.substring(0, colon).trim().toLowerCase(Locale.ROOT);
                    String value = raw.substring(colon + 1).replace("'", "").replace("\"", "").trim();
                    if ("close-ports-on-stop".equals(key)) {
                        closePortsOnStopOption = Boolean.parseBoolean(value);
                    } else if ("gateway".equals(key)) {
                        gatewayOption = value.isEmpty() ? "automatic" : value;
                    } else if ("protocol".equals(key)) {
                        protocolOption = value.isEmpty() ? "automatic" : value;
                    } else if ("tcp".equals(key)) {
                        tcpPortsOption = value;
                    } else if ("udp".equals(key)) {
                        udpPortsOption = value;
                    }
                }
            }
        } catch (Exception ignored) {}
        hideWanIp = false;
        try {
            int flags = Integer.parseInt(new String(Files.readAllBytes(clientOptionsFile),
                    StandardCharsets.US_ASCII).trim());
            hideWanIp = (flags & 4) != 0;
        } catch (Exception ignored) {}
    }

    /** Persist all config.txt values and the client-only WAN privacy preference. */
    public static synchronized void saveClientOptions() {
        if (serverOptionsFile != null) try {
            Files.createDirectories(serverOptionsFile.getParent());
            String config = "close-ports-on-stop: " + closePortsOnStopOption + "\n"
                    + "gateway: '" + configValue(gatewayOption, "automatic") + "'\n"
                    + "protocol: '" + configValue(protocolOption, "automatic") + "'\n"
                    + "ports:\n"
                    + "  tcp: '" + configValue(tcpPortsOption, "") + "'\n"
                    + "  udp: '" + configValue(udpPortsOption, "") + "'\n";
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
    private int[] tcp = {25565}, udp = {19132};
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
                + "  tcp: '25565'\n  udp: '19132'\n").getBytes(StandardCharsets.UTF_8));

        String configuredGateway = null;
        MappingProtocol configuredProtocol = null;
        for (String line : Files.readAllLines(config, StandardCharsets.UTF_8)) {
            int comment = line.indexOf('#');
            String raw = (comment < 0 ? line : line.substring(0, comment)).trim();
            int colon = raw.indexOf(':');
            if (colon < 0) continue;
            String key = raw.substring(0, colon).trim();
            String value = raw.substring(colon + 1).replace("'", "").replace("\"", "").trim();
            if ("close-ports-on-stop".equalsIgnoreCase(key)) {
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
            } else if ("tcp".equalsIgnoreCase(key)) {
                tcp = parsePorts(value);
            } else if ("udp".equalsIgnoreCase(key)) {
                udp = parsePorts(value);
            }
        }
        if (configuredGateway != null) client = NmpfClient.forGateway(configuredGateway);
        mappingProtocol = configuredProtocol;
        closePortsOnStopOption = closeOnStop;
        gatewayOption = configuredGateway == null ? "automatic" : configuredGateway;
        protocolOption = configuredProtocol == null ? "automatic" : configuredProtocol.name().toLowerCase(Locale.ROOT)
                .replace("_igd", "").replace("nat_pmp", "natpmp");
        tcpPortsOption = portList(tcp);
        udpPortsOption = portList(udp);
        writeLog(0, "Config: " + config.toAbsolutePath());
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
        try {
            if (stopped) return;
            boolean integrated = isIntegratedServer();
            if (integrated && tcp.length > 0) {
                int internalPort = openIntegratedServer(tcp[0]);
                if (internalPort < 1) {
                    for (int externalPort : tcp) {
                        PortMappingRequest request = PortMappingRequest.of(externalPort, TransportProtocol.TCP, "NMPF");
                        attempts.add(new PortAttempt(request, null, "Integrated server could not be published"));
                    }
                } else {
                    // Every configured external TCP port forwards to the actual published LAN port.
                    for (int externalPort : tcp) {
                        if (stopped) break;
                        attempts.add(map(internalPort, externalPort, TransportProtocol.TCP));
                    }
                }
            } else if (!integrated) {
                for (int port : tcp) {
                    if (stopped) break;
                    attempts.add(map(port, port, TransportProtocol.TCP));
                }
            }
            // UDP mappings are kept independent from the integrated Java TCP listener.
            for (int port : udp) {
                if (stopped) break;
                attempts.add(map(port, port, TransportProtocol.UDP));
            }
        } finally {
            writeLog(0, "Port mapping attempts finished.");
            if (!stopped) {
                NmpfHostReport.publishOpening(reportServer, attempts, log);
                startStatusReport(attempts);
            }
        }
    }

    private boolean isIntegratedServer() {
        String name = reportServer == null ? "" : reportServer.getClass().getName();
        return name.contains("IntegratedServer") || name.endsWith(".class_1132");
    }

    private int openIntegratedServer(int preferredPort) {
        try {
            if (Boolean.TRUE.equals(invokeNoArgs(reportServer, "isPublished", "method_3860")))
                return ((Number) invokeNoArgs(reportServer, "getPort", "method_3756")).intValue();
            if (!awaitIntegratedHost()) return -1;
            FutureTask<Boolean> task = new FutureTask<>(() -> publishIntegratedServer(preferredPort));
            reportServer.getClass().getMethod("execute", Runnable.class).invoke(reportServer, task);
            if (!task.get(10, TimeUnit.SECONDS)) {
                writeLog(2, "Integrated server could not open its TCP listener.");
                return -1;
            }
            int port = ((Number) invokeNoArgs(reportServer, "getPort", "method_3756")).intValue();
            if (port < 1) {
                writeLog(2, "Integrated server reported an invalid published TCP port: " + port);
                return -1;
            }
            return port;
        } catch (Exception error) {
            writeLog(2, "Integrated server listener: " + message(error));
            return -1;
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

    private PortAttempt map(int port, TransportProtocol transport) {
        return map(port, port, transport);
    }

    private PortAttempt map(int internalPort, int externalPort, TransportProtocol transport) {
        PortMappingRequest request = PortMappingRequest.of(internalPort, transport, "NMPF");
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
                return new PortAttempt(request, null, "Server stopped before mapping completed");
            }
            String external = result.getExternalAddress() == null ? ""
                    : " (external " + result.getExternalAddress().getHostAddress() + ")";
            writeLog(0, "Mapped " + transport + " port " + externalPort
                    + " to " + internalPort + " via " + result.getProtocol() + external + ".");
            scheduleRenewal(mapped);
            return new PortAttempt(request, mapped, null);
        } catch (Exception error) {
            String detail = message(error);
            writeLog(2, "Map: " + transport + " port " + externalPort + ": " + detail);
            return new PortAttempt(request, null, detail);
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

    static final class PortAttempt {
        final PortMappingRequest request;
        final MappedPort mapping;
        final String failure;

        PortAttempt(PortMappingRequest request, MappedPort mapping, String failure) {
            this.request = request;
            this.mapping = mapping;
            this.failure = failure;
        }

        boolean isOpened() { return mapping != null; }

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
