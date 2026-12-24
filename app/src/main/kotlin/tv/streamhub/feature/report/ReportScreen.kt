package tv.streamhub.feature.report

import android.content.Context
import android.os.Build
import android.view.Display
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Button
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.flow.first
import tv.streamhub.BuildConfig
import tv.streamhub.core.designsystem.StreamHubButtons
import tv.streamhub.core.diagnostics.EventLog
import tv.streamhub.core.diagnostics.LastCrash
import tv.streamhub.core.diagnostics.ProblemReport
import tv.streamhub.core.epg.EpgImportState
import tv.streamhub.core.repository.XtreamRepository
import tv.streamhub.core.security.CredentialsStore
import tv.streamhub.core.settings.AppSettings
import tv.streamhub.core.sync.SyncSettingsStore
import tv.streamhub.feature.phone.PhoneLink
import tv.streamhub.feature.phone.PhonePanel
import tv.streamhub.feature.phone.rememberPhoneLink
import tv.streamhub.feature.settings.describeEpg
import tv.streamhub.feature.settings.deviceStatusLines

/** "Problem melden": der Bericht entsteht hier, gelesen und weitergegeben wird er am Handy. */
@Composable
fun ReportScreen(reportProvider: suspend (Context, Display?) -> String, onClose: () -> Unit) {
    val context = LocalContext.current
    val view = LocalView.current
    val report by produceState<String?>(initialValue = null) { value = reportProvider(context, view.display) }
    val crash by produceState<LastCrash?>(initialValue = null) { value = EventLog.lastCrash() }
    val closeFocus = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        withFrameNanos { }
        runCatching { closeFocus.requestFocus() }
    }

    Row(
        modifier = Modifier.fillMaxSize(),
        horizontalArrangement = Arrangement.spacedBy(56.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.width(520.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Text(text = "Problem melden", style = MaterialTheme.typography.headlineSmall)
            Text(
                text = "Scanne den Code mit dem Handy. Dort steht ein fertiger Bericht: kurz dazuschreiben, was passiert ist, " +
                    "Text kopieren und weitergeben.",
                style = MaterialTheme.typography.bodyMedium,
            )
            Text(
                text = "Im Bericht stehen App-Version, Gerät, Bild- und Tonformate, die Art deiner Quellen, der letzte Absturz " +
                    "und die letzten Meldungen der App. Zugangsdaten, Adressen und Titel werden vorher entfernt.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                text = "Verschickt wird nichts von allein – das machst nur du selbst.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.primary,
            )
            crash?.let {
                Text(
                    text = "Letzter Absturz: ${formatCrashTime(it.at)}",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Button(
                onClick = onClose,
                colors = StreamHubButtons.secondary(),
                shape = StreamHubButtons.shape(),
                modifier = Modifier.padding(top = 4.dp).focusRequester(closeFocus),
            ) {
                Text(text = "Fertig")
            }
        }
        val text = report
        // Erst mit fertigem Bericht anbieten - sonst wäre die Seite beim ersten Öffnen leer.
        val link = if (text == null) {
            PhoneLink.Starting
        } else {
            rememberPhoneLink(remember(text) { ReportPhonePages(text, BuildConfig.VERSION_NAME, BuildConfig.UPDATE_GITHUB_REPO) })
        }
        PhonePanel(
            link = link,
            title = "Bericht aufs Handy",
            hint = "Mit der Handykamera scannen. Das Handy muss im selben WLAN sein.",
            connectedText = "Der Bericht ist auf dem Handy. Lass diese Seite offen, bis du ihn kopiert hast.",
        )
    }
}

private fun formatCrashTime(at: Long): String = SimpleDateFormat("dd.MM.yyyy 'um' HH:mm", Locale.GERMANY).format(Date(at))

/** Sammelt alles für den Bericht und entfernt, was niemanden etwas angeht (siehe [ProblemReport]). */
suspend fun buildProblemReport(
    context: Context,
    display: Display?,
    settings: AppSettings,
    repository: XtreamRepository,
    credentialsStore: CredentialsStore,
    syncSettingsStore: SyncSettingsStore,
    epgState: EpgImportState,
): String {
    val providers = credentialsStore.providers.first()
    val emby = credentialsStore.embyCredentials.first()
    val share = credentialsStore.shareCredentials.first()
    val homeServer = syncSettingsStore.settings.first().address
    val facts = buildList {
        add("StreamHub" to "${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE}, ${BuildConfig.FLAVOR})")
        add("Gerät" to "${Build.MANUFACTURER} ${Build.MODEL}")
        add("Android" to "${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT}, ${Build.SUPPORTED_ABIS.firstOrNull().orEmpty()})")
        add(
            "Eingerichtet" to (
                providers.map { if (it.credentials.isPlaylist) "M3U-Liste" else "IPTV-Anbieter (Xtream)" } +
                    listOfNotNull(
                        emby?.let { "Medienserver" },
                        share?.let { "Netzwerkordner" },
                        homeServer.takeIf { it.isNotBlank() }?.let { "Heimserver" },
                    )
                ).joinToString(", ").ifEmpty { "nichts" },
        )
        if (providers.isNotEmpty()) {
            add("Sender" to (runCatching { repository.channelCount().toString() }.getOrNull() ?: "unbekannt"))
            add("Fernsehprogramm" to describeEpg(epgState))
        }
        add("Bildwiederholrate anpassen" to if (settings.matchFrameRate) "an" else "aus")
        if (settings.matchFrameRate) add("Menüs in der Rate der Sender" to if (settings.menusAtChannelRate) "an" else "aus")
        runCatching { deviceStatusLines(context, display, settings.audioOutput) }.getOrNull()?.forEach { add(it.label to it.value) }
        add("Erstellt" to SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.GERMANY).format(Date()))
    }
    return ProblemReport.build(
        facts = facts,
        crash = EventLog.lastCrash()?.let { SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.GERMANY).format(Date(it.at)) to it.text },
        log = EventLog.recentLocal(REPORT_LOG_ENTRIES),
        secrets = ProblemReport.secretsOf(
            *providers.flatMap { (_, access) -> listOf(access.serverUrl, access.username, access.password, access.playlistUrl, access.epgUrl) }
                .toTypedArray(),
            emby?.serverUrl, emby?.username, emby?.password,
            share?.address, share?.username, share?.password,
            homeServer,
        ),
    )
}

private const val REPORT_LOG_ENTRIES = 60
