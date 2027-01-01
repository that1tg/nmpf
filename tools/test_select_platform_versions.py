#!/usr/bin/env python3
"""Unit tests for the live platform release-selection rules."""
from __future__ import annotations

import io
import unittest
from urllib.error import HTTPError
from unittest.mock import patch

import select_platform_versions as selector


class FixedRandom:
    """Deterministic stand-in for SystemRandom in unit tests."""

    def __init__(self) -> None:
        self.population = None
        self.sample_size = None

    def sample(self, population, count):
        self.population = list(population)
        self.sample_size = count
        return list(population[:count])


def release_records():
    return [
        {"identity": f"release-{number}", "version": f"1.{number}", "image": "test-image"}
        for number in range(1, 6)
    ]


class SelectPlatformTests(unittest.TestCase):
    def test_fetch_bytes_retries_transient_upstream_http_errors(self):
        error = HTTPError(
            "https://metadata.example.invalid/releases.json",
            522,
            "Origin Connection Time-out",
            None,
            None,
        )
        with patch.object(
            selector,
            "urlopen",
            side_effect=[error, io.BytesIO(b'{"ok": true}')],
        ) as open_url, patch.object(selector.time, "sleep") as sleep:
            self.assertEqual(
                selector.fetch_bytes("https://metadata.example.invalid/releases.json"),
                b'{"ok": true}',
            )
        self.assertEqual(open_url.call_count, 2)
        sleep.assert_called_once_with(1.0)

    def test_integration_display_names_show_only_relevant_versions(self):
        cases = [
            ({"type": "VELOCITY", "version": "3.4.0"}, "Server: Velocity, 3.4.0"),
            ({"type": "BUNGEECORD", "version": "821"}, "Server: BungeeCord, 821"),
            ({"type": "PAPER", "version": "1.20.4"}, "Server: Paper, 1.20.4"),
            ({"type": "FABRIC", "version": "26.4.1",
              "fabric_loader_version": "0.20.1"}, "Server: Fabric, 26.4.1, 0.20.1"),
            ({"type": "FORGE", "version": "1.8.9",
              "forge_version": "11.15.1.2318"}, "Server: Forge, 1.8.9, 11.15.1.2318"),
            ({"type": "QUILT", "version": "1.21.1",
              "quilt_loader_version": "0.29.2"}, "Server: Quilt, 1.21.1, 0.29.2"),
            ({"type": "NEOFORGE", "version": "1.21.1",
              "neoforge_version": "21.1.207"}, "Server: NeoForge, 1.21.1, 21.1.207"),
            ({"type": "SPONGECUSTOM", "version": "1.21.10"},
             "Server: Sponge, 1.21.10"),
        ]
        for row, expected in cases:
            with self.subTest(row=row):
                self.assertEqual(selector.integration_display_name(row), expected)

    def test_client_display_names_include_platform_game_and_loader(self):
        cases = [
            ({"type": "FABRIC", "version": "26.4-snapshot-10", "fabric_loader_version": "0.20.2"}, "Client: Fabric, 26.4-snapshot-10, 0.20.2"),
            ({"type": "QUILT", "version": "1.21.1", "quilt_loader_version": "0.29.2"}, "Client: Quilt, 1.21.1, 0.29.2"),
            ({"type": "FORGE", "version": "1.8.9", "forge_version": "11.15.1.2318"}, "Client: Forge, 1.8.9, 11.15.1.2318"),
            ({"type": "NEOFORGE", "version": "1.21.1", "neoforge_version": "21.1.207"}, "Client: NeoForge, 1.21.1, 21.1.207"),
        ]
        for row, expected in cases:
            with self.subTest(row=row):
                self.assertEqual(selector.client_display_name(row), expected)

    def test_selected_matrix_rows_include_display_name(self):
        records = release_records()
        with patch.object(
            selector.random, "SystemRandom", return_value=FixedRandom()
        ):
            rows = selector.select_platform(
                "fabric",
                "FABRIC",
                [
                    {**record, "fabric_loader_version": "0.20.1"}
                    for record in records
                ],
                directory="mods",
            )
        self.assertEqual(rows[0]["display_name"], "Server: Fabric, 1.2, 0.20.1")

    def test_future_minecraft_version_families_are_not_rejected(self):
        self.assertEqual(
            selector.java_image("27.1"),
            "itzg/minecraft-server:java25",
        )
        self.assertEqual(
            selector.java_image("26.4-snapshot-10"),
            "itzg/minecraft-server:java25",
        )
        self.assertTrue(selector.version_at_least("27.1", "1.7.10"))

    def test_legacy_forge_uses_java8_with_nashorn(self):
        for version in ("1.13.2", "1.14.4", "1.15.2", "1.16.5"):
            with self.subTest(version=version):
                self.assertEqual(
                    selector.forge_runtime_image(version),
                    "itzg/minecraft-server:java8",
                )

    def test_forge_versions_include_every_generation_from_172_onward(self):
        promotions = {
            "1.7.2-recommended": "10.12.2.1161",
            "1.7.2-latest": "10.12.2.1161",
            "1.7.10-recommended": "10.13.4.1558",
            "1.7.10-latest": "10.13.4.1614",
            "1.8.9-recommended": "11.15.1.2318",
            "1.9.4-recommended": "12.17.0.2318",
            "1.10.2-recommended": "12.18.3.2511",
            "1.11.2-recommended": "13.20.1.2588",
            "1.12.2-recommended": "14.23.5.2860",
            "1.13.2-recommended": "25.0.223",
            "1.13.2-latest": "25.0.223",
        }
        maven_versions = [
            "1.7.2-10.12.2.1161-mc172",
            "1.7.10-10.13.4.1558-1.7.10",
            "1.7.10-10.13.4.1614-1.7.10",
            "1.8.9-11.15.1.2318-1.8.9",
            "1.9.4-12.17.0.2318",
            "1.10.2-12.18.3.2511",
            "1.11.2-13.20.1.2588",
            "1.12.2-14.23.5.2860",
            "1.13.2-25.0.223",
        ]
        metadata_xml = (
            "<metadata><versioning><versions>"
            + "".join(f"<version>{value}</version>" for value in maven_versions)
            + "</versions></versioning></metadata>"
        ).encode()
        with patch.object(
            selector,
            "fetch_json",
            return_value={"promos": promotions},
        ), patch.object(selector, "fetch_bytes", return_value=metadata_xml):
            recommended, latest, snapshot = selector.forge_versions()

        versions = [record["version"] for record in recommended]
        for version in ("1.7.2", "1.7.10", "1.8.9", "1.9.4",
                        "1.10.2", "1.11.2", "1.12.2", "1.13.2"):
            self.assertIn(version, versions)
        self.assertEqual(versions[0], "1.7.2")
        self.assertEqual(
            next(record for record in recommended if record["version"] == "1.7.2")["forge_maven_version"],
            "1.7.2-10.12.2.1161-mc172",
        )
        self.assertEqual(
            next(record for record in recommended if record["version"] == "1.8.9")["forge_maven_version"],
            "1.8.9-11.15.1.2318-1.8.9",
        )
        self.assertEqual(latest["version"], "1.13.2")
        self.assertIsNone(snapshot)
        self.assertEqual(
            next(record for record in recommended if record["version"] == "1.7.10")["image"],
            "itzg/minecraft-server:java8",
        )

    def test_forge_runtime_tracks_minecraft_java_baseline(self):
        self.assertEqual(
            selector.forge_runtime_image("1.17.1"),
            "itzg/minecraft-server:java16",
        )

    def test_spigot_117_builds_with_java16_but_runs_with_java17(self):
        self.assertEqual(selector.spigot_build_java("1.17"), "16")
        self.assertEqual(selector.spigot_build_java("1.17.1"), "16")
        self.assertEqual(selector.java_image("1.17"), "itzg/minecraft-server:java16")
        self.assertEqual(selector.java_image("1.18"), "itzg/minecraft-server:java17")

    def test_spigot_build_java_matches_runtime_baseline_for_other_versions(self):
        self.assertEqual(selector.spigot_build_java("1.16.5"), "8")
        self.assertEqual(selector.spigot_build_java("1.18.2"), "17")
        self.assertEqual(selector.spigot_build_java("1.20.6"), "21")
        self.assertEqual(selector.spigot_build_java("1.21.1"), "21")

    def test_two_random_recommended_plus_latest_earliest_and_snapshot(self):
        records = release_records()
        snapshot = {"identity": "snapshot-newest", "version": "26.4-snapshot-10"}
        fake_random = FixedRandom()

        with patch.object(selector.random, "SystemRandom", return_value=fake_random):
            rows = selector.select_platform(
                "paper",
                "PAPER",
                records,
                snapshot=snapshot,
                directory="plugins",
            )

        self.assertEqual(
            [row["selection"] for row in rows],
            [
                "recommended-random-1",
                "recommended-random-2",
                "latest",
                "earliest",
                "newest-snapshot",
            ],
        )
        self.assertEqual([row["version"] for row in rows[:2]], ["1.2", "1.3"])
        self.assertEqual(rows[2]["version"], "1.5")
        self.assertEqual(rows[3]["version"], "1.1")
        self.assertEqual(rows[4]["version"], "26.4-snapshot-10")
        self.assertEqual(fake_random.sample_size, 2)
        self.assertEqual(
            [row["identity"] for row in fake_random.population],
            ["release-2", "release-3", "release-4"],
        )
        identities = [row["server"] for row in rows]
        self.assertEqual(len(identities), len(set(identities)))

    def test_forge_generation_pins_include_189_and_oldest_intermediate(self):
        releases = [
            {"version": "1.8", "forge_version": "11.14.4.1563"},
            {"version": "1.8.9", "forge_version": "11.15.1.2318"},
            {"version": "1.12.2", "forge_version": "14.23.5.2860"},
            {"version": "1.13.2", "forge_version": "25.0.223"},
        ]
        pins = selector.forge_generation_pins(releases)
        self.assertEqual(
            [(role, record["version"]) for role, record in pins],
            [("generation-1.8-1.12", "1.8"), ("generation-1.8.9", "1.8.9")],
        )

    def test_pinned_generation_release_is_reserved_from_random_slots(self):
        records = release_records()
        pinned = records[2]
        fake_random = FixedRandom()
        with patch.object(selector.random, "SystemRandom", return_value=fake_random):
            rows = selector.select_platform(
                "forge",
                "FORGE",
                records,
                pinned=[("generation-1.8-1.12", pinned)],
                directory="mods",
            )

        self.assertEqual(rows[2]["selection"], "latest")
        self.assertEqual(rows[3]["selection"], "earliest")
        self.assertEqual(rows[4]["selection"], "generation-1.8-1.12")
        self.assertEqual(rows[4]["version"], pinned["version"])
        self.assertNotIn(pinned["version"], [row["version"] for row in rows[:2]])

    def test_omits_snapshot_when_platform_has_none(self):
        records = release_records()
        with patch.object(
            selector.random,
            "SystemRandom",
            return_value=FixedRandom(),
        ):
            rows = selector.select_platform(
                "paper",
                "PAPER",
                records,
                directory="plugins",
            )

        self.assertEqual(len(rows), 4)
        self.assertNotIn("newest-snapshot", [row["selection"] for row in rows])

    def test_random_slots_never_reuse_latest_or_earliest(self):
        records = release_records()
        with patch.object(
            selector.random,
            "SystemRandom",
            return_value=FixedRandom(),
        ):
            rows = selector.select_platform(
                "paper",
                "PAPER",
                records,
                directory="plugins",
            )

        identity_key = lambda row: row["server"].rsplit(
            "-" + selector.slug(row["selection"]), 1
        )[0]
        random_identities = {identity_key(row) for row in rows[:2]}
        endpoint_identities = {identity_key(row) for row in rows[2:4]}
        self.assertTrue(random_identities.isdisjoint(endpoint_identities))

    def test_fails_instead_of_silently_duplicating_when_pool_is_too_small(self):
        records = release_records()[:3]
        with self.assertRaisesRegex(RuntimeError, "two separate random"):
            selector.select_platform(
                "paper",
                "PAPER",
                records,
                directory="plugins",
            )

    def test_quilt_uses_only_loader_game_pairs_with_server_profiles(self):
        base = "https://meta.quiltmc.org/v3"
        stable_games = [f"1.20.{minor}" for minor in range(1, 7)]
        games = [
            *({"version": version, "stable": True} for version in stable_games),
            {"version": "26.4-snapshot-10", "stable": False},
            {"version": "26.4-snapshot-9", "stable": False},
        ]

        def fake_fetch_json(url):
            if url == f"{base}/versions/game":
                return games
            prefix = f"{base}/versions/loader/"
            if not url.startswith(prefix):
                raise AssertionError(f"Unexpected metadata URL: {url}")
            parts = url[len(prefix):].split("/")
            if len(parts) == 1:
                if parts[0] == "1.20.5":
                    return [
                        {"loader": {"version": "0.30.2"}},
                        {"loader": {"version": "0.30.1"}},
                    ]
                return [{"loader": {"version": "0.30.2"}}]
            if len(parts) == 4 and parts[2:] == ["server", "json"]:
                game_version, loader_version = parts[:2]
                if game_version in {"1.20.6", "26.4-snapshot-10"}:
                    raise RuntimeError(f"No server profile for {game_version}")
                if game_version == "1.20.5" and loader_version == "0.30.2":
                    raise RuntimeError("Newest loader has no server profile")
                return {
                    "inheritsFrom": game_version,
                    "mainClass": "org.quiltmc.loader.impl.launch.knot.KnotServer",
                }
            raise AssertionError(f"Unexpected Quilt metadata path: {url}")

        with patch.object(selector, "fetch_json", side_effect=fake_fetch_json):
            records, snapshot = selector.fabric_or_quilt_versions("quilt")

        versions = {record["version"]: record for record in records}
        self.assertNotIn("1.20.6", versions)
        self.assertEqual(versions["1.20.5"]["quilt_loader_version"], "0.30.1")
        self.assertEqual(snapshot["version"], "26.4-snapshot-9")
        self.assertEqual(snapshot["quilt_loader_version"], "0.30.2")

    def test_selected_server_java_images_follow_mojang_metadata(self):
        manifest_url = "https://piston-meta.mojang.com/mc/game/version_manifest_v2.json"
        metadata_urls = {
            "1.14.4": "https://example.test/1.14.4.json",
            "1.16.4": "https://example.test/1.16.4.json",
            "1.17.1": "https://example.test/1.17.1.json",
            "1.20.4": "https://example.test/1.20.4.json",
            "1.20.6": "https://example.test/1.20.6.json",
        }

        def fake_fetch_json(url):
            if url == manifest_url:
                return {"versions": [
                    {"id": version, "url": metadata_url}
                    for version, metadata_url in metadata_urls.items()
                ]}
            if url == metadata_urls["1.14.4"]:
                return {"javaVersion": {"majorVersion": 8}}
            if url == metadata_urls["1.16.4"]:
                return {"javaVersion": {"majorVersion": 8}}
            if url == metadata_urls["1.17.1"]:
                return {"javaVersion": {"majorVersion": 16}}
            if url == metadata_urls["1.20.4"]:
                return {"javaVersion": {"majorVersion": 17}}
            if url == metadata_urls["1.20.6"]:
                return {"javaVersion": {"majorVersion": 21}}
            raise AssertionError(f"Unexpected metadata URL: {url}")

        matrix = [
            {"type": "QUILT", "version": "1.14.4", "image": "itzg/minecraft-server:java8"},
            {"type": "QUILT", "version": "1.17.1", "image": "itzg/minecraft-server:java16"},
            {"type": "FORGE", "version": "1.16.4", "image": "itzg/minecraft-server:java8"},
            {"type": "PURPUR", "version": "1.17.1", "image": "old"},
            {"type": "PAPER", "version": "1.20.4", "image": "old"},
            {"type": "FORGE", "version": "1.20.6", "image": "old"},
            {"type": "VELOCITY", "version": "3.4.0", "image": "itzg/mc-proxy:java21"},
        ]
        with patch.object(selector, "fetch_json", side_effect=fake_fetch_json):
            selector.apply_minecraft_java_metadata(matrix)

        self.assertEqual(matrix[0]["image"], "itzg/minecraft-server:java17")
        self.assertEqual(matrix[1]["image"], "itzg/minecraft-server:java17")
        self.assertEqual(matrix[2]["image"], "itzg/minecraft-server:java11")
        self.assertEqual(matrix[3]["image"], "itzg/minecraft-server:java16")
        self.assertEqual(matrix[4]["image"], "itzg/minecraft-server:java17")
        self.assertEqual(matrix[5]["image"], "itzg/minecraft-server:java21")
        self.assertEqual(matrix[6]["image"], "itzg/mc-proxy:java21")

    def test_bungeecord_earliest_build_supports_bungee_yml_descriptor(self):
        release = {
            "tag_name": "build/b2119",
            "draft": False,
            "prerelease": False,
            "published_at": "2026-12-17T16:38:00Z",
            "assets": [{
                "name": "BungeeCord.jar",
                "browser_download_url": "https://github.com/SpigotMC/BungeeCord/releases/download/build/b2119/BungeeCord.jar",
            }],
        }
        with patch.object(selector, "fetch_json", return_value=[release]):
            records, snapshot = selector.bungee_records()

        self.assertEqual(records[0]["version"], "821")
        self.assertEqual(records[0]["identity"], "build-821")
        self.assertEqual(
            records[0]["bungee_commit"],
            "4c5689d10e5c3b54bf253a646f4e4963bf3986fe",
        )
        self.assertNotIn("server_url", records[0])
        self.assertEqual(records[0]["image"], "itzg/mc-proxy:java17")
        self.assertEqual(records[-1]["version"], "2119")
        self.assertIsNone(snapshot)

    def test_purpur_uses_official_build_metadata_and_download_url(self):
        base = "https://api.purpurmc.org/v2/purpur"

        def fake_fetch_json(url):
            if url == base:
                return {"versions": ["1.20.1", "1.20.2", "1.20.3", "1.20.4", "invalid"]}
            if url.startswith(base + "/"):
                return {"builds": {"all": [1, 2, 7]}}
            raise AssertionError(f"Unexpected Purpur metadata URL: {url}")

        with patch.object(selector, "fetch_json", side_effect=fake_fetch_json):
            records, snapshot = selector.purpur_versions()

        self.assertEqual([row["version"] for row in records], [
            "1.20.1", "1.20.2", "1.20.3", "1.20.4"
        ])
        self.assertEqual(records[-1]["build_id"], "7")
        self.assertEqual(
            records[-1]["server_url"],
            base + "/1.20.4/7/download",
        )
        self.assertIsNone(snapshot)

    def test_external_latest_release_does_not_reduce_random_recommended_pool(self):
        records = release_records()[:3]
        external_latest = {
            "identity": "latest-release",
            "version": "1.6",
            "image": "test-image",
        }
        with patch.object(
            selector.random,
            "SystemRandom",
            return_value=FixedRandom(),
        ):
            rows = selector.select_platform(
                "forge",
                "FORGE",
                records,
                latest=external_latest,
                directory="mods",
            )

        self.assertEqual([row["version"] for row in rows[:2]], ["1.2", "1.3"])
        self.assertEqual(rows[2]["version"], "1.6")
        self.assertEqual(rows[3]["version"], "1.1")


if __name__ == "__main__":
    unittest.main(verbosity=2)
