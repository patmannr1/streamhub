package tv.streamhub

import android.content.Intent
import android.os.Bundle
import android.os.SystemClock
import android.view.KeyEvent
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Surface
import androidx.tv.material3.SurfaceDefaults
import androidx.tv.material3.Text
import tv.streamhub.R
import tv.streamhub.core.apps.InstalledApps
import tv.streamhub.core.autostart.Autostart
import tv.streamhub.core.backup.BackupManager
import tv.streamhub.core.database.LiveChannelEntity
import tv.streamhub.core.database.MediaFavoriteEntity
import tv.streamhub.core.database.ReminderDao
import tv.streamhub.core.database.ReminderEntity
import tv.streamhub.core.database.SeriesEntity
import tv.streamhub.core.database.VodItemEntity
import tv.streamhub.core.database.WatchHistoryEntity
import tv.streamhub.core.designsystem.ContextMenu
import tv.streamhub.core.designsystem.LoadingSpinner
import tv.streamhub.core.designsystem.MenuAction
import tv.streamhub.core.designsystem.StreamHubTheme
import tv.streamhub.core.diagnostics.EventLog
import tv.streamhub.core.epg.EpgImportWorker
import tv.streamhub.core.epg.EpgImporter
import tv.streamhub.core.livetv.BrokenVariants
import tv.streamhub.core.livetv.ChannelGrouping
import tv.streamhub.core.livetv.VariantTrouble
import tv.streamhub.core.livetv.blamedVariants
import tv.streamhub.core.network.usablePlot
import tv.streamhub.core.player.DispatcharrLive
import tv.streamhub.core.player.DisplayModeSwitcher
import tv.streamhub.core.player.FrameRateMemory
import tv.streamhub.core.player.PictureFormatMemory
import tv.streamhub.core.player.IntroSpan
import tv.streamhub.core.player.SleepControl
import tv.streamhub.core.player.SleepTimer
import tv.streamhub.core.remote.OpenTarget
import tv.streamhub.core.provider.ProviderIds
import tv.streamhub.core.provider.ProviderManager
import tv.streamhub.core.provider.TvProvider
import tv.streamhub.core.remote.OtherDevicePlayback
import tv.streamhub.core.remote.PlaybackAction
import tv.streamhub.core.remote.PlayerRemoteAction
import tv.streamhub.core.remote.PlayerRemoteRequest
import tv.streamhub.core.remote.RemoteCommand
import tv.streamhub.core.remote.RemoteControl
import tv.streamhub.core.remote.RemotePlayback
import tv.streamhub.core.remote.RemoteResult
import tv.streamhub.core.remote.TitleMatch
import tv.streamhub.core.remote.ZapDirection
import tv.streamhub.core.remote.spokenChannelName
import tv.streamhub.core.remote.spokenEpisode
import tv.streamhub.core.remote.spokenTitle
import tv.streamhub.core.repository.EmbyItem
import tv.streamhub.core.repository.EmbyRepository
import tv.streamhub.core.repository.MediaFavoritesRepository
import tv.streamhub.core.repository.SeriesDetail
import tv.streamhub.core.repository.SeriesUpdates
import tv.streamhub.core.repository.NowPlayingInfo
import tv.streamhub.core.repository.PhotoRef
import tv.streamhub.core.repository.SeriesWatchIndex
import tv.streamhub.core.repository.WATCHED_FRACTION
import tv.streamhub.core.repository.WatchHistoryRepository
import tv.streamhub.core.repository.WatchMark
import tv.streamhub.core.repository.WatchMarks
import tv.streamhub.core.repository.WatchTarget
import tv.streamhub.core.repository.XtreamRepository
import tv.streamhub.core.repository.isEmbyContainer
import tv.streamhub.core.repository.isNextUp
import tv.streamhub.core.repository.liveStreamId
import tv.streamhub.core.repository.resumeIfUnfinished
import tv.streamhub.core.repository.timeshiftStreamId
import tv.streamhub.core.repository.timeshiftWindowStart
import tv.streamhub.core.repository.vodFraction
import tv.streamhub.core.repository.vodWatchKey
import tv.streamhub.core.repository.watchTitleKey
import tv.streamhub.core.security.ConfiguredSources
import tv.streamhub.core.security.CredentialsStore
import tv.streamhub.core.settings.AppSettings
import tv.streamhub.core.settings.AppSettingsStore
import tv.streamhub.core.settings.LocalAppSettings
import tv.streamhub.core.sync.RedisClient
import tv.streamhub.core.update.AppUpdater
import tv.streamhub.core.update.AvailableUpdate
import tv.streamhub.core.update.UpdateResult
import tv.streamhub.feature.backup.BackupScreen
import tv.streamhub.feature.backup.BackupViewModel
import tv.streamhub.feature.common.AppSection
import tv.streamhub.feature.common.DetailPager
import tv.streamhub.feature.common.LocalMiniPlayerSlot
import tv.streamhub.feature.common.LocalSources
import tv.streamhub.feature.common.UpdateDialog
import tv.streamhub.feature.common.neighbours
import tv.streamhub.feature.common.splitGenres
import tv.streamhub.feature.epg.EpgGuideScreen
import tv.streamhub.feature.epg.EpgGuideViewModel
import tv.streamhub.feature.home.ElsewhereOffer
import tv.streamhub.feature.home.HomeScreen
import tv.streamhub.feature.home.HomeViewModel
import tv.streamhub.feature.livetv.FAVORITES_CATEGORY_ID
import tv.streamhub.feature.livetv.LiveTvScreen
import tv.streamhub.feature.livetv.LiveTvViewModel
import tv.streamhub.feature.mymedia.EmbyMovieDetailScreen
import tv.streamhub.feature.mymedia.EmbyMovieDetailViewModel
import tv.streamhub.feature.mymedia.EmbySeriesDetailScreen
import tv.streamhub.feature.mymedia.EmbySeriesDetailViewModel
import tv.streamhub.feature.mymedia.MyMediaScreen
import tv.streamhub.core.share.ShareEntry
import tv.streamhub.core.share.ShareKind
import tv.streamhub.core.share.SmbShare
import tv.streamhub.feature.share.ShareScreen
import tv.streamhub.feature.share.ShareViewModel
import tv.streamhub.feature.mymedia.MyMediaViewModel
import tv.streamhub.feature.mymedia.PhotoViewerScreen
import tv.streamhub.feature.mymedia.PhotoViewerViewModel
import tv.streamhub.feature.player.PlayerScreen
import tv.streamhub.feature.player.PlayerSessionEvent
import tv.streamhub.core.festive.FestiveMoment
import tv.streamhub.feature.festive.FestiveDecor
import tv.streamhub.feature.festive.FestiveStyle
import tv.streamhub.feature.festive.rememberFestiveMoment
import tv.streamhub.feature.screensaver.Screensaver
import tv.streamhub.feature.screensaver.ScreensaverDetail
import tv.streamhub.feature.screensaver.ScreensaverSlide
import tv.streamhub.feature.search.SearchScreen
import tv.streamhub.core.sync.SyncRepository
import tv.streamhub.core.sync.SyncSettingsStore
import tv.streamhub.feature.search.SearchViewModel
import tv.streamhub.feature.settings.SettingsScreen
import tv.streamhub.feature.settings.SettingsSpot
import tv.streamhub.feature.sport.SportScreen
import tv.streamhub.feature.sport.SportViewModel
import tv.streamhub.core.sport.SportRepository
import tv.streamhub.feature.settings.SettingsViewModel
import tv.streamhub.feature.series.SeriesDetailScreen
import tv.streamhub.feature.series.SeriesDetailViewModel
import tv.streamhub.feature.series.cleanEpisodeTitle
import tv.streamhub.feature.series.SeriesListScreen
import tv.streamhub.feature.series.SeriesViewModel
import tv.streamhub.feature.settings.StatusLine
import tv.streamhub.feature.settings.StatusReport
import tv.streamhub.feature.report.ReportScreen
import tv.streamhub.feature.report.buildProblemReport
import tv.streamhub.feature.setup.SetupScreen
import tv.streamhub.feature.setup.SetupSource
import tv.streamhub.feature.setup.SetupViewModel
import tv.streamhub.feature.vod.VodDetailScreen
import tv.streamhub.feature.vod.VodDetailViewModel
import tv.streamhub.feature.vod.VodScreen
import tv.streamhub.feature.vod.VodViewModel
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.yield

class MainActivity : ComponentActivity() {
    private val displayModes by lazy { DisplayModeSwitcher(window, lifecycleScope) }

    /** Letzter Tastendruck (elapsedRealtime) - der Bildschirmschoner startet nach einer Weile ohne. */
    private val lastInput = MutableStateFlow(SystemClock.elapsedRealtime())
    private val screensaverVisible = MutableStateFlow(false)
    /** StreamHub lief schon und wurde vom Autostart nach vorn geholt (Kaltstart: siehe die Anmeldung in AppRoot). */
    private val autostarted = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    /** Die Taste, die den Bildschirmschoner beendet hat - ihr Loslassen darf nichts mehr auslösen. */
    private var swallowKeyUp: Int? = null

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        lastInput.value = SystemClock.elapsedRealtime()
        if (event.action == KeyEvent.ACTION_DOWN && screensaverVisible.value) {
            screensaverVisible.value = false
            swallowKeyUp = event.keyCode
            return true
        }
        if (swallowKeyUp != null && event.keyCode == swallowKeyUp) {
            if (event.action == KeyEvent.ACTION_UP) swallowKeyUp = null
            return true
        }
        return super.dispatchKeyEvent(event)
    }

    override fun onStart() {
        super.onStart()
        displayModes.enter()
        val app = application as StreamHubApplication
        app.remoteControl.setForeground(true)
        // Inzwischen installiert oder entfernt? Dann stimmt die Streaming-Leiste gleich wieder.
        app.installedApps.refresh()
    }

    override fun onResume() {
        super.onResume()
        // Nach einem Fenster, das StreamHub nur halb verdeckt hat, gibt es kein onStart.
        displayModes.enter()
    }

    /** Home-Taste, oder StreamHub öffnet selbst eine andere App. */
    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        displayModes.leave()
    }

    override fun onPause() {
        super.onPause()
        if (isFinishing) displayModes.leave()
    }

    /**
     * Beim Verlassen der App abgleichen - sonst ist der Stand auf dem anderen Gerät bis zu
     * fünf Minuten alt (so lang ist der Takt der Hintergrundschleife).
     */
    override fun onStop() {
        super.onStop()
        displayModes.stop()
        val app = application as StreamHubApplication
        app.syncInBackground()
        app.updateTvHome()
        app.remoteControl.setForeground(false)
    }

    /** Sprachbefehl, während StreamHub schon läuft (launchMode singleTask, siehe Manifest). */
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        (application as StreamHubApplication).remoteControl.submit(intent.data)
        Autostart.reasonOf(intent)?.let { reason ->
            EventLog.log("autostart", "$reason: StreamHub lief noch")
            // Wer das Gerät einschaltet, will nicht den Bildschirmschoner von vorhin sehen.
            lastInput.value = SystemClock.elapsedRealtime()
            screensaverVisible.value = false
            autostarted.tryEmit(Unit)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val app = application as StreamHubApplication
        // Kaltstart durch einen Sprachbefehl: der Befehl wartet, bis die App angemeldet ist. Nicht bei
        // einer Wiederherstellung - sonst liefe derselbe Befehl ein zweites Mal.
        if (savedInstanceState == null) {
            app.remoteControl.submit(intent?.data)
            Autostart.reasonOf(intent)?.let { EventLog.log("autostart", "$it: StreamHub neu gestartet") }
        }

        setContent {
            StreamHubTheme {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    colors = SurfaceDefaults.colors(
                        containerColor = MaterialTheme.colorScheme.background,
                        contentColor = MaterialTheme.colorScheme.onBackground,
                    ),
                ) {
                    val appSettings by app.appSettingsStore.settings.collectAsState(initial = AppSettings())
                    val sources by app.credentialsStore.sources.collectAsState(initial = null)
                    CompositionLocalProvider(
                        LocalAppSettings provides appSettings,
                        LocalSources provides (sources ?: ConfiguredSources(iptv = true, mediaServer = true)),
                    ) {
                        AppRoot(
                            repository = app.xtreamRepository,
                            embyRepository = app.embyRepository,
                            credentialsStore = app.credentialsStore,
                            watchHistoryRepository = app.watchHistoryRepository,
                            syncRepository = app.syncRepository,
                            syncSettingsStore = app.syncSettingsStore,
                            mediaFavoritesRepository = app.mediaFavoritesRepository,
                            appSettingsStore = app.appSettingsStore,
                            reminderDao = app.reminderDao,
                            sportRepository = app.sportRepository,
                            appUpdater = app.appUpdater,
                            epgImporter = app.epgImporter,
                            remoteControl = app.remoteControl,
                            seriesUpdates = app.seriesUpdates,
                            installedApps = app.installedApps,
                            backupManager = app.backupManager,
                            providerManager = app.providerManager,
                            watchMarks = app.watchMarks,
                            displayModes = displayModes,
                            lastInput = lastInput,
                            screensaverVisible = screensaverVisible,
                            autostarted = autostarted,
                        )
                    }
                }
            }
        }
    }
}

/** Wie oft im laufenden Betrieb abgeglichen wird. Die Datenmenge ist winzig, das kostet praktisch nichts. */
private const val SYNC_INTERVAL_MS = 5L * 60 * 1000

/** Einfache Screen-State-Maschine statt Navigation-Compose (bei der aktuellen Screen-Zahl noch übersichtlich genug). */
private sealed interface Screen {
    data object Setup : Screen
    /** Quelle nachträglich einrichten (aus den Einstellungen; Zurück führt wieder dorthin). null = erst auswählen. */
    /** [editing]: Zugang dieses Fernsehanbieters ändern; null = eine Quelle hinzufügen. */
    data class AddSource(val source: SetupSource? = null, val editing: TvProvider? = null) : Screen
    data object Home : Screen
    data object LiveTv : Screen
    data object Vod : Screen
    // returnTo: Detailscreens sind seit Home von mehreren Stellen erreichbar - Zurück soll dorthin
    // führen, wo man herkam, nicht immer in den Bereichs-Screen.
    /** siblings: die Liste, aus der der Film geöffnet wurde - Links/Rechts blättert darin (DetailPager). */
    data class VodDetail(val item: VodItemEntity, val returnTo: Screen = Vod, val siblings: List<VodItemEntity> = emptyList()) : Screen
    data object SeriesList : Screen
    data class SeriesDetail(val series: SeriesEntity, val returnTo: Screen = SeriesList) : Screen
    data object MyMedia : Screen
    /** Netzwerkfreigabe (SMB) durchblättern. */
    data object Folders : Screen
    data object Sport : Screen
    data class EmbyMovieDetail(val item: EmbyItem, val returnTo: Screen = MyMedia, val siblings: List<EmbyItem> = emptyList()) : Screen
    data class EmbySeriesDetail(val item: EmbyItem, val returnTo: Screen = MyMedia) : Screen
    /** slideshow: Diashow läuft beim Öffnen schon (Rückkehr nach einem Video aus der Diashow). */
    data class PhotoViewer(val photos: List<PhotoRef>, val startIndex: Int, val slideshow: Boolean = false) : Screen
    /** initialQuery: per Sprachbefehl geöffnet - der Begriff steht dann schon im Suchfeld. */
    data class Search(val returnTo: Screen, val initialQuery: String? = null) : Screen
    data object Settings : Screen
    data object ProblemReport : Screen
    /** Sichern und übertragen. Aus der Einrichtung heraus (returnTo = Setup) geht nur das Einspielen. */
    data class Backup(val returnTo: Screen) : Screen
    data class EpgGuide(
        val categoryId: String,
        val channels: List<LiveChannelEntity>,
        /** Rückkehr aus einer hier gestarteten Wiedergabe: Tag und Fokus bleiben stehen. */
        val restore: Boolean = false,
    ) : Screen
    data class Player(
        val streamUrl: String,
        val target: WatchTarget,
        val resumePositionMs: Long,
        val returnTo: Screen,
        /** true = aus den Favoriten gestartet: Hoch/Runter zappt dann durch die Favoriten statt durch die Kategorie. */
        val zapFavorites: Boolean = false,
        /** Folgen in Abspielreihenfolge - ergibt "Nächste Folge" im Player; leer bei Filmen/Live. */
        val queue: List<QueueItem> = emptyList(),
        val queueIndex: Int = 0,
        /** Varianten des laufenden Senders, die in dieser Sitzung nicht spielten - kein zweiter Versuch beim Ausweichen. */
        val failedVariantIds: Set<Int> = emptySet(),
        /** Davon die, bei denen offen ist, ob es an ihnen lag (keine Antwort, abgelehnt). */
        val unclearVariantIds: Set<Int> = emptySet(),
        /** Diese Variante versuchen, auch wenn sie zuletzt nicht spielte: Es ist keine bessere da. */
        val tryAnyway: Boolean = false,
        /** Varianten, die nur stockten - der Player kommt erst auf sie zurück, wenn sonst keine spielt. */
        val roughVariantIds: Set<Int> = emptySet(),
        /** Laufende Variante im Qualitäts-Menü gewählt: bei Aussetzern nicht von selbst wechseln. */
        val variantPinned: Boolean = false,
        /** Einmaliger Hinweis im Player nach automatischem Variantenwechsel. */
        val notice: String? = null,
        /** So oft wurde der Player schon neu gebaut, weil der Ton wegbrach (onAudioOutputLost). */
        val audioRestarts: Int = 0,
        /** Schon einmal neu gebaut, um vom Dekodieren zurück zum Durchreichen zu kommen - kein zweites Mal. */
        val passthroughRestored: Boolean = false,
        /**
         * Aus der Sport-Übersicht gestartet: andere Sender mit demselben Spiel. Spielt keine Variante
         * des laufenden Senders mehr, weicht der Player dorthin aus.
         */
        val matchAlternatives: List<LiveChannelEntity> = emptyList(),
        /** Wohin, wenn ein einzelnes Video zu Ende ist (Diashow: nächstes Foto); null = Player bleibt stehen. */
        val endedTarget: Screen? = null,
        /** Heimvideo aus der Fotoansicht: Ton nur vorübergehend nehmen, Hintergrundmusik läuft danach weiter. */
        val transientAudioFocus: Boolean = false,
    ) : Screen
}

private data class QueueItem(val streamUrl: String, val target: WatchTarget)

/** Verlaufsschlüssel einer Datei auf der Netzwerkfreigabe - der Pfad bleibt, solange niemand umbenennt. */
private fun shareWatchKey(entry: ShareEntry) = "share_" + entry.path

private fun shareWatchTarget(entry: ShareEntry, url: String) = WatchTarget(
    contentKey = shareWatchKey(entry),
    sourceType = if (entry.kind == ShareKind.AUDIO) "SHARE_AUDIO" else "SHARE_VIDEO",
    title = entry.name.substringBeforeLast('.'),
    imageUrl = null,
    resumeStreamUrl = url,
    subtitle = entry.path.substringBeforeLast('/', "").replace("/", " › ").takeIf { it.isNotEmpty() },
)

