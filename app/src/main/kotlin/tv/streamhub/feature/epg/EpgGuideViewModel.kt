package tv.streamhub.feature.epg

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import tv.streamhub.core.database.LiveChannelEntity
import tv.streamhub.core.repository.NowPlayingInfo
import tv.streamhub.core.repository.XtreamRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

private const val FLUSH_BATCH_SIZE = 8
private const val LOOK_AHEAD = 10
private const val LOOK_BEHIND = 4

/**
 * Lädt die Sendungen fürs EPG-Raster viewport-basiert: nur für die gerade sichtbaren Senderzeilen
 * plus etwas Vorlauf, und jede Zeile höchstens einmal. Vorher wurden pauschal die ersten 60 Sender
 * einer Kategorie geladen - bei "Free-TV" (158 Sender) blieben 98 ohne Programmdaten, während
 * bei kleinen Kategorien unnötig viel auf einmal abgefragt wurde.
 *
 * Abfederungen für die Anbieter-API bleiben: maximal 6 gleichzeitige Abrufe, und Ergebnisse laufen
 * gebündelt (alle [FLUSH_BATCH_SIZE]) in die Anzeige ein statt einzeln - jede Änderung zeichnet
 * das Raster neu, was auf TV-Hardware bei vielen Einzel-Updates spürbar ruckelt.
 *
 * Sender mit Archiv bekommen die volle EPG-Tabelle statt der kurzen Vorschau: nur sie enthält die
 * Vergangenheit, und mit ihr lässt sich das Raster tageweise zurückblättern, ohne nachzuladen.
 */
class EpgGuideViewModel(
    private val repository: XtreamRepository,
    val channels: List<LiveChannelEntity>,
) : ViewModel() {

    /**
     * streamId → Archivquelle: der Sender selbst oder derselbe Sender aus einer anderen Kategorie
     * (siehe XtreamRepository.archiveSourceFor). null = noch nicht ermittelt - davon hängt ab, wo
     * das Raster beginnt, der Screen wartet deshalb darauf.
     */
    private val _archiveSources = MutableStateFlow<Map<Int, LiveChannelEntity>?>(null)
    val archiveSources: StateFlow<Map<Int, LiveChannelEntity>?> = _archiveSources

    /** Größte Archiv-Reichweite der Kategorie in Tagen; 0 = kein Archiv, das Raster beginnt dann beim Jetzt. */
    val archiveDays: Int
        get() = _archiveSources.value.orEmpty().values.maxOfOrNull { it.archiveDays.coerceAtLeast(1) } ?: 0

    init {
        viewModelScope.launch { _archiveSources.value = repository.archiveSourcesFor(channels) }
    }

    private val _programsByChannel = MutableStateFlow<Map<Int, List<NowPlayingInfo>>>(emptyMap())
    val programsByChannel: StateFlow<Map<Int, List<NowPlayingInfo>>> = _programsByChannel

    /**
     * 0 = heute, 1 = gestern, … Liegt hier statt im Screen, damit man nach einer aus dem Raster
     * gestarteten Archiv-Sendung wieder am selben Tag landet.
     */
    private val _selectedDay = MutableStateFlow(0)
    val selectedDay: StateFlow<Int> = _selectedDay

    /** Zuletzt fokussierte Sendung (Sender-ID, Zeitpunkt darin) - Rücksprungziel aus der Wiedergabe. */
    private var lastFocus: Pair<Int, Long>? = null

    // Nur vom Main-Thread aus verändert (ensureLoaded wird aus der Komposition heraus aufgerufen).
    private val requested = mutableSetOf<Int>()
    private val semaphore = Semaphore(6)

    /**
     * Beim Betreten des Screens: frisch geöffnet = heute und kein gemerkter Fokus; Rückkehr aus
     * einer hier gestarteten Wiedergabe = alles wie verlassen. Liefert das Fokusziel der Rückkehr.
     */
    fun startSession(restore: Boolean): Pair<Int, Long>? {
        if (!restore) {
            _selectedDay.value = 0
            lastFocus = null
        }
        return lastFocus
    }

    fun selectDay(day: Int) {
        _selectedDay.value = day.coerceIn(0, archiveDays)
    }

    fun rememberFocus(channelId: Int, time: Long) {
        lastFocus = channelId to time
    }

    /** Vom Screen bei jedem Scroll-Stopp mit dem sichtbaren Zeilenbereich aufgerufen. */
    fun ensureLoaded(firstVisibleIndex: Int, lastVisibleIndex: Int) {
        if (channels.isEmpty()) return
        val from = (firstVisibleIndex - LOOK_BEHIND).coerceIn(0, channels.lastIndex)
        val to = (lastVisibleIndex + LOOK_AHEAD).coerceIn(0, channels.lastIndex)
        if (to < from) return
        val targets = channels.subList(from, to + 1).filter { requested.add(it.streamId) }
        if (targets.isEmpty()) return

        // Dispatchers.Default statt des viewModelScope-Standards (Main.immediate): die Antworten
        // wurden sonst auf dem UI-Thread entgegengenommen - kommen mehrere kurz hintereinander,
        // stockt spürbar die Fernbedienungs-Reaktion.
        viewModelScope.launch(Dispatchers.Default) {
            val jobs = targets.map { channel ->
                async {
                    semaphore.withPermit { channel.streamId to load(channel) }
                }
            }
            val pending = mutableMapOf<Int, List<NowPlayingInfo>>()
            jobs.forEachIndexed { index, job ->
                val (streamId, programs) = job.await()
                pending[streamId] = programs
                if (pending.size >= FLUSH_BATCH_SIZE || index == jobs.lastIndex) {
                    val batch = pending.toMap()
                    _programsByChannel.update { it + batch }
                    pending.clear()
                }
            }
        }
    }

    /**
     * Archiv-Sender: volle Tabelle - von der Archivquelle, die kann ein Zwilling aus einer anderen
     * Kategorie sein. Kennt das Panel die Tabelle nicht, wenigstens die kurze Vorschau.
     */
    private suspend fun load(channel: LiveChannelEntity): List<NowPlayingInfo> {
        val source = _archiveSources.filterNotNull().first()[channel.streamId]
        if (source != null) {
            val table = repository.fetchEpgTable(source.streamId)
            if (table.isNotEmpty()) return table
        }
        return repository.fetchEpgPrograms(channel.streamId, limit = 8)
    }

    fun buildStreamUrl(streamId: Int): String? = repository.buildStreamUrl(streamId)
}
