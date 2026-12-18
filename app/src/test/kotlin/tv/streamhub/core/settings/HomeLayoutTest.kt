package tv.streamhub.core.settings

import org.junit.Assert.assertEquals
import org.junit.Test

class HomeLayoutTest {

    @Test
    fun newRowLandsBehindItsPredecessor() {
        // Gespeichert von 0.9.x, also noch ohne "Neue Folgen" - und mit eigener Reihenfolge.
        val stored = "FAVORITES,CONTINUE_WATCHING,-MEDIA_FAVORITES,NOW_ON_TV,NEW_MOVIES,NEW_SERIES,EMBY_LATEST,RECENTLY_WATCHED,QUICK_LINKS"
        val layout = HomeLayout.parse(stored)
        assertEquals(
            listOf(
                // Streaming-Apps (seit 0.9.19) gehört direkt unter das große Bild.
                HomeRowKind.STREAMING_APPS,
                HomeRowKind.FAVORITES, HomeRowKind.CONTINUE_WATCHING, HomeRowKind.NEW_EPISODES, HomeRowKind.MEDIA_FAVORITES,
                HomeRowKind.NOW_ON_TV, HomeRowKind.NEW_MOVIES, HomeRowKind.NEW_SERIES, HomeRowKind.EMBY_LATEST,
                HomeRowKind.RECENTLY_WATCHED, HomeRowKind.QUICK_LINKS,
            ),
            layout.rows.map { it.first },
        )
        assertEquals(true, layout.rows.first { it.first == HomeRowKind.NEW_EPISODES }.second)
        assertEquals(false, layout.rows.first { it.first == HomeRowKind.MEDIA_FAVORITES }.second)
    }

    @Test
    fun movedOrHiddenStreamingRowStaysWhereItWasPut() {
        val stored = HomeLayout.DEFAULT.move(HomeRowKind.STREAMING_APPS, 1).toggle(HomeRowKind.STREAMING_APPS)
        val parsed = HomeLayout.parse(stored.serialize())
        assertEquals(stored, parsed)
        assertEquals(HomeRowKind.STREAMING_APPS to false, parsed.rows[1])
    }

    @Test
    fun hiddenNewRowStaysHidden() {
        val stored = HomeLayout.DEFAULT.toggle(HomeRowKind.NEW_EPISODES).serialize()
        assertEquals(false, HomeLayout.parse(stored).rows.first { it.first == HomeRowKind.NEW_EPISODES }.second)
    }
}
