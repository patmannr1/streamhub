package tv.streamhub.core.repository

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import tv.streamhub.core.database.MediaFavoriteEntity
import tv.streamhub.core.database.VodItemEntity
import tv.streamhub.core.database.WatchHistoryEntity
import tv.streamhub.core.provider.ProviderIds

class FilmVersionsTest {

    private val categories = mapOf("1" to "Alle Filme (2026)", "2" to "3D Filme", "3" to "Neu", "4" to "4K UHD", "5" to "Ultra HD - 2026", "6" to "Augenkrebs", "7" to "Full HD")

    private fun film(id: Int, name: String, category: String = "1", icon: String? = null, added: Long? = null) =
        VodItemEntity(id, name, category, icon, "mkv", "7", added)

    private fun collapse(vararg films: VodItemEntity) = FilmVersions.collapse(films.toList(), categories).map { it.streamId }

    @Test
    fun sameTitleAndYearIsOneFilm() {
        assertEquals(listOf(2, 9), collapse(film(1, "Jumanji (2017)", "3", added = 5), film(9, "Alien (1979)"), film(2, "Jumanji  (2017)", added = 8)))
        assertEquals(listOf(1), collapse(film(1, "Dune (2024)"), film(2, "DUNE (2024) 4K"), film(3, "Dune (2024) [HEVC 1080p]"), film(4, "4K | Dune (2024)"), film(5, "Dune UHD (2024)")))
    }

    @Test
    fun otherFilmsStayApart() {
        // Anderes Jahr, andere Sprache, andere Schnittfassung.
        assertEquals(4, collapse(film(1, "Dune (2021)"), film(2, "Dune (1984)"), film(3, "EN: Dune (2021)"), film(4, "Dune (2021) Extended Cut")).size)
        assertEquals(2, collapse(film(1, "Dune (2021)"), film(2, "Dune (2021) (Türkisch)")).size)
        // "Step Up 3D" und "Planet HD" heißen so.
        assertEquals("Step Up 3D (2010)", FilmVersions.baseName("Step Up 3D (2010)"))
        assertEquals("Planet HD", FilmVersions.baseName("Planet HD"))
    }

    @Test
    fun withoutYearOnlyTheSamePosterCounts() {
        assertEquals(2, collapse(film(1, "Halloween", icon = "a.jpg"), film(2, "Halloween", icon = "b.jpg")).size)
        assertEquals(1, collapse(film(1, "Halloween", icon = "a.jpg"), film(2, "Halloween", icon = "a.jpg")).size)
        assertEquals(2, collapse(film(1, "Halloween"), film(2, "Halloween", icon = "")).size)
    }

    @Test
    fun threeDStaysApartEvenIfOnlyTheCategoryTells() {
        assertEquals(listOf(1, 2), collapse(film(1, "Jumanji (2017)"), film(2, "Jumanji (2017)", "2"), film(3, "Jumanji (2017)", "2")))
        assertEquals(listOf(1, 2), collapse(film(1, "Jumanji (2017)"), film(2, "Jumanji (2017) 3D")))
        assertEquals(listOf(1), collapse(film(1, "Step Up 3D (2010)"), film(2, "Step Up 3D (2010)", "3")))
    }

    @Test
    fun threeDIsVisibleInTheTitle() {
        fun names(vararg films: VodItemEntity) = FilmVersions.collapse(films.toList(), categories).map { it.name }
        assertEquals(listOf("Jumanji (2017)", "Jumanji (2017) 3D"), names(film(1, "Jumanji (2017)"), film(2, "Jumanji (2017)", "2")))
        assertEquals(listOf("Step Up 3D (2010)", "Alien (1979) 3D"), names(film(1, "Step Up 3D (2010)", "2"), film(2, "Alien (1979) 3D", "2")))
        assertEquals(listOf("Jumanji (2017) 3D"), names(film(2, "Jumanji (2017)", "2")))
        // Die Filmseite findet auch vom gekennzeichneten Eintrag aus alle Fassungen, und der Titel behält das "3D".
        val shown = film(2, "Jumanji (2017) 3D", "2")
        val catalog = listOf(film(1, "Jumanji (2017)"), film(2, "Jumanji (2017)", "2"), film(3, "Jumanji (2017)", "2"))
        assertEquals(setOf(2, 3), FilmVersions.of(shown, catalog, categories).map { it.streamId }.toSet())
        assertEquals(setOf("Jumanji (2017) 3D"), FilmVersions.of(shown, catalog, categories).map { it.name }.toSet())
        assertEquals("Jumanji (2017) 3D", FilmVersions.title(shown.name))
        assertEquals("Dune (2024)", FilmVersions.title("Dune (2024) 4K"))
        assertEquals(mapOf(2 to "3D Filme (1)", 3 to "3D Filme (2)"), FilmVersions.labels(listOf(shown, catalog[2]), emptyMap(), categories))
    }

