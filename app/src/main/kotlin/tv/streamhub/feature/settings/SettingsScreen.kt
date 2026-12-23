package tv.streamhub.feature.settings

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import kotlinx.coroutines.launch
import tv.streamhub.BuildConfig
import tv.streamhub.core.apps.InstalledApp
import tv.streamhub.core.designsystem.SidebarItem
import tv.streamhub.core.designsystem.TvSafeArea
import tv.streamhub.core.epg.EpgImportState
import tv.streamhub.core.festive.Festival
import tv.streamhub.core.provider.TvProvider
import tv.streamhub.feature.common.LocalSources
import tv.streamhub.feature.festive.FestiveStyle

/** So viele Bilder lang wartet die Seite nach der Rückkehr auf den Knopf, von dem aus man ging. */
private const val SPOT_FRAMES = 15

/**
 * Links die Bereiche ([SettingsArea]), rechts was im gewählten steckt. Schon das Drüberlaufen
 * wechselt den Bereich; Rechts oder OK führt hinein, Links oder Zurück wieder hinaus - immer auf den
 * Bereich, in dem man gerade ist.
 */
@Composable
fun SettingsScreen(
    viewModel: SettingsViewModel,
    /** Zurück von einer Unterseite: der Knopf, der sie geöffnet hat; null = frisch geöffnet. */
    spot: SettingsSpot? = null,
    /** Gleich öffnet sich eine Unterseite - von diesem Knopf aus. */
    onLeave: (SettingsSpot) -> Unit = {},
    /** Ergebnis der letzten Update-Suche ("ist aktuell", "lade…"); null = nichts anzuzeigen. */
    updateStatus: String? = null,
    onCheckForUpdates: () -> Unit = {},
    epgState: EpgImportState? = null,
    onRefreshEpg: () -> Unit = {},
    /** Ergebnis des letzten "Senderliste neu laden"; null = noch nicht gedrückt. */
    channelReloadStatus: String? = null,
    channelReloadRunning: Boolean = false,
    onReloadChannels: () -> Unit = {},
    /** Baut die Statusseite (Konto, Emby, Server, andere Geräte, Protokoll); null = ohne Abschnitt. */
    statusProvider: (suspend () -> StatusReport)? = null,
    /** Fernsehanbieter (auch einen weiteren) nachträglich einrichten. */
    onAddIptv: () -> Unit = {},
    /** Zugangsdaten eines Fernsehanbieters ändern. */
    onEditProvider: (TvProvider) -> Unit = {},
    /** Gleich wird dieser Fernsehanbieter von diesem Gerät entfernt. */
    onRemoveProvider: (slot: Int) -> Unit = {},
    /** Medienserver nachträglich einrichten. */
    onAddMediaServer: () -> Unit = {},
    onReportProblem: () -> Unit = {},
    /** "Sichern und übertragen" öffnen. */
    onBackup: () -> Unit = {},
    /** Festliche Deko sofort zeigen, auch außerhalb der Festtage. */
    onPreviewFestival: (Festival, FestiveStyle) -> Unit = { _, _ -> },
    /** Apps dieses Geräts für die Streaming-Leiste; null = noch nicht gelesen. */
    installedApps: List<InstalledApp>? = null,
) {
    val sources = LocalSources.current
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val syncState by viewModel.syncState.collectAsStateWithLifecycle()
    val appSettings by viewModel.appSettings.collectAsStateWithLifecycle()
    val hiddenItems by viewModel.hiddenItems.collectAsStateWithLifecycle()
    val providers by viewModel.providers.collectAsStateWithLifecycle()
    val providerLabels = remember(providers) { TvProvider.labels(providers) }
    val removingProvider by viewModel.removingProvider.collectAsStateWithLifecycle()

    val cameFrom = remember { spot }
    val areas = SettingsArea.available(sources.iptv)
    var chosen by rememberSaveable { mutableStateOf(cameFrom?.area ?: SettingsArea.GENERAL) }
    val area = chosen.takeIf { it in areas } ?: SettingsArea.GENERAL
    val areaFocus = remember { SettingsArea.entries.associateWith { FocusRequester() } }
    val contentFocus = remember { FocusRequester() }
    val spotFocus = remember { FocusRequester() }
    var inContent by remember { mutableStateOf(false) }

    fun toArea() {
        runCatching { areaFocus.getValue(area).requestFocus() }
    }

    LaunchedEffect(Unit) {
        withFrameNanos { }
        // Der Knopf entsteht womöglich erst, wenn Anbieter und Einstellungen gelesen sind. Gibt es ihn
        // nicht mehr (z. B. Quelle inzwischen eingerichtet), bleibt der Fokus links beim Bereich.
        if (cameFrom != null) {
            repeat(SPOT_FRAMES) {
                runCatching { spotFocus.requestFocus() }
                withFrameNanos { }
                if (inContent) return@LaunchedEffect
            }
        }
        toArea()
    }
    BackHandler(enabled = inContent, onBack = ::toArea)

    Column(modifier = Modifier.fillMaxSize()) {
        Text(
            text = "Einstellungen",
            style = MaterialTheme.typography.headlineSmall,
            modifier = Modifier.padding(start = TvSafeArea.horizontal, top = TvSafeArea.vertical, bottom = 12.dp),
        )
        Row(modifier = Modifier.weight(1f)) {
            Column(
                modifier = Modifier
                    .width(260.dp)
                    .fillMaxHeight()
                    .background(MaterialTheme.colorScheme.surface)
                    .onPreviewKeyEvent { event ->
                        // Von selbst landete Rechts beim Knopf auf gleicher Höhe statt beim ersten.
                        if (event.type != KeyEventType.KeyDown || event.key != Key.DirectionRight) return@onPreviewKeyEvent false
                        runCatching { contentFocus.requestFocus() }
                        true
                    }
                    .focusProperties {
                        // Hinein nur auf den gewählten Bereich, sonst wechselte Links ihn ungewollt. Und
                        // von rechts gar nicht über Hoch und Runter: dort ist einfach Schluss.
                        onEnter = {
                            val vertical = requestedFocusDirection == FocusDirection.Up || requestedFocusDirection == FocusDirection.Down
                            if (inContent && vertical) cancelFocusChange() else areaFocus.getValue(area).requestFocus()
                        }
                    }
                    .focusGroup()
                    .verticalScroll(rememberScrollState())
                    .padding(start = 12.dp, end = 12.dp, top = 12.dp, bottom = TvSafeArea.vertical),
            ) {
                areas.forEach { item ->
                    SidebarItem(
                        label = item.label,
                        selected = item == area,
                        onClick = { runCatching { contentFocus.requestFocus() } },
                        modifier = Modifier
                            .focusRequester(areaFocus.getValue(item))
                            .onFocusChanged { if (it.isFocused) chosen = item },
                    )
                }
            }

            // key: jeder Bereich beginnt oben und zugeklappt.
            key(area) {
                val scroll = rememberScrollState()
                val back = remember { SettingsReturn(area, cameFrom, spotFocus, onLeave) }
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .onFocusChanged { inContent = it.hasFocus }
                        .readOn(scroll)
                        .focusRequester(contentFocus)
                        .focusGroup()
                        .verticalScroll(scroll)
                        .padding(start = 28.dp, end = TvSafeArea.horizontal, top = 4.dp, bottom = TvSafeArea.vertical),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    when (area) {
                        SettingsArea.GENERAL -> GeneralArea(viewModel, appSettings, sources.iptv, back, onPreviewFestival)
                        SettingsArea.HOME -> HomeArea(viewModel, appSettings, installedApps)
                        SettingsArea.LIVE_TV -> LiveTvArea(
                            viewModel = viewModel,
                            appSettings = appSettings,
                            hasServer = settings.hasServer,
                            hiddenItems = hiddenItems,
                            providerLabels = if (providers.size > 1) providerLabels else emptyMap(),
                            epgState = epgState,
                            onRefreshEpg = onRefreshEpg,
                            channelReloadStatus = channelReloadStatus,
                            channelReloadRunning = channelReloadRunning,
                            onReloadChannels = onReloadChannels,
                        )
                        SettingsArea.PICTURE_SOUND -> PictureSoundArea(viewModel, appSettings)
                        SettingsArea.SOURCES -> SourcesArea(
                            sources = sources,
                            providers = providers,
                            labels = providerLabels,
                            removing = removingProvider,
                            back = back,
                            onAddIptv = onAddIptv,
                            onAddMediaServer = onAddMediaServer,
                            onEditProvider = onEditProvider,
                            onRenameProvider = viewModel::renameProvider,
                            onRemoveProvider = { slot ->
                                onRemoveProvider(slot)
                                viewModel.removeProvider(slot)
                            },
                        )
                        SettingsArea.DEVICES -> DevicesArea(viewModel, appSettings, settings, syncState, back, onBackup)
                        SettingsArea.HELP -> HelpArea(
                            // Updates kommen vom Heimserver oder (öffentliche Ausgabe) von GitHub - sonst gibt es nichts zu suchen.
                            canUpdate = settings.hasServer || BuildConfig.UPDATE_GITHUB_REPO.isNotBlank(),
                            updateStatus = updateStatus,
                            onCheckForUpdates = onCheckForUpdates,
                            back = back,
                            onReportProblem = onReportProblem,
                            statusProvider = statusProvider,
                            audioOutput = appSettings.audioOutput,
                        )
                    }
                }
            }
        }
    }
}

