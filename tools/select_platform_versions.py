#!/usr/bin/env python3
"""Select live platform releases for the combined Minecraft/proxy CI matrix.

Each platform contributes two random recommended releases, its newest release,
its oldest supported release, and its newest published snapshot when available.
All version identifiers are discovered from upstream metadata at runtime.
"""
from __future__ import annotations

import json
import os
import random
import re
import sys
import time
import xml.etree.ElementTree as ET
from concurrent.futures import ThreadPoolExecutor, as_completed
from html.parser import HTMLParser
from urllib.error import HTTPError, URLError
from urllib.parse import urlencode, urljoin, urlparse
from urllib.request import Request, urlopen

USER_AGENT = "NMPF-CI-version-selector/1.0 (+https://github.com/that1tg/nmpf)"
TIMEOUT = 30
UPSTREAM_RETRIES = 4
RETRYABLE_HTTP_STATUSES = {408, 425, 429, 500, 502, 503, 504, 522, 524}
SPONGE_MINIMUM_API = (7, 4, 0)


class TransientUpstreamError(RuntimeError):
    """An upstream metadata service failed temporarily after bounded retries."""

SPONGE_VERSION_PATTERN = re.compile(
    r"\b\d+\.\d+(?:\.\d+)?-\d+\.\d+\.\d+(?:-(?:RC\d+|SNAPSHOT))?\b",
    re.IGNORECASE,
)
RELEASE_ID_PATTERN = re.compile(r"^\d+(?:\.\d+){0,3}$")
SNAPSHOT_ID_PATTERN = re.compile(
    r"(?:snapshot|snap|(?:^|[-_])\d{2}w\d{2}[a-z](?:$|[-_]))", re.IGNORECASE
)


def fetch_bytes(url: str) -> bytes:
    headers = {
        "User-Agent": USER_AGENT,
        "Accept": "application/json,text/html,application/xml,*/*",
    }
    token = os.environ.get("GH_TOKEN") or os.environ.get("GITHUB_TOKEN")
    if urlparse(url).hostname == "api.github.com" and token:
        headers["Authorization"] = f"Bearer {token}"
        headers["X-GitHub-Api-Version"] = "2022-11-28"
    request = Request(url, headers=headers)
    for attempt in range(UPSTREAM_RETRIES):
        try:
            with urlopen(request, timeout=TIMEOUT) as response:
                return response.read()
        except HTTPError as error:
            if error.code in RETRYABLE_HTTP_STATUSES and attempt + 1 < UPSTREAM_RETRIES:
                time.sleep(1.0 * (2 ** attempt))
                continue
            message = f"Could not retrieve upstream metadata from {url}: {error}"
            if error.code in RETRYABLE_HTTP_STATUSES:
                raise TransientUpstreamError(message) from error
            raise RuntimeError(message) from error
        except (URLError, TimeoutError, OSError) as error:
            if attempt + 1 < UPSTREAM_RETRIES:
                time.sleep(1.0 * (2 ** attempt))
                continue
            raise TransientUpstreamError(
                f"Could not retrieve upstream metadata from {url} after {UPSTREAM_RETRIES} attempts: {error}"
            ) from error
    raise AssertionError("unreachable metadata retry state")


def fetch_json(url: str):
    try:
        return json.loads(fetch_bytes(url))
    except (UnicodeDecodeError, ValueError) as error:
        raise RuntimeError(f"Upstream endpoint did not return valid JSON: {url}: {error}") from error


def fetch_text(url: str) -> str:
    return fetch_bytes(url).decode("utf-8", errors="replace")


def numeric_version(version: str) -> tuple[int, ...]:
    return tuple(int(part) for part in re.findall(r"\d+", version))


def version_at_least(version: str, minimum: str) -> bool:
    actual = numeric_version(version)
    floor = numeric_version(minimum)
    width = max(len(actual), len(floor))
    return actual + (0,) * (width - len(actual)) >= floor + (0,) * (width - len(floor))


def is_snapshot(version: str) -> bool:
    return bool(SNAPSHOT_ID_PATTERN.search(version))


def is_release_id(version: str) -> bool:
    return bool(RELEASE_ID_PATTERN.fullmatch(version))


def slug(value: str) -> str:
    value = re.sub(r"[^A-Za-z0-9]+", "-", value).strip("-").lower()
    return value or "unknown"


def java_image(version: str, proxy: bool = False) -> str:
    parts = numeric_version(version)
    if not parts:
        return "itzg/mc-proxy:java25" if proxy else "itzg/minecraft-server:java25"
    if proxy:
        java = "java25" if parts[0] >= 4 else "java21"
    elif parts[0] == 1 and len(parts) > 1 and parts[1] < 17:
        java = "java8"
    elif parts[0] == 1 and len(parts) > 1 and parts[1] == 17:
        java = "java16"
    elif parts[0] == 1 and len(parts) > 1 and (
        parts[1] < 20 or (parts[1] == 20 and len(parts) > 2 and parts[2] < 5)
    ):
        java = "java17"
    elif parts[0] == 1:
        java = "java21"
    else:
        java = "java25"
    return f"itzg/{'mc-proxy' if proxy else 'minecraft-server'}:{java}"

def java_version_for_image(image: str) -> str:
    """Return the JDK major version matching an itzg Java image tag."""
    match = re.search(r":java(\d+)$", image)
    if match is None:
        raise RuntimeError(f"Cannot determine Java version from server image {image!r}.")
    return match.group(1)


