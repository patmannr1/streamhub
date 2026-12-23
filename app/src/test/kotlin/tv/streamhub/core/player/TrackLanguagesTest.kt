package tv.streamhub.core.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TrackLanguagesTest {

    private fun TrackLanguages.best(vararg tracks: String?) = tracks.maxByOrNull(::audioRank)

    @Test
    fun germanThenEnglishByDefault() {
        val factory = TrackLanguages()
        assertEquals(listOf("de", "en"), factory.preferredAudio)
        assertEquals("de", factory.best("fr", "en", "de"))
        assertEquals("en", factory.best("fr", "en", null))
        assertEquals(0, factory.audioRank("fr"))
        assertEquals(0, factory.audioRank(null))
    }

    @Test
    fun ownLanguageComesFirst() {
        val turkish = TrackLanguages(audio = "tr")
        assertEquals("tr", turkish.best("de", "en", "tr"))
        assertEquals("de", turkish.best("en", "de", "fr"))
        assertEquals(listOf("en", "de"), TrackLanguages(audio = "en").preferredAudio)
    }

    @Test
    fun originalMeansNotDubbed() {
        val original = TrackLanguages(audio = TrackLanguages.ORIGINAL)
        assertEquals("en", original.best("de", "fr", "en"))
        assertEquals("fr", original.best("de", "fr"))
        assertEquals("qaa", original.best("de", "en", "qaa"))
        // Hörfassung und Spuren ohne Angabe sind kein Original.
        assertEquals("de", original.best("mis", "de", null, "und"))
    }

    @Test
    fun subtitlesFollowTheSound() {
        val foreign = TrackLanguages(subtitleMode = SubtitleMode.FOREIGN)
        assertEquals("de", foreign.subtitlesFor("en"))
        assertNull(foreign.subtitlesFor("de"))
        assertNull(foreign.subtitlesFor(null))
        assertNull(foreign.subtitlesFor("mis"))
        assertEquals("tr", TrackLanguages(subtitleMode = SubtitleMode.ALWAYS, subtitles = "tr").subtitlesFor(null))
        for (mode in listOf(SubtitleMode.AUTO, SubtitleMode.NEVER)) assertNull(TrackLanguages(subtitleMode = mode).subtitlesFor("en"))
    }

    @Test
    fun unknownStoredValuesFallBackToTheFactorySetting() {
        assertEquals(TrackLanguages(), TrackLanguages.parse(null, null, null))
        assertEquals(TrackLanguages(), TrackLanguages.parse("xx", "SPAETER", "original"))
        assertEquals(TrackLanguages("original", SubtitleMode.ALWAYS, "en"), TrackLanguages.parse("original", "ALWAYS", "en"))
    }

    @Test
    fun everyChoiceHasAReadableName() {
        for (code in TrackLanguages.AUDIO_CHOICES + TrackLanguages.SUBTITLE_CHOICES) assertTrue(code, TrackLanguages.name(code).length > 3)
        assertEquals("Deutsch", TrackLanguages.name("de"))
        assertEquals("Türkisch", TrackLanguages.name("tr"))
    }
}
