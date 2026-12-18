package tv.streamhub.core.network

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/**
 * DTOs für player_api.php. Panel-Implementierungen weichen teils leicht vom Standard ab
 * (siehe Plan, Abschnitt "Fallstricke") - Felder daher bewusst nullable mit Defaults.
 */
@Serializable
data class XtreamLoginResponse(
    @SerialName("user_info") val userInfo: XtreamUserInfo? = null,
    @SerialName("server_info") val serverInfo: XtreamServerInfo? = null,
)

@Serializable
data class XtreamUserInfo(
    val auth: Int? = null,
    val status: String? = null,
    val username: String? = null,
    @SerialName("max_connections") val maxConnections: String? = null,
    @SerialName("exp_date") val expDate: String? = null,
    /** Gerade offene Verbindungen (Panels liefern Zahl oder Text - deshalb String). */
    @SerialName("active_cons") val activeConnections: String? = null,
)

@Serializable
data class XtreamServerInfo(
    val url: String? = null,
    val port: String? = null,
    @SerialName("https_port") val httpsPort: String? = null,
    /** z. B. "Europe/Berlin" - die Archiv-Adresse erwartet die Startzeit in SERVER-Zeit. */
    val timezone: String? = null,
)

@Serializable
data class XtreamLiveCategoryDto(
    @SerialName("category_id") val categoryId: String,
    @SerialName("category_name") val categoryName: String = "",
)

@Serializable
data class XtreamLiveStreamDto(
    @SerialName("stream_id") val streamId: Int,
    val name: String = "",
    @SerialName("stream_icon") val streamIcon: String? = null,
    @SerialName("category_id") val categoryId: String? = null,
    val num: Int? = null,
    /** 1 = Sender hat ein Archiv (Catch-up), 0/fehlend = nicht zurückspulbar. */
    @SerialName("tv_archive") val tvArchive: JsonPrimitive? = null,
    /** Wie viele Tage das Archiv zurückreicht. */
    @SerialName("tv_archive_duration") val tvArchiveDuration: JsonPrimitive? = null,
    /** Kennung im XMLTV des Anbieters (`<programme channel="…">`); fehlt bei Sendern ohne Programm. */
    @SerialName("epg_channel_id") val epgChannelId: JsonPrimitive? = null,
)

@Serializable
data class XtreamShortEpgResponse(
    @SerialName("epg_listings") val epgListings: List<XtreamEpgListingDto> = emptyList(),
)

/** title/description kommen laut Xtream-Spec base64-kodiert - siehe [decodeXtreamText]. */
@Serializable
data class XtreamEpgListingDto(
    val title: String? = null,
    val description: String? = null,
    @SerialName("start_timestamp") val startTimestamp: String? = null,
    @SerialName("stop_timestamp") val stopTimestamp: String? = null,
)

@Serializable
data class XtreamVodCategoryDto(
    @SerialName("category_id") val categoryId: String,
    @SerialName("category_name") val categoryName: String = "",
)

@Serializable
data class XtreamVodStreamDto(
    @SerialName("stream_id") val streamId: Int,
    val name: String = "",
    @SerialName("stream_icon") val streamIcon: String? = null,
    @SerialName("category_id") val categoryId: String? = null,
    @SerialName("container_extension") val containerExtension: String? = null,
    val rating: String? = null,
    // Unix-Zeitstempel, je nach Panel als String "1699999999" oder als Zahl - JsonPrimitive nimmt
    // beides; ein Typfehler würde sonst den kompletten Katalog-Sync scheitern lassen.
    val added: JsonPrimitive? = null,
)

@Serializable
data class XtreamVodInfoResponse(
    val info: XtreamVodInfoDto? = null,
)

