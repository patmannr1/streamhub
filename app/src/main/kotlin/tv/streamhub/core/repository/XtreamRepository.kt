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
import tv.streamhub.core.livetv.ChannelGroup
import tv.streamhub.core.livetv.ChannelGrouping
import tv.streamhub.core.livetv.M3uParser
import tv.streamhub.core.livetv.M3uPlaylist
import androidx.sqlite.db.SimpleSQLiteQuery
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import tv.streamhub.core.database.CatalogSearch
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.util.concurrent.TimeUnit
import tv.streamhub.core.network.XtreamApiService
import tv.streamhub.core.network.XtreamEpgListingDto
import tv.streamhub.core.network.XtreamLoginResponse
import tv.streamhub.core.network.decodeXtreamText
import tv.streamhub.core.network.toEpochMillisOrNull
import tv.streamhub.core.network.toIntOrZero
import tv.streamhub.core.network.usablePlot
import tv.streamhub.core.network.xtreamInfo
import tv.streamhub.core.security.XtreamCredentials
import kotlinx.coroutines.flow.Flow
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.serialization.json.contentOrNull

sealed interface XtreamLoginResult {
    data class Success(val response: XtreamLoginResponse) : XtreamLoginResult
    data class Failure(val message: String) : XtreamLoginResult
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
)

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
)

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
) {
    companion object {
        /** Der Abruf ist gescheitert: Titel und Plakat aus dem Katalog bleiben, Angaben gibt es keine. */
        val EMPTY = VodDetail(null, null, null, null, null, null, null)
    }
}

