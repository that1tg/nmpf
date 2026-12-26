package io.github.that1tg.nmpflib;

import io.github.that1tg.nmpflib.internal.*;
import java.net.*;
import java.util.List;

/** Main NMPF API. Run network operations off latency-sensitive threads. */
public final class NmpfClient {
    private final InetAddress gateway;
    private final int timeout;
    private NmpfClient(InetAddress gateway,int timeout) { this.gateway=gateway; this.timeout=timeout; }
    public static NmpfClient create() { return new NmpfClient(null,3000); }
    public static NmpfClient forGateway(String address) {
        if (address==null || address.trim().isEmpty()) throw new IllegalArgumentException("Invalid gateway");
        try { return new NmpfClient(InetAddress.getByName(address.trim()),3000); }
        catch (UnknownHostException e) { throw new IllegalArgumentException("Invalid gateway",e); }
    }

    /** Discovers UPnP devices and probes routed gateways for PCP/NAT-PMP. */
    public List<GatewayInfo> discoverGateways() throws NmpfException {
        return GatewayDiscovery.discover(timeout,gateway);
    }

    /** Tries UPnP, PCP, then NAT-PMP. */
    public PortMappingResult map(PortMappingRequest request) throws NmpfException {
        check(request);
        NmpfException failure;
        try { return mapWithProtocol(request,MappingProtocol.UPNP_IGD); }
        catch (NmpfException e) { failure=e; }

        if (gateway!=null) {
            for (MappingProtocol p:new MappingProtocol[] {MappingProtocol.PCP,MappingProtocol.NAT_PMP})
                try { return mapOn(request,p,gateway); } catch (NmpfException e) { failure.addSuppressed(e); }
        } else try {
            List<GatewayInfo> found=discoverGateways();
            for (MappingProtocol p:new MappingProtocol[] {MappingProtocol.PCP,MappingProtocol.NAT_PMP})
                for (GatewayInfo g:found) if (g.supports(p))
                    try { return mapOn(request,p,g.getGatewayAddress()); }
                    catch (NmpfException e) { failure.addSuppressed(e); }
        } catch (NmpfException e) { failure.addSuppressed(e); }
        throw new NmpfException("No mapping protocol succeeded",failure);
    }

    public PortMappingResult mapWithProtocol(PortMappingRequest request,MappingProtocol protocol)
            throws NmpfException {
        check(request);
        if (protocol==null) throw new IllegalArgumentException("protocol is required");
        if (protocol==MappingProtocol.UPNP_IGD) return new UpnpIgdClient(timeout).map(request,gateway);
        if (gateway!=null) return mapOn(request,protocol,gateway);
        NmpfException failure=null;
        for (GatewayInfo g:discoverGateways()) if (g.supports(protocol))
            try { return mapOn(request,protocol,g.getGatewayAddress()); }
            catch (NmpfException e) { failure=e; }
        throw new NmpfException("Gateway lacks "+protocolName(protocol),failure);
    }

    /** Renews a mapping while retaining its original gateway and PCP nonce. */
    public PortMappingResult renew(PortMappingRequest request,PortMappingResult mapping) throws NmpfException {
        check(request);
        if (mapping==null) throw new IllegalArgumentException("mapping is required");
        PortMappingRequest renewal=request.withExternalPort(mapping.getExternalPort());
        MappingProtocol protocol=mapping.getProtocol();
        if (protocol==MappingProtocol.UPNP_IGD)
            return new UpnpIgdClient(timeout).map(renewal,mapping.getGatewayAddress());
        InetAddress target=mapping.getGatewayAddress()!=null ? mapping.getGatewayAddress() : gateway;
        if (target==null) throw new NmpfException("Original mapping gateway unavailable");
        if (protocol==MappingProtocol.PCP)
            return new PcpClient(target,timeout).map(renewal,mapping.getNonce());
        if (protocol==MappingProtocol.NAT_PMP)
            return new NatPmpClient(target,timeout).map(renewal);
        throw new NmpfException("Unsupported protocol: "+protocolName(protocol));
    }

    public void unmap(PortMappingRequest request,PortMappingResult mapping) throws NmpfException {
        check(request);
        if (mapping==null) throw new IllegalArgumentException("mapping is required");
        if (mapping.getProtocol()==MappingProtocol.UPNP_IGD) {
            new UpnpIgdClient(timeout).unmap(request,mapping); return;
        }
        InetAddress target=mapping.getGatewayAddress()!=null ? mapping.getGatewayAddress() : gateway;
        if (target!=null) { unmapOn(request,mapping,target); return; }
        NmpfException failure=null;
        for (GatewayInfo g:discoverGateways()) if (g.supports(mapping.getProtocol()))
            try { unmapOn(request,mapping,g.getGatewayAddress()); return; }
            catch (NmpfException e) { failure=e; }
        throw new NmpfException("Mapping gateway not found",failure);
    }

    private PortMappingResult mapOn(PortMappingRequest r,MappingProtocol p,InetAddress g)
            throws NmpfException {
        if (p==MappingProtocol.PCP) return new PcpClient(g,timeout).map(r,null);
        if (p==MappingProtocol.NAT_PMP) return new NatPmpClient(g,timeout).map(r);
        throw new NmpfException("Unsupported mapping protocol: "+p);
    }
    private void unmapOn(PortMappingRequest r,PortMappingResult m,InetAddress g) throws NmpfException {
        if (m.getProtocol()==MappingProtocol.PCP) new PcpClient(g,timeout).unmap(r,m);
        else if (m.getProtocol()==MappingProtocol.NAT_PMP) new NatPmpClient(g,timeout).unmap(r,m);
        else throw new NmpfException("Unsupported protocol: "+protocolName(m.getProtocol()));
    }
    private static String protocolName(MappingProtocol p) {
        return p==null ? "null" : p==MappingProtocol.UPNP_IGD ? "UPNP_IGD"
                : p==MappingProtocol.NAT_PMP ? "NAT_PMP" : "PCP";
    }
    private static void check(PortMappingRequest r) {
        if (r==null) throw new IllegalArgumentException("request is required");
    }
}
