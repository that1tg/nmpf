#!/usr/bin/env python3
"""Build a deterministic universal JAR with a compressed nested runtime JAR."""
import binascii
import io
import math
import os
import random
import struct
import sys
import tempfile
import zipfile
import zlib

import zopfli.zlib

ITERATIONS = 500
MAX_JAR_SIZE = 49500
MAX_OUTER_DEFLATE_SIZE = 39750
OUTER_COMPRESSION_LEVEL = 9
RUNTIME_RESOURCE = "META-INF/nmpf-runtime.jar.z"

# This deterministic order is tuned for the outer Actions ZIP compressor.
OUTER_CLASS_ORIGINALS = (
    "io.github.that1tg.nmpf.platform.bukkit.NmpfPlugin",
    "io.github.that1tg.nmpf.platform.sponge.SpongeNmpf",
    "io.github.that1tg.nmpf.platform.velocity.VelocityNmpf",
    "io.github.that1tg.nmpf.platform.spongelegacy.SpongeLegacyNmpf",
    "io.github.that1tg.nmpf.platform.forgelegacy.LegacyForgeNmpf",
    "io.github.that1tg.nmpf.bootstrap.NmpfBootstrap",
    "io.github.that1tg.nmpf.platform.fabric.FabricModMenu",
    "io.github.that1tg.nmpf.platform.bungeecord.BungeeNmpf",
    "io.github.that1tg.nmpf.platform.forgelegacy.LegacyForgeGuiFactory",
    "io.github.that1tg.nmpf.platform.forge.ForgeGuiFactory",
    "io.github.that1tg.nmpf.platform.forge.ForgeNmpf",
    "io.github.that1tg.nmpf.platform.fabric.FabricNmpf",
    "io.github.that1tg.nmpf.platform.neoforge.NeoForgeNmpf",
)
RUNTIME_CLASS_ORDER_ORIGINALS = (
    "io.github.that1tg.nmpf.core.NmpfRuntime",
    "io.github.that1tg.nmpflib.internal.UpnpIgdClient",
    "io.github.that1tg.nmpflib.NmpfClient",
    "io.github.that1tg.nmpflib.internal.GatewayDiscovery",
    "io.github.that1tg.nmpflib.internal.DefaultGatewayResolver",
    "io.github.that1tg.nmpf.core.NmpfHostReport",
    "io.github.that1tg.nmpflib.internal.PcpClient",
    "io.github.that1tg.nmpflib.internal.DatagramSupport",
    "io.github.that1tg.nmpflib.NmpfException",
    "io.github.that1tg.nmpflib.internal.DefaultGatewayResolver$GatewayRoute",
    "io.github.that1tg.nmpf.platform.forge.ForgeLegacyClientConfig",
    "io.github.that1tg.nmpflib.PortMappingRequest",
    "io.github.that1tg.nmpflib.internal.UpnpIgdClient$Service",
    "io.github.that1tg.nmpf.platform.forgelegacy.LegacyForgeConfigScreen",
    "io.github.that1tg.nmpflib.internal.NatPmpClient",
    "io.github.that1tg.nmpflib.MappingProtocol",
    "io.github.that1tg.nmpflib.TransportProtocol",
    "io.github.that1tg.nmpf.core.NmpfRuntime$MappedPort",
    "io.github.that1tg.nmpflib.GatewayInfo",
    "io.github.that1tg.nmpf.platform.fabric.FabricNmpfHandler",
    "io.github.that1tg.nmpf.core.NmpfConfigScreen",
    "io.github.that1tg.nmpf.platform.neoforge.NeoForgeNmpfHandler",
    "io.github.that1tg.nmpflib.PortMappingResult",
    "io.github.that1tg.nmpf.platform.forge.ForgeNmpfHandler",
    "io.github.that1tg.nmpf.platform.forge.ForgeGuiFactoryHandler",
    "io.github.that1tg.nmpf.platform.forge.ForgeGuiFactory$ForgeConfigScreen",
)
RUNTIME_MANIFEST_ORIGINALS = (
    "io.github.that1tg.nmpf.core.NmpfRuntime",
    "io.github.that1tg.nmpf.core.NmpfConfigScreen",
    "io.github.that1tg.nmpf.platform.forge.ForgeLegacyClientConfig",
    "io.github.that1tg.nmpf.platform.forge.ForgeGuiFactory$ForgeConfigScreen",
)
# Keep selected outer adapter classes uncompressed in the inner JAR so the
# GitHub Actions ZIP compressor can share a dictionary across those classes.
STORED_CLASS_ORIGINALS = (
    "io.github.that1tg.nmpf.platform.forgelegacy.LegacyForgeNmpf",
    "io.github.that1tg.nmpf.platform.fabric.FabricNmpf",
    "io.github.that1tg.nmpf.platform.forgelegacy.LegacyForgeGuiFactory",
    "io.github.that1tg.nmpf.platform.bungeecord.BungeeNmpf",
    "io.github.that1tg.nmpf.platform.spongelegacy.SpongeLegacyNmpf",
    "io.github.that1tg.nmpf.platform.sponge.SpongeNmpf",
    "io.github.that1tg.nmpf.platform.velocity.VelocityNmpf",
    "io.github.that1tg.nmpf.platform.neoforge.NeoForgeNmpf",
    "io.github.that1tg.nmpf.platform.forge.ForgeNmpf",
    "io.github.that1tg.nmpf.platform.bukkit.NmpfPlugin",
    "io.github.that1tg.nmpf.platform.forge.ForgeGuiFactory",
)
RESOURCE_ORDER = (
    RUNTIME_RESOURCE,
    "velocity-plugin.json",
    "META-INF/sponge_plugins.json",
    "mcmod.info",
    "fabric.mod.json",
    "META-INF/neoforge.mods.toml",
    "plugin.yml",
    "META-INF/mods.toml",
    "bungee.yml",
)

