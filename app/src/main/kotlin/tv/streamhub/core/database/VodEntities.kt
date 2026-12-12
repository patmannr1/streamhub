package tv.streamhub.core.database

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "vod_categories")
data class VodCategoryEntity(
    @PrimaryKey val categoryId: String,
    val categoryName: String,
)

@Entity(tableName = "vod_items")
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
