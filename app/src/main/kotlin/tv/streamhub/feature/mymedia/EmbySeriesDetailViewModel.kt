package tv.streamhub.feature.mymedia

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import tv.streamhub.core.repository.EmbyItem
import tv.streamhub.core.repository.EmbyItemDetail
import tv.streamhub.core.repository.EmbyRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

/**
 * Eigene, schlanke Kopie von MyMediaViewModels Drilldown-Logik (nur pathStack/items/openContainer/
 * navigateUp, ohne Bibliotheks-Auswahl) - MyMediaViewModel ist an den Screen.MyMedia-Lebenszyklus
 * gebunden und kann nicht von hier aus wiederverwendet werden.
 */
class EmbySeriesDetailViewModel(
    private val repository: EmbyRepository,
    val series: EmbyItem,
) : ViewModel() {

    private val _detail = MutableStateFlow<EmbyItemDetail?>(null)
    val detail: StateFlow<EmbyItemDetail?> = _detail

    private val _pathStack = MutableStateFlow<List<Pair<String, String>>>(emptyList())
    val pathStack: StateFlow<List<Pair<String, String>>> = _pathStack

    private val _items = MutableStateFlow<List<EmbyItem>>(emptyList())
    val items: StateFlow<List<EmbyItem>> = _items

    private val _isLoadingItems = MutableStateFlow(false)
    val isLoadingItems: StateFlow<Boolean> = _isLoadingItems

    /** Alle Folgen in Abspielreihenfolge mit Embys Gesehen-Stand - für "Weiter mit Folge X". */
    private val _episodes = MutableStateFlow<List<EmbyItem>>(emptyList())
    val episodes: StateFlow<List<EmbyItem>> = _episodes

    init {
        viewModelScope.launch { _detail.value = repository.fetchItemDetail(series.id) }
        loadItems(series.id)
        loadEpisodes()
    }

    private fun loadEpisodes() {
        viewModelScope.launch { _episodes.value = repository.fetchEpisodes(series.id) }
    }

    fun openContainer(item: EmbyItem) {
        _pathStack.value = _pathStack.value + (item.id to item.name)
        loadItems(item.id)
    }

    fun navigateUp() {
        val stack = _pathStack.value
        if (stack.isEmpty()) return
        val newStack = stack.dropLast(1)
        _pathStack.value = newStack
        loadItems(newStack.lastOrNull()?.first ?: series.id)
    }

    private fun loadItems(parentId: String) {
        viewModelScope.launch {
            _isLoadingItems.value = true
            _items.value = repository.fetchItems(parentId)
            _isLoadingItems.value = false
        }
    }

    /** Stiller Neuabruf beim Wiederbetreten - siehe MyMediaViewModel.refresh. */
    fun refresh() {
        loadEpisodes()
        val parentId = _pathStack.value.lastOrNull()?.first ?: series.id
        viewModelScope.launch {
            val fresh = repository.fetchItems(parentId)
            if (fresh.isNotEmpty()) _items.value = fresh
        }
    }

    fun buildVideoStreamUrl(itemId: String): String? = repository.buildVideoStreamUrl(itemId)

    fun buildImageUrl(itemId: String): String? = repository.buildImageUrl(itemId)
}
