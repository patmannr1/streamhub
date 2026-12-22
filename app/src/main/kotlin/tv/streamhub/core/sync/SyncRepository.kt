package tv.streamhub.core.sync

import android.util.Log
import tv.streamhub.core.database.ChannelVariantPrefEntity
import tv.streamhub.core.database.FavoriteChannelEntity
import tv.streamhub.core.database.ListPrefDao
import tv.streamhub.core.player.DispatcharrLive
import tv.streamhub.core.database.ListPrefEntity
import tv.streamhub.core.database.LiveTvDao
import tv.streamhub.core.database.MediaFavoriteDao
import tv.streamhub.core.database.MediaFavoriteEntity
import tv.streamhub.core.database.SyncDao
import tv.streamhub.core.database.SyncTombstoneEntity
import tv.streamhub.core.database.WatchHistoryDao
import tv.streamhub.core.database.WatchHistoryEntity
import tv.streamhub.core.provider.ProviderIds
import tv.streamhub.core.provider.TvProvider
import tv.streamhub.core.security.CredentialsStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

private const val TAG = "StreamHubSync"

/** Wie lange ein Grabstein aufgehoben wird - lange genug, dass jedes Gerät ihn einmal gesehen hat. */
private const val TOMBSTONE_TTL_MS = 90L * 24 * 60 * 60 * 1000

@Serializable
private data class HistoryDto(
    val updatedAt: Long,
    val sourceType: String = "",
    val title: String = "",
    val positionMs: Long = 0,
    val durationMs: Long = 0,
    val resumeStreamUrl: String = "",
    val imageUrl: String? = null,
    val backdropUrl: String? = null,
    val subtitle: String? = null,
    /** Vom Nutzer aus dem Verlauf entfernt - die übrigen Felder sind dann bedeutungslos. */
    val deleted: Boolean = false,
)

@Serializable
private data class FavoriteDto(val updatedAt: Long, val deleted: Boolean = false)

@Serializable
private data class VariantDto(val updatedAt: Long, val streamId: Int)

@Serializable
private data class ListPrefDto(val updatedAt: Long, val hidden: Boolean = false, val pinned: Boolean = false, val label: String = "")

@Serializable
private data class MediaFavoriteDto(
    val updatedAt: Long,
    val kind: String = "",
    val refId: String = "",
    val title: String = "",
    val imageUrl: String? = null,
    val embyType: String? = null,
    val deleted: Boolean = false,
)

sealed interface SyncState {
    data object Idle : SyncState
    data object Running : SyncState
    data class Success(val at: Long, val pulled: Int, val pushed: Int) : SyncState
    data class Failure(val at: Long, val message: String) : SyncState
}

/**
 * Gleicht Favoriten, Wiedergabeverlauf und gewählte Qualitätsvarianten zwischen den Geräten ab.
 *
 * Bewusst ohne Server-Logik: Redis ist nur Treffpunkt, jedes Gerät behält seinen vollständigen
 * lokalen Stand. Geht Redis verloren (die Instanz hier hat kein AOF, nur Snapshots), füllen die
 * Geräte ihn beim nächsten Abgleich von selbst wieder.
 *
 * Zusammengeführt wird pro Eintrag nach Zeitstempel - der jüngere gewinnt. Das ist bei zwei
 * Fernsehern im selben Haushalt richtig: derselbe Film läuft nicht gleichzeitig an zwei Geräten,
 * und wenn doch, ist der zuletzt gesehene Stand der gewollte.
 *
 * Jeder Fernsehanbieter hat dort seinen eigenen Bereich, siehe [SyncSpace].
 *
 * Emby-Inhalte brauchen das nicht - deren Gesehen-Status und Fortsetzen-Punkt führt der
 * Emby-Server selbst (siehe EmbyRepository.reportPlayback*). Hier geht es um die Startseiten-
 * Zeilen und um alles, was von Xtream kommt.
 */