def spigot_build_java(version: str) -> str:
    """Return the JDK required by Spigot BuildTools, not the server runtime."""
    # BuildTools revision 3170 for Minecraft 1.17 explicitly requires Java 16.
    # The resulting server itself runs on Java 17, so keep image selection separate.
    if numeric_version(version)[:2] == (1, 17):
        return "16"
    return java_version_for_image(java_image(version))


def record_identity(record: dict) -> str:
    return str(record.get("identity") or record.get("version") or "")


def integration_display_name(row: dict) -> str:
    """Create the concise, human-readable GitHub Actions matrix job label."""
    server_type = str(row["type"])
    labels = {
        "BUNGEECORD": "BungeeCord",
        "FABRIC": "Fabric",
        "FOLIA": "Folia",
        "FORGE": "Forge",
        "NEOFORGE": "NeoForge",
        "PAPER": "Paper",
        "PURPUR": "Purpur",
        "QUILT": "Quilt",
        "SPIGOT": "Spigot",
        "SPONGE": "Sponge",
        "SPONGECUSTOM": "Sponge",
        "VELOCITY": "Velocity",
        "WATERFALL": "Waterfall",
    }
    label = labels.get(server_type, server_type.title())
    version = str(row["version"])
    if server_type in {"BUNGEECORD", "VELOCITY", "WATERFALL"}:
        return f"Server: {label}, {version}"

    parts = [label, version]
    loader_versions = {
        "FABRIC": "fabric_loader_version",
        "FORGE": "forge_version",
        "NEOFORGE": "neoforge_version",
        "QUILT": "quilt_loader_version",
    }
    loader_key = loader_versions.get(server_type)
    loader_version = row.get(loader_key) if loader_key else None
    if loader_version not in (None, ""):
        parts.append(str(loader_version))
    return "Server: " + ", ".join(parts)


def client_display_name(row: dict) -> str:
    """Create the concise label for an unauthenticated Minecraft client test."""
    labels = {"FABRIC": "Fabric", "QUILT": "Quilt", "FORGE": "Forge", "NEOFORGE": "NeoForge"}
    platform = labels[str(row["type"])]
    parts = [platform, str(row["version"])]
    loader_keys = {"FABRIC": "fabric_loader_version", "QUILT": "quilt_loader_version", "FORGE": "forge_version", "NEOFORGE": "neoforge_version"}
    loader = row.get(loader_keys[str(row["type"])])
    if loader not in (None, ""):
        parts.append(str(loader))
    return "Client: " + ", ".join(parts)

def select_platform(
    platform: str,
    server_type: str,
    recommended: list[dict],
    *,
    latest: dict | None = None,
    earliest: dict | None = None,
    snapshot: dict | None = None,
    pinned: list[tuple[str, dict]] | None = None,
    directory: str,
    proxy: bool = False,
) -> list[dict]:
    """Build the requested release slots from an ordered supported-release list."""
    unique: dict[str, dict] = {}
    for record in recommended:
        identity = record_identity(record)
        if identity:
            unique[identity] = record
    releases = list(unique.values())
    if len(releases) < 2:
        raise RuntimeError(
            f"{platform} exposes only {len(releases)} recommended/supported releases; "
            "at least two are required for random selection."
        )

    latest_record = latest or releases[-1]
    earliest_record = earliest or releases[0]
    endpoint_ids = {record_identity(latest_record), record_identity(earliest_record)}
    pinned_slots = pinned or []
    pinned_ids = {record_identity(record) for _, record in pinned_slots}
    if endpoint_ids & pinned_ids:
        raise RuntimeError(f"{platform} pinned generation release duplicates its latest or earliest release.")
    reserved_ids = endpoint_ids | pinned_ids
    random_pool = [record for record in releases if record_identity(record) not in reserved_ids]
    if len(random_pool) < 2:
        raise RuntimeError(
            f"{platform} has only {len(random_pool)} distinct recommended releases "
            "after reserving its latest, earliest, and pinned generation releases; "
            "two separate random recommended selections cannot be made."
        )
    random_picks = random.SystemRandom().sample(random_pool, 2)

    slots = [
        ("recommended-random-1", random_picks[0]),
        ("recommended-random-2", random_picks[1]),
        ("latest", latest_record),
        ("earliest", earliest_record),
    ]
    slots.extend(pinned_slots)
    if snapshot is not None:
        slots.append(("newest-snapshot", snapshot))

    rows = []
    for role, record in slots:
        version = str(record["version"])
        row = {
            "server": f"{platform}-{slug(record_identity(record))}-{slug(role)}",
            "selection": role,
            "type": server_type,
            "version": version,
            "image": record.get("image") or java_image(version, proxy=proxy),
            "directory": record.get("directory") or directory,
        }
        for key in (
            "server_url",
            "build_id",
            "forge_version",
            "forge_maven_version",
            "neoforge_version",
            "fabric_loader_version",
            "quilt_loader_version",
            "api_version",
            "build_java",
            "bungee_commit",
        ):
            if record.get(key) not in (None, ""):
                row[key] = record[key]
        row["display_name"] = integration_display_name(row)
        rows.append(row)
    return rows


class HrefParser(HTMLParser):
    def __init__(self) -> None:
        super().__init__()
        self.hrefs: list[str] = []

    def handle_starttag(self, tag: str, attrs) -> None:
        if tag.lower() == "a":
            href = dict(attrs).get("href", "").strip()
            if href:
                self.hrefs.append(href)


