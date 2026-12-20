package tv.streamhub.feature.home

import androidx.activity.compose.BackHandler
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.tv.material3.Button
import androidx.tv.material3.Card
import androidx.tv.material3.CardDefaults
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.Icon
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import coil.compose.AsyncImage
import tv.streamhub.R
import tv.streamhub.core.apps.AppArt
import tv.streamhub.core.apps.AppArtSource
import tv.streamhub.core.apps.InstalledApp
import tv.streamhub.core.apps.StreamingApp
import tv.streamhub.core.apps.StreamingApps
import tv.streamhub.core.database.LiveChannelEntity
import tv.streamhub.core.database.MediaFavoriteEntity
import tv.streamhub.core.database.SeriesEntity
import tv.streamhub.core.database.VodItemEntity
import tv.streamhub.core.database.WatchHistoryEntity
import tv.streamhub.core.designsystem.ChannelLogo
import tv.streamhub.core.designsystem.ContextMenu
import tv.streamhub.core.designsystem.HeroScrim
import tv.streamhub.core.designsystem.MenuAction
import tv.streamhub.core.designsystem.endsAtLabel
import tv.streamhub.core.designsystem.favoriteAction
import tv.streamhub.core.designsystem.MediaTile
import tv.streamhub.core.designsystem.MediaTileVariant
import tv.streamhub.core.designsystem.ProgressBar
import tv.streamhub.core.designsystem.SectionTitle
import tv.streamhub.core.designsystem.StreamHubButtons
import tv.streamhub.core.designsystem.StreamHubFocus
import tv.streamhub.core.designsystem.StreamHubShapes
import tv.streamhub.core.designsystem.TvSafeArea
import tv.streamhub.core.designsystem.formatRating
import tv.streamhub.core.designsystem.watchedActions
import tv.streamhub.core.repository.EmbyItem
import tv.streamhub.core.repository.MediaFavoritesRepository
import tv.streamhub.core.repository.SeriesUpdates
import tv.streamhub.core.repository.NowPlayingInfo
import tv.streamhub.core.repository.SeriesWatchIndex
import tv.streamhub.core.repository.WATCHED_FRACTION
import tv.streamhub.core.repository.WatchMark
import tv.streamhub.core.repository.isNextUp
import tv.streamhub.core.repository.liveStreamId
import tv.streamhub.core.repository.seriesWatchState
import tv.streamhub.core.repository.startedFraction
import tv.streamhub.core.repository.vodFraction
import tv.streamhub.core.repository.watchedBadge
import tv.streamhub.core.settings.HomeRowKind
import tv.streamhub.core.settings.LocalAppSettings
import tv.streamhub.core.util.SmartTubeLauncher
import tv.streamhub.feature.common.AppHeader
import tv.streamhub.feature.common.AppSection
import tv.streamhub.feature.common.LocalSources
import tv.streamhub.feature.livetv.progressFraction
import tv.streamhub.feature.mymedia.embyTileVariant
import kotlinx.coroutines.delay
import kotlin.math.abs

// Kopfzeile 64 + Hero 240 + Zeilentitel + erste Zeile (Landscape-Kachel 176 dp, skaliert 1.06)
// müssen in 540 dp passen - sonst scrollt die LazyColumn beim Kaltstart und der Hero ist halb weg.
private const val HERO_HEIGHT_DP = 240

// Steht die Streaming-Leiste zwischen Hero und erster Zeile, gibt der Hero ihre Höhe ab - sonst
// passte die erste Zeile beim Start nicht mehr ins Bild.
private val APP_TILE_WIDTH = 96.dp
private val APP_TILE_HEIGHT = 54.dp
private val APP_ROW_PADDING = PaddingValues(start = TvSafeArea.horizontal, end = TvSafeArea.horizontal, top = 8.dp, bottom = 2.dp)
private const val APP_ROW_HEIGHT_DP = 64

/**
 * "Nur so weit scrollen wie nötig" - aber mit Rändern: unten bleibt der Overscan-Sicherheitsrand
 * frei (der Foundation-Standard klebt die fokussierte Zeile an die Bildkante, auf dem Fernseher
 * wäre sie angeschnitten), oben bleibt Platz für den Zeilentitel, der ein eigenes Item ist.
 *
 * Ausnahme: steht der Fokus im Hero oder in der ersten Zeile, geht es ganz nach oben. Sonst rückte
 * die erste Zeile beim Hochblättern nur bis unter ihren Titel, und vom Hero blieb ein Streifen.
 */
@OptIn(ExperimentalFoundationApi::class)
private class SafeAreaBringIntoViewSpec(
    private val topInset: Float,
    private val bottomInset: Float,
    private val listState: LazyListState,
    private val pinToTop: () -> Boolean,
) : BringIntoViewSpec {
    override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float {
        val leading = offset
        val trailing = offset + size
        val bottomLimit = containerSize - bottomInset
        if (pinToTop()) {
            // Die Restdistanz kennt die Liste nur, solange der Hero gemessen ist; sonst erst eine
            // Bildhöhe - die Animation fragt jedes Bild neu und landet so genau oben.
            val hero = listState.layoutInfo.visibleItemsInfo.firstOrNull()?.takeIf { it.index == 0 }
            val toTop = hero?.offset?.toFloat()?.coerceAtMost(0f) ?: -containerSize
            // Aber nie so weit, dass das fokussierte Element unten aus dem sicheren Bereich fällt.
            return maxOf(toTop, trailing - bottomLimit)
        }
        return when {
            leading >= topInset && trailing <= bottomLimit -> 0f
            leading < topInset && trailing > bottomLimit -> 0f
            abs(leading - topInset) < abs(trailing - bottomLimit) -> leading - topInset
            else -> trailing - bottomLimit
        }
    }
}
private val LANDSCAPE_TILE_WIDTH = 176.dp
private val POSTER_TILE_WIDTH = 124.dp

/** Welche Zeile die erste sichtbare ist - dort landet der Fokus beim Betreten. */
/** Was auf einem anderen Gerät läuft - [inRoom] = "im Wohnzimmer". */
class ElsewhereOffer(val inRoom: String, val title: String, val subtitle: String?, val imageUrl: String?)

