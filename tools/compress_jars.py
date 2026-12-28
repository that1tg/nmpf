#!/usr/bin/env python3
"""Build a deterministic universal JAR with one compressed shared-runtime bundle."""
import binascii
import io
import os
import struct
import sys
import tempfile
import zipfile
import zlib

import zopfli.zlib

ITERATIONS = 50
MAX_JAR_SIZE = 49500
MAX_OUTER_DEFLATE_SIZE = 39750
OUTER_COMPRESSION_LEVEL = 9
RUNTIME_RESOURCE = "META-INF/nmpf-runtime.bin"
RUNTIME_MAGIC = b"NMPFRT02"

OUTER_CLASS_ORIGINALS = (
    "io.github.that1tg.nmpf.platform.bukkit.NmpfPlugin",
    "io.github.that1tg.nmpf.platform.bungeecord.BungeeNmpf",
    "io.github.that1tg.nmpf.platform.fabric.FabricModMenu",
    "io.github.that1tg.nmpf.platform.fabric.FabricNmpf",
    "io.github.that1tg.nmpf.platform.forge.ForgeGuiFactory",
    "io.github.that1tg.nmpf.platform.forge.ForgeNmpf",
    "io.github.that1tg.nmpf.platform.forgelegacy.LegacyForgeNmpf",
    "io.github.that1tg.nmpf.platform.forgelegacy.LegacyForgeGuiFactory",
    "io.github.that1tg.nmpf.platform.forgelegacy.LegacyForgeConfigScreen",
    "io.github.that1tg.nmpf.platform.neoforge.NeoForgeNmpf",
    "io.github.that1tg.nmpf.platform.sponge.SpongeNmpf",
    "io.github.that1tg.nmpf.platform.spongelegacy.SpongeLegacyNmpf",
    "io.github.that1tg.nmpf.platform.velocity.VelocityNmpf",
    "io.github.that1tg.nmpf.bootstrap.NmpfBootstrap",
    "io.github.that1tg.nmpf.bootstrap.NmpfBootstrap$RuntimeClassLoader",
)
STORED_CLASS_ORIGINALS = (
    "io.github.that1tg.nmpf.platform.bukkit.NmpfPlugin",
    "io.github.that1tg.nmpf.platform.bungeecord.BungeeNmpf",
    "io.github.that1tg.nmpf.platform.fabric.FabricModMenu",
    "io.github.that1tg.nmpf.platform.fabric.FabricNmpf",
    "io.github.that1tg.nmpf.platform.forgelegacy.LegacyForgeNmpf",
    "io.github.that1tg.nmpf.platform.forgelegacy.LegacyForgeGuiFactory",
    "io.github.that1tg.nmpf.platform.forgelegacy.LegacyForgeConfigScreen",
    "io.github.that1tg.nmpf.platform.sponge.SpongeNmpf",
    "io.github.that1tg.nmpf.platform.spongelegacy.SpongeLegacyNmpf",
    "io.github.that1tg.nmpf.platform.velocity.VelocityNmpf",
)
RUNTIME_MANIFEST_ORIGINALS = (
    "io.github.that1tg.nmpf.core.NmpfRuntime",
    "io.github.that1tg.nmpf.core.NmpfRuntime$Log",
    "io.github.that1tg.nmpf.core.NmpfClientOptions",
    "io.github.that1tg.nmpf.core.NmpfConfigScreen",
    "io.github.that1tg.nmpf.platform.forge.ForgeLegacyClientConfig",
    "io.github.that1tg.nmpf.platform.forge.ForgeGuiFactory$ForgeConfigScreen",
)
RESOURCE_ORDER = (
    "mcmod.info",
    RUNTIME_RESOURCE,
    "velocity-plugin.json",
    "META-INF/sponge_plugins.json",
    "fabric.mod.json",
    "plugin.yml",
    "bungee.yml",
    "META-INF/neoforge.mods.toml",
    "META-INF/mods.toml",
)
STORED_RESOURCE_ENTRIES = {
    RUNTIME_RESOURCE,
    "velocity-plugin.json",
    "META-INF/sponge_plugins.json",
    "fabric.mod.json",
    "plugin.yml",
    "bungee.yml",
    "META-INF/neoforge.mods.toml",
    "META-INF/mods.toml",
}


def patch_classfile_version(filename, data):
    if not filename.endswith(".class"):
        return data
    if len(data) < 8 or data[:4] != bytes((0xCA, 0xFE, 0xBA, 0xBE)):
        raise RuntimeError("Invalid class-file header: " + filename)
    major = struct.unpack_from(">H", data, 6)[0]
    if major == 52:
        return data[:6] + struct.pack(">H", 51) + data[8:]
    if major == 51:
        return data
    raise RuntimeError(
        "Unsupported class-file version {} in {}; expected Java 8 (52) or Java 7 (51).".format(
            major, filename
        )
    )


