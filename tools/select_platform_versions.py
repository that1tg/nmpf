#!/usr/bin/env python3
"""Choose three random supported releases and one always-latest release per platform."""
from __future__ import annotations

import json
import random
import re
import sys
from concurrent.futures import ThreadPoolExecutor, as_completed
from html.parser import HTMLParser
from urllib.error import HTTPError, URLError
from urllib.parse import parse_qs, urlencode, urljoin, urlparse
from urllib.request import Request, urlopen

USER_AGENT = "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"
TIMEOUT = 30
SPONGE_MINIMUM_MINECRAFT = (1, 12, 2)
SPONGE_MINIMUM_API = (7, 4, 0)
SPONGE_MINECRAFT_FALLBACK = (
    "1.12.2", "1.16.5", "1.17.1", "1.18.2", "1.19.4", "1.20.6",
    "1.21.1", "1.21.3", "1.21.4", "1.21.5", "1.21.6", "1.21.7",
    "1.21.8", "1.21.9", "1.21.10",
)
SPONGE_VERSION_PATTERN = re.compile(
    r"\b\d+\.\d+(?:\.\d+)?-\d+\.\d+\.\d+(?:-RC\d+)?\b"
)


def fetch_bytes(url: str) -> bytes:
    request = Request(
        url,
        headers={"User-Agent": USER_AGENT, "Accept": "application/json,text/html,*/*"},
    )
    with urlopen(request, timeout=TIMEOUT) as response:
        return response.read()


def fetch_json(url: str):
    try:
        return json.loads(fetch_bytes(url))
    except (HTTPError, URLError, TimeoutError, ValueError) as error:
        raise RuntimeError(f"Could not retrieve upstream version data from {url}: {error}") from error


def fetch_text(url: str) -> str:
    try:
        return fetch_bytes(url).decode("utf-8", errors="replace")
    except (HTTPError, URLError, TimeoutError) as error:
        raise RuntimeError(f"Could not retrieve upstream release page {url}: {error}") from error


def numeric_version(version: str) -> tuple[int, ...]:
    return tuple(int(part) for part in re.findall(r"\d+", version))


def bungee_versions() -> list[dict]:
    # SpigotMC publishes successful BungeeCord builds as GitHub releases with
    # the runnable JAR attached. Jenkins' legacy job API is no longer available.
    releases = fetch_json(
        "https://api.github.com/repos/SpigotMC/BungeeCord/releases?per_page=100"
    )
    if not isinstance(releases, list):
        raise RuntimeError("SpigotMC GitHub releases did not return a release list.")

    available = []
    for release in releases:
        if release.get("draft") or release.get("prerelease"):
            continue
        asset = next(
            (item for item in release.get("assets", [])
             if item.get("name") == "BungeeCord.jar"
             and str(item.get("browser_download_url", "")).startswith("https://github.com/")),
            None,
        )
        if asset is None:
            continue
        published = release.get("published_at") or release.get("created_at") or ""
        tag = str(release.get("tag_name", ""))
        build_match = re.search(r"(?:b|build/)(\d+)$", tag)
        build_id = build_match.group(1) if build_match else tag.rsplit("/", 1)[-1]
        available.append({
            "published": published,
            "tag": tag,
            "build_id": build_id,
            "server_url": asset["browser_download_url"],
        })

    if len(available) < 4:
        raise RuntimeError(
            f"SpigotMC GitHub exposes only {len(available)} BungeeCord JAR releases; need 3 plus latest."
        )
    available.sort(key=lambda item: item["published"])
    latest = available[-1]
    historical = [item for item in available if item["tag"] != latest["tag"]]
    chosen = random.SystemRandom().sample(historical, 3)

    def entry(item: dict, latest_label: bool = False) -> dict:
        label = "latest" if latest_label else item["build_id"]
        return {
            "server": f"bungeecord-{label}",
            "version": item["build_id"],
            "server_url": item["server_url"],
            "image": "itzg/mc-proxy:java25",
            "directory": "plugins",
            "type": "BUNGEECORD",
        }

    return [entry(item) for item in chosen] + [entry(latest, latest_label=True)]


