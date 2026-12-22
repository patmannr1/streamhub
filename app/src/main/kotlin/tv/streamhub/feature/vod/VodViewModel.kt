package tv.streamhub.feature.vod

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import tv.streamhub.core.database.VodCategoryEntity
import tv.streamhub.core.database.VodItemEntity
import tv.streamhub.core.repository.MediaFavoritesRepository
import tv.streamhub.core.repository.VodDetail
import tv.streamhub.core.repository.WATCHED_FRACTION
import tv.streamhub.core.repository.WatchHistoryRepository
import tv.streamhub.core.repository.XtreamRepository
import tv.streamhub.core.repository.vodFraction
import tv.streamhub.core.settings.AppSettingsStore
import tv.streamhub.feature.common.CatalogSort
import tv.streamhub.feature.common.GridPosition
import tv.streamhub.feature.common.sortedFor
import tv.streamhub.feature.livetv.FAVORITES_CATEGORY_ID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

class VodViewModel(
    private val repository: XtreamRepository,
    private val favorites: MediaFavoritesRepository,
    private val appSettingsStore: AppSettingsStore,
    watchHistory: WatchHistoryRepository,
) : ViewModel() {

    private val _selectedCategoryId = MutableStateFlow<String?>(null)
    val selectedCategoryId: StateFlow<String?> = _selectedCategoryId

    private val _isSyncing = MutableStateFlow(true)
    val isSyncing: StateFlow<Boolean> = _isSyncing

    private val _syncError = MutableStateFlow<String?>(null)
    val syncError: StateFlow<String?> = _syncError

    /** Namen der Anbieter je Platz - leer, solange es nur einen gibt. */
    val providerLabels: StateFlow<Map<Int, String>> = repository.observeProviderLabels()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyMap())

    /** Anbieter-Kategorien; davor "★ Favoriten", sobald es gemerkte Titel gibt. */
    val categories: StateFlow<List<VodCategoryEntity>> =
        combine(repository.observeVodCategories(), repository.observeFavoriteVod()) { categories, favorites ->
            if (favorites.isEmpty()) categories else listOf(VodCategoryEntity(FAVORITES_CATEGORY_ID, "★ Favoriten")) + categories
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val favoriteKeys: StateFlow<Set<String>> = favorites.observeKeys()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptySet())

    /** Zurück aus dem Detail landet auf demselben Film statt oben in der Seitenleiste. */
    var gridPosition: GridPosition<Int>? = null

    /** Beim Blättern in der Detailseite: Zurück soll auf dem zuletzt angesehenen Film landen. */
    fun moveGridFocusTo(streamId: Int) {
        val categoryId = _selectedCategoryId.value ?: return
        gridPosition = gridPosition?.copy(itemId = streamId) ?: GridPosition(categoryId, streamId, 0, 0)
    }

    val sort: StateFlow<CatalogSort> = appSettingsStore.settings
        .map { CatalogSort.from(it.vodSort) }
        .stateIn(viewModelScope, SharingStarted.Eagerly, CatalogSort.STANDARD)

    val unwatchedOnly: StateFlow<Boolean> = appSettingsStore.settings
        .map { it.vodUnwatchedOnly }
        .stateIn(viewModelScope, SharingStarted.Eagerly, false)

    private val watchProgress: StateFlow<Map<String, Float>?> = watchHistory.observeWatchProgress()
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    /**
     * Der Gesehen-Stand, nach dem "Nur ungesehene" filtert - eingefroren und nur beim Wechsel von
     * Kategorie oder Filter erneuert. Sonst verschwände ein eben markierter oder zu Ende gesehener
     * Film unter dem Fokus, und Zurück aus dem Detail fände ihn nicht mehr.
     */
    private val filterProgress = MutableStateFlow<Map<String, Float>>(emptyMap())

    private fun refreshFilter() {
        watchProgress.value?.let { filterProgress.value = it }
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    private val sortedItems: StateFlow<List<VodItemEntity>> = _selectedCategoryId
        .flatMapLatest { categoryId ->
            when (categoryId) {
                null -> flowOf(emptyList())
                FAVORITES_CATEGORY_ID -> repository.observeFavoriteVod()
                else -> repository.observeVodItems(categoryId)
            }
        }
        .combine(sort) { list, sort -> list.sortedFor(sort, { it.name }, { it.rating }, { it.addedAt }) }
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    /** Was das Raster zeigt: sortiert und - mit "Nur ungesehene" - ohne Gesehenes. */
    val items: StateFlow<List<VodItemEntity>> = combine(sortedItems, unwatchedOnly, filterProgress) { list, only, progress ->
        if (!only) list else list.filterNot { (progress.vodFraction(it.streamId, it.name) ?: 0f) >= WATCHED_FRACTION }
    }
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    /** So viele Filme blendet "Nur ungesehene" in dieser Kategorie aus. */
    val hiddenCount: StateFlow<Int> = combine(sortedItems, items) { all, shown -> all.size - shown.size }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 0)

    /** Beschreibungen für die Infoleiste, nur für Filme, auf denen man verweilt hat. */
    private val _info = MutableStateFlow<Map<Int, VodDetail>>(emptyMap())
    val info: StateFlow<Map<Int, VodDetail>> = _info
    private val infoRequested = HashSet<Int>()

    fun loadInfo(streamId: Int) {
        if (!infoRequested.add(streamId)) return
        viewModelScope.launch {
            val detail = repository.fetchVodDetail(streamId)
            if (detail == null) {
                infoRequested.remove(streamId)
            } else {
                _info.update { it + (streamId to detail) }
                // Fehlt der Text beim Anbieter, kommt er gleich hinterher.
                val described = repository.withPlot(streamId, detail)
                if (described != detail) _info.update { it + (streamId to described) }
                // Vielleicht war die Quelle nur gerade nicht erreichbar: beim nächsten Mal wieder versuchen.
                if (described.plot == null) infoRequested.remove(streamId)
            }
        }
        // Die nächsten Filme in der Liste gleich mit: wer weiterscrollt, liest ihre Beschreibung ohne
        // Wartezeit (und auf der Detailseite sind sie ebenfalls schon da).
        val list = items.value
        val index = list.indexOfFirst { it.streamId == streamId }
        if (index >= 0) repository.prefetchVodDetails(list.subList(index + 1, minOf(list.size, index + 1 + INFO_PREFETCH)).map { it.streamId })
    }

    fun setUnwatchedOnly(enabled: Boolean) {
        refreshFilter()
        viewModelScope.launch { appSettingsStore.setVodUnwatchedOnly(enabled) }
    }

    fun setSort(sort: CatalogSort) {
        viewModelScope.launch { appSettingsStore.setVodSort(sort.name) }
    }

    init {
        // Erster Stand, sobald der Verlauf geladen ist.
        viewModelScope.launch { filterProgress.value = watchProgress.filterNotNull().first() }
        viewModelScope.launch {
            categories.collect { list ->
                // Erste Kategorie beim Start - und wenn die gewählte verschwindet (der letzte
                // Favorit wurde entfernt, "★ Favoriten" gibt es dann nicht mehr).
                val selected = _selectedCategoryId.value
                if (list.isNotEmpty() && (selected == null || list.none { it.categoryId == selected })) {
                    _selectedCategoryId.value = list.first().categoryId
                }
            }
        }
        viewModelScope.launch {
            _isSyncing.update { true }
            repository.syncVodCatalog()
                .onFailure { e -> _syncError.update { e.message ?: "Sync fehlgeschlagen" } }
            _isSyncing.update { false }
        }
    }

    fun toggleFavorite(item: VodItemEntity) {
        viewModelScope.launch { favorites.toggle(MediaFavoritesRepository.forVod(item)) }
    }

    fun selectCategory(categoryId: String) {
        refreshFilter()
        _selectedCategoryId.value = categoryId
    }

    fun buildStreamUrl(item: VodItemEntity): String? =
        repository.buildVodStreamUrl(item.streamId, item.containerExtension)
}

/** So viele folgende Filme lädt die Infoleiste vor. */
private const val INFO_PREFETCH = 2
