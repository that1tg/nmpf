package io.github.that1tg.nmpf.core;

import io.github.that1tg.nmpflib.TransportProtocol;
import java.io.InputStream;
import java.net.DatagramSocket;
import java.net.HttpURLConnection;
import java.net.InetAddress;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.Collection;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.logging.Logger;

final class NmpfHostReport {
    private NmpfHostReport() {}

    static String build(List<NmpfRuntime.MappedPort> mappings, int expected, boolean hideWan) {
        InetAddress wan = null;
        for (NmpfRuntime.MappedPort mapped : mappings) {
            InetAddress address = mapped.result.getExternalAddress();
            if (address != null && !address.isAnyLocalAddress()) { wan = address; break; }
        }
        StringBuilder out = new StringBuilder("NMPF server report");
        out.append("\nLAN IP: ").append(localAddress());
        if (!hideWan) out.append("\nWAN IP: ").append(wan == null ? "unavailable" : wan.getHostAddress());
        boolean success = expected > 0 && mappings.size() == expected;
        for (NmpfRuntime.MappedPort mapped : mappings)
            success &= wan != null && status(wan.getHostAddress(), mapped.result.getExternalPort(),
                    mapped.request.getProtocol() == TransportProtocol.UDP);
        return out.append("\nSERVER STATE: ").append(success ? "SUCCESS" : "FAILURE").toString();
    }

    static void publish(Object server, String report, Logger log) {
        String serverName = server == null ? "" : server.getClass().getName();
        if (!(serverName.contains("IntegratedServer") || serverName.endsWith(".class_1132"))) {
            log.info(report.replace('\n', ' '));
            return;
        }
        Thread retry = new Thread(() -> retryPrivateHostReport(server, report, log),
                "NMPF-Host-Report");
        retry.setDaemon(true);
        retry.start();
    }

    /** The server is discovered before the local player is necessarily online; retry on its thread. */
    private static void retryPrivateHostReport(Object server, String report, Logger log) {
        Throwable lastError = null;
        for (int attempt = 0; attempt < 60 && !Thread.currentThread().isInterrupted(); attempt++) {
            FutureTask<Boolean> task = new FutureTask<>(() -> {
                sendToHost(server, report);
                return Boolean.TRUE;
            });
            try {
                server.getClass().getMethod("execute", Runnable.class).invoke(server, task);
                if (Boolean.TRUE.equals(task.get(2, TimeUnit.SECONDS))) {
                    log.info("NMPF status report delivered privately to the integrated-server host.");
                    return;
                }
            } catch (TimeoutException timeout) {
                task.cancel(false);
                lastError = timeout;
            } catch (Exception error) {
                lastError = rootCause(error);
            }
            try { Thread.sleep(500L); }
            catch (InterruptedException error) {
                Thread.currentThread().interrupt();
                return;
            }
        }
        log.warning("NMPF could not deliver its private host report after retrying"
                + (lastError == null ? "." : ": " + message(lastError)));
    }

    private static void sendToHost(Object server, String report) throws Exception {
        Object players = call(server, new String[] {
                "getPlayerList", "getPlayerManager", "method_3760"
        });
        Object player = null;
        try {
            UUID id = localPlayerId(server);
            player = call(players, new String[] { "getPlayer", "method_14602" }, UUID.class, id);
        } catch (Exception ignored) {}
        if (player == null) {
            Object online = call(players, new String[] { "getPlayers", "method_14571", "getPlayerList" });
            if (online instanceof List && !((List<?>) online).isEmpty()) player = ((List<?>) online).get(0);
        }
        if (player == null) throw new IllegalStateException("integrated-server host is not online yet");
        sendChat(player, report);
    }

    private static UUID localPlayerId(Object server) throws Exception {
        for (Class<?> type = server.getClass(); type != null; type = type.getSuperclass()) {
            for (String name : new String[] { "field_5521", "localPlayerUuid", "uuid" }) try {
                java.lang.reflect.Field field = type.getDeclaredField(name);
                field.setAccessible(true);
                Object value = field.get(server);
                if (value instanceof UUID) return (UUID) value;
            } catch (NoSuchFieldException ignored) {}
        }
        throw new NoSuchFieldException("integrated-server host UUID is not initialized yet");
    }

