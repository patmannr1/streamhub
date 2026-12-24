package tv.streamhub.core.repository

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Die Titel stehen so in echten Katalogen; geprüft wurden die Regeln an 10.000 davon. */
class FilmSeriesTest {

    /** Wer in welchem Film mitspielt - fehlt einer, weiß der Anbieter nichts. */
    private val people = HashMap<String, Set<String>>()
    private val asked = ArrayList<String>()

    private fun find(shown: String, vararg others: String): List<SeriesPart<String>> = runBlocking {
        FilmSeries.find(FilmSeries.film(shown, shown), others.map { FilmSeries.film(it, it) }) { asked += it; people[it].orEmpty() }
    }

    private fun films(shown: String, vararg others: String): List<String> = find(shown, *others).map { it.film }
    private fun labels(shown: String, vararg others: String): List<String> = find(shown, *others).map { it.label }

    @Test
    fun `zu Teil 3 gehoeren Teil 1 und 2`() {
        assertEquals(
            listOf("Hangover (2009)", "Hangover 2 (2011)"),
            films("Hangover 3 (2013)", "Hangover 2 (2011)", "Hangover (2009)", "Hangover Square (1945)"),
        )
        assertTrue("Der Titel reicht, der Anbieter wird nicht gefragt", asked.isEmpty())
    }

    @Test
    fun `Nummern gibt es in vielen Schreibweisen`() {
        assertEquals(listOf("Rocky (1976)", "Rocky III - Das Auge des Tigers (1982)", "Rocky V (1990)"), films("Rocky II (1979)", "Rocky (1976)", "Rocky V (1990)", "Rocky III - Das Auge des Tigers (1982)"))
        assertEquals(listOf("Der Pate (1972)", "Der Pate - Teil III (1990)"), films("Der Pate - Teil II (1974)", "Der Pate (1972)", "Der Pate - Teil III (1990)"))
        assertEquals(listOf("Es (2017)"), films("Es Kapitel 2 (2019)", "Es (2017)", "Es war einmal in Amerika (1984)"))
        assertEquals(listOf("Stirb langsam (1988)", "Stirb langsam 2 (1990)"), films("Stirb langsam 4.0 (2007)", "Stirb langsam 2 (1990)", "Stirb langsam (1988)"))
    }

    @Test
    fun `eine Zahl im Titel macht noch keine Reihe`() {
        assertEquals(emptyList<String>(), films("Apollo 13 (1995)", "Apollo 18 (2011)"))
        // Mit großen Nummern und ohne Teil 1 zählt nur, wer mitspielt.
        val oceans = arrayOf("Ocean's Eleven (2001)", "Ocean's Twelve (2004)", "Ocean's 13 (2007)")
        oceans.forEach { people[it] = setOf("George Clooney") }
        assertEquals(oceans.drop(1), films(oceans[0], *oceans))
        assertEquals(emptyList<String>(), films("Air Force One (1997)", "Air Force (1943)"))
        assertEquals(emptyList<String>(), films("Terror 5 - Diese Nacht überlebt keiner (2016)", "Terror - Ihr Urteil (2016)"))
    }

    @Test
    fun `Reihen mit Untertiteln, auf dem Knopf steht nur der Untertitel`() {
        val others = arrayOf("Der Herr der Ringe - Die Rückkehr des Königs (2003)", "Der Herr der Ringe: Die zwei Türme (2002)", "Der Herr der Fliegen (1990)")
        assertEquals(listOf("Die zwei Türme", "Die Rückkehr des Königs"), labels("Der Herr der Ringe - Die Gefährten (2001)", *others))
        assertTrue(asked.isEmpty())
    }

    @Test
    fun `Beschriftung mit Nummer und fuer den ersten Teil`() {
        assertEquals(
            listOf("Alien", "Die Wiedergeburt", "Romulus"),
            labels("Alien 3 (1992)", "Alien: Romulus (2024)", "Alien - Das unheimliche Wesen aus einer fremden Welt (1979)", "Alien - Die Wiedergeburt (1997)"),
        )
        assertEquals(listOf("Santa Clause", "Santa Clause 2"), labels("Santa Clause 3 - Eine frostige Bescherung (2006)", "Santa Clause 2 - Eine noch schönere Bescherung (2002)", "Santa Clause - Eine schöne Bescherung (1994)"))
        assertEquals(listOf("Star Wars: Episode V", "Das Erwachen der Macht"), labels("Star Wars: Episode IV - Eine neue Hoffnung (1977)", "Star Wars: Das Erwachen der Macht (2015)", "Star Wars: Episode V - Das Imperium schlägt zurück (1980)"))
    }

