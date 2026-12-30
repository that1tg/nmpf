package io.github.that1tg.nmpf.core;

import io.github.that1tg.nmpflib.MappingProtocol;
import io.github.that1tg.nmpflib.PortMappingRequest;
import io.github.that1tg.nmpflib.PortMappingResult;
import io.github.that1tg.nmpflib.TransportProtocol;
import java.net.InetAddress;
import java.util.Arrays;
import java.util.List;
import org.junit.Test;
import static org.junit.Assert.*;

public class NmpfHostReportTest {
    @Test public void summarizesGameAndOtherServiceMappingsButReportsFailures() throws Exception {
        NmpfRuntime.PortAttempt java = opened(25565, TransportProtocol.TCP, 25565,
                NmpfRuntime.PortAttempt.Endpoint.JAVA, "Java");
        NmpfRuntime.PortAttempt geyser = opened(19132, TransportProtocol.UDP, 19132,
                NmpfRuntime.PortAttempt.Endpoint.GEYSER, "Geyser");
        NmpfRuntime.PortAttempt voice = opened(24454, TransportProtocol.UDP, 24454,
                NmpfRuntime.PortAttempt.Endpoint.OTHER, "Simple Voice Chat");
        NmpfRuntime.PortAttempt blueMap = failed(8100, TransportProtocol.TCP,
                NmpfRuntime.PortAttempt.Endpoint.OTHER, "BlueMap");

        assertEquals("[NMPF] Ports: Java TCP 25565, Geyser UDP 19132, UDP 24454 (Simple Voice Chat) were opened; failed: TCP 8100 (BlueMap).",
                NmpfHostReport.formatPortSummary(Arrays.asList(java, geyser, voice, blueMap)));
    }

    @Test public void reportsJavaAndGeyserWanStatesAndCachedResults() throws Exception {
        NmpfRuntime.PortAttempt java = opened(25565, TransportProtocol.TCP, 25565,
                NmpfRuntime.PortAttempt.Endpoint.JAVA, "Java");
        NmpfRuntime.PortAttempt geyser = opened(19132, TransportProtocol.UDP, 19132,
                NmpfRuntime.PortAttempt.Endpoint.GEYSER, "Geyser");
        List<NmpfHostReport.PortStatus> statuses = Arrays.asList(
                new NmpfHostReport.PortStatus(java, "PASSED", false),
                new NmpfHostReport.PortStatus(geyser, "FAILED", true));

        assertEquals("[NMPF] WAN STATE: Ports: Java TCP 25565 PASSED and Ports: Geyser UDP 19132 (cached) FAILED.",
                NmpfHostReport.formatWanState(statuses));
    }

    @Test public void onlyJavaAndGeyserAreReachabilityTargets() throws Exception {
        NmpfRuntime.PortAttempt java = opened(25565, TransportProtocol.TCP, 25565,
                NmpfRuntime.PortAttempt.Endpoint.JAVA, "Java");
        NmpfRuntime.PortAttempt geyser = opened(19132, TransportProtocol.UDP, 19132,
                NmpfRuntime.PortAttempt.Endpoint.GEYSER, "Geyser");
        NmpfRuntime.PortAttempt voice = opened(24454, TransportProtocol.UDP, 24454,
                NmpfRuntime.PortAttempt.Endpoint.OTHER, "Simple Voice Chat");
        assertEquals(Arrays.asList(java, geyser),
                NmpfHostReport.filterGameEndpoints(Arrays.asList(java, voice, geyser)));
    }

    @Test public void omitsOnlyDefaultJavaPortAndAlwaysShowsGeyserUdpPort() throws Exception {
        InetAddress ipv4 = InetAddress.getByName("203.0.113.10");
        InetAddress ipv6 = InetAddress.getByName("2001:db8::10");

        assertEquals("203.0.113.10",
                NmpfHostReport.formatAddress(ipv4, 25565, TransportProtocol.TCP));
        assertEquals("203.0.113.10:25560",
                NmpfHostReport.formatAddress(ipv4, 25560, TransportProtocol.TCP));
        assertEquals("203.0.113.10:19132",
                NmpfHostReport.formatAddress(ipv4, 19132, TransportProtocol.UDP));
        assertEquals("[2001:db8:0:0:0:0:0:10]:25560",
                NmpfHostReport.formatAddress(ipv6, 25560, TransportProtocol.TCP));
    }

    @Test public void rendersNmpfChatLinesWithLegacyColors() {
        String line = NmpfHostReport.colorizeForChat(
                "[NMPF] WAN STATE: Ports: Java TCP 25565 PASSED and Geyser UDP 19132 FAILED.");
        assertTrue(line.contains("\u00a7bNMPF"));
        assertTrue(line.contains("\u00a7aPASSED"));
        assertTrue(line.contains("\u00a7cFAILED"));
    }

    private static NmpfRuntime.PortAttempt opened(int port, TransportProtocol protocol, int externalPort,
            NmpfRuntime.PortAttempt.Endpoint endpoint, String name) throws Exception {
        PortMappingRequest request = PortMappingRequest.of(port, protocol, "NMPF");
        PortMappingResult result = new PortMappingResult(MappingProtocol.NAT_PMP, port, externalPort,
                3600, InetAddress.getByName("203.0.113.10"), null,
                InetAddress.getByName("192.0.2.1"));
        return new NmpfRuntime.PortAttempt(request, new NmpfRuntime.MappedPort(request, result),
                null, endpoint, name);
    }

    private static NmpfRuntime.PortAttempt failed(int port, TransportProtocol protocol,
            NmpfRuntime.PortAttempt.Endpoint endpoint, String name) {
        return new NmpfRuntime.PortAttempt(
                PortMappingRequest.of(port, protocol, "NMPF"), null,
                "simulated mapping failure", endpoint, name);
    }
}
