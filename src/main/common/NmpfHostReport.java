package io.github.that1tg.nmpf.core;

import io.github.that1tg.nmpflib.PortMappingResult;
import io.github.that1tg.nmpflib.TransportProtocol;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.lang.reflect.Method;
import java.net.DatagramSocket;
import java.net.HttpURLConnection;
import java.net.InetAddress;
import java.net.NetworkInterface;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Enumeration;
import java.util.List;
import java.util.UUID;
import java.util.regex.Pattern;

/** Bounded reachability checks and private status delivery for an integrated-server owner. */
final class NmpfHostReport {
    private static final Pattern ONLINE = Pattern.compile("\"online\"\\s*:\\s*true");

    static final class Endpoint {
        final int port;
        final TransportProtocol transport;
        final InetAddress externalAddress;
        Endpoint(TransportProtocol transport, PortMappingResult result) {
            this.transport = transport;
            this.port = result.getExternalPort();
            this.externalAddress = result.getExternalAddress();
        }
    }

    private NmpfHostReport() {}

    static String build(List<Endpoint> endpoints, int expected,
            boolean showLan, boolean hideWan, boolean checkStatus) {
        String lan = localAddress();
        String wan = externalAddress(endpoints);
        if (wan == null) wan = publicAddress();

        boolean success = expected > 0 && endpoints.size() == expected;
        List<String> statuses = new ArrayList<String>();
        if (checkStatus) {
            for (Endpoint endpoint : endpoints) {
                boolean online = wan != null && status(wan, endpoint.port,
                        endpoint.transport == TransportProtocol.UDP);
                success &= online;
                statuses.add(endpoint.transport + " " + endpoint.port
                        + ": " + (online ? "ONLINE" : "OFFLINE"));
            }
        }

        StringBuilder report = new StringBuilder("NMPF server report");
        if (showLan) report.append("\nLAN IP: ").append(lan);
        if (!hideWan) report.append("\nWAN IP: ").append(wan == null ? "unavailable" : wan);
        for (String status : statuses) report.append("\n").append(status);
        report.append("\nSERVER STATE: ").append(success ? "SUCCESS" : "FAILURE");
        return report.toString();
    }

    static void publish(Object server, String report, NmpfRuntime.Log log) {
        if (isIntegratedServer(server)) {
            if (sendToHost(server, report))
                log.log(0, "NMPF status report delivered privately to the integrated-server owner.");
            else
                log.log(1, "NMPF could not deliver its status report to the integrated-server owner.");
        } else {
            log.log(0, report.replace('\n', ' '));
        }
    }

    private static String externalAddress(List<Endpoint> endpoints) {
        for (Endpoint endpoint : endpoints) {
            if (endpoint.externalAddress != null && !endpoint.externalAddress.isAnyLocalAddress())
                return endpoint.externalAddress.getHostAddress();
        }
        return null;
    }

    private static String localAddress() {
        try (DatagramSocket socket = new DatagramSocket()) {
            socket.connect(InetAddress.getByName("1.1.1.1"), 53);
            InetAddress address = socket.getLocalAddress();
            if (address != null && !address.isAnyLocalAddress()) return address.getHostAddress();
        } catch (Exception ignored) {}
        try {
            Enumeration<NetworkInterface> interfaces = NetworkInterface.getNetworkInterfaces();
            while (interfaces != null && interfaces.hasMoreElements()) {
                NetworkInterface network = interfaces.nextElement();
                if (!network.isUp() || network.isLoopback()) continue;
                Enumeration<InetAddress> addresses = network.getInetAddresses();
                while (addresses.hasMoreElements()) {
                    InetAddress address = addresses.nextElement();
                    if (!address.isLoopbackAddress() && !address.isAnyLocalAddress())
                        return address.getHostAddress();
                }
            }
        } catch (Exception ignored) {}
        return "unavailable";
    }

    private static String publicAddress() {
        HttpURLConnection connection = null;
        try {
            connection = (HttpURLConnection)new URL("https://api.ipify.org").openConnection();
            connection.setInstanceFollowRedirects(false);
            connection.setConnectTimeout(2500);
            connection.setReadTimeout(2500);
            if (connection.getResponseCode() != 200) return null;
            String address = new String(read(connection.getInputStream(), 64), StandardCharsets.UTF_8).trim();
            if (!address.matches("[0-9.]+") && !address.matches("[0-9a-fA-F:]+")) return null;
            return InetAddress.getByName(address).getHostAddress();
        } catch (Exception ignored) {
            return null;
        } finally {
            if (connection != null) connection.disconnect();
        }
    }

