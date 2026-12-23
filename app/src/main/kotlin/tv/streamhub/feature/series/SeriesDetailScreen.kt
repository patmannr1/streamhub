package tv.streamhub.feature.series

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Card
import androidx.tv.material3.CardDefaults
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import tv.streamhub.R
import tv.streamhub.core.designsystem.ContextMenu
import tv.streamhub.core.designsystem.MenuAction
import tv.streamhub.core.designsystem.ProgressBar
import tv.streamhub.core.designsystem.rememberDetailTint
import tv.streamhub.core.designsystem.watchedActions
import tv.streamhub.core.network.usablePlot
import tv.streamhub.core.repository.SeriesUpdates
import tv.streamhub.core.repository.SeriesVersions
import tv.streamhub.core.designsystem.SectionTitle
import tv.streamhub.core.designsystem.StreamHubFocus
import tv.streamhub.core.designsystem.StreamHubShapes
import tv.streamhub.core.designsystem.TvSafeArea
import tv.streamhub.core.designsystem.formatRating
import tv.streamhub.core.repository.SeriesEpisodeInfo
import tv.streamhub.core.repository.WATCHED_FRACTION
import tv.streamhub.core.repository.continueLabel
import tv.streamhub.core.repository.episodeFraction
import tv.streamhub.core.repository.nextEpisode
import tv.streamhub.core.repository.startedFraction
import tv.streamhub.core.util.ExternalVideoLauncher
import tv.streamhub.feature.common.DetailHero
import tv.streamhub.feature.common.DetailHeroLayout
import tv.streamhub.feature.common.HeroActionButton
import tv.streamhub.feature.common.splitGenres

