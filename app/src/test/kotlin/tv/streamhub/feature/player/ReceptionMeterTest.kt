package tv.streamhub.feature.player

import androidx.media3.common.Player
import org.junit.Assert.assertEquals
import org.junit.Test

class ReceptionMeterTest {

    private val events = mutableListOf<Pair<String, Double>>()
    private val meter = ReceptionMeter { kind, seconds -> events += kind to seconds }

    /** Erstes Bild bei [at] (Laden beim Start zählt nie). */
    private fun firstPicture(at: Long) {
        meter.onState(Player.STATE_BUFFERING, true, at - 1_000)
        meter.onState(Player.STATE_READY, true, at)
        meter.onIsPlaying(true, at)
    }

    private fun stall(from: Long, to: Long) {
        meter.onIsPlaying(false, from)
        meter.onState(Player.STATE_BUFFERING, true, from)
        meter.onState(Player.STATE_READY, true, to)
        meter.onIsPlaying(true, to)
    }

    @Test
    fun stallInFirstMinuteIsWarmupNotBuffering() {
        firstPicture(10_000)
        stall(20_000, 20_600)
        stall(32_000, 34_900)

        assertEquals(listOf("anlauf" to 0.6, "anlauf" to 2.9), events)
        assertEquals(0, meter.stalls)
        assertEquals(2, meter.warmupStalls)
        assertEquals("nicht gepuffert · 2× beim Anlauf", meter.summary())
    }

    @Test
    fun stallAfterFirstMinuteCountsAsBuffering() {
        firstPicture(10_000)
        stall(69_000, 72_000) // beginnt noch in der Anlaufminute
        stall(75_000, 76_500)

        assertEquals(listOf("anlauf" to 3.0, "gepuffert" to 1.5), events)
        assertEquals(1, meter.stalls)
        assertEquals(1_500L, meter.stallMs)
        assertEquals("1× gepuffert (1,5 s) · 1× beim Anlauf", meter.summary())
    }

    @Test
    fun reconnectStartsANewWarmup() {
        firstPicture(10_000)
        meter.onReconnect() // bei 200 s
        meter.onIsPlaying(false, 200_000)
        meter.onState(Player.STATE_BUFFERING, true, 200_000) // Laden nach dem Neuverbinden zählt nicht
        meter.onState(Player.STATE_READY, true, 204_000)
        meter.onIsPlaying(true, 204_000)
        stall(230_000, 232_000)
        stall(270_000, 271_000)

        assertEquals(listOf("neuverbindung" to 0.0, "anlauf" to 2.0, "gepuffert" to 1.0), events)
        assertEquals(1, meter.stalls)
        assertEquals(1, meter.warmupStalls)
        assertEquals(1, meter.reconnects)
    }
}
