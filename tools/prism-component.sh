#!/usr/bin/env bash
# usage: prism-component.sh <version> <client jar> <github repo owner/name> <minecraft version>
# Prints a Prism Launcher component (patch) for Vellum: the client jar as a library, downloaded from the GitHub release.
set -eu
V="${1:?version}"
JAR="${2:?client jar}"
REPO="${3:?owner/name}"
MC="${4:?minecraft version}"
SHA1="$(sha1sum "$JAR" | cut -d' ' -f1)"
SIZE="$(stat -c %s "$JAR")"
NAME="$(basename "$JAR")"
cat <<E
{
  "formatVersion": 1,
  "uid": "net.vellum",
  "name": "Vellum",
  "version": "$V",
  "order": 10,
  "mcVersion": "$MC",
  "mainClass": "vellum.launch.ClientMain",
  "+jvmArgs": ["-XX:SoftRefLRUPolicyMSPerMB=0", "--enable-native-access=ALL-UNNAMED", "--add-opens=java.base/java.lang=ALL-UNNAMED", "--add-opens=java.base/java.util=ALL-UNNAMED", "--add-opens=java.base/java.util.concurrent=ALL-UNNAMED"],
  "libraries": [
    {
      "name": "net.vellum:vellum-client:$V",
      "downloads": {
        "artifact": {
          "path": "net/vellum/vellum-client/$V/vellum-client-$V.jar",
          "url": "https://github.com/$REPO/releases/download/$V/$NAME",
          "sha1": "$SHA1",
          "size": $SIZE
        }
      }
    }
  ]
}
E
