package tv.streamhub.feature.series

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import tv.streamhub.core.database.SeriesEntity
import tv.streamhub.core.repository.SeriesDetail
import tv.streamhub.core.repository.SeriesUpdates
import tv.streamhub.core.repository.SeriesEpisodeInfo
import tv.streamhub.core.repository.XtreamRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

class SeriesDetailViewModel(
    private val repository: XtreamRepository,
    val series: SeriesEntity,
    private val seriesUpdates: SeriesUpdates,
) : ViewModel() {

    /** null = lädt noch. */
    private val _detail = MutableStateFlow<SeriesDetail?>(null)
    val detail: StateFlow<SeriesDetail?> = _detail

    /** Folgen, die seit dem letzten Öffnen dieser Serie dazugekommen sind ("NEU"). */
    private val _freshEpisodeIds = MutableStateFlow<Set<String>>(emptySet())
    val freshEpisodeIds: StateFlow<Set<String>> = _freshEpisodeIds

    init {
        viewModelScope.launch {
            val detail = repository.fetchSeriesDetail(series.seriesId)
            if (detail != null) _freshEpisodeIds.value = seriesUpdates.openSeries(series.seriesId, detail)
            _detail.value = detail
            // Erst die Folgen zeigen, dann eine fehlende Beschreibung nachreichen.
            if (detail != null) _detail.value = repository.withPlot(series.seriesId, detail)
        }
    }

    fun buildEpisodeUrl(episode: SeriesEpisodeInfo): String? =
        repository.buildEpisodeStreamUrl(episode.episodeId, episode.containerExtension)
}
