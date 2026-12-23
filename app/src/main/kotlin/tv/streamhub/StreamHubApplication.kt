package tv.streamhub

import android.app.ActivityManager
import android.app.Application
import coil.ImageLoader
import coil.ImageLoaderFactory
import coil.decode.SvgDecoder
import okhttp3.OkHttpClient
import tv.streamhub.core.apps.InstalledApps
import tv.streamhub.core.autostart.Autostart
import tv.streamhub.core.backup.BackupManager
import tv.streamhub.core.sport.SportRepository
import coil.disk.DiskCache
import coil.imageLoader
import coil.memory.MemoryCache
import tv.streamhub.core.database.ReminderDao
import tv.streamhub.core.description.ExternalPlots
import tv.streamhub.core.diagnostics.EventLog
import tv.streamhub.core.diagnostics.MemoryGuard
import tv.streamhub.core.epg.EpgImportWorker
import tv.streamhub.core.epg.EpgImporter
import tv.streamhub.core.player.DispatcharrLive
import tv.streamhub.core.provider.ProviderManager
import tv.streamhub.core.remote.RemoteControl
import tv.streamhub.core.repository.WatchMarks
import tv.streamhub.core.settings.AppSettingsStore
import tv.streamhub.core.tvhome.WatchNextRow
import tv.streamhub.core.update.AppUpdater
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import tv.streamhub.core.share.SmbShare
import tv.streamhub.core.database.AppDatabase
import tv.streamhub.core.network.NetworkModule
import tv.streamhub.core.repository.EmbyRepository
import tv.streamhub.core.repository.MediaFavoritesRepository
import tv.streamhub.core.repository.SeriesUpdates
import tv.streamhub.core.repository.WatchHistoryRepository
import tv.streamhub.core.repository.XtreamRepository
import tv.streamhub.core.security.CredentialsStore
import tv.streamhub.core.sync.SyncRepository
import tv.streamhub.core.sync.SyncSettingsStore

private const val TV_HOME_DELAY_MS = 1_000L
private const val AUTOSTART_SWITCH_MS = 1_500L

class StreamHubApplication : Application(), ImageLoaderFactory {

    /**
     * Bildspeicher für Plakate, Senderlogos und Emby-Bilder: 300 MB auf der Platte (Coils Standard
     * richtet sich nach dem freien Platz und ist auf dem Fire TV klein), Cache-Header des Servers
     * ignoriert - Plakat-Adressen ändern ihren Inhalt nicht, und manche Logo-Server verbieten das
     * Zwischenspeichern, dann kam jedes Logo bei jedem Scrollen neu aus dem Netz. Kurzes Einblenden
     * statt hartem Aufploppen.
     */
    override fun newImageLoader(): ImageLoader = ImageLoader.Builder(this)
        .memoryCache { MemoryCache.Builder(this).maxSizePercent(imageMemoryShare()).build() }
        .diskCache { DiskCache.Builder().directory(cacheDir.resolve("bilder")).maxSizeBytes(IMAGE_DISK_CACHE_BYTES).build() }
        .respectCacheHeaders(false)
        // Vereinswappen kommen von OpenLigaDB oft als SVG (Wikimedia).
        .components { add(SvgDecoder.Factory()) }
        // Wikimedia beantwortet die Standardkennung von OkHttp mit 403 (am 28.11.2026 geprüft) und
        // verlangt eine eigene Kennung der App - nur dort, alle anderen Bildserver wie bisher.
        .okHttpClient {
            OkHttpClient.Builder()
                .addInterceptor { chain ->
                    val request = chain.request()
                    if (request.url.host.endsWith("wikimedia.org")) {
                        chain.proceed(request.newBuilder().header("User-Agent", "StreamHub/1.0 (Android TV app)").build())
                    } else {
                        chain.proceed(request)
                    }
                }
                .build()
        }
        .crossfade(150)
        .build()

