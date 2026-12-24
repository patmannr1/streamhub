package tv.streamhub.core.livetv

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BrokenVariantsTest {
    private val hour = 60 * 60_000L
    private val day = 24 * hour
    private val start = 1_800_000_000_000L

    @Test
    fun `Pausen werden bei jedem neuen Ausfall länger`() {
        var pause = VariantPause.next(null, start)
        assertEquals(start + 3 * hour, pause.until)
        val expected = listOf(24 * hour, 3 * day, 7 * day, 7 * day)
        for (length in expected) {
            val again = pause.until + 1
            pause = VariantPause.next(pause, again)
            assertEquals(again + length, pause.until)
        }
    }

    @Test
    fun `Noch in der Pause zählt derselbe Ausfall nicht doppelt`() {
        val pause = VariantPause.next(null, start)
        assertEquals(pause, VariantPause.next(pause, start + hour))
    }

    @Test
    fun `Lange nichts gewesen - wieder von vorn`() {
        val first = VariantPause.next(null, start)
        val second = VariantPause.next(first, first.until + 1)
        val later = second.until + 15 * day
        assertTrue(VariantPause.isOutdated(second, later))
        assertEquals(later + 3 * hour, VariantPause.next(second, later).until)
        assertFalse(VariantPause.isOutdated(second, second.until + 13 * day))
    }

    @Test
    fun `Nur während der Pause gilt eine Fassung als kaputt`() {
        val pause = VariantPause.next(null, start)
        assertTrue(pause.isActive(start))
        assertTrue(pause.isActive(pause.until - 1))
        assertFalse(pause.isActive(pause.until))
        // Die Uhr ging beim Merken vor (Fire TV nach dem Einschalten): nicht ewig meiden.
        assertFalse(pause.isActive(start - 30 * day))
    }

    @Test
    fun `Gespeichert und wieder gelesen`() {
        val pause = VariantPause(start, 3)
        assertEquals(pause, VariantPause.parse(pause.toString()))
        assertNull(VariantPause.parse("kaputt"))
        assertNull(VariantPause.parse(""))
        assertNull(VariantPause.parse("12|x"))
    }

    @Test
    fun `Belegte Leitung ist kein Fehler der Fassung`() {
        for (status in listOf(401, 403, 404, 429, 458, 503, 509)) assertTrue("$status", refusesConnection(status))
        for (status in listOf(200, 302, 500, 502, 504)) assertFalse("$status", refusesConnection(status))
    }

    @Test
    fun `Mehrere unklare Ausfälle auf einmal lagen am Anbieter`() {
        assertEquals(setOf(1, 2), blamedVariants(failed = setOf(1, 2), unclear = setOf(2)))
        assertEquals(setOf(1), blamedVariants(failed = setOf(1, 2, 3), unclear = setOf(2, 3)))
        assertEquals(emptySet<Int>(), blamedVariants(failed = setOf(2, 3), unclear = setOf(2, 3)))
    }
}