/** plot/description sind bei get_vod_info (anders als beim EPG) bereits Klartext, nicht base64. */
@Serializable
data class XtreamVodInfoDto(
    val plot: String? = null,
    val description: String? = null,
    @SerialName("cover_big") val coverBig: String? = null,
    @SerialName("movie_image") val movieImage: String? = null,
    @SerialName("backdrop_path") val backdropPath: List<String> = emptyList(),
    val genre: String? = null,
    val releasedate: String? = null,
    val duration: String? = null,
    @SerialName("youtube_trailer") val youtubeTrailer: String? = null,
    // Als JsonElement: je nach Panel Text, Liste oder ganz fehlend - ein falscher Typ darf nicht die
    // ganze Antwort (und damit die Beschreibung) kosten. Lesen über textOrNull().
    val director: JsonElement? = null,
    val cast: JsonElement? = null,
    val actors: JsonElement? = null,
)

@Serializable
data class XtreamSeriesCategoryDto(
    @SerialName("category_id") val categoryId: String,
    @SerialName("category_name") val categoryName: String = "",
)

@Serializable
data class XtreamSeriesDto(
    @SerialName("series_id") val seriesId: Int,
    val name: String = "",
    val cover: String? = null,
    @SerialName("category_id") val categoryId: String? = null,
    val rating: String? = null,
    val plot: String? = null,
    /** Siehe XtreamVodStreamDto.added - gleiche Format-Varianz. */
    @SerialName("last_modified") val lastModified: JsonPrimitive? = null,
)

/** "7" / 7 → Zahl; leer, fehlend oder Unsinn → 0. Panels liefern dasselbe Feld mal als Text, mal als Zahl. */
fun JsonPrimitive?.toIntOrZero(): Int = this?.contentOrNull?.trim()?.toIntOrNull() ?: 0

/** "A, B" / ["A", "B"] → "A, B"; leer, null oder etwas anderes → null. */
fun JsonElement?.textOrNull(): String? = when (this) {
    is JsonPrimitive -> contentOrNull
    is JsonArray -> mapNotNull { (it as? JsonPrimitive)?.contentOrNull?.trim() }.filter { it.isNotEmpty() }.joinToString(", ")
    else -> null
}?.trim()?.takeIf { it.isNotEmpty() }

/** "1699999999" / 1699999999 → Epoch-Millis; 0, leer oder Unsinn → null. */
fun JsonPrimitive?.toEpochMillisOrNull(): Long? =
    this?.contentOrNull?.trim()?.toLongOrNull()?.takeIf { it > 0 }?.times(1000)

@Serializable
data class XtreamSeriesInfoResponse(
    val info: XtreamSeriesDetailInfoDto? = null,
    val seasons: List<XtreamSeasonDto> = emptyList(),
    val episodes: Map<String, List<XtreamEpisodeDto>> = emptyMap(),
)

/** Gespiegelt an XtreamVodInfoDto - manche Panels liefern diesen Block unvollständig oder gar nicht. */
@Serializable
data class XtreamSeriesDetailInfoDto(
    val plot: String? = null,
    val cover: String? = null,
    @SerialName("backdrop_path") val backdropPath: List<String> = emptyList(),
    val genre: String? = null,
    @SerialName("releaseDate") val releaseDate: String? = null,
    @SerialName("youtube_trailer") val youtubeTrailer: String? = null,
)

@Serializable
data class XtreamSeasonDto(
    @SerialName("season_number") val seasonNumber: Int? = null,
    val name: String? = null,
)

@Serializable
data class XtreamEpisodeDto(
    val id: String,
    val title: String? = null,
    @SerialName("season") val season: Int? = null,
    @SerialName("episode_num") val episodeNum: Int? = null,
    @SerialName("container_extension") val containerExtension: String? = null,
)

/** Manche Panels weichen von der base64-Vorgabe ab - bei Fehlschlag Rohtext verwenden. */
fun decodeXtreamText(raw: String?): String? {
    if (raw.isNullOrBlank()) return null
    return runCatching {
        String(android.util.Base64.decode(raw, android.util.Base64.DEFAULT), Charsets.UTF_8)
    }.getOrElse { raw }
}
