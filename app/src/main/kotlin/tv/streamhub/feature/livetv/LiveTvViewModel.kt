package tv.streamhub.feature.livetv

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import tv.streamhub.core.database.ListPrefEntity
import tv.streamhub.core.database.LiveCategoryEntity
import tv.streamhub.core.livetv.ChannelGroup
import tv.streamhub.core.livetv.ChannelGrouping
import tv.streamhub.core.repository.NowPlayingInfo
import tv.streamhub.core.repository.XtreamRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

/** So lange gilt ein "Jetzt läuft"-Abruf als frisch - danach wird beim nächsten Sichtbarwerden neu geholt. */
private const val NOW_PLAYING_TTL_MS = 5 * 60 * 1000L

/** Pseudo-Kategorie ganz oben in der Seitenleiste - kommt nicht vom Anbieter, sondern aus favorite_channels. */
const val FAVORITES_CATEGORY_ID = "__favorites__"

class LiveTvViewModel(
    private val repository: XtreamRepository,
) : ViewModel() {

    private val _selectedCategoryId = MutableStateFlow<String?>(null)
    val selectedCategoryId: StateFlow<String?> = _selectedCategoryId

    private val _isSyncing = MutableStateFlow(true)
    val isSyncing: StateFlow<Boolean> = _isSyncing

    private val _syncError = MutableStateFlow<String?>(null)
    val syncError: StateFlow<String?> = _syncError

    val listPrefs: StateFlow<Map<String, ListPrefEntity>> = repository.observeListPrefs()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyMap())

    /** Namen der Anbieter je Platz - leer, solange es nur einen gibt. */
    val providerLabels: StateFlow<Map<Int, String>> = repository.observeProviderLabels()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyMap())

    /** Ohne ausgeblendete Kategorien; angeheftete zuerst (in der Reihenfolge des Anheftens). */
    val categories: StateFlow<List<LiveCategoryEntity>> =
        combine(repository.observeCategories(), repository.observeListPrefs()) { categories, prefs ->
            val visible = categories.filterNot { prefs[ListPrefEntity.categoryKey(it.categoryId)]?.hidden == true }
            val pinned = visible
                .mapNotNull { category -> prefs[ListPrefEntity.categoryKey(category.categoryId)]?.takeIf { it.pinned }?.let { category to it.updatedAt } }
                .sortedBy { it.second }
                .map { it.first }
            pinned + (visible - pinned.toSet())
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    /** Sender der gewählten Kategorie, Dubletten zusammengefasst - beste bzw. vom Nutzer gewählte Variante vorn. */
    @OptIn(ExperimentalCoroutinesApi::class)
    val channelGroups: StateFlow<List<ChannelGroup>> = _selectedCategoryId
        .flatMapLatest { categoryId ->
            when (categoryId) {
                null -> flowOf(emptyList())
                FAVORITES_CATEGORY_ID -> repository.observeFavoriteGroups()
                else -> combine(
                    repository.observeChannels(categoryId),
                    repository.observeVariantPrefs(),
                    repository.observeListPrefs(),
                ) { list, prefs, listPrefs ->
                    ChannelGrouping.group(list, prefs)
                        .filterNot { listPrefs[ListPrefEntity.channelKey(it.key)]?.hidden == true }
                }
            }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    /**
     * Sender (beste Variante je Gruppe), die zurückgespult werden können - mit eigenem Archiv oder
     * über denselben Sender in einer anderen Kategorie. Bekommen den Rückspul-Pfeil.
     */
    @OptIn(ExperimentalCoroutinesApi::class)
    val archiveCapableIds: StateFlow<Set<Int>> = channelGroups
        .mapLatest { groups -> repository.archiveSourcesFor(groups.map { it.best }).keys }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptySet())

    val favoriteIds: StateFlow<Set<Int>> = repository.observeFavoriteIds()
        .map { it.toSet() }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptySet())

    private val _nowPlaying = MutableStateFlow<Map<Int, NowPlayingInfo>>(emptyMap())
    val nowPlaying: StateFlow<Map<Int, NowPlayingInfo>> = _nowPlaying

    init {
        // Startkategorie, sobald der Katalog geladen ist: die Favoriten, wenn es welche gibt -
        // sonst die erste Kategorie des Anbieters.
        viewModelScope.launch {
            categories.collect { list ->
                val selected = _selectedCategoryId.value
                // Auch wenn die gewählte Kategorie gerade ausgeblendet wurde.
                val gone = selected != null && selected != FAVORITES_CATEGORY_ID && list.none { it.categoryId == selected }
                if ((selected == null || gone) && list.isNotEmpty()) {
                    _selectedCategoryId.value =
                        if (repository.hasFavorites()) FAVORITES_CATEGORY_ID else list.first().categoryId
                }
            }
        }
        viewModelScope.launch {
            _isSyncing.update { true }
            repository.syncLiveCatalog()
                .onFailure { e -> _syncError.update { e.message ?: "Sync fehlgeschlagen" } }
            _isSyncing.update { false }
        }
    }

    // Nur vom Main-Thread aus verändert (ensureNowPlaying kommt aus der Komposition).
    private val nowPlayingRequestedAt = mutableMapOf<Int, Long>()

    /**
     * "Jetzt läuft" viewport-basiert: der Screen meldet die sichtbaren Kacheln (+ Vorlauf), geholt
     * wird nur, was noch nie oder vor mehr als [NOW_PLAYING_TTL_MS] abgefragt wurde. Vorher wurden
     * pauschal die ersten 60 Sender einer Kategorie geladen - alles dahinter blieb ohne Sendung.
     */
    fun ensureNowPlaying(streamIds: List<Int>) {
        val now = System.currentTimeMillis()
        val targets = streamIds.filter { id -> now - (nowPlayingRequestedAt[id] ?: 0L) > NOW_PLAYING_TTL_MS }
        if (targets.isEmpty()) return
        targets.forEach { nowPlayingRequestedAt[it] = now }
        // Dispatchers.Default: Antworten kamen sonst auf dem UI-Thread an, was die Fernbedienung
        // bei mehreren Antworten kurz hintereinander spürbar ausbremste.
        viewModelScope.launch(Dispatchers.Default) { loadNowPlaying(targets) }
    }

    private suspend fun loadNowPlaying(streamIds: List<Int>) = coroutineScope {
        val semaphore = Semaphore(6)
        val results = streamIds.map { id ->
            async {
                semaphore.withPermit { repository.fetchNowPlaying(id) }?.let { id to it }
            }
        }.awaitAll().filterNotNull().toMap()
        _nowPlaying.update { it + results }
    }

    fun selectCategory(categoryId: String) {
        _selectedCategoryId.value = categoryId
    }

    fun hideCategory(category: LiveCategoryEntity) {
        viewModelScope.launch { repository.setHidden(ListPrefEntity.categoryKey(category.categoryId), category.categoryName, true) }
    }

    fun setCategoryPinned(category: LiveCategoryEntity, pinned: Boolean) {
        viewModelScope.launch { repository.setPinned(ListPrefEntity.categoryKey(category.categoryId), category.categoryName, pinned) }
    }

    /** Ausgeblendet wird der Sender als Ganzes - alle Qualitätsvarianten. */
    fun hideChannel(group: ChannelGroup) {
        viewModelScope.launch { repository.setHidden(ListPrefEntity.channelKey(group.key), group.displayName, true) }
    }

    /** Favorit gilt für den Sender als Ganzes, nicht für eine einzelne Qualitätsvariante. */
    fun toggleFavorite(group: ChannelGroup) {
        viewModelScope.launch { repository.toggleFavorite(group.variants.map { it.streamId }) }
    }

    /** Lieblingssender in neuer Reihenfolge - alle, je Sender die gezeigte Variante. */
    fun arrangeFavorites(streamIds: List<Int>) {
        viewModelScope.launch { repository.arrangeFavorites(streamIds) }
    }

    fun buildStreamUrl(streamId: Int): String? = repository.buildStreamUrl(streamId)
}
