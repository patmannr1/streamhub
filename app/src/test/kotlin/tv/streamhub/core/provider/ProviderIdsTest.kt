package tv.streamhub.core.provider

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ProviderIdsTest {
    @Test fun firstProviderKeepsItsNumbers() {
        assertEquals(1_234_567_890, ProviderIds.id(0, 1_234_567_890))
        assertEquals("5", ProviderIds.text(0, "5"))
        assertEquals("live_12", ProviderIds.moveKey("live_12", 0))
        assertNull(ProviderIds.id(0, -1))
    }

    @Test fun everySlotReadsBack() {
        for (slot in ProviderIds.SLOTS) for (original in listOf(0, 1, 4711, ProviderIds.MAX_EXTRA_ORIGINAL)) {
            val id = ProviderIds.id(slot, original)!!
            assertEquals(slot, ProviderIds.slotOf(id))
            assertEquals(original, ProviderIds.originalOf(id))
            assertTrue(id in ProviderIds.range(slot))
            ProviderIds.SLOTS.filter { it != slot }.forEach { assertTrue(id !in ProviderIds.range(it)) }
            val text = ProviderIds.text(slot, "zdf hd")
            assertEquals(slot, ProviderIds.slotOf(text))
            assertEquals("zdf hd", ProviderIds.originalOf(text))
        }
    }

    @Test fun whatDoesNotFitIsLeftOut() {
        assertNull(ProviderIds.id(1, ProviderIds.MAX_EXTRA_ORIGINAL + 1))
        assertNull(ProviderIds.id(9, 1))
        assertNull(ProviderIds.id(-1, 1))
    }

    @Test fun similarTextBelongsToTheFirst() {
        listOf("@", "@1", "@9:x", "@0:x", "@a:x", "ard").forEach {
            assertEquals(it, 0, ProviderIds.slotOf(it))
            assertEquals(it, it, ProviderIds.originalOf(it))
        }
    }

    @Test fun keysMoveThereAndBack() {
        val keys = listOf("live_7", "timeshift_7_1700000000000", "archive_7_1700000000000", "vod_7", "episode_7", "vod:7", "series:7", "cat:7", "ch:zdf hd")
        for (key in keys) {
            assertEquals(key, 0, ProviderIds.slotOfKey(key))
            val moved = ProviderIds.moveKey(key, 3)!!
            assertEquals(moved, 3, ProviderIds.slotOfKey(moved))
            assertEquals(ProviderIds.moveKey(key, 8), ProviderIds.moveKey(moved, 8))
            assertEquals(key, ProviderIds.moveKey(moved, 0))
        }
    }

    @Test fun otherSourcesHaveNoProvider() {
        listOf("emby_video_12", "emby:12", "share_a/b.mkv", "team:4711", "order:favorites", "live_x", "vod_", "12").forEach {
            assertNull(it, ProviderIds.slotOfKey(it))
            assertNull(it, ProviderIds.moveKey(it, 2))
        }
    }
}