    private static boolean status(String address, int port, boolean bedrock) {
        HttpURLConnection connection = null;
        try {
            String host = address.indexOf(':') >= 0 ? "[" + address + "]" : address;
            String type = bedrock ? "bedrock" : "java";
            URL url = new URL("https://api.mcstatus.io/v2/status/" + type + "/"
                    + host + ":" + port + "?query=false&timeout=3");
            connection = (HttpURLConnection)url.openConnection();
            connection.setInstanceFollowRedirects(false);
            connection.setConnectTimeout(3500);
            connection.setReadTimeout(3500);
            if (connection.getResponseCode() != 200) return false;
            String body = new String(read(connection.getInputStream(), 65536), StandardCharsets.UTF_8);
            return ONLINE.matcher(body).find();
        } catch (Exception ignored) {
            return false;
        } finally {
            if (connection != null) connection.disconnect();
        }
    }

    private static byte[] read(InputStream input, int limit) throws Exception {
        try (InputStream in = input; ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            byte[] buffer = new byte[1024];
            int count;
            while ((count = in.read(buffer)) != -1) {
                if (out.size() + count > limit) throw new Exception("HTTP response too large");
                out.write(buffer, 0, count);
            }
            return out.toByteArray();
        }
    }

    private static boolean isIntegratedServer(Object server) {
        if (server == null) return false;
        for (Class<?> type = server.getClass(); type != null; type = type.getSuperclass())
            if (type.getSimpleName().contains("IntegratedServer")) return true;
        return false;
    }

    private static boolean sendToHost(Object server, String message) {
        for (int attempt = 0; attempt < 10 && !Thread.currentThread().isInterrupted(); attempt++) {
            try {
                Object profile = call(server, "getSingleplayerProfile");
                Object players = call(server, "getPlayerList");
                if (players == null) players = call(server, "getPlayerManager");
                Object id = profile == null ? null : call(profile, "getId");
                Object player = id == null || players == null ? null : call(players, "getPlayer", id);
                if (player != null && sendChat(player, message)) return true;
                Thread.sleep(500L);
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                return false;
            } catch (Exception ignored) {
                try { Thread.sleep(500L); }
                catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                    return false;
                }
            }
        }
        return false;
    }

    private static Object call(Object target, String name, Object... args) throws Exception {
        if (target == null) return null;
        for (Method method : target.getClass().getMethods()) {
            if (!method.getName().equals(name) || method.getParameterTypes().length != args.length) continue;
            Class<?>[] parameters = method.getParameterTypes();
            boolean compatible = true;
            for (int i = 0; i < parameters.length; i++) {
                if (args[i] != null && !parameters[i].isAssignableFrom(args[i].getClass())) {
                    compatible = false;
                    break;
                }
            }
            if (compatible) return method.invoke(target, args);
        }
        return null;
    }

    private static boolean sendChat(Object player, String message) {
        String[] candidates = {
            "net.minecraft.network.chat.Component",
            "net.minecraft.text.Text",
            "net.minecraft.util.text.TextComponentString",
            "net.minecraft.util.ChatComponentText"
        };
        for (String className : candidates) {
            try {
                Class<?> textClass = Class.forName(className);
                Object text;
                if (className.endsWith("TextComponentString") || className.endsWith("ChatComponentText")) {
                    text = textClass.getConstructor(String.class).newInstance(message);
                } else {
                    Method factory;
                    try { factory = textClass.getMethod("literal", String.class); }
                    catch (NoSuchMethodException missing) { factory = textClass.getMethod("of", String.class); }
                    text = factory.invoke(null, message);
                }
                for (Method method : player.getClass().getMethods()) {
                    String name = method.getName();
                    Class<?>[] parameters = method.getParameterTypes();
                    if ((name.equals("sendSystemMessage") || name.equals("addChatMessage")
                            || name.equals("func_145747_a")) && parameters.length == 1
                            && parameters[0].isAssignableFrom(text.getClass())) {
                        method.invoke(player, text);
                        return true;
                    }
                    if (name.equals("sendMessage") && parameters.length == 1
                            && parameters[0].isAssignableFrom(text.getClass())) {
                        method.invoke(player, text);
                        return true;
                    }
                    if (name.equals("sendMessage") && parameters.length == 2
                            && parameters[0].isAssignableFrom(text.getClass())
                            && (parameters[1] == boolean.class || parameters[1] == Boolean.class)) {
                        method.invoke(player, text, false);
                        return true;
                    }
                    if (name.equals("sendMessage") && parameters.length == 2
                            && parameters[0].isAssignableFrom(text.getClass())
                            && parameters[1] == UUID.class) {
                        method.invoke(player, text, (Object)null);
                        return true;
                    }
                }
            } catch (Exception ignored) {}
        }
        return false;
    }
}
