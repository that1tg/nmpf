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
from urllib.parse import urlencode, urljoin
from urllib.request import Request, urlopen

USER_AGENT = "NMPF-CI-Version-Selector/1.0 (+https://github.com/that1tg/nmpf)"
TIMEOUT = 30
SPONGE_MINECRAFT_VERSIONS = (
    "1.12.2", "1.12.1", "1.12", "1.16.5", "1.17.1", "1.18.2",
    "1.19.4", "1.20.6", "1.21.1", "1.21.3", "1.21.4",
    "1.21.5", "1.21.6", "1.21.7", "1.21.8", "1.21.9", "1.21.10",
)
SPONGE_VERSION_PATTERN = re.compile(
    r"\b\d+\.\d+(?:\.\d+)?-\d+\.\d+\.\d+(?:-RC\d+)?\b"
)


def fetch_bytes(url: str) -> bytes:
    request = Request(url, headers={"User-Agent": USER_AGENT, "Accept": "*/*"})
    with urlopen(request, timeout=TIMEOUT) as response:
        return response.read()


def fetch_json(url: str) -> dict:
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
    base = "https://hub.spigotmc.org/jenkins/job/BungeeCord"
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

    chosen = random.SystemRandom().sample(candidates, 3)
    result = [{"name": f"bungeecord-{build}", "job_id": build} for build in chosen]
    result.append({"name": f"bungeecord-latest-{latest_build}", "job_id": "lastStableBuild"})
    return result


def waterfall_versions() -> list[dict]:
    data = fetch_json("https://api.papermc.io/v2/projects/waterfall/versions")
    versions = data.get("versions")
    if not isinstance(versions, list):
        raise RuntimeError("PaperMC Waterfall API did not return a versions array.")

    available = sorted(
        {
            str(version)
            for version in versions
            if re.fullmatch(r"\d+(?:\.\d+){1,2}", str(version))
        },
        key=numeric_version,
    )
    if len(available) < 4:
        raise RuntimeError(
            f"PaperMC Waterfall exposes {len(available)} version streams; need 3 random plus latest."
        )

    latest = available[-1]
    chosen = random.SystemRandom().sample([v for v in available if v != latest], 3)
    result = [
        {
            "name": f"waterfall-{version.replace('.', '-')}",
            "version": version,
            "build_id": "latest",
        }
        for version in chosen
    ]
    result.append(
        {
            "name": f"waterfall-latest-{latest.replace('.', '-')}",
            "version": "latest",
            "build_id": "latest",
        }
    )
    return result


class SpongePageParser(HTMLParser):
    def __init__(self) -> None:
        super().__init__()
        self.text_parts: list[str] = []
        self.anchors: list[dict[str, str]] = []
        self.current_anchor: dict[str, str] | None = None

    def handle_starttag(self, tag: str, attrs) -> None:
        if tag.lower() == "a":
            self.current_anchor = {"href": dict(attrs).get("href", ""), "text": ""}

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


def sponge_release(minecraft_version: str | None = None) -> dict:
    base_url = "https://dl.spongepowered.org/spongevanilla"
    url = base_url if minecraft_version is None else (
        base_url + "?" + urlencode({"minecraft": minecraft_version})
    )
    parser = SpongePageParser()
    parser.feed(fetch_text(url))
    text = " ".join(parser.text_parts)

    start = text.find("Latest Recommended Build")
    if start < 0:
        raise RuntimeError(f"No recommended SpongeVanilla build section on {url}")
    end = text.find("All builds", start)
    section = text[start:end if end >= 0 else None]
    match = SPONGE_VERSION_PATTERN.search(section)
    if match is None:
        raise RuntimeError(f"Could not parse the recommended SpongeVanilla release on {url}")

    download_url = ""
    for anchor in parser.anchors:
        href = anchor.get("href", "").strip()
        label = anchor.get("text", "").strip().casefold()
        if label != "download" or not href:
            continue
        candidate = urljoin(url, href)
        if candidate.startswith("https://") and candidate.lower().endswith(".jar"):
            download_url = candidate
            break
    if not download_url:
        raise RuntimeError(f"Could not identify the SpongeVanilla JAR download link on {url}")

    full_version = match.group(0)
    minecraft, api_version = full_version.split("-", 1)
    if not re.match(r"\d+\.", api_version):
        raise RuntimeError(f"Could not parse SpongeAPI version from {full_version}")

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


def sponge_versions() -> list[dict]:
    latest = sponge_release()
    releases: dict[str, dict] = {}
    failures: list[str] = []
    with ThreadPoolExecutor(max_workers=8) as pool:
        futures = {
            pool.submit(sponge_release, minecraft): minecraft
            for minecraft in SPONGE_MINECRAFT_VERSIONS
        }
        for future in as_completed(futures):
            minecraft = futures[future]
            try:
                release = future.result()
            except RuntimeError as error:
                failures.append(f"{minecraft}: {error}")
                continue
            if release["api_version"] != latest["api_version"]:
                releases[release["name"]] = release

    candidates = list(releases.values())
    if len(candidates) < 3:
        raise RuntimeError(
            f"SpongeVanilla returned only {len(candidates)} historical recommended releases; need 3 plus latest. "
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
            print(f"{platform}={json.dumps(versions, separators=(',', ':'))}")
    except RuntimeError as error:
        print(f"::error::{error}", file=sys.stderr)
        return 1
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
