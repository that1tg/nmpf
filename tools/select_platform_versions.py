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

USER_AGENT = "NMPF-CI-Version-Selector/1.0 (+https://github.com/that1tg/nmpf)"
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
    # The public job lives in Jenkins' All view; /jenkins/job/BungeeCord is a 404.
    base = "https://hub.spigotmc.org/jenkins/view/All/job/BungeeCord"
    latest_info = fetch_json(
        base + "/lastStableBuild/api/json?" + urlencode({"tree": "number"})
    )
    latest_build = str(latest_info.get("number", "")).strip()
    if not latest_build.isdigit():
        raise RuntimeError("BungeeCord Jenkins did not return a numeric lastStableBuild.")

    history = fetch_json(
        base + "/api/json?" + urlencode({"tree": "builds[number,result]{0,250}"})
    )
    successful = sorted(
        {
            str(build["number"])
            for build in history.get("builds", [])
            if build.get("number") is not None and build.get("result") == "SUCCESS"
        },
        key=int,
    )
    candidates = [number for number in successful if number != latest_build]
    if len(candidates) < 3:
        raise RuntimeError(
            f"BungeeCord Jenkins returned only {len(candidates)} historical successful builds; need 3."
        )

    def entry(build_id: str, label: str) -> dict:
        return {
            "name": f"bungeecord-{label}-{build_id}",
            "job_id": build_id,
            "server_url": f"{base}/{build_id}/artifact/bootstrap/target/BungeeCord.jar",
        }

    chosen = random.SystemRandom().sample(candidates, 3)
    result = [entry(build, build) for build in chosen]
    result.append(entry("lastStableBuild", f"latest-{latest_build}"))
    return result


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
    return {
        "name": f"waterfall-{version.replace('.', '-')}-{label}",
        "version": version,
        "build_id": build_id,
        "server_url": server_url,
    }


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
    chosen = random.SystemRandom().sample([v for v in available if v != latest], 3)
    with ThreadPoolExecutor(max_workers=4) as pool:
        futures = [pool.submit(waterfall_release, version) for version in chosen]
        historical = [future.result() for future in futures]
    historical.append(waterfall_release(latest, latest_label=True))
    return historical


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
    download_name = f"spongevanilla-{full_version}-universal.jar"
    download_url = ""
    for href in parser.hrefs:
        if download_name in href:
            download_url = urljoin(url, href)
            break
    if not download_url:
        # Sponge publishes this artifact at its standard Maven repository path.
        download_url = (
            "https://repo.spongepowered.org/repository/maven-releases/org/spongepowered/"
            f"spongevanilla/{full_version}/{download_name}"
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


def main() -> int:
    try:
        selected = {
            "bungee": bungee_versions(),
            "waterfall": waterfall_versions(),
            "sponge": sponge_versions(),
        }
        for platform, versions in selected.items():
            if len(versions) != 4:
                raise RuntimeError(f"{platform} selected {len(versions)} entries instead of 4.")
        for platform, versions in selected.items():
            print(f"{platform}={json.dumps(versions, separators=(',', ':'))}")
    except RuntimeError as error:
        print(f"::error::{error}", file=sys.stderr)
        return 1
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
