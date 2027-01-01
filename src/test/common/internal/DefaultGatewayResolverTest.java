package io.github.that1tg.nmpflib.internal;

import java.util.List;
import org.junit.Test;
import static org.junit.Assert.*;

public class DefaultGatewayResolverTest {
    @Test public void parsesLinuxV4() {
        List<DefaultGatewayResolver.GatewayRoute> routes=DefaultGatewayResolver.parseLinuxRoutes(
                "default via 192.168.1.254 dev eth0 proto dhcp src 192.168.1.20 metric 100\n");
        assertEquals(1,routes.size());
        assertEquals("192.168.1.254",routes.get(0).gateway.getHostAddress());
    }

    @Test public void parsesLinuxV6() {
        List<DefaultGatewayResolver.GatewayRoute> routes=DefaultGatewayResolver.parseLinuxRoutes(
                "default via 2001:db8::1 dev eth0 proto ra metric 100\n");
        assertEquals(1,routes.size());
        assertEquals("2001:db8:0:0:0:0:0:1",routes.get(0).gateway.getHostAddress());
    }

    @Test public void parsesWindowsV4() {
        List<DefaultGatewayResolver.GatewayRoute> routes=DefaultGatewayResolver.parseWindowsRoutes(
                "Network Destination Netmask Gateway Interface Metric\n"
                +"0.0.0.0 0.0.0.0 192.168.1.254 192.168.1.20 25\n");
        assertEquals(1,routes.size());
        assertEquals("192.168.1.254",routes.get(0).gateway.getHostAddress());
    }

    @Test public void parsesWindowsV6WithInterfaceScope() {
        List<DefaultGatewayResolver.GatewayRoute> routes=DefaultGatewayResolver.parseWindowsIPv6Routes(
                "IPv6 Route Table\nActive Routes:\n"
                +" If Metric Network Destination      Gateway\n"
                +" 12    25 ::/0                     fe80::1\n");
        assertEquals(1,routes.size());
        assertTrue(routes.get(0).gateway instanceof java.net.Inet6Address);
        assertEquals(12,((java.net.Inet6Address)routes.get(0).gateway).getScopeId());
    }

    @Test public void parsesMacDefaultRoute() {
        List<DefaultGatewayResolver.GatewayRoute> routes=DefaultGatewayResolver.parseMacRoute(
                "   gateway: 192.168.1.254\n   interface: en0\n");
        assertEquals(1,routes.size());
        assertEquals("192.168.1.254",routes.get(0).gateway.getHostAddress());
    }

    @Test public void distinguishesDarwinFromWindows() {
        assertTrue(DefaultGatewayResolver.isWindows("windows 11"));
        assertTrue(DefaultGatewayResolver.isWindows("windows server 2022"));
        assertFalse(DefaultGatewayResolver.isWindows("darwin"));
        assertFalse(DefaultGatewayResolver.isWindows("mac os x"));
    }
}
