package tv.streamhub.core.database

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(tableName = "vod_categories")
data class VodCategoryEntity(
    @PrimaryKey val categoryId: String,
    val categoryName: String,
)

// Indizes seit DB v14: Kategorie öffnen und "Neue Filme" ohne Durchsuchen des ganzen Katalogs.
@Entity(
    tableName = "vod_items",
    indices = [Index("categoryId"), Index("addedAt")],
)
data class VodItemEntity(
    @PrimaryKey val streamId: Int,
    val name: String,
    val categoryId: String,
    val streamIcon: String?,
    val containerExtension: String?,
    val rating: String?,
    /** Xtream "added" (Unix-Zeit) als Epoch-Millis - für "Neue Filme" auf dem Startbildschirm. Seit DB v4. */
    val addedAt: Long? = null,
)
