package tv.streamhub.feature.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import tv.streamhub.core.database.LiveChannelEntity
import tv.streamhub.core.database.MediaFavoriteEntity
import tv.streamhub.core.livetv.ChannelGroup
import tv.streamhub.core.livetv.ChannelGrouping
import tv.streamhub.core.database.SeriesEntity
import tv.streamhub.core.database.VodItemEntity
import tv.streamhub.core.database.WatchHistoryEntity
import tv.streamhub.core.provider.ProviderIds
import tv.streamhub.core.repository.EmbyItem
import tv.streamhub.core.repository.EmbyRepository
import tv.streamhub.core.repository.MediaFavoritesRepository
import tv.streamhub.core.repository.NowPlayingInfo
import tv.streamhub.core.repository.WatchHistoryRepository
import tv.streamhub.core.repository.XtreamRepository
import tv.streamhub.core.repository.liveStreamId
import tv.streamhub.core.security.CredentialsStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext

/** Mehr Favoriten zeigt die Startseite nicht - jede Kachel kostet beim Betreten einen EPG-Abruf. */
const val MAX_FAVORITES_ON_HOME = 12

class HomeViewModel(
    private val watchHistoryRepository: WatchHistoryRepository,
    private val xtreamRepository: XtreamRepository,
    private val embyRepository: EmbyRepository,
    private val credentialsStore: CredentialsStore,
    mediaFavoritesRepository: MediaFavoritesRepository,
) : ViewModel() {

    /** Gemerkte Filme, Serien und Emby-Titel - eigene Zeile unter den Sender-Favoriten. */
    val mediaFavorites: StateFlow<List<MediaFavoriteEntity>> = mediaFavoritesRepository.observeAll()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val mediaFavoriteKeys: StateFlow<Set<String>> = mediaFavoritesRepository.observeKeys()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptySet())

    val continueWatching: StateFlow<List<WatchHistoryEntity>> =
        watchHistoryRepository.observeContinueWatching()
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    // Nur abgeschlossene Nicht-Live-Einträge: Live-Sender haben ihre eigene Zeile ("Jetzt im TV"),
    // angefangene Titel stehen in "Weiterschauen" - sonst dopplen sich die Zeilen.
    val recentlyWatched: StateFlow<List<WatchHistoryEntity>> =
        watchHistoryRepository.observeRecentlyFinished()
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    // Als Flow statt einmalig in init: ViewModels leben im Activity-Scope, ein einmal geladener
    // "letzter Kanal" blieb bis zum Prozess-Neustart veraltet.
    val recentChannels: StateFlow<List<WatchHistoryEntity>> =
        // Der Verlauf führt jede Qualitätsvariante einzeln (live_{streamId}) - auf der Startseite
        // zählt der Sender: nur der jüngste Eintrag je Sender, alte Titel tragen den Zusatz noch.
        watchHistoryRepository.observeRecentChannels(16)
            .map { entries -> entries.distinctBy { entry -> ProviderIds.slotOfKey(entry.contentKey) to ChannelGrouping.groupKey(entry.title) }.take(8) }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    // true nach der ersten Room-Antwort (auch wenn leer) - HomeScreen wartet darauf, bevor es die
    // "erste Zeile" für den Startfokus bestimmt; eine feste Frist reicht auf einem beschäftigten
    // Gerät (Kaltstart + Katalog-Sync) nicht.
    val historyLoaded: StateFlow<Boolean> =
        watchHistoryRepository.observeRecent()
            .map { true }
            .stateIn(viewModelScope, SharingStarted.Eagerly, false)

    /** Für die Beschriftung im Kontextmenü: "Zu Favoriten" oder "Aus Favoriten entfernen". */
    val favoriteIds: StateFlow<Set<Int>> =
        xtreamRepository.observeFavoriteIds()
            .map { it.toSet() }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptySet())

    private val favoriteGroups: StateFlow<List<ChannelGroup>> =
        xtreamRepository.observeFavoriteGroups()
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    /** Je Favorit die beste (bzw. im Player gewählte) Variante, benannt ohne Qualitätszusatz. */
    val favoriteChannels: StateFlow<List<LiveChannelEntity>> =
        favoriteGroups
            .map { groups -> groups.map { it.best.copy(name = it.displayName) } }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    /**
     * Beschriftung der gleichnamigen Favoriten verschiedener Anbieter. Nicht im Namen selbst: der wandert
     * beim Abspielen in den Verlauf.
     */
    val twinLabels: StateFlow<Map<Int, String>> =
        favoriteGroups
            .map { groups -> groups.filter { it.provider != null }.associate { it.best.streamId to it.label } }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyMap())

    private val _channelNowPlaying = MutableStateFlow<Map<Int, NowPlayingInfo>>(emptyMap())
    val channelNowPlaying: StateFlow<Map<Int, NowPlayingInfo>> = _channelNowPlaying

    // filter(isNotEmpty): replaceCatalog leert die Tabelle kurz vor dem Neubefüllen - ohne Filter
    // würde die Zeile bei jedem Sync einmal verschwinden und wieder auftauchen.
    val newMovies: StateFlow<List<VodItemEntity>> =
        xtreamRepository.observeRecentlyAddedVod(20)
            .filter { it.isNotEmpty() }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val newSeries: StateFlow<List<SeriesEntity>> =
        xtreamRepository.observeRecentlyAddedSeries(20)
            .filter { it.isNotEmpty() }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private val _embyLatest = MutableStateFlow<List<EmbyItem>>(emptyList())
    val embyLatest: StateFlow<List<EmbyItem>> = _embyLatest

    init {
        // Katalog-Sync beim Kaltstart, damit "Neue Filme/Serien" nicht erst nach dem ersten Besuch
        // von Filme/Serien gefüllt sind; der Sync-Guard im Repository verhindert Doppelarbeit.
        viewModelScope.launch(Dispatchers.Default) {
            xtreamRepository.syncVodCatalog()
            xtreamRepository.syncSeriesCatalog()
        }
        viewModelScope.launch {
            ensureEmbySession()
            _embyLatest.value = embyRepository.fetchLatest()
        }
        // Nur wenn sich die SENDER ändern: der Player schreibt beim Schauen alle 5 s den Stand in den
        // Verlauf, die Liste kam deshalb ständig neu (nur mit anderem Zeitstempel) - und jedes Mal
        // gingen acht Programm-Abfragen an den Anbieter, auch während die Startseite gar nicht zu
        // sehen war.
        viewModelScope.launch {
            recentChannels
                .map { channels -> channels.mapNotNull { it.liveStreamId() } }
                .distinctUntilChanged()
                .collect { ids -> loadNowPlaying(ids) }
        }
        viewModelScope.launch {
            favoriteChannels
                // Als Menge: wurde nur umsortiert, sind die Programme schon da.
                .map { channels -> channels.take(MAX_FAVORITES_ON_HOME).mapTo(HashSet()) { it.streamId } }
                .distinctUntilChanged()
                .collect { ids -> loadNowPlaying(ids.toList()) }
        }
    }

    /** Beim Betreten des Startbildschirms aufrufen - Sendungen wechseln, die Liste nicht. */
    fun refreshNowPlaying() {
        viewModelScope.launch {
            val ids = recentChannels.value.mapNotNull { it.liveStreamId() } +
                favoriteChannels.value.take(MAX_FAVORITES_ON_HOME).map { it.streamId }
            loadNowPlaying(ids.distinct())
        }
    }

    /** Nach einer Gesehen-Markierung: die Haken in "Neu in Meine Medien" kommen vom Server. */
    fun refreshEmbyLatest() {
        viewModelScope.launch { _embyLatest.value = embyRepository.fetchLatest() }
    }

    fun buildEmbyImageUrl(itemId: String): String? = embyRepository.buildImageUrl(itemId)

    fun buildEmbyBackdropUrl(itemId: String): String? = embyRepository.buildBackdropUrl(itemId)

    private suspend fun loadNowPlaying(streamIds: List<Int>) = withContext(Dispatchers.Default) {
        if (streamIds.isEmpty()) return@withContext
        coroutineScope {
            // Muster aus LiveTvViewModel: parallel, aber gedrosselt - Panels antworten auf
            // Anfrage-Bursts gern mit Rate-Limits.
            val semaphore = Semaphore(4)
            val results = streamIds.map { id ->
                async { semaphore.withPermit { xtreamRepository.fetchNowPlaying(id) }?.let { id to it } }
            }.awaitAll().filterNotNull().toMap()
            _channelNowPlaying.update { it + results }
        }
    }

    /**
     * Emby loggt sich sonst erst beim Öffnen von "Meine Medien" ein - Home braucht die Sitzung
     * schon beim Kaltstart. Ein paralleler Login durch MyMediaViewModel ist harmlos (letzter gewinnt).
     */
    private suspend fun ensureEmbySession() {
        if (embyRepository.isReady) return
        val creds = credentialsStore.embyCredentials.first() ?: return
        embyRepository.login(creds.serverUrl, creds.username, creds.password)
    }
}
