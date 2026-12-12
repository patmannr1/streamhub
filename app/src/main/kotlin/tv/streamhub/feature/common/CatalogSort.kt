package tv.streamhub.feature.common

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Border
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.Icon
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import tv.streamhub.R
import tv.streamhub.core.designsystem.ContextMenu
import tv.streamhub.core.designsystem.MenuAction
import tv.streamhub.core.designsystem.StreamHubShapes
import java.text.Collator
import java.util.Locale

/** Reihenfolge im Film- und Serienraster; gespeichert wird [name] (pro Gerät, siehe AppSettings). */
enum class CatalogSort(val label: String) {
    STANDARD("Wie beim Anbieter"),
    NAME("A–Z"),
    RATING("Bewertung"),
    YEAR("Erscheinungsjahr"),
    ADDED("Neu hinzugefügt"),
    ;

    companion object {
        fun from(stored: String?): CatalogSort = entries.firstOrNull { it.name == stored } ?: STANDARD
    }
}

private val YEAR_IN_NAME = Regex("""\((19\d{2}|20\d{2})\)""")

/** Jahr aus dem Titel - der Anbieter schreibt es als "Der König der Löwen (2019)" dazu. */
fun yearInName(name: String): Int? = YEAR_IN_NAME.findAll(name).lastOrNull()?.groupValues?.get(1)?.toIntOrNull()

/**
 * Sortiert nach [sort]; Titel ohne Bewertung/Jahr/Datum landen hinten, Gleichstand nach Namen.
 * STANDARD lässt die Reihenfolge des Anbieters stehen.
 */
fun <T> List<T>.sortedFor(
    sort: CatalogSort,
    name: (T) -> String,
    rating: (T) -> String?,
    added: (T) -> Long?,
): List<T> {
    if (sort == CatalogSort.STANDARD) return this
    val collator = Collator.getInstance(Locale.GERMAN).apply { strength = Collator.PRIMARY }
    val byName = Comparator<T> { a, b -> collator.compare(name(a), name(b)) }
    fun <K : Comparable<K>> descending(key: (T) -> K?): Comparator<T> =
        compareBy<T> { key(it) == null }.thenByDescending { key(it) }.then(byName)
    return when (sort) {
        CatalogSort.STANDARD -> this
        CatalogSort.NAME -> sortedWith(byName)
        CatalogSort.RATING -> sortedWith(descending { rating(it)?.replace(',', '.')?.toDoubleOrNull()?.takeIf { r -> r > 0 } })
        CatalogSort.YEAR -> sortedWith(descending { yearInName(name(it)) })
        CatalogSort.ADDED -> sortedWith(descending { added(it) })
    }
}

/**
 * Zeile über dem Raster: links die Anzahl, rechts "Sortierung: …" - OK öffnet die Auswahl.
 * [addedLabel] ersetzt "Neu hinzugefügt" (Serien: "Zuletzt aktualisiert").
 */
@Composable
fun CatalogToolbar(
    countLabel: String,
    sort: CatalogSort,
    onSortSelected: (CatalogSort) -> Unit,
    /** Filter "Nur ungesehene" - an/aus per OK. */
    unwatchedOnly: Boolean,
    onUnwatchedOnlyChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    addedLabel: String = CatalogSort.ADDED.label,
) {
    var menuOpen by remember { mutableStateOf(false) }
    fun labelOf(option: CatalogSort) = if (option == CatalogSort.ADDED) addedLabel else option.label
    val colors = MaterialTheme.colorScheme
    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(
            text = countLabel,
            style = MaterialTheme.typography.labelMedium,
            color = colors.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f).padding(end = 12.dp),
        )
        Row(verticalAlignment = Alignment.CenterVertically) {
            Surface(
                onClick = { onUnwatchedOnlyChange(!unwatchedOnly) },
                modifier = Modifier.padding(end = 8.dp),
                shape = ClickableSurfaceDefaults.shape(shape = StreamHubShapes.pill),
                colors = ClickableSurfaceDefaults.colors(
                    containerColor = if (unwatchedOnly) colors.primary.copy(alpha = 0.18f) else Color.Transparent,
                    contentColor = if (unwatchedOnly) colors.primary else colors.onSurfaceVariant,
                    focusedContainerColor = colors.surfaceVariant,
                    focusedContentColor = if (unwatchedOnly) colors.primary else colors.onSurface,
                    pressedContainerColor = colors.surfaceVariant,
                    pressedContentColor = colors.onSurface,
                ),
                border = ClickableSurfaceDefaults.border(
                    focusedBorder = Border(BorderStroke(2.dp, colors.primary), inset = 0.dp, shape = StreamHubShapes.pill),
                ),
                scale = ClickableSurfaceDefaults.scale(focusedScale = 1.04f, pressedScale = 1f),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
                ) {
                    if (unwatchedOnly) {
                        Icon(painter = painterResource(R.drawable.ic_check), contentDescription = null, modifier = Modifier.size(16.dp))
                    }
                    Text(
                        text = "Nur ungesehene",
                        style = MaterialTheme.typography.labelLarge,
                        maxLines = 1,
                        modifier = Modifier.padding(start = if (unwatchedOnly) 8.dp else 0.dp),
                    )
                }
            }
            Surface(
                onClick = { menuOpen = true },
                shape = ClickableSurfaceDefaults.shape(shape = StreamHubShapes.pill),
                colors = ClickableSurfaceDefaults.colors(
                    containerColor = Color.Transparent,
                    contentColor = colors.onSurfaceVariant,
                    focusedContainerColor = colors.surfaceVariant,
                    focusedContentColor = colors.onSurface,
                    pressedContainerColor = colors.surfaceVariant,
                    pressedContentColor = colors.onSurface,
                ),
                border = ClickableSurfaceDefaults.border(
                    focusedBorder = Border(BorderStroke(2.dp, colors.primary), inset = 0.dp, shape = StreamHubShapes.pill),
                ),
                scale = ClickableSurfaceDefaults.scale(focusedScale = 1.04f, pressedScale = 1f),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
                ) {
                    Icon(painter = painterResource(R.drawable.ic_sort), contentDescription = null, modifier = Modifier.size(16.dp))
                    Text(
                        text = "Sortierung: ${labelOf(sort)}",
                        style = MaterialTheme.typography.labelLarge,
                        maxLines = 1,
                        modifier = Modifier.padding(start = 8.dp),
                    )
                }
            }
        }
    }
    if (menuOpen) {
        ContextMenu(
            title = "Sortieren",
            actions = CatalogSort.entries.map { option ->
                MenuAction(labelOf(option), if (option == sort) R.drawable.ic_check else null) { onSortSelected(option) }
            },
            onDismiss = { menuOpen = false },
        )
    }
}
