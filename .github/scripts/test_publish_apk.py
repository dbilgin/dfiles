import hashlib
import json
from pathlib import Path
from tempfile import TemporaryDirectory
import unittest
from unittest.mock import patch

import publish_apk as ci


class ReleaseTests(unittest.TestCase):
    def setUp(self):
        tmp = TemporaryDirectory()
        self.addCleanup(tmp.cleanup)
        self.apk = Path(tmp.name) / "app-release.apk"
        self.apk.write_bytes(b"signed")
        self.releases = [
            dict(id=1, tag_name="old", draft=False, published_at="2026-01-01"),
            dict(id=3, tag_name="draft", draft=True, published_at=None),
            dict(id=2, tag_name="new", draft=False, published_at="2026-02-01"),
        ]
        self.assets = {
            1: [dict(id=11, name="old.APK"), dict(id=12, name="notes.txt")],
            2: [dict(id=21, name="extra.apk")],
            3: [dict(id=31, name="draft.apk")],
        }
        self.changes = []
        mock = patch.object(ci, "gh", side_effect=self.github)
        mock.start()
        self.addCleanup(mock.stop)

    def github(self, *args):
        if args[:3] == ("api", "--paginate", "--slurp"):
            path = args[3].split("?")[0].split("/")
            items = self.releases if path[-1] == "releases" else self.assets[int(path[-2])]
            return json.dumps([[item] for item in items])
        if args[:3] == ("api", "--method", "DELETE"):
            asset_id = int(args[3].split("/")[-1])
            self.changes.append(asset_id)
            for items in self.assets.values():
                items[:] = [a for a in items if a["id"] != asset_id]
        else:
            self.assertEqual(args, ("release", "upload", "--", "new", str(self.apk)))
            self.changes.append("upload")
            self.assets[2].append(dict(id=22, name=self.apk.name, size=6, state="uploaded",
                                       digest="sha256:" + hashlib.sha256(b"signed").hexdigest()))

    def test_paginated_cleanup_then_upload_and_safe_rerun(self):
        ci.publish(2, self.apk)
        self.assertEqual(self.changes, [21, 11, "upload"])
        self.assertEqual(self.assets[1], [dict(id=12, name="notes.txt")])
        self.assertEqual(self.assets[3], [dict(id=31, name="draft.apk")])
        self.changes.clear()
        ci.publish(2, self.apk)
        self.assertEqual(self.changes, [])

    def test_stale_run(self):
        ci.publish(1, self.apk)
        self.assertEqual(self.changes, [])

    def test_empty_build(self):
        self.apk.write_bytes(b"")
        with self.assertRaises(ValueError):
            ci.publish(2, self.apk)
        self.assertEqual(self.changes, [])

    def test_immutable_old_release(self):
        self.releases[0]["immutable"] = True
        with self.assertRaises(RuntimeError):
            ci.publish(2, self.apk)
        self.assertEqual(self.changes, [])

    def test_new_release_while_listing_assets(self):
        with patch.object(ci, "published", side_effect=[
            [self.releases[2], self.releases[0]], [{"id": 4}]
        ]):
            ci.publish(2, self.apk)
        self.assertEqual(self.changes, [])

    def test_immutable_target(self):
        self.releases[2]["immutable"] = True
        with self.assertRaises(RuntimeError):
            ci.publish(2, self.apk)
        self.assertEqual(self.changes, [])

    def test_bad_upload(self):
        with patch.object(ci, "apks", side_effect=[[], [], []]):
            with self.assertRaisesRegex(RuntimeError, "failed verification"):
                ci.publish(2, self.apk)
