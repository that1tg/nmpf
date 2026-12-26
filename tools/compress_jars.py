#!/usr/bin/env python3
"""Optimize the universal NMPF JAR for the JAR and Actions ZIP size limits."""
import binascii
import io
import itertools
import os
import re
import struct
import sys
import tempfile
import zipfile
import zlib

import zopfli.zlib

ITERATIONS = 10
MAX_JAR_SIZE = 50000
OUTER_COMPRESSION_LEVEL = 9

# A small, deterministic starting set whose class bytes cooperate well with the
# second DEFLATE pass used by the GitHub Actions artifact ZIP. Resolve through
# ProGuard's mapping file so the optimizer is not tied to obfuscated class names.
PREFERRED_STORED_CLASSES = {
    "io.github.that1tg.nmpf.core.NmpfClientOptions",
    "io.github.that1tg.nmpf.core.NmpfRuntime$Log",
    "io.github.that1tg.nmpf.core.NmpfRuntime$MappedPort",
    "io.github.that1tg.nmpf.platform.bukkit.NmpfPlugin",
    "io.github.that1tg.nmpf.platform.bungeecord.BungeeNmpf",
    "io.github.that1tg.nmpf.platform.fabric.FabricModMenu",
    "io.github.that1tg.nmpf.platform.forgelegacy.LegacyForgeNmpf",
    "io.github.that1tg.nmpf.platform.sponge.SpongeNmpf",
    "io.github.that1tg.nmpf.platform.spongelegacy.SpongeLegacyNmpf",
    "io.github.that1tg.nmpf.platform.velocity.VelocityNmpf",
    "io.github.that1tg.nmpflib.MappingProtocol",
    "io.github.that1tg.nmpflib.NmpfException",
    "io.github.that1tg.nmpflib.TransportProtocol",
    "io.github.that1tg.nmpflib.internal.DefaultGatewayResolver$GatewayRoute",
    "io.github.that1tg.nmpflib.internal.UpnpIgdClient$Service",
}


