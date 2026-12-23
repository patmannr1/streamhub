package tv.streamhub.core.database

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import tv.streamhub.core.provider.ProviderIds

/**
 * Eine Sendung aus dem komplett vorgeladenen Programm (XMLTV des Anbieters, siehe core/epg).
 *
 * Gespeichert je EPG-Kennung, nicht je Sender: die Qualitätsvarianten eines Senders (HD, FHD, HEVC)
 * teilen sich dieselbe Kennung, das Programm liegt also nur einmal da.
 */
@Entity(tableName = "epg_programs", primaryKeys = ["epgChannelId", "startMillis"])
data class EpgProgramEntity(
    val epgChannelId: String,
    val startMillis: Long,
    val endMillis: Long,
    val title: String,
    val subtitle: String?,
    val description: String?,
    /** Zeitpunkt des Imports - was ein neuer Import nicht mehr liefert, fällt danach heraus. */
    val importedAt: Long,
)

/** Eine Sendung ohne Beschreibung - für den Programm-Export der Sprachsteuerung (spart Speicher). */
data class EpgExportRow(
    val epgChannelId: String,
    val startMillis: Long,
    val endMillis: Long,
    val title: String,
    val subtitle: String?,
)

@Dao
interface EpgDao {
    @Query(
        "SELECT epgChannelId, startMillis, endMillis, title, subtitle FROM epg_programs " +
            "WHERE epgChannelId IN (:ids) AND endMillis > :from ORDER BY epgChannelId, startMillis",
    )
    suspend fun exportRows(ids: List<String>, from: Long): List<EpgExportRow>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(programs: List<EpgProgramEntity>)

    // Nach einem vollständigen Import fällt weg, was er nicht mehr geliefert hat - getrennt nach Herkunft:
    // Fällt einer der Anbieter aus, bleibt dessen altes Programm stehen.

    @Query(
        "DELETE FROM epg_programs WHERE importedAt < :importedAt AND epgChannelId NOT GLOB 'x:*' " +
            "AND epgChannelId NOT GLOB '${ProviderIds.EXTRA_TEXT_GLOB}'",
    )
    suspend fun deleteFirstImportedBefore(importedAt: Long)

    /** Weitere Anbieter (Platz 1-8, siehe ProviderIds). */
    @Query("DELETE FROM epg_programs WHERE importedAt < :importedAt AND epgChannelId GLOB '@' || :slot || ':*'")
    suspend fun deleteExtraImportedBefore(slot: Int, importedAt: Long)

    suspend fun deleteImportedBefore(slot: Int, importedAt: Long) =
        if (slot == ProviderIds.FIRST_SLOT) deleteFirstImportedBefore(importedAt) else deleteExtraImportedBefore(slot, importedAt)

    /** Die zweite Programmquelle (core/epg/ExtraEpg), gemeinsam für alle Anbieter. */
    @Query("DELETE FROM epg_programs WHERE importedAt < :importedAt AND epgChannelId GLOB 'x:*'")
    suspend fun deleteAdditionalImportedBefore(importedAt: Long)

    /** Kennungen, zu denen gerade Sendungen da sind. */
    @Query("SELECT DISTINCT epgChannelId FROM epg_programs")
    suspend fun channelIds(): List<String>

    @Query("DELETE FROM epg_programs WHERE endMillis < :before")
    suspend fun deleteEndedBefore(before: Long)

    @Query("SELECT COUNT(*) FROM epg_programs")
    suspend fun count(): Int

    @Query(
        "SELECT * FROM epg_programs WHERE epgChannelId = :epgChannelId AND startMillis <= :at " +
            "AND endMillis > :at ORDER BY startMillis DESC LIMIT 1",
    )
    suspend fun programAt(epgChannelId: String, at: Long): EpgProgramEntity?

    @Query(
        "SELECT * FROM epg_programs WHERE epgChannelId IN (:epgChannelIds) AND startMillis <= :at " +
            "AND endMillis > :at",
    )
    suspend fun programsAt(epgChannelIds: List<String>, at: Long): List<EpgProgramEntity>

    @Query(
        "SELECT * FROM epg_programs WHERE epgChannelId = :epgChannelId AND endMillis > :from " +
            "AND startMillis < :to ORDER BY startMillis",
    )
    suspend fun programs(epgChannelId: String, from: Long, to: Long): List<EpgProgramEntity>

    /** Programmsuche: Titel oder Episodentitel, nur was noch nicht vorbei ist, früheste zuerst. */
    @Query(
        "SELECT * FROM epg_programs WHERE endMillis > :from AND (title LIKE '%' || :query || '%' " +
            "OR subtitle LIKE '%' || :query || '%') ORDER BY startMillis LIMIT :limit",
    )
    suspend fun search(query: String, from: Long, limit: Int): List<EpgProgramEntity>

    /**
     * Sendungen, die nach Spiel oder Konferenz aussehen - jeder Titel mit " - " (sportdigital schreibt
     * "Feyenoord - Ajax, Eredivisie (14. Spieltag)" ohne Doppelpunkt). Die eigentliche Erkennung macht
     * core/sport (Abgleich mit dem Spielplan), hier wird nur grob vorsortiert.
     */
    @Query(
        "SELECT * FROM epg_programs WHERE endMillis > :from AND startMillis < :to " +
            // " x " (Portugal), " / " (beIN Frankreich), " – " (Spanien), " vs" (England/USA) und
            // Titel ohne Vereine ("MLS Soccer", "Fútbol LaLiga") - die ordnet die Uhrzeit zu.
            "AND (title LIKE '% - %' OR title LIKE '%Konferenz%' OR title LIKE '% x %' OR title LIKE '% / %' " +
            "OR title LIKE '% – %' OR title LIKE '% vs%' OR title LIKE '%soccer%' OR title LIKE '%fútbol%' " +
            "OR title LIKE '%futbol%') ORDER BY startMillis",
    )
    suspend fun sportCandidates(from: Long, to: Long): List<EpgProgramEntity>
}
