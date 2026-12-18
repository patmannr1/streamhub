package tv.streamhub.feature.sport

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.background
import androidx.compose.ui.layout.ContentScale
import coil.compose.AsyncImage
import androidx.tv.material3.Card
import androidx.tv.material3.CardDefaults
import androidx.tv.material3.Icon
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import tv.streamhub.R
import tv.streamhub.core.database.LiveChannelEntity
import tv.streamhub.core.designsystem.ContextMenu
import tv.streamhub.core.designsystem.LoadingSpinner
import tv.streamhub.core.designsystem.MenuAction
import tv.streamhub.core.designsystem.ProgressBar
import tv.streamhub.core.designsystem.StreamHubFocus
import tv.streamhub.core.designsystem.StreamHubShapes
import tv.streamhub.core.designsystem.TvSafeArea
import tv.streamhub.core.livetv.ChannelGrouping
import tv.streamhub.core.settings.LocalAppSettings
import tv.streamhub.core.sport.SportMatch
import tv.streamhub.core.sport.TeamNames
import tv.streamhub.feature.common.AppHeader
import tv.streamhub.feature.common.AppSection
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private typealias Match = SportMatch<LiveChannelEntity>

/** Zeile im Raster: Abschnittsüberschrift oder Spiel. */
private sealed interface SportRow {
    data class Header(val title: String) : SportRow
    data class Game(val match: Match) : SportRow
}

/**
 * Sport: welche Spiele laufen und gleich kommen, und auf welchem Sender. OK schaltet den besten
 * Sender ein, langes OK öffnet Senderwahl, Lieblingsverein und Erinnerung.
 */
