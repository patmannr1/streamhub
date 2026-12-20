package tv.streamhub.core.description

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import retrofit2.HttpException
import tv.streamhub.core.database.ExternalPlotDao
import tv.streamhub.core.database.ExternalPlotEntity
import java.io.IOException

enum class TitleKind { MOVIE, SERIES }

/** Eine Beschreibung, die nicht vom Anbieter stammt. Beide Quellen verlangen, genannt zu werden. */
data class ExternalPlot(val text: String, val source: PlotSource)

/** [url] ohne "https://", so wie sie auf dem Bildschirm steht. */
data class PlotSource(val url: String) {
    /** Für die Zeile unter dem Text. */
    val label: String get() = "Quelle: " + if ("wikipedia.org/" in url) "Wikipedia" else "TVmaze"

    /** Mit allem, was die Lizenz verlangt: Fundstelle, Auszug, Lizenz. */
    val credit: String get() = "$label ($url) · Auszug · Lizenz: CC BY-SA 4.0 (creativecommons.org/licenses/by-sa/4.0)"
}

/**
 * Beschreibungen für Titel, zu denen der Anbieter keine liefert: aus der deutschen Wikipedia, für
 * Serien notfalls auf Englisch von TVmaze. Beide gehen ohne Konto. Gefragt wird nur nach Titeln, die
 * gerade angezeigt werden (oder gleich dran sind), und übermittelt werden nur Titel und Jahr.
 */
