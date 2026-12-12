package tv.streamhub.feature.common

import androidx.compose.foundation.lazy.grid.LazyGridState

/**
 * Wo ein Katalograster (Filme, Serien, Meine Medien) beim Verlassen stand: Kategorie bzw. Ebene,
 * zuletzt fokussierte Kachel und Scrollposition. Liegt im ViewModel, das mit der Activity lebt -
 * der Screen selbst verschwindet beim Öffnen des Details aus der Komposition und fing danach oben
 * neu an.
 */
data class GridPosition<K>(
    val categoryId: String,
    val itemId: K,
    val firstVisibleIndex: Int,
    val firstVisibleOffset: Int,
)

/**
 * Liegt Kachel [index] außerhalb des sichtbaren Bereichs: Raster so verschieben, dass ihre Reihe als
 * zweite oben steht, und true melden - den Fokus dann erst im nächsten Bild anfordern. Vor der
 * ersten Messung (noch keine sichtbaren Kacheln) oder wenn sie schon sichtbar ist: false.
 */
suspend fun LazyGridState.bringIntoReach(index: Int, columns: Int): Boolean {
    val visible = layoutInfo.visibleItemsInfo
    if (visible.isEmpty() || visible.any { it.index == index }) return false
    scrollToItem((index - index % columns - columns).coerceAtLeast(0))
    return true
}
