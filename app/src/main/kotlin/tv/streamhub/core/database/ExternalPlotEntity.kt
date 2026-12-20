package tv.streamhub.core.database

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query

/**
 * Beschreibung von Wikipedia oder TVmaze (siehe ExternalPlots). Der Schlüssel besteht aus Art, Titel und
 * Jahr statt aus der Stream-ID: die gehört zum Anbieter und kann dort neu vergeben werden.
 */
@Entity(tableName = "external_plots")
data class ExternalPlotEntity(
    @PrimaryKey val key: String,
    /** null = gesucht und nichts Passendes gefunden. */
    val plot: String?,
    /** Adresse des Artikels, ohne "https://". */
    val source: String?,
    val fetchedAt: Long,
)

@Dao
interface ExternalPlotDao {
    @Query("SELECT * FROM external_plots WHERE `key` = :key")
    suspend fun get(key: String): ExternalPlotEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun put(plot: ExternalPlotEntity)

    @Query("DELETE FROM external_plots WHERE fetchedAt < :before")
    suspend fun deleteOlderThan(before: Long)
}
