package tv.streamhub.core.database

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query

@Dao
interface SyncDao {

    @Query("SELECT * FROM sync_tombstones WHERE kind = :kind")
    suspend fun tombstones(kind: String): List<SyncTombstoneEntity>

    @Query("SELECT * FROM sync_tombstones")
    suspend fun allTombstones(): List<SyncTombstoneEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun addTombstone(tombstone: SyncTombstoneEntity)

    @Query("DELETE FROM sync_tombstones WHERE kind = :kind AND `key` = :key")
    suspend fun removeTombstone(kind: String, key: String)

    /** Alte Grabsteine wegräumen - nach der Frist hat jedes Gerät sie längst gesehen. */
    @Query("DELETE FROM sync_tombstones WHERE deletedAt < :before")
    suspend fun deleteOldTombstones(before: Long)
}