private enum class HomeRow { Elsewhere, StreamingApps, ContinueWatching, NewEpisodes, Favorites, MediaFavorites, NowOnTv, NewMovies, NewSeries, EmbyLatest, RecentlyWatched, QuickLinks }

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun HomeScreen(
    viewModel: HomeViewModel,
    /** Lieblingsserien mit neuen Folgen: Serien-ID -> Anzahl (SeriesUpdates). */
    newEpisodeCounts: Map<Int, Int>,
    /** Lieblingsserien mit neuen Folgen: Serien-ID -> erste neue (Staffel, Folge), soweit bekannt. */
    firstNewEpisodes: Map<Int, Pair<Int, Int>>,
    /** Zeile "Neue Folgen": erste neue Folge abspielen. */
    onPlayNewEpisode: (MediaFavoriteEntity) -> Unit,
    /** Zeile "Neue Folgen": Hinweis entfernen, ohne die Serie zu öffnen. */
    onDismissNewEpisodes: (seriesId: Int) -> Unit,
    /** Gesehen-Stand je Film/Folge und Anteil gesehener Folgen je Serie - Haken und Balken auf den Kacheln. */
    watchProgress: Map<String, Float>,
    seriesWatch: SeriesWatchIndex,
    onSetWatched: (WatchMark, Boolean) -> Unit,
    /** "Dein Anbieter-Abo läuft am … ab" - ab zwei Wochen vor Ende; null = kein Hinweis. */
    aboNotice: String?,
    /** Läuft auf einem anderen Gerät gerade etwas: ganz oben "Hier weiterschauen". */
    elsewhere: ElsewhereOffer?,
    onTakeOver: () -> Unit,
    onNavigateSection: (AppSection) -> Unit,
    onSearch: () -> Unit,
    onOpenSettings: () -> Unit,
    onPlayEntry: (WatchHistoryEntity) -> Unit,
    onPlayChannel: (LiveChannelEntity) -> Unit,
    onOpenVod: (VodItemEntity) -> Unit,
    onOpenSeries: (SeriesEntity) -> Unit,
    onOpenEmbyItem: (EmbyItem) -> Unit,
    onForgetEntry: (WatchHistoryEntity) -> Unit,
    /** Favorit an/aus für den Sender dieser Variante. */
    onToggleChannelFavorite: (streamId: Int) -> Unit,
    onOpenMediaFavorite: (MediaFavoriteEntity) -> Unit,
    onToggleMediaFavorite: (MediaFavoriteEntity) -> Unit,
    /** Streaming-Leiste: die Apps dieses Geräts; null = noch nicht gelesen. */
    installedApps: List<InstalledApp>?,
    appArt: AppArtSource,
    onOpenApp: (StreamingApp) -> Unit,
    onHideApp: (StreamingApp) -> Unit,
    /** Streaming-Leiste umsortiert: Paketnamen in der neuen Reihenfolge. */
    onArrangeApps: (List<String>) -> Unit,
) {
    val continueWatching by viewModel.continueWatching.collectAsState()
    val recentlyWatched by viewModel.recentlyWatched.collectAsState()
    val recentChannels by viewModel.recentChannels.collectAsState()
    val favoriteChannels by viewModel.favoriteChannels.collectAsState()
    val channelNowPlaying by viewModel.channelNowPlaying.collectAsState()
    val newMovies by viewModel.newMovies.collectAsState()
    val newSeries by viewModel.newSeries.collectAsState()
    val embyLatest by viewModel.embyLatest.collectAsState()
    val favoriteIds by viewModel.favoriteIds.collectAsState()
    val mediaFavorites by viewModel.mediaFavorites.collectAsState()
    val mediaFavoriteKeys by viewModel.mediaFavoriteKeys.collectAsState()
    // Lieblingsserien (Anbieter) mit neuen Folgen - die Zeile gibt es nur, wenn hier etwas steht.
    val newEpisodeSeries = remember(mediaFavorites, newEpisodeCounts) {
        mediaFavorites.filter { it.kind == MediaFavoriteEntity.KIND_SERIES && (it.refId.toIntOrNull()?.let(newEpisodeCounts::get) ?: 0) > 0 }
    }

    // Langes OK öffnet ein kleines Menü statt sofort zu handeln - vorher räumte langes OK einen
    // Eintrag kommentarlos weg, ohne dass man das wissen konnte.
    var menu by remember { mutableStateOf<HomeMenu?>(null) }

    // Immersiver Hero: zeigt die gerade fokussierte Verlaufs-Kachel, entprellt gegen schnelles
    // Durchblättern; ohne Fokus den obersten Weiterschauen-Eintrag bzw. den letzten Sender.
    var focusedEntry by remember { mutableStateOf<WatchHistoryEntity?>(null) }
    var heroEntry by remember { mutableStateOf<WatchHistoryEntity?>(null) }
    val fallbackEntry = continueWatching.firstOrNull() ?: recentChannels.firstOrNull() ?: recentlyWatched.firstOrNull()
    LaunchedEffect(focusedEntry, fallbackEntry) {
        val target = focusedEntry ?: fallbackEntry
        if (target != heroEntry) {
            if (focusedEntry != null) delay(250)
            heroEntry = target
        }
    }

    LaunchedEffect(Unit) { viewModel.refreshNowPlaying() }

    val appSettings = LocalAppSettings.current
    val layout = appSettings.homeLayout
    // App, die gerade verschoben wird (Paketname). Die neue Reihenfolge gilt sofort hier und wird
    // erst am Ende gespeichert; bis die Einstellung zurückkommt, bleibt sie stehen - sonst spränge
    // die Leiste kurz auf den alten Stand.
    var movingApp by remember { mutableStateOf<String?>(null) }
    var newAppOrder by remember { mutableStateOf<List<String>?>(null) }
    val appChoice = newAppOrder?.let { appSettings.streamingApps.copy(order = it) } ?: appSettings.streamingApps
    val streamingApps = remember(installedApps, appChoice) {
        installedApps?.let { StreamingApps.shown(it, appChoice) }
    }
    LaunchedEffect(appSettings.streamingApps.order) { if (movingApp == null) newAppOrder = null }
    fun finishMovingApp() {
        if (movingApp == null) return
        movingApp = null
        newAppOrder?.let(onArrangeApps)
    }
    BackHandler(enabled = movingApp != null) { finishMovingApp() }
    // Per Sprachbefehl weggeschaltet oder die App gerade deinstalliert: nicht im Verschieben hängen bleiben.
    DisposableEffect(Unit) { onDispose { finishMovingApp() } }
    LaunchedEffect(streamingApps) { if (streamingApps?.none { it.packageName == movingApp } == true) finishMovingApp() }
    val appRowState = rememberLazyListState()
    val movingTile = remember { BringIntoViewRequester() }
    LaunchedEffect(newAppOrder) {
        if (movingApp == null) return@LaunchedEffect
        // Erst nach der Messung sitzt die Kachel am neuen Platz.
        withFrameNanos { }
        movingTile.bringIntoView()
    }
    fun moveApp(delta: Int) {
        val moved = StreamingApps.move(installedApps ?: return, appChoice, movingApp ?: return, delta)
        if (moved.order == appChoice.order) return
        // Sonst folgt die Leiste der Kachel, die links am Rand stand, statt stehen zu bleiben.
        appRowState.requestScrollToItem(appRowState.firstVisibleItemIndex, appRowState.firstVisibleItemScrollOffset)
        newAppOrder = moved.order
    }
    // Die erste Zeile, die es gerade gibt - in der eingestellten Reihenfolge.
    val firstRow = if (elsewhere != null) {
        HomeRow.Elsewhere
    } else {
        layout.visible.firstNotNullOfOrNull { kind ->
            when (kind) {
                // Zählt nicht als erste Zeile: OK gleich nach dem Start soll weiterschauen und
                // nicht Netflix öffnen. Die Leiste liegt einen Druck nach oben entfernt.
                HomeRowKind.STREAMING_APPS -> null
                HomeRowKind.CONTINUE_WATCHING -> HomeRow.ContinueWatching.takeIf { continueWatching.isNotEmpty() }
                HomeRowKind.NEW_EPISODES -> HomeRow.NewEpisodes.takeIf { newEpisodeSeries.isNotEmpty() }
                HomeRowKind.FAVORITES -> HomeRow.Favorites.takeIf { favoriteChannels.isNotEmpty() }
                HomeRowKind.MEDIA_FAVORITES -> HomeRow.MediaFavorites.takeIf { mediaFavorites.isNotEmpty() }
                HomeRowKind.NOW_ON_TV -> HomeRow.NowOnTv.takeIf { recentChannels.isNotEmpty() }
                HomeRowKind.NEW_MOVIES -> HomeRow.NewMovies.takeIf { newMovies.isNotEmpty() }
                HomeRowKind.NEW_SERIES -> HomeRow.NewSeries.takeIf { newSeries.isNotEmpty() }
                HomeRowKind.EMBY_LATEST -> HomeRow.EmbyLatest.takeIf { embyLatest.isNotEmpty() }
                HomeRowKind.RECENTLY_WATCHED -> HomeRow.RecentlyWatched.takeIf { recentlyWatched.isNotEmpty() }
                HomeRowKind.QUICK_LINKS -> HomeRow.QuickLinks
            }
        } ?: if (streamingApps.isNullOrEmpty()) HomeRow.QuickLinks else HomeRow.StreamingApps
    }
    // Die Leiste steht direkt unter dem Hero (so ab Werk). Solange die Apps noch gelesen werden,
    // bleibt ihr Platz frei - sonst rutschte alles darunter kurz nach dem Start.
    val appsBelowHero = layout.visible.firstOrNull() == HomeRowKind.STREAMING_APPS && streamingApps?.isEmpty() != true
    val firstTileFocus = remember { FocusRequester() }
    val currentFirstRow by rememberUpdatedState(firstRow)
    val historyLoaded by viewModel.historyLoaded.collectAsState()
    val currentHistoryLoaded by rememberUpdatedState(historyLoaded)
    // Einmal pro Betreten, nicht bei jeder nachladenden Zeile (der Fokus darf dem Nutzer nicht
    // unter der Fernbedienung wegspringen). Zwei Fallstricke: (1) beim Kaltstart sind alle Flows
    // im ersten Frame leer - dann wären die Quick-Links "erste Zeile", obwohl gleich Inhalt kommt;
    // deshalb auf die erste Verlaufs-Antwort warten (mit Obergrenze). (2) Die Kachel steckt in
    // einer LazyRow in einer LazyColumn und existiert erst nach der Messung - deshalb über einige
    // Frames hinweg erneut versuchen.
    LaunchedEffect(Unit) {
        val deadline = System.currentTimeMillis() + 4000
        while (!currentHistoryLoaded && System.currentTimeMillis() < deadline) {
            withFrameNanos { }
        }
        // Noch einen Frame, damit die Zeilen aus der Antwort komponiert sind.
        withFrameNanos { }
        repeat(10) {
            withFrameNanos { }
            if (runCatching { firstTileFocus.requestFocus() }.isSuccess) return@LaunchedEffect
        }
    }
    // Nach "Ausblenden" verschwindet die fokussierte Kachel - ohne Ersatz fiel der Fokus auf die
    // Kopfzeile. Stattdessen auf die erste Kachel derselben Zeile; ist die leer geworden, auf die
    // erste Kachel der ersten Zeile.
    val refocus = remember { FocusRequester() }
    var refocusRow by remember { mutableStateOf<HomeRow?>(null) }
    LaunchedEffect(refocusRow) {
        if (refocusRow == null) return@LaunchedEffect
        repeat(10) {
            withFrameNanos { }
            if (runCatching { refocus.requestFocus() }.isSuccess) {
                refocusRow = null
                return@LaunchedEffect
            }
        }
        // Auch hier mehrere Frames: die nachrückende Zeile ist erst nach der Messung da.
        repeat(10) {
            withFrameNanos { }
            if (runCatching { firstTileFocus.requestFocus() }.isSuccess) {
                refocusRow = null
                return@LaunchedEffect
            }
        }
        refocusRow = null
    }
    fun firstTileModifier(row: HomeRow, index: Int): Modifier =
        (if (row == firstRow && index == 0) Modifier.focusRequester(firstTileFocus) else Modifier)
            .then(if (row == refocusRow && index == 0) Modifier.focusRequester(refocus) else Modifier)

    // Foundation 1.7 scrollt auf Fernsehern fokussierte Elemente an einen Pivot bei ~30 % des
    // Viewports - in Grids richtig, hier würde es beim Kaltstart den Hero halb aus dem Bild
    // schieben. Vertikal deshalb minimales Scrollen; die Zeilen behalten das TV-Verhalten.
    val tvBringIntoViewSpec = LocalBringIntoViewSpec.current
    val density = LocalDensity.current
    val listState = rememberLazyListState()
    // Wo der Fokus steht, für die Ganz-nach-oben-Ausnahme der Spec. Die Zeile setzt den Wert, bevor
    // ihre Kachel das Scrollen anstößt (Vorfahren erfahren den Fokuswechsel zuerst).
    var heroFocused by remember { mutableStateOf(false) }
    var focusedRow by remember { mutableStateOf<HomeRow?>(null) }
    fun trackRowFocus(row: HomeRow): Modifier = Modifier.onFocusChanged { state ->
        if (state.hasFocus) focusedRow = row else if (focusedRow == row) focusedRow = null
    }
    val currentAppsBelowHero by rememberUpdatedState(appsBelowHero && elsewhere == null)
    val columnBringIntoViewSpec = remember(density, listState) {
        with(density) {
            SafeAreaBringIntoViewSpec(
                topInset = 44.dp.toPx(),
                bottomInset = (TvSafeArea.vertical + 12.dp).toPx(),
                listState = listState,
                pinToTop = {
                    heroFocused || (focusedRow != null && focusedRow == currentFirstRow) ||
                        (focusedRow == HomeRow.StreamingApps && currentAppsBelowHero)
                },
            )
        }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        AppHeader(
            currentSection = AppSection.HOME,
            onNavigateSection = onNavigateSection,
            onSearch = onSearch,
            onOpenSettings = onOpenSettings,
            transparent = true,
        )

        CompositionLocalProvider(LocalBringIntoViewSpec provides columnBringIntoViewSpec) {
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(bottom = TvSafeArea.vertical + 16.dp),
        ) {
            // Keys auf allen Items: ohne Keys identifiziert die LazyColumn Items über den Index -
            // taucht eine Zeile oberhalb auf, würden alle darunter neu erzeugt und der Fokus ginge
            // verloren (er fiel dann auf die Kopfzeile zurück).
            item(key = "hero") {
                HomeHero(
                    entry = heroEntry,
                    nowPlaying = heroEntry?.liveStreamId()?.let { channelNowPlaying[it] },
                    onPlay = { heroEntry?.let(onPlayEntry) },
                    compact = appsBelowHero,
                    modifier = Modifier.onFocusChanged { heroFocused = it.hasFocus },
                )
            }

            if (aboNotice != null) {
                item(key = "abo") {
                    Text(
                        text = "⚠  $aboNotice",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier
                            .padding(start = TvSafeArea.horizontal, end = TvSafeArea.horizontal, top = 10.dp)
                            .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.12f), StreamHubShapes.field)
                            .padding(horizontal = 14.dp, vertical = 8.dp),
                    )
                }
            }

            if (elsewhere != null) {
                homeRow(title = "Läuft gerade ${elsewhere.inRoom}", rowSpec = tvBringIntoViewSpec, rowModifier = trackRowFocus(HomeRow.Elsewhere)) {
                    item(key = "elsewhere") {
                        MediaTile(
                            title = elsewhere.title,
                            subtitle = elsewhere.subtitle,
                            titleMaxLines = 1,
                            imageUrl = elsewhere.imageUrl,
                            variant = MediaTileVariant.Landscape,
                            badge = "OK: hier weiterschauen",
                            onClick = onTakeOver,
                            modifier = Modifier.width(LANDSCAPE_TILE_WIDTH).then(firstTileModifier(HomeRow.Elsewhere, 0)),
                        )
                    }
                }
            }

            // Reihenfolge und Sichtbarkeit aus den Einstellungen (Einstellungen → Startseite).
            for (row in layout.visible) {
                when (row) {
                    HomeRowKind.STREAMING_APPS -> {
                    if (streamingApps == null) {
                        if (appsBelowHero) item(key = "streaming-apps") { Spacer(modifier = Modifier.height(APP_ROW_HEIGHT_DP.dp)) }
                    } else if (streamingApps.isNotEmpty()) {
                        // Ohne Überschrift: die Banner sprechen für sich, und die Höhe ist knapp.
                        item(key = "streaming-apps") {
                            CompositionLocalProvider(LocalBringIntoViewSpec provides tvBringIntoViewSpec) {
                                LazyRow(
                                    state = appRowState,
                                    modifier = trackRowFocus(HomeRow.StreamingApps).onPreviewKeyEvent { event ->
                                        // Beim Verschieben bleibt der Fokus auf der Kachel: links/rechts schieben,
                                        // hoch/runter tun nichts. OK landet bei der Kachel, ZURÜCK beim BackHandler.
                                        if (movingApp == null) return@onPreviewKeyEvent false
                                        val delta = when (event.key) {
                                            Key.DirectionLeft -> -1
                                            Key.DirectionRight -> 1
                                            Key.DirectionUp, Key.DirectionDown -> 0
                                            else -> return@onPreviewKeyEvent false
                                        }
                                        if (event.type == KeyEventType.KeyDown && delta != 0) moveApp(delta)
                                        true
                                    },
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    contentPadding = APP_ROW_PADDING,
                                ) {
                                    itemsIndexed(streamingApps, key = { _, app -> app.packageName }) { index, app ->
                                        val moving = app.packageName == movingApp
                                        StreamingAppTile(
                                            app = app,
                                            appArt = appArt,
                                            moving = moving,
                                            onClick = { if (movingApp != null) finishMovingApp() else onOpenApp(app) },
                                            onLongClick = { if (movingApp != null) finishMovingApp() else menu = HomeMenu.App(app) },
                                            modifier = firstTileModifier(HomeRow.StreamingApps, index).then(
                                                when {
                                                    moving -> Modifier.bringIntoViewRequester(movingTile)
                                                    // Die anderen rücken sichtbar zur Seite.
                                                    movingApp != null -> Modifier.animateItem(fadeInSpec = null, fadeOutSpec = null)
                                                    else -> Modifier
                                                },
                                            ),
                                        )
                                    }
                                }
                            }
                        }
                    }
                    }
                    HomeRowKind.CONTINUE_WATCHING -> {
                    if (continueWatching.isNotEmpty()) {
                        homeRow(title = "Weiterschauen", rowSpec = tvBringIntoViewSpec, rowModifier = trackRowFocus(HomeRow.ContinueWatching)) {
                            itemsIndexed(continueWatching, key = { _, e -> e.contentKey }) { index, entry ->
                                MediaTile(
                                    title = entry.title,
                                    subtitle = entry.subtitle,
                                    titleMaxLines = 1,
                                    imageUrl = entry.backdropUrl ?: entry.imageUrl,
                                    fallbackImageUrl = entry.imageUrl,
                                    variant = MediaTileVariant.Landscape,
                                    progress = entry.progressFraction(),
                                    badge = if (entry.isNextUp()) "Nächste Folge" else remainingLabel(entry),
                                    onClick = { onPlayEntry(entry) },
                                    onLongClick = {
                                        menu = HomeMenu.Entry(entry, HomeRow.ContinueWatching, playLabel = if (entry.isNextUp()) "Abspielen" else "Weiterschauen")
                                    },
                                    onFocused = { focusedEntry = entry },
                                    modifier = Modifier.width(LANDSCAPE_TILE_WIDTH).then(firstTileModifier(HomeRow.ContinueWatching, index)),
                                )
                            }
                        }
                    }
                    }
                    HomeRowKind.NEW_EPISODES -> {
                    if (newEpisodeSeries.isNotEmpty()) {
                        homeRow(title = "Neue Folgen", rowSpec = tvBringIntoViewSpec, rowModifier = trackRowFocus(HomeRow.NewEpisodes)) {
                            itemsIndexed(newEpisodeSeries, key = { _, f -> "new_${f.key}" }) { index, favorite ->
                                val id = favorite.refId.toIntOrNull() ?: 0
                                val count = newEpisodeCounts[id] ?: 0
                                MediaTile(
                                    title = favorite.title,
                                    subtitle = firstNewEpisodes[id]?.let { (season, episode) ->
                                        if (count == 1) "Staffel $season · Folge $episode" else "ab Staffel $season · Folge $episode"
                                    },
                                    titleMaxLines = 1,
                                    imageUrl = favorite.imageUrl,
                                    variant = MediaTileVariant.Poster,
                                    badge = SeriesUpdates.label(count),
                                    onClick = { onPlayNewEpisode(favorite) },
                                    onLongClick = { menu = HomeMenu.NewEpisodes(favorite, id) },
                                    modifier = Modifier.width(POSTER_TILE_WIDTH).then(firstTileModifier(HomeRow.NewEpisodes, index)),
                                )
                            }
                        }
                    }
                    }
                    HomeRowKind.FAVORITES -> {
                    if (favoriteChannels.isNotEmpty()) {
                        homeRow(title = "Favoriten", rowSpec = tvBringIntoViewSpec, rowModifier = trackRowFocus(HomeRow.Favorites)) {
                            itemsIndexed(favoriteChannels.take(MAX_FAVORITES_ON_HOME), key = { _, c -> "fav_${c.streamId}" }) { index, channel ->
                                ChannelNowTile(
                                    title = channel.name,
                                    logoUrl = channel.streamIcon,
                                    nowPlaying = channelNowPlaying[channel.streamId],
                                    onClick = { onPlayChannel(channel) },
                                    onLongClick = { menu = HomeMenu.Favorite(channel) },
                                    modifier = firstTileModifier(HomeRow.Favorites, index),
                                )
                            }
                        }
                    }
                    }
                    HomeRowKind.MEDIA_FAVORITES -> {
                    if (mediaFavorites.isNotEmpty()) {
                        homeRow(title = "Favoriten: Filme & Serien", rowSpec = tvBringIntoViewSpec, rowModifier = trackRowFocus(HomeRow.MediaFavorites)) {
                            itemsIndexed(mediaFavorites, key = { _, f -> f.key }) { index, favorite ->
                                val isEmby = favorite.kind == MediaFavoriteEntity.KIND_EMBY
                                val variant = if (isEmby) embyTileVariant(favorite.embyType) else MediaTileVariant.Poster
                                MediaTile(
                                    title = favorite.title,
                                    // Emby-Bilder aus der ID neu bauen - deren Adresse trägt das Token.
                                    imageUrl = if (isEmby) viewModel.buildEmbyImageUrl(favorite.refId) else favorite.imageUrl,
                                    variant = variant,
                                    badge = when (favorite.kind) {
                                        MediaFavoriteEntity.KIND_SERIES -> favorite.refId.toIntOrNull()?.let { id ->
                                            newEpisodeCounts[id]?.let(SeriesUpdates::label) ?: watchedBadge(seriesWatch.fraction(id, favorite.title))
                                        }
                                        MediaFavoriteEntity.KIND_VOD -> favorite.refId.toIntOrNull()?.let { watchedBadge(watchProgress.vodFraction(it, favorite.title)) }
                                        else -> null
                                    },
                                    progress = when (favorite.kind) {
                                        MediaFavoriteEntity.KIND_SERIES -> startedFraction(favorite.refId.toIntOrNull()?.let { seriesWatch.fraction(it, favorite.title) })
                                        MediaFavoriteEntity.KIND_VOD -> favorite.refId.toIntOrNull()?.let { startedFraction(watchProgress.vodFraction(it, favorite.title)) }
                                        else -> null
                                    },
                                    onClick = { onOpenMediaFavorite(favorite) },
                                    onLongClick = {
                                        val mark = when (favorite.kind) {
                                            MediaFavoriteEntity.KIND_VOD -> favorite.refId.toIntOrNull()?.let { WatchMark.Vod(it) }
                                            MediaFavoriteEntity.KIND_SERIES -> favorite.refId.toIntOrNull()?.let { WatchMark.Series(it) }
                                            else -> WatchMark.Emby(favorite.refId).takeIf { favorite.embyType != "Audio" }
                                        }
                                        val watched = when (mark) {
                                            is WatchMark.Vod -> (watchProgress.vodFraction(mark.streamId, favorite.title) ?: 0f) >= WATCHED_FRACTION
                                            is WatchMark.Series -> seriesWatchState(seriesWatch.fraction(mark.seriesId, favorite.title))
                                            // Bei Emby-Favoriten kennt die Startseite den Stand nicht - beide anbieten.
                                            else -> null
                                        }
                                        menu = HomeMenu.Media(favorite, fromFavoritesRow = true, mark = mark, watched = watched) { onOpenMediaFavorite(favorite) }
                                    },
                                    modifier = Modifier
                                        .width(if (variant == MediaTileVariant.Poster) POSTER_TILE_WIDTH else LANDSCAPE_TILE_WIDTH)
                                        .then(firstTileModifier(HomeRow.MediaFavorites, index)),
                                )
                            }
                        }
                    }
                    }
                    HomeRowKind.NOW_ON_TV -> {
                    if (recentChannels.isNotEmpty()) {
                        homeRow(title = "Jetzt im TV", rowSpec = tvBringIntoViewSpec, rowModifier = trackRowFocus(HomeRow.NowOnTv)) {
                            itemsIndexed(recentChannels, key = { _, e -> e.contentKey }) { index, entry ->
                                ChannelNowTile(
                                    title = entry.title,
                                    logoUrl = entry.imageUrl,
                                    nowPlaying = entry.liveStreamId()?.let { channelNowPlaying[it] },
                                    onClick = { onPlayEntry(entry) },
                                    onLongClick = { menu = HomeMenu.Entry(entry, HomeRow.NowOnTv, playLabel = "Ansehen") },
                                    onFocused = { focusedEntry = entry },
                                    modifier = firstTileModifier(HomeRow.NowOnTv, index),
                                )
                            }
                        }
                    }
                    }
                    HomeRowKind.NEW_MOVIES -> {
                    if (newMovies.isNotEmpty()) {
                        homeRow(title = "Neue Filme", rowSpec = tvBringIntoViewSpec, rowModifier = trackRowFocus(HomeRow.NewMovies)) {
                            itemsIndexed(newMovies, key = { _, m -> m.streamId }) { index, movie ->
                                MediaTile(
                                    title = movie.name,
                                    imageUrl = movie.streamIcon,
                                    rating = formatRating(movie.rating),
                                    badge = watchedBadge(watchProgress.vodFraction(movie.streamId, movie.name), compact = movie.rating != null),
                                    progress = startedFraction(watchProgress.vodFraction(movie.streamId, movie.name)),
                                    onClick = { onOpenVod(movie) },
                                    onLongClick = {
                                        menu = HomeMenu.Media(
                                            MediaFavoritesRepository.forVod(movie),
                                            mark = WatchMark.Vod(movie.streamId),
                                            watched = (watchProgress.vodFraction(movie.streamId, movie.name) ?: 0f) >= WATCHED_FRACTION,
                                        ) { onOpenVod(movie) }
                                    },
                                    modifier = Modifier.width(POSTER_TILE_WIDTH).then(firstTileModifier(HomeRow.NewMovies, index)),
                                )
                            }
                        }
                    }
                    }
                    HomeRowKind.NEW_SERIES -> {
                    if (newSeries.isNotEmpty()) {
                        homeRow(title = "Neue Serien", rowSpec = tvBringIntoViewSpec, rowModifier = trackRowFocus(HomeRow.NewSeries)) {
                            itemsIndexed(newSeries, key = { _, s -> s.seriesId }) { index, series ->
                                MediaTile(
                                    title = series.name,
                                    imageUrl = series.cover,
                                    rating = formatRating(series.rating),
                                    badge = newEpisodeCounts[series.seriesId]?.let { SeriesUpdates.SHORT_LABEL }
                                        ?: watchedBadge(seriesWatch.fraction(series.seriesId, series.name), compact = true),
                                    progress = startedFraction(seriesWatch.fraction(series.seriesId, series.name)),
                                    onClick = { onOpenSeries(series) },
                                    onLongClick = {
                                        menu = HomeMenu.Media(
                                            MediaFavoritesRepository.forSeries(series),
                                            mark = WatchMark.Series(series.seriesId),
                                            watched = seriesWatchState(seriesWatch.fraction(series.seriesId, series.name)),
                                        ) { onOpenSeries(series) }
                                    },
                                    modifier = Modifier.width(POSTER_TILE_WIDTH).then(firstTileModifier(HomeRow.NewSeries, index)),
                                )
                            }
                        }
                    }
                    }
                    HomeRowKind.EMBY_LATEST -> {
                    if (embyLatest.isNotEmpty()) {
                        homeRow(title = "Neu in Meine Medien", rowSpec = tvBringIntoViewSpec, rowModifier = trackRowFocus(HomeRow.EmbyLatest)) {
                            itemsIndexed(embyLatest, key = { _, i -> i.id }) { index, item ->
                                val variant = embyTileVariant(item.type)
                                MediaTile(
                                    title = item.name,
                                    subtitle = item.seriesName ?: item.year?.toString(),
                                    imageUrl = if (item.hasImage) viewModel.buildEmbyImageUrl(item.id) else null,
                                    variant = variant,
                                    onClick = { onOpenEmbyItem(item) },
                                    onLongClick = if (item.type in MediaFavoritesRepository.FAVORABLE_EMBY_TYPES) {
                                        {
                                            menu = HomeMenu.Media(
                                                MediaFavoritesRepository.forEmby(item),
                                                mark = WatchMark.Emby(item.id).takeIf { item.type != "Audio" },
                                                watched = item.played,
                                            ) { onOpenEmbyItem(item) }
                                        }
                                    } else {
                                        null
                                    },
                                    modifier = Modifier
                                        .width(if (variant == MediaTileVariant.Poster) POSTER_TILE_WIDTH else LANDSCAPE_TILE_WIDTH)
                                        .then(firstTileModifier(HomeRow.EmbyLatest, index)),
                                )
                            }
                        }
                    }
                    }
                    HomeRowKind.RECENTLY_WATCHED -> {
                    if (recentlyWatched.isNotEmpty()) {
                        homeRow(title = "Zuletzt angesehen", rowSpec = tvBringIntoViewSpec, rowModifier = trackRowFocus(HomeRow.RecentlyWatched)) {
                            itemsIndexed(recentlyWatched, key = { _, e -> e.contentKey }) { index, entry ->
                                MediaTile(
                                    title = entry.title,
                                    subtitle = entry.subtitle,
                                    titleMaxLines = 1,
                                    imageUrl = entry.backdropUrl ?: entry.imageUrl,
                                    fallbackImageUrl = entry.imageUrl,
                                    variant = MediaTileVariant.Landscape,
                                    onClick = { onPlayEntry(entry) },
                                    onLongClick = { menu = HomeMenu.Entry(entry, HomeRow.RecentlyWatched, playLabel = "Noch einmal ansehen") },
                                    onFocused = { focusedEntry = entry },
                                    modifier = Modifier.width(LANDSCAPE_TILE_WIDTH).then(firstTileModifier(HomeRow.RecentlyWatched, index)),
                                )
                            }
                        }
                    }
                    }
                    HomeRowKind.QUICK_LINKS -> {
                    item(key = "quicklinks") {
                        QuickLinksRow(
                            onNavigateSection = onNavigateSection,
                            firstLinkModifier = firstTileModifier(HomeRow.QuickLinks, 0),
                            modifier = trackRowFocus(HomeRow.QuickLinks),
                        )
                    }
                    }
                }
            }

            if (heroEntry == null && newMovies.isEmpty() && newSeries.isEmpty() && embyLatest.isEmpty()) {
                item(key = "empty") {
                    Text(
                        text = "Noch nichts angesehen - hier erscheinen zuletzt geschaute Sender, Filme und Serien.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = TvSafeArea.horizontal, vertical = 16.dp),
                    )
                }
            }
        }
        }
    }
    menu?.let { request ->
        ContextMenu(
            title = request.title,
            subtitle = request.subtitle,
            actions = when (request) {
                is HomeMenu.Entry -> buildList {
                    val entry = request.entry
                    add(MenuAction(request.playLabel, R.drawable.ic_play) { onPlayEntry(entry) })
                    entry.liveStreamId()?.let { streamId ->
                        add(favoriteAction(streamId in favoriteIds) { onToggleChannelFavorite(streamId) })
                    }
                    // Weiterschauen/Zuletzt angesehen: Filme, Folgen, Emby-Videos. Die Kachel wechselt danach
                    // die Zeile - Fokus in der Zeile halten wie beim Ausblenden.
                    if (entry.sourceType in MARKABLE_ENTRY_TYPES) {
                        val watched = entry.durationMs > 0 && entry.positionMs >= entry.durationMs * WATCHED_FRACTION
                        addAll(
                            watchedActions(watched) { mark ->
                                if (focusedEntry?.contentKey == entry.contentKey) focusedEntry = null
                                refocusRow = request.row
                                onSetWatched(WatchMark.Entry(entry.contentKey), mark)
                            },
                        )
                    }
                    add(
                        MenuAction("Ausblenden", R.drawable.ic_close) {
                            // Sonst zeigt der Hero den gerade entfernten Titel weiter: er hängt am
                            // zuletzt fokussierten Eintrag, und der ist jetzt Geschichte.
                            if (focusedEntry?.contentKey == entry.contentKey) focusedEntry = null
                            refocusRow = request.row
                            onForgetEntry(entry)
                        },
                    )
                }
                is HomeMenu.NewEpisodes -> listOf(
                    MenuAction("Neue Folge abspielen", R.drawable.ic_play) { onPlayNewEpisode(request.favorite) },
                    MenuAction("Serie öffnen", R.drawable.ic_tv) { onOpenMediaFavorite(request.favorite) },
                    MenuAction("Hinweis entfernen", R.drawable.ic_close) {
                        refocusRow = HomeRow.NewEpisodes
                        onDismissNewEpisodes(request.seriesId)
                    },
                )
                is HomeMenu.App -> listOfNotNull(
                    MenuAction("Öffnen", R.drawable.ic_play) { onOpenApp(request.app) },
                    MenuAction("Verschieben", R.drawable.ic_sort) { movingApp = request.app.packageName }
                        .takeIf { streamingApps.orEmpty().size > 1 },
                    MenuAction("Ausblenden", R.drawable.ic_close) {
                        refocusRow = HomeRow.StreamingApps
                        onHideApp(request.app)
                    },
                )
                is HomeMenu.Favorite -> listOf(
                    MenuAction("Ansehen", R.drawable.ic_play) { onPlayChannel(request.channel) },
                    favoriteAction(isFavorite = true) {
                        // Die Kachel verschwindet - Fokus in der Zeile halten (siehe refocusRow).
                        refocusRow = HomeRow.Favorites
                        onToggleChannelFavorite(request.channel.streamId)
                    },
                )
                is HomeMenu.Media -> listOf(
                    MenuAction("Öffnen", R.drawable.ic_play) { request.open() },
                    favoriteAction(request.favorite.key in mediaFavoriteKeys) {
                        if (request.fromFavoritesRow) refocusRow = HomeRow.MediaFavorites
                        onToggleMediaFavorite(request.favorite)
                    },
                ) + (request.mark?.let { mark -> watchedActions(request.watched) { onSetWatched(mark, it) } } ?: emptyList())
            },
            onDismiss = { menu = null },
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
private fun LazyListScope.homeRow(
    title: String,
    rowSpec: BringIntoViewSpec,
    rowModifier: Modifier,
    content: LazyListScope.() -> Unit,
) {
    item(key = "$title-title") {
        SectionTitle(
            text = title,
            modifier = Modifier.padding(start = TvSafeArea.horizontal, top = 14.dp),
        )
    }
    item(key = "$title-row") {
        // Vertikales contentPadding: fokussierte Kacheln skalieren und würden sonst oben/unten
        // von der Row abgeschnitten. Horizontal wieder das TV-Pivot-Scrollen (siehe oben).
        CompositionLocalProvider(LocalBringIntoViewSpec provides rowSpec) {
            LazyRow(
                modifier = rowModifier,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                contentPadding = PaddingValues(start = TvSafeArea.horizontal, end = TvSafeArea.horizontal, top = 8.dp, bottom = 8.dp),
                content = content,
            )
        }
    }
}

/** [compact] = darunter steht die Streaming-Leiste: niedriger, Knopf und Text nebeneinander. */
@Composable
private fun HomeHero(entry: WatchHistoryEntity?, nowPlaying: NowPlayingInfo?, onPlay: () -> Unit, compact: Boolean, modifier: Modifier = Modifier) {
    val height = (if (compact) HERO_HEIGHT_DP - APP_ROW_HEIGHT_DP else HERO_HEIGHT_DP).dp
    val background = MaterialTheme.colorScheme.background
    Box(modifier = modifier.fillMaxWidth().height(height)) {
        // Crossfade auf das Bildpaar, nicht auf den Eintrag: der ändert sich bei jedem Fortschritts-
        // Schreibvorgang, die Bilder nicht - so blendet nur ein echter Bildwechsel.
        Crossfade(
            targetState = entry?.let { Triple(it.backdropUrl, it.imageUrl, it.sourceType == "LIVE_CHANNEL") },
            animationSpec = tween(400),
            label = "heroImage",
        ) { images ->
            Box(modifier = Modifier.fillMaxSize()) {
                val backdrop = images?.first
                val poster = images?.second
                val isLiveLogo = images?.third == true
                when {
                    // Senderlogos sind klein und quadratisch - bildschirmfüllend gecroppt wirken
                    // sie grob. Stattdessen dunkler Verlauf mit dem Logo als Wasserzeichen rechts.
                    isLiveLogo -> {
                        Box(
                            modifier = Modifier.fillMaxSize().background(
                                Brush.horizontalGradient(listOf(MaterialTheme.colorScheme.surfaceVariant, background)),
                            ),
                        )
                        if (!poster.isNullOrBlank()) {
                            AsyncImage(
                                model = poster,
                                contentDescription = null,
                                contentScale = ContentScale.Fit,
                                alpha = 0.35f,
                                modifier = Modifier
                                    .align(Alignment.CenterEnd)
                                    .padding(end = 140.dp)
                                    .size(200.dp),
                            )
                        }
                    }

                    !poster.isNullOrBlank() || !backdrop.isNullOrBlank() -> {
                        if (!poster.isNullOrBlank()) {
                            AsyncImage(model = poster, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                        }
                        if (!backdrop.isNullOrBlank()) {
                            AsyncImage(model = backdrop, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                        }
                    }

                    else -> Box(
                        modifier = Modifier.fillMaxSize().background(
                            Brush.verticalGradient(listOf(MaterialTheme.colorScheme.surfaceVariant, background)),
                        ),
                    )
                }
            }
        }
        HeroScrim()
        // Oberer Verlauf: verschmilzt mit der transparenten Kopfzeile.
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(56.dp)
                .background(Brush.verticalGradient(listOf(background, Color.Transparent))),
        )

        if (entry != null && compact) {
            CompactHeroText(
                entry = entry,
                nowPlaying = nowPlaying,
                onPlay = onPlay,
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(start = 64.dp, end = TvSafeArea.horizontal, bottom = 10.dp)
                    .widthIn(max = 720.dp),
            )
            return@Box
        }

        Column(
            modifier = Modifier
                .align(Alignment.BottomStart)
                .padding(start = 64.dp, end = TvSafeArea.horizontal, bottom = 18.dp)
                .widthIn(max = 560.dp),
        ) {
            if (entry == null) {
                Text(
                    text = "WILLKOMMEN",
                    style = MaterialTheme.typography.labelSmall.copy(letterSpacing = 0.12.em),
                    color = MaterialTheme.colorScheme.primary,
                )
                Text(
                    text = "StreamHub",
                    style = if (compact) MaterialTheme.typography.headlineMedium else MaterialTheme.typography.displayMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.padding(top = 4.dp),
                )
                Text(
                    text = "Live TV, Filme, Serien und deine eigene Mediathek - alles an einem Ort.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 6.dp),
                )
                return@Column
            }

            Text(
                text = heroKicker(entry),
                style = MaterialTheme.typography.labelSmall.copy(letterSpacing = 0.12.em),
                color = MaterialTheme.colorScheme.primary,
            )
            Text(
                text = entry.title,
                style = MaterialTheme.typography.displayMedium,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 2.dp),
            )
            val subtitle = entry.subtitle ?: nowPlaying?.title
            if (subtitle != null) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 4.dp),
                )
            }
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 12.dp)) {
                HeroPlayButton(entry, onPlay)
                HeroProgress(entry, nowPlaying, barWidth = 160.dp)
            }
        }
    }
}