@Composable
fun SportScreen(
    viewModel: SportViewModel,
    onNavigateSection: (AppSection) -> Unit,
    onSearch: () -> Unit,
    /** Sender starten; die übrigen Sender des Spiels dienen als Ausweichziele. */
    onPlay: (channel: LiveChannelEntity, alternatives: List<LiveChannelEntity>) -> Unit,
    reminderKeys: Set<String>,
    reminderKeyOf: (streamId: Int, startMillis: Long) -> String,
    onToggleReminder: (channel: LiveChannelEntity, title: String, start: Long, end: Long) -> Unit,
    /** Beendetes Spiel von Anpfiff an aus dem Archiv. */
    onPlayMissed: (Match) -> Unit,
) {
    val scores = LocalAppSettings.current.showScores
    val state by viewModel.state.collectAsState()
    val favoriteTeams by viewModel.favoriteTeams.collectAsState()
    LaunchedEffect(scores, favoriteTeams) { viewModel.keepFresh(scores) }

    var menuMatch by remember { mutableStateOf<Match?>(null) }
    var channelPicker by remember { mutableStateOf<Match?>(null) }

    Column(modifier = Modifier.fillMaxSize()) {
        AppHeader(currentSection = AppSection.SPORT, onNavigateSection = onNavigateSection, onSearch = onSearch)

        when (val current = state) {
            SportUiState.Loading -> Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                LoadingSpinner()
            }
            is SportUiState.Ready -> {
                val board = current.board
                if (board.isEmpty) {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(
                                text = if (current.error != null) {
                                    "Die Sport-Übersicht ließ sich nicht aufbauen."
                                } else {
                                    "Heute und morgen steht kein Fußballspiel im Programm."
                                },
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                textAlign = TextAlign.Center,
                            )
                            // Woran es liegt: Spielplan geladen? Sport-Sendungen im Programm? Zu Sendern zugeordnet?
                            val details = listOfNotNull(
                                current.error,
                                current.stats?.let {
                                    "Spielplan: ${it.fixtures} Spiele · Programm: ${it.epgRows} Sendungen, " +
                                        "davon ${it.sportRows} sportverdächtig, ${it.programmes} einem Sender zugeordnet"
                                },
                            )
                            if (details.isNotEmpty()) {
                                Spacer(modifier = Modifier.height(12.dp))
                                Text(
                                    text = details.joinToString("\n"),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                                    textAlign = TextAlign.Center,
                                )
                            }
                        }
                    }
                } else {
                    val rows = remember(board) {
                        buildList {
                            if (board.live.isNotEmpty()) {
                                add(SportRow.Header("Live jetzt"))
                                board.live.forEach { add(SportRow.Game(it)) }
                            }
                            if (board.today.isNotEmpty()) {
                                add(SportRow.Header("Heute"))
                                board.today.forEach { add(SportRow.Game(it)) }
                            }
                            if (board.tomorrow.isNotEmpty()) {
                                add(SportRow.Header("Morgen"))
                                board.tomorrow.forEach { add(SportRow.Game(it)) }
                            }
                            if (board.missed.isNotEmpty()) {
                                add(SportRow.Header("Verpasst – von vorn aus dem Archiv"))
                                board.missed.forEach { add(SportRow.Game(it)) }
                            }
                        }
                    }
                    SportGrid(
                        rows = rows,
                        now = current.at,
                        scores = scores,
                        favoriteTeams = favoriteTeams,
                        reminderKeys = reminderKeys,
                        reminderKeyOf = reminderKeyOf,
                        initialKey = viewModel.lastFocusedKey,
                        onFocused = { viewModel.lastFocusedKey = it.key },
                        onClick = { match ->
                            val best = match.channels.firstOrNull()?.channel
                            when {
                                match.isOver(System.currentTimeMillis()) -> onPlayMissed(match)
                                best == null -> menuMatch = match
                                else -> onPlay(best, match.channels.drop(1).map { it.channel })
                            }
                        },
                        onLongClick = { menuMatch = it },
                    )
                }
            }
        }
    }

    menuMatch?.let { match ->
        val best = match.channels.firstOrNull()
        val upcoming = match.kickoff > System.currentTimeMillis()
        val over = match.isOver(System.currentTimeMillis())
        val actions = buildList {
            if (over) {
                add(MenuAction("Ganzes Spiel ansehen (Archiv)", R.drawable.ic_replay) { onPlayMissed(match) })
            } else if (best != null) {
                add(MenuAction("Ansehen auf ${ChannelGrouping.baseName(best.name)}", R.drawable.ic_play) {
                    onPlay(best.channel, match.channels.drop(1).map { it.channel })
                })
            }
            if (match.channels.size > 1 && !over) {
                add(MenuAction("Sender wählen (${match.channels.size})", R.drawable.ic_live_tv) { channelPicker = match })
            }
            if (best != null && upcoming) {
                val has = reminderKeyOf(best.channel.streamId, match.kickoff) in reminderKeys
                add(MenuAction(if (has) "Erinnerung entfernen" else "Erinnern", R.drawable.ic_notifications) {
                    onToggleReminder(best.channel, match.title, match.kickoff, match.end)
                })
            }
            listOfNotNull(match.home, match.away).forEach { team ->
                val favorite = TeamNames.key(team) in favoriteTeams
                add(
                    MenuAction(
                        if (favorite) "$team: kein Lieblingsverein mehr" else "$team als Lieblingsverein",
                        if (favorite) R.drawable.ic_star_border else R.drawable.ic_star,
                    ) { viewModel.setFavoriteTeam(team, !favorite, scores) },
                )
            }
        }
        ContextMenu(
            title = match.title,
            subtitle = listOfNotNull(match.competition.label, match.round, timeLabel(match, System.currentTimeMillis())).joinToString(" · "),
            actions = actions,
            onDismiss = { menuMatch = null },
        )
    }

    channelPicker?.let { match ->
        ContextMenu(
            title = match.title,
            subtitle = "Sender wählen",
            actions = match.channels.map { entry ->
                val others = match.channels.filter { it !== entry }.map { it.channel }
                MenuAction(
                    ChannelGrouping.baseName(entry.name) + if (entry.live) "" else " (ohne „Live“)",
                    R.drawable.ic_live_tv,
                ) { onPlay(entry.channel, others) }
            },
            onDismiss = { channelPicker = null },
        )
    }
}

