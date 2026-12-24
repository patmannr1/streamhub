package tv.streamhub.core.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RefreshRatesTest {
    /** Ein Fernseher samt Gerät davor. [blacks] zählt, wie oft das Bild wegen einer Umschaltung schwarz war. */
    private class Tv(vararg rates: Float) : RefreshRates.Screen {
        private var nextId = 1
        override var modes = rates.map { ScreenMode(nextId++, 1920, 1080, it) } + rates.map { ScreenMode(nextId++, 1280, 720, it) }
        override var mode: ScreenMode? = modes.first()
        var refuses: Float? = null
        var blacks = 0

        override fun request(modeId: Int) {
            val target = modes.first { it.id == modeId }
            if (target.rate == refuses || target == mode) return
            mode = target
            blacks++
        }

        fun rate() = mode!!.rate

        /** Aus und wieder an: dieselben Modi mit neuen Nummern, in der Rate des Systems. */
        fun offAndOn() {
            val current = modes.first()
            modes = modes.map { it.copy(id = nextId++) }
            mode = modes.first { it.rate == current.rate }
        }
    }

    private class Stored(override var systemRate: Float? = null, override var channelRate: Float? = null) : RefreshRates.Memory

    private var clock = 0L
    private val log = mutableListOf<String>()

    private fun rates(tv: Tv, stored: Stored) = RefreshRates(tv, stored, log::add) { clock }

    // Die beiden Geräte: Die Shield bietet auch 24 Hz an, der Fire TV Stick nicht.
    private fun shield() = Tv(59.94f, 60f, 50f, 24f, 23.976f)
    private fun stick() = Tv(59.94f, 60.000004f, 50f)

    @Test
    fun `Beim Öffnen einmal umschalten, danach bei keinem Sender mehr`() {
        val tv = shield()
        val rates = rates(tv, Stored(channelRate = 50f))
        rates.matchMenu()
        assertEquals(50f, tv.rate())
        repeat(5) {
            rates.matchVideo(25f, isChannel = true)
            rates.matchVideo(50f, isChannel = true)
            rates.matchMenu()
        }
        assertEquals(50f, tv.rate())
        assertEquals(1, tv.blacks)
    }

    @Test
    fun `Ohne bekannten Sender bleibt beim Öffnen alles, wie es ist`() {
        val tv = shield()
        val stored = Stored()
        val rates = rates(tv, stored)
        rates.matchMenu()
        assertEquals(0, tv.blacks)
        // Der erste Sender schaltet um, sein Menü bleibt dabei - und das nächste Öffnen auch.
        rates.matchVideo(25f, isChannel = true)
        rates.matchMenu()
        assertEquals(50f, tv.rate())
        assertEquals(1, tv.blacks)
        assertEquals(50f, stored.channelRate)
    }

    @Test
    fun `Sender in der Rate des Systems schalten nie um`() {
        val tv = shield()
        val stored = Stored()
        repeat(2) {
            val rates = rates(tv, stored)
            rates.matchMenu()
            rates.matchVideo(59.94f, isChannel = true)
            rates.matchMenu()
            rates.matchVideo(29.97f, isChannel = true)
            rates.leave(restore = true)
        }
        assertEquals(0, tv.blacks)
    }

    @Test
    fun `Nach einem Kinofilm gehen die Menüs zurück in die Rate der Sender`() {
        val tv = shield()
        val rates = rates(tv, Stored(channelRate = 50f))
        rates.matchMenu()
        rates.expectFilm()
        assertEquals("mit 24 Hz im Angebot erst messen", 50f, tv.rate())
        rates.matchVideo(23.98f, isChannel = false)
        assertEquals(23.976f, tv.rate())
        rates.matchMenu()
        assertEquals(50f, tv.rate())
        assertEquals(3, tv.blacks)
    }

    @Test
    fun `Ohne 24 Hz läuft ein Kinofilm wie im System und nie mit 50 Hz`() {
        val tv = stick()
        val rates = rates(tv, Stored(channelRate = 50f))
        rates.matchMenu()
        assertEquals(50f, tv.rate())
        // Bildrate noch unbekannt: schon vor dem Start zurück, nicht mitten im Bild.
        rates.expectFilm()
        assertEquals(59.94f, tv.rate())
        rates.matchVideo(23.976f, isChannel = false)
        rates.matchMenu()
        rates.expectFilm()
        rates.matchVideo(24f, isChannel = false)
        rates.matchMenu()
        assertEquals("beim zweiten Film und im Menü dazwischen kein schwarzes Bild", 2, tv.blacks)
        assertEquals(59.94f, tv.rate())
        rates.matchVideo(25f, isChannel = true)
        assertEquals(50f, tv.rate())
    }

    @Test
    fun `Auch mit bekannter Bildrate läuft ein Kinofilm ohne 24 Hz wie im System`() {
        val tv = stick()
        val rates = rates(tv, Stored(channelRate = 50f))
        rates.matchMenu()
        rates.matchVideo(23.976f, isChannel = false)
        assertEquals(59.94f, tv.rate())
        assertTrue(log.last(), "kein Modus mit 23.976 Hz" in log.last())
    }

    @Test
    fun `Ein Video mit 60 Hz bestimmt nicht, wie StreamHub das nächste Mal öffnet`() {
        val tv = stick()
        val stored = Stored()
        val rates = rates(tv, stored)
        rates.matchVideo(25f, isChannel = true)
        repeat(3) {
            rates.matchVideo(30f, isChannel = false)
            rates.matchMenu()
        }
        assertEquals("mehrere Videos hintereinander schalten nur einmal um", 2, tv.blacks)
        assertEquals(50f, stored.channelRate)
    }

    @Test
    fun `Ausgeschaltet laufen die Menüs immer wie im System`() {
        val tv = shield()
        val stored = Stored(channelRate = 50f)
        val rates = rates(tv, stored)
        rates.menusKeepRate = false
        rates.matchMenu()
        assertEquals(0, tv.blacks)
        rates.matchVideo(25f, isChannel = true)
        assertEquals(50f, tv.rate())
        rates.matchMenu()
        assertEquals(59.94f, tv.rate())
        assertNull(stored.channelRate)
    }

    @Test
    fun `Ausschalten im Menü wirkt sofort`() {
        val tv = shield()
        val rates = rates(tv, Stored(channelRate = 50f))
        rates.matchMenu()
        rates.menusKeepRate = false
        rates.matchMenu()
        assertEquals(59.94f, tv.rate())
    }

    @Test
    fun `Beim Verlassen zurück zum System, bei der Rückkehr wieder wie vorher`() {
        val tv = stick()
        val rates = rates(tv, Stored(channelRate = 50f))
        rates.matchMenu()
        rates.leave(restore = true)
        rates.leave(restore = false)
        assertEquals(59.94f, tv.rate())
        rates.enter()
        rates.enter()
        assertEquals(50f, tv.rate())
        assertEquals(3, tv.blacks)

        rates.matchVideo(30f, isChannel = false)
        rates.leave(restore = true)
        assertEquals(59.94f, tv.rate())
        rates.enter()
        assertEquals("das Video läuft weiter", 60.000004f, tv.rate())
    }

    @Test
    fun `Solange StreamHub nicht zu sehen ist, verstellt es nichts`() {
        val tv = stick()
        val rates = rates(tv, Stored(channelRate = 50f))
        rates.matchMenu()
        rates.leave(restore = true)
        rates.matchVideo(25f, isChannel = true)
        rates.screenChanged()
        assertTrue(rates.verify(lastLook = true))
        assertEquals(59.94f, tv.rate())
        assertNull(rates.refusedRate.value)
        rates.enter()
        assertEquals(50f, tv.rate())
    }

    @Test
    fun `Beendet mitten in der Sendung - die Rate des Systems ist trotzdem noch bekannt`() {
        val tv = stick()
        val stored = Stored()
        rates(tv, stored).matchVideo(25f, isChannel = true)
        assertEquals(50f, tv.rate())
        // Fire OS lässt den Fernseher so stehen, StreamHub startet neu.
        val rates = rates(tv, stored)
        rates.matchMenu()
        assertEquals(50f, tv.rate())
        rates.leave(restore = true)
        assertEquals(59.94f, tv.rate())
        assertNull(stored.systemRate)
    }

    @Test
    fun `Ein auf 50 Hz eingestelltes System bleibt dabei`() {
        val tv = Tv(50f, 59.94f)
        val rates = rates(tv, Stored())
        rates.matchMenu()
        rates.matchVideo(25f, isChannel = true)
        rates.matchMenu()
        rates.leave(restore = true)
        assertEquals(0, tv.blacks)
        rates.enter()
        rates.matchVideo(59.94f, isChannel = false)
        rates.leave(restore = true)
        assertEquals(50f, tv.rate())
    }

    @Test
    fun `Fernseher aus und wieder an - die Modi haben neue Nummern`() {
        val tv = shield()
        val rates = rates(tv, Stored(channelRate = 50f))
        rates.matchMenu()
        tv.offAndOn()
        assertEquals(59.94f, tv.rate())
        rates.screenChanged()
        assertEquals(50f, tv.rate())
        // Und wenn es erst beim Nachsehen auffällt, ist das keine Ablehnung.
        tv.offAndOn()
        assertTrue(rates.verify(lastLook = false))
        assertEquals(50f, tv.rate())
        assertNull(rates.refusedRate.value)
        rates.leave(restore = true)
        assertEquals(59.94f, tv.rate())
    }

    @Test
    fun `Beim Aufwachen ist HDMI noch nicht so weit`() {
        val tv = Tv(59.94f)
        val rates = rates(tv, Stored(channelRate = 50f))
        rates.matchMenu()
        assertEquals(0, tv.blacks)
        rates.screenChanged()
        assertEquals(0, tv.blacks)
        tv.modes = shield().modes
        rates.screenChanged()
        assertEquals(50f, tv.rate())
        rates.screenChanged()
        assertEquals(1, tv.blacks)
    }

    @Test
    fun `Abgelehnte Rate - zurücknehmen und eine halbe Stunde in Ruhe lassen`() {
        val tv = shield().apply { refuses = 50f }
        val stored = Stored(channelRate = 50f)
        val rates = rates(tv, stored)
        rates.matchMenu()
        assertFalse(rates.verify(lastLook = false))
        assertTrue(rates.verify(lastLook = true))
        assertEquals(50f, rates.refusedRate.value)
        assertNull("beim nächsten Öffnen gar nicht erst versuchen", stored.channelRate)
        tv.refuses = null
        rates.matchVideo(25f, isChannel = true)
        assertEquals(59.94f, tv.rate())
        assertEquals(50f, rates.refusedRate.value)
        assertNull(stored.channelRate)
        clock += 31 * 60_000L
        rates.matchVideo(25f, isChannel = true)
        assertEquals(50f, tv.rate())
        assertNull(rates.refusedRate.value)
    }

    @Test
    fun `Abgelehnt nach einem Kinofilm - die Menüs bleiben nicht in 24 Hz hängen`() {
        val tv = shield()
        val rates = rates(tv, Stored(channelRate = 50f))
        rates.matchVideo(24f, isChannel = false)
        tv.refuses = 50f
        rates.matchMenu()
        assertEquals(24f, tv.rate())
        assertTrue(rates.verify(lastLook = true))
        assertEquals(59.94f, tv.rate())
    }

    @Test
    fun `Unübliche Bildrate verstellt nichts`() {
        val tv = shield()
        val rates = rates(tv, Stored())
        repeat(3) { rates.matchVideo(12.5f, isChannel = false) }
        assertEquals(0, tv.blacks)
        assertEquals(1, log.size)
    }

    @Test
    fun `Gemessene Bildrate und passende Bildwiederholrate`() {
        assertEquals(50f, targetRefreshRate(25f))
        assertEquals(50f, targetRefreshRate(50f))
        assertEquals(59.94f, targetRefreshRate(29.97f))
        assertEquals(60f, targetRefreshRate(30.0107f))
        assertEquals(23.976f, targetRefreshRate(23.966942f))
        assertEquals(24f, targetRefreshRate(24.006622f))
        assertNull(targetRefreshRate(15f))
    }

    @Test
    fun `Nur Modi derselben Auflösung, und 59,94 ist nicht 60`() {
        val tv = shield()
        val current = tv.modes.first()
        assertEquals(1080, tv.modes.withRate(50f, current)?.height)
        assertEquals(720, tv.modes.withRate(50f, tv.modes.last())?.height)
        assertEquals(59.94f, tv.modes.withRate(59.94f, current)?.rate)
        assertNull(listOf(current).withRate(60f, current))
    }
}