/**
 * Hero-Text über der Streaming-Leiste: zwei Zeilen neben dem Knopf statt vier untereinander. Steht
 * darunter zuerst eine Zeile mit hohen Plakaten, bleiben vom Hero nur rund 100 dp sichtbar - der
 * Titel muss auch dann noch zu lesen sein.
 */
@Composable
private fun CompactHeroText(entry: WatchHistoryEntity, nowPlaying: NowPlayingInfo?, onPlay: () -> Unit, modifier: Modifier = Modifier) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = modifier) {
        HeroPlayButton(entry, onPlay)
        Column(modifier = Modifier.padding(start = 20.dp)) {
            Text(
                text = entry.title,
                style = MaterialTheme.typography.headlineMedium,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                // "WEITERSCHAUEN" steht schon auf dem Knopf.
                if (!entry.isResumable()) {
                    Text(
                        text = heroKicker(entry),
                        style = MaterialTheme.typography.labelSmall.copy(letterSpacing = 0.12.em),
                        color = MaterialTheme.colorScheme.primary,
                        maxLines = 1,
                        modifier = Modifier.padding(end = 10.dp),
                    )
                }
                val subtitle = entry.subtitle ?: nowPlaying?.title
                if (subtitle != null) {
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                }
                HeroProgress(entry, nowPlaying, barWidth = 110.dp)
            }
        }
    }
}

