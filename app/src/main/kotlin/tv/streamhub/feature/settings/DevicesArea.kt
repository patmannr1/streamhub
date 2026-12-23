package tv.streamhub.feature.settings

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.unit.dp
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import tv.streamhub.core.designsystem.StreamHubTextField
import tv.streamhub.core.remote.RemoteControl
import tv.streamhub.core.settings.AppSettings
import tv.streamhub.core.sync.SyncSettings
import tv.streamhub.core.sync.SyncState

/** "Geräte und Sicherung": sichern und übertragen, Abgleich über den Heimserver, Sprachsteuerung. */
@Composable
internal fun DevicesArea(
    viewModel: SettingsViewModel,
    appSettings: AppSettings,
    settings: SyncSettings,
    syncState: SyncState,
    back: SettingsReturn,
    onBackup: () -> Unit,
) {
    SettingsHeading("Sichern und übertragen")
    SettingsButton("Sichern oder einspielen", modifier = back.modifier("backup")) { back.leave("backup", onBackup) }
    SettingsHint("Zugänge, Favoriten, Weiterschauen und Startseite per Handy in eine Datei sichern und auf einem anderen Gerät einspielen.")

    SettingsHeading("Heimserver (optional)")
    SettingsHint(
        "Mit einem Redis-Server im Heimnetz teilen sich mehrere Geräte Favoriten, " +
            "Weiterschauen und die gewählte Senderqualität. Ohne Server bleibt alles auf diesem " +
            "Gerät. Der Gesehen-Status von Titeln des Medienservers kommt ohnehin direkt vom Medienserver.",
    )
    SettingsButton(if (settings.enabled) "Abgleich: an" else "Abgleich: aus") { viewModel.setEnabled(!settings.enabled) }

    // null = Adresse wird gerade nicht geändert.
    var address by rememberSaveable { mutableStateOf<String?>(null) }
    val addressFocus = remember { FocusRequester() }
    SettingsButton(
        when {
            address != null -> "Adresse nicht ändern"
            settings.hasServer -> "Serveradresse ändern"
            else -> "Server eintragen"
        },
    ) { address = if (address == null) settings.address else null }
    address?.let { typed ->
        LaunchedEffect(Unit) {
            withFrameNanos { }
            runCatching { addressFocus.requestFocus() }
        }
        StreamHubTextField(
            value = typed,
            onValueChange = { address = it },
            placeholder = "z. B. 192.168.1.10:6379 – leer = kein Server",
            modifier = Modifier.fillMaxWidth().widthIn(max = 520.dp).focusRequester(addressFocus),
        )
    } ?: SettingsHint(if (settings.hasServer) "Server: ${settings.address}" else "Kein Server eingetragen.")
    SettingsButton(
        when {
            syncState is SyncState.Running -> "Gleiche ab…"
            address != null -> "Speichern und abgleichen"
            else -> "Jetzt abgleichen"
        },
        primary = true,
    ) {
        viewModel.syncNow(newAddress = address)
        address = null
    }
    SettingsHint(describe(syncState), warning = syncState is SyncState.Failure)

    // Sprachbefehle kommen über den Heimserver an - ohne ihn gibt es nichts einzustellen.
    if (settings.hasServer) {
        val room = appSettings.room.ifBlank { RemoteControl.defaultRoom() }
        SettingsHeading("Sprachsteuerung")
        SettingsHint(
            "Hermes schaltet über Home Assistant Sender um, hält an, spult und startet Filme oder " +
                "Serien. Dafür liegen Senderliste, Fernsehprogramm und was gerade läuft auf demselben " +
                "Server wie der Geräteabgleich - ohne Zugangsdaten.",
        )
        SettingsButton(if (appSettings.voiceControl) "Sprachsteuerung: an" else "Sprachsteuerung: aus") {
            viewModel.setVoiceControl(!appSettings.voiceControl)
        }
        SettingsButton("Dieses Gerät steht im Raum: ${RemoteControl.roomLabel(room)}") { viewModel.nextRoom(room) }
    }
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
