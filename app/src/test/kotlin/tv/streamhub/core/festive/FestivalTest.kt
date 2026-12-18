package tv.streamhub.core.festive

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar
import java.util.GregorianCalendar

class FestivalTest {

    private fun on(year: Int, month: Int, day: Int) = Festival.on(GregorianCalendar(year, month - 1, day, 12, 0))

    private fun Calendar.dayMonth() = get(Calendar.DAY_OF_MONTH) to get(Calendar.MONTH) + 1

    @Test
    fun `Ostersonntag bekannter Jahre`() {
        mapOf(
            2000 to (23 to 4), 2008 to (23 to 3), 2011 to (24 to 4), 2024 to (31 to 3), 2025 to (20 to 4),
            2026 to (5 to 4), 2027 to (28 to 3), 2028 to (16 to 4), 2038 to (25 to 4),
        ).forEach { (year, expected) -> assertEquals("$year", expected, Festival.easterSunday(year).dayMonth()) }
    }

    @Test
    fun `erster Advent bekannter Jahre`() {
        mapOf(2022 to (27 to 11), 2023 to (3 to 12), 2024 to (1 to 12), 2025 to (30 to 11), 2026 to (29 to 11), 2027 to (28 to 11))
            .forEach { (year, expected) -> assertEquals("$year", expected, Festival.firstAdvent(year).dayMonth()) }
    }

    @Test
    fun `Weihnachten vom ersten Advent bis zum zweiten Feiertag`() {
        assertNull(on(2026, 11, 28))
        assertEquals(Festival.CHRISTMAS, on(2026, 11, 29))
        assertEquals(Festival.CHRISTMAS, on(2026, 12, 18))
        assertEquals(Festival.CHRISTMAS, on(2026, 12, 26))
        assertNull(on(2026, 12, 27))
        // Schaltjahr: die Tagesnummern verschieben sich um eins.
        assertEquals(Festival.CHRISTMAS, on(2028, 12, 26))
        assertNull(on(2028, 12, 27))
    }

    @Test
    fun `Silvester und Neujahr`() {
        assertNull(on(2026, 12, 30))
        assertEquals(Festival.NEW_YEAR, on(2026, 12, 31))
        assertEquals(Festival.NEW_YEAR, on(2027, 1, 1))
        assertNull(on(2027, 1, 2))
    }

    @Test
    fun `Ostern von Karfreitag bis Ostermontag, auch ueber den Monatswechsel`() {
        assertNull(on(2024, 3, 28))
        assertEquals(Festival.EASTER, on(2024, 3, 29))
        assertEquals(Festival.EASTER, on(2024, 4, 1))
        assertNull(on(2024, 4, 2))
        assertEquals(Festival.EASTER, on(2027, 3, 26))
        assertNull(on(2027, 3, 30))
    }

    @Test
    fun `Neujahrsgruss erst ab Mitternacht`() {
        val before = FestiveMoment.at(GregorianCalendar(2026, Calendar.DECEMBER, 31, 23, 59))!!
        assertNull(before.newYear)
        val midnight = FestiveMoment.at(GregorianCalendar(2027, Calendar.JANUARY, 1, 0, 0))!!
        assertEquals(2027, midnight.newYear)
        assertTrue(midnight.justAfterMidnight)
        val noon = FestiveMoment.at(GregorianCalendar(2027, Calendar.JANUARY, 1, 12, 5))!!
        assertEquals(2027, noon.newYear)
        assertFalse(noon.justAfterMidnight)
    }

    @Test
    fun `Vorschau nennt das kommende Jahr`() {
        assertEquals(2027, FestiveMoment.preview(Festival.NEW_YEAR, GregorianCalendar(2026, Calendar.DECEMBER, 18)).newYear)
        assertEquals(2027, FestiveMoment.preview(Festival.NEW_YEAR, GregorianCalendar(2027, Calendar.JANUARY, 1)).newYear)
        assertNull(FestiveMoment.preview(Festival.EASTER).newYear)
    }
}
