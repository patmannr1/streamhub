package tv.streamhub.feature.search

import android.view.KeyEvent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Button
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import tv.streamhub.R
import tv.streamhub.core.database.LiveChannelEntity
import tv.streamhub.core.database.MediaFavoriteEntity
import tv.streamhub.core.database.ReminderEntity
import tv.streamhub.core.database.SeriesEntity
import tv.streamhub.core.database.VodItemEntity
import tv.streamhub.core.designsystem.ContextMenu
import tv.streamhub.core.designsystem.MediaTile
import tv.streamhub.core.designsystem.MediaTileVariant
import tv.streamhub.core.designsystem.MenuAction
import tv.streamhub.core.designsystem.SectionTitle
import tv.streamhub.core.designsystem.StreamHubButtons
import tv.streamhub.core.designsystem.StreamHubTextField
import tv.streamhub.core.designsystem.TvSafeArea
import tv.streamhub.core.designsystem.favoriteAction
import tv.streamhub.core.designsystem.tvSafePadding
import tv.streamhub.core.repository.EmbyItem
import tv.streamhub.core.repository.MediaFavoritesRepository
import tv.streamhub.core.repository.isFavorite
import tv.streamhub.core.repository.NowPlayingInfo
import tv.streamhub.core.provider.ProviderIds
import tv.streamhub.core.util.SmartTubeLauncher
import tv.streamhub.feature.common.HeroActionButton
import tv.streamhub.feature.common.ProgramTile
import tv.streamhub.feature.common.isRunning
import tv.streamhub.feature.common.programActions

