package io.github.that1tg.nmpf.core;

import io.github.that1tg.nmpflib.PortMappingResult;
import io.github.that1tg.nmpflib.TransportProtocol;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.lang.reflect.Method;
import java.net.DatagramSocket;
import java.net.HttpURLConnection;
import java.net.InetAddress;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.UUID;
import java.util.regex.Pattern;

/** Bounded public reachability checks and private integrated-host reporting. */
final class NmpfHostReport {
    private static final Pattern ONLINE=Pattern.compile("\"online\"\\s*:\\s*true");

    static final class Endpoint {
        final int port;
        final TransportProtocol protocol;
        final InetAddress external;
        Endpoint(TransportProtocol protocol,PortMappingResult result) {
            this.protocol=protocol;
            port=result.getExternalPort();
            external=result.getExternalAddress();
        }
    }

    static String build(List<Endpoint> endpoints,int expected,boolean showLan,
            boolean hideWan,boolean checkStatus) {
        String wan=null;
        for (Endpoint endpoint:endpoints) {
            if (endpoint.external!=null && !endpoint.external.isAnyLocalAddress()) {
                wan=endpoint.external.getHostAddress();
                break;
            }
        }
        if (wan==null) wan=publicAddress();
        boolean success=expected>0 && endpoints.size()==expected;
        StringBuilder report=new StringBuilder("NMPF server report");
        if (showLan) report.append("\nLAN IP: ").append(localAddress());
        if (!hideWan) report.append("\nWAN IP: ").append(wan==null ? "unavailable" : wan);
        if (checkStatus) {
            for (Endpoint endpoint:endpoints) {
                boolean online=wan!=null && status(wan,endpoint.port,endpoint.protocol==TransportProtocol.UDP);
                success &= online;
                report.append("\n").append(endpoint.protocol).append(" ").append(endpoint.port)
                        .append(": ").append(online ? "ONLINE" : "OFFLINE");
            }
        }
        return report.append("\nSERVER STATE: ").append(success ? "SUCCESS" : "FAILURE").toString();
    }

    static void publish(Object server,String report,NmpfRuntime.Log log) {
        if (!isIntegrated(server)) {
            log.log(0,report.replace('\n',' '));
            return;
        }
        try {
            Method execute=server.getClass().getMethod("execute",Runnable.class);
            execute.invoke(server,(Runnable)() -> deliver(server,report,log));
        } catch (Exception error) {
            log.log(1,"NMPF could not schedule its private host report on the server thread.");
        }
    }

    private static boolean isIntegrated(Object server) {
        return server!=null && server.getClass().getName().contains("IntegratedServer");
    }

    private static void deliver(Object server,String report,NmpfRuntime.Log log) {
        try {
            Object profile=invoke(server,"getSingleplayerProfile",new Class<?>[0]);
            Object id=invoke(profile,"getId",new Class<?>[0]);
            Object players;
            try { players=invoke(server,"getPlayerList",new Class<?>[0]); }
            catch (Exception missing) { players=invoke(server,"getPlayerManager",new Class<?>[0]); }
            Object player=invoke(players,"getPlayer",new Class<?>[] {UUID.class},id);
            if (player==null) throw new IllegalStateException("Integrated-server owner is not connected");
            if (!sendChat(player,report)) throw new IllegalStateException("No compatible private chat method");
        } catch (Exception error) {
            log.log(1,"NMPF could not deliver its private host report: "+error.getClass().getSimpleName());
        }
    }

    private static Object invoke(Object target,String name,Class<?>[] types,Object... args) throws Exception {
        if (target==null) throw new IllegalStateException("Missing Minecraft host object");
        Method method=target.getClass().getMethod(name,types);
        return method.invoke(target,args);
    }

    private static boolean sendChat(Object player,String message) {
        String[] names={"net.minecraft.network.chat.Component","net.minecraft.text.Text",
                "net.minecraft.util.text.TextComponentString","net.minecraft.util.ChatComponentText"};
        for (String name:names) try {
            Class<?> type=Class.forName(name);
            Object text;
            if (name.endsWith("TextComponentString") || name.endsWith("ChatComponentText")) {
                text=type.getConstructor(String.class).newInstance(message);
            } else {
                Method factory;
                try { factory=type.getMethod("literal",String.class); }
                catch (NoSuchMethodException missing) { factory=type.getMethod("of",String.class); }
                text=factory.invoke(null,message);
            }
            try {
                invoke(player,"sendSystemMessage",new Class<?>[] {type},text);
                return true;
            } catch (Exception ignored) {}
            try {
                invoke(player,"sendMessage",new Class<?>[] {type},text);
                return true;
            } catch (Exception ignored) {}
            try {
                invoke(player,"sendMessage",new Class<?>[] {type,UUID.class},text,null);
                return true;
            } catch (Exception ignored) {}
        } catch (Exception ignored) {}
        return false;
    }

    private static String localAddress() {
        try (DatagramSocket socket=new DatagramSocket()) {
            socket.connect(InetAddress.getByName("1.1.1.1"),53);
            return socket.getLocalAddress().getHostAddress();
        } catch (Exception ignored) { return "unavailable"; }
    }

    private static String publicAddress() {
        HttpURLConnection connection=null;
        try {
            connection=(HttpURLConnection)new URL("https://api.ipify.org").openConnection();
            connection.setInstanceFollowRedirects(false);
            connection.setConnectTimeout(2500);
            connection.setReadTimeout(2500);
            if (connection.getResponseCode()!=200) return null;
            String address=new String(read(connection.getInputStream(),64),StandardCharsets.UTF_8).trim();
            if (!address.matches("[0-9.]+") && !address.matches("[0-9a-fA-F:]+")) return null;
            return InetAddress.getByName(address).getHostAddress();
        } catch (Exception ignored) { return null; }
        finally { if (connection!=null) connection.disconnect(); }
    }

    private static boolean status(String address,int port,boolean bedrock) {
        HttpURLConnection connection=null;
        try {
            String host=address.indexOf(':')>=0 ? "["+address+"]" : address;
            String kind=bedrock ? "bedrock" : "java";
            URL url=new URL("https://api.mcstatus.io/v2/status/"+kind+"/"+host+":"+port+"?query=false&timeout=3");
            connection=(HttpURLConnection)url.openConnection();
            connection.setInstanceFollowRedirects(false);
            connection.setConnectTimeout(3500);
            connection.setReadTimeout(3500);
            if (connection.getResponseCode()!=200) return false;
            return ONLINE.matcher(new String(read(connection.getInputStream(),16384),
                    StandardCharsets.UTF_8)).find();
        } catch (Exception ignored) { return false; }
        finally { if (connection!=null) connection.disconnect(); }
    }

    private static byte[] read(InputStream input,int limit) throws Exception {
        try (InputStream in=input; ByteArrayOutputStream out=new ByteArrayOutputStream()) {
            byte[] buffer=new byte[1024];
            int count;
            while ((count=in.read(buffer))!=-1) {
                if (out.size()+count>limit) throw new Exception("HTTP response too large");
                out.write(buffer,0,count);
            }
            return out.toByteArray();
        }
    }
}
