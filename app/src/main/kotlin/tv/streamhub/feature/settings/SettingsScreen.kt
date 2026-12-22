package tv.streamhub.feature.settings

import android.content.Context
import android.content.Intent
import android.os.SystemClock
import android.view.Display
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.ui.platform.LocalContext
import androidx.media3.exoplayer.audio.AudioCapabilities
import androidx.tv.material3.Button
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import tv.streamhub.BuildConfig
import tv.streamhub.R
import tv.streamhub.core.apps.InstalledApp
import tv.streamhub.core.apps.StreamingApp
import tv.streamhub.core.apps.StreamingAppChoice
import tv.streamhub.core.apps.StreamingApps
import tv.streamhub.core.designsystem.ContextMenu
import tv.streamhub.core.designsystem.MenuAction
import tv.streamhub.core.designsystem.StreamHubButtons
import tv.streamhub.core.designsystem.StreamHubTextField
import tv.streamhub.core.designsystem.tvSafePadding
import tv.streamhub.core.epg.EpgImportState
import tv.streamhub.core.player.AudioOutput
import tv.streamhub.core.player.AudioOutputMode
import tv.streamhub.core.player.DisplayModeSwitcher
import tv.streamhub.core.provider.ProviderIds
import tv.streamhub.core.provider.TvProvider
import tv.streamhub.core.remote.RemoteControl
import tv.streamhub.core.security.ConfiguredSources
import tv.streamhub.feature.common.LocalSources
import tv.streamhub.feature.festive.FestiveStyle
import tv.streamhub.core.festive.Festival
import tv.streamhub.core.settings.HomeLayout
import tv.streamhub.core.settings.HomeRowKind
import tv.streamhub.core.sync.SyncState
import tv.streamhub.core.tvhome.WatchNextRow
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Bewusst klein gehalten: Der Geräteabgleich soll im Normalfall unsichtbar laufen. Hier steht
 * nur, ob er läuft, wohin, und was beim letzten Mal herauskam - plus ein Knopf zum Nachhelfen.
 */