def waterfall_release(version: str, latest_label: bool = False) -> dict:
    url = f"https://fill.papermc.io/v3/projects/waterfall/versions/{version}/builds/latest"
    build = fetch_json(url)
    if not isinstance(build, dict) or build.get("channel") != "STABLE":
        # Prefer the newest stable build if a project's latest build is not stable.
        stable = fetch_json(
            f"https://fill.papermc.io/v3/projects/waterfall/versions/{version}/builds?channel=STABLE"
        )
        if not isinstance(stable, list) or not stable:
            raise RuntimeError(f"Waterfall {version} has no stable archived build.")
        build = stable[0]

    build_id = str(build.get("id", "")).strip()
    server_url = (
        build.get("downloads", {})
        .get("server:default", {})
        .get("url", "")
    )
    if not build_id.isdigit() or not server_url.startswith("https://fill-data.papermc.io/"):
        raise RuntimeError(f"PaperMC did not return a valid Waterfall server JAR for {version}.")

    label = "latest" if latest_label else f"build-{build_id}"
    mc_version = numeric_version(version)
    if mc_version < (1, 17):
        image = "itzg/mc-proxy:java8"
    elif mc_version < (1, 19):
        image = "itzg/mc-proxy:java17"
    elif mc_version < (1, 21):
        image = "itzg/mc-proxy:java21"
    else:
        image = "itzg/mc-proxy:java25"
    return {
        "server": f"waterfall-{version.replace('.', '-')}-{label}",
        "version": version,
        "build_id": build_id,
        "server_url": server_url,
        "image": image,
        "directory": "plugins",
        "type": "WATERFALL",
    }


def download_url_is_available(url: str) -> bool:
    request = Request(
        url,
        headers={
            "User-Agent": USER_AGENT,
            "Accept": "*/*",
            "Range": "bytes=0-0",
        },
    )
    try:
        with urlopen(request, timeout=TIMEOUT) as response:
            return response.status in (200, 206) and bool(response.read(1))
    except (HTTPError, URLError, TimeoutError, OSError):
        return False


def waterfall_versions() -> list[dict]:
    # PaperMC retired API v2; the active release metadata is served by Fill API v3.
    data = fetch_json("https://fill.papermc.io/v3/projects/waterfall/versions")
    records = data.get("versions") if isinstance(data, dict) else None
    if not isinstance(records, list):
        raise RuntimeError("PaperMC Fill API did not return Waterfall version records.")

    available = sorted(
        {
            str(record.get("version", {}).get("id", ""))
            for record in records
            if isinstance(record, dict)
            and re.fullmatch(
                r"\d+(?:\.\d+){1,2}",
                str(record.get("version", {}).get("id", "")),
            )
        },
        key=numeric_version,
    )
    if len(available) < 4:
        raise RuntimeError(
            f"PaperMC Waterfall exposes {len(available)} version streams; need 3 random plus latest."
        )

    latest = available[-1]
    latest_release = waterfall_release(latest, latest_label=True)
    if not download_url_is_available(latest_release["server_url"]):
        raise RuntimeError(f"Waterfall latest artifact for {latest} is not currently downloadable.")

    candidates = [version for version in available if version != latest]
    random.SystemRandom().shuffle(candidates)
    historical = []
    failures = []
    for version in candidates:
        try:
            release = waterfall_release(version)
        except RuntimeError as error:
            failures.append(f"{version}: {error}")
            continue
        if not download_url_is_available(release["server_url"]):
            failures.append(f"{version}: server JAR URL is not downloadable")
            continue
        historical.append(release)
        if len(historical) == 3:
            break

    if len(historical) < 3:
        raise RuntimeError(
            "PaperMC Waterfall has fewer than three downloadable historical releases. "
            + "; ".join(failures[-5:])
        )
    return historical + [latest_release]


class SpongePageParser(HTMLParser):
    def __init__(self) -> None:
        super().__init__()
        self.text_parts: list[str] = []
        self.anchors: list[dict[str, str]] = []
        self.hrefs: list[str] = []
        self.current_anchor: dict[str, str] | None = None

    def handle_starttag(self, tag: str, attrs) -> None:
        if tag.lower() == "a":
            href = dict(attrs).get("href", "").strip()
            if href:
                self.hrefs.append(href)
            self.current_anchor = {"href": href, "text": ""}

    def handle_endtag(self, tag: str) -> None:
        if tag.lower() == "a" and self.current_anchor is not None:
            self.anchors.append(self.current_anchor)
            self.current_anchor = None

    def handle_data(self, data: str) -> None:
        cleaned = data.strip()
        if cleaned:
            self.text_parts.append(cleaned)
        if self.current_anchor is not None:
            self.current_anchor["text"] += cleaned + " "