private fun WatchHistoryEntity.isResumable(): Boolean = durationMs > 0 && positionMs > 0

private fun heroKicker(entry: WatchHistoryEntity): String = when {
    entry.sourceType == "LIVE_CHANNEL" -> "LIVE"
    entry.isNextUp() -> "NÄCHSTE FOLGE"
    entry.isResumable() -> "WEITERSCHAUEN"
    else -> "ZULETZT GESEHEN"
}

@Composable
private fun HeroPlayButton(entry: WatchHistoryEntity, onPlay: () -> Unit) {
    Button(
        onClick = onPlay,
        colors = StreamHubButtons.primary(),
        shape = StreamHubButtons.shape(),
        glow = StreamHubButtons.glow(),
    ) {
        Icon(painter = painterResource(R.drawable.ic_play), contentDescription = null, modifier = Modifier.size(18.dp))
        Spacer(modifier = Modifier.width(8.dp))
        Text(
            text = when {
                entry.isResumable() -> "Weiterschauen"
                entry.isNextUp() -> "Abspielen"
                else -> "Ansehen"
            },
            style = MaterialTheme.typography.labelLarge,
        )
    }
}

/** Fortschrittsbalken und Restzeit; ohne Fortschritt nichts. */
@Composable
private fun RowScope.HeroProgress(entry: WatchHistoryEntity, nowPlaying: NowPlayingInfo?, barWidth: Dp) {
    val progress = when {
        entry.isResumable() -> entry.progressFraction()
        entry.sourceType == "LIVE_CHANNEL" && nowPlaying != null -> nowPlaying.progressFraction()
        else -> null
    } ?: return
    ProgressBar(fraction = progress, modifier = Modifier.padding(start = 16.dp).width(barWidth), height = 4.dp)
    // Filme/Folgen: "Noch 45 Min · bis 22:14"; Live nur die Restzeit der Sendung.
    val label = remainingLabel(entry)?.let { remaining ->
        listOfNotNull(remaining, endsAtLabel(entry.durationMs - entry.positionMs, prefix = "bis")).joinToString(" · ")
    } ?: nowPlaying?.let { remainingLabel(it) }
    if (label != null) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            modifier = Modifier.padding(start = 10.dp),
        )
    }
}