@Composable
private fun SportGrid(
    rows: List<SportRow>,
    now: Long,
    scores: Boolean,
    favoriteTeams: Set<String>,
    reminderKeys: Set<String>,
    reminderKeyOf: (Int, Long) -> String,
    initialKey: String?,
    onFocused: (Match) -> Unit,
    onClick: (Match) -> Unit,
    onLongClick: (Match) -> Unit,
) {
    val games = rows.filterIsInstance<SportRow.Game>()
    val target = games.firstOrNull { it.match.key == initialKey } ?: games.first()
    val targetIndex = rows.indexOf(target)
    val gridState = rememberLazyGridState(initialFirstVisibleItemIndex = (targetIndex - 1).coerceAtLeast(0))
    val focus = remember { FocusRequester() }
    var focusedOnce by remember { mutableStateOf(false) }
    // Erst nach der Messung gibt es die Kachel - so lange anfordern, bis sie den Fokus meldet.
    LaunchedEffect(Unit) {
        repeat(20) {
            withFrameNanos { }
            if (focusedOnce) return@LaunchedEffect
            runCatching { focus.requestFocus() }
        }
    }

    LazyVerticalGrid(
        state = gridState,
        columns = GridCells.Fixed(3),
        verticalArrangement = Arrangement.spacedBy(14.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        contentPadding = PaddingValues(
            start = TvSafeArea.horizontal,
            end = TvSafeArea.horizontal,
            top = 12.dp,
            bottom = TvSafeArea.vertical + 16.dp,
        ),
        modifier = Modifier.fillMaxSize(),
    ) {
        rows.forEach { row ->
            when (row) {
                is SportRow.Header -> item(key = "h:${row.title}", span = { GridItemSpan(maxLineSpan) }) {
                    Text(
                        text = row.title,
                        style = MaterialTheme.typography.titleMedium,
                        color = if (row.title == "Live jetzt") MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.padding(top = 6.dp),
                    )
                }
                is SportRow.Game -> item(key = row.match.key) {
                    val match = row.match
                    val best = match.channels.firstOrNull()
                    MatchCard(
                        match = match,
                        now = now,
                        scores = scores,
                        favorite = match.favorite || listOfNotNull(match.home, match.away).any { TeamNames.key(it) in favoriteTeams },
                        hasReminder = best != null && reminderKeyOf(best.channel.streamId, match.kickoff) in reminderKeys,
                        onClick = { onClick(match) },
                        onLongClick = { onLongClick(match) },
                        modifier = Modifier
                            .then(if (row === target) Modifier.focusRequester(focus) else Modifier)
                            .onFocusChanged {
                                if (it.isFocused) {
                                    focusedOnce = true
                                    onFocused(match)
                                }
                            },
                    )
                }
            }
        }
    }
}

@Composable
private fun MatchCard(
    match: Match,
    now: Long,
    scores: Boolean,
    favorite: Boolean,
    hasReminder: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val running = match.running(now)
    val colors = MaterialTheme.colorScheme
    Card(
        onClick = onClick,
        onLongClick = onLongClick,
        modifier = modifier.fillMaxWidth().height(124.dp),
        shape = CardDefaults.shape(shape = StreamHubShapes.chrome),
        colors = CardDefaults.colors(
            containerColor = colors.surfaceVariant,
            contentColor = colors.onSurface,
            focusedContainerColor = colors.surfaceVariant,
            focusedContentColor = colors.onSurface,
        ),
        scale = StreamHubFocus.cardScale(1.04f),
        border = StreamHubFocus.cardBorder(StreamHubShapes.chrome),
    ) {
        Column(modifier = Modifier.fillMaxSize().padding(horizontal = 12.dp, vertical = 10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = match.competition.label,
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                if (favorite) {
                    Icon(painterResource(R.drawable.ic_star), contentDescription = "Lieblingsverein", tint = colors.primary, modifier = Modifier.size(12.dp))
                }
                if (hasReminder) {
                    Icon(painterResource(R.drawable.ic_notifications), contentDescription = "Erinnerung", tint = colors.primary, modifier = Modifier.padding(start = 4.dp).size(12.dp))
                }
                Text(
                    text = timeLabel(match, now),
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = if (running) FontWeight.Bold else null,
                    color = if (running) colors.primary else colors.onSurfaceVariant,
                    maxLines = 1,
                    modifier = Modifier.padding(start = 6.dp),
                )
            }
            Spacer(modifier = Modifier.height(6.dp))
            if (match.isConference) {
                Text(
                    text = "Konferenz",
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 1,
                    modifier = Modifier.padding(vertical = 8.dp),
                )
            } else {
                // Nur während des Spiels: beendete Spiele stehen unter "Verpasst" - dort wäre es ein Spoiler.
                val score = match.score.takeIf { scores && running }
                TeamLine(match.home.orEmpty(), match.homeIcon, score?.first)
                Spacer(modifier = Modifier.height(4.dp))
                TeamLine(match.away.orEmpty(), match.awayIcon, score?.second)
            }
            Spacer(modifier = Modifier.weight(1f))
            val best = match.channels.firstOrNull()
            Text(
                text = when {
                    best == null -> "Kein Sender im Programm"
                    match.channels.size > 1 -> "${ChannelGrouping.baseName(best.name)} · +${match.channels.size - 1}"
                    else -> ChannelGrouping.baseName(best.name)
                },
                style = MaterialTheme.typography.labelSmall,
                color = colors.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (running) {
                val total = (match.end - match.kickoff).coerceAtLeast(1)
                ProgressBar(
                    fraction = ((now - match.kickoff).toFloat() / total).coerceIn(0f, 1f),
                    modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                )
            }
        }
    }
}

@Composable
private fun TeamLine(name: String, icon: String?, score: Int?) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        TeamCrest(url = icon, name = name, modifier = Modifier.size(20.dp))
        Text(
            text = name,
            style = MaterialTheme.typography.bodySmall,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(start = 8.dp).weight(1f),
        )
        if (score != null) {
            Text(text = score.toString(), style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Bold)
        }
    }
}