    @Test
    fun `Mission Impossible gehoert nicht zu Mission`() {
        val impossible = arrayOf("Mission: Impossible (1996)", "Mission: Impossible II (2000)", "Mission: Impossible - Fallout (2018)")
        assertEquals(emptyList<String>(), films("Mission (1986)", *impossible))
        assertEquals(impossible.drop(1), films(impossible[0], "Mission (1986)", impossible[1], impossible[2]))
    }

    @Test
    fun `eine geteilte Fortsetzung bleibt bei der ganzen Reihe`() {
        assertEquals(
            listOf("The Hunger Games", "Catching Fire", "Mockingjay Teil 1"),
            labels(
                "Die Tribute von Panem - Mockingjay Teil 2 (2015)", "Die Tribute von Panem - Mockingjay Teil 1 (2014)",
                "Die Tribute von Panem - Catching Fire (2013)", "Die Tribute von Panem - The Hunger Games (2012)",
            ),
        )
    }

    @Test
    fun `Harry Potter und, in der Sprache des gezeigten Films`() {
        val catalog = arrayOf(
            "Harry Potter und der Stein der Weisen (2001)", "Harry Potter and the Sorcerer's Stone (2001)",
            "Harry Potter und die Kammer des Schreckens (2002)", "Harry Potter and the Chamber of Secrets (2002)",
            "Harry Potter und der Feuerkelch (2005)", "Harry Potter and the Goblet of Fire (2005)",
        )
        assertEquals(listOf("Der Stein der Weisen", "Der Feuerkelch"), labels(catalog[2], *catalog))
        // Zwei Filme genügen nicht: "Das alte Haus und …" fängt schnell einmal gleich an.
        assertEquals(emptyList<String>(), films("Das alte Haus und das Meer (2001)", "Das alte Haus und der Garten (2010)"))
    }

    @Test
    fun `eine Fortsetzung gehoert zur letzten Verfilmung davor`() {
        val dune = arrayOf("Dune (1984)", "Dune (2021)", "Dune: Part Two (2024)")
        assertEquals(listOf("Dune (2021)"), films(dune[2], *dune))
        assertEquals(listOf("Dune: Part Two (2024)"), films(dune[1], *dune))
        assertEquals(emptyList<String>(), films(dune[0], *dune))
        val robocop = arrayOf("RoboCop (1987)", "RoboCop 2 (1990)", "RoboCop 3 (1993)", "RoboCop (2014)")
        assertEquals(listOf("RoboCop (1987)", "RoboCop 3 (1993)"), films(robocop[1], *robocop))
        assertEquals(emptyList<String>(), films(robocop[3], *robocop))
    }

    @Test
    fun `gleiche Titel allein sind keine Reihe`() {
        assertEquals(emptyList<String>(), films("Sahara (1995)", "Sahara (2017)", "Sahara (1943)"))
    }

    @Test
    fun `bei kurzen Namen entscheiden gemeinsame Mitwirkende`() {
        people["Thor (2011)"] = setOf("Chris Hemsworth", "Kenneth Branagh")
        people["Thor - The Dark Kingdom (2013)"] = setOf("Chris Hemsworth", "Alan Taylor")
        people["Thor: Love and Thunder (2022)"] = setOf("Taika Waititi", "Chris Hemsworth")
        people["Thor - Der Hammer Gottes (2009)"] = setOf("Zachery Ty Bryan")
        assertEquals(
            listOf("Thor - The Dark Kingdom (2013)", "Thor: Love and Thunder (2022)"),
            films("Thor (2011)", "Thor - Der Hammer Gottes (2009)", "Thor: Love and Thunder (2022)", "Thor - The Dark Kingdom (2013)"),
        )
        people["Drive (2011)"] = setOf("Ryan Gosling")
        people["Drive - The Pretenders (2026)"] = setOf("Jemand anders")
        assertEquals(emptyList<String>(), films("Drive (2011)", "Drive - The Pretenders (2026)"))
    }

