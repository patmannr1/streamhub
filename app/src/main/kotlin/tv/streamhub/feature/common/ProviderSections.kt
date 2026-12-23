package tv.streamhub.feature.common

import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import tv.streamhub.core.designsystem.SidebarHeading
import tv.streamhub.core.provider.ProviderIds

/**
 * Kategorien der Seitenleiste. Bei mehreren Anbietern steht über den Kategorien eines jeden sein Name;
 * mit nur einem ([labels] leer) sieht alles aus wie ohne.
 *
 * [onTop]: gehört zu keinem Anbieterblock und bleibt ohne Überschrift ganz oben (Favoriten, Angeheftetes).
 */
fun <T> LazyListScope.providerSections(
    categories: List<T>,
    labels: Map<Int, String>,
    categoryId: (T) -> String,
    onTop: (T) -> Boolean,
    key: ((T) -> Any)? = null,
    row: @Composable (T) -> Unit,
) {
    if (labels.isEmpty()) {
        items(categories, key = key) { row(it) }
        return
    }
    val (top, rest) = categories.partition(onTop)
    items(top, key = key) { row(it) }
    rest.groupBy { ProviderIds.slotOf(categoryId(it)) }.forEach { (slot, own) ->
        item(key = "anbieter_$slot") { SidebarHeading(labels[slot].orEmpty()) }
        items(own, key = key) { row(it) }
    }
}

/** An wievielter Stelle von [providerSections] die Kategorie [wanted] steht (Überschriften zählen mit); null = nicht dabei. */
fun <T> providerSectionIndex(
    categories: List<T>,
    labels: Map<Int, String>,
    categoryId: (T) -> String,
    onTop: (T) -> Boolean,
    wanted: String,
): Int? {
    val rows: List<T?> = if (labels.isEmpty()) {
        categories
    } else {
        val (top, rest) = categories.partition(onTop)
        top + rest.groupBy { ProviderIds.slotOf(categoryId(it)) }.values.flatMap { own -> listOf(null) + own }
    }
    return rows.indexOfFirst { it != null && categoryId(it) == wanted }.takeIf { it >= 0 }
}
