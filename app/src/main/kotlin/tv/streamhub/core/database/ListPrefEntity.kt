package tv.streamhub.core.database

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

/**
 * Eigene Ordnung in Live TV: Kategorien ausblenden oder nach oben holen, Sender ausblenden.
 *
 * Wieder einblenden setzt nur das Flag zurück, die Zeile bleibt - mit neuem Zeitstempel. So reicht
 * im Geräteabgleich "jüngerer Stand gewinnt", ohne Grabsteine.
 */
@Entity(tableName = "list_prefs")
data class ListPrefEntity(
    /** "cat:{categoryId}", "ch:{groupKey}" (Sender als Ganzes, alle Qualitätsvarianten), "team:{Vereinsschlüssel}" oder [FAVORITE_ORDER_KEY]. */
    @PrimaryKey val key: String,
    val hidden: Boolean,
    /** Nur Kategorien: ganz oben in der Seitenleiste. */
    val pinned: Boolean,
    /** Anzeigename - für die Liste "Ausgeblendet" in den Einstellungen. */
    val label: String,
    val updatedAt: Long,
) {
    companion object {
        fun categoryKey(categoryId: String) = "cat:$categoryId"
        fun channelKey(groupKey: String) = "ch:$groupKey"

        /** Lieblingsverein der Sport-Übersicht ("team:hamburger") - pinned = Favorit, label = Name. */
        const val TEAM_PREFIX = "team:"
        fun teamKey(teamKey: String) = "$TEAM_PREFIX$teamKey"

        /** Reihenfolge der Lieblingssender - label = ihre streamIds (siehe FavoriteOrder), nie hidden/pinned. */
        const val FAVORITE_ORDER_KEY = "order:favorites"
    }
}

@Dao
interface ListPrefDao {
    @Query("SELECT * FROM list_prefs")
    fun observeAll(): Flow<List<ListPrefEntity>>

    @Query("SELECT * FROM list_prefs")
    suspend fun all(): List<ListPrefEntity>

    @Query("SELECT * FROM list_prefs WHERE `key` = :key")
    suspend fun get(key: String): ListPrefEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(pref: ListPrefEntity)

    /** Nur beim Entfernen eines Anbieters - sonst bleiben die Zeilen für den Geräteabgleich stehen. */
    @Query("DELETE FROM list_prefs WHERE `key` = :key")
    suspend fun delete(key: String)
}
