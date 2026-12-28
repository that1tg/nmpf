#!/usr/bin/env python3
"""Regression tests for runtime-bundle compression and deterministic JAR ordering."""
from __future__ import annotations

import unittest
import zlib
from types import SimpleNamespace

import compress_jars as compressor


class CompressionTests(unittest.TestCase):
    def test_java8_class_headers_are_patched_to_major_51(self):
        original = bytes((0xCA, 0xFE, 0xBA, 0xBE, 0, 0, 0, 52)) + b"payload"
        patched = compressor.patch_classfile_version("a/Example.class", original)
        self.assertEqual(patched[:6], original[:6])
        self.assertEqual(patched[6:8], bytes((0, 51)))
        self.assertEqual(patched[8:], original[8:])

    def test_non_class_resources_are_unchanged(self):
        original = b"not-a-class-file"
        self.assertIs(compressor.patch_classfile_version("plugin.yml", original), original)

    def test_unsupported_class_versions_are_rejected(self):
        original = bytes((0xCA, 0xFE, 0xBA, 0xBE, 0, 0, 0, 55)) + b"payload"
        with self.assertRaisesRegex(RuntimeError, "Unsupported class-file version 55"):
            compressor.patch_classfile_version("a/Example.class", original)

    def test_compressed_entries_precede_stored_entries(self):
        names = ["a/b.class", "plugin.yml", "a/a.class", "velocity-plugin.json"]
        entries = [(SimpleNamespace(filename=name), name.encode(), b"x") for name in names]
        order = ["a/a.class", "a/b.class", "plugin.yml", "velocity-plugin.json"]
        stored = {"plugin.yml", "velocity-plugin.json"}
        ordered = compressor.order_entries(entries, order, stored)
        ordered_names = [entry[0].filename for entry in ordered]
        self.assertEqual(ordered_names, order)
        flags = [name in stored for name in ordered_names]
        self.assertEqual(flags, sorted(flags))

    def test_runtime_bundle_round_trips_and_has_manifest(self):
        originals = compressor.RUNTIME_MANIFEST_ORIGINALS
        mapping = {name: "x.C{}".format(index) for index, name in enumerate(originals)}
        classes = {}
        for index, name in enumerate(originals):
            path = mapping[name].replace(".", "/") + ".class"
            classes[path] = b"\\xca\\xfe\\xba\\xbe\\x00\\x00\\x00\\x33"
        compressed, raw_size, count = compressor.build_runtime_bundle(classes, mapping)
        raw = zlib.decompress(compressed)
        self.assertEqual(raw[:8], b"NMPFRT02")
        self.assertEqual(count, len(originals))
        self.assertEqual(raw_size, len(raw))
        self.assertGreater(len(raw), len(compressed))


if __name__ == "__main__":
    unittest.main(verbosity=2)
