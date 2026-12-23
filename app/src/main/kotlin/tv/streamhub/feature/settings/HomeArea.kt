package tv.streamhub.feature.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Button
import androidx.tv.material3.Text
import tv.streamhub.core.apps.InstalledApp
import tv.streamhub.core.apps.StreamingApp
import tv.streamhub.core.apps.StreamingAppChoice
import tv.streamhub.core.apps.StreamingApps
import tv.streamhub.core.designsystem.StreamHubButtons
import tv.streamhub.core.settings.AppSettings
import tv.streamhub.core.settings.HomeLayout
import tv.streamhub.core.tvhome.WatchNextRow

/** "Startseite": Zeilen, Streaming-Leiste, "Weiterschauen" auf dem Startbildschirm des Fernsehers. */
@Composable
internal fun HomeArea(viewModel: SettingsViewModel, appSettings: AppSettings, installedApps: List<InstalledApp>?) {
    SettingsHeading("Zeilen")
    SettingsHint("OK blendet eine Zeile ein oder aus, ▲ ▼ verschieben sie. Leere Zeilen erscheinen ohnehin nicht.")
    val layout = appSettings.homeLayout
    layout.rows.forEach { (kind, shown) ->
        // key: beim Verschieben wandert die Zeile samt Fokus mit, statt dass der Fokus am Platz bleibt.
        key(kind) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                SettingsButton(
                    text = (if (shown) "✓  " else "–  ") + kind.label + (if (shown) "" else "  (ausgeblendet)"),
                    modifier = Modifier.widthIn(min = 360.dp),
                ) { viewModel.setHomeLayout(layout.toggle(kind)) }
                // Am Rand bleiben die Knöpfe aktiv (nur ohne Wirkung): deaktivierte sind nicht
                // anwählbar, der Fokus spränge sonst beim Erreichen des Randes weg.
                SettingsButton("▲") { viewModel.setHomeLayout(layout.move(kind, -1)) }
                SettingsButton("▼") { viewModel.setHomeLayout(layout.move(kind, 1)) }
            }
        }
    }
    // Immer da (beim Standard ohne Wirkung): verschwände er nach dem Zurücksetzen, spränge der
    // Fokus in die Liste - ein zweites OK hätte dort eine Zeile ausgeblendet.
    SettingsButton(if (layout == HomeLayout.DEFAULT) "Startseite: Standard" else "Startseite zurücksetzen") {
        viewModel.setHomeLayout(HomeLayout.DEFAULT)
    }

    StreamingAppsSection(
        installed = installedApps.orEmpty(),
        choice = appSettings.streamingApps,
        onSetShown = viewModel::setStreamingAppShown,
        onResetOrder = viewModel::resetStreamingAppOrder,
    )

    val context = LocalContext.current
    if (remember { WatchNextRow.isSupported(context) }) {
        SettingsHeading("Startbildschirm des Fernsehers")
        SettingsButton(if (appSettings.tvHomeRow) "Weiterschauen dort anzeigen: an" else "Weiterschauen dort anzeigen: aus") {
            viewModel.setTvHomeRow(!appSettings.tvHomeRow)
        }
        SettingsHint(
            "Angefangene Filme und Folgen stehen dann auch auf dem Startbildschirm deines Fernsehers, in der Zeile mit den " +
                "angefangenen Titeln aller Apps. Ob es die Zeile gibt, hängt vom Gerät ab.",
        )
    }
}

/** Streaming-Leiste der Startseite: jede App einzeln, Reihenfolge zurück auf Standard. */
@Composable
private fun StreamingAppsSection(
    installed: List<InstalledApp>,
    choice: StreamingAppChoice,
    onSetShown: (packageName: String, shown: Boolean) -> Unit,
    onResetOrder: () -> Unit,
) {
    var showAll by rememberSaveable { mutableStateOf(false) }
    val apps = remember(installed, choice.order) { StreamingApps.arrange(installed, choice.order) }
    // Oben: bekannte Anbieter und was beim Öffnen der Seite schon dazugeschaltet war. Nicht
    // nachführen - sonst verschwände eine eben abgeschaltete App samt Fokus aus der Liste.
    val (main, others) = remember(apps) { apps.partition { it.known || choice.isShown(it) } }

    SettingsHeading("Streaming-Apps")
    SettingsHint(
        "Leiste unter dem großen Bild der Startseite, mit den Streaming-Apps dieses Geräts. Neu installierte Anbieter " +
            "erscheinen von selbst. OK blendet eine App ein oder aus, die ganze Leiste geht oben unter „Zeilen“. " +
            "Verschieben geht auf der Startseite: langes OK auf eine App.",
    )
    if (main.isEmpty()) SettingsHint("Auf diesem Gerät wurde keine bekannte Streaming-App gefunden.")
    AppToggles(main, choice, onSetShown)
    // Immer da, aus demselben Grund wie "Startseite zurücksetzen".
    SettingsButton(if (choice.order.isEmpty()) "Reihenfolge: Standard" else "Reihenfolge zurücksetzen", onClick = onResetOrder)
    if (others.isNotEmpty()) {
        SettingsButton(if (showAll) "Andere Apps verbergen" else "Andere App hinzufügen (${others.size})") { showAll = !showAll }
        if (showAll) AppToggles(others, choice, onSetShown)
    }
}

/** Apps zum An- und Abwählen, zwei nebeneinander. */
@Composable
private fun AppToggles(apps: List<StreamingApp>, choice: StreamingAppChoice, onSetShown: (String, Boolean) -> Unit) {
    apps.chunked(2).forEach { row ->
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            row.forEach { app ->
                val shown = choice.isShown(app)
                Button(
                    onClick = { onSetShown(app.packageName, !shown) },
                    colors = StreamHubButtons.secondary(),
                    shape = StreamHubButtons.shape(),
                    modifier = Modifier.width(270.dp),
                ) {
                    Text(text = (if (shown) "✓  " else "–  ") + app.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}
