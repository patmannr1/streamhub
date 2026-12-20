package tv.streamhub.core.description

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

class TitleQueriesTest {

    private fun movie(name: String, released: String? = null) = TitleQueries.of(name, released)

    @Test
    fun providerDecorationIsRemoved() {
        val dune = listOf(TitleQuery("Dune: Part Two", 2024))
        for (name in listOf(
            "Dune: Part Two (2024)", "DE: Dune: Part Two (2024) 4K", "|DE| Dune: Part Two [2024]", "4K - DE - Dune: Part Two (2024) (HDR)",
            "[DE] Dune: Part Two UHD (2024)", "DE ▎ Dune: Part Two (2024)", "DE | Dune: Part Two 2024",
        )) assertEquals(name, dune, movie(name))
    }

    @Test
    fun ordinaryTitlesKeepTheirBeginning() {
        assertEquals(listOf(TitleQuery("It: Kapitel 2", 2019)), movie("It: Kapitel 2 (2019)"))
        assertEquals(listOf(TitleQuery("M - Eine Stadt sucht einen Mörder", 1931)), movie("M - Eine Stadt sucht einen Mörder (1931)"))
        assertEquals(listOf(TitleQuery("Der Pate", 1972)), movie("Der Pate (1972)"))
        assertEquals(listOf(TitleQuery("Es", 2017)), movie("DE: Es (2017)"))
    }

    @Test
    fun yearComesFromTheNameOrTheProvider() {
        assertEquals(listOf(TitleQuery("Heat", 1995)), movie("Heat", "1995-12-15"))
        assertEquals(listOf(TitleQuery("Heat", 1995)), movie("Heat", "15.12.1995"))
        assertEquals("Name geht vor", listOf(TitleQuery("Heat", 1995)), movie("Heat (1995)", "2021-01-01"))
        assertEquals(emptyList<TitleQuery>(), movie("Heat"))
        assertEquals(emptyList<TitleQuery>(), movie("Heat", "unbekannt"))
        assertEquals(emptyList<TitleQuery>(), movie("(2024)", null))
    }

    @Test
    fun yearInsideTheTitleStays() {
        assertEquals(TitleQuery("Blade Runner 2049", 2017), movie("Blade Runner 2049", "2017-10-04").first())
        assertEquals(listOf(TitleQuery("Blade Runner 2049", 2017)), movie("Blade Runner 2049 (2017)"))
        assertEquals(listOf(TitleQuery("1917", 2019)), movie("1917 (2019)"))
        assertEquals(listOf(TitleQuery("2012", 2009)), movie("2012", "2009-11-10"))
    }

    @Test
    fun seasonsAreNotPartOfASeriesTitle() {
        assertEquals(listOf(TitleQuery("Dark", 2017)), TitleQueries.of("DE: Dark (2017) S01", null, series = true))
        assertEquals(listOf(TitleQuery("Dark", 2017)), TitleQueries.of("Dark - Staffel 2", "2017-12-01", series = true))
    }

    @Test
    fun sameTitleInDifferentSpelling() {
        assertEquals(TitleQueries.key("Spider-Man: No Way Home"), TitleQueries.key("Spiderman - No Way Home"))
        assertEquals(TitleQueries.key("Fast & Furious"), TitleQueries.key("Fast and Furious"))
        assertEquals(TitleQueries.key("Amélie"), TitleQueries.key("Amelie"))
        assertEquals(TitleQueries.key("Größenwahn für Anfänger"), TitleQueries.key("Groessenwahn fuer Anfaenger"))
        assertEquals(TitleQueries.key("Der Pate II"), TitleQueries.key("Der Pate 2"))
        assertNotEquals(TitleQueries.key("Der Pate"), TitleQueries.key("Der Pate II"))
        assertNotEquals(TitleQueries.key("Alien"), TitleQueries.key("Aliens"))
    }

    private data class Hit(val id: Int, override val year: Int?, override val names: List<String>) : TitleHit

    private fun hit(id: Int, year: Int?, vararg names: String) = Hit(id, year, names.toList())

    @Test
    fun onlyTheCertainHitCounts() {
        val query = TitleQuery("Es", 2017)
        fun ids(vararg hits: Hit) = TitleQueries.candidates(hits.toList(), query).map { it.id }
        assertEquals(listOf(2), ids(hit(1, 1990, "Es"), hit(2, 2017, "Es"), hit(3, 2017, "Es Kapitel 2")))
        assertEquals("ein Jahr Abstand reicht", listOf(1), ids(hit(1, 2016, "Es")))
        assertEquals("das richtige Jahr geht vor", listOf(2), ids(hit(1, 2016, "Es"), hit(2, 2017, "Es")))
        assertEquals("zwei gleiche: unentschieden", listOf(1, 2), ids(hit(1, 2017, "Es"), hit(2, 2017, "Es")))
        assertEquals("Originaltitel zählt", listOf(1), ids(hit(1, 2017, "It", "Es")))
        assertEquals(emptyList<Int>(), ids(hit(1, 2012, "Es"), hit(2, null, "Es"), hit(3, 2017, "Esel")))
    }
}
