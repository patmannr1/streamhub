package tv.streamhub.core.epg

import android.content.Context
import android.util.Log
import tv.streamhub.core.database.EpgDao
import tv.streamhub.core.database.EpgProgramEntity
import tv.streamhub.core.database.LiveChannelEntity
import tv.streamhub.core.database.LiveTvDao
import tv.streamhub.core.diagnostics.MemoryGuard
import tv.streamhub.core.network.NetworkModule
import tv.streamhub.core.provider.ProviderIds
import tv.streamhub.core.provider.TvProvider
import tv.streamhub.core.security.XtreamCredentials
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Request
import java.io.BufferedInputStream
import java.io.FilterInputStream
import java.io.IOException
import java.io.InputStream
import java.util.concurrent.TimeUnit
import java.util.zip.GZIPInputStream

sealed interface EpgImportState {
    data object Never : EpgImportState
    data class Running(val programmes: Int) : EpgImportState
    data class Done(val finishedAt: Long, val programmes: Int) : EpgImportState
    data class Failed(val message: String, val lastSuccessAt: Long) : EpgImportState
}

/**
 * Lädt das komplette Programm der Anbieter (`xmltv.php`) und legt es in Room ab - einmal am Tag
 * statt hunderter Einzelabfragen beim Blättern. Grundlage für Programmsuche, "Heute 20:15" und
 * ein Raster, das nicht erst laden muss.
 *
 * Bei mehreren Anbietern einer nach dem anderen, jeder mit seinem eigenen Stand: fällt einer aus,
 * bleibt sein altes Programm stehen, und nur er wird beim nächsten Mal wieder versucht.
 *
 * Übernommen wird nur, was zu einem Sender der Senderliste gehört und in das Zeitfenster
 * [PAST_KEEP_MS] … [FUTURE_KEEP_MS] fällt.
 */
