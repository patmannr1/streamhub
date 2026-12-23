package tv.streamhub.feature.livetv

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Card
import androidx.tv.material3.CardDefaults
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import androidx.compose.ui.res.painterResource
import androidx.tv.material3.Icon
import tv.streamhub.R
import tv.streamhub.core.database.ListPrefEntity
import tv.streamhub.core.database.LiveCategoryEntity
import tv.streamhub.core.database.LiveChannelEntity
import tv.streamhub.core.designsystem.ChannelLogo
import tv.streamhub.core.designsystem.ProgressBar
import tv.streamhub.core.designsystem.SidebarItem
import tv.streamhub.core.provider.ProviderIds
import tv.streamhub.feature.common.providerSectionIndex
import tv.streamhub.feature.common.providerSections
import tv.streamhub.core.designsystem.StreamHubFocus
import tv.streamhub.core.designsystem.StreamHubShapes
import tv.streamhub.core.designsystem.TvSafeArea
import tv.streamhub.core.designsystem.slowMarquee
import tv.streamhub.core.repository.NowPlayingInfo
import tv.streamhub.core.settings.LocalAppSettings
import tv.streamhub.core.settings.channelLabel
import tv.streamhub.feature.common.AppHeader
import tv.streamhub.feature.common.AppSection
import tv.streamhub.feature.common.HeaderIconButton
import tv.streamhub.feature.common.MiniPlayerSlot
import tv.streamhub.feature.common.MoveDirection
import tv.streamhub.feature.common.MovingOverlay
import tv.streamhub.feature.common.TileMoverEffects
import tv.streamhub.feature.common.keepPosition
import tv.streamhub.feature.common.movableTile
import tv.streamhub.feature.common.moveKeys
import tv.streamhub.feature.common.moveTile
import tv.streamhub.feature.common.rememberTileMover
import tv.streamhub.core.designsystem.ContextMenu
import tv.streamhub.core.designsystem.MenuAction
import tv.streamhub.core.designsystem.favoriteAction
import tv.streamhub.core.livetv.ChannelGroup
import tv.streamhub.core.livetv.FavoriteOrder
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull

/** So lange wartet die Seitenleiste auf die Startkategorie, bevor sie oben beginnt. */
private const val START_CATEGORY_WAIT_MS = 1_000L

/** So viele Zeilen stehen über der gewählten Kategorie, wenn die Seitenleiste zu ihr springt. */
private const val SIDEBAR_LEAD_ROWS = 4

