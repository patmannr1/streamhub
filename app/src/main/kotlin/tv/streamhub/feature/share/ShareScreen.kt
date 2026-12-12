package tv.streamhub.feature.share

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.tv.material3.Button
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import tv.streamhub.core.designsystem.SidebarItem
import tv.streamhub.core.designsystem.StreamHubButtons
import tv.streamhub.core.designsystem.TvSafeArea
import tv.streamhub.core.share.ShareEntry
import tv.streamhub.core.share.ShareKind
import tv.streamhub.core.share.SmbShare
import tv.streamhub.feature.common.AppHeader
import tv.streamhub.feature.common.AppSection
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale

sealed interface ShareUiState {
    data object Loading : ShareUiState
    data class Error(val message: String) : ShareUiState
    data class Ready(val entries: List<ShareEntry>) : ShareUiState
}

/** Ordner der Netzwerkfreigabe - Ebene für Ebene, wie im Datei-Explorer. */
class ShareViewModel : ViewModel() {

    private val _path = MutableStateFlow(SmbShare.rootPath)
    val path: StateFlow<String> = _path

    private val _state = MutableStateFlow<ShareUiState>(ShareUiState.Loading)
    val state: StateFlow<ShareUiState> = _state

    /** Ordner, aus dem man zuletzt kam - beim Zurück bekommt er wieder den Fokus. */
    var lastFolder: String? = null
        private set

    val canGoUp: Boolean get() = _path.value != SmbShare.rootPath && _path.value.isNotEmpty()

    init {
        load()
    }

    fun open(entry: ShareEntry) {
        if (!entry.isFolder) return
        lastFolder = null
        _path.value = entry.path
        load()
    }

    fun up() {
        if (!canGoUp) return
        lastFolder = _path.value
        _path.value = _path.value.substringBeforeLast('/', "")
        load()
    }

    fun load() {
        _state.value = ShareUiState.Loading
        val path = _path.value
        viewModelScope.launch {
            _state.value = runCatching { withContext(Dispatchers.IO) { SmbShare.list(path) } }
                .map { list -> ShareUiState.Ready(list.filter { it.kind != ShareKind.OTHER }) }
                .getOrElse { ShareUiState.Error(it.message ?: "Die Freigabe antwortet nicht.") }
        }
    }
}

@Composable
fun ShareScreen(
    viewModel: ShareViewModel,
    onNavigateSection: (AppSection) -> Unit,
    onSearch: () -> Unit,
    onPlay: (ShareEntry, siblings: List<ShareEntry>) -> Unit,
) {
    val state by viewModel.state.collectAsState()
    val path by viewModel.path.collectAsState()

    BackHandler(enabled = viewModel.canGoUp) { viewModel.up() }

    Column(modifier = Modifier.fillMaxSize()) {
        AppHeader(currentSection = AppSection.FOLDERS, onNavigateSection = onNavigateSection, onSearch = onSearch)
        Text(
            text = if (path.isEmpty()) "Freigabe" else path.replace("/", "  ›  "),
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.padding(horizontal = TvSafeArea.horizontal, vertical = 8.dp),
        )
        when (val current = state) {
            ShareUiState.Loading -> Box(Modifier.fillMaxSize()) {
                Text(text = "Lese Ordner…", modifier = Modifier.align(Alignment.Center))
            }
            is ShareUiState.Error -> Column(
                modifier = Modifier.padding(horizontal = TvSafeArea.horizontal),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(text = current.message, color = MaterialTheme.colorScheme.error)
                Button(onClick = viewModel::load, colors = StreamHubButtons.secondary(), shape = StreamHubButtons.shape()) {
                    Text(text = "Nochmal versuchen")
                }
            }
            is ShareUiState.Ready -> EntryList(viewModel, current.entries, onPlay)
        }
    }
}

@Composable
private fun EntryList(viewModel: ShareViewModel, entries: List<ShareEntry>, onPlay: (ShareEntry, List<ShareEntry>) -> Unit) {
    if (entries.isEmpty()) {
        Text(
            text = "Hier liegen keine Filme, Folgen oder Musikstücke.",
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = TvSafeArea.horizontal),
        )
        return
    }
    val focus = remember(entries) { FocusRequester() }
    val focusIndex = remember(entries) {
        entries.indexOfFirst { it.path == viewModel.lastFolder }.coerceAtLeast(0)
    }
    LaunchedEffect(entries) {
        withFrameNanos { }
        runCatching { focus.requestFocus() }
    }
    val playable = entries.filter { !it.isFolder }
    LazyColumn(
        modifier = Modifier.widthIn(max = 900.dp),
        contentPadding = PaddingValues(start = TvSafeArea.horizontal, end = 24.dp, bottom = 32.dp),
    ) {
        itemsIndexed(entries, key = { _, e -> e.path }) { index, entry ->
            SidebarItem(
                label = label(entry),
                selected = false,
                onClick = { if (entry.isFolder) viewModel.open(entry) else onPlay(entry, playable) },
                modifier = if (index == focusIndex) Modifier.focusRequester(focus) else Modifier,
            )
        }
    }
}

private fun label(entry: ShareEntry): String = when (entry.kind) {
    ShareKind.FOLDER -> "${entry.name}  ›"
    else -> "${entry.name}  ·  ${formatSize(entry.size)}"
}

private fun formatSize(bytes: Long): String = when {
    bytes >= 1L shl 30 -> String.format(Locale.GERMANY, "%.1f GB", bytes / (1L shl 30).toDouble())
    bytes >= 1L shl 20 -> String.format(Locale.GERMANY, "%.0f MB", bytes / (1L shl 20).toDouble())
    else -> String.format(Locale.GERMANY, "%.0f KB", bytes / 1024.0)
}
