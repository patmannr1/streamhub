package tv.streamhub.core.diagnostics

import android.content.Context
import android.os.Build
import android.util.Log
import tv.streamhub.core.sync.RedisClient
import tv.streamhub.core.sync.SyncSettingsStore
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.ConcurrentLinkedQueue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

/**
 * Fehlerprotokoll im Redis - damit sich Störungen auch Stunden später nachlesen lassen. Der logcat-
 * Puffer der Shield reicht nur ~3 Minuten (adbd schreibt jede Sekunde), und an die Geräte kommt man
 * nur per Tunnel heran.
 *
 * Liste `streamhub:protokoll:{gerät}` (neueste vorn, höchstens [MAX_ENTRIES]), je Eintrag ein JSON mit
 * Zeit, Art, Text und App-Version. Ohne Zugangsdaten: Adressen werden vor dem Schreiben gekürzt.
 * Abstürze landen zuerst in einer Datei (der Prozess stirbt, bevor das Netz fertig wäre) und gehen
 * beim nächsten Start hinaus.
 *
 * Dasselbe steht zusätzlich auf dem Gerät ([LocalLog]): daraus entsteht der Fehlerbericht, und ohne
 * Heimserver ist es das einzige Protokoll.
 *
 * Lesen am Server: `redis-cli LRANGE streamhub:protokoll:<raum> 0 50`
 */
object EventLog {
    private const val TAG = "StreamHubLog"
    private const val MAX_ENTRIES = 500
    private const val FLUSH_DELAY_MS = 3_000L
    private const val CRASH_FILE = "absturz.txt"
    private const val LAST_CRASH_FILE = "letzter-absturz.txt"
    private const val LOCAL_FILE = "protokoll.jsonl"
    /** Ab dieser Länge kommt jede Wiedergabe als Zeile ins Protokoll (kürzere nur mit Auffälligkeiten). */
    private const val RECEPTION_LOG_MIN_S = 120L
    private const val RECEPTION_KEEP_S = 9 * 24 * 60 * 60
    private const val RECEPTION_EVENTS_KEY = "streamhub:empfang:ereignisse"
    private const val RECEPTION_EVENTS_MAX = 300

    private val pending = ConcurrentLinkedQueue<String>()
    /** Empfangsereignisse (gepuffert, neu verbunden) - gehen sofort raus, die StreamHub-Brücke warnt danach. */
    private val pendingEvents = ConcurrentLinkedQueue<ReceptionEvent>()

    private class ReceptionEvent(val time: Long, val kind: String, val seconds: Double, val title: String)
    private var scope: CoroutineScope? = null
    private var settings: SyncSettingsStore? = null
    private var room: suspend () -> String = { "unbekannt" }
    private var version = ""
    private lateinit var crashFile: File
    private lateinit var lastCrashFile: File
    private var local: LocalLog? = null
    /** Eine Zeile nach der anderen, in der Reihenfolge des Aufrufs. */
    @OptIn(ExperimentalCoroutinesApi::class)
    private val localWriter = Dispatchers.IO.limitedParallelism(1)
    @Volatile private var flushScheduled = false

    fun init(context: Context, scope: CoroutineScope, settings: SyncSettingsStore, version: String, room: suspend () -> String) {
        this.scope = scope
        this.settings = settings
        this.version = version
        this.room = room
        crashFile = File(context.filesDir, CRASH_FILE)
        lastCrashFile = File(context.filesDir, LAST_CRASH_FILE)
        local = LocalLog(File(context.filesDir, LOCAL_FILE))
        installCrashHandler()
        // Absturz vom letzten Mal nachreichen.
        if (crashFile.exists()) {
            runCatching { crashFile.readText() }.getOrNull()?.takeIf { it.isNotBlank() }?.let { enqueue("absturz", it) }
            // Für den Fehlerbericht aufheben (renameTo behält den Zeitpunkt des Absturzes).
            lastCrashFile.delete()
            if (!crashFile.renameTo(lastCrashFile)) crashFile.delete()
        }
        log("start", "StreamHub $version auf ${Build.MODEL} (Android ${Build.VERSION.RELEASE})")
    }

    /** Eintrag schreiben; [kind] kurz und gleichbleibend ("wiedergabe", "bildrate", "absturz" …). */
    fun log(kind: String, text: String) {
        Log.i(TAG, "$kind: $text")
        enqueue(kind, text)
    }

