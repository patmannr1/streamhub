package tv.streamhub.feature.vod

import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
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
import androidx.compose.runtime.State
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.unit.dp
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import tv.streamhub.R
import tv.streamhub.core.database.VodItemEntity
import tv.streamhub.core.designsystem.ContextMenu
import tv.streamhub.core.designsystem.MediaTile
import tv.streamhub.core.designsystem.MenuAction
import tv.streamhub.core.designsystem.SidebarItem
import tv.streamhub.feature.common.providerSections
import tv.streamhub.feature.livetv.FAVORITES_CATEGORY_ID
import tv.streamhub.core.designsystem.TvSafeArea
import tv.streamhub.core.designsystem.favoriteAction
import tv.streamhub.core.designsystem.formatRating
import tv.streamhub.core.designsystem.watchedActions
import tv.streamhub.core.repository.MediaFavoritesRepository
import tv.streamhub.core.repository.WATCHED_FRACTION
import tv.streamhub.core.repository.isFavorite
import tv.streamhub.core.repository.startedFraction
import tv.streamhub.core.repository.vodFraction
import tv.streamhub.core.repository.watchedBadge
import tv.streamhub.feature.common.AppHeader
import tv.streamhub.feature.common.AppSection
import tv.streamhub.feature.common.CatalogInfoPanel
import tv.streamhub.feature.common.CatalogToolbar
import tv.streamhub.feature.common.GridPosition
import tv.streamhub.feature.common.PrefetchGridImages
import tv.streamhub.feature.common.bringIntoReach
import tv.streamhub.feature.common.splitGenres
import kotlinx.coroutines.delay

private const val GRID_COLUMNS = 6

