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
    public interface Log {
        void log(int level, String message);
    }

    public static Log jul(final Logger logger) {
        return (level, message) -> {
            if (level == 0) logger.info(message);
            else if (level == 1) logger.warning(message);
            else logger.severe(message);
        };
    }

    private final Path directory;
    private final Log log;
    private final Object reportServer;
    private NmpfClient client = NmpfClient.create();
    private MappingProtocol mappingProtocol;
    private List<MappedPort> mappings = new ArrayList<MappedPort>();
    private int[] tcp = {25565}, udp = {19132};
    private boolean closeOnStop = true, started;
    private volatile boolean stopped;
    private ScheduledExecutorService executor;
    private Thread shutdownHook, networkThread, cleanupThread, reportThread;

    public NmpfRuntime(Path directory, Log log) {
        this(directory, log, null);
    }

    public NmpfRuntime(Path directory, Log log, Object server) {
        if (directory == null || log == null) throw new IllegalArgumentException("directory and log required");
        this.directory = directory;
        this.log = log;
        this.reportServer = server;
    }

    public static NmpfRuntime start(Path directory) {
        return start(directory, null);
    }

    public static NmpfRuntime start(Path directory, Object server) {
        NmpfRuntime runtime = new NmpfRuntime(directory, jul(Logger.getLogger("NMPF")), server);
        runtime.start();
        return runtime;
    }

    public void start() {
        synchronized (this) {
            if (started || stopped) return;
            started = true;
        }
        try { Files.deleteIfExists(Paths.get(System.getProperty("java.io.tmpdir", "."), "nmpf-shutdown.log")); }
        catch (Exception ignored) {}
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
                if (Thread.currentThread() == cleanupThread) return;
                while (cleanupThread != null) {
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
        Thread reporter = reportThread;
        if (reporter != null) reporter.interrupt();
        try {
            shutdownLog("Shutdown requested.");
            if (shutdownHook != null) {
                try { Runtime.getRuntime().removeShutdownHook(shutdownHook); }
                catch (RuntimeException ignored) {}
            }
            if (service != null) {
                service.shutdown();
                if (Thread.currentThread() != networkThread) try {
                    if (!service.awaitTermination(10, TimeUnit.SECONDS)) {
                        shutdownLog("Network worker exceeded the graceful shutdown window; interrupting it.");
                        service.shutdownNow();
                        if (!service.awaitTermination(5, TimeUnit.SECONDS))
                            shutdownLog("Network worker is still active; late mapping results will be closed on arrival.");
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
            if (!closeOnStop) {
                shutdownLog("Leaving mappings open.");
                return;
            }
            for (int i = remaining.size() - 1; i >= 0; i--) unmap(remaining.get(i));
        } finally {
            try { shutdownLog("Cleanup done."); }
            finally {
                synchronized (this) {
                    cleanupThread = null;
                    notifyAll();
                }
                if (interrupted) Thread.currentThread().interrupt();
            }
        }
    }

    private void readConfig() throws IOException {
        Files.createDirectories(directory);
        Path config = directory.resolve("config.txt");
        Path parent = directory.getParent();
        if (!Files.exists(config) && parent != null) {
            Path previous = parent.resolve("UPnP").resolve("config.txt");
            if (Files.isRegularFile(previous)) {
                Files.copy(previous, config);
            }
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
        if (configuredGateway != null)
            client = NmpfClient.forGateway(configuredGateway);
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
            if (stopped) return;
            if (tcp.length + udp.length == 0) return;
            for (int port : tcp) map(port, TransportProtocol.TCP);
            for (int port : udp) map(port, TransportProtocol.UDP);
        } finally {
            writeLog(0, "Port mapping attempts finished.");
            startStatusReport();
        }
    }

    private void startStatusReport() {
        final int expected = tcp.length + udp.length;
        if (expected == 0 || stopped || !NmpfClientOptions.showHostReport) return;
        final List<NmpfHostReport.Endpoint> endpoints = new ArrayList<NmpfHostReport.Endpoint>();
        synchronized (this) {
            if (stopped) return;
            for (MappedPort mapped : mappings)
                endpoints.add(new NmpfHostReport.Endpoint(mapped.request.getProtocol(), mapped.result));
        }
        final boolean showLan = NmpfClientOptions.showLanIp;
        final boolean hideWan = NmpfClientOptions.hideWanIp;
        final boolean checkStatus = NmpfClientOptions.checkServerStatus;
        Thread reporter = new Thread(() -> {
            try {
                String report = NmpfHostReport.build(endpoints, expected, showLan, hideWan, checkStatus);
                if (!stopped && !Thread.currentThread().isInterrupted())
                    NmpfHostReport.publish(reportServer, report, log);
            } catch (RuntimeException error) {
                writeLog(1, "Status report failed: " + message(error));
            }
        }, "NMPF-Status-Check");
        reporter.setDaemon(true);
        synchronized (this) {
            if (stopped) return;
            reportThread = reporter;
        }
        reporter.start();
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
        delay = Math.max(30L, (long)(delay * (0.90 + Math.random() * 0.10)));
        ScheduledExecutorService service;
        synchronized (this) {
            if (stopped || !mappings.contains(mapped)) return;
            service = executor;
        }
        if (service == null || service.isShutdown()) return;
        try { service.schedule(() -> renewMapping(mapped), delay, TimeUnit.SECONDS); }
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
            scheduleRetry(mapped, 30L);
        }
    }

    private void scheduleRetry(MappedPort mapped, long seconds) {
        ScheduledExecutorService service;
        synchronized (this) {
            if (stopped || !mappings.contains(mapped)) return;
            service = executor;
        }
        if (service == null || service.isShutdown()) return;
        try { service.schedule(() -> renewMapping(mapped), seconds, TimeUnit.SECONDS); }
        catch (RejectedExecutionException ignored) {}
    }

    private void unmap(MappedPort mapped) {
        Throwable failure = null;
        for (int attempt = 0; attempt < 2; attempt++) {
            try {
                client.unmap(mapped.request, mapped.result);
                shutdownLog("Closed " + mapped.request.getProtocol() + " port "
                        + mapped.request.getExternalPort() + ".");
                return;
            } catch (NmpfException e) {
                failure = e;
            } catch (RuntimeException e) {
                failure = e;
            }
        }
        shutdownLog("Close port " + mapped.request.getExternalPort() + ": " + message(failure));
    }

    private void shutdownLog(String message) {
        String line = "[NMPF] " + message;
        try {
            Files.write(Paths.get(System.getProperty("java.io.tmpdir", "."), "nmpf-shutdown.log"),
                    (line + "\n").getBytes(StandardCharsets.UTF_8),
                    StandardOpenOption.CREATE, StandardOpenOption.APPEND);
        } catch (Exception ignored) {}
        writeLog(0, line);
    }

    private void writeLog(int level, String message) {
        try { log.log(level, message); } catch (RuntimeException ignored) {}
    }

    private static String message(Throwable error) {
        String message = error.getMessage();
        return message == null ? error.getClass().getSimpleName() : message;
    }

    private static final class MappedPort {
        final PortMappingRequest request;
        volatile PortMappingResult result;
        MappedPort(PortMappingRequest request, PortMappingResult result) {
            this.request = request;
            this.result = result;
        }
    }
}
