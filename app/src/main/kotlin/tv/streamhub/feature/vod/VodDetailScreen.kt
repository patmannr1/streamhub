package tv.streamhub.feature.vod

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import tv.streamhub.R
import tv.streamhub.core.database.VodItemEntity
import tv.streamhub.core.designsystem.ContextMenu
import tv.streamhub.core.designsystem.MenuAction
import tv.streamhub.core.designsystem.endsAtLabel
import tv.streamhub.core.designsystem.formatPlaybackTime
import tv.streamhub.core.designsystem.formatRating
import tv.streamhub.core.designsystem.parseDurationMs
import tv.streamhub.core.designsystem.rememberClock
import tv.streamhub.core.repository.FilmVersions
import tv.streamhub.core.repository.VodDetail
import tv.streamhub.core.util.ExternalVideoLauncher
import tv.streamhub.feature.common.DetailHero
import tv.streamhub.feature.common.FilmSeriesRow
import tv.streamhub.feature.common.HeroActionButton
import tv.streamhub.feature.common.splitGenres

/**
 * Der Fortsetzen-Punkt kommt aus dem lokalen Verlauf (Xtream kennt keinen serverseitigen Stand):
 * > 0 heißt "angefangen, nicht zu Ende" - dann gibt es "Fortsetzen ab …" plus "Von vorn". Führt der
 * Anbieter den Film mehrfach, lässt sich die Fassung wählen; gehört er zu einer Reihe, stehen die
 * übrigen Teile darunter.
 */
@Composable
fun VodDetailScreen(
    viewModel: VodDetailViewModel,
    /** Schon zu Ende gesehen (Verlauf) - "✓ Gesehen" bei den Angaben. */
    watched: Boolean,
    onPlay: (version: VodItemEntity, resumePositionMs: Long) -> Unit,
    isPartWatched: (VodItemEntity) -> Boolean,
    onOpenPart: (VodItemEntity) -> Unit,
) {
    val detail by viewModel.detail.collectAsState()
    val resumePositionMs by viewModel.resumePositionMs.collectAsState()
    val versions by viewModel.versions.collectAsState()
    val selected by viewModel.selected.collectAsState()
    val series by viewModel.series.collectAsState()
    var choosingVersion by remember { mutableStateOf(false) }
    LaunchedEffect(viewModel) { viewModel.refreshResume() }
    val context = LocalContext.current
    // Minütlich neu, damit "Endet um" stimmt, auch wenn die Seite eine Weile offen ist.
    val clock by rememberClock()
    val endsAt = remember(detail, resumePositionMs, clock) {
        parseDurationMs(detail?.duration)?.let { endsAtLabel(it - resumePositionMs) }
    }

    DetailHero(
        // Der Titel gilt für alle Fassungen, ein "4K" am Ende nicht.
        title = if (versions.isEmpty()) viewModel.item.name else FilmVersions.title(viewModel.item.name),
        backdropUrl = detail?.backdropUrl,
        posterUrl = detail?.posterUrl ?: viewModel.item.streamIcon,
        metaItems = listOfNotNull("✓ Gesehen".takeIf { watched }, detail?.releaseDate?.take(4)) +
            splitGenres(detail?.genre) + listOfNotNull(detail?.duration, endsAt),
        rating = formatRating(viewModel.item.rating),
        plot = detail?.plot,
        isLoading = detail == null,
        credits = detail?.let(::creditsLine),
        plotSource = detail?.plotSource,
        // Die Zeile mit den übrigen Teilen braucht den Platz einer Textzeile.
        plotMaxLines = if (series.isEmpty()) 4 else 3,
        footer = if (series.isEmpty()) null else { -> FilmSeriesRow(series, isPartWatched, onOpenPart) },
    ) { primaryFocus ->
        HeroActionButton(
            text = if (resumePositionMs > 0) "Fortsetzen ab ${formatPlaybackTime(resumePositionMs)}" else "Abspielen",
            iconRes = R.drawable.ic_play,
            onClick = { onPlay(selected, resumePositionMs) },
            modifier = Modifier.focusRequester(primaryFocus),
        )
        if (resumePositionMs > 0) {
            HeroActionButton(
                text = "Von vorn",
                iconRes = R.drawable.ic_fast_rewind,
                onClick = { onPlay(selected, 0L) },
                primary = false,
            )
        }
        if (versions.isNotEmpty()) {
            HeroActionButton(
                text = "Fassung ${versions.indexOfFirst { it.item.streamId == selected.streamId } + 1} von ${versions.size}",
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

    if (choosingVersion) {
        ContextMenu(
            title = "Fassung wählen",
            subtitle = "Der Anbieter führt diesen Film ${versions.size}-mal.",
            actions = versions.map { version ->
                MenuAction(version.label, R.drawable.ic_check.takeIf { version.item.streamId == selected.streamId }) {
                    viewModel.select(version.item)
                }
            },
            onDismiss = { choosingVersion = false },
            initialIndex = versions.indexOfFirst { it.item.streamId == selected.streamId },
        )
    }
}

/** "Regie: … · Mit: A, B, C, D" - Darsteller nur die ersten vier, die Liste der Panels ist oft lang. */
private fun creditsLine(detail: VodDetail): String? = listOfNotNull(
    detail.director?.let { "Regie: $it" },
    detail.cast?.let { cast -> "Mit: " + cast.split(',').map { it.trim() }.filter { it.isNotEmpty() }.take(4).joinToString(", ") },
).joinToString(" · ").takeIf { it.isNotEmpty() }