def spigot_versions() -> tuple[list[dict], dict | None]:
    # Spigot's official version index is the source of its supported revisions.
    index_url = "https://hub.spigotmc.org/versions/"
    parser = HrefParser()
    parser.feed(fetch_text(index_url))
    versions = set()
    snapshots = set()
    for href in parser.hrefs:
        filename = urlparse(urljoin(index_url, href)).path.rsplit("/", 1)[-1]
        if not filename.endswith(".json") or filename == "latest.json":
            continue
        version = filename[:-5]
        if is_release_id(version):
            versions.add(version)
        elif is_snapshot(version):
            snapshots.add(version)
    if len(versions) < 2:
        raise RuntimeError("Spigot's official version index did not expose at least two supported releases.")
    ordered = sorted(versions, key=numeric_version)
    records = [
        {
            "identity": version,
            "version": version,
            "image": java_image(version),
            "build_java": spigot_build_java(version),
            "directory": "plugins",
        }
        for version in ordered
    ]
    snapshot_version = max(snapshots, key=numeric_version) if snapshots else None
    snapshot = None
    if snapshot_version:
        snapshot = {
            "identity": snapshot_version,
            "version": snapshot_version,
            "image": java_image(snapshot_version),
            "build_java": spigot_build_java(snapshot_version),
            "directory": "plugins",
        }
    return records, snapshot

def fabric_or_quilt_versions(platform: str) -> tuple[list[dict], dict | None]:
    if platform == "fabric":
        base = "https://meta.fabricmc.net/v2"
        server_type = "FABRIC"
        loader_key = "fabric_loader_version"
        minimum_game = "1.14"
    else:
        base = "https://meta.quiltmc.org/v3"
        server_type = "QUILT"
        loader_key = "quilt_loader_version"
        minimum_game = "1.14.4"

    games = fetch_json(f"{base}/versions/game")
    if not isinstance(games, list):
        raise RuntimeError(f"{platform} metadata did not return a game-version list.")

    def loader_for(game_version: str, require_stable: bool) -> str | None:
        try:
            loaders = fetch_json(f"{base}/versions/loader/{game_version}")
        except RuntimeError:
            return None
        if not isinstance(loaders, list):
            return None
        candidates = []
        for item in loaders:
            loader = item.get("loader", {}) if isinstance(item, dict) else {}
            version = str(loader.get("version", "")).strip()
            if not version:
                continue
            if platform == "quilt":
                # Quilt v3 has no Fabric-style stable boolean. Prefer a
                # release loader, falling back to the newest published beta.
                stable = not re.search(r"(?:beta|alpha|snapshot|pre|rc)", version, re.IGNORECASE)
                candidates.append((stable, numeric_version(version), version))
            elif loader.get("stable") is True:
                candidates.append((True, numeric_version(version), version))
            elif not require_stable:
                candidates.append((False, numeric_version(version), version))
        if not candidates:
            return None

        # The game/loader list can include combinations before the matching
        # server installer profile has been published. Validate the exact
        # profile used by the server installer, and try older loader builds
        # when the newest one has no server profile.
        if platform == "quilt":
            candidates.sort(key=lambda item: (item[0], item[1]), reverse=True)
        else:
            candidates.sort(key=lambda item: (item[0], item[1]), reverse=True)

        for _, _, version in candidates:
            try:
                profile = fetch_json(
                    f"{base}/versions/loader/{game_version}/{version}/server/json"
                )
            except RuntimeError:
                continue
            if (
                isinstance(profile, dict)
                and profile.get("inheritsFrom") == game_version
                and (profile.get("mainClass") or profile.get("launcherMainClass"))
            ):
                return version
        return None

    stable_games = [
        str(item.get("version", ""))
        for item in games
        if isinstance(item, dict) and item.get("stable") is True
        and is_release_id(str(item.get("version", "")))
        and version_at_least(str(item.get("version", "")), minimum_game)
    ]
    stable_games.sort(key=numeric_version)
    if len(stable_games) < 2:
        raise RuntimeError(f"{platform} metadata exposes fewer than two stable game releases.")

    records = []
    failures = []
    with ThreadPoolExecutor(max_workers=12) as pool:
        futures = {
            pool.submit(loader_for, version, True): version
            for version in stable_games
        }
        for future in as_completed(futures):
            version = futures[future]
            loader = future.result()
            if not loader:
                failures.append(version)
                continue
            records.append({
                "identity": version,
                "version": version,
                loader_key: loader,
                "image": java_image(version),
                "directory": "mods",
            })
    records.sort(key=lambda item: numeric_version(item["version"]))
    if len(records) < 4:
        raise RuntimeError(
            f"{platform} has only {len(records)} stable game/loader combinations."
            + (f" Loader metadata unavailable for: {', '.join(failures[:8])}" if failures else "")
        )

    snapshot_record = None
    snapshot_games = [
        str(item.get("version", ""))
        for item in games
        if isinstance(item, dict) and item.get("stable") is False
        and is_snapshot(str(item.get("version", "")))
    ]
    # Meta endpoints list newest entries first. Try candidates in that order.
    for version in snapshot_games:
        loader = loader_for(version, False)
        if loader:
            snapshot_record = {
                "identity": version,
                "version": version,
                loader_key: loader,
                "image": java_image(version),
                "directory": "mods",
            }
            break
    if platform == "quilt":
        # The Quilt installer itself needs Java 17+, while newer Minecraft
        # releases need Java 21/25. Keep the selected game's runtime requirement
        # and only raise older Java 8 targets to Java 17.
        for record in records:
            if record["image"].endswith(":java8"):
                record["image"] = "itzg/minecraft-server:java17"
        if snapshot_record and snapshot_record["image"].endswith(":java8"):
            snapshot_record["image"] = "itzg/minecraft-server:java17"
    return records, snapshot_record


