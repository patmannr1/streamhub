package tv.streamhub.feature.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.text.Cue
import androidx.media3.ui.SubtitleView
import tv.streamhub.core.designsystem.StreamHubShapes
import tv.streamhub.core.player.SubtitleLook
import tv.streamhub.core.player.SubtitleMode
import tv.streamhub.core.player.TrackLanguages
import tv.streamhub.core.player.applyLook

/** Wann und in welcher Sprache Untertitel erscheinen, wie sie aussehen und daneben ein Beispiel im Seitenverhältnis des Fernsehers. */
@Composable
internal fun SubtitleSection(
    look: SubtitleLook,
    onChange: (SubtitleLook) -> Unit,
    languages: TrackLanguages,
    onLanguages: (TrackLanguages) -> Unit,
) {
    SettingsHeading("Untertitel")
    SettingsChoice("Anzeigen", SubtitleMode.entries, languages.subtitleMode, SubtitleMode::label) { onLanguages(languages.copy(subtitleMode = it)) }
    if (languages.subtitleMode == SubtitleMode.FOREIGN || languages.subtitleMode == SubtitleMode.ALWAYS) {
        SettingsChoice("Sprache", TrackLanguages.SUBTITLE_CHOICES, languages.subtitles, TrackLanguages::name) { onLanguages(languages.copy(subtitles = it)) }
    }
    SettingsHint(
        when (languages.subtitleMode) {
            SubtitleMode.AUTO -> "Untertitel erscheinen nur, wo der Film oder Sender sie selbst vorgibt."
            SubtitleMode.FOREIGN -> "Untertitel erscheinen, wenn der Ton in einer anderen Sprache läuft."
            SubtitleMode.ALWAYS -> "Untertitel erscheinen immer, wenn es sie in dieser Sprache gibt."
            SubtitleMode.NEVER -> "Untertitel erscheinen nur, wenn du sie im Player einschaltest."
        } + " Gilt ab der nächsten Wiedergabe.",
    )
    Row(horizontalArrangement = Arrangement.spacedBy(24.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(verticalArrangement = Arrangement.spacedBy(14.dp), modifier = Modifier.widthIn(min = 300.dp)) {
            SettingsButton("Größe: ${look.size.label}") { onChange(look.nextSize()) }
            SettingsButton("Farbe: ${look.color.label}") { onChange(look.nextColor()) }
            SettingsButton("Hintergrund: ${look.background.label}") { onChange(look.nextBackground()) }
        }
        SubtitlePreview(look)
    }
    SettingsHint(
        "Gilt für alle Untertitel aus Text. Untertitel, die als fertige Bilder kommen (viele Fernsehsender, Blu-rays), " +
            "lassen sich nicht umgestalten.",
    )
}

/** Dieselbe Ansicht wie im Player: die Schriftgröße richtet sich nach der Bildhöhe, das Verhältnis stimmt also. */
@Composable
private fun SubtitlePreview(look: SubtitleLook) {
    Box(
        modifier = Modifier
            .size(width = 288.dp, height = 162.dp)
            .clip(StreamHubShapes.field)
            // Links dunkel, rechts hell - so sieht man, ob die Schrift auch vor hellem Bild lesbar bleibt.
            .background(Brush.horizontalGradient(listOf(Color(0xFF2B3A4A), Color(0xFF8FA3B0), Color(0xFFD9D2C0)))),
    ) {
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { context ->
                SubtitleView(context).apply {
                    isFocusable = false
                    setCues(listOf(Cue.Builder().setText("So sehen deine\nUntertitel aus.").build()))
                }
            },
            update = { view -> view.applyLook(look) },
        )
    }
}
