package tv.streamhub.feature.common

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import tv.streamhub.core.description.PlotSource
import tv.streamhub.core.designsystem.MetaChip

/** Höhe der Infoleiste - fest, damit das Raster darunter beim Wechsel nicht springt. */
val CATALOG_INFO_HEIGHT = 86.dp

/**
 * Leiste über dem Film-/Serienraster: Titel, Angaben und Handlung des markierten Titels - die
 * Beschreibung lesen, ohne die Detailseite zu öffnen. [plot] = null und [loading]: lädt noch.
 */
@Composable
fun CatalogInfoPanel(
    title: String?,
    meta: List<String>,
    plot: String?,
    loading: Boolean,
    modifier: Modifier = Modifier,
    /** Gesetzt, wenn [plot] nicht vom Anbieter stammt. */
    plotSource: PlotSource? = null,
) {
    Column(modifier = modifier.fillMaxWidth().height(CATALOG_INFO_HEIGHT)) {
        if (title == null) {
            Text(
                text = "Titel markieren - hier erscheint die Handlung.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 6.dp),
            )
            return@Column
        }
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false).padding(end = 6.dp),
            )
            meta.take(4).forEach { MetaChip(text = it) }
            if (plotSource != null) {
                Text(
                    text = plotSource.label,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    modifier = Modifier.align(Alignment.CenterVertically),
                )
            }
        }
        Text(
            text = plot ?: if (loading) "Lädt Beschreibung…" else "Keine Beschreibung vorhanden.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 3,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = 6.dp),
        )
    }
}
