package tv.streamhub.core.repository

import tv.streamhub.core.database.MediaFavoriteDao
import tv.streamhub.core.database.MediaFavoriteEntity
import tv.streamhub.core.database.SeriesEntity
import tv.streamhub.core.database.SyncDao
import tv.streamhub.core.database.SyncTombstoneEntity
import tv.streamhub.core.database.VodItemEntity
import tv.streamhub.core.provider.ProviderIds
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

/**
 * Nur Filme: gleich für alle Fassungen desselben Films beim selben Anbieter - gemerkt wird der Film,
 * nicht die Datei (siehe [FilmVersions]); 3D ist ein eigener Film. null ohne Jahr im Titel: dann zählt nur der Eintrag selbst.
 */
val MediaFavoriteEntity.filmKey: String?
    get() = if (kind == MediaFavoriteEntity.KIND_VOD && FilmVersions.hasYear(title)) "film:${refId.toIntOrNull()?.let(ProviderIds::slotOf)}:${FilmVersions.titleKey(title)}" else null

/** Ist [favorite] gemerkt? Bei Filmen zählt jede Fassung. Empfänger: [MediaFavoritesRepository.observeKeys]. */
fun Set<String>.isFavorite(favorite: MediaFavoriteEntity): Boolean = favorite.key in this || favorite.filmKey?.let { it in this } == true

/** Favoriten für Filme, Serien und Emby-Titel (Sender-Favoriten liegen im [XtreamRepository]). */
class MediaFavoritesRepository(
    private val dao: MediaFavoriteDao,
    private val syncDao: SyncDao,
) {
    /** Zuletzt gemerkte zuerst; ein in zwei Fassungen gemerkter Film steht einmal da. */
    fun observeAll(): Flow<List<MediaFavoriteEntity>> = dao.observeAll().map { list -> list.distinctBy { it.filmKey ?: it.key } }

    /** Für [isFavorite]: die Schlüssel aller Einträge, bei Filmen zusätzlich der des Films. */
    fun observeKeys(): Flow<Set<String>> = dao.observeAll().map { list -> list.flatMapTo(HashSet()) { listOfNotNull(it.key, it.filmKey) } }

    /** An/aus. Entfernen hinterlässt einen Grabstein - sonst holt der Geräteabgleich den Eintrag zurück. */
    suspend fun toggle(favorite: MediaFavoriteEntity) {
        val now = System.currentTimeMillis()
        val film = favorite.filmKey
        val known = dao.all().filter { it.key == favorite.key || (film != null && it.filmKey == film) }
        if (known.isNotEmpty()) {
            known.forEach {
                dao.delete(it.key)
                syncDao.addTombstone(SyncTombstoneEntity(SyncTombstoneEntity.KIND_MEDIA_FAVORITE, it.key, now))
            }
        } else {
            dao.upsert(favorite.copy(addedAt = now))
            syncDao.removeTombstone(SyncTombstoneEntity.KIND_MEDIA_FAVORITE, favorite.key)
        }
    }

    companion object {
        fun forVod(item: VodItemEntity) = MediaFavoriteEntity(
            key = MediaFavoriteEntity.vodKey(item.streamId),
            kind = MediaFavoriteEntity.KIND_VOD,
            refId = item.streamId.toString(),
            title = item.name,
            imageUrl = item.streamIcon,
            addedAt = 0L,
        )

        fun forSeries(series: SeriesEntity) = MediaFavoriteEntity(
            key = MediaFavoriteEntity.seriesKey(series.seriesId),
            kind = MediaFavoriteEntity.KIND_SERIES,
            refId = series.seriesId.toString(),
            title = series.name,
            imageUrl = series.cover,
            addedAt = 0L,
        )

        fun forEmby(item: EmbyItem) = MediaFavoriteEntity(
            key = MediaFavoriteEntity.embyKey(item.id),
            kind = MediaFavoriteEntity.KIND_EMBY,
            refId = item.id,
            // Episoden allein heißen oft nur "Pilot" - mit Serienname bleibt erkennbar, was es ist.
            title = item.seriesName?.let { "$it: ${item.name}" } ?: item.name,
            imageUrl = null,
            embyType = item.type,
            addedAt = 0L,
        )

        /** Emby-Typen, die sich von der Startseite aus sinnvoll wieder öffnen lassen (keine Ordner). */
        val FAVORABLE_EMBY_TYPES = setOf("Movie", "Series", "Episode", "Video", "Audio")
    }
}
