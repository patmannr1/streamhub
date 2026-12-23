package tv.streamhub.feature.series

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import tv.streamhub.core.database.SeriesEntity
import tv.streamhub.core.repository.SeriesDetail
import tv.streamhub.core.repository.SeriesUpdates
import tv.streamhub.core.repository.SeriesVersions
import tv.streamhub.core.repository.VersionList
import tv.streamhub.core.repository.XtreamRepository

/** Eine Fassung der Serie mit ihrer Beschriftung im Menü. */
data class SeriesVersionChoice(val series: SeriesEntity, val label: String)

class SeriesDetailViewModel(
    private val repository: XtreamRepository,
    private val opened: SeriesEntity,
    private val seriesUpdates: SeriesUpdates,
) : ViewModel() {

    /** Alle Fassungen, die der Anbieter von dieser Serie führt - leer, wenn es nur eine gibt. */
    private val _versions = MutableStateFlow<List<SeriesVersionChoice>>(emptyList())
    val versions: StateFlow<List<SeriesVersionChoice>> = _versions

    /** Die gezeigte Fassung: die geöffnete, oder die, in der die Serie auf diesem Gerät zuletzt lief. */
    private val _series = MutableStateFlow(opened)
    val series: StateFlow<SeriesEntity> = _series

    /** Staffeln und Angaben zu [series]; null = lädt noch. */
    private val _detail = MutableStateFlow<SeriesDetail?>(null)
    val detail: StateFlow<SeriesDetail?> = _detail

    /** Folgen, die seit dem letzten Öffnen dieser Serie dazugekommen sind ("NEU"). */
    private val _freshEpisodeIds = MutableStateFlow<Set<String>>(emptySet())
    val freshEpisodeIds: StateFlow<Set<String>> = _freshEpisodeIds

    /** Dieselben als Staffel und Folge - nach dem Wechsel der Fassung tragen sie andere Nummern. */
    private val freshCodes = HashSet<String>()

    private val allVersions = CompletableDeferred<VersionList<SeriesEntity>>()
    private val loaded = HashMap<Int, SeriesDetail>()
    private var loading: Job? = null

    init {
        viewModelScope.launch {
            val list = repository.seriesVersions(opened)
            allVersions.complete(list)
            if (list.items.size > 1) {
                label(list)
                seriesUpdates.chosenVersion(list.items)?.let { _series.value = it }
            }
            show(_series.value)
            if (list.items.size == 1) return@launch
            // Wie viele Folgen die Fassungen haben, weiß nur die Einzelabfrage - im Hintergrund, das Menü geht schon.
            loading?.join()
            for (version in list.items) {
                if (loaded[version.seriesId] == null) loaded[version.seriesId] = repository.fetchSeriesDetail(version.seriesId) ?: continue
                label(list)
            }
        }
    }

    private fun label(list: VersionList<SeriesEntity>) {
        val labels = SeriesVersions.labels(list.items, emptyMap(), list.categoryNames)
        _versions.value = list.items.map { version ->
            val count = loaded[version.seriesId]?.episodes()?.size
            val episodes = count?.let { if (it == 1) "1 Folge" else "$it Folgen" }
            SeriesVersionChoice(version, listOfNotNull(labels.getValue(version.seriesId), episodes).joinToString(" · "))
        }
    }

    private fun show(version: SeriesEntity) {
        loading?.cancel()
        _series.value = version
        _detail.value = loaded[version.seriesId]
        loading = viewModelScope.launch {
            val id = version.seriesId
            // Gescheitert: ohne Folgen weiter, statt für immer "Lädt Staffeln…" zu zeigen.
            val detail = loaded[id] ?: repository.fetchSeriesDetail(id) ?: SeriesDetail(emptyMap())
            if (detail.episodesBySeason.isNotEmpty()) loaded[id] = detail
            val ownFresh = seriesUpdates.openSeries(id, detail, allVersions.await().items.map { it.seriesId })
            detail.episodes().filter { it.episodeId in ownFresh }.mapNotNullTo(freshCodes) { it.code }
            _freshEpisodeIds.value = detail.episodes().filter { it.episodeId in ownFresh || it.code in freshCodes }.mapTo(HashSet()) { it.episodeId }
            _detail.value = detail
            // Erst die Folgen zeigen, dann eine fehlende Beschreibung nachreichen.
            val described = repository.withPlot(id, detail)
            if (detail.episodesBySeason.isNotEmpty()) loaded[id] = described
            _detail.value = described
        }
    }

    /** Fassung von Hand gewählt - dabei bleibt es auf diesem Gerät. */
    fun select(version: SeriesEntity) {
        seriesUpdates.chooseVersion(version.seriesId)
        if (version.seriesId != _series.value.seriesId) show(version)
    }

    /** Eine Folge läuft: beim nächsten Mal öffnet sich die Serie wieder in dieser Fassung. */
    fun onPlayed() {
        if (_versions.value.isNotEmpty()) seriesUpdates.chooseVersion(_series.value.seriesId)
    }
}
