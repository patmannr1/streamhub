package tv.streamhub.core.database

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CatalogSearchTest {

    @Test
    fun woerterOhneSatzzeichenUndDoppelte() {
        assertEquals(listOf("Dune", "Part", "Two"), CatalogSearch.words("  Dune:  Part Two "))
        assertEquals(listOf("herr", "ringe"), CatalogSearch.words("herr ringe HERR"))
        assertEquals(listOf("9-1-1"), CatalogSearch.words("9-1-1 -"))
        assertEquals(emptyList<String>(), CatalogSearch.words("  & "))
    }

    @Test
    fun jedesWortEineBedingung() {
        val (sql, args) = CatalogSearch.build("vod_items", "name", "herr ringe", "name", 25)!!
        assertTrue(sql.startsWith("SELECT * FROM vod_items WHERE (name LIKE ? ESCAPE '\\') AND (name LIKE ? ESCAPE '\\') "))
        assertTrue(sql.endsWith(", name LIMIT 25"))
        assertEquals(listOf("%herr%", "%ringe%", "herr ringe%", "herr%", "% herr%"), args)
    }

    @Test
    fun umlauteInBeidenSchreibweisenUndPlatzhalterWoertlich() {
        val (_, args) = CatalogSearch.build("series", "name", "über c_d", "name", 25)!!
        assertEquals(listOf("%über%", "%ÜBER%", "%c\\_d%"), args.take(3))
    }

    @Test
    fun ohneWoerterKeineAbfrage() {
        assertNull(CatalogSearch.build("vod_items", "name", " : ", "name", 25))
    }
}
