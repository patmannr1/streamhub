package tv.streamhub.core.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SleepTimerTest {
    private val start = 5_000_000L
    private val timer = SleepTimer.inMinutes(30, start)
    private fun after(ms: Long) = timer.phase(start + ms)

    @Test fun waitsWarnsAndEnds() {
        assertTrue(after(0) is SleepTimer.Phase.Waiting)
        // Wartet nie über den Beginn der letzten Minute hinaus.
        assertEquals(SleepTimer.Phase.Waiting(4_000), after(29 * 60_000L - 4_000))
        assertEquals(SleepTimer.Phase.Warning(60), after(29 * 60_000L))
        assertEquals(SleepTimer.Phase.Warning(1), after(30 * 60_000L - 1))
        assertEquals(SleepTimer.Phase.Due, after(30 * 60_000L))
        assertEquals(SleepTimer.Phase.Due, after(30 * 60_000L + 5_000))
    }

    @Test fun afterALongDeviceSleepItIsForgotten() {
        assertEquals(SleepTimer.Phase.Missed, after(8 * 60 * 60_000L))
    }

    @Test fun showsStartedMinutes() {
        assertEquals(30, timer.minutesLeft(start))
        assertEquals(30, timer.minutesLeft(start + 1_000))
        assertEquals(1, timer.minutesLeft(start + 30 * 60_000L - 1))
        assertEquals(0, timer.minutesLeft(start + 31 * 60_000L))
    }

    @Test fun endOfProgrammeAllowsForOverrun() {
        val clock = 1_800_000_000_000L
        val end = SleepTimer.afterProgram(clock + 10 * 60_000L, clock, start)!!
        assertEquals(start + 12 * 60_000L, end.deadline)
        assertNull(end.minutes)
        assertNull(SleepTimer.afterProgram(clock, clock, start))
    }
}
