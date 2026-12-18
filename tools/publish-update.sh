#!/usr/bin/env bash
# Baut die private Ausgabe und legt sie als Update in den Redis auf dem Heimserver. Die eigenen
# Geräte bieten das Update beim nächsten Start von StreamHub an.
#
#   tools/publish-update.sh                      - Text aus CHANGELOG.md, Abschnitt "## <versionName>"
#   tools/publish-update.sh "Kurz, was neu ist"  - Text direkt angeben
#
# Vorher in app/build.gradle.kts versionCode erhöhen (und versionName anpassen) - Geräte bieten nur
# Versionen an, deren versionCode größer ist als der installierte.
set -euo pipefail
cd "$(dirname "$0")/.."

NOTES="${1:-}"
# SSH-Ziel und Paketname stehen in local.properties (nicht im Git), siehe README.
UPDATE_SSH=$(grep -m1 '^streamhub.updateSsh=' local.properties 2>/dev/null | cut -d= -f2- | tr -d '\r' || true)
PRIVATE_ID=$(grep -m1 '^streamhub.privateApplicationId=' local.properties 2>/dev/null | cut -d= -f2- | tr -d '\r' || true)
if [ -z "$UPDATE_SSH" ] || [ -z "$PRIVATE_ID" ]; then
  echo "Abbruch: streamhub.updateSsh und streamhub.privateApplicationId fehlen in local.properties" >&2
  exit 1
fi
read -ra SSH_ARGS <<< "$UPDATE_SSH"
SSH=(ssh "${SSH_ARGS[@]}")
REDIS="docker exec -i Redis redis-cli --no-auth-warning"

# SKIP_BUILD=1: schon gebaut (tools/release.sh baut beide Ausgaben in einem Lauf).
[ "${SKIP_BUILD:-}" = 1 ] || ./gradlew.bat assemblePrivatRelease --console=plain -q
APK=app/build/outputs/apk/privat/release/app-privat-release.apk
CODE=$(grep -m1 'versionCode' app/build.gradle.kts | grep -o '[0-9]\+')
NAME=$(grep -m1 'versionName' app/build.gradle.kts | sed 's/.*"\(.*\)".*/\1/')
SHA=$(sha256sum "$APK" | cut -d' ' -f1)
SIZE=$(wc -c < "$APK" | tr -d ' ')
[ -n "$NOTES" ] || NOTES=$(bash tools/changelog.sh "$NAME")

# Reihenfolge ist Absicht: erst Datei und Prüfsumme, zuletzt die Versionsnummer. Ein Gerät, das
# dazwischen nachfragt, sieht noch die alte Nummer und lädt nichts Halbes.
"${SSH[@]}" "$REDIS -x SET streamhub:update:apk" < "$APK" > /dev/null
STORED=$("${SSH[@]}" "$REDIS STRLEN streamhub:update:apk" | tr -d '\r')
if [ "$STORED" != "$SIZE" ]; then
  echo "Abbruch: im Redis liegen $STORED Bytes, die Datei hat $SIZE" >&2
  exit 1
fi
printf '%s' "$SHA" | "${SSH[@]}" "$REDIS -x SET streamhub:update:sha256" > /dev/null
printf '%s' "$NAME" | "${SSH[@]}" "$REDIS -x SET streamhub:update:versionName" > /dev/null
printf '%s' "$NOTES" | "${SSH[@]}" "$REDIS -x SET streamhub:update:notes" > /dev/null
# Die ganze Änderungsliste: wer Versionen übersprungen hat, sieht im Update-Dialog alle Abschnitte
# zwischen seiner und der neuen Version (core/update/ReleaseNotes.kt).
if [ -f CHANGELOG.md ]; then
  tr -d '\r' < CHANGELOG.md | "${SSH[@]}" "$REDIS -x SET streamhub:update:changelog" > /dev/null
else
  "${SSH[@]}" "$REDIS DEL streamhub:update:changelog" > /dev/null
fi
"${SSH[@]}" "$REDIS SET streamhub:update:versionCode $CODE" > /dev/null

echo "Veröffentlicht: StreamHub $NAME (versionCode $CODE), $SIZE Bytes, sha256 $SHA"
