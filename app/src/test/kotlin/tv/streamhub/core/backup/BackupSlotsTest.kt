package tv.streamhub.core.backup

import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import tv.streamhub.core.database.ListPrefEntity
import tv.streamhub.core.provider.ProviderIds
import tv.streamhub.core.provider.TvProvider
import tv.streamhub.core.security.XtreamCredentials

class BackupSlotsTest {
    private val a = XtreamCredentials("http://a.tv:80", "max", "1")
    private val b = XtreamCredentials("http://b.tv", "max", "2")
    private fun id(slot: Int, original: Int) = ProviderIds.id(slot, original)!!

    private val data = BackupData(
        createdAt = 0,
        provider = a,
        moreProviders = listOf(BackupProvider(3, "Zweiter", b)),
        favorites = listOf(1, id(3, 1), 2),
        variants = mapOf("ard" to 1, "@3:ard" to id(3, 1)),
        listPrefs = listOf(
            BackupListPref("cat:5", pinned = true),
            BackupListPref("ch:@3:ard", hidden = true),
            BackupListPref("team:9"),
            BackupListPref(ListPrefEntity.FAVORITE_ORDER_KEY, label = "2,${id(3, 1)},1"),
        ),
        mediaFavorites = listOf(
            BackupMediaFavorite("vod:7", "VOD", "7", "Film"),
            BackupMediaFavorite("series:${id(3, 8)}", "SERIES", "${id(3, 8)}", "Serie"),
            BackupMediaFavorite("emby:x", "EMBY", "x", "Eigener"),
        ),
        history = listOf("live_1", "archive_${id(3, 1)}_99", "episode_@3:55", "emby_video_4").map { BackupHistory(it, "X", "t", position = 1, duration = 2, updatedAt = 3, url = "u") },
    )

    @Test fun matchesAccountBeforeServer() {
        val saved = listOf(TvProvider(0, a), TvProvider(1, b))
        assertEquals(mapOf(0 to 0, 1 to 1), BackupSlots.match(saved, emptyList()))
        assertEquals(mapOf(0 to 2, 1 to 0), BackupSlots.match(saved, listOf(TvProvider(0, b), TvProvider(2, a.copy(password = "neu")))))
        assertEquals("neuer Zugang beim selben Anbieter", mapOf(0 to 4), BackupSlots.match(saved, listOf(TvProvider(4, a.copy(username = "eva")))))
        val twoAccounts = listOf(TvProvider(0, a.copy(username = "eva")), TvProvider(1, a))
        assertEquals(mapOf(0 to 5, 1 to 0), BackupSlots.match(twoAccounts, listOf(TvProvider(0, a), TvProvider(5, a.copy(username = "neu")))))
        assertTrue(BackupSlots.match(saved, listOf(TvProvider(0, a.copy(serverUrl = "http://fremd.tv")))).isEmpty())
    }

    @Test fun sameSlotsChangeNothing() {
        assertEquals(data, BackupSlots.move(data, mapOf(0 to 0, 3 to 3)))
    }

    @Test fun swappedProvidersAreRewritten() {
        val moved = BackupSlots.move(data, mapOf(0 to 2, 3 to 0))
        assertEquals(listOf(id(2, 1), 1, id(2, 2)), moved.favorites)
        assertEquals(mapOf("@2:ard" to id(2, 1), "ard" to 1), moved.variants)
        assertEquals(listOf("cat:@2:5", "ch:ard", "team:9", ListPrefEntity.FAVORITE_ORDER_KEY), moved.listPrefs.map { it.key })
        assertEquals("${id(2, 2)},1,${id(2, 1)}", moved.listPrefs.last().label)
        assertEquals(listOf("vod:${id(2, 7)}" to "${id(2, 7)}", "series:8" to "8", "emby:x" to "x"), moved.mediaFavorites.map { it.key to it.refId })
        assertEquals(listOf("live_${id(2, 1)}", "archive_1_99", "episode_55", "emby_video_4"), moved.history.map { it.key })
        assertEquals("und zurück", data, BackupSlots.move(moved, mapOf(2 to 0, 0 to 3)))
    }

    @Test fun unknownProvidersAreLeftOut() {
        val moved = BackupSlots.move(data, mapOf(0 to 0))
        assertEquals(listOf(1, 2), moved.favorites)
        assertEquals("2,1", moved.listPrefs.last().label)
        assertEquals(listOf("vod:7", "emby:x"), moved.mediaFavorites.map { it.key })
        assertEquals(listOf("live_1", "emby_video_4"), moved.history.map { it.key })
        assertEquals(listOf("team:9"), BackupSlots.move(data, emptyMap()).listPrefs.map { it.key })
    }

    @Test fun providersSurviveTheFile() {
        val json = Json { ignoreUnknownKeys = true }
        val read = json.decodeFromString<BackupData>(json.encodeToString(data))
        assertEquals(listOf(TvProvider(0, a), TvProvider(3, b, "Zweiter")), read.providers())
        // Datei aus 0.9.22: nur ein Anbieter, ohne die neuen Felder.
        val old = json.decodeFromString<BackupData>("""{"createdAt":5,"provider":${json.encodeToString(a)},"favorites":[1]}""")
        assertEquals(listOf(TvProvider(0, a)), old.providers())
    }
}
