package tv.streamhub.feature.common

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.tv.material3.Border
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.Icon
import androidx.tv.material3.IconButton
import androidx.tv.material3.IconButtonDefaults
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import tv.streamhub.R
import tv.streamhub.core.designsystem.StreamHubShapes
import tv.streamhub.core.designsystem.TvSafeArea
import tv.streamhub.core.designsystem.rememberClock
import tv.streamhub.core.util.SmartTubeLauncher

/**
 * [needsIptv]: der Bereich lebt vom Fernsehanbieter (Xtream oder M3U) und fehlt ohne ihn ganz.
 * [needsCatalog]: braucht Filme/Serien des Anbieters - die gibt es nur mit Xtream-Zugang.
 */
enum class AppSection(
    val label: String,
    val needsIptv: Boolean = false,
    val needsCatalog: Boolean = false,
    /** Nur mit eingerichteter Netzwerkfreigabe. */
    val needsShare: Boolean = false,
) {
    HOME("Start"),
    LIVE_TV("Live TV", needsIptv = true),
    VOD("Filme", needsCatalog = true),
    SERIES("Serien", needsCatalog = true),
    MY_MEDIA("Meine Medien"),
    FOLDERS("Ordner", needsShare = true),
    SPORT("Sport", needsIptv = true),
}

/**
 * Gemeinsame Kopfzeile aller Hauptbereiche: Wortmarke, Bereichs-Pills, Suche, optionaler
 * Zusatzinhalt (EPG-Button bei Live TV) und Uhr. Bewusst kein tv-material `TabRow` - dessen `Tab`
 * selektiert bereits bei Fokus, was bei jeder Fokusbewegung den Screen wechseln würde.
 */
@Composable
fun AppHeader(
    currentSection: AppSection,
    onNavigateSection: (AppSection) -> Unit,
    onSearch: () -> Unit,
    modifier: Modifier = Modifier,
    /** null = kein Zahnrad (z. B. auf Screens ohne Kopfzeilen-Navigation). */
    onOpenSettings: (() -> Unit)? = null,
    transparent: Boolean = false,
    trailing: @Composable RowScope.() -> Unit = {},
) {
    val clock by rememberClock()
    Row(
        modifier = modifier
            .fillMaxWidth()
            .background(if (transparent) Color.Transparent else MaterialTheme.colorScheme.background)
            .height(64.dp)
            .padding(horizontal = TvSafeArea.horizontal),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = "STREAMHUB",
            style = MaterialTheme.typography.labelLarge.copy(letterSpacing = 0.14.em),
            color = MaterialTheme.colorScheme.primary,
        )

        Spacer(modifier = Modifier.width(24.dp))

        val sources = LocalSources.current
        AppSection.entries.filter {
            (sources.iptv || !it.needsIptv) && (sources.catalog || !it.needsCatalog) && (sources.share || !it.needsShare)
        }.forEach { section ->
            NavPill(
                label = section.label,
                selected = section == currentSection,
                onClick = { onNavigateSection(section) },
            )
        }

        // YouTube ist kein StreamHub-Bereich, sondern ein Sprung nach SmartTube: deshalb keine
        // AppSection (das waere ein Screen), nie "ausgewaehlt" - und ohne installiertes SmartTube
        // gar nicht vorhanden statt als toter Menuepunkt.
        val context = LocalContext.current
        if (remember { SmartTubeLauncher.installedPackage(context) } != null) {
            NavPill(
                label = "YouTube",
                selected = false,
                onClick = { SmartTubeLauncher.open(context) },
            )
        }

        HeaderIconButton(
            iconRes = R.drawable.ic_search,
            contentDescription = "Suche",
            onClick = onSearch,
            modifier = Modifier.padding(start = 6.dp),
        )
        if (onOpenSettings != null) {
            HeaderIconButton(
                iconRes = R.drawable.ic_settings,
                contentDescription = "Einstellungen",
                onClick = onOpenSettings,
                modifier = Modifier.padding(start = 6.dp),
            )
        }

        Spacer(modifier = Modifier.weight(1f))
        trailing()

        Text(
            text = clock,
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(start = 16.dp),
        )
    }
}

@Composable
private fun NavPill(label: String, selected: Boolean, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Surface(
        onClick = onClick,
        modifier = Modifier.padding(end = 4.dp),
        shape = ClickableSurfaceDefaults.shape(shape = StreamHubShapes.pill),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = if (selected) colors.primary else Color.Transparent,
            contentColor = if (selected) colors.onPrimary else colors.onSurfaceVariant,
            focusedContainerColor = if (selected) colors.primary else colors.surfaceVariant,
            focusedContentColor = if (selected) colors.onPrimary else colors.onSurface,
            pressedContainerColor = if (selected) colors.primary else colors.surfaceVariant,
            pressedContentColor = if (selected) colors.onPrimary else colors.onSurface,
        ),
        // Auf der goldenen (ausgewählten) Pille wäre ein goldener Fokusrahmen unsichtbar.
        border = ClickableSurfaceDefaults.border(
            focusedBorder = Border(
                border = BorderStroke(2.dp, if (selected) colors.onSurface else colors.primary),
                inset = 0.dp,
                shape = StreamHubShapes.pill,
            ),
        ),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.04f, pressedScale = 1f),
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge,
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp),
        )
    }
}

/** Runder Icon-Button für die Kopfzeile (Suche, Programmübersicht). */
@Composable
fun HeaderIconButton(
    iconRes: Int,
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    IconButton(
        onClick = onClick,
        modifier = modifier,
        colors = IconButtonDefaults.colors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant,
            contentColor = MaterialTheme.colorScheme.onSurface,
            focusedContainerColor = MaterialTheme.colorScheme.primary,
            focusedContentColor = MaterialTheme.colorScheme.onPrimary,
            pressedContainerColor = MaterialTheme.colorScheme.primary,
            pressedContentColor = MaterialTheme.colorScheme.onPrimary,
        ),
    ) {
        Icon(
            painter = painterResource(iconRes),
            contentDescription = contentDescription,
            modifier = Modifier.size(20.dp),
        )
    }
}