class ExternalPlots(
    private val wikipedia: WikipediaApi,
    private val tvMaze: TvMazeApi,
    private val dao: ExternalPlotDao,
    private val enabled: suspend () -> Boolean,
    private val now: () -> Long = System::currentTimeMillis,
    private val searchRetryMs: Long = 1_500L,
) {
    /**
     * Immer nur eine Suche zur Zeit: so wünscht es Wikipedia, und derselbe Film wird nicht doppelt
     * gesucht, wenn man ihn ansteuert, während er noch vorgeladen wird.
     */
    private val oneAtATime = Mutex()

    /** Kein Nachfragen bis dahin: zu viele Anfragen oder nicht erreichbar. */
    @Volatile
    private var pausedUntil = 0L

    /** Dasselbe nur für die Suche: die ist zeitweise überlastet, während Artikel weiter zu haben sind. */
    @Volatile
    private var searchPausedUntil = 0L

    /** null = abgeschaltet, nichts Passendes gefunden oder gerade nicht erreichbar. */
    suspend fun find(kind: TitleKind, name: String, releaseDate: String?): ExternalPlot? {
        val queries = TitleQueries.of(name, releaseDate, series = kind == TitleKind.SERIES)
        if (queries.isEmpty() || !enabled()) return null

        val key = "$kind|" + queries.joinToString("|") { "${TitleQueries.key(it.title)}:${it.year}" }
        stored(key)?.let { return it.toPlot() }
        return oneAtATime.withLock {
            val known = stored(key)
            when {
                known != null -> known.toPlot()
                now() < pausedUntil -> null
                else -> fetch(key, kind, queries)
            }
        }
    }

    /** Abgelaufenes löschen: Artikel ändern sich. */
    suspend fun deleteExpired() = dao.deleteOlderThan(now() - KEEP_MS)

    private suspend fun stored(key: String): ExternalPlotEntity? = dao.get(key)
        ?.takeIf { now() - it.fetchedAt < if (it.plot != null) KEEP_MS else RETRY_MISSING_MS }

    private fun ExternalPlotEntity.toPlot(): ExternalPlot? =
        if (plot != null && source != null) ExternalPlot(plot, PlotSource(source)) else null

    private suspend fun fetch(key: String, kind: TitleKind, queries: List<TitleQuery>): ExternalPlot? = try {
        withTimeoutOrNull(TIMEOUT_MS) {
            lookUp(kind, queries).also { dao.put(ExternalPlotEntity(key, it?.text, it?.source?.url, now())) }
        }
    } catch (e: CancellationException) {
        throw e
    } catch (e: HttpException) {
        val wanted = e.response()?.headers()?.get("Retry-After")?.trim()?.toLongOrNull()?.times(1000)
        pausedUntil = now() + (wanted ?: PAUSE_BUSY_MS).coerceIn(PAUSE_MS, PAUSE_MAX_MS)
        null
    } catch (e: SearchBusy) {
        null
    } catch (e: Exception) {
        pausedUntil = now() + PAUSE_MS
        null
    }

    private suspend fun lookUp(kind: TitleKind, queries: List<TitleQuery>): ExternalPlot? =
        queries.firstNotNullOfOrNull { fromWikipedia(kind, it) }
            ?: if (kind == TitleKind.SERIES) queries.firstNotNullOfOrNull { fromTvMaze(it) } else null

    private suspend fun fromWikipedia(kind: TitleKind, query: TitleQuery): ExternalPlot? {
        fun matches(result: WikiQuery) =
            TitleQueries.candidates(GermanWikipedia.articles(result).filter { it.kind == kind }, query)

        val found = matches(wikipedia.articles(GermanWikipedia.articleNames(kind, query)).result())
            .ifEmpty { matches(search(GermanWikipedia.searchQuery(kind, query))) }
        // Zwei gleichnamige Filme aus demselben Jahr: nicht raten.
        val article = found.singleOrNull() ?: return null
        val text = wikipedia.text(article.title).result().pages.firstOrNull()?.extract ?: return null
        return GermanWikipedia.excerpt(text)?.let { ExternalPlot(it, PlotSource(GermanWikipedia.url(article.title))) }
    }

    /** "Search is currently too busy" hält meist nur einen Moment an. */
    private suspend fun search(text: String): WikiQuery {
        if (now() < searchPausedUntil) throw SearchBusy()
        var response = wikipedia.search(text)
        if (response.error != null) {
            delay(searchRetryMs)
            response = wikipedia.search(text)
        }
        if (response.error != null) {
            searchPausedUntil = now() + PAUSE_MS
            throw SearchBusy()
        }
        return response.result()
    }

    private class SearchBusy : Exception()

    /** Überlastung und Störungen meldet Wikipedia mit Status 200 - das ist kein "nicht gefunden". */
    private fun WikiResponse.result(): WikiQuery {
        if (error != null) throw IOException("Wikipedia: $error")
        return query ?: WikiQuery()
    }

    private suspend fun fromTvMaze(query: TitleQuery): ExternalPlot? {
        val shows = tvMaze.search(query.title).map { it.show }
        val found = TitleQueries.candidates(shows, query).ifEmpty {
            // Unter dem deutschen Namen gefunden, geführt unter einem anderen.
            val others = shows.filter { TitleQueries.closeYear(it, query) }.take(OTHER_NAMES_MAX)
                .map { show -> show.copy(otherNames = tvMaze.otherNames(show.id).map { it.name }) }
            TitleQueries.candidates(others, query)
        }
        val show = found.singleOrNull() ?: return null
        val text = show.summary?.let(PlotExcerpt::fromHtml) ?: return null
        return ExternalPlot(text, PlotSource(show.url.substringAfter("://").removePrefix("www.")))
    }

    private companion object {
        const val DAY_MS = 24 * 60 * 60 * 1000L
        const val KEEP_MS = 120 * DAY_MS

        /** Neue Filme bekommen ihren Artikel dort oft erst später. */
        const val RETRY_MISSING_MS = 7 * DAY_MS

        /** Für alle Schritte zusammen, bei Serien bis zu sieben Abrufe. */
        const val TIMEOUT_MS = 12_000L
        const val PAUSE_MS = 10_000L
        const val PAUSE_BUSY_MS = 30_000L
        const val PAUSE_MAX_MS = 60 * 60 * 1000L
        const val OTHER_NAMES_MAX = 3
    }
}
