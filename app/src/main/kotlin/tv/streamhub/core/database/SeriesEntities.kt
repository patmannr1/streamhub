package tv.streamhub.core.database

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(tableName = "series_categories")
data class SeriesCategoryEntity(
    @PrimaryKey val categoryId: String,
    val categoryName: String,
)

/**
 * Nur die Serien-Übersicht wird gecacht. Staffeln/Episoden werden erst beim Öffnen einer
 * Serie live abgerufen (get_series_info) - Vorab-Sync für alle Serien wäre unnötig teuer.
 *
 * Indizes seit DB v14: Kategorie öffnen und "Neue Serien" ohne Durchsuchen des ganzen Katalogs.
 */
@Entity(
    tableName = "series",
    indices = [Index("categoryId"), Index("lastModifiedAt")],
)
data class SeriesEntity(
    @PrimaryKey val seriesId: Int,
    val name: String,
    val categoryId: String,
    val cover: String?,
    val plot: String?,
    val rating: String?,
    /** Xtream "last_modified" (Unix-Zeit) als Epoch-Millis - für "Neue Serien" auf dem Startbildschirm. Seit DB v4. */
    val lastModifiedAt: Long? = null,
)