def forge_runtime_image(game_version: str) -> str:
    """Choose a runtime that retains the Java APIs needed by legacy Forge."""
    return java_image(game_version)


def forge_maven_artifact_version(game_version: str, forge_version: str, published: list[str]) -> str:
    """Resolve Forge's actual Maven version; legacy releases use nonuniform suffixes."""
    base = f"{game_version}-{forge_version}"
    matches = [value for value in published if value == base or value.startswith(base + "-")]
    if not matches:
        raise RuntimeError(
            f"Forge Maven metadata has no artifact version for Minecraft {game_version} "
            f"Forge {forge_version}."
        )
    if base in matches:
        return base
    if len(matches) != 1:
        raise RuntimeError(
            f"Forge Maven metadata has ambiguous coordinates for {base}: {', '.join(matches)}"
        )
    return matches[0]


def forge_versions() -> tuple[list[dict], dict, dict | None]:
    data = fetch_json("https://files.minecraftforge.net/net/minecraftforge/forge/promotions_slim.json")
    maven_metadata = ET.fromstring(fetch_bytes(
        "https://maven.minecraftforge.net/net/minecraftforge/forge/maven-metadata.xml"
    ))
    published_maven_versions = [
        node.text.strip() for node in maven_metadata.findall(".//version")
        if node.text and node.text.strip()
    ]
    promotions = data.get("promos", {}) if isinstance(data, dict) else {}
    recommended = []
    latest = []
    snapshots = []
    for key, forge_version in promotions.items():
        match = re.fullmatch(r"(.+)-(recommended|latest|snapshot)", str(key), re.IGNORECASE)
        if not match:
            continue
        game_version, channel = match.groups()
        # Forge's legacy coremod bootstrap relies on the Nashorn scripting
        # engine bundled with Java 8. Keep the same runtime selected for the
        # matching Minecraft version instead of forcing Java 16, which removed
        # the jdk.nashorn API and prevents older Forge releases from starting.
        forge_image = forge_runtime_image(game_version)
        maven_version = forge_maven_artifact_version(
            game_version, str(forge_version), published_maven_versions
        )
        record = {
            "identity": f"{game_version}-{forge_version}",
            "version": game_version,
            "forge_version": str(forge_version),
            "forge_maven_version": maven_version,
            "image": forge_image,
            "directory": "mods",
        }
        # Forge 1.7.x uses the cpw.mods.fml entrypoint; Forge 1.8-1.12
        # uses the shared Forge entrypoint with its legacy FML event bridge;
        # Forge 1.13+ uses modern event registration. Include every promoted
        # Minecraft release starting at 1.7.2.
        supported_forge = version_at_least(game_version, "1.7.2")
        if channel.lower() == "recommended" and is_release_id(game_version) and supported_forge:
            recommended.append(record)
        elif channel.lower() == "latest" and is_release_id(game_version) and supported_forge:
            latest.append(record)
        elif channel.lower() == "snapshot" and is_snapshot(game_version):
            snapshots.append(record)
    recommended.sort(key=lambda item: numeric_version(item["version"]))
    latest.sort(key=lambda item: numeric_version(item["version"]))
    if len(recommended) < 2 or not latest:
        raise RuntimeError("Forge promotions metadata lacks enough recommended releases or a latest release.")
    snapshot = max(snapshots, key=lambda item: numeric_version(item["version"])) if snapshots else None
    return recommended, latest[-1], snapshot


def apply_minecraft_java_metadata(matrix: list[dict]) -> None:
    """Prefer Mojang's published javaVersion metadata for selected game versions.

    The itzg image tags are deliberately mapped to supported runtime families:
    Java 8, 17, 21, and 25. For example, a platform requiring Java 16 runs on
    the Java 17 image. Missing metadata falls back to java_image's conservative
    version-family rules so one unavailable metadata document cannot empty CI.
    """
    proxy_types = {"VELOCITY", "BUNGEECORD", "WATERFALL"}
    game_versions = {
        str(row["version"])
        for row in matrix
        if row.get("type") not in proxy_types
    }
    if not game_versions:
        return

    manifest = fetch_json("https://piston-meta.mojang.com/mc/game/version_manifest_v2.json")
    entries = manifest.get("versions", []) if isinstance(manifest, dict) else []
    urls = {
        str(item.get("id")): str(item.get("url"))
        for item in entries
        if isinstance(item, dict) and item.get("id") and item.get("url")
    }
    selected = {version: urls[version] for version in game_versions if version in urls}

    def major_for(url: str) -> int | None:
        try:
            metadata = fetch_json(url)
        except RuntimeError:
            return None
        java = metadata.get("javaVersion", {}) if isinstance(metadata, dict) else {}
        major = java.get("majorVersion") if isinstance(java, dict) else None
        return int(major) if isinstance(major, int) or str(major).isdigit() else None

    majors = {}
    with ThreadPoolExecutor(max_workers=12) as pool:
        futures = {pool.submit(major_for, url): version for version, url in selected.items()}
        for future in as_completed(futures):
            version = futures[future]
            major = future.result()
            if major is not None:
                majors[version] = major

    def image_for_major(major: int) -> str:
        if major <= 8:
            image_java = 8
        elif major == 16:
            image_java = 16
        elif major <= 17:
            image_java = 17
        elif major <= 21:
            image_java = 21
        else:
            image_java = 25
        return f"itzg/minecraft-server:java{image_java}"

    for row in matrix:
        if row.get("type") in proxy_types:
            continue
        version = str(row.get("version", ""))
        major = majors.get(version)
        if major is not None:
            row["image"] = image_for_major(major)

        # Quilt's installer requires Java 17, even when the old game itself
        # advertises Java 8 as its runtime baseline.
        if row.get("type") == "QUILT" and (
            row["image"].endswith(":java8") or row["image"].endswith(":java16")
        ):
            # The Quilt installer itself needs Java 17, even for Minecraft
            # versions whose vanilla runtime metadata specifies Java 8 or 16.
            row["image"] = "itzg/minecraft-server:java17"

        # Forge 1.16.3-1.16.5 is affected by a JDK 8u321+ internal API
        # regression. Java 11 retains Nashorn and avoids that JDK 8 regression.
        if (
            row.get("type") == "FORGE"
            and version_at_least(version, "1.16.3")
            and not version_at_least(version, "1.16.6")
        ):
            row["image"] = "itzg/minecraft-server:java11"