@Composable
private fun AppRoot(
    repository: XtreamRepository,
    embyRepository: EmbyRepository,
    credentialsStore: CredentialsStore,
    watchHistoryRepository: WatchHistoryRepository,
    syncRepository: SyncRepository,
    syncSettingsStore: SyncSettingsStore,
    mediaFavoritesRepository: MediaFavoritesRepository,
    appSettingsStore: AppSettingsStore,
    reminderDao: ReminderDao,
    sportRepository: SportRepository,
    appUpdater: AppUpdater,
    epgImporter: EpgImporter,
    remoteControl: RemoteControl,
    seriesUpdates: SeriesUpdates,
    installedApps: InstalledApps,
    backupManager: BackupManager,
    providerManager: ProviderManager,
    watchMarks: WatchMarks,
    displayModes: DisplayModeSwitcher,
    lastInput: StateFlow<Long>,
    screensaverVisible: MutableStateFlow<Boolean>,
    autostarted: SharedFlow<Unit>,
) {
    var screen by remember { mutableStateOf<Screen>(Screen.Setup) }
    // Knopf in den Einstellungen, von dem aus gerade eine Unterseite offen ist (null = keine).
    var settingsSpot by remember { mutableStateOf<SettingsSpot?>(null) }
    // Live-Sender, der nach Zurück klein in Senderübersicht bzw. Programmführer weiterläuft.
    var miniPlayer by remember { mutableStateOf<Screen.Player?>(null) }
    val miniPlayerSlot = LocalMiniPlayerSlot.current
    // Nur dort gibt es Platz dafür - jeder andere Bildschirm beendet ihn, ebenso das Vollbild (dann
    // spielt derselbe Player groß weiter).
    LaunchedEffect(screen) {
        if (screen is Screen.Player || (screen !is Screen.LiveTv && screen !is Screen.EpgGuide)) miniPlayer = null
    }
    val appSettings = LocalAppSettings.current
    // Bildwiederholrate: der Player misst, umgestellt wird hier oben - beim Zappen entsteht jedes Mal
    // ein neuer Player (key(streamUrl)), der Fernseher soll dazwischen aber nicht zurückschalten.
    // Beim Öffnen läuft das gleich nach dem ersten Bild: Der schwarze Moment fällt so ins Laden.
    val inPlayer = screen is Screen.Player || miniPlayer != null
    LaunchedEffect(inPlayer, appSettings.matchFrameRate, appSettings.menusAtChannelRate) {
        if (!inPlayer || !appSettings.matchFrameRate) {
            displayModes.matchMenu(keepRate = appSettings.matchFrameRate && appSettings.menusAtChannelRate)
        }
    }
    val refusedHz by displayModes.refusedRate.collectAsState()
    // Für "zurück zum vorherigen Sender" im Player: der gerade laufende und der davor. Gezählt
    // werden Sender, nicht Qualitätsvarianten - ein Variantenwechsel ist kein Senderwechsel.
    var currentLiveChannel by remember { mutableStateOf<LiveChannelEntity?>(null) }

    // Erinnerungen: eine Minute vor Beginn ein Hinweis mit "Umschalten" - solange StreamHub läuft.
    // Ein Dialog statt einer Einblendung, damit er den Fokus bekommt (auch aus dem Player heraus).
    val reminders by reminderDao.observeAll().collectAsState(initial = emptyList())
    var dueReminder by remember { mutableStateOf<ReminderEntity?>(null) }
    LaunchedEffect(reminders) {
        reminderDao.deleteBefore(System.currentTimeMillis() - REMINDER_GRACE_MS)
        val next = reminders.firstOrNull { it.startMillis > System.currentTimeMillis() - REMINDER_GRACE_MS } ?: return@LaunchedEffect
        delay((next.startMillis - REMINDER_LEAD_MS - System.currentTimeMillis()).coerceAtLeast(0))
        dueReminder = next
        reminderDao.delete(next.key)
    }
    var previousLiveChannel by remember { mutableStateOf<LiveChannelEntity?>(null) }

    // Die eine Verbindung zum Anbieter: vor dem ersten Stream einer Sitzung nachsehen, ob ein anderes
    // Gerät sie gerade hält, und dann fragen statt beiden Geräten das Bild abzuwürgen.
    // Hier das Konto, für das nachgesehen ist ("" = Anbieter unbekannt); null = noch nicht geprüft.
    var clearedAccount by remember { mutableStateOf<String?>(null) }
    fun accountOf(player: Screen.Player): String = remoteControl.accountOf(player.target.contentKey).orEmpty()
    // Live über Dispatcharr teilen sich Geräte die Verbindung nur beim SELBEN Sender - deshalb dort vor
    // JEDEM neuen Stream nachsehen, nicht nur vor dem ersten der Sitzung. Gilt für diese Adresse.
    var clearedUrl by remember { mutableStateOf<String?>(null) }
    var connectionPrompt by remember { mutableStateOf<ConnectionPrompt?>(null) }
    // Während ein anderes Gerät beendet wird: dessen Raum ("Wohnzimmer") für die Warteanzeige.
    var handOffWaiting by remember { mutableStateOf<String?>(null) }
    var infoMessage by remember { mutableStateOf<Pair<String, String>?>(null) }
    val playbackActive = screen is Screen.Player || miniPlayer != null
    LaunchedEffect(playbackActive) {
        if (!playbackActive) {
            clearedAccount = null
            clearedUrl = null
        }
        // Abspielen: Übergabe-Aufträge alle paar Sekunden abholen, sonst wartet das andere Gerät
        // bis zu fünf Minuten (Takt der Hintergrundschleife).
        while (playbackActive) {
            delay(QUEUE_POLL_PLAYING_MS)
            remoteControl.pollQueue()
        }
    }
    // Schlaf-Timer: gilt für die Wiedergabe insgesamt, also über Senderwechsel und Folgen hinweg.
    var sleepTimer by remember { mutableStateOf<SleepTimer?>(null) }
    var sleepSecondsLeft by remember { mutableStateOf<Int?>(null) }
    fun stopForSleep() {
        EventLog.log("schlaf-timer", "Wiedergabe beendet")
        sleepTimer = null
        miniPlayer = null
        (screen as? Screen.Player)?.let { screen = playerBackTarget(it) }
    }
    LaunchedEffect(sleepTimer) {
        sleepSecondsLeft = null
        val timer = sleepTimer as? SleepTimer.At ?: return@LaunchedEffect
        while (true) {
            when (val phase = timer.phase(SystemClock.elapsedRealtime())) {
                is SleepTimer.Phase.Waiting -> delay(phase.checkInMs)
                is SleepTimer.Phase.Warning -> {
                    sleepSecondsLeft = phase.seconds
                    delay(SLEEP_COUNTDOWN_STEP_MS)
                }
                SleepTimer.Phase.Due -> return@LaunchedEffect stopForSleep()
                SleepTimer.Phase.Missed -> {
                    sleepTimer = null
                    return@LaunchedEffect
                }
            }
        }
    }
    // "Am Ende des Films" meint diesen Film - wer ihn vorher verlässt, hat es sich anders überlegt.
    LaunchedEffect(playbackActive) {
        if (!playbackActive && sleepTimer == SleepTimer.EndOfItem) sleepTimer = null
    }
    val storedProviders by credentialsStore.providers.collectAsState(initial = null)
    // Nur ein Medienserver eingerichtet (kein IPTV-Anbieter): dann führt dessen Anmeldung aus der
    // Einrichtung heraus. null = gespeicherter Stand noch nicht gelesen.
    val storedSources by credentialsStore.sources.collectAsState(initial = null)
    LaunchedEffect(storedSources) {
        val sources = storedSources ?: return@LaunchedEffect
        if (screen is Screen.Setup && !sources.iptv && (sources.mediaServer || sources.share)) screen = Screen.Home
        // Die letzte Quelle wurde in den Einstellungen entfernt.
        if (screen is Screen.Settings && !sources.any) screen = Screen.Setup
    }
    val coroutineScope = rememberCoroutineScope()
    val context = LocalContext.current
    val frameRates = remember { FrameRateMemory(context) }
    val pictureFormats = remember { PictureFormatMemory(context) }
    val brokenVariants = remember { BrokenVariants(context) }
    val newEpisodeCounts by seriesUpdates.newCounts.collectAsState()
    val deviceApps by installedApps.apps.collectAsState()
    val firstNewEpisodes by seriesUpdates.firstNew.collectAsState()
    // Anbieter-Konten (je Platz) für den Abo-Hinweis auf der Startseite.
    var accountInfo by remember { mutableStateOf(repository.accountInfo) }
    // Gesehen-Haken für Xtream-Filme/-Folgen aus dem Verlauf; bei Serien der Anteil gesehener Folgen,
    // soweit ihre Folgen bekannt sind (Lieblingsserien und jede hier geöffnete Serie).
    val watchProgressFlow = remember { watchHistoryRepository.observeWatchProgress() }
    val watchProgress by watchProgressFlow.collectAsState(initial = emptyMap())
    val episodeCounts by seriesUpdates.episodeCounts.collectAsState()
    val seriesWatch = remember(watchProgress, episodeCounts) { SeriesWatchIndex.build(watchProgress, episodeCounts) }
    val reminderKeys = remember(reminders) { reminders.mapTo(HashSet()) { it.key } }
    // Vormerken aus Programmraster und Programmsuche - überall gleich.
    fun toggleReminder(channel: LiveChannelEntity, program: NowPlayingInfo) {
        coroutineScope.launch {
            val key = ReminderEntity.keyOf(channel.streamId, program.startMillis)
            if (reminderDao.exists(key)) {
                reminderDao.delete(key)
            } else {
                reminderDao.upsert(
                    ReminderEntity(key, channel.streamId, ChannelGrouping.baseName(channel.name), program.title, program.startMillis),
                )
            }
        }
    }

    // Selbst-Update: kurz nach dem Start nachfragen, ob im Heimnetz eine neuere Version liegt.
    // "Später" gilt bis zum nächsten App-Start.
    var updateOffer by remember { mutableStateOf<AvailableUpdate?>(null) }
    var updateMessage by remember { mutableStateOf<Pair<String, String>?>(null) }
    var updateStatus by remember { mutableStateOf<String?>(null) }
    var updatePermissionNeeded by remember { mutableStateOf(false) }
    // Senderliste per Knopf neu laden: im Bereich der App, nicht des Einstellungs-Screens -
    // wer währenddessen weggeht, bricht es nicht ab.
    var channelReloadStatus by remember { mutableStateOf<String?>(null) }
    var channelReloadRunning by remember { mutableStateOf(false) }
    // [added] = Anbieter gerade hinzugefügt: dann braucht nur er Programm, nicht auch die anderen.
    fun reloadChannels(added: Boolean = false) {
        if (channelReloadRunning) return
        channelReloadRunning = true
        channelReloadStatus = "Senderliste wird geladen…"
        coroutineScope.launch {
            val before = runCatching { repository.channelCount() }.getOrDefault(0)
            repository.syncLiveCatalog().fold(
                onSuccess = { failures ->
                    val after = runCatching { repository.channelCount() }.getOrDefault(0)
                    val diff = after - before
                    val change = when {
                        before == 0 || diff == 0 -> ""
                        diff > 0 -> " ($diff mehr als vorher)"
                        else -> " (${-diff} weniger als vorher)"
                    }
                    channelReloadStatus = "${"%,d".format(Locale.GERMANY, after)} Sender geladen$change · " +
                        (if (added) "das Programm wird jetzt geladen" else "das Programm wird jetzt neu geladen") +
                        failures.joinToString("") { " · nicht geladen: $it" }
                    // Neue Sender brauchen Programm (auch aus der zweiten Quelle).
                    if (added) EpgImportWorker.runMissingNow(context) else EpgImportWorker.runNow(context)
                },
                onFailure = { e ->
                    channelReloadStatus = "Senderliste nicht geladen: ${e.message ?: e.javaClass.simpleName}"
                    // Gleich noch einmal im Hintergrund versuchen - der holt fehlende Sender mit.
                    EpgImportWorker.runSoonIfStale(context)
                },
            )
            channelReloadRunning = false
        }
    }
    val loggedIn = screen !is Screen.Setup
    LaunchedEffect(loggedIn) {
        if (!loggedIn) return@LaunchedEffect
        delay(UPDATE_CHECK_DELAY_MS)
        updateOffer = appUpdater.check()
    }
    fun installUpdate() {
        coroutineScope.launch {
            updateStatus = "Lade Update…"
            when (val result = appUpdater.downloadAndInstall()) {
                UpdateResult.Started -> updateStatus = "Update geladen - bitte bestätigen"
                UpdateResult.NeedsPermission -> {
                    updateStatus = null
                    updatePermissionNeeded = true
                }
                is UpdateResult.Failed -> {
                    updateStatus = null
                    updateMessage = "Update fehlgeschlagen" to result.message
                }
            }
        }
    }
    fun checkForUpdates() {
        coroutineScope.launch {
            updateStatus = "Suche nach Updates…"
            val offer = appUpdater.check()
            updateStatus = if (offer == null) "StreamHub ${appUpdater.installedVersionName()} ist aktuell." else null
            updateOffer = offer
        }
    }

    /**
     * Der zuletzt gesehene Sender, wenn StreamHub damit starten soll - Zurück führt dann zur Startseite.
     * null, wenn das nicht gewünscht ist, es keinen gibt (frisch eingerichtet) oder er im Katalog fehlt.
     * Hat ein Sprachbefehl die App gestartet, bestimmt der, was läuft.
     */
    suspend fun startChannel(): Screen.Player? {
        if (!appSettingsStore.settings.first().startWithLastChannel || remoteControl.hasPending) return null
        val channel = watchHistoryRepository.getLastChannel()
            ?.contentKey?.removePrefix("live_")?.toIntOrNull()
            ?.let { repository.channel(it) } ?: return null
        val url = repository.buildStreamUrl(channel.streamId) ?: return null
        return Screen.Player(streamUrl = url, target = liveWatchTarget(channel, url), resumePositionMs = 0L, returnTo = Screen.Home)
    }
    // Autostart, während StreamHub noch lief: genauso beginnen wie beim Öffnen. Stand dort schon
    // etwas im Player, geht es damit weiter.
    LaunchedEffect(Unit) {
        autostarted.collect {
            if (screen !is Screen.Player && screen !is Screen.Setup && screen !is Screen.AddSource) startChannel()?.let { screen = it }
        }
    }

    // storedProviders liefert beim ersten Composable-Frame immer erst null (Platzhalter),
    // bevor der eigentliche Wert asynchron aus dem DataStore geladen ist - deshalb hier auf
    // jede Änderung reagieren statt nur einmalig zu prüfen, sonst wird der echte Wert verpasst.
    LaunchedEffect(storedProviders) {
        val providers = storedProviders ?: return@LaunchedEffect
        repository.bind(providers)
        // Kontodaten gleich nach dem Anmelden - die 5-Minuten-Schleife lief womöglich schon davor.
        accountInfo = repository.accountInfo
        if (providers.isEmpty()) return@LaunchedEffect
        coroutineScope.launch {
            repository.refreshAccountInfo()
            accountInfo = repository.accountInfo
        }
        // Frisch eingerichtet: Sender und Programm sofort holen. Sonst nur, was älter als einen Tag ist,
        // und erst, wenn die Startseite steht.
        when {
            repository.channelCount() == 0 -> reloadChannels(added = true)
            repository.epgProgramCount() == 0 -> EpgImportWorker.runMissingNow(context)
            else -> EpgImportWorker.runSoonIfStale(context)
        }
        // Senderliste und Programm für Hermes bereitlegen, sobald die Startseite steht (ändert sich
        // nichts, kostet das nur einen Vergleich).
        coroutineScope.launch {
            delay(EXPORT_START_DELAY_MS)
            remoteControl.exportIfNeeded()
        }
        if (screen is Screen.Setup) {
            screen = startChannel() ?: Screen.Home
        }
    }

    // Geräteabgleich: einmal beim Start und danach regelmäßig, damit das jeweils andere Gerät
    // neue Favoriten und Fortschritte mitbekommt, ohne dass jemand etwas anstoßen muss.
    LaunchedEffect(Unit) {
        while (true) {
            runCatching { syncRepository.syncNow() }
            // Neue Folgen bei Lieblingsserien (je Serie höchstens alle 6 h ein Abruf).
            runCatching { seriesUpdates.checkFavorites() }
            // Kontodaten (Abo-Ende) höchstens alle 6 h.
            val accounts = repository.accountInfo
            val outdated = repository.providers.value.any { provider ->
                !provider.credentials.isPlaylist &&
                    System.currentTimeMillis() - (accounts[provider.slot]?.fetchedAt ?: 0L) > ACCOUNT_REFRESH_MS
            }
            if (outdated) {
                repository.refreshAccountInfo()
                accountInfo = repository.accountInfo
            }
            // Sprachsteuerung: wartende Aufträge (Erinnerungen) holen, Export aktuell halten.
            remoteControl.pollQueue()
            remoteControl.exportIfNeeded()
            // Spiele der Lieblingsvereine vormerken (ohne Lieblingsverein kein Abruf).
            runCatching { sportRepository.ensureFavoriteReminders() }
            delay(SYNC_INTERVAL_MS)
        }
    }

    // Zusätzlich beim Betreten der Startseite - genau dort schaut man auf Weiterschauen und
    // Favoriten, und genau dorthin kommt man nach dem Beenden einer Wiedergabe zurück.
    LaunchedEffect(screen) {
        if (screen is Screen.Home) runCatching { syncRepository.syncNow() }
    }

    // Ohne diesen Handler beendet System-Zurück die ganze App (die Screen-State-Maschine hat
    // keinen Back-Stack) - stattdessen zurück zum Bereich darüber. Nur auf der Startseite selbst
    // bleibt Zurück unbehandelt und verlässt die App, wie man es erwartet.
    BackHandler(enabled = screen !is Screen.Home && screen !is Screen.Setup && screen !is Screen.AddSource) {
        screen = when (val current = screen) {
            is Screen.Player -> playerBackTarget(current).also { target ->
                // Live zurück in Senderübersicht/Programmführer: der Sender läuft klein weiter.
                if (current.target.sourceType == "LIVE_CHANNEL" && (target is Screen.LiveTv || target is Screen.EpgGuide)) {
                    miniPlayer = current
                }
            }
            is Screen.EpgGuide -> Screen.LiveTv
            is Screen.Settings -> Screen.Home
            is Screen.ProblemReport -> Screen.Settings
            // Nach dem Einspielen auf einem frischen Gerät ist die Einrichtung schon erledigt.
            is Screen.Backup -> if (current.returnTo is Screen.Setup && storedSources?.any == true) Screen.Home else current.returnTo
            is Screen.SeriesDetail -> current.returnTo
            is Screen.VodDetail -> current.returnTo
            is Screen.PhotoViewer -> Screen.MyMedia
            is Screen.EmbyMovieDetail -> current.returnTo
            is Screen.EmbySeriesDetail -> current.returnTo
            is Screen.Search -> current.returnTo
            // Die Bereichs-Screens selbst: eine Ebene hoch zur Startseite, statt die App zu beenden.
            else -> Screen.Home
        }
    }

    fun onNavigateSection(section: AppSection) {
        screen = when (section) {
            AppSection.HOME -> Screen.Home
            AppSection.LIVE_TV -> Screen.LiveTv
            AppSection.VOD -> Screen.Vod
            AppSection.SERIES -> Screen.SeriesList
            AppSection.MY_MEDIA -> Screen.MyMedia
            AppSection.FOLDERS -> Screen.Folders
            AppSection.SPORT -> Screen.Sport
        }
    }

    fun onOpenSearch() {
        screen = Screen.Search(returnTo = screen)
    }

    /**
     * Alle Folgen einer Anbieter-Serie in Reihenfolge als Warteschlange - daraus ergeben sich
     * "Nächste Folge" im Player (auch über Staffelgrenzen hinweg) und die vorgemerkte nächste Folge
     * in "Weiterschauen".
     */
    fun episodeQueue(series: SeriesEntity, detail: SeriesDetail): List<QueueItem> =
        detail.episodesBySeason.toSortedMap().values
            .flatMap { season -> season.sortedBy { it.episodeNum } }
            .mapNotNull { ep ->
                repository.buildEpisodeStreamUrl(ep.episodeId, ep.containerExtension)?.let { url ->
                    QueueItem(
                        streamUrl = url,
                        target = WatchTarget(
                            contentKey = "episode_${ep.episodeId}",
                            sourceType = "SERIES_EPISODE",
                            title = series.name,
                            imageUrl = series.cover,
                            resumeStreamUrl = url,
                            backdropUrl = detail.backdropUrl,
                            subtitle = "Staffel ${ep.season} · Folge ${ep.episodeNum} · " + cleanEpisodeTitle(series.name, ep.title),
                        ),
                    )
                }
            }

    /**
     * Folge aus "Weiterschauen": die Serie dazu suchen (im Verlauf steht nur ihr Name) und die
     * Warteschlange bauen. Zuordnung nach ID - so geht es in der Fassung weiter, in der man war -, sonst
     * nach Staffel/Folge: der Anbieter vergibt beim Neueinstellen neue IDs. null = nicht gefunden, dann
     * ohne Warteschlange.
     */
    suspend fun seriesQueueFor(target: WatchTarget): Pair<List<QueueItem>, Int>? {
        val titleKey = watchTitleKey(target.contentKey, target.title, target.subtitle)
        val episodeId = target.contentKey.removePrefix("episode_")
        val named = repository.seriesNamed(target.title, ProviderIds.slotOfKey(target.contentKey) ?: ProviderIds.FIRST_SLOT)
        var sameEpisode: Pair<List<QueueItem>, Int>? = null
        for (series in named.sortedByDescending { seriesUpdates.knowsEpisode(it.seriesId, episodeId) }) {
            val detail = repository.fetchSeriesDetail(series.seriesId) ?: continue
            val queue = episodeQueue(series, detail)
            val index = queue.indexOfFirst { it.target.contentKey == target.contentKey }
            if (index >= 0) return queue to index
            if (sameEpisode == null && titleKey != null) {
                sameEpisode = queue.indexOfFirst { watchTitleKey(it.target.contentKey, it.target.title, it.target.subtitle) == titleKey }
                    .takeIf { it >= 0 }?.let { queue to it }
            }
        }
        return sameEpisode
    }

    /** Aus "Weiterschauen" an der alten Stelle weiterspielen. */
    suspend fun playEntry(entry: WatchHistoryEntity) {
        val target = WatchTarget(
            contentKey = entry.contentKey,
            sourceType = entry.sourceType,
            title = entry.title,
            imageUrl = entry.imageUrl,
            resumeStreamUrl = entry.resumeStreamUrl,
            backdropUrl = entry.backdropUrl,
            subtitle = entry.subtitle,
        )
        // Eine Folge bekommt auch von hier aus die ganze Serie als Warteschlange - sonst
        // fehlten "Nächste Folge" und das Vormerken der nächsten. Kurz begrenzt: lieber
        // ohne Warteschlange starten als warten.
        val found = if (entry.sourceType == "SERIES_EPISODE") {
            withTimeoutOrNull(SERIES_LOOKUP_TIMEOUT_MS) { seriesQueueFor(target) }
        } else {
            null
        }
        val item = found?.let { (queue, index) -> queue[index] }
        screen = Screen.Player(
            streamUrl = item?.streamUrl ?: entry.resumeStreamUrl,
            target = item?.target ?: target,
            resumePositionMs = entry.positionMs.takeIf { !entry.isNextUp() && it < entry.durationMs * WATCHED_FRACTION } ?: 0L,
            returnTo = Screen.Home,
            queue = found?.first.orEmpty(),
            queueIndex = found?.second ?: 0,
        )
    }

    /**
     * Als (un)gesehen markieren (Menü auf langes OK). Danach gleich abgleichen, damit das andere
     * Gerät die Haken nicht erst nach fünf Minuten sieht; [then] lädt z. B. eine Emby-Ebene neu.
     */
    fun setWatched(failure: String, then: () -> Unit = {}, action: suspend () -> Boolean) {
        coroutineScope.launch {
            if (action()) {
                then()
                runCatching { syncRepository.syncNow() }
            } else {
                infoMessage = "Markieren hat nicht geklappt" to failure
            }
        }
    }

    /** Wie die Wiedergabe auf diesem Gerät weitergeht, die gerade [other] zeigt; null = hier nicht zu finden. */
    suspend fun takeOverPlayer(other: OtherDevicePlayback): Screen.Player? {
        val key = other.contentKey
        if (other.kind in LIVE_KINDS) {
            // Zeitversetzt/Archiv: hier geht es live weiter - die Stelle im Archiv kennt nur das andere Gerät.
            val streamId = other.streamId ?: key?.split('_')?.getOrNull(1)?.toIntOrNull()
            val channel = streamId?.let { repository.channel(it) } ?: return null
            val url = repository.buildStreamUrl(channel.streamId) ?: return null
            return Screen.Player(streamUrl = url, target = liveWatchTarget(channel, url), resumePositionMs = 0L, returnTo = Screen.Home)
        }
        val entry = key?.let { watchHistoryRepository.entry(it) } ?: return null
        return Screen.Player(
            streamUrl = entry.resumeStreamUrl,
            target = WatchTarget(
                contentKey = entry.contentKey,
                sourceType = entry.sourceType,
                title = entry.title,
                imageUrl = entry.imageUrl,
                resumeStreamUrl = entry.resumeStreamUrl,
                backdropUrl = entry.backdropUrl,
                subtitle = entry.subtitle,
            ),
            // Der Status des anderen Geräts ist meist frischer als der abgeglichene Verlauf.
            resumePositionMs = maxOf(entry.positionMs, other.positionMs),
            returnTo = Screen.Home,
        )
    }

    /** "Hier weiterschauen": dort beenden, Stand abgleichen, hier an derselben Stelle weiter. */
    fun takeOver(other: OtherDevicePlayback) {
        coroutineScope.launch {
            handOffWaiting = other.roomLabel
            remoteControl.handOff(other.room)
            val idle = remoteControl.awaitIdle(other.room)
            if (other.kind !in LIVE_KINDS) {
                // Das andere Gerät schreibt beim Beenden seinen letzten Stand und gleicht dann ab.
                delay(HANDOFF_SYNC_DELAY_MS * 2)
                runCatching { syncRepository.syncNow() }
            }
            handOffWaiting = null
            val player = takeOverPlayer(other)
            if (player == null) {
                infoMessage = "Übernehmen hat nicht geklappt" to "„${other.title}“ ist auf diesem Gerät nicht zu finden."
                return@launch
            }
            if (idle) {
                clearedAccount = accountOf(player)
                clearedUrl = player.streamUrl
            }
            screen = player
        }
    }

    /**
     * Sender ab [at] zeitversetzt aus dem Archiv - "Von vorn", lange Pausen, Zurückspulen.
     *
     * Das angeforderte Fenster endet IMMER in der Vergangenheit (jetzt minus [ARCHIVE_LAG_MS]).
     * Am Gerät gemessen (Shield, WELT über den HEVC-Zwilling): Fenster, die in die Zukunft reichen,
     * liefert der Anbieter stockend - bis 70 min voraus lief es mit ~40 % Tempo, bis 4 h voraus
     * blieb es stehen. Vollständig vergangene Fenster laufen in Echtzeit und werden meist sogar
     * über ihr Ende hinaus weitergeliefert. Endet der Strom doch, setzt continueTimeshift an der
     * erreichten Stelle mit einem neuen Fenster an - der Abstand zu Live bleibt dabei gleich.
     * Die Adresse kennt nur Minuten: das Fenster beginnt an der vollen Minute, den Rest spult der
     * Player beim Start vor. false = so kurz hinter Live liegt noch kein brauchbares Stück vor.
     */
    fun startTimeshift(live: LiveChannelEntity, source: LiveChannelEntity, at: Long, title: String?, returnTo: Screen): Boolean {
        val windowStart = at - at % 60_000L
        val windowEnd = System.currentTimeMillis() - ARCHIVE_LAG_MS
        if (windowEnd - at < MIN_TIMESHIFT_WINDOW_MS) return false
        val url = repository.buildTimeshiftUrl(source.streamId, windowStart, windowEnd) ?: return false
        screen = Screen.Player(
            streamUrl = url,
            target = timeshiftWatchTarget(live, title, windowStart, url),
            resumePositionMs = at - windowStart,
            returnTo = returnTo,
        )
        return true
    }

    /** Zurück ins Live-Bild dieses Senders, optional mit Hinweis. */
    fun goLive(streamId: Int, returnTo: Screen, notice: String?) {
        coroutineScope.launch {
            val channel = repository.channel(streamId) ?: return@launch
            repository.buildStreamUrl(channel.streamId)?.let { url ->
                screen = Screen.Player(
                    streamUrl = url,
                    target = liveWatchTarget(channel, url),
                    resumePositionMs = 0L,
                    returnTo = returnTo,
                    notice = notice,
                )
            }
        }
    }

    /**
     * Der zeitversetzte Strom ist zu Ende: an der erreichten Stelle neu ansetzen - der Abstand zu
     * Live bleibt so gleich. Zu nah an Live, oder kam seit dem letzten Ansetzen kaum etwas (der
     * Anbieter liefert hier nichts mehr - sonst Neustart-Schleife), geht es ins Live-Bild.
     */
    fun continueTimeshift(player: Screen.Player, reached: Long) {
        val streamId = player.target.timeshiftStreamId() ?: return
        val startedAt = player.target.timeshiftWindowStart()?.plus(player.resumePositionMs) ?: reached
        if (reached - startedAt < 15_000L) {
            goLive(streamId, player.returnTo, notice = "Archiv liefert hier nichts mehr - zurück zum Live-Bild")
            return
        }
        coroutineScope.launch {
            val live = repository.channel(streamId)
            val source = live?.let { repository.archiveSourceFor(it) }
            val continued = live != null && source != null &&
                startTimeshift(live, source, reached, player.target.title, player.returnTo)
            if (!continued) goLive(streamId, player.returnTo, notice = null)
        }
    }

    /** Emby-Treffer aus Suche und Home öffnen - je nach Typ Detailscreen, Player oder Foto-Viewer. */
    fun openEmbyItem(item: EmbyItem, returnTo: Screen) {
        when {
            item.type == "Movie" -> screen = Screen.EmbyMovieDetail(item, returnTo = returnTo)
            item.type == "Series" -> screen = Screen.EmbySeriesDetail(item, returnTo = returnTo)
            item.type == "Audio" -> embyRepository.buildAudioStreamUrl(item.id)?.let { url ->
                screen = Screen.Player(
                    streamUrl = url,
                    target = WatchTarget(
                        contentKey = "emby_audio_${item.id}",
                        sourceType = "EMBY_AUDIO",
                        title = item.name,
                        imageUrl = if (item.hasImage) embyRepository.buildImageUrl(item.id) else null,
                        resumeStreamUrl = url,
                    ),
                    resumePositionMs = 0L,
                    returnTo = returnTo,
                )
            }
            // Einzelfoto ohne Album-Kontext - Suche/Home liefern keine Geschwisterliste.
            item.type == "Photo" -> screen = Screen.PhotoViewer(listOf(PhotoRef(item.id, item.name)), 0)
            // Ordner/Alben lassen sich von hier nicht aufklappen - in die Mediathek wechseln.
            isEmbyContainer(item) -> screen = Screen.MyMedia
            else -> embyRepository.buildVideoStreamUrl(item.id)?.let { url ->
                screen = Screen.Player(
                    streamUrl = url,
                    target = WatchTarget(
                        contentKey = "emby_video_${item.id}",
                        sourceType = "EMBY_VIDEO",
                        title = item.seriesName ?: item.name,
                        imageUrl = if (item.hasImage) embyRepository.buildImageUrl(item.id) else null,
                        resumeStreamUrl = url,
                        backdropUrl = embyRepository.buildBackdropUrl(item.id),
                        subtitle = if (item.seriesName != null) embyEpisodeSubtitle(item) else null,
                    ),
                    resumePositionMs = item.resumeIfUnfinished(),
                    returnTo = returnTo,
                )
            }
        }
    }

    /**
     * Gemerkten Titel öffnen. Filme und Serien kommen frisch aus dem Katalog (fehlt der Titel dort
     * inzwischen, passiert nichts); für Emby reicht ID + Typ, die Detailseiten laden den Rest selbst.
     */
    /**
     * Startseite "Neue Folgen": die erste neue Folge einer Lieblingsserie abspielen, mit der ganzen
     * Serie als Warteschlange (danach "Nächste Folge" wie gewohnt). Der Hinweis gilt damit als
     * gesehen - wie beim Öffnen der Serie. Bei mehreren Fassungen in der, die hier zuletzt lief, sonst in
     * der ersten, die die Folge hat. Findet sich die Folge nicht, öffnet sich die Serie.
     */
    fun playNewEpisode(favorite: MediaFavoriteEntity) {
        coroutineScope.launch {
            val seriesId = favorite.refId.toIntOrNull() ?: return@launch
            val favored = repository.seriesById(seriesId) ?: return@launch
            val versions = repository.seriesVersions(favored).items
            for (series in (listOfNotNull(seriesUpdates.chosenVersion(versions), favored) + versions).distinctBy { it.seriesId }) {
                val detail = repository.fetchSeriesDetail(series.seriesId) ?: continue
                val episode = seriesUpdates.firstNewEpisode(series.seriesId, detail) ?: continue
                val queue = episodeQueue(series, detail)
                val index = queue.indexOfFirst { it.target.contentKey == "episode_${episode.episodeId}" }
                val item = queue.getOrNull(index) ?: continue
                seriesUpdates.openSeries(series.seriesId, detail, versions.map { it.seriesId })
                screen = Screen.Player(
                    streamUrl = item.streamUrl,
                    target = item.target,
                    resumePositionMs = watchHistoryRepository.resumePosition(item.target),
                    returnTo = Screen.Home,
                    queue = queue,
                    queueIndex = index,
                )
                return@launch
            }
            screen = Screen.SeriesDetail(favored, returnTo = Screen.Home)
        }
    }

    fun openMediaFavorite(favorite: MediaFavoriteEntity, returnTo: Screen) {
        coroutineScope.launch {
            when (favorite.kind) {
                MediaFavoriteEntity.KIND_VOD -> favorite.refId.toIntOrNull()?.let { repository.vodItem(it) }
                    ?.let { screen = Screen.VodDetail(it, returnTo = returnTo) }
                MediaFavoriteEntity.KIND_SERIES -> favorite.refId.toIntOrNull()?.let { repository.seriesById(it) }
                    ?.let { screen = Screen.SeriesDetail(it, returnTo = returnTo) }
                MediaFavoriteEntity.KIND_EMBY -> openEmbyItem(
                    EmbyItem(
                        id = favorite.refId,
                        name = favorite.title,
                        type = favorite.embyType,
                        overview = null,
                        year = null,
                        seasonNumber = null,
                        episodeNumber = null,
                        hasImage = true,
                    ),
                    returnTo = returnTo,
                )
            }
        }
    }

    // ---------- Sprachsteuerung (Hermes) ----------
    // Befehle kommen über RemoteControl herein; was den Player betrifft (Pause, Spulen, Zappen), geht
    // über playerRemote an den laufenden PlayerScreen. Jede Antwort landet als Quittung im Redis.

    val playerRemote = remember { MutableSharedFlow<PlayerRemoteRequest>(extraBufferCapacity = 8) }

    /** Wohin "Zurück" aus einer per Sprache geöffneten Ansicht führt - nie zurück in einen Player. */
    fun remoteReturnTarget(): Screen = (screen as? Screen.Player)?.let { playerBackTarget(it) } ?: screen

    suspend fun askPlayer(action: PlayerRemoteAction): RemoteResult {
        if (screen !is Screen.Player) return RemoteResult(false, "Gerade läuft nichts.")
        // Direkt nach einem Senderwechsel baut sich der Player gerade neu auf.
        withTimeoutOrNull(PLAYER_READY_TIMEOUT_MS) { playerRemote.subscriptionCount.first { it > 0 } }
            ?: return RemoteResult(false, "Der Player ist gerade nicht bereit.")
        val answer = CompletableDeferred<RemoteResult>()
        playerRemote.emit(PlayerRemoteRequest(action) { ok, text -> answer.complete(RemoteResult(ok, text)) })
        return withTimeoutOrNull(PLAYER_ANSWER_TIMEOUT_MS) { answer.await() }
            ?: RemoteResult(false, "Der Player hat nicht reagiert.")
    }

    /** Emby meldet sich sonst erst über die Startseite an - ein Sprachbefehl kann vorher kommen. */
    suspend fun ensureEmby() {
        if (embyRepository.isReady) return
        val credentials = credentialsStore.embyCredentials.first() ?: return
        embyRepository.login(credentials.serverUrl, credentials.username, credentials.password)
    }

    suspend fun remotePlayChannel(streamId: Int?, name: String?): RemoteResult {
        val found = streamId?.let { repository.channel(it) }
            ?: name?.let { repository.searchChannels(it).firstOrNull() }
            ?: return RemoteResult(false, if (name != null) "Den Sender $name habe ich nicht gefunden." else "Diesen Sender gibt es nicht mehr.")
        // Die gewählte bzw. beste Qualitätsvariante des Senders, wie beim Antippen in der Liste.
        val group = repository.channelGroupsInCategoryOf(found.streamId).firstOrNull { it.contains(found.streamId) }
        val channel = group?.best ?: found
        val url = repository.buildStreamUrl(channel.streamId)
            ?: return RemoteResult(false, "StreamHub ist beim Anbieter nicht angemeldet.")
        // Ist der Sender ein Favorit, zappt Hoch/Runter danach durch die Favoriten.
        val favorite = repository.favoriteChannelGroups().any { it.contains(channel.streamId) || it.key == group?.key }
        val from = screen
        screen = Screen.Player(
            streamUrl = url,
            target = liveWatchTarget(channel, url),
            resumePositionMs = 0L,
            returnTo = if (from is Screen.Player) from.returnTo else from,
            zapFavorites = favorite,
        )
        val spoken = spokenChannelName(group?.displayName ?: channel.name)
        val program = repository.fetchNowPlaying(channel.streamId)
        return RemoteResult(true, if (program != null) "$spoken läuft, gerade: ${program.title}." else "$spoken läuft.")
    }

    /** Katalogsuche mit dem ganzen Titel und zusätzlich mit seinen längsten Wörtern - "Dune Part Two" findet so auch "Dune: Part Two". */
    suspend fun <T> searchLoosely(title: String, search: suspend (String) -> List<T>, key: (T) -> Any): List<T> {
        val words = TitleMatch.normalize(title).split(' ')
            .filter { it.length >= 4 && it !in SEARCH_STOPWORDS }
            .sortedByDescending { it.length }
            .take(2)
        val seen = HashSet<Any>()
        return (listOf(title.trim()) + words).distinct().flatMap { search(it) }.filter { seen.add(key(it)) }
    }

    suspend fun remoteResume(contentKey: String): RemoteResult {
        val entry = watchHistoryRepository.entry(contentKey)?.takeIf { !it.sourceType.startsWith("LIVE_") }
        if (entry == null) {
            screen = Screen.Home
            return RemoteResult(false, "Dieser Titel steht nicht mehr in „Weiterschauen“.")
        }
        if (entry.sourceType.startsWith("EMBY_")) ensureEmby()
        // Läuft er hier noch (nur kurz auf den Startbildschirm gewechselt), bleibt alles, wie es ist.
        if ((screen as? Screen.Player)?.target?.contentKey != contentKey) playEntry(entry)
        return RemoteResult(true, "Weiter geht es mit „${entry.title}“.")
    }

    suspend fun remotePlayMovie(title: String, year: Int?): RemoteResult {
        ensureEmby()
        fun yearBonus(found: Int?) = when {
            year == null || found == null -> 0
            found == year -> 25
            else -> -40
        }
        class Candidate(val label: String, val year: Int?, val score: Int, val emby: EmbyItem? = null, val vod: VodItemEntity? = null)
        val emby = searchLoosely(title, { embyRepository.search(it, "Movie") }) { it.id }
            .map { Candidate(it.name, it.year, TitleMatch.score(title, it.name) + yearBonus(it.year) + EMBY_BONUS, emby = it) }
        val vod = searchLoosely(title, { repository.searchVod(it) }) { it.streamId }
            .map { item ->
                val found = TitleMatch.year(item.name)
                Candidate(spokenTitle(item.name), found, TitleMatch.score(title, item.name) + yearBonus(found), vod = item)
            }
        val ranked = (emby + vod).filter { it.score >= MIN_TITLE_SCORE }
            .sortedWith(compareByDescending<Candidate> { it.score }.thenByDescending { it.year ?: 0 })
        val best = ranked.firstOrNull() ?: run {
            screen = Screen.Search(returnTo = remoteReturnTarget(), initialQuery = title)
            return RemoteResult(false, "Einen Film „$title“ habe ich nicht gefunden. Die Suche ist auf dem Fernseher offen.")
        }
        val label = best.label + (best.year?.let { " ($it)" } ?: "")
        val resumeMs: Long
        when {
            best.emby != null -> {
                val item = best.emby
                val url = embyRepository.buildVideoStreamUrl(item.id) ?: return RemoteResult(false, "Emby ist nicht erreichbar.")
                resumeMs = item.resumeIfUnfinished()
                screen = Screen.Player(
                    streamUrl = url,
                    target = WatchTarget(
                        contentKey = "emby_video_${item.id}",
                        sourceType = "EMBY_VIDEO",
                        title = item.name,
                        imageUrl = if (item.hasImage) embyRepository.buildImageUrl(item.id) else null,
                        resumeStreamUrl = url,
                        backdropUrl = embyRepository.buildBackdropUrl(item.id),
                    ),
                    resumePositionMs = resumeMs,
                    returnTo = Screen.EmbyMovieDetail(item, returnTo = Screen.MyMedia),
                )
            }
            best.vod != null -> {
                // Angefangen? Dann in derselben Fassung weiter.
                val versions = repository.filmVersions(best.vod).items
                val started = watchHistoryRepository.startedVersion(versions.map { it.streamId })
                val item = versions.firstOrNull { vodWatchKey(it.streamId) == started?.contentKey } ?: best.vod
                val url = repository.buildVodStreamUrl(item.streamId, item.containerExtension)
                    ?: return RemoteResult(false, "StreamHub ist beim Anbieter nicht angemeldet.")
                resumeMs = started?.positionMs ?: 0L
                screen = Screen.Player(
                    streamUrl = url,
                    target = WatchTarget(
                        contentKey = "vod_${item.streamId}",
                        sourceType = "VOD",
                        title = item.name,
                        imageUrl = item.streamIcon,
                        resumeStreamUrl = url,
                    ),
                    resumePositionMs = resumeMs,
                    returnTo = Screen.VodDetail(item),
                )
            }
            else -> return RemoteResult(false, "Einen Film „$title“ habe ich nicht gefunden.")
        }
        // Ein zweiter, fast so gut passender Titel (Remake, anderer Teil einer Reihe) - kurz erwähnen,
        // dann kann man ihn beim nächsten Mal genauer verlangen.
        val other = ranked.drop(1).firstOrNull {
            it.score >= best.score - ALTERNATIVE_SCORE_GAP && (it.label != best.label || it.year != best.year)
        }
        return RemoteResult(
            true,
            buildString {
                append("Ich spiele ").append(label)
                if (resumeMs > 60_000) append(", weiter ab Minute ").append(resumeMs / 60_000)
                append('.')
                if (other != null) append(" Es gibt auch ").append(other.label).append(other.year?.let { " ($it)" } ?: "").append('.')
            },
        )
    }

    suspend fun remotePlaySeries(title: String, season: Int?, episode: Int?): RemoteResult {
        ensureEmby()
        class Candidate(val label: String, val score: Int, val emby: EmbyItem? = null, val xtream: SeriesEntity? = null)
        val emby = searchLoosely(title, { embyRepository.search(it, "Series") }) { it.id }
            .map { Candidate(it.name, TitleMatch.score(title, it.name) + EMBY_BONUS, emby = it) }
        val xtream = searchLoosely(title, { repository.searchSeries(it) }) { it.seriesId }
            .map { Candidate(spokenTitle(it.name), TitleMatch.score(title, it.name), xtream = it) }
        val best = (emby + xtream).filter { it.score >= MIN_TITLE_SCORE }.maxByOrNull { it.score } ?: run {
            screen = Screen.Search(returnTo = remoteReturnTarget(), initialQuery = title)
            return RemoteResult(false, "Eine Serie „$title“ habe ich nicht gefunden. Die Suche ist auf dem Fernseher offen.")
        }

        // Welche Folge: die genannte, sonst die erste ungesehene nach der zuletzt gesehenen (eine
        // angefangene läuft dort weiter, wo sie stand). Sonderfolgen (Staffel 0) nur auf Nachfrage.
        fun <E> pick(episodes: List<E>, seasonOf: (E) -> Int, numberOf: (E) -> Int, finished: (E) -> Boolean, started: (E) -> Boolean): Pair<E?, String?> {
            if (season != null && episode != null) {
                return episodes.firstOrNull { seasonOf(it) == season && numberOf(it) == episode } to "Staffel $season, Folge $episode gibt es nicht."
            }
            val regular = episodes.filter { seasonOf(it) > 0 }.ifEmpty { episodes }
            if (season != null) {
                val inSeason = regular.filter { seasonOf(it) == season }
                return (inSeason.firstOrNull { !finished(it) } ?: inSeason.firstOrNull()) to "Staffel $season gibt es nicht."
            }
            val lastFinished = regular.indexOfLast { finished(it) }
            val next = regular.drop(lastFinished + 1).firstOrNull { !finished(it) }
                ?: regular.firstOrNull { started(it) && !finished(it) }
            return (next ?: regular.firstOrNull()) to null
        }

        return when {
            best.emby != null -> {
                val series = best.emby
                val episodes = embyRepository.fetchEpisodes(series.id).filterNot { isEmbyContainer(it) }
                if (episodes.isEmpty()) return RemoteResult(false, "Zu ${series.name} finde ich keine Folgen.")
                val (target, missing) = pick(
                    episodes,
                    seasonOf = { it.seasonNumber ?: 1 },
                    numberOf = { it.episodeNumber ?: 0 },
                    finished = { it.played },
                    started = { it.resumePositionMs > 0 },
                )
                if (target == null) return RemoteResult(false, "${series.name}: ${missing ?: "keine passende Folge"}")
                val backdrop = embyRepository.buildBackdropUrl(series.id)
                val queue = episodes.mapNotNull { ep ->
                    embyRepository.buildVideoStreamUrl(ep.id)?.let { url ->
                        QueueItem(
                            streamUrl = url,
                            target = WatchTarget(
                                contentKey = "emby_video_${ep.id}",
                                sourceType = "EMBY_VIDEO",
                                title = series.name,
                                imageUrl = if (ep.hasImage) embyRepository.buildImageUrl(ep.id) else null,
                                resumeStreamUrl = url,
                                backdropUrl = backdrop,
                                subtitle = embyEpisodeSubtitle(ep),
                            ),
                        )
                    }
                }
                val index = queue.indexOfFirst { it.target.contentKey == "emby_video_${target.id}" }
                val item = queue.getOrNull(index) ?: return RemoteResult(false, "Emby ist nicht erreichbar.")
                val resumeMs = target.resumeIfUnfinished()
                screen = Screen.Player(
                    streamUrl = item.streamUrl,
                    target = item.target,
                    resumePositionMs = resumeMs,
                    returnTo = Screen.EmbySeriesDetail(series, returnTo = Screen.MyMedia),
                    queue = queue,
                    queueIndex = index,
                )
                RemoteResult(true, spokenEpisode(series.name, target.seasonNumber, target.episodeNumber, target.name, resumeMs))
            }
            best.xtream != null -> {
                // In der Fassung, die hier zuletzt lief.
                val series = seriesUpdates.chosenVersion(repository.seriesVersions(best.xtream).items) ?: best.xtream
                val detail = repository.fetchSeriesDetail(series.seriesId)
                    ?: return RemoteResult(false, "Die Folgen von ${spokenTitle(series.name)} kann ich gerade nicht laden.")
                val episodes = detail.episodesBySeason.toSortedMap().values.flatMap { season -> season.sortedBy { it.episodeNum } }
                if (episodes.isEmpty()) return RemoteResult(false, "Zu ${spokenTitle(series.name)} finde ich keine Folgen.")
                val queue = episodeQueue(series, detail)
                val states = watchHistoryRepository.states(queue.map { it.target })
                val history = episodes.associateWith { states["episode_${it.episodeId}"] }
                val (target, missing) = pick(
                    episodes,
                    seasonOf = { it.season },
                    numberOf = { it.episodeNum },
                    finished = { ep -> history[ep]?.let { it.durationMs > 0 && it.positionMs >= it.durationMs * 0.95 } == true },
                    started = { ep -> (history[ep]?.positionMs ?: 0L) > 0 },
                )
                if (target == null) return RemoteResult(false, "${spokenTitle(series.name)}: ${missing ?: "keine passende Folge"}")
                val index = queue.indexOfFirst { it.target.contentKey == "episode_${target.episodeId}" }
                val item = queue.getOrNull(index) ?: return RemoteResult(false, "StreamHub ist beim Anbieter nicht angemeldet.")
                val resumeMs = watchHistoryRepository.resumePosition(item.target)
                screen = Screen.Player(
                    streamUrl = item.streamUrl,
                    target = item.target,
                    resumePositionMs = resumeMs,
                    returnTo = Screen.SeriesDetail(series),
                    queue = queue,
                    queueIndex = index,
                )
                RemoteResult(
                    true,
                    spokenEpisode(spokenTitle(series.name), target.season, target.episodeNum, cleanEpisodeTitle(series.name, target.title), resumeMs),
                )
            }
            else -> RemoteResult(false, "Eine Serie „$title“ habe ich nicht gefunden.")
        }
    }

    suspend fun handleRemote(command: RemoteCommand): RemoteResult = when (command) {
        is RemoteCommand.PlayChannel -> remotePlayChannel(command.streamId, command.name)
        is RemoteCommand.Zap -> {
            val inLivePlayer = (screen as? Screen.Player)?.target?.liveStreamId() != null
            when {
                inLivePlayer && command.direction == ZapDirection.NEXT -> askPlayer(PlayerRemoteAction.Zap(1))
                inLivePlayer && command.direction == ZapDirection.PREVIOUS -> askPlayer(PlayerRemoteAction.Zap(-1))
                inLivePlayer -> askPlayer(PlayerRemoteAction.PreviousChannel)
                // Kein Sender im Bild: "zurück zum letzten Sender" startet den zuletzt gesehenen.
                command.direction == ZapDirection.LAST ->
                    (currentLiveChannel ?: watchHistoryRepository.getLastChannel()?.contentKey?.removePrefix("live_")?.toIntOrNull()?.let { repository.channel(it) })
                        ?.let { remotePlayChannel(it.streamId, null) }
                        ?: RemoteResult(false, "Ich weiß nicht, welcher Sender zuletzt lief.")
                else -> RemoteResult(false, "Gerade läuft kein Sender.")
            }
        }
        is RemoteCommand.Playback -> when (command.action) {
            PlaybackAction.STOP -> ((screen as? Screen.Player) ?: miniPlayer)?.let { player ->
                if (screen === player) screen = playerBackTarget(player)
                miniPlayer = null
                RemoteResult(true, "Wiedergabe beendet.")
            } ?: RemoteResult(true, "Es läuft nichts.")
            PlaybackAction.PAUSE -> askPlayer(PlayerRemoteAction.Pause)
            PlaybackAction.RESUME -> askPlayer(PlayerRemoteAction.Resume)
            PlaybackAction.TOGGLE -> askPlayer(PlayerRemoteAction.Toggle)
            PlaybackAction.FROM_START -> askPlayer(PlayerRemoteAction.FromStart)
            PlaybackAction.LIVE -> askPlayer(PlayerRemoteAction.Live)
            PlaybackAction.NEXT_EPISODE -> askPlayer(PlayerRemoteAction.NextEpisode)
        }
        is RemoteCommand.Seek -> askPlayer(PlayerRemoteAction.SeekBy(command.seconds * 1000L))
        is RemoteCommand.Open -> {
            screen = when (command.target) {
                OpenTarget.HOME -> Screen.Home
                OpenTarget.LIVE_TV -> Screen.LiveTv
                OpenTarget.GUIDE -> {
                    val favorites = repository.favoriteChannelGroups()
                    if (favorites.isEmpty()) {
                        Screen.LiveTv
                    } else {
                        Screen.EpgGuide(FAVORITES_CATEGORY_ID, favorites.map { it.best.copy(name = it.label) })
                    }
                }
                OpenTarget.MOVIES -> Screen.Vod
                OpenTarget.SERIES -> Screen.SeriesList
                OpenTarget.MY_MEDIA -> Screen.MyMedia
                OpenTarget.SEARCH -> Screen.Search(returnTo = remoteReturnTarget())
                OpenTarget.SETTINGS -> Screen.Settings.also { settingsSpot = null }
            }
            RemoteResult(true, "Ich zeige ${command.target.label}.")
        }
        is RemoteCommand.Search -> {
            screen = Screen.Search(returnTo = remoteReturnTarget(), initialQuery = command.text)
            RemoteResult(true, "Ich suche nach „${command.text}“.")
        }
        is RemoteCommand.Resume -> remoteResume(command.contentKey)
        is RemoteCommand.PlayMovie -> remotePlayMovie(command.title, command.year)
        is RemoteCommand.PlaySeries -> remotePlaySeries(command.title, command.season, command.episode)
        is RemoteCommand.Remind -> {
            val channelName = command.channelName.ifBlank {
                repository.channel(command.streamId)?.let { spokenChannelName(it.name) }.orEmpty()
            }
            reminderDao.upsert(
                ReminderEntity(
                    ReminderEntity.keyOf(command.streamId, command.startMillis),
                    command.streamId,
                    channelName,
                    command.title,
                    command.startMillis,
                ),
            )
            val time = SimpleDateFormat("HH:mm", Locale.GERMANY).format(Date(command.startMillis))
            RemoteResult(true, "Ich erinnere um $time an ${command.title}" + (if (channelName.isNotEmpty()) " auf $channelName." else "."))
        }
        is RemoteCommand.Ping -> {
            remoteControl.pollQueue()
            RemoteResult(true, "Status gemeldet.")
        }
        is RemoteCommand.HandOff -> {
            val player = (screen as? Screen.Player) ?: miniPlayer
            if (player != null && System.currentTimeMillis() - command.sentAt < RemoteControl.HANDOFF_MAX_AGE_MS) {
                EventLog.log("uebergabe", "„${player.target.title}“ an ${command.toRoom} abgegeben")
                if (screen === player) screen = playerBackTarget(player)
                miniPlayer = null
                infoMessage = "Läuft jetzt ${RemoteControl.inRoom(command.toRoom)}" to
                    "„${player.target.title}“ läuft dort weiter."
                // Der Player schreibt seinen letzten Stand beim Verlassen - danach abgleichen, damit
                // das andere Gerät an derselben Stelle weitermacht.
                coroutineScope.launch {
                    delay(HANDOFF_SYNC_DELAY_MS)
                    runCatching { syncRepository.syncNow() }
                }
                RemoteResult(true, "Wiedergabe abgegeben.")
            } else {
                RemoteResult(true, "Hier lief nichts.")
            }
        }
        is RemoteCommand.Invalid -> RemoteResult(false, command.reason)
    }

    // Befehle nacheinander abarbeiten. Beim Kaltstart per Sprachbefehl erst, wenn die App beim
    // Anbieter angemeldet ist und ihre Startansicht gewählt hat.
    LaunchedEffect(Unit) {
        while (true) {
            val command = remoteControl.next()
            val ready = withTimeoutOrNull(REMOTE_READY_TIMEOUT_MS) {
                // Fortsetzen geht auch ganz ohne Anbieter - mit Titeln vom Medienserver.
                fun connected() = repository.isBound || command is RemoteCommand.Resume && storedSources?.iptv == false
                while (!connected() || screen is Screen.Setup) delay(100)
            } != null
            val result = if (!ready) {
                RemoteResult(false, "StreamHub ist auf diesem Gerät noch nicht eingerichtet.")
            } else {
                try {
                    handleRemote(command)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    RemoteResult(false, "Das hat nicht geklappt: ${e.message ?: e.javaClass.simpleName}")
                }
            }
            remoteControl.reply(command.id, result)
        }
    }

    // Status für "Was läuft gerade?" - bei jedem Wechsel der Ansicht.
    LaunchedEffect(screen, miniPlayer) {
        val current = screen
        val playback = ((current as? Screen.Player) ?: miniPlayer)?.let { player ->
            val streamId = player.target.liveStreamId()
            RemotePlayback(
                kind = player.target.sourceType,
                title = player.target.title,
                subtitle = player.target.subtitle,
                contentKey = player.target.contentKey,
                streamId = streamId,
                epgChannelId = streamId?.let { repository.channel(it)?.epgChannelId },
                program = streamId?.let { repository.fetchNowPlaying(it) },
            )
        }
        remoteControl.updateView(remoteViewName(current), playback)
    }

    updateOffer?.let { offer ->
        UpdateDialog(
            update = offer,
            installedVersion = appUpdater.installedVersionName(),
            onInstall = { installUpdate() },
            onDismiss = { updateOffer = null },
        )
    }
    if (updatePermissionNeeded) {
        ContextMenu(
            title = "StreamHub darf noch keine Updates installieren",
            subtitle = "Einmalig erlauben, dann noch einmal aktualisieren",
            actions = listOf(
                MenuAction("Erlauben", R.drawable.ic_settings) { appUpdater.openInstallPermissionSettings() },
                MenuAction("Abbrechen", R.drawable.ic_close) {},
            ),
            onDismiss = { updatePermissionNeeded = false },
        )
    }
    infoMessage?.let { (title, text) ->
        ContextMenu(
            title = title,
            subtitle = text,
            actions = listOf(MenuAction("OK", R.drawable.ic_check) {}),
            onDismiss = { infoMessage = null },
        )
    }

    connectionPrompt?.let { prompt ->
        fun cancel() {
            if (screen === prompt.player) screen = playerBackTarget(prompt.player)
        }
        // Läuft dort live über Dispatcharr: denselben Sender (in derselben Qualität) hier dazuschalten.
        val join = prompt.other.takeIf { it.canJoin }?.let { other ->
            MenuAction("Mitschauen: ${other.title}", R.drawable.ic_tv) {
                prompt.answered = true
                coroutineScope.launch {
                    val joined = takeOverPlayer(other)?.copy(returnTo = prompt.player.returnTo)
                    if (joined == null) {
                        infoMessage = "Mitschauen hat nicht geklappt" to "„${other.title}“ ist auf diesem Gerät nicht zu finden."
                        cancel()
                    } else if (screen === prompt.player) {
                        screen = joined
                    }
                }
            }
        }
        // Mehrere Geräte können sich denselben Sender teilen - genannt und beendet werden dann alle, sonst hielte
        // das nächste die Leitung weiter fest.
        val where = prompt.others.map { it.whereText }.distinct().joinToString(" und ")
        ContextMenu(
            title = "${where.replaceFirstChar { it.uppercase() }} läuft gerade „${prompt.other.title}“",
            subtitle = if (join != null) {
                "Nur eine Verbindung – denselben Sender sehen alle."
            } else {
                "Der Anbieter erlaubt nur eine Verbindung."
            },
            actions = listOfNotNull(
                join,
                MenuAction("Dort beenden, hier abspielen", R.drawable.ic_play) {
                    prompt.answered = true
                    coroutineScope.launch {
                        handOffWaiting = prompt.others.map { it.roomLabel }.distinct().joinToString(" und ")
                        prompt.others.forEach { remoteControl.handOff(it.room) }
                        prompt.others.forEach { remoteControl.awaitIdle(it.room) }
                        handOffWaiting = null
                        if (screen === prompt.player) {
                            clearedAccount = accountOf(prompt.player)
                            clearedUrl = prompt.player.streamUrl
                        }
                    }
                },
                MenuAction("Abbrechen", R.drawable.ic_close) {
                    prompt.answered = true
                    cancel()
                },
            ),
            // Zurück zählt wie Abbrechen. Ein Eintrag ruft erst onDismiss und dann seine Aktion -
            // deshalb einen Moment warten, ob noch eine Antwort kommt.
            onDismiss = {
                connectionPrompt = null
                coroutineScope.launch {
                    yield()
                    if (!prompt.answered) cancel()
                }
            },
        )
    }

    updateMessage?.let { (title, text) ->
        ContextMenu(
            title = title,
            subtitle = text,
            actions = listOf(MenuAction("OK", R.drawable.ic_check) {}),
            onDismiss = { updateMessage = null },
        )
    }

    dueReminder?.let { reminder ->
        ContextMenu(
            title = "Gleich: ${reminder.title}",
            subtitle = "${reminder.channelName} · ${SimpleDateFormat("HH:mm", Locale.GERMANY).format(Date(reminder.startMillis))}",
            actions = listOf(
                MenuAction("Umschalten", R.drawable.ic_play) {
                    coroutineScope.launch {
                        val channel = repository.channel(reminder.streamId) ?: return@launch
                        repository.buildStreamUrl(channel.streamId)?.let { url ->
                            val from = screen
                            screen = Screen.Player(
                                streamUrl = url,
                                target = liveWatchTarget(channel, url),
                                resumePositionMs = 0L,
                                // Aus dem Player heraus zurück dorthin, wo der hingeführt hätte.
                                returnTo = if (from is Screen.Player) from.returnTo else from,
                            )
                        }
                    }
                },
                MenuAction("Schließen", R.drawable.ic_close) {},
            ),
            onDismiss = { dueReminder = null },
        )
    }

    // key(streamUrl): beim Zappen wechselt nur der Inhalt von Screen.Player - ohne key bliebe
    // der per remember gehaltene ExoPlayer auf dem alten Sender stehen. So wird der alte
    // Player sauber entsorgt (inkl. Verlaufsmeldung für SEINEN Sender) und ein neuer gebaut.
    // audioRestarts und passthroughRestored gehören mit in den key: derselbe Stream, aber ein frischer Player.
    @Composable
    fun PlayerHost(current: Screen.Player, mini: Boolean) {
        // Ausweichen und Tonneustart passieren auch im Mini-Player - dann bleibt er klein.
        fun show(player: Screen.Player) {
            if (mini) miniPlayer = player else screen = player
        }
        // Diese Variante spielte zuletzt nicht: gleich die nehmen, bei der man sonst erst nach ein paar Sekunden
        // ohne Bild landet. Steht hier und nicht an den Startstellen, damit es für jeden Weg zum Sender gilt.
        val brokenId = current.target.liveStreamId()?.takeIf { !current.tryAnyway && brokenVariants.isBroken(it) }
        // Zeitversetzt/Archiv bleibt bei "einmal je Sitzung": dort folgt Stück auf Stück, jede Prüfung
        // wäre ein schwarzer Moment zwischen zwei Fenstern.
        val needsProviderCheck = current.target.sourceType in RemoteControl.PROVIDER_KINDS && (
            clearedAccount.let { cleared ->
                // Anderer Anbieter als bisher: eine andere Verbindung, also auch dort nachsehen.
                cleared == null || accountOf(current).let { it.isNotEmpty() && cleared.isNotEmpty() && it != cleared }
            } ||
                (current.target.sourceType == "LIVE_CHANNEL" && DispatcharrLive.isActive && clearedUrl != current.streamUrl)
            )
        if (brokenId != null) {
            Box(modifier = Modifier.fillMaxSize().background(Color.Black))
            LaunchedEffect(current) {
                val group = repository.zapGroupsFor(brokenId, current.zapFavorites).firstOrNull { it.contains(brokenId) }
                val broken = group?.variants?.firstOrNull { it.streamId == brokenId }
                val next = group?.variants?.firstOrNull { !brokenVariants.isBroken(it.streamId) }
                val url = next?.let { repository.buildStreamUrl(it.streamId) }
                if (broken == null || next == null || url == null) {
                    show(current.copy(tryAnyway = true))
                } else {
                    EventLog.log("wiedergabe", "${group.labelOf(broken)} von „${group.displayName}“ ging zuletzt nicht, nehme gleich ${group.labelOf(next)}")
                    show(current.copy(streamUrl = url, target = liveWatchTarget(next, url)))
                }
            }
        } else if (needsProviderCheck) {
            Box(modifier = Modifier.fillMaxSize().background(Color.Black)) {
                LoadingSpinner(modifier = Modifier.align(Alignment.Center), size = 56.dp)
            }
            LaunchedEffect(current) {
                // Wer über Dispatcharr dieselbe Quelle spielt, die hier starten soll, stört nicht - mitschauen.
                val ownStreamId = current.target.liveStreamId().takeIf { current.target.sourceType == "LIVE_CHANNEL" }
                val ownAccount = accountOf(current).ifEmpty { null }
                val busy = remoteControl.othersPlaying().filter { it.usesAccount(ownAccount) && !it.sharesChannelWith(ownStreamId) }
                if (busy.isEmpty()) {
                    clearedAccount = ownAccount.orEmpty()
                    clearedUrl = current.streamUrl
                } else {
                    connectionPrompt = ConnectionPrompt(current, busy)
                }
            }
        } else key(current.streamUrl, current.audioRestarts, current.passthroughRestored) {
            val liveStreamId = current.target.liveStreamId()
            // Ein Sender - live, zeitversetzt oder aus dem Archiv.
            val isChannel = current.target.sourceType.startsWith("LIVE_")
            val favoriteIds by repository.observeFavoriteIds().collectAsState(initial = emptyList())
            // Favorit gilt für den Sender als Ganzes: alle Qualitätsvarianten des laufenden Senders.
            val variantIds by produceState(initialValue = listOfNotNull(liveStreamId), liveStreamId) {
                if (liveStreamId != null) {
                    repository.zapGroupsFor(liveStreamId, current.zapFavorites)
                        .firstOrNull { it.contains(liveStreamId) }
                        ?.let { group -> value = group.variants.map { it.streamId } }
                }
            }
            // Catch-up: nur Sender mit Archiv bekommen den Archiv-Knopf - eigenes Archiv oder das
            // desselben Senders aus einer anderen Kategorie (bei Favoriten meist die HEVC-Variante).
            // first = der laufende Sender (Anzeige, Verlauf), second = die Archivquelle (Abruf). Die
            // Sendungen selbst werden erst beim Öffnen des Menüs geholt.
            LaunchedEffect(liveStreamId) {
                val channel = liveStreamId?.let { repository.channel(it) } ?: return@LaunchedEffect
                val before = currentLiveChannel
                if (before != null && ChannelGrouping.groupKey(before) != ChannelGrouping.groupKey(channel)) {
                    previousLiveChannel = before
                }
                currentLiveChannel = channel
            }
            val archiveSource by produceState<Pair<LiveChannelEntity, LiveChannelEntity>?>(initialValue = null, liveStreamId) {
                value = liveStreamId?.let { repository.channel(it) }
                    ?.let { live -> repository.archiveSourceFor(live)?.let { source -> live to source } }
            }
            // Rückmeldungen, die erst nach dem Start entstehen (Archiv-Info, vorheriger Sender), immer
            // an derselben Stelle anlegen - nie bedingt im Aufruf. Ein Lambda, das erst mit "?.let"
            // dazukommt, verschob die innere Struktur der Komposition um eine Stelle; Compose baute
            // daraufhin den ganzen Player neu: bei JEDEM Senderwechsel ein zweiter Player und eine
            // zweite Verbindung zum Anbieter ~0,4 s nach der ersten, beim Umschalten der
            // Bildwiederholrate sogar mitten in die HDMI-Neusynchronisation (9,7 s bis zum Bild).
            val onTimeshift: ((Long, NowPlayingInfo?) -> Boolean)? = remember(archiveSource, current) {
                archiveSource?.let { (live, source) ->
                    { at: Long, program: NowPlayingInfo? -> startTimeshift(live, source, at, program?.title, current.returnTo) }
                }
            }
            val archiveProvider: (suspend () -> List<NowPlayingInfo>)? = remember(archiveSource) {
                archiveSource?.let { (_, source) -> suspend { repository.fetchArchivePrograms(source.streamId, source.archiveDays) } }
            }
            val onPlayArchive: ((NowPlayingInfo) -> Unit)? = remember(archiveSource, current) {
                archiveSource?.let { (channel, source) ->
                    { program: NowPlayingInfo ->
                        repository.buildTimeshiftUrl(source.streamId, program.startMillis, program.endMillis)
                            ?.let { url ->
                                screen = Screen.Player(
                                    streamUrl = url,
                                    target = archiveWatchTarget(channel, program, url),
                                    resumePositionMs = 0L,
                                    returnTo = current.returnTo,
                                )
                            }
                    }
                }
            }
            val onPreviousChannel: (() -> Unit)? = remember(previousLiveChannel, current) {
                previousLiveChannel?.takeIf { liveStreamId != null }?.let { previous ->
                    {
                        repository.buildStreamUrl(previous.streamId)?.let { url ->
                            screen = Screen.Player(
                                streamUrl = url,
                                target = liveWatchTarget(previous, url),
                                resumePositionMs = 0L,
                                returnTo = current.returnTo,
                                zapFavorites = current.zapFavorites,
                            )
                        }
                    }
                }
            }
            var pictureFormat by remember(current.target.contentKey) { mutableStateOf(pictureFormats.get(current.target)) }
            val introProvider: (suspend () -> IntroSpan?)? = remember(current.target) {
                current.target.embyItemId()?.takeIf { current.target.sourceType == "EMBY_VIDEO" }?.let { itemId ->
                    suspend {
                        // Direkt nach dem App-Start aus "Weiterschauen" fehlt die Anmeldung am Medienserver evtl. noch.
                        ensureEmby()
                        embyRepository.introOf(itemId)
                    }
                }
            }
            PlayerScreen(
                isFavorite = liveStreamId?.let { variantIds.any { it in favoriteIds } },
                onToggleFavorite = liveStreamId?.let {
                    { coroutineScope.launch { repository.toggleFavorite(variantIds) } }
                },
                // Emby führt den Stand serverseitig - so stimmen "Weiterschauen" und Gesehen-Haken
                // auch in Kodi und der Emby-App. coroutineScope gehört AppRoot und überlebt den
                // Player, die Stopp-Meldung aus dessen onDispose geht deshalb noch raus.
                onSessionEvent = current.target.embyItemId()?.let { itemId ->
                    { event, positionMs, isPaused ->
                        coroutineScope.launch {
                            when (event) {
                                PlayerSessionEvent.Started -> embyRepository.reportPlaybackStart(itemId, positionMs)
                                PlayerSessionEvent.Progress -> embyRepository.reportPlaybackProgress(itemId, positionMs, isPaused)
                                PlayerSessionEvent.Stopped -> embyRepository.reportPlaybackStopped(itemId, positionMs)
                            }
                        }
                    }
                },
                streamUrl = current.streamUrl,
                resumePositionMs = current.resumePositionMs,
                target = current.target,
                nextUpLabel = current.queue.getOrNull(current.queueIndex + 1)?.let { it.target.subtitle ?: it.target.title },
                onEnded = current.endedTarget?.let { next -> { screen = next } },
                transientAudioFocus = current.transientAudioFocus,
                onPlayNext = current.queue.getOrNull(current.queueIndex + 1)?.let { next ->
                    {
                        screen = current.copy(
                            streamUrl = next.streamUrl,
                            target = next.target,
                            resumePositionMs = 0L,
                            queueIndex = current.queueIndex + 1,
                        )
                    }
                },
                nowPlayingProvider = current.target.liveStreamId()?.let { streamId ->
                    { repository.fetchNowPlaying(streamId) }
                },
                channelGroupsProvider = liveStreamId?.let { streamId ->
                    { repository.zapGroupsFor(streamId, current.zapFavorites) }
                },
                panelCategoryId = if (current.zapFavorites) FAVORITES_CATEGORY_ID else currentLiveChannel?.categoryId,
                panelCategoriesProvider = {
                    val favorites = if (repository.hasFavorites()) listOf(FAVORITES_CATEGORY_ID to "★ Favoriten") else emptyList()
                    favorites + repository.visibleLiveCategories().map { it.categoryId to it.categoryName }
                },
                panelGroupsProvider = { categoryId ->
                    if (categoryId == FAVORITES_CATEGORY_ID) repository.favoriteChannelGroups() else repository.channelGroupsInCategory(categoryId)
                },
                nowProgramsProvider = { groups ->
                    repository.programsAt(groups, System.currentTimeMillis()).associate { it.channel.streamId to it.program }
                },
                upcomingProvider = { streamId -> repository.fetchEpgPrograms(streamId, limit = 2) },
                onPickChannel = { channel, categoryId ->
                    repository.buildStreamUrl(channel.streamId)?.let { url ->
                        screen = Screen.Player(
                            streamUrl = url,
                            target = liveWatchTarget(channel, url),
                            resumePositionMs = 0L,
                            returnTo = current.returnTo,
                            zapFavorites = categoryId == FAVORITES_CATEGORY_ID,
                        )
                    }
                },
                failedVariantIds = current.failedVariantIds,
                roughVariantIds = current.roughVariantIds,
                variantPinned = current.variantPinned,
                matchAlternatives = current.matchAlternatives,
                notice = current.notice,
                archiveSourcesProvider = { channels -> repository.archiveSourcesFor(channels) },
                onTimeshift = onTimeshift,
                onTimeshiftEnded = current.target.timeshiftStreamId()?.let { { reached -> continueTimeshift(current, reached) } },
                onBackToLive = current.target.timeshiftStreamId()?.let { streamId ->
                    { notice -> goLive(streamId, current.returnTo, notice) }
                },
                archiveProvider = archiveProvider,
                // Archiv-Sendung = eigene Wiedergabe, kein Live-Stream: spulbar, mit Fortsetzen-Punkt.
                onPlayArchive = onPlayArchive,
                // Von Hand gewählt = neuer Standard für diesen Sender. Erst merken, dann umschalten:
                // der neue Player lädt seine Senderliste sofort und soll die Wahl schon sehen.
                onSelectVariant = { channel ->
                    repository.buildStreamUrl(channel.streamId)?.let { url ->
                        coroutineScope.launch {
                            repository.rememberVariant(channel)
                            brokenVariants.clear(channel.streamId)
                            val target = liveWatchTarget(channel, url)
                            pictureFormats.keepFor(target)
                            screen = current.copy(
                                streamUrl = url,
                                target = target,
                                resumePositionMs = 0L,
                                failedVariantIds = emptySet(),
                                unclearVariantIds = emptySet(),
                                roughVariantIds = emptySet(),
                                variantPinned = true,
                                notice = null,
                            )
                        }
                    }
                },
                // Automatisches Ausweichen ändert den Standard NICHT - morgen kann die beste Variante
                // wieder laufen (bis dahin merkt es sich BrokenVariants).
                onFailover = { next, notice, trouble ->
                    repository.buildStreamUrl(next.streamId)?.let { url ->
                        val target = liveWatchTarget(next, url)
                        pictureFormats.keepFor(target)
                        show(
                            current.copy(
                                streamUrl = url,
                                target = target,
                                resumePositionMs = 0L,
                                failedVariantIds = if (trouble == VariantTrouble.ROUGH) current.failedVariantIds else current.failedVariantIds + listOfNotNull(liveStreamId),
                                unclearVariantIds = if (trouble == VariantTrouble.UNCLEAR) current.unclearVariantIds + listOfNotNull(liveStreamId) else current.unclearVariantIds,
                                roughVariantIds = if (trouble == VariantTrouble.ROUGH) current.roughVariantIds + listOfNotNull(liveStreamId) else current.roughVariantIds,
                                tryAnyway = true,
                                variantPinned = false,
                                notice = notice,
                            ),
                        )
                    }
                },
                onVariantRuns = liveStreamId?.let { streamId ->
                    { afterGivingUp ->
                        brokenVariants.clear(streamId)
                        // Diese läuft, also stimmt die Leitung: Die anderen waren wirklich kaputt.
                        if (!afterGivingUp) brokenVariants.mark(blamedVariants(current.failedVariantIds, current.unclearVariantIds))
                    }
                },
                knownBroken = brokenVariants::isBroken,
                previousChannelName = previousLiveChannel?.let { ChannelGrouping.baseName(it.name) },
                onPreviousChannel = onPreviousChannel,
                onZap = { channel ->
                    repository.buildStreamUrl(channel.streamId)?.let { url ->
                        screen = Screen.Player(
                            streamUrl = url,
                            target = liveWatchTarget(channel, url),
                            resumePositionMs = 0L,
                            returnTo = current.returnTo,
                            zapFavorites = current.zapFavorites,
                        )
                    }
                },
                remoteRequests = playerRemote,
                mini = mini,
                sleep = SleepControl(sleepTimer, sleepSecondsLeft, onSet = { sleepTimer = it }, onItemEnded = ::stopForSleep),
                introProvider = introProvider,
                onSubtitleLook = { look -> coroutineScope.launch { appSettingsStore.setSubtitleLook(look) } },
                pictureFormat = pictureFormat,
                onPictureFormat = { format ->
                    pictureFormat = format
                    pictureFormats.put(current.target, format)
                },
                refusedHz = refusedHz.takeIf { appSettings.matchFrameRate },
                onFrameRate = { fps ->
                    frameRates.put(current.target, fps)
                    if (appSettings.matchFrameRate) displayModes.matchVideo(fps, isChannel)
                },
                // Bildrate schon bekannt (dieser Sender/Film lief hier schon einmal): gleich umschalten
                // und erst verbinden, wenn HDMI wieder steht - ExoPlayer liest die Fähigkeiten des
                // Tonausgangs erst beim Vorbereiten und bekommt so nicht die Lücke ("nur PCM") zu sehen.
                beforeConnect = {
                    // Emby kennt die Bildrate schon vor dem ersten Ansehen - sonst würde beim ersten
                    // Start eines Films mitten im Bild umgeschaltet (und bei Dolby-Ton der Player neu
                    // gebaut). Höchstens 2,5 s warten; ohne Antwort wie bisher erst messen.
                    val known = frameRates.get(current.target)
                        ?: current.target.embyItemId()
                            ?.takeIf { current.target.sourceType == "EMBY_VIDEO" && appSettings.matchFrameRate }
                            ?.let { itemId -> withTimeoutOrNull(EMBY_FPS_TIMEOUT_MS) { embyRepository.videoFrameRate(itemId) } }
                            ?.also { fps ->
                                EventLog.log("umschalten", "Bildrate von Emby: $fps fps für „${current.target.title}“ - umschalten vor dem Start")
                                frameRates.put(current.target, fps)
                            }
                    if (appSettings.matchFrameRate) {
                        if (known != null) displayModes.matchVideo(known, isChannel) else if (!isChannel) displayModes.expectFilm()
                    }
                    // Auch die Umschaltung von eben abwarten: StreamHub gerade geöffnet oder aus einem Kinofilm zurück.
                    delay(DisplayModeSwitcher.remainingOf(HDMI_SETTLE_MS))
                },
                // Ton weggebrochen (meist HDMI nach dem Umschalten der Bildwiederholrate): warten, bis
                // der Ausgang wieder da ist, dann ein frischer Player an derselben Stelle - live am
                // Live-Rand. Der Fernseher steht dann schon richtig, es wird nicht noch einmal umgeschaltet.
                onAudioOutputLost = AUDIO_RESTART_DELAYS_MS.getOrNull(current.audioRestarts)?.let { wait ->
                    { positionMs ->
                        EventLog.log("ton", "Tonausgang weg bei „${current.target.title}“ - neuer Player in ${wait} ms (Versuch ${current.audioRestarts + 1})")
                        coroutineScope.launch {
                            delay(wait)
                            // Inzwischen zurück, gezappt oder Sprachbefehl: nichts mehr anfassen.
                            if (screen === current || miniPlayer === current) {
                                show(
                                    current.copy(
                                        resumePositionMs = if (current.target.sourceType == "LIVE_CHANNEL") 0L else positionMs,
                                        audioRestarts = current.audioRestarts + 1,
                                    ),
                                )
                            }
                        }
                    }
                },
                // Dekodiert, obwohl HDMI das Format wieder nimmt (Rückfall nach der Bildraten-Umschaltung):
                // einmal sofort neu bauen - HDMI steht seit Sekunden, der Fernseher schaltet nicht noch einmal
                // um (die Rate ist angefordert). Der alte Player gibt die Verbindung vor dem neuen frei.
                onRestorePassthrough = if (current.passthroughRestored) null else { positionMs ->
                    if (screen === current || miniPlayer === current) {
                        show(
                            current.copy(
                                resumePositionMs = if (current.target.sourceType == "LIVE_CHANNEL") 0L else positionMs,
                                passthroughRestored = true,
                            ),
                        )
                    }
                },
                onRemoteStatus = { playing, positionMs, durationMs, behindLiveMs ->
                    remoteControl.updatePlayback(playing, positionMs, durationMs, behindLiveMs)
                },
                onProgress = { positionMs, durationMs ->
                    // Zeitversetztes Schauen ist kein eigener Eintrag für "Weiterschauen" - der Sender
                    // steht ohnehin schon von der Live-Wiedergabe im Verlauf.
                    if (current.target.sourceType != "LIVE_TIMESHIFT") {
                        coroutineScope.launch {
                            watchHistoryRepository.recordProgress(current.target, positionMs, durationMs)
                            // Folge zu Ende gesehen: die nächste in "Weiterschauen" vormerken.
                            val next = current.queue.getOrNull(current.queueIndex + 1)
                            val finished = durationMs > 0 && positionMs >= durationMs * WATCHED_FRACTION
                            if (finished && next != null) watchHistoryRepository.recordNextUp(next.target)
                        }
                    }
                },
            )
        }
    }

    // Festliche Deko: das Fest von heute, oder eins aus der Vorschau in den Einstellungen. Die
    // Vorschau endet mit dem Verlassen der Startseite bzw. des Bildschirmschoners.
    val festiveToday by rememberFestiveMoment(appSettings.festiveDecor)
    var homePreview by remember { mutableStateOf<FestiveMoment?>(null) }
    var saverPreview by remember { mutableStateOf<FestiveMoment?>(null) }
    val saverVisible by screensaverVisible.collectAsState()
    LaunchedEffect(screen) { if (screen !is Screen.Home) homePreview = null }
    LaunchedEffect(saverVisible) { if (!saverVisible) saverPreview = null }

    when (val current = screen) {
        is Screen.Settings -> {
            val viewModel: SettingsViewModel = viewModel(
                factory = viewModelFactory { SettingsViewModel(syncRepository, syncSettingsStore, appSettingsStore, repository, credentialsStore, providerManager) },
            )
            val epgState by epgImporter.state.collectAsState()
            SettingsScreen(
                viewModel = viewModel,
                spot = settingsSpot,
                onLeave = { settingsSpot = it },
                updateStatus = updateStatus,
                onCheckForUpdates = ::checkForUpdates,
                epgState = epgState,
                onRefreshEpg = { EpgImportWorker.runNow(context) },
                channelReloadStatus = channelReloadStatus,
                channelReloadRunning = channelReloadRunning,
                onReloadChannels = ::reloadChannels,
                statusProvider = { buildStatusReport(repository, embyRepository, remoteControl, syncSettingsStore) },
                onAddIptv = { screen = Screen.AddSource() },
                onAddMediaServer = { screen = Screen.AddSource(SetupSource.MEDIA_SERVER) },
                onEditProvider = { provider ->
                    screen = Screen.AddSource(if (provider.credentials.isPlaylist) SetupSource.PLAYLIST else SetupSource.IPTV, provider)
                },
                onRemoveProvider = { slot ->
                    // Das kleine Bild oben rechts zeigt womöglich gerade einen seiner Sender.
                    if (miniPlayer?.let { ProviderIds.slotOfKey(it.target.contentKey) } == slot) miniPlayer = null
                },
                onReportProblem = { screen = Screen.ProblemReport },
                onBackup = { screen = Screen.Backup(returnTo = Screen.Settings) },
                installedApps = deviceApps,
                onPreviewFestival = { festival, style ->
                    val preview = FestiveMoment.preview(festival)
                    if (style == FestiveStyle.HOME) {
                        homePreview = preview
                        screen = Screen.Home
                    } else {
                        saverPreview = preview
                        screensaverVisible.value = true
                    }
                },
            )
        }

        is Screen.ProblemReport -> {
            val epgState by epgImporter.state.collectAsState()
            ReportScreen(
                reportProvider = { context, display ->
                    buildProblemReport(context, display, appSettings, repository, credentialsStore, syncSettingsStore, epgState)
                },
                onClose = { screen = Screen.Settings },
            )
        }

        is Screen.Backup -> {
            val canSave = current.returnTo !is Screen.Setup
            val viewModel: BackupViewModel = viewModel(
                key = "backup_$canSave",
                factory = viewModelFactory { BackupViewModel(backupManager, canSave) },
            )
            BackupScreen(
                viewModel = viewModel,
                canSave = canSave,
                onRestored = { result ->
                    if (result.providerChanged) {
                        // Auf einem frischen Gerät ist noch gar kein Programm da: nur das Fehlende holen.
                        reloadChannels(added = !canSave)
                        // Filme und Serien holt dort die Startseite selbst, die Senderliste nicht -
                        // ohne sie fehlten die eingespielten Favoriten bis zum Hintergrundlauf.
                        if (canSave) coroutineScope.launch {
                            repository.syncVodCatalog(force = true)
                            repository.syncSeriesCatalog(force = true)
                        }
                    }
                },
                onClose = { result -> screen = if (result?.ready == true) Screen.Home else current.returnTo },
            )
        }

        is Screen.Setup -> {
            val viewModel: SetupViewModel = viewModel(
                factory = viewModelFactory { SetupViewModel(repository, embyRepository, credentialsStore) },
            )
            SetupScreen(
                viewModel = viewModel,
                onLoginSuccess = { screen = Screen.Home },
                onRestoreBackup = { screen = Screen.Backup(returnTo = Screen.Setup) },
            )
        }

        is Screen.AddSource -> {
            // Eigener Schlüssel: das ViewModel der Ersteinrichtung könnte noch "Erfolg" melden.
            val viewModel: SetupViewModel = viewModel(
                key = "add_source_${current.editing?.slot}",
                factory = viewModelFactory { SetupViewModel(repository, embyRepository, credentialsStore, current.editing) },
            )
            SetupScreen(
                viewModel = viewModel,
                initialSource = current.source,
                onCancel = { screen = Screen.Settings },
                onLoginSuccess = { source ->
                    // Die Anmeldung hat den Anbieter schon verbunden: Sender, Filme, Serien und
                    // Programm gleich holen, sonst blieben Startseite und Kopfzeile bis zum
                    // nächsten Start leer.
                    if (source == SetupSource.IPTV || source == SetupSource.PLAYLIST) {
                        reloadChannels(added = current.editing == null)
                        coroutineScope.launch {
                            repository.syncVodCatalog()
                            repository.syncSeriesCatalog()
                        }
                    }
                    screen = Screen.Home
                },
            )
        }

        is Screen.Home -> {
            // Läuft auf einem anderen Gerät gerade etwas? Dann ganz oben "Hier weiterschauen".
            val elsewhere by produceState<Pair<OtherDevicePlayback, String?>?>(initialValue = null) {
                while (true) {
                    val other = remoteControl.othersPlaying().firstOrNull()
                    val image = other?.contentKey?.let { key -> watchHistoryRepository.entry(key)?.let { it.backdropUrl ?: it.imageUrl } }
                        ?: other?.streamId?.let { repository.channel(it)?.streamIcon }
                    value = other?.let { it.copy(positionMs = 0L) to image }
                    delay(ELSEWHERE_POLL_MS)
                }
            }
            val viewModel: HomeViewModel = viewModel(
                factory = viewModelFactory {
                    HomeViewModel(
                        watchHistoryRepository,
                        repository,
                        embyRepository,
                        credentialsStore,
                        mediaFavoritesRepository,
                    )
                },
            )
            HomeScreen(
                viewModel = viewModel,
                newEpisodeCounts = newEpisodeCounts,
                firstNewEpisodes = firstNewEpisodes,
                onPlayNewEpisode = ::playNewEpisode,
                onDismissNewEpisodes = seriesUpdates::dismiss,
                installedApps = deviceApps,
                appArt = installedApps,
                onOpenApp = { app ->
                    if (!installedApps.open(app.app)) {
                        Toast.makeText(context, "${app.name} lässt sich nicht öffnen", Toast.LENGTH_SHORT).show()
                        installedApps.refresh()
                    }
                },
                onHideApp = { app -> coroutineScope.launch { appSettingsStore.setStreamingAppShown(app.packageName, false) } },
                onArrangeApps = { order -> coroutineScope.launch { appSettingsStore.setStreamingAppOrder(order) } },
                aboNotice = aboNotice(accountInfo, repository::providerLabel),
                watchProgress = watchProgress,
                seriesWatch = seriesWatch,
                onSetWatched = { mark, watched ->
                    val emby = mark is WatchMark.Emby || (mark is WatchMark.Entry && mark.contentKey.startsWith("emby_"))
                    setWatched(
                        failure = if (emby) "Der Emby-Server hat nicht geantwortet." else "Der Titel ist nicht mehr im Katalog.",
                        then = { if (emby) viewModel.refreshEmbyLatest() },
                    ) { watchMarks.apply(mark, watched) }
                },
                elsewhere = elsewhere?.let { (other, image) ->
                    ElsewhereOffer(other.whereText, other.title, other.subtitle, image)
                },
                onTakeOver = { elsewhere?.first?.let(::takeOver) },
                onNavigateSection = ::onNavigateSection,
                onSearch = ::onOpenSearch,
                onOpenSettings = {
                    // Nach der Deko-Vorschau zurück zu ihrem Knopf, sonst beginnen die Einstellungen oben.
                    if (homePreview == null) settingsSpot = null
                    screen = Screen.Settings
                },
                onPlayChannel = { channel ->
                    repository.buildStreamUrl(channel.streamId)?.let { url ->
                        screen = Screen.Player(
                            streamUrl = url,
                            target = liveWatchTarget(channel, url),
                            resumePositionMs = 0L,
                            returnTo = Screen.Home,
                            zapFavorites = true,
                        )
                    }
                },
                onOpenVod = { item -> screen = Screen.VodDetail(item, returnTo = Screen.Home) },
                onOpenSeries = { series -> screen = Screen.SeriesDetail(series, returnTo = Screen.Home) },
                onOpenEmbyItem = { item -> openEmbyItem(item, returnTo = Screen.Home) },
                onForgetEntry = { entry ->
                    coroutineScope.launch {
                        watchHistoryRepository.forget(entry)
                        syncRepository.syncNow()
                    }
                },
                onToggleChannelFavorite = { streamId ->
                    coroutineScope.launch {
                        repository.toggleFavoriteChannelOf(streamId)
                        syncRepository.syncNow()
                    }
                },
                onArrangeFavorites = { streamIds ->
                    coroutineScope.launch {
                        repository.arrangeFavorites(streamIds)
                        syncRepository.syncNow()
                    }
                },
                onOpenMediaFavorite = { favorite -> openMediaFavorite(favorite, returnTo = Screen.Home) },
                onToggleMediaFavorite = { favorite ->
                    coroutineScope.launch {
                        mediaFavoritesRepository.toggle(favorite)
                        syncRepository.syncNow()
                    }
                },
                onPlayEntry = { entry: WatchHistoryEntity -> coroutineScope.launch { playEntry(entry) } },
            )
            // Nicht neben dem Mini-Player und nicht unter dem Bildschirmschoner (der hat seine eigene).
            val festive = homePreview ?: festiveToday.takeIf { !playbackActive }
            if (festive != null && !saverVisible) FestiveDecor(festive, FestiveStyle.HOME)
        }

        is Screen.LiveTv -> {
            val viewModel: LiveTvViewModel = viewModel(
                factory = viewModelFactory { LiveTvViewModel(repository) },
            )
            LiveTvScreen(
                viewModel = viewModel,
                miniPlayerTitle = miniPlayer?.target?.title,
                onMiniPlayerFullscreen = { miniPlayer?.let { screen = it } },
                onChannelSelected = { channel: LiveChannelEntity ->
                    viewModel.buildStreamUrl(channel.streamId)?.let { url ->
                        screen = Screen.Player(
                            streamUrl = url,
                            target = liveWatchTarget(channel, url),
                            resumePositionMs = 0L,
                            returnTo = Screen.LiveTv,
                            zapFavorites = viewModel.selectedCategoryId.value == FAVORITES_CATEGORY_ID,
                        )
                    }
                },
                onOpenGuide = {
                    val categoryId = viewModel.selectedCategoryId.value
                    if (categoryId != null) {
                        // Eine Zeile pro Sender - die beste Variante, benannt ohne Qualitätszusatz.
                        val channels = viewModel.channelGroups.value.map { it.best.copy(name = it.label) }
                        screen = Screen.EpgGuide(categoryId, channels)
                    }
                },
                onNavigateSection = ::onNavigateSection,
                onSearch = ::onOpenSearch,
            )
        }

        is Screen.Sport -> {
            val viewModel: SportViewModel = viewModel(factory = viewModelFactory { SportViewModel(sportRepository) })
            SportScreen(
                viewModel = viewModel,
                onNavigateSection = ::onNavigateSection,
                onSearch = ::onOpenSearch,
                onPlay = { channel, alternatives ->
                    repository.buildStreamUrl(channel.streamId)?.let { url ->
                        screen = Screen.Player(
                            streamUrl = url,
                            target = liveWatchTarget(channel, url),
                            resumePositionMs = 0L,
                            returnTo = Screen.Sport,
                            matchAlternatives = alternatives,
                        )
                    }
                },
                reminderKeys = reminderKeys,
                reminderKeyOf = ReminderEntity::keyOf,
                onToggleReminder = { channel, title, start, end ->
                    toggleReminder(channel, NowPlayingInfo(title, null, start, end))
                },
                onPlayMissed = { match ->
                    coroutineScope.launch {
                        // Erster Live-Sender mit Archiv (eigenes oder das eines Zwillings). Ab 5 min vor
                        // Anpfiff statt ab Beginn der Sendung - die Vorberichte laufen oft 45 min.
                        for (entry in match.channels.filter { it.live }) {
                            val source = repository.archiveSourceFor(entry.channel) ?: continue
                            val start = if (match.key.startsWith("api:")) maxOf(entry.start, match.kickoff - MISSED_LEAD_MS) else entry.start
                            val program = NowPlayingInfo(match.title, null, start, entry.end)
                            val url = repository.buildTimeshiftUrl(source.streamId, start, entry.end) ?: continue
                            screen = Screen.Player(
                                streamUrl = url,
                                target = archiveWatchTarget(entry.channel, program, url),
                                resumePositionMs = 0L,
                                returnTo = Screen.Sport,
                            )
                            return@launch
                        }
                        infoMessage = "Kein Archiv" to "Für „${match.title}“ hat keiner der Sender ein Archiv."
                    }
                },
            )
        }

        is Screen.Vod -> {
            val viewModel: VodViewModel = viewModel(
                factory = viewModelFactory { VodViewModel(repository, mediaFavoritesRepository, appSettingsStore, watchHistoryRepository) },
            )
            VodScreen(
                viewModel = viewModel,
                watchProgress = watchProgress,
                onSetWatched = { item, watched ->
                    setWatched("Der Film ist nicht mehr im Katalog.") { watchMarks.vod(item, watched) }
                },
                onItemSelected = { item -> screen = Screen.VodDetail(item, siblings = viewModel.items.value) },
                onNavigateSection = ::onNavigateSection,
                onSearch = ::onOpenSearch,
            )
        }

        is Screen.VodDetail -> {
            // Aus der Filmliste geöffnet: Links/Rechts blättert durch dieselbe Liste. Der Rasterstand
            // wandert mit, damit Zurück auf dem zuletzt angesehenen Film landet.
            val listModel: VodViewModel? = if (current.siblings.isNotEmpty()) {
                viewModel(factory = viewModelFactory { VodViewModel(repository, mediaFavoritesRepository, appSettingsStore, watchHistoryRepository) })
            } else {
                null
            }
            val (index, previous, next) = neighbours(current.siblings) { it.streamId == current.item.streamId }
            // Nachbarn vorladen, während man liest: Blättern zeigt ihre Beschreibung dann sofort.
            LaunchedEffect(current.item.streamId) {
                val afterNext = if (index >= 0) current.siblings.getOrNull(index + 2) else null
                repository.prefetchVodDetails(listOfNotNull(next, previous, afterNext).map { it.streamId })
            }
            fun pageTo(item: VodItemEntity) {
                listModel?.moveGridFocusTo(item.streamId)
                screen = current.copy(item = item)
            }
            DetailPager(
                positionLabel = if (index >= 0) "${index + 1} / ${current.siblings.size}" else null,
                onPrevious = previous?.let { { pageTo(it) } },
                onNext = next?.let { { pageTo(it) } },
            ) { key(current.item.streamId) {
            // key = Stream-ID: gleiches Prinzip wie bei Guide/Serien-Detail.
            val viewModel: VodDetailViewModel = viewModel(
                key = "vod_detail_${current.item.streamId}",
                factory = viewModelFactory { VodDetailViewModel(repository, watchHistoryRepository, current.item) },
            )
            VodDetailScreen(
                viewModel = viewModel,
                watched = (watchProgress.vodFraction(current.item.streamId, current.item.name) ?: 0f) >= WATCHED_FRACTION,
                onPlay = { item, resumeMs ->
                    viewModel.buildStreamUrl(item)?.let { url ->
                        screen = Screen.Player(
                            streamUrl = url,
                            target = WatchTarget(
                                contentKey = vodWatchKey(item.streamId),
                                sourceType = "VOD",
                                title = item.name,
                                imageUrl = item.streamIcon ?: current.item.streamIcon,
                                resumeStreamUrl = url,
                                backdropUrl = viewModel.detail.value?.backdropUrl,
                            ),
                            resumePositionMs = resumeMs,
                            returnTo = current,
                        )
                    }
                },
                isPartWatched = { (watchProgress.vodFraction(it.streamId, it.name) ?: 0f) >= WATCHED_FRACTION },
                onOpenPart = { part ->
                    // Zurück führt zu dem Film, bei dem man angefangen hat, nicht einzeln durch alle Teile.
                    val origin = current.returnTo as? Screen.VodDetail ?: current
                    screen = if (part.streamId == origin.item.streamId) origin else Screen.VodDetail(part, returnTo = origin)
                },
            )
            } }
        }

        is Screen.SeriesList -> {
            val viewModel: SeriesViewModel = viewModel(
                factory = viewModelFactory { SeriesViewModel(repository, mediaFavoritesRepository, appSettingsStore, watchHistoryRepository, seriesUpdates) },
            )
            SeriesListScreen(
                viewModel = viewModel,
                newEpisodeCounts = newEpisodeCounts,
                seriesWatch = seriesWatch,
                onSetWatched = { series, watched ->
                    setWatched("Die Folgen der Serie ließen sich nicht laden.") { watchMarks.series(series, watched) }
                },
                onSeriesSelected = { series -> screen = Screen.SeriesDetail(series) },
                onNavigateSection = ::onNavigateSection,
                onSearch = ::onOpenSearch,
            )
        }

        is Screen.SeriesDetail -> {
            // key = Serien-ID: gleiches Prinzip wie beim EPG-Guide - ohne eigenen Key würde
            // viewModel() bei einer anderen Serie die falsche (erste je geöffnete) Instanz liefern.
            val viewModel: SeriesDetailViewModel = viewModel(
                key = "series_detail_${current.series.seriesId}",
                factory = viewModelFactory { SeriesDetailViewModel(repository, current.series, seriesUpdates) },
            )
            SeriesDetailScreen(
                viewModel = viewModel,
                watchProgress = watchProgress,
                onSetEpisodesWatched = { episodes, watched ->
                    setWatched("Die Folge ist nicht mehr im Katalog.") { watchMarks.episodes(viewModel.series.value, episodes, watched) }
                },
                onPlayEpisode = { episode ->
                    viewModel.onPlayed()
                    val queue = viewModel.detail.value?.let { episodeQueue(viewModel.series.value, it) }.orEmpty()
                    val index = queue.indexOfFirst { it.target.contentKey == "episode_${episode.episodeId}" }
                    queue.getOrNull(index)?.let { item ->
                        coroutineScope.launch {
                            val resumeMs = watchHistoryRepository.resumePosition(item.target)
                            screen = Screen.Player(
                                streamUrl = item.streamUrl,
                                target = item.target,
                                resumePositionMs = resumeMs,
                                returnTo = current,
                                queue = queue,
                                queueIndex = index,
                            )
                        }
                    }
                },
            )
        }

        is Screen.Folders -> {
            val viewModel: ShareViewModel = viewModel(factory = viewModelFactory { ShareViewModel() })
            ShareScreen(
                viewModel = viewModel,
                onNavigateSection = ::onNavigateSection,
                onSearch = ::onOpenSearch,
                onPlay = { entry, siblings ->
                    // Alle Dateien des Ordners als Reihe: "Nächste Folge" spielt die nächste Datei.
                    val queue = siblings.mapNotNull { sibling ->
                        SmbShare.playbackUri(sibling)?.let { url -> QueueItem(url, shareWatchTarget(sibling, url)) }
                    }
                    val index = queue.indexOfFirst { it.target.contentKey == shareWatchKey(entry) }
                    queue.getOrNull(index)?.let { item ->
                        coroutineScope.launch {
                            screen = Screen.Player(
                                streamUrl = item.streamUrl,
                                target = item.target,
                                resumePositionMs = watchHistoryRepository.resumePosition(item.target),
                                returnTo = Screen.Folders,
                                queue = if (entry.kind == ShareKind.VIDEO) queue else emptyList(),
                                queueIndex = index,
                            )
                        }
                    }
                },
            )
        }

        is Screen.MyMedia -> {
            val viewModel: MyMediaViewModel = viewModel(
                factory = viewModelFactory { MyMediaViewModel(embyRepository, credentialsStore, mediaFavoritesRepository) },
            )
            MyMediaScreen(
                viewModel = viewModel,
                onSetPlayed = { item, watched ->
                    setWatched("Der Emby-Server hat nicht geantwortet.", then = viewModel::refresh) { watchMarks.embyItem(item.id, watched) }
                },
                onNavigateSection = ::onNavigateSection,
                onPlayVideo = { item: EmbyItem ->
                    viewModel.buildVideoStreamUrl(item.id)?.let { url ->
                        screen = Screen.Player(
                            streamUrl = url,
                            target = WatchTarget(
                                contentKey = "emby_video_${item.id}",
                                sourceType = "EMBY_VIDEO",
                                title = item.name,
                                imageUrl = if (item.hasImage) viewModel.buildImageUrl(item.id) else null,
                                resumeStreamUrl = url,
                                // Heimvideos haben selten ein Backdrop - schlägt der Abruf fehl,
                                // zeigt der Home-Hero das Primary-Bild darunter.
                                backdropUrl = embyRepository.buildBackdropUrl(item.id),
                            ),
                            resumePositionMs = item.resumeIfUnfinished(),
                            returnTo = Screen.MyMedia,
                        )
                    }
                },
                onPlayAudio = { item: EmbyItem ->
                    viewModel.buildAudioStreamUrl(item.id)?.let { url ->
                        screen = Screen.Player(
                            streamUrl = url,
                            target = WatchTarget(
                                contentKey = "emby_audio_${item.id}",
                                sourceType = "EMBY_AUDIO",
                                title = item.name,
                                imageUrl = if (item.hasImage) viewModel.buildImageUrl(item.id) else null,
                                resumeStreamUrl = url,
                            ),
                            resumePositionMs = 0L,
                            returnTo = Screen.MyMedia,
                        )
                    }
                },
                onViewPhoto = { item: EmbyItem ->
                    // Heimvideos an ihrer Stelle mit in die Reihe - sonst sieht man sie beim Blättern nie.
                    val photos = viewModel.items.value
                        .filter { it.type == "Photo" || it.type == "Video" }
                        .map { PhotoRef(it.id, it.name, isVideo = it.type == "Video", runtimeMs = it.runtimeMs) }
                    val startIndex = photos.indexOfFirst { it.id == item.id }.coerceAtLeast(0)
                    screen = Screen.PhotoViewer(photos, startIndex)
                },
                onOpenMovieDetail = { item: EmbyItem ->
                    screen = Screen.EmbyMovieDetail(item, siblings = viewModel.items.value.filter { it.type == "Movie" })
                },
                onOpenSeriesDetail = { item: EmbyItem -> screen = Screen.EmbySeriesDetail(item) },
                onSearch = ::onOpenSearch,
            )
        }

        is Screen.EmbyMovieDetail -> {
            // Wie beim Xtream-Film: Links/Rechts blättert durch die Filme derselben Ebene.
            val listModel: MyMediaViewModel? = if (current.siblings.isNotEmpty()) {
                viewModel(factory = viewModelFactory { MyMediaViewModel(embyRepository, credentialsStore, mediaFavoritesRepository) })
            } else {
                null
            }
            val (index, previous, next) = neighbours(current.siblings) { it.id == current.item.id }
            fun pageTo(item: EmbyItem) {
                listModel?.moveGridFocusTo(item.id)
                screen = current.copy(item = item)
            }
            DetailPager(
                positionLabel = if (index >= 0) "${index + 1} / ${current.siblings.size}" else null,
                onPrevious = previous?.let { { pageTo(it) } },
                onNext = next?.let { { pageTo(it) } },
            ) { key(current.item.id) {
            // key = Item-ID: gleiches Prinzip wie bei Vod-/Serien-Detail.
            val viewModel: EmbyMovieDetailViewModel = viewModel(
                key = "emby_movie_detail_${current.item.id}",
                factory = viewModelFactory { EmbyMovieDetailViewModel(embyRepository, current.item) },
            )
            EmbyMovieDetailScreen(
                viewModel = viewModel,
                onPlay = { resumeMs ->
                    viewModel.buildStreamUrl()?.let { url ->
                        screen = Screen.Player(
                            streamUrl = url,
                            target = WatchTarget(
                                contentKey = "emby_video_${current.item.id}",
                                sourceType = "EMBY_VIDEO",
                                title = current.item.name,
                                imageUrl = viewModel.buildPosterUrl(),
                                resumeStreamUrl = url,
                                backdropUrl = viewModel.detail.value?.backdropUrl
                                    ?: embyRepository.buildBackdropUrl(current.item.id),
                            ),
                            resumePositionMs = resumeMs,
                            returnTo = current,
                        )
                    }
                },
                onOpenPart = { part ->
                    val origin = current.returnTo as? Screen.EmbyMovieDetail ?: current
                    screen = if (part.id == origin.item.id) origin else Screen.EmbyMovieDetail(part, returnTo = origin)
                },
            )
            } }
        }

        is Screen.EmbySeriesDetail -> {
            // key = Item-ID: gleiches Prinzip wie bei Vod-/Serien-/Emby-Film-Detail.
            val viewModel: EmbySeriesDetailViewModel = viewModel(
                key = "emby_series_detail_${current.item.id}",
                factory = viewModelFactory { EmbySeriesDetailViewModel(embyRepository, current.item) },
            )
            // [episodes] wird die Warteschlange für "Nächste Folge": die offene Staffel bzw. bei
            // "Weiter mit Folge X" die ganze Serie.
            fun playEpisode(episode: EmbyItem, episodes: List<EmbyItem>) {
                // Serien-Backdrop statt Episoden-Standbild: das Standbild ist das imageUrl
                // (Landscape-Kachel), der Hero bekommt das Serienbild.
                val seriesBackdrop = viewModel.detail.value?.backdropUrl
                    ?: embyRepository.buildBackdropUrl(current.item.id)
                val queue = episodes.filterNot { isEmbyContainer(it) }.mapNotNull { ep ->
                    viewModel.buildVideoStreamUrl(ep.id)?.let { url ->
                        QueueItem(
                            streamUrl = url,
                            target = WatchTarget(
                                contentKey = "emby_video_${ep.id}",
                                sourceType = "EMBY_VIDEO",
                                title = current.item.name,
                                imageUrl = if (ep.hasImage) viewModel.buildImageUrl(ep.id) else null,
                                resumeStreamUrl = url,
                                backdropUrl = seriesBackdrop,
                                subtitle = embyEpisodeSubtitle(ep),
                            ),
                        )
                    }
                }
                val index = queue.indexOfFirst { it.target.contentKey == "emby_video_${episode.id}" }
                queue.getOrNull(index)?.let { item ->
                    screen = Screen.Player(
                        streamUrl = item.streamUrl,
                        target = item.target,
                        resumePositionMs = episode.resumeIfUnfinished(),
                        returnTo = current,
                        queue = queue,
                        queueIndex = index,
                    )
                }
            }
            EmbySeriesDetailScreen(
                viewModel = viewModel,
                onSetPlayed = { item, watched ->
                    setWatched("Der Emby-Server hat nicht geantwortet.", then = viewModel::refresh) { watchMarks.embyItem(item.id, watched) }
                },
                onPlayEpisode = { episode: EmbyItem -> playEpisode(episode, viewModel.items.value) },
                onContinue = { episode, episodes -> playEpisode(episode, episodes) },
            )
        }

        is Screen.PhotoViewer -> {
            // key = erstes Foto + Startindex: unterscheidet unterschiedliche Diashow-Einstiege
            // in derselben Zusammensetzung nicht weiter, reicht aber, um bei jedem neuen Aufruf
            // (aus MyMedia oder später aus der Suche) eine frische Instanz zu bekommen.
            val viewModel: PhotoViewerViewModel = viewModel(
                key = "photo_viewer_${current.photos.firstOrNull()?.id}_${current.startIndex}_${current.slideshow}",
                factory = viewModelFactory {
                    PhotoViewerViewModel(embyRepository, current.photos, current.startIndex, current.slideshow)
                },
            )
            PhotoViewerScreen(
                viewModel = viewModel,
                onPlayVideo = { index, fromSlideshow ->
                    val clip = current.photos.getOrNull(index)
                    val url = clip?.let { embyRepository.buildVideoStreamUrl(it.id) }
                    if (clip != null && url != null) {
                        screen = Screen.Player(
                            streamUrl = url,
                            target = WatchTarget(
                                contentKey = "emby_video_${clip.id}",
                                sourceType = "EMBY_VIDEO",
                                title = clip.name,
                                imageUrl = embyRepository.buildImageUrl(clip.id),
                                resumeStreamUrl = url,
                            ),
                            resumePositionMs = 0L,
                            // Zurück: wieder auf dem Video in der Fotoansicht (Diashow angehalten).
                            returnTo = current.copy(startIndex = index, slideshow = false),
                            // Aus der Diashow: nach dem Video weiter mit dem nächsten Foto.
                            endedTarget = if (fromSlideshow) {
                                current.copy(startIndex = (index + 1) % current.photos.size, slideshow = true)
                            } else {
                                current.copy(startIndex = index, slideshow = false)
                            },
                            transientAudioFocus = true,
                        )
                    }
                },
            )
        }

        is Screen.Search -> {
            val viewModel: SearchViewModel = viewModel(
                factory = viewModelFactory { SearchViewModel(repository, embyRepository, context) },
            )
            val mediaFavoriteKeys by mediaFavoritesRepository.observeKeys().collectAsState(initial = emptySet())
            val favoriteChannelIds by repository.observeFavoriteIds().collectAsState(initial = emptyList())
            // Per Sprachbefehl geöffnet: der Begriff steht gleich im Suchfeld.
            LaunchedEffect(current.initialQuery) {
                current.initialQuery?.let { viewModel.onQueryChange(it) }
            }
            SearchScreen(
                viewModel = viewModel,
                onChannelSelected = { channel: LiveChannelEntity ->
                    repository.buildStreamUrl(channel.streamId)?.let { url ->
                        screen = Screen.Player(
                            streamUrl = url,
                            target = liveWatchTarget(channel, url),
                            resumePositionMs = 0L,
                            // Zurück in die Trefferliste, nicht in die Senderübersicht - von dort kam man.
                            returnTo = current,
                        )
                    }
                },
                onVodSelected = { item: VodItemEntity -> screen = Screen.VodDetail(item) },
                onSeriesSelected = { series: SeriesEntity -> screen = Screen.SeriesDetail(series) },
                onEmbyItemSelected = { item: EmbyItem -> openEmbyItem(item, returnTo = Screen.MyMedia) },
                favoriteKeys = mediaFavoriteKeys,
                favoriteChannelIds = favoriteChannelIds.toSet(),
                reminderKeys = reminderKeys,
                onToggleReminder = ::toggleReminder,
                onToggleMediaFavorite = { favorite ->
                    coroutineScope.launch {
                        mediaFavoritesRepository.toggle(favorite)
                        syncRepository.syncNow()
                    }
                },
                onToggleChannelFavorite = { streamId ->
                    coroutineScope.launch {
                        repository.toggleFavoriteChannelOf(streamId)
                        syncRepository.syncNow()
                    }
                },
            )
        }

        is Screen.EpgGuide -> {
            // key = Kategorie-ID: ohne eigenen Key liefert viewModel() sonst bei jedem Öffnen
            // die allererste je erstellte Instanz zurück (mit den Kanälen der ersten Kategorie),
            // egal welche Kategorie gerade aktiv ist - so bekommt jede Kategorie ihre eigene.
            val viewModel: EpgGuideViewModel = viewModel(
                // + Hash der Kanalliste: die Favoriten-"Kategorie" ändert ihren Inhalt, ein nur nach
                // Kategorie-ID gecachtes ViewModel zeigte sonst die alte Favoritenliste.
                key = "epg_guide_${current.categoryId}_${current.channels.hashCode()}",
                factory = viewModelFactory { EpgGuideViewModel(repository, current.channels) },
            )
            EpgGuideScreen(
                viewModel = viewModel,
                restore = current.restore,
                miniPlayerActive = miniPlayer != null,
                onMiniPlayerFullscreen = { miniPlayer?.let { screen = it } },
                reminderKeys = reminderKeys,
                onToggleReminder = ::toggleReminder,
                onPlayChannel = { channel ->
                    viewModel.buildStreamUrl(channel.streamId)?.let { url ->
                        screen = Screen.Player(
                            streamUrl = url,
                            target = liveWatchTarget(channel, url),
                            resumePositionMs = 0L,
                            // Zurück in die Programmübersicht, in der man die Sendung ausgesucht hat.
                            returnTo = current.copy(restore = true),
                        )
                    }
                },
                onPlayArchive = { channel, source, program ->
                    repository.buildTimeshiftUrl(source.streamId, program.startMillis, program.endMillis)?.let { url ->
                        screen = Screen.Player(
                            streamUrl = url,
                            target = archiveWatchTarget(channel, program, url),
                            resumePositionMs = 0L,
                            // Zurück an denselben Tag und dieselbe Sendung im Raster.
                            returnTo = current.copy(restore = true),
                        )
                    }
                },
            )
        }

        // Wiedergabe: unten, außerhalb dieses when - an fester Stelle, damit der Player den Wechsel
        // zwischen Vollbild und Mini-Player ohne neue Verbindung übersteht.
        is Screen.Player -> Unit
    }

    // Wiedergabe: Vollbild, oder als Mini-Player in der Fläche, die Senderübersicht bzw.
    // Programmführer melden (LocalMiniPlayerSlot).
    val playerSession = (screen as? Screen.Player) ?: miniPlayer
    if (playerSession != null) {
        val mini = screen !is Screen.Player
        val slot = miniPlayerSlot.value
        val density = LocalDensity.current
        val hostModifier = when {
            !mini -> Modifier.fillMaxSize()
            slot != null -> with(density) {
                Modifier
                    .offset { IntOffset(slot.left.roundToInt(), slot.top.roundToInt()) }
                    .size(slot.width.toDp(), slot.height.toDp())
            }
            // Die Fläche ist noch nicht gemeldet (erstes Bild nach dem Wechsel).
            else -> Modifier.size(1.dp)
        }
        // Eigener Rahmen in voller Größe: die Fläche darüber gibt ihre Mindestgröße weiter, size()
        // allein würde den Mini-Player dann wieder auf Bildschirmgröße ziehen.
        Box(modifier = Modifier.fillMaxSize()) {
            Box(modifier = hostModifier) {
                PlayerHost(playerSession, mini)
            }
        }
    }

    // Bildschirmschoner: in den Menüs nach N Minuten ohne Tastendruck. Nicht, wenn etwas spielt (auch
    // nicht klein), nicht beim Einrichten oder Melden am Handy (da drückt niemand eine Taste) und nicht in
    // der Fotoansicht (Diashow ohne Tastendruck).
    val saverMinutes = appSettings.screensaverMinutes
    val saverAllowed = saverMinutes > 0 && !playbackActive && screen !is Screen.Setup && screen !is Screen.AddSource &&
        screen !is Screen.ProblemReport && screen !is Screen.Backup && screen !is Screen.PhotoViewer
    LaunchedEffect(saverAllowed, saverMinutes) {
        if (!saverAllowed) {
            screensaverVisible.value = false
            return@LaunchedEffect
        }
        lastInput.collectLatest { at ->
            delay((at + saverMinutes * 60_000L - SystemClock.elapsedRealtime()).coerceAtLeast(0))
            screensaverVisible.value = true
        }
    }
    if (saverVisible) {
        val slides by produceState<List<ScreensaverSlide>>(initialValue = emptyList()) {
            value = buildScreensaverSlides(repository)
        }
        Screensaver(slides, saverPreview ?: festiveToday)
    }

    handOffWaiting?.let { room ->
        Box(modifier = Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.8f))) {
            Column(modifier = Modifier.align(Alignment.Center), horizontalAlignment = Alignment.CenterHorizontally) {
                LoadingSpinner(size = 48.dp)
                Text(text = if (" und " in room) "$room werden beendet…" else "$room wird beendet…", modifier = Modifier.padding(top = 16.dp))
            }
        }
    }
}

