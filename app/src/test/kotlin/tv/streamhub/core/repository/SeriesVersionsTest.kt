package tv.streamhub.core.repository

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import tv.streamhub.core.database.SeriesEntity
import tv.streamhub.core.database.WatchHistoryEntity
import tv.streamhub.core.provider.ProviderIds

/** Dieselbe Serie in "Serien" und "Serien - UHD". */
class SeriesVersionsTest {

    private val categories = mapOf("1" to "Serien", "2" to "Serien - UHD", "3" to "Action", "4" to "Anime")

    private fun series(id: Int, name: String, category: String = "1", cover: String? = null, modified: Long? = null) =
        SeriesEntity(id, name, category, cover, null, null, modified)

    private fun collapse(vararg series: SeriesEntity) = SeriesVersions.collapse(series.toList(), categories).map { it.seriesId }

    @Test
    fun oneTilePerSeries() {
        // Die normale Fassung steht für die Serie, auch wenn die in UHD zuerst kommt und neuer ist.
        assertEquals(listOf(1, 5), collapse(series(2, "Beispielserie (2022)", "2", "b.jpg", 9), series(5, "Dune: Prophecy (2024)"), series(1, "Beispielserie (2022)", "1", "a.jpg", 3)))
        assertEquals(listOf(1), collapse(series(1, "Squid Game (2021)"), series(2, "Squid Game (2021) 4K"), series(3, "4K | Squid Game (2021)")))
        // Gleiche Qualität: die zuletzt aktualisierte.
        assertEquals(listOf(3), collapse(series(1, "Reacher (2022)", modified = 1), series(3, "Reacher (2022)", "3", modified = 2)))
    }

    @Test
    fun otherSeriesStayApart() {
        assertEquals(2, collapse(series(1, "Ghosts (2019)"), series(2, "Ghosts (2021)", "2")).size)
        assertEquals(2, collapse(series(1, "Shōgun", cover = "a.jpg"), series(2, "Shōgun", "2", "b.jpg")).size)
        assertEquals(2, collapse(series(1, "Reacher (2022)"), series(ProviderIds.id(2, 1)!!, "Reacher (2022)")).size)
        // Nur in UHD vorhanden: dann eben die.
        assertEquals(listOf(7), collapse(series(7, "Skeleton Crew (2024)", "2")))
    }

    @Test
    fun versionsAndTheirLabels() {
        val all = listOf(series(2, "Beispielserie (2022)", "2"), series(1, "Beispielserie (2022)"), series(3, "Beispielserie (2025)"))
        val versions = SeriesVersions.of(all[0], all, categories)
        assertEquals(listOf(1, 2), versions.map { it.seriesId })
        assertEquals(mapOf(1 to "Serien", 2 to "Serien - UHD"), SeriesVersions.labels(versions, emptyMap(), categories))
    }

    @Test
    fun favoriteCountsForEveryVersion() {
        val hd = MediaFavoritesRepository.forSeries(series(1, "Beispielserie (2022)"))
        val keys = setOf(hd.key, hd.titleKey!!)
        assertTrue(keys.isFavorite(MediaFavoritesRepository.forSeries(series(2, "Beispielserie (2022) 4K", "2"))))
        assertFalse(keys.isFavorite(MediaFavoritesRepository.forSeries(series(2, "Beispielserie (2025)"))))
        assertNull(MediaFavoritesRepository.forSeries(series(1, "Shōgun")).titleKey)
    }

    // ---------- Verlauf über alle Fassungen ----------

    private val title = "Beispielserie (2022)"

    private fun entry(id: Int, episode: Int, position: Long, at: Long, duration: Long = 100, series: String = title) =
        WatchHistoryEntity("episode_$id", "SERIES_EPISODE", series, null, position, duration, at, "", null, "Staffel 1 · Folge $episode · Titel")

    private fun target(id: Int, episode: Int, series: String = title) =
        WatchTarget("episode_$id", "SERIES_EPISODE", series, null, "", null, "Staffel 1 · Folge $episode · Anderer Titel")

    @Test
    fun watchedInOneVersionIsWatched() {
        val progress = mapOf("episode_11" to 0.2f, "episode_21" to 1f, episodeTitleKey("$title 4K", 1, 1) to 1f)
        assertEquals(1f, progress.episodeFraction("11", title, 1, 1))
        assertEquals(1f, progress.episodeFraction("99", title, 1, 1))
        assertNull(progress.episodeFraction("12", title, 1, 2))
        // Ohne Jahr kann es eine andere Serie sein: der eigene Stand geht vor.
        val shogun = mapOf("episode_1" to 0.2f, episodeTitleKey("Shōgun", 1, 1) to 1f)
        assertEquals(0.2f, shogun.episodeFraction("1", "Shōgun", 1, 1))
        // Vier von acht gesehen, egal welche Fassung die Kachel zeigt.
        val seen = (1..4).associate { episodeTitleKey(title, 1, it) to 1f }
        val index = SeriesWatchIndex.build(seen, mapOf(1 to 8, 2 to 4))
        assertEquals(0.5f, index.fraction(1, title))
        assertEquals(1f, index.fraction(2, "$title UHD"))
    }

    @Test
    fun switchingContinuesWhereYouWere() {
        val history = listOf(entry(11, 1, 100, 1), entry(12, 2, 40, 5), entry(22, 2, 10, 3), entry(23, 3, 0, 9, NEXT_UP_DURATION_MS), entry(13, 3, 30, 2))
        val states = currentStates(listOf(target(21, 1), target(22, 2), target(23, 3), target(24, 4)), history)
        assertEquals("episode_11", states["episode_21"]?.contentKey)
        // Der jüngste Stand gilt, nicht der eigene ältere.
        assertEquals(40L, states["episode_22"]?.positionMs)
        // Nur vorgemerkt ist kein Stand - in der anderen Fassung war man schon bei 30.
        assertEquals(30L, states["episode_23"]?.positionMs)
        assertNull(states["episode_24"])
        // Ohne Jahr im Titel zählt nur derselbe Eintrag.
        assertTrue(currentStates(listOf(target(2, 1, "Shōgun")), listOf(entry(1, 1, 40, 1, series = "Shōgun"))).isEmpty())
    }

    @Test
    fun continueWatchingShowsAnEpisodeOnce() {
        val hd = entry(12, 2, 0, 5, NEXT_UP_DURATION_MS)
        val uhd = entry(22, 2, 40, 8)
        assertEquals(listOf(uhd), currentVersions(listOf(uhd, hd), emptyList()))
        // In UHD zu Ende gesehen: die Vormerkung in HD verschwindet, die für Folge 3 bleibt.
        val next = entry(23, 3, 0, 10, NEXT_UP_DURATION_MS)
        assertEquals(listOf(next), currentVersions(listOf(next, hd), listOf(entry(22, 2, 100, 9))))
    }
}
