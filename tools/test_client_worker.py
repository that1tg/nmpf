#!/usr/bin/env python3
"""Install Minecraft client loader profiles and validate NMPF packaging.

This job deliberately does not launch Minecraft or create an offline session.
Actual gameplay/world-entry testing must use an authenticated official launcher.
"""
from __future__ import annotations

import json
import os
import shutil
import subprocess
import urllib.request
import zipfile
from pathlib import Path

import minecraft_launcher_lib

ROOT = Path.cwd()
RUNNER_TEMP = Path(os.environ.get("RUNNER_TEMP", "/tmp"))
ARTIFACTS = RUNNER_TEMP / "nmpf-client-test"
GAME = RUNNER_TEMP / "nmpf-client-install"
ARTIFACTS.mkdir(parents=True, exist_ok=True)
GAME.mkdir(parents=True, exist_ok=True)
CLIENT_TYPE = os.environ["CLIENT_TYPE"].upper()
GAME_VERSION = os.environ["CLIENT_VERSION"]


def run(command: list[str], *, timeout: int = 600) -> None:
    print("+", " ".join(command), flush=True)
    subprocess.run(command, check=True, timeout=timeout)


def download(url: str, target: Path) -> None:
    request = urllib.request.Request(url, headers={"User-Agent": "NMPF-client-ci/1.0"})
    with urllib.request.urlopen(request, timeout=60) as response, target.open("wb") as output:
        shutil.copyfileobj(response, output)


def ensure_launcher_profiles() -> None:
    """Provide the non-authenticated launcher metadata required by installers."""
    profiles = GAME / "launcher_profiles.json"
    if profiles.is_file():
        return
    profiles.write_text(json.dumps({
        "profiles": {
            "NMPF-CI": {
                "name": "NMPF CI",
                "type": "custom",
                "created": "2020-01-01T00:00:00.000Z",
                "lastUsed": "2020-01-01T00:00:00.000Z",
                "lastVersionId": GAME_VERSION,
            }
        },
        "settings": {},
        "version": 3,
    }, indent=2) + "\n", encoding="utf-8")


