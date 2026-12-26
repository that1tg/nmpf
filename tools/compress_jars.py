#!/usr/bin/env python3
"""Recompress the single universal NMPF JAR with Zopfli DEFLATE."""
import binascii
import os
import struct
import sys
import tempfile
import zopfli.zlib
import zipfile
import zlib

ITERATIONS = 1000
STORE_CLASS_MAX = 2500


def dos_timestamp(info):
    year, month, day, hour, minute, second = info.date_time
    year = min(max(year, 1980), 2107)
    return ((hour << 11) | (minute << 5) | (second // 2),
            ((year - 1980) << 9) | (month << 5) | day)


def compress_jar(path):
    original_size = os.path.getsize(path)
    fd, temporary = tempfile.mkstemp(prefix=".nmpf-", suffix=".jar", dir=os.path.dirname(path) or ".")
    os.close(fd)
    entries = []
    try:
        with zipfile.ZipFile(path, "r") as source, open(temporary, "wb") as output:
            for info in source.infolist():
                if info.is_dir() or info.filename == 'META-INF/MANIFEST.MF':
                    continue
                name = info.filename.encode("utf-8")
                data = source.read(info.filename)
                stored = info.filename.endswith(".class") and len(data) <= STORE_CLASS_MAX
                if stored:
                    method = 0
                    compressed = data
                else:
                    method = 8
                    wrapped = zopfli.zlib.compress(data, numiterations=ITERATIONS, blocksplitting=True)
                    compressed = wrapped[2:-4]
                    if zlib.decompress(compressed, -15) != data:
                        raise RuntimeError("Compression verification failed: " + info.filename)
                crc = binascii.crc32(data) & 0xFFFFFFFF
                dos_time, dos_date = dos_timestamp(info)
                flags = 0x800 if any(byte >= 128 for byte in name) else 0
                offset = output.tell()
                output.write(struct.pack("<IHHHHHIIIHH", 0x04034B50, 20, flags, method,
                    dos_time, dos_date, crc, len(compressed), len(data), len(name), 0))
                output.write(name)
                output.write(compressed)
                entries.append((name, info, crc, len(compressed), len(data),
                                dos_time, dos_date, flags, offset, method))
            central_offset = output.tell()
            for name, info, crc, compressed_size, size, dos_time, dos_date, flags, offset, method in entries:
                version = (info.create_system << 8) | 20
                output.write(struct.pack("<IHHHHHHIIIHHHHHII", 0x02014B50, version, 20,
                    flags, method, dos_time, dos_date, crc, compressed_size, size, len(name),
                    0, len(info.comment), 0, info.internal_attr, info.external_attr, offset))
                output.write(name)
                output.write(info.comment)
            central_size = output.tell() - central_offset
            if len(entries) > 0xFFFF or central_offset > 0xFFFFFFFF or central_size > 0xFFFFFFFF:
                raise RuntimeError("JAR exceeds classic ZIP limits: " + path)
            output.write(struct.pack("<IHHHHIIH", 0x06054B50, 0, 0, len(entries),
                len(entries), central_size, central_offset, 0))
        with zipfile.ZipFile(temporary, "r") as check:
            bad = check.testzip()
            if bad:
                raise RuntimeError("Corrupt JAR entry: " + bad)
            for name in check.namelist():
                check.read(name)
        os.replace(temporary, path)
        new_size = os.path.getsize(path)
        print("{}: {:,} -> {:,} bytes ({:.1f}% smaller)".format(
            path, original_size, new_size, (original_size - new_size) * 100 / original_size))
    except Exception:
        if os.path.exists(temporary):
            os.remove(temporary)
        raise


if __name__ == "__main__":
    if len(sys.argv) != 2 or not sys.argv[1].endswith(".jar"):
        raise SystemExit("Usage: compress_jars.py build/libs/NMPF-<version>.jar")
    compress_jar(sys.argv[1])
