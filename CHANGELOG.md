# Änderungen

Was in jeder Version neu ist, neueste oben. Je Version eine Überschrift `## <versionName>` (wie in
`app/build.gradle.kts`), darunter Stichpunkte. `tools/release.sh` nimmt den Abschnitt der aktuellen
Version als Text für das Update; die App zeigt beim Update alle Abschnitte zwischen der installierten
und der neuen Version.

## 0.9.21

- Streaming-Leiste: Apps lassen sich verschieben. Auf der Startseite langes OK auf eine App, "Verschieben" wählen, mit links und rechts an den neuen Platz, OK fertig. In den Einstellungen lässt sich die Reihenfolge zurücksetzen
- Menü oben: "YouTube" ist raus, SmartTube steht ja in der Streaming-Leiste

## 0.9.20

- Einrichten mit dem Handy: QR-Code am Fernseher scannen und die Zugangsdaten bequem am Handy eintippen. Geht beim ersten Start und später in den Einstellungen, das Handy muss im selben WLAN sein
- Schlaf-Timer im Player: Wiedergabe nach 30, 60 oder 90 Minuten beenden, nach der laufenden Sendung oder am Ende von Film und Folge. Eine Minute vorher kommt ein Hinweis, OK verlängert
- Problem melden (Einstellungen): fertiger Bericht fürs Handy, ohne Zugangsdaten, Adressen und Titel. Verschickt wird nichts von allein
- Live TV hält seltener an: Zeigt der Anbieter immer nur das jüngste Stück der Sendung, sammelt StreamHub die Stücke jetzt selbst und fragt im passenden Takt nach. Verpasst es doch eins, springt das Bild kurz, statt neu zu verbinden
- Stockt ein Sender ständig, wechselt der Player von selbst auf eine andere Variante (zum Beispiel HD statt FHD). Eine von Hand gewählte Variante bleibt
- Beschreibungen zu Filmen und Serien: Was der Anbieter mitschickt, kommt jetzt immer an - bisher gingen Texte verloren, wenn eine andere Angabe ungewöhnlich geliefert wurde. Fehlt der Text ganz, holt ihn StreamHub aus der deutschen Wikipedia, bei Serien notfalls auf Englisch von TVmaze; die Quelle steht dabei. Abschaltbar in den Einstellungen, übermittelt werden nur Titel und Jahr
- Sport: Vorschau-Sendungen werden nicht mehr als Spiel angezeigt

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