/** Frage "Dort beenden, hier abspielen?" - [answered] verhindert, dass das Schließen als Absage zählt. */
private class ConnectionPrompt(val player: Screen.Player, val others: List<OtherDevicePlayback>) {
    /** Das erste belegte Gerät - sein Sender steht im Titel und gilt fürs Mitschauen. */
    val other: OtherDevicePlayback get() = others.first()

    var answered = false
}

private val LIVE_KINDS = setOf("LIVE_CHANNEL", "LIVE_TIMESHIFT", "LIVE_ARCHIVE")

/**
 * Wohin Zurück aus der Wiedergabe führt. Startet man einen Sender von der Startseite (Favoriten-
 * oder "Jetzt im TV"-Zeile), stünde dort sonst wieder die Startseite - gewollt ist aber die
 * Senderauswahl. Deshalb zählt bei Start von der Startseite der INHALT, nicht der Weg dorthin.
 * Kam man aus einer Liste, einem Detailscreen, der Suche oder dem EPG, bleibt es dabei.
 */
private fun playerBackTarget(player: Screen.Player): Screen =
    if (player.returnTo !is Screen.Home) {
        player.returnTo
    } else {
        when (player.target.sourceType) {
            "LIVE_CHANNEL", "LIVE_ARCHIVE", "LIVE_TIMESHIFT" -> Screen.LiveTv
            "VOD" -> Screen.Vod
            "SERIES_EPISODE" -> Screen.SeriesList
            "EMBY_VIDEO", "EMBY_AUDIO" -> Screen.MyMedia
            else -> Screen.Home
        }
    }

