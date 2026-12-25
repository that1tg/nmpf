package io.github.that1tg.nmpflib;

/** Immutable description of a requested inbound mapping. */
public final class PortMappingRequest {
    private final int internalPort, externalPort, lifetimeSeconds;
    private final TransportProtocol protocol;
    private final String description;

    private PortMappingRequest(int port,TransportProtocol protocol,String description) {
        if (port<1 || port>65535) throw new IllegalArgumentException("port must be 1-65535");
        if (protocol==null) throw new IllegalArgumentException("protocol is required");
        if (description==null || description.trim().isEmpty() || description.length()>64)
            throw new IllegalArgumentException("description must contain 1-64 characters");
        internalPort=externalPort=port;
        lifetimeSeconds=3600;
        this.protocol=protocol;
        this.description=description;
    }
    private PortMappingRequest(int internal,int external,int lifetime,TransportProtocol protocol,String description) {
        internalPort=internal;
        externalPort=external;
        lifetimeSeconds=lifetime;
        this.protocol=protocol;
        this.description=description;
    }
    public static PortMappingRequest of(int port,TransportProtocol protocol,String description) {
        return new PortMappingRequest(port,protocol,description);
    }
    public PortMappingRequest withExternalPort(int port) {
        if (port<1 || port>65535) throw new IllegalArgumentException("externalPort must be 1-65535");
        return new PortMappingRequest(internalPort,port,lifetimeSeconds,protocol,description);
    }
    public int getInternalPort() { return internalPort; }
    public int getExternalPort() { return externalPort; }
    public int getLifetimeSeconds() { return lifetimeSeconds; }
    public TransportProtocol getProtocol() { return protocol; }
    public String getDescription() { return description; }
}
