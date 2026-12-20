package tv.streamhub.core.description

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement
import retrofit2.http.GET
import retrofit2.http.Query

/** Artikel einer Wikipedia-Sprachausgabe (siehe NetworkModule.createWikipediaApi). Ohne Konto und Schlüssel. */
interface WikipediaApi {

    /** Die Artikel [titles] (mit | getrennt) samt Steckbrief, Weiterleitungen aufgelöst. */
    @GET("w/api.php?action=query&format=json&formatversion=2&redirects=1&$HEAD")
    suspend fun articles(@Query("titles") titles: String): WikiResponse

    /** Dasselbe für die besten Treffer einer Suche. */
    @GET("w/api.php?action=query&format=json&formatversion=2&redirects=1&generator=search&gsrlimit=10&$HEAD")
    suspend fun search(@Query("gsrsearch") query: String): WikiResponse

    /** Der ganze Artikel als Klartext, Überschriften als "== Handlung ==". */
    @GET("w/api.php?action=query&format=json&formatversion=2&prop=extracts&explaintext=1&exsectionformat=wiki")
    suspend fun text(@Query("titles") title: String): WikiResponse

    private companion object {
        /** Nur der Anfang des Artikels - dort steht der Steckbrief. */
        const val HEAD = "prop=revisions&rvprop=content&rvslots=main&rvsection=0"
    }
}

/** Fehler kommen mit Status 200 und [error]; ohne Treffer fehlt [query]. */
@Serializable
data class WikiResponse(val query: WikiQuery? = null, val error: JsonElement? = null)

@Serializable
data class WikiQuery(val pages: List<WikiPage> = emptyList(), val redirects: List<WikiRedirect> = emptyList())

/** "Der Pate II" → "Der Pate – Teil II". */
@Serializable
data class WikiRedirect(val from: String = "", val to: String = "")

@Serializable
data class WikiPage(
    val title: String = "",
    val revisions: List<WikiRevision> = emptyList(),
    val extract: String? = null,
) {
    val wikitext: String get() = revisions.firstOrNull()?.slots?.main?.content.orEmpty()
}

@Serializable
data class WikiRevision(val slots: WikiSlots = WikiSlots())

@Serializable
data class WikiSlots(val main: WikiSlot = WikiSlot())

@Serializable
data class WikiSlot(val content: String = "")