def read_mapping(path):
    mapping = {}
    with open(path, "r", encoding="utf-8") as source:
        for line in source:
            if line and not line[0].isspace() and " -> " in line and line.rstrip().endswith(":"):
                original, obfuscated = line.rstrip()[:-1].split(" -> ", 1)
                mapping[original] = obfuscated.replace(".", "/")
    return mapping


def mapped_class_path(original, mapping):
    value = mapping.get(original)
    if value is None:
        raise RuntimeError("Missing ProGuard mapping for " + original)
    return value + ".class"


def write_string(output, value):
    data = value.encode("utf-8")
    if len(data) > 0xFFFF:
        raise RuntimeError("Runtime bundle name is too long: " + value)
    output.write(struct.pack(">H", len(data)))
    output.write(data)


def build_runtime_bundle(class_entries, mapping):
    output = io.BytesIO()
    output.write(RUNTIME_MAGIC)
    output.write(struct.pack(">H", len(RUNTIME_MANIFEST_ORIGINALS)))
    for original in RUNTIME_MANIFEST_ORIGINALS:
        mapped = mapped_class_path(original, mapping)[:-6].replace("/", ".")
        write_string(output, mapped)

    classes = sorted(class_entries)
    if not classes or len(classes) > 0xFFFF:
        raise RuntimeError("Invalid packed runtime class count: {}".format(len(classes)))
    output.write(struct.pack(">H", len(classes)))
    for path in classes:
        write_string(output, path[:-6].replace("/", "."))
        data = class_entries[path]
        if len(data) > 0xFFFFFFFF:
            raise RuntimeError("Runtime class is too large: " + path)
        output.write(struct.pack(">I", len(data)))
        output.write(data)
    raw = output.getvalue()
    compressed = zopfli.zlib.compress(raw, numiterations=ITERATIONS, blocksplitting=True)
    if zlib.decompress(compressed) != raw:
        raise RuntimeError("Runtime bundle compression verification failed")
    return compressed, len(raw), len(classes)


def outer_deflate_size(data):
    compressor = zlib.compressobj(OUTER_COMPRESSION_LEVEL, zlib.DEFLATED, -15)
    return len(compressor.compress(data) + compressor.flush())


def order_entries(entries, entry_order, stored_entries):
    order = {name: index for index, name in enumerate(entry_order)}
    if len(order) != len(entry_order):
        raise RuntimeError("Duplicate names in deterministic JAR order")
    return sorted(entries, key=lambda entry: (
        entry[0].filename in stored_entries, order[entry[0].filename]
    ))


def build_jar(entries):
    output = io.BytesIO()
    central_entries = []
    dos_time, dos_date = 0, 1
    for info, name, data, compressed, stored in entries:
        method = 0 if stored else 8
        payload = data if stored else compressed
        crc = binascii.crc32(data) & 0xFFFFFFFF
        flags = 0x800 if any(byte >= 128 for byte in name) else 0
        offset = output.tell()
        output.write(struct.pack(
            "<IHHHHHIIIHH", 0x04034B50, 20, flags, method,
            dos_time, dos_date, crc, len(payload), len(data), len(name), 0
        ))
        output.write(name)
        output.write(payload)
        central_entries.append((name, crc, len(payload), len(data), flags, offset, method))

    central_offset = output.tell()
    for name, crc, compressed_size, size, flags, offset, method in central_entries:
        output.write(struct.pack(
            "<IHHHHHHIIIHHHHHII", 0x02014B50, 20, 20, flags, method,
            dos_time, dos_date, crc, compressed_size, size, len(name),
            0, 0, 0, 0, 0, offset
        ))
        output.write(name)
    central_size = output.tell() - central_offset
    count = len(central_entries)
    if count > 0xFFFF or central_offset > 0xFFFFFFFF or central_size > 0xFFFFFFFF:
        raise RuntimeError("JAR exceeds classic ZIP limits")
    output.write(struct.pack(
        "<IHHHHIIH", 0x06054B50, 0, 0, count, count, central_size, central_offset, 0
    ))
    return output.getvalue()


