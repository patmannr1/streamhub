package tv.streamhub.core.tvhome

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import tv.streamhub.core.database.WatchHistoryEntity

class WatchNextRulesTest {
    private val minute = 60_000L

    private fun entry(
        key: String,
        type: String = "VOD",
        title: String = "Film $key",
        position: Long = 30 * minute,
        duration: Long = 100 * minute,
        subtitle: String? = null,
        image: String? = "http://a/plakat.jpg",
        backdrop: String? = null,
    ) = WatchHistoryEntity(key, type, title, image, position, duration, 1_000, "http://a/x", backdrop, subtitle)

    private fun keys(vararg entries: WatchHistoryEntity) = WatchNextRules.select(entries.toList()).map { it.key }

    @Test fun onlyMoviesAndEpisodesWithAPicture() {
        assertEquals(
            listOf("film", "emby"),
            keys(
                entry("film"), entry("emby", "EMBY_VIDEO"), entry("lied", "EMBY_AUDIO"), entry("archiv", "LIVE_ARCHIVE"),
                entry("ordner", "SHARE_VIDEO"), entry("ohneBild", image = null), entry("leer", image = ""),
            ),
        )
    }

    @Test fun notBeforeItReallyStarted() {
        assertEquals("nur angetippt", emptyList<String>(), keys(entry("a", position = minute)))
        assertEquals("kurzer Film: 3 %", listOf("a"), keys(entry("a", position = minute, duration = 30 * minute)))
        val episode = "Staffel 1 · Folge 2 · Pilot"
        assertEquals("Folge erst nach 2 Minuten", emptyList<String>(), keys(entry("a", "SERIES_EPISODE", position = minute, duration = 30 * minute, subtitle = episode)))
        assertEquals(listOf("a"), keys(entry("a", "SERIES_EPISODE", position = 2 * minute, duration = 30 * minute, subtitle = episode)))
        assertEquals("Kurzclip", emptyList<String>(), keys(entry("a", position = 2 * minute, duration = 3 * minute)))
    }

    @Test fun oneEpisodePerSeriesWithItsNumbers() {
        val items = WatchNextRules.select(
            listOf(
                entry("e3", "SERIES_EPISODE", "Dark", position = 0, duration = 2, subtitle = "Staffel 1 · Folge 3 · Gestern · und heute", backdrop = "http://a/quer.jpg"),
                entry("e2", "SERIES_EPISODE", "dark ", subtitle = "Staffel 1 · Folge 2"),
                entry("film", title = "Dark"),
            ),
        )
        assertEquals(listOf("e3", "film"), items.map { it.key })
        val next = items.first()
        assertTrue(next.nextUp)
        assertEquals(WatchNextItem.Episode(1, 3, "Gestern · und heute"), next.episode)
        assertEquals("vorgemerkt: keine Länge", 0L, next.durationMs)
        assertEquals(listOf("http://a/quer.jpg", "http://a/plakat.jpg"), next.images)
        assertNull(items.last().episode)
    }

    @Test fun staysShort() {
        assertEquals(10, WatchNextRules.select((1..30).map { entry("$it") }).size)
    }
}