def sponge_page(minecraft_version: str | None = None) -> tuple[str, SpongePageParser, str]:
    base_url = "https://dl.spongepowered.org/spongevanilla"
    url = base_url if minecraft_version is None else (
        base_url + "?" + urlencode({"minecraft": minecraft_version})
    )
    source = fetch_text(url)
    parser = SpongePageParser()
    parser.feed(source)
    return url, parser, " ".join(parser.text_parts)


def sponge_release(minecraft_version: str | None = None) -> dict:
    url, parser, text = sponge_page(minecraft_version)
    start = text.find("Latest Recommended Build")
    if start < 0:
        raise RuntimeError(f"No recommended SpongeVanilla build section on {url}")
    end = text.find("All builds", start)
    section = text[start:end if end >= 0 else None]
    match = SPONGE_VERSION_PATTERN.search(section)
    if match is None:
        raise RuntimeError(f"Could not parse the recommended SpongeVanilla release on {url}")

    full_version = match.group(0)
    # SpongeVanilla's artifact classifier differs by generation:
    # SpongeAPI 7 publishes an unclassified JAR, while newer releases publish
    # the universal classifier. Use the exact binary JAR linked by Sponge's
    # official download page instead of deriving its filename.
    download_url = ""
    artifact_prefix = f"spongevanilla-{full_version}"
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
        raise RuntimeError(
            f"SpongeVanilla did not publish a runnable JAR link for {full_version} on {url}"
        )

    minecraft, api_version = full_version.split("-", 1)
    if numeric_version(api_version) < SPONGE_MINIMUM_API:
        raise RuntimeError(
            f"SpongeVanilla {minecraft} uses SpongeAPI {api_version}, below the supported 7.4.0 minimum."
        )

    mc_parts = numeric_version(minecraft)
    if mc_parts < (1, 17):
        image = "itzg/minecraft-server:java8"
    elif mc_parts < (1, 20, 5):
        image = "itzg/minecraft-server:java17"
    elif mc_parts < (26, 1):
        image = "itzg/minecraft-server:java21"
    else:
        image = "itzg/minecraft-server:java25"

    return {
        "name": f"sponge-{minecraft.replace('.', '-')}-api-{api_version.lower().replace('.', '-')}",
        "version": minecraft,
        "api_version": api_version,
        "server_url": download_url,
        "directory": "mods",
        "image": image,
    }


def sponge_minecraft_versions() -> list[str]:
    _, parser, _ = sponge_page()
    versions = set(SPONGE_MINECRAFT_FALLBACK)
    for href in parser.hrefs:
        parsed = urlparse(urljoin("https://dl.spongepowered.org/spongevanilla", href))
        candidate = parse_qs(parsed.query).get("minecraft", [""])[0]
        if re.fullmatch(r"\d+(?:\.\d+){1,2}", candidate):
            if numeric_version(candidate) >= SPONGE_MINIMUM_MINECRAFT:
                versions.add(candidate)
    return sorted(versions, key=numeric_version)


def sponge_versions() -> list[dict]:
    latest = sponge_release()
    minecraft_versions = [
        version for version in sponge_minecraft_versions()
        if version != latest["version"]
    ]
    releases: dict[str, dict] = {}
    failures: list[str] = []
    with ThreadPoolExecutor(max_workers=8) as pool:
        futures = {
            pool.submit(sponge_release, minecraft): minecraft
            for minecraft in minecraft_versions
        }
        for future in as_completed(futures):
            minecraft = futures[future]
            try:
                release = future.result()
            except RuntimeError as error:
                failures.append(f"{minecraft}: {error}")
                continue
            if release["version"] != latest["version"]:
                releases[release["name"]] = release

    candidates = list(releases.values())
    if len(candidates) < 3:
        raise RuntimeError(
            f"SpongeVanilla returned only {len(candidates)} supported recommended releases; need 3 plus latest. "
            + "; ".join(failures[-3:])
        )

    chosen = random.SystemRandom().sample(candidates, 3)
    return chosen + [dict(latest, name=latest["name"] + "-latest")]


