package io.github.that1tg.nmpf.core;

import io.github.that1tg.nmpflib.MappingProtocol;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.net.SocketTimeoutException;
import java.net.ServerSocket;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import java.util.logging.Logger;
import org.junit.Assume;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import static org.junit.Assert.*;

public class NmpfRuntimeTest {
    @Rule public final TemporaryFolder temporary = new TemporaryFolder();

    @Test public void automaticMappingFallbackUsesUpnpThenNatPmpThenPcp() {
        assertArrayEquals(new MappingProtocol[] {
                MappingProtocol.UPNP_IGD, MappingProtocol.NAT_PMP, MappingProtocol.PCP
        }, io.github.that1tg.nmpflib.NmpfClient.automaticProtocolOrder());
    }

    @Test public void rejectsMalformedCleanupSettingBeforeStartingNetworkTasks() throws Exception {
        Path directory = temporary.newFolder().toPath();
        Files.write(directory.resolve("config.txt"), Collections.singletonList(
                "close-ports-on-stop: maybe"), StandardCharsets.UTF_8);
        List<String> messages = Collections.synchronizedList(new ArrayList<String>());
        NmpfRuntime runtime = new NmpfRuntime(directory, logger(messages::add));

        runtime.start();

        assertTrue(messages.toString(), contains(messages, "close-ports-on-stop must be true or false"));
        assertFalse(messages.toString(), contains(messages, "NMPF starting."));
        runtime.stop();
        assertTrue(messages.toString(), contains(messages, "Cleanup done."));
    }

    @Test public void readsYamlStyleConfigWithCaseInsensitiveKeysQuotesAndInlineComments() throws Exception {
        Path directory = temporary.newFolder().toPath();
        Files.write(directory.resolve("config.txt"), java.util.Arrays.asList(
                "# Existing user config",
                "Protocol: \"pcp\" # force PCP",
                "TCP: '' # no TCP mappings",
                "UDP: \"\" # no UDP mappings",
                "close-ports-on-stop: 'true'"), StandardCharsets.UTF_8);
        List<String> messages = Collections.synchronizedList(new ArrayList<String>());
        NmpfRuntime runtime = new NmpfRuntime(directory, logger(messages::add));

        runtime.start();
        assertTrue(messages.toString(), contains(messages, "NMPF starting."));
        runtime.stop();
        assertTrue(messages.toString(), contains(messages, "Cleanup done."));
    }

    @Test public void stopsWhenConfigurationDirectoryCannotBeCreated() throws Exception {
        Path notDirectory = temporary.newFile().toPath();
        List<String> messages = Collections.synchronizedList(new ArrayList<String>());
        NmpfRuntime runtime = new NmpfRuntime(notDirectory, logger(messages::add));

        runtime.start();

        assertTrue(messages.toString(), contains(messages, "Config:"));
        assertFalse(messages.toString(), contains(messages, "NMPF starting."));
        runtime.stop();
        assertTrue(messages.toString(), contains(messages, "Cleanup done."));
    }

    @Test public void throwingLoggerCannotAbortStartupOrCleanup() throws Exception {
        Path directory = temporary.newFolder().toPath();
        Files.write(directory.resolve("config.txt"), java.util.Arrays.asList(
                "close-ports-on-stop: true", "tcp: ''", "udp: ''"), StandardCharsets.UTF_8);
        NmpfRuntime runtime = new NmpfRuntime(directory, logger(message -> {
            throw new IllegalStateException("simulated logger failure");
        }));

        runtime.start();
        runtime.stop();
    }

    @Test public void stopRacingStartupDoesNotSubmitToShutdownExecutor() throws Exception {
        Path directory = temporary.newFolder().toPath();
        CountDownLatch startingLog = new CountDownLatch(1);
        CountDownLatch releaseStartup = new CountDownLatch(1);
        AtomicReference<Throwable> failure = new AtomicReference<Throwable>();
        NmpfRuntime runtime = new NmpfRuntime(directory, logger(message -> {
            if ("NMPF starting.".equals(message)) {
                startingLog.countDown();
                try { releaseStartup.await(); }
                catch (InterruptedException e) { Thread.currentThread().interrupt(); }
            }
        }));
        Thread starter = new Thread(() -> {
            try { runtime.start(); }
            catch (Throwable error) { failure.set(error); }
        }, "NMPF-test-start");
        starter.start();

        assertTrue("startup did not reach its log callback", startingLog.await(2, TimeUnit.SECONDS));
        runtime.stop();
        releaseStartup.countDown();
        starter.join(2000);

        assertFalse("startup thread remained alive", starter.isAlive());
        assertNull("startup failed while racing shutdown", failure.get());
    }

