#!/usr/bin/env python3
"""Optimize the universal NMPF JAR for both JAR and Actions ZIP limits."""
import binascii
import io
import os
import struct
import sys
import tempfile
import zipfile
import zlib

import zopfli.zlib

ITERATIONS = 10
MAX_JAR_SIZE = 50000
OUTER_COMPRESSION_LEVEL = 9


def dos_timestamp(info):
    year, month, day, hour, minute, second = info.date_time
    year = min(max(year, 1980), 2107)
    return ((hour << 11) | (minute << 5) | (second // 2),
            ((year - 1980) << 9) | (month << 5) | day)


def outer_deflate_size(data):
    """Estimate the Actions artifact ZIP's compressed JAR payload size."""
    compressor = zlib.compressobj(OUTER_COMPRESSION_LEVEL, zlib.DEFLATED, -15)
    return len(compressor.compress(data) + compressor.flush())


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
    with zipfile.ZipFile(path, "r") as source:
        entries = []
        for info in source.infolist():
            if info.is_dir() or info.filename == "META-INF/MANIFEST.MF":
                continue
            name = info.filename.encode("utf-8")
            data = source.read(info.filename)
            wrapped = zopfli.zlib.compress(data, numiterations=ITERATIONS, blocksplitting=True)
            compressed = wrapped[2:-4]
            if zlib.decompress(compressed, -15) != data:
                raise RuntimeError("Compression verification failed: " + info.filename)
            entries.append((info, name, data, compressed))

    # Start with every entry DEFLATED; the outer-ZIP optimizer below may
    # selectively store classes, but only when the final JAR remains under cap.
    stored = set()
    current = build_jar(entries, stored)
    if len(current) >= MAX_JAR_SIZE:
        raise RuntimeError(
            "Fully compressed baseline JAR is {:,} bytes; limit is {:,}".format(
                len(current), MAX_JAR_SIZE
            )
        )
    current_outer_size = outer_deflate_size(current)

    # The JAR is wrapped in an Actions ZIP. Storing some class files can make
    # that final ZIP smaller; deflating others can free room under the JAR cap.
    # Pick only changes that reduce the outer DEFLATE payload and retain the
    # strict 50,000-byte JAR limit.
    class_names = [info.filename for info, _, _, _ in entries if info.filename.endswith(".class")]
    while True:
        best = None
        for class_name in class_names:
            candidate_stored = stored.symmetric_difference({class_name})
            candidate = build_jar(entries, candidate_stored)
            if len(candidate) >= MAX_JAR_SIZE:
                continue
            candidate_outer_size = outer_deflate_size(candidate)
            if candidate_outer_size < current_outer_size and (
                best is None or candidate_outer_size < best[0]
            ):
                best = (candidate_outer_size, class_name, candidate_stored, candidate)
        if best is None:
            break
        current_outer_size, selected_name, stored, current = best
        print("Packaging optimizer toggled {} ({} classes stored)".format(
            selected_name, len(stored)))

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
        print("Estimated Actions ZIP payload: {:,} bytes (DEFLATE level {})".format(
            current_outer_size, OUTER_COMPRESSION_LEVEL))
    except Exception:
        if os.path.exists(temporary):
            os.remove(temporary)
        raise


if __name__ == "__main__":
    if len(sys.argv) != 2 or not sys.argv[1].endswith(".jar"):
        raise SystemExit("Usage: compress_jars.py build/libs/NMPF-<version>.jar")
    compress_jar(sys.argv[1])
