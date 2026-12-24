package tv.streamhub.feature.mymedia

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import tv.streamhub.core.repository.EmbyItem
import tv.streamhub.core.repository.EmbyItemDetail
import tv.streamhub.core.repository.EmbyRepository
import tv.streamhub.core.repository.SeriesPart
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

class EmbyMovieDetailViewModel(
    private val repository: EmbyRepository,
    val item: EmbyItem,
) : ViewModel() {

    /** null = lädt noch. */
    private val _detail = MutableStateFlow<EmbyItemDetail?>(null)
    val detail: StateFlow<EmbyItemDetail?> = _detail

    /** Die übrigen Filme der Reihe, zu der dieser gehört - leer, wenn es keine gibt. */
    private val _series = MutableStateFlow<List<SeriesPart<EmbyItem>>>(emptyList())
    val series: StateFlow<List<SeriesPart<EmbyItem>>> = _series

    init {
        refresh()
        viewModelScope.launch { _series.value = repository.filmSeries(item) }
    }

    /**
     * Auch beim Wiederbetreten des Screens (zurück aus dem Player): das ViewModel lebt weiter, der
     * Fortsetzen-Punkt hat sich aber gerade geändert. Das alte Detail bleibt bis zur Antwort stehen.
     */
    fun refresh() {
        viewModelScope.launch {
            repository.fetchItemDetail(item.id)?.let { _detail.value = it }
        }
    }

    fun buildPosterUrl(): String? = if (item.hasImage) repository.buildImageUrl(item.id) else null

    fun buildStreamUrl(): String? = repository.buildVideoStreamUrl(item.id)
}
