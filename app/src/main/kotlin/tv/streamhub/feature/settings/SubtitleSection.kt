package tv.streamhub.feature.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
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
import androidx.tv.material3.Button
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import tv.streamhub.core.designsystem.StreamHubButtons
import tv.streamhub.core.designsystem.StreamHubShapes
import tv.streamhub.core.player.SubtitleLook
import tv.streamhub.core.player.applyLook

/** Größe, Farbe und Hintergrund der Untertitel, daneben ein Beispiel im Seitenverhältnis des Fernsehers. */
@Composable
internal fun SubtitleSection(look: SubtitleLook, onChange: (SubtitleLook) -> Unit) {
    Text(
        text = "Untertitel",
        style = MaterialTheme.typography.titleMedium,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(top = 8.dp),
    )
    Row(horizontalArrangement = Arrangement.spacedBy(24.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(verticalArrangement = Arrangement.spacedBy(14.dp), modifier = Modifier.widthIn(min = 360.dp)) {
            LookButton("Größe: ${look.size.label}") { onChange(look.nextSize()) }
            LookButton("Farbe: ${look.color.label}") { onChange(look.nextColor()) }
            LookButton("Hintergrund: ${look.background.label}") { onChange(look.nextBackground()) }
        }
        SubtitlePreview(look)
    }
    Text(
        text = "Gilt für alle Untertitel aus Text. Untertitel, die als fertige Bilder kommen (viele Fernsehsender, Blu-rays), " +
            "lassen sich nicht umgestalten.",
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.widthIn(max = 760.dp),
    )
}

@Composable
private fun LookButton(label: String, onClick: () -> Unit) {
    Button(onClick = onClick, colors = StreamHubButtons.secondary(), shape = StreamHubButtons.shape()) { Text(text = label) }
}

/** Dieselbe Ansicht wie im Player: die Schriftgröße richtet sich nach der Bildhöhe, das Verhältnis stimmt also. */
@Composable
private fun SubtitlePreview(look: SubtitleLook) {
    Box(
        modifier = Modifier
            .size(width = 320.dp, height = 180.dp)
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
