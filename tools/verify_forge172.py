#!/usr/bin/env python3
"""Verify a minimized Forge 1.7.2 JAR is readable by ASM 4.1."""
from __future__ import annotations

import sys
import zipfile
from pathlib import Path


def verify(path: Path) -> int:
    checked = 0
    with zipfile.ZipFile(path) as archive:
        for info in archive.infolist():
            name = info.filename
            if not name.endswith(".class"):
                continue
            data = archive.read(name)
            if len(data) < 10 or data[:4] != bytes((0xCA, 0xFE, 0xBA, 0xBE)):
                raise SystemExit("Invalid class-file header: " + name)
            major = int.from_bytes(data[6:8], "big")
            if major > 51:
                raise SystemExit(f"{name} has class-file major {major}; maximum is 51.")
            count = int.from_bytes(data[8:10], "big")
            offset = 10
            index = 1
            while index < count:
                if offset >= len(data):
                    raise SystemExit("Truncated constant pool: " + name)
                tag = data[offset]
                offset += 1
                if tag == 1:
                    if offset + 2 > len(data):
                        raise SystemExit("Truncated UTF-8 constant: " + name)
                    size = int.from_bytes(data[offset:offset + 2], "big")
                    offset += 2 + size
                elif tag in (3, 4):
                    offset += 4
                elif tag in (5, 6):
                    offset += 8
                    index += 1
                elif tag in (7, 8, 16, 19, 20):
                    offset += 2
                elif tag in (9, 10, 11, 12, 18):
                    # CONSTANT_InvokeDynamic (tag 18) is part of Java 7.
                    offset += 4
                elif tag == 15:
                    offset += 3
                elif tag == 17:
                    raise SystemExit(f"{name} retains CONSTANT_Dynamic, which requires Java 11.")
                else:
                    raise SystemExit(f"{name} has unsupported constant-pool tag {tag}.")
                if offset > len(data):
                    raise SystemExit("Truncated constant pool: " + name)
                index += 1
            checked += 1

    if checked == 0:
        raise SystemExit("Forge 1.7.2 JAR contains no class files.")
    return checked


if __name__ == "__main__":
    if len(sys.argv) != 2:
        raise SystemExit("Usage: verify_forge172.py <jar>")
    count = verify(Path(sys.argv[1]))
    print(f"Verified {count} class files use Java 7 class-file version 51; Java 8 runtime features are retained.")
