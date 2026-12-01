#!/usr/bin/env bash
# usage: build.sh [core|test|hooks|all]    (default: all)
# core   compiles the loader (harness/src) into build/classes and packs build/vellum.jar
# test   runs the unit tests (no game files needed)
# hooks  compiles basehooks and gamehooks against Minecraft; needs VELLUM_MC
#        (folder with client/client.jar and client/libraries)
# VELLUM_RELEASE=1 marks the build as a release: debug options (vellum.debug.*) are then ignored.
# JDK 25 is required. Without javac on PATH, set VELLUM_DISTROBOX (or tools/local.env) to a distrobox that has it.
set -eu
P="$(cd "$(dirname "$0")" && pwd)"
. "$P/tools/env.sh"
B="$P/build"
target="${1:-all}"

core() {
    rm -rf "$B/classes"
    mkdir -p "$B/classes"
    jrun javac --release 25 -cp "$P/harness/lib/*" -d "$B/classes" $(find "$P/harness/src" -name '*.java')
    mkdir -p "$B/classes/vellum-icons"
    cp "$P"/icons/* "$B/classes/vellum-icons/"
    mkdir -p "$B/classes/vellum-window"
    cp "$P"/branding/vellum-{32,64,128,256}.png "$B/classes/vellum-window/"
    if [ -n "${VELLUM_RELEASE:-}" ]; then
        echo "type=release" > "$B/classes/vellum-build.properties"
    fi
    jrun jar --create --file "$B/vellum.jar" -C "$B/classes" .
    echo "built $B/vellum.jar"
}

tests() {
    bash "$P/harness/test/run_tests.sh" "$B/test-classes" "$P"/harness/test/*Test.java
}

hooks() {
    MC="${VELLUM_MC:-$P/mc}"
    if [ ! -f "$MC/client/client.jar" ]; then
        echo "hooks skipped: no $MC/client/client.jar (run tools/fetch_minecraft.py, or set VELLUM_MC)"
        return 0
    fi
    LW=$(find "$MC/client/libraries" -name '*.jar' | tr '\n' ':')
    mkdir -p "$B/basehooks" "$B/gamehooks"
    jrun javac --release 25 -cp "$B/classes:$LW" -d "$B/basehooks" $(find "$P/harness/basehooks" -name '*.java')
    cp -r "$P/harness/basehooks/META-INF" "$B/basehooks/"
    jrun javac --release 25 -cp "$B/classes:$MC/client/client.jar:$LW" -d "$B/gamehooks" $(find "$P/harness/gamehooks" -name '*.java')
    echo "built hooks in $B"
}

case "$target" in
    core) core ;;
    test) tests ;;
    hooks) core; hooks ;;
    all) core; tests; hooks ;;
    *) echo "unknown target $target"; exit 2 ;;
esac
