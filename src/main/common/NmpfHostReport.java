package io.github.that1tg.nmpf.core;

import io.github.that1tg.nmpflib.TransportProtocol;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.util.Collection;
import java.util.List;
import java.util.logging.Logger;

final class NmpfHostReport {
    private NmpfHostReport() {}

    static String build(List<NmpfRuntime.MappedPort> mappings, int expected, boolean hideWan) {
        InetAddress wan = null;
        for (NmpfRuntime.MappedPort mapped : mappings) {
            wan = mapped.result.getExternalAddress();
            if (wan != null && !wan.isAnyLocalAddress()) break;
        }
        StringBuilder out = new StringBuilder("NMPF server report\nLAN IP: ")
                .append(localAddress());
        if (!hideWan) out.append("\nWAN IP: ")
                .append(wan == null ? "unavailable" : wan.getHostAddress());
        boolean success = expected > 0 && mappings.size() == expected;
        return out.append("\nSERVER STATE: ").append(success ? "SUCCESS" : "FAILURE").toString();
    }

    static void publish(Object server, String report, Logger log) {
        String name = server == null ? "" : server.getClass().getName();
        if (!name.contains("IntegratedServer") && !name.endsWith(".class_1132")) {
            log.info(report.replace('\n', ' '));
            return;
        }
        try {
            server.getClass().getMethod("execute", Runnable.class).invoke(server, (Runnable) () -> {
                try {
                    Object manager = call(server, "getPlayerList", "getPlayerManager", "method_3760");
                    Object players = call(manager, "getPlayers", "method_14571", "getPlayerList");
                    if (!(players instanceof Collection) || ((Collection<?>) players).isEmpty())
                        throw new IllegalStateException("host is not online");
                    sendChat(((Collection<?>) players).iterator().next(), report);
                    log.info("NMPF status report delivered to the integrated-server host.");
                } catch (Exception error) {
                    log.warning("NMPF private host report failed: " + error.getMessage());
                }
            });
        } catch (Exception error) {
            log.warning("NMPF could not schedule host report: " + error.getMessage());
        }
    }

    private static void sendChat(Object player, String message) throws Exception {
        String[] types = {"net.minecraft.network.chat.Component", "net.minecraft.class_2561", "net.minecraft.text.Text"};
        Exception last = null;
        for (String name : types) try {
            Class<?> type = Class.forName(name);
            Object text = literal(type, message);
            for (String method : new String[] {"sendSystemMessage", "sendMessage", "method_7353"})
                for (Class<?>[] signature : new Class<?>[][] {{type}, {type, boolean.class}, {type, java.util.UUID.class}})
                    try {
                        Object[] args = signature.length == 1 ? new Object[] {text}
                                : new Object[] {text, signature[1] == boolean.class ? false : null};
                        player.getClass().getMethod(method, signature).invoke(player, args);
                        return;
                    } catch (NoSuchMethodException ignored) {}
        } catch (Exception error) { last = error; }
        if (last != null) throw last;
        throw new NoSuchMethodException("Minecraft player chat API");
    }

    private static Object literal(Class<?> type, String value) throws Exception {
        for (String method : new String[] {"literal", "of", "method_30163", "method_43470", "method_10851"})
            try { return type.getMethod(method, String.class).invoke(null, value); }
            catch (NoSuchMethodException ignored) {}
        throw new NoSuchMethodException("Minecraft text literal factory");
    }

    private static Object call(Object target, String... names) throws Exception {
        for (String name : names) try { return target.getClass().getMethod(name).invoke(target); }
        catch (NoSuchMethodException ignored) {}
        throw new NoSuchMethodException(names[0]);
    }

    private static String localAddress() {
        try (DatagramSocket socket = new DatagramSocket()) {
            socket.connect(InetAddress.getByName("1.1.1.1"), 53);
            return socket.getLocalAddress().getHostAddress();
        } catch (Exception ignored) { return "unavailable"; }
    }
}
