package tv.streamhub.feature.setup

import org.junit.Assert.assertEquals
import org.junit.Test

class NormalizeServerUrlTest {

    @Test
    fun `ergaenzt http ohne Schema`() {
        assertEquals("http://192.168.1.20:8096", normalizeServerUrl(" 192.168.1.20:8096/ "))
    }

    @Test
    fun `laesst vorhandenes Schema stehen`() {
        assertEquals("https://tv.example.org", normalizeServerUrl("https://tv.example.org/"))
    }

    @Test
    fun `leer bleibt leer`() {
        assertEquals("", normalizeServerUrl("   "))
    }
}
