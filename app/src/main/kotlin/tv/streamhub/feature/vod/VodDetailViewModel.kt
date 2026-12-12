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
            _detail.value = repository.fetchVodDetail(item.streamId)
        }
    }

    fun buildStreamUrl(): String? = repository.buildVodStreamUrl(item.streamId, item.containerExtension)
}
