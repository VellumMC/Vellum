#!/usr/bin/env python3
"""Downloads the Minecraft client jar and its libraries from Mojang into <out>/client (client.jar, libraries/).

Only Mojang's own hosts are used and every file is checked against the sha1 in Mojang's metadata.
Minecraft is never stored in this repository. Use this only if you accept Mojang's terms for the game.

usage: fetch_minecraft.py [--version 26.3] [--out mc]
"""
import argparse
import hashlib
import json
import os
import platform
import sys
import urllib.parse
import urllib.request

MANIFEST = "https://piston-meta.mojang.com/mc/game/version_manifest_v2.json"
ALLOWED = ("piston-meta.mojang.com", "piston-data.mojang.com", "libraries.minecraft.net", "launchermeta.mojang.com")


def get(url):
    host = urllib.parse.urlparse(url).hostname
    if urllib.parse.urlparse(url).scheme != "https" or host not in ALLOWED:
        raise SystemExit("refusing host " + str(host))
    req = urllib.request.Request(url, headers={"User-Agent": "vellum-build"})
    with urllib.request.urlopen(req, timeout=60) as r:
        return r.read()


def fetch_file(url, sha1, dest):
    if os.path.isfile(dest) and hashlib.sha1(open(dest, "rb").read()).hexdigest() == sha1:
        return
    data = get(url)
    if hashlib.sha1(data).hexdigest() != sha1:
        raise SystemExit("sha1 mismatch for " + url)
    os.makedirs(os.path.dirname(dest), exist_ok=True)
    with open(dest, "wb") as f:
        f.write(data)


def allowed(rules):
    if not rules:
        return True
    os_name = {"Linux": "linux", "Darwin": "osx", "Windows": "windows"}.get(platform.system(), "linux")
    result = False
    for rule in rules:
        osr = rule.get("os")
        if osr and osr.get("name") not in (None, os_name):
            continue
        result = rule.get("action") == "allow"
    return result


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--version", default="26.3")
    ap.add_argument("--out", default="mc")
    args = ap.parse_args()
    manifest = json.loads(get(MANIFEST))
    entry = next((v for v in manifest["versions"] if v["id"] == args.version), None)
    if entry is None:
        raise SystemExit("unknown Minecraft version " + args.version)
    meta = json.loads(get(entry["url"]))
    client = meta["downloads"]["client"]
    base = os.path.join(args.out, "client")
    fetch_file(client["url"], client["sha1"], os.path.join(base, "client.jar"))
    count = 0
    for lib in meta["libraries"]:
        art = lib.get("downloads", {}).get("artifact")
        if art and allowed(lib.get("rules")):
            fetch_file(art["url"], art["sha1"], os.path.join(base, "libraries", art["path"]))
            count += 1
    print("client.jar and %d libraries in %s" % (count, base))


if __name__ == "__main__":
    sys.exit(main())
