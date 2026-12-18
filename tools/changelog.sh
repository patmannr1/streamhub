#!/usr/bin/env bash
# Gibt aus CHANGELOG.md den Abschnitt einer Version aus - den Text unter "## <version>" bis zur
# nächsten Versionsüberschrift, ohne Leerzeilen am Anfang und Ende. Nichts, wenn es ihn nicht gibt.
#
#   tools/changelog.sh 0.9.17
#
# Überschriften dürfen auch "## v0.9.17" oder "## [0.9.17] - 14.12.2026" lauten (wie in der App,
# siehe core/update/ReleaseNotes.kt).
set -euo pipefail
cd "$(dirname "$0")/.."

VERSION="${1:?Version fehlt: tools/changelog.sh 0.9.17}"
[ -f CHANGELOG.md ] || exit 0

tr -d '\r' < CHANGELOG.md | awk -v want="${VERSION#v}" '
  done { next }
  /^##[ \t]/ {
    head = $0
    sub(/^##[ \t]+/, "", head)
    sub(/^\[/, "", head)
    sub(/^[vV]/, "", head)
    # Nur Überschriften mit Versionsnummer trennen Abschnitte, "## Bekannte Fehler" gehört zum Text.
    if (match(head, /^[0-9]+(\.[0-9]+)*/)) {
      # Kein "exit": awk würde die Pipe vorzeitig schließen, und mit pipefail bräche das Skript ab.
      if (inside) { done = 1; next }
      inside = (substr(head, 1, RLENGTH) == want)
      next
    }
  }
  inside {
    if ($0 ~ /^[ \t]*$/) { if (started) blanks++; next }
    while (blanks > 0) { print ""; blanks-- }
    print
    started = 1
  }
'