    /** Weniger, wo die Bilder auf den knappen Speicher der App zählen - nachgeladen wird dann von der Platte. */
    private fun imageMemoryShare(): Double {
        val isLowRam = (getSystemService(ACTIVITY_SERVICE) as ActivityManager).isLowRamDevice
        return if (MemoryGuard.imagesOnHeap || isLowRam) 0.12 else 0.20
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (isWatcher) return
        // Die Bilder gibt Coil dann schon von selbst frei. TRIM_MEMORY_UI_HIDDEN ist nur "nicht mehr zu sehen".
        @Suppress("DEPRECATION")
        if (level in TRIM_MEMORY_RUNNING_LOW until TRIM_MEMORY_UI_HIDDEN) MemoryGuard.onSystemLow(level)
    }

    lateinit var credentialsStore: CredentialsStore
        private set

    lateinit var xtreamRepository: XtreamRepository
        private set

    lateinit var embyRepository: EmbyRepository
        private set

    lateinit var watchHistoryRepository: WatchHistoryRepository
        private set

    lateinit var syncRepository: SyncRepository
        private set

    lateinit var mediaFavoritesRepository: MediaFavoritesRepository
        private set

    lateinit var appSettingsStore: AppSettingsStore
        private set

    lateinit var reminderDao: ReminderDao
        private set

    lateinit var sportRepository: SportRepository
        private set

    lateinit var appUpdater: AppUpdater
        private set

    lateinit var syncSettingsStore: SyncSettingsStore
        private set

    lateinit var epgImporter: EpgImporter
        private set

    lateinit var remoteControl: RemoteControl
        private set

    lateinit var seriesUpdates: SeriesUpdates
        private set

    lateinit var watchMarks: WatchMarks
        private set

    lateinit var installedApps: InstalledApps
        private set

    lateinit var backupManager: BackupManager
        private set

    lateinit var providerManager: ProviderManager
        private set

    private lateinit var watchNextRow: WatchNextRow

    /**
     * Lebt so lange wie der Prozess: Der Abgleich beim Verlassen der App darf nicht mit der
     * Activity sterben, sonst ist genau der letzte Wiedergabestand der, der nicht ankommt.
     */
    private val applicationScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /** Stößt einen Abgleich an, ohne auf ihn zu warten. */
    fun syncInBackground() {
        applicationScope.launch { runCatching { syncRepository.syncNow() } }
    }

    /** Beim Verlassen der App: gleich darauf sieht man den Startbildschirm des Fernsehers. */
    fun updateTvHome() {
        applicationScope.launch {
            // Der Player schreibt seinen letzten Stand im selben Moment.
            delay(TV_HOME_DELAY_MS)
            watchNextRow.refresh()
        }
    }

    /** Der Prozess des Autostart-Wächters: braucht nichts von allem hier. */
    private val isWatcher by lazy { Autostart.isWatcherProcess(this) }

