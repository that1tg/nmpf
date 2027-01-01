#!/usr/bin/env python3
"""Regression tests for deterministic universal-JAR compression ordering."""
from __future__ import annotations

import unittest
from types import SimpleNamespace

import compress_jars as compressor


class CompressionOrderingTests(unittest.TestCase):
    def test_stored_entries_follow_compressed_entries(self):
        entries = [
            (SimpleNamespace(filename="a/e.class"), b"a/e.class", b"x" * 5),
            (SimpleNamespace(filename="a/f.class"), b"a/f.class", b"x" * 3),
            (SimpleNamespace(filename="a/b.class"), b"a/b.class", b"x" * 20),
            (SimpleNamespace(filename="plugin.yml"), b"plugin.yml", b"x" * 2),
            (SimpleNamespace(filename="a/c.class"), b"a/c.class", b"x" * 10),
            (SimpleNamespace(filename="a/g.class"), b"a/g.class", b"x" * 30),
        ]

        ordered = compressor.order_entries(entries)

        self.assertEqual(
            [entry[0].filename for entry in ordered],
            ["a/b.class", "a/c.class", "a/g.class", "a/e.class", "a/f.class", "plugin.yml"],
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
        self.assertEqual([entry[0].filename for entry in ordered], ["a/b.class", "a/c.class"])


if __name__ == "__main__":
    unittest.main(verbosity=2)
