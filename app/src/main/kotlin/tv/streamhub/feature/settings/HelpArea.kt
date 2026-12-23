package tv.streamhub.feature.settings

import android.content.Context
import android.content.Intent
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import tv.streamhub.BuildConfig
import tv.streamhub.core.player.AudioOutputMode

private const val RESTART_CONFIRM_MS = 4_000L

/** "Hilfe und Info": Version und Update, Neustart, Bericht fürs Handy, Status. */
@Composable
internal fun HelpArea(
    canUpdate: Boolean,
    updateStatus: String?,
    onCheckForUpdates: () -> Unit,
    back: SettingsReturn,
    onReportProblem: () -> Unit,
    statusProvider: (suspend () -> StatusReport)?,
    audioOutput: AudioOutputMode,
) {
    SettingsHeading("App")
    // Ohne Versionsanzeige sieht man am Gerät nie, welcher Stand gerade installiert ist.
    SettingsHint("StreamHub ${BuildConfig.VERSION_NAME}")
    if (canUpdate) SettingsButton("Nach Update suchen", onClick = onCheckForUpdates)
    if (updateStatus != null) SettingsHint(updateStatus)
    RestartButton()

    SettingsHeading("Etwas geht nicht?")
    SettingsButton("Bericht aufs Handy holen", modifier = back.modifier("report")) { back.leave("report", onReportProblem) }
    SettingsHint(
        "Etwas geht nicht oder die App ist abgestürzt? Hier gibt es einen fertigen Bericht fürs Handy, ohne Zugangsdaten. " +
            "Verschickt wird nichts von allein.",
    )

    if (statusProvider != null) StatusSection(statusProvider, audioOutput)
}

/**
 * Neustart nur nach einem zweiten OK innerhalb weniger Sekunden - ein versehentlicher Druck beim
 * Durchscrollen soll die App nicht beenden.
 */
@Composable
private fun RestartButton() {
    val context = LocalContext.current
    var armed by remember { mutableStateOf(false) }
    LaunchedEffect(armed) {
        if (armed) {
            delay(RESTART_CONFIRM_MS)
            armed = false
        }
    }
    SettingsButton(if (armed) "Nochmal OK: App wird neu gestartet" else "App neu starten") {
        if (armed) restartApp(context) else armed = true
    }
}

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

    SettingsHeading("Status")
    // Über den Zeilen: von hier aus blättert Runter durch Status und Protokoll (siehe readOn).
    // Bleibt beim Prüfen stehen (nur ohne Wirkung) - sonst spränge der Fokus weg.
    SettingsButton(if (loading) "Wird geprüft…" else "Status aktualisieren") { reload() }
    val current = report
    if (current == null) {
        SettingsHint(if (loading) "Wird geprüft…" else "Status nicht verfügbar.")
        return
    }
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
