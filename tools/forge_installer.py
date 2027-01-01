#!/usr/bin/env python3
"""Read and validate the client launch metadata in Forge installer archives.

Forge 1.12.2 build 14.23.5.2847 and earlier use the legacy embedded
versionInfo object. Newer installers store install instructions in
install_profile.json and the launch profile in the separate version.json
(or path referenced by install_profile.json's json field).
"""
from __future__ import annotations

import json
from pathlib import Path, PurePosixPath
import zipfile


def _read_json(archive: zipfile.ZipFile, entry: str) -> dict:
    try:
        value = json.loads(archive.read(entry).decode("utf-8"))
    except KeyError as error:
        raise RuntimeError(f"Forge installer is missing {entry}.") from error
    except (UnicodeDecodeError, json.JSONDecodeError) as error:
        raise RuntimeError(f"Forge installer contains invalid JSON in {entry}.") from error
    if not isinstance(value, dict):
        raise RuntimeError(f"Forge installer JSON entry {entry} is not an object.")
    return value


def read_forge_client_profile(
    installer_path: str | Path,
    game_version: str,
    forge_version: str,
) -> tuple[str, dict, str]:
    """Return (profile id, launch metadata, schema) for either Forge installer format."""
    try:
        with zipfile.ZipFile(installer_path) as archive:
            bad_member = archive.testzip()
            if bad_member:
                raise RuntimeError(f"Forge installer archive is corrupt at {bad_member}.")
            if "install_profile.json" not in archive.namelist():
                raise RuntimeError("Forge installer is missing install_profile.json.")
            install_profile = _read_json(archive, "install_profile.json")

            legacy_info = install_profile.get("versionInfo")
            if isinstance(legacy_info, dict):
                version_info = legacy_info
                profile_format = "legacy-versionInfo"
                declared_game = str(
                    version_info.get("inheritsFrom")
                    or install_profile.get("minecraft")
                    or ""
                )
            else:
                declared_game = str(install_profile.get("minecraft") or "")
                if declared_game != game_version:
                    raise RuntimeError(
                        f"Forge installer targets Minecraft {declared_game!r}, "
                        f"expected {game_version}."
                    )
                json_entry = str(install_profile.get("json") or "/version.json")
                safe_entry = PurePosixPath(json_entry.lstrip("/"))
                if (
                    not safe_entry.parts
                    or safe_entry.is_absolute()
                    or any(part in ("", ".", "..") for part in safe_entry.parts)
                ):
                    raise RuntimeError(
                        f"Forge installer declares an unsafe client metadata path: {json_entry!r}."
                    )
                version_info = _read_json(archive, safe_entry.as_posix())
                profile_format = f"split-{safe_entry.as_posix()}"

    except zipfile.BadZipFile as error:
        raise RuntimeError("Forge installer is not a valid ZIP/JAR archive.") from error

    profile_id = str(version_info.get("id") or install_profile.get("version") or "")
    inherited = str(version_info.get("inheritsFrom") or declared_game or "")
    if not profile_id or game_version not in profile_id:
        raise RuntimeError(
            f"Forge installer profile {profile_id!r} does not identify Minecraft {game_version}."
        )
    if inherited and inherited != game_version:
        raise RuntimeError(
            f"Forge installer inherits Minecraft {inherited}, expected {game_version}."
        )
    if forge_version.lower() not in profile_id.lower():
        raise RuntimeError(
            f"Forge installer profile {profile_id!r} does not identify loader {forge_version}."
        )
    return profile_id, version_info, profile_format
