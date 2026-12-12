package tv.streamhub.feature.mymedia

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Button
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import tv.streamhub.R
import tv.streamhub.core.database.MediaFavoriteEntity
import tv.streamhub.core.designsystem.ContextMenu
import tv.streamhub.core.designsystem.MenuAction
import tv.streamhub.core.designsystem.SidebarItem
import tv.streamhub.core.designsystem.StreamHubButtons
import tv.streamhub.core.designsystem.StreamHubTextField
import tv.streamhub.core.designsystem.TvSafeArea
import tv.streamhub.core.designsystem.favoriteAction
import tv.streamhub.core.designsystem.watchedActions
import tv.streamhub.core.repository.EmbyItem
import tv.streamhub.core.repository.MediaFavoritesRepository
import tv.streamhub.core.repository.isEmbyContainer
import tv.streamhub.feature.common.AppHeader
import tv.streamhub.feature.common.AppSection
import tv.streamhub.feature.common.GridPosition
import tv.streamhub.feature.common.PrefetchGridImages
import tv.streamhub.feature.common.bringIntoReach

private const val GRID_COLUMNS = 6

@Composable
fun MyMediaScreen(
    viewModel: MyMediaViewModel,
    onNavigateSection: (AppSection) -> Unit,
    onPlayVideo: (EmbyItem) -> Unit,
    onPlayAudio: (EmbyItem) -> Unit,
    onViewPhoto: (EmbyItem) -> Unit,
    onOpenMovieDetail: (EmbyItem) -> Unit,
    onOpenSeriesDetail: (EmbyItem) -> Unit,
    /** Gesehen-Haken bei Emby setzen/aufheben - danach die Ebene neu laden. */
    onSetPlayed: (EmbyItem, Boolean) -> Unit,
    onSearch: () -> Unit,
) {
    val uiState by viewModel.uiState.collectAsState()
    val pathStack by viewModel.pathStack.collectAsState()

    BackHandler(enabled = pathStack.isNotEmpty()) { viewModel.navigateUp() }

    Column(modifier = Modifier.fillMaxSize()) {
        AppHeader(
            currentSection = AppSection.MY_MEDIA,
            onNavigateSection = onNavigateSection,
            onSearch = onSearch,
        )

        when (val state = uiState) {
            is MyMediaUiState.Loading -> Box(modifier = Modifier.fillMaxSize()) {
                Text(text = "Verbinde mit dem Medienserver…", modifier = Modifier.align(Alignment.Center))
            }

            is MyMediaUiState.NeedsSetup -> EmbySetupForm(
                errorMessage = null,
                onSubmit = viewModel::submitSetup,
            )

            is MyMediaUiState.Error -> EmbySetupForm(
                errorMessage = state.message,
                onSubmit = viewModel::submitSetup,
            )

            is MyMediaUiState.Ready -> EmbyBrowser(
                viewModel = viewModel,
                onPlayVideo = onPlayVideo,
                onPlayAudio = onPlayAudio,
                onViewPhoto = onViewPhoto,
                onOpenMovieDetail = onOpenMovieDetail,
                onOpenSeriesDetail = onOpenSeriesDetail,
                onSetPlayed = onSetPlayed,
            )
        }
    }
}

@Composable
private fun EmbySetupForm(errorMessage: String?, onSubmit: (String, String, String) -> Unit) {
    var serverUrl by remember { mutableStateOf("") }
    var username by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }

    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(
            modifier = Modifier.width(480.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Text(text = "Medienserver verbinden (Emby oder Jellyfin)", style = MaterialTheme.typography.headlineSmall)
            Text(
                text = "Zugangsdaten deines Emby- oder Jellyfin-Servers für eigene Filme, Serien, Musik und Fotos.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            EmbyField(label = "Server-Adresse (z. B. 192.168.1.20:8096)", value = serverUrl, onValueChange = { serverUrl = it })
            EmbyField(label = "Benutzername", value = username, onValueChange = { username = it })
            EmbyField(label = "Passwort", value = password, onValueChange = { password = it }, isPassword = true)

            if (errorMessage != null) {
                Text(text = errorMessage, color = MaterialTheme.colorScheme.error)
            }

            Button(
                onClick = { onSubmit(serverUrl, username, password) },
                colors = StreamHubButtons.primary(),
                shape = StreamHubButtons.shape(),
            ) {
                Text(text = "Verbinden")
            }
        }
    }
}

