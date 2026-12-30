#!/usr/bin/env python3
"""Regression tests for legacy and split-format Forge installer archives."""
from __future__ import annotations

import json
from pathlib import Path
import tempfile
import unittest
import zipfile

from forge_installer import read_forge_client_profile


class ForgeInstallerProfileTests(unittest.TestCase):
    def make_installer(self, entries: dict[str, dict]) -> Path:
        temp_dir = tempfile.TemporaryDirectory()
        self.addCleanup(temp_dir.cleanup)
        path = Path(temp_dir.name) / "forge-installer.jar"
        with zipfile.ZipFile(path, "w", compression=zipfile.ZIP_DEFLATED) as archive:
            for name, value in entries.items():
                archive.writestr(name, json.dumps(value))
        return path

    def test_legacy_version_info_format(self):
        path = self.make_installer({
            "install_profile.json": {
                "profile": "Forge",
                "versionInfo": {
                    "id": "1.12.2-forge-14.23.5.2847",
                    "inheritsFrom": "1.12.2",
                    "mainClass": "net.minecraft.launchwrapper.Launch",
                },
            },
        })
        profile_id, metadata, schema = read_forge_client_profile(
            path, "1.12.2", "14.23.5.2847"
        )
        self.assertEqual(profile_id, "1.12.2-forge-14.23.5.2847")
        self.assertEqual(schema, "legacy-versionInfo")
        self.assertEqual(metadata["inheritsFrom"], "1.12.2")

    def test_split_version_json_format_with_leading_slash_path(self):
        path = self.make_installer({
            "install_profile.json": {
                "profile": "Forge",
                "version": "1.21.1-forge-52.1.24",
                "minecraft": "1.21.1",
                "json": "/version.json",
                "processors": [],
            },
            "version.json": {
                "id": "1.21.1-forge-52.1.24",
                "inheritsFrom": "1.21.1",
                "mainClass": "cpw.mods.bootstraplauncher.BootstrapLauncher",
            },
        })
        profile_id, metadata, schema = read_forge_client_profile(
            path, "1.21.1", "52.1.24"
        )
        self.assertEqual(profile_id, "1.21.1-forge-52.1.24")
        self.assertEqual(schema, "split-version.json")
        self.assertEqual(metadata["inheritsFrom"], "1.21.1")

    def test_split_format_uses_custom_referenced_json_path(self):
        path = self.make_installer({
            "install_profile.json": {
                "version": "26.4.1-forge-68.0.4",
                "minecraft": "26.4.1",
                "json": "data/client-version.json",
            },
            "data/client-version.json": {
                "id": "26.4.1-forge-68.0.4",
                "inheritsFrom": "26.4.1",
            },
        })
        profile_id, _, schema = read_forge_client_profile(
            path, "26.4.1", "68.0.4"
        )
        self.assertEqual(profile_id, "26.4.1-forge-68.0.4")
        self.assertEqual(schema, "split-data/client-version.json")

    def test_rejects_wrong_game_version(self):
        path = self.make_installer({
            "install_profile.json": {
                "version": "1.21.1-forge-52.1.24",
                "minecraft": "1.21.1",
                "json": "/version.json",
            },
            "version.json": {
                "id": "1.21.1-forge-52.1.24",
                "inheritsFrom": "1.21.1",
            },
        })
        with self.assertRaisesRegex(RuntimeError, "targets Minecraft"):
            read_forge_client_profile(path, "1.21.2", "52.1.24")

    def test_rejects_wrong_loader_version(self):
        path = self.make_installer({
            "install_profile.json": {
                "version": "1.21.1-forge-52.1.24",
                "minecraft": "1.21.1",
                "json": "/version.json",
            },
            "version.json": {
                "id": "1.21.1-forge-52.1.24",
                "inheritsFrom": "1.21.1",
            },
        })
        with self.assertRaisesRegex(RuntimeError, "does not identify loader"):
            read_forge_client_profile(path, "1.21.1", "52.2.0")

    def test_rejects_path_traversal_in_json_reference(self):
        path = self.make_installer({
            "install_profile.json": {
                "version": "1.21.1-forge-52.1.24",
                "minecraft": "1.21.1",
                "json": "../version.json",
            },
        })
        with self.assertRaisesRegex(RuntimeError, "unsafe client metadata path"):
            read_forge_client_profile(path, "1.21.1", "52.1.24")


if __name__ == "__main__":
    unittest.main(verbosity=2)