/** Emby-Item-ID aus dem contentKey "emby_video_{id}" / "emby_audio_{id}", sonst null. */
private fun WatchTarget.embyItemId(): String? = when {
    contentKey.startsWith("emby_video_") -> contentKey.removePrefix("emby_video_")
    contentKey.startsWith("emby_audio_") -> contentKey.removePrefix("emby_audio_")
    else -> null
}

private fun liveWatchTarget(channel: LiveChannelEntity, url: String) = WatchTarget(
    contentKey = "live_${channel.streamId}",
    sourceType = "LIVE_CHANNEL",
    // Ohne Qualitätszusatz: im Verlauf und in "Jetzt im TV" zählt der Sender, nicht die Variante.
    title = ChannelGrouping.baseName(channel.name),
    imageUrl = channel.streamIcon,
    resumeStreamUrl = url,
)

/** Erst nach dem Start nachfragen - die ersten Sekunden gehören Katalog und Startseite. */
private const val UPDATE_CHECK_DELAY_MS = 5_000L

/**
 * Wartezeit vor jedem Neuaufbau des Players nach einem Tonabbruch, höchstens so viele Versuche.
 * HDMI meldet sich nach dem Umschalten nach rund einer Sekunde zurück; wer danach noch scheitert,
 * bekommt die normale Fehlermeldung.
 */