    @Test public void concurrentStopWaitsForCleanupOwner() throws Exception {
        Path directory = temporary.newFolder().toPath();
        Files.write(directory.resolve("config.txt"), Collections.singletonList(
                "close-ports-on-stop: maybe"), StandardCharsets.UTF_8);
        CountDownLatch cleanupEntered = new CountDownLatch(1);
        CountDownLatch allowCleanup = new CountDownLatch(1);
        CountDownLatch secondReturned = new CountDownLatch(1);
        NmpfRuntime runtime = new NmpfRuntime(directory, logger(message -> {
            if (message.contains("Shutdown requested.")) {
                cleanupEntered.countDown();
                try { allowCleanup.await(); }
                catch (InterruptedException e) { Thread.currentThread().interrupt(); }
            }
        }));
        runtime.start();

        Thread first = new Thread(runtime::stop, "NMPF-test-stop-1");
        first.start();
        assertTrue("first stop did not enter cleanup", cleanupEntered.await(2, TimeUnit.SECONDS));

        Thread second = new Thread(() -> {
            runtime.stop();
            secondReturned.countDown();
        }, "NMPF-test-stop-2");
        second.start();
        assertFalse("second stop returned before cleanup completed",
                secondReturned.await(100, TimeUnit.MILLISECONDS));

        allowCleanup.countDown();
        assertTrue("second stop did not finish", secondReturned.await(2, TimeUnit.SECONDS));
        first.join(2000);
        second.join(2000);
        assertFalse("first stop thread remained alive", first.isAlive());
        assertFalse("second stop thread remained alive", second.isAlive());
    }

    @Test public void reentrantStopFromLoggerDoesNotDeadlock() throws Exception {
        Path directory = temporary.newFolder().toPath();
        Files.write(directory.resolve("config.txt"), Collections.singletonList(
                "close-ports-on-stop: maybe"), StandardCharsets.UTF_8);
        AtomicReference<NmpfRuntime> reference = new AtomicReference<NmpfRuntime>();
        CountDownLatch cleanupDone = new CountDownLatch(1);
        NmpfRuntime runtime = new NmpfRuntime(directory, logger(message -> {
            if (message.contains("Shutdown requested.")) reference.get().stop();
            if (message.contains("Cleanup done.")) cleanupDone.countDown();
        }));
        reference.set(runtime);
        runtime.start();

        Thread stopper = new Thread(runtime::stop, "NMPF-test-reentrant-stop");
        stopper.start();
        assertTrue("reentrant stop blocked cleanup", cleanupDone.await(2, TimeUnit.SECONDS));
        stopper.join(2000);
        assertFalse("cleanup thread remained alive", stopper.isAlive());
    }

    @Test public void migratesLegacyGeyserConfigSpecValueIntoGenericUdpPorts() throws Exception {
        Path configDirectory = temporary.newFolder().toPath();
        Path config = configDirectory.resolve("nmpf-client.toml");
        Files.write(config, java.util.Arrays.asList(
                "[client]",
                "hideWanIp = false",
                "geyserPort = \"19133\"",
                "otherServices = \"UDP 24454 Simple Voice Chat; TCP 8100 BlueMap\""),
                StandardCharsets.UTF_8);

        NmpfRuntime.migrateLegacySpecConfig(configDirectory);

        List<String> migrated = Files.readAllLines(config, StandardCharsets.UTF_8);
        String saved = String.join("\\n", migrated);
        assertFalse(saved.contains("geyserPort"));
        assertTrue(saved.contains("hideWanIp = false"));
        assertTrue(saved.contains("otherServices = \"UDP 24454; TCP 8100; UDP 19133\""));
        assertEquals("UDP 24454; TCP 8100; UDP 19133",
                NmpfRuntime.otherServicesOption);
    }

    @Test public void detectsLocalTcpListenersBeforeForwarding() throws Exception {
        int port;
        try (ServerSocket listener = new ServerSocket(0, 8, InetAddress.getByName("127.0.0.1"))) {
            port = listener.getLocalPort();
            assertTrue(NmpfRuntime.hasTcpListener(port));
        }
        assertFalse(NmpfRuntime.hasTcpListener(port));
    }

