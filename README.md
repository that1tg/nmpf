# NMPF (No More Port Forwarding)

[![Build](https://github.com/that1tg/nmpf/actions/workflows/build.yml/badge.svg)](https://github.com/that1tg/nmpf/actions/workflows/build.yml)

A lightweight plugin that automatically handles port forwarding on supported routers using UPnP, NAT-PMP, and PCP.

**Project version: 1.0.0**

NMPF discovers a compatible network gateway and creates the port mappings required by your Minecraft server or proxy. It supports **UPnP IGD**, **PCP**, and **NAT-PMP** through the embedded [NMPF Library](https://github.com/that1tg/nmpf-lib).

The library is bundled and relocated inside the universal JAR. **You do not need to download or install a separate library JAR.**

## Supported platforms

- Bukkit / Spigot: Minecraft 1.7.2+
- Paper: Minecraft 1.7.10+
- Folia: Minecraft 1.19.4+
- Fabric: Minecraft 1.14+
- Quilt: Minecraft 1.14.4+
- Forge: Minecraft 1.7.2+
- NeoForge: Minecraft 1.20.2+
- Sponge: SpongeAPI 7.4.x (Minecraft 1.12.2) through current SpongeAPI releases, using API-specific entrypoints.
- BungeeCord: current stable builds, with older successful Jenkins builds sampled for compatibility.
- Waterfall: archived Minecraft-version streams; Waterfall is end-of-life.
- Velocity: 3.4.0+

## Verified server versions

| Platform | CI version selection |
|---|---|
| Bukkit / Spigot | 1.8.8 |
| Paper | 1.12.2, 26.4.1 |
| Folia | 1.19.4, 26.3 |
| Fabric | 1.14.4, 1.21, 26.4.1 |
| Quilt | 1.14.4, 1.21, 26.3 |
| Forge | 1.7.10, 1.13.2, 1.21, 26.4.1 |
| NeoForge | 1.20.2, 1.21, 26.4.1 |
| Sponge | 3 randomly selected recommended releases plus the latest recommended SpongeVanilla release |
| BungeeCord | 3 randomly selected successful GitHub releases plus the latest stable release |
| Waterfall | 3 randomly selected archived version streams plus the latest archived stream |
| Velocity | 3.4.0, 4.4.1 |

Each BungeeCord, Waterfall, and Sponge integration run selects exactly three random supported versions plus one always-latest target. Selection runs on every push, pull request, manual run, and weekly scheduled run. Sponge follows the latest recommended SpongeVanilla release and samples recommended releases only from SpongeAPI 7.4.0 onward. BungeeCord samples successful builds from SpigotMC's published GitHub releases and follows the latest stable release. Waterfall has reached end of life, so its latest target follows the newest archived build rather than a future release. The combined Minecraft integration matrix runs Bukkit, mod-loader, proxy, and Sponge lifecycle tests in parallel.

**Legacy test limitations:** Forge 1.7.2 remains a declared compatibility target, but its upstream LaunchWrapper crashes before NMPF is discovered in the current test environment. Paper 1.7.10 is also a declared target but is not currently integration-tested. The shared Bukkit adapter is verified on Spigot 1.8.8 and Paper 1.12.2.

## Features

- Automatic gateway discovery, with an optional forced gateway address.
- Automatic protocol selection, with optional UPnP IGD, PCP, or NAT-PMP selection.
- TCP and UDP port mappings.
- Custom ports and multiple comma-separated ports.
- Periodic mapping renewal while the server is running.
- Optional mapping cleanup on shutdown.
- Detailed protocol, gateway, and mapping logs.
- Integrated-server owner report with LAN IP, WAN IP, and public reachability state.
- Client-side privacy preference to hide the WAN IP in the integrated-server report (default: off).
- Optional Fabric Mod Menu settings through Cloth Config; native client config screens on Forge and NeoForge.
- No separate runtime dependencies for server operation.

By default, NMPF tries UPnP IGD first, then PCP, then NAT-PMP. NAT-PMP is IPv4-only; PCP supports IPv4 and IPv6 addressing.

## Configuration

NMPF creates `config.txt` in its data directory on first startup:

```yaml
close-ports-on-stop: true
gateway: automatic
protocol: automatic

ports:
  tcp: '25565'
  udp: '19132'
```

Use comma-separated values to map multiple ports:

```yaml
ports:
  tcp: '25565,25566'
  udp: '19132,19133'
```

Each port is mapped to the same internal and external port.

- `gateway`: `automatic` (default) or an explicit gateway IP address.
- `protocol`: `automatic` (default), `upnp`, `natpmp`, or `pcp`.
- `close-ports-on-stop`: removes only the mappings NMPF successfully created when enabled.

When a protocol is forced, NMPF does not fall back to other protocols. When a gateway is forced, UPnP discovery is restricted to that gateway and PCP/NAT-PMP requests are sent only to it. Mappings are renewed periodically so they remain active during longer server sessions.

Existing `config.txt` settings in the previous `UPnP` data directory are copied to the new NMPF directory when the new configuration does not already exist.

## Client settings and status report

Fabric / Quilt exposes a client settings screen through Mod Menu when **both Mod Menu and Cloth Config** are installed. Without those optional mods, NMPF still runs normally but does not add a Mod Menu screen. Fabric API / QFAPI is not required for NMPF's integrated-server lifecycle hook. Legacy Forge 1.7.x exposes its client setting through a dedicated Forge Mods-menu config screen; Forge exposes its client setting through Forge's native config UI, and NeoForge registers its config screen through the NeoForge client UI.

- The LAN address is always included in the report.
- The WAN address is included unless `hideWanIp` is enabled (default: `false`).
- The current client UI only controls WAN-IP visibility. LAN-IP hiding and a switch to disable reachability checks are not implemented; endpoint checks run automatically.

The report is sent only to the integrated-server owner in chat; it is never broadcast to other players. NAT-PMP, PCP, and UPnP each supply the WAN address from their gateway mapping response. Dedicated servers and proxy platforms (Velocity, BungeeCord, and Waterfall) write the report to the local console. Java TCP endpoints are checked through mcstatus.io's Java status API, and UDP endpoints through its Bedrock status API. `SERVER STATE: SUCCESS` requires every configured mapping to succeed and every mapped endpoint to report online. A successful router mapping alone does not prove public reachability.

Fabric / Quilt and legacy Forge 1.7.x store the shared client preference in `config/nmpf/client.cfg`. Legacy Forge exposes the preference in its Mods-menu config screen. Forge and NeoForge use their native client config systems. Fabric detects integrated servers directly, so Fabric API / QFAPI is not required for NMPF's lifecycle hook.

## Project layout

All Java sources live in the repository-level `src` directory:

```
src/
  compile-stubs/       # Compile-time platform API stubs
  embedded-lib-overrides/
  main/
    common/            # Shared runtime and embedded library
    bukkit/            # Bukkit / Paper / Folia adapter
    fabric/            # Fabric / Quilt adapter
    forge/             # Forge 1.8+ adapter
    forgelegacy/       # Forge 1.7.x adapter
    neoforge/          # NeoForge adapter
    velocity/          # Velocity adapter
    bungeecord/        # BungeeCord and Waterfall proxy adapter
    sponge/            # SpongeAPI adapter
    resources/         # Loader descriptors
  test/
    common/            # Shared unit tests
tools/                 # Build and integration-test utilities
```

The Gradle `:core` project compiles the shared runtime once; each platform project compiles only its adapter against that output. Forge has separate entrypoints for its pre-1.8 and 1.8+ annotation namespaces. The build merges the shared output and platform adapters, then runs ProGuard once on the combined archive. **Only one distributable JAR is produced.**

## Build

Building requires JDK 21 and Gradle 8.10.2.

The bundled NMPF classes are emitted as Java 8-compatible class files (class-file version 52). The shared code uses Java 8+ runtime APIs. Modern Fabric, Forge, NeoForge, and Velocity server versions still require Java 21 or newer because of their own platform requirements.

CI verifies the shared runtime on Java 8, 11, 17, 21, 25, and 27, and checks that every packaged platform entrypoint retains class-file version 52. SpongeAPI 7 runs on Java 8; current and experimental SpongeVanilla releases run on Java 25.

```bash
gradle build
```

The workflow shrinks and compresses the universal JAR, verifies platform descriptors and entrypoints, checks Folia support and loader listener signatures, and enforces a universal JAR limit below **50,000 bytes** and a downloadable ZIP artifact limit below **45,000 bytes**. The build aims to stay comfortably below both limits.

The only distributable artifact is the versioned JAR:

```
NMPF-<version>.jar
```

Install the same file on Bukkit/Spigot/Paper/Folia, Fabric/Quilt, Forge, NeoForge, Sponge, Velocity, BungeeCord, or Waterfall. Each platform selects its own descriptor and entrypoint. BungeeCord and Waterfall share the BungeeCord plugin adapter; Waterfall is an end-of-life proxy, so Velocity is the actively maintained proxy option.

## Embedded library

NMPF includes source from [NMPF Library](https://github.com/that1tg/nmpf-lib). The embedded copy is relocated into NMPF's internal package during the universal build. The library is licensed under Apache License 2.0; see [LICENSE-NMPF-Lib](LICENSE-NMPF-Lib) and [NOTICE](NOTICE). The embedded copy includes an NMPF-specific extension for renewing existing mappings.

## Network notes

Router support and configuration determine which protocols can be used. A failed discovery attempt does not prove that a protocol is unsupported. CGNAT, double NAT, VLANs, client isolation, firewalls, and ISP restrictions can prevent inbound reachability even when a router accepts a mapping.

Only forward ports required by your server, and ensure the services behind those ports are secured.
