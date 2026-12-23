package tv.streamhub.feature.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.unit.dp
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import tv.streamhub.R
import tv.streamhub.core.designsystem.ContextMenu
import tv.streamhub.core.designsystem.MenuAction
import tv.streamhub.core.designsystem.StreamHubTextField
import tv.streamhub.core.provider.ProviderIds
import tv.streamhub.core.provider.TvProvider
import tv.streamhub.core.security.ConfiguredSources

/** "Anbieter und Quellen": was eingerichtet ist - und Knöpfe, um eine fehlende Quelle nachzuholen. */
@Composable
internal fun SourcesArea(
    sources: ConfiguredSources,
    providers: List<TvProvider>,
    labels: Map<Int, String>,
    removing: Int?,
    back: SettingsReturn,
    onAddIptv: () -> Unit,
    onAddMediaServer: () -> Unit,
    onEditProvider: (TvProvider) -> Unit,
    onRenameProvider: (slot: Int, name: String) -> Unit,
    onRemoveProvider: (slot: Int) -> Unit,
) {
    SettingsHeading("Fernsehanbieter")
    if (!sources.iptv) {
        SettingsHint("Noch keiner eingerichtet.")
        SettingsButton("Fernsehanbieter einrichten (Xtream oder M3U-Liste)", modifier = back.modifier("iptv")) {
            back.leave("iptv", onAddIptv)
        }
    }
    providers.forEach { provider ->
        key(provider.slot) {
            val spot = "provider_${provider.slot}"
            ProviderEntry(
                provider = provider,
                label = labels[provider.slot].orEmpty(),
                removing = removing == provider.slot,
                editModifier = back.modifier(spot),
                onEdit = { back.leave(spot) { onEditProvider(provider) } },
                onRename = { onRenameProvider(provider.slot, it) },
                onRemove = { onRemoveProvider(provider.slot) },
            )
        }
    }
    if (providers.isNotEmpty() && providers.size < ProviderIds.SLOTS.count()) {
        SettingsButton("Weiteren Fernsehanbieter hinzufügen", modifier = back.modifier("iptv")) { back.leave("iptv", onAddIptv) }
    }

    SettingsHeading("Eigene Medien")
    if (sources.mediaServer) {
        SettingsHint("Medienserver: eingerichtet")
    } else {
        SettingsButton("Medienserver einrichten (Emby oder Jellyfin)", modifier = back.modifier("server")) {
            back.leave("server", onAddMediaServer)
        }
    }
    if (sources.share) {
        SettingsHint("Netzwerkordner: eingerichtet")
    } else {
        SettingsButton("Netzwerkordner einrichten (PC oder NAS)", modifier = back.modifier("share")) { back.leave("share", onAddIptv) }
    }
}

/** Ein eingerichteter Fernsehanbieter: Name und Server, darunter ändern, umbenennen, entfernen. */
@Composable
private fun ProviderEntry(
    provider: TvProvider,
    label: String,
    removing: Boolean,
    editModifier: Modifier,
    onEdit: () -> Unit,
    onRename: (String) -> Unit,
    onRemove: () -> Unit,
) {
    var newName by rememberSaveable { mutableStateOf<String?>(null) }
    var confirmRemoval by remember { mutableStateOf(false) }
    val nameFocus = remember { FocusRequester() }
    val host = TvProvider.hostOf(provider.credentials.serverUrl)
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(text = label, style = MaterialTheme.typography.titleSmall)
        Text(
            text = listOfNotNull(
                if (provider.credentials.isPlaylist) "M3U-Liste" else "Xtream",
                host.takeIf { it != label },
                "wird entfernt…".takeIf { removing },
            ).joinToString("  ·  "),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            SettingsButton("Zugang ändern", modifier = editModifier) { if (!removing) onEdit() }
            SettingsButton(if (newName == null) "Umbenennen" else "Nicht umbenennen") {
                newName = if (newName == null) provider.name.orEmpty() else null
            }
            SettingsButton("Entfernen") { if (!removing) confirmRemoval = true }
        }
        newName?.let { name ->
            LaunchedEffect(Unit) {
                withFrameNanos { }
                runCatching { nameFocus.requestFocus() }
            }
            StreamHubTextField(
                value = name,
                onValueChange = { newName = it },
                placeholder = "Name – leer = $host",
                modifier = Modifier.fillMaxWidth().widthIn(max = 520.dp).focusRequester(nameFocus),
            )
            SettingsButton("Namen speichern", primary = true) {
                onRename(name)
                newName = null
            }
        }
    }
    if (confirmRemoval) {
        ContextMenu(
            title = "„$label“ entfernen?",
            subtitle = "Zugang, Sender, Filme, Serien, Favoriten und Verlauf dieses Anbieters werden von diesem Gerät gelöscht.",
            subtitleLines = 3,
            actions = listOf(
                MenuAction("Behalten", R.drawable.ic_replay) {},
                MenuAction("Entfernen", R.drawable.ic_close, onRemove),
            ),
            onDismiss = { confirmRemoval = false },
        )
    }
}