/**
 * Single Source of Truth für Live-TV/VOD/Serien: orchestriert Xtream-API <-> Room-Cache.
 * [api]/[credentials] werden entweder über [login] (Setup-Screen) oder [bind]
 * (Kaltstart mit gespeicherten Zugangsdaten) gesetzt.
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
    private val playlistClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .build(),
) {
    private var api: XtreamApiService? = null
    private var credentials: XtreamCredentials? = null
        set(value) {
            // Anderer Anbieter oder anderes Konto: dieselbe Stream-ID ist dort ein anderer Film.
            if (value?.serverUrl != field?.serverUrl || value?.username != field?.username) clearVodDetails()
            field = value
        }

    /** M3U-Liste: Sender-Nummer → Adresse. null = noch nicht aus der Datenbank gelesen. */
    @Volatile
    private var playlistUrls: Map<Int, String>? = null

    /** Programmadresse, die die M3U-Liste selbst im Kopf nennt (für den Programm-Import). */
    @Volatile
    var playlistEpgUrl: String? = null
        private set

    /** Aus server_info beim Login - die Archiv-Adresse braucht die Startzeit in Serverzeit. */
    private var serverTimeZone: TimeZone? = null

    /** archiveKey → Sender mit Archiv. Nach jedem Katalog-Abgleich verworfen (siehe [syncLiveCatalog]). */
    @Volatile
    private var archiveIndex: Map<String, LiveChannelEntity>? = null

    // Sync-Guard: Home synct beim Kaltstart, danach würden Filme-/Serien-ViewModels denselben
    // 10k+-Katalog gleich noch einmal ziehen. Fehlgeschlagene Syncs setzen den Stempel nicht.
    private var lastVodSyncAt = 0L
    private var lastSeriesSyncAt = 0L
    private var lastLiveSyncAt = 0L

    /**
     * Sender, deren Programm aus der zweiten Quelle kommt (core/epg/ExtraEpg): Sender-ID → Kennung
     * dort. Beim Abgleich der Senderliste angewandt, sonst wäre die Zuordnung bis zum nächsten
     * Programm-Import weg.
     */
    var extraEpgFor: (streamId: Int) -> String? = { null }

    /** Zugangsdaten gesetzt - der EPG-Import im Hintergrund kann auch ohne geöffnete App laufen. */
    val isBound: Boolean get() = credentials != null

    private fun isFresh(lastSyncAt: Long): Boolean =
        lastSyncAt > 0 && System.currentTimeMillis() - lastSyncAt < SYNC_MIN_INTERVAL_MS

    fun bind(credentials: XtreamCredentials) {
        this.credentials = credentials
        // Eine M3U-Liste hat keine Xtream-Schnittstelle: alle Abfragen dorthin liefern dann nichts.
        this.api = if (credentials.isPlaylist) null else apiFactory(credentials.serverUrl)
    }

    /**
     * M3U-Liste laden, prüfen und als Senderliste ablegen; bei Erfolg ist das Repository damit
     * verbunden. Ergebnis: Zahl der Sender.
     */
    suspend fun connectPlaylist(credentials: XtreamCredentials): Result<Int> {
        val playlist = runCatching { downloadPlaylist(credentials.playlistUrl.orEmpty()) }
            .getOrElse { return Result.failure(it) }
        if (playlist.entries.isEmpty()) {
            return Result.failure(IOException("Die Liste enthält keine Sender."))
        }
        storePlaylist(playlist)
        this.credentials = credentials
        this.api = null
        return Result.success(playlist.entries.size)
    }

    private suspend fun downloadPlaylist(url: String): M3uPlaylist = withContext(Dispatchers.IO) {
        val request = Request.Builder().url(url).header("User-Agent", "StreamHub (Android TV app)").build()
        playlistClient.newCall(request).execute().use { response ->
            if (!response.isSuccessful) throw IOException("Die Liste antwortet mit ${response.code}.")
            val body = response.body ?: throw IOException("Die Liste ist leer.")
            M3uParser.parse(body.charStream().buffered())
        }
    }

    private suspend fun storePlaylist(playlist: M3uPlaylist) {
        val taken = HashSet<Int>()
        val categories = LinkedHashMap<String, LiveCategoryEntity>()
        val channels = playlist.entries.mapIndexed { index, entry ->
            val group = entry.group ?: UNGROUPED
            categories.getOrPut(group) { LiveCategoryEntity(categoryId = group, categoryName = group) }
            val id = M3uParser.stableId(entry.url, taken).also { taken += it }
            LiveChannelEntity(
                streamId = id,
                name = entry.name,
                categoryId = group,
                streamIcon = entry.logo,
                num = index + 1,
                epgChannelId = extraEpgFor(id) ?: entry.tvgId,
                streamUrl = entry.url,
            )
        }
        liveTvDao.replaceCatalog(categories.values.toList(), channels)
        playlistUrls = channels.associate { it.streamId to it.streamUrl!! }
        playlistEpgUrl = playlist.epgUrl
        archiveIndex = null
        lastLiveSyncAt = System.currentTimeMillis()
    }

    suspend fun login(credentials: XtreamCredentials): XtreamLoginResult {
        return try {
            val api = apiFactory(credentials.serverUrl)
            val response = api.login(credentials.username, credentials.password)
            if (response.userInfo?.auth == 1) {
                this.credentials = credentials
                this.api = api
                this.serverTimeZone = response.serverInfo?.timezone?.let(::resolveTimeZone)
                XtreamLoginResult.Success(response)
            } else {
                XtreamLoginResult.Failure(
                    response.userInfo?.status ?: "Zugangsdaten wurden vom Server abgelehnt.",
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

    @Volatile var accountInfo: AccountInfo? = null
        private set

    /** Kontodaten neu holen (player_api.php ohne action - keine Stream-Verbindung); null = nicht erreichbar. */
    suspend fun refreshAccountInfo(): AccountInfo? {
        val api = api ?: return null
        val creds = credentials ?: return null
        val user = runCatching { api.login(creds.username, creds.password).userInfo }.getOrNull() ?: return null
        return AccountInfo(
            status = user.status,
            expiresAt = user.expDate?.trim()?.toLongOrNull()?.takeIf { it > 0 }?.times(1000),
            maxConnections = user.maxConnections?.trim()?.toIntOrNull(),
            activeConnections = user.activeConnections?.trim()?.toIntOrNull(),
            fetchedAt = System.currentTimeMillis(),
        ).also { accountInfo = it }
    }

    // ---------- Live TV ----------

    fun observeCategories(): Flow<List<LiveCategoryEntity>> = liveTvDao.observeCategories()

    fun observeChannels(categoryId: String): Flow<List<LiveChannelEntity>> =
        liveTvDao.observeChannels(categoryId)

    suspend fun syncLiveCatalog(): Result<Unit> {
        credentials?.takeIf { it.isPlaylist }?.let { creds ->
            return runCatching {
                val playlist = downloadPlaylist(creds.playlistUrl.orEmpty())
                // Eine leere Antwort (Anbieter kurz gestört) soll die Senderliste nicht leeren.
                if (playlist.entries.isEmpty()) throw IOException("Die Liste enthält keine Sender.")
                storePlaylist(playlist)
            }
        }
        val api = api ?: return Result.failure(IllegalStateException("Nicht eingeloggt"))
        val creds = credentials ?: return Result.failure(IllegalStateException("Nicht eingeloggt"))
        return try {
            val categoriesDto = api.getLiveCategories(creds.username, creds.password)
            val channelsDto = api.getLiveStreams(creds.username, creds.password)

            val categories = categoriesDto.map {
                LiveCategoryEntity(categoryId = it.categoryId, categoryName = it.categoryName)
            }
            val channels = channelsDto.mapNotNull { dto ->
                val categoryId = dto.categoryId ?: return@mapNotNull null
                LiveChannelEntity(
                    streamId = dto.streamId,
                    name = dto.name,
                    categoryId = categoryId,
                    streamIcon = dto.streamIcon,
                    num = dto.num,
                    hasArchive = dto.tvArchive.toIntOrZero() > 0,
                    archiveDays = dto.tvArchiveDuration.toIntOrZero(),
                    epgChannelId = extraEpgFor(dto.streamId)
                        ?: dto.epgChannelId?.contentOrNull?.trim()?.takeIf { it.isNotEmpty() },
                )
            }
            liveTvDao.replaceCatalog(categories, channels)
            archiveIndex = null
            lastLiveSyncAt = System.currentTimeMillis()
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
    suspend fun syncLiveCatalogIfStale(maxAgeMs: Long): Result<Unit> {
        val fresh = lastLiveSyncAt > 0 && System.currentTimeMillis() - lastLiveSyncAt < maxAgeMs
        if (fresh && liveTvDao.epgChannelIds().isNotEmpty()) return Result.success(Unit)
        return syncLiveCatalog()
    }

    // ---------- Favoriten ----------

    fun observeFavoriteIds(): Flow<List<Int>> = liveTvDao.observeFavoriteIds()

    fun observeFavoriteChannels(): Flow<List<LiveChannelEntity>> = liveTvDao.observeFavoriteChannels()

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
                groupKey = ChannelGrouping.groupKey(channel.name),
                streamId = channel.streamId,
                updatedAt = System.currentTimeMillis(),
            ),
        )
    }

    /** Kategorien für die Auswahl in der Senderliste des Players: ohne ausgeblendete, angeheftete zuerst. */
    suspend fun visibleLiveCategories(): List<LiveCategoryEntity> {
        val prefs = listPrefDao.all().associateBy { it.key }
        val visible = liveTvDao.observeCategories().first()
            .filterNot { prefs[ListPrefEntity.categoryKey(it.categoryId)]?.hidden == true }
        val pinned = visible
            .mapNotNull { category -> prefs[ListPrefEntity.categoryKey(category.categoryId)]?.takeIf { it.pinned }?.let { category to it.updatedAt } }
            .sortedBy { it.second }
            .map { it.first }
        return pinned + (visible - pinned.toSet())
    }

    /** Sender einer Kategorie für die Senderliste des Players - Dubletten zusammengefasst, ohne ausgeblendete. */
    suspend fun channelGroupsInCategory(categoryId: String): List<ChannelGroup> {
        val hidden = hiddenChannelKeys()
        return ChannelGrouping.group(liveTvDao.observeChannels(categoryId).first(), variantPrefs())
            .filterNot { ListPrefEntity.channelKey(it.key) in hidden }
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
        val hidden = hiddenChannelKeys()
        return channelGroupsInCategoryOf(streamId).filterNot { ListPrefEntity.channelKey(it.key) in hidden }
    }

    // ---------- Eigene Ordnung: ausblenden, anheften ----------

    fun observeListPrefs(): Flow<Map<String, ListPrefEntity>> =
        listPrefDao.observeAll().map { list -> list.associateBy { it.key } }

    private suspend fun hiddenChannelKeys(): Set<String> =
        listPrefDao.all().filter { it.hidden }.mapTo(HashSet()) { it.key }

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
        favoriteGroups(liveTvDao.favoriteChannels(), liveTvDao.favoritePool(), variantPrefs())

    fun observeFavoriteGroups(): Flow<List<ChannelGroup>> =
        combine(
            liveTvDao.observeFavoriteChannels(),
            liveTvDao.observeFavoritePool(),
            observeVariantPrefs(),
        ) { favorites, pool, prefs -> favoriteGroups(favorites, pool, prefs) }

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
            .groupBy { ChannelGrouping.archiveKey(it.name) }
            // Mehrere Kandidaten: der mit der längsten Reichweite, bei Gleichstand die beste Qualität.
            .mapValues { (_, list) -> list.maxWith(compareBy({ it.archiveDays }, { ChannelGrouping.score(it.name) })) }
            .also { archiveIndex = it }

    /**
     * Woher das Archiv für diesen Sender kommt: von ihm selbst, oder von demselben Sender in einer
     * anderen Kategorie - bei diesem Anbieter meist die HEVC-Variante, deine Favoriten haben selbst
     * keins. null = nirgends ein Archiv.
     */
    suspend fun archiveSourceFor(channel: LiveChannelEntity): LiveChannelEntity? =
        if (channel.hasArchive) channel else archiveIndex()[ChannelGrouping.archiveKey(channel.name)]

    /** [archiveSourceFor] für viele Sender auf einmal: streamId → Archivquelle (nur die mit Archiv). */
    suspend fun archiveSourcesFor(channels: List<LiveChannelEntity>): Map<Int, LiveChannelEntity> {
        val index = archiveIndex()
        return channels.mapNotNull { channel ->
            val source = if (channel.hasArchive) channel else index[ChannelGrouping.archiveKey(channel.name)]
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
        val api = api ?: return null
        val creds = credentials ?: return null
        return try {
            val response = api.getShortEpg(creds.username, creds.password, streamId = streamId, limit = 1)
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
        val api = api ?: return emptyList()
        val creds = credentials ?: return emptyList()
        return try {
            val response = api.getShortEpg(creds.username, creds.password, streamId = streamId, limit = limit)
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
        val api = api ?: return emptyList()
        val creds = credentials ?: return emptyList()
        return try {
            api.getEpgTable(creds.username, creds.password, streamId)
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
        val creds = credentials ?: return null
        val minutes = ((endMillis - startMillis) / 60_000L).toInt().coerceAtLeast(1)
        val format = SimpleDateFormat("yyyy-MM-dd:HH-mm", Locale.US)
        serverTimeZone?.let { format.timeZone = it }
        val base = creds.serverUrl.trimEnd('/')
        return "$base/timeshift/${creds.username}/${creds.password}/$minutes/${format.format(Date(startMillis))}/$streamId.ts"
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
        val creds = credentials ?: return null
        if (creds.isPlaylist) {
            // Einmal je Prozess aus der Datenbank - klein (nur Nummer + Adresse), danach im Speicher.
            val urls = playlistUrls ?: runBlocking(Dispatchers.IO) {
                liveTvDao.streamUrls().associate { it.streamId to it.streamUrl }
            }.also { playlistUrls = it }
            return urls[streamId]
        }
        val base = creds.serverUrl.trimEnd('/')
        return "$base/live/${creds.username}/${creds.password}/$streamId.ts"
    }

    // ---------- VOD (Filme) ----------

    fun observeVodCategories(): Flow<List<VodCategoryEntity>> = vodDao.observeCategories()

    fun observeVodItems(categoryId: String): Flow<List<VodItemEntity>> = vodDao.observeItems(categoryId)

    fun observeRecentlyAddedVod(limit: Int = 20): Flow<List<VodItemEntity>> = vodDao.observeRecentlyAdded(limit)

    fun observeFavoriteVod(): Flow<List<VodItemEntity>> = vodDao.observeFavorites()

    suspend fun vodItem(streamId: Int): VodItemEntity? = vodDao.item(streamId)

    fun observeFavoriteSeries(): Flow<List<SeriesEntity>> = seriesDao.observeFavorites()

    suspend fun seriesById(seriesId: Int): SeriesEntity? = seriesDao.byId(seriesId)

    /** Zu einem Verlaufseintrag (dort steht nur der Serienname) die Serie finden. */
    suspend fun seriesNamed(name: String): List<SeriesEntity> = seriesDao.byName(name.trim())

    suspend fun syncVodCatalog(force: Boolean = false): Result<Unit> {
        if (!force && isFresh(lastVodSyncAt)) return Result.success(Unit)
        val api = api ?: return Result.failure(IllegalStateException("Nicht eingeloggt"))
        val creds = credentials ?: return Result.failure(IllegalStateException("Nicht eingeloggt"))
        return try {
            val categoriesDto = api.getVodCategories(creds.username, creds.password)
            val itemsDto = api.getVodStreams(creds.username, creds.password)

            val categories = categoriesDto.map {
                VodCategoryEntity(categoryId = it.categoryId, categoryName = it.categoryName)
            }
            val items = itemsDto.mapNotNull { dto ->
                val categoryId = dto.categoryId ?: return@mapNotNull null
                VodItemEntity(
                    streamId = dto.streamId,
                    name = dto.name,
                    categoryId = categoryId,
                    streamIcon = dto.streamIcon,
                    containerExtension = dto.containerExtension,
                    rating = dto.rating,
                    addedAt = dto.added.toEpochMillisOrNull(),
                )
            }
            vodDao.replaceCatalog(categories, items)
            lastVodSyncAt = System.currentTimeMillis()
            Result.success(Unit)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    /** Baut die VOD-Stream-URL: /movie/{user}/{pass}/{id}.{container_extension} */
    fun buildVodStreamUrl(streamId: Int, containerExtension: String?): String? {
        val creds = credentials ?: return null
        val base = creds.serverUrl.trimEnd('/')
        val ext = containerExtension?.takeIf { it.isNotBlank() } ?: "mp4"
        return "$base/movie/${creds.username}/${creds.password}/$streamId.$ext"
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
        if (api == null) return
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
        val api = api ?: return null
        val creds = credentials ?: return null
        return try {
            val info = api.getVodInfo(creds.username, creds.password, vodId = streamId).info.xtreamInfo()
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
            )
        } catch (e: Exception) {
            null
        }
    }

    // ---------- Serien ----------

    fun observeSeriesCategories(): Flow<List<SeriesCategoryEntity>> = seriesDao.observeCategories()

    fun observeSeries(categoryId: String): Flow<List<SeriesEntity>> = seriesDao.observeSeries(categoryId)

    fun observeRecentlyAddedSeries(limit: Int = 20): Flow<List<SeriesEntity>> = seriesDao.observeRecentlyAdded(limit)

    suspend fun syncSeriesCatalog(force: Boolean = false): Result<Unit> {
        if (!force && isFresh(lastSeriesSyncAt)) return Result.success(Unit)
        val api = api ?: return Result.failure(IllegalStateException("Nicht eingeloggt"))
        val creds = credentials ?: return Result.failure(IllegalStateException("Nicht eingeloggt"))
        return try {
            val categoriesDto = api.getSeriesCategories(creds.username, creds.password)
            val seriesDto = api.getSeries(creds.username, creds.password)

            val categories = categoriesDto.map {
                SeriesCategoryEntity(categoryId = it.categoryId, categoryName = it.categoryName)
            }
            val series = seriesDto.mapNotNull { dto ->
                val categoryId = dto.categoryId ?: return@mapNotNull null
                SeriesEntity(
                    seriesId = dto.seriesId,
                    name = dto.name,
                    categoryId = categoryId,
                    cover = dto.cover,
                    plot = usablePlot(dto.plot),
                    rating = dto.rating,
                    lastModifiedAt = dto.lastModified.toEpochMillisOrNull(),
                )
            }
            seriesDao.replaceCatalog(categories, series)
            lastSeriesSyncAt = System.currentTimeMillis()
            Result.success(Unit)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    /** Staffeln/Episoden werden bewusst nicht gecacht - live abgerufen beim Öffnen einer Serie. */
    suspend fun fetchSeriesDetail(seriesId: Int): SeriesDetail? {
        val api = api ?: return null
        val creds = credentials ?: return null
        return try {
            val response = api.getSeriesInfo(creds.username, creds.password, seriesId = seriesId)
            val bySeason = response.episodes.entries.associate { (seasonKey, episodes) ->
                val seasonNumber = seasonKey.toIntOrNull() ?: 0
                seasonNumber to episodes.mapNotNull { ep ->
                    val ext = ep.containerExtension?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
                    SeriesEpisodeInfo(
                        episodeId = ep.id,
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
        val creds = credentials ?: return null
        val base = creds.serverUrl.trimEnd('/')
        return "$base/series/${creds.username}/${creds.password}/$episodeId.$containerExtension"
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
        val seen = HashSet<String>()
        return rows.mapNotNull { row ->
            val channel = channels[row.epgChannelId] ?: return@mapNotNull null
            // Dieselbe Sendung über zwei Kennungen desselben Senders (etwa HD- und SD-Feed) nur einmal.
            if (!seen.add("${channel.channel.name}|${row.startMillis}")) return@mapNotNull null
            channel to ProgramOnChannel(channel.channel, row.toNowPlayingInfo())
        }
            .sortedWith(
                compareBy(
                    { !it.second.program.title.startsWith(text, ignoreCase = true) },
                    { !it.first.preferred },
                    { it.second.program.startMillis },
                ),
            )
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
            if (!seen.add("${shown.channel.name}|${row.startMillis}")) return@mapNotNull null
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
        val hidden = hiddenChannelKeys()
        // In Blöcken: ältere SQLite-Versionen (Fire OS) erlauben höchstens 999 Parameter.
        val channels = epgChannelIds.chunked(500)
            .flatMap { liveTvDao.channelsWithEpgIds(it) }
            .filterNot { ListPrefEntity.categoryKey(it.categoryId) in hidden }
        val favoriteCategories = liveTvDao.favoriteChannels().mapTo(HashSet()) { it.categoryId }
        val result = HashMap<String, ProgramChannel>()
        ChannelGrouping.group(channels, variantPrefs())
            .filterNot { ListPrefEntity.channelKey(it.key) in hidden }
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
        val hidden = hiddenChannelKeys()
        val prefs = variantPrefs()
        val categories = liveTvDao.categories().associate { it.categoryId to it.categoryName }
        val favorites = liveTvDao.favoriteChannels()
        val favoriteCategories = favorites.mapTo(HashSet()) { it.categoryId }
        val favoriteOrder = favorites.withIndex().associate { (index, channel) -> channel.streamId to index + 1 }
        val archive = archiveIndex()
        return liveTvDao.allChannels()
            .filterNot { ListPrefEntity.categoryKey(it.categoryId) in hidden }
            .groupBy { it.categoryId }
            .flatMap { (categoryId, members) ->
                ChannelGrouping.group(members, prefs)
                    .filterNot { ListPrefEntity.channelKey(it.key) in hidden }
                    .map { group ->
                        val best = group.best
                        val archiveSource = group.variants.firstOrNull { it.hasArchive }
                            ?: archive[ChannelGrouping.archiveKey(best.name)]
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

    /** Das vorgeladene Programm ohne Beschreibungen, ab [from] - nach EPG-Kennung und Beginn sortiert. */
    suspend fun epgExportRows(from: Long): List<EpgExportRow> = epgDao.exportRows(from)

    /**
     * Ein Treffer pro Sender (beste bzw. gewählte Variante), benannt ohne Qualitätszusatz. Wie bei
     * Filmen und Serien zählen die einzelnen Wörter, nicht ihre Reihenfolge (siehe [CatalogSearch]).
     */
    suspend fun searchChannels(query: String): List<LiveChannelEntity> {
        val sql = catalogSearch("live_channels", query, CHANNEL_SEARCH_SCAN) ?: return emptyList()
        return ChannelGrouping.group(liveTvDao.search(sql), variantPrefs())
            .map { it.best.copy(name = it.displayName) }
            .take(25)
    }

    suspend fun searchVod(query: String): List<VodItemEntity> =
        catalogSearch("vod_items", query, CATALOG_SEARCH_LIMIT)?.let { vodDao.search(it) }.orEmpty()

    suspend fun searchSeries(query: String): List<SeriesEntity> =
        catalogSearch("series", query, CATALOG_SEARCH_LIMIT)?.let { seriesDao.search(it) }.orEmpty()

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

        /** Sender-Rohtreffer enthalten noch alle Qualitätsvarianten (HD, FHD …) - zusammengefasst wird danach. */
        const val CHANNEL_SEARCH_SCAN = 100

        /** Etwa so viele Filme, wie man in einer Sitzung durchblättert - ein paar hundert KB. */
        const val VOD_DETAIL_CACHE_SIZE = 300
    }
}