@Composable
fun SearchScreen(
    viewModel: SearchViewModel,
    onChannelSelected: (LiveChannelEntity) -> Unit,
    onVodSelected: (VodItemEntity) -> Unit,
    onSeriesSelected: (SeriesEntity) -> Unit,
    onEmbyItemSelected: (EmbyItem) -> Unit,
    favoriteKeys: Set<String> = emptySet(),
    favoriteChannelIds: Set<Int> = emptySet(),
    onToggleMediaFavorite: (MediaFavoriteEntity) -> Unit = {},
    onToggleChannelFavorite: (streamId: Int) -> Unit = {},
    reminderKeys: Set<String> = emptySet(),
    onToggleReminder: (LiveChannelEntity, NowPlayingInfo) -> Unit = { _, _ -> },
) {
    val query by viewModel.query.collectAsState()
    val results by viewModel.results.collectAsState()
    // Denselben Titel haben oft mehrere Anbieter - dann steht der Name dabei.
    val providerLabels by viewModel.providerLabels.collectAsState()
    fun providerOf(id: Int): String? = providerLabels[ProviderIds.slotOf(id)]
    val history by viewModel.history.collectAsState()
    val historyFocusRequester = remember { FocusRequester() }
    // Beim Verlassen der Suche (Treffer geöffnet oder Zurück) den Begriff merken - wenn er Treffer hatte.
    DisposableEffect(Unit) {
        onDispose { viewModel.remember(viewModel.query.value) }
    }
    val fieldFocusRequester = remember { FocusRequester() }
    val resultsFocusRequester = remember { FocusRequester() }
    val context = LocalContext.current
    val smartTube = remember { SmartTubeLauncher.installedPackage(context) }
    // Langes OK auf einem Treffer: Titel + Aktionen, beim Drücken festgelegt (das Menü schließt nach
    // jeder Aktion, ein veralteter Favoriten-Stand kann also nicht stehen bleiben).
    var menu by remember { mutableStateOf<Pair<String, List<MenuAction>>?>(null) }
    fun mediaMenu(favorite: MediaFavoriteEntity, open: () -> Unit) {
        menu = favorite.title to listOf(
            MenuAction("Öffnen", R.drawable.ic_play, open),
            favoriteAction(favoriteKeys.isFavorite(favorite)) { onToggleMediaFavorite(favorite) },
        )
    }

    LaunchedEffect(Unit) {
        runCatching { fieldFocusRequester.requestFocus() }
    }

    Column(modifier = Modifier.fillMaxSize().tvSafePadding()) {
        Text(text = "Suche", style = MaterialTheme.typography.headlineSmall)

        StreamHubTextField(
            value = query,
            onValueChange = viewModel::onQueryChange,
            placeholder = "Sender, Sendung, Film, Serie oder Medium…",
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 16.dp)
                .focusRequester(fieldFocusRequester)
                // BasicTextField beansprucht DPAD_DOWN sonst fürs Textfeld selbst, ohne den Fokus
                // je in die Ergebnisliste weiterzugeben - erst dieser Abfang macht "runter zu den
                // Treffern" per D-Pad möglich.
                .onPreviewKeyEvent { event ->
                    if (event.type == KeyEventType.KeyDown && event.nativeKeyEvent.keyCode == KeyEvent.KEYCODE_DPAD_DOWN) {
                        when {
                            query.isNotBlank() -> runCatching { resultsFocusRequester.requestFocus() }
                            history.isNotEmpty() -> runCatching { historyFocusRequester.requestFocus() }
                        }
                        query.isNotBlank() || history.isNotEmpty()
                    } else {
                        false
                    }
                },
        )

        when {
            query.isBlank() -> Column(modifier = Modifier.fillMaxSize()) {
                Text(
                    text = "Suchbegriff eingeben - durchsucht Live TV, das Fernsehprogramm, Filme, Serien und Meine Medien.",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 24.dp),
                )
                if (history.isNotEmpty()) {
                    SearchHistory(
                        entries = history,
                        onSelect = viewModel::onQueryChange,
                        onClear = viewModel::clearHistory,
                        firstFocus = historyFocusRequester,
                        modifier = Modifier.padding(top = 20.dp),
                    )
                }
            }

            // LazyColumn statt Column: nur so scrollt die Ergebnisliste bei mehreren Abschnitten
            // und bringt den fokussierten Eintrag beim Runternavigieren automatisch ins Bild.
            // Auch ohne lokale Treffer gerendert: "Keine Treffer" ist dann nur das erste Element,
            // darunter bleibt der Sprung in die YouTube-Suche erreichbar.
            else -> LazyColumn(
                modifier = Modifier.fillMaxSize().padding(top = 8.dp).focusRequester(resultsFocusRequester),
                contentPadding = PaddingValues(bottom = TvSafeArea.vertical),
            ) {
                if (results.isEmpty) {
                    item {
                        Text(
                            text = "Keine Treffer für \"$query\".",
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(top = 24.dp),
                        )
                    }
                }
                if (results.live.isNotEmpty()) {
                    resultSection(
                        title = "Live TV",
                        entries = results.live,
                        label = { it.name },
                        detail = { providerOf(it.streamId) },
                        imageUrl = { it.streamIcon },
                        variant = MediaTileVariant.Square,
                        onClick = onChannelSelected,
                        onLongClick = { channel ->
                            menu = channel.name to listOf(
                                MenuAction("Ansehen", R.drawable.ic_play) { onChannelSelected(channel) },
                                favoriteAction(channel.streamId in favoriteChannelIds) { onToggleChannelFavorite(channel.streamId) },
                            )
                        },
                    )
                }
                if (results.programs.isNotEmpty()) {
                    item {
                        SectionTitle(text = "Im Programm", modifier = Modifier.padding(top = 12.dp, bottom = 4.dp))
                    }
                    item {
                        LazyRow(
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            contentPadding = PaddingValues(horizontal = 6.dp, vertical = 8.dp),
                        ) {
                            items(results.programs, key = { "${it.channel.streamId}_${it.program.startMillis}" }) { entry ->
                                val hasReminder = ReminderEntity.keyOf(entry.channel.streamId, entry.program.startMillis) in reminderKeys
                                fun openMenu() {
                                    menu = entry.program.title to programActions(
                                        entry = entry,
                                        hasReminder = hasReminder,
                                        onPlay = { onChannelSelected(entry.channel) },
                                        onToggleReminder = { onToggleReminder(entry.channel, entry.program) },
                                    )
                                }
                                ProgramTile(
                                    entry = entry,
                                    hasReminder = hasReminder,
                                    // Läuft sie: gleich einschalten. Sonst fragen - vormerken ist
                                    // meist gewollt, der Sender soll nicht ungefragt anspringen.
                                    onClick = { if (entry.isRunning()) onChannelSelected(entry.channel) else openMenu() },
                                    onLongClick = { openMenu() },
                                )
                            }
                        }
                    }
                }
                if (results.vod.isNotEmpty()) {
                    resultSection(
                        title = "Filme",
                        entries = results.vod,
                        label = { it.name },
                        detail = { providerOf(it.streamId) },
                        imageUrl = { it.streamIcon },
                        onClick = onVodSelected,
                        onLongClick = { item -> mediaMenu(MediaFavoritesRepository.forVod(item)) { onVodSelected(item) } },
                    )
                }
                if (results.series.isNotEmpty()) {
                    resultSection(
                        title = "Serien",
                        entries = results.series,
                        label = { it.name },
                        detail = { providerOf(it.seriesId) },
                        imageUrl = { it.cover },
                        onClick = onSeriesSelected,
                        onLongClick = { series -> mediaMenu(MediaFavoritesRepository.forSeries(series)) { onSeriesSelected(series) } },
                    )
                }
                if (results.emby.isNotEmpty()) {
                    resultSection(
                        title = "Meine Medien",
                        entries = results.emby,
                        label = { it.name },
                        imageUrl = { if (it.hasImage) viewModel.buildEmbyImageUrl(it.id) else null },
                        onClick = onEmbyItemSelected,
                        onLongClick = { item ->
                            if (item.type in MediaFavoritesRepository.FAVORABLE_EMBY_TYPES) {
                                mediaMenu(MediaFavoritesRepository.forEmby(item)) { onEmbyItemSelected(item) }
                            }
                        },
                    )
                }
                if (smartTube != null) {
                    item {
                        SectionTitle(text = "YouTube", modifier = Modifier.padding(top = 12.dp, bottom = 4.dp))
                    }
                    item {
                        // Row mit Rand: der Knopf skaliert bei Fokus und wuerde sonst anstossen.
                        Row(modifier = Modifier.padding(horizontal = 6.dp, vertical = 8.dp)) {
                            HeroActionButton(
                                text = "\"$query\" in YouTube suchen",
                                iconRes = R.drawable.ic_search,
                                onClick = { SmartTubeLauncher.search(context, query) },
                                primary = false,
                            )
                        }
                    }
                }
            }
        }
    }

    menu?.let { (title, actions) ->
        ContextMenu(title = title, actions = actions, onDismiss = { menu = null })
    }
}

