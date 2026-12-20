package tv.streamhub.feature.screensaver

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import coil.compose.AsyncImage
import coil.imageLoader
import coil.request.ImageRequest
import tv.streamhub.core.description.PlotSource
import tv.streamhub.core.designsystem.MetaChip
import tv.streamhub.core.designsystem.TvSafeArea
import tv.streamhub.core.designsystem.rememberClock
import tv.streamhub.core.designsystem.rememberDetailTint
import tv.streamhub.core.festive.Festival
import tv.streamhub.core.festive.FestiveMoment
import tv.streamhub.feature.festive.FestiveDecor
import tv.streamhub.feature.festive.FestiveStyle
import kotlinx.coroutines.delay

/** Eine Seite des Bildschirmschoners - [load] holt Hintergrundbild und Handlung erst, wenn sie dran ist. */
class ScreensaverSlide(
    val title: String,
    val posterUrl: String?,
    val kind: String,
    val load: suspend () -> ScreensaverDetail?,
)

data class ScreensaverDetail(val backdropUrl: String?, val plot: String?, val meta: List<String>, val plotSource: PlotSource? = null)

private const val SLIDE_MS = 12_000L

/**
 * Bildschirmschoner für die Menüs: neue Filme und Serien groß, mit Hintergrundbild, Handlung und Uhr,
 * langsam überblendet und leicht herangezoomt. Eine beliebige Taste beendet ihn (MainActivity schluckt
 * sie, damit sie nichts auslöst). Hält den Bildschirm NICHT wach - das Einschlafen des Geräts bleibt.
 */
@Composable
fun Screensaver(slides: List<ScreensaverSlide>, festive: FestiveMoment? = null) {
    val context = LocalContext.current
    var index by remember { mutableStateOf(0) }
    val details = remember { mutableStateOf<Map<Int, ScreensaverDetail?>>(emptyMap()) }
    LaunchedEffect(slides) {
        if (slides.isEmpty()) return@LaunchedEffect
        while (true) {
            val i = index % slides.size
            if (i !in details.value) details.value = details.value + (i to slides[i].load())
            // Nächste Seite vorbereiten, damit ihr Bild beim Überblenden schon da ist.
            val next = (i + 1) % slides.size
            if (next !in details.value) {
                val detail = slides[next].load()
                details.value = details.value + (next to detail)
                (detail?.backdropUrl ?: slides[next].posterUrl)?.let { url ->
                    context.imageLoader.enqueue(ImageRequest.Builder(context).data(url).build())
                }
            }
            delay(SLIDE_MS)
            index = next
        }
    }
    val clock by rememberClock()

    Box(modifier = Modifier.fillMaxSize().background(Color.Black)) {
        if (slides.isNotEmpty()) {
            Crossfade(targetState = index % slides.size, animationSpec = tween(1500), label = "screensaver") { i ->
                // Feuerwerk braucht Nachthimmel: über hellen Bildern gingen Funken und Gruß unter.
                Slide(slides[i], details.value[i], imageAlpha = if (festive?.festival == Festival.NEW_YEAR) 0.35f else 1f)
            }
        }
        if (festive != null) FestiveDecor(festive, FestiveStyle.SCREENSAVER)
        Text(
            text = clock,
            style = MaterialTheme.typography.displayMedium,
            color = Color.White.copy(alpha = 0.9f),
            modifier = Modifier.align(Alignment.TopEnd).padding(top = TvSafeArea.vertical, end = TvSafeArea.horizontal),
        )
        Text(
            text = "Beliebige Taste: zurück zu StreamHub",
            style = MaterialTheme.typography.labelSmall,
            color = Color.White.copy(alpha = 0.45f),
            modifier = Modifier.align(Alignment.BottomEnd).padding(bottom = TvSafeArea.vertical, end = TvSafeArea.horizontal),
        )
    }
}

@Composable
private fun Slide(slide: ScreensaverSlide, detail: ScreensaverDetail?, imageAlpha: Float = 1f) {
    // Langsames Heranzoomen über die Standzeit - gibt dem stehenden Bild Ruhe und Bewegung zugleich.
    val zoom = remember { Animatable(1f) }
    LaunchedEffect(Unit) { zoom.animateTo(1.08f, tween((SLIDE_MS + 1500).toInt(), easing = LinearEasing)) }
    val tint = rememberDetailTint(slide.posterUrl)
    val image = detail?.backdropUrl ?: slide.posterUrl
    Box(modifier = Modifier.fillMaxSize().background(tint)) {
        if (image != null) {
            AsyncImage(
                model = image,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                alpha = imageAlpha,
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        scaleX = zoom.value
                        scaleY = zoom.value
                    },
            )
        }
        Box(
            modifier = Modifier.fillMaxSize().background(
                Brush.horizontalGradient(0f to tint.copy(alpha = 0.92f), 0.45f to tint.copy(alpha = 0.55f), 0.75f to Color.Transparent),
            ),
        )
        Box(
            modifier = Modifier.fillMaxSize().background(
                Brush.verticalGradient(0.5f to Color.Transparent, 1f to Color.Black.copy(alpha = 0.7f)),
            ),
        )
        Column(
            modifier = Modifier
                .align(Alignment.BottomStart)
                .padding(start = 64.dp, bottom = TvSafeArea.vertical + 32.dp)
                .widthIn(max = 560.dp),
        ) {
            Text(
                text = slide.kind.uppercase(),
                style = MaterialTheme.typography.labelSmall.copy(letterSpacing = 0.14.em),
                color = MaterialTheme.colorScheme.primary,
            )
            Text(
                text = slide.title,
                style = MaterialTheme.typography.displaySmall,
                color = Color.White,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 4.dp),
            )
            val meta = detail?.meta.orEmpty()
            if (meta.isNotEmpty()) {
                Row(modifier = Modifier.padding(top = 10.dp)) {
                    meta.take(4).forEach { MetaChip(text = it, modifier = Modifier.padding(end = 8.dp)) }
                }
            }
            detail?.plot?.let { plot ->
                Text(
                    text = plot,
                    style = MaterialTheme.typography.bodyLarge,
                    color = Color.White.copy(alpha = 0.85f),
                    maxLines = 4,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 12.dp),
                )
            }
            detail?.plotSource?.let { source ->
                Text(
                    text = source.label,
                    style = MaterialTheme.typography.labelSmall,
                    color = Color.White.copy(alpha = 0.6f),
                    modifier = Modifier.padding(top = 6.dp),
                )
            }
        }
    }
}
