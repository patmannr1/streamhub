package tv.streamhub.core.database

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.RawQuery
import androidx.room.Transaction
import androidx.sqlite.db.SupportSQLiteQuery
import kotlinx.coroutines.flow.Flow

@Dao
interface VodDao {

    @Query("SELECT * FROM vod_categories ORDER BY categoryName")
    fun observeCategories(): Flow<List<VodCategoryEntity>>

    @Query("SELECT * FROM vod_items WHERE categoryId = :categoryId ORDER BY name")
    fun observeItems(categoryId: String): Flow<List<VodItemEntity>>

    /** Suche nach Wörtern - die Abfrage baut [CatalogSearch]. */
    @RawQuery
    suspend fun search(query: SupportSQLiteQuery): List<VodItemEntity>

    /** Gemerkte Filme, zuletzt gemerkte zuerst. Fliegt einer aus dem Katalog, fällt er hier heraus. */
    @Query(
        "SELECT v.* FROM vod_items v JOIN media_favorites f ON f.`key` = 'vod:' || v.streamId " +
            "ORDER BY f.addedAt DESC",
    )
    fun observeFavorites(): Flow<List<VodItemEntity>>

    @Query("SELECT * FROM vod_items WHERE streamId = :streamId")
    suspend fun item(streamId: Int): VodItemEntity?

    @Query("SELECT * FROM vod_items WHERE addedAt IS NOT NULL ORDER BY addedAt DESC LIMIT :limit")
    fun observeRecentlyAdded(limit: Int = 20): Flow<List<VodItemEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertCategories(categories: List<VodCategoryEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertItems(items: List<VodItemEntity>)

    @Query("DELETE FROM vod_categories")
    suspend fun clearCategories()

    @Query("DELETE FROM vod_items")
    suspend fun clearItems()

    @Transaction
    suspend fun replaceCatalog(categories: List<VodCategoryEntity>, items: List<VodItemEntity>) {
        clearCategories()
        clearItems()
        insertCategories(categories)
        insertItems(items)
    }
}
