package tv.streamhub.feature.epg

import android.view.KeyEvent
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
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
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.tv.material3.Card
import androidx.tv.material3.CardDefaults
import androidx.tv.material3.Icon
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import tv.streamhub.R
import tv.streamhub.core.database.LiveChannelEntity
import tv.streamhub.core.database.ReminderEntity
import tv.streamhub.core.designsystem.ChannelLogo
import tv.streamhub.core.designsystem.ContextMenu
import tv.streamhub.core.designsystem.MenuAction
import tv.streamhub.core.designsystem.StreamHubFocus
import tv.streamhub.core.designsystem.StreamHubShapes
import tv.streamhub.core.designsystem.TvSafeArea
import tv.streamhub.core.designsystem.rememberClock
import tv.streamhub.core.epg.ProgramGenre
import tv.streamhub.core.repository.NowPlayingInfo
import tv.streamhub.core.settings.LocalAppSettings
import tv.streamhub.core.settings.channelLabel
import tv.streamhub.feature.common.HeaderIconButton
import tv.streamhub.feature.common.MiniPlayerSlot
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import kotlin.math.abs
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged

private const val DP_PER_MINUTE = 3.4f
private const val HALF_HOUR_MS = 30 * 60 * 1000L
private const val HOUR_MS = 60 * 60 * 1000L
private const val DAY_MS = 24 * HOUR_MS
private const val GRID_MIN_HOURS = 3
private const val GRID_MAX_HOURS = 8
private val CHANNEL_COLUMN_WIDTH = 224.dp
private val ROW_HEIGHT = 62.dp

/** Höhe der Sendungsinfo, wenn rechts daneben der Mini-Player sitzt. */
private val MINI_PLAYER_HEIGHT = 124.dp

private fun minutesToDp(millis: Long): Dp = (millis / 60_000f * DP_PER_MINUTE).dp

/** Mitternacht des Tages, der [daysBack] Tage vor [reference] liegt - in Gerätezeit. */
private fun startOfDay(reference: Long, daysBack: Int): Long =
    Calendar.getInstance().apply {
        timeInMillis = reference
        add(Calendar.DAY_OF_YEAR, -daysBack)
        set(Calendar.HOUR_OF_DAY, 0)
        set(Calendar.MINUTE, 0)
        set(Calendar.SECOND, 0)
        set(Calendar.MILLISECOND, 0)
    }.timeInMillis

/** "Heute", "Gestern", sonst "Mo 29.09.". */
private fun dayLabel(daysBack: Int, reference: Long): String = when (daysBack) {
    0 -> "Heute"
    1 -> "Gestern"
    else -> SimpleDateFormat("EEE dd.MM.", Locale.GERMANY).format(Date(startOfDay(reference, daysBack)))
}

/**
 * Wie der TV-Standard (Beginn des fokussierten Blocks bei 30 % der Breite, damit man sieht, was
 * danach kommt) - mit einer Ausnahme: Ein Block, der schon über die ganze Breite reicht, bleibt
 * stehen. Sonst sprang das Raster bei Einträgen über viele Stunden (ATV liefert einen über 24 h)
 * an deren Anfang, statt bei "jetzt" zu bleiben.
 */
@OptIn(ExperimentalFoundationApi::class)
private val EpgBringIntoViewSpec = object : BringIntoViewSpec {
    override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float {
        if (offset <= 0f && offset + size >= containerSize) return 0f
        val pivot = 0.3f * containerSize
        val target = if (size <= containerSize && containerSize - pivot < size) containerSize - size else pivot
        return offset - target
    }
}

/**
 * Ein Zeitpunkt sicher INNERHALB der Sendung: die Mitte, höchstens 30 min nach Beginn. Zielt man
 * auf den Beginn selbst, gewinnt bei Tageswechsel oder Rücksprung leicht der Block davor - am
 * anderen Tag beginnt dieselbe Sendung oft ein paar Sekunden später.
 */
private fun NowPlayingInfo.anchorTime(): Long = startMillis + minOf((endMillis - startMillis) / 2, HALF_HOUR_MS)

