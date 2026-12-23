package tv.streamhub.feature.series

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
import tv.streamhub.core.database.SeriesEntity
import tv.streamhub.core.designsystem.watchedActions
import tv.streamhub.core.repository.SeriesUpdates
import tv.streamhub.core.designsystem.ContextMenu
import tv.streamhub.core.designsystem.MediaTile
import tv.streamhub.core.network.usablePlot
import tv.streamhub.core.designsystem.MenuAction
import tv.streamhub.core.designsystem.SidebarItem
import tv.streamhub.feature.common.providerSections
import tv.streamhub.feature.livetv.FAVORITES_CATEGORY_ID
import tv.streamhub.core.designsystem.TvSafeArea
import tv.streamhub.core.designsystem.favoriteAction
import tv.streamhub.core.designsystem.formatRating
import tv.streamhub.core.repository.MediaFavoritesRepository
import tv.streamhub.core.repository.SeriesWatchIndex
import tv.streamhub.core.repository.isFavorite
import tv.streamhub.core.repository.seriesWatchState
import tv.streamhub.core.repository.startedFraction
import tv.streamhub.core.repository.watchedBadge
import tv.streamhub.feature.common.AppHeader
import tv.streamhub.feature.common.AppSection
import tv.streamhub.feature.common.CatalogInfoPanel
import tv.streamhub.feature.common.CatalogToolbar
import tv.streamhub.feature.common.GridPosition
import tv.streamhub.feature.common.PrefetchGridImages
import tv.streamhub.feature.common.splitGenres
import kotlinx.coroutines.delay