/**
 * Hoch und Runter gehen wie gewohnt von Knopf zu Knopf. Wo keiner mehr kommt, blättern sie den Text
 * weiter - sonst wären die Erklärung über dem ersten und das Protokoll unter dem letzten nicht zu lesen.
 */
@Composable
private fun Modifier.readOn(scroll: ScrollState): Modifier {
    val focusManager = LocalFocusManager.current
    val scope = rememberCoroutineScope()
    // Wo der letzte Knopf stand, als das Weiterblättern begann: erst bis dahin zurück, dann weiter zum Knopf darüber.
    var anchor by remember { mutableIntStateOf(-1) }
    return onKeyEvent { event ->
        val down = event.key == Key.DirectionDown
        if (event.type != KeyEventType.KeyDown || (!down && event.key != Key.DirectionUp)) return@onKeyEvent false
        val step = scroll.viewportSize * 3 / 5
        if (!down && anchor in 0..<scroll.value) {
            val target = maxOf(anchor, scroll.value - step)
            scope.launch { scroll.animateScrollTo(target) }
        } else if (focusManager.moveFocus(if (down) FocusDirection.Down else FocusDirection.Up)) {
            anchor = -1
        } else if (down) {
            // Bei gehaltener Taste rollt der letzte Knopf noch heran: erst wenn er steht, zählt die Stelle -
            // sonst blätterte Hoch danach nur zurück, statt zum Knopf darüber zu gehen.
            val settled = anchor >= 0 || !scroll.isScrollInProgress
            if (settled && scroll.value < scroll.maxValue) {
                if (anchor < 0) anchor = scroll.value
                scope.launch { scroll.animateScrollTo(minOf(scroll.maxValue, scroll.value + step)) }
            }
        } else {
            scope.launch { scroll.animateScrollTo(maxOf(0, scroll.value - step)) }
        }
        true
    }
}
