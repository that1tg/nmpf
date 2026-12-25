package io.github.that1tg.nmpf.core;

import io.github.that1tg.nmpflib.TransportProtocol;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.DatagramSocket;
import java.net.HttpURLConnection;
import java.net.InetAddress;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.UUID;

final class NmpfHostReport {
    private static final Pattern ONLINE=Pattern.compile("\"online\"\\s*:\\s*true");
    private NmpfHostReport() {}

    static String build(List<NmpfRuntime.MappedPort> mappings,int expected,
            boolean showLan,boolean hideWan,boolean checkStatus) {
        InetAddress wan=null;
        for (NmpfRuntime.MappedPort mapped:mappings) {
            InetAddress address=mapped.result.getExternalAddress();
            if (address!=null && !address.isAnyLocalAddress()) { wan=address; break; }
        }
        StringBuilder out=new StringBuilder("NMPF server report");
        if (showLan) out.append("\nLAN IP: ").append(localAddress());
        if (!hideWan) out.append("\nWAN IP: ").append(wan==null?"unavailable":wan.getHostAddress());
        boolean success=expected>0 && mappings.size()==expected;
        if (checkStatus) for (NmpfRuntime.MappedPort mapped:mappings) {
            boolean online=wan!=null && status(wan.getHostAddress(),mapped.result.getExternalPort(),
                    mapped.request.getProtocol()==TransportProtocol.UDP);
            success &= online;
            out.append("\n").append(mapped.request.getProtocol()).append(" ")
                    .append(mapped.result.getExternalPort()).append(": ").append(online?"ONLINE":"OFFLINE");
        }
        return out.append("\nSERVER STATE: ").append(success?"SUCCESS":"FAILURE").toString();
    }

    static void publish(Object server,String report,NmpfRuntime.Log log) {
        if (server==null || !server.getClass().getName().contains("IntegratedServer")) {
            log.log(0,report.replace('\n',' '));
            return;
        }
        try {
            server.getClass().getMethod("execute",Runnable.class)
                    .invoke(server,(Runnable)()->sendToHost(server,report,log));
        } catch (Exception error) {
            log.log(1,"NMPF could not schedule its private host report.");
        }
    }

    private static void sendToHost(Object server,String report,NmpfRuntime.Log log) {
        try {
            Object profile=server.getClass().getMethod("getSingleplayerProfile").invoke(server);
            UUID id=(UUID)profile.getClass().getMethod("getId").invoke(profile);
            Object players;
            try { players=server.getClass().getMethod("getPlayerList").invoke(server); }
            catch (NoSuchMethodException missing) { players=server.getClass().getMethod("getPlayerManager").invoke(server); }
            Object player=players.getClass().getMethod("getPlayer",UUID.class).invoke(players,id);
            if (player==null || !sendChat(player,report)) throw new IllegalStateException();
        } catch (Exception error) {
            log.log(1,"NMPF could not deliver its private host report.");
        }
    }

    private static boolean sendChat(Object player,String message) {
        for (String name:new String[]{"net.minecraft.network.chat.Component","net.minecraft.text.Text"}) try {
            Class<?> type=Class.forName(name);
            Object text=type.getMethod("literal",String.class).invoke(null,message);
            String method=name.endsWith(".Text")?"sendMessage":"sendSystemMessage";
            player.getClass().getMethod(method,type).invoke(player,text);
            return true;
        } catch (Exception ignored) {
            if (name.endsWith(".Text")) try {
                Class<?> type=Class.forName(name);
                Object text=type.getMethod("literal",String.class).invoke(null,message);
                player.getClass().getMethod("sendMessage",type,boolean.class).invoke(player,text,false);
                return true;
            } catch (Exception ignoredAgain) {}
        }
        return false;
    }

    private static String localAddress() {
        try (DatagramSocket socket=new DatagramSocket()) {
            socket.connect(InetAddress.getByName("1.1.1.1"),53);
            return socket.getLocalAddress().getHostAddress();
        } catch (Exception ignored) { return "unavailable"; }
    }

    private static boolean status(String address,int port,boolean bedrock) {
        HttpURLConnection connection=null;
        try {
            String host=address.indexOf(':')>=0?"["+address+"]":address;
            URL url=new URL("https://api.mcstatus.io/v2/status/"+(bedrock?"bedrock":"java")
                    +"/"+host+":"+port+"?query=false&timeout=3");
            connection=(HttpURLConnection)url.openConnection();
            connection.setInstanceFollowRedirects(false);
            connection.setConnectTimeout(3500); connection.setReadTimeout(3500);
            if (connection.getResponseCode()!=200) return false;
            String body=new String(read(connection.getInputStream()),StandardCharsets.UTF_8);
            return body.contains("\\"online\\":true") || body.contains("\\"online\\": true");
        } catch (Exception ignored) { return false; }
        finally { if (connection!=null) connection.disconnect(); }
    }

    private static byte[] read(InputStream input) throws Exception {
        try (InputStream in=input; ByteArrayOutputStream out=new ByteArrayOutputStream()) {
            byte[] buffer=new byte[1024]; int count;
            while ((count=in.read(buffer))!=-1) {
                if (out.size()+count>16384) throw new Exception("Response too large");
                out.write(buffer,0,count);
            }
            return out.toByteArray();
        }
    }
}
