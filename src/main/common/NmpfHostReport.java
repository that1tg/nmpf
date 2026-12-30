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
        String name = server == null ? "" : server.getClass().getName();
        if (!name.contains("IntegratedServer") && !name.endsWith(".class_1132")) {
            log.info(report.replace('\n', ' '));
            return;
        }
        try {
            server.getClass().getMethod("execute", Runnable.class)
                    .invoke(server, (Runnable) () -> {
                        try {
                            Object manager = call(server, new String[] {
                                    "getPlayerList", "getPlayerManager", "method_3760"
                            });
                            Object online = call(manager, new String[] {
                                    "getPlayers", "method_14571", "getPlayerList"
                            });
                            if (!(online instanceof Collection) || ((Collection<?>) online).isEmpty())
                                throw new IllegalStateException("integrated-server host is not online");
                            sendChat(((Collection<?>) online).iterator().next(), report);
                            log.info("NMPF status report delivered privately to the integrated-server host.");
                        } catch (Exception error) {
                            log.warning("NMPF could not deliver its private host report: " + error.getMessage());
                        }
                    });
        } catch (Exception error) {
            log.warning("NMPF could not schedule its private host report: " + error.getMessage());
        }
    }

    private static void sendChat(Object player, String message) throws Exception {
        String[] types = {
                "net.minecraft.network.chat.Component",
                "net.minecraft.class_2561",
                "net.minecraft.text.Text"
        };
        Exception last = null;
        for (String name : types) try {
            Class<?> type = Class.forName(name);
            Object text = literal(type, message);
            for (String method : new String[] {
                    "sendSystemMessage", "sendMessage", "method_7353"
            }) {
                try {
                    player.getClass().getMethod(method, type).invoke(player, text);
                    return;
                } catch (NoSuchMethodException ignored) {}
                try {
                    player.getClass().getMethod(method, type, boolean.class).invoke(player, text, false);
                    return;
                } catch (NoSuchMethodException ignored) {}
                try {
                    player.getClass().getMethod(method, type, UUID.class).invoke(player, text, null);
                    return;
                } catch (NoSuchMethodException ignored) {}
            }
        } catch (Exception error) { last = error; }
        if (last != null) throw last;
        throw new NoSuchMethodException("Minecraft player chat-message API");
    }

    private static Object literal(Class<?> type, String value) throws Exception {
        for (String method : new String[] {
                "literal", "of", "method_30163", "method_43470", "method_10851"
        }) try {
            return type.getMethod(method, String.class).invoke(null, value);
        } catch (NoSuchMethodException ignored) {}
        throw new NoSuchMethodException("Minecraft text literal factory");
    }

    private static Object call(Object target, String[] names) throws Exception {
        for (String name : names) try {
            return target.getClass().getMethod(name).invoke(target);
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
}
