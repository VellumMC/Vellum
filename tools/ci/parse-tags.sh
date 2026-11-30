#!/usr/bin/env bash
# Reads the tags from a commit message (default: the last commit) and prints KEY=value lines.
# A tag is a line of its own, so a message that only talks about "release" in a sentence does nothing:
#   version="0.1.0"   the version to release
#   release           publish a GitHub release for it
# The second argument, if given, receives the message without its tag lines (the release description).
set -euo pipefail

message=${1:-$(git log -1 --pretty=%B)}
notes_file=${2:-}

version=$(printf '%s\n' "$message" | sed -nE 's/^version="([0-9]+\.[0-9]+\.[0-9]+(-[A-Za-z0-9.]+)?)"[[:space:]]*$/\1/p' | head -1)
release=false
if printf '%s\n' "$message" | grep -qxE 'release[[:space:]]*'; then release=true; fi

if [ -n "$notes_file" ]; then
    printf '%s\n' "$message" | grep -vxE '(version="[^"]*"|release|tags:?)[[:space:]]*' > "$notes_file" || true
fi

echo "VERSION=$version"
echo "RELEASE=$release"
