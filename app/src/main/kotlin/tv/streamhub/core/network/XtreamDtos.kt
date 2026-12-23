package tv.streamhub.core.network

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.JsonTransformingSerializer
import kotlinx.serialization.json.contentOrNull
import java.util.Locale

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

/** [info] als JsonElement: gelesen wird es über [xtreamInfo], siehe dort. */
@Serializable
data class XtreamVodInfoResponse(
    val info: JsonElement? = null,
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

/**
 * Der "info"-Block aus get_vod_info und get_series_info. Jedes Feld wird einzeln gelesen: Panels
 * liefern dasselbe mal als Text, mal als Liste oder Zahl und für Titel ohne Angaben [] statt {}.
 * Als festes Datenmodell verwarf ein einziger falscher Typ (backdrop_path als Text, genre als Liste)
 * die ganze Antwort samt Beschreibung.
 */
class XtreamInfo internal constructor(private val fields: JsonObject) {

    /** Inhalt des ersten Feldes, das etwas enthält. */
    fun text(vararg names: String): String? = names.firstNotNullOfOrNull { fields[it].textOrNull() }

    /** Erster Eintrag einer Liste - oder der Text selbst, wenn das Panel keine Liste schickt. */
    fun first(name: String): String? = when (val value = fields[name]) {
        is JsonArray -> value.firstNotNullOfOrNull { (it as? JsonPrimitive).textOrNull() }
        else -> value.textOrNull()
    }

    /** Die Beschreibung - Klartext, anders als beim EPG nicht base64. */
    val plot: String? get() = PLOT_FIELDS.firstNotNullOfOrNull { usablePlot(fields[it].textOrNull()) }

    /**
     * "4K · HEVC · Dolby Digital 5.1 · 12 Mbit/s" aus den Dateiangaben (video, audio, bitrate), die der
     * Server beim Einstellen des Films ermittelt hat. Viele Panels lassen sie leer - dann null.
     */
    val quality: String?
        get() {
            val video = fields["video"] as? JsonObject
            val audio = fields["audio"] as? JsonObject
            fun JsonObject?.number(name: String): Int = (this?.get(name) as? JsonPrimitive).toIntOrZero()
            fun JsonObject?.word(name: String): String = this?.get(name).textOrNull()?.lowercase().orEmpty()
            val width = video.number("width")
            val height = video.number("height")
            // Beides prüfen: Breitbildfilme sind ohne Balken nur 1920×800, alte Serien nur 1440×1080.
            val resolution = when {
                width >= 3200 || height >= 1800 -> "4K"
                width >= 1800 || height >= 1000 -> "Full HD"
                width >= 1200 || height >= 700 -> "HD"
                width > 0 -> "SD"
                else -> return null
            }
            val sound = when (audio.word("codec_name")) {
                "ac3" -> "Dolby Digital"
                "eac3" -> "Dolby Digital Plus"
                "truehd" -> "Dolby TrueHD"
                "dts" -> "DTS"
                "aac" -> "AAC"
                else -> null
            }
            val channels = when (audio.number("channels")) {
                1 -> "Mono"
                2 -> "Stereo"
                6 -> "5.1"
                8 -> "7.1"
                else -> null
            }
            val kbits = fields["bitrate"].textOrNull()?.toDoubleOrNull()?.toInt() ?: 0
            return listOfNotNull(
                resolution,
                "HDR".takeIf { video.word("color_transfer") in HDR_TRANSFERS },
                when (video.word("codec_name")) {
                    "hevc" -> "HEVC"
                    "av1" -> "AV1"
                    else -> null
                },
                listOfNotNull(sound, channels).joinToString(" ").ifEmpty { null },
                // Unter 100 kbit/s ist es kein Film, sondern Unsinn (oder eine andere Einheit).
                if (kbits in 100..200_000) "${"%.1f".format(Locale.GERMANY, kbits / 1000f).removeSuffix(",0")}\u00A0Mbit/s" else null,
            ).joinToString(" · ")
        }

    private companion object {
        val HDR_TRANSFERS = setOf("smpte2084", "arib-std-b67")
        val PLOT_FIELDS = listOf("plot", "description", "overview")
    }
}

fun JsonElement?.xtreamInfo(): XtreamInfo = XtreamInfo(this as? JsonObject ?: JsonObject(emptyMap()))

private val PLOT_PLACEHOLDERS = setOf(
    "n/a", "na", "null", "none", "unknown", "tba", "no description", "no description available", "no overview",
    "keine beschreibung", "keine beschreibung vorhanden", "keine beschreibung verfügbar",
)

/** Beschreibung ohne Platzhalter: "", "N/A", "null" oder "-" sind keine. */
fun usablePlot(raw: String?): String? {
    val text = raw?.trim() ?: return null
    if (text.none { it.isLetter() } || text.lowercase().trimEnd('.', '!') in PLOT_PLACEHOLDERS) return null
    return text
}

/** "1699999999" / 1699999999 → Epoch-Millis; 0, leer oder Unsinn → null. */
fun JsonPrimitive?.toEpochMillisOrNull(): Long? =
    this?.contentOrNull?.trim()?.toLongOrNull()?.takeIf { it > 0 }?.times(1000)

@Serializable
data class XtreamSeriesInfoResponse(
    val info: JsonElement? = null,
    val seasons: JsonElement? = null,
    @Serializable(with = EpisodesBySeasonSerializer::class)
    val episodes: Map<String, List<XtreamEpisodeDto>> = emptyMap(),
)

/**
 * Folgen je Staffel. PHP-Panels schicken statt {"1": […]} eine Liste, wenn die Staffeln lückenlos
 * ab 0 zählen, und [] für eine Serie ohne Folgen - sonst kostete das die ganze Antwort.
 */
object EpisodesBySeasonSerializer : JsonTransformingSerializer<Map<String, List<XtreamEpisodeDto>>>(
    MapSerializer(String.serializer(), ListSerializer(XtreamEpisodeDto.serializer())),
) {
    override fun transformDeserialize(element: JsonElement): JsonElement = when (element) {
        is JsonObject -> element
        is JsonArray -> JsonObject(element.withIndex().associate { (season, episodes) -> season.toString() to episodes })
        else -> JsonObject(emptyMap())
    }
}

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
