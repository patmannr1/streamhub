package tv.streamhub.core.repository

import tv.streamhub.core.database.SyncDao
import tv.streamhub.core.database.SyncTombstoneEntity
import tv.streamhub.core.database.WatchHistoryDao
import tv.streamhub.core.database.WatchHistoryEntity
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map

/** Ziel-Beschreibung für einen Wiedergabeverlauf-Eintrag - vom Aufrufer (MainActivity) pro Play-Aktion gebaut. */
data class WatchTarget(
    val contentKey: String,
    val sourceType: String,
    val title: String,
    val imageUrl: String?,
    val resumeStreamUrl: String,
    /** Querformat-Bild für Hero/Landscape-Kacheln; fällt auf [imageUrl] zurück, wenn null. */
    val backdropUrl: String? = null,
    /** Zweite Zeile, z. B. "Staffel 1 · Folge 3 · Titel". */
    val subtitle: String? = null,
)

/** Zeitversetzte Wiedergabe eines Live-Senders: contentKey "timeshift_{streamId}_{Fensterbeginn}". */
fun WatchTarget.timeshiftStreamId(): Int? =
    if (sourceType == "LIVE_TIMESHIFT") contentKey.split('_').getOrNull(1)?.toIntOrNull() else null

/** Beginn des abgerufenen Archivfensters - daraus ergibt sich, wie weit die Wiedergabe hinter Live liegt. */
fun WatchTarget.timeshiftWindowStart(): Long? =
    if (sourceType == "LIVE_TIMESHIFT") contentKey.split('_').getOrNull(2)?.toLongOrNull() else null

/** Stream-ID eines Live-Kanals aus dem contentKey "live_{id}" - für EPG-Abfragen im Player/Home. */
fun WatchTarget.liveStreamId(): Int? =
    if (sourceType == "LIVE_CHANNEL") contentKey.removePrefix("live_").toIntOrNull() else null

fun WatchHistoryEntity.liveStreamId(): Int? =
    if (sourceType == "LIVE_CHANNEL") contentKey.removePrefix("live_").toIntOrNull() else null

/**
 * Verwaltet den Wiedergabeverlauf für den Startbildschirm ("Weiterschauen"/"Zuletzt angesehen"/
 * "Jetzt im TV"). PlayerScreen bleibt bewusst quellenagnostisch - dieses Repository entscheidet
 * zentral, dass Live-Kanäle nie mit echter Position gespeichert werden (Seek in der Vergangenheit
 * ist bei einem Live-Stream nicht sinnvoll, nur "zuletzt gesehen"/"letzter Kanal" gilt dort).
 */
/** Dauer eines Eintrags, der nur von Hand als gesehen markiert wurde (nie hier abgespielt). */
const val MARKED_DURATION_MS = 1L

/** Dauer eines Eintrags für die nächste Folge in "Weiterschauen" (noch nicht angefangen). */
const val NEXT_UP_DURATION_MS = 2L

/** Vorgemerkte nächste Folge - "Nächste Folge" statt Fortschritt auf Kachel und Hero. */
fun WatchHistoryEntity.isNextUp(): Boolean = durationMs == NEXT_UP_DURATION_MS && positionMs == 0L

/** Angefangen und nicht praktisch zu Ende - gleiche 95-%-Grenze wie "Weiterschauen". */
fun WatchHistoryEntity.isUnfinished(): Boolean = durationMs > 0 && positionMs > 0 && positionMs < durationMs * 0.95

/** Steht in "Weiterschauen": angefangen oder als nächste Folge vorgemerkt. */
private fun WatchHistoryEntity.isOpen(): Boolean = isUnfinished() || isNextUp()

/**
 * Gleich für alle Fassungen: bei Filmen der Titel ohne Qualitätsangabe, bei Folgen Serie, Staffel und
 * Folge - null bei allem anderen und ohne Jahr im Titel.
 */
