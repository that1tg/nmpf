#!/usr/bin/env python3
"""Regression tests for nested runtime JAR compression and deterministic ordering."""
from __future__ import annotations

import io
import unittest
import zipfile
import zlib
import pathlib
import struct
import tempfile
from types import SimpleNamespace

import compress_jars as compressor
import verify_runtime_bundle as runtime_verifier


class CompressionTests(unittest.TestCase):
    def test_java8_class_headers_are_patched_to_major_51(self):
        original = bytes((0xCA, 0xFE, 0xBA, 0xBE, 0, 0, 0, 52)) + b"payload"
        patched = compressor.patch_classfile_version("a/Example.class", original)
        self.assertEqual(patched[:6], original[:6])
        self.assertEqual(patched[6:8], bytes((0, 51)))
        self.assertEqual(patched[8:], original[8:])

    def test_nested_runtime_debug_attributes_are_stripped(self):
        def utf8(value):
            encoded = value.encode("ascii")
            return b"\x01" + struct.pack(">H", len(encoded)) + encoded

        constant_pool = (
            utf8("Example")
            + b"\x07" + struct.pack(">H", 1)
            + utf8("java/lang/Object")
            + b"\x07" + struct.pack(">H", 3)
            + utf8("method")
            + utf8("()V")
            + utf8("Signature")
            + utf8("()Ljava/lang/Object;")
            + utf8("LocalVariableTable")
            + utf8("LocalVariableTypeTable")
        )
        class_file = (
            b"\xCA\xFE\xBA\xBE" + struct.pack(">HHH", 0, 51, 11)
            + constant_pool
            + struct.pack(">HHHHH", 0x0021, 2, 4, 0, 0)
            + struct.pack(">HHHHH", 1, 0x0001, 5, 6, 3)
            + struct.pack(">HIH", 7, 2, 8)
            + struct.pack(">HIH", 9, 2, 0)
            + struct.pack(">HIH", 10, 2, 0)
            + struct.pack(">H", 0)
        )
        stripped = compressor.strip_private_runtime_attributes(class_file)
        self.assertEqual(len(class_file) - len(stripped), 24)
        self.assertIn(b"Signature", stripped)  # Unused constant-pool UTF8 entries remain.
        self.assertIn(b"LocalVariableTable", stripped)
        self.assertIn(b"LocalVariableTypeTable", stripped)
        self.assertEqual(stripped[-4:], b"\x00\x00\x00\x00")

    def test_non_class_resources_are_unchanged(self):
        original = b"not-a-class-file"
        self.assertIs(compressor.patch_classfile_version("plugin.yml", original), original)

    def test_unsupported_class_versions_are_rejected(self):
        original = bytes((0xCA, 0xFE, 0xBA, 0xBE, 0, 0, 0, 55)) + b"payload"
        with self.assertRaisesRegex(RuntimeError, "Unsupported class-file version 55"):
            compressor.patch_classfile_version("a/Example.class", original)

    def test_outer_entry_order_is_deterministic_and_covers_every_entry(self):
        entries = [
            (SimpleNamespace(filename="b.class"), b"b.class", b"bbb", None, False),
            (SimpleNamespace(filename="a.class"), b"a.class", b"x", None, False),
            (SimpleNamespace(filename="c.class"), b"c.class", b"l" * 8, None, False),
        ]
        preferred = ("b.class", "a.class", "c.class")
        expected = list(preferred)
        self.assertEqual(
            [entry[0].filename for entry in compressor.order_outer_entries(entries, preferred)],
            expected,
        )
        self.assertEqual(
            [entry[0].filename for entry in compressor.order_outer_entries(list(reversed(entries)), preferred)],
            expected,
        )
        with self.assertRaisesRegex(RuntimeError, "entry set changed"):
            compressor.order_outer_entries(entries, ("b.class", "a.class"))

    def test_measured_outer_entry_order_contains_all_classes_and_resources(self):
        self.assertEqual(
            set(compressor.OUTER_ENTRY_ORDER_ORIGINALS),
            set(compressor.OUTER_CLASS_ORIGINALS) | set(compressor.RESOURCE_ORDER),
        )
        self.assertEqual(len(compressor.OUTER_ENTRY_ORDER_ORIGINALS),
                         len(set(compressor.OUTER_ENTRY_ORDER_ORIGINALS)))

    def test_unmapped_loader_class_uses_its_original_outer_path(self):
        name = "io.github.that1tg.nmpf.platform.forge.ForgeGuiFactory"
        mapping = {
            original: "a/" + str(index)
            for index, original in enumerate(compressor.OUTER_CLASS_ORIGINALS)
            if original != name
        }
        self.assertEqual(
            compressor.mapped_class_path(name, mapping),
            name.replace(".", "/") + ".class"
        )
        self.assertIn(name, compressor.OUTER_CLASS_ORIGINALS)
        self.assertIn(name, compressor.STORED_CLASS_ORIGINALS)

    def test_selected_outer_classes_are_stored(self):
        unmapped = "io.github.that1tg.nmpf.platform.forge.ForgeGuiFactory"
        mapping = {
            name: "a/" + str(index)
            for index, name in enumerate(compressor.OUTER_CLASS_ORIGINALS)
            if name != unmapped
        }
        stored = compressor.stored_entry_names(mapping)
        expected_classes = {
            compressor.mapped_class_path(name, mapping)
            for name in compressor.STORED_CLASS_ORIGINALS
        }
        self.assertEqual(len(compressor.STORED_CLASS_ORIGINALS), 11)
        self.assertTrue(set(compressor.STORED_CLASS_ORIGINALS).issubset(
            set(compressor.OUTER_CLASS_ORIGINALS)))
        self.assertIn(unmapped, compressor.STORED_CLASS_ORIGINALS)
        self.assertNotIn(
            "io.github.that1tg.nmpf.bootstrap.NmpfBootstrap",
            compressor.STORED_CLASS_ORIGINALS
        )
        self.assertTrue(expected_classes.issubset(stored))
        self.assertTrue(compressor.STORED_RESOURCE_ENTRIES.issubset(stored))

    def test_runtime_bundle_verifier_accepts_adapted_class_names(self):
        with tempfile.TemporaryDirectory() as directory:
            root = pathlib.Path(directory)
            mapping = {
                original: "packed.C{}".format(index)
                for index, original in enumerate(runtime_verifier.MANIFEST_ORIGINALS)
            }
            mapping[runtime_verifier.BOOTSTRAP_ORIGINAL] = "outer.Bootstrap"

            references = " ".join(mapping.values()).encode("utf-8")
            class_header = bytes((0xCA, 0xFE, 0xBA, 0xBE, 0, 0, 0, 51))
            nested = io.BytesIO()
            with zipfile.ZipFile(nested, "w", compression=zipfile.ZIP_STORED) as archive:
                for original in runtime_verifier.MANIFEST_ORIGINALS:
                    name = mapping[original].replace(".", "/") + ".class"
                    archive.writestr(name, class_header + b"nested" + references)
                for index in range(6):
                    archive.writestr("extra/C{}.class".format(index), class_header + b"extra")

            jar_path = root / "universal.jar"
            with zipfile.ZipFile(jar_path, "w", compression=zipfile.ZIP_STORED) as archive:
                archive.writestr(runtime_verifier.RESOURCE, zlib.compress(nested.getvalue()))
                bootstrap_path = mapping[runtime_verifier.BOOTSTRAP_ORIGINAL].replace(".", "/") + ".class"
                archive.writestr(bootstrap_path, class_header + b"bootstrap" + references)

            mapping_path = root / "mapping.txt"
            mapping_path.write_text(
                "".join("{} -> {}:\n".format(original, mapped)
                        for original, mapped in mapping.items()),
                encoding="utf-8"
            )
            count = runtime_verifier.verify(jar_path, mapping_path, root / "extracted")
            self.assertGreaterEqual(count, 10)

    def test_size_critical_outer_entry_order_is_stable(self):
        self.assertEqual(
            compressor.OUTER_CLASS_ORIGINALS,
            (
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
            ),
        )
        self.assertEqual(
            compressor.RESOURCE_ORDER,
            (
                compressor.RUNTIME_RESOURCE,
                "velocity-plugin.json",
                "META-INF/sponge_plugins.json",
                "mcmod.info",
                "fabric.mod.json",
                "META-INF/neoforge.mods.toml",
                "plugin.yml",
                "META-INF/mods.toml",
                "bungee.yml",
            ),
        )

    def test_nested_runtime_jar_round_trips_and_has_manifest(self):
        originals = compressor.RUNTIME_MANIFEST_ORIGINALS
        mapping = {name: name.replace(".", "/") for name in originals}
        classes = {}
        for index, name in enumerate(originals):
            path = mapping[name] + ".class"
            classes[path] = b"\xca\xfe\xba\xbe\x00\x00\x00\x33" + bytes((65 + index,)) * (index * 13)
        compressed, raw_size, count = compressor.build_runtime_bundle(classes, mapping)
        raw = zlib.decompress(compressed)
        self.assertEqual(raw_size, len(raw))
        self.assertGreater(len(raw), len(compressed))
        with zipfile.ZipFile(io.BytesIO(raw)) as jar:
            self.assertEqual(
                jar.namelist(),
                sorted(classes, key=lambda name: (-len(classes[name]), name))
            )
            self.assertEqual(set(jar.namelist()), set(classes))
            self.assertEqual(count, len(originals))
            for name in originals:
                self.assertIn(mapping[name] + ".class", jar.namelist())




if __name__ == "__main__":
    unittest.main(verbosity=2)
