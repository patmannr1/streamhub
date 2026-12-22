package tv.streamhub.core.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SubtitleLookTest {

    @Test
    fun `ohne gespeicherte Werte gilt die Einstellung des Systems`() {
        assertEquals(SubtitleLook(), SubtitleLook.of(null, null, null))
        assertFalse(SubtitleLook().overridesColors)
    }

    @Test
    fun `unbekannte Werte fallen einzeln auf das System zurueck`() {
        assertEquals(
            SubtitleLook(size = SubtitleSize.LARGE),
            SubtitleLook.of("LARGE", "LILA", ""),
        )
    }

    @Test
    fun `gespeicherte Namen kommen unveraendert zurueck`() {
        val look = SubtitleLook(SubtitleSize.HUGE, SubtitleColor.YELLOW, SubtitleBackground.NONE)
        assertEquals(look, SubtitleLook.of(look.size.name, look.color.name, look.background.name))
    }

    @Test
    fun `Weiterschalten laeuft reihum durch alle Stufen und wieder zum Anfang`() {
        var look = SubtitleLook()
        val sizes = List(SubtitleSize.entries.size) { look.size.also { look = look.nextSize() } }
        assertEquals(SubtitleSize.entries.toList(), sizes)
        assertEquals(SubtitleLook(), look)
        assertEquals(SubtitleColor.WHITE, look.nextColor().color)
        assertEquals(SubtitleBackground.SYSTEM, SubtitleLook(background = SubtitleBackground.BLACK).nextBackground().background)
    }

    @Test
    fun `nur die Groesse zu aendern laesst mitgelieferte Farben stehen`() {
        assertFalse(SubtitleLook(size = SubtitleSize.HUGE).overridesColors)
        assertTrue(SubtitleLook(color = SubtitleColor.YELLOW).overridesColors)
        // "ohne Fläche" ist eine Wahl, auch wenn ihr Farbwert 0 ist.
        assertTrue(SubtitleLook(background = SubtitleBackground.NONE).overridesColors)
    }

    @Test
    fun `Groessen steigen`() {
        val fractions = SubtitleSize.entries.mapNotNull { it.fraction }
        assertEquals(fractions.sorted(), fractions)
        assertEquals(SubtitleSize.entries.size - 1, fractions.distinct().size)
    }
}
