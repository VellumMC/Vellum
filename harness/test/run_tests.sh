#!/usr/bin/env bash
# usage: run_tests.sh <output dir> <test source>...
set -eu
H="$(cd "$(dirname "$0")/.." && pwd)"
. "$H/../tools/env.sh"
OUT="$1"
shift
mkdir -p "$OUT"
jrun javac --release 25 -cp "$H/lib/*" -d "$OUT" $(find "$H/src" -name '*.java') "$H/test/MixinTestSupport.java" "$@"
status=0
for t in "$@"; do
    c="$(basename "$t" .java)"
    jrun java --add-opens java.base/java.lang=ALL-UNNAMED -cp "$OUT:$H/lib/*" "$c" || status=1
done
exit $status
