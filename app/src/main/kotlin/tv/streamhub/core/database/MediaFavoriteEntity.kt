package tv.streamhub.core.database

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

/**
 * Als Favorit gemerkter Film, gemerkte Serie oder gemerkter Emby-Titel - Gegenstück zu
 * [FavoriteChannelEntity] für alles, was kein Sender ist. Eine Tabelle für alle Quellen, damit
 * die Startseite sie in einer Zeile zeigen kann.
 */
@Entity(tableName = "media_favorites")
data class MediaFavoriteEntity(
    /** "vod:<streamId>", "series:<seriesId>", "emby:<itemId>" - eindeutig über alle Quellen. */
    @PrimaryKey val key: String,
    /** [KIND_VOD], [KIND_SERIES] oder [KIND_EMBY]. */
    val kind: String,
    /** ID in der jeweiligen Quelle. */
    val refId: String,
    val title: String,
    /**
     * Nur Anbieter-Bilder (Filme, Serien). Emby-Bilder baut die App aus der ID neu - deren
     * Adresse trägt das Emby-Token und gehört weder hierher noch in den Geräteabgleich.
     */
    val imageUrl: String?,
    /** Emby-Typ (Movie, Series, Video …) - entscheidet, wie der Eintrag geöffnet wird. */
    val embyType: String? = null,
    val addedAt: Long,
) {
    companion object {
        const val KIND_VOD = "VOD"
        const val KIND_SERIES = "SERIES"
        const val KIND_EMBY = "EMBY"

        fun vodKey(streamId: Int) = "vod:$streamId"
        fun seriesKey(seriesId: Int) = "series:$seriesId"
        fun embyKey(itemId: String) = "emby:$itemId"
    }
}

@Dao
interface MediaFavoriteDao {
    @Query("SELECT * FROM media_favorites ORDER BY addedAt DESC")
    fun observeAll(): Flow<List<MediaFavoriteEntity>>

    @Query("SELECT * FROM media_favorites")
    suspend fun all(): List<MediaFavoriteEntity>

    @Query("SELECT EXISTS(SELECT 1 FROM media_favorites WHERE `key` = :key)")
    suspend fun exists(key: String): Boolean

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(favorite: MediaFavoriteEntity)

    @Query("DELETE FROM media_favorites WHERE `key` = :key")
    suspend fun delete(key: String)
}
