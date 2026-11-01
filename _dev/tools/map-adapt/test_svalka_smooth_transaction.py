"""Publication guards use real files and a simulated second-region failure."""
import json
import tempfile
import unittest
from pathlib import Path
from unittest.mock import patch

import svalka_smooth_transaction as t


class PublicationTests(unittest.TestCase):
    def setUp(self):
        self.temp = tempfile.TemporaryDirectory()
        self.addCleanup(self.temp.cleanup)
        self.root = Path(self.temp.name)
        self.world = self.root / "saves/projecty-world"
        self.out = self.root / "backup"
        self.names = ["r.-8.3.mca", "r.-9.3.mca"]
        for folder in (self.world / "region", self.out / "region", self.out / "staged/region"):
            folder.mkdir(parents=True)
        for name in self.names:
            (self.world / "region" / name).write_bytes(b"original"+name.encode())
            (self.out / "region" / name).write_bytes(b"original"+name.encode())
            (self.out / "staged/region" / name).write_bytes(b"smoothed"+name.encode())
        (self.world / "level.dat").write_bytes(b"preserve metadata")
        self.before = t.manifest(self.world)
        t.save(self.out / "world-before-sha256.json", self.before)
        t.save(self.out / "report.json", {
            "world": str(self.world), "applied": False,
            "original_sha256": {n: t.digest(self.out / "region" / n) for n in self.names},
            "staged_sha256": {n: t.digest(self.out / "staged/region" / n) for n in self.names}})

    def test_world_changed_after_plan_is_rejected(self):
        (self.world / "level.dat").write_bytes(b"new player session")
        changed = t.manifest(self.world)
        with self.assertRaisesRegex(AssertionError, "World changed since dry-run"):
            t.publish(self.world, self.out)
        self.assertEqual(t.manifest(self.world), changed)

    def test_second_region_failure_restores_first_and_world_hashes(self):
        original_copy = t.atomic_copy
        def fail_second(source, target):
            if source.parent == self.out / "staged/region" and source.name == self.names[1]:
                raise OSError("simulated disk failure")
            original_copy(source, target)
        with patch.object(t, "verify_regions", return_value={}), \
             patch.object(t, "atomic_copy", side_effect=fail_second):
            with self.assertRaisesRegex(OSError, "simulated disk failure"):
                t.publish(self.world, self.out)
        self.assertEqual(t.manifest(self.world), self.before)
        self.assertFalse(list((self.world / "region").glob("*.tmp")))

    def test_publish_only_changes_planned_region_files(self):
        with patch.object(t, "verify_regions", return_value={}):
            t.publish(self.world, self.out)
        report = json.loads((self.out / "report.json").read_text())
        self.assertTrue(report["applied"])
        self.assertEqual(report["regions"], 2)
        self.assertEqual((self.world / "level.dat").read_bytes(), b"preserve metadata")
        for name in self.names:
            self.assertEqual(t.digest(self.world / "region" / name),
                             t.digest(self.out / "staged/region" / name))


if __name__ == "__main__":
    unittest.main()
