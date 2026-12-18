#!/usr/bin/env bash
# Ein Update für alle: baut beide Ausgaben und veröffentlicht sie.
#   - privat      → Redis auf dem Heimserver (über tools/publish-update.sh) - die eigenen Geräte
#   - oeffentlich → GitHub-Release "v<versionName>" mit der APK - alle anderen
# Die Geräte fragen beim Start von StreamHub und beim Knopf "Nach Update suchen" nach.
#
#   tools/release.sh                    - Text aus CHANGELOG.md, Abschnitt "## <versionName>"
#   tools/release.sh "Kurz, was neu ist" - Text direkt angeben (geht vor CHANGELOG.md)
#   NUR_GITHUB=1 tools/release.sh       - eigene Geräte (Redis) auslassen, z. B. zum Testen
#
# Vorher in app/build.gradle.kts versionCode UND versionName erhöhen und in CHANGELOG.md eintragen,
# was neu ist. Die App zeigt beim Update alle Abschnitte zwischen installierter und neuer Version
# (privat: die ganze Datei liegt im Redis, öffentlich: die Texte der GitHub-Releases). Das Skript prüft zuerst
# alles und bricht ab, bevor etwas veröffentlicht ist. Ein zweiter Lauf mit derselben Version
# holt nur nach, was beim ersten fehlte (z. B. GitHub nach einem Netzfehler).
#
# Einmalig nötig: gh (GitHub CLI) mit "gh auth login", streamhub.githubRepo in gradle.properties,
# keystore.properties mit dem Release-Schlüssel (README "Öffentliche Ausgabe vorbereiten").
set -euo pipefail
cd "$(dirname "$0")/.."

NOTES="${1:-}"

# SSH-Ziel des Heimservers aus local.properties (nicht im Git); fehlt es, nur GitHub.
UPDATE_SSH=$(grep -m1 '^streamhub.updateSsh=' local.properties 2>/dev/null | cut -d= -f2- | tr -d '\r' || true)
read -ra SSH_ARGS <<< "$UPDATE_SSH"
SSH=(ssh "${SSH_ARGS[@]}")
REDIS="docker exec -i Redis redis-cli --no-auth-warning"

CODE=$(grep -m1 'versionCode' app/build.gradle.kts | grep -o '[0-9]\+')
NAME=$(grep -m1 'versionName' app/build.gradle.kts | sed 's/.*"\(.*\)".*/\1/')
TAG="v$NAME"

# Was neu ist: Text als Argument, sonst der Abschnitt dieser Version aus CHANGELOG.md.
if [ -z "$NOTES" ]; then
  NOTES=$(bash tools/changelog.sh "$NAME")
fi
if [ -z "$NOTES" ]; then
  echo "Abbruch: in CHANGELOG.md fehlt der Abschnitt \"## $NAME\" - dort eintragen, was neu ist" >&2
  echo "         (oder den Text direkt angeben: tools/release.sh \"Was neu ist\")." >&2
  exit 1
fi
REPO=$(grep -m1 '^streamhub.githubRepo=' gradle.properties | cut -d= -f2- | tr -d '\r ' || true)

# Öffentlicher Quelltext: eigener Klon des GitHub-Projekts (Standard ../StreamHub-github). Er
# bekommt bei jedem Release den eingecheckten Stand dieses Zweigs - ohne tools/dispatcharr (nur fürs
# eigene Heimnetz) und ohne die alte Geschichte. So passt der Quelltext auf GitHub immer zur APK.
PUBLIC_DIR=$(grep -m1 '^streamhub.publicCheckout=' local.properties 2>/dev/null | cut -d= -f2- | tr -d '\r' || true)
PUBLIC_DIR=${PUBLIC_DIR:-../StreamHub-github}

# --- Prüfen: was ist schon draußen? -------------------------------------------------------------
if ! git diff --quiet HEAD; then
  echo "Abbruch: es gibt nicht eingecheckte Änderungen - erst committen, damit APK und Quelltext zusammenpassen." >&2
  exit 1
fi

DO_PRIVAT=0
if [ "${NUR_GITHUB:-}" = 1 ]; then
  echo "NUR_GITHUB=1: die eigenen Geräte (Redis) bleiben auf ihrem Stand."