@Composable
fun SeriesDetailScreen(
    viewModel: SeriesDetailViewModel,
    /** Gesehen-Stand je Folge ("episode_…" → Anteil), aus dem Verlauf. */
    watchProgress: Map<String, Float>,
    onPlayEpisode: (SeriesEpisodeInfo) -> Unit,
    onSetEpisodesWatched: (List<SeriesEpisodeInfo>, Boolean) -> Unit,
) {
    val series by viewModel.series.collectAsState()
    val versions by viewModel.versions.collectAsState()
    var choosingVersion by remember { mutableStateOf(false) }
    // Der Titel gilt für alle Fassungen, ein "4K" am Ende nicht.
    val title = if (versions.isEmpty()) series.name else SeriesVersions.title(series.name)
    val detail by viewModel.detail.collectAsState()
    val freshIds by viewModel.freshEpisodeIds.collectAsState()
    // Langes OK auf einer Folge: abspielen, (un)gesehen markieren, alle bis hier gesehen.
    var episodeMenu by remember { mutableStateOf<SeriesEpisodeInfo?>(null) }
    fun fractionOf(episode: SeriesEpisodeInfo) =
        watchProgress.episodeFraction(episode.episodeId, series.name, episode.season, episode.episodeNum)
    val context = LocalContext.current
    val listFocusRequester = remember { FocusRequester() }
    val continueFocus = remember { FocusRequester() }
    val seasons = detail?.episodesBySeason
    val ordered = remember(seasons) { seasons.orEmpty().toSortedMap().values.flatMap { season -> season.sortedBy { it.episodeNum } } }
    val next = nextEpisode(ordered, ::fractionOf)
    // Was inzwischen gesehen ist, ist nicht mehr neu.
    val freshEpisodeIds = freshIds - ordered.filter { (fractionOf(it) ?: 0f) >= WATCHED_FRACTION }.map { it.episodeId }.toSet()

    // Fokus auf "Weiter mit Folge X", sonst auf die erste Episode - nicht auf den Trailer-Button.
    LaunchedEffect(seasons) {
        if (!seasons.isNullOrEmpty()) {
            if (next == null || runCatching { continueFocus.requestFocus() }.isFailure) {
                runCatching { listFocusRequester.requestFocus() }
            }
        }
    }

    // Seite in der Plakatfarbe - der Verlauf des Banners läuft nahtlos in sie hinein.
    val tint = rememberDetailTint(detail?.posterUrl ?: series.cover)
    Column(modifier = Modifier.fillMaxSize().background(tint)) {
        DetailHero(
            layout = DetailHeroLayout.Banner,
            tint = tint,
            title = title,
            backdropUrl = detail?.backdropUrl,
            posterUrl = detail?.posterUrl ?: series.cover,
            metaItems = listOfNotNull(
                freshEpisodeIds.size.takeIf { it > 0 }?.let(SeriesUpdates::label),
                watchedSummary(series.name, seasons, watchProgress),
                detail?.releaseDate?.take(4),
            ) + splitGenres(detail?.genre),
            rating = formatRating(series.rating),
            plot = detail?.plot ?: usablePlot(series.plot),
            plotSource = detail?.plotSource,
            isLoading = false,
        ) {
            if (next != null) {
                HeroActionButton(
                    text = continueLabel(next.season, next.episodeNum, multipleSeasons = (seasons?.size ?: 0) > 1),
                    iconRes = R.drawable.ic_play,
                    onClick = { onPlayEpisode(next) },
                    modifier = Modifier.focusRequester(continueFocus),
                )
            }
            if (versions.isNotEmpty()) {
                HeroActionButton(
                    text = "Fassung ${versions.indexOfFirst { it.series.seriesId == series.seriesId } + 1} von ${versions.size}",
                    iconRes = R.drawable.ic_hd,
                    onClick = { choosingVersion = true },
                    primary = false,
                )
            }
            val trailerId = detail?.youtubeTrailerId
            if (!trailerId.isNullOrBlank()) {
                HeroActionButton(
                    text = "Trailer",
                    iconRes = R.drawable.ic_slideshow,
                    onClick = { ExternalVideoLauncher.open(context, "https://www.youtube.com/watch?v=$trailerId") },
                    primary = false,
                )
            }
        }

        when {
            seasons == null -> Box(modifier = Modifier.fillMaxSize()) {
                Text(text = "Lädt Staffeln…", modifier = Modifier.align(Alignment.Center))
            }

            seasons.isEmpty() -> Box(modifier = Modifier.fillMaxSize()) {
                Text(text = "Keine Episoden gefunden.", modifier = Modifier.align(Alignment.Center))
            }

            else -> LazyColumn(
                modifier = Modifier.fillMaxSize().focusRequester(listFocusRequester),
                contentPadding = PaddingValues(top = 8.dp, bottom = TvSafeArea.vertical + 16.dp),
            ) {
                seasons.toSortedMap().forEach { (seasonNumber, episodes) ->
                    item {
                        SectionTitle(
                            text = if (seasonNumber > 0) "Staffel $seasonNumber" else "Episoden",
                            modifier = Modifier.padding(start = 64.dp, top = 8.dp, bottom = 4.dp),
                        )
                    }
                    item {
                        LazyRow(
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            contentPadding = PaddingValues(start = 64.dp, end = TvSafeArea.horizontal, top = 6.dp, bottom = 6.dp),
                        ) {
                            items(episodes.sortedBy { it.episodeNum }) { episode ->
                                EpisodeTile(
                                    episodeNum = episode.episodeNum,
                                    isNew = episode.episodeId in freshEpisodeIds,
                                    watched = fractionOf(episode),
                                    title = cleanEpisodeTitle(series.name, episode.title),
                                    onClick = { onPlayEpisode(episode) },
                                    onLongClick = { episodeMenu = episode },
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (choosingVersion) {
        ContextMenu(
            title = "Fassung wählen",
            subtitle = "Der Anbieter führt diese Serie ${versions.size}-mal.",
            actions = versions.map { version ->
                MenuAction(version.label, R.drawable.ic_check.takeIf { version.series.seriesId == series.seriesId }) {
                    viewModel.select(version.series)
                }
            },
            onDismiss = { choosingVersion = false },
            initialIndex = versions.indexOfFirst { it.series.seriesId == series.seriesId },
        )
    }

    episodeMenu?.let { episode ->
        // Abspielreihenfolge über alle Staffeln - "bis hier" heißt alles davor plus diese.
        val upTo = ordered.take(ordered.indexOf(episode) + 1)
        ContextMenu(
            title = "Folge ${episode.episodeNum} · ${cleanEpisodeTitle(series.name, episode.title)}",
            subtitle = if (episode.season > 0) "Staffel ${episode.season}" else null,
            actions = listOf(MenuAction("Abspielen", R.drawable.ic_play) { onPlayEpisode(episode) }) +
                watchedActions((fractionOf(episode) ?: 0f) >= WATCHED_FRACTION) { onSetEpisodesWatched(listOf(episode), it) } +
                listOfNotNull(
                    MenuAction("Bis hier alle als gesehen markieren", R.drawable.ic_check) { onSetEpisodesWatched(upTo, true) }
                        .takeIf { upTo.size > 1 },
                ),
            onDismiss = { episodeMenu = null },
        )
    }
}

/**
 * Xtream-Panels nennen Episoden oft "Serie - S01E03 - Titel"; Serienname und Staffel/Folge stehen
 * auf dem Screen bereits daneben - übrig bleibt der eigentliche Episodentitel.
 */
// Alles bis einschließlich des Episodencodes weg - unabhängig davon, wie der Serienname davor
// geschrieben ist (der Katalogname trägt oft ein "(1966)", der Episodentitel nicht).
private val upToEpisodeCode = Regex("""^.*?\bS\d{1,3}\s*E\d{1,3}\b\s*[-–:]?\s*""", RegexOption.IGNORE_CASE)
private val trailingYear = Regex("""\s*\(\d{4}\)\s*$""")

internal fun cleanEpisodeTitle(seriesName: String, title: String): String {
    var cleaned = title.trim().replace(upToEpisodeCode, "")
    // Kein Episodencode im Titel: dann wenigstens den vorangestellten Seriennamen entfernen.
    for (prefix in listOf(seriesName, seriesName.replace(trailingYear, ""))) {
        if (prefix.isNotBlank() && cleaned.startsWith(prefix, ignoreCase = true)) {
            cleaned = cleaned.removeRange(0, prefix.length).trimStart(' ', '-', '–', ':')
            break
        }
    }
    return cleaned.trim().ifBlank { title }
}

@Composable
private fun EpisodeTile(
    episodeNum: Int,
    isNew: Boolean,
    watched: Float?,
    title: String,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
) {
    val seen = watched != null && watched >= WATCHED_FRACTION
    Card(
        onClick = onClick,
        onLongClick = onLongClick,
        modifier = Modifier
            .width(220.dp)
            .height(84.dp),
        shape = CardDefaults.shape(shape = StreamHubShapes.chrome),
        colors = CardDefaults.colors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant,
            contentColor = MaterialTheme.colorScheme.onSurface,
            focusedContainerColor = MaterialTheme.colorScheme.surfaceVariant,
            focusedContentColor = MaterialTheme.colorScheme.onSurface,
        ),
        scale = StreamHubFocus.cardScale(focused = 1.04f),
        border = StreamHubFocus.cardBorder(StreamHubShapes.chrome),
    ) {
        Column(modifier = Modifier.fillMaxSize().padding(horizontal = 12.dp, vertical = 10.dp)) {
            Text(
                text = when {
                    isNew -> "Folge $episodeNum  ·  NEU"
                    seen -> "Folge $episodeNum  ·  ✓ Gesehen"
                    else -> "Folge $episodeNum"
                },
                style = MaterialTheme.typography.labelSmall,
                fontWeight = if (isNew) FontWeight.Bold else null,
                color = if (seen && !isNew) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.primary,
            )
            Text(
                text = title,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 2.dp),
            )
            startedFraction(watched)?.let { fraction ->
                Spacer(modifier = Modifier.weight(1f))
                ProgressBar(fraction = fraction, modifier = Modifier.fillMaxWidth())
            }
        }
    }
}

/** "3 von 10 gesehen" bzw. "✓ Alle gesehen"; null, solange keine Folge gesehen ist. */
private fun watchedSummary(seriesTitle: String, seasons: Map<Int, List<SeriesEpisodeInfo>>?, watchProgress: Map<String, Float>): String? {
    val episodes = seasons?.values?.flatten().orEmpty()
    if (episodes.isEmpty()) return null
    val seen = episodes.count {
        (watchProgress.episodeFraction(it.episodeId, seriesTitle, it.season, it.episodeNum) ?: 0f) >= WATCHED_FRACTION
    }
    return when (seen) {
        0 -> null
        episodes.size -> "✓ Alle gesehen"
        else -> "$seen von ${episodes.size} gesehen"
    }
}
