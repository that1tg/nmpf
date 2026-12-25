#!/usr/bin/env python3
"""Sync embedded NMPF Library sources without touching NMPF's own runtime."""
import os
import subprocess
import sys
from pathlib import Path

PACKAGE = "io.github.that1tg.nmpflib"


def is_library_source(path):
    try:
        for line in path.read_text(encoding="utf-8").splitlines():
            line = line.strip()
            if line.startswith("package "):
                name = line[8:].removesuffix(";").strip()
                return name == PACKAGE or name.startswith(PACKAGE + ".")
    except (OSError, UnicodeError):
        pass
    return False


def main():
    if len(sys.argv) != 2:
        raise SystemExit("Usage: sync_embedded_lib.py <nmpf-lib-checkout>")

    upstream = Path(sys.argv[1]).resolve()
    source = upstream / "src" / "main"
    target = Path("src/main/common")
    if not source.is_dir():
        raise SystemExit("Upstream src/main directory not found: " + str(source))

    incoming = {p.relative_to(source): p for p in source.rglob("*.java")}
    if not incoming:
        raise SystemExit("No Java source files found in upstream library")

    changed = False
    for current in target.rglob("*.java"):
        if is_library_source(current) and current.relative_to(target) not in incoming:
            current.unlink()
            changed = True

    for relative, origin in incoming.items():
        destination = target / relative
        destination.parent.mkdir(parents=True, exist_ok=True)
        data = origin.read_bytes()
        if not destination.exists() or destination.read_bytes() != data:
            destination.write_bytes(data)
            changed = True

    # Plugin-only overrides can omit unused embedded APIs while the standalone
    # NMPF Library repository retains its complete public Builder interfaces.
    overrides = Path("src/embedded-lib-overrides")
    if overrides.is_dir():
        for origin in overrides.rglob("*.java"):
            relative = origin.relative_to(overrides)
            destination = target / relative
            destination.parent.mkdir(parents=True, exist_ok=True)
            data = origin.read_bytes()
            if not destination.exists() or destination.read_bytes() != data:
                destination.write_bytes(data)
                changed = True

    for directory in sorted((p for p in target.rglob("*") if p.is_dir()),
                            key=lambda p: len(p.parts), reverse=True):
        if not any(directory.iterdir()):
            directory.rmdir()

    commit = subprocess.check_output(
        ["git", "-C", str(upstream), "rev-parse", "HEAD"], text=True
    ).strip()
    marker = Path("NMPF-LIB-COMMIT")
    if not marker.exists() or marker.read_text().strip() != commit:
        marker.write_text(commit + "\n")
        changed = True

    print("Upstream NMPF Library: " + commit)
    print("Embedded Java sources: " + str(len(incoming)))
    print("Changes detected: " + str(changed).lower())
    output = os.environ.get("GITHUB_OUTPUT")
    if output:
        with open(output, "a", encoding="utf-8") as stream:
            stream.write("changed=" + str(changed).lower() + "\n")


if __name__ == "__main__":
    main()
