package io.github.that1tg.nmpflib;

import java.net.InetAddress;
import org.junit.Test;
import static org.junit.Assert.*;

public class GatewayInfoTest {
    @Test public void exposesGatewayAndProtocolCapability() throws Exception {
        InetAddress gateway=InetAddress.getByName("192.168.1.1");
        GatewayInfo info=new GatewayInfo(gateway,MappingProtocol.PCP);
        assertEquals(gateway,info.getGatewayAddress());
        assertEquals(MappingProtocol.PCP,info.getProtocol());
        assertTrue(info.supports(MappingProtocol.PCP));
        assertFalse(info.supports(MappingProtocol.NAT_PMP));
        assertFalse(info.supports(MappingProtocol.UPNP_IGD));
    }
}
