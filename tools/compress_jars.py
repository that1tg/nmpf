#!/usr/bin/env python3
"""Build a small, deterministic universal JAR for the Actions ZIP limit."""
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

# These entries benefit most from being stored in the inner JAR: the Actions
# artifact ZIP can then compress the bytecode and descriptors as one stream.
# ProGuard's mapping is deterministic for this build; fail closed if it changes.
STORED_ENTRIES = {
    "a/g.class",
    "a/h.class",
    "a/l.class",
    "a/o.class",
    "a/p.class",
    "a/a.class",
    "a/q.class",
    "velocity-plugin.json",
    "META-INF/sponge_plugins.json",
    "fabric.mod.json",
    "plugin.yml",
    "bungee.yml",
    "a/e.class",
    "a/s.class",
    "META-INF/neoforge.mods.toml",
    "a/i.class",
    "META-INF/mods.toml",
    "a/u.class",
    "a/f.class",
    "a/z.class",
    "a/r.class",
    "io/github/that1tg/nmpf/platform/forgemid/ForgeMidNmpf.class",
    "mcmod.info",
}
ENTRY_ORDER = (
    "a/c.class",
    "a/y.class",
    "a/d.class",
    "a/v.class",
    "a/k.class",
    "a/b.class",
    "a/w.class",
    "a/m.class",
    "a/j.class",
    "a/t.class",
    "a/x.class",
    "a/n.class",
    "a/g.class",
    "a/h.class",
    "a/l.class",
    "a/o.class",
    "a/p.class",
    "a/a.class",
    "a/q.class",
    "velocity-plugin.json",
    "META-INF/sponge_plugins.json",
    "fabric.mod.json",
    "plugin.yml",
    "bungee.yml",
    "a/e.class",
    "a/s.class",
    "META-INF/neoforge.mods.toml",
    "a/i.class",
    "META-INF/mods.toml",
    "a/u.class",
    "a/f.class",
    "a/z.class",
    "a/r.class",
    "io/github/that1tg/nmpf/platform/forgemid/ForgeMidNmpf.class",
    "mcmod.info",
)
def patch_classfile_version(filename, data):
    """Set Java 8 class files to major 51 for Forge 1.7.2's ASM 4.1 scanner.

    CONSTANT_InvokeDynamic (tag 18) and BootstrapMethods are part of the
    Java 7 class-file format. The program still requires a Java 8 runtime for
    LambdaMetafactory and Java 8 library APIs; only the version header changes.
    """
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


def outer_deflate_size(data):
    """Estimate the outer Actions ZIP's DEFLATE payload."""
    compressor = zlib.compressobj(
        OUTER_COMPRESSION_LEVEL, zlib.DEFLATED, -15
    )
    return len(compressor.compress(data) + compressor.flush())


def order_entries(entries):
    """Place DEFLATE-compressed entries first and stored entries last.

    The outer Actions ZIP sees the complete JAR as one DEFLATE stream.
    Grouping stored class/descriptor entries at the end lets that stream
    compress their repeated structures together, reducing the outer payload.
    """
    order = {name: index for index, name in enumerate(ENTRY_ORDER)}
    return sorted(entries, key=lambda entry: order[entry[0].filename])


def build_jar(entries):
    output = io.BytesIO()
    central_entries = []

    # Fixed DOS timestamp (1980-01-01), no extra fields/comments/attributes.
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
        central_entries.append((
            name, crc, len(payload), len(data), flags, offset, method
        ))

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
        "<IHHHHIIH", 0x06054B50, 0, 0, count, count,
        central_size, central_offset, 0
    ))
    return output.getvalue()


def compress_jar(path):
    original_size = os.path.getsize(path)
    with zipfile.ZipFile(path, "r") as source:
        raw_entries = []
        for info in source.infolist():
            if info.is_dir() or info.filename == "META-INF/MANIFEST.MF":
                continue
            data = source.read(info.filename)
            data = patch_classfile_version(info.filename, data)
            raw_entries.append((info, info.filename.encode("utf-8"), data))

    present = {info.filename for info, _, _ in raw_entries}
    missing = STORED_ENTRIES - present
    if missing:
        raise RuntimeError(
            "Expected deterministic ProGuard entries are missing: "
            + ", ".join(sorted(missing))
        )
    if present != set(ENTRY_ORDER):
        raise RuntimeError(
            "ProGuard entry set changed; update the verified deterministic order. "
            + "Missing: " + ", ".join(sorted(set(ENTRY_ORDER) - present))
            + "; unexpected: " + ", ".join(sorted(present - set(ENTRY_ORDER)))
        )

    # Group the stored entries at the end of the JAR for better outer ZIP
    # compression. Keep descending sizes within each group for determinism.
    raw_entries = order_entries(raw_entries)

    entries = []
    for info, name, data in raw_entries:
        stored = info.filename in STORED_ENTRIES
        compressed = None
        if not stored:
            wrapped = zopfli.zlib.compress(
                data, numiterations=ITERATIONS, blocksplitting=True
            )
            compressed = wrapped[2:-4]
            if zlib.decompress(compressed, -15) != data:
                raise RuntimeError(
                    "Compression verification failed: " + info.filename
                )
        entries.append((info, name, data, compressed, stored))

    jar_data = build_jar(entries)
    if len(jar_data) >= MAX_JAR_SIZE:
        raise RuntimeError(
            "Optimized JAR is {:,} bytes; safe limit is {:,}".format(
                len(jar_data), MAX_JAR_SIZE
            )
        )

    outer_size = outer_deflate_size(jar_data)
    if outer_size >= MAX_OUTER_DEFLATE_SIZE:
        raise RuntimeError(
            "Estimated outer ZIP payload is {:,} bytes; safe target is below {:,}".format(
                outer_size, MAX_OUTER_DEFLATE_SIZE
            )
        )

    directory = os.path.dirname(path) or "."
    fd, temporary = tempfile.mkstemp(
        prefix=".nmpf-", suffix=".jar", dir=directory
    )
    try:
        with os.fdopen(fd, "wb") as output:
            output.write(jar_data)
        with zipfile.ZipFile(temporary, "r") as check:
            bad = check.testzip()
            if bad:
                raise RuntimeError("Corrupt JAR entry: " + bad)
            # Read every entry to verify all CRCs and decompression streams.
            for name in check.namelist():
                check.read(name)
        os.replace(temporary, path)
        new_size = os.path.getsize(path)
        print("{}: {:,} -> {:,} bytes".format(path, original_size, new_size))
        print("Inner JAR entries: {}".format(len(entries)))
        print("Stored entries: {}".format(len(STORED_ENTRIES)))
        print("Estimated Actions ZIP payload: {:,} bytes (DEFLATE level {})".format(
            outer_size, OUTER_COMPRESSION_LEVEL
        ))
    except Exception:
        if os.path.exists(temporary):
            os.remove(temporary)
        raise


if __name__ == "__main__":
    if len(sys.argv) != 2 or not sys.argv[1].endswith(".jar"):
        raise SystemExit("Usage: compress_jars.py build/libs/NMPF-<version>.jar")
    compress_jar(sys.argv[1])
