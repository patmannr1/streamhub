package tv.streamhub.core.designsystem

import android.graphics.Bitmap
import android.graphics.drawable.BitmapDrawable
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.produceState
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.core.graphics.ColorUtils
import androidx.tv.material3.MaterialTheme
import coil.imageLoader
import coil.request.ImageRequest
import coil.request.SuccessResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Die prägende Farbe eines Plakats - für eine Detailseite in den Farben des Films. Gelesen wird ein
 * auf 48 px verkleinertes Bild (kommt meist ohnehin aus Coils Speicher): unter den kräftigen Pixeln
 * gewinnt der häufigste Farbton, gemittelt. null = Plakat fehlt, lädt nicht oder ist grau.
 */
@Composable
fun rememberPosterColor(url: String?): State<Color?> {
    val context = LocalContext.current
    return produceState<Color?>(initialValue = null, url) {
        if (url.isNullOrBlank()) return@produceState
        val request = ImageRequest.Builder(context)
            .data(url)
            .size(48)
            // Hardware-Bitmaps lassen sich nicht auslesen.
            .allowHardware(false)
            .build()
        val bitmap = (context.imageLoader.execute(request) as? SuccessResult)?.drawable
            ?.let { it as? BitmapDrawable }?.bitmap ?: return@produceState
        value = withContext(Dispatchers.Default) { dominantColor(bitmap) }
    }
}

/**
 * Hintergrundfarbe einer Detailseite: sehr dunkle Fassung der Plakatfarbe, ohne brauchbare Farbe der
 * normale Hintergrund. Sanft überblendet, damit die Seite beim Laden des Plakats nicht umschlägt.
 */
@Composable
fun rememberDetailTint(posterUrl: String?): Color {
    val fallback = MaterialTheme.colorScheme.background
    val target = rememberPosterColor(posterUrl).value?.asBackdropTint() ?: fallback
    return animateColorAsState(targetValue = target, animationSpec = tween(700), label = "posterTint").value
}

private fun dominantColor(bitmap: Bitmap): Color? {
    val buckets = 12
    val weight = FloatArray(buckets)
    val r = FloatArray(buckets)
    val g = FloatArray(buckets)
    val b = FloatArray(buckets)
    val hsl = FloatArray(3)
    val pixels = IntArray(bitmap.width * bitmap.height)
    bitmap.getPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
    for (pixel in pixels) {
        ColorUtils.colorToHSL(pixel, hsl)
        val (hue, saturation, lightness) = Triple(hsl[0], hsl[1], hsl[2])
        // Grau, fast Schwarz und fast Weiß sagen nichts über die Stimmung des Plakats.
        if (saturation < 0.25f || lightness < 0.12f || lightness > 0.88f) continue
        val bucket = (hue / 360f * buckets).toInt().coerceIn(0, buckets - 1)
        val w = saturation
        weight[bucket] += w
        r[bucket] += android.graphics.Color.red(pixel) * w
        g[bucket] += android.graphics.Color.green(pixel) * w
        b[bucket] += android.graphics.Color.blue(pixel) * w
    }
    val best = weight.indices.maxByOrNull { weight[it] } ?: return null
    // Weniger als ~4 % kräftige Pixel: eher ein graues Plakat - dann lieber die Standardfarben.
    if (weight[best] < pixels.size * 0.04f) return null
    val w = weight[best]
    return Color(red = r[best] / w / 255f, green = g[best] / w / 255f, blue = b[best] / w / 255f)
}

/** Sehr dunkle Fassung für Hintergründe (Text bleibt gut lesbar). */
fun Color.asBackdropTint(): Color {
    val hsl = FloatArray(3)
    ColorUtils.colorToHSL(android.graphics.Color.argb(255, (red * 255).toInt(), (green * 255).toInt(), (blue * 255).toInt()), hsl)
    hsl[1] = (hsl[1] * 0.7f).coerceAtMost(0.55f)
    hsl[2] = 0.09f
    return Color(ColorUtils.HSLToColor(hsl))
}