private fun WatchHistoryEntity.versionKey(): String? = versionKey(sourceType, title, subtitle)

private fun versionKey(sourceType: String, title: String, subtitle: String?): String? = when {
    !FilmVersions.hasYear(title) -> null
    sourceType == "VOD" -> vodTitleKey(title)
    sourceType == "SERIES_EPISODE" -> episodeTitleKey(title, subtitle)
    else -> null
}

/**
 * contentKey → maßgeblicher Stand: der jüngste unter allen Fassungen. Eine nur vorgemerkte nächste Folge
 * zählt nicht - die sagt nichts darüber, wie weit man in einer anderen Fassung schon war.
 */
internal fun currentStates(targets: List<WatchTarget>, history: List<WatchHistoryEntity>): Map<String, WatchHistoryEntity> {
    val played = history.filter { !it.isNextUp() }
    val own = played.associateBy { it.contentKey }
    val versions = played.groupBy { it.versionKey() }
    return targets.mapNotNull { target ->
        val others = versionKey(target.sourceType, target.title, target.subtitle)?.let(versions::get).orEmpty()
        (others + listOfNotNull(own[target.contentKey])).maxByOrNull { it.updatedAt }?.let { target.contentKey to it }
    }.toMap()
}

/** [started] ist nach Zeit sortiert, die neueste zuerst. */
internal fun currentVersions(started: List<WatchHistoryEntity>, finished: List<WatchHistoryEntity>): List<WatchHistoryEntity> {
    val finishedAt = HashMap<String, Long>()
    for (entry in finished) entry.versionKey()?.let { finishedAt[it] = maxOf(finishedAt[it] ?: 0L, entry.updatedAt) }
    val seen = HashSet<String>()
    return started.filter { entry ->
        val key = entry.versionKey() ?: return@filter true
        seen.add(key) && (finishedAt[key] ?: 0L) <= entry.updatedAt
    }
}