/**
 * App in der Streaming-Leiste: ihr eigenes Fernseher-Banner, sonst Symbol und Name. [moving] = wird
 * gerade verschoben, dann liegen Pfeile und "OK" darüber.
 */
@Composable
private fun StreamingAppTile(
    app: StreamingApp,
    appArt: AppArtSource,
    moving: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val art by produceState(initialValue = appArt.cached(app.app), app.app) { value = appArt.load(app.app) }
    Card(
        onClick = onClick,
        onLongClick = onLongClick,
        modifier = modifier.width(APP_TILE_WIDTH).height(APP_TILE_HEIGHT).semantics { contentDescription = app.name },
        shape = CardDefaults.shape(shape = StreamHubShapes.field),
        colors = CardDefaults.colors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant,
            contentColor = MaterialTheme.colorScheme.onSurface,
            focusedContainerColor = MaterialTheme.colorScheme.surfaceVariant,
            focusedContentColor = MaterialTheme.colorScheme.onSurface,
            pressedContainerColor = MaterialTheme.colorScheme.surfaceVariant,
            pressedContentColor = MaterialTheme.colorScheme.onSurface,
        ),
        scale = StreamHubFocus.cardScale(),
        border = StreamHubFocus.cardBorder(StreamHubShapes.field),
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
            art?.let { AppPicture(app.name, it) }
            if (moving) MovingOverlay()
        }
    }
}