def install_loader() -> str:
    if CLIENT_TYPE == "FABRIC":
        loader = os.environ["FABRIC_LOADER_VERSION"]
        metadata = json.load(urllib.request.urlopen(
            "https://meta.fabricmc.net/v2/versions/installer", timeout=30
        ))
        installer_version = next(str(item["version"]) for item in metadata if item.get("stable") is True)
        installer = ARTIFACTS / "fabric-installer.jar"
        download(
            f"https://maven.fabricmc.net/net/fabricmc/fabric-installer/{installer_version}/fabric-installer-{installer_version}.jar",
            installer,
        )
        run(["java", "-jar", str(installer), "client", "-dir", str(GAME),
             "-mcversion", GAME_VERSION, "-loader", loader, "-noprofile"])
        return f"fabric-loader-{loader}-{GAME_VERSION}"

    if CLIENT_TYPE == "QUILT":
        requested_loader = os.environ["QUILT_LOADER_VERSION"]
        installer = ARTIFACTS / "quilt-installer.jar"
        download("https://quiltmc.org/api/v1/download-latest-installer/java-universal", installer)

        # The Quilt loader list can advertise a game/loader pair before its
        # client launcher profile is published. Probe the actual client profile
        # endpoint and fall back to the newest loader that has one.
        metadata_url = f"https://meta.quiltmc.org/v3/versions/loader/{GAME_VERSION}"
        loaders = json.load(urllib.request.urlopen(metadata_url, timeout=30))
        candidates = [requested_loader]
        candidates.extend(
            str(item.get("loader", {}).get("version", ""))
            for item in loaders if isinstance(item, dict)
        )
        tried = set()
        for loader in candidates:
            if not loader or loader in tried:
                continue
            tried.add(loader)
            profile_url = (
                f"https://meta.quiltmc.org/v3/versions/loader/"
                f"{GAME_VERSION}/{loader}/profile/json"
            )
            try:
                with urllib.request.urlopen(profile_url, timeout=30) as response:
                    profile = json.load(response)
            except Exception as error:
                print(f"Quilt client profile unavailable for loader {loader}: {error}", flush=True)
                continue
            if not isinstance(profile, dict) or not profile.get("mainClass"):
                continue
            run(["java", "-jar", str(installer), "install", "client", GAME_VERSION, loader,
                 f"--install-dir={GAME}", "--no-profile"])
            return f"quilt-loader-{loader}-{GAME_VERSION}"

        raise RuntimeError(
            f"Quilt has no published client profile for Minecraft {GAME_VERSION}; "
            f"requested loader was {requested_loader}."
        )

    if CLIENT_TYPE == "FORGE":
        loader = os.environ["FORGE_VERSION"]
        maven_version = os.environ.get("FORGE_MAVEN_VERSION", "")
        if not maven_version:
            raise RuntimeError(
                f"No exact Forge Maven coordinate was selected for Minecraft {GAME_VERSION}."
            )
        installer = ARTIFACTS / "forge-installer.jar"
        download(
            f"https://maven.minecraftforge.net/net/minecraftforge/forge/{maven_version}/forge-{maven_version}-installer.jar",
            installer,
        )
        # Forge's installer has no supported headless client-install command.
        # Validate its published install metadata instead of invoking an
        # unsupported --installClient option or pretending a game was launched.
        with zipfile.ZipFile(installer) as archive:
            bad_member = archive.testzip()
            if bad_member:
                raise RuntimeError(f"Forge installer archive is corrupt at {bad_member}")
            if "install_profile.json" not in archive.namelist():
                raise RuntimeError("Forge installer is missing install_profile.json.")
            install_profile = json.loads(
                archive.read("install_profile.json").decode("utf-8")
            )
        version_info = install_profile.get("versionInfo")
        if not isinstance(version_info, dict):
            raise RuntimeError("Forge installer has no versionInfo client profile metadata.")
        profile_id = str(version_info.get("id", ""))
        inherited = str(version_info.get("inheritsFrom", ""))
        if not profile_id or GAME_VERSION not in profile_id:
            raise RuntimeError(
                f"Forge installer profile {profile_id!r} does not identify Minecraft {GAME_VERSION}."
            )
        if inherited and inherited != GAME_VERSION:
            raise RuntimeError(
                f"Forge installer inherits Minecraft {inherited}, expected {GAME_VERSION}."
            )
        if loader not in profile_id:
            raise RuntimeError(
                f"Forge installer profile {profile_id!r} does not identify loader {loader}."
            )
        profile_file = GAME / "nmpf-ci" / "forge-installer-profile.json"
        profile_file.parent.mkdir(parents=True, exist_ok=True)
        profile_file.write_text(json.dumps(version_info, indent=2) + "\n", encoding="utf-8")
        return profile_id, profile_file, version_info

    if CLIENT_TYPE == "NEOFORGE":
        loader = os.environ["NEOFORGE_VERSION"]
        installer = ARTIFACTS / "neoforge-installer.jar"
        download(
            f"https://maven.neoforged.net/releases/net/neoforged/neoforge/{loader}/neoforge-{loader}-installer.jar",
            installer,
        )
        ensure_launcher_profiles()
        run(["java", "-jar", str(installer), "--installClient", str(GAME)])
        return f"neoforge-{loader}"

    raise RuntimeError(f"Unsupported client loader: {CLIENT_TYPE}")