@Composable
fun SeriesListScreen(
    viewModel: SeriesViewModel,
    /** Lieblingsserien mit neuen Folgen: Serien-ID -> Anzahl (SeriesUpdates). */
    newEpisodeCounts: Map<Int, Int>,
    /** Anteil gesehener Folgen je Serie (soweit ihre Folgen bekannt sind). */
    seriesWatch: SeriesWatchIndex,
    onSetWatched: (SeriesEntity, Boolean) -> Unit,
    onSeriesSelected: (SeriesEntity) -> Unit,
    onNavigateSection: (AppSection) -> Unit,
    onSearch: () -> Unit,
) {
    val categories by viewModel.categories.collectAsState()
    val providerLabels by viewModel.providerLabels.collectAsState()
    val series by viewModel.series.collectAsState()
    val selectedCategoryId by viewModel.selectedCategoryId.collectAsState()
    val isSyncing by viewModel.isSyncing.collectAsState()
    val syncError by viewModel.syncError.collectAsState()
    val sidebarFocusRequester = remember { FocusRequester() }
    var inSidebar by remember { mutableStateOf(false) }
    val favoriteKeys by viewModel.favoriteKeys.collectAsState()
    // Langes OK auf einer Kachel: kleines Menü mit "Öffnen" und Favorit an/aus.
    var menuItem by remember { mutableStateOf<SeriesEntity?>(null) }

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

    PrefetchGridImages(state = gridState, count = series.size) { series.getOrNull(it)?.cover }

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
        // Zurück aus dem Detail: auf die zuletzt gewählte Serie. Die Kachel entsteht erst nach der
        // Messung des Rasters - deshalb so lange anfordern, bis sie den Fokus wirklich meldet.
        val target = restore?.itemId
        if (target != null && series.any { it.seriesId == target }) {
            repeat(15) {
                withFrameNanos { }
                if (focusedId == target) return@LaunchedEffect
                runCatching { restoreFocusRequester.requestFocus() }
            }
        }
        runCatching { sidebarFocusRequester.requestFocus() }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        AppHeader(
            currentSection = AppSection.SERIES,
            onNavigateSection = onNavigateSection,
            onSearch = onSearch,
        )

        // Eigene Fokusgruppe und die Leiste über den Titeln übersprungen, solange man in den Kategorien steht:
        // Rechts von den obersten führt sonst zu den Reitern der Kopfzeile oder zu "Nur ungesehene" - beides
        // liegt näher als die erste Kachel unter der Beschreibung.
        Row(modifier = Modifier.fillMaxSize().focusGroup()) {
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
                if (series.isNotEmpty() || hiddenCount > 0) {
                    CatalogToolbar(
                        countLabel = when {
                            hiddenCount > 0 -> "${series.size} von ${series.size + hiddenCount} Serien"
                            series.size == 1 -> "1 Serie"
                            else -> "${series.size} Serien"
                        },
                        sort = sort,
                        onSortSelected = viewModel::setSort,
                        unwatchedOnly = unwatchedOnly,
                        onUnwatchedOnlyChange = viewModel::setUnwatchedOnly,
                            addedLabel = "Zuletzt aktualisiert",
                        modifier = Modifier
                            .focusProperties { canFocus = !inSidebar || series.isEmpty() }
                            .padding(start = 20.dp, end = TvSafeArea.horizontal, top = 10.dp),
                    )
                }
                if (series.isNotEmpty()) {
                    SeriesInfoPanel(viewModel = viewModel, series = series, focusedIdState = focusedIdState)
                }
                Box(modifier = Modifier.fillMaxSize()) {
                    when {
                        isSyncing && series.isEmpty() ->
                            Text(text = "Lädt Serien…", modifier = Modifier.align(Alignment.Center))

                        syncError != null && series.isEmpty() ->
                            Text(text = "Fehler beim Laden: $syncError", modifier = Modifier.align(Alignment.Center))

                        series.isEmpty() && hiddenCount > 0 ->
                            Text(
                                text = "Alles gesehen - „Nur ungesehene“ oben ausschalten zeigt alle.",
                                modifier = Modifier.align(Alignment.Center),
                            )

                        series.isEmpty() ->
                            Text(text = "Keine Serien in dieser Kategorie.", modifier = Modifier.align(Alignment.Center))

                        else -> LazyVerticalGrid(
                            state = gridState,
                            columns = GridCells.Fixed(6),
                            verticalArrangement = Arrangement.spacedBy(16.dp),
                            horizontalArrangement = Arrangement.spacedBy(16.dp),
                            contentPadding = PaddingValues(
                                start = 20.dp,
                                end = TvSafeArea.horizontal,
                                top = 10.dp,
                                bottom = TvSafeArea.vertical + 16.dp,
                            ),
                        ) {
                            items(series) { item ->
                                MediaTile(
                                    title = item.name,
                                    imageUrl = item.cover,
                                    rating = formatRating(item.rating),
                                    badge = newEpisodeCounts[item.seriesId]?.let { SeriesUpdates.SHORT_LABEL }
                                        ?: watchedBadge(seriesWatch.fraction(item.seriesId, item.name), compact = true),
                                    progress = startedFraction(seriesWatch.fraction(item.seriesId, item.name)),
                                    onClick = { onSeriesSelected(item) },
                                    onLongClick = { menuItem = item },
                                    onFocused = { focusedId = item.seriesId },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .then(if (item.seriesId == restore?.itemId) Modifier.focusRequester(restoreFocusRequester) else Modifier),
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
                MenuAction("Öffnen", R.drawable.ic_play) { onSeriesSelected(item) },
                favoriteAction(favoriteKeys.isFavorite(MediaFavoritesRepository.forSeries(item))) { viewModel.toggleFavorite(item) },
            ) + watchedActions(seriesWatchState(seriesWatch.fraction(item.seriesId, item.name))) { onSetWatched(item, it) },
            onDismiss = { menuItem = null },
        )
    }
}

/** Handlung der markierten Serie (aus dem Katalog), Genre und Staffeln werden nachgeladen. */
@Composable
private fun SeriesInfoPanel(viewModel: SeriesViewModel, series: List<SeriesEntity>, focusedIdState: State<Int?>) {
    val focusedId = focusedIdState.value
    val info by viewModel.info.collectAsState()
    LaunchedEffect(focusedId) {
        val id = focusedId ?: return@LaunchedEffect
        delay(INFO_DELAY_MS)
        viewModel.loadInfo(id)
    }
    val item = remember(focusedId, series) { series.firstOrNull { it.seriesId == focusedId } }
    val detail = item?.let { info[it.seriesId] }
    // Ein leerer Text im Katalog darf die Beschreibung aus den Details nicht verdecken.
    val plot = usablePlot(item?.plot) ?: detail?.plot
    val seasons = detail?.episodesBySeason?.keys?.count { it > 0 } ?: 0
    val episodes = detail?.episodesBySeason?.values?.sumOf { it.size } ?: 0
    CatalogInfoPanel(
        title = item?.name,
        meta = listOfNotNull(
            detail?.releaseDate?.take(4),
            when {
                seasons > 1 -> "$seasons Staffeln"
                episodes > 0 -> "$episodes Folgen"
                else -> null
            },
        ) + splitGenres(detail?.genre, max = 2),
        plot = plot,
        plotSource = detail?.plotSource,
        loading = item != null && plot == null && detail == null,
        modifier = Modifier.padding(start = 20.dp, end = TvSafeArea.horizontal, top = 8.dp),
    )
}

/** So lange muss eine Serie markiert sein, bevor ihre Angaben geladen werden - beim Durchscrollen nicht. */
private const val INFO_DELAY_MS = 450L
