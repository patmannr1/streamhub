package tv.streamhub.core.sync

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import tv.streamhub.core.database.ListPrefEntity
import tv.streamhub.core.provider.ProviderIds
import tv.streamhub.core.provider.TvProvider
import tv.streamhub.core.security.XtreamCredentials

class SyncSpaceTest {
    private val a = XtreamCredentials("http://a.tv", "max", "1")
    private val b = XtreamCredentials("http://b.tv", "max", "2")

    /** Zwei Geräte mit denselben Anbietern in umgekehrter Reihenfolge. */
    private val here = listOf(TvProvider(0, a), TvProvider(4, b))
    private val there = listOf(TvProvider(0, b), TvProvider(2, a))
    private fun space(account: XtreamCredentials, device: List<TvProvider>) = SyncSpace(device.first { it.credentials == account }, device)
    private fun id(slot: Int, original: Int) = ProviderIds.id(slot, original)!!

    @Test fun devicesWithOtherOrderUnderstandEachOther() {
        assertEquals(space(a, here).prefix, space(a, there).prefix)
        val remote = space(a, here).remoteKey("vod_12")!!
        assertEquals("vod_12", remote)
        assertEquals("vod_${id(2, 12)}", space(a, there).localKey(remote))
        assertEquals("vod_12", space(a, there).remoteKey("vod_${id(2, 12)}"))
        assertEquals(id(2, 7), space(a, there).localId(space(a, here).remoteId(7)!!))
        assertEquals("@2:zdf", space(a, there).localText(space(a, here).remoteText("zdf")!!))
    }

    @Test fun entriesStayInTheirSpace() {
        assertNull(space(a, here).remoteKey("vod_${id(4, 12)}"))
        assertNull(space(b, here).remoteKey("vod_12"))
        assertNull(space(b, here).remoteId(12))
        assertNull(space(b, here).remoteText("zdf"))
        assertEquals("ch:zdf", space(b, here).remoteKey("ch:@4:zdf"))
    }

    @Test fun mediaServerIsShared() {
        for (space in listOf(space(a, here), space(b, here))) {
            assertTrue(space.isShared("emby_video_3"))
            assertEquals("emby_video_3", space.remoteKey("emby_video_3"))
            assertEquals("emby_video_3", space.localKey("emby_video_3"))
        }
    }

    @Test fun mixedFavoriteOrderTravels() {
        val key = ListPrefEntity.FAVORITE_ORDER_KEY
        val local = "5,${id(4, 9)},6"
        val remote = space(a, here).remoteLabel(key, local)
        assertEquals("5,${TvProvider.accountKey(b)}:9,6", remote)
        assertEquals("${id(2, 5)},9,${id(2, 6)}", space(a, there).localLabel(key, remote))
        assertEquals(local, space(b, here).localLabel(key, space(b, here).remoteLabel(key, local)))
        assertEquals("Titel, mit Komma", space(a, here).remoteLabel("cat:1", "Titel, mit Komma"))
    }

    @Test fun unknownAccountsKeepTheirPlace() {
        val key = ListPrefEntity.FAVORITE_ORDER_KEY
        val only = SyncSpace(TvProvider(0, a), listOf(TvProvider(0, a)))
        val remote = "5,${TvProvider.accountKey(b)}:9,6"
        assertEquals(remote, only.localLabel(key, remote))
        assertEquals(remote, only.remoteLabel(key, only.localLabel(key, remote)))
    }

    @Test fun singleProviderLooksLikeBefore() {
        val only = SyncSpace(TvProvider(0, a), listOf(TvProvider(0, a)))
        for (key in listOf("live_1", "vod:2", "series:3", "episode_abc", "cat:4", "ch:ard", "emby:5", "team:6")) {
            assertEquals(key, only.remoteKey(key))
            assertEquals(key, only.localKey(key))
        }
        assertEquals("1,2,3", only.remoteLabel(ListPrefEntity.FAVORITE_ORDER_KEY, "1,2,3"))
    }
}
