package tv.streamhub.core.repository

import tv.streamhub.core.network.EmbyApiService
import tv.streamhub.core.network.EmbyAuthRequest
import tv.streamhub.core.network.EmbyItemDto
import tv.streamhub.core.network.EmbyPlaybackReport
import tv.streamhub.core.player.IntroSpan
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.OkHttpClient
import okhttp3.Request
import retrofit2.HttpException
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.sync.withLock

sealed interface EmbyLoginResult {
    data object Success : EmbyLoginResult
    /** [rejected]: der Server hat geantwortet und abgelehnt - sonst war er nur nicht erreichbar. */
    data class Failure(val message: String, val rejected: Boolean = false) : EmbyLoginResult
}

data class EmbyLibrary(
    val id: String,
    val name: String,
    val collectionType: String?,
)

data class EmbyItem(
    val id: String,
    val name: String,
    val type: String?,
    val overview: String?,
    val year: Int?,
    val seasonNumber: Int?,
    val episodeNumber: Int?,
    val hasImage: Boolean,
    /** Nur bei Episoden gesetzt - für "Serie: Episode"-Titel außerhalb des Serien-Kontexts (Home, Player). */
    val seriesName: String? = null,
    /** Embys Fortsetzen-Punkt dieses Nutzers - egal ob hier, in Kodi oder in der Emby-App geschaut. */
    val resumePositionMs: Long = 0L,
    val played: Boolean = false,
    val runtimeMs: Long = 0L,
)

/** Ab wo die Wiedergabe starten soll: Embys Fortsetzen-Punkt, außer der Titel gilt als gesehen. */
fun EmbyItem.resumeIfUnfinished(): Long = if (played) 0L else resumePositionMs

/** 0..1 für den Fortschrittsbalken auf der Kachel, null wenn nichts angefangen ist. */
fun EmbyItem.watchedFraction(): Float? =
    if (!played && resumePositionMs > 0 && runtimeMs > 0) {
        (resumePositionMs.toFloat() / runtimeMs.toFloat()).coerceIn(0f, 1f)
    } else {
        null
    }

data class EmbyItemDetail(
    val overview: String?,
    val genres: List<String>,
    val communityRating: Double?,
    val runtimeMinutes: Int?,
    val backdropUrl: String?,
    val trailerUrl: String?,
    val resumePositionMs: Long = 0L,
    val played: Boolean = false,
)

/**
 * Schlankes Datenmodell für die Foto-Diashow - kein voller EmbyItem-Snapshot nötig. Heimvideos
 * stehen an ihrer Stelle mit in der Reihe ([isVideo]): Standbild mit ▶, OK spielt sie ab.
 */
data class PhotoRef(val id: String, val name: String, val isVideo: Boolean = false, val runtimeMs: Long = 0L)

/** "0:23", "1:02:05" - Länge eines Heimvideos auf Kachel und in der Diashow. */
fun formatClipLength(ms: Long): String {
    val total = ms / 1000
    val h = total / 3600
    val m = (total % 3600) / 60
    val s = total % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%d:%02d".format(m, s)
}

/** Typen, die selbst wieder eine Liste von Kindern haben (Serie->Episoden, Album->Titel, Fotoalbum->Fotos). */
private val CONTAINER_TYPES = setOf(
    "Series", "Season", "MusicAlbum", "MusicArtist", "Folder", "PhotoAlbum", "BoxSet", "CollectionFolder",
)

/** Mehr Treffer braucht die Suche nach einer Filmreihe nicht. */
private const val SERIES_SEARCH_LIMIT = 200

/** Emby rechnet in 100-ns-Ticks. */
private const val TICKS_PER_MS = 10_000L

private const val CLIENT_AUTH_HEADER =
    "MediaBrowser Client=\"StreamHub\", Device=\"AndroidTV\", DeviceId=\"streamhub-androidtv\", Version=\"0.1.0\""

