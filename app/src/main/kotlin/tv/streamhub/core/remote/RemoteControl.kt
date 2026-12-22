package tv.streamhub.core.remote

import android.net.Uri
import android.os.Build
import android.util.Log
import tv.streamhub.core.epg.EpgImporter
import tv.streamhub.core.player.DispatcharrLive
import tv.streamhub.core.provider.ProviderIds
import tv.streamhub.core.repository.NowPlayingInfo
import tv.streamhub.core.repository.XtreamRepository
import tv.streamhub.core.settings.AppSettingsStore
import tv.streamhub.core.sync.RedisClient
import tv.streamhub.core.sync.SyncSettingsStore
import java.security.MessageDigest
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

/** Was gerade abgespielt wird - für "Was läuft gerade?". */
data class RemotePlayback(
    val kind: String,
    val title: String,
    val subtitle: String?,
    val contentKey: String,
    val streamId: Int?,
    val epgChannelId: String?,
    val program: NowPlayingInfo?,
)

/** Was ein anderes Gerät gerade abspielt - aus dessen Status im Redis. */
data class OtherDevicePlayback(
    val room: String,
    /** WatchTarget.sourceType ("LIVE_CHANNEL", "VOD", "EMBY_VIDEO" …). */
    val kind: String,
    val title: String,
    val subtitle: String?,
    val contentKey: String?,
    val streamId: Int?,
    val positionMs: Long,
    /** Live über Dispatcharr: dessen Kanal (siehe DispatcharrLive) - null = direkt beim Anbieter. */
    val dispatcharrChannel: String? = null,
    /** Gerätename, den der Status selbst mitbringt (Senderweiche: "Pixel 7 Pro") - null bei StreamHub-Räumen. */
    val deviceName: String? = null,
    /** Konto beim Fernsehanbieter (TvProvider.accountKey) - null, wenn das Gerät es nicht mitteilt. */
    val account: String? = null,
) {
    val roomLabel: String get() = deviceName ?: RemoteControl.roomLabel(room)

    /** "im Wohnzimmer", "in der Küche", "auf „Pixel 7 Pro“" - für Sätze wie "… läuft gerade X". */
    val whereText: String get() = deviceName?.let { "auf „$it“" } ?: RemoteControl.inRoom(room)

    /**
     * Belegt die Verbindung zum Anbieter mit dem Konto [own] (Emby läuft über den eigenen Server). Teilt
     * das andere Gerät sein Konto nicht mit, gilt es als dasselbe - lieber einmal zu viel gefragt.
     */
    fun usesAccount(own: String?): Boolean =
        kind in RemoteControl.PROVIDER_KINDS && (account == null || own == null || account == own)

    /** Spielt dieselbe Live-Quelle über Dispatcharr wie [streamId] hier - dann teilen sich beide die Verbindung. */
    fun sharesChannelWith(streamId: Int?): Boolean =
        dispatcharrChannel != null && dispatcharrChannel == DispatcharrLive.channelFor(streamId)

    /** Kann dieses Gerät hier mitschauen (Live über Dispatcharr, Kanal hier bekannt)? */
    val canJoin: Boolean get() = kind == "LIVE_CHANNEL" && sharesChannelWith(streamId)
}

/**
 * Sprachsteuerung über Hermes. Die Befehle kommen als Link (Home Assistant öffnet ihn über die
 * Android-TV-Fernbedienung, siehe Manifest) oder als Auftrag aus dem Redis; ausgeführt werden sie in
 * MainActivity. Zurück geht alles über den Redis, den StreamHub ohnehin für den Geräteabgleich nutzt:
 *
 * - `streamhub:geraet:{raum}:quittung:{id}` - Ergebnis eines Befehls (5 min gültig), darauf wartet Hermes
 * - `streamhub:geraet:{raum}:status` - was gerade läuft, ob StreamHub im Vordergrund ist
 * - `streamhub:geraet:{raum}:auftraege` - Liste für Befehle, die das Bild nicht ändern (Erinnerungen)
 * - `streamhub:sprache:{sender,programm,stand}` - Senderliste und Programm, damit Hermes Fragen wie
 *   "Was kommt heute um 20:15?" beantworten kann, ohne den Fernseher anzufassen
 *
 * Im Redis stehen dabei nur Namen, IDs und Sendezeiten - keine Zugangsdaten.
 */
