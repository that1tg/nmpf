# NMPF (No More Port Forwarding)

[![Build](https://github.com/that1tg/nmpf/actions/workflows/build.yml/badge.svg)](https://github.com/that1tg/nmpf/actions/workflows/build.yml)

A lightweight plugin that automatically handles port forwarding on supported routers using UPnP, NAT-PMP, and PCP.

**Project version: 0.9.5**

NMPF discovers a compatible network gateway and creates the port mappings required by your Minecraft server or proxy. It supports **UPnP IGD**, **PCP**, and **NAT-PMP** through the embedded [NMPF Library](https://github.com/that1tg/nmpf-lib).

The library is bundled and relocated inside the universal JAR. **You do not need to download or install a separate library JAR.**

## Supported platforms

| Platform | Supported versions |
|---|---|
| Bukkit | Minecraft 1.7.2+ |
| Spigot | Minecraft 1.7.2+ |
| Paper | Minecraft 1.7.10+ |
| Purpur | Minecraft 1.14.1+ |
| Folia | Minecraft 1.19.4+ |
| Fabric | Minecraft 1.14+ |
| Quilt | Minecraft 1.14.4+ |
| Forge | Minecraft 1.7.2+ |
| NeoForge | Minecraft 1.20.2+ |
| Sponge | SpongeAPI 7.4+ |
| BungeeCord | Build #821+ |
| Waterfall | Minecraft 1.8+ |
| Velocity | 3.4.0+ |

**One universal JAR:** The same `NMPF-<version>.jar` is used on every supported platform, including all Forge versions from Minecraft 1.7.2 onward. BungeeCord support starts at build #821 because earlier loaders require a conflicting `plugin.yml` descriptor. Tagged GitHub Releases publish only the universal JAR.

Forge 1.7.2 has an upstream LaunchWrapper sorting bug on Java 8 update 20 and later. Install [LegacyJavaFixer](https://github.com/MinecraftForge/LegacyJavaFixer) in the server's `mods` directory alongside NMPF when using Forge 1.7.2 on those Java versions. Forge 1.7.10 and newer supported Forge generations do not need this workaround.


## Verified server versions

The integration matrix is selected dynamically from upstream release metadata on every push, pull request, manual run, and weekly scheduled run. Each matrix platform receives **two randomly selected recommended/stable releases**, its **latest release**, and its **earliest supported release**. A **newest snapshot** job is added only when upstream metadata publishes a runnable snapshot.

The matrix exercises Spigot (the shared Bukkit adapter), Paper, Purpur, Folia, Fabric, Quilt, Forge, NeoForge, Sponge, BungeeCord, Waterfall, and Velocity. Forge pins both the oldest promoted 1.8-1.12 release and Minecraft 1.8.9 so the intermediate lifecycle bridge is exercised at both ends of that generation. Purpur builds are selected from Purpur's official version/build API. Bukkit is an API compatibility target rather than a separate server distribution, so it is covered through the Spigot/Paper/Purpur server family rather than by inventing independent Bukkit server binaries.

Fabric and Quilt selections require an actual server installer profile; Forge 1.7.x uses its legacy entrypoint; Forge 1.8+ shares one annotated entrypoint, using the FML lifecycle bridge on 1.8-1.12 and modern event registration on 1.13+; Paper, Folia, Velocity, and Waterfall use PaperMC's stable build metadata; Sponge uses recommended SpongeVanilla builds; BungeeCord uses stable GitHub releases from build #821 onward; and Spigot uses its official version index with source builds for older revisions.

Minecraft version identifiers are discovered dynamically, including future numeric version families. Unreleased versions are not reported as verified until upstream publishes a runnable release and CI completes. Runtime Java selection follows the currently known Minecraft Java-baseline transitions and is covered by regression tests for legacy, modern, snapshot, and future-style identifiers. The workflow remains a single combined `minecraft-integration` matrix job, with workers allowed to run concurrently subject to GitHub's runner limits.

## Features

- Automatic gateway discovery, with an optional forced gateway address.
- Automatic protocol selection, with optional UPnP IGD, PCP, or NAT-PMP selection.
- TCP and UDP port mappings.
- Custom Java, additional TCP, and additional UDP ports.
- Periodic mapping renewal while the server is running.
- Optional mapping cleanup on shutdown.
- Detailed protocol, gateway, and mapping logs.
- Integrated-server startup messages with generic TCP/UDP mapping results, a Java TCP reachability check, and a copyable Java join address. Additional ports are mapped but are not probed or advertised as join addresses.
- Client-side privacy preference to hide the WAN IP in the integrated-server report (default: off).
- Native Forge config screens on Forge 1.8+ and NeoForge; optional Fabric Mod Menu settings through Cloth Config.
- No separate NMPF library JAR; the embedded library is included in the universal JAR.

By default, NMPF tries UPnP IGD first, then PCP, then NAT-PMP. NAT-PMP is IPv4-only; PCP supports IPv4 and IPv6 addressing.

## Configuration

NMPF creates `config.txt` in its data directory on first startup:

```yaml
nmpf-enabled: true
close-ports-on-stop: true
gateway: automatic
protocol: automatic
ports:
  java: '25565'
  tcp: '8100'
  udp: '19132,24454'
motd: "A Minecraft Server"
```

NMPF keeps one primary Java TCP port. Additional ports are generic TCP or UDP mappings; there are no service names or service-specific settings. The default extra ports are TCP 8100, UDP 19132, and UDP 24454. The UDP defaults cover common Geyser and Simple Voice Chat deployments, but NMPF does not detect or configure either mod.

The settings screen exposes 25 additional-port text fields. Each field accepts one entry such as `TCP 8100` or `UDP 19132`. The `tcp` and `udp` config values are comma-separated, so `config.txt` can contain more ports than the GUI displays:

```yaml
ports:
  java: '25565'
  tcp: '8100,8123,9000'
  udp: '19132,24454,25500'
```

The GUI reloads `config.txt` when it opens and writes its changes back to the same file when saved. Ports beyond its 25 visible fields are retained when the GUI saves. The MOTD is a one- or two-line value. With one custom line, NMPF appends `THIS PLUGIN USES NMPF` as the second line; when a second custom line is supplied, NMPF does not append its footer.

Only Java TCP has a primary game endpoint. Additional TCP/UDP mappings use the same renewal and cleanup lifecycle, and are not probed or advertised as game join addresses.

- `gateway`: `automatic` (default) or an explicit gateway IP address.
- `protocol`: `automatic` (default), `upnp`, `natpmp`, or `pcp`.
- `close-ports-on-stop`: removes only the mappings NMPF successfully created when enabled.

When a protocol is forced, NMPF does not fall back to other protocols. When a gateway is forced, UPnP discovery is restricted to that gateway and PCP/NAT-PMP requests are sent only to it. Mappings are renewed periodically so they remain active during longer server sessions.

Existing `config.txt` settings in the previous `UPnP` data directory are copied to the new NMPF directory when the new configuration does not already exist.

## Client settings and status report

Fabric / Quilt exposes a client settings screen through Mod Menu when **both Mod Menu and Cloth Config** are installed. Without those optional mods, NMPF still runs normally but does not add a Mod Menu screen. Fabric API / QFAPI is not required for NMPF's integrated-server lifecycle hook. Legacy Forge 1.7.x exposes its setting through its Forge Mods-menu config screen. Forge 1.8-1.12 uses Forge's native Mod List Config button and stores the setting in `config/nmpf.cfg`; Forge 1.13+ and NeoForge use their native config-spec screens.

- On integrated-server world startup, the host receives a summary of the Java mapping and all generic additional TCP/UDP mappings, followed by `State Loading...`.
- Only the primary Java TCP port is checked through MCStatus.io. Additional TCP/UDP mappings are not sent to MCStatus.io and are never shown as global join addresses.
- The final `WAN STATE` reports Java TCP reachability only as `PASSED`, `FAILED`, or `UNVERIFIED`. A public Java join address is shown only when the Java endpoint passes the external check.
- The Java address omits `:25565` only when the external Java port is the default 25565. Clicking the address copies it on Minecraft versions with the native `COPY_TO_CLIPBOARD` chat action; older versions still show plain text.
- `hideWanIp` hides the Java public address in chat (default: `false`). MCStatus.io still receives the Java public IP and port being checked. Cached MCStatus.io results are marked `(cached)`.
- NMPF does not probe UDP or additional TCP services; it only maps them. Public addresses for additional TCP/UDP ports are not displayed by NMPF.
- The Cloth Config screen exposes the shared config settings: enable NMPF, shutdown cleanup, gateway, protocol, Java port, 25 generic additional TCP/UDP port fields, two MOTD fields, and the client-only WAN-IP privacy preference. Additional ports beyond the 25 visible fields can be configured directly in `config.txt` and are preserved by GUI saves. Saved mapping settings take effect when the server/world next starts.

The messages are sent only to the integrated-server host in chat; they are never broadcast to other players. The LAN IP remains visible as a separate line. Joining players do not need NMPF installed or need to match the NMPF version. On Fabric, NMPF marks a modded registry optional only when its non-vanilla entries belong exclusively to Xaero's Minimap/World Map libraries; it does not relax registries containing other mods' entries. Other server mods may still impose their own loader, mod, or registry requirements. Dedicated servers and proxy platforms (Velocity, BungeeCord, and Waterfall) write the same status report to the local console.

Fabric / Quilt and Forge 1.7.x store the shared client preference in `config/nmpf/client.cfg`. Forge 1.8-1.12 stores it in `config/nmpf.cfg` and exposes it through Forge's Mods-menu Config button; Forge 1.13+ and NeoForge use native config-spec screens. Fabric detects integrated servers directly, so Fabric API / QFAPI is not required for NMPF's lifecycle hook.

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
    forge/             # Shared Forge 1.8+ entrypoint and event registration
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

The Gradle `:core` project compiles the shared runtime once; each platform project compiles only its adapter against that output. Forge 1.8+ uses one shared annotated entrypoint with an FML 1.8-1.12 lifecycle-event subscriber; Forge 1.7.x retains its separate legacy entrypoint. The build merges the shared output and all platform adapters into one universal JAR. Forge 1.7.2 compatibility is achieved by emitting Java 7-compatible class files in that same artifact; BungeeCord builds before #821 are not supported.

## Build

Building requires JDK 21 and Gradle 8.10.2.

The bundled NMPF classes are emitted as Java 7-compatible class files (class-file version 51) so Forge 1.7.2's ASM 4.1 scanner can inspect the same universal JAR. The runtime still requires Java 8+ APIs. Modern Fabric, Forge, NeoForge, and Velocity server versions still require Java 21 or newer because of their own platform requirements.

CI verifies the universal runtime on Java 8, 11, 17, 21, 25, and 27, checks class-file version 51, rejects Java 11 `CONSTANT_Dynamic` and Java 8 static/default interface calls, and exercises the same universal JAR on Forge 1.7.2 plus a pinned Forge 1.8-1.12 release. Java 7 `invokedynamic` constants are retained for Java 8 lambda support. SpongeAPI 7 runs on Java 8; current and experimental SpongeVanilla releases run on Java 25.

```bash
gradle build
```

The workflow builds one universal JAR using the standard zlib/DEFLATE implementation (without the Zopfli dependency), verifies platform descriptors and entrypoints, checks Folia support and loader listener signatures, and enforces a JAR limit below **80,000 bytes** and a downloadable ZIP artifact limit below **75,000 bytes**.

The primary distributable is the versioned universal JAR:

```
NMPF-<version>.jar
```

GitHub Releases created from `v*` tags contain only the universal JAR. Install that exact same file on Bukkit/Spigot/Paper/Folia, Fabric/Quilt, every Forge generation from Minecraft 1.7.2 onward, NeoForge, Sponge, Velocity, BungeeCord #821+, or Waterfall. Each platform selects its own descriptor and entrypoint. BungeeCord and Waterfall share the BungeeCord plugin adapter; Waterfall is an end-of-life proxy, so Velocity is the actively maintained proxy option.

## Embedded library

NMPF includes source from [NMPF Library](https://github.com/that1tg/nmpf-lib). The embedded copy is relocated into NMPF's internal package during the universal build. The library is licensed under Apache License 2.0; see [LICENSE-NMPF-Lib](LICENSE-NMPF-Lib) and [NOTICE](NOTICE). The embedded copy includes an NMPF-specific extension for renewing existing mappings.

## Acknowledgements

AI-assisted development: **ChatGPT (OpenAI)** and **OpenAI Codex** assisted with implementation, debugging, and documentation. Project direction, requirements, and final review remain with the NMPF maintainer.

## Network notes

Router support and configuration determine which protocols can be used. A failed discovery attempt does not prove that a protocol is unsupported. CGNAT, double NAT, VLANs, client isolation, firewalls, and ISP restrictions can prevent inbound reachability even when a router accepts a mapping.

Only forward ports required by your server, and ensure the services behind those ports are secured.