/** Wohin der Fokus soll: ein Sender (null = erster Sender mit Daten) und eine Uhrzeit darin. */
private data class FocusTarget(val channelId: Int?, val time: Long)

/**
 * Echtes Programmraster: alle Zeilen teilen sich EINEN horizontalen ScrollState, Sendungen sitzen
 * zeitgenau (Startzeit = x-Offset, Dauer = Breite), oben eine Zeitachse, eine goldene Jetzt-Linie
 * und ein Detailpanel für die fokussierte Sendung. Vorher scrollte jede Zeile für sich - Sendungen
 * verschiedener Sender standen nie untereinander.
 *
 * Hat die Kategorie Sender mit Archiv, lässt sich das Raster tageweise zurückblättern (Kopfzeile
 * oder ⏪ ⏩). Jeder Tag beginnt dann um Mitternacht - dieselbe Scroll-Position heißt so an jedem
 * Tag dieselbe Uhrzeit, und ein Tageswechsel bleibt bei "20:15" statt an den Anfang zu springen.
 * Ein durchgehendes Band über alle Archivtage wäre bei 14 Tagen rund 420 Blöcke pro Zeile - zu
 * schwer für den Fire TV Stick; tageweise sind es etwa 30.
 */
@OptIn(FlowPreview::class, ExperimentalFoundationApi::class)
@Composable
fun EpgGuideScreen(
    viewModel: EpgGuideViewModel,
    /** true = Rückkehr aus einer hier gestarteten Wiedergabe: Tag und Fokus bleiben, wo sie waren. */
    restore: Boolean,
    onPlayChannel: (LiveChannelEntity) -> Unit,
    /** Vergangene Sendung: angezeigter Sender, Archivquelle (er selbst oder sein Zwilling), Sendung. */
    onPlayArchive: (channel: LiveChannelEntity, source: LiveChannelEntity, program: NowPlayingInfo) -> Unit,
    /** Schlüssel vorgemerkter Sendungen (ReminderEntity.keyOf) - bekommen ein Glöckchen. */
    reminderKeys: Set<String> = emptySet(),
    onToggleReminder: (LiveChannelEntity, NowPlayingInfo) -> Unit = { _, _ -> },
    /** Ein Sender läuft als Mini-Player weiter - sein Bild sitzt rechts neben der Sendungsinfo. */
    miniPlayerActive: Boolean = false,
    onMiniPlayerFullscreen: () -> Unit = {},
) {
    // Vor dem ersten Lesen von selectedDay: frisch geöffnet = heute, Rückkehr = wie verlassen.
    val restoredFocus = remember { viewModel.startSession(restore) }
    // Erst wenn klar ist, welche Sender ein Archiv haben: davon hängt ab, wo das Raster beginnt
    // (Mitternacht oder jetzt) - sonst spränge es kurz nach dem Öffnen um.
    val sources = viewModel.archiveSources.collectAsState().value ?: run {
        Box(modifier = Modifier.fillMaxSize()) {
            Text(text = "Lädt…", modifier = Modifier.align(Alignment.Center))
        }
        return
    }
    val programsByChannel by viewModel.programsByChannel.collectAsState()
    val selectedDay by viewModel.selectedDay.collectAsState()
    val clock by rememberClock()
    val listState = rememberLazyListState()
    val density = LocalDensity.current
    val timeFormat = remember { SimpleDateFormat("HH:mm", Locale.GERMANY) }
    val archiveDays = remember(sources) { sources.values.maxOfOrNull { it.archiveDays.coerceAtLeast(1) } ?: 0 }
    val hasArchive = archiveDays > 0
    val openedAt = remember { System.currentTimeMillis() }

    // Ohne Archiv beginnt das Raster bei der letzten halben Stunde (halbe Stunden fallen in UTC+1/+2
    // mit den lokalen zusammen); mit Archiv um Mitternacht des gewählten Tages.
    val gridStart = remember(selectedDay) {
        if (hasArchive) startOfDay(openedAt, daysBack = selectedDay) else openedAt - openedAt % HALF_HOUR_MS
    }
    val gridEnd = remember(programsByChannel, gridStart) {
        if (hasArchive && selectedDay > 0) {
            gridStart + DAY_MS
        } else {
            // Nach vorn bis zum spätesten bekannten Sendungsende, 3-8 h ab jetzt.
            val from = openedAt - openedAt % HALF_HOUR_MS
            val latest = programsByChannel.values.flatten().maxOfOrNull { it.endMillis } ?: 0L
            latest.coerceIn(from + GRID_MIN_HOURS * HOUR_MS, from + GRID_MAX_HOURS * HOUR_MS)
        }
    }
    val totalWidth = minutesToDp(gridEnd - gridStart)
    // rememberClock tickt pro Minute - damit wandern Jetzt-Linie und "läuft jetzt" mit.
    val now = remember(clock) { System.currentTimeMillis() }

    // Mit Archiv beginnt auch "heute" um Mitternacht - ohne Vorlauf stünde das Raster beim Öffnen
    // erst bei 00:00, bis der Fokus die laufende Sendung ins Bild zieht.
    val scrollState = rememberScrollState(
        remember {
            val anchor = (restoredFocus?.second ?: openedAt) - HALF_HOUR_MS
            with(density) { minutesToDp((anchor - gridStart).coerceAtLeast(0)).roundToPx() }
        },
    )

    var focused by remember { mutableStateOf<Pair<LiveChannelEntity, NowPlayingInfo>?>(null) }
    // Langes OK auf einer kommenden Sendung: Menü mit "Erinnern".
    var reminderMenu by remember { mutableStateOf<Pair<LiveChannelEntity, NowPlayingInfo>?>(null) }
    val targetFocus = remember { FocusRequester() }
    var focusTarget by remember {
        mutableStateOf<FocusTarget?>(
            restoredFocus?.let { (channelId, time) -> FocusTarget(channelId, time) } ?: FocusTarget(null, openedAt),
        )
    }
    val firstChannelWithData = viewModel.channels.firstOrNull { programsByChannel[it.streamId]?.isNotEmpty() == true }
    val targetChannelId = focusTarget?.let { it.channelId ?: firstChannelWithData?.streamId }
    val targetHasData = targetChannelId != null && programsByChannel[targetChannelId]?.isNotEmpty() == true

    // Bei der Rückkehr kann die Zielzeile weit unten liegen - erst ins Bild holen, sonst existiert
    // ihr Block noch gar nicht.
    LaunchedEffect(targetChannelId) {
        val id = targetChannelId ?: return@LaunchedEffect
        val index = viewModel.channels.indexOfFirst { it.streamId == id }
        if (index > 0 && listState.layoutInfo.visibleItemsInfo.none { it.index == index }) {
            listState.scrollToItem((index - 1).coerceAtLeast(0))
        }
    }
    // Fokus setzen, sobald die Zielzeile Daten hat; die Blöcke entstehen erst nach der Messung der
    // LazyColumn - deshalb über einige Frames hinweg versuchen. Danach Ziel löschen, damit später
    // nachladende Zeilen den Fokus nicht wieder an sich reißen.
    LaunchedEffect(focusTarget, targetHasData) {
        if (focusTarget == null || !targetHasData) return@LaunchedEffect
        repeat(15) {
            withFrameNanos { }
            if (runCatching { targetFocus.requestFocus() }.isSuccess) {
                focusTarget = null
                return@LaunchedEffect
            }
        }
    }

    /**
     * Tag wechseln, bei gleicher Uhrzeit. [moveFocus] nur bei ⏪ ⏩: von den Knöpfen der Kopfzeile
     * aus soll man mehrmals hintereinander drücken können, ohne dass der Fokus ins Raster springt.
     */
    fun switchDay(day: Int, moveFocus: Boolean) {
        val target = day.coerceIn(0, archiveDays)
        if (target == selectedDay) return
        val visibleTime = gridStart + (scrollState.value / density.density / DP_PER_MINUTE * 60_000f).toLong()
        val reference = focused?.second?.anchorTime() ?: visibleTime
        val timeOfDay = (reference - gridStart).coerceIn(0, DAY_MS - 1)
        if (moveFocus) focusTarget = FocusTarget(focused?.first?.streamId, startOfDay(openedAt, target) + timeOfDay)
        viewModel.selectDay(target)
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            // ⏪ ⏩ blättern tageweise - haben die Fernbedienungen von Shield und Fire TV beide.
            .onPreviewKeyEvent { event ->
                if (!hasArchive || event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                when (event.nativeKeyEvent.keyCode) {
                    KeyEvent.KEYCODE_MEDIA_REWIND -> {
                        switchDay(selectedDay + 1, moveFocus = true)
                        true
                    }
                    KeyEvent.KEYCODE_MEDIA_FAST_FORWARD -> {
                        switchDay(selectedDay - 1, moveFocus = true)
                        true
                    }
                    else -> false
                }
            },
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(56.dp)
                .padding(horizontal = TvSafeArea.horizontal),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "PROGRAMMÜBERSICHT",
                style = MaterialTheme.typography.labelLarge.copy(letterSpacing = 0.14.em),
                color = MaterialTheme.colorScheme.primary,
            )
            Text(
                text = "${viewModel.channels.size} Sender",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = 16.dp),
            )
            if (hasArchive) {
                DaySwitcher(
                    label = dayLabel(selectedDay, openedAt),
                    onBack = { switchDay(selectedDay + 1, moveFocus = false) },
                    onForward = { switchDay(selectedDay - 1, moveFocus = false) },
                    modifier = Modifier.padding(start = 28.dp),
                )
            }
            Spacer(modifier = Modifier.weight(1f))
            Text(
                text = clock,
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        Row(verticalAlignment = Alignment.Top) {
            FocusedProgramPanel(
                entry = focused,
                now = now,
                timeFormat = timeFormat,
                hasArchive = hasArchive,
                focusedHasArchive = focused?.first?.streamId?.let { it in sources } == true,
                genre = focused?.let { (channel, program) ->
                    ProgramGenre.of(program.title, program.description, program.startMillis, program.endMillis, channel.name)
                },
                modifier = Modifier.weight(1f),
                height = if (miniPlayerActive) MINI_PLAYER_HEIGHT else 88.dp,
            )
            if (miniPlayerActive) {
                MiniPlayerSlot(
                    onClick = onMiniPlayerFullscreen,
                    modifier = Modifier
                        .padding(end = TvSafeArea.horizontal, top = 6.dp)
                        .height(MINI_PLAYER_HEIGHT - 12.dp)
                        .aspectRatio(16f / 9f),
                )
            }
        }

        TimeAxis(
            gridStart = gridStart,
            gridEnd = gridEnd,
            totalWidth = totalWidth,
            scrollState = scrollState,
            timeFormat = timeFormat,
        )

        if (viewModel.channels.isEmpty()) {
            Box(modifier = Modifier.fillMaxSize()) {
                Text(text = "Keine Sender in dieser Kategorie.", modifier = Modifier.align(Alignment.Center))
            }
            return@Column
        }

        // Programmdaten nur für sichtbare Zeilen (+ Vorlauf) nachladen, und erst wenn das Scrollen
        // kurz zur Ruhe kommt - beim schnellen Durchblättern sonst ein Abruf pro gestreifter Zeile.
        LaunchedEffect(listState) {
            snapshotFlow {
                val visible = listState.layoutInfo.visibleItemsInfo
                (visible.firstOrNull()?.index ?: 0) to (visible.lastOrNull()?.index ?: 0)
            }
                .distinctUntilChanged()
                .debounce(250)
                .collect { (first, last) -> viewModel.ensureLoaded(first, last) }
        }

        CompositionLocalProvider(LocalBringIntoViewSpec provides EpgBringIntoViewSpec) {
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(top = 4.dp, bottom = TvSafeArea.vertical),
        ) {
            items(viewModel.channels, key = { it.streamId }) { channel ->
                val isTarget = channel.streamId == targetChannelId
                EpgRow(
                    channel = channel,
                    hasArchive = channel.streamId in sources,
                    reminderKeys = reminderKeys,
                    onLongPress = { program -> if (program.startMillis > now) reminderMenu = channel to program },
                    programs = programsByChannel[channel.streamId],
                    gridStart = gridStart,
                    gridEnd = gridEnd,
                    totalWidth = totalWidth,
                    now = now,
                    scrollState = scrollState,
                    focusTime = if (isTarget) focusTarget?.time else null,
                    focusRequester = if (isTarget) targetFocus else null,
                    onFocused = { program ->
                        focused = channel to program
                        viewModel.rememberFocus(channel.streamId, program.anchorTime())
                    },
                    onOpen = { program ->
                        // Vorbei und im Archiv: aus dem Archiv. Alles andere (läuft gerade, kommt
                        // noch) startet wie bisher den Sender - ein stummes "nichts" auf künftigen
                        // Sendungen wirkte wie ein Hänger.
                        val source = sources[channel.streamId]
                        if (source != null && program.endMillis <= now) {
                            onPlayArchive(channel, source, program)
                        } else {
                            onPlayChannel(channel)
                        }
                    },
                )
            }
        }
        }
    }

    reminderMenu?.let { (channel, program) ->
        val isSet = ReminderEntity.keyOf(channel.streamId, program.startMillis) in reminderKeys
        ContextMenu(
            title = program.title,
            subtitle = "${channel.name} · ${SimpleDateFormat("EEE HH:mm", Locale.GERMANY).format(Date(program.startMillis))}",
            actions = listOf(
                MenuAction(if (isSet) "Erinnerung entfernen" else "Erinnern", R.drawable.ic_notifications) {
                    onToggleReminder(channel, program)
                },
            ),
            onDismiss = { reminderMenu = null },
        )
    }
}

