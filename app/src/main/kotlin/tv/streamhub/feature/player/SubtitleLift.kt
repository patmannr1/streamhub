package tv.streamhub.feature.player

import android.view.View
import androidx.annotation.OptIn
import androidx.media3.common.text.Cue
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.PlayerView

/** So viel Luft bleibt zwischen Untertitel und Bedienleiste, gemessen an der Bildhöhe. */
private const val GAP_FRACTION = 0.01f

/** Zeilennummern (statt Anteilen der Höhe) zählen von oben; ab hier ist es die untere Bildhälfte. */
private const val LOWER_HALF_LINE = 8f

private const val SLIDE_MS = 200L

/**
 * Hebt die Untertitel über die Bedienleiste, solange sie zu sehen ist - sonst liegt der Text unter den
 * Knöpfen. Verschoben wird die ganze Ansicht: das gilt auch für Untertitel, die als Bild kommen, und
 * die Schrift bleibt gleich groß.
 */
@OptIn(UnstableApi::class)
internal class SubtitleLift {
    private var playerView: PlayerView? = null
    private var barHeight = 0

    /** Stehen gerade alle Untertitel oben im Bild? Dann stört die Leiste nicht. */
    private var atTop = false

    // Kinoformat oder ein Wechsel des Bildformats: das Bild (und mit ihm der Untertitel) sitzt dann höher.
    private val onLayout = View.OnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> apply(animate = false) }

    fun attach(view: PlayerView) {
        playerView = view
        (view.subtitleView?.parent as? View)?.addOnLayoutChangeListener(onLayout)
    }

    /** [barHeight]: Höhe der Bedienleiste in Pixeln, 0 = nicht zu sehen. */
    fun raiseAbove(barHeight: Int) {
        if (barHeight == this.barHeight) return
        this.barHeight = barHeight
        apply(animate = true)
    }

    fun onCues(cues: List<Cue>) {
        if (cues.isEmpty()) return
        val top = cues.all { isAtTop(it.line, it.lineType) }
        if (top == atTop) return
        atTop = top
        apply(animate = false)
    }

    private fun apply(animate: Boolean) {
        val view = playerView ?: return
        val subtitles = view.subtitleView ?: return
        val frame = subtitles.parent as? View ?: return
        // Bei vergrößertem Bild hat der Untertitel einen Rand (siehe PictureFrame) - es zählt sein Platz, nicht der des Bildes.
        val target = if (atTop) 0f else -subtitleShift(barHeight, subtitles.height, spaceBelow = view.height - frame.top - subtitles.bottom)
        subtitles.animate().cancel()
        if (animate) subtitles.animate().translationY(target).setDuration(SLIDE_MS).start() else subtitles.translationY = target
    }
}

/**
 * Um wie viele Pixel die Untertitel nach oben müssen. [spaceBelow]: schwarzer Streifen unter dem Bild
 * (negativ, wenn er über den Rand hinausragt).
 */
internal fun subtitleShift(barHeight: Int, frameHeight: Int, spaceBelow: Int): Float {
    if (barHeight <= 0 || frameHeight <= 0) return 0f
    // Untertitel ohne eigene Position lassen unten 8 % frei. Darauf ist kein Verlass: Die aus MP4-Dateien
    // bringen eine mit und reichen fast bis zum Bildrand (gemessen: 98 % der Höhe).
    return (barHeight - spaceBelow + frameHeight * GAP_FRACTION).coerceAtLeast(0f)
}

internal fun isAtTop(line: Float, lineType: Int): Boolean = when {
    line == Cue.DIMEN_UNSET -> false
    lineType == Cue.LINE_TYPE_NUMBER -> line >= 0 && line < LOWER_HALF_LINE
    else -> line < 0.5f
}
