package tv.streamhub.core.network

import okhttp3.ResponseBody
import retrofit2.Response
import retrofit2.http.Body
import retrofit2.http.DELETE
import retrofit2.http.GET
import retrofit2.http.Header
import retrofit2.http.POST
import retrofit2.http.Path
import retrofit2.http.Query

interface EmbyApiService {

    /** Emby verlangt auch beim Login einen Client-Identifikations-Header. */
    @POST("emby/Users/AuthenticateByName")
    suspend fun authenticate(
        @Header("X-Emby-Authorization") authHeader: String,
        @Body request: EmbyAuthRequest,
    ): EmbyAuthResponse

    /** Bibliotheken des Nutzers (Filme/Musik/Fotos/Serien/Heimvideos je nach Emby-Konfiguration). */
    @GET("emby/Users/{userId}/Views")
    suspend fun getViews(
        @Path("userId") userId: String,
        @Header("X-Emby-Token") token: String,
    ): EmbyItemsResponse

    @GET("emby/Users/{userId}/Items")
    suspend fun getItems(
        @Path("userId") userId: String,
        @Query("ParentId") parentId: String,
        @Header("X-Emby-Token") token: String,
        // false: nur eine Ebene pro Aufruf - bei true liefert Emby ganze Unterbäume verschachtelt
        // zurück, was zu doppelt wirkenden Einträgen führt (Ordner + darin enthaltener Film).
        // Generisches Drill-down (siehe isEmbyContainer) navigiert stattdessen Ebene für Ebene.
        @Query("Recursive") recursive: Boolean = false,
        @Query("Fields") fields: String = "Overview",
        @Query("IncludeItemTypes") includeItemTypes: String? = null,
    ): EmbyItemsResponse

    /**
     * Einzelitem-Detailabruf für Detailscreens - bewusst getrennt von getItems, dessen schlankes
     * Fields=Overview für den Browse-Hotpath unangetastet bleiben soll.
     */
    @GET("emby/Users/{userId}/Items/{itemId}")
    suspend fun getItemDetail(
        @Path("userId") userId: String,
        @Path("itemId") itemId: String,
        @Header("X-Emby-Token") token: String,
        @Query("Fields") fields: String = "Overview,Genres,CommunityRating,RemoteTrailers,BackdropImageTags,RunTimeTicks",
    ): EmbyItemDto

    /** Nur Jellyfin ab 10.10: erkannte Abschnitte einer Folge (Vorspann, Abspann …). Ältere Server antworten mit 404. */
    @GET("emby/MediaSegments/{itemId}")
    suspend fun getMediaSegments(
        @Path("itemId") itemId: String,
        @Header("X-Emby-Token") token: String,
    ): JellyfinSegmentsResponse

    /**
     * Zuletzt hinzugefügte Inhalte für den Startbildschirm. Achtung: Emby liefert hier ein nacktes
     * JSON-Array, KEIN {Items:[]}-Wrapper wie bei den anderen Listen-Endpunkten. GroupItems fasst
     * neue Episoden zu ihrer Serie zusammen.
     */
    @GET("emby/Users/{userId}/Items/Latest")
    suspend fun getLatest(
        @Path("userId") userId: String,
        @Header("X-Emby-Token") token: String,
        @Query("Limit") limit: Int = 20,
        @Query("IncludeItemTypes") includeItemTypes: String = "Movie,Series,Episode",
        @Query("GroupItems") groupItems: Boolean = true,
        @Query("Fields") fields: String = "Overview,ProductionYear,SeriesName",
    ): List<EmbyItemDto>

    // Wiedergabe-Meldungen: damit stimmen "Weiterschauen" und Gesehen-Haken auch in Kodi und der
    // Emby-App. Response<ResponseBody>, weil Emby mit 204 ohne Body antwortet.

    /** Liefert MediaSourceId + PlaySessionId, die die Wiedergabe-Meldungen zwingend brauchen. */
    @GET("emby/Items/{itemId}/PlaybackInfo")
    suspend fun getPlaybackInfo(
        @Path("itemId") itemId: String,
        @Query("UserId") userId: String,
        @Header("X-Emby-Token") token: String,
    ): EmbyPlaybackInfoResponse

    /** Als gesehen markieren - bei einer Serie oder Staffel alle Folgen darin. */
    @POST("emby/Users/{userId}/PlayedItems/{itemId}")
    suspend fun markPlayed(
        @Path("userId") userId: String,
        @Path("itemId") itemId: String,
        @Header("X-Emby-Token") token: String,
    ): Response<ResponseBody>

    /** Als ungesehen markieren - setzt auch den Fortsetzen-Punkt zurück. */
    @DELETE("emby/Users/{userId}/PlayedItems/{itemId}")
    suspend fun markUnplayed(
        @Path("userId") userId: String,
        @Path("itemId") itemId: String,
        @Header("X-Emby-Token") token: String,
    ): Response<ResponseBody>

    @POST("emby/Sessions/Playing")
    suspend fun reportPlaybackStart(
        @Header("X-Emby-Token") token: String,
        @Body report: EmbyPlaybackReport,
    ): Response<ResponseBody>

    @POST("emby/Sessions/Playing/Progress")
    suspend fun reportPlaybackProgress(
        @Header("X-Emby-Token") token: String,
        @Body report: EmbyPlaybackReport,
    ): Response<ResponseBody>

    @POST("emby/Sessions/Playing/Stopped")
    suspend fun reportPlaybackStopped(
        @Header("X-Emby-Token") token: String,
        @Body report: EmbyPlaybackReport,
    ): Response<ResponseBody>

    /**
     * Alle Folgen einer Serie in Sendereihenfolge (Staffel, Folge), mit dem Gesehen-Stand des Nutzers -
     * daraus wählt die Sprachsteuerung "die nächste Folge". IsMissing=false: keine Platzhalter für
     * Folgen, die Emby nur aus den Metadaten kennt.
     */
    @GET("emby/Shows/{seriesId}/Episodes")
    suspend fun getEpisodes(
        @Path("seriesId") seriesId: String,
        @Query("UserId") userId: String,
        @Header("X-Emby-Token") token: String,
        @Query("IsMissing") isMissing: Boolean = false,
        @Query("Fields") fields: String = "Overview",
    ): EmbyItemsResponse

    /** Serverseitige Volltextsuche über eine Bibliothek hinweg statt Client-seitigem Rekursions-Crawl. */
    @GET("emby/Users/{userId}/Items")
    suspend fun searchItems(
        @Path("userId") userId: String,
        @Header("X-Emby-Token") token: String,
        @Query("SearchTerm") searchTerm: String,
        @Query("Recursive") recursive: Boolean = true,
        @Query("IncludeItemTypes") includeItemTypes: String = "Movie,Series,Audio,Photo,MusicAlbum,MusicArtist",
        @Query("Fields") fields: String = "Overview",
        @Query("Limit") limit: Int? = null,
    ): EmbyItemsResponse
}
