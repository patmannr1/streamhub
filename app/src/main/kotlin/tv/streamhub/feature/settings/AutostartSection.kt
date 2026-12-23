package tv.streamhub.feature.settings

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import tv.streamhub.core.autostart.Autostart

/** Schalter "Autostart" samt der Erlaubnis, die neuere Geräte dafür verlangen. */
@Composable
internal fun AutostartSection(enabled: Boolean, onChange: (Boolean) -> Unit) {
    val context = LocalContext.current
    var permissionMissing by remember { mutableStateOf(Autostart.needsPermission(context)) }
    var noPermissionPage by remember { mutableStateOf(false) }
    // Zurück von der Einstellungsseite des Geräts.
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { permissionMissing = Autostart.needsPermission(context) }

    SettingsButton(if (enabled) "Autostart: StreamHub öffnet sich beim Einschalten" else "Autostart: aus") { onChange(!enabled) }
    if (!enabled) return
    if (permissionMissing) {
        SettingsHint(
            text = "Es fehlt noch die Erlaubnis „Über anderen Apps einblenden“: Auf der nächsten Seite StreamHub suchen und " +
                "einschalten. Ohne sie darf StreamHub auf deinem Gerät nicht von selbst nach vorn kommen.",
            warning = true,
        )
        SettingsButton("Erlaubnis erteilen", primary = true) { noPermissionPage = !Autostart.openPermissionPage(context) }
        if (noPermissionPage) {
            SettingsHint(
                text = "Dein Gerät hat dafür keine Einstellungsseite. Es geht dann nur mit ADB: " +
                    "adb shell appops set ${context.packageName} SYSTEM_ALERT_WINDOW allow",
                warning = true,
            )
        }
    } else {
        SettingsHint(
            text = "StreamHub öffnet sich, sobald das Gerät aufwacht oder neu startet. Spielt dann schon eine andere App, " +
                "bleibt es im Hintergrund.",
        )
    }
}
