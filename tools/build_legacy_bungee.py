#!/usr/bin/env python3
"""Create the legacy BungeeCord plugin.yml variant from the universal JAR."""
from __future__ import annotations

import sys
import zipfile
from pathlib import Path


def build(source: Path, destination: Path) -> None:
    with zipfile.ZipFile(source, "r") as archive:
        names = archive.namelist()
        if "bungee.yml" not in names or "plugin.yml" not in names:
            raise SystemExit("Universal JAR must contain both bungee.yml and plugin.yml.")
        bungee_descriptor = archive.read("bungee.yml")
        if not bungee_descriptor.strip():
            raise SystemExit("bungee.yml is empty.")
        entries = [(item, archive.read(item.filename)) for item in archive.infolist() if not item.is_dir()]

    destination.parent.mkdir(parents=True, exist_ok=True)
    with zipfile.ZipFile(destination, "w", compression=zipfile.ZIP_DEFLATED, compresslevel=9) as output:
        for info, data in entries:
            if info.filename == "plugin.yml":
                data = bungee_descriptor
            normalized = zipfile.ZipInfo(info.filename, date_time=(1980, 1, 1, 0, 0, 0))
            normalized.compress_type = zipfile.ZIP_DEFLATED
            normalized.external_attr = info.external_attr
            normalized.create_system = 3
            output.writestr(normalized, data, compress_type=zipfile.ZIP_DEFLATED, compresslevel=9)

    with zipfile.ZipFile(destination, "r") as check:
        if check.testzip() is not None:
            raise SystemExit("Legacy Bungee JAR failed ZIP integrity verification.")
        if check.read("plugin.yml") != check.read("bungee.yml"):
            raise SystemExit("Legacy plugin.yml must exactly match bungee.yml.")
        text = check.read("plugin.yml").decode("utf-8")
        required = ("name:", "main:", "version:")
        if any(field not in text for field in required):
            raise SystemExit("Legacy Bungee descriptor is missing name, main, or version.")


if __name__ == "__main__":
    if len(sys.argv) != 3:
        raise SystemExit("Usage: build_legacy_bungee.py <universal.jar> <legacy-output.jar>")
    build(Path(sys.argv[1]), Path(sys.argv[2]))
    print(f"Built legacy BungeeCord JAR: {sys.argv[2]}")
