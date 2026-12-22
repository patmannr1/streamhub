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
interface LiveTvDao {

    @Query("SELECT * FROM live_categories ORDER BY categoryName")
    fun observeCategories(): Flow<List<LiveCategoryEntity>>

    @Query("SELECT * FROM live_channels WHERE categoryId = :categoryId ORDER BY num, name")
    fun observeChannels(categoryId: String): Flow<List<LiveChannelEntity>>

    @Query("SELECT * FROM live_channels WHERE streamId = :streamId")
    suspend fun channel(streamId: Int): LiveChannelEntity?

    @Query("SELECT * FROM live_channels WHERE hasArchive = 1")
    suspend fun archiveChannels(): List<LiveChannelEntity>

    @Query("SELECT streamId, streamUrl FROM live_channels WHERE streamUrl IS NOT NULL")
    suspend fun streamUrls(): List<ChannelStreamUrl>

    @Query("SELECT DISTINCT epgChannelId FROM live_channels WHERE epgChannelId IS NOT NULL AND epgChannelId != ''")
    suspend fun epgChannelIds(): List<String>

    @Query("SELECT * FROM live_channels WHERE epgChannelId IN (:epgChannelIds)")
    suspend fun channelsWithEpgIds(epgChannelIds: List<String>): List<LiveChannelEntity>

    /**
     * Suche nach Wörtern - die Abfrage baut [CatalogSearch]. Großzügiges Limit: die Treffer enthalten
     * noch alle Qualitätsvarianten, zusammengefasst wird danach.
     */
    @RawQuery
    suspend fun search(query: SupportSQLiteQuery): List<LiveChannelEntity>

    /** Zweite Programmquelle (core/epg/ExtraEpg): Kennung eines Senders umstellen. */
    @Query("UPDATE live_channels SET epgChannelId = :epgChannelId WHERE streamId = :streamId")
    suspend fun setEpgChannelId(streamId: Int, epgChannelId: String?)

    /** Der ganze Katalog - nur für den Sender-Export der Sprachsteuerung. */
    @Query("SELECT * FROM live_channels ORDER BY num, name")
    suspend fun allChannels(): List<LiveChannelEntity>

    @Query("SELECT COUNT(*) FROM live_channels")
    suspend fun channelCount(): Int

    @Query("SELECT * FROM live_categories")
    suspend fun categories(): List<LiveCategoryEntity>

    /** Alle Sender der Kategorie, zu der [streamId] gehört - die Zapp-Liste des Players, egal von wo gestartet. */
    @Query(
        "SELECT * FROM live_channels WHERE categoryId = " +
            "(SELECT categoryId FROM live_channels WHERE streamId = :streamId LIMIT 1) ORDER BY num, name",
    )
    suspend fun channelsInCategoryOf(streamId: Int): List<LiveChannelEntity>

    // ---------- Favoriten ----------

    @Query("SELECT streamId FROM favorite_channels")
    fun observeFavoriteIds(): Flow<List<Int>>

    @Query(
        "SELECT c.* FROM live_channels c INNER JOIN favorite_channels f ON f.streamId = c.streamId " +
            "ORDER BY f.addedAt",
    )
    fun observeFavoriteChannels(): Flow<List<LiveChannelEntity>>

    @Query(
        "SELECT c.* FROM live_channels c INNER JOIN favorite_channels f ON f.streamId = c.streamId " +
            "ORDER BY f.addedAt",
    )
    suspend fun favoriteChannels(): List<LiveChannelEntity>

    /**
     * Alle Sender aus den Kategorien der Favoriten - daraus werden die Favoriten wieder zu ganzen
     * Sendern (mit allen Qualitätsvarianten) ergänzt; gespeichert ist je Favorit nur eine streamId.
     */
    @Query(
        "SELECT * FROM live_channels WHERE categoryId IN (SELECT c.categoryId FROM live_channels c " +
            "INNER JOIN favorite_channels f ON f.streamId = c.streamId) ORDER BY num, name",
    )
    fun observeFavoritePool(): Flow<List<LiveChannelEntity>>

    @Query(
        "SELECT * FROM live_channels WHERE categoryId IN (SELECT c.categoryId FROM live_channels c " +
            "INNER JOIN favorite_channels f ON f.streamId = c.streamId) ORDER BY num, name",
    )
    suspend fun favoritePool(): List<LiveChannelEntity>

    /** Die Favoritenzeilen selbst (inkl. addedAt) - der Abgleich braucht den Zeitstempel. */
    @Query("SELECT * FROM favorite_channels")
    suspend fun favoriteEntries(): List<FavoriteChannelEntity>

    @Query("SELECT EXISTS(SELECT 1 FROM favorite_channels WHERE streamId = :streamId)")
    suspend fun isFavorite(streamId: Int): Boolean

    @Query("SELECT COUNT(*) FROM favorite_channels")
    suspend fun favoriteCount(): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun addFavorite(favorite: FavoriteChannelEntity)

    @Query("DELETE FROM favorite_channels WHERE streamId = :streamId")
    suspend fun removeFavorite(streamId: Int)

    // ---------- Gewählte Qualitätsvarianten ----------

    @Query("SELECT * FROM channel_variant_prefs")
    fun observeVariantPrefs(): Flow<List<ChannelVariantPrefEntity>>

    @Query("SELECT * FROM channel_variant_prefs")
    suspend fun variantPrefs(): List<ChannelVariantPrefEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun setVariantPref(pref: ChannelVariantPrefEntity)

    @Query("DELETE FROM channel_variant_prefs WHERE groupKey = :groupKey")
    suspend fun removeVariantPref(groupKey: String)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertCategories(categories: List<LiveCategoryEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertChannels(channels: List<LiveChannelEntity>)

    @Query("DELETE FROM live_categories WHERE categoryId NOT GLOB '${ProviderIds.EXTRA_TEXT_GLOB}'")
    suspend fun clearFirstCategories()

    @Query("DELETE FROM live_categories WHERE categoryId GLOB '@' || :slot || ':*'")
    suspend fun clearExtraCategories(slot: Int)

    @Query("DELETE FROM live_channels WHERE streamId BETWEEN :from AND :to")
    suspend fun clearChannels(from: Int, to: Int)

    /**
     * Nur den Katalog eines Anbieters austauschen (Platz [slot], siehe ProviderIds) - die der anderen
     * bleiben stehen, auch wenn einer von ihnen gerade nicht antwortet.
     */
    @Transaction
    suspend fun replaceCatalog(slot: Int, categories: List<LiveCategoryEntity>, channels: List<LiveChannelEntity>) {
        if (slot == ProviderIds.FIRST_SLOT) clearFirstCategories() else clearExtraCategories(slot)
        ProviderIds.range(slot).let { clearChannels(it.first, it.last) }
        insertCategories(categories)
        insertChannels(channels)
    }
}
