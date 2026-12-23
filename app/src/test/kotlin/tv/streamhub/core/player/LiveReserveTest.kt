package tv.streamhub.core.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Ein Anbieter, der alle zehn Sekunden ein Stück herausgibt, und ein Player, der es im gemeldeten Tempo abspielt. */
class LiveReserveTest {
    private val reserve = LiveReserve()
    private var now = 1_000L
    private var bufferedMs = 0.0
    private var waitingMs = 0.0
    private var nextPieceAt = 0L
    private var stalledMs = 0L
    private val speeds = ArrayList<Float>()

    /** [startMs] = was beim Einstieg vom ersten Stück noch übrig ist, [bufferLimitMs] = mehr passt nicht in den Speicher. */
    private fun play(
        seconds: Int,
        possible: Boolean = true,
        bufferLimitMs: Double = Double.MAX_VALUE,
        lateMs: (piece: Long) -> Long = { 0L },
    ) {
        repeat(seconds) {
            now += 1_000
            if (now >= nextPieceAt + lateMs(nextPieceAt / PIECE)) {
                waitingMs += PIECE
                nextPieceAt += PIECE
            }
            // Wie im Player: solange noch Platz ist, kommt ein ganzes Stück.
            if (waitingMs > 0 && bufferedMs < bufferLimitMs) {
                bufferedMs += waitingMs
                waitingMs = 0.0
            }
            val playing = bufferedMs > 0
            if (playing) bufferedMs = (bufferedMs - 1_000 * reserve.speed).coerceAtLeast(0.0) else stalledMs += 1_000
            speeds += reserve.onTick(now, bufferedMs.toLong(), waitingMs > 0, playing, possible)
        }
    }

    private fun start(restMs: Long) {
        bufferedMs = PIECE.toDouble()
        nextPieceAt = now + PIECE - restMs
    }

    @Test
    fun buildsTenSecondsWithinSixMinutesAndThenPlaysNormally() {
        start(restMs = 1_000)
        play(20 * 60)
        val slow = speeds.count { it < 1f }
        assertTrue("$slow s langsamer", slow in 270..390)
        assertEquals("danach normal", LiveReserve.NORMAL, speeds.last())
        assertTrue("kein Hin und Her", speeds.zipWithNext().count { (a, b) -> a != b } <= 2)
        assertTrue(reserve.summary()!!, reserve.summary() in listOf("8 s Vorrat aufgebaut", "9 s Vorrat aufgebaut", "10 s Vorrat aufgebaut"))
        assertEquals(0, stalledMs)
    }

    @Test
    fun aLatePieceIsNoLongerVisible() {
        start(restMs = 1_000)
        play(8 * 60)
        // Neun Sekunden nichts - so am 21.12.2026 gleich zweimal.
        val late = now / PIECE + 3
        play(60, lateMs = { if (it == late) 9_000 else 0 })
        assertEquals(0, stalledMs)
    }

    @Test
    fun withoutReserveTheSameDelayStopsThePicture() {
        start(restMs = 1_000)
        play(8 * 60, possible = false)
        val late = now / PIECE + 3
        play(60, possible = false, lateMs = { if (it == late) 9_000 else 0 })
        assertTrue("$stalledMs", stalledMs >= 5_000)
        assertTrue(speeds.all { it == LiveReserve.NORMAL })
        assertNull(reserve.summary())
    }

    @Test
    fun nothingChangesWhileZapping() {
        start(restMs = 1_000)
        play(9)
        assertTrue(speeds.all { it == LiveReserve.NORMAL })
    }

    @Test
    fun enoughReserveFromTheStartStaysUntouched() {
        bufferedMs = 25_000.0
        nextPieceAt = now + PIECE
        play(10 * 60)
        assertTrue(speeds.all { it == LiveReserve.NORMAL })
    }

    @Test
    fun aFullBufferIsNotStretchedForever() {
        // UHD mit 40 Mbit/s: Nach acht Sekunden ist der Speicher voll.
        start(restMs = 1_000)
        repeat(3 * 60 * 60) {
            play(1, bufferLimitMs = 8_000.0)
            assertTrue("bleibt in der Liste des Anbieters (30 s)", waitingMs <= PIECE)
        }
        assertTrue("${reserve.summary()}", speeds.count { it < 1f } * 0.03 < 15)
    }

    @Test
    fun switchingToDolbyReturnsToNormalSpeed() {
        start(restMs = 1_000)
        play(60)
        assertEquals(LiveReserve.SLOW, reserve.speed)
        play(1, possible = false)
        assertEquals(LiveReserve.NORMAL, reserve.speed)
    }

    private companion object {
        const val PIECE = 10_000L
    }
}
