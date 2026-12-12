package tv.streamhub.core.repository

import tv.streamhub.core.database.MediaFavoriteDao
import tv.streamhub.core.database.MediaFavoriteEntity
import tv.streamhub.core.database.SeriesEntity
import tv.streamhub.core.database.SyncDao
import tv.streamhub.core.database.SyncTombstoneEntity
import tv.streamhub.core.database.VodItemEntity
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

/** Favoriten für Filme, Serien und Emby-Titel (Sender-Favoriten liegen im [XtreamRepository]). */
class MediaFavoritesRepository(
    private val dao: MediaFavoriteDao,
    private val syncDao: SyncDao,
) {
    fun observeAll(): Flow<List<MediaFavoriteEntity>> = dao.observeAll()

    fun observeKeys(): Flow<Set<String>> = dao.observeAll().map { list -> list.mapTo(HashSet()) { it.key } }

    /** An/aus. Entfernen hinterlässt einen Grabstein - sonst holt der Geräteabgleich den Eintrag zurück. */
    suspend fun toggle(favorite: MediaFavoriteEntity) {
        val now = System.currentTimeMillis()
        if (dao.exists(favorite.key)) {
            dao.delete(favorite.key)
            syncDao.addTombstone(SyncTombstoneEntity(SyncTombstoneEntity.KIND_MEDIA_FAVORITE, favorite.key, now))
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
