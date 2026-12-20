package tv.streamhub.core.description

import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import kotlinx.serialization.json.JsonPrimitive
import okhttp3.Headers.Companion.headersOf
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import retrofit2.HttpException
import retrofit2.Response
import tv.streamhub.core.database.ExternalPlotDao
import tv.streamhub.core.database.ExternalPlotEntity
import java.io.IOException

class ExternalPlotsTest {

    private val stored = HashMap<String, ExternalPlotEntity>()
    private val dao = object : ExternalPlotDao {
        override suspend fun get(key: String) = stored[key]
        override suspend fun put(plot: ExternalPlotEntity) { stored[plot.key] = plot }
        override suspend fun deleteOlderThan(before: Long) { stored.values.removeAll { it.fetchedAt < before } }
    }
    private val wiki = FakeWikipedia()
    private val maze = FakeTvMaze()
    private var enabled = true
    private var time = 1_000_000_000_000L
    private val plots = ExternalPlots(wiki, maze, dao, { enabled }, { time }, searchRetryMs = 1)

    private fun find(name: String = "Heat (1995)", released: String? = null, kind: TitleKind = TitleKind.MOVIE) =
        runBlocking { plots.find(kind, name, released) }

    private fun film(title: String, year: Int, original: String = "") =
        WikiPage(title, listOf(WikiRevision(WikiSlots(WikiSlot("{{Infobox Film\n| Originaltitel = $original\n| Erscheinungsjahr = $year\n}}")))))

    private fun series(title: String, year: Int) =
        WikiPage(title, listOf(WikiRevision(WikiSlots(WikiSlot("{{Infobox Fernsehsendung\n| Erstausstrahlungsjahre = seit $year\n}}")))))

    @Test
    fun oneLookupThenFromStorage() {
        wiki.articles = { listOf(film("Heat (1995)", 1995), film("Heat", 1986)) }
        val expected = ExternalPlot(TEXT, PlotSource("de.wikipedia.org/wiki/Heat_(1995)"))
        assertEquals(expected, find())
        assertEquals(expected, find())
        assertEquals(listOf("articles:Heat (1995)|Heat (Film)|Heat", "text:Heat (1995)"), wiki.calls)
        assertEquals("Quelle: Wikipedia", expected.source.label)
        assertTrue(expected.source.credit, "de.wikipedia.org/wiki/Heat_(1995)" in expected.source.credit && "CC BY-SA 4.0" in expected.source.credit)
    }

    @Test
    fun searchFindsTheGermanTitle() {
        wiki.search = { listOf(film("Dune: Part Two", 2024), film("Konklave (Film)", 2024, original = "Conclave")) }
        assertEquals("de.wikipedia.org/wiki/Konklave_(Film)", find("Conclave (2024)")?.source?.url)
    }

    @Test
    fun ambiguousTitleStaysWithoutText() {
        wiki.articles = { listOf(film("Heat (1995)", 1995), film("Heat (Film)", 1995)) }
        assertNull(find())
        assertEquals("gar nicht erst weitersuchen", 1, wiki.calls.size)
    }

    @Test
    fun filmAndSeriesOfTheSameNameAreKeptApart() {
        wiki.articles = { listOf(film("Fargo (Film)", 2014), series("Fargo (Fernsehserie)", 2014)) }
        assertEquals("de.wikipedia.org/wiki/Fargo_(Fernsehserie)", find("Fargo (2014)", kind = TitleKind.SERIES)?.source?.url)
        assertEquals("de.wikipedia.org/wiki/Fargo_(Film)", find("Fargo (2014)")?.source?.url)
    }

    @Test
    fun oldSeriesOfTheSameNameIsNotTaken() {
        wiki.articles = { listOf(series("Shogun (1980)", 1980)) }
        assertNull(find("Shogun (2024)", kind = TitleKind.SERIES))
    }

    @Test
    fun tvMazeOnlyWhenWikipediaHasNoSeries() {
        maze.shows = listOf(show(1, "Shōgun", 1980), show(2, "Shōgun", 2024))
        assertEquals(ExternalPlot(TEXT, PlotSource("tvmaze.com/shows/2/x")), find("Shogun (2024)", kind = TitleKind.SERIES))
        assertEquals("Quelle: TVmaze", find("Shogun (2024)", kind = TitleKind.SERIES)?.source?.label)
        assertEquals(listOf("search:Shogun"), maze.calls)
        wiki.articles = { listOf(series("Dark (Fernsehserie)", 2017)) }
        find("Dark (2017)", kind = TitleKind.SERIES)
        assertNull("Filme kennt TVmaze nicht", find("Heat (1995)"))
        assertEquals(1, maze.calls.size)
    }

    @Test
    fun tvMazeKnowsTheGermanName() {
        maze.shows = listOf(show(7, "La Casa de Papel", 2017), show(8, "Haus der Lügen", 2012))
        maze.names = mapOf(7 to listOf("Money Heist", "Haus des Geldes"))
        assertEquals("tvmaze.com/shows/7/x", find("Haus des Geldes (2017)", kind = TitleKind.SERIES)?.source?.url)
        assertEquals("nur nach Serien aus dem Jahr fragen", listOf("search:Haus des Geldes", "akas:7"), maze.calls)
    }

    @Test
    fun nothingFoundIsRememberedForAWeek() {
        assertNull(find())
        val asked = wiki.calls.size
        assertNull(find())
        assertEquals(asked, wiki.calls.size)
        time += 8 * DAY
        find()
        assertTrue(wiki.calls.size > asked)
    }

