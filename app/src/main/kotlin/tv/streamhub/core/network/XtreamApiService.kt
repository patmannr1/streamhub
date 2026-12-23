package tv.streamhub.core.network

import okhttp3.ResponseBody
import retrofit2.http.GET
import retrofit2.http.Query
import retrofit2.http.Streaming

interface XtreamApiService {

    /** Ohne action-Parameter: Login-Validierung, liefert user_info/server_info. */
    @GET("player_api.php")
    suspend fun login(
        @Query("username") username: String,
        @Query("password") password: String,
    ): XtreamLoginResponse

    @GET("player_api.php")
    suspend fun getLiveCategories(
        @Query("username") username: String,
        @Query("password") password: String,
        @Query("action") action: String = "get_live_categories",
    ): List<XtreamLiveCategoryDto>

    /** Alle Sender ([XtreamLiveStreamDto]). Als Datenstrom, weil die Kataloge groß sind - siehe [mapJsonList]. */
    @Streaming
    @GET("player_api.php")
    suspend fun getLiveStreams(
        @Query("username") username: String,
        @Query("password") password: String,
        @Query("action") action: String = "get_live_streams",
    ): ResponseBody

    @GET("player_api.php")
    suspend fun getShortEpg(
        @Query("username") username: String,
        @Query("password") password: String,
        @Query("stream_id") streamId: Int,
        @Query("limit") limit: Int = 1,
        @Query("action") action: String = "get_short_epg",
    ): XtreamShortEpgResponse

    /**
     * Volle EPG-Tabelle eines Senders. Im Gegensatz zu get_short_epg (nur das Kommende) enthält
     * sie auch die VERGANGENEN Sendungen - genau die, die man fürs Archiv auswählen können muss.
     */
    @GET("player_api.php")
    suspend fun getEpgTable(
        @Query("username") username: String,
        @Query("password") password: String,
        @Query("stream_id") streamId: Int,
        @Query("action") action: String = "get_simple_data_table",
    ): XtreamShortEpgResponse

    @GET("player_api.php")
    suspend fun getVodCategories(
        @Query("username") username: String,
        @Query("password") password: String,
        @Query("action") action: String = "get_vod_categories",
    ): List<XtreamVodCategoryDto>

    /** Alle Filme ([XtreamVodStreamDto]), als Datenstrom wie [getLiveStreams]. */
    @Streaming
    @GET("player_api.php")
    suspend fun getVodStreams(
        @Query("username") username: String,
        @Query("password") password: String,
        @Query("action") action: String = "get_vod_streams",
    ): ResponseBody

    @GET("player_api.php")
    suspend fun getVodInfo(
        @Query("username") username: String,
        @Query("password") password: String,
        @Query("vod_id") vodId: Int,
        @Query("action") action: String = "get_vod_info",
    ): XtreamVodInfoResponse

    @GET("player_api.php")
    suspend fun getSeriesCategories(
        @Query("username") username: String,
        @Query("password") password: String,
        @Query("action") action: String = "get_series_categories",
    ): List<XtreamSeriesCategoryDto>

    /** Alle Serien ([XtreamSeriesDto]), als Datenstrom wie [getLiveStreams]. */
    @Streaming
    @GET("player_api.php")
    suspend fun getSeries(
        @Query("username") username: String,
        @Query("password") password: String,
        @Query("action") action: String = "get_series",
    ): ResponseBody

    @GET("player_api.php")
    suspend fun getSeriesInfo(
        @Query("username") username: String,
        @Query("password") password: String,
        @Query("series_id") seriesId: Int,
        @Query("action") action: String = "get_series_info",
    ): XtreamSeriesInfoResponse
}
