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
    @Query("SELECT * FROM series WHERE name = :name COLLATE NOCASE LIMIT 5")
    suspend fun byName(name: String): List<SeriesEntity>

    @Query("SELECT * FROM series WHERE lastModifiedAt IS NOT NULL ORDER BY lastModifiedAt DESC LIMIT :limit")
    fun observeRecentlyAdded(limit: Int = 20): Flow<List<SeriesEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertCategories(categories: List<SeriesCategoryEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertSeries(series: List<SeriesEntity>)

    @Query("DELETE FROM series_categories")
    suspend fun clearCategories()

    @Query("DELETE FROM series")
    suspend fun clearSeries()

    @Transaction
    suspend fun replaceCatalog(categories: List<SeriesCategoryEntity>, series: List<SeriesEntity>) {
        clearCategories()
        clearSeries()
        insertCategories(categories)
        insertSeries(series)
    }
}