@Composable
fun VodScreen(
    viewModel: VodViewModel,
    /** Gesehen-Stand je Film ("vod_…" → Anteil), aus dem Verlauf. */
    watchProgress: Map<String, Float>,
    onSetWatched: (VodItemEntity, Boolean) -> Unit,
    onItemSelected: (VodItemEntity) -> Unit,
    onNavigateSection: (AppSection) -> Unit,
    onSearch: () -> Unit,
) {
    val categories by viewModel.categories.collectAsState()
    val providerLabels by viewModel.providerLabels.collectAsState()
    val items by viewModel.items.collectAsState()
    val selectedCategoryId by viewModel.selectedCategoryId.collectAsState()
    val isSyncing by viewModel.isSyncing.collectAsState()
    val syncError by viewModel.syncError.collectAsState()
    val sidebarFocusRequester = remember { FocusRequester() }
    var inSidebar by remember { mutableStateOf(false) }
    val favoriteKeys by viewModel.favoriteKeys.collectAsState()
    // Langes OK auf einer Kachel: kleines Menü mit "Öffnen" und Favorit an/aus.
    var menuItem by remember { mutableStateOf<VodItemEntity?>(null) }

    // Rückkehr aus dem Detail: Raster und Fokus wie vorher, sofern die Kategorie noch dieselbe ist.
    val restore = remember { viewModel.gridPosition?.takeIf { it.categoryId == viewModel.selectedCategoryId.value } }
    val gridState = rememberLazyGridState(restore?.firstVisibleIndex ?: 0, restore?.firstVisibleOffset ?: 0)
    val restoreFocusRequester = remember { FocusRequester() }
    // Eigenes State-Objekt: die Infoleiste liest es, ohne den ganzen Screen bei jedem Fokuswechsel neu zu zeichnen.
    val focusedIdState = remember { mutableStateOf<Int?>(null) }
    var focusedId by focusedIdState
    DisposableEffect(Unit) {
        onDispose {
            val categoryId = viewModel.selectedCategoryId.value
            val id = focusedId
            viewModel.gridPosition = if (categoryId != null && id != null) {
                GridPosition(categoryId, id, gridState.firstVisibleItemIndex, gridState.firstVisibleItemScrollOffset)
            } else {
                null
            }
        }
    }

    PrefetchGridImages(state = gridState, count = items.size) { items.getOrNull(it)?.streamIcon }

    // Neue Sortierung oder neuer Filter beginnt ebenfalls oben.
    val sort by viewModel.sort.collectAsState()
    val unwatchedOnly by viewModel.unwatchedOnly.collectAsState()
    val hiddenCount by viewModel.hiddenCount.collectAsState()
    var shownSort by remember { mutableStateOf(sort to unwatchedOnly) }
    LaunchedEffect(sort, unwatchedOnly) {
        if ((sort to unwatchedOnly) != shownSort) {
            shownSort = sort to unwatchedOnly
            focusedId = null
            gridState.scrollToItem(0)
        }
    }

    // Neue Kategorie beginnt oben statt an der Scrollposition der vorherigen.
    var shownCategoryId by remember { mutableStateOf(selectedCategoryId) }
    LaunchedEffect(selectedCategoryId) {
        if (selectedCategoryId != shownCategoryId) {
            shownCategoryId = selectedCategoryId
            focusedId = null
            gridState.scrollToItem(0)
        }
    }

    // Ohne explizite Fokus-Anforderung bleibt der D-Pad-Fokus beim Betreten dieses Screens auf dem
    // zuletzt fokussierten Header-Tab stehen, statt in den Inhalt zu springen (gleicher Fix wie
    // bereits bei EmbyBrowser/MyMediaScreen nötig).
    // Nur beim ersten Laden, nicht bei jeder Änderung der Liste - sonst riss das Hinzufügen des
    // ersten Favoriten ("★ Favoriten" erscheint) den Fokus aus dem Raster in die Seitenleiste.
    val hasCategories = categories.isNotEmpty()
    LaunchedEffect(hasCategories) {
        if (!hasCategories) return@LaunchedEffect
        // Zurück aus dem Detail: auf den zuletzt gewählten Film. Die Kachel entsteht erst nach der
        // Messung des Rasters - deshalb so lange anfordern, bis sie den Fokus wirklich meldet.
        val target = restore?.itemId
        val index = items.indexOfFirst { it.streamId == target }
        if (target != null && index >= 0) {
            repeat(15) {
                withFrameNanos { }
                if (focusedId == target) return@LaunchedEffect
                // Nach dem Blättern in der Detailseite liegt der Film oft weit weg vom alten Stand.
                if (!gridState.bringIntoReach(index, GRID_COLUMNS)) runCatching { restoreFocusRequester.requestFocus() }
            }
        }
        runCatching { sidebarFocusRequester.requestFocus() }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        AppHeader(
            currentSection = AppSection.VOD,
            onNavigateSection = onNavigateSection,
            onSearch = onSearch,
        )

        // Eigene Fokusgruppe und die Leiste über den Titeln übersprungen, solange man in den Kategorien steht:
        // Rechts von den obersten führt sonst zu den Reitern der Kopfzeile oder zu "Nur ungesehene" - beides
        // liegt näher als die erste Kachel unter der Beschreibung.
        Row(modifier = Modifier.fillMaxSize().focusGroup()) {
            // contentPadding statt äußerem padding: fokussierte Zeilen skalieren leicht und würden
            // am Rand der LazyColumn sonst abgeschnitten.
            LazyColumn(
                modifier = Modifier
                    .width(260.dp)
                    .fillMaxHeight()
                    .background(MaterialTheme.colorScheme.surface)
                    .onFocusChanged { inSidebar = it.hasFocus }
                    .focusRequester(sidebarFocusRequester),
                contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 12.dp, bottom = TvSafeArea.vertical),
            ) {
                providerSections(
                    categories = categories,
                    labels = providerLabels,
                    categoryId = { it.categoryId },
                    onTop = { it.categoryId == FAVORITES_CATEGORY_ID },
                ) { category ->
                    SidebarItem(
                        label = category.categoryName,
                        selected = category.categoryId == selectedCategoryId,
                        onClick = { viewModel.selectCategory(category.categoryId) },
                    )
                }
            }

            Column(modifier = Modifier.fillMaxSize()) {
                // Auch wenn der Filter alles ausblendet - sonst käme man nicht mehr an den Schalter.
                if (items.isNotEmpty() || hiddenCount > 0) {
                    CatalogToolbar(
                        countLabel = when {
                            hiddenCount > 0 -> "${items.size} von ${items.size + hiddenCount} Filmen"
                            items.size == 1 -> "1 Film"
                            else -> "${items.size} Filme"
                        },
                        sort = sort,
                        onSortSelected = viewModel::setSort,
                        unwatchedOnly = unwatchedOnly,
                        onUnwatchedOnlyChange = viewModel::setUnwatchedOnly,
                        modifier = Modifier
                            .focusProperties { canFocus = !inSidebar || items.isEmpty() }
                            .padding(start = 20.dp, end = TvSafeArea.horizontal, top = 10.dp),
                    )
                }
                if (items.isNotEmpty()) {
                    VodInfoPanel(viewModel = viewModel, items = items, focusedIdState = focusedIdState)
                }
                Box(modifier = Modifier.fillMaxSize()) {
                    when {
                        isSyncing && items.isEmpty() ->
                            Text(text = "Lädt Filme…", modifier = Modifier.align(Alignment.Center))

                        syncError != null && items.isEmpty() ->
                            Text(text = "Fehler beim Laden: $syncError", modifier = Modifier.align(Alignment.Center))

                        items.isEmpty() && hiddenCount > 0 ->
                            Text(
                                text = "Alles gesehen - „Nur ungesehene“ oben ausschalten zeigt alle.",
                                modifier = Modifier.align(Alignment.Center),
                            )

                        items.isEmpty() ->
                            Text(text = "Keine Filme in dieser Kategorie.", modifier = Modifier.align(Alignment.Center))

                        else -> LazyVerticalGrid(
                            state = gridState,
                            columns = GridCells.Fixed(GRID_COLUMNS),
                            verticalArrangement = Arrangement.spacedBy(16.dp),
                            horizontalArrangement = Arrangement.spacedBy(16.dp),
                            contentPadding = PaddingValues(
                                start = 20.dp,
                                end = TvSafeArea.horizontal,
                                top = 10.dp,
                                bottom = TvSafeArea.vertical + 16.dp,
                            ),
                        ) {
                            items(items) { item ->
                                MediaTile(
                                    title = item.name,
                                    imageUrl = item.streamIcon,
                                    rating = formatRating(item.rating),
                                    badge = watchedBadge(watchProgress.vodFraction(item.streamId, item.name), compact = item.rating != null),
                                    progress = startedFraction(watchProgress.vodFraction(item.streamId, item.name)),
                                    onClick = { onItemSelected(item) },
                                    onLongClick = { menuItem = item },
                                    onFocused = { focusedId = item.streamId },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .then(if (item.streamId == restore?.itemId) Modifier.focusRequester(restoreFocusRequester) else Modifier),
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    menuItem?.let { item ->
        ContextMenu(
            title = item.name,
            actions = listOf(
                MenuAction("Öffnen", R.drawable.ic_play) { onItemSelected(item) },
                favoriteAction(favoriteKeys.isFavorite(MediaFavoritesRepository.forVod(item))) { viewModel.toggleFavorite(item) },
            ) + watchedActions((watchProgress.vodFraction(item.streamId, item.name) ?: 0f) >= WATCHED_FRACTION) {
                onSetWatched(item, it)
            },
            onDismiss = { menuItem = null },
        )
    }
}

/** Handlung des markierten Films - nachgeladen, sobald man kurz auf ihm verweilt. */
@Composable
private fun VodInfoPanel(viewModel: VodViewModel, items: List<VodItemEntity>, focusedIdState: State<Int?>) {
    val focusedId = focusedIdState.value
    val info by viewModel.info.collectAsState()
    LaunchedEffect(focusedId) {
        val id = focusedId ?: return@LaunchedEffect
        delay(INFO_DELAY_MS)
        viewModel.loadInfo(id)
    }
    val item = remember(focusedId, items) { items.firstOrNull { it.streamId == focusedId } }
    val detail = item?.let { info[it.streamId] }
    CatalogInfoPanel(
        title = item?.name,
        meta = listOfNotNull(detail?.releaseDate?.take(4)) + splitGenres(detail?.genre, max = 2) + listOfNotNull(detail?.duration),
        plot = detail?.plot,
        plotSource = detail?.plotSource,
        loading = item != null && detail == null,
        modifier = Modifier.padding(start = 20.dp, end = TvSafeArea.horizontal, top = 8.dp),
    )
}

/** So lange muss ein Film markiert sein, bevor seine Beschreibung geladen wird - beim Durchscrollen nicht. */
private const val INFO_DELAY_MS = 350L
