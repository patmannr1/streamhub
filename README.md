# StreamHub

Eine App für Android TV, Google TV und Fire TV, die Fernsehen, Filme, Serien und eigene Medien an
einer Stelle zusammenbringt. Bedient wird sie ganz mit der Fernbedienung.

StreamHub bringt **keine Inhalte mit**. Man verbindet die App mit eigenen Quellen:

- **Fernsehanbieter** über Xtream-Codes-Zugang (Live TV, Filme, Serien, Programmführer, Archiv)
  oder über eine **M3U-Wiedergabeliste** mit beliebiger XMLTV-Programmadresse - auch mehrere
  Anbieter nebeneinander
- **Medienserver**: Emby oder Jellyfin
- **Netzwerkordner** (SMB) auf einem PC oder NAS - Filme, Serien und Musik direkt aus Ordnern

Jede Quelle ist freiwillig; die App zeigt nur die Bereiche, für die etwas eingerichtet ist.

## Installieren

1. Auf dem Fernsehgerät die Installation aus unbekannten Quellen erlauben (z. B. für die App
   „Downloader“ oder den Dateimanager).
2. Die neueste `StreamHub-<version>.apk` unter **Releases** laden und installieren.
3. Beim ersten Start die gewünschten Quellen einrichten. Am bequemsten geht das mit dem Handy: den
   QR-Code am Fernseher scannen und die Zugangsdaten dort eintippen. Die Eingabeseite kommt vom
   Fernseher selbst, gibt es nur, solange der Code zu sehen ist, und verlässt das Heimnetz nicht;
   innerhalb des WLANs ist sie unverschlüsselt (http).

Updates bietet die App beim Start an, oder in den Einstellungen unter
„Hilfe und Info“ über „Nach Update suchen“.

Mit dem Schalter **Autostart** (Einstellungen → Allgemein, ab Werk aus) öffnet sich StreamHub, sobald das Gerät
aufwacht oder neu startet. Ab Android 10 verlangt das System dafür die Erlaubnis „Über anderen Apps
einblenden“; StreamHub öffnet die passende Seite. Fehlt sie auf dem Gerät, geht es per ADB:
`adb shell appops set tv.streamhub.app SYSTEM_ALERT_WINDOW allow`

## Selbst bauen

Nötig sind ein JDK 17-21 und das Android-SDK (Plattform 35). In `local.properties` den Pfad zum
SDK eintragen (`sdk.dir=…`), dann:

```
./gradlew assembleOeffentlichRelease
```

Die APK liegt danach unter `app/build/outputs/apk/oeffentlich/release/`. Ohne eigenen
Release-Schlüssel (siehe unten) ist sie mit dem Debug-Schlüssel signiert - zum Ausprobieren gut,
zum Weitergeben nicht.

Fehlende Film- und Serienbeschreibungen holt die App aus der deutschen
[Wikipedia](https://de.wikipedia.org), bei Serien notfalls auf Englisch von
[TVmaze](https://www.tvmaze.com). Beides geht ohne Konto und Schlüssel, die Texte stehen unter
[CC BY-SA 4.0](https://creativecommons.org/licenses/by-sa/4.0/deed.de). Die App stellt sich dort mit
der Projektseite aus `streamhub.githubRepo` (`gradle.properties`) vor - wer eine eigene Ausgabe baut,
trägt da die eigene ein.

## Für Betreuer

### Zwei Ausgaben: privat und öffentlich

Aus demselben Code entstehen zwei Apps (Gradle-Flavors in `app/build.gradle.kts`):

| | privat | oeffentlich |
|---|---|---|
| Paketname | `streamhub.privateApplicationId` in `local.properties` | `streamhub.publicApplicationId` (Standard `tv.streamhub.app`) |
| Schlüssel | Debug-Schlüssel (wie bisher installiert) | Release-Schlüssel aus `keystore.properties` |
| Updates | Redis auf dem Heimserver (`tools/publish-update.sh`) | GitHub-Releases (`streamhub.githubRepo`) |
| Heimserver ab Werk | bestehende Installationen behalten ihn | keiner |

```
./gradlew.bat assemblePrivatRelease       # app/build/outputs/apk/privat/release/
./gradlew.bat assembleOeffentlichRelease  # app/build/outputs/apk/oeffentlich/release/
```

#### Öffentliche Ausgabe vorbereiten

1. Paketnamen und GitHub-Projekt in `gradle.properties` eintragen:
   ```
   streamhub.publicApplicationId=tv.streamhub.app
   streamhub.githubRepo=BENUTZER/streamhub
   ```
   Der Paketname lässt sich nach der ersten Weitergabe nicht mehr ändern.
2. Einen Release-Schlüssel anlegen (einmalig; Datei und Passwort sicher aufbewahren - ohne sie
   gibt es nie wieder ein Update für Installierte):
   ```
   keytool -genkeypair -v -keystore streamhub-release.jks -alias streamhub -keyalg RSA -keysize 4096 -validity 10000
   ```
3. Daneben `keystore.properties` anlegen (beide Dateien stehen in `.gitignore`):
   ```
   storeFile=streamhub-release.jks
   storePassword=…
   keyAlias=streamhub
   keyPassword=…
   ```
4. Einmalig die GitHub CLI einrichten: `winget install GitHub.cli`, dann `gh auth login`.

#### Update für alle veröffentlichen

`versionCode` und `versionName` in `app/build.gradle.kts` erhöhen und in `CHANGELOG.md` unter
`## <versionName>` eintragen, was neu ist. Dann:

```
tools/release.sh
```

Der Abschnitt aus `CHANGELOG.md` wird zum Text des Updates (auf GitHub und im Redis). Die App zeigt
ihn beim Update-Angebot an - wer Versionen übersprungen hat, sieht alle Abschnitte seit der
installierten. Ein Text als Argument (`tools/release.sh "Was neu ist"`) geht vor.

Das baut beide Ausgaben, legt die private in den Redis und die öffentliche als GitHub-Release
`v<versionName>` ab. Vorher prüft es alles (Version erhöht, Schlüssel da, gh angemeldet) und bricht
ab, bevor etwas draußen ist. Die Apps fragen beim Start und über „Nach Update suchen“ nach; das
Installieren bestätigt man am Gerät.

## Lizenz

StreamHub steht unter der [GNU General Public License v3.0](LICENSE). Verwendete Bibliotheken und
ihre Versionen stehen in `gradle/libs.versions.toml`; die FFmpeg-Tonerweiterung des
Jellyfin-Projekts (`org.jellyfin.media3:media3-ffmpeg-decoder`) steht ebenfalls unter GPL-3.0.