def minecraft_manifest() -> tuple[list[str], list[str]]:
    manifest = fetch_json("https://piston-meta.mojang.com/mc/game/version_manifest_v2.json")
    versions = manifest.get("versions", []) if isinstance(manifest, dict) else []
    releases = [
        str(item.get("id", "")) for item in versions
        if item.get("type") == "release" and is_release_id(str(item.get("id", "")))
    ]
    snapshots = [
        str(item.get("id", "")) for item in versions
        if item.get("type") == "snapshot" and is_snapshot(str(item.get("id", "")))
    ]
    return releases, snapshots


def neoforge_versions() -> tuple[list[dict], dict | None]:
    url = "https://maven.neoforged.net/releases/net/neoforged/neoforge/maven-metadata.xml"
    root = ET.fromstring(fetch_bytes(url))
    all_versions = [
        node.text.strip()
        for node in root.findall(".//version")
        if node.text and node.text.strip()
    ]
    stable_versions = [
        version for version in all_versions
        if not re.search(r"(?:beta|alpha|snapshot|pre|rc)", version, re.IGNORECASE)
    ]
    game_releases, game_snapshots = minecraft_manifest()

    def metadata_prefix(game_version: str) -> str:
        if game_version.startswith("1."):
            parts = game_version.split(".")[1:]
            if len(parts) == 1:
                return f"{parts[0]}.0"
            return ".".join(parts)
        return game_version

    records = []
    for game_version in game_releases:
        prefix = metadata_prefix(game_version)
        candidates = [
            version for version in stable_versions
            if version == prefix or version.startswith(prefix + ".")
        ]
        if not candidates:
            continue
        chosen = max(candidates, key=numeric_version)
        records.append({
            "identity": f"{game_version}-{chosen}",
            "version": game_version,
            "neoforge_version": chosen,
            "image": java_image(game_version),
            "directory": "mods",
        })
    records.sort(key=lambda item: numeric_version(item["version"]))
    if len(records) < 2:
        raise RuntimeError("NeoForge Maven metadata did not map to at least two stable Minecraft releases.")

    snapshot_record = None
    for game_version in game_snapshots:
        prefix = metadata_prefix(game_version)
        candidates = [
            version for version in all_versions
            if version.startswith(prefix) and is_snapshot(version)
        ]
        if candidates:
            chosen = max(candidates, key=numeric_version)
            snapshot_record = {
                "identity": f"{game_version}-{chosen}",
                "version": game_version,
                "neoforge_version": chosen,
                "image": java_image(game_version),
                "directory": "mods",
            }
            break
    return records, snapshot_record


def paper_mc_project_versions(project: str) -> tuple[list[dict], dict | None]:
    data = fetch_json(f"https://fill.papermc.io/v3/projects/{project}")
    version_groups = data.get("versions", {}) if isinstance(data, dict) else {}
    versions = []
    for group in version_groups.values():
        for value in group:
            value = str(value)
            if value not in versions:
                versions.append(value)

    minimum_by_project = {
        "paper": "1.7.10",
        "folia": "1.19.4",
        "velocity": "3.4.0",
    }
    minimum = minimum_by_project.get(project)
    stable_versions = sorted(
        {
            value for value in versions
            if is_release_id(value) and (minimum is None or version_at_least(value, minimum))
        },
        key=numeric_version,
    )
    if len(stable_versions) < 2:
        raise RuntimeError(f"PaperMC project {project} has fewer than two stable release versions.")

    def build_for(version: str, stable_only: bool) -> dict | None:
        builds = fetch_json(
            f"https://fill.papermc.io/v3/projects/{project}/versions/{version}/builds"
        )
        if not isinstance(builds, list):
            return None
        for build in builds:
            if stable_only and build.get("channel") != "STABLE":
                continue
            download = (
                build.get("downloads", {})
                .get("server:default", {})
                .get("url", "")
            )
            if download.startswith("https://"):
                return {
                    "identity": f"{version}-build-{build.get('id', '')}",
                    "version": version,
                    "build_id": str(build.get("id", "")),
                    "server_url": download,
                    "image": java_image(version),
                    "directory": "plugins",
                }
        return None

    records = []
    failures = []
    with ThreadPoolExecutor(max_workers=4) as pool:
        futures = {pool.submit(build_for, version, True): version for version in stable_versions}
        for future in as_completed(futures):
            version = futures[future]
            record = future.result()
            if record:
                records.append(record)
            else:
                failures.append(version)
    records.sort(key=lambda item: numeric_version(item["version"]))
    if len(records) < 2:
        raise RuntimeError(
            f"PaperMC project {project} has fewer than two versions with stable server builds. "
            + (f"Unavailable: {', '.join(failures[:8])}" if failures else "")
        )

    snapshot_record = None
    snapshot_versions = [value for value in versions if is_snapshot(value)]
    # Snapshot identifiers are usually listed newest first in Fill metadata.
    for version in snapshot_versions:
        record = build_for(version, False)
        if record:
            snapshot_record = record
            break
    return records, snapshot_record