elif [ -z "$UPDATE_SSH" ]; then
  echo "Hinweis: streamhub.updateSsh fehlt in local.properties - nur GitHub wird veröffentlicht."
else
  STORED=$("${SSH[@]}" "$REDIS GET streamhub:update:versionCode" | tr -d '\r')
  STORED=${STORED:-0}
  if [ "$STORED" -gt "$CODE" ]; then
    echo "Abbruch: im Redis liegt schon versionCode $STORED, hier ist $CODE." >&2
    exit 1
  fi
  if [ "$STORED" != "$CODE" ]; then DO_PRIVAT=1; fi
fi

DO_GITHUB=0
if [ -z "$REPO" ]; then
  echo "Hinweis: streamhub.githubRepo ist leer - nur die private Ausgabe wird veröffentlicht."
else
  command -v gh > /dev/null || { echo "Abbruch: gh (GitHub CLI) fehlt - winget install GitHub.cli" >&2; exit 1; }
  gh auth status > /dev/null 2>&1 || { echo "Abbruch: gh ist nicht angemeldet - gh auth login" >&2; exit 1; }
  [ -f keystore.properties ] || { echo "Abbruch: keystore.properties fehlt - die öffentliche APK wäre mit dem Debug-Schlüssel signiert." >&2; exit 1; }
  [ -d "$PUBLIC_DIR/.git" ] || { echo "Abbruch: kein Klon des GitHub-Projekts unter $PUBLIC_DIR (streamhub.publicCheckout)." >&2; exit 1; }
  if gh release view "$TAG" --repo "$REPO" > /dev/null 2>&1; then
    echo "GitHub: $TAG gibt es schon - wird übersprungen."
  else
    LATEST=$(gh release view --repo "$REPO" --json tagName -q .tagName 2>/dev/null || true)
    if [ -n "$LATEST" ] && [ "$(printf '%s\n%s\n' "${LATEST#v}" "$NAME" | sort -V | tail -1)" != "$NAME" ]; then
      echo "Abbruch: auf GitHub ist $LATEST neuer als $TAG - versionName erhöhen." >&2
      exit 1
    fi
    DO_GITHUB=1
  fi
fi

if [ "$DO_PRIVAT" = 0 ] && [ "$DO_GITHUB" = 0 ]; then
  echo "Nichts zu tun: StreamHub $NAME ($CODE) ist überall schon veröffentlicht - Version erhöhen." >&2
  exit 1
fi

# --- Bauen --------------------------------------------------------------------------------------
./gradlew.bat assemblePrivatRelease assembleOeffentlichRelease --console=plain -q

# --- Veröffentlichen ----------------------------------------------------------------------------
if [ "$DO_GITHUB" = 1 ]; then
  PUBLIC_APK="app/build/outputs/apk/oeffentlich/release/StreamHub-$NAME.apk"
  cp app/build/outputs/apk/oeffentlich/release/app-oeffentlich-release.apk "$PUBLIC_APK"
  SOURCE=$(pwd)
  git -C "$PUBLIC_DIR" pull -q --ff-only
  find "$PUBLIC_DIR" -mindepth 1 -maxdepth 1 ! -name .git -exec rm -rf {} +
  git archive HEAD -- . ':(exclude)tools/dispatcharr' | tar -x -C "$PUBLIC_DIR"
  (
    cd "$PUBLIC_DIR"
    git add -A
    if ! git diff --cached --quiet; then git commit -q -m "StreamHub $NAME"; fi
    git push -q
  )
  cd "$SOURCE"
  gh release create "$TAG" "$PUBLIC_APK" --repo "$REPO" --target "$(git -C "$PUBLIC_DIR" rev-parse HEAD)" \
    --title "StreamHub $NAME" --notes "$NOTES"
  echo "GitHub: $TAG veröffentlicht."
fi

if [ "$DO_PRIVAT" = 1 ]; then
  SKIP_BUILD=1 tools/publish-update.sh "$NOTES"
elif [ "${NUR_GITHUB:-}" != 1 ]; then
  echo "Redis: versionCode $CODE liegt schon dort - wird übersprungen."
fi