/** Vereinswappen; ohne Bild oder wenn es nicht lädt ein Kürzel ("Mainz 05" → "MAI"). */
@Composable
private fun TeamCrest(url: String?, name: String, modifier: Modifier = Modifier) {
    var failed by remember(url) { mutableStateOf(false) }
    if (!url.isNullOrBlank() && !failed) {
        AsyncImage(
            model = url,
            contentDescription = name,
            contentScale = ContentScale.Fit,
            onError = { failed = true },
            modifier = modifier,
        )
        return
    }
    Box(
        modifier = modifier.background(MaterialTheme.colorScheme.primaryContainer, StreamHubShapes.field),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = TeamNames.initials(name),
            fontSize = 7.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            color = MaterialTheme.colorScheme.onPrimaryContainer,
        )
    }
}

/**
 * "LIVE · 34′", "LIVE · Halbzeit", "LIVE", sonst die Anstoßzeit (der Tag steht in der Überschrift).
 * Die Minute nur mit Spielplan - im EPG beginnt die Sendung mit dem Vorbericht. Geschätzt aus dem
 * Anstoß: 45 min, ~2 min Nachspielzeit, 15 min Pause.
 */
private fun timeLabel(match: Match, now: Long): String {
    if (match.running(now)) {
        if (!match.key.startsWith("api:") || match.isConference) return "LIVE"
        val elapsed = (now - match.kickoff) / 60_000L + 1
        val minute = when {
            elapsed <= 45 -> "$elapsed′"
            elapsed <= 47 -> "45+′"
            elapsed <= 62 -> "Halbzeit"
            elapsed - 17 <= 90 -> "${elapsed - 17}′"
            else -> "90+′"
        }
        return "LIVE · $minute"
    }
    if (match.isOver(now)) return "Beendet · " + SimpleDateFormat("EE HH:mm", Locale.GERMANY).format(Date(match.kickoff))
    return SimpleDateFormat("HH:mm", Locale.GERMANY).format(Date(match.kickoff))
}

private fun Match.isOver(now: Long): Boolean = finished || end <= now
