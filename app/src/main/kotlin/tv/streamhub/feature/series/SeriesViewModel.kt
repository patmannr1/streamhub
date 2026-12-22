package tv.streamhub.feature.series

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import tv.streamhub.core.database.SeriesCategoryEntity
import tv.streamhub.core.database.SeriesEntity
import tv.streamhub.core.repository.MediaFavoritesRepository
import tv.streamhub.core.repository.SeriesDetail
import tv.streamhub.core.repository.SeriesUpdates
import tv.streamhub.core.repository.SeriesWatchIndex
import tv.streamhub.core.repository.WATCHED_FRACTION
import tv.streamhub.core.repository.WatchHistoryRepository
import tv.streamhub.core.repository.XtreamRepository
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

class SeriesViewModel(
    private val repository: XtreamRepository,
    private val favorites: MediaFavoritesRepository,
    private val appSettingsStore: AppSettingsStore,
    watchHistory: WatchHistoryRepository,
    seriesUpdates: SeriesUpdates,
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
    val categories: StateFlow<List<SeriesCategoryEntity>> =
        combine(repository.observeSeriesCategories(), repository.observeFavoriteSeries()) { categories, favorites ->
            if (favorites.isEmpty()) categories else listOf(SeriesCategoryEntity(FAVORITES_CATEGORY_ID, "★ Favoriten")) + categories
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val favoriteKeys: StateFlow<Set<String>> = favorites.observeKeys()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptySet())

    /** Zurück aus dem Detail landet auf derselben Serie statt oben in der Seitenleiste. */
    var gridPosition: GridPosition<Int>? = null

    val sort: StateFlow<CatalogSort> = appSettingsStore.settings
        .map { CatalogSort.from(it.seriesSort) }
        .stateIn(viewModelScope, SharingStarted.Eagerly, CatalogSort.STANDARD)

    val unwatchedOnly: StateFlow<Boolean> = appSettingsStore.settings
        .map { it.seriesUnwatchedOnly }
        .stateIn(viewModelScope, SharingStarted.Eagerly, false)

    private val seriesWatch: StateFlow<SeriesWatchIndex?> =
        combine(watchHistory.observeWatchProgress(), seriesUpdates.knownEpisodes) { progress, known -> SeriesWatchIndex.build(progress, known) }
            .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    /** Eingefroren wie bei den Filmen (siehe VodViewModel.filterProgress). */
    private val filterWatch = MutableStateFlow(SeriesWatchIndex.EMPTY)

    private fun refreshFilter() {
        seriesWatch.value?.let { filterWatch.value = it }
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    private val sortedSeries: StateFlow<List<SeriesEntity>> = _selectedCategoryId
        .flatMapLatest { categoryId ->
            when (categoryId) {
                null -> flowOf(emptyList())
                FAVORITES_CATEGORY_ID -> repository.observeFavoriteSeries()
                else -> repository.observeSeries(categoryId)
            }
        }
        .combine(sort) { list, sort -> list.sortedFor(sort, { it.name }, { it.rating }, { it.lastModifiedAt }) }
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    /** Was das Raster zeigt: sortiert und - mit "Nur ungesehene" - ohne komplett gesehene Serien. */
    val series: StateFlow<List<SeriesEntity>> = combine(sortedSeries, unwatchedOnly, filterWatch) { list, only, watch ->
        if (!only) list else list.filterNot { (watch.fraction(it.seriesId, it.name) ?: 0f) >= WATCHED_FRACTION }
    }
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val hiddenCount: StateFlow<Int> = combine(sortedSeries, series) { all, shown -> all.size - shown.size }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 0)

    /** Angaben für die Infoleiste (Genre, Jahr, Staffeln) - die Handlung steht schon im Katalog. */
    private val _info = MutableStateFlow<Map<Int, SeriesDetail>>(emptyMap())
    val info: StateFlow<Map<Int, SeriesDetail>> = _info
    private val infoRequested = HashSet<Int>()

    fun loadInfo(seriesId: Int) {
        if (!infoRequested.add(seriesId)) return
        viewModelScope.launch {
            val detail = _info.value[seriesId] ?: repository.fetchSeriesDetail(seriesId)
            if (detail == null) {
                infoRequested.remove(seriesId)
            } else {
                _info.update { it + (seriesId to detail) }
                // Fehlt der Text beim Anbieter, kommt er gleich hinterher.
                val described = repository.withPlot(seriesId, detail)
                if (described != detail) _info.update { it + (seriesId to described) }
                // Vielleicht war die Quelle nur gerade nicht erreichbar: beim nächsten Mal wieder versuchen.
                if (described.plot == null) infoRequested.remove(seriesId)
            }
        }
    }

    fun setUnwatchedOnly(enabled: Boolean) {
        refreshFilter()
        viewModelScope.launch { appSettingsStore.setSeriesUnwatchedOnly(enabled) }
    }

    fun setSort(sort: CatalogSort) {
        viewModelScope.launch { appSettingsStore.setSeriesSort(sort.name) }
    }

    init {
        viewModelScope.launch { filterWatch.value = seriesWatch.filterNotNull().first() }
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
            repository.syncSeriesCatalog()
                .onFailure { e -> _syncError.update { e.message ?: "Sync fehlgeschlagen" } }
            _isSyncing.update { false }
        }
    }

    fun toggleFavorite(item: SeriesEntity) {
        viewModelScope.launch { favorites.toggle(MediaFavoritesRepository.forSeries(item)) }
    }

    fun selectCategory(categoryId: String) {
        refreshFilter()
        _selectedCategoryId.value = categoryId
    }
}