def purpur_versions() -> tuple[list[dict], dict | None]:
    """Discover runnable Purpur builds from Purpur's official version/build API."""
    base = "https://api.purpurmc.org/v2/purpur"
    versions_data = fetch_json(base)
    version_names = versions_data.get("versions", []) if isinstance(versions_data, dict) else []
    versions = sorted(
        {str(value) for value in version_names if is_release_id(str(value))},
        key=numeric_version,
    )
    if len(versions) < 2:
        raise RuntimeError("Purpur metadata exposes fewer than two stable Minecraft releases.")

    def latest_build(version: str) -> dict | None:
        data = fetch_json(f"{base}/{version}")
        builds = data.get("builds", {}) if isinstance(data, dict) else {}
        all_builds = builds.get("all", []) if isinstance(builds, dict) else []
        build_numbers = [int(value) for value in all_builds if str(value).isdigit()]
        if not build_numbers:
            return None
        build_id = str(max(build_numbers))
        return {
            "identity": f"{version}-build-{build_id}",
            "version": version,
            "build_id": build_id,
            "server_url": f"{base}/{version}/{build_id}/download",
            "image": java_image(version),
            "directory": "plugins",
        }

    records = []
    failures = []
    with ThreadPoolExecutor(max_workers=10) as pool:
        futures = {pool.submit(latest_build, version): version for version in versions}
        for future in as_completed(futures):
            version = futures[future]
            try:
                record = future.result()
                if record:
                    records.append(record)
                else:
                    failures.append(version)
            except RuntimeError:
                failures.append(version)
    records.sort(key=lambda item: numeric_version(item["version"]))
    if len(records) < 4:
        raise RuntimeError(
            "Purpur exposes fewer than four runnable Minecraft/build combinations. "
            + (f"Unavailable: {', '.join(failures[:8])}" if failures else "")
        )
    # Purpur publishes numbered builds, not a distinct snapshot channel.
    return records, None


def bungee_records() -> tuple[list[dict], dict | None]:
    releases = fetch_json(
        "https://api.github.com/repos/SpigotMC/BungeeCord/releases?per_page=100"
    )
    if not isinstance(releases, list):
        raise RuntimeError("SpigotMC BungeeCord releases API did not return a release list.")

    stable = []
    snapshots = []
    for release in releases:
        if release.get("draft"):
            continue
        asset = next(
            (
                item for item in release.get("assets", [])
                if item.get("name") == "BungeeCord.jar"
                and str(item.get("browser_download_url", "")).startswith("https://github.com/")
            ),
            None,
        )
        if asset is None:
            continue
        tag = str(release.get("tag_name", ""))
        build_match = re.search(r"(?:b|build/)(\d+)$", tag, re.IGNORECASE)
        build_id = build_match.group(1) if build_match else tag.rsplit("/", 1)[-1]
        published = str(release.get("published_at") or release.get("created_at") or "")
        record = {
            "identity": tag or build_id,
            "version": build_id,
            "server_url": asset["browser_download_url"],
            "image": "itzg/mc-proxy:java25",
            "directory": "plugins",
            "_published": published,
        }
        if release.get("prerelease") or is_snapshot(tag):
            snapshots.append(record)
        else:
            stable.append(record)

    # Build #821 is the earliest verified BungeeCord release whose plugin
    # loader checks bungee.yml before plugin.yml. Older builds only read
    # plugin.yml, which conflicts with the Bukkit descriptor in this universal JAR.
    stable.append({
        "identity": "build-821",
        "version": "821",
        # Jenkins' archived binary is not reliably downloadable. Pin the
        # exact upstream source revision that includes bungee.yml support.
        "bungee_commit": "4c5689d10e5c3b54bf253a646f4e4963bf3986fe",
        "image": "itzg/mc-proxy:java17",
        "directory": "plugins",
        "_published": "2014-02-04T11:03:12Z",
    })

    stable.sort(key=lambda item: item["_published"])
    snapshots.sort(key=lambda item: item["_published"])
    if len(stable) < 2:
        raise RuntimeError("BungeeCord exposes fewer than two stable runnable releases.")
    for record in stable + snapshots:
        record.pop("_published", None)
    return stable, snapshots[-1] if snapshots else None


def sponge_page(minecraft_version: str | None = None) -> tuple[str, HrefParser, str]:
    base_url = "https://dl.spongepowered.org/spongevanilla"
    url = base_url if minecraft_version is None else (
        base_url + "?" + urlencode({"minecraft": minecraft_version})
    )
    source = fetch_text(url)
    parser = HrefParser()
    parser.feed(source)
    # HTML text is needed to identify the exact official "recommended" section.
    text_content = re.sub(r"<[^>]+>", " ", source)
    text_content = re.sub(r"\s+", " ", text_content)
    return url, parser, text_content