@Composable
fun SettingsScreen(
    viewModel: SettingsViewModel,
    /** Ergebnis der letzten Update-Suche ("ist aktuell", "lade…"); null = nichts anzuzeigen. */
    updateStatus: String? = null,
    onCheckForUpdates: () -> Unit = {},
    epgState: EpgImportState? = null,
    onRefreshEpg: () -> Unit = {},
    /** Ergebnis des letzten "Senderliste neu laden"; null = noch nicht gedrückt. */
    channelReloadStatus: String? = null,
    channelReloadRunning: Boolean = false,
    onReloadChannels: () -> Unit = {},
    /** Baut die Statusseite (Konto, Emby, Server, andere Geräte, Protokoll); null = ohne Abschnitt. */
    statusProvider: (suspend () -> StatusReport)? = null,
    /** Fernsehanbieter (auch einen weiteren) nachträglich einrichten. */
    onAddIptv: () -> Unit = {},
    /** Zugangsdaten eines Fernsehanbieters ändern. */
    onEditProvider: (TvProvider) -> Unit = {},
    /** Gleich wird dieser Fernsehanbieter von diesem Gerät entfernt. */
    onRemoveProvider: (slot: Int) -> Unit = {},
    /** Medienserver nachträglich einrichten. */
    onAddMediaServer: () -> Unit = {},
    onReportProblem: () -> Unit = {},
    /** "Sichern und übertragen" öffnen. */
    onBackup: () -> Unit = {},
    /** Festliche Deko sofort zeigen, auch außerhalb der Festtage. */
    onPreviewFestival: (Festival, FestiveStyle) -> Unit = { _, _ -> },
    /** Apps dieses Geräts für die Streaming-Leiste; null = noch nicht gelesen. */
    installedApps: List<InstalledApp>? = null,
) {
    val sources = LocalSources.current
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val syncState by viewModel.syncState.collectAsStateWithLifecycle()
    val appSettings by viewModel.appSettings.collectAsStateWithLifecycle()
    val hiddenItems by viewModel.hiddenItems.collectAsStateWithLifecycle()
    val providers by viewModel.providers.collectAsStateWithLifecycle()
    val providerLabels = remember(providers) { TvProvider.labels(providers) }
    val removingProvider by viewModel.removingProvider.collectAsStateWithLifecycle()
    var address by rememberSaveable { mutableStateOf<String?>(null) }
    val firstFocus = remember { FocusRequester() }

    LaunchedEffect(Unit) {
        withFrameNanos { }
        runCatching { firstFocus.requestFocus() }
    }

    Column(
        // Scrollbar: mit dem Abschnitt "Anzeige" passt die Seite nicht mehr auf 540 dp Höhe,
        // der Fokus zieht den jeweiligen Knopf dann selbst ins Bild.
        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).tvSafePadding(),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Text(text = "Einstellungen", style = MaterialTheme.typography.headlineSmall)
        Text(
            text = "Anzeige",
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.padding(top = 8.dp),
        )
        // Sendernummern, Start mit dem letzten Sender, Spielstände: nur mit IPTV-Anbieter sinnvoll.
        if (sources.iptv) {
        Button(
            onClick = { viewModel.setShowChannelNumbers(!appSettings.showChannelNumbers) },
            colors = StreamHubButtons.secondary(),
            shape = StreamHubButtons.shape(),
            modifier = Modifier.focusRequester(firstFocus),
        ) {
            Text(text = if (appSettings.showChannelNumbers) "Sendernummern: an" else "Sendernummern: aus")
        }
        Button(
            onClick = { viewModel.setStartWithLastChannel(!appSettings.startWithLastChannel) },
            colors = StreamHubButtons.secondary(),
            shape = StreamHubButtons.shape(),
        ) {
            Text(
                text = if (appSettings.startWithLastChannel) {
                    "Beim Start: zuletzt gesehenen Sender abspielen"
                } else {
                    "Beim Start: Startseite"
                },
            )
        }
        Button(
            onClick = { viewModel.setShowScores(!appSettings.showScores) },
            colors = StreamHubButtons.secondary(),
            shape = StreamHubButtons.shape(),
        ) {
            Text(text = if (appSettings.showScores) "Sport: Spielstände anzeigen" else "Sport: ohne Spielstände")
        }
        }
        Button(
            onClick = { viewModel.setMatchFrameRate(!appSettings.matchFrameRate) },
            colors = StreamHubButtons.secondary(),
            shape = StreamHubButtons.shape(),
            // Ohne IPTV-Anbieter fehlen die Knöpfe darüber - dann beginnt die Seite hier.
            modifier = if (sources.iptv) Modifier else Modifier.focusRequester(firstFocus),
        ) {
            Text(
                text = if (appSettings.matchFrameRate) {
                    "Bildwiederholrate: an die Sendung anpassen"
                } else {
                    "Bildwiederholrate: wie im System eingestellt"
                },
            )
        }
        Button(
            onClick = { viewModel.nextAudioOutput(appSettings.audioOutput) },
            colors = StreamHubButtons.secondary(),
            shape = StreamHubButtons.shape(),
        ) {
            Text(text = "Tonausgabe: ${appSettings.audioOutput.label} – ${appSettings.audioOutput.hint}")
        }
        // Dispatcharr kennt die App nur über den Heimserver - ohne ihn ist der Schalter wirkungslos.
        if (sources.iptv && settings.hasServer) Button(
            onClick = { viewModel.setLiveViaDispatcharr(!appSettings.liveViaDispatcharr) },
            colors = StreamHubButtons.secondary(),
            shape = StreamHubButtons.shape(),
        ) {
            Text(
                text = if (appSettings.liveViaDispatcharr) {
                    "Live-TV: über Dispatcharr – denselben Sender auf mehreren Geräten"
                } else {
                    "Live-TV: direkt beim Anbieter"
                },
            )
        }
        Button(
            onClick = { viewModel.nextScreensaver(appSettings.screensaverMinutes) },
            colors = StreamHubButtons.secondary(),
            shape = StreamHubButtons.shape(),
        ) {
            Text(
                text = if (appSettings.screensaverMinutes <= 0) {
                    "Bildschirmschoner: aus"
                } else {
                    "Bildschirmschoner: nach ${appSettings.screensaverMinutes} Minuten ohne Tastendruck"
                },
            )
        }
        Button(
            onClick = { viewModel.setFestiveDecor(!appSettings.festiveDecor) },
            colors = StreamHubButtons.secondary(),
            shape = StreamHubButtons.shape(),
        ) {
            Text(text = if (appSettings.festiveDecor) "Festliche Deko: automatisch" else "Festliche Deko: aus")
        }
        Text(
            text = "Schmückt Startseite und Bildschirmschoner zu Weihnachten, Silvester und Ostern. Vorschau:",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.widthIn(max = 760.dp),
        )
        Festival.entries.forEach { festival ->
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(text = festival.label, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.width(120.dp))
                Button(
                    onClick = { onPreviewFestival(festival, FestiveStyle.HOME) },
                    colors = StreamHubButtons.secondary(),
                    shape = StreamHubButtons.shape(),
                ) { Text(text = "Startseite") }
                Button(
                    onClick = { onPreviewFestival(festival, FestiveStyle.SCREENSAVER) },
                    colors = StreamHubButtons.secondary(),
                    shape = StreamHubButtons.shape(),
                ) { Text(text = "Bildschirmschoner") }
            }
        }
        Button(
            onClick = { viewModel.setExternalPlots(!appSettings.externalPlots) },
            colors = StreamHubButtons.secondary(),
            shape = StreamHubButtons.shape(),
        ) {
            Text(text = if (appSettings.externalPlots) "Fehlende Beschreibungen: ergänzen" else "Fehlende Beschreibungen: leer lassen")
        }
        Text(
            text = "Hat dein Anbieter zu einem Film oder einer Serie keinen Text, holt StreamHub ihn aus der deutschen Wikipedia, " +
                "bei Serien notfalls auf Englisch von TVmaze. Übermittelt werden nur Titel und Jahr.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.widthIn(max = 760.dp),
        )
        val homeContext = LocalContext.current
        if (remember { WatchNextRow.isSupported(homeContext) }) {
            Button(
                onClick = { viewModel.setTvHomeRow(!appSettings.tvHomeRow) },
                colors = StreamHubButtons.secondary(),
                shape = StreamHubButtons.shape(),
            ) {
                Text(text = if (appSettings.tvHomeRow) "Weiterschauen auf dem Startbildschirm: an" else "Weiterschauen auf dem Startbildschirm: aus")
            }
            Text(
                text = "Angefangene Filme und Folgen stehen dann auch auf dem Startbildschirm deines Fernsehers, in der Zeile mit den " +
                    "angefangenen Titeln aller Apps. Ob es die Zeile gibt, hängt vom Gerät ab.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.widthIn(max = 760.dp),
            )
        }
        Text(
            text = "Texte von Wikipedia und TVmaze: Auszüge, Lizenz CC BY-SA 4.0 (creativecommons.org/licenses/by-sa/4.0)",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.widthIn(max = 760.dp),
        )

        SubtitleSection(look = appSettings.subtitleLook, onChange = viewModel::setSubtitleLook)

        Text(
            text = "Startseite",
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.padding(top = 8.dp),
        )
        Text(
            text = "OK blendet eine Zeile ein oder aus, ▲ ▼ verschieben sie. Leere Zeilen erscheinen ohnehin nicht.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.widthIn(max = 760.dp),
        )
        val layout = appSettings.homeLayout
        layout.rows.forEach { (kind, shown) ->
            // key: beim Verschieben wandert die Zeile samt Fokus mit, statt dass der Fokus am Platz bleibt.
            key(kind) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Button(
                    onClick = { viewModel.setHomeLayout(layout.toggle(kind)) },
                    colors = StreamHubButtons.secondary(),
                    shape = StreamHubButtons.shape(),
                    modifier = Modifier.widthIn(min = 360.dp),
                ) {
                    Text(text = (if (shown) "✓  " else "–  ") + kind.label + (if (shown) "" else "  (ausgeblendet)"))
                }
                // Am Rand bleiben die Knöpfe aktiv (nur ohne Wirkung): deaktivierte sind nicht
                // anwählbar, der Fokus spränge sonst beim Erreichen des Randes weg.
                Button(
                    onClick = { viewModel.setHomeLayout(layout.move(kind, -1)) },
                    colors = StreamHubButtons.secondary(),
                    shape = StreamHubButtons.shape(),
                ) { Text(text = "▲") }
                Button(
                    onClick = { viewModel.setHomeLayout(layout.move(kind, 1)) },
                    colors = StreamHubButtons.secondary(),
                    shape = StreamHubButtons.shape(),
                ) { Text(text = "▼") }
            }
            }
        }
        // Immer da (beim Standard ohne Wirkung): verschwände er nach dem Zurücksetzen, spränge der
        // Fokus in die Liste - ein zweites OK hätte dort eine Zeile ausgeblendet.
        Button(
            onClick = { viewModel.setHomeLayout(HomeLayout.DEFAULT) },
            colors = StreamHubButtons.secondary(),
            shape = StreamHubButtons.shape(),
        ) { Text(text = if (layout == HomeLayout.DEFAULT) "Startseite: Standard" else "Startseite zurücksetzen") }

        StreamingAppsSection(
            installed = installedApps.orEmpty(),
            choice = appSettings.streamingApps,
            rowShown = HomeRowKind.STREAMING_APPS in layout.visible,
            onToggleRow = { viewModel.setHomeLayout(layout.toggle(HomeRowKind.STREAMING_APPS)) },
            onSetShown = viewModel::setStreamingAppShown,
            onResetOrder = viewModel::resetStreamingAppOrder,
        )

        if (sources.iptv) {
        Text(
            text = "Ausgeblendet",
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.padding(top = 8.dp),
        )
        if (hiddenItems.isEmpty()) {
            Text(
                text = "Nichts ausgeblendet. Langes OK auf eine Kategorie oder einen Sender in Live TV blendet aus.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.widthIn(max = 760.dp),
            )
        } else {
            Text(
                text = "OK blendet wieder ein.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            hiddenItems.forEach { pref ->
                Button(
                    onClick = { viewModel.unhide(pref) },
                    colors = StreamHubButtons.secondary(),
                    shape = StreamHubButtons.shape(),
                ) {
                    val provider = if (providers.size > 1) ProviderIds.slotOfKey(pref.key)?.let(providerLabels::get) else null
                    Text(text = (if (pref.key.startsWith("cat:")) "Kategorie: " else "Sender: ") + pref.label + provider?.let { "  ·  $it" }.orEmpty())
                }
            }
        }
        }

        SourcesSection(
            sources = sources,
            providers = providers,
            labels = providerLabels,
            removing = removingProvider,
            onAddIptv = onAddIptv,
            onAddMediaServer = onAddMediaServer,
            onEditProvider = onEditProvider,
            onRenameProvider = viewModel::renameProvider,
            onRemoveProvider = { slot ->
                onRemoveProvider(slot)
                viewModel.removeProvider(slot)
            },
        )

        Text(
            text = "Sichern und übertragen",
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.padding(top = 8.dp),
        )
        Text(
            text = "Zugänge, Favoriten, Weiterschauen und Startseite per Handy in eine Datei sichern und auf einem anderen Gerät einspielen.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.widthIn(max = 760.dp),
        )
        Button(onClick = onBackup, colors = StreamHubButtons.secondary(), shape = StreamHubButtons.shape()) {
            Text(text = "Sichern oder einspielen")
        }

        Text(
            text = "Heimserver (optional)",
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.padding(top = 8.dp),
        )
        Text(
            text = "Mit einem Redis-Server im Heimnetz teilen sich mehrere Geräte Favoriten, " +
                "Weiterschauen und die gewählte Senderqualität. Ohne Server bleibt alles auf diesem " +
                "Gerät. Der Gesehen-Status von Titeln des Medienservers kommt ohnehin direkt vom Medienserver.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.widthIn(max = 760.dp),
        )

        Button(
            onClick = { viewModel.setEnabled(!settings.enabled) },
            colors = StreamHubButtons.secondary(),
            shape = StreamHubButtons.shape(),
        ) {
            Text(text = if (settings.enabled) "Abgleich: an" else "Abgleich: aus")
        }

        Text(
            text = "Server (Redis)",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 4.dp),
        )
        StreamHubTextField(
            value = address ?: settings.address,
            onValueChange = { address = it },
            placeholder = "z. B. 192.168.1.10:6379 – leer = kein Server",
            modifier = Modifier.fillMaxWidth().widthIn(max = 520.dp),
        )

        Button(
            onClick = {
                address?.let { viewModel.setAddress(it) }
                viewModel.syncNow()
            },
            colors = StreamHubButtons.primary(),
            shape = StreamHubButtons.shape(),
        ) {
            Text(text = if (syncState is SyncState.Running) "Gleiche ab…" else "Jetzt abgleichen")
        }

        Text(
            text = describe(syncState),
            style = MaterialTheme.typography.bodyMedium,
            color = if (syncState is SyncState.Failure) {
                MaterialTheme.colorScheme.error
            } else {
                MaterialTheme.colorScheme.onSurfaceVariant
            },
            modifier = Modifier.widthIn(max = 760.dp),
        )

        // Sprachbefehle kommen über den Heimserver an - ohne ihn gibt es nichts einzustellen.
        if (settings.hasServer) {
        Text(
            text = "Sprachsteuerung",
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.padding(top = 8.dp),
        )
        val room = appSettings.room.ifBlank { RemoteControl.defaultRoom() }
        Text(
            text = "Hermes schaltet über Home Assistant Sender um, hält an, spult und startet Filme oder " +
                "Serien. Dafür liegen Senderliste, Fernsehprogramm und was gerade läuft auf demselben " +
                "Server wie der Geräteabgleich - ohne Zugangsdaten.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.widthIn(max = 760.dp),
        )
        Button(
            onClick = { viewModel.setVoiceControl(!appSettings.voiceControl) },
            colors = StreamHubButtons.secondary(),
            shape = StreamHubButtons.shape(),
        ) {
            Text(text = if (appSettings.voiceControl) "Sprachsteuerung: an" else "Sprachsteuerung: aus")
        }
        Button(
            onClick = { viewModel.nextRoom(room) },
            colors = StreamHubButtons.secondary(),
            shape = StreamHubButtons.shape(),
        ) {
            Text(text = "Dieses Gerät steht im Raum: ${RemoteControl.roomLabel(room)}")
        }
        }

        if (sources.iptv) {
        Text(
            text = "Senderliste",
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.padding(top = 8.dp),
        )
        Text(
            text = channelReloadStatus
                ?: "Wird bei jedem App-Start und jede Nacht vom Anbieter geholt. Neue Sender im Paket? Dann hier neu laden.",
            style = MaterialTheme.typography.bodyMedium,
            color = if (channelReloadStatus?.startsWith("Senderliste nicht") == true) {
                MaterialTheme.colorScheme.error
            } else {
                MaterialTheme.colorScheme.onSurfaceVariant
            },
            modifier = Modifier.widthIn(max = 760.dp),
        )
        // Bleibt beim Laden stehen (nur ohne Wirkung) - sonst spränge der Fokus weg.
        Button(
            onClick = { if (!channelReloadRunning) onReloadChannels() },
            colors = StreamHubButtons.secondary(),
            shape = StreamHubButtons.shape(),
        ) {
            Text(text = if (channelReloadRunning) "Wird geladen…" else "Senderliste jetzt neu laden")
        }

        if (epgState != null) {
            Text(
                text = "Fernsehprogramm",
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(top = 8.dp),
            )
            Text(
                text = describeEpg(epgState),
                style = MaterialTheme.typography.bodyMedium,
                color = if (epgState is EpgImportState.Failed) {
                    MaterialTheme.colorScheme.error
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
                modifier = Modifier.widthIn(max = 760.dp),
            )
            // Bleibt auch beim Laden stehen (nur ohne Wirkung): verschwand er, sprang der Fokus auf
            // "Abgleich: an" - ein zweites OK hätte dann den Abgleich ausgeschaltet.
            val loading = epgState is EpgImportState.Running
            Button(
                onClick = { if (!loading) onRefreshEpg() },
                colors = StreamHubButtons.secondary(),
                shape = StreamHubButtons.shape(),
            ) {
                Text(text = if (loading) "Wird geladen…" else "Programm jetzt neu laden")
            }
        }
        }

        if (statusProvider != null) {
            StatusSection(statusProvider, appSettings.audioOutput)
        }

        Text(
            text = "Problem melden",
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.padding(top = 8.dp),
        )
        Text(
            text = "Etwas geht nicht oder die App ist abgestürzt? Hier gibt es einen fertigen Bericht fürs Handy, ohne Zugangsdaten. " +
                "Verschickt wird nichts von allein.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.widthIn(max = 760.dp),
        )
        Button(onClick = onReportProblem, colors = StreamHubButtons.secondary(), shape = StreamHubButtons.shape()) {
            Text(text = "Bericht aufs Handy holen")
        }

        Text(
            text = "App",
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.padding(top = 8.dp),
        )
        // Updates kommen vom Heimserver oder (öffentliche Ausgabe) von GitHub - sonst gibt es nichts zu suchen.
        if (settings.hasServer || BuildConfig.UPDATE_GITHUB_REPO.isNotBlank()) Button(
            onClick = onCheckForUpdates,
            colors = StreamHubButtons.secondary(),
            shape = StreamHubButtons.shape(),
        ) {
            Text(text = "Nach Update suchen")
        }
        if (updateStatus != null) {
            Text(
                text = updateStatus,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        // Neustart nur nach einem zweiten OK innerhalb weniger Sekunden - ein versehentlicher
        // Druck beim Durchscrollen soll die App nicht beenden.
        val context = LocalContext.current
        var restartArmed by remember { mutableStateOf(false) }
        LaunchedEffect(restartArmed) {
            if (restartArmed) {
                delay(RESTART_CONFIRM_MS)
                restartArmed = false
            }
        }
        Button(
            onClick = { if (restartArmed) restartApp(context) else restartArmed = true },
            colors = StreamHubButtons.secondary(),
            shape = StreamHubButtons.shape(),
        ) {
            Text(text = if (restartArmed) "Nochmal OK: App wird neu gestartet" else "App neu starten")
        }

        // Ohne Versionsanzeige sieht man am Gerät nie, welcher Stand gerade installiert ist.
        val version = remember {
            runCatching {
                context.packageManager.getPackageInfo(context.packageName, 0).versionName
            }.getOrNull().orEmpty()
        }
        Text(
            text = if (version.isEmpty()) "StreamHub" else "StreamHub $version",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 18.dp),
        )
    }
}

