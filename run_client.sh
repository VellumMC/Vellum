#!/usr/bin/env bash
# usage: run_client.sh <cycles> [dump]
# Opens the real Minecraft 26.3 client window once per generation, waits for the main menu, closes it, repeats.
set -u
P="$(cd "$(dirname "$0")" && pwd)"
. "$P/tools/env.sh"
jrun javac --release 25 -cp "$P/harness/lib/*" -d "$P/harness/out" $(find "$P/harness/src" -name "*.java") || exit 1
LW=$(find "$P/mc/client/libraries" -name '*.jar' | tr '\n' ':')
mkdir -p "$P/harness/basehooks/out" "$P/harness/gamehooks/out"
jrun javac --release 25 -cp "$P/harness/out:$LW" -d "$P/harness/basehooks/out" $(find "$P/harness/basehooks" -name "*.java") || exit 1
if [ -n "$(find "$P/harness/gamehooks" -name '*.java')" ]; then
    jrun javac --release 25 -cp "$P/harness/out:$P/mc/client/client.jar:$LW" -d "$P/harness/gamehooks/out" $(find "$P/harness/gamehooks" -name "*.java") || exit 1
fi
mkdir -p "$P/mc/client/run"
cd "$P/mc/client/run" || exit 1
for W in TestWorld ${VELLUM_WORLD:-TestWorld}; do
    if [ "${VELLUM_MODE:-menu}" = "world" ] && [ ! -d "$P/mc/client/run/saves/$W" ]; then
        mkdir -p "$P/mc/client/run/saves" && cp -r "$P/mc/server/run/world" "$P/mc/client/run/saves/$W"
    fi
done
[ -f "$P/mc/client/run/options.txt" ] || printf 'onboardAccessibility:false\n' > "$P/mc/client/run/options.txt"
OPT="-Dvellum.tolerant=${VELLUM_TOLERANT:-false} -Dvellum.mode=${VELLUM_MODE:-menu} -Dminecraft.api.env=custom -Dminecraft.api.auth.host=http://127.0.0.1:9 -Dminecraft.api.account.host=http://127.0.0.1:9 -Dminecraft.api.session.host=http://127.0.0.1:9 -Dminecraft.api.services.host=http://127.0.0.1:9"
if [ "${2:-}" = "dump" ]; then
    OPT="$OPT -Dvellum.dump=${VELLUM_DUMP:-2}"
fi
jrun /usr/lib/jvm/java-25-openjdk/bin/java -Xmx3G -XX:SoftRefLRUPolicyMSPerMB=0 -Dvellum.icons="$P/icons" ${VELLUM_JVM:-} $OPT --enable-native-access=ALL-UNNAMED --add-opens java.base/java.lang=ALL-UNNAMED --add-opens java.base/java.util.concurrent=ALL-UNNAMED --add-opens java.base/java.util=ALL-UNNAMED -Dlog4j2.disable.jmx=true -Dlog4j2.disableJmx=true -cp "$P/harness/out:$P/harness/lib/*" ClientLoop "${1:-3}" "$P/mc/client" "$P/mc/client/run" 2>&1 | tee "$P/mc/client/run/run.log"