/** "⏪ Heute ⏩" - die Knöpfe zeigen dieselben Symbole wie die Fernbedienungstasten dafür. */
@Composable
private fun DaySwitcher(
    label: String,
    onBack: () -> Unit,
    onForward: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(modifier = modifier, verticalAlignment = Alignment.CenterVertically) {
        HeaderIconButton(iconRes = R.drawable.ic_fast_rewind, contentDescription = "Einen Tag zurück", onClick = onBack)
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.primary,
            textAlign = TextAlign.Center,
            modifier = Modifier.widthIn(min = 104.dp).padding(horizontal = 10.dp),
        )
        HeaderIconButton(iconRes = R.drawable.ic_fast_forward, contentDescription = "Einen Tag vor", onClick = onForward)
    }
}

@Composable
private fun FocusedProgramPanel(
    entry: Pair<LiveChannelEntity, NowPlayingInfo>?,
    now: Long,
    timeFormat: SimpleDateFormat,
    hasArchive: Boolean,
    /** Die fokussierte Sendung gehört zu einem Sender mit Archiv (eigenem oder über den Zwilling). */
    focusedHasArchive: Boolean,
    genre: ProgramGenre?,
    modifier: Modifier = Modifier,
    height: Dp = 88.dp,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .height(height)
            .padding(horizontal = TvSafeArea.horizontal, vertical = 6.dp),
    ) {
        if (entry == null) {
            Text(
                text = if (hasArchive) {
                    "Sendung wählen - OK startet den Sender. ⏪ ⏩ blättert tageweise zurück."
                } else {
                    "Sendung wählen - OK startet den Sender."
                },
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            return@Column
        }
        val (channel, program) = entry
        val isNow = now in program.startMillis until program.endMillis
        val inArchive = focusedHasArchive && program.endMillis <= now
        val otherDay = startOfDay(program.startMillis, 0) != startOfDay(now, 0)
        Text(
            text = program.title,
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            text = buildString {
                append(channel.name)
                genre?.let { append(" · ").append(it.label) }
                append(" · ")
                if (otherDay) {
                    append(SimpleDateFormat("EEE dd.MM.", Locale.GERMANY).format(Date(program.startMillis)))
                    append(" ")
                }
                append(timeFormat.format(Date(program.startMillis)))
                append(" – ")
                // Über Mitternacht hinweg sonst "05:15 – 05:15".
                if (startOfDay(program.endMillis, 0) != startOfDay(program.startMillis, 0)) {
                    append(SimpleDateFormat("EEE", Locale.GERMANY).format(Date(program.endMillis)))
                    append(" ")
                }
                append(timeFormat.format(Date(program.endMillis)))
                when {
                    isNow -> append(" · läuft jetzt")
                    inArchive -> append(" · im Archiv - OK spielt ab")
                }
            },
            style = MaterialTheme.typography.labelMedium,
            color = if (isNow || inArchive) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = 2.dp),
        )
        if (!program.description.isNullOrBlank()) {
            Text(
                text = program.description,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 2.dp),
            )
        }
    }
}

