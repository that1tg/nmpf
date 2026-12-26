package io.github.that1tg.nmpflib.internal;

import io.github.that1tg.nmpflib.*;
import java.net.InetAddress;
import java.util.*;
import java.util.concurrent.*;

/** Concurrent discovery of UPnP devices and routed PCP/NAT-PMP gateways. */
public final class GatewayDiscovery {
    private GatewayDiscovery() {}

    public static List<GatewayInfo> discover(int timeout, InetAddress configuredGateway) throws NmpfException {
        List<DefaultGatewayResolver.GatewayRoute> routes = DefaultGatewayResolver.discover(timeout);
        if (Thread.currentThread().isInterrupted())
            throw new NmpfException("Gateway discovery interrupted");
        if (configuredGateway != null) routes.add(DefaultGatewayResolver.forGateway(configuredGateway));

        ExecutorService pool = Executors.newFixedThreadPool(Math.min(8, 1 + routes.size() * 2));
        Future<List<UpnpIgdClient.Service>> upnp =
                pool.submit(() -> new UpnpIgdClient(timeout).discoverAll());
        List<Future<GatewayInfo>> probes = new ArrayList<Future<GatewayInfo>>();
        for (DefaultGatewayResolver.GatewayRoute route : routes) {
            probes.add(pool.submit(() -> probe(route, MappingProtocol.PCP, timeout)));
            probes.add(pool.submit(() -> probe(route, MappingProtocol.NAT_PMP, timeout)));
        }

        long deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(timeout * 2L + 1000L);
        List<GatewayInfo> found = new ArrayList<GatewayInfo>();
        Set<String> seen = new HashSet<String>();
        try {
            for (Future<GatewayInfo> future : probes) add(found, seen, get(future, deadline));
            List<UpnpIgdClient.Service> services = get(upnp, deadline);
            if (services != null) for (UpnpIgdClient.Service service : services)
                add(found, seen, new GatewayInfo(service.gatewayAddress, MappingProtocol.UPNP_IGD));
        } finally {
            pool.shutdownNow();
            if (!Thread.currentThread().isInterrupted()) try {
                pool.awaitTermination(timeout, TimeUnit.MILLISECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
        return Collections.unmodifiableList(found);
    }

    static <T> T get(Future<T> future, long deadline) throws NmpfException {
        if (Thread.currentThread().isInterrupted()) {
            future.cancel(true);
            throw new NmpfException("Gateway discovery interrupted");
        }
        try {
            if (future.isDone()) return future.get();
            long remaining = deadline - System.nanoTime();
            if (remaining <= 0) {
                future.cancel(true);
                return null;
            }
            return future.get(remaining, TimeUnit.NANOSECONDS);
        } catch (InterruptedException e) {
            future.cancel(true);
            Thread.currentThread().interrupt();
            throw new NmpfException("Gateway discovery interrupted", e);
        } catch (Exception e) {
            future.cancel(true);
            return null;
        }
    }

    private static GatewayInfo probe(DefaultGatewayResolver.GatewayRoute route,
                                     MappingProtocol protocol, int timeout) {
        try {
            if (protocol == MappingProtocol.PCP) {
                if (!PcpClient.probe(route.gateway, timeout)) return null;
            } else {
                NatPmpClient.discoverExternalAddress(route.gateway, timeout);
            }
            return new GatewayInfo(route.gateway, protocol);
        } catch (Exception e) {
            return null;
        }
    }

    private static void add(List<GatewayInfo> found, Set<String> seen, GatewayInfo info) {
        if (info == null) return;
        MappingProtocol p=info.getProtocol();
        String key = info.getGatewayAddress().getHostAddress() + "|"
                + (p==MappingProtocol.UPNP_IGD ? "UPNP_IGD" : p==MappingProtocol.NAT_PMP ? "NAT_PMP" : "PCP");
        if (seen.add(key)) found.add(info);
    }
}
