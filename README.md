# NMPF (No More Port Forwarding)

[![Build](https://github.com/that1tg/nmpf/actions/workflows/build.yml/badge.svg)](https://github.com/that1tg/nmpf/actions/workflows/build.yml)

A lightweight plugin that automatically handles port forwarding on supported routers using UPnP, NAT-PMP, and PCP.

**Project version: 1.0.0**

NMPF discovers a compatible network gateway and creates the port mappings required by your Minecraft server or proxy. It supports **UPnP IGD**, **PCP**, and **NAT-PMP** through the embedded [NMPF Library](https://github.com/that1tg/nmpf-lib).

The library is bundled and relocated inside the universal JAR. **You do not need to download or install a separate library JAR.**

## Supported platforms and environments

NMPF ships one universal JAR. Platform support is bounded by the platform's published API/loader and by the entrypoints included in that JAR; a platform is not claimed for game versions that predate the platform itself.

| Platform | Supported Minecraft/platform range | Environment |
|---|---|---|
| Bukkit | Bukkit API versions supported by the shared Bukkit adapter; exercised through Spigot/Paper-family servers | Server |
| Spigot | Minecraft 1.7.10+ (1.7.2 is excluded because its bundled launcher exits before mod loading in the current CI runtime) | Server |
| Paper | Minecraft 1.7.10+ | Server |
| Purpur | Published Purpur releases compatible with the Bukkit adapter | Server |
| Folia | Minecraft 1.19.4+ | Server |
| Fabric | Minecraft 1.14+ where a server loader profile is published | Both |
| Quilt | Minecraft 1.14.4+ where a server loader profile is published | Both |
| Forge | Minecraft 1.7.10+ where the legacy or modern Forge entrypoint is published; Forge 1.8–1.12 is not currently claimed | Both |
| NeoForge | Minecraft 1.20.2+ where NeoForge publishes a compatible release | Both |
| Sponge | SpongeAPI 7.4.x (Minecraft 1.12.2) through supported SpongeAPI releases, using API-specific entrypoints | Server |
| BungeeCord | Published stable builds supported by its plugin API | Server |
| Waterfall | Published archived builds supported by its BungeeCord-compatible API; end-of-life | Server |
| Velocity | Published releases compatible with the Velocity 3.4 API baseline | Server |

“Both” means the universal JAR includes client and dedicated-server entrypoint paths. Bukkit-family, Sponge, and proxy adapters are server-side only. Client-side support does not imply every loader/game combination exists: the matrix only selects combinations for which upstream publishes a usable loader/server profile.

## Verified server versions

The integration matrix is selected dynamically from upstream release metadata on every push, pull request, manual run, and weekly scheduled run. Each matrix platform receives **two randomly selected recommended/stable releases**, its **latest release**, and its **earliest supported release**. A **newest snapshot** job is added only when upstream metadata publishes a runnable snapshot.

The matrix exercises Spigot (the shared Bukkit adapter), Paper, Purpur, Folia, Fabric, Quilt, Forge, NeoForge, Sponge, BungeeCord, Waterfall, and Velocity. Purpur builds are selected from Purpur's official version/build API. Bukkit is an API compatibility target rather than a separate server distribution, so it is covered through the Spigot/Paper/Purpur server family rather than by inventing independent Bukkit server binaries.

Fabric and Quilt selections require an actual server installer profile; Forge uses its recommended promotion channel plus the legacy Forge 1.7.10 entrypoint; Paper, Folia, Velocity, and Waterfall use PaperMC's stable build metadata; Sponge uses recommended SpongeVanilla builds; BungeeCord uses stable GitHub releases; and Spigot uses its official version index with source builds for older revisions.

Minecraft version identifiers are discovered dynamically, including future numeric version families. Unreleased versions are not reported as verified until upstream publishes a runnable release and CI completes. Runtime Java selection follows the currently known Minecraft Java-baseline transitions and is covered by regression tests for legacy, modern, snapshot, and future-style identifiers. The workflow remains a single combined `minecraft-integration` matrix job, with workers allowed to run concurrently subject to GitHub's runner limits.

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
