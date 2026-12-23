package tv.streamhub.feature.settings

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.platform.LocalFocusManager
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import tv.streamhub.core.database.ListPrefEntity
import tv.streamhub.core.epg.EpgImportState
import tv.streamhub.core.provider.ProviderIds
import tv.streamhub.core.settings.AppSettings

/** "Live TV": was in der Senderliste steht, woher der Sender kommt, Senderliste und Programm neu laden. */
@Composable
internal fun LiveTvArea(
    viewModel: SettingsViewModel,
    appSettings: AppSettings,
    hasServer: Boolean,
    hiddenItems: List<ListPrefEntity>,
    /** Namen der Anbieter je Platz; leer, solange es nur einen gibt. */
    providerLabels: Map<Int, String>,
    epgState: EpgImportState?,
    onRefreshEpg: () -> Unit,
    channelReloadStatus: String?,
    channelReloadRunning: Boolean,
    onReloadChannels: () -> Unit,
) {
    SettingsHeading("Senderliste")
    SettingsButton(if (appSettings.showChannelNumbers) "Sendernummern: an" else "Sendernummern: aus") {
        viewModel.setShowChannelNumbers(!appSettings.showChannelNumbers)
    }
    SettingsButton(if (appSettings.showScores) "Sport: Spielstände anzeigen" else "Sport: ohne Spielstände") {
        viewModel.setShowScores(!appSettings.showScores)
    }
    SettingsButton(if (appSettings.hideSeparators) "Trennzeilen: ausgeblendet" else "Trennzeilen: eingeblendet") {
        viewModel.setHideSeparators(!appSettings.hideSeparators)
    }
    SettingsHint(
        "Gemeint sind Einträge wie „*** SPORT ***“ oder „+++ Kino +++“, mit denen Anbieter ihre Senderliste gliedern. " +
            "Dahinter steckt kein Programm.",
    )
    HiddenItems(hiddenItems, providerLabels, onUnhide = viewModel::unhide)

    // Dispatcharr kennt die App nur über den Heimserver - ohne ihn ist der Schalter wirkungslos.
    if (hasServer) {
        SettingsHeading("Empfang")
        SettingsButton(if (appSettings.liveViaDispatcharr) "Live TV: über Dispatcharr" else "Live TV: direkt beim Anbieter") {
            viewModel.setLiveViaDispatcharr(!appSettings.liveViaDispatcharr)
        }
        SettingsHint("Über Dispatcharr läuft derselbe Sender auf mehreren Geräten über eine einzige Verbindung zum Anbieter.")
    }

    // Die Knöpfe bleiben beim Laden stehen (nur ohne Wirkung) - sonst spränge der Fokus weg.
    SettingsHeading("Neu laden")
    SettingsButton(if (channelReloadRunning) "Wird geladen…" else "Senderliste jetzt neu laden") {
        if (!channelReloadRunning) onReloadChannels()
    }
    SettingsHint(
        channelReloadStatus
            ?: "Wird bei jedem App-Start und jede Nacht vom Anbieter geholt. Neue Sender im Paket? Dann hier neu laden.",
        warning = channelReloadStatus?.startsWith("Senderliste nicht") == true,
    )
    if (epgState != null) {
        val loading = epgState is EpgImportState.Running
        SettingsButton(if (loading) "Wird geladen…" else "Programm jetzt neu laden") { if (!loading) onRefreshEpg() }
        SettingsHint(describeEpg(epgState), warning = epgState is EpgImportState.Failed)
    }
}

/** Von Hand ausgeblendete Kategorien und Sender - können viele sein, deshalb erst auf Knopfdruck. */
@Composable
private fun HiddenItems(items: List<ListPrefEntity>, providerLabels: Map<Int, String>, onUnhide: (ListPrefEntity) -> Unit) {
    val focusManager = LocalFocusManager.current
    var open by rememberSaveable { mutableStateOf(false) }
    // Immer da: verschwände er mit dem letzten Eintrag, verlöre die Seite den Fokus.
    SettingsButton(
        when {
            items.isEmpty() -> "Von Hand ausgeblendet: nichts"
            open -> "Von Hand ausgeblendet: Liste schließen"
            else -> "Von Hand ausgeblendet: ${items.size} anzeigen"
        },
    ) { open = !open && items.isNotEmpty() }
    if (items.isEmpty()) {
        SettingsHint("Langes OK auf eine Kategorie oder einen Sender in Live TV blendet aus.")
        return
    }
    if (!open) return
    SettingsHint("OK blendet wieder ein:")
    items.forEachIndexed { index, pref ->
        key(pref.key) {
            val provider = ProviderIds.slotOfKey(pref.key)?.let(providerLabels::get)
            SettingsButton(
                (if (pref.key.startsWith("cat:")) "Kategorie: " else "Sender: ") + pref.label + provider?.let { "  ·  $it" }.orEmpty(),
            ) {
                // Der Knopf verschwindet gleich - vorher weiter zum Nachbarn.
                focusManager.moveFocus(if (index < items.lastIndex) FocusDirection.Down else FocusDirection.Up)
                onUnhide(pref)
            }
        }
    }
}

internal fun describeEpg(state: EpgImportState): String {
    val stamp = SimpleDateFormat("dd.MM. HH:mm", Locale.GERMANY)
    return when (state) {
        EpgImportState.Never -> "Noch nicht geladen - passiert automatisch kurz nach dem Start."
        is EpgImportState.Running -> "Wird geladen… ${"%,d".format(Locale.GERMANY, state.programmes)} Sendungen"
        is EpgImportState.Done ->
            "Stand ${stamp.format(Date(state.finishedAt))} · ${"%,d".format(Locale.GERMANY, state.programmes)} Sendungen · " +
                "wird jede Nacht gegen 4 Uhr aufgefrischt"
        is EpgImportState.Failed -> buildString {
            append("Laden fehlgeschlagen: ").append(state.message)
            if (state.lastSuccessAt > 0) append(" (es gilt der Stand vom ").append(stamp.format(Date(state.lastSuccessAt))).append(")")
        }
    }
}
