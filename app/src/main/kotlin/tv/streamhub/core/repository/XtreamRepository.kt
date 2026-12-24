package tv.streamhub.core.repository

import tv.streamhub.core.database.ChannelVariantPrefEntity
import tv.streamhub.core.database.EpgDao
import tv.streamhub.core.database.EpgExportRow
import tv.streamhub.core.database.EpgProgramEntity
import tv.streamhub.core.database.FavoriteChannelEntity
import tv.streamhub.core.database.ListPrefDao
import tv.streamhub.core.database.ListPrefEntity
import tv.streamhub.core.sport.EpgCandidate
import tv.streamhub.core.database.LiveCategoryEntity
import tv.streamhub.core.database.LiveChannelEntity
import tv.streamhub.core.database.LiveTvDao
import tv.streamhub.core.database.SeriesCategoryEntity
import tv.streamhub.core.database.SyncDao
import tv.streamhub.core.database.SyncTombstoneEntity
import tv.streamhub.core.database.SeriesDao
import tv.streamhub.core.database.SeriesEntity
import tv.streamhub.core.database.VodCategoryEntity
import tv.streamhub.core.database.VodDao
import tv.streamhub.core.database.VodItemEntity
import tv.streamhub.core.description.ExternalPlots
import tv.streamhub.core.description.PlotSource
import tv.streamhub.core.description.TitleKind
import tv.streamhub.core.diagnostics.MemoryGuard
import tv.streamhub.core.livetv.ChannelGroup
import tv.streamhub.core.livetv.ChannelGrouping
import tv.streamhub.core.livetv.ChannelVisibility
import tv.streamhub.core.livetv.FavoriteOrder
import tv.streamhub.core.livetv.M3uParser
import tv.streamhub.core.livetv.M3uPlaylist
import tv.streamhub.core.provider.ProviderIds
import tv.streamhub.core.provider.TvProvider
import androidx.sqlite.db.SimpleSQLiteQuery
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import tv.streamhub.core.database.CatalogSearch
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import tv.streamhub.core.network.SharedTexts
import tv.streamhub.core.network.XtreamApiService
import tv.streamhub.core.network.XtreamLiveStreamDto
import tv.streamhub.core.network.XtreamSeriesDto
import tv.streamhub.core.network.XtreamVodStreamDto
import tv.streamhub.core.network.mapJsonList
import tv.streamhub.core.network.XtreamEpgListingDto
import tv.streamhub.core.network.XtreamLoginResponse
import tv.streamhub.core.network.decodeXtreamText
import tv.streamhub.core.network.toEpochMillisOrNull
import tv.streamhub.core.network.toIntOrZero
import tv.streamhub.core.network.usablePlot
import tv.streamhub.core.network.xtreamInfo
import tv.streamhub.core.security.XtreamCredentials
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.serialization.json.contentOrNull

sealed interface XtreamLoginResult {
    data class Success(val response: XtreamLoginResponse) : XtreamLoginResult
    /** [rejected]: der Anbieter hat geantwortet und abgelehnt - sonst war er nur nicht erreichbar. */
    data class Failure(val message: String, val rejected: Boolean = false) : XtreamLoginResult
}

data class NowPlayingInfo(
    val title: String,
    val description: String?,
    val startMillis: Long,
    val endMillis: Long,
)

/** Ein Sender im Export für die Sprachsteuerung (siehe [XtreamRepository.voiceChannels]). */
data class VoiceChannel(
    val name: String,
    /** Beste bzw. vom Nutzer gewählte Variante - die spielt die App auf Zuruf. */
    val streamId: Int,
    val variantIds: List<Int>,
    val epgIds: List<String>,
    val category: String,
    /** Position in den Favoriten (ab 1), 0 = kein Favorit. */
    val favoriteIndex: Int,
    /** Steht in einer Kategorie, aus der auch Favoriten stammen - dort schaut man. */
    val preferred: Boolean,
    /** Tage Archiv (auch über einen Zwilling in einer anderen Kategorie), 0 = keins. */
    val archiveDays: Int,
    val num: Int?,
)

/** Eine Sendung aus dem vorgeladenen Programm und der Sender (beste Variante), auf dem sie läuft. */
data class ProgramOnChannel(
    val channel: LiveChannelEntity,
    val program: NowPlayingInfo,
)

data class SeriesEpisodeInfo(
    val episodeId: String,
    val title: String,
    val season: Int,
    val episodeNum: Int,
    val containerExtension: String,
) {
    /** Staffel und Folge - gleich in allen Fassungen der Serie; null, wenn der Anbieter die Folge nicht nummeriert. */
    val code: String? get() = if (episodeNum > 0) "$season|$episodeNum" else null
}

data class SeriesDetail(
    val episodesBySeason: Map<Int, List<SeriesEpisodeInfo>>,
    val plot: String? = null,
    val posterUrl: String? = null,
    val backdropUrl: String? = null,
    val genre: String? = null,
    val releaseDate: String? = null,
    val youtubeTrailerId: String? = null,
    /** Gesetzt, wenn [plot] nicht vom Anbieter stammt. */
    val plotSource: PlotSource? = null,
) {
    fun episodes(): List<SeriesEpisodeInfo> = episodesBySeason.values.flatten()
}

data class VodDetail(
    val plot: String?,
    val posterUrl: String?,
    val backdropUrl: String?,
    val genre: String?,
    val releaseDate: String?,
    val duration: String?,
    val youtubeTrailerId: String?,
    /** Regie und Darsteller, wie das Panel sie liefert (kommagetrennt) - nicht jeder Anbieter füllt sie. */
    val director: String? = null,
    val cast: String? = null,
    /** Gesetzt, wenn [plot] nicht vom Anbieter stammt. */
    val plotSource: PlotSource? = null,
    /** Auflösung, Ton und Datenrate der Datei, wenn der Anbieter sie nennt - unterscheidet Fassungen desselben Films. */
    val quality: String? = null,
) {
    companion object {
        /** Der Abruf ist gescheitert: Titel und Plakat aus dem Katalog bleiben, Angaben gibt es keine. */
        val EMPTY = VodDetail(null, null, null, null, null, null, null)
    }
}

/**
 * Single Source of Truth für Live-TV/VOD/Serien: orchestriert Xtream-API <-> Room-Cache.
 *
 * Mehrere Fernsehanbieter laufen nebeneinander: jeder hat seinen Platz und seine [Session], und an
 * jeder Nummer lässt sich ablesen, zu wem sie gehört (siehe [ProviderIds]). Nummern und Kennungen,
 * die hier hinein- und herausgehen, tragen den Platz immer schon in sich; nur für die Abfragen beim
 * Anbieter und seine Adressen werden sie zurückgerechnet.
 */