@Composable
private fun TimeAxis(
    gridStart: Long,
    gridEnd: Long,
    totalWidth: Dp,
    scrollState: ScrollState,
    timeFormat: SimpleDateFormat,
) {
    Row(modifier = Modifier.fillMaxWidth().height(22.dp)) {
        Spacer(modifier = Modifier.width(CHANNEL_COLUMN_WIDTH))
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxHeight()
                .horizontalScroll(scrollState),
        ) {
            Box(modifier = Modifier.width(totalWidth).fillMaxHeight()) {
                var t = gridStart
                while (t < gridEnd) {
                    val x = minutesToDp(t - gridStart)
                    Box(
                        modifier = Modifier
                            .offset(x = x)
                            .width(1.dp)
                            .fillMaxHeight()
                            .background(MaterialTheme.colorScheme.borderVariant),
                    )
                    Text(
                        text = timeFormat.format(Date(t)),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.offset(x = x + 6.dp),
                    )
                    t += HALF_HOUR_MS
                }
            }
        }
    }
}

@Composable
private fun EpgRow(
    channel: LiveChannelEntity,
    /** Eigenes Archiv oder eines über den Zwilling in einer anderen Kategorie. */
    hasArchive: Boolean,
    reminderKeys: Set<String>,
    onLongPress: (NowPlayingInfo) -> Unit,
    programs: List<NowPlayingInfo>?,
    gridStart: Long,
    gridEnd: Long,
    totalWidth: Dp,
    now: Long,
    scrollState: ScrollState,
    /** Uhrzeit, deren Block den Fokus bekommen soll - nur in der Zielzeile gesetzt. */
    focusTime: Long?,
    focusRequester: FocusRequester?,
    onFocused: (NowPlayingInfo) -> Unit,
    onOpen: (NowPlayingInfo) -> Unit,
) {
    // Nur was in diesem Tagesfenster liegt - die volle Archiv-Tabelle umfasst zwei Wochen. Dazu
    // je Sendung das sichtbare Ende: manche Panels liefern sich überlappende Einträge (leicht
    // versetzte Doppel), die sonst übereinander lägen. Jeder Block endet deshalb spätestens dort,
    // wo der nächste beginnt; abgespielt wird weiterhin mit den echten Zeiten.
    val visible = remember(programs, gridStart, gridEnd) {
        val inWindow = programs
            ?.filter { it.endMillis > gridStart && it.startMillis < gridEnd }
            ?.sortedBy { it.startMillis }
            ?: return@remember null
        inWindow
            .mapIndexed { index, program ->
                program to minOf(program.endMillis, inWindow.getOrNull(index + 1)?.startMillis ?: program.endMillis)
            }
            .filter { (program, displayEnd) -> displayEnd > program.startMillis }
    }
    // Der Block, der die Zieluhrzeit abdeckt; liegt sie in einer Lücke, der nächstgelegene. Nach
    // dem SICHTBAREN Ende - sonst gewann ein gekappter 24-h-Eintrag, der "jetzt" nur auf dem Papier
    // abdeckt, und das Raster sprang an seinen Anfang.
    val focusProgram = remember(visible, focusTime) {
        if (focusTime == null) {
            null
        } else {
            visible?.minByOrNull { (program, displayEnd) ->
                if (focusTime in program.startMillis until displayEnd) {
                    0L
                } else {
                    minOf(abs(program.startMillis - focusTime), abs(displayEnd - focusTime))
                }
            }?.first
        }
    }
    // Platzhalter dort, wo man gerade hinschaut: beim heutigen Tag mit Archiv bei "jetzt" statt
    // bei 00:00 - sonst läge das einzige fokussierbare Element der Zeile außerhalb des Bildes.
    val placeholderOffset = if (now in gridStart until gridEnd) minutesToDp(now - gridStart) else 0.dp

    Row(modifier = Modifier.fillMaxWidth().height(ROW_HEIGHT)) {
        ChannelCell(channel = channel, modifier = Modifier.width(CHANNEL_COLUMN_WIDTH).fillMaxHeight())

        // Ein ScrollState für alle Zeilen: fokussiert der Nutzer einen Block am rechten Rand,
        // scrollt die Fokus-Logik diese Zeile - und damit alle anderen samt Zeitachse mit.
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxHeight()
                .horizontalScroll(scrollState),
        ) {
            Box(modifier = Modifier.width(totalWidth).fillMaxHeight()) {
                when {
                    visible == null -> PlaceholderBlock(text = "Lädt…", modifier = Modifier.offset(x = placeholderOffset))
                    visible.isEmpty() -> PlaceholderBlock(
                        text = "Keine Programmdaten",
                        modifier = Modifier.offset(x = placeholderOffset),
                    )
                    else -> visible.forEach { (program, displayEnd) ->
                        // key: beim Tageswechsel sollen Blöcke nicht positionsweise wiederverwendet
                        // werden - sonst bliebe der Fokus an einem Block hängen, der nun eine ganz
                        // andere Sendung zeigt.
                        key(program.startMillis) {
                            // Was das Raster zeigt: bei gekappten Überlappungen endet die Sendung
                            // früher. Fokus, "läuft jetzt" und Detailpanel richten sich danach;
                            // abgespielt wird mit den echten Zeiten.
                            val shown = if (displayEnd < program.endMillis) program.copy(endMillis = displayEnd) else program
                            val start = maxOf(shown.startMillis, gridStart)
                            val end = minOf(shown.endMillis, gridEnd)
                            val isNow = now in shown.startMillis until shown.endMillis
                            val isPast = shown.endMillis <= now
                            ProgramBlock(
                                program = shown,
                                genre = remember(program) {
                                    ProgramGenre.of(program.title, program.description, program.startMillis, program.endMillis, channel.name)
                                },
                                isCurrentlyAiring = isNow,
                                isPast = isPast,
                                fromArchive = isPast && hasArchive,
                                hasReminder = ReminderEntity.keyOf(channel.streamId, program.startMillis) in reminderKeys,
                                onLongClick = { onLongPress(program) },
                                width = minutesToDp(end - start),
                                modifier = Modifier.offset(x = minutesToDp(start - gridStart)),
                                focusRequester = if (program === focusProgram) focusRequester else null,
                                onFocused = { onFocused(shown) },
                                onClick = { onOpen(program) },
                            )
                        }
                    }
                }
                if (now in gridStart until gridEnd) {
                    Box(
                        modifier = Modifier
                            .offset(x = minutesToDp(now - gridStart))
                            .width(2.dp)
                            .fillMaxHeight()
                            .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.75f)),
                    )
                }
            }
        }
    }
}