@Composable
private fun EmbyField(
    label: String,
    value: String,
    onValueChange: (String) -> Unit,
    isPassword: Boolean = false,
) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(text = label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        StreamHubTextField(
            value = value,
            onValueChange = onValueChange,
            isPassword = isPassword,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
private fun EmbyBrowser(
    viewModel: MyMediaViewModel,
    onPlayVideo: (EmbyItem) -> Unit,
    onPlayAudio: (EmbyItem) -> Unit,
    onViewPhoto: (EmbyItem) -> Unit,
    onOpenMovieDetail: (EmbyItem) -> Unit,
    onOpenSeriesDetail: (EmbyItem) -> Unit,
    onSetPlayed: (EmbyItem, Boolean) -> Unit,
) {
    val libraries by viewModel.libraries.collectAsState()
    val selectedLibraryId by viewModel.selectedLibraryId.collectAsState()
    val pathStack by viewModel.pathStack.collectAsState()
    val items by viewModel.items.collectAsState()
    val isLoadingItems by viewModel.isLoadingItems.collectAsState()
    val gridFocusRequester = remember { FocusRequester() }
    val favoriteKeys by viewModel.favoriteKeys.collectAsState()
    var menuItem by remember { mutableStateOf<EmbyItem?>(null) }

    // Zurück aus dem Player: Gesehen-Haken/Fortschritt haben sich geändert.
    LaunchedEffect(Unit) { viewModel.refresh() }

    // Rückkehr aus Detail/Player/Fotos oder aus einem Unterordner: Raster und Fokus wie vorher.
    val itemsParentId by viewModel.itemsParentId.collectAsState()
    val initial = remember { viewModel.itemsParentId.value?.let { viewModel.gridPositions[it] } }
    val gridState = rememberLazyGridState(initial?.firstVisibleIndex ?: 0, initial?.firstVisibleOffset ?: 0)
    val restoreFocusRequester = remember { FocusRequester() }
    var restoreTarget by remember { mutableStateOf(initial?.itemId) }
    // Nur von Kacheln der aktuell gezeigten Ebene gesetzt; beim Ebenenwechsel zurückgesetzt.
    var focusedId by remember { mutableStateOf<String?>(null) }
    fun savePosition(parentId: String?) {
        val id = focusedId
        if (parentId == null || id == null) return
        viewModel.gridPositions[parentId] =
            GridPosition(parentId, id, gridState.firstVisibleItemIndex, gridState.firstVisibleItemScrollOffset)
    }
    DisposableEffect(Unit) {
        onDispose { savePosition(viewModel.itemsParentId.value) }
    }

    fun open(item: EmbyItem) {
        when {
            item.type == "Movie" -> onOpenMovieDetail(item)
            item.type == "Series" -> onOpenSeriesDetail(item)
            isEmbyContainer(item) -> {
                // Jetzt merken, solange der Ordner noch fokussiert ist - zurück landet dann auf ihm.
                savePosition(viewModel.itemsParentId.value)
                viewModel.openContainer(item)
            }
            item.type == "Audio" -> onPlayAudio(item)
            item.type == "Photo" -> onViewPhoto(item)
            else -> onPlayVideo(item)
        }
    }

    PrefetchGridImages(state = gridState, count = items.size) { index ->
        items.getOrNull(index)?.takeIf { it.hasImage }?.let { viewModel.buildImageUrl(it.id) }
    }

    // Ebenenwechsel: die neue Ebene beginnt dort, wo sie zuletzt stand (zurück aus einem
    // Unterordner), sonst oben.
    var shownParentId by remember { mutableStateOf(itemsParentId) }
    LaunchedEffect(itemsParentId) {
        if (itemsParentId == shownParentId) return@LaunchedEffect
        shownParentId = itemsParentId
        val position = itemsParentId?.let { viewModel.gridPositions[it] }
        focusedId = null
        restoreTarget = position?.itemId
        gridState.scrollToItem(position?.firstVisibleIndex ?: 0, position?.firstVisibleOffset ?: 0)
    }

    // Ohne explizite Fokus-Anforderung springt der D-Pad-Fokus nach jedem Bibliothekswechsel
    // oder Ordner-Drilldown unvorhersagbar irgendwohin (bis hin zur Kopfzeile) - Compose findet
    // in der neu zusammengesetzten Grid-Liste sonst kein sinnvolles Fokus-Ziel von selbst.
    // Schlüssel ist die geladene Ebene, nicht die Liste: der stille Neuabruf nach dem Player
    // (Gesehen-Haken) zog den Fokus sonst wieder auf die erste Kachel.
    // Die Kacheln entstehen erst nach der Messung des Rasters - deshalb über einige Frames so lange
    // anfordern, bis eine Kachel der neuen Ebene den Fokus wirklich meldet.
    val hasItems = items.isNotEmpty()
    LaunchedEffect(itemsParentId, hasItems) {
        if (!hasItems) return@LaunchedEffect
        val target = restoreTarget
        val index = items.indexOfFirst { it.id == target }
        if (target != null && index >= 0) {
            repeat(15) {
                withFrameNanos { }
                if (focusedId == target) {
                    restoreTarget = null
                    return@LaunchedEffect
                }
                // Nach dem Blättern in der Detailseite liegt der Film oft weit weg vom alten Stand.
                if (!gridState.bringIntoReach(index, GRID_COLUMNS)) runCatching { restoreFocusRequester.requestFocus() }
            }
        }
        restoreTarget = null
        repeat(15) {
            if (focusedId != null) return@LaunchedEffect
            runCatching { gridFocusRequester.requestFocus() }
            withFrameNanos { }
        }
    }

    Row(modifier = Modifier.fillMaxSize()) {
        LazyColumn(
            modifier = Modifier
                .width(260.dp)
                .fillMaxHeight()
                .background(MaterialTheme.colorScheme.surface),
            contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 12.dp, bottom = TvSafeArea.vertical),
        ) {
            items(libraries) { library ->
                SidebarItem(
                    label = library.name,
                    selected = library.id == selectedLibraryId && pathStack.isEmpty(),
                    onClick = { viewModel.selectLibrary(library.id) },
                )
            }
        }

        Column(modifier = Modifier.fillMaxSize()) {
            if (pathStack.isNotEmpty()) {
                Breadcrumb(pathStack = pathStack, onNavigate = viewModel::navigateToBreadcrumb)
            }

            Box(modifier = Modifier.fillMaxSize()) {
                when {
                    isLoadingItems && items.isEmpty() ->
                        Text(text = "Lädt…", modifier = Modifier.align(Alignment.Center))

                    items.isEmpty() ->
                        Text(text = "Keine Inhalte gefunden.", modifier = Modifier.align(Alignment.Center))

                    else -> LazyVerticalGrid(
                        state = gridState,
                        columns = GridCells.Fixed(GRID_COLUMNS),
                        modifier = Modifier.focusRequester(gridFocusRequester),
                        verticalArrangement = Arrangement.spacedBy(16.dp),
                        horizontalArrangement = Arrangement.spacedBy(16.dp),
                        contentPadding = PaddingValues(
                            start = 20.dp,
                            end = TvSafeArea.horizontal,
                            top = 16.dp,
                            bottom = TvSafeArea.vertical + 16.dp,
                        ),
                    ) {
                        // Mit Schlüssel: ohne ihn behielt beim Ebenenwechsel derselbe Platz den
                        // Fokus, und die Kachel meldete die neue Ebene nie als fokussiert.
                        items(items, key = { it.id }) { item ->
                            EmbyTile(
                                item = item,
                                imageUrl = if (item.hasImage) viewModel.buildImageUrl(item.id) else null,
                                onClick = { open(item) },
                                // Ordner lassen sich von der Startseite aus nicht wieder öffnen -
                                // dort gibt es deshalb kein Menü (und keinen Favoriten).
                                onLongClick = if (item.type in MediaFavoritesRepository.FAVORABLE_EMBY_TYPES) {
                                    { menuItem = item }
                                } else {
                                    null
                                },
                                onFocused = { focusedId = item.id },
                                modifier = if (item.id == restoreTarget) Modifier.focusRequester(restoreFocusRequester) else Modifier,
                            )
                        }
                    }
                }
            }
        }
    }

    menuItem?.let { item ->
        ContextMenu(
            title = item.name,
            subtitle = item.seriesName,
            actions = listOf(
                MenuAction(if (item.type == "Movie" || item.type == "Series") "Öffnen" else "Abspielen", R.drawable.ic_play) { open(item) },
                favoriteAction(MediaFavoriteEntity.embyKey(item.id) in favoriteKeys) { viewModel.toggleFavorite(item) },
            ) + (if (item.type != "Audio") watchedActions(item.played) { onSetPlayed(item, it) } else emptyList()),
            onDismiss = { menuItem = null },
        )
    }
}

@Composable
private fun Breadcrumb(pathStack: List<Pair<String, String>>, onNavigate: (Int) -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(start = 20.dp, end = TvSafeArea.horizontal, top = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            text = "Bibliothek",
            color = MaterialTheme.colorScheme.primary,
            style = MaterialTheme.typography.labelLarge,
            modifier = Modifier.padding(4.dp),
        )
        pathStack.forEachIndexed { index, (_, name) ->
            Text(text = "›", color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(4.dp))
            Text(
                text = name,
                style = MaterialTheme.typography.labelLarge,
                color = if (index == pathStack.lastIndex) {
                    MaterialTheme.colorScheme.onSurface
                } else {
                    MaterialTheme.colorScheme.primary
                },
                modifier = Modifier.padding(4.dp),
            )
        }
    }
}
