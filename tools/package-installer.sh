#!/usr/bin/env bash
# usage: package-installer.sh <version> <minecraft version>[,<minecraft version>...]
# Builds build/vellum-installer-<version>.jar from build/classes (only the installer classes), the jars build/vellum-client-<version>.jar and
# build/vellum-server-<version>.jar (see package.sh) and the logo. The two jars are embedded so the installer works offline.
# VELLUM_BUILD overrides the build folder. The Jockey One font is added from VELLUM_FONT, or from ../vellum-site/assets/fonts/ next to the
# repository when present (its OFL.txt is copied as the license); without it the installer uses the default font.
set -eu
P="$(cd "$(dirname "$0")/.." && pwd)"
. "$P/tools/env.sh"
B="${VELLUM_BUILD:-$P/build}"
V="${1:?usage: package-installer.sh <version> <minecraft version>[,...]}"
MC="${2:?usage: package-installer.sh <version> <minecraft version>[,...]}"

case "$V" in *[!A-Za-z0-9._+-]* | "" | [!A-Za-z0-9]*) echo "bad version $V"; exit 1 ;; esac
case "$MC" in *[!A-Za-z0-9._+,-]* | "") echo "bad Minecraft version $MC"; exit 1 ;; esac
CLIENT="$B/vellum-client-$V.jar"
SERVER="$B/vellum-server-$V.jar"
[ -d "$B/classes/vellum/installer" ] || { echo "run build.sh core first"; exit 1; }
[ -f "$CLIENT" ] && [ -f "$SERVER" ] || { echo "missing $CLIENT or $SERVER (run package.sh $V first)"; exit 1; }
[ -f "$P/branding/vellum-128.png" ] || { echo "missing branding/vellum-128.png"; exit 1; }

S="$B/stage-installer"
rm -rf "$S"
mkdir -p "$S/vellum/pack" "$S/net/fabricmc/loader/vellum" "$S/bundled" "$S/META-INF/licenses"
cp -r "$B/classes/vellum/installer" "$S/vellum/"
cp "$B"/classes/vellum/pack/HostPolicy*.class "$S/vellum/pack/"
cp "$B"/classes/net/fabricmc/loader/vellum/JSONParser*.class "$S/net/fabricmc/loader/vellum/"
cp "$CLIENT" "$S/bundled/vellum-client.jar"
cp "$SERVER" "$S/bundled/vellum-server.jar"
printf 'version=%s\nminecraft=%s\n' "$V" "$MC" > "$S/bundled/info.properties"
cp "$P/branding/vellum-128.png" "$S/logo.png"
cp "$P/LICENSE" "$P/LICENSES/GPL-3.0.txt" "$P/NOTICE" "$S/META-INF/licenses/"
FONT="${VELLUM_FONT:-$P/../vellum-site/assets/fonts/JockeyOne-Regular.ttf}"
if [ -f "$FONT" ]; then
    mkdir -p "$S/fonts"
    cp "$FONT" "$S/fonts/JockeyOne-Regular.ttf"
    [ -f "$(dirname "$FONT")/OFL.txt" ] && cp "$(dirname "$FONT")/OFL.txt" "$S/META-INF/licenses/JockeyOne-OFL.txt"
fi
printf 'Main-Class: vellum.installer.InstallerMain\nImplementation-Title: Vellum Installer\nImplementation-Version: %s\n' "$V" > "$B/manifest-installer.txt"
OUT="$B/vellum-installer-$V.jar"
rm -f "$OUT"
jrun jar --create --file "$OUT" --manifest "$B/manifest-installer.txt" -C "$S" .

jrun java -Djava.awt.headless=true -jar "$OUT" --list --offline > "$B/installer-check.txt"
grep -q "^$V" "$B/installer-check.txt" || { echo "the built installer does not list $V"; exit 1; }
echo "built $OUT"
