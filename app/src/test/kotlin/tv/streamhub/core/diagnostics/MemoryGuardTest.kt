package tv.streamhub.core.diagnostics

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MemoryGuardTest {
    private val mb = 1024L * 1024

    @Test
    fun movieBufferLeavesRoomForTheRest() {
        assertEquals("Fire TV Stick mit Android 7", 67, movieBufferBytes(192 * mb, imagesOnHeap = true) / mb)
        assertEquals("Shield", 96, movieBufferBytes(192 * mb, imagesOnHeap = false) / mb)
        assertEquals("nie mehr, als der Player selbst nähme", 144, movieBufferBytes(512 * mb, imagesOnHeap = false) / mb)
        assertEquals("genug zum Abspielen", 32, movieBufferBytes(64 * mb, imagesOnHeap = true) / mb)
    }

    @Test
    fun tightMeansLittleLeftOfTheAllowedMaximum() {
        assertFalse(isTight(MemoryUsage(100 * mb, 192 * mb), 35))
        assertTrue(isTight(MemoryUsage(130 * mb, 192 * mb), 35))
        assertEquals("130 von 192 MB belegt", MemoryUsage(130 * mb, 192 * mb).text)
    }
}