@Composable
private fun ChannelCell(channel: LiveChannelEntity, modifier: Modifier = Modifier) {
    Row(
        modifier = modifier.padding(start = TvSafeArea.horizontal, end = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(30.dp)
                .background(androidx.compose.ui.graphics.Color.White.copy(alpha = 0.9f), StreamHubShapes.field)
                .padding(3.dp),
            contentAlignment = Alignment.Center,
        ) {
            ChannelLogo(url = channel.streamIcon, name = channel.name, onLight = true, modifier = Modifier.fillMaxSize())
        }
        Text(
            text = channelLabel(channel.num, channel.name, LocalAppSettings.current),
            style = MaterialTheme.typography.labelMedium,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(start = 8.dp),
        )
    }
}

/**
 * Fokussierbarer Platzhalter statt reinem Text - ohne mindestens ein fokussierbares Element
 * pro Zeile hat die Fernbedienung nichts, wohin sie beim Hoch/Runter-Navigieren springen kann.
 */
@Composable
private fun PlaceholderBlock(text: String, modifier: Modifier = Modifier) {
    Card(
        onClick = {},
        modifier = modifier
            .width(220.dp)
            .fillMaxHeight()
            .padding(top = 2.dp, bottom = 2.dp, end = 2.dp),
        shape = CardDefaults.shape(shape = StreamHubShapes.field),
        colors = CardDefaults.colors(
            containerColor = MaterialTheme.colorScheme.surface,
            contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
            focusedContainerColor = MaterialTheme.colorScheme.surfaceVariant,
            focusedContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
        ),
        scale = CardDefaults.scale(focusedScale = 1f),
        border = StreamHubFocus.cardBorder(StreamHubShapes.field),
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
        )
    }
}