private val AUDIO_RESTART_DELAYS_MS = longArrayOf(1_500L, 3_000L, 5_000L)


/**
 * So lange nach dem Umschalten der Bildwiederholrate warten, bevor der Player verbindet: HDMI meldet
 * den Ton dabei ~1-1,5 s ab (gemessen auf der Shield: Tonfehler 1,3 s nach dem Umschalten). Bewusst
 * fest und OHNE Nachfrage beim Display-Dienst: der ist auf dem Fire TV während der Umstellung
 * gesperrt - jede Abfrage (auch ein DisplayListener) hielt die App dort ~6,6 s an.
 */
private const val HDMI_SETTLE_MS = 2_500L

/** Öfter als jede Sekunde, damit der Countdown des Schlaf-Timers keine Zahl überspringt. */
private const val SLEEP_COUNTDOWN_STEP_MS = 500L

/**
 * Seiten für den Bildschirmschoner: neue Filme und Serien gemischt. Hintergrund, Handlung und Angaben
 * kommen erst, wenn eine Seite dran ist (ein Abruf alle 12 s, keine Stream-Verbindung).
 */
private suspend fun buildScreensaverSlides(repository: XtreamRepository): List<ScreensaverSlide> {
    val movies = repository.observeRecentlyAddedVod(30).first().map { item ->
        ScreensaverSlide(item.name, item.streamIcon, "Neu: Film") {
            repository.fetchVodDetail(item.streamId)?.let { repository.withPlot(item.streamId, it) }?.let { d ->
                ScreensaverDetail(d.backdropUrl, d.plot, listOfNotNull(d.releaseDate?.take(4)) + splitGenres(d.genre, max = 2) + listOfNotNull(d.duration), d.plotSource)
            }
        }
    }
    val series = repository.observeRecentlyAddedSeries(20).first().map { item ->
        ScreensaverSlide(item.name, item.cover, "Neu: Serie") {
            val d = repository.fetchSeriesDetail(item.seriesId)?.let { repository.withPlot(item.seriesId, it) }
            ScreensaverDetail(d?.backdropUrl, d?.plot ?: usablePlot(item.plot), listOfNotNull(d?.releaseDate?.take(4)) + splitGenres(d?.genre, max = 2), d?.plotSource)
        }
    }
    return (movies + series).filter { !it.posterUrl.isNullOrBlank() }.shuffled()
}