fun isEmbyContainer(item: EmbyItem): Boolean = item.type in CONTAINER_TYPES

/**
 * Single Source of Truth für Embys Mediatheken (private Filme/Serien/Musik/Fotos/Heimvideos).
 * Bewusst ohne Room-Cache (anders als Live/VOD/Serien): Bibliotheksinhalte werden bei jedem
 * Aufruf frisch von Emby geholt, das hält den Code einfach und Emby liefert ohnehin Miniaturen/
 * Metadaten direkt mit - ein Vorab-Sync würde hier wenig bringen.
 */
class EmbyRepository(
    private val apiFactory: (baseUrl: String, jellyfin: Boolean, clientAuth: String) -> EmbyApiService,
    private val probeClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(10, TimeUnit.SECONDS)
        .build(),
) {
    private var api: EmbyApiService? = null
    private var baseUrl: String? = null

    /** Jellyfin statt Emby: andere Pfade (ohne `/emby`) und `ApiKey` statt `api_key` an Adressen. */
    var isJellyfin: Boolean = false
        private set

    /** Pfadanfang und Schlüsselname der Bild- und Stream-Adressen - je nach Server. */
    private val pathPrefix: String get() = if (isJellyfin) "" else "/emby"
    private val keyParam: String get() = if (isJellyfin) "ApiKey" else "api_key"
    private var accessToken: String? = null

    /** Nur für den Geräteabgleich: das Token steckt in den Wiedergabe-Adressen und muss dort raus. */
    val currentToken: String? get() = accessToken
    private var userId: String? = null

    /** true nach erfolgreichem [login] - Home prüft das, bevor es selbst einloggt. */
    val isReady: Boolean
        get() = api != null && accessToken != null && userId != null

    suspend fun login(serverUrl: String, username: String, password: String): EmbyLoginResult {
        return try {
            val normalizedBase = serverUrl.trimEnd('/')
            val jellyfin = detectJellyfin(normalizedBase)
            val api = apiFactory(normalizedBase, jellyfin, CLIENT_AUTH_HEADER)
            val response = api.authenticate(
                authHeader = CLIENT_AUTH_HEADER,
                request = EmbyAuthRequest(username = username, password = password),
            )
            val token = response.accessToken
            val uid = response.user?.id
            if (token != null && uid != null) {
                this.api = api
                this.baseUrl = normalizedBase
                this.isJellyfin = jellyfin
                this.accessToken = token
                this.userId = uid
                EmbyLoginResult.Success
            } else {
                EmbyLoginResult.Failure("Zugangsdaten wurden vom Medienserver abgelehnt.", rejected = true)
            }
        } catch (e: HttpException) {
            if (e.code() == 401) {
                EmbyLoginResult.Failure("Zugangsdaten wurden vom Medienserver abgelehnt.", rejected = true)
            } else {
                EmbyLoginResult.Failure(e.message ?: "Der Medienserver antwortet mit ${e.code()}.")
            }
        } catch (e: Exception) {
            EmbyLoginResult.Failure(e.message ?: "Verbindung zum Medienserver fehlgeschlagen.")
        }
    }

    /**
     * Emby oder Jellyfin? Beide beantworten `System/Info/Public` ohne Anmeldung; Jellyfin nennt sich
     * dort "Jellyfin Server". Klappt die Abfrage nicht, bleibt es bei Emby (bisheriges Verhalten).
     */
    private suspend fun detectJellyfin(base: String): Boolean = withContext(Dispatchers.IO) {
        runCatching {
            probeClient.newCall(Request.Builder().url("$base/System/Info/Public").build()).execute().use { response ->
                if (!response.isSuccessful) return@use false
                val product = Json.parseToJsonElement(response.body?.string().orEmpty())
                    .jsonObject["ProductName"]?.jsonPrimitive?.contentOrNull.orEmpty()
                product.contains("jellyfin", ignoreCase = true)
            }
        }.getOrDefault(false)
    }

    suspend fun fetchLibraries(): List<EmbyLibrary> {
        val api = api ?: return emptyList()
        val uid = userId ?: return emptyList()
        val token = accessToken ?: return emptyList()
        return try {
            api.getViews(uid, token).items.map {
                EmbyLibrary(id = it.id, name = it.name, collectionType = it.collectionType)
            }
        } catch (e: Exception) {
            emptyList()
        }
    }

    suspend fun fetchItems(parentId: String): List<EmbyItem> {
        val api = api ?: return emptyList()
        val uid = userId ?: return emptyList()
        val token = accessToken ?: return emptyList()
        return try {
            api.getItems(userId = uid, parentId = parentId, token = token).items.map { it.toEmbyItem() }
        } catch (e: Exception) {
            emptyList()
        }
    }

    private fun EmbyItemDto.toEmbyItem() = EmbyItem(
        id = id,
        name = name,
        type = type,
        overview = overview,
        year = productionYear,
        seasonNumber = parentIndexNumber,
        episodeNumber = indexNumber,
        hasImage = imageTags?.primary != null,
        seriesName = seriesName,
        resumePositionMs = (userData?.playbackPositionTicks ?: 0L) / TICKS_PER_MS,
        played = userData?.played == true,
        runtimeMs = (runTimeTicks ?: 0L) / TICKS_PER_MS,
    )

    /** Gesehen-Haken setzen bzw. aufheben (bei Serien für alle Folgen); false = Emby hat abgelehnt oder ist nicht erreichbar. */
    suspend fun setPlayed(itemId: String, played: Boolean): Boolean {
        val api = api ?: return false
        val uid = userId ?: return false
        val token = accessToken ?: return false
        val response = runCatching {
            if (played) api.markPlayed(uid, itemId, token) else api.markUnplayed(uid, itemId, token)
        }.getOrNull()
        return response?.isSuccessful == true
    }

    // ---------- Wiedergabe-Meldungen ----------

    suspend fun reportPlaybackStart(itemId: String, positionMs: Long) =
        report(itemId, positionMs, isPaused = false) { api, token, body -> api.reportPlaybackStart(token, body) }

    suspend fun reportPlaybackProgress(itemId: String, positionMs: Long, isPaused: Boolean) =
        report(itemId, positionMs, isPaused) { api, token, body -> api.reportPlaybackProgress(token, body) }

    /** Emby setzt daraufhin den Fortsetzen-Punkt bzw. - nah am Ende - den Gesehen-Haken. */
    suspend fun reportPlaybackStopped(itemId: String, positionMs: Long) =
        report(itemId, positionMs, isPaused = false) { api, token, body -> api.reportPlaybackStopped(token, body) }

    private class PlaybackSession(val itemId: String, val mediaSourceId: String, val playSessionId: String, val frameRate: Float?)

    private var playbackSession: PlaybackSession? = null
    private val playbackSessionMutex = Mutex()

    /**
     * MediaSourceId/PlaySessionId einmal pro Titel über PlaybackInfo holen und für Fortschritt und
     * Stopp wiederverwenden. Mutex: Start und die erste Fortschrittsmeldung laufen in getrennten
     * Coroutinen - ohne ihn würden beide parallel eine eigene Sitzung anfragen.
     */
    private suspend fun resolveSession(itemId: String): PlaybackSession? = playbackSessionMutex.withLock {
        playbackSession?.takeIf { it.itemId == itemId }?.let { return@withLock it }
        val api = api ?: return@withLock null
        val uid = userId ?: return@withLock null
        val token = accessToken ?: return@withLock null
        val info = runCatching { api.getPlaybackInfo(itemId, uid, token) }.getOrNull() ?: return@withLock null
        val source = info.mediaSources.firstOrNull()
        val mediaSourceId = source?.id ?: return@withLock null
        val video = source.mediaStreams.firstOrNull { it.type == "Video" }
        val fps = (video?.realFrameRate ?: video?.averageFrameRate)?.takeIf { it in 10f..120f }
        PlaybackSession(itemId, mediaSourceId, info.playSessionId.orEmpty(), fps).also { playbackSession = it }
    }

    /**
     * Bildrate des Videos, wie Emby sie aus der Datei kennt (MediaStreams.RealFrameRate) - damit
     * der Fernseher schon VOR dem ersten Start eines Films umschalten kann. Dieselbe PlaybackInfo
     * braucht die Wiedergabe-Meldung ohnehin, sie wird also nicht doppelt geholt. null = unbekannt.
     */
    suspend fun videoFrameRate(itemId: String): Float? = resolveSession(itemId)?.frameRate

    /** Wo der Vorspann dieser Folge liegt; null = der Server hat keinen erkannt (oder kann das nicht). */
    suspend fun introOf(itemId: String): IntroSpan? {
        val api = api ?: return null
        val uid = userId ?: return null
        val token = accessToken ?: return null
        return try {
            if (isJellyfin) {
                IntroSpan.fromJellyfin(api.getMediaSegments(itemId, token).items)
            } else {
                IntroSpan.fromEmby(api.getItemDetail(userId = uid, itemId = itemId, token = token, fields = "Chapters").chapters.orEmpty())
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            null
        }
    }

    /** Meldungen sind Komfort, kein Muss: ein Fehler darf die Wiedergabe nie stören. */
    private suspend fun report(
        itemId: String,
        positionMs: Long,
        isPaused: Boolean,
        call: suspend (EmbyApiService, String, EmbyPlaybackReport) -> Unit,
    ) {
        val api = api ?: return
        val token = accessToken ?: return
        val session = resolveSession(itemId) ?: return
        val body = EmbyPlaybackReport(
            itemId = itemId,
            mediaSourceId = session.mediaSourceId,
            playSessionId = session.playSessionId,
            positionTicks = positionMs.coerceAtLeast(0) * TICKS_PER_MS,
            isPaused = isPaused,
            canSeek = true,
            playMethod = "DirectStream",
        )
        runCatching { call(api, token, body) }
    }

    /** Neueste Filme/Serien/Episoden für "Neu in Meine Medien" (Emby-eigener Latest-Endpunkt). */
    suspend fun fetchLatest(limit: Int = 20): List<EmbyItem> {
        val api = api ?: return emptyList()
        val uid = userId ?: return emptyList()
        val token = accessToken ?: return emptyList()
        return try {
            api.getLatest(userId = uid, token = token, limit = limit).map { it.toEmbyItem() }
        } catch (e: Exception) {
            emptyList()
        }
    }

    /** Erweiterte Details (Genres/Bewertung/Laufzeit/Backdrop/Trailer) für Detailscreens. */
    suspend fun fetchItemDetail(itemId: String): EmbyItemDetail? {
        val api = api ?: return null
        val uid = userId ?: return null
        val token = accessToken ?: return null
        return try {
            val dto = api.getItemDetail(userId = uid, itemId = itemId, token = token)
            EmbyItemDetail(
                overview = dto.overview?.takeIf { it.isNotBlank() },
                genres = dto.genres,
                communityRating = dto.communityRating,
                runtimeMinutes = dto.runTimeTicks?.let { (it / 600_000_000L).toInt() }?.takeIf { it > 0 },
                backdropUrl = dto.backdropImageTags.firstOrNull()?.let { buildBackdropUrl(itemId) },
                trailerUrl = dto.remoteTrailers.firstOrNull()?.url?.takeIf { it.isNotBlank() },
                resumePositionMs = (dto.userData?.playbackPositionTicks ?: 0L) / TICKS_PER_MS,
                played = dto.userData?.played == true,
            )
        } catch (e: Exception) {
            null
        }
    }

    fun buildImageUrl(itemId: String): String? {
        val base = baseUrl ?: return null
        val token = accessToken ?: return null
        return "$base$pathPrefix/Items/$itemId/Images/Primary?$keyParam=$token"
    }

    /** Fällt der Aufrufer nicht auf Primary zurück, bleibt der Hero-Header ohne Bild, falls kein Backdrop existiert. */
    fun buildBackdropUrl(itemId: String): String? {
        val base = baseUrl ?: return null
        val token = accessToken ?: return null
        return "$base$pathPrefix/Items/$itemId/Images/Backdrop/0?$keyParam=$token"
    }

    /** Direct-Play-Stream ohne PlaybackInfo-Verhandlung - für die meisten Formate ausreichend. */
    fun buildVideoStreamUrl(itemId: String): String? {
        val base = baseUrl ?: return null
        val token = accessToken ?: return null
        return "$base$pathPrefix/Videos/$itemId/stream?static=true&$keyParam=$token"
    }

    fun buildAudioStreamUrl(itemId: String): String? {
        val base = baseUrl ?: return null
        val token = accessToken ?: return null
        return "$base$pathPrefix/Audio/$itemId/stream?static=true&$keyParam=$token"
    }

    /** Serverseitige Volltextsuche statt rekursivem Client-Crawl der teils 4 Ebenen tiefen Ordnerstruktur. */
    suspend fun search(query: String): List<EmbyItem> {
        val api = api ?: return emptyList()
        val uid = userId ?: return emptyList()
        val token = accessToken ?: return emptyList()
        return try {
            api.searchItems(userId = uid, token = token, searchTerm = query).items.map { it.toEmbyItem() }
        } catch (e: Exception) {
            emptyList()
        }
    }

    /** Wie [search], aber nur bestimmte Typen ("Movie", "Series") - für Sprachbefehle. */
    suspend fun search(query: String, types: String): List<EmbyItem> {
        val api = api ?: return emptyList()
        val uid = userId ?: return emptyList()
        val token = accessToken ?: return emptyList()
        return try {
            api.searchItems(userId = uid, token = token, searchTerm = query, includeItemTypes = types).items.map { it.toEmbyItem() }
        } catch (e: Exception) {
            emptyList()
        }
    }

    /** Die übrigen Teile der Filmreihe, zu der [item] gehört, siehe [FilmSeries]. */
    suspend fun filmSeries(item: EmbyItem): List<SeriesPart<EmbyItem>> {
        val api = api ?: return emptyList()
        val uid = userId ?: return emptyList()
        val token = accessToken ?: return emptyList()
        val shown = FilmSeries.film(item, item.name, item.year)
        return try {
            val found = api.searchItems(
                userId = uid, token = token, searchTerm = FilmSeries.searchTerm(shown), includeItemTypes = "Movie", fields = "ProductionYear", limit = SERIES_SEARCH_LIMIT,
            ).items.map { it.toEmbyItem() }
            withContext(Dispatchers.Default) {
                FilmSeries.find(shown, found.map { FilmSeries.film(it, it.name, it.year) }) { film ->
                    // Mitwirkende stehen nur im Einzelabruf. Die ersten zehn Darsteller genügen, Statisten verwirren.
                    val people = api.getItemDetail(userId = uid, itemId = film.id, token = token).people.orEmpty()
                    (people.filter { it.type == "Director" } + people.filter { it.type == "Actor" }.take(10)).mapNotNullTo(HashSet()) { it.name?.lowercase() }
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            emptyList()
        }
    }

    /** Alle Folgen einer Serie in Reihenfolge, mit Fortsetzen-Punkt und Gesehen-Haken. */
    suspend fun fetchEpisodes(seriesId: String): List<EmbyItem> {
        val api = api ?: return emptyList()
        val uid = userId ?: return emptyList()
        val token = accessToken ?: return emptyList()
        return try {
            api.getEpisodes(seriesId = seriesId, userId = uid, token = token).items.map { it.toEmbyItem() }
        } catch (e: Exception) {
            emptyList()
        }
    }
}