class WatchHistoryRepository(
    private val dao: WatchHistoryDao,
    private val syncDao: SyncDao,
) {
    /**
     * Aus "Weiterschauen"/"Zuletzt angesehen" entfernen. Der Grabstein ist hier wichtiger als bei
     * den Favoriten: ohne ihn holt der nächste Geräteabgleich den Eintrag vom anderen Fernseher
     * zurück, und man bekäme ihn nie wieder los.
     */
    suspend fun remove(contentKey: String) {
        dao.delete(contentKey)
        syncDao.addTombstone(
            SyncTombstoneEntity(SyncTombstoneEntity.KIND_HISTORY, contentKey, System.currentTimeMillis()),
        )
    }

    /** Wie [remove], bei Filmen und Folgen samt der anderen angefangenen Fassungen - sonst rückte die nächste nach. */
    suspend fun forget(entry: WatchHistoryEntity) {
        val key = entry.versionKey()
        if (key != null) dao.all().filter { it.contentKey != entry.contentKey && it.isOpen() && it.versionKey() == key }.forEach { remove(it.contentKey) }
        remove(entry.contentKey)
    }

    /** Film und Folge stehen nur einmal da, mit der zuletzt gesehenen Fassung - und gar nicht, wenn sie in einer anderen zu Ende sind. */
    fun observeContinueWatching(): Flow<List<WatchHistoryEntity>> =
        combine(dao.observeContinueWatching(), dao.observeRecentlyFinished(limit = 200), ::currentVersions)

    fun observeRecent(): Flow<List<WatchHistoryEntity>> = dao.observeRecent()

    fun observeRecentlyFinished(): Flow<List<WatchHistoryEntity>> =
        dao.observeRecentlyFinished().map { list -> list.distinctBy { it.versionKey() ?: it.contentKey } }

    fun observeRecentChannels(limit: Int = 8): Flow<List<WatchHistoryEntity>> = dao.observeRecentChannels(limit)

    /**
     * contentKey ("vod_…", "episode_…") → gesehener Anteil 0…1, siehe [WATCHED_FRACTION]. Filme
     * zusätzlich unter [vodTitleKey], Folgen unter [episodeTitleKey] (jeweils der weiteste Stand) -
     * siehe [vodFraction], [episodeFraction].
     */
    fun observeWatchProgress(): Flow<Map<String, Float>> = dao.observeProgress().map { rows ->
        val result = HashMap<String, Float>(rows.size * 2)
        for (row in rows) {
            val fraction = (row.positionMs.toFloat() / row.durationMs).coerceIn(0f, 1f)
            result[row.contentKey] = fraction
            val titleKey = watchTitleKey(row.contentKey, row.title, row.subtitle)
            if (titleKey != null) result[titleKey] = maxOf(result[titleKey] ?: 0f, fraction)
        }
        result
    }

    suspend fun getLastChannel(): WatchHistoryEntity? = dao.getLastChannel()

    /** Ein einzelner Eintrag - für "die nächste Folge" per Sprachbefehl. */
    suspend fun entry(contentKey: String): WatchHistoryEntity? = dao.get(contentKey)

    /**
     * Lokaler Fortsetzen-Punkt für Xtream-Filme/-Episoden (Emby führt seinen eigenen): 0, wenn nie
     * angefangen oder praktisch zu Ende gesehen - gleiche 95-%-Grenze wie "Weiterschauen". Wer die
     * Fassung wechselt, macht dort weiter, wo er in der anderen war.
     */
    suspend fun resumePosition(target: WatchTarget): Long =
        states(listOf(target))[target.contentKey]?.takeIf { it.isUnfinished() }?.positionMs ?: 0L

    /** Der Stand mehrerer Titel auf einmal, siehe [currentStates]. */
    suspend fun states(targets: List<WatchTarget>): Map<String, WatchHistoryEntity> = currentStates(targets, dao.all())

    /**
     * Die zuletzt gesehene unter mehreren Fassungen eines Films - null, wenn keine angefangen oder die
     * zuletzt gesehene zu Ende ist. Ihr Stand gilt für den Film: wer mittendrin die Fassung wechselt,
     * macht dort weiter, wo er war.
     */
    suspend fun startedVersion(streamIds: List<Int>): WatchHistoryEntity? =
        dao.newestOf(streamIds.map(::vodWatchKey))?.takeIf { it.isUnfinished() }

    /**
     * Von Hand als gesehen bzw. ungesehen markieren (Menü auf langes OK).
     *
     * Gesehen: ein angefangener Eintrag springt ans Ende; gibt es keinen, entsteht einer mit Stand
     * 1 von 1 ms - das zählt als gesehen, steht aber weder in "Weiterschauen" noch in "Zuletzt
     * angesehen". Ungesehen: zurück auf Anfang, und zwar auch für Einträge unter anderer ID mit
     * demselben Titel (siehe [watchTitleKey]) - sonst bliebe der Haken über den Titel stehen. Reine
     * Markierungen verschwinden ganz (mit Grabstein, damit der Abgleich sie nicht zurückholt).
     */
    suspend fun setWatched(targets: List<WatchTarget>, watched: Boolean) {
        if (targets.isEmpty()) return
        val now = System.currentTimeMillis()
        if (watched) {
            // Angefangene und vorgemerkte andere Fassungen mitziehen, sonst blieben sie in "Weiterschauen".
            val titles = targets.mapNotNullTo(HashSet()) { versionKey(it.sourceType, it.title, it.subtitle) }
            if (titles.isNotEmpty()) {
                dao.all().filter { it.isOpen() && it.versionKey() in titles }.forEach {
                    val end = if (it.isNextUp()) MARKED_DURATION_MS else it.durationMs
                    dao.upsert(it.copy(positionMs = end, durationMs = end, updatedAt = now))
                }
            }
            for (target in targets) {
                val existing = dao.get(target.contentKey)
                dao.upsert(
                    // Echte Wiedergabe: ans Ende. Markierung oder vorgemerkte nächste Folge: neue Markierung.
                    if (existing != null && existing.durationMs > NEXT_UP_DURATION_MS) {
                        existing.copy(positionMs = existing.durationMs, updatedAt = now)
                    } else {
                        WatchHistoryEntity(
                            contentKey = target.contentKey,
                            sourceType = target.sourceType,
                            title = target.title,
                            imageUrl = target.imageUrl,
                            positionMs = MARKED_DURATION_MS,
                            durationMs = MARKED_DURATION_MS,
                            updatedAt = now,
                            resumeStreamUrl = target.resumeStreamUrl,
                            backdropUrl = target.backdropUrl,
                            subtitle = target.subtitle,
                        )
                    },
                )
            }
        } else {
            val keys = targets.mapTo(HashSet()) { it.contentKey }
            val titleKeys = targets.mapNotNullTo(HashSet()) { watchTitleKey(it.contentKey, it.title, it.subtitle) }
            for (entry in dao.all()) {
                if (entry.positionMs <= 0) continue
                val matches = entry.contentKey in keys || watchTitleKey(entry.contentKey, entry.title, entry.subtitle) in titleKeys
                if (!matches) continue
                if (entry.durationMs <= MARKED_DURATION_MS) remove(entry.contentKey) else dao.upsert(entry.copy(positionMs = 0L, updatedAt = now))
            }
        }
    }

    /** Nur vorhandene Einträge nachziehen (Emby - dort führt der Server den Stand). */
    suspend fun updateExisting(contentKeys: List<String>, watched: Boolean) {
        val now = System.currentTimeMillis()
        for (key in contentKeys) {
            val entry = dao.get(key) ?: continue
            if (entry.durationMs <= 0) continue
            dao.upsert(entry.copy(positionMs = if (watched) entry.durationMs else 0L, updatedAt = now))
        }
    }

    /**
     * Die nächste Folge in "Weiterschauen" vormerken, sobald eine Folge zu Ende gesehen ist. Nicht,
     * wenn sie schon angefangen, gesehen (in welcher Fassung auch immer) oder bereits vorgemerkt ist.
     * Spielt man sie, ersetzt der echte Stand den Eintrag (gleicher contentKey); über den Abgleich steht
     * sie auch auf dem anderen Gerät.
     */
    suspend fun recordNextUp(target: WatchTarget) {
        val existing = dao.get(target.contentKey)
        if (existing != null && (existing.positionMs > 0 || existing.isNextUp())) return
        if ((states(listOf(target))[target.contentKey]?.positionMs ?: 0L) > 0) return
        dao.upsert(
            WatchHistoryEntity(
                contentKey = target.contentKey,
                sourceType = target.sourceType,
                title = target.title,
                imageUrl = target.imageUrl,
                positionMs = 0L,
                durationMs = NEXT_UP_DURATION_MS,
                updatedAt = System.currentTimeMillis(),
                resumeStreamUrl = target.resumeStreamUrl,
                backdropUrl = target.backdropUrl,
                subtitle = target.subtitle,
            ),
        )
    }

    suspend fun recordProgress(target: WatchTarget, positionMs: Long, durationMs: Long) {
        val isLive = target.sourceType == "LIVE_CHANNEL"
        dao.upsert(
            WatchHistoryEntity(
                contentKey = target.contentKey,
                sourceType = target.sourceType,
                title = target.title,
                imageUrl = target.imageUrl,
                positionMs = if (isLive) 0L else positionMs,
                durationMs = if (isLive) 0L else durationMs,
                updatedAt = System.currentTimeMillis(),
                resumeStreamUrl = target.resumeStreamUrl,
                backdropUrl = target.backdropUrl,
                subtitle = target.subtitle,
            ),
        )
    }
}
