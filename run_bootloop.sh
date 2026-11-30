#!/usr/bin/env bash
# usage: run_bootloop.sh <cycles>
set -u
P="$(cd "$(dirname "$0")" && pwd)"
. "$P/tools/env.sh"
if ss -ltn | grep -q ':25599 '; then
    echo "port 25599 is in use, not starting"
    exit 1
fi
jrun javac --release 25 -cp "$P/harness/lib/*" -d "$P/harness/out" $(find "$P/harness/src" -name "*.java") || exit 1
LW=$(find "$P/mc/client/libraries" -name '*.jar' | tr '\n' ':')
mkdir -p "$P/harness/gamehooks/out"
jrun javac --release 25 -cp "$P/harness/out:$P/mc/client/client.jar:$LW" -d "$P/harness/gamehooks/out" $(find "$P/harness/gamehooks" -name "*.java") || exit 1
cd "$P/mc/server/run" || exit 1
JFR_OPT=""
if [ "${2:-}" = "dump" ]; then
    JFR_OPT="-Dvellum.dump=2"
fi
if [ "${2:-}" = "jfr" ]; then
    JFR_OPT="-XX:FlightRecorderOptions=old-object-queue-size=50000 -XX:StartFlightRecording=settings=profile,dumponexit=true,path-to-gc-roots=true,filename=$P/mc/server/run/leak.jfr,jdk.OldObjectSample#cutoff=infinity"
fi
jrun ${VELLUM_JAVA:-java} -Xmx2G ${VELLUM_JVM:-} $JFR_OPT --add-opens java.base/java.lang=ALL-UNNAMED --add-opens java.base/java.util.concurrent=ALL-UNNAMED -Dlog4j2.disable.jmx=true -Dlog4j2.disableJmx=true -Dlog4j2.configurationFile="$P/mc/server/run/log4j2-debug.xml" -cp "$P/harness/out:$P/harness/lib/*" BootLoop "${1:-1}" "$P/mc/server/x" 2>&1 | tee "$P/mc/server/run/run.log"
