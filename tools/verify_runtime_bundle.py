#!/usr/bin/env python3
"""Validate and extract the embedded shared-runtime nested JAR."""
from __future__ import annotations

import io
import pathlib
import sys
import zipfile
import zlib

RESOURCE = "META-INF/nmpf-runtime.jar.z"
BOOTSTRAP_ORIGINAL = "io.github.that1tg.nmpf.bootstrap.NmpfBootstrap"
MANIFEST_ORIGINALS = (
    "io.github.that1tg.nmpf.core.NmpfRuntime",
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
    mapped_names = {}
    required = set()
    for original in MANIFEST_ORIGINALS:
        mapped = mapping.get(original)
        if mapped is None:
            raise ValueError("Missing ProGuard mapping for " + original)
        mapped_names[original] = mapped
        required.add(mapped.replace(".", "/") + ".class")

    bootstrap_name = mapping.get(BOOTSTRAP_ORIGINAL)
    if bootstrap_name is None:
        raise ValueError("Missing ProGuard mapping for " + BOOTSTRAP_ORIGINAL)
    bootstrap_path = bootstrap_name.replace(".", "/") + ".class"

    with zipfile.ZipFile(jar_path) as outer:
        try:
            compressed = outer.read(RESOURCE)
            bootstrap_class = outer.read(bootstrap_path)
            outer_class_data = b"".join(
                outer.read(name) for name in outer.namelist() if name.endswith(".class")
            )
        except KeyError as error:
            raise ValueError("Missing outer JAR entry: " + str(error)) from error

    runtime_name = mapped_names[MANIFEST_ORIGINALS[0]]
    if runtime_name.encode("utf-8") not in bootstrap_class:
        raise ValueError(
            "Bootstrap does not reference the mapped runtime class name: " + runtime_name
        )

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

        class_data = {}
        for name in names:
            class_bytes = nested.read(name)
            if len(class_bytes) < 10 or class_bytes[:4] != b"\xca\xfe\xba\xbe":
                raise ValueError("Invalid class header: " + name)
            major = int.from_bytes(class_bytes[6:8], "big")
            if major != 51:
                raise ValueError("{} has class-file major {}; expected 51".format(name, major))
            class_data[name] = class_bytes
            destination = output / name
            destination.parent.mkdir(parents=True, exist_ok=True)
            destination.write_bytes(class_bytes)

    references = outer_class_data + b"".join(class_data.values())
    for original, mapped in mapped_names.items():
        if mapped.encode("utf-8") not in references:
            raise ValueError(
                "Adapted reflective class-name reference is missing: {} -> {}".format(
                    original, mapped
                )
            )

    print("Verified {} packed runtime classes (all Java 7 class-file headers).".format(len(names)))
    return len(names)


if __name__ == "__main__":
    if len(sys.argv) != 4:
        raise SystemExit("Usage: verify_runtime_bundle.py <jar> <proguard.map> <output-dir>")
    count = verify(pathlib.Path(sys.argv[1]), pathlib.Path(sys.argv[2]), pathlib.Path(sys.argv[3]))
    print("Extracted {} runtime classes to {}".format(count, sys.argv[3]))