def dos_timestamp(info):
    year, month, day, hour, minute, second = info.date_time
    year = min(max(year, 1980), 2107)
    return ((hour << 11) | (minute << 5) | (second // 2),
            ((year - 1980) << 9) | (month << 5) | day)


def outer_deflate_size(data):
    """Estimate the single-file Actions artifact ZIP payload."""
    compressor = zlib.compressobj(OUTER_COMPRESSION_LEVEL, zlib.DEFLATED, -15)
    return len(compressor.compress(data) + compressor.flush())


def mapped_preferred_entries(map_path, class_names):
    if not os.path.isfile(map_path):
        print("No ProGuard map found; using the all-DEFLATED starting point.")
        return set()
    mapped = {}
    with open(map_path, "r", encoding="utf-8") as source:
        for line in source:
            match = re.match(r"^(\S+) -> ([^:]+):\s*$", line)
            if match:
                mapped[match.group(1)] = match.group(2)
    preferred = set()
    for original in PREFERRED_STORED_CLASSES:
        obfuscated = mapped.get(original)
        if obfuscated:
            entry = obfuscated.replace(".", "/") + ".class"
            if entry in class_names:
                preferred.add(entry)
    return preferred


def build_jar(entries, stored_classes):
    output = io.BytesIO()
    central_entries = []

    for info, name, data, compressed in entries:
        stored = info.filename.endswith(".class") and info.filename in stored_classes
        method = 0 if stored else 8
        payload = data if stored else compressed
        crc = binascii.crc32(data) & 0xFFFFFFFF
        dos_time, dos_date = dos_timestamp(info)
        flags = 0x800 if any(byte >= 128 for byte in name) else 0
        offset = output.tell()

        output.write(struct.pack("<IHHHHHIIIHH", 0x04034B50, 20, flags, method,
            dos_time, dos_date, crc, len(payload), len(data), len(name), 0))
        output.write(name)
        output.write(payload)
        central_entries.append((name, info, crc, len(payload), len(data),
                                dos_time, dos_date, flags, offset, method))

    central_offset = output.tell()
    for name, info, crc, compressed_size, size, dos_time, dos_date, flags, offset, method in central_entries:
        version = (info.create_system << 8) | 20
        output.write(struct.pack("<IHHHHHHIIIHHHHHII", 0x02014B50, version, 20,
            flags, method, dos_time, dos_date, crc, compressed_size, size, len(name),
            0, len(info.comment), 0, info.internal_attr, info.external_attr, offset))
        output.write(name)
        output.write(info.comment)

    central_size = output.tell() - central_offset
    count = len(central_entries)
    if count > 0xFFFF or central_offset > 0xFFFFFFFF or central_size > 0xFFFFFFFF:
        raise RuntimeError("JAR exceeds classic ZIP limits")
    output.write(struct.pack("<IHHHHIIH", 0x06054B50, 0, 0, count,
        count, central_size, central_offset, 0))
    return output.getvalue()


def compress_jar(path):
    original_size = os.path.getsize(path)
    map_path = os.path.join("build", "reports", "proguard", "universal.map")
    with zipfile.ZipFile(path, "r") as source:
        entries = []
        for info in source.infolist():
            if info.is_dir() or info.filename == "META-INF/MANIFEST.MF":
                continue
            name = info.filename.encode("utf-8")
            data = source.read(info.filename)
            wrapped = zopfli.zlib.compress(
                data, numiterations=ITERATIONS, blocksplitting=True
            )
            compressed = wrapped[2:-4]
            if zlib.decompress(compressed, -15) != data:
                raise RuntimeError("Compression verification failed: " + info.filename)
            entries.append((info, name, data, compressed))

    class_names = {
        info.filename for info, _, _, _ in entries if info.filename.endswith(".class")
    }
    stored = mapped_preferred_entries(map_path, class_names)
    missing = len(PREFERRED_STORED_CLASSES) - len(stored)
    print("Packaging optimizer seeded {} mapped class entries ({} unavailable).".format(
        len(stored), missing
    ))

    current = build_jar(entries, stored)
    # Keep the strict JAR limit even if a future source change increases class sizes.
    while len(current) >= MAX_JAR_SIZE and stored:
        largest = max(
            stored,
            key=lambda name: next(
                len(data) - len(compressed)
                for info, _, data, compressed in entries
                if info.filename == name
            ),
        )
        stored.remove(largest)
        current = build_jar(entries, stored)
        print("Removed {} from stored set to retain the JAR size limit.".format(largest))
    if len(current) >= MAX_JAR_SIZE:
        raise RuntimeError(
            "Compressed baseline JAR is {:,} bytes; limit is {:,}".format(
                len(current), MAX_JAR_SIZE
            )
        )

    current_outer_size = outer_deflate_size(current)
    class_list = sorted(class_names)

    # Search one-, two-, and three-class toggles. Single-file greedy selection
    # gets trapped in a local minimum because storing a class changes how the
    # outer archive compresses repeated byte sequences across class boundaries.
    for move_size in (1, 2, 3):
        while True:
            best = None
            for changed in itertools.combinations(class_list, move_size):
                candidate_stored = stored.symmetric_difference(changed)
                candidate = build_jar(entries, candidate_stored)
                if len(candidate) >= MAX_JAR_SIZE:
                    continue
                candidate_outer_size = outer_deflate_size(candidate)
                if candidate_outer_size < current_outer_size and (
                    best is None or candidate_outer_size < best[0]
                ):
                    best = (candidate_outer_size, candidate_stored, candidate)
            if best is None:
                break
            current_outer_size, stored, current = best
            print("Packaging optimizer selected {} class toggles ({} classes stored).".format(
                move_size, len(stored)
            ))

    fd, temporary = tempfile.mkstemp(prefix=".nmpf-", suffix=".jar", dir=os.path.dirname(path) or ".")
    try:
        with os.fdopen(fd, "wb") as output:
            output.write(current)
        with zipfile.ZipFile(temporary, "r") as check:
            bad = check.testzip()
            if bad:
                raise RuntimeError("Corrupt JAR entry: " + bad)
            for name in check.namelist():
                check.read(name)
        os.replace(temporary, path)
        new_size = os.path.getsize(path)
        print("{}: {:,} -> {:,} bytes".format(path, original_size, new_size))
        print("Estimated Actions ZIP size: {:,} bytes (payload {:,} + 147-byte ZIP framing).".format(
            current_outer_size + 147, current_outer_size
        ))
    except Exception:
        if os.path.exists(temporary):
            os.remove(temporary)
        raise


if __name__ == "__main__":
    if len(sys.argv) != 2 or not sys.argv[1].endswith(".jar"):
        raise SystemExit("Usage: compress_jars.py build/libs/NMPF-<version>.jar")
    compress_jar(sys.argv[1])
