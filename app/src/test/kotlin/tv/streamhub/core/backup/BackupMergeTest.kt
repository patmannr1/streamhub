package tv.streamhub.core.backup

import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import tv.streamhub.core.database.ListPrefEntity
import tv.streamhub.core.database.WatchHistoryEntity
import tv.streamhub.core.security.EmbyCredentials
import tv.streamhub.core.security.ShareCredentials
import tv.streamhub.core.security.XtreamCredentials

class BackupMergeTest {
    private val none = UrlSecrets(null, null, null)

    private fun entry(key: String, at: Long, type: String = "VOD", url: String = "http://a/x") =
        BackupHistory(key, type, "Titel", position = 5, duration = 10, updatedAt = at, url = url)

    @Test fun credentialsMoveAsPlaceholders() {
        val old = UrlSecrets("max", "geheim", "tok")
        val new = UrlSecrets("moritz", "neu", "frisch")
        val movie = "http://max.example:80/movie/max/geheim/12.mkv"
        assertEquals("http://max.example:80/movie/{U}/{P}/12.mkv", old.hide(movie))
        assertEquals("http://max.example:80/movie/moritz/neu/12.mkv", new.fill(old.hide(movie)))
        val image = "http://nas:8096/emby/Items/7/Images/Primary?api_key=tok"
        assertEquals("http://nas:8096/emby/Items/7/Images/Primary?api_key={K}", old.hide(image))
        assertEquals("http://nas:8096/emby/Items/7/Images/Primary?api_key=frisch", new.fill(old.hide(image)))
        assertEquals("ohne Zugang bleibt der Platzhalter", old.hide(movie), none.fill(old.hide(movie)))
        assertEquals("smb://nas/filme/a b.mkv", old.hide("smb://nas/filme/a b.mkv"))
    }

    @Test fun scopeFollowsTheServers() {
        val data = BackupData(
            createdAt = 0,
            provider = XtreamCredentials("http://Anbieter.tv:80", "a", "b"),
            mediaServer = EmbyCredentials("http://nas:8096", "a", "b"),
            share = ShareCredentials("nas/filme/Ordner", "a", "b"),
        )
        assertEquals(BackupScope(mediaServer = true, share = true), BackupScope.of(data, null, null))
        val other = BackupScope.of(
            data,
            mediaServer = EmbyCredentials("http://andere:8096", "a", "b"),
            share = ShareCredentials("""\\NAS\Filme""", "", ""),
        )
        assertEquals(BackupScope(mediaServer = false, share = true), other)
        assertTrue(other.covers(entry("live_1", 1, "LIVE_CHANNEL")) && other.covers(entry("e", 1, "SERIES_EPISODE")))
        assertTrue(other.covers(entry("share_a", 1, "SHARE_VIDEO")))
        assertFalse(other.covers(entry("emby_1", 1, "EMBY_VIDEO")))
        assertFalse(other.covers(BackupMediaFavorite("k", "EMBY", "1", "t")))
        assertTrue(other.covers(BackupMediaFavorite("k", "VOD", "1", "t")))
    }

    @Test fun favoritesComeBackInOrderAndKeepWhatIsHere() {
        val added = BackupMerge.favorites(listOf(5, 3, 9, 5), here = setOf(3), now = 1_000)
        assertEquals(listOf(5 to 999L, 9 to 1_000L), added.map { it.streamId to it.addedAt })
        assertTrue(BackupMerge.favorites(listOf(3), setOf(3, 4), 1).isEmpty())
        val media = BackupMerge.mediaFavorites(
            listOf(BackupMediaFavorite("a", "EMBY", "1", "A", "http://n/i?api_key={K}"), BackupMediaFavorite("b", "VOD", "2", "B")),
            here = setOf("b"),
            secrets = { UrlSecrets(null, null, "t") },
            now = 50,
        )
        assertEquals(listOf(Triple("a", "http://n/i?api_key=t", 50L)), media.map { Triple(it.key, it.imageUrl, it.addedAt) })
    }

    @Test fun savedOrderWinsButOnlyWhereItDiffers() {
        val here = mapOf(
            "a" to ListPrefEntity("a", hidden = true, pinned = false, label = "A", updatedAt = 1),
            "b" to ListPrefEntity("b", hidden = true, pinned = false, label = "B", updatedAt = 1),
        )
        val saved = listOf(BackupListPref("a", hidden = true, label = "A"), BackupListPref("b", hidden = false, label = "B"), BackupListPref("c", pinned = true))
        val changed = BackupMerge.listPrefs(saved, here, now = 7)
        assertEquals(listOf("b", "c"), changed.map { it.key })
        assertTrue(changed.all { it.updatedAt == 7L } && !changed.first().hidden)
    }

    @Test fun newerProgressSurvives() {
        fun local(key: String, at: Long) = WatchHistoryEntity(key, "VOD", "t", null, 1, 2, at, "u")
        val merged = BackupMerge.history(
            saved = listOf(entry("neu", 10, url = "http://a/{U}/{P}/1"), entry("älter", 10), entry("jünger", 10), entry("gelöscht", 10), entry("wieder", 10)),
            here = mapOf("älter" to local("älter", 20), "jünger" to local("jünger", 5)),
            removed = mapOf("gelöscht" to 15L, "wieder" to 5L),
            secrets = { UrlSecrets("u", "p", null) },
        )
        assertEquals(listOf("neu", "jünger", "wieder"), merged.map { it.contentKey })
        assertEquals("http://a/u/p/1", merged.first().resumeStreamUrl)
        assertEquals(10L, merged.first().updatedAt)
    }

    @Test fun oldAndNewerFilesStayReadable() {
        val json = Json { ignoreUnknownKeys = true }
        val data = BackupData(createdAt = 5, favorites = listOf(1), history = listOf(entry("a", 1)))
        assertEquals(data, json.decodeFromString<BackupData>(json.encodeToString(data)))
        assertEquals(BackupData(createdAt = 5), json.decodeFromString<BackupData>("""{"createdAt":5,"spaeter":{"x":1}}"""))
    }
}