    @Test
    fun withoutYearOrWhenSwitchedOffNothingIsAsked() {
        assertNull(find("Heat"))
        enabled = false
        assertNull(find())
        assertTrue(wiki.calls.isEmpty())
    }

    @Test
    fun errorsAreNotRemembered() {
        wiki.articles = { throw IOException("offline") }
        assertNull(find())
        wiki.articles = { null }
        time += 11_000
        assertNull("Störung mit Status 200", find())
        assertTrue(stored.isEmpty())
        wiki.articles = { listOf(film("Heat (1995)", 1995)) }
        assertNull("kurze Pause nach einem Fehler", find())
        time += 11_000
        assertEquals(TEXT, find()?.text)
    }

    @Test
    fun busySearchIsAskedAgain() {
        wiki.busySearches = 1
        wiki.search = { listOf(film("Konklave (Film)", 2024, original = "Conclave")) }
        assertEquals(TEXT, find("Conclave (2024)")?.text)
        assertEquals(2, wiki.calls.count { it == "search" })
    }

    @Test
    fun busySearchDoesNotStopTheRest() {
        wiki.busySearches = 2
        maze.shows = listOf(show(1, "Conclave", 2024))
        assertNull("ohne Suche steht nicht fest, dass Wikipedia nichts hat", find("Conclave (2024)", kind = TitleKind.SERIES))
        assertTrue(stored.isEmpty() && maze.calls.isEmpty())
        wiki.articles = { listOf(film("Heat (1995)", 1995)) }
        assertEquals(TEXT, find()?.text)
        assertNull(find("Conclave (2024)", kind = TitleKind.SERIES))
        assertEquals("die Suche ruht", 2, wiki.calls.count { it == "search" })
        time += 11_000
        assertEquals("Quelle: TVmaze", find("Conclave (2024)", kind = TitleKind.SERIES)?.source?.label)
    }

    @Test
    fun tooManyRequestsWaitsAsLongAsAsked() {
        wiki.articles = { throw tooMany("120") }
        assertNull(find())
        time += 119_000
        assertNull(find())
        assertEquals(1, wiki.calls.size)
        time += 2_000
        find()
        assertEquals(2, wiki.calls.size)
    }

    @Test
    fun sameTitleIsNotLookedUpTwiceAtOnce() = runBlocking {
        wiki.articles = { listOf(film("Heat (1995)", 1995)) }
        val found = List(3) { async { plots.find(TitleKind.MOVIE, "Heat (1995)", null) } }.awaitAll()
        assertEquals(listOf(TEXT, TEXT, TEXT), found.map { it?.text })
        assertEquals(2, wiki.calls.size)
    }

    @Test
    fun oldTextsExpire() = runBlocking {
        stored["alt"] = ExternalPlotEntity("alt", "Text", "x", time - 121 * DAY)
        stored["neu"] = ExternalPlotEntity("neu", "Text", "x", time - 100 * DAY)
        plots.deleteExpired()
        assertEquals(setOf("neu"), stored.keys)
    }

    private fun tooMany(seconds: String) = HttpException(
        Response.error<Any>(
            "".toResponseBody(null),
            okhttp3.Response.Builder().code(429).message("").protocol(Protocol.HTTP_1_1).headers(headersOf("Retry-After", seconds))
                .request(Request.Builder().url("https://de.wikipedia.org/").build()).build(),
        ),
    )

    private fun show(id: Int, name: String, year: Int) = TvMazeShow(id, name, "$year-02-27", "<p>$TEXT</p>", "https://www.tvmaze.com/shows/$id/x")

    /** [articles] = null: Fehlermeldung statt Ergebnis. */
    private class FakeWikipedia : WikipediaApi {
        val calls = ArrayList<String>()
        var articles: () -> List<WikiPage>? = { emptyList() }
        var search: () -> List<WikiPage> = { emptyList() }
        var busySearches = 0

        override suspend fun articles(titles: String): WikiResponse {
            calls += "articles:$titles"
            yield()
            return articles()?.let { WikiResponse(WikiQuery(it)) } ?: WikiResponse(error = JsonPrimitive("ratelimited"))
        }

        override suspend fun search(query: String): WikiResponse {
            calls += "search"
            if (busySearches-- > 0) return WikiResponse(error = JsonPrimitive("cirrussearch-too-busy-error"))
            return WikiResponse(WikiQuery(search()))
        }

        override suspend fun text(title: String): WikiResponse {
            calls += "text:$title"
            return WikiResponse(WikiQuery(listOf(WikiPage(title, extract = TEXT))))
        }
    }

    private class FakeTvMaze : TvMazeApi {
        val calls = ArrayList<String>()
        var shows = emptyList<TvMazeShow>()
        var names = emptyMap<Int, List<String>>()

        override suspend fun search(title: String): List<TvMazeHit> {
            calls += "search:$title"
            return shows.map(::TvMazeHit)
        }

        override suspend fun otherNames(id: Int): List<TvMazeName> {
            calls += "akas:$id"
            return names[id].orEmpty().map(::TvMazeName)
        }
    }

    private companion object {
        const val DAY = 24 * 60 * 60 * 1000L
        const val TEXT = "Ein Profi plant den großen Überfall, ein Polizist ist ihm dicht auf den Fersen."
    }
}
