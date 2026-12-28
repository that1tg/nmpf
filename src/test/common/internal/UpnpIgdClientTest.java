package io.github.that1tg.nmpflib.internal;

import io.github.that1tg.nmpflib.MappingProtocol;
import io.github.that1tg.nmpflib.PortMappingRequest;
import io.github.that1tg.nmpflib.PortMappingResult;
import io.github.that1tg.nmpflib.TransportProtocol;
import java.io.*;
import java.lang.reflect.Method;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.Test;
import static org.junit.Assert.*;

public class UpnpIgdClientTest {
    @Test public void returnsExternalAddressFromNamespacedSoapResponse() throws Exception {
        String response="<s:Envelope xmlns:s=\"http://schemas.xmlsoap.org/soap/envelope/\">"
                +"<s:Body><u:GetExternalIPAddressResponse xmlns:u=\"urn:schemas-upnp-org:service:WANIPConnection:1\">"
                +"<u:NewExternalIPAddress>203.0.113.8</u:NewExternalIPAddress>"
                +"</u:GetExternalIPAddressResponse></s:Body></s:Envelope>";
        Exchange exchange=map(response,200);
        assertEquals("203.0.113.8",exchange.mapping.getExternalAddress().getHostAddress());
        assertEquals("\"urn:schemas-upnp-org:service:WANIPConnection:1#AddPortMapping\"",exchange.actions.get(0));
        assertEquals("\"urn:schemas-upnp-org:service:WANIPConnection:1#GetExternalIPAddress\"",exchange.actions.get(1));
        assertTrue(exchange.bodies.get(1).contains("<u:GetExternalIPAddress xmlns:u=\""));
    }

    @Test public void missingExternalAddressKeepsMappingSuccessful() throws Exception {
        Exchange exchange=map("<Envelope><Body/></Envelope>",200);
        assertNull(exchange.mapping.getExternalAddress());
        assertEquals(MappingProtocol.UPNP_IGD,exchange.mapping.getProtocol());
    }

    @Test public void failedExternalAddressLookupKeepsMappingSuccessful() throws Exception {
        Exchange exchange=map("<error/>",500);
        assertNull(exchange.mapping.getExternalAddress());
        assertEquals(2,exchange.actions.size());
    }

    private static Exchange map(String response,int status) throws Exception {
        final ServerSocket server=new ServerSocket(0,2,InetAddress.getByName("127.0.0.1"));
        final List<String> actions=Collections.synchronizedList(new ArrayList<String>());
        final List<String> bodies=Collections.synchronizedList(new ArrayList<String>());
        final AtomicReference<Throwable> failure=new AtomicReference<Throwable>();
        Thread worker=new Thread(() -> {
            try {
                for (int i=0;i<2;i++) {
                    try (Socket socket=server.accept()) {
                        socket.setSoTimeout(5000);
                        InputStream in=socket.getInputStream();
                        ByteArrayOutputStream header=new ByteArrayOutputStream();
                        int state=0,b;
                        while ((b=in.read())!=-1) {
                            header.write(b);
                            state=state==0 && b==13 ? 1 : state==1 && b==10 ? 2
                                    : state==2 && b==13 ? 3 : state==3 && b==10 ? 4 : b==13 ? 1 : 0;
                            if (state==4) break;
                        }
                        String h=new String(header.toByteArray(),StandardCharsets.ISO_8859_1);
                        int length=0;
                        for (String line:h.split("\\r?\\n")) {
                            if (line.regionMatches(true,0,"Content-Length:",0,15))
                                length=Integer.parseInt(line.substring(15).trim());
                            if (line.regionMatches(true,0,"SOAPAction:",0,11)) actions.add(line.substring(11).trim());
                        }
                        byte[] body=new byte[length];
                        int n=0;
                        while (n<length) { int read=in.read(body,n,length-n); if (read<0) break; n+=read; }
                        bodies.add(new String(body,0,n,StandardCharsets.UTF_8));
                        byte[] bytes=(i==1 ? response : "").getBytes(StandardCharsets.UTF_8);
                        String statusLine=i==1 && status>=400 ? "HTTP/1.1 500 Error" : "HTTP/1.1 200 OK";
                        OutputStream out=socket.getOutputStream();
                        out.write((statusLine+"\r\nContent-Length: "+bytes.length+"\r\nConnection: close\r\n\r\n")
                                .getBytes(StandardCharsets.US_ASCII));
                        out.write(bytes); out.flush();
                    }
                }
            } catch (Throwable t) { failure.set(t); }
            finally { try { server.close(); } catch (IOException ignored) {} }
        });
        worker.start();
        InetAddress loopback=InetAddress.getByName("127.0.0.1");
        UpnpIgdClient client=new UpnpIgdClient(2000);
        UpnpIgdClient.Service service=new UpnpIgdClient.Service(
                new URL("http://127.0.0.1:"+server.getLocalPort()+"/control"),
                "urn:schemas-upnp-org:service:WANIPConnection:1",loopback,loopback,null);
        Method method=UpnpIgdClient.class.getDeclaredMethod("map",PortMappingRequest.class,UpnpIgdClient.Service.class);
        method.setAccessible(true);
        PortMappingResult mapping=(PortMappingResult)method.invoke(client,
                PortMappingRequest.of(25565,TransportProtocol.TCP,"test"),service);
        worker.join(6000);
        assertFalse("SOAP server did not finish",worker.isAlive());
        if (failure.get()!=null) throw new AssertionError(failure.get());
        return new Exchange(mapping,actions,bodies);
    }

    private static final class Exchange {
        final PortMappingResult mapping;
        final List<String> actions,bodies;
        Exchange(PortMappingResult mapping,List<String> actions,List<String> bodies) {
            this.mapping=mapping; this.actions=actions; this.bodies=bodies;
        }
    }
}
