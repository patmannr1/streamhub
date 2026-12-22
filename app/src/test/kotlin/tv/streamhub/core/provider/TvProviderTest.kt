package tv.streamhub.core.provider

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import tv.streamhub.core.security.XtreamCredentials

class TvProviderTest {
    private val max = XtreamCredentials("http://line.beispiel.tv:8080", "max", "geheim")
    private val list = "http://nutzer:wort@listen.example/get.php?username=max&password=geheim"

    @Test fun accountIgnoresThePassword() {
        assertEquals(TvProvider.accountKey(max), TvProvider.accountKey(max.copy(password = "neu")))
        assertNotEquals(TvProvider.accountKey(max), TvProvider.accountKey(max.copy(username = "eva")))
        assertTrue(TvProvider.sameAccount(max, max.copy(serverUrl = "HTTP://Line.Beispiel.tv:8080/", password = "neu")))
        assertFalse(TvProvider.sameAccount(max, max.copy(username = "eva")))
        assertFalse(TvProvider.sameAccount(max, max.copy(playlistUrl = "http://line.beispiel.tv:8080")))
    }

    @Test fun hostHidesTheAccess() {
        assertEquals("line.beispiel.tv", TvProvider.hostOf(max.serverUrl))
        assertEquals("listen.example", TvProvider.hostOf(list))
        assertEquals("beispiel.tv", TvProvider.hostOf("https://www.beispiel.tv/x"))
        assertEquals("Fernsehanbieter", TvProvider.hostOf(""))
    }

    @Test fun labelsAreDistinct() {
        val labels = TvProvider.labels(
            listOf(TvProvider(0, max), TvProvider(3, max.copy(username = "eva")), TvProvider(5, max, "Oma"), TvProvider(6, max, "  ")),
        )
        assertEquals(mapOf(0 to "line.beispiel.tv", 3 to "line.beispiel.tv (2)", 5 to "Oma", 6 to "line.beispiel.tv (3)"), labels)
    }

    @Test fun newProvidersGetAFreeSlot() {
        assertEquals(0, TvProvider.slotFor(max, emptySet()))
        val slot = TvProvider.slotFor(max, setOf(0))!!
        assertTrue(slot in 1..8)
        assertEquals("überall derselbe Platz", slot, TvProvider.slotFor(max.copy(password = "neu"), setOf(0)))
        var taken = setOf(0)
        repeat(8) { taken = taken + TvProvider.slotFor(max, taken)!! }
        assertEquals(ProviderIds.SLOTS.toSet(), taken)
        assertNull(TvProvider.slotFor(max, taken))
    }
}
