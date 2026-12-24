# Änderungen

Was in jeder Version neu ist, neueste oben. Je Version eine Überschrift `## <versionName>` (wie in
`app/build.gradle.kts`), darunter Stichpunkte. `tools/release.sh` nimmt den Abschnitt der aktuellen
Version als Text für das Update; die App zeigt beim Update alle Abschnitte zwischen der installierten
und der neuen Version.

## 0.9.29

- Sender starten schneller: Der Fernseher bleibt auch in den Menüs in der Bildwiederholrate der Sender (meist 50 Hz) und muss nicht mehr vor jedem Sender umschalten. Beim ersten Sender nach dem Update schaltet er noch wie gewohnt um, danach nur noch einmal beim Öffnen von StreamHub und bei Filmen mit eigener Bildrate. Das Bild ist dabei kurz schwarz. Abschaltbar unter Einstellungen → Bild, Ton, Untertitel
- Läuft eine Fassung eines Senders nicht, merkt StreamHub sich das und startet beim nächsten Mal gleich mit der, die lief. Nach drei Stunden, bei wiederholten Fehlern erst nach Tagen, versucht es die alte wieder. Im Qualitätsmenü steht so lange "ging zuletzt nicht" dabei, von Hand lässt sie sich jederzeit starten
- Filmreihen: Auf der Filmseite stehen die übrigen Teile, bei "Hangover 3" also auch Teil 1 und 2, mit Haken, wenn sie schon gesehen sind. Das gilt für Filme vom Anbieter und vom eigenen Emby- oder Jellyfin-Server. Erkannt werden Reihen am Titel; heißen die Teile ganz verschieden, bleibt die Zeile weg
- Auf der Filmseite leuchtet "Abspielen" gleich nach dem Öffnen, nicht erst nach dem ersten Tastendruck

## 0.9.28

- Serien, die der Anbieter mehrfach führt (etwa in "Serien" und "Serien - UHD"), stehen nur noch einmal in Suche, "Neue Serien" und Favoriten. Auf der Serienseite wählt der Knopf "Fassung" zwischen ihnen und zeigt, wie viele Folgen jede hat. Ab Werk läuft die normale Fassung, danach bleibt das Gerät bei der, die zuletzt gewählt wurde oder lief
- "Gesehen", Favorit, "Neue Folgen" und die Stelle zum Fortsetzen gelten für alle Fassungen einer Serie. Wer mitten in einer Folge wechselt, macht dort weiter, wo er war
- "Weiterschauen" spielt eine Folge in der Fassung weiter, in der sie angefangen wurde
- Stellt der Anbieter eine schon gesehene Folge neu ein, meldet StreamHub sie nicht mehr als neu
- Lässt sich eine Serie nicht laden, steht dort "Keine Episoden gefunden" statt endlos "Lädt Staffeln…"
- Startseite: Ist nichts angefangen, steht oben beim zuletzt gesehenen Titel jetzt "Ansehen" statt "Weiterschauen"

## 0.9.27

- Filme, die der Anbieter mehrfach führt, stehen nur noch einmal in Filmliste, Suche, "Neue Filme" und Favoriten. Auf der Filmseite wählt der Knopf "Fassung" zwischen ihnen, mit Auflösung, Ton und Datenrate, wenn der Anbieter sie nennt. Ab Werk läuft die normale Fassung, 4K und abgefilmte Kinofassungen nur auf Wunsch. 3D bleibt ein eigener Eintrag und trägt jetzt immer "3D" im Titel
- "Gesehen", Favorit und die Stelle zum Fortsetzen gelten für alle Fassungen eines Films. Wer mittendrin wechselt, macht dort weiter, wo er war
- Bildformat im Player: "Original", "Zoom" und "Strecken" gegen schwarze Balken, auch wenn die Balken schon im gesendeten Bild stecken. Filme und Serien behalten die Wahl, bei Sendern gilt sie bis zum Umschalten
- Sprache für Ton und Untertitel (Einstellungen → Bild, Ton, Untertitel): bevorzugte Tonspur oder Originalton, und Untertitel auf Wunsch immer, nie oder nur bei fremdsprachigem Ton. Ab Werk bleibt es bei Deutsch vor Englisch
- Einstellungen: Nach langem Drücken auf Runter reagiert Hoch wieder sofort

## 0.9.26