    @Test
    fun providersStayApart() {
        val other = ProviderIds.id(2, 1)!!
        assertEquals(listOf(1, other), collapse(film(1, "Dune (2024)"), film(other, "Dune (2024)")))
    }

    @Test
    fun normalQualityLeadsAndNewestWinsATie() {
        assertEquals(listOf(2), collapse(film(1, "Dune (2024) 4K", added = 9), film(2, "Dune (2024)", added = 1)))
        assertEquals(listOf(2), collapse(film(1, "Dune (2024)", "4", added = 9), film(2, "Dune (2024)", added = 1)))
        assertEquals(listOf(1), collapse(film(1, "Dune (2024) 4K"), film(2, "Dune (2024) HDCAM")))
        assertEquals(listOf(3), collapse(film(1, "Dune (2024)", added = 1), film(2, "Dune (2024)"), film(3, "Dune (2024)", added = 3)))
        // Gleichstand ohne Datum: die erste bleibt, sonst spränge die Liste bei jedem Laden.
        assertEquals(listOf(1), collapse(film(1, "Dune (2024)"), film(2, "Dune (2024)")))
    }

    /** Beim echten Anbieter gefunden: ausgeschriebenes "Ultra HD" und eine eigene Kategorie für Mitschnitte. */
    @Test
    fun categoryDecidesWhatPlaysFirst() {
        assertEquals(listOf(2), collapse(film(1, "Dune (2024)", "5", added = 9), film(2, "Dune (2024)", added = 1)))
        assertEquals(listOf(2), collapse(film(1, "Dune (2024)", "6", added = 9), film(2, "Dune (2024)", added = 1)))
        assertEquals(listOf(1), collapse(film(1, "Dune (2024)", "5", added = 1), film(2, "Dune (2024)", "6", added = 9)))
        assertEquals(listOf(1), collapse(film(1, "Dune (2024)", "7", added = 9), film(2, "Dune (2024)", added = 1)))
        val all = listOf(film(1, "Dune (2024)", "6", added = 9), film(2, "Dune (2024)", "5", added = 8), film(3, "Dune (2024)", added = 1))
        assertEquals(listOf(3, 2, 1), FilmVersions.of(all[0], all, categories).map { it.streamId })
    }

    @Test
    fun spelledOutQualityIsNoTitle() {
        for (name in listOf("Dune (2024) Ultra HD", "Dune (2024) [Ultra-HD]", "Ultra HD | Dune (2024)", "Dune Ultra HD (2024)", "Dune (2024) Full HD", "Dune (2024) UltraHD HDR"))
            assertEquals(name, "Dune (2024)", FilmVersions.baseName(name))
        assertEquals(listOf(2), collapse(film(1, "Dune (2024) Ultra HD", added = 9), film(2, "Dune (2024) Full HD", added = 1)))
        assertEquals("Ultra (2024)", FilmVersions.baseName("Ultra (2024) HD"))
    }

    @Test
    fun versionsOfAFilm() {
        val all = listOf(film(1, "Dune (2024) 4K"), film(2, "Dune (2024)"), film(3, "Dune: Teil 2 (2024)"), film(4, "Dune (2024)", "2"))
        assertEquals(listOf(2, 1), FilmVersions.of(all[0], all, categories).map { it.streamId })
        assertEquals(listOf(4), FilmVersions.of(all[3], all, categories).map { it.streamId })
        // Auch wenn die Datenbank ihn gerade nicht findet (Katalog wird neu geladen).
        assertEquals(listOf(2), FilmVersions.of(all[1], emptyList(), categories).map { it.streamId })
    }

    @Test
    fun searchPatternFindsEveryNotation() {
        val like = Regex(FilmVersions.searchPattern("100% Wolf_Kind (2020) 4K").replace("\\%", "\u0001").replace("\\_", "_").split('%').joinToString(".*") { Regex.escape(it.replace('\u0001', '%')) })
        for (name in listOf("100% Wolf_Kind (2020)", "4K | 100% Wolf_Kind (2020)", "100% Wolf_Kind UHD (2020) HDR")) assertTrue(name, like.matches(name))
        assertFalse(like.matches("100% Wolf_Kind (2021)"))
        assertEquals("%50\\% Liebe%(2020)%", FilmVersions.searchPattern("50% Liebe (2020)"))
        assertEquals("%Halloween%", FilmVersions.searchPattern("Halloween"))
    }