private fun <T> LazyListScope.resultSection(
    title: String,
    entries: List<T>,
    label: (T) -> String,
    imageUrl: (T) -> String?,
    onClick: (T) -> Unit,
    variant: MediaTileVariant = MediaTileVariant.Poster,
    onLongClick: ((T) -> Unit)? = null,
    /** Zweite Zeile unter dem Titel (Anbieter); null = keine. */
    detail: (T) -> String? = { null },
) {
    item {
        SectionTitle(text = title, modifier = Modifier.padding(top = 12.dp, bottom = 4.dp))
    }
    item {
        // Kleines contentPadding rundum: fokussierte Kacheln skalieren und würden sonst an den
        // Rändern der Row abgeschnitten.
        LazyRow(
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            contentPadding = PaddingValues(horizontal = 6.dp, vertical = 8.dp),
        ) {
            items(entries) { entry ->
                MediaTile(
                    title = label(entry),
                    subtitle = detail(entry),
                    imageUrl = imageUrl(entry),
                    variant = variant,
                    onClick = { onClick(entry) },
                    onLongClick = onLongClick?.let { handler -> { handler(entry) } },
                    modifier = Modifier.width(if (variant == MediaTileVariant.Poster) 124.dp else 150.dp),
                )
            }
        }
    }
}

/** "Zuletzt gesucht": OK übernimmt den Begriff, am Ende "Verlauf löschen". */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SearchHistory(
    entries: List<String>,
    onSelect: (String) -> Unit,
    onClear: () -> Unit,
    firstFocus: FocusRequester,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier) {
        Text(
            text = "Zuletzt gesucht",
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.primary,
        )
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier.padding(top = 10.dp),
        ) {
            entries.forEachIndexed { index, entry ->
                Button(
                    onClick = { onSelect(entry) },
                    colors = StreamHubButtons.secondary(),
                    shape = StreamHubButtons.shape(),
                    modifier = if (index == 0) Modifier.focusRequester(firstFocus) else Modifier,
                ) {
                    Text(text = entry, maxLines = 1)
                }
            }
            Button(
                onClick = onClear,
                colors = StreamHubButtons.secondary(),
                shape = StreamHubButtons.shape(),
            ) {
                Text(text = "Verlauf löschen", color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}