@OptIn(FlowPreview::class)
@Composable
fun LiveTvScreen(
    viewModel: LiveTvViewModel,
    /** Läuft ein Sender als Mini-Player weiter: sein Name - rechts ist dann Platz für das Bild. */
    miniPlayerTitle: String?,
    onMiniPlayerFullscreen: () -> Unit,
    onChannelSelected: (LiveChannelEntity) -> Unit,
    onOpenGuide: () -> Unit,
    onNavigateSection: (AppSection) -> Unit,
    onSearch: () -> Unit,
) {
    val categories by viewModel.categories.collectAsState()
    val savedGroups by viewModel.channelGroups.collectAsState()
    val selectedCategoryId by viewModel.selectedCategoryId.collectAsState()
    val isSyncing by viewModel.isSyncing.collectAsState()
    val syncError by viewModel.syncError.collectAsState()
    val nowPlaying by viewModel.nowPlaying.collectAsState()
    val favoriteIds by viewModel.favoriteIds.collectAsState()
    val archiveCapable by viewModel.archiveCapableIds.collectAsState()
    // Langes OK auf einer Senderkachel: kleines Menü statt sofortigem Favoriten-Umschalten.
    var menuGroup by remember { mutableStateOf<ChannelGroup?>(null) }
    // Langes OK auf einer Kategorie: anheften oder ausblenden.
    var menuCategory by remember { mutableStateOf<LiveCategoryEntity?>(null) }
    val listPrefs by viewModel.listPrefs.collectAsState()
    val providerLabels by viewModel.providerLabels.collectAsState()
    val sidebarFocusRequester = remember { FocusRequester() }
    val selectedFocusRequester = remember { FocusRequester() }
    val sidebarState = rememberLazyListState()
    fun isPinned(category: LiveCategoryEntity) = listPrefs[ListPrefEntity.categoryKey(category.categoryId)]?.pinned == true
    val gridFocusRequester = remember { FocusRequester() }
    val gridState = rememberLazyGridState()
    // Mit Mini-Player rechts drei statt fünf Spalten.
    val columns = if (miniPlayerTitle != null) 3 else 5
    // Lieblingssender verschieben (langes OK → Verschieben) - Schlüssel ist die gezeigte Variante.
    val showsFavorites = selectedCategoryId == FAVORITES_CATEGORY_ID
    val favoriteMover = rememberTileMover(onSave = viewModel::arrangeFavorites)
    val groups = remember(savedGroups, favoriteMover.order, showsFavorites) {
        if (showsFavorites) FavoriteOrder.sort(savedGroups, favoriteMover.order.orEmpty()) { it.best.streamId } else savedGroups
    }
    TileMoverEffects(favoriteMover, saved = savedGroups.map { it.best.streamId }, shown = groups.map { it.best.streamId })
    fun moveFavorite(direction: MoveDirection) {
        val order = groups.map { it.best.streamId }
        val moved = moveTile(order, favoriteMover.moving ?: return, direction, columns = columns)
        if (moved == order) return
        gridState.keepPosition()
        favoriteMover.arrange(moved)
    }
    // Nach dem Ausblenden verschwindet das fokussierte Element - ohne Ersatz sprang der Fokus in die
    // Kopfzeile. Stattdessen zurück in die Seitenleiste bzw. ins Raster (jeweils erstes Element).
    var refocus by remember { mutableStateOf<FocusRequester?>(null) }
    LaunchedEffect(refocus) {
        val target = refocus ?: return@LaunchedEffect
        repeat(10) {
            withFrameNanos { }
            if (runCatching { target.requestFocus() }.isSuccess) {
                refocus = null
                return@LaunchedEffect
            }
        }
        refocus = null
    }

    // Neue Kategorie beginnt oben statt an der Scrollposition der vorherigen.
    LaunchedEffect(selectedCategoryId) {
        gridState.scrollToItem(0)
    }

    // "Jetzt läuft" nur für sichtbare Kacheln (+ zwei Reihen Vorlauf), sobald das Scrollen ruht.
    LaunchedEffect(gridState, groups) {
        if (groups.isEmpty()) return@LaunchedEffect
        snapshotFlow {
            val visible = gridState.layoutInfo.visibleItemsInfo
            (visible.firstOrNull()?.index ?: 0) to (visible.lastOrNull()?.index ?: 0)
        }
            .distinctUntilChanged()
            .debounce(250)
            .collect { (first, last) ->
                val from = first.coerceIn(0, groups.lastIndex)
                val to = (last + 10).coerceIn(0, groups.lastIndex)
                if (to >= from) viewModel.ensureNowPlaying(groups.subList(from, to + 1).map { it.best.streamId })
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
        // Zurück aus dem Player: die Seitenleiste steht wieder bei der gewählten Kategorie, nicht ganz oben.
        // Beim allerersten Mal wird die Startkategorie gerade erst bestimmt.
        val selected = withTimeoutOrNull(START_CATEGORY_WAIT_MS) { snapshotFlow { selectedCategoryId }.filterNotNull().first() }
        val row = if (selected == null || selected == FAVORITES_CATEGORY_ID) {
            null
        } else {
            providerSectionIndex(categories, providerLabels, { it.categoryId }, ::isPinned, selected)
        }
        if (row != null) {
            // +1 für die Favoriten darüber; ein paar Zeilen Vorlauf, damit man sieht, was davor kommt.
            sidebarState.scrollToItem((row + 1 - SIDEBAR_LEAD_ROWS).coerceAtLeast(0))
            repeat(10) {
                withFrameNanos { }
                if (runCatching { selectedFocusRequester.requestFocus() }.isSuccess) return@LaunchedEffect
            }
        }
        runCatching { sidebarFocusRequester.requestFocus() }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        AppHeader(
            currentSection = AppSection.LIVE_TV,
            onNavigateSection = onNavigateSection,
            onSearch = onSearch,
        ) {
            HeaderIconButton(
                iconRes = R.drawable.ic_guide,
                contentDescription = "Programmübersicht",
                onClick = onOpenGuide,
            )
        }

        Row(modifier = Modifier.fillMaxSize()) {
            LazyColumn(
                state = sidebarState,
                modifier = Modifier
                    .width(260.dp)
                    .fillMaxHeight()
                    .background(MaterialTheme.colorScheme.surface)
                    .focusRequester(sidebarFocusRequester),
                contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 12.dp, bottom = TvSafeArea.vertical),
            ) {
                item(key = FAVORITES_CATEGORY_ID) {
                    SidebarItem(
                        label = "★  Favoriten",
                        selected = selectedCategoryId == FAVORITES_CATEGORY_ID,
                        onClick = { viewModel.selectCategory(FAVORITES_CATEGORY_ID) },
                    )
                }
                providerSections(
                    categories = categories,
                    labels = providerLabels,
                    categoryId = { it.categoryId },
                    onTop = ::isPinned,
                    key = { it.categoryId },
                ) { category ->
                    SidebarItem(
                        label = if (isPinned(category)) "↑  ${category.categoryName}" else category.categoryName,
                        selected = category.categoryId == selectedCategoryId,
                        onClick = { viewModel.selectCategory(category.categoryId) },
                        onLongClick = { menuCategory = category },
                        modifier = if (category.categoryId == selectedCategoryId) Modifier.focusRequester(selectedFocusRequester) else Modifier,
                    )
                }
            }

            Box(modifier = Modifier.weight(1f).fillMaxHeight()) {
                when {
                    isSyncing && groups.isEmpty() ->
                        Text(text = "Lädt Senderliste…", modifier = Modifier.align(Alignment.Center))

                    syncError != null && groups.isEmpty() ->
                        Text(text = "Fehler beim Laden: $syncError", modifier = Modifier.align(Alignment.Center))

                    groups.isEmpty() && showsFavorites ->
                        Text(
                            text = "Noch keine Favoriten.\nOK auf einem Sender gedrückt halten - oder im Player „Favorit“ wählen.",
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.align(Alignment.Center),
                        )

                    groups.isEmpty() ->
                        Text(text = "Keine Sender in dieser Kategorie.", modifier = Modifier.align(Alignment.Center))

                    else -> LazyVerticalGrid(
                        state = gridState,
                        modifier = Modifier.focusRequester(gridFocusRequester).moveKeys(favoriteMover, ::moveFavorite),
                        columns = GridCells.Fixed(columns),
                        verticalArrangement = Arrangement.spacedBy(16.dp),
                        horizontalArrangement = Arrangement.spacedBy(16.dp),
                        contentPadding = PaddingValues(
                            start = 20.dp,
                            end = if (miniPlayerTitle != null) 12.dp else TvSafeArea.horizontal,
                            top = 16.dp,
                            bottom = TvSafeArea.vertical + 16.dp,
                        ),
                    ) {
                        // Eine Kachel pro Sender: gespielt wird die beste Variante, die übrigen
                        // (720p, Web, low bit ...) sind im Player unter "Qualität" erreichbar.
                        items(groups, key = { it.key }) { group ->
                            ChannelTile(
                                channel = group.best,
                                displayName = group.label,
                                variantHint = if (group.variants.size > 1) "+${group.variants.size - 1}" else null,
                                nowPlaying = nowPlaying[group.best.streamId],
                                isFavorite = group.variants.any { it.streamId in favoriteIds },
                                hasArchive = group.best.streamId in archiveCapable,
                                moving = group.best.streamId == favoriteMover.moving,
                                onClick = { if (favoriteMover.moving != null) favoriteMover.finish() else onChannelSelected(group.best) },
                                onLongClick = { if (favoriteMover.moving != null) favoriteMover.finish() else menuGroup = group },
                                modifier = movableTile(favoriteMover, group.best.streamId),
                            )
                        }
                    }
                }
            }

            if (miniPlayerTitle != null) {
                MiniPlayerColumn(
                    title = miniPlayerTitle,
                    onFullscreen = onMiniPlayerFullscreen,
                    modifier = Modifier.width(300.dp).fillMaxHeight(),
                )
            }
        }
    }
    menuGroup?.let { group ->
        ContextMenu(
            title = group.label,
            subtitle = if (group.variants.size > 1) "${group.variants.size} Qualitätsvarianten" else null,
            actions = listOfNotNull(
                MenuAction("Ansehen", R.drawable.ic_play) { onChannelSelected(group.best) },
                MenuAction("Verschieben", R.drawable.ic_sort) { favoriteMover.start(group.best.streamId) }
                    .takeIf { showsFavorites && groups.size > 1 },
                favoriteAction(group.variants.any { it.streamId in favoriteIds }) { viewModel.toggleFavorite(group) },
                MenuAction("Sender ausblenden", R.drawable.ic_close) {
                    viewModel.hideChannel(group)
                    refocus = gridFocusRequester
                },
            ),
            onDismiss = { menuGroup = null },
        )
    }

    menuCategory?.let { category ->
        val pinned = listPrefs[ListPrefEntity.categoryKey(category.categoryId)]?.pinned == true
        ContextMenu(
            title = category.categoryName,
            subtitle = listOfNotNull("Kategorie", providerLabels[ProviderIds.slotOf(category.categoryId)]).joinToString(" · "),
            actions = listOf(
                MenuAction(if (pinned) "Nicht mehr oben anheften" else "Ganz nach oben", R.drawable.ic_arrow_upward) {
                    viewModel.setCategoryPinned(category, !pinned)
                },
                MenuAction("Kategorie ausblenden", R.drawable.ic_close) {
                    viewModel.hideCategory(category)
                    refocus = sidebarFocusRequester
                },
            ),
            onDismiss = { menuCategory = null },
        )
    }
}

