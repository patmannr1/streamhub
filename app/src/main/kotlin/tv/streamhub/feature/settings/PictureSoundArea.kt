package tv.streamhub.feature.settings

import androidx.compose.runtime.Composable
import tv.streamhub.core.player.TrackLanguages
import tv.streamhub.core.settings.AppSettings

/** "Bild, Ton, Untertitel": Bildwiederholrate, Sprachen, Tonausgabe, Aussehen der Untertitel. */
@Composable
internal fun PictureSoundArea(viewModel: SettingsViewModel, appSettings: AppSettings) {
    SettingsHeading("Bild")
    SettingsButton(
        if (appSettings.matchFrameRate) {
            "Bildwiederholrate: an die Sendung anpassen"
        } else {
            "Bildwiederholrate: wie im System eingestellt"
        },
    ) { viewModel.setMatchFrameRate(!appSettings.matchFrameRate) }
    if (appSettings.matchFrameRate) {
        SettingsButton("Menüs in der Rate der Sender: ${if (appSettings.menusAtChannelRate) "an" else "aus"}") {
            viewModel.setMenusAtChannelRate(!appSettings.menusAtChannelRate)
        }
        SettingsHint(
            "Sender starten dann schneller, weil der Fernseher nicht jedes Mal umschalten muss. " +
                "Dafür wird das Bild beim Öffnen und Verlassen von StreamHub kurz schwarz.",
        )
    }

    val languages = appSettings.trackLanguages
    SettingsHeading("Ton")
    SettingsChoice("Sprache", TrackLanguages.AUDIO_CHOICES, languages.audio, TrackLanguages::name) { viewModel.setTrackLanguages(languages.copy(audio = it)) }
    SettingsHint(
        if (languages.audio == TrackLanguages.ORIGINAL) {
            "Welche Tonspur das Original ist, verraten nur wenige Filme. StreamHub nimmt Englisch, sonst die erste andere Sprache als Deutsch."
        } else {
            "Gibt es einen Film nicht in dieser Sprache, läuft er auf Deutsch, sonst auf Englisch.".takeIf { languages.audio != "de" }
                ?: "Gibt es einen Film nicht auf Deutsch, läuft er auf Englisch."
        } + " Im Player kannst du jederzeit umschalten.",
    )
    SettingsButton("Tonausgabe: ${appSettings.audioOutput.label}") { viewModel.nextAudioOutput(appSettings.audioOutput) }
    SettingsHint(appSettings.audioOutput.hint.replaceFirstChar { it.uppercase() } + ".")

    SubtitleSection(
        look = appSettings.subtitleLook,
        onChange = viewModel::setSubtitleLook,
        languages = languages,
        onLanguages = viewModel::setTrackLanguages,
    )
}
