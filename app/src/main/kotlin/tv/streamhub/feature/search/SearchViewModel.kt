package tv.streamhub.feature.search

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import tv.streamhub.core.database.LiveChannelEntity
import tv.streamhub.core.database.SeriesEntity
import tv.streamhub.core.database.VodItemEntity
import tv.streamhub.core.repository.EmbyItem
import tv.streamhub.core.repository.EmbyRepository
import tv.streamhub.core.repository.ProgramOnChannel
import tv.streamhub.core.repository.XtreamRepository
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.stateIn

data class SearchResults(
    val live: List<LiveChannelEntity> = emptyList(),
    val vod: List<VodItemEntity> = emptyList(),
    val series: List<SeriesEntity> = emptyList(),
    val emby: List<EmbyItem> = emptyList(),
    /** Sendungen aus dem vorgeladenen Programm ("Wann läuft …?"). */
    val programs: List<ProgramOnChannel> = emptyList(),
) {
    val isEmpty: Boolean
        get() = live.isEmpty() && vod.isEmpty() && series.isEmpty() && emby.isEmpty() && programs.isEmpty()
}

class SearchViewModel(
    private val xtreamRepository: XtreamRepository,
    private val embyRepository: EmbyRepository,
    context: Context,
) : ViewModel() {

    /** Namen der Anbieter je Platz - leer, solange es nur einen gibt. */
    val providerLabels: StateFlow<Map<Int, String>> = xtreamRepository.observeProviderLabels()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyMap())

    private val _query = MutableStateFlow("")
    val query: StateFlow<String> = _query

    /** Zuletzt gesuchte Begriffe, neueste zuerst (pro Gerät) - weniger Tippen auf der Bildschirmtastatur. */
    private val historyPrefs = context.applicationContext.getSharedPreferences("search_history", Context.MODE_PRIVATE)
    private val _history = MutableStateFlow(loadHistory())
    val history: StateFlow<List<String>> = _history

    private fun loadHistory(): List<String> =
        historyPrefs.getString(KEY_HISTORY, null).orEmpty().split('\n').filter { it.isNotBlank() }

    /** Begriff merken - wenn er Treffer hatte; doppelte (auch in anderer Schreibweise) rücken nach vorn. */
    fun remember(text: String) {
        val query = text.trim()
        if (query.length < 2 || results.value.isEmpty) return
        val updated = (listOf(query) + _history.value.filterNot { it.equals(query, ignoreCase = true) }).take(MAX_HISTORY)
        _history.value = updated
        historyPrefs.edit().putString(KEY_HISTORY, updated.joinToString("\n")).apply()
    }

    fun clearHistory() {
        _history.value = emptyList()
        historyPrefs.edit().remove(KEY_HISTORY).apply()
    }

    private companion object {
        const val KEY_HISTORY = "queries"
        const val MAX_HISTORY = 10
    }

    @OptIn(ExperimentalCoroutinesApi::class, FlowPreview::class)
    val results: StateFlow<SearchResults> = _query
        .debounce(400)
        .distinctUntilChanged()
        .mapLatest { q ->
            if (q.isBlank()) {
                SearchResults()
            } else {
                coroutineScope {
                    val live = async { xtreamRepository.searchChannels(q) }
                    val vod = async { xtreamRepository.searchVod(q) }
                    val series = async { xtreamRepository.searchSeries(q) }
                    val emby = async { embyRepository.search(q) }
                    val programs = async { xtreamRepository.searchPrograms(q) }
                    SearchResults(live.await(), vod.await(), series.await(), emby.await(), programs.await())
                }
            }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), SearchResults())

    fun onQueryChange(text: String) {
        _query.value = text
    }

    fun buildEmbyImageUrl(itemId: String): String? = embyRepository.buildImageUrl(itemId)
}