- Einstellungen aufgeräumt: Statt einer langen Seite gibt es links sieben Bereiche (Allgemein, Startseite, Live TV, Bild/Ton/Untertitel, Anbieter und Quellen, Geräte und Sicherung, Hilfe und Info), rechts steht, was darin steckt. Hoch und Runter wechselt den Bereich, Rechts oder OK führt hinein, Zurück wieder zur Liste. Weggefallen ist nichts
- Nach dem Sichern, dem Fehlerbericht oder dem Ändern eines Anbieters landet man in den Einstellungen wieder bei dem Knopf, von dem aus man losgegangen ist
- Status und Fehlerprotokoll lassen sich mit Hoch und Runter ganz durchblättern
- Autostart (Einstellungen → Allgemein, ab Werk aus): StreamHub öffnet sich von selbst, sobald das Gerät aufwacht oder neu startet, auf Wunsch gleich mit dem zuletzt gesehenen Sender. Ab Android 10 ist dafür einmalig die Erlaubnis "Über anderen Apps einblenden" nötig, der Weg dorthin steht unter dem Schalter. Spielt beim Aufwachen schon eine andere App, bleibt StreamHub im Hintergrund
- Trennzeilen wie "*** SPORT ***" oder "+++ Kino +++", mit denen Anbieter ihre Senderliste gliedern, erscheinen nicht mehr in Senderliste, Suche und beim Umschalten. In den Einstellungen unter "Live TV" lassen sie sich wieder anzeigen, Favoriten bleiben immer sichtbar
- Untertitel rutschen nach oben, solange im Player die Bedienleiste zu sehen ist
- Nach dem Einrichten lädt StreamHub Sender und Programm sofort statt erst nach einer Dreiviertelminute
- Live TV: Wer aus dem Player zurückkommt, steht wieder bei der zuletzt gewählten Kategorie statt am Anfang der Liste
- Filme und Serien: Rechts von der obersten Kategorie führt zu den Titeln, nicht mehr nach oben zu "Live TV"
- Gleichnamige Favoriten von zwei Anbietern zeigen den Namen des Anbieters
- Lehnt das Gerät die passende Bildwiederholrate ab, nimmt StreamHub die Anforderung zurück. Die Stream-Info zeigt dann, welche Rate nicht ging
- Braucht deutlich weniger Speicher, wenn der Anbieter sehr viele Filme, Serien und Sender hat. Das macht vor allem ältere und kleinere Geräte wie den Fire TV Stick stabiler: Kataloge und Fernsehprogramm werden jetzt Stück für Stück verarbeitet, und Filme laden nur noch so viel voraus, wie das Gerät verkraftet
- Live TV: Zeigt der Anbieter immer nur das jüngste Stück der Sendung, legt StreamHub in den ersten Minuten unbemerkt einen Vorrat von etwa zehn Sekunden an und überbrückt damit kurze Aussetzer. Dafür läuft der Sender anfangs drei Prozent langsamer, die Tonhöhe bleibt gleich. Das geht nur, wenn StreamHub den Ton selbst dekodiert, nicht bei durchgereichtem Dolby-Ton. Die Stream-Info zeigt, wenn es gerade passiert
- Stürzt die App ab, steht im Protokoll jetzt auch, wie voll der Speicher war

## 0.9.23

- Mehrere Fernsehanbieter gleichzeitig: In den Einstellungen unter "Quellen" lassen sich weitere Anbieter hinzufügen, Xtream-Zugänge und M3U-Listen gemischt, bis zu neun. Live TV, Filme und Serien zeigen die Kategorien nach Anbieter geordnet, Favoriten und Suche umfassen alle. Fällt ein Anbieter aus, laufen die anderen weiter
- Anbieter verwalten: Zugang ändern (Favoriten und Verlauf bleiben), umbenennen oder entfernen. Beim Entfernen löscht StreamHub alles, was zu diesem Anbieter gehört, nur auf diesem Gerät
- Sichern und übertragen (Einstellungen): Zugänge, Favoriten, Weiterschauen, Startseite und Untertitel per Handy in eine Datei speichern und auf einem neuen oder zweiten Gerät einspielen - dort gleich beim ersten Start. Die Datei ist mit einem eigenen Passwort verschlüsselt, ein Server ist nicht nötig. Beim Einspielen kommen die gesicherten Anbieter zu den vorhandenen dazu
- Lieblingssender lassen sich verschieben. Langes OK auf einen Favoriten, "Verschieben" wählen, mit den Pfeiltasten an den neuen Platz, OK fertig. Das geht auf der Startseite und unter Live TV → Favoriten. Die Reihenfolge gilt auch beim Umschalten im Player und, wenn der Abgleich an ist, auf deinen anderen Geräten
- Untertitel: Größe, Farbe und Hintergrund lassen sich in den Einstellungen wählen, mit Vorschau
- Serien vom eigenen Emby- oder Jellyfin-Server: Knopf "Intro überspringen", wenn der Server das Intro erkannt hat
- Android TV: Angefangene Filme und Folgen stehen auch auf dem Startbildschirm des Fernsehers und gehen von dort direkt weiter. Abschaltbar in den Einstellungen; auf dem Fire TV gibt es das nicht
- Abgleich zwischen Geräten: Favoriten und Verlauf finden zueinander, auch wenn die Anbieter auf den Geräten in anderer Reihenfolge eingerichtet sind. Die Frage, ob ein anderes Gerät gerade die Verbindung belegt, kommt nur noch beim selben Anbieter
- Eingabefelder: Beim Einrichten ist das erste Feld gleich markiert. Auf Android TV führen Hoch und Runter jetzt auch dann weiter, wenn man die Tastatur mit "Zurück" geschlossen hat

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
