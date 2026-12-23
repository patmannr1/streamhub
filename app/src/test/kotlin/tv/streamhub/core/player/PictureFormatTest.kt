package tv.streamhub.core.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PictureFormatTest {

    private fun size(format: PictureFormat, aspect: Float, width: Int = 1920, height: Int = 1080) = pictureSize(format, width, height, aspect)

    @Test
    fun originalIsLeftToThePlayer() {
        assertNull(size(PictureFormat.ORIGINAL, 4f / 3))
        // Noch kein Bild oder noch keine Fläche.
        assertNull(size(PictureFormat.ZOOM, 0f))
        assertNull(size(PictureFormat.ZOOM, 1.78f, width = 0))
    }

    @Test
    fun zoomFillsTheScreenWithoutDistortion() {
        assertEquals(PictureSize(1920, 1440), size(PictureFormat.ZOOM, 4f / 3))
        assertEquals(PictureSize(2581, 1080), size(PictureFormat.ZOOM, 2.39f))
    }

    @Test
    fun barsInsideThePictureAreZoomedAway() {
        // 16:9 gesendet, die Balken stecken im Bild: 4:3-Serie wie Kinofilm werden um ein Drittel größer.
        assertEquals(PictureSize(2560, 1440), size(PictureFormat.ZOOM, 16f / 9))
        assertEquals(PictureSize(2560, 1440), size(PictureFormat.ZOOM, 1920f / 1088))
        assertEquals(PictureSize(2560, 1080), size(PictureFormat.STRETCH, 16f / 9))
    }

    @Test
    fun stretchFillsTheScreen() {
        assertEquals(PictureSize(1920, 1080), size(PictureFormat.STRETCH, 4f / 3))
        assertEquals(PictureSize(1920, 1080), size(PictureFormat.STRETCH, 2.39f))
    }
}
