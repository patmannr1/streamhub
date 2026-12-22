package tv.streamhub.core.player

import android.content.Context
import android.graphics.Color
import android.view.accessibility.CaptioningManager
import androidx.media3.ui.CaptionStyleCompat
import androidx.media3.ui.SubtitleView

/** Schriftgröße der Untertitel als Anteil der Bildhöhe; null = wie im System eingestellt. */
enum class SubtitleSize(val label: String, val fraction: Float?) {
    SYSTEM("wie im System", null),
    SMALL("klein", 0.040f),
    NORMAL("normal", 0.0533f),
    LARGE("groß", 0.068f),
    HUGE("sehr groß", 0.085f),
}

/** Schriftfarbe der Untertitel; null = wie im System eingestellt. */
enum class SubtitleColor(val label: String, val argb: Int?) {
    SYSTEM("wie im System", null),
    WHITE("Weiß", 0xFFFFFFFF.toInt()),
    GREY("Hellgrau", 0xFFC8C8C8.toInt()),
    YELLOW("Gelb", 0xFFFFE14D.toInt()),
    CYAN("Türkis", 0xFF7DE8F0.toInt()),
}

/** Fläche hinter der Schrift; null = wie im System eingestellt. Ohne Fläche bekommt die Schrift einen schwarzen Rand. */
enum class SubtitleBackground(val label: String, val argb: Int?) {
    SYSTEM("wie im System", null),
    NONE("ohne, Schrift mit Rand", 0x00000000),
    SHADE("halb durchsichtig", 0x99000000.toInt()),
    BLACK("schwarz", 0xFF000000.toInt()),
}

/**
 * Aussehen der Untertitel. Ab Werk entscheidet die Untertitel-Einstellung des Fernsehers (Bedienungshilfen) -
 * so wie vor dieser Einstellung auch. Betrifft nur Untertitel aus Text: DVB- und Blu-ray-Untertitel
 * kommen als fertige Bilder.
 */
data class SubtitleLook(
    val size: SubtitleSize = SubtitleSize.SYSTEM,
    val color: SubtitleColor = SubtitleColor.SYSTEM,
    val background: SubtitleBackground = SubtitleBackground.SYSTEM,
) {
    fun nextSize() = copy(size = next(size))
    fun nextColor() = copy(color = next(color))
    fun nextBackground() = copy(background = next(background))

    /** Farben selbst gewählt: dann gelten sie auch gegen Farben, die der Untertitel mitbringt. */
    val overridesColors: Boolean get() = color.argb != null || background.argb != null

    companion object {
        fun of(size: String?, color: String?, background: String?) = SubtitleLook(
            size = SubtitleSize.entries.firstOrNull { it.name == size } ?: SubtitleSize.SYSTEM,
            color = SubtitleColor.entries.firstOrNull { it.name == color } ?: SubtitleColor.SYSTEM,
            background = SubtitleBackground.entries.firstOrNull { it.name == background } ?: SubtitleBackground.SYSTEM,
        )

        private inline fun <reified T : Enum<T>> next(current: T): T {
            val all = enumValues<T>()
            return all[(current.ordinal + 1) % all.size]
        }
    }
}

/** Untertitel-Ansicht nach [look] gestalten - wirkt sofort, auch mitten in der Wiedergabe. */
fun SubtitleView.applyLook(look: SubtitleLook) {
    val system = systemCaptionStyle(context)
    val background = look.background.argb
    setStyle(
        CaptionStyleCompat(
            look.color.argb ?: system.foregroundColor,
            background ?: system.backgroundColor,
            if (background != null) Color.TRANSPARENT else system.windowColor,
            when (look.background) {
                SubtitleBackground.SYSTEM -> system.edgeType
                SubtitleBackground.NONE -> CaptionStyleCompat.EDGE_TYPE_OUTLINE
                else -> CaptionStyleCompat.EDGE_TYPE_NONE
            },
            if (background != null) Color.BLACK else system.edgeColor,
            system.typeface,
        ),
    )
    setApplyEmbeddedStyles(!look.overridesColors)
    val fraction = look.size.fraction
    setApplyEmbeddedFontSizes(fraction == null)
    if (fraction != null) setFractionalTextSize(fraction) else setUserDefaultTextSize()
}

/** Wie SubtitleView.setUserDefaultStyle: der Stil aus den Bedienungshilfen, falls dort eingeschaltet. */
private fun systemCaptionStyle(context: Context): CaptionStyleCompat {
    val manager = context.getSystemService(Context.CAPTIONING_SERVICE) as? CaptioningManager
    return if (manager != null && manager.isEnabled) {
        CaptionStyleCompat.createFromCaptionStyle(manager.userStyle)
    } else {
        CaptionStyleCompat.DEFAULT
    }
}