class RemoteControl(
    private val appSettingsStore: AppSettingsStore,
    private val syncSettingsStore: SyncSettingsStore,
    private val repository: XtreamRepository,
    private val epgImporter: EpgImporter,
    private val versionName: String,
    private val scope: CoroutineScope,
) {
    private val commandChannel = Channel<RemoteCommand>(Channel.UNLIMITED)
    private val pending = AtomicInteger(0)

    /** Noch nicht abgeholte Befehle - beim Kaltstart per Sprachbefehl startet die App dann nicht mit dem letzten Sender. */
    val hasPending: Boolean get() = pending.get() > 0

    fun submit(uri: Uri?): Boolean {
        val command = RemoteCommand.fromUri(uri) ?: return false
        submit(command)
        return true
    }

    fun submit(command: RemoteCommand) {
        pending.incrementAndGet()
        commandChannel.trySend(command)
    }

    suspend fun next(): RemoteCommand = commandChannel.receive().also { pending.decrementAndGet() }

    // ---------- Quittungen ----------

    fun reply(id: String?, result: RemoteResult) {
        if (id == null) return
        // Titel enden manchmal selbst mit Punkt ("planet e.") - kein doppelter beim Vorlesen.
        val text = result.text.replace(DOUBLE_DOT, ".")
        Log.i(TAG, "Befehl $id: ${if (result.ok) "ok" else "nicht ok"} - $text")
        scope.launch {
            val room = room()
            val body = buildJsonObject {
                put("ok", result.ok)
                put("text", text)
                put("zeit", System.currentTimeMillis())
            }.toString()
            redis { it.set("streamhub:geraet:$room:quittung:$id", body, QUITTUNG_TTL_S) }
        }
    }

    // ---------- Status ----------

    private data class Status(
        val foreground: Boolean = false,
        val view: String = "start",
        val playback: RemotePlayback? = null,
        val playing: Boolean? = null,
        val positionMs: Long = 0L,
        val durationMs: Long = 0L,
        val behindLiveMs: Long = 0L,
    )

    private val status = MutableStateFlow(Status())

    fun setForeground(foreground: Boolean) = status.update { it.copy(foreground = foreground) }

    fun updateView(view: String, playback: RemotePlayback?) = status.update {
        if (playback?.contentKey != it.playback?.contentKey) {
            it.copy(view = view, playback = playback, playing = null, positionMs = 0L, durationMs = 0L, behindLiveMs = 0L)
        } else {
            it.copy(view = view, playback = playback)
        }
    }

    fun updatePlayback(playing: Boolean, positionMs: Long, durationMs: Long, behindLiveMs: Long) = status.update {
        it.copy(playing = playing, positionMs = positionMs, durationMs = durationMs, behindLiveMs = behindLiveMs)
    }

    init {
        startStatusWriter()
        startHeartbeat()
    }

    /**
     * Während etwas läuft, den Status regelmäßig neu schreiben - auch wenn sich nichts ändert (Pause).
     * Am Zeitstempel erkennt das andere Gerät, ob der Eintrag noch lebt oder von einer abgestürzten
     * Sitzung übrig ist.
     */
    private fun startHeartbeat() {
        scope.launch {
            while (true) {
                delay(HEARTBEAT_MS)
                val current = status.value
                if (current.foreground && current.playback != null) writeStatus(current)
            }
        }
    }

    /** Gesammelt schreiben: beim Senderwechsel ändern sich Ansicht und Wiedergabe kurz hintereinander. */
    @OptIn(FlowPreview::class)
    private fun startStatusWriter() {
        scope.launch {
            status.debounce(STATUS_DEBOUNCE_MS).collect { writeStatus(it) }
        }
    }

    private suspend fun writeStatus(current: Status) {
        val room = room()
        val body = buildJsonObject {
            put("geraet", room)
            put("modell", Build.MODEL)
            put("version", versionName)
            put("zeit", System.currentTimeMillis())
            put("vordergrund", current.foreground)
            put("ansicht", current.view)
            current.playback?.let { playback ->
                put("art", playback.kind)
                put("titel", playback.title)
                playback.subtitle?.let { put("untertitel", it) }
                put("inhalt", playback.contentKey)
                playback.streamId?.let { put("stream", it) }
                // Die Nummern gelten nur für diesen Anbieter; andere Geräte finden ihn daran bei sich wieder.
                accountOf(playback.contentKey)?.let { put("konto", it) }
                // Live über Dispatcharr: dessen Kanal - wer denselben öffnet (anderes Gerät, Tondienst
                // für den Echo), teilt sich die eine Anbieterverbindung mit diesem Gerät.
                if (playback.kind == "LIVE_CHANNEL") DispatcharrLive.channelFor(playback.streamId)?.let { put("dispatcharr", it) }
                playback.epgChannelId?.let { put("epg", it) }
                playback.program?.let { program ->
                    put("sendung", program.title)
                    put("sendung_beginn", program.startMillis)
                    put("sendung_ende", program.endMillis)
                }
                current.playing?.let { put("spielt", it) }
                put("position_ms", current.positionMs)
                put("dauer_ms", current.durationMs)
                put("hinter_live_ms", current.behindLiveMs)
            }
        }.toString()
        redis { it.set("streamhub:geraet:$room:status", body) }
    }

    // ---------- Andere Geräte: eine Anbieterverbindung, Übergabe ----------

    /**
     * Was auf den anderen Geräten gerade läuft (nur frische Einträge, App im Vordergrund). Gelesen wird jeder
     * Gerätestatus im Redis, nicht nur die Räume: auch die Senderweiche meldet dort jedes Gerät, das über sie
     * schaut (streamhub:geraet:weiche-<ip>:status, mit Namen).
     */
    suspend fun othersPlaying(): List<OtherDevicePlayback> {
        val own = room()
        val now = System.currentTimeMillis()
        val bodies = redis(timeoutMs = PEER_TIMEOUT_MS) { r ->
            r.keys(STATUS_PATTERN)
                .mapNotNull { key -> key.removePrefix(STATUS_PREFIX).removeSuffix(STATUS_SUFFIX).takeIf { it.isNotBlank() && it != own } }
                .mapNotNull { room -> r.get("$STATUS_PREFIX$room$STATUS_SUFFIX")?.let { room to it } }
        }.orEmpty()
        return bodies.mapNotNull { (room, body) ->
            val json = runCatching { Json.parseToJsonElement(body) as JsonObject }.getOrNull() ?: return@mapNotNull null
            fun text(name: String) = json[name]?.jsonPrimitive?.contentOrNull
            val fresh = now - (text("zeit")?.toLongOrNull() ?: 0L) < PEER_FRESH_MS
            if (!fresh || text("vordergrund") != "true") return@mapNotNull null
            val kind = text("art") ?: return@mapNotNull null
            val account = text("konto")
            // Derselbe Anbieter liegt hier vielleicht auf einem anderen Platz - oder es gibt ihn hier nicht.
            val slot = if (account == null) null else repository.providers.value.firstOrNull { it.accountKey == account }?.slot
            OtherDevicePlayback(
                room = room,
                kind = kind,
                title = text("titel").orEmpty(),
                subtitle = text("untertitel"),
                contentKey = text("inhalt")?.let { key ->
                    if (account == null || ProviderIds.slotOfKey(key) == null) key else slot?.let { ProviderIds.moveKey(key, it) }
                },
                streamId = text("stream")?.toIntOrNull()?.let { id ->
                    if (account == null) id else slot?.let { ProviderIds.id(it, ProviderIds.originalOf(id)) }
                },
                positionMs = text("position_ms")?.toLongOrNull() ?: 0L,
                dispatcharrChannel = text("dispatcharr"),
                deviceName = text("name")?.takeIf { it.isNotBlank() },
                account = account,
            )
        }
    }

    /** Konto des Anbieters, von dem dieser Inhalt kommt; null = von keinem (Medienserver, Freigabe). */
    fun accountOf(contentKey: String): String? {
        val slot = ProviderIds.slotOfKey(contentKey) ?: return null
        return repository.providers.value.firstOrNull { it.slot == slot }?.accountKey
    }

    /** Das Gerät in [room] soll seine Wiedergabe beenden - es holt den Auftrag beim Abspielen alle paar Sekunden ab. */
    suspend fun handOff(room: String) {
        val body = buildJsonObject {
            put("aktion", "abgeben")
            put("an", room())
            put("zeit", System.currentTimeMillis())
        }.toString()
        redis(timeoutMs = PEER_TIMEOUT_MS) { it.rpush("streamhub:geraet:$room:auftraege", body) }
    }

    /** Warten, bis [room] nichts mehr abspielt; false = Zeit abgelaufen (Gerät antwortet nicht). */
    suspend fun awaitIdle(room: String, timeoutMs: Long = HANDOFF_TIMEOUT_MS): Boolean {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            delay(HANDOFF_POLL_MS)
            if (othersPlaying().none { it.room == room }) return true
        }
        return false
    }

    // ---------- Aufträge (Befehle, die das Bild nicht ändern) ----------

    /** Wartende Aufträge holen und wie Link-Befehle einreihen; ein kaputter Eintrag wird verworfen. */
    suspend fun pollQueue() {
        if (!enabled()) return
        val room = room()
        val entries = redis { r ->
            buildList {
                repeat(MAX_QUEUE_BATCH) {
                    val entry = r.lpop("streamhub:geraet:$room:auftraege") ?: return@buildList
                    add(entry)
                }
            }
        }.orEmpty()
        entries.forEach { entry ->
            val params = runCatching {
                Json.parseToJsonElement(entry).let { it as JsonObject }
                    .mapValues { (_, value) -> value.jsonPrimitive.contentOrNull.orEmpty() }
            }.getOrNull()
            if (params == null) {
                Log.w(TAG, "Auftrag nicht lesbar, verworfen: ${entry.take(120)}")
            } else {
                submit(RemoteCommand.fromParams(params))
            }
        }
    }

    // ---------- Export: Senderliste und Programm ----------

    private val exportMutex = Mutex()

    /**
     * Senderliste und Programm in den Redis legen, wenn sich etwas geändert hat. Die Senderliste ist
     * klein (~200 KB) und wird über ihre Prüfsumme verglichen; das Programm (~2 MB) nur, wenn dieses
     * Gerät einen neueren EPG-Stand hat als der Export - so überschreibt ein Gerät mit altem Programm
     * nicht den frischen Export des anderen.
     *
     * Läuft immer auf [Dispatchers.Default]: Aufrufer sind u. a. LaunchedEffects in der MainActivity
     * (UI-Thread), und das Gruppieren aller Sender plus das Programm-JSON dauert auf einem Fire TV
     * Stick viele Sekunden - auf dem UI-Thread hat Android die App dafür als "reagiert nicht" beendet.
     */
    suspend fun exportIfNeeded() = withContext(Dispatchers.Default) {
        exportMutex.withLock {
            if (!enabled() || !repository.isBound) return@withLock
            runCatching { export() }.onFailure { Log.w(TAG, "Export fehlgeschlagen: ${it.message}") }
        }
    }

    private suspend fun export() {
        val room = room()
        val stored = redis { it.get(KEY_STAND) }?.let { runCatching { Json.parseToJsonElement(it) as JsonObject }.getOrNull() }
        fun storedLong(name: String) = stored?.get(name)?.jsonPrimitive?.contentOrNull?.toLongOrNull() ?: 0L

        val channels = repository.voiceChannels()
        if (channels.isEmpty()) return
        val channelJson = buildString {
            append("{\"geraet\":").append(JsonPrimitive(room)).append(",\"sender\":[")
            channels.forEachIndexed { index, channel ->
                if (index > 0) append(',')
                append("{\"n\":").append(JsonPrimitive(channel.name))
                append(",\"s\":").append(channel.streamId)
                append(",\"v\":[").append(channel.variantIds.joinToString(",")).append(']')
                append(",\"e\":[").append(channel.epgIds.joinToString(",") { JsonPrimitive(it).toString() }).append(']')
                append(",\"k\":").append(JsonPrimitive(channel.category))
                append(",\"f\":").append(channel.favoriteIndex)
                append(",\"p\":").append(if (channel.preferred) 1 else 0)
                append(",\"a\":").append(channel.archiveDays)
                channel.num?.let { append(",\"nr\":").append(it) }
                append('}')
            }
            append("]}")
        }
        val channelHash = sha1(channelJson)
        val storedHash = stored?.get("sender_hash")?.jsonPrimitive?.contentOrNull
        val writeChannels = channelHash != storedHash

        val epgStand = epgImporter.lastSuccessAt()
        val writeEpg = epgStand > 0 && epgStand > storedLong("epg_stand")
        if (!writeChannels && !writeEpg) return

        val epgJson = if (writeEpg) buildEpgJson(epgStand, channels.flatMapTo(HashSet()) { it.epgIds }) else null
        val now = System.currentTimeMillis()
        val stand = buildJsonObject {
            put("geraet", room)
            put("version", versionName)
            put("sender_hash", channelHash)
            put("sender_zeit", if (writeChannels) now else storedLong("sender_zeit"))
            put("sender", channels.size)
            put("epg_stand", if (writeEpg) epgStand else storedLong("epg_stand"))
            put("epg_zeit", if (writeEpg) now else storedLong("epg_zeit"))
        }.toString()
        redis(timeoutMs = EXPORT_TIMEOUT_MS) { r ->
            if (writeChannels) r.set(KEY_SENDER, channelJson)
            if (epgJson != null) r.set(KEY_PROGRAMM, epgJson)
            r.set(KEY_STAND, stand)
        }
        Log.i(
            TAG,
            "Export: ${channels.size} Sender${if (writeChannels) " (neu)" else ""}" +
                (epgJson?.let { ", Programm ${it.length / 1024} KB" } ?: ""),
        )
    }

    /** `{"stand":…, "programm": {"ZDF.de": [[beginn_s, ende_s, "Titel", "Episodentitel"|null], …], …}}` */
    private suspend fun buildEpgJson(stand: Long, epgIds: Set<String>): String {
        val rows = repository.epgExportRows(System.currentTimeMillis() - EPG_EXPORT_PAST_MS)
        val out = StringBuilder(rows.size * 48)
        out.append("{\"stand\":").append(stand).append(",\"programm\":{")
        var currentId: String? = null
        var firstChannel = true
        var firstRow = true
        for (row in rows) {
            if (row.epgChannelId !in epgIds) continue
            if (row.epgChannelId != currentId) {
                if (currentId != null) out.append(']')
                if (!firstChannel) out.append(',')
                firstChannel = false
                out.append(JsonPrimitive(row.epgChannelId)).append(":[")
                currentId = row.epgChannelId
                firstRow = true
            }
            if (!firstRow) out.append(',')
            firstRow = false
            out.append('[').append(row.startMillis / 1000).append(',').append(row.endMillis / 1000).append(',')
            out.append(JsonPrimitive(row.title)).append(',')
            out.append(row.subtitle?.takeIf { it.isNotBlank() }?.let { JsonPrimitive(it).toString() } ?: "null").append(']')
        }
        if (currentId != null) out.append(']')
        out.append("}}")
        return out.toString()
    }

    // ---------- Hilfen ----------

    suspend fun room(): String = appSettingsStore.settings.first().room.ifBlank { defaultRoom() }

    private suspend fun enabled(): Boolean = appSettingsStore.settings.first().voiceControl

    private suspend fun <T> redis(timeoutMs: Int = RedisClient.TIMEOUT_MS, block: (RedisClient) -> T): T? {
        if (!enabled()) return null
        val (host, port) = RedisClient.parseAddress(syncSettingsStore.settings.first().address) ?: return null
        return withContext(Dispatchers.IO) {
            runCatching { RedisClient(host, port, timeoutMs).use(block) }
                .onFailure { Log.w(TAG, "Redis nicht erreichbar: ${it.message}") }
                .getOrNull()
        }
    }

    private fun sha1(text: String): String =
        MessageDigest.getInstance("SHA-1").digest(text.toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it) }

    companion object {
        private const val TAG = "RemoteControl"
        private val DOUBLE_DOT = Regex("""(?<!\.)\.\.(?!\.)""")
        private const val KEY_SENDER = "streamhub:sprache:sender"
        private const val KEY_PROGRAMM = "streamhub:sprache:programm"
        private const val KEY_STAND = "streamhub:sprache:stand"
        private const val QUITTUNG_TTL_S = 300
        private const val HEARTBEAT_MS = 60_000L

        /** Status älter als das (gut zwei Herzschläge) gilt als übrig von einer beendeten Sitzung. */
        private const val PEER_FRESH_MS = 150_000L

        /** Kurz: die Abfrage läuft vor jedem Wiedergabestart, ein toter Redis darf ihn nicht aufhalten. */
        private const val PEER_TIMEOUT_MS = 800
        private const val HANDOFF_TIMEOUT_MS = 8_000L
        private const val HANDOFF_POLL_MS = 500L

        /** Ein Übergabe-Auftrag, der länger liegt, ist überholt (das Gerät war aus). */
        const val HANDOFF_MAX_AGE_MS = 60_000L

        /** Quellen über den Anbieter - der erlaubt nur EINE gleichzeitige Verbindung. */
        val PROVIDER_KINDS = setOf("LIVE_CHANNEL", "LIVE_TIMESHIFT", "LIVE_ARCHIVE", "VOD", "SERIES_EPISODE")
        private const val STATUS_DEBOUNCE_MS = 400L
        private const val MAX_QUEUE_BATCH = 20
        private const val EXPORT_TIMEOUT_MS = 15_000

        /** Was vor einer Stunde zu Ende ging, fragt niemand mehr ab - die laufende Sendung ist dabei. */
        private const val EPG_EXPORT_PAST_MS = 60 * 60 * 1000L

        val ROOMS = listOf("wohnzimmer" to "Wohnzimmer", "kueche" to "Küche", "schlafzimmer" to "Schlafzimmer", "buero" to "Büro")

        private const val STATUS_PREFIX = "streamhub:geraet:"
        private const val STATUS_SUFFIX = ":status"
        private const val STATUS_PATTERN = "$STATUS_PREFIX*$STATUS_SUFFIX"

        /** Shield steht im Wohnzimmer, der Fire TV Stick (AFT…) in der Küche - änderbar in den Einstellungen. */
        fun defaultRoom(): String = when {
            Build.MODEL.contains("SHIELD", ignoreCase = true) -> "wohnzimmer"
            Build.MODEL.startsWith("AFT") -> "kueche"
            else -> "wohnzimmer"
        }

        fun roomLabel(room: String): String = ROOMS.firstOrNull { it.first == room }?.second ?: room

        /** "in der Küche", "im Wohnzimmer" - für Sätze wie "Läuft jetzt in der Küche". */
        fun inRoom(room: String): String = if (room == "kueche") "in der Küche" else "im ${roomLabel(room)}"
    }
}
