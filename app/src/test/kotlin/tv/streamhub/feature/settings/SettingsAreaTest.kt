package tv.streamhub.feature.settings

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SettingsAreaTest {

    @Test
    fun `mit Fernsehanbieter sind alle Bereiche da, Allgemein zuerst, Hilfe zuletzt`() {
        val areas = SettingsArea.available(iptv = true)
        assertEquals(SettingsArea.entries.toList(), areas)
        assertEquals(SettingsArea.GENERAL, areas.first())
        assertEquals(SettingsArea.HELP, areas.last())
    }

    @Test
    fun `ohne Fernsehanbieter fehlt nur Live TV`() {
        val areas = SettingsArea.available(iptv = false)
        assertFalse(SettingsArea.LIVE_TV in areas)
        assertEquals(SettingsArea.entries.size - 1, areas.size)
    }

    @Test
    fun `die Namen passen in die Seitenleiste und sind eindeutig`() {
        // Die Leiste schneidet längere Namen ab (260 dp, einzeilig).
        SettingsArea.entries.forEach { assertTrue(it.label, it.label.length <= 24) }
        assertEquals(SettingsArea.entries.size, SettingsArea.entries.map { it.label }.toSet().size)
    }
}
