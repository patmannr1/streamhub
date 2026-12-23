package tv.streamhub.core.database

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface WatchHistoryDao {

    /**
     * Angefangene Titel - und die nächste Folge nach einer zu Ende gesehenen (Dauer 2 ms, Stand 0,
     * siehe WatchHistoryRepository.recordNextUp).
     */
    @Query(
        "SELECT * FROM watch_history WHERE (positionMs > 0 AND durationMs > 0 " +
            "AND positionMs < durationMs * 0.95) OR (durationMs = 2 AND positionMs = 0) " +
            "ORDER BY updatedAt DESC LIMIT :limit",
    )
    fun observeContinueWatching(limit: Int = 20): Flow<List<WatchHistoryEntity>>

    @Query("SELECT * FROM watch_history ORDER BY updatedAt DESC LIMIT :limit")
    fun observeRecent(limit: Int = 20): Flow<List<WatchHistoryEntity>>

    /**
     * "Zuletzt angesehen": zu Ende gesehene Filme/Folgen/Emby-Titel. Ohne Einträge, die nur von Hand
     * als gesehen markiert wurden oder als nächste Folge vorgemerkt sind (Dauer 1 bzw. 2 ms, siehe
     * WatchHistoryRepository) - die wurden hier nie geschaut und würden die Zeile sonst füllen.
     */
    @Query(
        "SELECT * FROM watch_history WHERE sourceType != 'LIVE_CHANNEL' " +
            "AND (durationMs = 0 OR (durationMs > 2 AND positionMs >= durationMs * 0.95)) " +
            "ORDER BY updatedAt DESC LIMIT :limit",
    )
    fun observeRecentlyFinished(limit: Int = 20): Flow<List<WatchHistoryEntity>>

    @Query("SELECT * FROM watch_history WHERE sourceType = 'LIVE_CHANNEL' ORDER BY updatedAt DESC LIMIT 1")
    suspend fun getLastChannel(): WatchHistoryEntity?

    /** Die zuletzt geschauten Sender für "Jetzt im TV" - als Flow, damit Home nach jeder Wiedergabe aktuell ist. */
    @Query("SELECT * FROM watch_history WHERE sourceType = 'LIVE_CHANNEL' ORDER BY updatedAt DESC LIMIT :limit")
    fun observeRecentChannels(limit: Int = 8): Flow<List<WatchHistoryEntity>>

    /** Stand je Xtream-Film und -Folge - für Gesehen-Haken und Fortschrittsbalken in Rastern und Detailseiten. */
    @Query(
        "SELECT contentKey, title, subtitle, positionMs, durationMs FROM watch_history " +
            "WHERE durationMs > 0 AND sourceType IN ('VOD', 'SERIES_EPISODE')",
    )
    fun observeProgress(): Flow<List<WatchProgressRow>>

    /** Vollständiger Verlauf - nur für den Geräteabgleich, die UI arbeitet mit den Flows oben. */
    @Query("SELECT * FROM watch_history")
    suspend fun all(): List<WatchHistoryEntity>

    @Query("SELECT * FROM watch_history WHERE contentKey = :contentKey LIMIT 1")
    suspend fun get(contentKey: String): WatchHistoryEntity?

    @Query("SELECT * FROM watch_history WHERE contentKey IN (:contentKeys) ORDER BY updatedAt DESC LIMIT 1")
    suspend fun newestOf(contentKeys: List<String>): WatchHistoryEntity?

    @Query("DELETE FROM watch_history WHERE contentKey = :contentKey")
    suspend fun delete(contentKey: String)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: WatchHistoryEntity)
}