@Composable
private fun ProgramBlock(
    program: NowPlayingInfo,
    /** Sparte für die Farbe - null = keine sichere Zuordnung, dann neutral. */
    genre: ProgramGenre?,
    isCurrentlyAiring: Boolean,
    /** Schon gelaufen - etwas zurückgenommen dargestellt. */
    isPast: Boolean,
    /** Schon gelaufen UND im Archiv abrufbar - bekommt den goldenen Rückspul-Pfeil. */
    fromArchive: Boolean,
    /** Vorgemerkt - bekommt ein goldenes Glöckchen. */
    hasReminder: Boolean,
    onLongClick: () -> Unit,
    width: Dp,
    modifier: Modifier = Modifier,
    focusRequester: FocusRequester?,
    onFocused: () -> Unit,
    onClick: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val container = when {
        isCurrentlyAiring -> colors.primaryContainer
        isPast -> colors.surface
        // Dezent eingefärbt - der Titel bleibt die Hauptsache.
        genre != null -> lerp(colors.surfaceVariant, genre.color, 0.32f)
        else -> colors.surfaceVariant
    }
    Card(
        onClick = onClick,
        onLongClick = onLongClick,
        modifier = modifier
            .width(width)
            .fillMaxHeight()
            .padding(top = 2.dp, bottom = 2.dp, end = 2.dp)
            .then(if (focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier)
            .onFocusChanged { if (it.isFocused) onFocused() },
        shape = CardDefaults.shape(shape = StreamHubShapes.field),
        colors = CardDefaults.colors(
            containerColor = container,
            contentColor = when {
                isCurrentlyAiring -> colors.onPrimaryContainer
                isPast -> colors.onSurfaceVariant
                else -> colors.onSurface
            },
            focusedContainerColor = if (isPast) colors.surfaceVariant else container,
            focusedContentColor = colors.onSurface,
        ),
        // Kein Scale im Raster - vergrößerte Blöcke würden die Nachbarn überlappen.
        scale = CardDefaults.scale(focusedScale = 1f),
        border = StreamHubFocus.cardBorder(StreamHubShapes.field),
    ) {
        Row(modifier = Modifier.fillMaxSize()) {
            // Läuft gerade: goldener Balken. Sonst - auch bei Gelaufenem und hinter der Jetzt-Farbe -
            // ein Balken in der Farbe der Sparte, damit sie überall erkennbar bleibt.
            val bar = if (isCurrentlyAiring) colors.primary else genre?.color
            if (bar != null) {
                Box(
                    modifier = Modifier
                        .width(3.dp)
                        .fillMaxHeight()
                        .background(bar),
                )
            }
            Column(
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (hasReminder && width >= 72.dp) {
                        Icon(
                            painter = painterResource(R.drawable.ic_notifications),
                            contentDescription = "Erinnerung gesetzt",
                            tint = colors.primary,
                            modifier = Modifier.padding(end = 4.dp).size(11.dp),
                        )
                    }
                    // Schmale Blöcke (Kurzsendungen) behalten den Platz für den Titel.
                    if (fromArchive && width >= 72.dp) {
                        Icon(
                            painter = painterResource(R.drawable.ic_fast_rewind),
                            contentDescription = null,
                            tint = colors.primary,
                            modifier = Modifier.padding(end = 4.dp).size(11.dp),
                        )
                    }
                    Text(
                        text = program.title,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = if (isCurrentlyAiring) FontWeight.SemiBold else FontWeight.Normal,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (width > 96.dp && !program.description.isNullOrBlank()) {
                    Text(
                        text = program.description,
                        style = MaterialTheme.typography.labelSmall,
                        color = if (isCurrentlyAiring) colors.onPrimaryContainer.copy(alpha = 0.8f) else colors.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(top = 2.dp),
                    )
                }
            }
        }
    }
}