def sponge_release(minecraft_version: str | None = None, heading: str = "Latest Recommended Build") -> dict:
    url, parser, text_content = sponge_page(minecraft_version)
    start = text_content.find(heading)
    if start < 0:
        raise RuntimeError(f"No {heading!r} section on SpongeVanilla page {url}.")
    end_candidates = [
        position for marker in ("All builds", "Latest Snapshot Build")
        if (position := text_content.find(marker, start + len(heading))) >= 0
    ]
    end = min(end_candidates) if end_candidates else len(text_content)
    section = text_content[start:end]
    match = SPONGE_VERSION_PATTERN.search(section)
    if match is None:
        raise RuntimeError(f"Could not parse the {heading!r} SpongeVanilla release on {url}.")

    full_version = match.group(0)
    artifact_prefix = f"spongevanilla-{full_version}"
    download_url = ""
    for href in parser.hrefs:
        absolute = urljoin(url, href)
        filename = urlparse(absolute).path.rsplit("/", 1)[-1]
        if (
            filename.startswith(artifact_prefix)
            and filename.endswith(".jar")
            and not filename.endswith("-sources.jar")
        ):
            download_url = absolute
            break
    if not download_url:
        raise RuntimeError(f"SpongeVanilla did not publish a runnable JAR link for {full_version}.")

    minecraft, api_version = full_version.split("-", 1)
    if numeric_version(api_version) < SPONGE_MINIMUM_API:
        raise RuntimeError(
            f"SpongeVanilla {minecraft} uses SpongeAPI {api_version}, below the supported 7.4.0 minimum."
        )
    return {
        "identity": full_version,
        "version": minecraft,
        "api_version": api_version,
        "server_url": download_url,
        "image": java_image(minecraft),
        "directory": "mods",
    }


def sponge_minecraft_versions() -> list[str]:
    # Maven metadata enumerates the published versions; no in-repository fallback list.
    metadata_url = (
        "https://repo.spongepowered.org/repository/maven-releases/"
        "org/spongepowered/spongevanilla/maven-metadata.xml"
    )
    try:
        root = ET.fromstring(fetch_bytes(metadata_url))
        published = [
            node.text.strip()
            for node in root.findall(".//version")
            if node.text and node.text.strip()
        ]
    except (RuntimeError, ET.ParseError):
        published = []

    versions = set()
    for value in published:
        match = re.match(r"^(\d+(?:\.\d+){1,2})-\d+\.\d+\.\d+", value)
        if match:
            versions.add(match.group(1))

    # The live download page can also expose version links; use it as a fallback
    # metadata source, not a hardcoded list of Minecraft versions.
    if not versions:
        _, parser, _ = sponge_page()
        for href in parser.hrefs:
            parsed = urlparse(urljoin("https://dl.spongepowered.org/spongevanilla", href))
            candidate = parsed.query
            candidate_match = re.search(r"(?:minecraft=)(\d+(?:\.\d+){1,2})", candidate)
            if candidate_match:
                versions.add(candidate_match.group(1))
    return sorted(versions, key=numeric_version)


def sponge_records() -> tuple[list[dict], dict | None]:
    minecraft_versions = sponge_minecraft_versions()
    if len(minecraft_versions) < 2:
        raise RuntimeError("SpongeVanilla metadata exposes fewer than two Minecraft versions.")

    records = []
    failures = []
    with ThreadPoolExecutor(max_workers=10) as pool:
        futures = {
            pool.submit(sponge_release, version): version
            for version in minecraft_versions
        }
        for future in as_completed(futures):
            version = futures[future]
            try:
                records.append(future.result())
            except RuntimeError as error:
                failures.append((version, error))
    records.sort(key=lambda item: numeric_version(item["version"]))
    if len(records) < 2:
        details = "; ".join(f"{version}: {error}" for version, error in failures[:6])
        if failures and all(isinstance(error, TransientUpstreamError) for _, error in failures):
            raise TransientUpstreamError(
                "SpongeVanilla recommended-build metadata was temporarily unavailable. " + details
            )
        raise RuntimeError(
            "SpongeVanilla returned fewer than two recommended releases. " + details
        )

    snapshot = None
    try:
        snapshot = sponge_release(None, "Latest Snapshot Build")
    except RuntimeError:
        pass
    return records, snapshot


def forge_generation_pins(releases: list[dict]) -> list[tuple[str, dict]]:
    """Pin both the first intermediate Forge release and Minecraft 1.8.9."""
    intermediate = [
        record for record in releases
        if version_at_least(record["version"], "1.8")
        and not version_at_least(record["version"], "1.13")
    ]
    if not intermediate:
        raise RuntimeError("Forge promotions metadata has no recommended 1.8-1.12 release for the lifecycle bridge test.")
    intermediate.sort(key=lambda record: numeric_version(record["version"]))
    forge_189 = next((record for record in intermediate if record["version"] == "1.8.9"), None)
    if forge_189 is None:
        raise RuntimeError("Forge promotions metadata has no recommended Minecraft 1.8.9 release for the requested compatibility test.")
    pinned = [("generation-1.8-1.12", intermediate[0])]
    if intermediate[0]["version"] != "1.8.9":
        pinned.append(("generation-1.8.9", forge_189))
    return pinned

