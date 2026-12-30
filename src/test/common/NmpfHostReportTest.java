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
    @Test public void summarizesOpenedAndFailedPorts() throws Exception {
        NmpfRuntime.PortAttempt udpOpen = opened(19132, TransportProtocol.UDP, 19132);
        NmpfRuntime.PortAttempt udpFailed = failed(19131, TransportProtocol.UDP);
        NmpfRuntime.PortAttempt tcpOpen = opened(25565, TransportProtocol.TCP, 25565);
        NmpfRuntime.PortAttempt tcpFailed = failed(25560, TransportProtocol.TCP);

        assertEquals("[NMPF] Ports: UDP 19132, TCP 25565 were opened; failed: UDP 19131, TCP 25560.",
                NmpfHostReport.formatPortSummary(Arrays.asList(tcpOpen, tcpFailed, udpOpen, udpFailed)));
    }

    @Test public void reportsPerPortWanStateAndCachedResults() throws Exception {
        NmpfRuntime.PortAttempt tcp = opened(25565, TransportProtocol.TCP, 25565);
        NmpfRuntime.PortAttempt udp = opened(19132, TransportProtocol.UDP, 19132);
        List<NmpfHostReport.PortStatus> statuses = Arrays.asList(
                new NmpfHostReport.PortStatus(tcp, "PASSED", false),
                new NmpfHostReport.PortStatus(udp, "FAILED", true));

        assertEquals("[NMPF] WAN STATE: Ports: TCP 25565 PASSED and Ports: UDP 19132 (cached) FAILED.",
                NmpfHostReport.formatWanState(statuses));
    }

    @Test public void omitsOnlyDefaultPortsAndBracketsIpv6() throws Exception {
        InetAddress ipv4 = InetAddress.getByName("203.0.113.10");
        InetAddress ipv6 = InetAddress.getByName("2001:db8::10");

        assertEquals("203.0.113.10",
                NmpfHostReport.formatAddress(ipv4, 25565, TransportProtocol.TCP));
        assertEquals("203.0.113.10:25560",
                NmpfHostReport.formatAddress(ipv4, 25560, TransportProtocol.TCP));
        assertEquals("203.0.113.10",
                NmpfHostReport.formatAddress(ipv4, 19132, TransportProtocol.UDP));
        assertEquals("[2001:db8:0:0:0:0:0:10]:25560",
                NmpfHostReport.formatAddress(ipv6, 25560, TransportProtocol.TCP));
    }

    private static NmpfRuntime.PortAttempt opened(int port, TransportProtocol protocol, int externalPort)
            throws Exception {
        PortMappingRequest request = PortMappingRequest.of(port, protocol, "NMPF");
        PortMappingResult result = new PortMappingResult(MappingProtocol.NAT_PMP, port, externalPort,
                3600, InetAddress.getByName("203.0.113.10"), null,
                InetAddress.getByName("192.0.2.1"));
        return new NmpfRuntime.PortAttempt(request, new NmpfRuntime.MappedPort(request, result), null);
    }

    private static NmpfRuntime.PortAttempt failed(int port, TransportProtocol protocol) {
        return new NmpfRuntime.PortAttempt(
                PortMappingRequest.of(port, protocol, "NMPF"), null, "simulated mapping failure");
    }
}
