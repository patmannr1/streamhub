package tv.streamhub.feature.vod

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import tv.streamhub.core.database.VodItemEntity
import tv.streamhub.core.repository.VodDetail
import tv.streamhub.core.repository.XtreamRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

class VodDetailViewModel(
    private val repository: XtreamRepository,
    val item: VodItemEntity,
) : ViewModel() {

    /** null = lädt noch. */
    private val _detail = MutableStateFlow<VodDetail?>(null)
    val detail: StateFlow<VodDetail?> = _detail

    init {
        viewModelScope.launch {
            // Gescheitert: ohne Angaben weiter, statt für immer "Lädt Details…" zu zeigen.
            val detail = repository.fetchVodDetail(item.streamId) ?: VodDetail.EMPTY
            _detail.value = detail
            // Plakat und Angaben sofort zeigen, eine fehlende Beschreibung nachreichen.
            _detail.value = repository.withPlot(item.streamId, detail)
        }
    }

    fun buildStreamUrl(): String? = repository.buildVodStreamUrl(item.streamId, item.containerExtension)
}
