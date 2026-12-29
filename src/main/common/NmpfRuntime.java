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
    private static Path clientOptionsFile;

    public static synchronized void loadClientOptions(Path directory) {
        clientOptionsFile=directory.resolve("client.cfg");
        try {
            int flags=Integer.parseInt(new String(Files.readAllBytes(clientOptionsFile),
                    StandardCharsets.US_ASCII).trim());
            hideWanIp=(flags&4)!=0;
        } catch (Exception ignored) {}
    }

    public static synchronized void saveClientOptions() {
        if (clientOptionsFile==null) return;
        int flags=hideWanIp?4:0;
        try {
            Files.createDirectories(clientOptionsFile.getParent());
            Files.write(clientOptionsFile,Integer.toString(flags).getBytes(StandardCharsets.US_ASCII));
        } catch (Exception ignored) {}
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
        try {
            if (stopped || tcp.length + udp.length == 0 || (isIntegratedServer() && tcp.length == 0)) return;
            if (isIntegratedServer()) {
                int port = openIntegratedServer(tcp.length == 0 ? 25565 : tcp[0]);
                if (port < 1) return;
                tcp = new int[] { port };
                udp = new int[0];
                map(port, TransportProtocol.TCP);
            } else {
                for (int port : tcp) map(port, TransportProtocol.TCP);
                for (int port : udp) map(port, TransportProtocol.UDP);
            }
        } finally {
            writeLog(0, "Port mapping attempts finished.");
            startStatusReport();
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
            FutureTask<Boolean> task = new FutureTask<>(() -> publishIntegratedServer(preferredPort));
            reportServer.getClass().getMethod("execute", Runnable.class).invoke(reportServer, task);
            if (!task.get(10, TimeUnit.SECONDS)) {
                writeLog(2, "Integrated server could not open its TCP listener.");
                return -1;
            }
            return ((Number) invokeNoArgs(reportServer, "getPort", "method_3756")).intValue();
        } catch (Exception error) {
            writeLog(2, "Integrated server listener: " + message(error));
            return -1;
        }
    }

    private boolean publishIntegratedServer(int port) throws Exception {
        for (java.lang.reflect.Method method : reportServer.getClass().getMethods()) {
            Class<?>[] types = method.getParameterTypes();
            if (!(method.getName().equals("publishServer") || method.getName().equals("method_3763"))
                    || types.length != 3 || types[1] != boolean.class || types[2] != int.class
                    || !types[0].isEnum()) continue;
            Object scope = null;
            for (Object value : types[0].getEnumConstants())
                if ("LAN".equals(((Enum<?>) value).name())) scope = value;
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

    private void startStatusReport() {
        int expected=tcp.length+udp.length;
        if (expected==0 || stopped) return;
        List<MappedPort> snapshot;
        synchronized (this) {
            if (stopped) return;
            snapshot=new ArrayList<MappedPort>(mappings);
        }
        boolean hideWan=hideWanIp;
        Thread worker=new Thread(() -> {
            if (stopped) return;
            String report=NmpfHostReport.build(snapshot,expected,hideWan);
            if (!stopped) NmpfHostReport.publish(reportServer,report,log);
        },"NMPF-Status-Report");
        worker.setDaemon(true);
        worker.start();
    }

    private void map(int port, TransportProtocol transport) {
        if (stopped) return;
        PortMappingRequest request = PortMappingRequest.of(port,transport,"NMPF");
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
                else writeLog(0, "Mapped " + transport + " port " + port + " via " + result.getProtocol() + " during shutdown.");
                return;
            }
            String external = result.getExternalAddress() == null ? ""
                    : " (external " + result.getExternalAddress().getHostAddress() + ")";
            writeLog(0, "Mapped " + transport + " port " + port + " via " + result.getProtocol() + external + ".");
            scheduleRenewal(mapped);
        } catch (Exception e) {
            writeLog(2, "Map: " + transport + " port " + port + ": " + message(e));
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
        // Some server launchers close their logging backend before JVM shutdown
        // hooks execute. Integration tests opt into this durable trace so they
        // can still verify that graceful NMPF cleanup ran.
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

    private static String message(Throwable error) {
        String message = error.getMessage();
        return message == null ? error.getClass().getSimpleName() : message;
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