    @Test
    fun `nennt der Anbieter niemanden, reicht nur ein eindeutiger Name`() {
        assertEquals(listOf("Top Gun: Maverick (2022)"), films("Top Gun - Sie fürchten weder Tod noch Teufel (1986)", "Top Gun: Maverick (2022)"))
        assertEquals(emptyList<String>(), films("The Kitchen (2012)", "The Kitchen - Queens of Crime (2019)"))
    }

    @Test
    fun `spaetere Teile ohne Nummer`() {
        assertEquals(
            listOf("Predator (1987)", "Predator 2 (1990)"),
            films("Predator: Badlands (2025)", "Predator 2 (1990)", "Predator (1987)"),
        )
        assertEquals(listOf("Hollow Man 2 (2006)"), films("Hollow Man - Unsichtbare Gefahr (2000)", "Hollow Man 2 (2006)"))
    }

    @Test
    fun `derselbe Film steht nur einmal da`() {
        val same = arrayOf("Hangover 2 (2011) 4K", "Hangover 2 (2012)", "EN: Hangover 2 (2011)", "Hangover (2009) [HEVC]")
        assertEquals(listOf("Hangover", "Hangover 2"), labels("DE: Hangover 3 (2013)", *same))
        // Mit und ohne Untertitel im selben Jahr eingestellt
        people["Babylon (2022)"] = setOf("Brad Pitt")
        people["Babylon - Rausch der Ekstase (2022)"] = setOf("Brad Pitt")
        assertEquals(emptyList<String>(), films("Babylon (2022)", "Babylon - Rausch der Ekstase (2022)"))
    }

    @Test
    fun `dieselbe Sprache geht vor`() {
        assertEquals(
            listOf("DE: Hangover 2 (2011)", "EN: Hangover 3 (2013)"),
            films("DE: Hangover (2009)", "EN: Hangover 2 (2011)", "DE: Hangover 2 (2011)", "EN: Hangover 3 (2013)"),
        )
        assertEquals(listOf("Hangover 2 (2011) (OV)"), films("Hangover (2009) (OV)", "Hangover 2 (2011)", "Hangover 2 (2011) (OV)"))
    }

    @Test
    fun `ohne Jahr im Namen`() {
        assertEquals(listOf("Hangover", "Hangover 2"), films("Hangover 3", "Hangover 2", "Hangover"))
        val emby = runBlocking {
            FilmSeries.find(FilmSeries.film(1, "Hangover", 2009), listOf(FilmSeries.film(2, "Hangover 2", 2011), FilmSeries.film(1, "Hangover", 2009))) { emptySet() }
        }
        assertEquals(listOf(SeriesPart(2, "Hangover 2", 2011)), emby)
    }

    @Test
    fun `Rubriken sind keine Reihe`() {
        val shows = Array(60) { "Rosamunde Pilcher: Film Nummer $it (${1960 + it})" }
        assertEquals(emptyList<String>(), films(shows[0], *shows))
    }

    @Test
    fun `Titel nur aus Zeichen`() {
        assertEquals(emptyList<String>(), films("??? (2020)", "!!! (2021)", "M (1931)"))
        assertEquals(emptyList<String>(), films("", "Hangover (2009)"))
    }

    @Test
    fun `Suchmuster fuer den Katalog`() {
        fun pattern(name: String) = FilmSeries.searchPattern(FilmSeries.film(name, name))
        assertEquals("Hangover%", pattern("DE: Hangover 3 (2013) 4K"))
        assertEquals("Der%Herr%der%Ringe%", pattern("Der Herr der Ringe - Die Gefährten (2001)"))
        assertEquals("Tom%Jerry%", pattern("Tom & Jerry - Jagd im Schnee (2008)"))
        assertEquals("Ocean%s%", pattern("Ocean's Eleven (2001)"))
        assertEquals("H_nsel%Gretel%", pattern("Hänsel und Gretel: Hexenjäger (2013)"))
        assertEquals("Die%Schl_mpfe%", pattern("Die Schlümpfe 2 (2013)"))
        assertEquals("Au%er%Kontrolle%", pattern("Außer Kontrolle (1996)"))
        assertEquals(null, pattern("??? (2020)"))
        assertEquals("Der Herr der Ringe", FilmSeries.searchTerm(FilmSeries.film(0, "Der Herr der Ringe - Die Gefährten (2001)")))
    }
}
