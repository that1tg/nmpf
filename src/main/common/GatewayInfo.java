package io.github.that1tg.nmpflib;

import java.net.InetAddress;

/** Minimal gateway capability used by the relocated plugin runtime. */
public final class GatewayInfo {
    private final InetAddress gateway;
    private final MappingProtocol protocol;

    public GatewayInfo(InetAddress gateway, MappingProtocol protocol) {
        if (gateway == null) throw new IllegalArgumentException("gateway is required");
        if (protocol == null) throw new IllegalArgumentException("protocol is required");
        this.gateway = gateway;
        this.protocol = protocol;
    }

    public InetAddress getGatewayAddress() { return gateway; }
    public MappingProtocol getProtocol() { return protocol; }
    public boolean supports(MappingProtocol candidate) { return protocol == candidate; }
}
