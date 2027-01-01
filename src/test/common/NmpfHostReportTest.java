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
    @Test public void showsLoadingStateAndConfiguredPortsBeforeMappingsStart() {
        assertEquals(java.util.Collections.singletonList(
                        "[NMPF] State Loading... Preparing to open: Java TCP 25565, UDP 19132, TCP 8100."),
                NmpfHostReport.formatLoading(Arrays.asList(
                        "Java TCP 25565", "UDP 19132", "TCP 8100")));
    }

    @Test public void summarizesGameAndOtherServiceMappingsButReportsFailures() throws Exception {
        NmpfRuntime.PortAttempt java = opened(25565, TransportProtocol.TCP, 25565,
                NmpfRuntime.PortAttempt.Endpoint.JAVA, "Java");
        NmpfRuntime.PortAttempt geyser = opened(19132, TransportProtocol.UDP, 19132,
                NmpfRuntime.PortAttempt.Endpoint.OTHER, "Geyser");
        NmpfRuntime.PortAttempt voice = opened(24454, TransportProtocol.UDP, 24454,
                NmpfRuntime.PortAttempt.Endpoint.OTHER, "Simple Voice Chat");
        NmpfRuntime.PortAttempt blueMap = failed(8100, TransportProtocol.TCP,
                NmpfRuntime.PortAttempt.Endpoint.OTHER, "BlueMap");

        assertEquals("[NMPF] Ports: Listen port TCP 25565, UDP 19132, UDP 24454 were opened; failed: TCP 8100.",
                NmpfHostReport.formatPortSummary(Arrays.asList(java, geyser, voice, blueMap)));
    }

    @Test public void combinesProtocolFallbackAttemptsIntoOneChatLine() throws Exception {
        NmpfRuntime.PortAttempt recovered = new NmpfRuntime.PortAttempt(
                PortMappingRequest.of(19132, TransportProtocol.UDP, "NMPF"),
                null, null, NmpfRuntime.PortAttempt.Endpoint.OTHER, "Geyser",
                "UPnP FAILED → NAT-PMP OPENED");
        NmpfRuntime.PortAttempt failed = new NmpfRuntime.PortAttempt(
                PortMappingRequest.of(24454, TransportProtocol.UDP, "NMPF"),
                null, "No mapping protocol succeeded", NmpfRuntime.PortAttempt.Endpoint.OTHER,
                "Voice", "UPnP FAILED → NAT-PMP FAILED → PCP FAILED");
        assertEquals(Arrays.asList(
                        "[NMPF] Protocol attempts: UDP 19132: UPnP FAILED → NAT-PMP OPENED, UDP 24454: UPnP FAILED → NAT-PMP FAILED → PCP FAILED."),
                NmpfHostReport.formatMappingDetails(Arrays.asList(recovered, failed)));
    }

    @Test public void reportsOnlyJavaWanStateAndNeverProbesAdditionalServices() throws Exception {
        NmpfRuntime.PortAttempt java = opened(25565, TransportProtocol.TCP, 25565,
                NmpfRuntime.PortAttempt.Endpoint.JAVA, "Java");
        NmpfRuntime.PortAttempt geyser = opened(19132, TransportProtocol.UDP, 19132,
                NmpfRuntime.PortAttempt.Endpoint.OTHER, "Geyser");
        NmpfRuntime.PortAttempt voice = opened(24454, TransportProtocol.UDP, 24454,
                NmpfRuntime.PortAttempt.Endpoint.OTHER, "Simple Voice Chat");
        List<NmpfHostReport.PortStatus> statuses = Arrays.asList(
                new NmpfHostReport.PortStatus(java, "PASSED", false));
        assertEquals("[NMPF] WAN STATE: Ports: Listen port TCP 25565 PASSED.",
                NmpfHostReport.formatWanState(statuses));
        assertEquals(Arrays.asList(java),
                NmpfHostReport.filterGameEndpoints(Arrays.asList(java, voice, geyser)));
    }

    @Test public void omitsOnlyDefaultJavaPortAndKeepsUdpServicePortExplicit() throws Exception {
        InetAddress ipv4 = InetAddress.getByName("203.0.113.10");
        InetAddress ipv6 = InetAddress.getByName("2001:db8::10");

        assertEquals("203.0.113.10:25565",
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
                "[NMPF] WAN STATE: Ports: Listen port TCP 25565 PASSED.");
        String failed = NmpfHostReport.colorizeForChat(
                "[NMPF] Ports: UDP 24454 FAILED.");
        assertTrue(line.contains("\u00a7bNMPF"));
        assertTrue(line.contains("\u00a7aPASSED"));
        assertTrue(failed.contains("\u00a7cFAILED"));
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