    @Test public void removesRouterAssignedNatPmpMappingOnStop() throws Exception {
        final DatagramSocket gateway;
        try {
            gateway = new DatagramSocket(5351, InetAddress.getByName("127.0.0.1"));
        } catch (Exception unavailable) {
            Assume.assumeNoException("UDP port 5351 is unavailable for the isolated gateway test", unavailable);
            return;
        }
        gateway.setSoTimeout(200);
        final ServerSocket localServer = new ServerSocket(0, 8, InetAddress.getByName("127.0.0.1"));
        CountDownLatch mapped = new CountDownLatch(1);
        CountDownLatch unmapped = new CountDownLatch(1);
        AtomicInteger deleteAttempts = new AtomicInteger();
        AtomicInteger deletedExternalPort = new AtomicInteger();
        Thread router = new Thread(() -> {
            while (!gateway.isClosed()) {
                try {
                    byte[] request = new byte[32];
                    DatagramPacket incoming = new DatagramPacket(request, request.length);
                    gateway.receive(incoming);
                    int operation = request[1] & 255;
                    int internalPort = (request[4] & 255) << 8 | request[5] & 255;
                    int externalPort = (request[6] & 255) << 8 | request[7] & 255;
                    long lifetime = (long)(request[8] & 255) << 24
                            | (long)(request[9] & 255) << 16
                            | (long)(request[10] & 255) << 8 | request[11] & 255L;
                    byte[] response = new byte[16];
                    response[1] = (byte)(128 + operation);
                    response[8] = (byte)(internalPort >>> 8);
                    response[9] = (byte)internalPort;
                    int assignedPort = lifetime == 0 ? externalPort : internalPort + 1;
                    response[10] = (byte)(assignedPort >>> 8);
                    response[11] = (byte)assignedPort;
                    if (lifetime == 0 && deleteAttempts.incrementAndGet() == 1) {
                        response[3] = 3; // Simulate a transient router failure; runtime must retry.
                    } else {
                        response[12] = (byte)(lifetime >>> 24);
                        response[13] = (byte)(lifetime >>> 16);
                        response[14] = (byte)(lifetime >>> 8);
                        response[15] = (byte)lifetime;
                        if (lifetime == 0) {
                            deletedExternalPort.set(externalPort);
                            unmapped.countDown();
                        } else mapped.countDown();
                    }
                    gateway.send(new DatagramPacket(response, response.length,
                            incoming.getAddress(), incoming.getPort()));
                } catch (SocketTimeoutException ignored) {
                } catch (Exception closed) {
                    if (!gateway.isClosed()) throw new RuntimeException(closed);
                }
            }
        }, "NMPF-test-router");
        router.setDaemon(true);
        router.start();

        Path directory = temporary.newFolder().toPath();
        Files.write(directory.resolve("config.txt"), java.util.Arrays.asList(
                "close-ports-on-stop: true", "gateway: 127.0.0.1",
                "protocol: natpmp", "tcp: '" + localServer.getLocalPort() + "'", "udp: ''", "other-services: ''"), StandardCharsets.UTF_8);
        List<String> messages = Collections.synchronizedList(new ArrayList<String>());
        NmpfRuntime runtime = new NmpfRuntime(directory, logger(messages::add));
        try {
            runtime.start();
            assertTrue("NAT-PMP mapping was not created", mapped.await(5, TimeUnit.SECONDS));
            runtime.stop();
            assertTrue("NAT-PMP mapping was not removed", unmapped.await(5, TimeUnit.SECONDS));
            assertEquals("cleanup must use the router-assigned external port",
                    localServer.getLocalPort() + 1, deletedExternalPort.get());
            assertEquals("cleanup should retry one transient router failure", 2, deleteAttempts.get());
            assertTrue(messages.toString(), contains(messages, "Cleanup done."));
        } finally {
            runtime.stop();
            gateway.close();
            localServer.close();
            router.join(1000);
        }
    }