@Composable
private fun AppPicture(name: String, art: AppArt) {
    val image = art.image
    if (image != null && art.isBanner) {
        Image(bitmap = image, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        return
    }
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
        modifier = Modifier.fillMaxSize().padding(horizontal = 6.dp),
    ) {
        if (image != null) Image(bitmap = image, contentDescription = null, modifier = Modifier.size(28.dp))
        Text(
            text = name,
            style = MaterialTheme.typography.labelSmall,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** "◀ OK ▶" über der Kachel, die gerade verschoben wird. */
@Composable
private fun MovingOverlay() {
    Row(
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.6f)).padding(horizontal = 6.dp),
    ) {
        val arrow = painterResource(R.drawable.ic_play)
        Icon(painter = arrow, contentDescription = null, tint = Color.White, modifier = Modifier.size(22.dp).rotate(180f))
        Text(text = "OK", style = MaterialTheme.typography.labelLarge, color = Color.White)
        Icon(painter = arrow, contentDescription = null, tint = Color.White, modifier = Modifier.size(22.dp))
    }
}

/** Letzter Sender als Kachel: Logo, Sendername, laufende Sendung und deren Fortschritt. */
@Composable
private fun ChannelNowTile(
    title: String,
    logoUrl: String?,
    nowPlaying: NowPlayingInfo?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    onLongClick: (() -> Unit)? = null,
    onFocused: () -> Unit = {},
) {
    Card(
        onClick = onClick,
        onLongClick = onLongClick,
        modifier = modifier
            .width(210.dp)
            .height(104.dp)
            .onFocusChanged { if (it.isFocused) onFocused() },
        shape = CardDefaults.shape(shape = StreamHubShapes.chrome),
        colors = CardDefaults.colors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant,
            contentColor = MaterialTheme.colorScheme.onSurface,
            focusedContainerColor = MaterialTheme.colorScheme.surfaceVariant,
            focusedContentColor = MaterialTheme.colorScheme.onSurface,
        ),
        scale = StreamHubFocus.cardScale(),
        border = StreamHubFocus.cardBorder(StreamHubShapes.chrome),
    ) {
        Row(modifier = Modifier.fillMaxSize().padding(12.dp)) {
            Box(modifier = Modifier.size(44.dp), contentAlignment = Alignment.Center) {
                ChannelLogo(url = logoUrl, name = title, modifier = Modifier.fillMaxSize())
            }
            Column(modifier = Modifier.padding(start = 10.dp).fillMaxSize()) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.labelMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = nowPlaying?.title ?: "Live",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 2.dp),
                )
                Spacer(modifier = Modifier.weight(1f))
                if (nowPlaying != null) {
                    ProgressBar(fraction = nowPlaying.progressFraction(), modifier = Modifier.fillMaxWidth())
                }
            }
        }
    }
}

