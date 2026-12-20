package tv.streamhub.feature.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RoughPatchTest {
    private val patch = RoughPatch()

    @Test
    fun threeInterruptionsWithinTwoMinutesAreTooMany() {
        assertFalse(patch.onEvent("gepuffert", 2.0, 0))
        assertFalse(patch.onEvent("neuverbindung", 0.0, 50_000))
        assertTrue(patch.onEvent("gepuffert", 3.0, 110_000))
        assertEquals("3 Aussetzer in 2 Minuten, Bild stand 5 s", patch.describe())
    }

    @Test
    fun interruptionsEveryFewMinutesAreTolerated() {
        // KiKA auf dem Fire TV am 20.12.2026: 12 Aussetzer in 71 Minuten.
        repeat(12) { assertFalse(patch.onEvent("gepuffert", 3.4, it * 355_000L)) }
    }

    @Test
    fun longStandstillCountsEvenIfRare() {
        assertFalse(patch.onEvent("gepuffert", 14.0, 0))
        assertTrue(patch.onEvent("gepuffert", 12.0, 60_000))
    }

    @Test
    fun firstHiccupAfterSwitchingIsFree() {
        assertFalse(patch.onEvent("anlauf", 8.0, 10_000))
        assertFalse(patch.onEvent("anlauf", 8.0, 25_000))
        assertFalse(patch.onEvent("anlauf", 8.0, 40_000))
        assertTrue(patch.onEvent("anlauf", 8.0, 55_000))
    }

    @Test
    fun hdmiReconnectIsNotTheStreamsFault() {
        // Shield am 20.12.2026: Soundbar aus- und eingeschaltet, die dritte Unterbrechung war die einzige echte.
        assertFalse(patch.onEvent("gepuffert", 3.7, 0))
        patch.onDisplayReconnect(300)
        patch.onDisplayReconnect(39_900)
        assertFalse(patch.onEvent("gepuffert", 3.7, 42_200))
        patch.onDisplayReconnect(43_300)
        assertFalse(patch.onEvent("gepuffert", 5.3, 58_000))
        assertEquals("1 Aussetzer in 2 Minuten, Bild stand 5 s", patch.describe())
        assertFalse(patch.onEvent("gepuffert", 2.0, 70_000))
        assertTrue(patch.onEvent("gepuffert", 2.0, 80_000))
    }

    @Test
    fun nextVariantAvoidsGoingBackAndForth() {
        val ids = listOf(1, 2, 3)
        assertEquals(2, nextVariant(ids, 1, failed = emptySet(), rough = emptySet(), broken = false))
        assertEquals(3, nextVariant(ids, 2, failed = emptySet(), rough = setOf(1), broken = false))
        assertEquals(1, nextVariant(ids, 3, failed = setOf(2), rough = emptySet(), broken = false))
        assertNull("alle stockten schon: bleiben", nextVariant(ids, 3, failed = emptySet(), rough = setOf(1, 2), broken = false))
        assertEquals("kaputt: lieber stockend als gar nicht", 1, nextVariant(ids, 3, failed = setOf(2), rough = setOf(1), broken = true))
        assertNull(nextVariant(ids, 3, failed = setOf(1, 2), rough = emptySet(), broken = true))
        assertNull(nextVariant(listOf(7), 7, emptySet(), emptySet(), broken = true))
    }
}
