#!/usr/bin/env bash
# builds testmod/ into a Fabric-style jar and copies it to the server and client mods folders
set -eu
P="$(cd "$(dirname "$0")" && pwd)"
. "$P/tools/env.sh"
OUT="$P/testmod/out"
rm -rf "$OUT" && mkdir -p "$OUT/classes" "$P/mc/server/run/mods" "$P/mc/client/run/mods"
jrun bash -c "javac --release 25 -cp '$P/mc/client/client.jar:$P/harness/out' -d '$OUT/classes' $(find "$P/testmod/src" -name "*.java" | tr "\n" " ") && cp '$P/testmod/fabric.mod.json' '$P/testmod/vellum_testmod.mixins.json' '$OUT/classes/' && cp -r '$P/testmod/resources/.' '$OUT/classes/' && cd '$OUT/classes' && /usr/lib/jvm/default/bin/jar cf '$OUT/vellum_testmod.jar' ."
cp "$OUT/vellum_testmod.jar" "$P/mc/server/run/mods/"
cp "$OUT/vellum_testmod.jar" "$P/mc/client/run/mods/"
echo "built $OUT/vellum_testmod.jar"
