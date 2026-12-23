package tv.streamhub.feature.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import tv.streamhub.core.festive.Festival
import tv.streamhub.core.settings.AppSettings
import tv.streamhub.feature.festive.FestiveStyle

private const val PREVIEW_KEY = "preview_"

/** "Allgemein": was beim Einschalten passiert, Bildschirmschoner, Deko, fehlende Beschreibungen. */
@Composable
internal fun GeneralArea(
    viewModel: SettingsViewModel,
    appSettings: AppSettings,
    iptv: Boolean,
    back: SettingsReturn,
    onPreviewFestival: (Festival, FestiveStyle) -> Unit,
) {
    SettingsHeading("Start")
    // Mit dem letzten Sender starten kann nur, wer einen Fernsehanbieter hat.
    if (iptv) {
        SettingsButton(
            if (appSettings.startWithLastChannel) "Beim Start: zuletzt gesehenen Sender abspielen" else "Beim Start: Startseite",
        ) { viewModel.setStartWithLastChannel(!appSettings.startWithLastChannel) }
    }
    AutostartSection(enabled = appSettings.autostart, onChange = viewModel::setAutostart)

    SettingsHeading("Bildschirmschoner und Deko")
    SettingsButton(
        if (appSettings.screensaverMinutes <= 0) {
            "Bildschirmschoner: aus"
        } else {
            "Bildschirmschoner: nach ${appSettings.screensaverMinutes} Minuten ohne Tastendruck"
        },
    ) { viewModel.nextScreensaver(appSettings.screensaverMinutes) }
    SettingsButton(if (appSettings.festiveDecor) "Festliche Deko: automatisch" else "Festliche Deko: aus") {
        viewModel.setFestiveDecor(!appSettings.festiveDecor)
    }
    SettingsHint("Schmückt Startseite und Bildschirmschoner zu Weihnachten, Silvester und Ostern.")
    // Nach einer Vorschau auf der Startseite steht man wieder bei ihrem Knopf - dann gleich aufgeklappt.
    var showPreviews by rememberSaveable { mutableStateOf(back.spot?.key?.startsWith(PREVIEW_KEY) == true) }
    SettingsButton(if (showPreviews) "Vorschau schließen" else "Vorschau ansehen") { showPreviews = !showPreviews }
    if (showPreviews) {
        Festival.entries.forEach { festival ->
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(text = festival.label, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.width(120.dp))
                val key = PREVIEW_KEY + festival.name
                SettingsButton("Startseite", modifier = back.modifier(key)) {
                    back.leave(key) { onPreviewFestival(festival, FestiveStyle.HOME) }
                }
                // Der Bildschirmschoner legt sich nur darüber, die Einstellungen bleiben stehen.
                SettingsButton("Bildschirmschoner") { onPreviewFestival(festival, FestiveStyle.SCREENSAVER) }
            }
        }
    }

    SettingsHeading("Filme und Serien")
    SettingsButton(if (appSettings.externalPlots) "Fehlende Beschreibungen: ergänzen" else "Fehlende Beschreibungen: leer lassen") {
        viewModel.setExternalPlots(!appSettings.externalPlots)
    }
    SettingsHint(
        "Hat dein Anbieter zu einem Film oder einer Serie keinen Text, holt StreamHub ihn aus der deutschen Wikipedia, " +
            "bei Serien notfalls auf Englisch von TVmaze. Übermittelt werden nur Titel und Jahr.",
    )
    Text(
        text = "Texte von Wikipedia und TVmaze: Auszüge, Lizenz CC BY-SA 4.0 (creativecommons.org/licenses/by-sa/4.0)",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.widthIn(max = 760.dp),
    )
}