/** So oft werden die Kontodaten des Anbieters neu geholt. */
private const val ACCOUNT_REFRESH_MS = 6 * 60 * 60 * 1000L

/** Ab so vielen Tagen vor Abo-Ende erscheint der Hinweis auf der Startseite. */
private const val ABO_NOTICE_DAYS = 14

/**
 * "Dein Anbieter-Abo läuft am 17.12.2026 ab - noch 12 Tage." - null, solange es noch länger läuft. Bei
 * mehreren Anbietern das Abo, das zuerst endet, mit dessen Namen.
 */
private fun aboNotice(accounts: Map<Int, XtreamRepository.AccountInfo>, providerLabel: (slot: Int) -> String?): String? {
    val (slot, expiresAt) = accounts.entries.mapNotNull { (slot, account) -> account.expiresAt?.let { slot to it } }
        .minByOrNull { it.second } ?: return null
    val subject = providerLabel(slot)?.let { "Dein Abo bei „$it“" } ?: "Dein Anbieter-Abo"
    val days = ((expiresAt - System.currentTimeMillis()) / (24 * 60 * 60 * 1000L)).toInt()
    if (days > ABO_NOTICE_DAYS) return null
    val date = SimpleDateFormat("dd.MM.yyyy", Locale.GERMANY).format(Date(expiresAt))
    return when {
        days < 0 -> "$subject ist am $date abgelaufen."
        days == 0 -> "$subject läuft heute ab ($date)."
        days == 1 -> "$subject läuft morgen ab ($date)."
        else -> "$subject läuft am $date ab - noch $days Tage."
    }
}