/** Ziel eines Quick-Links - ein Bereichswechsel oder (bei YouTube) ein Sprung in eine andere App. */
private data class QuickLink(val icon: Int, val label: String, val onClick: () -> Unit)

@Composable
private fun QuickLinksRow(onNavigateSection: (AppSection) -> Unit, firstLinkModifier: Modifier, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val smartTube = remember { SmartTubeLauncher.installedPackage(context) }
    val sources = LocalSources.current
    val links = buildList {
        if (sources.iptv) add(QuickLink(R.drawable.ic_live_tv, "Live TV") { onNavigateSection(AppSection.LIVE_TV) })
        if (sources.catalog) {
            add(QuickLink(R.drawable.ic_movie, "Filme") { onNavigateSection(AppSection.VOD) })
            add(QuickLink(R.drawable.ic_tv, "Serien") { onNavigateSection(AppSection.SERIES) })
        }
        add(QuickLink(R.drawable.ic_photo_library, "Meine Medien") { onNavigateSection(AppSection.MY_MEDIA) })
        if (sources.share) add(QuickLink(R.drawable.ic_movie, "Ordner") { onNavigateSection(AppSection.FOLDERS) })
        if (smartTube != null) {
            // Gleiches Icon wie der Trailer-Knopf: steht in dieser App bereits fuer "externes Video".
            add(QuickLink(R.drawable.ic_slideshow, "YouTube") { SmartTubeLauncher.open(context) })
        }
    }
    // LazyRow statt Row: mit der fuenften Kachel passen 5 x 196 dp nicht mehr in die nutzbare
    // Bildbreite (960 dp minus Sicherheitsrand) - so scrollt die Reihe stattdessen mit.
    LazyRow(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        contentPadding = PaddingValues(start = TvSafeArea.horizontal, end = TvSafeArea.horizontal, top = 22.dp, bottom = 8.dp),
    ) {
        itemsIndexed(links, key = { _, link -> link.label }) { index, link ->
            Surface(
                onClick = link.onClick,
                modifier = Modifier.width(196.dp).height(64.dp).then(if (index == 0) firstLinkModifier else Modifier),
                shape = ClickableSurfaceDefaults.shape(shape = StreamHubShapes.chrome),
                colors = ClickableSurfaceDefaults.colors(
                    containerColor = MaterialTheme.colorScheme.surfaceVariant,
                    contentColor = MaterialTheme.colorScheme.onSurface,
                    focusedContainerColor = MaterialTheme.colorScheme.primary,
                    focusedContentColor = MaterialTheme.colorScheme.onPrimary,
                    pressedContainerColor = MaterialTheme.colorScheme.primary,
                    pressedContentColor = MaterialTheme.colorScheme.onPrimary,
                ),
                scale = StreamHubFocus.surfaceScale(),
                border = StreamHubFocus.surfaceBorder(StreamHubShapes.chrome),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxSize().padding(horizontal = 18.dp),
                ) {
                    Icon(painter = painterResource(link.icon), contentDescription = null, modifier = Modifier.size(22.dp))
                    Spacer(modifier = Modifier.width(12.dp))
                    Text(text = link.label, style = MaterialTheme.typography.labelLarge)
                }
            }
        }
    }
}