# Preserve the empirically tuned order for GitHub's outer ZIP compressor.
# NmpfBootstrap is the only compressed outer class; the remaining entries are stored.
OUTER_ENTRY_ORDER = (
    "io.github.that1tg.nmpf.bootstrap.NmpfBootstrap",
    RUNTIME_RESOURCE,
    "io.github.that1tg.nmpf.platform.bukkit.NmpfPlugin",
    "io.github.that1tg.nmpf.platform.velocity.VelocityNmpf",
    "io.github.that1tg.nmpf.platform.spongelegacy.SpongeLegacyNmpf",
    "io.github.that1tg.nmpf.platform.sponge.SpongeNmpf",
    "io.github.that1tg.nmpf.platform.bungeecord.BungeeNmpf",
    "io.github.that1tg.nmpf.platform.fabric.FabricModMenu",
    "io.github.that1tg.nmpf.platform.forgelegacy.LegacyForgeNmpf",
    "io.github.that1tg.nmpf.platform.forgelegacy.LegacyForgeGuiFactory",
    "io.github.that1tg.nmpf.platform.forge.ForgeGuiFactory",
    "io.github.that1tg.nmpf.platform.forge.ForgeNmpf",
    "io.github.that1tg.nmpf.platform.neoforge.NeoForgeNmpf",
    "io.github.that1tg.nmpf.platform.fabric.FabricNmpf",
    "bungee.yml",
    "plugin.yml",
    "mcmod.info",
    "velocity-plugin.json",
    "fabric.mod.json",
    "META-INF/sponge_plugins.json",
    "META-INF/neoforge.mods.toml",
    "META-INF/mods.toml",
)
STORED_RESOURCE_ENTRIES = {
    RUNTIME_RESOURCE,
    "mcmod.info",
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


def strip_private_runtime_attributes(data):
    """Remove generic Signature attributes from classes loaded only by the private runtime."""
    if len(data) < 10 or data[:4] != bytes((0xCA, 0xFE, 0xBA, 0xBE)):
        raise RuntimeError("Invalid class file while stripping signatures")
    cp_count = struct.unpack_from(">H", data, 8)[0]
    offset = 10
    utf8 = {}
    index = 1
    while index < cp_count:
        tag = data[offset]
        offset += 1
        if tag == 1:
            length = struct.unpack_from(">H", data, offset)[0]
            offset += 2
            utf8[index] = data[offset:offset + length].decode("ascii", "replace")
            offset += length
        elif tag in (3, 4, 9, 10, 11, 12, 17, 18):
            offset += 4
        elif tag in (5, 6):
            offset += 8
            index += 1
        elif tag in (7, 8, 16, 19, 20):
            offset += 2
        elif tag == 15:
            offset += 3
        else:
            raise RuntimeError("Unknown constant-pool tag while stripping signatures")
        index += 1

    output = bytearray(data[:offset])
    output.extend(data[offset:offset + 6])
    cursor = offset + 6
    interfaces = struct.unpack_from(">H", data, cursor)[0]
    output.extend(data[cursor:cursor + 2 + interfaces * 2])
    cursor += 2 + interfaces * 2

    def copy_members(cursor, count):
        output.extend(data[cursor:cursor + 2])
        cursor += 2
        for _ in range(count):
            start = cursor
            attribute_count = struct.unpack_from(">H", data, cursor + 6)[0]
            cursor += 8
            attributes = []
            for _ in range(attribute_count):
                name_index, length = struct.unpack_from(">HI", data, cursor)
                end = cursor + 6 + length
                if utf8.get(name_index) not in ("Signature", "LocalVariableTable", "LocalVariableTypeTable"):
                    attributes.append(data[cursor:end])
                cursor = end
            output.extend(data[start:start + 6])
            output.extend(struct.pack(">H", len(attributes)))
            for attribute in attributes:
                output.extend(attribute)
        return cursor

    fields = struct.unpack_from(">H", data, cursor)[0]
    cursor = copy_members(cursor, fields)
    methods = struct.unpack_from(">H", data, cursor)[0]
    cursor = copy_members(cursor, methods)
    class_attribute_count = struct.unpack_from(">H", data, cursor)[0]
    cursor += 2
    attributes = []
    for _ in range(class_attribute_count):
        name_index, length = struct.unpack_from(">HI", data, cursor)
        end = cursor + 6 + length
        if utf8.get(name_index) != "Signature":
            attributes.append(data[cursor:end])
        cursor = end
    output.extend(struct.pack(">H", len(attributes)))
    for attribute in attributes:
        output.extend(attribute)
    if cursor != len(data):
        raise RuntimeError("Unexpected trailing bytes while stripping signatures")
    return bytes(output)


def read_mapping(path):
    mapping = {}
    with open(path, "r", encoding="utf-8") as source:
        for line in source:
            if line and not line[0].isspace() and " -> " in line and line.rstrip().endswith(":"):
                original, obfuscated = line.rstrip()[:-1].split(" -> ", 1)
                mapping[original] = obfuscated.replace(".", "/")
    return mapping


def mapped_class_path(original, mapping):
    # ProGuard omits classes whose names are deliberately preserved (for
    # example, Forge's @Mod(guiFactory=...) annotation target).
    value = mapping.get(original, original.replace(".", "/"))
    return value + ".class"


def build_runtime_bundle(class_entries, mapping):
    """Create a normal nested JAR then compress it as one zlib stream.

    A nested ZIP gives the runtime a standard URLClassLoader while retaining
    one highly compressible payload in the outer plugin JAR.
    """
    expected = {mapped_class_path(name, mapping) for name in RUNTIME_MANIFEST_ORIGINALS}
    missing = expected - set(class_entries)
    if missing:
        raise RuntimeError("Missing nested runtime classes: " + ", ".join(sorted(missing)))

    nested = io.BytesIO()
    runtime_order = tuple(
        mapped_class_path(name, mapping) for name in RUNTIME_CLASS_ORDER_ORIGINALS
    )
    if len(runtime_order) != len(class_entries) or set(runtime_order) != set(class_entries):
        runtime_order = tuple(sorted(
            class_entries, key=lambda name: (-len(class_entries[name]), name)
        ))
    with zipfile.ZipFile(nested, "w", compression=zipfile.ZIP_STORED) as archive:
        for name in runtime_order:
            info = zipfile.ZipInfo(name, date_time=(1980, 1, 1, 0, 0, 0))
            info.compress_type = zipfile.ZIP_STORED
            info.create_system = 3
            info.external_attr = 0o100644 << 16
            archive.writestr(info, class_entries[name], compress_type=zipfile.ZIP_STORED)

    raw = nested.getvalue()
    compressed = zopfli.zlib.compress(raw, numiterations=ITERATIONS, blocksplitting=True, blocksplittinglast=True)
    if zlib.decompress(compressed) != raw:
        raise RuntimeError("Nested runtime JAR compression verification failed")
    with zipfile.ZipFile(io.BytesIO(raw), "r") as check:
        if set(check.namelist()) != set(class_entries):
            raise RuntimeError("Nested runtime JAR entry list changed")
        for name in expected:
            check.read(name)
    return compressed, len(raw), len(class_entries)


def stored_entry_names(mapping):
    return set(STORED_RESOURCE_ENTRIES) | {
        mapped_class_path(name, mapping) for name in STORED_CLASS_ORIGINALS
    }


def outer_deflate_size(data):
    compressor = zlib.compressobj(OUTER_COMPRESSION_LEVEL, zlib.DEFLATED, -15)
    return len(compressor.compress(data) + compressor.flush())


def deterministic_entry_order(entries, preferred_order, stored_entries):
    """Order same-method entries largest-first to improve the outer ZIP stream."""
    preferred = {name: index for index, name in enumerate(preferred_order)}
    if len(preferred) != len(preferred_order):
        raise RuntimeError("Duplicate names in deterministic JAR order")
    if set(entries) != set(preferred):
        raise RuntimeError("Outer entry set changed before deterministic ordering")
    return tuple(
        [name for name in preferred_order if name not in stored_entries]
        + [name for name in preferred_order if name in stored_entries]
    )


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


def optimize_entry_order(entries):
    """Deterministically improve outer ZIP compression without changing entries."""
    current = list(entries)
    current_size = outer_deflate_size(build_jar(current))
    groups = (list(range(len(current))),)
    # Best-improvement pair swaps preserve the compressed/stored grouping.
    # A fixed pass limit keeps build time bounded and output reproducible.
    for _ in range(6):
        best_size = current_size
        best_pair = None
        for group in groups:
            for left_index in range(len(group)):
                left = group[left_index]
                for right in group[left_index + 1:]:
                    candidate = current[:]
                    candidate[left], candidate[right] = candidate[right], candidate[left]
                    candidate_size = outer_deflate_size(build_jar(candidate))
                    if candidate_size < best_size:
                        best_size = candidate_size
                        best_pair = (left, right)
        if best_pair is None:
            break
        left, right = best_pair
        current[left], current[right] = current[right], current[left]
        current_size = best_size
    # Escape local minima with a fixed-seed annealing pass over all entries.
    # The same input always produces the same JAR ordering and byte-for-byte output.
    rng = random.Random(0x4E4D5046)
    best = current[:]
    best_size = current_size
    search_group = groups[0]
    if len(search_group) > 1:
        for iteration in range(100000):
            left, right = rng.sample(search_group, 2)
            candidate = current[:]
            candidate[left], candidate[right] = candidate[right], candidate[left]
            candidate_size = outer_deflate_size(build_jar(candidate))
            temperature = 16.0 * (1.0 - iteration / 100000.0) + 0.2
            if candidate_size <= current_size or rng.random() < math.exp(
                (current_size - candidate_size) / temperature
            ):
                current = candidate
                current_size = candidate_size
            if current_size < best_size:
                best = current[:]
                best_size = current_size
    return best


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
        raise RuntimeError("Missing nested runtime classes: " + ", ".join(sorted(missing_manifest)))

    # Generic signatures are required on loader-visible adapters, but the
    # private nested runtime does not expose generic reflection contracts.
    for name in packed_classes:
        raw[name] = strip_private_runtime_attributes(raw[name])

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

    stored_entries = stored_entry_names(mapping)
    class_names = set(OUTER_CLASS_ORIGINALS)
    preferred_order = tuple(
        mapped_class_path(name, mapping) if name in class_names else name
        for name in OUTER_ENTRY_ORDER
    )
    entry_order = deterministic_entry_order(outer, preferred_order, stored_entries)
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

    entries = optimize_entry_order(entries)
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
        print("Nested runtime JAR: {:,} -> {:,} bytes".format(runtime_raw_size, len(runtime_blob)))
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
