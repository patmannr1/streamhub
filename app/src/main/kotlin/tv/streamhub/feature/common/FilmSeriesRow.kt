package tv.streamhub.feature.common

import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import tv.streamhub.core.designsystem.StreamHubFocus
import tv.streamhub.core.designsystem.StreamHubShapes
import tv.streamhub.core.repository.SeriesPart

/** Die übrigen Teile einer Filmreihe, unter den Knöpfen der Filmseite: "Filmreihe  (Hangover · 2009) (Hangover 2 · 2011)". */
@Composable
fun <T> FilmSeriesRow(parts: List<SeriesPart<T>>, isWatched: (T) -> Boolean, onOpen: (T) -> Unit) {
    val state = rememberLazyListState()
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.padding(top = 10.dp).keepsFocusInRow(),
    ) {
        Text(
            text = "Filmreihe",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(start = 8.dp, end = 4.dp),
        )
        LazyRow(
            state = state,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            // Platz für den vergrößerten Knopf im Fokus, sonst ist er am Rand abgeschnitten.
            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
            modifier = Modifier.fadesOutAtEdges(state),
        ) {
            items(parts) { part ->
                Surface(
                    onClick = { onOpen(part.film) },
                    shape = ClickableSurfaceDefaults.shape(shape = StreamHubShapes.pill),
                    // Dieselben Farben wie die Knöpfe darüber, siehe StreamHubButtons.secondary.
                    colors = ClickableSurfaceDefaults.colors(
                        containerColor = Color.White.copy(alpha = 0.12f),
                        contentColor = MaterialTheme.colorScheme.onSurface,
                        focusedContainerColor = Color.White.copy(alpha = 0.92f),
                        focusedContentColor = Color.Black,
                        pressedContainerColor = Color.White,
                        pressedContentColor = Color.Black,
                    ),
                    scale = StreamHubFocus.surfaceScale(),
                ) {
                    Row(modifier = Modifier.widthIn(max = 300.dp).padding(horizontal = 14.dp, vertical = 6.dp)) {
                        Text(
                            text = if (isWatched(part.film)) "✓ ${part.label}" else part.label,
                            style = MaterialTheme.typography.labelMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                        // Für sich, damit ein langer Titel es nicht verdrängt.
                        part.year?.let { Text(text = " · $it", style = MaterialTheme.typography.labelMedium, maxLines = 1) }
                    }
                }
            }
        }
    }
}

/** Wo es weitergeht, blendet die Zeile aus, statt mitten im Bild abzubrechen. */
private fun Modifier.fadesOutAtEdges(state: LazyListState): Modifier = this
    .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
    .drawWithContent {
        drawContent()
        val fade = Size(32.dp.toPx(), size.height)
        val end = size.width - fade.width
        if (state.canScrollBackward) {
            drawRect(Brush.horizontalGradient(listOf(Color.Transparent, Color.Black), endX = fade.width), size = fade, blendMode = BlendMode.DstIn)
        }
        if (state.canScrollForward) {
            drawRect(Brush.horizontalGradient(listOf(Color.Black, Color.Transparent), startX = end, endX = size.width), Offset(end, 0f), fade, blendMode = BlendMode.DstIn)
        }
    }

/**
 * Links und Rechts bleiben in der Zeile. Liegen zwei Zeilen übereinander, spränge der Fokus am Ende
 * sonst in die andere, statt dass [DetailPager] zum nächsten Film blättert.
 */
@OptIn(ExperimentalComposeUiApi::class)
fun Modifier.keepsFocusInRow(): Modifier = focusProperties {
    onExit = { if (requestedFocusDirection == FocusDirection.Left || requestedFocusDirection == FocusDirection.Right) cancelFocusChange() }
}.focusGroup()