@Composable
private fun ChannelTile(
    channel: LiveChannelEntity,
    displayName: String,
    /** "+2" = zwei weitere Qualitätsvarianten im Player wählbar; null bei Einzelsendern. Bewusst kurz - neben dem Logo ist kaum Platz. */
    variantHint: String?,
    nowPlaying: NowPlayingInfo?,
    isFavorite: Boolean,
    /** Zurückspulbar - eigenes Archiv oder über den Zwilling in einer anderen Kategorie. */
    hasArchive: Boolean,
    /** Wird gerade verschoben - dann liegen Pfeile und "OK" darüber. */
    moving: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var focused by remember { mutableStateOf(false) }
    Card(
        onClick = onClick,
        onLongClick = onLongClick,
        // Fast quadratisch: Logo + Sendername + Sendungstitel + Fortschrittsbalken brauchen die
        // Höhe, bei 1.15 wurde der Balken unten abgeschnitten.
        modifier = modifier
            .fillMaxWidth()
            .aspectRatio(1.02f)
            .onFocusChanged { focused = it.isFocused },
        shape = CardDefaults.shape(shape = StreamHubShapes.tile),
        colors = CardDefaults.colors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant,
            contentColor = MaterialTheme.colorScheme.onSurface,
            focusedContainerColor = MaterialTheme.colorScheme.surfaceVariant,
            focusedContentColor = MaterialTheme.colorScheme.onSurface,
        ),
        scale = StreamHubFocus.cardScale(),
        border = StreamHubFocus.cardBorder(),
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
        // Catch-up-Zeichen links oben (rechts oben sitzt der Variantenhinweis). Bewusst nur der
        // Pfeil ohne Tagesangabe: die Kachel ist rund 103 dp breit, und das mittig sitzende
        // Senderlogo wird als späteres Geschwister darüber gezeichnet - "14 T" lief hinein.
        // Wie weit zurück, steht in der Senderliste des Players, dort ist Platz.
        if (hasArchive) {
            Icon(
                painter = painterResource(R.drawable.ic_fast_rewind),
                contentDescription = "Catch-up verfügbar",
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.align(Alignment.TopStart).padding(top = 6.dp, start = 8.dp).size(12.dp),
            )
        }
        if (variantHint != null) {
            Text(
                text = variantHint,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.align(Alignment.TopEnd).padding(top = 6.dp, end = 8.dp),
            )
        }
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(10.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            ChannelLogo(url = channel.streamIcon, name = displayName, modifier = Modifier.size(40.dp))
            // Sendername läuft nur auf der fokussierten Kachel durch (dort will man "WEB / 720p /
            // low bit" unterscheiden) - liefe er überall, bewegte sich auf jeder Kachel doppelt so viel.
            Text(
                text = (if (isFavorite) "★ " else "") + channelLabel(channel.num, displayName, LocalAppSettings.current),
                color = if (isFavorite) MaterialTheme.colorScheme.primary else Color.Unspecified,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(top = 6.dp).then(if (focused) Modifier.slowMarquee() else Modifier),
            )
            if (nowPlaying != null) {
                // Die laufende Sendung ist fast immer länger als die Kachel - als langsamer Lauftext,
                // damit man sie ganz lesen kann.
                Text(
                    text = nowPlaying.title,
                    maxLines = 1,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 2.dp).slowMarquee(),
                )
                ProgressBar(
                    fraction = nowPlaying.progressFraction(),
                    modifier = Modifier
                        .padding(top = 6.dp)
                        .fillMaxWidth(),
                )
            }
        }
        if (moving) MovingOverlay(grid = true)
        }
    }
}

/** Anteil der bereits gelaufenen Sendung, 0..1. */
internal fun NowPlayingInfo.progressFraction(): Float {
    val total = (endMillis - startMillis).coerceAtLeast(1)
    val elapsed = (System.currentTimeMillis() - startMillis).coerceIn(0, total)
    return elapsed.toFloat() / total.toFloat()
}

/**
 * Rechts neben dem Raster: der weiterlaufende Sender. Auf Höhe der obersten Senderreihe, damit Rechts
 * aus dem Raster direkt auf dem Bild landet - OK holt es ins Vollbild.
 */
@Composable
private fun MiniPlayerColumn(title: String, onFullscreen: () -> Unit, modifier: Modifier = Modifier) {
    Column(modifier = modifier.padding(top = 12.dp, end = TvSafeArea.horizontal)) {
        MiniPlayerSlot(onClick = onFullscreen, modifier = Modifier.fillMaxWidth().aspectRatio(16f / 9f))
        Text(
            text = title,
            style = MaterialTheme.typography.titleSmall,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = 10.dp),
        )
        Text(
            text = "Läuft weiter, während du suchst. OK auf dem Bild: Vollbild",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