private fun WatchHistoryEntity.progressFraction(): Float? =
    if (durationMs > 0 && positionMs > 0) (positionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f) else null

private fun remainingLabel(entry: WatchHistoryEntity): String? {
    if (entry.durationMs <= 0 || entry.positionMs <= 0) return null
    val minutes = ((entry.durationMs - entry.positionMs) / 60_000L).coerceAtLeast(1)
    return "Noch $minutes Min"
}

private fun remainingLabel(nowPlaying: NowPlayingInfo): String? {
    val minutes = (nowPlaying.endMillis - System.currentTimeMillis()) / 60_000L
    return if (minutes >= 1) "Noch $minutes Min" else null
}

/** Verlaufseinträge, die sich als (un)gesehen markieren lassen - Live und Musik nicht. */
private val MARKABLE_ENTRY_TYPES = setOf("VOD", "SERIES_EPISODE", "EMBY_VIDEO")

/** Was das Kontextmenü auf der Startseite gerade zeigt. */
private sealed class HomeMenu(val title: String, val subtitle: String?) {
    class Entry(val entry: WatchHistoryEntity, val row: HomeRow, val playLabel: String) : HomeMenu(entry.title, entry.subtitle)
    class App(val app: StreamingApp) : HomeMenu(app.name, "Wieder einblenden: Einstellungen → Streaming-Apps")
    class Favorite(val channel: LiveChannelEntity) : HomeMenu(channel.name, "Favorit")
    class NewEpisodes(val favorite: MediaFavoriteEntity, val seriesId: Int) : HomeMenu(favorite.title, "Neue Folgen")
    class Media(
        val favorite: MediaFavoriteEntity,
        /** Aus der Favoriten-Zeile selbst: Entfernen lässt die Kachel verschwinden. */
        val fromFavoritesRow: Boolean = false,
        /** Als (un)gesehen markierbar; [watched] = null: Stand unbekannt - dann beide Einträge. */
        val mark: WatchMark? = null,
        val watched: Boolean? = null,
        val open: () -> Unit,
    ) : HomeMenu(favorite.title, null)
}
