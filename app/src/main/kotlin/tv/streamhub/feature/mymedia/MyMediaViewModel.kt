package tv.streamhub.feature.mymedia

import tv.streamhub.feature.setup.normalizeServerUrl

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import tv.streamhub.core.repository.EmbyItem
import tv.streamhub.core.repository.EmbyLibrary
import tv.streamhub.core.repository.EmbyLoginResult
import tv.streamhub.core.repository.EmbyRepository
import tv.streamhub.core.repository.MediaFavoritesRepository
import tv.streamhub.core.security.CredentialsStore
import tv.streamhub.core.security.EmbyCredentials
import tv.streamhub.feature.common.GridPosition
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

sealed interface MyMediaUiState {
    data object Loading : MyMediaUiState
    data object NeedsSetup : MyMediaUiState
    data class Error(val message: String) : MyMediaUiState
    data object Ready : MyMediaUiState
}

class MyMediaViewModel(
    private val repository: EmbyRepository,
    private val credentialsStore: CredentialsStore,
    private val favorites: MediaFavoritesRepository,
) : ViewModel() {

    val favoriteKeys: StateFlow<Set<String>> = favorites.observeKeys()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptySet())

    fun toggleFavorite(item: EmbyItem) {
        viewModelScope.launch { favorites.toggle(MediaFavoritesRepository.forEmby(item)) }
    }

    private val _uiState = MutableStateFlow<MyMediaUiState>(MyMediaUiState.Loading)
    val uiState: StateFlow<MyMediaUiState> = _uiState

    private val _libraries = MutableStateFlow<List<EmbyLibrary>>(emptyList())
    val libraries: StateFlow<List<EmbyLibrary>> = _libraries

    private val _selectedLibraryId = MutableStateFlow<String?>(null)
    val selectedLibraryId: StateFlow<String?> = _selectedLibraryId

    /** Navigations-Pfad *innerhalb* einer Bibliothek, z. B. Serie -> Staffel -> Episoden. */
    private val _pathStack = MutableStateFlow<List<Pair<String, String>>>(emptyList())
    val pathStack: StateFlow<List<Pair<String, String>>> = _pathStack

    private val _items = MutableStateFlow<List<EmbyItem>>(emptyList())
    val items: StateFlow<List<EmbyItem>> = _items

    /** Ebene (Bibliothek oder Ordner), zu der [items] gehört - wechselt erst, wenn sie geladen ist. */
    private val _itemsParentId = MutableStateFlow<String?>(null)
    val itemsParentId: StateFlow<String?> = _itemsParentId

    /**
     * Stand des Rasters je Ebene (Schlüssel = Bibliothek/Ordner): zurück aus Detail, Player, Fotos
     * oder einem Unterordner landet auf derselben Kachel statt auf der ersten. Ein Bibliothekswechsel
     * über die Seitenleiste beginnt bewusst frisch.
     */
    val gridPositions = mutableMapOf<String, GridPosition<String>>()

    /** Beim Blättern in der Detailseite: Zurück soll auf dem zuletzt angesehenen Film landen. */
    fun moveGridFocusTo(itemId: String) {
        val parentId = _itemsParentId.value ?: return
        gridPositions[parentId] = gridPositions[parentId]?.copy(itemId = itemId) ?: GridPosition(parentId, itemId, 0, 0)
    }

    private val _isLoadingItems = MutableStateFlow(false)
    val isLoadingItems: StateFlow<Boolean> = _isLoadingItems

    init {
        viewModelScope.launch {
            val stored = credentialsStore.embyCredentials.first()
            if (stored == null) _uiState.value = MyMediaUiState.NeedsSetup
            // Noch kein Server: hier warten, bis einer eingerichtet ist - das geht auch in den Einstellungen.
            val creds = stored ?: credentialsStore.embyCredentials.filterNotNull().first()
            val setUpHere = stored == null && _uiState.value !is MyMediaUiState.NeedsSetup && _uiState.value !is MyMediaUiState.Error
            if (!setUpHere) loginAndLoadLibraries(creds.serverUrl, creds.username, creds.password, persist = false)
        }
    }

    fun submitSetup(serverUrl: String, username: String, password: String) {
        viewModelScope.launch {
            loginAndLoadLibraries(normalizeServerUrl(serverUrl), username.trim(), password, persist = true)
        }
    }

    private suspend fun loginAndLoadLibraries(
        serverUrl: String,
        username: String,
        password: String,
        persist: Boolean,
    ) {
        _uiState.value = MyMediaUiState.Loading
        when (val result = repository.login(serverUrl, username, password)) {
            is EmbyLoginResult.Success -> {
                if (persist) {
                    credentialsStore.saveEmbyCredentials(EmbyCredentials(serverUrl, username, password))
                }
                val libs = repository.fetchLibraries()
                _libraries.value = libs
                _uiState.value = MyMediaUiState.Ready
                libs.firstOrNull()?.let { selectLibrary(it.id) }
            }

            is EmbyLoginResult.Failure -> _uiState.value = MyMediaUiState.Error(result.message)
        }
    }

    fun selectLibrary(libraryId: String) {
        gridPositions.clear()
        _selectedLibraryId.value = libraryId
        _pathStack.value = emptyList()
        loadItems(libraryId)
    }

    fun openContainer(item: EmbyItem) {
        _pathStack.value = _pathStack.value + (item.id to item.name)
        loadItems(item.id)
    }

    /** index < 0 = zurück zur Bibliotheks-Wurzel. */
    fun navigateToBreadcrumb(index: Int) {
        if (index < 0) {
            _pathStack.value = emptyList()
            selectedLibraryId.value?.let { loadItems(it) }
        } else {
            val newStack = _pathStack.value.take(index + 1)
            _pathStack.value = newStack
            loadItems(newStack.last().first)
        }
    }

    /** Für den BackHandler des Screens: eine Ebene zurück, falls möglich. */
    fun navigateUp() {
        navigateToBreadcrumb(_pathStack.value.size - 2)
    }

    private fun loadItems(parentId: String) {
        viewModelScope.launch {
            _isLoadingItems.value = true
            // distinctBy: das Raster ist nach der Item-ID verschlüsselt, eine doppelte ID ließe es abstürzen.
            _items.value = repository.fetchItems(parentId).distinctBy { it.id }
            _itemsParentId.value = parentId
            _isLoadingItems.value = false
        }
    }

    /**
     * Stiller Neuabruf der aktuellen Ebene beim Wiederbetreten (zurück aus dem Player): Gesehen-
     * Haken und Fortschritt haben sich gerade geändert. Ohne Lade-Flag - die Liste bleibt stehen,
     * und bei unverändertem Inhalt löst das StateFlow nicht einmal eine Neuzeichnung aus.
     */
    fun refresh() {
        val parentId = _pathStack.value.lastOrNull()?.first ?: _selectedLibraryId.value ?: return
        viewModelScope.launch {
            val fresh = repository.fetchItems(parentId).distinctBy { it.id }
            if (fresh.isNotEmpty()) _items.value = fresh
        }
    }

    fun buildImageUrl(itemId: String): String? = repository.buildImageUrl(itemId)
    fun buildVideoStreamUrl(itemId: String): String? = repository.buildVideoStreamUrl(itemId)
    fun buildAudioStreamUrl(itemId: String): String? = repository.buildAudioStreamUrl(itemId)
}
