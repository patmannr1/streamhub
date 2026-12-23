package tv.streamhub.core.livetv

import tv.streamhub.core.database.ListPrefEntity

/**
 * Was in Senderlisten, beim Umschalten und im Fernsehprogramm fehlt: von Hand Ausgeblendetes und -
 * wenn [hideSeparators] - die Zwischenüberschriften des Anbieters. Favoriten bleiben davon unberührt.
 */
class ChannelVisibility(private val hiddenKeys: Set<String>, private val hideSeparators: Boolean) {

    fun showsCategory(categoryId: String): Boolean = ListPrefEntity.categoryKey(categoryId) !in hiddenKeys

    fun shows(group: ChannelGroup): Boolean =
        ListPrefEntity.channelKey(group.key) !in hiddenKeys && !(hideSeparators && ChannelSeparators.matches(group.displayName))
}

/**
 * Viele Anbieter gliedern ihre Senderliste mit Einträgen, die gar keine Sender sind: "*** BUNDESLIGA ***",
 * "TR: +++ Sport +++", "##### UKRAINE #####". Abspielen lassen sie sich nicht - wer beim Umschalten
 * darauf landet, bekommt eine Fehlermeldung.
 */
object ChannelSeparators {

    /** Ländervorsatz vor dem eigentlichen Namen: "TR:", "DE |", "|EXYU|", "[DE]". */
    private const val PREFIX = """(?:[\p{L}\p{N}]{1,5}\s*[:|]\s*|\|[^|]{1,6}\|\s*|\[[^\]]{1,6}\]\s*)?"""

    /** Dreimal dasselbe Zierzeichen am Anfang (auch mit Leerzeichen dazwischen) - so beginnt kein Sendername. */
    private val opening = Regex("^" + PREFIX + """([#*+=\-–—_~─━═▬■●•])(?:\s?\1){2,}.*""")

    /** Seltener oder kürzer verziert ("== SPORT ==", ">> KINO <<", "★★ TOP ★★"): dann muss es vorn und hinten stehen. */
    private const val DECOR = """#*+=\-–—_~─━═▬■●•★☆◆◇►◄<>»«"""
    private val framed = Regex("^$PREFIX[$DECOR]{2,}.*[$DECOR]{2,}$")

    fun matches(name: String): Boolean {
        val trimmed = name.trim()
        return opening.matches(trimmed) || framed.matches(trimmed)
    }
}