class XtreamRepository(
    private val liveTvDao: LiveTvDao,
    private val epgDao: EpgDao,
    private val listPrefDao: ListPrefDao,
    private val syncDao: SyncDao,
    private val vodDao: VodDao,
    private val seriesDao: SeriesDao,
    private val apiFactory: (baseUrl: String) -> XtreamApiService,
    private val externalPlots: ExternalPlots,
    /** Einstellung "Trennzeilen ausblenden" (siehe ChannelSeparators). */
    private val hideSeparators: Flow<Boolean> = flowOf(true),
    private val playlistClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .build(),
) {
    /** Was zu einem verbundenen Anbieter gehört. */
    private class Session(
        val slot: Int,
        val credentials: XtreamCredentials,
        /** null bei einer M3U-Liste: die hat keine Xtream-Schnittstelle, alle Abfragen dorthin liefern nichts. */
        val api: XtreamApiService?,
        /** Aus server_info beim Login - die Archiv-Adresse braucht die Startzeit in Serverzeit. */
        @Volatile var serverTimeZone: TimeZone?,
    ) {
        /** M3U-Liste: Sender-Nummer → Adresse. null = noch nicht aus der Datenbank gelesen. */
        @Volatile var playlistUrls: Map<Int, String>? = null

        @Volatile var accountInfo: AccountInfo? = null

        // Sync-Guard: Home synct beim Kaltstart, danach würden Filme-/Serien-ViewModels denselben
        // 10k+-Katalog gleich noch einmal ziehen. Fehlgeschlagene Syncs setzen den Stempel nicht.
        @Volatile var lastVodSyncAt = 0L
        @Volatile var lastSeriesSyncAt = 0L
        @Volatile var lastLiveSyncAt = 0L
    }

    @Volatile
    private var sessions: List<Session> = emptyList()

    private val _providers = MutableStateFlow<List<TvProvider>>(emptyList())

    /** Die verbundenen Anbieter, in der Reihenfolge, in der sie eingerichtet wurden. */
    val providers: StateFlow<List<TvProvider>> = _providers.asStateFlow()

    /** Zeitzone des Servers je Konto - beim Anmelden bekannt, bevor der Anbieter seinen Platz hat. */
    private val serverTimeZones = ConcurrentHashMap<String, TimeZone>()

    /** Hält das Ablegen eines Katalogs und das Entfernen eines Anbieters auseinander. */
    private val catalogLock = Mutex()

    private fun sessionAt(slot: Int): Session? = sessions.firstOrNull { it.slot == slot }

    /** Der Anbieter, zu dem dieser Sender, Film oder diese Serie gehört. */
    private fun sessionOf(id: Int): Session? = sessionAt(ProviderIds.slotOf(id))

    /**
     * Name des Anbieters für die Anzeige - nur, wenn es mehrere gibt. Mit einem einzigen sieht alles
     * aus wie immer.
     */
    fun providerLabel(slot: Int): String? = providerLabels(_providers.value)[slot]

    /** Wie [providerLabel], als Flow: Platz → Name, leer bei nur einem Anbieter. */
    fun observeProviderLabels(): Flow<Map<Int, String>> =
        _providers.map(::providerLabels).distinctUntilChanged()

    private fun providerLabels(providers: List<TvProvider>): Map<Int, String> =
        if (providers.size > 1) TvProvider.labels(providers) else emptyMap()

    /** Kategorien nach Anbieter geordnet; innerhalb eines Anbieters bleibt die Reihenfolge, wie sie ist. */
    private fun <T> Flow<List<T>>.byProvider(categoryId: (T) -> String): Flow<List<T>> =
        combine(this, _providers) { items, providers ->
            if (providers.size < 2) return@combine items
            val order = providers.withIndex().associate { (index, provider) -> provider.slot to index }
            items.sortedBy { order[ProviderIds.slotOf(categoryId(it))] ?: Int.MAX_VALUE }
        }

    /** archiveKey → Sender mit Archiv. Nach jedem Katalog-Abgleich verworfen (siehe [syncLiveCatalog]). */
    @Volatile
    private var archiveIndex: Map<String, LiveChannelEntity>? = null

    /**
     * Sender, deren Programm aus der zweiten Quelle kommt (core/epg/ExtraEpg): Sender-ID → Kennung
     * dort. Beim Abgleich der Senderliste angewandt, sonst wäre die Zuordnung bis zum nächsten
     * Programm-Import weg.
     */
    var extraEpgFor: (streamId: Int) -> String? = { null }

    /** Zugangsdaten gesetzt - der EPG-Import im Hintergrund kann auch ohne geöffnete App laufen. */
    val isBound: Boolean get() = sessions.isNotEmpty()

    private fun isFresh(lastSyncAt: Long): Boolean =
        lastSyncAt > 0 && System.currentTimeMillis() - lastSyncAt < SYNC_MIN_INTERVAL_MS

    /** Mit diesen Anbietern arbeiten. Wer schon verbunden ist und sich nicht geändert hat, bleibt es. */
    @Synchronized
    fun bind(providers: List<TvProvider>) {
        val before = sessions
        sessions = providers.map { provider ->
            before.firstOrNull { it.slot == provider.slot && it.credentials == provider.credentials } ?: Session(
                slot = provider.slot,
                credentials = provider.credentials,
                api = if (provider.credentials.isPlaylist) null else apiFactory(provider.credentials.serverUrl),
                serverTimeZone = serverTimeZones[provider.accountKey],
            )
        }
        // Anderes Konto auf demselben Platz: dieselbe Nummer ist dort ein anderer Film.
        val sameAccounts = before.all { old ->
            sessionAt(old.slot)?.credentials?.let { it.serverUrl == old.credentials.serverUrl && it.username == old.credentials.username } == true
        }
        if (!sameAccounts) clearVodDetails()
        _providers.value = providers
    }

    /**
     * Anbieter vergessen und dabei [cleanUp] ausführen (seine Einträge löschen) - so, dass ein gerade
     * laufender Abgleich seinen Katalog danach nicht wieder hineinschreibt.
     */
    suspend fun forget(slot: Int, cleanUp: suspend () -> Unit) = catalogLock.withLock {
        bind(_providers.value.filterNot { it.slot == slot })
        cleanUp()
        archiveIndex = null
    }

    /** Katalog von [session] ablegen - außer sie wurde inzwischen entfernt oder bekam einen anderen Zugang. */
    private suspend fun store(session: Session, write: suspend () -> Unit) = catalogLock.withLock {
        if (sessions.none { it.slot == session.slot && it.credentials == session.credentials }) {
            throw IOException("Der Zugang wurde inzwischen geändert.")
        }
        write()
    }

    /** M3U-Liste laden und prüfen, ohne etwas abzulegen - siehe [adoptPlaylist]. */
    suspend fun checkPlaylist(credentials: XtreamCredentials): Result<M3uPlaylist> =
        runCatching { downloadPlaylist(credentials.playlistUrl.orEmpty()) }.mapCatching { playlist ->
            if (playlist.entries.isEmpty()) throw IOException("Die Liste enthält keine Sender.")
            playlist
        }

    /** Eine geprüfte Liste als Senderliste des Anbieters auf diesem Platz übernehmen. */
    suspend fun adoptPlaylist(slot: Int, playlist: M3uPlaylist) = catalogLock.withLock { storePlaylist(slot, playlist) }

    private suspend fun downloadPlaylist(url: String): M3uPlaylist = withContext(Dispatchers.IO) {
        val request = Request.Builder().url(url).header("User-Agent", "StreamHub (Android TV app)").build()
        playlistClient.newCall(request).execute().use { response ->
            if (!response.isSuccessful) throw IOException("Die Liste antwortet mit ${response.code}.")
            val body = response.body ?: throw IOException("Die Liste ist leer.")
            M3uParser.parse(body.charStream().buffered())
        }
    }

    private suspend fun storePlaylist(slot: Int, playlist: M3uPlaylist) {
        val taken = HashSet<Int>()
        val maxId = if (slot == ProviderIds.FIRST_SLOT) Int.MAX_VALUE else ProviderIds.MAX_EXTRA_ORIGINAL
        val categories = LinkedHashMap<String, LiveCategoryEntity>()
        val channels = playlist.entries.mapIndexed { index, entry ->
            val group = entry.group ?: UNGROUPED
            val categoryId = ProviderIds.text(slot, group)
            categories.getOrPut(group) { LiveCategoryEntity(categoryId = categoryId, categoryName = group) }
            val id = ProviderIds.id(slot, M3uParser.stableId(entry.url, taken, maxId).also { taken += it })!!
            LiveChannelEntity(
                streamId = id,
                name = entry.name,
                categoryId = categoryId,
                streamIcon = entry.logo,
                num = index + 1,
                epgChannelId = extraEpgFor(id) ?: entry.tvgId?.let { ProviderIds.text(slot, it) },
                streamUrl = entry.url,
            )
        }
        liveTvDao.replaceCatalog(slot, categories.values.toList(), channels)
        // Eine Liste hat keine Filme und Serien - war auf diesem Platz vorher ein Xtream-Zugang, gehen seine mit.
        vodDao.replaceCatalog(slot, emptyList(), emptyList())
        seriesDao.replaceCatalog(slot, emptyList(), emptyList())
        archiveIndex = null
        sessionAt(slot)?.takeIf { it.credentials.isPlaylist }?.let { session ->
            session.playlistUrls = channels.associate { it.streamId to it.streamUrl!! }
            session.lastLiveSyncAt = System.currentTimeMillis()
        }
    }

    /** Zugang prüfen. Verbunden wird erst mit [bind], wenn er gespeichert ist und seinen Platz hat. */
    suspend fun login(credentials: XtreamCredentials): XtreamLoginResult {
        return try {
            val api = apiFactory(credentials.serverUrl)
            val response = api.login(credentials.username, credentials.password)
            if (response.userInfo?.auth == 1) {
                response.serverInfo?.timezone?.let(::resolveTimeZone)?.let { zone ->
                    serverTimeZones[TvProvider.accountKey(credentials)] = zone
                    sessions.firstOrNull { it.credentials == credentials }?.serverTimeZone = zone
                }
                XtreamLoginResult.Success(response)
            } else {
                XtreamLoginResult.Failure(
                    response.userInfo?.status ?: "Zugangsdaten wurden vom Server abgelehnt.",
                    rejected = true,
                )
            }
        } catch (e: Exception) {
            XtreamLoginResult.Failure(e.message ?: "Verbindung zum Server fehlgeschlagen.")
        }
    }

    /** Abo beim Anbieter: Status, Ablauf (Epoch-Millis, null = unbegrenzt) und Verbindungen. */
    data class AccountInfo(
        val status: String?,
        val expiresAt: Long?,
        val maxConnections: Int?,
        val activeConnections: Int?,
        val fetchedAt: Long,
    )

    /** Zuletzt geholte Kontodaten je Platz. */
    val accountInfo: Map<Int, AccountInfo>
        get() = sessions.mapNotNull { session -> session.accountInfo?.let { session.slot to it } }.toMap()

    /**
     * Kontodaten aller Anbieter neu holen (player_api.php ohne action - keine Stream-Verbindung).
     * Ergebnis je Platz; wer fehlt, war nicht erreichbar oder ist eine M3U-Liste.
     */
    suspend fun refreshAccountInfo(): Map<Int, AccountInfo> = coroutineScope {
        sessions.map { session -> async { fetchAccountInfo(session)?.let { session.slot to it } } }.awaitAll().filterNotNull().toMap()
    }

    private suspend fun fetchAccountInfo(session: Session): AccountInfo? {
        val api = session.api ?: return null
        val creds = session.credentials
        val user = runCatching { api.login(creds.username, creds.password).userInfo }.getOrNull() ?: return null
        return AccountInfo(
            status = user.status,
            expiresAt = user.expDate?.trim()?.toLongOrNull()?.takeIf { it > 0 }?.times(1000),
            maxConnections = user.maxConnections?.trim()?.toIntOrNull(),
            activeConnections = user.activeConnections?.trim()?.toIntOrNull(),
            fetchedAt = System.currentTimeMillis(),
        ).also { session.accountInfo = it }
    }

    // ---------- Abgleich über alle Anbieter ----------

    /**
     * Fasst die Abgleiche der einzelnen Anbieter zusammen: gescheitert nur, wenn keiner geantwortet
     * hat. Sonst Erfolg - mit den Ausfällen als "Name: Grund", denn deren alter Katalog steht noch da.
     */
    private fun summarize(results: List<Pair<Session, Result<Unit>>>): Result<List<String>> {
        if (results.isEmpty()) return Result.failure(IllegalStateException("Nicht eingeloggt"))
        val failed = results.mapNotNull { (session, result) -> result.exceptionOrNull()?.let { session to it } }
        if (failed.isEmpty()) return Result.success(emptyList())
        if (results.size == 1) return Result.failure(failed.first().second)
        val labels = TvProvider.labels(_providers.value)
        val problems = failed.map { (session, e) -> "${labels[session.slot] ?: "Anbieter"}: ${e.message ?: "nicht erreichbar"}" }
        return if (failed.size == results.size) Result.failure(IOException(problems.joinToString("\n"))) else Result.success(problems)
    }

    // ---------- Live TV ----------

    fun observeCategories(): Flow<List<LiveCategoryEntity>> = liveTvDao.observeCategories().byProvider { it.categoryId }

    fun observeChannels(categoryId: String): Flow<List<LiveChannelEntity>> =
        liveTvDao.observeChannels(categoryId)

    /** Senderlisten neu laden - alle Anbieter zugleich, damit einer, der hängt, die anderen nicht aufhält. */
    suspend fun syncLiveCatalog(): Result<List<String>> = syncLiveCatalog(sessions)

    private suspend fun syncLiveCatalog(sessions: List<Session>): Result<List<String>> = coroutineScope {
        summarize(sessions.map { session -> async(Dispatchers.IO) { session to syncLive(session) } }.awaitAll())
    }

    private suspend fun syncLive(session: Session): Result<Unit> {
        val slot = session.slot
        val creds = session.credentials
        // Eine leere Antwort (Anbieter kurz gestört) soll die Senderliste nicht leeren.
        val api = session.api ?: return checkPlaylist(creds).mapCatching { playlist -> store(session) { storePlaylist(slot, playlist) } }
        return try {
            val categoriesDto = api.getLiveCategories(creds.username, creds.password)
            MemoryGuard.makeRoom("Senderliste")
            val texts = SharedTexts()
            val categories = categoriesDto.map {
                LiveCategoryEntity(categoryId = ProviderIds.text(slot, it.categoryId), categoryName = it.categoryName)
            }
            val channels = api.getLiveStreams(creds.username, creds.password).mapJsonList(XtreamLiveStreamDto.serializer()) { dto ->
                val categoryId = dto.categoryId ?: return@mapJsonList null
                val id = ProviderIds.id(slot, dto.streamId) ?: return@mapJsonList null
                LiveChannelEntity(
                    streamId = id,
                    name = dto.name,
                    categoryId = texts.of(ProviderIds.text(slot, categoryId)),
                    streamIcon = dto.streamIcon,
                    num = dto.num,
                    hasArchive = dto.tvArchive.toIntOrZero() > 0,
                    archiveDays = dto.tvArchiveDuration.toIntOrZero(),
                    epgChannelId = extraEpgFor(id)
                        ?: dto.epgChannelId?.contentOrNull?.trim()?.takeIf { it.isNotEmpty() }?.let { ProviderIds.text(slot, it) },
                )
            }
            store(session) { liveTvDao.replaceCatalog(slot, categories, channels) }
            archiveIndex = null
            session.lastLiveSyncAt = System.currentTimeMillis()
            Result.success(Unit)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun channelCount(): Int = liveTvDao.channelCount()

    /**
     * Für den nächtlichen EPG-Import: Senderliste nur neu laden, wenn sie in diesem Prozess noch
     * nicht (oder vor mehr als [maxAgeMs]) geladen wurde - oder noch keine EPG-Kennungen kennt.
     */
    suspend fun syncLiveCatalogIfStale(maxAgeMs: Long): Result<List<String>> {
        val now = System.currentTimeMillis()
        val withEpgIds = liveTvDao.epgChannelIds().mapTo(HashSet()) { ProviderIds.slotOf(it) }
        val stale = sessions.filterNot { it.lastLiveSyncAt > 0 && now - it.lastLiveSyncAt < maxAgeMs && it.slot in withEpgIds }
        return if (stale.isEmpty()) Result.success(emptyList()) else syncLiveCatalog(stale)
    }

    // ---------- Favoriten ----------

    fun observeFavoriteIds(): Flow<List<Int>> = liveTvDao.observeFavoriteIds()

    suspend fun hasFavorites(): Boolean = liveTvDao.favoriteCount() > 0

    suspend fun toggleFavorite(streamId: Int) = toggleFavorite(listOf(streamId))

    /**
     * Favorit gilt für den Sender, nicht für eine einzelne Qualitätsvariante: ist irgendeine der
     * [variantIds] Favorit, werden alle entfernt - sonst wird die erste (beste) hinzugefügt.
     */
    suspend fun toggleFavorite(variantIds: List<Int>) {
        val now = System.currentTimeMillis()
        val favored = variantIds.filter { liveTvDao.isFavorite(it) }
        if (favored.isNotEmpty()) {
            favored.forEach { streamId ->
                liveTvDao.removeFavorite(streamId)
                // Grabstein, sonst holt der nächste Geräteabgleich den Favoriten wieder her.
                syncDao.addTombstone(SyncTombstoneEntity(SyncTombstoneEntity.KIND_FAVORITE, streamId.toString(), now))
            }
        } else {
            variantIds.firstOrNull()?.let { streamId ->
                liveTvDao.addFavorite(FavoriteChannelEntity(streamId = streamId, addedAt = now))
                syncDao.removeTombstone(SyncTombstoneEntity.KIND_FAVORITE, streamId.toString())
            }
        }
    }

    /**
     * Favorit an/aus für den ganzen Sender, zu dem diese Variante gehört - die Startseite kennt nur
     * die gespielte Variante, der Favorit gilt aber für alle (siehe [toggleFavorite]).
     */
    suspend fun toggleFavoriteChannelOf(streamId: Int) {
        val group = channelGroupsInCategoryOf(streamId).firstOrNull { it.contains(streamId) }
        toggleFavorite(group?.variants?.map { it.streamId } ?: listOf(streamId))
    }

    // ---------- Senderdubletten / Qualitätsvarianten (siehe ChannelGrouping) ----------

    /** groupKey → streamId der vom Nutzer gewählten Variante. */
    fun observeVariantPrefs(): Flow<Map<String, Int>> =
        liveTvDao.observeVariantPrefs().map { prefs -> prefs.associate { it.groupKey to it.streamId } }

    private suspend fun variantPrefs(): Map<String, Int> =
        liveTvDao.variantPrefs().associate { it.groupKey to it.streamId }

    suspend fun rememberVariant(channel: LiveChannelEntity) {
        liveTvDao.setVariantPref(
            ChannelVariantPrefEntity(
                groupKey = ChannelGrouping.groupKey(channel),
                streamId = channel.streamId,
                updatedAt = System.currentTimeMillis(),
            ),
        )
    }

    /** Kategorien für die Auswahl in der Senderliste des Players: ohne ausgeblendete, angeheftete zuerst. */
    suspend fun visibleLiveCategories(): List<LiveCategoryEntity> {
        val prefs = listPrefDao.all().associateBy { it.key }
        val visible = observeCategories().first()
            .filterNot { prefs[ListPrefEntity.categoryKey(it.categoryId)]?.hidden == true }
        val pinned = visible
            .mapNotNull { category -> prefs[ListPrefEntity.categoryKey(category.categoryId)]?.takeIf { it.pinned }?.let { category to it.updatedAt } }
            .sortedBy { it.second }
            .map { it.first }
        return pinned + (visible - pinned.toSet())
    }

    /** Sender einer Kategorie für die Senderliste des Players - Dubletten zusammengefasst, ohne ausgeblendete. */
    suspend fun channelGroupsInCategory(categoryId: String): List<ChannelGroup> {
        val visibility = channelVisibility()
        return ChannelGrouping.group(liveTvDao.observeChannels(categoryId).first(), variantPrefs()).filter(visibility::shows)
    }

    /** Zapp-Liste für den Player: die Kategorie des laufenden Senders, Dubletten zusammengefasst. */
    suspend fun channelGroupsInCategoryOf(streamId: Int): List<ChannelGroup> =
        ChannelGrouping.group(liveTvDao.channelsInCategoryOf(streamId), variantPrefs())

    /**
     * Zapp-Liste je nach Einstieg: die Favoriten oder die Kategorie des laufenden Senders - dort
     * ohne ausgeblendete Sender (bei den Favoriten zählt die ausdrückliche Wahl).
     */
    suspend fun zapGroupsFor(streamId: Int, favorites: Boolean): List<ChannelGroup> {
        if (favorites) return favoriteChannelGroups()
        return channelGroupsInCategoryOf(streamId).filter(channelVisibility()::shows)
    }

    // ---------- Eigene Ordnung: ausblenden, anheften ----------

    fun observeListPrefs(): Flow<Map<String, ListPrefEntity>> =
        listPrefDao.observeAll().map { list -> list.associateBy { it.key } }

    fun observeChannelVisibility(): Flow<ChannelVisibility> =
        combine(listPrefDao.observeAll(), hideSeparators, ::visibilityOf)

    private suspend fun channelVisibility(): ChannelVisibility = visibilityOf(listPrefDao.all(), hideSeparators.first())

    private fun visibilityOf(prefs: List<ListPrefEntity>, hideSeparators: Boolean) =
        ChannelVisibility(prefs.filter { it.hidden }.mapTo(HashSet()) { it.key }, hideSeparators)

    suspend fun setHidden(key: String, label: String, hidden: Boolean) {
        val current = listPrefDao.get(key)
        listPrefDao.upsert(
            ListPrefEntity(key, hidden = hidden, pinned = current?.pinned ?: false, label = label, updatedAt = System.currentTimeMillis()),
        )
    }

    suspend fun setPinned(key: String, label: String, pinned: Boolean) {
        val current = listPrefDao.get(key)
        listPrefDao.upsert(
            ListPrefEntity(key, hidden = current?.hidden ?: false, pinned = pinned, label = label, updatedAt = System.currentTimeMillis()),
        )
    }

    suspend fun favoriteChannelGroups(): List<ChannelGroup> =
        ChannelGrouping.markTwins(favoriteGroups(sortedFavorites(), liveTvDao.favoritePool(), variantPrefs()), providerLabels(_providers.value))

    fun observeFavoriteGroups(): Flow<List<ChannelGroup>> =
        combine(
            liveTvDao.observeFavoriteChannels(),
            liveTvDao.observeFavoritePool(),
            observeVariantPrefs(),
            observeFavoriteOrder(),
            observeProviderLabels(),
        ) { favorites, pool, prefs, order, labels ->
            ChannelGrouping.markTwins(favoriteGroups(FavoriteOrder.sort(favorites, order) { it.streamId }, pool, prefs), labels)
        }

    private fun observeFavoriteOrder(): Flow<List<Int>> =
        listPrefDao.observeAll()
            .map { prefs -> FavoriteOrder.parse(prefs.firstOrNull { it.key == ListPrefEntity.FAVORITE_ORDER_KEY }?.label) }
            .distinctUntilChanged()

    private suspend fun favoriteOrder(): List<Int> =
        FavoriteOrder.parse(listPrefDao.get(ListPrefEntity.FAVORITE_ORDER_KEY)?.label)

    /** Die gemerkten Favoriten in der eigenen Reihenfolge, ohne die in der des Hinzufügens. */
    private suspend fun sortedFavorites(): List<LiveChannelEntity> =
        FavoriteOrder.sort(liveTvDao.favoriteChannels(), favoriteOrder()) { it.streamId }

    /** Lieblingssender umsortiert: alle in ihrer neuen Reihenfolge, je Sender eine beliebige Variante. */
    suspend fun arrangeFavorites(streamIds: List<Int>) {
        val order = FavoriteOrder.toSave(
            arranged = streamIds,
            groups = favoriteChannelGroups(),
            previous = favoriteOrder(),
            favorites = liveTvDao.favoriteEntries().mapTo(HashSet()) { it.streamId },
        )
        if (order.isEmpty()) return
        listPrefDao.upsert(
            ListPrefEntity(
                key = ListPrefEntity.FAVORITE_ORDER_KEY,
                hidden = false,
                pinned = false,
                label = FavoriteOrder.format(order),
                updatedAt = System.currentTimeMillis(),
            ),
        )
    }

    /** Favoriten in ihrer Reihenfolge, jeder zum ganzen Sender ergänzt; Varianten desselben Senders nur einmal. */
    private fun favoriteGroups(
        favorites: List<LiveChannelEntity>,
        pool: List<LiveChannelEntity>,
        prefs: Map<String, Int>,
    ): List<ChannelGroup> {
        val groups = ChannelGrouping.group(pool, prefs)
        val seen = HashSet<String>()
        return favorites.mapNotNull { favorite -> groups.firstOrNull { it.contains(favorite.streamId) } }
            .filter { seen.add(it.key) }
    }

    /** "Jetzt läuft" pro Kanal - bewusst live/ungecached, da sich EPG-Daten laufend ändern. */
    /** Einzelner Sender - für den Archiv-Knopf im Player (hat er ein Archiv, und wie weit zurück). */
    suspend fun channel(streamId: Int): LiveChannelEntity? = liveTvDao.channel(streamId)

    private suspend fun archiveIndex(): Map<String, LiveChannelEntity> =
        archiveIndex ?: liveTvDao.archiveChannels()
            .groupBy { ChannelGrouping.archiveKey(it) }
            // Mehrere Kandidaten: der mit der längsten Reichweite, bei Gleichstand die beste Qualität.
            .mapValues { (_, list) -> list.maxWith(compareBy({ it.archiveDays }, { ChannelGrouping.score(it.name) })) }
            .also { archiveIndex = it }

    /**
     * Woher das Archiv für diesen Sender kommt: von ihm selbst, oder von demselben Sender in einer
     * anderen Kategorie - bei diesem Anbieter meist die HEVC-Variante, deine Favoriten haben selbst
     * keins. null = nirgends ein Archiv.
     */
    suspend fun archiveSourceFor(channel: LiveChannelEntity): LiveChannelEntity? =
        if (channel.hasArchive) channel else archiveIndex()[ChannelGrouping.archiveKey(channel)]

    /** [archiveSourceFor] für viele Sender auf einmal: streamId → Archivquelle (nur die mit Archiv). */
    suspend fun archiveSourcesFor(channels: List<LiveChannelEntity>): Map<Int, LiveChannelEntity> {
        val index = archiveIndex()
        return channels.mapNotNull { channel ->
            val source = if (channel.hasArchive) channel else index[ChannelGrouping.archiveKey(channel)]
            source?.let { channel.streamId to it }
        }.toMap()
    }

    private fun EpgProgramEntity.toNowPlayingInfo() = NowPlayingInfo(
        title = title,
        // Episodentitel als erste Zeile - die Anbieter-API kennt keinen eigenen, dort steht er
        // (wenn überhaupt) ebenfalls in der Beschreibung.
        description = listOfNotNull(subtitle, description).joinToString("\n").takeIf { it.isNotEmpty() },
        startMillis = startMillis,
        endMillis = endMillis,
    )

    private suspend fun epgIdOf(streamId: Int): String? = liveTvDao.channel(streamId)?.epgChannelId

    /** Was gerade läuft, aus dem vorgeladenen Programm - null, wenn dort nichts steht. */
    private suspend fun localNowPlaying(streamId: Int): NowPlayingInfo? {
        val id = epgIdOf(streamId) ?: return null
        return epgDao.programAt(id, System.currentTimeMillis())?.toNowPlayingInfo()
    }

    suspend fun fetchNowPlaying(streamId: Int): NowPlayingInfo? {
        localNowPlaying(streamId)?.let { return it }
        val session = sessionOf(streamId) ?: return null
        val api = session.api ?: return null
        val creds = session.credentials
        return try {
            val response = api.getShortEpg(creds.username, creds.password, streamId = ProviderIds.originalOf(streamId), limit = 1)
            response.epgListings.firstOrNull()?.toNowPlayingInfo()
        } catch (e: Exception) {
            null
        }
    }

    /** Mehrere kommende Sendungen pro Kanal fürs EPG-Grid (statt nur "jetzt läuft"). */
    suspend fun fetchEpgPrograms(streamId: Int, limit: Int = 8): List<NowPlayingInfo> {
        epgIdOf(streamId)?.let { id ->
            val now = System.currentTimeMillis()
            val local = epgDao.programs(id, now, now + LOCAL_GRID_SPAN_MS)
            if (local.isNotEmpty()) return local.map { it.toNowPlayingInfo() }
        }
        val session = sessionOf(streamId) ?: return emptyList()
        val api = session.api ?: return emptyList()
        val creds = session.credentials
        return try {
            val response = api.getShortEpg(creds.username, creds.password, streamId = ProviderIds.originalOf(streamId), limit = limit)
            response.epgListings.mapNotNull { it.toNowPlayingInfo() }
        } catch (e: Exception) {
            emptyList()
        }
    }

    private fun XtreamEpgListingDto.toNowPlayingInfo(): NowPlayingInfo? {
        val title = decodeXtreamText(title) ?: return null
        val start = startTimestamp?.toLongOrNull()?.times(1000) ?: return null
        val end = stopTimestamp?.toLongOrNull()?.times(1000) ?: return null
        return NowPlayingInfo(title, decodeXtreamText(description), start, end)
    }

    /**
     * Sendungen, die im Archiv des Senders liegen: alles, was innerhalb der Archiv-Reichweite
     * bereits begonnen hat - die laufende Sendung eingeschlossen, die lässt sich von vorn ansehen.
     * Neueste zuerst.
     */
    suspend fun fetchArchivePrograms(streamId: Int, days: Int): List<NowPlayingInfo> {
        val now = System.currentTimeMillis()
        val oldest = now - days.coerceAtLeast(1) * 24L * 60 * 60 * 1000
        return fetchEpgTable(streamId)
            .filter { it.startMillis in oldest..now }
            .sortedByDescending { it.startMillis }
            .take(ARCHIVE_PROGRAM_LIMIT)
    }

    /**
     * Volle EPG-Tabelle eines Senders, aufsteigend nach Beginn - Vergangenheit UND Zukunft. Für
     * Archiv-Sender im Programmraster, das man tageweise zurückblättern kann. Doppelte Einträge
     * (kommen bei manchen Panels vor) fallen über die Startzeit heraus.
     */
    suspend fun fetchEpgTable(streamId: Int): List<NowPlayingInfo> {
        val session = sessionOf(streamId) ?: return emptyList()
        val api = session.api ?: return emptyList()
        val creds = session.credentials
        return try {
            api.getEpgTable(creds.username, creds.password, ProviderIds.originalOf(streamId))
                .epgListings
                .mapNotNull { it.toNowPlayingInfo() }
                .distinctBy { it.startMillis }
                .sortedBy { it.startMillis }
        } catch (e: Exception) {
            emptyList()
        }
    }

    /**
     * Archiv-Adresse im gängigen Xtream-Schema:
     * `/timeshift/{user}/{pass}/{minuten}/{yyyy-MM-dd:HH-mm}/{id}.ts`
     *
     * Die Startzeit erwartet der Server in SEINER Zeitzone - sie kommt aus `server_info`. Fehlt sie,
     * bleibt es bei der Gerätezeit; solange Gerät und Panel in derselben Zeitzone stehen, ist das
     * dasselbe. (Manche Panels kennen stattdessen nur
     * `/streaming/timeshift.php?username=…&password=…&stream=…&start=…&duration=…` - dann muss hier
     * umgestellt werden.)
     */
    fun buildTimeshiftUrl(streamId: Int, startMillis: Long, endMillis: Long): String? {
        val session = sessionOf(streamId) ?: return null
        val creds = session.credentials
        val minutes = ((endMillis - startMillis) / 60_000L).toInt().coerceAtLeast(1)
        val format = SimpleDateFormat("yyyy-MM-dd:HH-mm", Locale.US)
        session.serverTimeZone?.let { format.timeZone = it }
        val base = creds.serverUrl.trimEnd('/')
        val id = ProviderIds.originalOf(streamId)
        return "$base/timeshift/${creds.username}/${creds.password}/$minutes/${format.format(Date(startMillis))}/$id.ts"
    }

    /**
     * "Europe/Berlin" → Zeitzone. `TimeZone.getTimeZone` liefert bei unbekannter Kennung
     * stillschweigend GMT - das wäre zwei Stunden daneben, deshalb die Gegenprobe.
     */
    private fun resolveTimeZone(id: String): TimeZone? {
        val trimmed = id.trim()
        if (trimmed.isEmpty()) return null
        return TimeZone.getTimeZone(trimmed).takeIf { it.id.equals(trimmed, ignoreCase = true) }
    }

    /** Baut die direkte Live-Stream-URL nach Xtream-Schema: /live/{user}/{pass}/{id}.ts */
    fun buildStreamUrl(streamId: Int): String? {
        val session = sessionOf(streamId) ?: return null
        val creds = session.credentials
        if (creds.isPlaylist) {
            // Einmal je Prozess aus der Datenbank - klein (nur Nummer + Adresse), danach im Speicher.
            val urls = session.playlistUrls ?: runBlocking(Dispatchers.IO) {
                liveTvDao.streamUrls().filter { ProviderIds.slotOf(it.streamId) == session.slot }.associate { it.streamId to it.streamUrl }
            }.also { session.playlistUrls = it }
            return urls[streamId]
        }
        val base = creds.serverUrl.trimEnd('/')
        return "$base/live/${creds.username}/${creds.password}/${ProviderIds.originalOf(streamId)}.ts"
    }

    // ---------- VOD (Filme) ----------

    fun observeVodCategories(): Flow<List<VodCategoryEntity>> = vodDao.observeCategories().byProvider { it.categoryId }

    /** Jeder Film einmal, auch wenn der Anbieter ihn mehrfach führt - gilt für alle Filmlisten hier (siehe [FilmVersions]). */
    private fun Flow<List<VodItemEntity>>.collapsed(): Flow<List<VodItemEntity>> =
        combine(vodDao.observeCategories().map(::categoryNames).distinctUntilChanged(), FilmVersions::collapse).flowOn(Dispatchers.Default)

    private fun categoryNames(categories: List<VodCategoryEntity>): Map<String, String> =
        categories.associate { it.categoryId to it.categoryName }

    fun observeVodItems(categoryId: String): Flow<List<VodItemEntity>> = vodDao.observeItems(categoryId).collapsed()

    // Mehr holen als gezeigt wird: neue Filme kommen oft gleich in mehreren Fassungen.
    fun observeRecentlyAddedVod(limit: Int = 20): Flow<List<VodItemEntity>> =
        vodDao.observeRecentlyAdded(limit * 4).collapsed().map { it.take(limit) }

    fun observeFavoriteVod(): Flow<List<VodItemEntity>> = vodDao.observeFavorites().collapsed()

    /** Alle Fassungen eines Films, die beste zuerst - höchstens [MAX_VERSIONS], [item] ist immer dabei. */
    suspend fun filmVersions(item: VodItemEntity): VersionList<VodItemEntity> {
        val candidates = ProviderIds.range(ProviderIds.slotOf(item.streamId)).let { vodDao.named(FilmVersions.searchPattern(item.name), it.first, it.last) }
        val names = categoryNames(vodDao.observeCategories().first())
        val versions = FilmVersions.of(item, candidates, names)
        return VersionList(shownVersions(versions, versions.first { it.streamId == item.streamId }), names)
    }

    /**
     * Die übrigen Teile der Filmreihe, zu der [item] gehört, siehe [FilmSeries]. Darsteller und Regie
     * kommen aus den Filmdetails; die sind zwischengespeichert und werden nur im Zweifel gebraucht.
     */
    suspend fun filmSeries(item: VodItemEntity): List<SeriesPart<VodItemEntity>> = withContext(Dispatchers.Default) {
        val shown = FilmSeries.film(item, item.name)
        val pattern = FilmSeries.searchPattern(shown) ?: return@withContext emptyList()
        val candidates = ProviderIds.range(ProviderIds.slotOf(item.streamId)).let { vodDao.startingWith(pattern, it.first, it.last) }
        if (candidates.size < 2) return@withContext emptyList()
        val films = FilmVersions.collapse(candidates, categoryNames(vodDao.observeCategories().first()))
        FilmSeries.find(shown, films.map { FilmSeries.film(it, it.name) }) { film ->
            val detail = fetchVodDetail(film.streamId)
            listOfNotNull(detail?.director, detail?.cast).flatMap { it.split(',') }.map { it.trim().lowercase() }.filter { it.isNotEmpty() }.toSet()
        }
    }

    private fun <T> shownVersions(versions: List<T>, opened: T): List<T> {
        val shown = versions.take(MAX_VERSIONS)
        return if (opened in shown) shown else shown.dropLast(1) + opened
    }

    suspend fun vodItem(streamId: Int): VodItemEntity? =
        vodDao.item(streamId)?.let { FilmVersions.marked(it, categoryNames(vodDao.observeCategories().first())) }

    /** Jede Serie einmal, wie bei den Filmen. */
    private fun Flow<List<SeriesEntity>>.collapsedSeries(): Flow<List<SeriesEntity>> =
        combine(seriesDao.observeCategories().map(::seriesCategoryNames).distinctUntilChanged(), SeriesVersions::collapse).flowOn(Dispatchers.Default)

    private fun seriesCategoryNames(categories: List<SeriesCategoryEntity>): Map<String, String> =
        categories.associate { it.categoryId to it.categoryName }

    fun observeFavoriteSeries(): Flow<List<SeriesEntity>> = seriesDao.observeFavorites().collapsedSeries()

    /** Wie gemerkt, also auch zwei Fassungen derselben Serie - für die Suche nach neuen Folgen. */
    suspend fun favoriteSeriesEntries(): List<SeriesEntity> = seriesDao.observeFavorites().first()

    suspend fun seriesById(seriesId: Int): SeriesEntity? =
        seriesDao.byId(seriesId)?.let { SeriesVersions.marked(it, seriesCategoryNames(seriesDao.observeCategories().first())) }

    /** Alle Fassungen einer Serie, siehe [filmVersions]. */
    suspend fun seriesVersions(series: SeriesEntity): VersionList<SeriesEntity> {
        val candidates = ProviderIds.range(ProviderIds.slotOf(series.seriesId)).let { seriesDao.named(SeriesVersions.searchPattern(series.name), it.first, it.last) }
        val names = seriesCategoryNames(seriesDao.observeCategories().first())
        val versions = SeriesVersions.of(series, candidates, names)
        return VersionList(shownVersions(versions, versions.first { it.seriesId == series.seriesId }), names)
    }

    /** Zu einem Verlaufseintrag (dort steht nur der Serienname) die Serie finden - beim Anbieter auf [slot]. */
    suspend fun seriesNamed(name: String, slot: Int): List<SeriesEntity> =
        ProviderIds.range(slot).let { seriesDao.byName(name.trim(), it.first, it.last) }

    /**
     * Filmkataloge neu laden, einen Anbieter nach dem anderen - ein Katalog mit zehntausenden Titeln
     * braucht beim Einlesen viel Speicher, zwei zugleich wären auf einem Fire TV Stick zu viel.
     */
    suspend fun syncVodCatalog(force: Boolean = false): Result<List<String>> =
        summarize(sessions.filter { it.api != null }.map { it to syncVod(it, force) })

    private suspend fun syncVod(session: Session, force: Boolean): Result<Unit> {
        if (!force && isFresh(session.lastVodSyncAt)) return Result.success(Unit)
        val api = session.api ?: return Result.failure(IllegalStateException("Nicht eingeloggt"))
        val creds = session.credentials
        val slot = session.slot
        return try {
            val categoriesDto = api.getVodCategories(creds.username, creds.password)
            MemoryGuard.makeRoom("Filmkatalog")
            val texts = SharedTexts()
            val categories = categoriesDto.map {
                VodCategoryEntity(categoryId = ProviderIds.text(slot, it.categoryId), categoryName = it.categoryName)
            }
            val items = api.getVodStreams(creds.username, creds.password).mapJsonList(XtreamVodStreamDto.serializer()) { dto ->
                val categoryId = dto.categoryId ?: return@mapJsonList null
                val id = ProviderIds.id(slot, dto.streamId) ?: return@mapJsonList null
                VodItemEntity(
                    streamId = id,
                    name = dto.name,
                    categoryId = texts.of(ProviderIds.text(slot, categoryId)),
                    streamIcon = dto.streamIcon,
                    containerExtension = dto.containerExtension?.let(texts::of),
                    rating = dto.rating,
                    addedAt = dto.added.toEpochMillisOrNull(),
                )
            }
            store(session) { vodDao.replaceCatalog(slot, categories, items) }
            session.lastVodSyncAt = System.currentTimeMillis()
            Result.success(Unit)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    /** Baut die VOD-Stream-URL: /movie/{user}/{pass}/{id}.{container_extension} */
    fun buildVodStreamUrl(streamId: Int, containerExtension: String?): String? {
        val creds = sessionOf(streamId)?.credentials ?: return null
        val base = creds.serverUrl.trimEnd('/')
        val ext = containerExtension?.takeIf { it.isNotBlank() } ?: "mp4"
        return "$base/movie/${creds.username}/${creds.password}/${ProviderIds.originalOf(streamId)}.$ext"
    }

    // ---------- Filmdetails mit Zwischenspeicher ----------

    /**
     * Filmdetails der zuletzt gezeigten Titel. Beim Blättern auf der Detailseite und in der
     * Infoleiste des Rasters sind sie so sofort da, [prefetchVodDetails] lädt die Nachbarn schon,
     * während man noch liest. Nur im Speicher - Beschreibungen ändern sich selten, nach einem
     * Neustart lädt der erste Aufruf neu.
     */
    private val vodDetailLock = Any()
    private val vodDetailCache = object : LinkedHashMap<Int, VodDetail>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Int, VodDetail>?): Boolean =
            size > VOD_DETAIL_CACHE_SIZE
    }

    /** Laufende Abrufe: wer einen Titel öffnet, der gerade vorgeladen wird, wartet auf denselben Abruf. */
    private val vodDetailLoads = HashMap<Int, Deferred<VodDetail?>>()

    /** Steigt bei jedem Kontowechsel - Abrufe fürs alte Konto landen danach nicht mehr im Speicher. */
    private var vodDetailGeneration = 0

    /** Eigener Bereich: ein Abruf läuft weiter, wenn man schon weitergeblättert hat - das Ergebnis bleibt im Speicher. */
    private val detailScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /**
     * Erweiterte Filmdetails (großes Bild, Beschreibung, Trailer, Regie, Darsteller) für Detailscreen,
     * Infoleiste und Bildschirmschoner. null = nicht eingeloggt oder der Abruf ist fehlgeschlagen
     * (dann versucht es der nächste Aufruf neu). Eine fehlende Beschreibung ergänzt [withPlot].
     */
    suspend fun fetchVodDetail(streamId: Int): VodDetail? {
        val load = synchronized(vodDetailLock) {
            vodDetailCache[streamId]?.let { return it }
            vodDetailLoads.getOrPut(streamId) {
                detailScope.async(start = CoroutineStart.LAZY) { loadVodDetail(streamId) }
            }
        }
        load.start()
        return load.await()
    }

    /**
     * [detail] mit Beschreibung, notfalls von Wikipedia ([ExternalPlots]). Ein eigener Schritt,
     * damit Plakat und Angaben nicht auf eine zweite Abfrage warten.
     */
    suspend fun withPlot(streamId: Int, detail: VodDetail): VodDetail {
        if (detail.plot != null) return detail
        val name = vodDao.item(streamId)?.name ?: return detail
        val found = externalPlots.find(TitleKind.MOVIE, name, detail.releaseDate) ?: return detail
        return detail.copy(plot = found.text, plotSource = found.source)
    }

    /** Details im Hintergrund vorladen (Nachbarn auf der Detailseite, im Raster). Schon Geladenes kostet nichts. */
    fun prefetchVodDetails(streamIds: List<Int>) {
        if (sessions.none { it.api != null }) return
        streamIds.distinct().forEach { id -> detailScope.launch { fetchVodDetail(id)?.let { withPlot(id, it) } } }
    }

    private fun clearVodDetails() {
        synchronized(vodDetailLock) {
            vodDetailGeneration++
            vodDetailCache.clear()
            vodDetailLoads.clear()
        }
    }

    private suspend fun loadVodDetail(streamId: Int): VodDetail? {
        val generation = synchronized(vodDetailLock) { vodDetailGeneration }
        var detail: VodDetail? = null
        try {
            detail = requestVodDetail(streamId)
            return detail
        } finally {
            synchronized(vodDetailLock) {
                if (generation == vodDetailGeneration) {
                    vodDetailLoads.remove(streamId)
                    detail?.let { vodDetailCache[streamId] = it }
                }
            }
        }
    }

    /** youtube_trailer, director und cast liefert nicht jeder Anbieter (Panel-abhängig, nicht steuerbar). */
    private suspend fun requestVodDetail(streamId: Int): VodDetail? {
        val session = sessionOf(streamId) ?: return null
        val api = session.api ?: return null
        val creds = session.credentials
        return try {
            val info = api.getVodInfo(creds.username, creds.password, vodId = ProviderIds.originalOf(streamId)).info.xtreamInfo()
            VodDetail(
                plot = info.plot,
                posterUrl = info.text("cover_big", "movie_image"),
                backdropUrl = info.first("backdrop_path"),
                genre = info.text("genre"),
                releaseDate = info.text("releasedate", "release_date", "releaseDate"),
                duration = info.text("duration"),
                youtubeTrailerId = info.text("youtube_trailer"),
                director = info.text("director"),
                // Manche Panels füllen "cast", andere "actors" - beides heißt dasselbe.
                cast = info.text("cast", "actors"),
                quality = info.quality,
            )
        } catch (e: Exception) {
            null
        }
    }

    // ---------- Serien ----------

    fun observeSeriesCategories(): Flow<List<SeriesCategoryEntity>> =
        seriesDao.observeCategories().byProvider { it.categoryId }

    fun observeSeries(categoryId: String): Flow<List<SeriesEntity>> = seriesDao.observeSeries(categoryId).collapsedSeries()

    fun observeRecentlyAddedSeries(limit: Int = 20): Flow<List<SeriesEntity>> =
        seriesDao.observeRecentlyAdded(limit * 4).collapsedSeries().map { it.take(limit) }

    /** Serienkataloge neu laden, einen Anbieter nach dem anderen (siehe [syncVodCatalog]). */
    suspend fun syncSeriesCatalog(force: Boolean = false): Result<List<String>> =
        summarize(sessions.filter { it.api != null }.map { it to syncSeries(it, force) })

    private suspend fun syncSeries(session: Session, force: Boolean): Result<Unit> {
        if (!force && isFresh(session.lastSeriesSyncAt)) return Result.success(Unit)
        val api = session.api ?: return Result.failure(IllegalStateException("Nicht eingeloggt"))
        val creds = session.credentials
        val slot = session.slot
        return try {
            val categoriesDto = api.getSeriesCategories(creds.username, creds.password)
            MemoryGuard.makeRoom("Serienkatalog")
            val texts = SharedTexts()
            val categories = categoriesDto.map {
                SeriesCategoryEntity(categoryId = ProviderIds.text(slot, it.categoryId), categoryName = it.categoryName)
            }
            val series = api.getSeries(creds.username, creds.password).mapJsonList(XtreamSeriesDto.serializer()) { dto ->
                val categoryId = dto.categoryId ?: return@mapJsonList null
                val id = ProviderIds.id(slot, dto.seriesId) ?: return@mapJsonList null
                SeriesEntity(
                    seriesId = id,
                    name = dto.name,
                    categoryId = texts.of(ProviderIds.text(slot, categoryId)),
                    cover = dto.cover,
                    plot = usablePlot(dto.plot),
                    rating = dto.rating,
                    lastModifiedAt = dto.lastModified.toEpochMillisOrNull(),
                )
            }
            store(session) { seriesDao.replaceCatalog(slot, categories, series) }
            session.lastSeriesSyncAt = System.currentTimeMillis()
            Result.success(Unit)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    /** Staffeln/Episoden werden bewusst nicht gecacht - live abgerufen beim Öffnen einer Serie. */
    suspend fun fetchSeriesDetail(seriesId: Int): SeriesDetail? {
        val session = sessionOf(seriesId) ?: return null
        val api = session.api ?: return null
        val creds = session.credentials
        return try {
            val response = api.getSeriesInfo(creds.username, creds.password, seriesId = ProviderIds.originalOf(seriesId))
            val bySeason = response.episodes.entries.associate { (seasonKey, episodes) ->
                val seasonNumber = seasonKey.toIntOrNull() ?: 0
                seasonNumber to episodes.mapNotNull { ep ->
                    val ext = ep.containerExtension?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
                    SeriesEpisodeInfo(
                        episodeId = ProviderIds.text(session.slot, ep.id),
                        title = ep.title ?: "Episode ${ep.episodeNum ?: ""}",
                        season = ep.season ?: seasonNumber,
                        episodeNum = ep.episodeNum ?: 0,
                        containerExtension = ext,
                    )
                }
            }
            val info = response.info.xtreamInfo()
            SeriesDetail(
                episodesBySeason = bySeason,
                plot = info.plot,
                posterUrl = info.text("cover"),
                backdropUrl = info.first("backdrop_path"),
                genre = info.text("genre"),
                releaseDate = info.text("releaseDate", "release_date", "releasedate"),
                youtubeTrailerId = info.text("youtube_trailer"),
            )
        } catch (e: Exception) {
            null
        }
    }

    /**
     * [detail] mit Beschreibung: aus den Details, sonst aus dem Katalog, sonst von Wikipedia oder TVmaze.
     * Getrennt von [fetchSeriesDetail], weil das auch im Hintergrund für viele Serien läuft (neue
     * Folgen suchen) - dort braucht niemand den Text.
     */
    suspend fun withPlot(seriesId: Int, detail: SeriesDetail): SeriesDetail {
        if (detail.plot != null) return detail
        val series = seriesDao.byId(seriesId) ?: return detail
        usablePlot(series.plot)?.let { return detail.copy(plot = it) }
        val found = externalPlots.find(TitleKind.SERIES, series.name, detail.releaseDate) ?: return detail
        return detail.copy(plot = found.text, plotSource = found.source)
    }

    /** Baut die Episoden-Stream-URL: /series/{user}/{pass}/{episode_id}.{container_extension} */
    fun buildEpisodeStreamUrl(episodeId: String, containerExtension: String): String? {
        val creds = sessionAt(ProviderIds.slotOf(episodeId))?.credentials ?: return null
        val base = creds.serverUrl.trimEnd('/')
        return "$base/series/${creds.username}/${creds.password}/${ProviderIds.originalOf(episodeId)}.$containerExtension"
    }

    // ---------- Globale Suche (gegen den bereits gecachten Room-Katalog, kein Netzwerk-Roundtrip) ----------

    // ---------- Vorgeladenes Programm: Suche und "Heute 20:15" ----------

    /**
     * "Wann läuft Tatort?": kommende und laufende Sendungen, deren Titel oder Episodentitel den
     * Begriff enthält. Titel, die mit dem Begriff beginnen, vor bloßen Erwähnungen ("Tatort" vor
     * "First 48 - Am Tatort"); dann Sender aus den Kategorien der Favoriten (dort schaut man);
     * innerhalb davon nach Beginn.
     */
    suspend fun searchPrograms(query: String, limit: Int = PROGRAM_SEARCH_LIMIT): List<ProgramOnChannel> {
        val text = query.trim()
        if (text.length < 2) return emptyList()
        val rows = epgDao.search(text, System.currentTimeMillis(), PROGRAM_SEARCH_SCAN)
        if (rows.isEmpty()) return emptyList()
        val channels = programChannels(rows.map { it.epgChannelId }.distinct())
        return rows.mapNotNull { row ->
            val channel = channels[row.epgChannelId] ?: return@mapNotNull null
            channel to ProgramOnChannel(channel.channel, row.toNowPlayingInfo())
        }
            .sortedWith(
                compareBy(
                    { !it.second.program.title.startsWith(text, ignoreCase = true) },
                    { !it.first.preferred },
                    { it.second.program.startMillis },
                ),
            )
            // Dieselbe Sendung nur einmal: über zwei Kennungen desselben Senders (etwa HD- und SD-Feed)
            // oder bei zwei Anbietern - dann vom Sender aus den Favoriten-Kategorien.
            .distinctBy { "${it.second.channel.name}|${it.second.program.startMillis}" }
            .take(limit)
            .map { it.second }
    }

    /** Was um [at] auf diesen Sendern läuft - in ihrer Reihenfolge, Sender ohne Programm fallen weg. */
    suspend fun programsAt(groups: List<ChannelGroup>, at: Long): List<ProgramOnChannel> {
        val idOf = groups.associateWith { group -> (listOf(group.best) + group.variants).firstNotNullOfOrNull { it.epgChannelId } }
        val ids = idOf.values.filterNotNull().distinct()
        if (ids.isEmpty()) return emptyList()
        val programs = epgDao.programsAt(ids, at).associateBy { it.epgChannelId }
        return groups.mapNotNull { group ->
            val program = idOf[group]?.let { programs[it] } ?: return@mapNotNull null
            ProgramOnChannel(group.best.copy(name = group.displayName), program.toNowPlayingInfo())
        }
    }

    /**
     * Mögliche Spiele im Programm zwischen [from] und [to] samt Sender (beste bzw. gewählte Variante,
     * ohne ausgeblendete) - für die Sport-Übersicht. preferred = Sender aus den Favoriten-Kategorien.
     */
    suspend fun sportCandidates(from: Long, to: Long): List<Pair<EpgCandidate<LiveChannelEntity>, Boolean>> {
        val rows = epgDao.sportCandidates(from, to)
        lastSportRows = rows.size
        if (rows.isEmpty()) return emptyList()
        val channels = programChannels(rows.map { it.epgChannelId }.distinct())
        val seen = HashSet<String>()
        return rows.mapNotNull { row ->
            val shown = channels[row.epgChannelId] ?: return@mapNotNull null
            // Je Anbieter: dasselbe Spiel bei zwei Anbietern sind zwei Wege, es zu sehen.
            val slot = ProviderIds.slotOf(shown.channel.streamId)
            if (!seen.add("$slot|${shown.channel.name}|${row.startMillis}")) return@mapNotNull null
            EpgCandidate(shown.channel, shown.channel.name, row.title, row.startMillis, row.endMillis) to shown.preferred
        }
    }

    /** Sportverdächtige Sendungen vor dem Abgleich mit der Senderliste (Anzeige bei leerer Übersicht). */
    @Volatile
    var lastSportRows: Int = 0
        private set

    suspend fun epgProgramCount(): Int = epgDao.count()

    private class ProgramChannel(val channel: LiveChannelEntity, val preferred: Boolean)

    /**
     * EPG-Kennung → Sender, unter dem eine Sendung erscheint: ohne ausgeblendete Sender und
     * Kategorien, Qualitätsvarianten zusammengefasst. Teilen sich mehrere Sender eine Kennung
     * (derselbe Sender in mehreren Länderkategorien), gewinnt einer aus den Favoriten-Kategorien.
     */
    private suspend fun programChannels(epgChannelIds: List<String>): Map<String, ProgramChannel> {
        val visibility = channelVisibility()
        // In Blöcken: ältere SQLite-Versionen (Fire OS) erlauben höchstens 999 Parameter.
        val channels = epgChannelIds.chunked(500)
            .flatMap { liveTvDao.channelsWithEpgIds(it) }
            .filter { visibility.showsCategory(it.categoryId) }
        val favoriteCategories = liveTvDao.favoriteChannels().mapTo(HashSet()) { it.categoryId }
        val result = HashMap<String, ProgramChannel>()
        ChannelGrouping.group(channels, variantPrefs())
            .filter(visibility::shows)
            .forEach { group ->
                val preferred = group.variants.any { it.categoryId in favoriteCategories }
                val shown = ProgramChannel(group.best.copy(name = group.displayName), preferred)
                group.variants.mapNotNullTo(HashSet()) { it.epgChannelId }.forEach { id ->
                    val current = result[id]
                    if (current == null || (preferred && !current.preferred)) result[id] = shown
                }
            }
        return result
    }

    // ---------- Export für die Sprachsteuerung (Hermes liest ihn aus dem Redis) ----------

    /**
     * Alle sichtbaren Sender so, wie die App sie zeigt: je Kategorie gruppiert (wie Senderliste und
     * Zapp-Liste), ohne ausgeblendete Sender und Kategorien. Derselbe Sender kann dadurch in mehreren
     * Länder-/Qualitätskategorien vorkommen - Hermes bevorzugt Favoriten und deren Kategorien.
     */
    suspend fun voiceChannels(): List<VoiceChannel> {
        val visibility = channelVisibility()
        val prefs = variantPrefs()
        val categories = liveTvDao.categories().associate { it.categoryId to it.categoryName }
        val favorites = sortedFavorites()
        val favoriteCategories = favorites.mapTo(HashSet()) { it.categoryId }
        val favoriteOrder = favorites.withIndex().associate { (index, channel) -> channel.streamId to index + 1 }
        val archive = archiveIndex()
        return liveTvDao.allChannels()
            .filter { visibility.showsCategory(it.categoryId) }
            .groupBy { it.categoryId }
            .flatMap { (categoryId, members) ->
                ChannelGrouping.group(members, prefs)
                    .filter(visibility::shows)
                    .map { group ->
                        val best = group.best
                        val archiveSource = group.variants.firstOrNull { it.hasArchive }
                            ?: archive[ChannelGrouping.archiveKey(best)]
                        VoiceChannel(
                            name = group.displayName,
                            streamId = best.streamId,
                            variantIds = group.variants.map { it.streamId },
                            epgIds = group.variants.mapNotNull { it.epgChannelId }.distinct(),
                            category = categories[categoryId].orEmpty(),
                            favoriteIndex = group.variants.mapNotNull { favoriteOrder[it.streamId] }.minOrNull() ?: 0,
                            preferred = categoryId in favoriteCategories,
                            archiveDays = archiveSource?.archiveDays?.coerceAtLeast(1) ?: 0,
                            num = best.num,
                        )
                    }
            }
    }

    /** Das vorgeladene Programm von [ids] ohne Beschreibungen, ab [from] - nach EPG-Kennung und Beginn sortiert. */
    suspend fun epgExportRows(ids: List<String>, from: Long): List<EpgExportRow> = epgDao.exportRows(ids, from)

    /**
     * Ein Treffer pro Sender (beste bzw. gewählte Variante), benannt ohne Qualitätszusatz. Wie bei
     * Filmen und Serien zählen die einzelnen Wörter, nicht ihre Reihenfolge (siehe [CatalogSearch]).
     * Von Hand Ausgeblendetes ist hier zu finden, Trennzeilen nicht.
     */
    suspend fun searchChannels(query: String): List<LiveChannelEntity> {
        val sql = catalogSearch("live_channels", query, CHANNEL_SEARCH_SCAN) ?: return emptyList()
        val visibility = ChannelVisibility(hiddenKeys = emptySet(), hideSeparators = hideSeparators.first())
        return ChannelGrouping.group(liveTvDao.search(sql), variantPrefs())
            .filter(visibility::shows)
            .map { it.best.copy(name = it.displayName) }
            .take(25)
    }

    suspend fun searchVod(query: String): List<VodItemEntity> =
        catalogSearch("vod_items", query, CATALOG_SEARCH_LIMIT * 2)?.let { vodDao.search(it) }.orEmpty()
            .let { FilmVersions.collapse(it, categoryNames(vodDao.observeCategories().first())) }
            .take(CATALOG_SEARCH_LIMIT)

    suspend fun searchSeries(query: String): List<SeriesEntity> =
        catalogSearch("series", query, CATALOG_SEARCH_LIMIT * 2)?.let { seriesDao.search(it) }.orEmpty()
            .let { SeriesVersions.collapse(it, seriesCategoryNames(seriesDao.observeCategories().first())) }
            .take(CATALOG_SEARCH_LIMIT)

    private fun catalogSearch(table: String, query: String, limit: Int): SimpleSQLiteQuery? =
        CatalogSearch.build(table, column = "name", query = query, orderBy = "name", limit = limit)
            ?.let { (sql, args) -> SimpleSQLiteQuery(sql, args.toTypedArray()) }

    private companion object {
        /** Kategorie für Sender, denen die M3U-Liste keine Gruppe gibt. */
        const val UNGROUPED = "Sender"
        const val SYNC_MIN_INTERVAL_MS = 10 * 60 * 1000L

        /** 14 Tage Archiv sind schnell ein paar hundert Sendungen - so viele braucht die Liste nicht. */
        const val ARCHIVE_PROGRAM_LIMIT = 120

        /** So weit reicht das Raster ohne Archiv höchstens (siehe EpgGuideScreen.GRID_MAX_HOURS). */
        const val LOCAL_GRID_SPAN_MS = 8 * 60 * 60 * 1000L

        const val PROGRAM_SEARCH_LIMIT = 30

        /** Mehr Rohtreffer als angezeigt: ausgeblendete Sender und Dubletten fallen noch heraus. */
        const val PROGRAM_SEARCH_SCAN = 300

        const val CATALOG_SEARCH_LIMIT = 25

        /** Mehr passen nicht ins Menü auf der Filmseite. */
        const val MAX_VERSIONS = 8

        /** Sender-Rohtreffer enthalten noch alle Qualitätsvarianten (HD, FHD …) - zusammengefasst wird danach. */
        const val CHANNEL_SEARCH_SCAN = 100

        /** Etwa so viele Filme, wie man in einer Sitzung durchblättert - ein paar hundert KB. */
        const val VOD_DETAIL_CACHE_SIZE = 300
    }
}
