package tv.streamhub.core.player

import android.content.Context
import tv.streamhub.core.repository.FilmVersions
import tv.streamhub.core.repository.WatchTarget
import tv.streamhub.core.repository.liveStreamId
import tv.streamhub.core.repository.timeshiftStreamId
import kotlin.math.abs
import kotlin.math.roundToInt

/** Bildformat im Player: wie gesendet, vergrößert ohne schwarze Balken oder in die Breite gezogen. */
enum class PictureFormat(val label: String, val hint: String) {
    ORIGINAL("Original", "wie gesendet"),
    ZOOM("Zoom", "vergrößert, Ränder fallen weg"),
    STRETCH("Strecken", "füllt den Schirm, verzerrt"),
}

/** Breite × Höhe des Bildes in Pixeln; größer als der Bildschirm heißt: der Rand wird abgeschnitten. */
data class PictureSize(val width: Int, val height: Int)

/**
 * Füllt das Bild den Schirm schon, stecken die Balken im Bild selbst - so senden die Sender alte
 * 4:3-Serien (Balken links und rechts) und Kinofilme (oben und unten). Beides macht dieser Faktor weg:
 * 16:9 durch 4:3 und 2,39:1 durch 16:9 sind beide rund 4/3.
 */
private const val BUILT_IN_BARS = 4f / 3f

/** So weit darf das Seitenverhältnis abweichen, damit das Bild noch als bildschirmfüllend gilt. */
private const val SAME_SHAPE = 0.03f

/** Wie groß das Bild auf der Fläche [viewWidth] × [viewHeight] wird; null = Original, eingepasst. */
fun pictureSize(format: PictureFormat, viewWidth: Int, viewHeight: Int, videoAspect: Float): PictureSize? {
    if (format == PictureFormat.ORIGINAL || viewWidth <= 0 || viewHeight <= 0 || videoAspect <= 0f) return null
    val screenAspect = viewWidth.toFloat() / viewHeight
    val fills = abs(videoAspect / screenAspect - 1f) <= SAME_SHAPE
    return when {
        format == PictureFormat.STRETCH -> PictureSize(if (fills) (viewWidth * BUILT_IN_BARS).roundToInt() else viewWidth, viewHeight)
        fills -> PictureSize((viewWidth * BUILT_IN_BARS).roundToInt(), (viewHeight * BUILT_IN_BARS).roundToInt())
        videoAspect > screenAspect -> PictureSize((viewHeight * videoAspect).roundToInt(), viewHeight)
        else -> PictureSize(viewWidth, (viewWidth / videoAspect).roundToInt())
    }
}

/**
 * Das gewählte Bildformat. Filme, Serien (alle Folgen gemeinsam) und Medienserver-Titel behalten es
 * dauerhaft. Bei einem Sender gilt es nur, bis man umschaltet: dort folgt auf die alte 4:3-Serie eine
 * neue Sendung, und niemand soll ein beschnittenes Bild sehen, ohne es gewählt zu haben.
 */
class PictureFormatMemory(context: Context) {
    private val prefs = context.getSharedPreferences("picture_formats", Context.MODE_PRIVATE)
    private var live: Pair<String, PictureFormat>? = null

    fun get(target: WatchTarget): PictureFormat {
        val channel = channelKey(target)
        if (channel != null) {
            if (live?.first != channel) live = null
            return live?.second ?: PictureFormat.ORIGINAL
        }
        val stored = prefs.getString(titleKey(target), null) ?: return PictureFormat.ORIGINAL
        return PictureFormat.entries.firstOrNull { it.name == stored } ?: PictureFormat.ORIGINAL
    }

    fun put(target: WatchTarget, format: PictureFormat) {
        val channel = channelKey(target)
        when {
            channel != null -> live = channel to format
            format == PictureFormat.ORIGINAL -> prefs.edit().remove(titleKey(target)).apply()
            else -> prefs.edit().putString(titleKey(target), format.name).apply()
        }
    }

    /** Derselbe Sender in anderer Qualität ([target]): die Wahl bleibt. */
    fun keepFor(target: WatchTarget) {
        val channel = channelKey(target) ?: return
        live = live?.copy(first = channel)
    }

    /** Live, zeitversetzt und aus dem Archiv ist derselbe Sender. */
    private fun channelKey(target: WatchTarget): String? =
        (target.liveStreamId() ?: target.timeshiftStreamId())?.let { "live_$it" }
            ?: target.contentKey.takeIf { it.startsWith("archive_") }?.split('_')?.getOrNull(1)?.let { "live_$it" }

    private fun titleKey(target: WatchTarget): String = FilmVersions.titleKey(target.title).ifEmpty { target.contentKey }
}
