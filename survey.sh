#!/usr/bin/env bash
# usage: survey.sh <mods dir> [client|server] [target substring]
# Offline weave of every mixin target against the client jar, verified with ASM. No game launch.
# VELLUM_MC points at the folder holding client/ (game files, read only); VELLUM_RUN is a scratch run dir.
set -eu
P="$(cd "$(dirname "$0")" && pwd)"
. "$P/tools/env.sh"
MC="${VELLUM_MC:-$P/mc}"
OUT="${VELLUM_OUT:-$P/harness/out-survey}"
RUN="${VELLUM_RUN:-$P/.dev/surveyrun}"
mkdir -p "$OUT" "$RUN"
jrun javac --release 25 -cp "$P/harness/lib/*" -d "$OUT" $(find "$P/harness/src" -name "*.java") 2>&1 | grep -v "^Note" || true
cd "$RUN"
jrun java -Xmx4G ${VELLUM_SURVEY_OPTS:-} --add-opens java.base/java.lang=ALL-UNNAMED -cp "$OUT:$P/harness/lib/*" WeaveSurvey "$1" "$MC/client" "${2:-client}" "${3:-}"
