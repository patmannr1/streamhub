package tv.streamhub.core.livetv

import org.junit.Assert.assertEquals
import org.junit.Test
import tv.streamhub.core.database.LiveChannelEntity

class FavoriteOrderTest {

    private fun channel(id: Int) = LiveChannelEntity(
        streamId = id, num = null, name = "Sender $id", streamIcon = null, epgChannelId = null, categoryId = "1",
    )

    private fun group(vararg ids: Int) = ChannelGroup("g${ids.first()}", "Sender ${ids.first()}", ids.map(::channel))

    private fun sort(items: List<Int>, order: List<Int>) = FavoriteOrder.sort(items, order) { it }

    @Test
    fun `lesen und schreiben, Unlesbares faellt weg`() {
        assertEquals(listOf(12, 7, 300), FavoriteOrder.parse(FavoriteOrder.format(listOf(12, 7, 300))))
        assertEquals(listOf(5, 9), FavoriteOrder.parse("5, x,9,,5"))
        assertEquals(emptyList<Int>(), FavoriteOrder.parse(null))
        assertEquals(emptyList<Int>(), FavoriteOrder.parse(""))
    }

    @Test
    fun `ohne eigene Reihenfolge bleibt die des Hinzufuegens`() {
        assertEquals(listOf(3, 1, 2), sort(listOf(3, 1, 2), emptyList()))
    }

    @Test
    fun `neue Favoriten stehen hinten, entfernte stoeren nicht`() {
        assertEquals(listOf(2, 1, 9, 8), sort(listOf(1, 9, 2, 8), order = listOf(2, 77, 1)))
    }

    @Test
    fun `gespeichert wird der gemerkte Favorit, nicht die gezeigte Variante`() {
        // Gezeigt wird Variante 11, gemerkt ist 10.
        val groups = listOf(group(11, 10), group(20))
        assertEquals(listOf(20, 10), FavoriteOrder.toSave(listOf(20, 11), groups, previous = emptyList(), favorites = setOf(10, 20)))
    }

    @Test
    fun `sind zwei Varianten desselben Senders gemerkt, bleiben sie beisammen`() {
        val groups = listOf(group(11, 10), group(20))
        assertEquals(listOf(20, 11, 10), FavoriteOrder.toSave(listOf(20, 11), groups, previous = listOf(10, 20, 11), favorites = setOf(10, 11, 20)))
    }

    @Test
    fun `Favoriten ohne Sender im Katalog bleiben erhalten, Verschwundenes faellt weg`() {
        val saved = FavoriteOrder.toSave(listOf(3, 1), listOf(group(1), group(3)), previous = listOf(50, 1, 60, 3), favorites = setOf(1, 3, 50))
        assertEquals(listOf(3, 1, 50), saved)
    }
}
