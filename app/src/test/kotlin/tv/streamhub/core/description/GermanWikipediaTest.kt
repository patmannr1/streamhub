package tv.streamhub.core.description

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GermanWikipediaTest {

    private fun article(title: String, wikitext: String) =
        GermanWikipedia.article(WikiPage(title, listOf(WikiRevision(WikiSlots(WikiSlot(wikitext))))))

    @Test
    fun filmBoxGivesNamesAndYear() {
        val page = article(
            "Konklave (Film)",
            """
            {{Weiterleitungshinweis|Conclave}}
            {{Infobox Film
            | Deutscher Titel        = Konklave
            | Originaltitel          = Conclave<ref name="a">Verleih 2023</ref>
            | Produktionsland        = [[Vereinigtes Königreich]], [[Vereinigte Staaten|USA]]
            | Erscheinungsjahr       = 2024
            | Länge                  = 120
            }}
            '''Konklave''' ist ein [[Thriller]] aus dem Jahr 2024.
            """.trimIndent(),
        )
        assertEquals(WikiArticle("Konklave (Film)", TitleKind.MOVIE, listOf("Konklave", "Konklave", "Conclave"), 2024), page)
    }

    @Test
    fun emptyFieldDoesNotSwallowTheNextOne() {
        val page = article("Keinohrhasen", "{{Infobox Film\n| Deutscher Titel = \n| Originaltitel = Keinohrhasen\n| Erscheinungsjahr = 2007\n}}\n")
        assertEquals(listOf("Keinohrhasen", "Keinohrhasen"), page?.names)
        assertEquals(2007, page?.year)
    }

    @Test
    fun seriesYearIsTheFirstBroadcast() {
        fun year(vararg fields: String) = article("X", "{{Infobox Fernsehsendung\n" + fields.joinToString("\n") { "| $it" } + "\n}}")?.year
        assertEquals(2008, year("Erstausstrahlungsjahre = 2008–2013", "Premiere_DE = 4. Februar 2009"))
        assertEquals(2022, year("Erstausstrahlungsjahre = seit 2022"))
        assertEquals(2017, year("Premiere = 1. Dezember 2017", "Premiere_DE = 1. Dezember 2018"))
        assertNull(year("Premiere_DE = 4. Februar 2009"))
    }

    @Test
    fun namesAreFreedFromMarkup() {
        val page = article(
            "Heat Guy J",
            "{{Infobox Fernsehsendung\n|Titel=''[[Heat Guy J (Serie)|Heat Guy J]]''<br />Hitzkopf\n|Originaltitel={{lang|ja|ヒートガイジェイ}}<!-- Kana -->\n|Premiere=2002}}",
        )
        assertEquals(listOf("Heat Guy J", "ヒートガイジェイ", "Heat Guy J", "Hitzkopf"), page?.names)
    }

    @Test
    fun otherPagesAreNoHits() {
        assertNull(article("Dark", "'''Dark''' steht für:\n* [[Dark (Fernsehserie)]]\n{{Begriffsklärung}}"))
        assertNull(article("Shōgun", "{{Infobox Roman\n| Titel = Shōgun\n}}"))
        assertNull(article("Alien (Filmreihe)", "{{Infobox Filmreihe\n| Titel = Alien\n| Erscheinungsjahr = 1979\n}}"))
    }

    @Test
    fun redirectIsAnotherName() {
        val page = WikiPage("Der Pate – Teil II", listOf(WikiRevision(WikiSlots(WikiSlot("{{Infobox Film\n| Erscheinungsjahr = 1974\n}}")))))
        val names = GermanWikipedia.articles(WikiQuery(listOf(page), listOf(WikiRedirect("Der Pate II (Film)", page.title), WikiRedirect("Heat", "Hitze")))).single().names
        assertEquals(listOf("Der Pate – Teil II", "Der Pate II"), names)
    }

    @Test
    fun secondBoxOfAMangaArticle() {
        val page = article(
            "Attack on Titan",
            "{{Infobox Comic\n| Titel = Manga\n| Premiere = 2009\n}}\n{{Infobox Fernsehsendung\n| Titel = Anime\n| Premiere = 7. April 2013\n}}\n{{Infobox Film\n| Originaltitel = Film\n| Erscheinungsjahr = 2015\n}}",
        )
        assertEquals(WikiArticle("Attack on Titan", TitleKind.SERIES, listOf("Attack on Titan", "Anime"), 2013), page)
    }

    @Test
    fun articleNamesCoverTheUsualSpellings() {
        assertEquals("Heat (1995)|Heat (Film)|Heat", GermanWikipedia.articleNames(TitleKind.MOVIE, TitleQuery("Heat", 1995)))
        val m = GermanWikipedia.articleNames(TitleKind.MOVIE, TitleQuery("M - Eine Stadt", 1931)).split("|")
        assertTrue("M – Eine Stadt" in m && "M - Eine Stadt (Film)" in m)
        assertTrue("Dark (Fernsehserie)" in GermanWikipedia.articleNames(TitleKind.SERIES, TitleQuery("Dark", 2017)).split("|"))
        assertEquals("kein Trennzeichen aus dem Titel", 3, GermanWikipedia.articleNames(TitleKind.MOVIE, TitleQuery("A|B", 2000)).split("|").size)
    }

    @Test
    fun searchStaysWithinTheYears() {
        assertEquals(
            "\"Conclave\" incategory:\"Filmtitel 2024|Filmtitel 2023|Filmtitel 2025\"",
            GermanWikipedia.searchQuery(TitleKind.MOVIE, TitleQuery("Conclave", 2024)),
        )
        assertEquals(
            "\"Dark\" incategory:\"Fernsehserie der 2020er Jahre|Fernsehserie der 2010er Jahre\"",
            GermanWikipedia.searchQuery(TitleKind.SERIES, TitleQuery("Da\"rk", 2020)).replace("Da rk", "Dark"),
        )
    }

    private val intro = "Heat ist ein US-amerikanischer Thriller von Michael Mann aus dem Jahr 1995 mit Al Pacino und Robert De Niro."
    private val plot = "Neil McCauley ist ein Profi. " + "Er plant mit seiner Mannschaft einen Überfall auf einen Geldtransporter. ".repeat(3).trim()

    @Test
    fun theBeginningOfThePlotIsTaken() {
        assertEquals(plot, GermanWikipedia.excerpt("$intro\n\n\n== Handlung ==\n$plot\nDer zweite Absatz verrät schon viel zu viel vom Ende.\n\n\n== Produktion ==\nGedreht wurde in Los Angeles."))
    }

    @Test
    fun seasonsBelongToThePlot() {
        assertEquals(plot, GermanWikipedia.excerpt("$intro\n\n== Handlung ==\n\n=== Staffel 1 ===\n$plot\n\n=== Staffel 2 ===\nText\n\n== Besetzung ==\n"))
    }

    @Test
    fun withoutPlotTheIntroductionMustDo() {
        assertEquals(intro, GermanWikipedia.excerpt("$intro\n\n== Produktion ==\nGedreht wurde in Los Angeles und an vielen anderen Orten."))
        assertEquals(intro, GermanWikipedia.excerpt("$intro\n\n== Handlung ==\n\n== Kritik ==\nGedreht wurde in Los Angeles und an vielen anderen Orten."))
        assertNull(GermanWikipedia.excerpt("Kurz."))
    }
}
