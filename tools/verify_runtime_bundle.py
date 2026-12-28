#!/usr/bin/env python3
"""Validate and extract the embedded shared-runtime class bundle."""
from __future__ import annotations

import pathlib
import struct
import sys
import zipfile
import zlib

MAGIC = b"NMPFRT02"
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


def read_string(data: memoryview, offset: int) -> tuple[str, int]:
    if offset + 2 > len(data):
        raise ValueError("Truncated runtime string length")
    length = struct.unpack_from(">H", data, offset)[0]
    offset += 2
    if offset + length > len(data):
        raise ValueError("Truncated runtime string")
    return bytes(data[offset:offset + length]).decode("utf-8"), offset + length


def verify(jar_path: pathlib.Path, mapping_path: pathlib.Path, output: pathlib.Path) -> int:
    mapping = read_mapping(mapping_path)
    with zipfile.ZipFile(jar_path) as jar:
        try:
            compressed = jar.read("META-INF/nmpf-runtime.bin")
        except KeyError as error:
            raise ValueError("Missing META-INF/nmpf-runtime.bin") from error

    data = memoryview(zlib.decompress(compressed))
    if len(data) < 10 or bytes(data[:8]) != MAGIC:
        raise ValueError("Invalid NMPF runtime bundle header")
    offset = 8
    metadata_count = struct.unpack_from(">H", data, offset)[0]
    offset += 2
    if metadata_count != len(MANIFEST_ORIGINALS):
        raise ValueError("Unexpected runtime manifest size")
    metadata = []
    for _ in range(metadata_count):
        name, offset = read_string(data, offset)
        metadata.append(name)

    expected = []
    for original in MANIFEST_ORIGINALS:
        mapped = mapping.get(original)
        if mapped is None:
            raise ValueError("Missing ProGuard mapping for " + original)
        expected.append(mapped)
    if metadata != expected:
        raise ValueError("Runtime manifest does not match the ProGuard mapping")

    if offset + 2 > len(data):
        raise ValueError("Missing runtime class count")
    class_count = struct.unpack_from(">H", data, offset)[0]
    offset += 2
    if class_count < 10:
        raise ValueError("Runtime bundle contains too few classes")
    seen = set()
    output.mkdir(parents=True, exist_ok=True)
    for _ in range(class_count):
        name, offset = read_string(data, offset)
        if offset + 4 > len(data):
            raise ValueError("Truncated class length for " + name)
        length = struct.unpack_from(">I", data, offset)[0]
        offset += 4
        if length < 8 or offset + length > len(data):
            raise ValueError("Invalid class data length for " + name)
        class_bytes = bytes(data[offset:offset + length])
        offset += length
        if name in seen:
            raise ValueError("Duplicate packed class " + name)
        seen.add(name)
        if class_bytes[:4] != b"\xca\xfe\xba\xbe":
            raise ValueError("Invalid class header: " + name)
        major = struct.unpack_from(">H", class_bytes, 6)[0]
        if major != 51:
            raise ValueError("{} has class-file major {}; expected 51".format(name, major))
        destination = output / (name.replace(".", "/") + ".class")
        destination.parent.mkdir(parents=True, exist_ok=True)
        destination.write_bytes(class_bytes)

    if offset != len(data):
        raise ValueError("Trailing bytes in runtime class bundle")
    missing = set(metadata) - seen
    if missing:
        raise ValueError("Runtime manifest references absent classes: " + ", ".join(sorted(missing)))
    print("Verified {} packed runtime classes (all Java 7 class-file headers).".format(class_count))
    return class_count


if __name__ == "__main__":
    if len(sys.argv) != 4:
        raise SystemExit("Usage: verify_runtime_bundle.py <jar> <proguard.map> <output-dir>")
    count = verify(pathlib.Path(sys.argv[1]), pathlib.Path(sys.argv[2]), pathlib.Path(sys.argv[3]))
    print("Extracted {} runtime classes to {}".format(count, sys.argv[3]))