    private static void sendChat(Object player, String message) throws Exception {
        Exception lastError = null;
        String[] textTypes = {
                "net.minecraft.network.chat.Component",
                "net.minecraft.class_2561",
                "net.minecraft.text.Text"
        };
        for (String name : textTypes) try {
            Class<?> type = Class.forName(name);
            Object text = literal(type, message);
            String[] methods = name.endsWith(".Component")
                    ? new String[] { "sendSystemMessage", "sendMessage" }
                    : new String[] { "method_7353", "sendMessage", "sendSystemMessage" };
            for (String method : methods) {
                try {
                    player.getClass().getMethod(method, type).invoke(player, text);
                    return;
                } catch (NoSuchMethodException missingOneArgument) {
                    try {
                        player.getClass().getMethod(method, type, boolean.class).invoke(player, text, false);
                        return;
                    } catch (NoSuchMethodException missingBoolean) {
                        try {
                            player.getClass().getMethod(method, type, UUID.class).invoke(player, text, null);
                            return;
                        } catch (NoSuchMethodException missingUuid) {}
                    }
                }
            }
        } catch (Exception error) {
            lastError = asException(rootCause(error));
        }
        if (lastError != null) throw lastError;
        throw new NoSuchMethodException("Minecraft player chat-message API");
    }

    private static Object literal(Class<?> type, String message) throws Exception {
        for (String method : new String[] {
                "literal", "of", "method_30163", "method_43470", "method_10851"
        }) try {
            return type.getMethod(method, String.class).invoke(null, message);
        } catch (NoSuchMethodException ignored) {}
        throw new NoSuchMethodException("Minecraft text literal factory");
    }

    private static Object call(Object target, String[] names) throws Exception {
        for (String name : names) try {
            return target.getClass().getMethod(name).invoke(target);
        } catch (NoSuchMethodException ignored) {}
        throw new NoSuchMethodException(names[0]);
    }

    private static Object call(Object target, String[] names, Class<?> type, Object argument) throws Exception {
        for (String name : names) try {
            return target.getClass().getMethod(name, type).invoke(target, argument);
        } catch (NoSuchMethodException ignored) {}
        throw new NoSuchMethodException(names[0]);
    }

    private static String localAddress() {
        try (DatagramSocket socket = new DatagramSocket()) {
            socket.connect(InetAddress.getByName("1.1.1.1"), 53);
            return socket.getLocalAddress().getHostAddress();
        } catch (Exception ignored) { return "unavailable"; }
    }

    private static boolean status(String address, int port, boolean bedrock) {
        HttpURLConnection connection = null;
        try {
            String host = address.indexOf(':') >= 0 ? "[" + address + "]" : address;
            URL url = new URL("https://api.mcstatus.io/v2/status/" + (bedrock ? "bedrock" : "java")
                    + "/" + host + ":" + port + "?query=false&timeout=3");
            connection = (HttpURLConnection) url.openConnection();
            connection.setInstanceFollowRedirects(false);
            connection.setConnectTimeout(3500);
            connection.setReadTimeout(3500);
            if (connection.getResponseCode() != 200) return false;
            try (InputStream in = connection.getInputStream()) {
                byte[] bytes = new byte[4096];
                int count = 0, read;
                while (count < bytes.length && (read = in.read(bytes, count, bytes.length - count)) > 0)
                    count += read;
                if (count == 0) return false;
                String json = new String(bytes, 0, count, StandardCharsets.UTF_8);
                return json.contains("\"online\":true") || json.contains("\"online\": true");
            }
        } catch (Exception ignored) { return false; }
        finally { if (connection != null) connection.disconnect(); }
    }

    private static Throwable rootCause(Throwable error) {
        Throwable current = error;
        while (current != null && current.getCause() != null
                && (current instanceof java.lang.reflect.InvocationTargetException
                    || current instanceof ExecutionException
                    || current instanceof java.util.concurrent.CompletionException))
            current = current.getCause();
        return current == null ? error : current;
    }

    private static Exception asException(Throwable error) {
        return error instanceof Exception ? (Exception) error : new IllegalStateException(error);
    }

    private static String message(Throwable error) {
        Throwable cause = rootCause(error);
        String detail = cause.getMessage();
        return cause.getClass().getSimpleName()
                + (detail == null || detail.isEmpty() ? "" : ": " + detail);
    }
}