/** Streaming-Leiste der Startseite: ganz an/aus, jede App einzeln, Reihenfolge zurück auf Standard. */
@Composable
private fun StreamingAppsSection(
    installed: List<InstalledApp>,
    choice: StreamingAppChoice,
    rowShown: Boolean,
    onToggleRow: () -> Unit,
    onSetShown: (packageName: String, shown: Boolean) -> Unit,
    onResetOrder: () -> Unit,
) {
    var showAll by rememberSaveable { mutableStateOf(false) }
    val apps = remember(installed, choice.order) { StreamingApps.arrange(installed, choice.order) }
    // Oben: bekannte Anbieter und was beim Öffnen der Seite schon dazugeschaltet war. Nicht
    // nachführen - sonst verschwände eine eben abgeschaltete App samt Fokus aus der Liste.
    val (main, others) = remember(apps) { apps.partition { it.known || choice.isShown(it) } }

    Text(
        text = "Streaming-Apps",
        style = MaterialTheme.typography.titleMedium,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(top = 8.dp),
    )
    Text(
        text = "Leiste unter dem großen Bild der Startseite, mit den Streaming-Apps dieses Geräts. Neu installierte Anbieter " +
            "erscheinen von selbst. OK blendet eine App ein oder aus. Verschieben geht auf der Startseite: langes OK auf eine App.",
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.widthIn(max = 760.dp),
    )
    Button(onClick = onToggleRow, colors = StreamHubButtons.secondary(), shape = StreamHubButtons.shape()) {
        Text(text = if (rowShown) "Streaming-Leiste: an" else "Streaming-Leiste: aus")
    }
    if (main.isEmpty()) {
        Text(
            text = "Auf diesem Gerät wurde keine bekannte Streaming-App gefunden.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
    AppToggles(main, choice, onSetShown)
    // Immer da, aus demselben Grund wie "Startseite zurücksetzen".
    Button(onClick = onResetOrder, colors = StreamHubButtons.secondary(), shape = StreamHubButtons.shape()) {
        Text(text = if (choice.order.isEmpty()) "Reihenfolge: Standard" else "Reihenfolge zurücksetzen")
    }
    if (others.isNotEmpty()) {
        Button(onClick = { showAll = !showAll }, colors = StreamHubButtons.secondary(), shape = StreamHubButtons.shape()) {
            Text(text = if (showAll) "Andere Apps verbergen" else "Andere App hinzufügen (${others.size})")
        }
        if (showAll) AppToggles(others, choice, onSetShown)
    }
}

/** Apps zum An- und Abwählen, drei nebeneinander. */
@Composable
private fun AppToggles(apps: List<StreamingApp>, choice: StreamingAppChoice, onSetShown: (String, Boolean) -> Unit) {
    apps.chunked(3).forEach { row ->
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            row.forEach { app ->
                val shown = choice.isShown(app)
                Button(
                    onClick = { onSetShown(app.packageName, !shown) },
                    colors = StreamHubButtons.secondary(),
                    shape = StreamHubButtons.shape(),
                    modifier = Modifier.width(270.dp),
                ) {
                    Text(text = (if (shown) "✓  " else "–  ") + app.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

/** Welche Quellen eingerichtet sind - und Knöpfe, um eine fehlende nachzuholen. */
@Composable
private fun SourcesSection(
    sources: ConfiguredSources,
    providers: List<TvProvider>,
    labels: Map<Int, String>,
    removing: Int?,
    onAddIptv: () -> Unit,
    onAddMediaServer: () -> Unit,
    onEditProvider: (TvProvider) -> Unit,
    onRenameProvider: (slot: Int, name: String) -> Unit,
    onRemoveProvider: (slot: Int) -> Unit,
) {
    Text(
        text = "Quellen",
        style = MaterialTheme.typography.titleMedium,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(top = 8.dp),
    )
    Text(
        text = when {
            !sources.iptv -> "Fernsehanbieter: nicht eingerichtet"
            providers.size > 1 -> "Fernsehanbieter: ${providers.size} eingerichtet"
            else -> "Fernsehanbieter: eingerichtet"
        } +
            "  ·  " +
            (if (sources.mediaServer) "Medienserver: eingerichtet" else "Medienserver: nicht eingerichtet") +
            "  ·  " +
            (if (sources.share) "Netzwerkordner: eingerichtet" else "Netzwerkordner: nicht eingerichtet"),
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.widthIn(max = 760.dp),
    )
    if (!sources.iptv) {
        Button(onClick = onAddIptv, colors = StreamHubButtons.secondary(), shape = StreamHubButtons.shape()) {
            Text(text = "Fernsehanbieter einrichten (Xtream oder M3U-Liste)")
        }
    }
    providers.forEach { provider ->
        key(provider.slot) {
            ProviderEntry(
                provider = provider,
                label = labels[provider.slot].orEmpty(),
                removing = removing == provider.slot,
                onEdit = { onEditProvider(provider) },
                onRename = { onRenameProvider(provider.slot, it) },
                onRemove = { onRemoveProvider(provider.slot) },
            )
        }
    }
    if (providers.isNotEmpty() && providers.size < ProviderIds.SLOTS.count()) {
        Button(onClick = onAddIptv, colors = StreamHubButtons.secondary(), shape = StreamHubButtons.shape()) {
            Text(text = "Weiteren Fernsehanbieter hinzufügen")
        }
    }
    if (!sources.share) {
        Button(onClick = onAddIptv, colors = StreamHubButtons.secondary(), shape = StreamHubButtons.shape()) {
            Text(text = "Netzwerkordner einrichten (PC oder NAS)")
        }
    }
    if (!sources.mediaServer) {
        Button(onClick = onAddMediaServer, colors = StreamHubButtons.secondary(), shape = StreamHubButtons.shape()) {
            Text(text = "Medienserver einrichten (Emby oder Jellyfin)")
        }
    }
}

/** Ein eingerichteter Fernsehanbieter: Name und Server, darunter ändern, umbenennen, entfernen. */
@Composable
private fun ProviderEntry(
    provider: TvProvider,
    label: String,
    removing: Boolean,
    onEdit: () -> Unit,
    onRename: (String) -> Unit,
    onRemove: () -> Unit,
) {
    var newName by rememberSaveable { mutableStateOf<String?>(null) }
    var confirmRemoval by remember { mutableStateOf(false) }
    val nameFocus = remember { FocusRequester() }
    val host = TvProvider.hostOf(provider.credentials.serverUrl)
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(text = label, style = MaterialTheme.typography.titleSmall)
        Text(
            text = listOfNotNull(
                if (provider.credentials.isPlaylist) "M3U-Liste" else "Xtream",
                host.takeIf { it != label },
                "wird entfernt…".takeIf { removing },
            ).joinToString("  ·  "),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Button(onClick = { if (!removing) onEdit() }, colors = StreamHubButtons.secondary(), shape = StreamHubButtons.shape()) {
                Text(text = "Zugang ändern")
            }
            Button(
                onClick = { newName = if (newName == null) provider.name.orEmpty() else null },
                colors = StreamHubButtons.secondary(),
                shape = StreamHubButtons.shape(),
            ) {
                Text(text = if (newName == null) "Umbenennen" else "Nicht umbenennen")
            }
            Button(onClick = { if (!removing) confirmRemoval = true }, colors = StreamHubButtons.secondary(), shape = StreamHubButtons.shape()) {
                Text(text = "Entfernen")
            }
        }
        newName?.let { name ->
            LaunchedEffect(Unit) {
                withFrameNanos { }
                runCatching { nameFocus.requestFocus() }
            }
            StreamHubTextField(
                value = name,
                onValueChange = { newName = it },
                placeholder = "Name – leer = $host",
                modifier = Modifier.fillMaxWidth().widthIn(max = 520.dp).focusRequester(nameFocus),
            )
            Button(
                onClick = {
                    onRename(name)
                    newName = null
                },
                colors = StreamHubButtons.primary(),
                shape = StreamHubButtons.shape(),
            ) {
                Text(text = "Namen speichern")
            }
        }
    }
    if (confirmRemoval) {
        ContextMenu(
            title = "„$label“ entfernen?",
            subtitle = "Zugang, Sender, Filme, Serien, Favoriten und Verlauf dieses Anbieters werden von diesem Gerät gelöscht.",
            subtitleLines = 3,
            actions = listOf(
                MenuAction("Behalten", R.drawable.ic_replay) {},
                MenuAction("Entfernen", R.drawable.ic_close, onRemove),
            ),
            onDismiss = { confirmRemoval = false },
        )
    }
}

private const val RESTART_CONFIRM_MS = 4_000L

/**
 * App ganz beenden und frisch starten (wie Ausschalten und wieder Öffnen): neue Aufgabe mit dem
 * Startbildschirm anlegen, dann den Prozess beenden - so starten auch Datenbank, Player und alle
 * Hintergrunddienste neu. Das Gerät selbst neu zu starten darf eine normale App nicht.
 */
private fun restartApp(context: Context) {
    val pm = context.packageManager
    val launch = pm.getLeanbackLaunchIntentForPackage(context.packageName) ?: pm.getLaunchIntentForPackage(context.packageName) ?: return
    val component = launch.component ?: return
    context.startActivity(Intent.makeRestartActivityTask(component))
    Runtime.getRuntime().exit(0)
}

private fun describe(state: SyncState): String {
    val clock = SimpleDateFormat("HH:mm:ss", Locale.GERMANY)
    return when (state) {
        SyncState.Idle -> "Noch nicht abgeglichen."
        SyncState.Running -> "Läuft…"
        is SyncState.Success ->
            "${clock.format(Date(state.at))} · ${state.pulled} übernommen, ${state.pushed} gesendet"
        is SyncState.Failure -> "${clock.format(Date(state.at))} · fehlgeschlagen: ${state.message}"
    }
}

internal fun describeEpg(state: EpgImportState): String {
    val stamp = SimpleDateFormat("dd.MM. HH:mm", Locale.GERMANY)
    return when (state) {
        EpgImportState.Never -> "Noch nicht geladen - passiert automatisch kurz nach dem Start."
        is EpgImportState.Running -> "Wird geladen… ${"%,d".format(Locale.GERMANY, state.programmes)} Sendungen"
        is EpgImportState.Done ->
            "Stand ${stamp.format(Date(state.finishedAt))} · ${"%,d".format(Locale.GERMANY, state.programmes)} Sendungen · " +
                "wird jede Nacht gegen 4 Uhr aufgefrischt"
        is EpgImportState.Failed -> buildString {
            append("Laden fehlgeschlagen: ").append(state.message)
            if (state.lastSuccessAt > 0) append(" (es gilt der Stand vom ").append(stamp.format(Date(state.lastSuccessAt))).append(")")
        }
    }
}

/** Alles Wichtige auf einen Blick - für die Fehlersuche, ohne an die Geräte heranzumüssen. */
@Composable
private fun StatusSection(statusProvider: suspend () -> StatusReport, audioOutput: AudioOutputMode) {
    val scope = rememberCoroutineScope()
    var report by remember { mutableStateOf<StatusReport?>(null) }
    var deviceLines by remember { mutableStateOf<List<StatusLine>>(emptyList()) }
    var loading by remember { mutableStateOf(false) }
    val view = LocalView.current
    val context = LocalContext.current
    fun reload() {
        if (loading) return
        loading = true
        scope.launch {
            // Bildschirm, HDR und Ton parallel zum Konto - die Display-Abfragen warten eine eben
            // erst angeforderte Umschaltung ab (beim Verlassen des Players geht es zurück aufs Menü).
            // runCatching IM async: ein Fehler dort bräche sonst die ganze Coroutine ab (und die App).
            val device = async { runCatching { deviceStatusLines(context, view.display, audioOutput) }.getOrDefault(emptyList()) }
            report = runCatching { statusProvider() }.getOrNull()
            deviceLines = device.await()
            loading = false
        }
    }
    LaunchedEffect(Unit) { reload() }

    Text(
        text = "Status",
        style = MaterialTheme.typography.titleMedium,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(top = 8.dp),
    )
    val current = report
    if (current == null) {
        Text(
            text = if (loading) "Wird geprüft…" else "Status nicht verfügbar.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    } else {
        (current.lines + deviceLines).forEach { line ->
            Text(
                text = "${line.label}: ${line.value}",
                style = MaterialTheme.typography.bodyMedium,
                color = if (line.warn) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.widthIn(max = 820.dp),
            )
        }
        if (current.log.isNotEmpty()) {
            Text(
                text = "Fehlerprotokoll (neueste zuerst)",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 6.dp),
            )
            current.log.forEach { (time, kind, text) ->
                Text(
                    text = "${time.substringAfter(' ').take(5)}  $kind: $text",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.widthIn(max = 820.dp),
                )
            }
        }
    }
    // Bleibt beim Prüfen stehen (nur ohne Wirkung) - sonst spränge der Fokus weg.
    Button(
        onClick = { reload() },
        colors = StreamHubButtons.secondary(),
        shape = StreamHubButtons.shape(),
    ) {
        Text(text = if (loading) "Wird geprüft…" else "Status aktualisieren")
    }
}

/**
 * Was das Gerät kann: Bildmodi, HDR, Tonformate über HDMI, eigene Decoder und FFmpeg. Nie auf dem
 * Hauptthread und nie mitten in einer HDMI-Umschaltung - auf dem Fire TV blockiert dann jeder
 * Display-Aufruf ~6,6 s (siehe DisplayModeSwitcher). Während der Wiedergabe gibt es die Seite nicht.
 */
internal suspend fun deviceStatusLines(context: Context, display: Display?, audioOutput: AudioOutputMode): List<StatusLine> {
    val sinceSwitch = SystemClock.elapsedRealtime() - DisplayModeSwitcher.lastRequestAt
    if (DisplayModeSwitcher.lastRequestAt > 0 && sinceSwitch < DisplayModeSwitcher.SETTLE_MS) {
        delay(DisplayModeSwitcher.SETTLE_MS - sinceSwitch)
    }
    return withContext(Dispatchers.Default) {
        buildList {
            // Bildschirm: welche Modi Fire OS / Android der App anbietet - erklärt, ob 24 Hz möglich ist.
            display?.let { d ->
                val mode = d.mode
                val rates = d.supportedModes
                    .filter { it.physicalWidth == mode.physicalWidth && it.physicalHeight == mode.physicalHeight }
                    .map { it.refreshRate }
                    .distinct()
                    .sortedDescending()
                    .joinToString(" / ") { formatHz(it) }
                add(StatusLine("Bildschirm", "${mode.physicalWidth}×${mode.physicalHeight} · ${formatHz(mode.refreshRate)} Hz · angeboten: $rates Hz"))
                add(StatusLine("HDR", describeHdr(d)))
            }

            val hdmi = AudioOutput.currentCapabilities(context)
            val passthrough = AudioOutput.passthroughNames(hdmi)
            // Ohne Meldung vom HDMI-Gerät setzt Media3 eine Standard-Kanalzahl ein - die sagt nichts.
            val channels = hdmi.maxChannelCount.takeIf { it != AudioCapabilities.DEFAULT_AUDIO_CAPABILITIES.maxChannelCount }
            add(
                StatusLine(
                    "Ton über HDMI",
                    if (passthrough.isEmpty()) {
                        "nur PCM" + (channels?.let { " (bis $it Kanäle)" } ?: "") + " – Dolby/DTS dekodiert StreamHub selbst"
                    } else {
                        (listOf("PCM" + (channels?.let { " bis $it Kanäle" } ?: "")) + passthrough).joinToString(" · ")
                    },
                ),
            )
            add(StatusLine("Tonausgabe", "${audioOutput.label} – ${audioOutput.hint}"))
            if (audioOutput == AudioOutputMode.RECEIVER) {
                val remembered = AudioOutput.rememberedReceiverNames(context)
                add(
                    StatusLine(
                        "Receiver (gemerkt)",
                        remembered?.joinToString(" · ") ?: "noch nichts – HDMI hat bisher nur PCM gemeldet",
                        warn = remembered == null,
                    ),
                )
            }
            val device = AudioOutput.deviceDecoderNames()
            add(StatusLine("Decoder im Gerät", device.joinToString(" · ").ifEmpty { "keine für Dolby/DTS" }))
            val ffmpeg = AudioOutput.ffmpegInfo()
            add(
                if (ffmpeg == null) {
                    StatusLine("FFmpeg", "nicht geladen – Formate ohne Decoder bleiben stumm", warn = true)
                } else {
                    StatusLine("FFmpeg ${ffmpeg.first}", ffmpeg.second.joinToString(" · "))
                },
            )
        }
    }
}

/** "HDR10 · HLG · Dolby Vision · bis 1000 cd/m²" - was der Fernseher dem Gerät meldet. */
private fun describeHdr(display: Display): String {
    val caps = display.hdrCapabilities ?: return "keine Angabe"
    val types = caps.supportedHdrTypes.sorted().map { type ->
        when (type) {
            Display.HdrCapabilities.HDR_TYPE_HDR10 -> "HDR10"
            Display.HdrCapabilities.HDR_TYPE_HLG -> "HLG"
            Display.HdrCapabilities.HDR_TYPE_DOLBY_VISION -> "Dolby Vision"
            4 -> "HDR10+" // HDR_TYPE_HDR10_PLUS, erst ab API 29 als Konstante
            else -> "Typ $type"
        }
    }
    if (types.isEmpty()) return "kein HDR (der Fernseher meldet keins)"
    val luminance = caps.desiredMaxLuminance.takeIf { it > 0f && it < 100_000f }?.let { " · bis ${it.toInt()} cd/m²" }.orEmpty()
    return types.joinToString(" · ") + luminance
}

/** 59,94 bzw. 50 - zwei Stellen nur, wenn sie etwas sagen. */
private fun formatHz(rate: Float): String {
    val text = String.format(Locale.GERMANY, "%.2f", rate)
    return text.removeSuffix(",00")
}
