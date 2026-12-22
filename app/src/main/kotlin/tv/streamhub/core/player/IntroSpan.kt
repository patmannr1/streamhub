package tv.streamhub.core.player

import tv.streamhub.core.network.EmbyChapterDto
import tv.streamhub.core.network.JellyfinSegmentDto

/**
 * Vorspann einer Folge, wie ihn der Medienserver erkannt hat. Emby führt ihn als zwei Kapitelmarken
 * (IntroStart/IntroEnd), Jellyfin ab 10.10 als "Media Segment" vom Typ Intro.
 */
data class IntroSpan(val startMs: Long, val endMs: Long) {

    /**
     * Den Knopf zeigen? Gleich zu Beginn des Vorspanns von selbst, danach nur noch zusammen mit der
     * Einblendung - wer den Vorspann sehen will, soll nicht anderthalb Minuten auf eine Karte schauen,
     * und OK ist dann wieder Pause.
     */
    fun offeredAt(positionMs: Long, overlayVisible: Boolean): Boolean {
        if (positionMs < startMs || positionMs >= endMs - END_MARGIN_MS) return false
        return overlayVisible || positionMs < startMs + OFFER_MS
    }

    companion object {
        /** So lange steht der Knopf ohne Einblendung da. */
        const val OFFER_MS = 10_000L

        /** Kurz vor Schluss lohnt der Sprung nicht mehr. */
        const val END_MARGIN_MS = 1_500L

        private const val TICKS_PER_MS = 10_000L

        /** Kürzer ist kein Vorspann, sondern eine Fehlerkennung. */
        private const val MIN_LENGTH_MS = 5_000L

        private fun of(startTicks: Long, endTicks: Long): IntroSpan? =
            IntroSpan(startTicks / TICKS_PER_MS, endTicks / TICKS_PER_MS)
                .takeIf { it.startMs >= 0 && it.endMs - it.startMs >= MIN_LENGTH_MS }

        /** Erste Anfangsmarke und die nächste Endmarke danach; null, wenn der Server keinen Vorspann kennt. */
        fun fromEmby(chapters: List<EmbyChapterDto>): IntroSpan? {
            val start = chapters.filter { it.markerType == "IntroStart" }.mapNotNull { it.startPositionTicks }.minOrNull() ?: return null
            val end = chapters.filter { it.markerType == "IntroEnd" }.mapNotNull { it.startPositionTicks }.filter { it > start }.minOrNull()
                ?: return null
            return of(start, end)
        }

        fun fromJellyfin(segments: List<JellyfinSegmentDto>): IntroSpan? =
            segments.filter { it.type == "Intro" }.sortedBy { it.startTicks }.firstNotNullOfOrNull { segment ->
                val end = segment.endTicks ?: return@firstNotNullOfOrNull null
                of(segment.startTicks ?: 0L, end)
            }
    }
}