def resolve_profile(expected: str) -> tuple[str, Path, dict]:
    candidate = GAME / "versions" / expected / f"{expected}.json"
    if candidate.is_file():
        metadata = json.loads(candidate.read_text(encoding="utf-8"))
        return str(metadata.get("id", expected)), candidate, metadata

    loader_version = {
        "FORGE": os.environ.get("FORGE_VERSION"),
        "NEOFORGE": os.environ.get("NEOFORGE_VERSION"),
    }.get(CLIENT_TYPE)
    matches = []
    for path in (GAME / "versions").glob("*/*.json"):
        try:
            metadata = json.loads(path.read_text(encoding="utf-8"))
        except (OSError, ValueError):
            continue
        identifier = str(metadata.get("id", path.parent.name))
        inherited_game = str(metadata.get("inheritsFrom", ""))
        if (
            (GAME_VERSION in identifier or inherited_game == GAME_VERSION)
            and CLIENT_TYPE.lower() in identifier.lower()
            and loader_version
            and loader_version in identifier
        ):
            matches.append((path.stat().st_mtime, identifier, path, metadata))
    if not matches:
        raise RuntimeError(f"No installed {CLIENT_TYPE} client profile found for {GAME_VERSION} ({expected}).")
    _, identifier, path, metadata = max(matches)
    return identifier, path, metadata


def main() -> int:
    print(
        f"Installing {CLIENT_TYPE} client profile for Minecraft {GAME_VERSION} "
        f"with Java {os.environ.get('CLIENT_JAVA')}. No game session will be started.",
        flush=True,
    )
    minecraft_launcher_lib.install.install_minecraft_version(GAME_VERSION, str(GAME))
    installed = install_loader()
    if CLIENT_TYPE == "FORGE":
        profile, profile_file, metadata = installed
    else:
        profile, profile_file, metadata = resolve_profile(installed)

    jars = list((ROOT / os.environ.get("UNIVERSAL_DIR", "universal")).glob("NMPF-*.jar"))
    if len(jars) != 1:
        raise RuntimeError(f"Expected exactly one universal NMPF JAR, found {len(jars)}")
    with zipfile.ZipFile(jars[0]) as archive:
        bad_member = archive.testzip()
        if bad_member:
            raise RuntimeError(f"Universal JAR failed ZIP integrity at {bad_member}")
        entries = set(archive.namelist())
    if not entries:
        raise RuntimeError("Universal NMPF JAR is empty.")

    mods = GAME / "mods"
    mods.mkdir(parents=True, exist_ok=True)
    destination = mods / "NMPF.jar"
    shutil.copy2(jars[0], destination)
    if not destination.is_file() or destination.stat().st_size != jars[0].stat().st_size:
        raise RuntimeError("NMPF client mod JAR was not copied intact.")

    java = subprocess.run(["java", "-version"], capture_output=True, text=True, check=True)
    descriptors = sorted(
        entry for entry in entries
        if entry in {"fabric.mod.json", "mcmod.info", "META-INF/mods.toml",
                     "META-INF/neoforge.mods.toml", "quilt.mod.json"}
    )
    report = {
        "platform": CLIENT_TYPE,
        "minecraft_version": GAME_VERSION,
        "loader_profile": profile,
        "loader_profile_file": str(profile_file.relative_to(GAME)),
        "loader_installation": (
            "installer metadata validated; no client install or game launch performed"
            if CLIENT_TYPE == "FORGE" else "client profile installed"
        ),
        "main_class": metadata.get("mainClass"),
        "inherits_from": metadata.get("inheritsFrom"),
        "java": os.environ.get("CLIENT_JAVA"),
        "java_version_output": (java.stderr or java.stdout).splitlines()[0],
        "nmpf_jar": jars[0].name,
        "nmpf_jar_bytes": jars[0].stat().st_size,
        "mod_directory_copy": str(destination.relative_to(GAME)),
        "mod_descriptors": descriptors,
        "game_launched": False,
        "world_join_test": "not-run: requires an authenticated official game session",
    }
    report_path = ARTIFACTS / "client-validation.json"
    report_path.write_text(json.dumps(report, indent=2) + "\n", encoding="utf-8")
    print(json.dumps(report, indent=2), flush=True)
    print(
        "PASS: client files, loader metadata/profile, and NMPF mod packaging validated. "
        "Runtime launch and world entry were not attempted.",
        flush=True,
    )
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