class EpgImporter(
    context: Context,
    private val epgDao: EpgDao,
    private val liveTvDao: LiveTvDao,
) {
    private val prefs = context.applicationContext.getSharedPreferences("epg_import", Context.MODE_PRIVATE)

    /** Sender mit Programm aus der zweiten Quelle (ExtraEpg) - auch für den Abgleich der Senderliste. */
    val extraMap = ExtraEpgMap(context)
    private val mutex = Mutex()

    private val _state = MutableStateFlow(savedState())
    val state: StateFlow<EpgImportState> = _state.asStateFlow()

    /** Wann zuletzt überhaupt Programm ankam, egal von welchem Anbieter. */
    fun lastSuccessAt(): Long = ProviderIds.SLOTS.maxOf(::lastSuccessAt)

    private fun lastSuccessAt(slot: Int): Long = prefs.getLong(successKey(slot), 0L)

    /** Der erste Anbieter behält den Schlüssel aus der Zeit, als es nur einen gab. */
    private fun successKey(slot: Int): String =
        if (slot == ProviderIds.FIRST_SLOT) KEY_LAST_SUCCESS else "${KEY_LAST_SUCCESS}_$slot"

    private fun isStale(provider: TvProvider): Boolean =
        System.currentTimeMillis() - lastSuccessAt(provider.slot) > STALE_AFTER_MS

    /** Muss für einen von ihnen neu geladen werden? */
    fun isStale(providers: List<TvProvider>): Boolean = providers.any { it.hasGuide && isStale(it) }

    /** Wie oft ein Platz schon geräumt wurde - daran merkt ein laufender Import, dass sein Anbieter weg ist. */
    private val removals = HashMap<Int, Int>()

    /** Der Anbieter auf [slot] ist entfernt: sein Stand gilt nicht mehr. */
    fun forget(slot: Int) {
        synchronized(removals) {
            removals[slot] = (removals[slot] ?: 0) + 1
            prefs.edit().remove(successKey(slot)).apply()
        }
        extraMap.forget(slot)
    }

    /** Eine M3U-Liste ohne Programmadresse hat nichts zu holen. */
    private val TvProvider.hasGuide: Boolean
        get() = !credentials.isPlaylist || !credentials.epgUrl.isNullOrBlank()

    private fun savedState(): EpgImportState {
        val last = lastSuccessAt()
        return if (last == 0L) EpgImportState.Never else EpgImportState.Done(last, prefs.getInt(KEY_PROGRAMMES, 0))
    }

    /**
     * [force] = auch dann, wenn der letzte Import noch frisch ist (Knopf in den Einstellungen).
     * Läuft schon einer, wartet der zweite und prüft danach erneut - zweimal hintereinander
     * dieselbe Datei zu laden, wäre sinnlos.
     */
    suspend fun import(providers: List<TvProvider>, force: Boolean = false): Result<Int> {
        val removalsBefore = synchronized(removals) { HashMap(removals) }
        return mutex.withLock { importDue(providers, force, removalsBefore) }
    }

    private suspend fun importDue(providers: List<TvProvider>, force: Boolean, removalsBefore: Map<Int, Int>): Result<Int> {
        val due = providers.filter { it.hasGuide && (force || isStale(it)) }
        if (due.isEmpty()) return Result.success(prefs.getInt(KEY_PROGRAMMES, 0))
        return withContext(Dispatchers.IO) {
            try {
                Result.success(importAll(due, removalsBefore))
            } catch (e: CancellationException) {
                // Abgebrochen (neuer Auftrag aus den Einstellungen): der alte Stand gilt weiter.
                _state.value = savedState()
                throw e
            } catch (e: Exception) {
                val message = NetworkModule.redact(e.message ?: e.javaClass.simpleName)
                Log.w(TAG, "XMLTV-Import fehlgeschlagen: ${e.javaClass.simpleName}: $message")
                _state.value = EpgImportState.Failed(message, lastSuccessAt())
                Result.failure(e)
            }
        }
    }

    private suspend fun importAll(providers: List<TvProvider>, removalsBefore: Map<Int, Int>): Int {
        val startedAt = System.currentTimeMillis()
        var failure: Exception? = null
        var failed = 0
        _state.value = EpgImportState.Running(0)
        MemoryGuard.makeRoom("Programm laden")
        for (provider in providers) {
            val slot = provider.slot
            fun removed() = synchronized(removals) { removals[slot] != removalsBefore[slot] }
            if (removed()) continue
            try {
                importProvider(provider, startedAt)
                synchronized(removals) {
                    if (!removed()) prefs.edit().putLong(successKey(slot), startedAt).apply()
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (removed()) continue
                failed++
                if (failure == null) failure = e
                val message = NetworkModule.redact(e.message ?: e.javaClass.simpleName)
                Log.w(TAG, "XMLTV von Platz $slot nicht geladen: ${e.javaClass.simpleName}: $message")
            } finally {
                // Währenddessen entfernt: was gerade noch hereinkam, gleich wieder weg.
                if (removed()) withContext(NonCancellable) { epgDao.deleteImportedBefore(slot, Long.MAX_VALUE) }
            }
        }
        if (failed == providers.size) throw failure!!

        val windowStart = startedAt - PAST_KEEP_MS
        epgDao.deleteEndedBefore(windowStart)
        // Zweite Quelle für die Sender ohne Programm - darf den Import nie scheitern lassen.
        runCatching { importExtra(startedAt, windowStart, startedAt + FUTURE_KEEP_MS) }
            .onFailure { Log.w(TAG, "Zweite Programmquelle nicht geladen: ${it.message ?: it.javaClass.simpleName}") }
        epgDao.deleteAdditionalImportedBefore(startedAt)

        val total = epgDao.count()
        prefs.edit().putInt(KEY_PROGRAMMES, total).apply()
        _state.value = EpgImportState.Done(startedAt, total)
        return total
    }

    /** Programm eines Anbieters holen und danach wegräumen, was es bei ihm nicht mehr gibt. */
    private suspend fun importProvider(provider: TvProvider, startedAt: Long) {
        val slot = provider.slot
        val credentials = provider.credentials
        // Kennungen des Anbieters - auch die von Sendern, die gerade Programm aus der zweiten Quelle
        // bekommen: liefert er dafür inzwischen selbst Sendungen, gewinnt er wieder.
        val ids = (liveTvDao.epgChannelIds().filterNot { it.startsWith(ExtraEpgSources.PREFIX) } +
            extraMap.all().values.mapNotNull { it.original }).distinct().filter { ProviderIds.slotOf(it) == slot }
        if (ids.isEmpty()) throw IOException("Die Senderliste enthält keine EPG-Kennungen")
        // Groß-/Kleinschreibung weicht zwischen Senderliste und XMLTV bei manchen Panels ab.
        val byLowercase = HashMap<String, String>(ids.size * 2)
        ids.forEach { byLowercase[ProviderIds.originalOf(it).lowercase()] = it }

        // M3U-Liste: das Programm kommt von der Adresse, die bei der Einrichtung hinterlegt wurde.
        val url = if (credentials.isPlaylist) {
            credentials.epgUrl?.trim()?.toHttpUrlOrNull() ?: throw IOException("Keine Programmadresse hinterlegt")
        } else {
            credentials.serverUrl.trim().trimEnd('/').toHttpUrlOrNull()?.newBuilder()
                ?.addPathSegment("xmltv.php")
                ?.addQueryParameter("username", credentials.username)
                ?.addQueryParameter("password", credentials.password)
                ?.build()
                ?: throw IOException("Ungültige Server-Adresse")
        }

        val loadingSince = System.currentTimeMillis()
        val before = (_state.value as? EpgImportState.Running)?.programmes ?: 0
        val windowStart = startedAt - PAST_KEEP_MS
        val windowEnd = startedAt + FUTURE_KEEP_MS
        val matched = HashSet<String>()
        val batch = ArrayList<EpgProgramEntity>(BATCH_SIZE)
        var kept = 0
        var seen: Int
        var bytes: Long
        var packed: Boolean

        client.newCall(Request.Builder().url(url).build()).execute().use { response ->
            if (!response.isSuccessful) throw IOException("Server antwortet mit ${response.code}")
            val counting = CountingInputStream(response.body!!.byteStream())
            var input: InputStream = BufferedInputStream(counting, BUFFER)
            // Manche Panels liefern die Datei gepackt aus, ohne es im Header zu sagen.
            input.mark(2)
            packed = input.read() == 0x1f && input.read() == 0x8b
            input.reset()
            if (packed) input = BufferedInputStream(GZIPInputStream(input, BUFFER), BUFFER)

            val reader = XmltvReader(input) { channel, start, stop ->
                stop > windowStart && start < windowEnd && byLowercase.containsKey(channel.lowercase())
            }
            while (true) {
                val programme = reader.next() ?: break
                val id = byLowercase[programme.channel.lowercase()] ?: continue
                matched += id
                batch += EpgProgramEntity(
                    epgChannelId = id,
                    startMillis = programme.startMillis,
                    endMillis = programme.endMillis,
                    title = programme.title,
                    subtitle = programme.subtitle,
                    description = programme.description,
                    importedAt = startedAt,
                )
                if (batch.size >= BATCH_SIZE) {
                    epgDao.insertAll(batch)
                    kept += batch.size
                    batch.clear()
                    _state.value = EpgImportState.Running(before + kept)
                }
            }
            if (batch.isNotEmpty()) {
                epgDao.insertAll(batch)
                kept += batch.size
                batch.clear()
            }
            seen = reader.seen
            bytes = counting.count
        }

        // Eine leere oder abgeschnittene Datei (Wartung beim Anbieter) darf das vorhandene
        // Programm nicht wegräumen - aufgeräumt wird nur nach einem Import mit Inhalt.
        if (kept == 0) throw IOException("Die Programmdatei enthielt keine passenden Sendungen ($seen gelesen)")
        epgDao.deleteImportedBefore(slot, startedAt)
        _state.value = EpgImportState.Running(before + kept)

        val duration = System.currentTimeMillis() - loadingSince
        Log.i(
            TAG,
            "XMLTV (Platz $slot): ${bytes / 1024} KB${if (packed) " gepackt" else ""}, $seen Sendungen gelesen, " +
                "$kept übernommen, ${matched.size}/${ids.size} Kennungen, $duration ms",
        )
    }

    /**
     * Sender, zu denen kein Anbieter Sendungen geliefert hat, bekommen ihr Programm aus den Dateien
     * von epgshare01 - zugeordnet über den Namen, gemeinsam für alle Anbieter. Die Kennung in
     * live_channels wird dafür auf "x:<Kennung dort>" gestellt (gemerkt in [extraMap], damit der
     * nächste Abgleich der Senderliste sie nicht zurücksetzt).
     */
    private suspend fun importExtra(startedAt: Long, windowStart: Long, windowEnd: Long) {
        val providerMatched = epgDao.channelIds().filterNotTo(HashSet()) { it.startsWith(ExtraEpgSources.PREFIX) }
        val previous = extraMap.all()
        fun originalOf(channel: LiveChannelEntity): String? =
            previous[channel.streamId]?.original ?: channel.epgChannelId?.takeUnless { it.startsWith(ExtraEpgSources.PREFIX) }
        val missing = liveTvDao.allChannels().filter { channel ->
            val original = originalOf(channel)
            original == null || original !in providerMatched
        }
        val byKey = missing.groupBy { ExtraEpgMatcher.key(it.name) }
        val open = byKey.keys.toMutableSet()
        val assigned = HashMap<Int, ExtraEpgMap.Entry>()
        var total = 0
        for (url in ExtraEpgSources.URLS) {
            if (open.isEmpty()) break
            val names = HashMap<String, List<String>>()
            var mapping: Map<String, String>? = null
            var wantedIds: Set<String> = emptySet()
            val counts = HashMap<String, Int>()
            val batch = ArrayList<EpgProgramEntity>(BATCH_SIZE)
            val fetched = runCatching {
                val request = Request.Builder().url(url).header("User-Agent", "StreamHub (Android TV app)").build()
                client.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) throw IOException("HTTP ${response.code}")
                    var input: InputStream = BufferedInputStream(response.body!!.byteStream(), BUFFER)
                    input.mark(2)
                    val packed = input.read() == 0x1f && input.read() == 0x8b
                    input.reset()
                    if (packed) input = BufferedInputStream(GZIPInputStream(input, BUFFER), BUFFER)
                    val reader = XmltvReader(input, onChannel = { id, n -> names[id] = n }) { channel, start, stop ->
                        if (mapping == null) {
                            val found = ExtraEpgMatcher.match(open, names)
                            mapping = found
                            wantedIds = found.values.toSet()
                        }
                        stop > windowStart && start < windowEnd && channel in wantedIds
                    }
                    while (true) {
                        val programme = reader.next() ?: break
                        counts.merge(programme.channel, 1, Int::plus)
                        batch += EpgProgramEntity(
                            epgChannelId = ExtraEpgSources.PREFIX + programme.channel,
                            startMillis = programme.startMillis,
                            endMillis = programme.endMillis,
                            title = programme.title,
                            subtitle = programme.subtitle,
                            description = programme.description,
                            importedAt = startedAt,
                        )
                        if (batch.size >= BATCH_SIZE) {
                            epgDao.insertAll(batch)
                            batch.clear()
                        }
                    }
                    if (batch.isNotEmpty()) epgDao.insertAll(batch)
                }
            }
            if (fetched.isFailure) {
                Log.w(TAG, "Zusatzquelle ${url.substringAfterLast('/')}: ${fetched.exceptionOrNull()?.message}")
                continue
            }
            // Nur Zuordnungen, für die wirklich Sendungen kamen.
            mapping.orEmpty().forEach { (key, extId) ->
                if ((counts[extId] ?: 0) == 0) return@forEach
                open -= key
                byKey[key].orEmpty().forEach { channel ->
                    assigned[channel.streamId] = ExtraEpgMap.Entry(originalOf(channel), ExtraEpgSources.PREFIX + extId)
                }
            }
            total += counts.values.sum()
            Log.i(TAG, "Zusatzquelle ${url.substringAfterLast('/')}: ${names.size} Sender, ${mapping.orEmpty().size} zugeordnet, ${counts.values.sum()} Sendungen")
        }
        // Umstellen: neue Zuordnungen setzen, weggefallene auf die Kennung des Anbieters zurück.
        assigned.forEach { (streamId, entry) -> liveTvDao.setEpgChannelId(streamId, entry.extra) }
        previous.filterKeys { it !in assigned }.forEach { (streamId, entry) -> liveTvDao.setEpgChannelId(streamId, entry.original) }
        extraMap.replace(assigned)
        Log.i(TAG, "Zweite Programmquelle: ${assigned.size} Sender, $total Sendungen")
    }

    private class CountingInputStream(input: InputStream) : FilterInputStream(input) {
        var count = 0L
            private set

        override fun read(): Int = super.read().also { if (it >= 0) count++ }

        override fun read(b: ByteArray, off: Int, len: Int): Int =
            super.read(b, off, len).also { if (it > 0) count += it }
    }

    companion object {
        private const val TAG = "EpgImport"
        private const val KEY_LAST_SUCCESS = "last_success_at"
        private const val KEY_PROGRAMMES = "programmes"
        private const val BATCH_SIZE = 1000
        private const val BUFFER = 64 * 1024

        /** Was vor drei Stunden zu Ende ging, braucht niemand mehr aus dem Vorrat. */
        const val PAST_KEEP_MS = 3 * 60 * 60 * 1000L
        const val FUTURE_KEEP_MS = 8 * 24 * 60 * 60 * 1000L

        /** Älter als das: beim nächsten App-Start neu laden. */
        const val STALE_AFTER_MS = 20 * 60 * 60 * 1000L

        // Eigener Client auf Basis des gemeinsamen: gleiche Verbindungen und Protokollierung, aber
        // mehr Geduld - die Datei kommt bei großen Anbietern in Minuten, nicht in Sekunden.
        private val client by lazy {
            NetworkModule.httpClient.newBuilder()
                .readTimeout(60, TimeUnit.SECONDS)
                .callTimeout(15, TimeUnit.MINUTES)
                .build()
        }
    }
}
