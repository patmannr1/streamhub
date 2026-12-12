package tv.streamhub.feature.mymedia

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import tv.streamhub.R
import tv.streamhub.core.designsystem.ContextMenu
import tv.streamhub.core.designsystem.MenuAction
import tv.streamhub.core.designsystem.TvSafeArea
import tv.streamhub.core.designsystem.formatRating
import tv.streamhub.core.designsystem.rememberDetailTint
import tv.streamhub.core.designsystem.watchedActions
import tv.streamhub.core.repository.EmbyItem
import tv.streamhub.core.repository.continueLabel
import tv.streamhub.core.repository.isEmbyContainer
import tv.streamhub.core.repository.nextEpisode
import tv.streamhub.core.repository.watchedFraction
import tv.streamhub.core.util.ExternalVideoLauncher
import tv.streamhub.feature.common.DetailHero
import tv.streamhub.feature.common.DetailHeroLayout
import tv.streamhub.feature.common.HeroActionButton

@Composable
fun EmbySeriesDetailScreen(
    viewModel: EmbySeriesDetailViewModel,
    onPlayEpisode: (EmbyItem) -> Unit,
    /** "Weiter mit Folge X": die Folge, dazu alle Folgen der Serie als Warteschlange. */
    onContinue: (EmbyItem, List<EmbyItem>) -> Unit,
    /** Gesehen-Haken bei Emby setzen/aufheben (Staffel = alle Folgen darin). */
    onSetPlayed: (EmbyItem, Boolean) -> Unit,
) {
    val detail by viewModel.detail.collectAsState()
    val pathStack by viewModel.pathStack.collectAsState()
    val items by viewModel.items.collectAsState()
    val isLoadingItems by viewModel.isLoadingItems.collectAsState()
    val episodes by viewModel.episodes.collectAsState()
    val next = nextEpisode(episodes) { if (it.played) 1f else it.watchedFraction() }
    val context = LocalContext.current
    val gridFocusRequester = remember { FocusRequester() }
    var menuItem by remember { mutableStateOf<EmbyItem?>(null) }

    BackHandler(enabled = pathStack.isNotEmpty()) { viewModel.navigateUp() }

    // Zurück aus dem Player: Gesehen-Haken/Fortschritt der Episoden haben sich geändert.
    LaunchedEffect(Unit) { viewModel.refresh() }

    // Gleiches Muster wie EmbyBrowser: ohne explizite Anforderung springt der D-Pad-Fokus nach
    // jedem Staffel-Drilldown unvorhersagbar irgendwohin.
    // Nur bei neuer Ebene, nicht bei neuer Liste: nach einer Gesehen-Markierung kommt die Ebene mit
    // neuen Haken zurück - der Fokus sprang dann auf die erste Kachel.
    val hasItems = items.isNotEmpty()
    LaunchedEffect(pathStack, hasItems) {
        if (hasItems) {
            runCatching { gridFocusRequester.requestFocus() }
        }
    }

    // Seite in der Plakatfarbe - der Verlauf des Banners läuft nahtlos in sie hinein.
    val tint = rememberDetailTint(if (viewModel.series.hasImage) viewModel.buildImageUrl(viewModel.series.id) else null)
    Column(modifier = Modifier.fillMaxSize().background(tint)) {
        DetailHero(
            layout = DetailHeroLayout.Banner,
            tint = tint,
            title = viewModel.series.name,
            backdropUrl = detail?.backdropUrl,
            posterUrl = if (viewModel.series.hasImage) viewModel.buildImageUrl(viewModel.series.id) else null,
            metaItems = listOfNotNull(viewModel.series.year?.toString()) + detail?.genres.orEmpty().take(3),
            rating = formatRating(detail?.communityRating),
            plot = detail?.overview ?: viewModel.series.overview,
            isLoading = false,
        ) {
            if (next != null) {
                HeroActionButton(
                    text = continueLabel(
                        next.seasonNumber,
                        next.episodeNumber,
                        multipleSeasons = episodes.mapNotNull { it.seasonNumber }.distinct().size > 1,
                    ),
                    iconRes = R.drawable.ic_play,
                    onClick = { onContinue(next, episodes) },
                )
            }
            val trailerUrl = detail?.trailerUrl
            if (!trailerUrl.isNullOrBlank()) {
                HeroActionButton(
                    text = "Trailer",
                    iconRes = R.drawable.ic_slideshow,
                    onClick = { ExternalVideoLauncher.open(context, trailerUrl) },
                    primary = false,
                )
            }
        }

        if (pathStack.isNotEmpty()) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(start = 64.dp, end = TvSafeArea.horizontal, top = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = viewModel.series.name,
                    color = MaterialTheme.colorScheme.primary,
                    style = MaterialTheme.typography.labelLarge,
                )
                pathStack.forEachIndexed { index, (_, name) ->
                    Text(text = "›", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(
                        text = name,
                        style = MaterialTheme.typography.labelLarge,
                        color = if (index == pathStack.lastIndex) {
                            MaterialTheme.colorScheme.onSurface
                        } else {
                            MaterialTheme.colorScheme.primary
                        },
                    )
                }
            }
        }

        Box(modifier = Modifier.fillMaxSize()) {
            when {
                isLoadingItems && items.isEmpty() ->
                    Text(text = "Lädt…", modifier = Modifier.align(Alignment.Center))

                items.isEmpty() ->
                    Text(text = "Keine Staffeln gefunden.", modifier = Modifier.align(Alignment.Center))

                else -> LazyVerticalGrid(
                    columns = GridCells.Fixed(6),
                    modifier = Modifier.focusRequester(gridFocusRequester),
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                    contentPadding = PaddingValues(
                        start = 64.dp,
                        end = TvSafeArea.horizontal,
                        top = 12.dp,
                        bottom = TvSafeArea.vertical + 16.dp,
                    ),
                ) {
                    items(items) { item ->
                        EmbyTile(
                            item = item,
                            imageUrl = if (item.hasImage) viewModel.buildImageUrl(item.id) else null,
                            onClick = {
                                if (isEmbyContainer(item)) {
                                    viewModel.openContainer(item)
                                } else {
                                    onPlayEpisode(item)
                                }
                            },
                            onLongClick = { menuItem = item },
                        )
                    }
                }
            }
        }
    }

    menuItem?.let { item ->
        ContextMenu(
            title = item.name,
            actions = listOf(
                MenuAction(if (isEmbyContainer(item)) "Öffnen" else "Abspielen", R.drawable.ic_play) {
                    if (isEmbyContainer(item)) viewModel.openContainer(item) else onPlayEpisode(item)
                },
            ) + watchedActions(item.played) { onSetPlayed(item, it) },
            onDismiss = { menuItem = null },
        )
    }
}
