package tv.streamhub.feature.player

import androidx.media3.common.text.Cue
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SubtitleLiftTest {

    @Test
    fun staysPutWithoutTheBar() {
        assertEquals(0f, subtitleShift(barHeight = 0, frameHeight = 1080, spaceBelow = 0), 0f)
        assertEquals(0f, subtitleShift(barHeight = 300, frameHeight = 0, spaceBelow = 0), 0f)
    }

    @Test
    fun clearsTheBar() {
        val shift = subtitleShift(barHeight = 300, frameHeight = 1080, spaceBelow = 0)
        // Ohne eigene Position endet der Text bei 92 % der Höhe, tief sitzende (aus MP4-Dateien) erst am Rand.
        assertTrue(1080 * 0.92f - shift < 1080 - 300)
        assertTrue(1080f - shift < 1080 - 300)
    }

    @Test
    fun cinemaFormatNeedsLess() {
        // 2,39:1 auf 16:9: 138 Pixel schwarz darunter - die zählen schon mit.
        assertEquals(300 - 138 + 804 * 0.01f, subtitleShift(barHeight = 300, frameHeight = 804, spaceBelow = 138), 0.01f)
        assertEquals(0f, subtitleShift(barHeight = 100, frameHeight = 804, spaceBelow = 138), 0f)
    }

    @Test
    fun subtitlesAtTheTopStayThere() {
        assertTrue(isAtTop(0.1f, Cue.LINE_TYPE_FRACTION))
        assertTrue(isAtTop(0f, Cue.LINE_TYPE_NUMBER))
        assertFalse(isAtTop(0.85f, Cue.LINE_TYPE_FRACTION))
        assertFalse(isAtTop(-1f, Cue.LINE_TYPE_NUMBER))
        assertFalse(isAtTop(14f, Cue.LINE_TYPE_NUMBER))
        assertFalse(isAtTop(Cue.DIMEN_UNSET, Cue.TYPE_UNSET))
    }
}
