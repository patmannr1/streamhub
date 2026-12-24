package tv.streamhub.feature.vod

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import tv.streamhub.core.database.VodItemEntity
import tv.streamhub.core.repository.FilmVersions
import tv.streamhub.core.repository.SeriesPart
import tv.streamhub.core.repository.VodDetail
import tv.streamhub.core.repository.WatchHistoryRepository
import tv.streamhub.core.repository.XtreamRepository
import tv.streamhub.core.repository.vodWatchKey
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** Eine Fassung des Films mit ihrer Beschriftung im Menü. */
data class VersionChoice(val item: VodItemEntity, val label: String)

class VodDetailViewModel(
    private val repository: XtreamRepository,
    private val history: WatchHistoryRepository,
    val item: VodItemEntity,
) : ViewModel() {

    /** null = lädt noch. */
    private val _detail = MutableStateFlow<VodDetail?>(null)
    val detail: StateFlow<VodDetail?> = _detail

    /** Alle Fassungen, die der Anbieter von diesem Film führt - leer, wenn es nur eine gibt. */
    private val _versions = MutableStateFlow<List<VersionChoice>>(emptyList())
    val versions: StateFlow<List<VersionChoice>> = _versions

    /** Was "Abspielen" abspielt: der geöffnete Eintrag, die zuletzt angefangene oder die gewählte Fassung. */
    private val _selected = MutableStateFlow(item)
    val selected: StateFlow<VodItemEntity> = _selected
    private var chosenByHand = false

    /** Die übrigen Filme der Reihe, zu der dieser gehört - leer, wenn es keine gibt. */
    private val _series = MutableStateFlow<List<SeriesPart<VodItemEntity>>>(emptyList())
    val series: StateFlow<List<SeriesPart<VodItemEntity>>> = _series

    /** Fortsetzen-Punkt aus dem Verlauf, für alle Fassungen gemeinsam; 0 = von vorn. */
    private val _resumePositionMs = MutableStateFlow(0L)
    val resumePositionMs: StateFlow<Long> = _resumePositionMs

    private val allVersions: Deferred<List<VodItemEntity>> = viewModelScope.async {
        val list = repository.filmVersions(item)
        if (list.items.size > 1) {
            _versions.value = choices(list.items, emptyMap(), list.categoryNames)
            // Was die Fassungen unterscheidet, weiß nur die Einzelabfrage - im Hintergrund, das Menü geht schon.
            viewModelScope.launch {
                val qualities = HashMap<Int, String?>()
                for (version in list.items) {
                    qualities[version.streamId] = repository.fetchVodDetail(version.streamId)?.quality ?: continue
                    _versions.value = choices(list.items, qualities, list.categoryNames)
                }
            }
        }
        list.items
    }

    private fun choices(items: List<VodItemEntity>, qualities: Map<Int, String?>, categoryNames: Map<String, String>): List<VersionChoice> {
        val labels = FilmVersions.labels(items, qualities, categoryNames)
        return items.map { VersionChoice(it, labels.getValue(it.streamId)) }
    }

    init {
        viewModelScope.launch {
            // Gescheitert: ohne Angaben weiter, statt für immer "Lädt Details…" zu zeigen.
            val detail = repository.fetchVodDetail(item.streamId) ?: VodDetail.EMPTY
            _detail.value = detail
            // Plakat und Angaben sofort zeigen, eine fehlende Beschreibung nachreichen.
            _detail.value = repository.withPlot(item.streamId, detail)
        }
        viewModelScope.launch { _series.value = repository.filmSeries(item) }
    }

    /**
     * Bei jedem Erscheinen der Seite. Kurze Wartezeit, weil der Player seinen letzten Stand beim
     * Verlassen asynchron schreibt und die Seite sofort danach wieder erscheint.
     */
    suspend fun refreshResume() {
        delay(300)
        val versions = allVersions.await()
        val started = history.startedVersion(versions.map { it.streamId })
        _resumePositionMs.value = started?.positionMs ?: 0L
        // Weiter geht es in der angefangenen Fassung - es sei denn, man hat hier gerade eine andere gewählt.
        if (!chosenByHand) versions.firstOrNull { vodWatchKey(it.streamId) == started?.contentKey }?.let { version -> _selected.update { version } }
    }

    fun select(version: VodItemEntity) {
        chosenByHand = true
        _selected.value = version
    }

    fun buildStreamUrl(version: VodItemEntity): String? = repository.buildVodStreamUrl(version.streamId, version.containerExtension)
}
