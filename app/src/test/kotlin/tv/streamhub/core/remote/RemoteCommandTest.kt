package tv.streamhub.core.remote

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RemoteCommandTest {
    private fun parse(vararg params: Pair<String, String>) = RemoteCommand.fromParams(mapOf(*params))

    @Test fun resumesAnEntryOfTheTvHomeScreen() {
        assertEquals(RemoteCommand.Resume(null, "episode_42"), parse("aktion" to "fortsetzen", "eintrag" to "episode_42"))
        assertTrue(parse("aktion" to "fortsetzen") is RemoteCommand.Invalid)
        assertTrue(parse("aktion" to "fortsetzen", "eintrag" to " ") is RemoteCommand.Invalid)
    }

    @Test fun voiceCommandsStayAsTheyWere() {
        assertEquals(RemoteCommand.PlayMovie("1", "Heat", 1995), parse("id" to "1", "aktion" to "film", "titel" to "Heat", "jahr" to "1995"))
        assertEquals(RemoteCommand.Playback(null, PlaybackAction.RESUME), parse("aktion" to "wiedergabe", "was" to "weiter"))
        assertTrue(parse("aktion" to "unbekannt") is RemoteCommand.Invalid)
    }
}