def main() -> int:
    try:
        matrix: list[dict] = []
        selected_counts: dict[str, dict[str, int]] = {}

        def add(platform: str, server_type: str, records: list[dict], **kwargs) -> None:
            rows = select_platform(platform, server_type, records, **kwargs)
            matrix.extend(rows)
            selected_counts[platform] = {
                "recommended_random": sum(
                    row["selection"].startswith("recommended-random") for row in rows
                ),
                "latest": sum(row["selection"] == "latest" for row in rows),
                "earliest": sum(row["selection"] == "earliest" for row in rows),
                "snapshot": sum(row["selection"] == "newest-snapshot" for row in rows),
                "pinned": sum(row["selection"].startswith("generation-") for row in rows),
            }

        spigot, spigot_snapshot = spigot_versions()
        add("spigot", "SPIGOT", spigot, snapshot=spigot_snapshot, directory="plugins")

        fabric, fabric_snapshot = fabric_or_quilt_versions("fabric")
        add("fabric", "FABRIC", fabric, snapshot=fabric_snapshot, directory="mods")

        quilt, quilt_snapshot = fabric_or_quilt_versions("quilt")
        add("quilt", "QUILT", quilt, snapshot=quilt_snapshot, directory="mods")

        forge, forge_latest, forge_snapshot = forge_versions()
        add(
            "forge", "FORGE", forge, latest=forge_latest,
            snapshot=forge_snapshot,
            pinned=forge_generation_pins(forge),
            directory="mods",
        )

        neoforge, neoforge_snapshot = neoforge_versions()
        add("neoforge", "NEOFORGE", neoforge, snapshot=neoforge_snapshot, directory="mods")

        paper, paper_snapshot = paper_mc_project_versions("paper")
        add("paper", "PAPER", paper, snapshot=paper_snapshot, directory="plugins")

        purpur, purpur_snapshot = purpur_versions()
        add("purpur", "PURPUR", purpur, snapshot=purpur_snapshot, directory="plugins")

        folia, folia_snapshot = paper_mc_project_versions("folia")
        add("folia", "FOLIA", folia, snapshot=folia_snapshot, directory="plugins")

        velocity, velocity_snapshot = paper_mc_project_versions("velocity")
        for record in velocity:
            record["image"] = java_image(record["version"], proxy=True)
        if velocity_snapshot:
            velocity_snapshot["image"] = java_image(velocity_snapshot["version"], proxy=True)
        add(
            "velocity", "VELOCITY", velocity, snapshot=velocity_snapshot,
            directory="plugins", proxy=True,
        )

        waterfall, waterfall_snapshot = paper_mc_project_versions("waterfall")
        for record in waterfall:
            record["image"] = java_image(record["version"], proxy=True)
        if waterfall_snapshot:
            waterfall_snapshot["image"] = java_image(waterfall_snapshot["version"], proxy=True)
        add(
            "waterfall", "WATERFALL", waterfall, snapshot=waterfall_snapshot,
            directory="plugins", proxy=True,
        )

        bungee, bungee_snapshot = bungee_records()
        add(
            "bungeecord", "BUNGEECORD", bungee, snapshot=bungee_snapshot,
            directory="plugins", proxy=True,
        )

        try:
            sponge, sponge_snapshot = sponge_records()
        except TransientUpstreamError as error:
            # Sponge's public download site has intermittent origin outages.
            # Do not fail every platform's CI matrix because this optional
            # integration source is temporarily unavailable.
            print(
                "::warning::Skipping Sponge integration jobs for this run after "
                f"upstream retries were exhausted: {error}",
                file=sys.stderr,
            )
        else:
            add(
                "sponge", "SPONGECUSTOM", sponge, snapshot=sponge_snapshot,
                directory="mods",
            )

        if not matrix:
            raise RuntimeError("The dynamically selected integration matrix is empty.")
        apply_minecraft_java_metadata(matrix)
        if len({row["server"] for row in matrix}) != len(matrix):
            raise RuntimeError("The dynamically selected integration matrix contains duplicate job names.")
        for platform, counts in selected_counts.items():
            if counts["recommended_random"] != 2 or counts["latest"] != 1 or counts["earliest"] != 1:
                raise RuntimeError(f"{platform} did not produce two random, one latest, and one earliest selection.")
            if counts["snapshot"] not in (0, 1):
                raise RuntimeError(f"{platform} produced an invalid snapshot selection count.")

        client_types = {"FABRIC", "QUILT", "FORGE", "NEOFORGE"}
        client_matrix = []
        for row in matrix:
            if row.get("type") not in client_types:
                continue
            client = {
                key: value for key, value in row.items()
                if key in {
                    "type", "version", "forge_version", "forge_maven_version", "neoforge_version",
                    "fabric_loader_version", "quilt_loader_version", "selection", "image",
                }
            }
            client["java"] = java_version_for_image(row["image"])
            client["display_name"] = client_display_name(client)
            client_matrix.append(client)
        if not client_matrix:
            raise RuntimeError("The dynamically selected client matrix is empty.")
        if len({row["display_name"] for row in client_matrix}) != len(client_matrix):
            raise RuntimeError("The dynamically selected client matrix contains duplicate job names.")

        print(f"matrix={json.dumps(matrix, separators=(',', ':'))}")
        print(f"client_matrix={json.dumps(client_matrix, separators=(',', ':'))}")
        print(
            "::notice::Dynamic matrix contains "
            + str(len(matrix))
            + " jobs across "
            + str(len(selected_counts))
            + " platforms; "
            + json.dumps(selected_counts, separators=(",", ":")),
            file=sys.stderr,
        )
    except (RuntimeError, ET.ParseError, KeyError, TypeError, ValueError) as error:
        print(f"::error::{error}", file=sys.stderr)
        return 1
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