    private fun enqueue(kind: String, text: String) {
        val entry = buildJsonObject {
            put("zeit", SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.GERMANY).format(Date()))
            put("art", kind)
            put("text", redact(text).take(4000))
            put("version", version)
        }.toString()
        local?.let { log -> scope?.launch(localWriter) { log.add(entry) } }
        pending.add(entry)
        scheduleFlush()
    }

    private fun scheduleFlush() {
        val scope = scope ?: return
        if (flushScheduled) return
        flushScheduled = true
        scope.launch(Dispatchers.IO) {
            // Kurz sammeln: ein Fehler kommt selten allein.
            delay(FLUSH_DELAY_MS)
            flushScheduled = false
            flush()
        }
    }

    private suspend fun flush() {
        val store = settings ?: return
        val address = RedisClient.parseAddress(store.settings.first().address) ?: run {
            // Kein Heimserver: hier holt die Einträge nie jemand ab, sie stehen auf dem Gerät.
            pending.clear()
            pendingEvents.clear()
            return
        }
        val entries = generateSequence { pending.poll() }.toList()
        val events = generateSequence { pendingEvents.poll() }.toList()
        if (entries.isEmpty() && events.isEmpty()) return
        val room = room()
        val key = "streamhub:protokoll:$room"
        val ok = runCatching {
            RedisClient(address.first, address.second).use { redis ->
                if (entries.isNotEmpty()) {
                    entries.forEach { redis.lpush(key, it) }
                    redis.ltrim(key, 0, MAX_ENTRIES - 1)
                }
                if (events.isNotEmpty()) {
                    events.forEach { event ->
                        redis.lpush(
                            RECEPTION_EVENTS_KEY,
                            buildJsonObject {
                                put("zeit", event.time)
                                put("quelle", room)
                                put("art", event.kind)
                                put("wert", Math.round(event.seconds * 10) / 10.0)
                                put("titel", event.title)
                            }.toString(),
                        )
                    }
                    redis.ltrim(RECEPTION_EVENTS_KEY, 0, RECEPTION_EVENTS_MAX - 1)
                }
            }
        }.isSuccess
        // Redis gerade nicht erreichbar: aufheben und beim nächsten Eintrag mitschicken.
        if (!ok) {
            entries.forEach(pending::add)
            events.forEach(pendingEvents::add)
        }
    }

    /**
     * Sofort melden, dass dieser Player gepuffert hat ("gepuffert", Dauer), in der ersten Minute nach dem
     * Umschalten kurz anhielt ("anlauf", Dauer - zählt nicht für die Warnung) oder neu verbinden musste
     * ("neuverbindung"): `streamhub:empfang:ereignisse` - dieselbe Liste, in die das Abrufskript die
     * Anbieterseite schreibt. Die StreamHub-Brücke warnt daraus per Push, wenn es auffällig oft hakt.
     */
    fun receptionEvent(kind: String, seconds: Double, title: String) {
        pendingEvents.add(ReceptionEvent(System.currentTimeMillis(), kind, seconds, title))
        scheduleFlush()
    }

    /**
     * Empfang einer Wiedergabe (beim Schließen des Players): eine Zeile ins Protokoll und die Tageszähler
     * `streamhub:empfang:{gerät}:{JJJJ-MM-TT}` (Sekunden, gepuffert, puffer_ms, neuverbindungen, bilder;
     * 9 Tage). Die Gegenseite beim Anbieter misst das Abrufskript in Dispatcharr (tools/dispatcharr/hls.py).
     * Kurze Wiedergaben ohne Auffälligkeiten (Zappen) zählen nur in der Tagessumme.
     */
    fun reception(title: String, seconds: Long, stalls: Int, stallMs: Long, reconnects: Int, droppedFrames: Int, source: String) {
        if (seconds <= 0) return
        if (seconds >= RECEPTION_LOG_MIN_S || stalls > 0 || reconnects > 0) {
            val parts = listOf(
                "${(seconds + 30) / 60} min",
                if (stalls == 0) "nicht gepuffert" else "$stalls× gepuffert (${"%.1f".format(Locale.GERMANY, stallMs / 1000f)} s)",
                "$reconnects Neuverbindung" + if (reconnects == 1) "" else "en",
                "$droppedFrames verlorene Bilder",
                source,
            )
            log("empfang", "„$title“: ${parts.joinToString(", ")}")
        }
        val scope = scope ?: return
        scope.launch(Dispatchers.IO) {
            val address = settings?.settings?.first()?.address?.let(RedisClient::parseAddress) ?: return@launch
            val key = "streamhub:empfang:${room()}:${today()}"
            runCatching {
                RedisClient(address.first, address.second).use { redis ->
                    redis.hincrBy(key, "sekunden", seconds)
                    if (stalls > 0) redis.hincrBy(key, "gepuffert", stalls.toLong())
                    if (stallMs > 0) redis.hincrBy(key, "puffer_ms", stallMs)
                    if (reconnects > 0) redis.hincrBy(key, "neuverbindungen", reconnects.toLong())
                    if (droppedFrames > 0) redis.hincrBy(key, "bilder", droppedFrames.toLong())
                    redis.expire(key, RECEPTION_KEEP_S)
                }
            }
        }
    }

    /** Ein Hash aus dem Redis (Messwerte); leer bei Redis-Problemen. */
    suspend fun readHash(key: String): Map<String, String> {
        val address = settings?.settings?.first()?.address?.let(RedisClient::parseAddress) ?: return emptyMap()
        return kotlinx.coroutines.withContext(Dispatchers.IO) {
            runCatching { RedisClient(address.first, address.second).use { it.hgetAll(key) } }.getOrNull()
        }.orEmpty()
    }

    /** Alle Empfangs-Tageszähler von heute: Gerät ("anbieter", "wohnzimmer" …) → Werte. */
    suspend fun receptionToday(): Map<String, Map<String, String>> {
        val address = settings?.settings?.first()?.address?.let(RedisClient::parseAddress) ?: return emptyMap()
        val day = today()
        return kotlinx.coroutines.withContext(Dispatchers.IO) {
            runCatching {
                RedisClient(address.first, address.second).use { redis ->
                    redis.keys("streamhub:empfang:*:$day").associate { key ->
                        key.removePrefix("streamhub:empfang:").removeSuffix(":$day") to redis.hgetAll(key)
                    }
                }
            }.getOrNull()
        }.orEmpty()
    }

    private fun today(): String = SimpleDateFormat("yyyy-MM-dd", Locale.GERMANY).format(Date())

    /** Die letzten [count] Einträge dieses Geräts, neueste zuerst, als (Zeit, Art, Text). */
    suspend fun recent(count: Int): List<Triple<String, String, String>> {
        val store = settings ?: return emptyList()
        val address = RedisClient.parseAddress(store.settings.first().address) ?: return recentLocal(count)
        val key = "streamhub:protokoll:${room()}"
        val raw = kotlinx.coroutines.withContext(Dispatchers.IO) {
            runCatching { RedisClient(address.first, address.second).use { it.lrange(key, 0, count - 1) } }.getOrNull()
        }
        return raw?.mapNotNull(::parseEntry) ?: recentLocal(count)
    }

    /** Wie [recent], aber immer aus dem Protokoll auf dem Gerät. */
    suspend fun recentLocal(count: Int): List<Triple<String, String, String>> =
        kotlinx.coroutines.withContext(localWriter) { local?.recent(count).orEmpty() }.mapNotNull(::parseEntry)

    private fun parseEntry(entry: String): Triple<String, String, String>? {
        val json = runCatching { Json.parseToJsonElement(entry).jsonObject }.getOrNull() ?: return null
        fun field(name: String) = json[name]?.jsonPrimitive?.contentOrNull.orEmpty()
        return Triple(field("zeit"), field("art"), field("text"))
    }

    /** Der letzte Absturz dieses Geräts - bleibt stehen, bis der nächste ihn ablöst. */
    suspend fun lastCrash(): LastCrash? = kotlinx.coroutines.withContext(Dispatchers.IO) {
        runCatching {
            lastCrashFile.takeIf { it.exists() }?.let { LastCrash(it.lastModified(), it.readText()) }
        }.getOrNull()
    }

    private fun installCrashHandler() {
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            // Bei vollem Speicher ginge sonst nicht einmal das Schreiben des Berichts.
            val memory = runCatching { MemoryGuard.describe() }.getOrDefault("")
            if (error is OutOfMemoryError) MemoryGuard.releaseImages()
            runCatching {
                val trace = Log.getStackTraceString(error).lineSequence().take(40).joinToString("\n")
                crashFile.writeText("StreamHub $version, Thread ${thread.name}, Speicher: $memory: $trace")
            }
            // Ohne Fehlerstelle: wenigstens festhalten, woran die App gerade arbeitete.
            if (error is OutOfMemoryError && error.stackTrace.isEmpty()) runCatching { crashFile.appendText(runningWork()) }
            previous?.uncaughtException(thread, error)
        }
    }

    /** Je Thread die obersten eigenen Aufrufe. */
    private fun runningWork(): String = Thread.getAllStackTraces().entries
        .mapNotNull { (thread, frames) ->
            frames.filter { it.className.startsWith("tv.streamhub.") && !it.className.startsWith(EventLog::class.java.name) }
                .take(3)
                .takeIf { it.isNotEmpty() }
                ?.joinToString(" < ", prefix = "${thread.name}: ")
        }
        .take(8)
        .joinToString("\n", prefix = "\n")

    private val CREDENTIALS_IN_PATH = Regex("""/(live|movie|series|timeshift)/[^/\s]+/[^/\s]+/""")
    private val TOKENS = Regex("""((?:api_key|apikey|password|username|X-Emby-Token)=)[^&\s]+""", RegexOption.IGNORE_CASE)

    /** Zugangsdaten aus Adressen entfernen - der Redis hat kein Passwort. */
    fun redact(text: String): String = text
        .replace(CREDENTIALS_IN_PATH) { "/${it.groupValues[1]}/***/***/" }
        .replace(TOKENS) { "${it.groupValues[1]}***" }
}