/** Statusseite in den Einstellungen: Konto, Emby, Server, andere Geräte, Protokoll. */
private suspend fun buildStatusReport(
    repository: XtreamRepository,
    embyRepository: EmbyRepository,
    remoteControl: RemoteControl,
    syncSettingsStore: SyncSettingsStore,
): StatusReport {
    val dateFormat = SimpleDateFormat("dd.MM.yyyy", Locale.GERMANY)
    val lines = mutableListOf<StatusLine>()
    val accounts = repository.refreshAccountInfo()
    for (provider in repository.providers.value) {
        // Mit nur einem Anbieter ohne Namen, wie bisher.
        val suffix = repository.providerLabel(provider.slot)?.let { " ($it)" }.orEmpty()
        if (provider.credentials.isPlaylist) {
            lines += StatusLine("Anbieter$suffix", "M3U-Liste")
            continue
        }
        val account = accounts[provider.slot]
        if (account == null) {
            lines += StatusLine("Anbieter$suffix", "nicht erreichbar", warn = true)
            continue
        }
        val days = account.expiresAt?.let { ((it - System.currentTimeMillis()) / (24 * 60 * 60 * 1000L)).toInt() }
        lines += StatusLine(
            "Anbieter-Konto$suffix",
            listOfNotNull(
                account.status,
                account.expiresAt?.let { "gültig bis ${dateFormat.format(Date(it))} (noch $days Tage)" } ?: "ohne Ablaufdatum",
            ).joinToString(" · "),
            warn = account.status?.equals("Active", ignoreCase = true) == false || (days != null && days <= ABO_NOTICE_DAYS),
        )
        lines += StatusLine(
            "Verbindungen$suffix",
            "${account.activeConnections ?: "?"} von ${account.maxConnections ?: "?"} belegt",
            warn = account.maxConnections != null && (account.activeConnections ?: 0) >= account.maxConnections,
        )
    }
    lines += StatusLine("Emby", if (embyRepository.isReady) "angemeldet" else "nicht angemeldet", warn = !embyRepository.isReady)
    DispatcharrLive.statusText().let { (text, warn) -> lines += StatusLine("Live über Dispatcharr", text, warn = warn) }
    val address = syncSettingsStore.settings.first().address
    val redisMs = RedisClient.parseAddress(address)?.let { (host, port) ->
        withContext(Dispatchers.IO) {
            runCatching {
                val started = System.currentTimeMillis()
                RedisClient(host, port).use { it.get("streamhub:update:versionCode") }
                System.currentTimeMillis() - started
            }.getOrNull()
        }
    }
    lines += StatusLine("Server (Redis)", redisMs?.let { "erreichbar ($it ms)" } ?: "nicht erreichbar ($address)", warn = redisMs == null)
    val others = remoteControl.othersPlaying()
    lines += StatusLine(
        "Andere Geräte",
        if (others.isEmpty()) "spielen gerade nichts" else others.joinToString { "${it.roomLabel}: ${it.title}" },
    )
    // Empfang heute: Anbieterseite (Abrufskript in Dispatcharr) und jedes Gerät (ReceptionMeter). Daran lässt
    // sich ablesen, wo es hakt: Anbieter verspätet → Anbieter; Anbieter pünktlich, Gerät puffert → Heimnetz/Gerät.
    EventLog.receptionToday().entries
        .sortedBy { (who, _) -> if (who == "anbieter") "" else who }
        .forEach { (who, values) -> receptionLine(who, values)?.let { lines += it } }
    // App-Starts stehen bei jedem Update im Protokoll - auf der Statusseite nur die Meldungen dazwischen.
    return StatusReport(lines, EventLog.recent(40).filter { it.second != "start" }.take(8))
}

