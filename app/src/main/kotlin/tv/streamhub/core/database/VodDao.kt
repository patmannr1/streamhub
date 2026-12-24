package tv.streamhub.core.database

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.RawQuery
import androidx.room.Transaction
import androidx.sqlite.db.SupportSQLiteQuery
import tv.streamhub.core.provider.ProviderIds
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

    /** Filme eines Anbieters nach Name, siehe FilmVersions.searchPattern. */
    @Query("SELECT * FROM vod_items WHERE streamId BETWEEN :from AND :to AND name LIKE :pattern ESCAPE '\\' LIMIT 200")
    suspend fun named(pattern: String, from: Int, to: Int): List<VodItemEntity>

    /** Filme eines Anbieters, deren Titel so anfängt - auch hinter einem Kürzel wie "DE: ", siehe FilmSeries.searchPattern. */
    @Query("SELECT * FROM vod_items WHERE streamId BETWEEN :from AND :to AND (name LIKE :pattern OR name LIKE '% ' || :pattern) LIMIT 1000")
    suspend fun startingWith(pattern: String, from: Int, to: Int): List<VodItemEntity>

    @Query("SELECT * FROM vod_items WHERE addedAt IS NOT NULL ORDER BY addedAt DESC LIMIT :limit")
    fun observeRecentlyAdded(limit: Int = 20): Flow<List<VodItemEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertCategories(categories: List<VodCategoryEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertItems(items: List<VodItemEntity>)

    @Query("DELETE FROM vod_categories WHERE categoryId NOT GLOB '${ProviderIds.EXTRA_TEXT_GLOB}'")
    suspend fun clearFirstCategories()

    @Query("DELETE FROM vod_categories WHERE categoryId GLOB '@' || :slot || ':*'")
    suspend fun clearExtraCategories(slot: Int)

    @Query("DELETE FROM vod_items WHERE streamId BETWEEN :from AND :to")
    suspend fun clearItems(from: Int, to: Int)

    /** Nur den Katalog eines Anbieters austauschen, siehe [LiveTvDao.replaceCatalog]. */
    @Transaction
    suspend fun replaceCatalog(slot: Int, categories: List<VodCategoryEntity>, items: List<VodItemEntity>) {
        if (slot == ProviderIds.FIRST_SLOT) clearFirstCategories() else clearExtraCategories(slot)
        ProviderIds.range(slot).let { clearItems(it.first, it.last) }
        insertCategories(categories)
        insertItems(items)
    }
}
