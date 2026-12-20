package tv.streamhub.core.description

import kotlinx.serialization.Serializable
import retrofit2.http.GET
import retrofit2.http.Path
import retrofit2.http.Query

/** Serien bei tvmaze.com, Texte auf Englisch. Ohne Konto und Schlüssel. */
interface TvMazeApi {
    @GET("search/shows")
    suspend fun search(@Query("q") title: String): List<TvMazeHit>

    /** Weitere Namen, darunter der deutsche ("Haus des Geldes" steht dort als "La Casa de Papel"). */
    @GET("shows/{id}/akas")
    suspend fun otherNames(@Path("id") id: Int): List<TvMazeName>
}

@Serializable
data class TvMazeHit(val show: TvMazeShow)

@Serializable
data class TvMazeShow(
    val id: Int,
    val name: String = "",
    val premiered: String? = null,
    /** HTML. */
    val summary: String? = null,
    val url: String = "",
    /** Aus [TvMazeApi.otherNames] nachgetragen, die Suche liefert sie nicht mit. */
    val otherNames: List<String> = emptyList(),
) : TitleHit {
    override val names: List<String> get() = listOf(name) + otherNames
    override val year: Int? get() = premiered?.take(4)?.toIntOrNull()
}

@Serializable
data class TvMazeName(val name: String = "")