    @Test
    fun labelsTellVersionsApart() {
        val versions = listOf(film(1, "Dune (2024)"), film(2, "Dune (2024)", "3"), film(3, "Dune (2024) 4K HDR", "4"))
        assertEquals(mapOf(1 to "Alle Filme (2026)", 2 to "Neu", 3 to "4K HDR"), FilmVersions.labels(versions, emptyMap(), categories))
        assertEquals(
            mapOf(1 to "Full HD · Alle Filme (2026)", 2 to "Full HD · Neu", 3 to "4K · HEVC"),
            FilmVersions.labels(versions, mapOf(1 to "Full HD", 2 to "Full HD", 3 to "4K · HEVC"), categories),
        )
        val same = listOf(film(1, "Dune (2024)"), film(2, "Dune (2024)"))
        assertEquals(mapOf(1 to "Alle Filme (2026) (1)", 2 to "Alle Filme (2026) (2)"), FilmVersions.labels(same, emptyMap(), categories))
        assertEquals(mapOf(1 to "Fassung (1)", 2 to "Fassung (2)"), FilmVersions.labels(same, emptyMap(), emptyMap()))
    }

    // ---------- Verlauf und Favoriten über alle Fassungen ----------

    private fun entry(id: Int, title: String, position: Long, at: Long, kind: String = "VOD") =
        WatchHistoryEntity("vod_$id", kind, title, null, position, 100, at, "")

    @Test
    fun continueWatchingShowsAFilmOnce() {
        val started = listOf(entry(2, "Dune (2024) 4K", 50, 9), entry(1, "Dune (2024)", 20, 5), entry(3, "Alien (1979)", 10, 4))
        assertEquals(listOf("vod_2", "vod_3"), currentVersions(started, emptyList()).map { it.contentKey })
        // In 4K zu Ende gesehen, der Anfang in HD bleibt nicht stehen - ein neuer Anlauf danach schon.
        assertEquals(listOf("vod_3"), currentVersions(started, listOf(entry(7, "Dune (2024) UHD", 100, 10))).map { it.contentKey })
        assertEquals(listOf("vod_2", "vod_3"), currentVersions(started, listOf(entry(7, "Dune (2024) UHD", 100, 8))).map { it.contentKey })
    }

    @Test
    fun continueWatchingKeepsEverythingElse() {
        val started = listOf(entry(1, "Halloween", 50, 9), entry(2, "Halloween", 20, 5), entry(3, "Carrie (2026)", 10, 4, "SERIES_EPISODE"), entry(4, "Carrie (2026)", 10, 3, "SERIES_EPISODE"))
        assertEquals(started, currentVersions(started, emptyList()))
    }

    @Test
    fun watchedInOneVersionIsWatched() {
        val progress = mapOf("vod_1" to 0.1f, "vod_2" to 1f, vodTitleKey("Dune (2024) 4K") to 1f, "vod_5" to 0.3f, vodTitleKey("Halloween") to 1f)
        assertEquals(1f, progress.vodFraction(1, "Dune (2024)"))
        assertEquals(1f, progress.vodFraction(9, "Dune (2024)"))
        assertEquals(0.3f, progress.vodFraction(5, "Halloween"))
        assertNull(progress.vodFraction(1000, "Alien (1979)"))
        // 3D ist ein eigener Film: weder Haken noch Fortschritt der normalen Fassung.
        assertNull(progress.vodFraction(1001, "Dune (2024) 3D"))
    }

    @Test
    fun favoriteCountsForEveryVersion() {
        fun favorite(id: Int, title: String) = MediaFavoritesRepository.forVod(film(id, title))
        val dune = favorite(1, "Dune (2024)")
        val keys = setOf(dune.key, dune.titleKey!!)
        assertTrue(keys.isFavorite(favorite(2, "Dune (2024) 4K")))
        assertFalse(keys.isFavorite(favorite(2, "Dune (2021)")))
        assertFalse(keys.isFavorite(favorite(ProviderIds.id(2, 1)!!, "Dune (2024)")))
        assertFalse(keys.isFavorite(favorite(2, "Dune (2024) 3D")))
        assertNull(favorite(1, "Halloween").titleKey)
        val series = MediaFavoriteEntity(key = "series:1", kind = MediaFavoriteEntity.KIND_SERIES, refId = "1", title = "Dune (2024)", imageUrl = null, addedAt = 1)
        // Film und Serie gleichen Namens bleiben zweierlei.
        assertNotEquals(dune.titleKey, series.titleKey)
        assertFalse(keys.isFavorite(series))
    }
}
