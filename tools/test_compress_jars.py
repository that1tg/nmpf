#!/usr/bin/env python3
"""Regression tests for deterministic universal-JAR compression ordering."""
from __future__ import annotations

import unittest
from types import SimpleNamespace

import compress_jars as compressor


class CompressionOrderingTests(unittest.TestCase):
    def test_java8_class_headers_are_patched_to_major_51(self):
        original = bytes((0xCA, 0xFE, 0xBA, 0xBE, 0, 0, 0, 52)) + b"payload"
        patched = compressor.patch_classfile_version("a/Example.class", original)
        self.assertEqual(patched[:6], original[:6])
        self.assertEqual(patched[6:8], bytes((0, 51)))
        self.assertEqual(patched[8:], original[8:])

    def test_non_class_resources_are_unchanged(self):
        original = b"not-a-class-file"
        self.assertIs(
            compressor.patch_classfile_version("plugin.yml", original),
            original,
        )

    def test_unsupported_class_versions_are_rejected(self):
        original = bytes((0xCA, 0xFE, 0xBA, 0xBE, 0, 0, 0, 55)) + b"payload"
        with self.assertRaisesRegex(RuntimeError, "Unsupported class-file version 55"):
            compressor.patch_classfile_version("a/Example.class", original)

    def test_stored_entries_follow_compressed_entries(self):
        entries = [
            (SimpleNamespace(filename="a/e.class"), b"a/e.class", b"x" * 5),
            (SimpleNamespace(filename="a/f.class"), b"a/f.class", b"x" * 3),
            (SimpleNamespace(filename="a/b.class"), b"a/b.class", b"x" * 20),
            (SimpleNamespace(filename="velocity-plugin.json"), b"velocity-plugin.json", b"x" * 2),
            (SimpleNamespace(filename="a/c.class"), b"a/c.class", b"x" * 10),
            (SimpleNamespace(filename="a/g.class"), b"a/g.class", b"x" * 30),
            (SimpleNamespace(filename="a/j.class"), b"a/j.class", b"x" * 6),
            (SimpleNamespace(filename="a/q.class"), b"a/q.class", b"x" * 7),
            (SimpleNamespace(filename="plugin.yml"), b"plugin.yml", b"x" * 4),
            (SimpleNamespace(filename="bungee.yml"), b"bungee.yml", b"x" * 4),
        ]

        ordered = compressor.order_entries(entries)

        self.assertEqual(
            [entry[0].filename for entry in ordered],
            ["a/c.class", "a/b.class", "a/j.class", "a/g.class", "a/q.class", "velocity-plugin.json", "plugin.yml", "bungee.yml", "a/e.class", "a/f.class"],
        )
        stored_flags = [
            entry[0].filename in compressor.STORED_ENTRIES
            for entry in ordered
        ]
        self.assertEqual(stored_flags, sorted(stored_flags))

    def test_ordering_is_stable_for_equal_size_entries(self):
        entries = [
            (SimpleNamespace(filename="a/b.class"), b"a/b.class", b"x" * 4),
            (SimpleNamespace(filename="a/c.class"), b"a/c.class", b"x" * 4),
        ]
        ordered = compressor.order_entries(entries)
        self.assertEqual([entry[0].filename for entry in ordered], ["a/c.class", "a/b.class"])


if __name__ == "__main__":
    unittest.main(verbosity=2)
