"""Exercise the real package in a temporary layout, with Docker and HTTPS stubbed."""
from hashlib import sha256
from io import BytesIO
import json
import os
from pathlib import Path
import tarfile
from tempfile import TemporaryDirectory
import unittest
from unittest.mock import patch

import receive


class ReleaseTest(unittest.TestCase):
    def setUp(self):
        tmp = TemporaryDirectory()
        self.addCleanup(tmp.cleanup)
        self.root = Path(tmp.name)
        self.api, self.site = self.root / "runtime", self.root / "site"
        old = self.api / "releases/old/app.jar"
        old.parent.mkdir(parents=True)
        old.write_bytes(b"old")
        (self.api / ".env").write_bytes(b"RELEASE=old\nOTHER=untouched\n")
        (self.site / "releases/old").mkdir(parents=True)
        (self.site / "current").symlink_to("releases/old")
        self.sha = os.environ["GITHUB_SHA"]
        self.dest = Path(".local/edge") / self.sha
        self.mounts = [{"Source": str(old), "Destination": "/srv/app.jar", "RW": False}]

    def stream(self, data=None, revision=None):
        if data is None:
            data = (self.dest / "artifacts.tgz").read_bytes()
        header = f"{revision or self.sha} {sha256(data).hexdigest()}\n"
        return BytesIO(header.encode() + data)

    def publish(self, fail=False):
        def fetch(path):
            if path == "/api/health":
                return b"true"
            if fail:
                return b"wrong version"
            name = "admin/index.html" if path == "/admin/" else "index.html"
            return (self.site / "current" / name).read_bytes()

        with patch.object(receive, "fetch", side_effect=fetch), \
             patch.object(receive.subprocess, "check_output", return_value=json.dumps(self.mounts)), \
             patch.object(receive, "compose", return_value="f" * 64):
            receive.deploy(self.api, self.site, self.stream())

    def test_check_only(self):
        previous = (self.api / ".env").read_bytes()
        with patch.object(receive, "verify_site") as verify, \
             patch.object(receive.subprocess, "check_output", return_value=json.dumps(self.mounts)), \
             patch.object(receive, "compose", return_value="f" * 64) as compose:
            receive.deploy(self.api, self.site, BytesIO(b"CHECK\n"))
        verify.assert_called_once_with(self.site / "current")
        self.assertEqual([call.args[1] for call in compose.call_args_list], ["ps", "config"])
        self.assertEqual((self.api / ".env").read_bytes(), previous)
        self.assertEqual(os.readlink(self.site / "current"), "releases/old")

    def test_real_package(self):
        self.publish()
        self.assertEqual(os.readlink(self.site / "current"), f"releases/{self.sha}")
        self.assertEqual((self.api / ".env").read_text(), f"RELEASE={self.sha}\nOTHER=untouched\n")
        self.assertFalse((self.site / "current/app.jar").exists())
        self.assertEqual((self.api / "releases" / self.sha / "app.jar").stat().st_mode & 0o777, 0o644)

    def test_wrong_site_rolls_back(self):
        with self.assertRaisesRegex(RuntimeError, "Unexpected static version"):
            self.publish(fail=True)
        self.assertEqual(os.readlink(self.site / "current"), "releases/old")
        self.assertEqual((self.api / ".env").read_bytes(), b"RELEASE=old\nOTHER=untouched\n")

    def test_unknown_mount_refused(self):
        self.mounts[0]["RW"] = True
        with self.assertRaisesRegex(RuntimeError, "differs"):
            self.publish()

    def test_wrong_checksum(self):
        with self.assertRaisesRegex(RuntimeError, "Checksum"):
            receive.unpack(BytesIO(self.stream(b"x").getvalue() + b"x"), self.root)

    def test_wrong_revision(self):
        with self.assertRaisesRegex(RuntimeError, "Wrong revision"):
            receive.unpack(self.stream(revision="0" * 40), self.root)

    def test_path_escape(self):
        data = BytesIO()
        with tarfile.open(fileobj=data, mode="w:gz") as bundle:
            bundle.addfile(tarfile.TarInfo("web/../unexpected"))
        with self.assertRaisesRegex(RuntimeError, "Invalid archive path"):
            receive.unpack(self.stream(data.getvalue()), self.root)


if __name__ == "__main__":
    unittest.main(verbosity=2)
