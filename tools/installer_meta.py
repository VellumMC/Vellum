#!/usr/bin/env python3
"""Write or update the version list the Vellum installer reads (<out>/v1/versions.json).

usage: installer_meta.py --version 0.1.0 --mc 26.3 --client-jar vellum-client-0.1.0.jar --client-url https://.../vellum-client-0.1.0.jar
         --server-jar vellum-server-0.1.0.jar --server-url https://.../vellum-server-0.1.0.jar [--prism net.vellum/0.1.0.json] --out meta
"""
import argparse
import hashlib
import json
import os
import re
import sys
from datetime import datetime, timezone
from urllib.parse import urlparse

FORMAT = 1
TIME_FORMAT = "%Y-%m-%dT%H:%M:%S+00:00"
SAFE_ID = re.compile(r"^[A-Za-z0-9][A-Za-z0-9._+-]*$")
SAFE_PATH = re.compile(r"^[A-Za-z0-9][A-Za-z0-9._+/-]*\.json$")


def version_key(text):
    parts = re.split(r"[.+-]", text)
    return [(0, int(p), "") if p.isdigit() else (1, 0, p) for p in parts]


def is_release(version):
    return "-" not in version


def describe(path, url):
    parsed = urlparse(url)
    if parsed.scheme != "https" or not parsed.netloc or parsed.username or parsed.password:
        raise ValueError(f"download URL must be plain https: {url!r}")
    sha1, sha256, size = hashlib.sha1(), hashlib.sha256(), 0
    with open(path, "rb") as f:
        for chunk in iter(lambda: f.read(1 << 20), b""):
            sha1.update(chunk)
            sha256.update(chunk)
            size += len(chunk)
    if size == 0:
        raise ValueError(f"{path} is empty")
    return {"name": os.path.basename(path), "url": url, "sha1": sha1.hexdigest(), "sha256": sha256.hexdigest(), "size": size}


def load(path):
    if not os.path.exists(path):
        return {"formatVersion": FORMAT, "name": "Vellum", "latest": {"release": None, "prerelease": None}, "versions": []}
    with open(path, "rb") as f:
        data = json.loads(f.read())
    if data.get("formatVersion") != FORMAT or not isinstance(data.get("versions"), list):
        raise ValueError(f"{path} is not a version list of format {FORMAT}")
    return data


def add_release(out_dir, version, mc_versions, client, server, prism, release_time):
    if not SAFE_ID.match(version):
        raise ValueError(f"bad version {version!r}")
    if not mc_versions:
        raise ValueError("at least one Minecraft version is required")
    for mc in mc_versions:
        if not SAFE_ID.match(mc):
            raise ValueError(f"bad Minecraft version {mc!r}")
    if prism is not None and (not SAFE_PATH.match(prism) or ".." in prism):
        raise ValueError(f"bad Prism component path {prism!r}")
    datetime.strptime(release_time, TIME_FORMAT)

    path = os.path.join(out_dir, "v1", "versions.json")
    data = load(path)
    entry = {
        "version": version,
        "type": "release" if is_release(version) else "prerelease",
        "releaseTime": release_time,
        "minecraft": list(mc_versions),
        "client": client,
        "server": server,
        "prism": prism,
    }
    versions = [v for v in data["versions"] if v.get("version") != version]
    versions.append(entry)
    versions.sort(key=lambda v: version_key(v["version"]), reverse=True)
    versions.sort(key=lambda v: v["releaseTime"], reverse=True)
    data["versions"] = versions
    data["latest"] = {
        "release": next((v["version"] for v in versions if v["type"] == "release"), None),
        "prerelease": next((v["version"] for v in versions if v["type"] == "prerelease"), None),
    }
    os.makedirs(os.path.dirname(path), exist_ok=True)
    with open(path, "wb") as f:
        f.write((json.dumps(data, indent=2) + "\n").encode())
    return path


def main(argv=None):
    ap = argparse.ArgumentParser()
    ap.add_argument("--version", required=True)
    ap.add_argument("--mc", action="append", required=True)
    ap.add_argument("--client-jar", required=True)
    ap.add_argument("--client-url", required=True)
    ap.add_argument("--server-jar", required=True)
    ap.add_argument("--server-url", required=True)
    ap.add_argument("--prism")
    ap.add_argument("--release-time", default=datetime.now(timezone.utc).strftime(TIME_FORMAT))
    ap.add_argument("--out", required=True)
    a = ap.parse_args(argv)
    path = add_release(a.out, a.version, a.mc, describe(a.client_jar, a.client_url), describe(a.server_jar, a.server_url), a.prism,
                       a.release_time)
    print(path)
    return 0


if __name__ == "__main__":
    sys.exit(main())
