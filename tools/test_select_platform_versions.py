#!/usr/bin/env python3
"""Unit tests for the live platform release-selection rules."""
from __future__ import annotations

import unittest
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
