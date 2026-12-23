package tv.streamhub.feature.settings

import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester

/** Die Bereiche der Einstellungen - Reihenfolge = Anzeige links. */
enum class SettingsArea(val label: String) {
    GENERAL("Allgemein"),
    HOME("Startseite"),
    LIVE_TV("Live TV"),
    PICTURE_SOUND("Bild, Ton, Untertitel"),
    SOURCES("Anbieter und Quellen"),
    DEVICES("Geräte und Sicherung"),
    HELP("Hilfe und Info"),
    ;

    companion object {
        /** Ohne Fernsehanbieter gibt es unter "Live TV" nichts einzustellen. */
        fun available(iptv: Boolean): List<SettingsArea> = entries.filter { it != LIVE_TV || iptv }
    }
}

/** Von welchem Knopf aus eine Unterseite geöffnet wurde - dorthin führt der Weg zurück. */
data class SettingsSpot(val area: SettingsArea, val key: String)

/** Merkt sich beim Öffnen einer Unterseite den Knopf und gibt ihm nach der Rückkehr den Fokus. */
internal class SettingsReturn(
    private val area: SettingsArea,
    val spot: SettingsSpot?,
    private val focus: FocusRequester,
    private val onLeave: (SettingsSpot) -> Unit,
) {
    fun leave(key: String, open: () -> Unit) {
        onLeave(SettingsSpot(area, key))
        open()
    }

    fun modifier(key: String): Modifier = if (spot?.key == key) Modifier.focusRequester(focus) else Modifier
}
