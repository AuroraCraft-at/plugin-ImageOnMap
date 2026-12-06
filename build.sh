#!/bin/bash
# Bildpuzzle auf dem Server bauen – gegen die Paper-Bibliotheken, die der Server ohnehin hat.
# Aufruf: bash build.sh [/opt/minecraft/event]
set -euo pipefail
SRV="${1:-/opt/minecraft/event}"
HIER="$(cd "$(dirname "$0")" && pwd)"
VERSION="$(grep -m1 '^version:' "$HIER/src/main/resources/plugin.yml" | sed -E "s/version: *'?([^']*)'?/\1/")"
command -v javac >/dev/null || { echo "javac fehlt – JDK installieren (z. B. dnf install java-25-openjdk-devel)"; exit 1; }
CP="$(find "$SRV/libraries" "$SRV/versions" -name '*.jar' 2>/dev/null | tr '\n' ':')"
[ -n "$CP" ] || { echo "Keine Bibliotheken unter $SRV gefunden"; exit 1; }
TMP="$(mktemp -d)"; trap 'rm -rf "$TMP"' EXIT
mkdir -p "$TMP/classes"
javac -encoding UTF-8 -nowarn -cp "$CP" -d "$TMP/classes" $(find "$HIER/src/main/java" -name '*.java')
cp -r "$HIER/src/main/resources/." "$TMP/classes/"
JAR="$HIER/Bildpuzzle-$VERSION.jar"
( cd "$TMP/classes" && jar cf "$JAR" . )
echo "Fertig: $JAR"
sha256sum "$JAR" | cut -c1-16