def compress_jar(path, mapping_path=None):
    original_size = os.path.getsize(path)
    if mapping_path is None:
        build_dir = os.path.dirname(os.path.dirname(os.path.abspath(path)))
        mapping_path = os.path.join(build_dir, "reports", "proguard", "universal.map")
    mapping = read_mapping(mapping_path)

    with zipfile.ZipFile(path, "r") as source:
        raw, infos = {}, {}
        for info in source.infolist():
            if info.is_dir() or info.filename == "META-INF/MANIFEST.MF":
                continue
            raw[info.filename] = patch_classfile_version(info.filename, source.read(info.filename))
            infos[info.filename] = info

    present_classes = {name for name in raw if name.endswith(".class")}
    outer_class_paths = {mapped_class_path(name, mapping) for name in OUTER_CLASS_ORIGINALS}
    missing_outer = outer_class_paths - present_classes
    if missing_outer:
        raise RuntimeError("Missing platform/bootstrap classes: " + ", ".join(sorted(missing_outer)))

    packed_classes = present_classes - outer_class_paths
    manifest_classes = {mapped_class_path(name, mapping) for name in RUNTIME_MANIFEST_ORIGINALS}
    missing_manifest = manifest_classes - packed_classes
    if missing_manifest:
        raise RuntimeError("Missing packed runtime classes: " + ", ".join(sorted(missing_manifest)))

    original_resources = set(raw) - present_classes
    expected_resources = set(RESOURCE_ORDER) - {RUNTIME_RESOURCE}
    if original_resources != expected_resources:
        raise RuntimeError(
            "Unexpected ProGuard resource set. Missing: "
            + ", ".join(sorted(expected_resources - original_resources))
            + "; unexpected: " + ", ".join(sorted(original_resources - expected_resources))
        )

    runtime_blob, runtime_raw_size, packed_count = build_runtime_bundle(
        {name: raw[name] for name in packed_classes}, mapping
    )
    outer = {name: raw[name] for name in outer_class_paths}
    outer.update({name: raw[name] for name in original_resources})
    outer[RUNTIME_RESOURCE] = runtime_blob

    stored_class_paths = {mapped_class_path(name, mapping) for name in STORED_CLASS_ORIGINALS}
    if not stored_class_paths.issubset(outer_class_paths):
        raise RuntimeError("Stored class selection does not match outer classes")
    stored_entries = STORED_RESOURCE_ENTRIES | stored_class_paths
    entry_order = tuple(mapped_class_path(name, mapping) for name in OUTER_CLASS_ORIGINALS) + RESOURCE_ORDER
    if set(outer) != set(entry_order):
        raise RuntimeError(
            "Outer JAR entry set changed. Missing: "
            + ", ".join(sorted(set(entry_order) - set(outer)))
            + "; unexpected: " + ", ".join(sorted(set(outer) - set(entry_order)))
        )

    raw_entries = []
    for name, data in outer.items():
        info = infos.get(name, zipfile.ZipInfo(name, date_time=(1980, 1, 1, 0, 0, 0)))
        raw_entries.append((info, name.encode("utf-8"), data))
    raw_entries = order_entries(raw_entries, entry_order, stored_entries)

    entries = []
    for info, name, data in raw_entries:
        stored = info.filename in stored_entries
        compressed = None
        if not stored:
            wrapped = zopfli.zlib.compress(data, numiterations=ITERATIONS, blocksplitting=True)
            compressed = wrapped[2:-4]
            if zlib.decompress(compressed, -15) != data:
                raise RuntimeError("Compression verification failed: " + info.filename)
        entries.append((info, name, data, compressed, stored))

    jar_data = build_jar(entries)
    if len(jar_data) >= MAX_JAR_SIZE:
        raise RuntimeError("Optimized JAR is {:,} bytes; safe limit is {:,}".format(
            len(jar_data), MAX_JAR_SIZE
        ))
    outer_size = outer_deflate_size(jar_data)
    if outer_size >= MAX_OUTER_DEFLATE_SIZE:
        raise RuntimeError("Estimated outer ZIP payload is {:,} bytes; safe target is below {:,}".format(
            outer_size, MAX_OUTER_DEFLATE_SIZE
        ))

    directory = os.path.dirname(path) or "."
    fd, temporary = tempfile.mkstemp(prefix=".nmpf-", suffix=".jar", dir=directory)
    try:
        with os.fdopen(fd, "wb") as output:
            output.write(jar_data)
        with zipfile.ZipFile(temporary, "r") as check:
            bad = check.testzip()
            if bad:
                raise RuntimeError("Corrupt JAR entry: " + bad)
            for name in check.namelist():
                check.read(name)
        os.replace(temporary, path)
        print("{}: {:,} -> {:,} bytes".format(path, original_size, len(jar_data)))
        print("Outer JAR entries: {}".format(len(entries)))
        print("Packed runtime classes: {}".format(packed_count))
        print("Runtime bundle: {:,} raw -> {:,} compressed bytes".format(
            runtime_raw_size, len(runtime_blob)
        ))
        print("Stored entries: {}".format(len(stored_entries)))
        print("Estimated Actions ZIP payload: {:,} bytes (DEFLATE level {})".format(
            outer_size, OUTER_COMPRESSION_LEVEL
        ))
    except Exception:
        if os.path.exists(temporary):
            os.remove(temporary)
        raise


if __name__ == "__main__":
    if len(sys.argv) not in (2, 3) or not sys.argv[1].endswith(".jar"):
        raise SystemExit("Usage: compress_jars.py build/libs/NMPF-<version>.jar [proguard.map]")
    compress_jar(sys.argv[1], sys.argv[2] if len(sys.argv) == 3 else None)
