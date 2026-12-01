#!/usr/bin/env bash
# usage: package.sh <version>
# Builds build/vellum-client-<version>.jar and build/vellum-server-<version>.jar from the output of `build.sh core` and
# `build.sh hooks`. The jars hold only Vellum and ASM; Minecraft is never included.
set -eu
P="$(cd "$(dirname "$0")/.." && pwd)"
. "$P/tools/env.sh"
B="$P/build"
V="${1:?usage: package.sh <version>}"

[ -d "$B/classes" ] && [ -d "$B/gamehooks" ] && [ -d "$B/basehooks" ] || { echo "run build.sh hooks first"; exit 1; }

pack() {
    S="$B/stage-$1"
    MAIN=ClientMain
    [ "$1" = server ] && MAIN=ServerMain
    rm -rf "$S"
    mkdir -p "$S/META-INF/licenses"
    cp -r "$B/classes/." "$S/"
    mkdir -p "$S/vellum-hooks/game"
    cp -r "$B/gamehooks/." "$S/vellum-hooks/game/"
    if [ "$1" = client ]; then
        mkdir -p "$S/vellum-hooks/base"
        cp -r "$B/basehooks/." "$S/vellum-hooks/base/"
    fi
    for j in "$P"/harness/lib/*.jar; do
        unzip -qo "$j" -d "$S" -x 'META-INF/*'
    done
    cp "$P/LICENSE" "$P/LICENSES/GPL-3.0.txt" "$P/NOTICE" "$P/harness/lib/ASM-LICENSE.txt" "$S/META-INF/licenses/"
    printf 'type=release\nversion=%s\n' "$V" > "$S/vellum-build.properties"
    printf 'Add-Opens: java.base/java.lang java.base/java.util java.base/java.util.concurrent\nMain-Class: vellum.launch.%s\nImplementation-Title: Vellum %s\nImplementation-Version: %s\n' "$MAIN" "$1" "$V" > "$B/manifest-$1.txt"
    jrun jar --create --file "$B/vellum-$1-$V.jar" --manifest "$B/manifest-$1.txt" -C "$S" .
    echo "built $B/vellum-$1-$V.jar"
}

pack client
pack server
