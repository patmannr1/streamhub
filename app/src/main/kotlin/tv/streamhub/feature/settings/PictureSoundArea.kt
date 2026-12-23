package tv.streamhub.feature.settings

import androidx.compose.runtime.Composable
import tv.streamhub.core.settings.AppSettings

/** "Bild, Ton, Untertitel": Bildwiederholrate, Tonausgabe, Aussehen der Untertitel. */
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

    SettingsHeading("Ton")
    SettingsButton("Tonausgabe: ${appSettings.audioOutput.label}") { viewModel.nextAudioOutput(appSettings.audioOutput) }
    SettingsHint(appSettings.audioOutput.hint.replaceFirstChar { it.uppercase() } + ".")

    SubtitleSection(look = appSettings.subtitleLook, onChange = viewModel::setSubtitleLook)
}
