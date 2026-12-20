package tv.streamhub.core.description

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PlotExcerptTest {

    @Test
    fun longTextEndsWithASentence() {
        val sentence = "Der Kommissar Dr. Müller ermittelt z. B. im Hafen von Hamburg. "
        val text = PlotExcerpt.shorten(sentence.repeat(20))
        assertTrue(text.length in 400..600)
        assertTrue(text, text.endsWith("im Hafen von Hamburg."))
    }

    @Test
    fun endlessSentenceIsCutAtAWord() {
        val text = PlotExcerpt.shorten("immer weiter, ".repeat(80))
        assertTrue(text, text.length <= 602 && text.endsWith("immer weiter …") || text.endsWith("immer …"))
    }

    @Test
    fun shortTextStaysAsItIs() = assertEquals("Ein Satz.", PlotExcerpt.shorten("Ein Satz."))

    @Test
    fun emptyBracketsAndHeadingsDisappear() {
        assertEquals(
            "Shōgun ist eine Serie über den Navigator John Blackthorne in Japan.",
            PlotExcerpt.of("=== Eine Überschrift, die länger ist als ein kurzer Satz ===\nShōgun ( ; ) ist eine Serie  über den Navigator John Blackthorne in Japan."),
        )
    }

    @Test
    fun lineInBracketsIsNotTheBeginning() {
        assertEquals(
            "Ein mysteriöser Mann, der sich Professor nennt, plant einen Überfall.",
            PlotExcerpt.of("(Antena-3-Folgen 1–9, Netflix-Folgen 1–13 in der deutschen Fassung)\nEin mysteriöser Mann, der sich Professor nennt, plant einen Überfall."),
        )
    }

    @Test
    fun htmlBecomesText() {
        assertEquals(
            "Dark & Light is set in a German town where two \"young\" children vanish.",
            PlotExcerpt.fromHtml("<p><b>Dark &amp; Light</b> is set in a German town where two &quot;young&quot; children vanish.</p>"),
        )
        assertNull(PlotExcerpt.fromHtml("<p></p>"))
    }
}