def minecraft_matrix() -> list[dict]:
    # Keep all platform integration cases in one GitHub Actions matrix.
    rows = [
        {"server":"spigot-1.8.8","type":"SPIGOT","version":"1.8.8","image":"itzg/minecraft-server:java8","directory":"plugins"},
        {"server":"fabric-1.14.4","type":"FABRIC","version":"1.14.4","image":"itzg/minecraft-server:java8","directory":"mods"},
        {"server":"quilt-1.14.4","type":"QUILT","version":"1.14.4","image":"itzg/minecraft-server:java17","directory":"mods"},
        {"server":"neoforge-1.20.2","type":"NEOFORGE","version":"1.20.2","image":"itzg/minecraft-server:java17","directory":"mods"},
        {"server":"paper-1.12.2","type":"PAPER","version":"1.12.2","image":"itzg/minecraft-server:java8","directory":"plugins"},
        {"server":"paper-26.4.1","type":"PAPER","version":"26.4.1","image":"itzg/minecraft-server:java25","directory":"plugins"},
        {"server":"fabric-1.21","type":"FABRIC","version":"1.21","image":"itzg/minecraft-server:java21","directory":"mods"},
        {"server":"fabric-26.4.1","type":"FABRIC","version":"26.4.1","image":"itzg/minecraft-server:java25","directory":"mods"},
        {"server":"quilt-1.21","type":"QUILT","version":"1.21","image":"itzg/minecraft-server:java21","directory":"mods"},
        {"server":"quilt-26.3","type":"QUILT","version":"26.3","image":"itzg/minecraft-server:java25","directory":"mods"},
        {"server":"forge-1.7.10","type":"FORGE","version":"1.7.10","image":"itzg/minecraft-server:java8","directory":"mods"},
        {"server":"forge-1.13.2","type":"FORGE","version":"1.13.2","image":"itzg/minecraft-server:java8","directory":"mods"},
        {"server":"forge-1.21","type":"FORGE","version":"1.21","image":"itzg/minecraft-server:java21","directory":"mods"},
        {"server":"forge-26.4.1","type":"FORGE","version":"26.4.1","image":"itzg/minecraft-server:java25","directory":"mods"},
        {"server":"neoforge-1.21","type":"NEOFORGE","version":"1.21","image":"itzg/minecraft-server:java21","directory":"mods"},
        {"server":"neoforge-26.4.1","type":"NEOFORGE","version":"26.4.1","image":"itzg/minecraft-server:java25","directory":"mods"},
        {"server":"folia-1.19.4","type":"FOLIA","version":"1.19.4","image":"itzg/minecraft-server:java17","directory":"plugins"},
        {"server":"folia-26.3","type":"FOLIA","version":"26.3","image":"itzg/minecraft-server:java25","directory":"plugins"},
        {"server":"velocity-3.4.0","type":"VELOCITY","version":"3.4.0","image":"itzg/mc-proxy:java21","directory":"plugins"},
        {"server":"velocity-4.4.1","type":"VELOCITY","version":"4.4.1","image":"itzg/mc-proxy:java25","directory":"plugins"},
    ]
    return rows


def main() -> int:
    try:
        selected = {
            "bungee": bungee_versions(),
            "waterfall": waterfall_versions(),
            "sponge": sponge_versions(),
        }
        matrix = minecraft_matrix()
        matrix.extend(selected["bungee"])
        matrix.extend(selected["waterfall"])
        for release in selected["sponge"]:
            matrix.append({
                "server": release["name"],
                "type": "SPONGECUSTOM",
                "version": release["version"],
                "image": release["image"],
                "directory": release["directory"],
                "server_url": release["server_url"],
                "sponge_api": release["api_version"],
            })
        expected = 18 + 2 + 4 + 4 + 4
        if len(matrix) != expected:
            raise RuntimeError(f"Combined integration matrix has {len(matrix)} entries; expected {expected}.")
        print(f"matrix={json.dumps(matrix, separators=(',', ':'))}")
        for platform, versions in selected.items():
            if len(versions) != 4:
                raise RuntimeError(f"{platform} selected {len(versions)} entries instead of 4.")
    except RuntimeError as error:
        print(f"::error::{error}", file=sys.stderr)
        return 1
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
