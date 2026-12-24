package tv.streamhub.feature.mymedia

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import tv.streamhub.R
import tv.streamhub.core.designsystem.endsAtLabel
import tv.streamhub.core.designsystem.formatPlaybackTime
import tv.streamhub.core.designsystem.formatRating
import tv.streamhub.core.designsystem.rememberClock
import tv.streamhub.core.repository.EmbyItem
import tv.streamhub.core.repository.resumeIfUnfinished
import tv.streamhub.core.util.ExternalVideoLauncher
import tv.streamhub.feature.common.DetailHero
import tv.streamhub.feature.common.FilmSeriesRow
import tv.streamhub.feature.common.HeroActionButton

@Composable
fun EmbyMovieDetailScreen(
    viewModel: EmbyMovieDetailViewModel,
    onPlay: (resumePositionMs: Long) -> Unit,
    onOpenPart: (EmbyItem) -> Unit,
) {
    val detail by viewModel.detail.collectAsState()
    val series by viewModel.series.collectAsState()
    val context = LocalContext.current
    val overview = detail?.overview ?: viewModel.item.overview

    // Zurück aus dem Player: Embys Fortsetzen-Punkt hat sich gerade geändert.
    LaunchedEffect(Unit) { viewModel.refresh() }

    // Frischer Stand aus dem Detailabruf, bis dahin der aus der Liste.
    val currentDetail = detail
    val resumeMs = if (currentDetail != null) {
        if (currentDetail.played) 0L else currentDetail.resumePositionMs
    } else {
        viewModel.item.resumeIfUnfinished()
    }

    val clock by rememberClock()
    val endsAt = remember(detail, resumeMs, clock) {
        detail?.runtimeMinutes?.let { endsAtLabel(it * 60_000L - resumeMs) }
    }
    DetailHero(
        title = viewModel.item.name,
        backdropUrl = detail?.backdropUrl,
        posterUrl = viewModel.buildPosterUrl(),
        metaItems = listOfNotNull(viewModel.item.year?.toString()) +
            detail?.genres.orEmpty().take(3) +
            listOfNotNull(detail?.runtimeMinutes?.let { "$it min" }, endsAt) +
            listOfNotNull("✓ Gesehen".takeIf { currentDetail?.played == true }),
        rating = formatRating(detail?.communityRating),
        plot = overview,
        isLoading = detail == null && overview.isNullOrBlank(),
        // Wie bei den Filmen vom Anbieter: die Zeile mit den übrigen Teilen braucht Platz.
        plotMaxLines = if (series.isEmpty()) 4 else 3,
        footer = if (series.isEmpty()) null else { -> FilmSeriesRow(series, isWatched = { it.played }, onOpen = onOpenPart) },
    ) { primaryFocus ->
        HeroActionButton(
            text = if (resumeMs > 0) "Fortsetzen ab ${formatPlaybackTime(resumeMs)}" else "Abspielen",
            iconRes = R.drawable.ic_play,
            onClick = { onPlay(resumeMs) },
            modifier = Modifier.focusRequester(primaryFocus),
        )
        if (resumeMs > 0) {
            HeroActionButton(
                text = "Von vorn",
                iconRes = R.drawable.ic_fast_rewind,
                onClick = { onPlay(0L) },
                primary = false,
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
}
