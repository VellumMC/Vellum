import hashlib
import json
import os
import sys
import tempfile
import unittest

sys.path.insert(0, os.path.join(os.path.dirname(os.path.abspath(__file__)), ".."))
import installer_meta as im

URL = "https://github.com/VellumMC/Vellum/releases/download/{v}/vellum-{k}-{v}.jar"


def write(dir, name, data):
    path = os.path.join(dir, name)
    with open(path, "wb") as f:
        f.write(data)
    return path


class InstallerMetaTest(unittest.TestCase):
    def setUp(self):
        self.tmp = tempfile.TemporaryDirectory()
        self.dir = self.tmp.name
        self.out = os.path.join(self.dir, "meta")

    def tearDown(self):
        self.tmp.cleanup()

    def release(self, version, time, mc=("26.3",), prism=None):
        client = write(self.dir, f"vellum-client-{version}.jar", b"client-" + version.encode())
        server = write(self.dir, f"vellum-server-{version}.jar", b"server-" + version.encode())
        argv = ["--version", version, "--client-jar", client, "--client-url", URL.format(v=version, k="client"), "--server-jar", server,
                "--server-url", URL.format(v=version, k="server"), "--release-time", time, "--out", self.out]
        for m in mc:
            argv += ["--mc", m]
        if prism:
            argv += ["--prism", prism]
        self.assertEqual(im.main(argv), 0)
        with open(os.path.join(self.out, "v1", "versions.json")) as f:
            return json.load(f)

    def test_first_release(self):
        data = self.release("0.1.0", "2026-12-01T00:00:00+00:00", prism="net.vellum/0.1.0.json")
        v = data["versions"][0]
        self.assertEqual(data["formatVersion"], 1)
        self.assertEqual(data["latest"], {"release": "0.1.0", "prerelease": None})
        self.assertEqual(v["minecraft"], ["26.3"])
        self.assertEqual(v["type"], "release")
        self.assertEqual(v["client"]["sha256"], hashlib.sha256(b"client-0.1.0").hexdigest())
        self.assertEqual(v["client"]["sha1"], hashlib.sha1(b"client-0.1.0").hexdigest())
        self.assertEqual(v["client"]["size"], len(b"client-0.1.0"))
        self.assertEqual(v["server"]["name"], "vellum-server-0.1.0.jar")
        self.assertEqual(v["prism"], "net.vellum/0.1.0.json")

    def test_newest_first_and_latest(self):
        self.release("0.1.0", "2026-12-01T00:00:00+00:00")
        self.release("0.2.0-rc1", "2026-12-10T00:00:00+00:00")
        data = self.release("0.1.1", "2026-12-05T00:00:00+00:00")
        self.assertEqual([v["version"] for v in data["versions"]], ["0.2.0-rc1", "0.1.1", "0.1.0"])
        self.assertEqual(data["latest"], {"release": "0.1.1", "prerelease": "0.2.0-rc1"})
        self.assertEqual(data["versions"][0]["type"], "prerelease")

    def test_rerun_replaces_the_same_version(self):
        self.release("0.1.0", "2026-12-01T00:00:00+00:00")
        data = self.release("0.1.0", "2026-12-02T00:00:00+00:00", mc=("26.3", "26.4"))
        self.assertEqual(len(data["versions"]), 1)
        self.assertEqual(data["versions"][0]["minecraft"], ["26.3", "26.4"])

    def test_rejects_bad_input(self):
        client = write(self.dir, "c.jar", b"x")
        for bad in ("../x", "a b", "", "-1"):
            with self.assertRaises(ValueError):
                im.add_release(self.out, bad, ["26.3"], im.describe(client, URL.format(v="1", k="client")), None, None, "2026-12-01T00:00:00+00:00")
        with self.assertRaises(ValueError):
            im.describe(client, "http://example.com/x.jar")
        with self.assertRaises(ValueError):
            im.describe(client, "https://user:pw@example.com/x.jar")
        with self.assertRaises(ValueError):
            im.add_release(self.out, "1.0.0", [], im.describe(client, URL.format(v="1", k="client")), None, None, "2026-12-01T00:00:00+00:00")
        with self.assertRaises(ValueError):
            im.add_release(self.out, "1.0.0", ["26.3"], None, None, "../up.json", "2026-12-01T00:00:00+00:00")
        with self.assertRaises(ValueError):
            im.add_release(self.out, "1.0.0", ["26.3"], None, None, None, "yesterday")
        empty = write(self.dir, "empty.jar", b"")
        with self.assertRaises(ValueError):
            im.describe(empty, URL.format(v="1", k="client"))

    def test_refuses_a_foreign_file(self):
        os.makedirs(os.path.join(self.out, "v1"))
        write(os.path.join(self.out, "v1"), "versions.json", b'{"formatVersion": 7, "versions": []}')
        client = write(self.dir, "c.jar", b"x")
        with self.assertRaises(ValueError):
            im.add_release(self.out, "1.0.0", ["26.3"], im.describe(client, URL.format(v="1", k="client")), None, None, "2026-12-01T00:00:00+00:00")


if __name__ == "__main__":
    unittest.main()
