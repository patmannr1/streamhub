package tv.streamhub.feature.sport

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import tv.streamhub.core.database.LiveChannelEntity
import tv.streamhub.core.sport.SportBoard
import tv.streamhub.core.sport.SportRepository
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** So oft wird die Übersicht neu aufgebaut, solange sie offen ist (Live-Minute, Spielstände). */
private const val REFRESH_MS = 60_000L

sealed interface SportUiState {
    data object Loading : SportUiState
    /** [error]: Aufbau gescheitert; [stats]: Zahlen des letzten Aufbaus (für die leere Übersicht). */
    data class Ready(
        val board: SportBoard<LiveChannelEntity>,
        val at: Long,
        val error: String? = null,
        val stats: SportRepository.Stats? = null,
    ) : SportUiState
}

class SportViewModel(private val repository: SportRepository) : ViewModel() {

    private val _state = MutableStateFlow<SportUiState>(SportUiState.Loading)
    val state: StateFlow<SportUiState> = _state.asStateFlow()

    val favoriteTeams: StateFlow<Set<String>> = repository.observeFavoriteTeams()
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptySet())

    /** Zuletzt fokussiertes Spiel - Zurück aus dem Player landet wieder darauf. */
    var lastFocusedKey: String? = null

    private val loading = Mutex()

    suspend fun refresh(scores: Boolean) = loading.withLock {
        runCatching { repository.board(scores) }
            .onSuccess { _state.value = SportUiState.Ready(it, System.currentTimeMillis(), stats = repository.lastStats) }
            .onFailure { e ->
                if (e is kotlinx.coroutines.CancellationException) throw e
                android.util.Log.w("StreamHubSport", "Übersicht nicht aufgebaut", e)
                // Eine schon angezeigte Übersicht bleibt stehen; sonst den Fehler zeigen statt "kein Spiel".
                val current = _state.value
                if (current !is SportUiState.Ready || current.board.isEmpty) {
                    _state.value = SportUiState.Ready(
                        SportBoard.empty(),
                        System.currentTimeMillis(),
                        error = "${e.javaClass.simpleName}: ${e.message.orEmpty()}".take(300),
                        stats = repository.lastStats,
                    )
                }
            }
    }

    /** Solange der Bildschirm offen ist: jede Minute neu (läuft in dessen LaunchedEffect). */
    suspend fun keepFresh(scores: Boolean) {
        while (true) {
            refresh(scores)
            delay(REFRESH_MS)
        }
    }

    fun setFavoriteTeam(name: String, favorite: Boolean, scores: Boolean) {
        viewModelScope.launch {
            repository.setFavoriteTeam(name, favorite)
            refresh(scores)
        }
    }
}
