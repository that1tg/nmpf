#!/usr/bin/env python3
"""Validate and extract the embedded shared-runtime nested JAR."""
from __future__ import annotations

import io
import pathlib
import sys
import zipfile
import zlib

RESOURCE = "META-INF/nmpf-runtime.jar.z"
MANIFEST_ORIGINALS = (
    "io.github.that1tg.nmpf.core.NmpfRuntime",
    "io.github.that1tg.nmpf.core.NmpfRuntime$Log",
    "io.github.that1tg.nmpf.core.NmpfClientOptions",
    "io.github.that1tg.nmpf.core.NmpfConfigScreen",
    "io.github.that1tg.nmpf.platform.forge.ForgeLegacyClientConfig",
    "io.github.that1tg.nmpf.platform.forge.ForgeGuiFactory$ForgeConfigScreen",
)


def read_mapping(path: pathlib.Path) -> dict[str, str]:
    result = {}
    for line in path.read_text(encoding="utf-8").splitlines():
        if line and not line[0].isspace() and " -> " in line and line.endswith(":"):
            original, mapped = line[:-1].split(" -> ", 1)
            result[original] = mapped
    return result


def verify(jar_path: pathlib.Path, mapping_path: pathlib.Path, output: pathlib.Path) -> int:
    mapping = read_mapping(mapping_path)
    required = set()
    for original in MANIFEST_ORIGINALS:
        mapped = mapping.get(original)
        if mapped is None:
            raise ValueError("Missing ProGuard mapping for " + original)
        if mapped != original:
            raise ValueError(
                "Reflectively loaded class was renamed by ProGuard: {} -> {}".format(original, mapped)
            )
        required.add(mapped.replace(".", "/") + ".class")

    with zipfile.ZipFile(jar_path) as outer:
        try:
            compressed = outer.read(RESOURCE)
        except KeyError as error:
            raise ValueError("Missing " + RESOURCE) from error

    nested_bytes = zlib.decompress(compressed)
    output.mkdir(parents=True, exist_ok=True)
    with zipfile.ZipFile(io.BytesIO(nested_bytes), "r") as nested:
        names = nested.namelist()
        if len(names) != len(set(names)):
            raise ValueError("Duplicate class entries in nested runtime JAR")
        if set(names) != {name for name in names if name.endswith(".class")}:
            raise ValueError("Nested runtime JAR contains unexpected non-class entries")
        missing = required - set(names)
        if missing:
            raise ValueError("Nested runtime JAR is missing required classes: " + ", ".join(sorted(missing)))
        if len(names) < 10:
            raise ValueError("Nested runtime JAR contains too few classes")

        for name in names:
            class_bytes = nested.read(name)
            if len(class_bytes) < 10 or class_bytes[:4] != b"\xca\xfe\xba\xbe":
                raise ValueError("Invalid class header: " + name)
            major = int.from_bytes(class_bytes[6:8], "big")
            if major != 51:
                raise ValueError("{} has class-file major {}; expected 51".format(name, major))
            destination = output / name
            destination.parent.mkdir(parents=True, exist_ok=True)
            destination.write_bytes(class_bytes)

    print("Verified {} packed runtime classes (all Java 7 class-file headers).".format(len(names)))
    return len(names)


if __name__ == "__main__":
    if len(sys.argv) != 4:
        raise SystemExit("Usage: verify_runtime_bundle.py <jar> <proguard.map> <output-dir>")
    count = verify(pathlib.Path(sys.argv[1]), pathlib.Path(sys.argv[2]), pathlib.Path(sys.argv[3]))
    print("Extracted {} runtime classes to {}".format(count, sys.argv[3]))
