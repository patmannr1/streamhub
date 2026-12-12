package tv.streamhub.feature.mymedia

import androidx.lifecycle.ViewModel
import tv.streamhub.core.repository.EmbyRepository
import tv.streamhub.core.repository.PhotoRef
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update

class PhotoViewerViewModel(
    private val repository: EmbyRepository,
    val photos: List<PhotoRef>,
    startIndex: Int,
    slideshow: Boolean = false,
) : ViewModel() {

    private val _currentIndex = MutableStateFlow(startIndex)
    val currentIndex: StateFlow<Int> = _currentIndex

    private val _slideshowRunning = MutableStateFlow(slideshow)
    val slideshowRunning: StateFlow<Boolean> = _slideshowRunning

    /** Wrap-Around statt Clamping: Diashow soll am Ende nicht einfach "steckenbleiben". */
    fun next() {
        if (photos.isEmpty()) return
        _currentIndex.update { (it + 1) % photos.size }
    }

    fun previous() {
        if (photos.isEmpty()) return
        _currentIndex.update { (it - 1 + photos.size) % photos.size }
    }

    fun toggleSlideshow() {
        _slideshowRunning.update { !it }
    }

    fun buildImageUrl(itemId: String): String? = repository.buildImageUrl(itemId)
}