    @Test public void mapsJavaAndAdditionalPortsConcurrently() throws Exception {
        final DatagramSocket gateway;
        try {
            gateway = new DatagramSocket(5351, InetAddress.getByName("127.0.0.1"));
        } catch (Exception unavailable) {
            Assume.assumeNoException("UDP port 5351 is unavailable for the isolated gateway test", unavailable);
            return;
        }
        gateway.setSoTimeout(200);
        final ServerSocket localServer = new ServerSocket(0, 8, InetAddress.getByName("127.0.0.1"));
        final CountDownLatch allMappingRequestsReceived = new CountDownLatch(1);
        final CountDownLatch allMappingsCompleted = new CountDownLatch(3);
        final List<DatagramPacket> initial = new ArrayList<DatagramPacket>();
        Thread router = new Thread(() -> {
            while (!gateway.isClosed()) {
                try {
                    byte[] request = new byte[32];
                    DatagramPacket incoming = new DatagramPacket(request, request.length);
                    gateway.receive(incoming);
                    long lifetime = (long)(request[8] & 255) << 24
                            | (long)(request[9] & 255) << 16
                            | (long)(request[10] & 255) << 8 | request[11] & 255L;
                    if (lifetime > 0) {
                        synchronized (initial) {
                            if (initial.size() < 3) {
                                initial.add(incoming);
                                if (initial.size() == 3) {
                                    for (DatagramPacket packet : initial) respondNatPmp(gateway, packet);
                                    allMappingRequestsReceived.countDown();
                                }
                            } else {
                                respondNatPmp(gateway, incoming);
                            }
                        }
                    } else {
                        respondNatPmp(gateway, incoming);
                    }
                } catch (SocketTimeoutException ignored) {
                } catch (Exception closed) {
                    if (!gateway.isClosed()) throw new RuntimeException(closed);
                }
            }
        }, "NMPF-parallel-test-router");
        router.setDaemon(true);
        router.start();

        Path directory = temporary.newFolder().toPath();
        Files.write(directory.resolve("config.txt"), java.util.Arrays.asList(
                "nmpf-enabled: true",
                "close-ports-on-stop: true",
                "gateway: 127.0.0.1",
                "protocol: natpmp",
                "ports:",
                "  java: '" + localServer.getLocalPort() + "'",
                "  tcp: ''",
                "  udp: '19132,24454'"), StandardCharsets.UTF_8);
        List<String> messages = Collections.synchronizedList(new ArrayList<String>());
        NmpfRuntime runtime = new NmpfRuntime(directory, logger(message -> {
            messages.add(message);
            if (message.startsWith("Mapped ")) allMappingsCompleted.countDown();
        }));
        try {
            runtime.start();
            assertTrue("all three independent mappings should be sent concurrently",
                    allMappingRequestsReceived.await(1500, TimeUnit.MILLISECONDS));
            assertTrue("all parallel NAT-PMP mappings should complete",
                    allMappingsCompleted.await(4, TimeUnit.SECONDS));
        } finally {
            runtime.stop();
            gateway.close();
            localServer.close();
            router.join(1000);
        }
    }

    private static void respondNatPmp(DatagramSocket gateway, DatagramPacket incoming) throws Exception {
        byte[] request = incoming.getData();
        int operation = request[1] & 255;
        int internalPort = (request[4] & 255) << 8 | request[5] & 255;
        int requestedExternal = (request[6] & 255) << 8 | request[7] & 255;
        long requestedLifetime = (long)(request[8] & 255) << 24
                | (long)(request[9] & 255) << 16
                | (long)(request[10] & 255) << 8 | request[11] & 255L;
        int externalPort = requestedLifetime == 0 ? requestedExternal : internalPort + 1;
        long lifetime = requestedLifetime == 0 ? 0 : 3600;
        byte[] response = new byte[16];
        response[1] = (byte)(128 + operation);
        response[8] = (byte)(internalPort >>> 8);
        response[9] = (byte)internalPort;
        response[10] = (byte)(externalPort >>> 8);
        response[11] = (byte)externalPort;
        response[12] = (byte)(lifetime >>> 24);
        response[13] = (byte)(lifetime >>> 16);
        response[14] = (byte)(lifetime >>> 8);
        response[15] = (byte)lifetime;
        gateway.send(new DatagramPacket(response, response.length,
                incoming.getAddress(), incoming.getPort()));
    }

    private static Logger logger(Consumer<String> consumer) {
        return new Logger("NMPF-test", null) {
            @Override public void info(String message) { consumer.accept(message); }
            @Override public void warning(String message) { consumer.accept(message); }
            @Override public void severe(String message) { consumer.accept(message); }
        };
    }

    private static boolean contains(List<String> messages, String text) {
        synchronized (messages) {
            for (String message : messages) if (message.contains(text)) return true;
        }
        return false;
    }
}
