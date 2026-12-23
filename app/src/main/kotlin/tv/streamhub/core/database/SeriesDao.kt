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
interface SeriesDao {

    @Query("SELECT * FROM series_categories ORDER BY categoryName")
    fun observeCategories(): Flow<List<SeriesCategoryEntity>>

    @Query("SELECT * FROM series WHERE categoryId = :categoryId ORDER BY name")
    fun observeSeries(categoryId: String): Flow<List<SeriesEntity>>

    /** Suche nach Wörtern - die Abfrage baut [CatalogSearch]. */
    @RawQuery
    suspend fun search(query: SupportSQLiteQuery): List<SeriesEntity>

    /** Gemerkte Serien, zuletzt gemerkte zuerst. */
    @Query(
        "SELECT s.* FROM series s JOIN media_favorites f ON f.`key` = 'series:' || s.seriesId " +
            "ORDER BY f.addedAt DESC",
    )
    fun observeFavorites(): Flow<List<SeriesEntity>>

    @Query("SELECT * FROM series WHERE seriesId = :seriesId")
    suspend fun byId(seriesId: Int): SeriesEntity?

    /** Serien mit genau diesem Namen - derselbe Titel steht manchmal in mehreren Kategorien. */
    @Query("SELECT * FROM series WHERE name = :name COLLATE NOCASE AND seriesId BETWEEN :from AND :to LIMIT 5")
    suspend fun byName(name: String, from: Int, to: Int): List<SeriesEntity>

    /** Serien eines Anbieters nach Name, siehe CatalogVersions.searchPattern. */
    @Query("SELECT * FROM series WHERE seriesId BETWEEN :from AND :to AND name LIKE :pattern ESCAPE '\\' LIMIT 200")
    suspend fun named(pattern: String, from: Int, to: Int): List<SeriesEntity>

    @Query("SELECT * FROM series WHERE lastModifiedAt IS NOT NULL ORDER BY lastModifiedAt DESC LIMIT :limit")
    fun observeRecentlyAdded(limit: Int = 20): Flow<List<SeriesEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertCategories(categories: List<SeriesCategoryEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertSeries(series: List<SeriesEntity>)

    @Query("DELETE FROM series_categories WHERE categoryId NOT GLOB '${ProviderIds.EXTRA_TEXT_GLOB}'")
    suspend fun clearFirstCategories()

    @Query("DELETE FROM series_categories WHERE categoryId GLOB '@' || :slot || ':*'")
    suspend fun clearExtraCategories(slot: Int)

    @Query("DELETE FROM series WHERE seriesId BETWEEN :from AND :to")
    suspend fun clearSeries(from: Int, to: Int)

    /** Nur den Katalog eines Anbieters austauschen, siehe [LiveTvDao.replaceCatalog]. */
    @Transaction
    suspend fun replaceCatalog(slot: Int, categories: List<SeriesCategoryEntity>, series: List<SeriesEntity>) {
        if (slot == ProviderIds.FIRST_SLOT) clearFirstCategories() else clearExtraCategories(slot)
        ProviderIds.range(slot).let { clearSeries(it.first, it.last) }
        insertCategories(categories)
        insertSeries(series)
    }
}
