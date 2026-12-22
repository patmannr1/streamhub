package tv.streamhub.feature.common

import org.junit.Assert.assertEquals
import org.junit.Test

class MoveTileTest {

    private val row = listOf("a", "b", "c", "d")

    @Test
    fun `eine Zeile schiebt nach links und rechts und haelt am Rand`() {
        assertEquals(listOf("b", "a", "c", "d"), moveTile(row, "b", MoveDirection.LEFT))
        assertEquals(listOf("a", "c", "b", "d"), moveTile(row, "b", MoveDirection.RIGHT))
        assertEquals(row, moveTile(row, "a", MoveDirection.LEFT))
        assertEquals(row, moveTile(row, "d", MoveDirection.RIGHT))
    }

    @Test
    fun `hoch und runter tun in einer Zeile nichts`() {
        row.forEach { key ->
            assertEquals(row, moveTile(row, key, MoveDirection.UP))
            assertEquals(row, moveTile(row, key, MoveDirection.DOWN))
        }
    }

    @Test
    fun `auf der Startseite geht es nur bis zur letzten sichtbaren Kachel`() {
        // Zu sehen sind drei, "d" steht nur in Live TV.
        assertEquals(row, moveTile(row, "c", MoveDirection.RIGHT, count = 3))
        assertEquals(listOf("a", "c", "b", "d"), moveTile(row, "b", MoveDirection.RIGHT, count = 3))
        assertEquals(row, moveTile(row, "d", MoveDirection.LEFT, count = 3))
    }

    @Test
    fun `im Raster springen hoch und runter eine Reihe weiter, die anderen ruecken auf`() {
        // 1 2 3
        // 4 5 6
        // 7 8
        val grid = (1..8).toList()
        assertEquals(listOf(1, 3, 4, 5, 2, 6, 7, 8), moveTile(grid, 2, MoveDirection.DOWN, columns = 3))
        assertEquals(listOf(1, 5, 2, 3, 4, 6, 7, 8), moveTile(grid, 5, MoveDirection.UP, columns = 3))
        assertEquals(grid, moveTile(grid, 2, MoveDirection.UP, columns = 3))
        assertEquals(grid, moveTile(grid, 7, MoveDirection.DOWN, columns = 3))
    }

    @Test
    fun `runter in eine kuerzere letzte Reihe landet ganz hinten`() {
        val grid = (1..8).toList()
        assertEquals(listOf(1, 2, 3, 4, 5, 7, 8, 6), moveTile(grid, 6, MoveDirection.DOWN, columns = 3))
    }

    @Test
    fun `im Raster geht es ueber den Zeilenrand weiter`() {
        val grid = (1..6).toList()
        assertEquals(listOf(1, 2, 4, 3, 5, 6), moveTile(grid, 3, MoveDirection.RIGHT, columns = 3))
        assertEquals(listOf(1, 2, 4, 3, 5, 6), moveTile(grid, 4, MoveDirection.LEFT, columns = 3))
    }

    @Test
    fun `eine verschwundene Kachel aendert nichts`() {
        assertEquals(row, moveTile(row, "weg", MoveDirection.LEFT))
        assertEquals(emptyList<String>(), moveTile(emptyList(), "a", MoveDirection.DOWN))
    }
}
