package io.github.that1tg.nmpflib;

import org.junit.Test;
import static org.junit.Assert.*;

public class PortMappingRequestTest {
    @Test public void factoryUsesRuntimeDefaults() {
        PortMappingRequest request=PortMappingRequest.of(25565,TransportProtocol.TCP,"NMPF");
        assertEquals(25565,request.getInternalPort());
        assertEquals(25565,request.getExternalPort());
        assertEquals(TransportProtocol.TCP,request.getProtocol());
        assertEquals(3600,request.getLifetimeSeconds());
        assertEquals("NMPF",request.getDescription());
    }
    @Test public void factorySupportsUdp() {
        assertEquals(TransportProtocol.UDP,
                PortMappingRequest.of(19132,TransportProtocol.UDP,"NMPF").getProtocol());
    }
    @Test public void copiesRouterAssignedExternalPort() {
        PortMappingRequest original=PortMappingRequest.of(25565,TransportProtocol.TCP,"NMPF");
        PortMappingRequest renewal=original.withExternalPort(32000);
        assertEquals(25565,renewal.getInternalPort());
        assertEquals(32000,renewal.getExternalPort());
        assertEquals(TransportProtocol.TCP,renewal.getProtocol());
        assertEquals(3600,renewal.getLifetimeSeconds());
    }
    @Test(expected=IllegalArgumentException.class) public void rejectsBadPort() {
        PortMappingRequest.of(0,TransportProtocol.TCP,"NMPF");
    }
    @Test(expected=IllegalArgumentException.class) public void rejectsBadDescription() {
        PortMappingRequest.of(80,TransportProtocol.TCP," ");
    }
}