class SyncRepository(
    private val watchHistoryDao: WatchHistoryDao,
    private val liveTvDao: LiveTvDao,
    private val syncDao: SyncDao,
    private val mediaFavoriteDao: MediaFavoriteDao,
    private val listPrefDao: ListPrefDao,
    private val credentialsStore: CredentialsStore,
    private val settingsStore: SyncSettingsStore,
    /** Liefert das aktuelle Emby-Token - steckt in Emby-Wiedergabeadressen und darf nicht nach außen. */
    private val embyToken: () -> String?,
) {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private val mutex = Mutex()

    private val _state = MutableStateFlow<SyncState>(SyncState.Idle)
    val state: StateFlow<SyncState> = _state

    /**
     * Ein Durchlauf: lesen, zusammenführen, zurückschreiben. Läuft immer vollständig - die
     * Datenmengen sind winzig (ein paar hundert Einträge), ein Delta-Verfahren wäre nur
     * zusätzliche Fehlerquelle.
     */
    suspend fun syncNow(): SyncState = mutex.withLock {
        val settings = settingsStore.settings.first()
        // Ohne Heimserver (ab Werk) gibt es nichts abzugleichen - das ist kein Fehler.
        if (!settings.enabled || !settings.hasServer) return SyncState.Idle
        // Ohne Konto gibt es keinen Schlüsselraum - vor dem Einrichten ist nichts abzugleichen.
        val providers = credentialsStore.providers.first()
        if (providers.isEmpty()) return SyncState.Idle
        val address = RedisClient.parseAddress(settings.address)
            ?: return fail("Adresse „${settings.address}\" ist keine gültige Angabe")

        _state.value = SyncState.Running
        return withContext(Dispatchers.IO) {
            runCatching { RedisClient(address.first, address.second).use { merge(it, providers) } }
                .fold(
                    onSuccess = { it },
                    onFailure = { e ->
                        Log.w(TAG, "Abgleich fehlgeschlagen", e)
                        fail(e.message ?: e.javaClass.simpleName)
                    },
                )
        }
    }

    /** [block] ausführen, solange kein Abgleich läuft - er schriebe sonst zurück, was hier gelöscht wird. */
    suspend fun <T> paused(block: suspend () -> T): T = mutex.withLock { block() }

    private fun fail(message: String): SyncState.Failure =
        SyncState.Failure(System.currentTimeMillis(), message).also { _state.value = it }

    private suspend fun merge(redis: RedisClient, providers: List<TvProvider>): SyncState {
        var pulled = 0
        var pushed = 0
        for (provider in providers) {
            val space = SyncSpace(provider, providers)
            val secrets = secretReplacements(provider)
            val parts = listOf(
                mergeHistory(redis, space, secrets),
                mergeFavorites(redis, space),
                mergeVariants(redis, space),
                mergeMediaFavorites(redis, space, secrets),
                mergeListPrefs(redis, space),
            )
            pulled += parts.sumOf { it.first }
            pushed += parts.sumOf { it.second }
        }

        syncDao.deleteOldTombstones(System.currentTimeMillis() - TOMBSTONE_TTL_MS)
        // Welche Live-Quelle in Dispatcharr welcher Kanal ist - darf den Abgleich nicht reißen.
        runCatching { DispatcharrLive.refresh(redis) }.onFailure { Log.w(TAG, "Dispatcharr-Zuordnung nicht gelesen", it) }
        Log.i(TAG, "Abgleich fertig: $pulled übernommen, $pushed gesendet (${providers.size} Anbieter)")
        return SyncState.Success(System.currentTimeMillis(), pulled, pushed).also { _state.value = it }
    }

    /**
     * Wiedergabe-Adressen enthalten Geheimnisse: bei Xtream stehen Benutzername und Passwort
     * im Pfad, bei Emby hängt das api_key an der URL. Die gemeinsame Ablage ist nur ein Redis
     * im Heimnetz OHNE Passwort - dort haben solche Werte nichts verloren. Deshalb gehen sie als
     * Platzhalter raus und werden beim Lesen lokal wieder eingesetzt.
     *
     * Die Ersetzung ist symmetrisch, also unkritisch, falls ein Benutzername zufällig auch im
     * Hostnamen steckt. Dass beide Geräte dasselbe Konto nutzen, garantiert der Schlüssel-Präfix:
     * er wird aus Server und Benutzername gebildet.
     */
    private fun secretReplacements(provider: TvProvider): List<Pair<String, String>> = listOfNotNull(
        provider.credentials.password.takeIf { it.isNotEmpty() }?.let { it to "{P}" },
        provider.credentials.username.takeIf { it.isNotEmpty() }?.let { it to "{U}" },
        embyToken()?.takeIf { it.isNotEmpty() }?.let { it to "{K}" },
    )

    /**
     * Anderswo entfernt. Was in den Bereichen aller Anbieter liegt, braucht dafür auch hier einen
     * Grabstein - sonst käme es gleich darauf aus dem nächsten Bereich zurück.
     */
    private suspend fun rememberDeletion(space: SyncSpace, kind: String, key: String, deletedAt: Long) {
        if (space.isShared(key)) syncDao.addTombstone(SyncTombstoneEntity(kind, key, deletedAt))
    }

    /** Grabsteine dieses Bereichs: Schlüssel in der Ablage → Zeitpunkt. */
    private suspend fun tombstones(space: SyncSpace, kind: String): Map<String, Long> =
        syncDao.tombstones(kind).mapNotNull { stone -> space.remoteKey(stone.key)?.let { it to stone.deletedAt } }.toMap()

    private fun String.redact(pairs: List<Pair<String, String>>): String =
        pairs.fold(this) { url, (secret, placeholder) -> url.replace(secret, placeholder) }

    private fun String.restore(pairs: List<Pair<String, String>>): String =
        pairs.fold(this) { url, (secret, placeholder) -> url.replace(placeholder, secret) }

    /** @return übernommen zu gesendet */
    private suspend fun mergeHistory(redis: RedisClient, space: SyncSpace, secrets: List<Pair<String, String>>): Pair<Int, Int> {
        val key = "${space.prefix}:history"
        val remote = redis.hgetAll(key).mapNotNull { (field, raw) ->
            runCatching { field to json.decodeFromString<HistoryDto>(raw) }.getOrNull()
        }.toMap()
        val local = watchHistoryDao.all().mapNotNull { mine -> space.remoteKey(mine.contentKey)?.let { it to mine } }.toMap()
        val tombstones = tombstones(space, SyncTombstoneEntity.KIND_HISTORY)

        var pulled = 0
        remote.forEach { (field, dto) ->
            val contentKey = space.localKey(field) ?: return@forEach
            val mine = local[field]
            // Gegen den jüngsten lokalen Stand prüfen - Eintrag oder Grabstein.
            val localAt = maxOf(mine?.updatedAt ?: -1L, tombstones[field] ?: -1L)
            if (dto.updatedAt <= localAt) return@forEach
            if (dto.deleted) {
                rememberDeletion(space, SyncTombstoneEntity.KIND_HISTORY, contentKey, dto.updatedAt)
                if (mine != null) {
                    watchHistoryDao.delete(contentKey)
                    pulled++
                }
            } else {
                watchHistoryDao.upsert(
                    WatchHistoryEntity(
                        contentKey = contentKey,
                        sourceType = dto.sourceType,
                        title = dto.title,
                        imageUrl = dto.imageUrl,
                        positionMs = dto.positionMs,
                        durationMs = dto.durationMs,
                        updatedAt = dto.updatedAt,
                        resumeStreamUrl = dto.resumeStreamUrl.restore(secrets),
                        backdropUrl = dto.backdropUrl,
                        subtitle = dto.subtitle,
                    ),
                )
                syncDao.removeTombstone(SyncTombstoneEntity.KIND_HISTORY, contentKey)
                pulled++
            }
        }

        val toPush = HashMap<String, String>()
        local.forEach { (contentKey, mine) ->
            if ((remote[contentKey]?.updatedAt ?: -1L) >= mine.updatedAt) return@forEach
            toPush[contentKey] = json.encodeToString(
                HistoryDto(
                        updatedAt = mine.updatedAt,
                        sourceType = mine.sourceType,
                        title = mine.title,
                        positionMs = mine.positionMs,
                        durationMs = mine.durationMs,
                        resumeStreamUrl = mine.resumeStreamUrl.redact(secrets),
                        imageUrl = mine.imageUrl,
                    backdropUrl = mine.backdropUrl,
                    subtitle = mine.subtitle,
                ),
            )
        }
        tombstones.forEach { (contentKey, deletedAt) ->
            if (local.containsKey(contentKey)) return@forEach
            if ((remote[contentKey]?.updatedAt ?: -1L) < deletedAt) {
                toPush[contentKey] = json.encodeToString(HistoryDto(updatedAt = deletedAt, deleted = true))
            }
        }
        redis.hset(key, toPush)
        return pulled to toPush.size
    }

    /** Hier zählen [remote] und [local] nach der Nummer beim Anbieter. */
    private suspend fun mergeFavorites(redis: RedisClient, space: SyncSpace): Pair<Int, Int> {
        val key = "${space.prefix}:favorites"
        val remote = redis.hgetAll(key).mapNotNull { (field, raw) ->
            val streamId = field.toIntOrNull() ?: return@mapNotNull null
            runCatching { streamId to json.decodeFromString<FavoriteDto>(raw) }.getOrNull()
        }.toMap()
        val local = liveTvDao.favoriteEntries().mapNotNull { mine -> space.remoteId(mine.streamId)?.let { it to mine } }.toMap()
        val tombstones = syncDao.tombstones(SyncTombstoneEntity.KIND_FAVORITE)
            .mapNotNull { stone -> stone.key.toIntOrNull()?.let(space::remoteId)?.let { it to stone.deletedAt } }
            .toMap()

        var pulled = 0
        remote.forEach { (original, dto) ->
            val streamId = space.localId(original) ?: return@forEach
            val mineAt = local[original]?.addedAt
            val deletedAt = tombstones[original]
            // Gegen den jüngsten lokalen Stand prüfen - egal ob der ein Eintrag oder ein Grabstein ist.
            val localAt = maxOf(mineAt ?: -1L, deletedAt ?: -1L)
            if (dto.updatedAt <= localAt) return@forEach
            if (dto.deleted) {
                if (mineAt != null) {
                    liveTvDao.removeFavorite(streamId)
                    pulled++
                }
            } else if (mineAt == null) {
                liveTvDao.addFavorite(FavoriteChannelEntity(streamId = streamId, addedAt = dto.updatedAt))
                syncDao.removeTombstone(SyncTombstoneEntity.KIND_FAVORITE, streamId.toString())
                pulled++
            }
        }

        val toPush = HashMap<String, String>()
        local.forEach { (streamId, entry) ->
            if ((remote[streamId]?.updatedAt ?: -1L) < entry.addedAt) {
                toPush[streamId.toString()] = json.encodeToString(FavoriteDto(entry.addedAt, deleted = false))
            }
        }
        tombstones.forEach { (streamId, deletedAt) ->
            if (local.containsKey(streamId)) return@forEach
            if ((remote[streamId]?.updatedAt ?: -1L) < deletedAt) {
                toPush[streamId.toString()] = json.encodeToString(FavoriteDto(deletedAt, deleted = true))
            }
        }
        redis.hset(key, toPush)
        return pulled to toPush.size
    }

    /** Wie [mergeFavorites], nur mit Textschlüsseln ("vod:12", "emby:ab3f…") und Titel/Bild dabei. */
    private suspend fun mergeMediaFavorites(redis: RedisClient, space: SyncSpace, secrets: List<Pair<String, String>>): Pair<Int, Int> {
        val key = "${space.prefix}:mediafavorites"
        val remote = redis.hgetAll(key).mapNotNull { (field, raw) ->
            runCatching { field to json.decodeFromString<MediaFavoriteDto>(raw) }.getOrNull()
        }.toMap()
        val local = mediaFavoriteDao.all().mapNotNull { mine -> space.remoteKey(mine.key)?.let { it to mine } }.toMap()
        val tombstones = tombstones(space, SyncTombstoneEntity.KIND_MEDIA_FAVORITE)

        var pulled = 0
        remote.forEach { (field, dto) ->
            val favKey = space.localKey(field) ?: return@forEach
            val mineAt = local[field]?.addedAt
            val localAt = maxOf(mineAt ?: -1L, tombstones[field] ?: -1L)
            if (dto.updatedAt <= localAt) return@forEach
            if (dto.deleted) {
                rememberDeletion(space, SyncTombstoneEntity.KIND_MEDIA_FAVORITE, favKey, dto.updatedAt)
                if (mineAt != null) {
                    mediaFavoriteDao.delete(favKey)
                    pulled++
                }
            } else if (mineAt == null && dto.kind.isNotEmpty() && dto.refId.isNotEmpty()) {
                mediaFavoriteDao.upsert(
                    MediaFavoriteEntity(
                        key = favKey,
                        kind = dto.kind,
                        refId = if (space.isShared(favKey)) dto.refId else favKey.substringAfter(':'),
                        title = dto.title,
                        imageUrl = dto.imageUrl?.restore(secrets),
                        embyType = dto.embyType,
                        addedAt = dto.updatedAt,
                    ),
                )
                syncDao.removeTombstone(SyncTombstoneEntity.KIND_MEDIA_FAVORITE, favKey)
                pulled++
            }
        }

        val toPush = HashMap<String, String>()
        local.forEach { (favKey, mine) ->
            if ((remote[favKey]?.updatedAt ?: -1L) < mine.addedAt) {
                toPush[favKey] = json.encodeToString(
                    MediaFavoriteDto(
                        updatedAt = mine.addedAt,
                        kind = mine.kind,
                        refId = if (space.isShared(favKey)) mine.refId else favKey.substringAfter(':'),
                        title = mine.title,
                        // Anbieter-Bilder sind normalerweise öffentlich - falls ein Panel sie doch
                        // über eine Adresse mit Zugangsdaten ausliefert, gehen diese nicht mit raus.
                        imageUrl = mine.imageUrl?.redact(secrets),
                        embyType = mine.embyType,
                    ),
                )
            }
        }
        tombstones.forEach { (favKey, deletedAt) ->
            if (local.containsKey(favKey)) return@forEach
            if ((remote[favKey]?.updatedAt ?: -1L) < deletedAt) {
                toPush[favKey] = json.encodeToString(MediaFavoriteDto(updatedAt = deletedAt, deleted = true))
            }
        }
        redis.hset(key, toPush)
        return pulled to toPush.size
    }

    /** Ausblenden/Anheften: Zeilen bleiben beim Zurücknehmen bestehen, deshalb reicht "jüngerer gewinnt". */
    private suspend fun mergeListPrefs(redis: RedisClient, space: SyncSpace): Pair<Int, Int> {
        val key = "${space.prefix}:listprefs"
        val remote = redis.hgetAll(key).mapNotNull { (field, raw) ->
            runCatching { field to json.decodeFromString<ListPrefDto>(raw) }.getOrNull()
        }.toMap()
        val local = listPrefDao.all().mapNotNull { mine -> space.remoteKey(mine.key)?.let { it to mine } }.toMap()

        var pulled = 0
        remote.forEach { (field, dto) ->
            val prefKey = space.localKey(field) ?: return@forEach
            val mine = local[field]
            if (mine == null || dto.updatedAt > mine.updatedAt) {
                listPrefDao.upsert(ListPrefEntity(prefKey, dto.hidden, dto.pinned, space.localLabel(prefKey, dto.label), dto.updatedAt))
                pulled++
            }
        }
        val toPush = local.filter { (field, mine) -> (remote[field]?.updatedAt ?: -1L) < mine.updatedAt }
            .mapValues { (_, mine) ->
                json.encodeToString(ListPrefDto(mine.updatedAt, mine.hidden, mine.pinned, space.remoteLabel(mine.key, mine.label)))
            }
        redis.hset(key, toPush)
        return pulled to toPush.size
    }

    private suspend fun mergeVariants(redis: RedisClient, space: SyncSpace): Pair<Int, Int> {
        val key = "${space.prefix}:variants"
        val remote = redis.hgetAll(key).mapNotNull { (field, raw) ->
            runCatching { field to json.decodeFromString<VariantDto>(raw) }.getOrNull()
        }.toMap()
        val local = liveTvDao.variantPrefs().mapNotNull { mine -> space.remoteText(mine.groupKey)?.let { it to mine } }.toMap()

        var pulled = 0
        remote.forEach { (field, dto) ->
            val mine = local[field]
            val streamId = space.localId(dto.streamId) ?: return@forEach
            if (mine == null || dto.updatedAt > mine.updatedAt) {
                liveTvDao.setVariantPref(ChannelVariantPrefEntity(space.localText(field), streamId, dto.updatedAt))
                pulled++
            }
        }

        val toPush = local.filter { (field, mine) -> (remote[field]?.updatedAt ?: -1L) < mine.updatedAt }
            .mapValues { (_, mine) -> json.encodeToString(VariantDto(mine.updatedAt, ProviderIds.originalOf(mine.streamId))) }
        redis.hset(key, toPush)
        return pulled to toPush.size
    }
}