/** Eine Zeile "Empfang heute" der Statusseite - null, wenn heute nichts lief. */
private fun receptionLine(who: String, values: Map<String, String>): StatusLine? {
    fun n(field: String) = values[field]?.toLongOrNull() ?: 0L
    val minutes = (n("sekunden") + 30) / 60
    if (minutes <= 0) return null
    val seconds = { ms: Long -> "%.1f".format(Locale.GERMANY, ms / 1000f) }
    return if (who == "anbieter") {
        val problems = listOfNotNull(
            n("verpasst").takeIf { it > 0 }?.let { "$it Stück${if (it == 1L) "" else "e"} verpasst" },
            n("verspaetet").takeIf { it > 0 }?.let { "$it× verspätet (max ${seconds(n("max_warten_ms"))} s)" },
            n("langsam").takeIf { it > 0 }?.let { "$it× langsam geladen" },
            n("fehler").takeIf { it > 0 }?.let { "$it Fehler" },
        )
        StatusLine(
            "Empfang heute: Anbieter",
            "$minutes min · " + (problems.joinToString(", ").ifEmpty { "alles pünktlich" }),
            warn = n("verpasst") > 0 || n("fehler") > 0,
        )
    } else {
        val stalls = n("gepuffert")
        val details = listOfNotNull(
            if (stalls == 0L) "nicht gepuffert" else "$stalls× gepuffert (${seconds(n("puffer_ms"))} s)",
            n("neuverbindungen").takeIf { it > 0 }?.let { "$it× neu verbunden" },
            n("bilder").takeIf { it > 0 }?.let { "$it verlorene Bilder" },
        )
        StatusLine("Empfang heute: ${RemoteControl.roomLabel(who)}", "$minutes min · ${details.joinToString(", ")}", warn = stalls > 0)
    }
}

/** So lange darf das Nachschlagen der Serie beim Start aus "Weiterschauen" dauern. */
private const val SERIES_LOOKUP_TIMEOUT_MS = 4_000L

/** Während der Wiedergabe so oft nach Übergabe-Aufträgen des anderen Geräts sehen. */
private const val QUEUE_POLL_PLAYING_MS = 3_000L

/** Nach dem Abgeben: so lange, bis der Player seinen letzten Stand geschrieben hat, dann abgleichen. */
private const val HANDOFF_SYNC_DELAY_MS = 1_000L

/** So oft fragt die Startseite, ob auf einem anderen Gerät etwas läuft. */
private const val ELSEWHERE_POLL_MS = 10_000L

// ---------- Sprachsteuerung ----------

/** So lange wartet ein Sprachbefehl beim Kaltstart auf die Anmeldung beim Anbieter. */
private const val REMOTE_READY_TIMEOUT_MS = 20_000L

/** Nach einem Senderwechsel ist der neue Player meist nach einem Bruchteil davon bereit. */
private const val PLAYER_READY_TIMEOUT_MS = 3_000L
private const val PLAYER_ANSWER_TIMEOUT_MS = 3_000L

/** Export für Hermes erst, wenn Startseite und Senderliste ihre ersten Sekunden hatten. */
private const val EXPORT_START_DELAY_MS = 20_000L

/** Darunter gilt ein Titel nicht als gemeint (TitleMatch: 55 = ganze Wortfolge irgendwo im Titel). */
private const val MIN_TITLE_SCORE = 40

/** Eigene Emby-Mediathek vor dem Anbieterkatalog, wenn beide gleich gut passen. */
private const val EMBY_BONUS = 3

/** So knapp hinter dem besten Treffer wird ein zweiter Film noch erwähnt ("Es gibt auch …"). */
private const val ALTERNATIVE_SCORE_GAP = 10

private val SEARCH_STOPWORDS = setOf("der", "die", "das", "und", "the", "and", "von", "mit", "eine", "einen", "teil", "part", "staffel", "folge")

/** Für den Status: wo die App gerade steht. */
private fun remoteViewName(screen: Screen): String = when (screen) {
    Screen.Setup, is Screen.AddSource -> "einrichtung"
    Screen.Home -> "start"
    Screen.LiveTv -> "sender"
    Screen.Vod -> "filme"
    is Screen.VodDetail -> "film"
    Screen.SeriesList -> "serien"
    is Screen.SeriesDetail -> "serie"
    Screen.MyMedia -> "medien"
    Screen.Folders -> "ordner"
    Screen.Sport -> "sport"
    is Screen.EmbyMovieDetail -> "film"
    is Screen.EmbySeriesDetail -> "serie"
    is Screen.PhotoViewer -> "fotos"
    is Screen.Search -> "suche"
    Screen.Settings, Screen.ProblemReport, is Screen.Backup -> "einstellungen"
    is Screen.EpgGuide -> "programm"
    is Screen.Player -> "wiedergabe"
}

/** Verpasstes Spiel aus dem Archiv: so lange vor dem Anpfiff beginnen. */
private const val MISSED_LEAD_MS = 5L * 60 * 1000

/** So lange wird beim Filmstart höchstens auf die Bildrate von Emby gewartet. */
private const val EMBY_FPS_TIMEOUT_MS = 2_500L

/** So lange vor Sendungsbeginn erscheint die Erinnerung. */
private const val REMINDER_LEAD_MS = 60_000L

/** Bis so lange nach Beginn wird eine Erinnerung noch gezeigt (App gerade gestartet). */
private const val REMINDER_GRACE_MS = 5L * 60 * 1000

/** So weit vor "jetzt" endet jedes angeforderte Archivfenster (siehe startTimeshift). */
private const val ARCHIVE_LAG_MS = 90_000L

/** Kürzer lohnt kein Fenster - ab 2,5 min hinter Live geht es zeitversetzt, darunter live. */
private const val MIN_TIMESHIFT_WINDOW_MS = 60_000L

/** Zeitversetzte Wiedergabe: Fensterbeginn im Schlüssel - daraus "−4 Min" und die erreichte Stelle. */
private fun timeshiftWatchTarget(channel: LiveChannelEntity, title: String?, windowStart: Long, url: String) = WatchTarget(
    contentKey = "timeshift_${channel.streamId}_$windowStart",
    sourceType = "LIVE_TIMESHIFT",
    title = title ?: ChannelGrouping.baseName(channel.name),
    imageUrl = channel.streamIcon,
    resumeStreamUrl = url,
    subtitle = ChannelGrouping.baseName(channel.name),
)

/**
 * Sendung aus dem Archiv: wird wie eine Aufzeichnung behandelt - eigener Schlüssel je Sendung,
 * damit der Fortsetzen-Punkt nicht mit dem Live-Sender kollidiert.
 */
private fun archiveWatchTarget(channel: LiveChannelEntity, program: NowPlayingInfo, url: String) = WatchTarget(
    contentKey = "archive_${channel.streamId}_${program.startMillis}",
    sourceType = "LIVE_ARCHIVE",
    title = program.title,
    imageUrl = channel.streamIcon,
    resumeStreamUrl = url,
    subtitle = ChannelGrouping.baseName(channel.name),
)

/** "Staffel 1 · Folge 3 · Titel" bzw. nur der Name, wenn Emby keine Nummern liefert. */
private fun embyEpisodeSubtitle(episode: EmbyItem): String {
    val season = episode.seasonNumber
    val number = episode.episodeNumber
    return if (season != null && number != null) {
        "Staffel $season · Folge $number · ${episode.name}"
    } else {
        episode.name
    }
}

private fun <VM : ViewModel> viewModelFactory(create: () -> VM): ViewModelProvider.Factory =
    object : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T = create() as T
    }