    override fun onCreate() {
        super.onCreate()
        if (isWatcher) return
        MemoryGuard.init(dropImages = { imageLoader.memoryCache?.clear() })
        val database = AppDatabase.build(this)
        credentialsStore = CredentialsStore(this)
        appSettingsStore = AppSettingsStore(this)
        val externalPlots = ExternalPlots(
            wikipedia = NetworkModule.createWikipediaApi(),
            tvMaze = NetworkModule.createTvMazeApi(),
            dao = database.externalPlotDao(),
            enabled = { appSettingsStore.settings.first().externalPlots },
        )
        applicationScope.launch { externalPlots.deleteExpired() }
        // Abwarten, bis der Schalter ruht: Android beendet einen Dienst mit Fehler, der abgeschaltet wird, während er noch startet.
        @OptIn(FlowPreview::class)
        applicationScope.launch {
            appSettingsStore.settings.map { it.autostart }.distinctUntilChanged().debounce(AUTOSTART_SWITCH_MS)
                .collect { Autostart.apply(this@StreamHubApplication, it) }
        }
        xtreamRepository = XtreamRepository(
            liveTvDao = database.liveTvDao(),
            epgDao = database.epgDao(),
            listPrefDao = database.listPrefDao(),
            syncDao = database.syncDao(),
            vodDao = database.vodDao(),
            seriesDao = database.seriesDao(),
            apiFactory = { baseUrl -> NetworkModule.createXtreamApi(baseUrl) },
            externalPlots = externalPlots,
            hideSeparators = appSettingsStore.settings.map { it.hideSeparators }.distinctUntilChanged(),
        )
        seriesUpdates = SeriesUpdates(getSharedPreferences("series_updates", MODE_PRIVATE), xtreamRepository)
        installedApps = InstalledApps(this, applicationScope)
        embyRepository = EmbyRepository(
            apiFactory = { baseUrl, jellyfin, clientAuth -> NetworkModule.createEmbyApi(baseUrl, jellyfin, clientAuth) },
        )
        watchHistoryRepository = WatchHistoryRepository(database.watchHistoryDao(), database.syncDao())
        mediaFavoritesRepository = MediaFavoritesRepository(database.mediaFavoriteDao(), database.syncDao())
        watchMarks = WatchMarks(xtreamRepository, embyRepository, watchHistoryRepository, seriesUpdates)
        watchNextRow = WatchNextRow(this, watchHistoryRepository.observeContinueWatching(), appSettingsStore.settings.map { it.tvHomeRow })
        applicationScope.launch { watchNextRow.keepUpdated() }
        syncSettingsStore = SyncSettingsStore(this)
        // Vor allem anderen, was die Server-Adresse liest (Abgleich, Protokoll, Dispatcharr, Update):
        // bestehende Installationen behalten ihren bisherigen Heimserver. Liest nur zwei kleine
        // Einstellungsdateien, ohne Entschlüsseln.
        runBlocking { syncSettingsStore.migrateLegacyDefault { credentialsStore.sources.first().any } }
        // Netzwerkfreigabe: Zugangsdaten bereitlegen, sobald (und wann immer) sie sich ändern -
        // Player und Ordneransicht greifen darüber zu.
        applicationScope.launch { credentialsStore.shareCredentials.collect { SmbShare.configure(it) } }
        DispatcharrLive.init(this, applicationScope, appSettingsStore)
        reminderDao = database.reminderDao()
        sportRepository = SportRepository(this, xtreamRepository, reminderDao)
        epgImporter = EpgImporter(this, database.epgDao(), database.liveTvDao())
        xtreamRepository.extraEpgFor = { streamId -> epgImporter.extraMap.extraFor(streamId) }
        EpgImportWorker.scheduleNightly(this)
        appUpdater = AppUpdater(this, syncSettingsStore)
        syncRepository = SyncRepository(
            watchHistoryDao = database.watchHistoryDao(),
            liveTvDao = database.liveTvDao(),
            syncDao = database.syncDao(),
            mediaFavoriteDao = database.mediaFavoriteDao(),
            listPrefDao = database.listPrefDao(),
            credentialsStore = credentialsStore,
            settingsStore = syncSettingsStore,
            embyToken = { embyRepository.currentToken },
        )
        providerManager = ProviderManager(
            context = this,
            database = database,
            credentialsStore = credentialsStore,
            repository = xtreamRepository,
            syncRepository = syncRepository,
            seriesUpdates = seriesUpdates,
            epgImporter = epgImporter,
        )
        backupManager = BackupManager(
            database = database,
            credentialsStore = credentialsStore,
            appSettingsStore = appSettingsStore,
            syncSettingsStore = syncSettingsStore,
            repository = xtreamRepository,
            embyRepository = embyRepository,
            version = BuildConfig.VERSION_NAME,
        )
        EventLog.init(
            context = this,
            scope = applicationScope,
            settings = syncSettingsStore,
            version = runCatching { packageManager.getPackageInfo(packageName, 0).versionName }.getOrNull().orEmpty(),
            room = { remoteControl.room() },
        )
        remoteControl = RemoteControl(
            appSettingsStore = appSettingsStore,
            syncSettingsStore = syncSettingsStore,
            repository = xtreamRepository,
            epgImporter = epgImporter,
            versionName = runCatching { packageManager.getPackageInfo(packageName, 0).versionName }.getOrNull().orEmpty(),
            scope = applicationScope,
            cacheDir = cacheDir,
        )
    }
}

private const val IMAGE_DISK_CACHE_BYTES = 300L * 1024 * 1024
