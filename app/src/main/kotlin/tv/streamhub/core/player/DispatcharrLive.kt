package tv.streamhub.core.player

import android.content.Context
import android.content.SharedPreferences
import androidx.annotation.OptIn
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.TransferListener
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import tv.streamhub.core.settings.AppSettingsStore
import tv.streamhub.core.sync.RedisClient
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.atomic.AtomicLong

/** Live-Adresse eines Xtream-Senders: /live/{benutzer}/{passwort}/{id}.ts */
private val LIVE_TS_ID = Regex("""/live/[^/]+/[^/]+/(\d+)\.ts$""")

/**
 * So lange darf der Dispatcharr-Strom stillstehen. Dispatcharr gibt weiter, was es vom Anbieter bekommt,
 * und das sind HLS-Stücke von ~10 s auf einmal - dazwischen kommen bis zu ~10 s keine Daten. Mit den 8 s
 * von Media3 riss der Player die Verbindung jedes Mal ab und baute sie neu auf (am 24.10.2026 alle
 * 10-13 s gemessen), mit dabei ein frischer Einstieg am Live-Rand.
 */
private const val READ_TIMEOUT_MS = 30_000
private const val CONNECT_TIMEOUT_MS = 8_000

/**
 * Zählt die Bytes, die wirklich ankommen - für "Datenfluss" in der Stream-Info. Die Schätzung des
 * Players (DefaultBandwidthMeter) taugt über Dispatcharr nicht: der Strom kommt dort absichtlich nur
 * im Sendetempo, sie zeigte deshalb eine scheinbar langsame "Leitung".
 */
@OptIn(UnstableApi::class)
class ByteCounter : TransferListener {
    private val total = AtomicLong()
    val bytes: Long get() = total.get()

    override fun onTransferInitializing(source: DataSource, dataSpec: DataSpec, isNetwork: Boolean) = Unit
    override fun onTransferStart(source: DataSource, dataSpec: DataSpec, isNetwork: Boolean) = Unit
    override fun onBytesTransferred(source: DataSource, dataSpec: DataSpec, isNetwork: Boolean, bytesTransferred: Int) {
        if (isNetwork) total.addAndGet(bytesTransferred.toLong())
    }
    override fun onTransferEnd(source: DataSource, dataSpec: DataSpec, isNetwork: Boolean) = Unit
}

/** Durchgehender .ts-Strom von Dispatcharr - siehe [DispatcharrLive]. */
@OptIn(UnstableApi::class)
fun dispatcharrMediaSource(context: Context, url: String, counter: ByteCounter? = null): MediaSource {
    val http = DefaultHttpDataSource.Factory()
        .setConnectTimeoutMs(CONNECT_TIMEOUT_MS)
        .setReadTimeoutMs(READ_TIMEOUT_MS)
        .setTransferListener(counter)
    val item = MediaItem.Builder().setUri(url).setMimeType(MimeTypes.VIDEO_MP2T).build()
    return ProgressiveMediaSource.Factory(DefaultDataSource.Factory(context, http)).createMediaSource(item)
}

/**
 * Live-Sender über Dispatcharr statt direkt beim Anbieter (Einstellung, nur mit Heimserver): Dispatcharr
 * teilt die EINE Anbieterverbindung, sobald mehrere Geräte - oder der Echo über den Tondienst -
 * DENSELBEN Sender schauen. Ein Skript auf dem Heimserver (tools/dispatcharr, alle
 * 15 min) legt dort für jede Live-Quelle des Anbieters einen eigenen, unsichtbaren Kanal mit genau
 * dieser einen Quelle an - die Qualitätswahl bleibt bei StreamHub - und schreibt die Zuordnung in den
 * Redis:
 *  - `streamhub:dispatcharr:kanaele` - Hash Anbieter-stream_id → Kanal-UUID
 *  - `streamhub:dispatcharr:stand` - `{"zeit": ms, "basis": "http://…:9191", "anzahl": …}`
 *
 * Sonst bleibt alles beim Anbieter: Senderliste, Programm, Favoriten, Verlauf und die gespeicherten
 * Adressen. Erst beim Abspielen wird die Live-Adresse umgelenkt ([urlFor], PlayerScreen.loadStream).
 * Archiv, Filme und Serien laufen weiter direkt.
 *
 * Direkt statt über Dispatcharr, wenn die Einstellung aus ist, die Zuordnung älter als [STALE_MS]
 * (Skript oder Redis tot) oder Dispatcharr gerade nicht antwortet ([markUnreachable]).
 */
object DispatcharrLive {

    @Volatile private var routes: Map<Int, String> = emptyMap()
    @Volatile private var base: String? = null
    @Volatile private var standAt = 0L
    @Volatile private var unreachableUntil = 0L
    @Volatile private var enabled = true
    private var prefs: SharedPreferences? = null

