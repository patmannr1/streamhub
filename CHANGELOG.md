# Änderungen

Was in jeder Version neu ist, neueste oben. Je Version eine Überschrift `## <versionName>` (wie in
`app/build.gradle.kts`), darunter Stichpunkte. `tools/release.sh` nimmt den Abschnitt der aktuellen
Version als Text für das Update; die App zeigt beim Update alle Abschnitte zwischen der installierten
und der neuen Version.

## 0.9.19

- Startseite: Leiste mit deinen Streaming-Apps direkt unter dem großen Bild – Netflix, Prime Video, Disney+, Paramount+ und viele mehr, je nachdem, was auf dem Gerät installiert ist
- Langes OK blendet eine App aus. Unter Einstellungen → Streaming-Apps lässt sich jede App einzeln ein- und ausblenden, auch Apps, die StreamHub nicht kennt, oder die ganze Leiste abschalten

## 0.9.18

- Festliche Deko zu Weihnachten, Silvester und Ostern auf Startseite und Bildschirmschoner: Schnee und Lichterkette, Feuerwerk, Blüten und bunte Eier
- Einstellungen: Deko abschaltbar, jedes Fest lässt sich sofort als Vorschau ansehen

## 0.9.17

- Filmbeschreibungen erscheinen beim Blättern sofort: die nächsten Filme werden schon vorgeladen, bereits gesehene bleiben im Speicher
- Suche findet Titel auch mit Wörtern in anderer Reihenfolge („herr ringe“ → „Der Herr der Ringe“), Umlaute unabhängig von Groß- und Kleinschreibung
- Filmseite zeigt Regie und Darsteller, wenn der Anbieter sie liefert
- Listen und Kategorien öffnen bei großen Katalogen schneller
- Der Update-Hinweis zeigt jetzt, was neu ist - wer Versionen übersprungen hat, sieht alles seit der installierten
- Sport: leere Übersicht zeigt Fehler und Zahlen statt nur „kein Spiel“

## 0.9.16

Erste öffentliche Ausgabe von StreamHub.

- Live TV, Filme und Serien über einen Xtream-Zugang oder eine M3U-Wiedergabeliste (Programm über eine XMLTV-Adresse)
- Emby oder Jellyfin als Medienserver
- Netzwerkordner (SMB) auf PC oder NAS
- Updates werden beim Start der App angeboten
