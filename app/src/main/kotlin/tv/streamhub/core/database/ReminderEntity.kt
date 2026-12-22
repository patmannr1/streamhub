package tv.streamhub.core.database

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

/**
 * Vorgemerkte Sendung: kurz vor Beginn bietet die App an, umzuschalten. Pro Gerät, bewusst nicht
 * im Geräteabgleich - der Hinweis soll dort erscheinen, wo man ihn gesetzt hat.
 */
@Entity(tableName = "reminders")
data class ReminderEntity(
    /** "{streamId}_{startMillis}" - eine Sendung lässt sich nur einmal vormerken. */
    @PrimaryKey val key: String,
    val streamId: Int,
    val channelName: String,
    val title: String,
    val startMillis: Long,
) {
    companion object {
        fun keyOf(streamId: Int, startMillis: Long) = "${streamId}_$startMillis"
    }
}

@Dao
interface ReminderDao {
    @Query("SELECT * FROM reminders ORDER BY startMillis")
    fun observeAll(): Flow<List<ReminderEntity>>

    @Query("SELECT EXISTS(SELECT 1 FROM reminders WHERE `key` = :key)")
    suspend fun exists(key: String): Boolean

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(reminder: ReminderEntity)

    @Query("DELETE FROM reminders WHERE `key` = :key")
    suspend fun delete(key: String)

    @Query("DELETE FROM reminders WHERE streamId BETWEEN :from AND :to")
    suspend fun deleteOf(from: Int, to: Int)

    /** Verpasste Erinnerungen (App war aus) räumen sich so selbst weg. */
    @Query("DELETE FROM reminders WHERE startMillis < :before")
    suspend fun deleteBefore(before: Long)
}