    fun init(context: Context, scope: CoroutineScope, settings: AppSettingsStore) {
        val stored = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        prefs = stored
        stored.getString(KEY_STAND, null)?.let { stand ->
            apply(stand, parseRoutes(stored.getString(KEY_ROUTES, null).orEmpty()))
        }
        scope.launch {
            settings.settings.map { it.liveViaDispatcharr }.distinctUntilChanged().collect { enabled = it }
        }
    }

    /** Wird gerade über Dispatcharr gespielt? Einstellung an, Zuordnung frisch, Dispatcharr erreichbar. */
    val isActive: Boolean
        get() {
            val now = System.currentTimeMillis()
            return enabled && base != null && routes.isNotEmpty() && now - standAt < STALE_MS && now >= unreachableUntil
        }

    /**
     * Dispatcharr-Kanal dieser Anbieter-Quelle - null, wenn sie direkt läuft. Die Zuordnung gehört zum
     * ersten Anbieter; die Nummern weiterer Anbieter (siehe ProviderIds) kommen in ihr nicht vor.
     */
    fun channelFor(streamId: Int?): String? = if (streamId != null && isActive) routes[streamId] else null

    /** Dispatcharr-Adresse für die Live-Adresse [providerUrl] des Senders [streamId] - null = direkt abspielen. */
    fun urlFor(streamId: Int?, providerUrl: String): String? {
        if (streamId == null || LIVE_TS_ID.find(providerUrl)?.groupValues?.get(1)?.toIntOrNull() != streamId) return null
        val uuid = channelFor(streamId) ?: return null
        return "${base?.trimEnd('/')}/proxy/ts/stream/$uuid"
    }

    /** Dispatcharr antwortet nicht (Container aus, Server weg): eine Weile direkt beim Anbieter. */
    fun markUnreachable() {
        unreachableUntil = System.currentTimeMillis() + UNREACHABLE_MS
    }

    /** Für die Statusseite. */
    fun statusText(): Pair<String, Boolean> {
        val now = System.currentTimeMillis()
        val time = if (standAt > 0) SimpleDateFormat("dd.MM. HH:mm", Locale.GERMANY).format(Date(standAt)) else "–"
        return when {
            !enabled -> "aus (direkt beim Anbieter)" to false
            routes.isEmpty() -> "noch keine Zuordnung (direkt beim Anbieter)" to true
            now - standAt >= STALE_MS -> "Zuordnung veraltet, Stand $time (direkt beim Anbieter)" to true
            now < unreachableUntil -> "nicht erreichbar (gerade direkt beim Anbieter)" to true
            else -> "an · ${routes.size} Sender · Stand $time" to false
        }
    }

    /**
     * Im Geräteabgleich (SyncRepository): Zuordnung neu lesen, wenn das Skript einen neuen Stand
     * geschrieben hat. Der Hash hat ~2000 Einträge (~100 KB), gelesen wird er nur bei neuem Stand.
     */
    fun refresh(redis: RedisClient) {
        val stand = redis.get(KEY_STAND_REDIS) ?: return
        if (standTime(stand) == standAt && routes.isNotEmpty()) return
        val fresh = redis.hgetAll(KEY_ROUTES_REDIS).mapNotNull { (id, uuid) -> id.toIntOrNull()?.let { it to uuid } }.toMap()
        if (fresh.isEmpty()) return
        apply(stand, fresh)
        prefs?.edit()
            ?.putString(KEY_STAND, stand)
            ?.putString(KEY_ROUTES, fresh.entries.joinToString("\n") { "${it.key} ${it.value}" })
            ?.apply()
    }

    private fun apply(stand: String, fresh: Map<Int, String>) {
        val json = runCatching { Json.parseToJsonElement(stand) as JsonObject }.getOrNull() ?: return
        val basis = json["basis"]?.jsonPrimitive?.contentOrNull ?: return
        if (fresh.isEmpty()) return
        routes = fresh
        base = basis
        standAt = json["zeit"]?.jsonPrimitive?.longOrNull ?: 0L
    }

    private fun standTime(stand: String): Long =
        runCatching { (Json.parseToJsonElement(stand) as JsonObject)["zeit"]?.jsonPrimitive?.longOrNull }.getOrNull() ?: 0L

    private fun parseRoutes(text: String): Map<Int, String> =
        text.lineSequence().mapNotNull { line ->
            val parts = line.split(' ')
            if (parts.size == 2) parts[0].toIntOrNull()?.let { it to parts[1] } else null
        }.toMap()

    private const val PREFS = "dispatcharr_live"
    private const val KEY_STAND = "stand"
    private const val KEY_ROUTES = "kanaele"
    private const val KEY_STAND_REDIS = "streamhub:dispatcharr:stand"
    private const val KEY_ROUTES_REDIS = "streamhub:dispatcharr:kanaele"

    /** Das Skript schreibt alle 15 min - ist der Stand älter, läuft dort etwas nicht. */
    private const val STALE_MS = 2 * 60 * 60 * 1000L

    /** So lange nach einem Verbindungsfehler direkt beim Anbieter. */
    private const val UNREACHABLE_MS = 2 * 60 * 1000L
}
