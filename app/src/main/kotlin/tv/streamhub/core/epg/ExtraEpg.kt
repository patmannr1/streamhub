package tv.streamhub.core.epg

import android.content.Context
import tv.streamhub.core.provider.ProviderIds
import java.text.Normalizer

/**
 * Zweite Programmquelle für Sender, zu denen der Anbieter keine Sendungen liefert (Sky Sport 6/7/10,
 * Sky Sport Austria 7, Blue-Sport-Events, RTL up, UHD1 …): die freien XMLTV-Dateien von epgshare01.
 * Am 28.11.2026 geprüft - DE1 ~3,6 MB, CH1 ~6,4 MB, AT1 ~3,8 MB (gepackt), täglich neu.
 *
 * Deren Kennungen ("Sky.Sport.6.de") sind andere als die des Anbieters ("skysport6.de"), deshalb
 * die Zuordnung über den Sendernamen ([ExtraEpgMatcher]).
 */
object ExtraEpgSources {
    val URLS = listOf(
        "https://epgshare01.online/epgshare01/epg_ripper_DE1.xml.gz",
        "https://epgshare01.online/epgshare01/epg_ripper_CH1.xml.gz",
        "https://epgshare01.online/epgshare01/epg_ripper_AT1.xml.gz",
    )

    /** Kennungen der Zusatzquelle bekommen diesen Vorsatz - nie zu verwechseln mit denen des Anbieters. */
    const val PREFIX = "x:"
}

/** Sendernamen vergleichbar machen und die Zuordnung Sender → Zusatzkennung finden. Reine Logik. */
object ExtraEpgMatcher {

    private val COUNTRY = Regex("""^(de|at|ch|dach)\s*[:|]\s*""", RegexOption.IGNORE_CASE)
    private val QUALITY = Regex("""\b(hd|uhd|fhd|sd|4k|hevc|raw|web|1080p|720p)\b""", RegexOption.IGNORE_CASE)
    private val NON_WORD = Regex("""[^a-z0-9]+""")
    private val MARKS = Regex("""\p{Mn}+""")

    /**
     * "CH: Blue Sport Event 3 HD" → "bluesport3live": Der Anbieter nennt die Blue-Sport-Eventsender
     * "Event N", in den Programmdaten heißen sie "blue Sport N Live" (dieselbe Nummer - so verknüpft
     * der Anbieter sie selbst mit seinen leeren Kennungen "blue Sport 1 Live.ch").
     */
    private val BLUE_EVENT = Regex("""^blue\s*sport\s*event\s*(\d+)""", RegexOption.IGNORE_CASE)

    /** Sammelnamen, die in einer fremden Datei irgendein anderer Sender sein können. */
    private val TOO_GENERIC = setOf("movies", "sitcoms", "kids", "music", "comedyshows", "doku", "serien", "sport", "news", "film", "filme")

    fun key(name: String): String {
        var text = COUNTRY.replace(name.trim(), "")
        BLUE_EVENT.find(text)?.let { text = "blue sport ${it.groupValues[1]} live" }
        text = text.replace(Regex("""\(.*?\)"""), " ")
        text = QUALITY.replace(text, " ")
        val plain = MARKS.replace(Normalizer.normalize(text.lowercase().replace("ß", "ss"), Normalizer.Form.NFD), "")
        return NON_WORD.replace(plain, "")
    }

    /**
     * [wanted]: Senderschlüssel ([key]) der Sender ohne Programm. [displayNames]: Kennung → Namen aus
     * der Zusatzdatei. Ergebnis: Senderschlüssel → Zusatzkennung (ohne [ExtraEpgSources.PREFIX]).
     * Eindeutig: ein Name, der in der Datei auf zwei Kennungen passt, wird nicht verwendet.
     */
    fun match(wanted: Set<String>, displayNames: Map<String, List<String>>): Map<String, String> {
        val byKey = HashMap<String, MutableSet<String>>()
        displayNames.forEach { (id, names) ->
            (names + id).map(::key).filter { it.length >= 3 }.toSet().forEach { byKey.getOrPut(it) { HashSet() } += id }
        }
        return wanted.filter { it.length >= 4 && it !in TOO_GENERIC }
            .mapNotNull { k -> byKey[k]?.singleOrNull()?.let { k to it } }.toMap()
    }
}

/**
 * Welche Sender gerade Programm aus der Zusatzquelle bekommen: Sender-ID → (Kennung des Anbieters,
 * Zusatzkennung). Die des Anbieters bleibt gemerkt - liefert er später selbst Sendungen, gewinnt er.
 */
class ExtraEpgMap(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("epg_extra", Context.MODE_PRIVATE)

    data class Entry(val original: String?, val extra: String)

    fun all(): Map<Int, Entry> = prefs.all.mapNotNull { (key, value) ->
        val streamId = key.toIntOrNull() ?: return@mapNotNull null
        val text = value as? String ?: return@mapNotNull null
        val original = text.substringBefore('\t').takeIf { it.isNotEmpty() }
        val extra = text.substringAfter('\t', "").takeIf { it.isNotEmpty() } ?: return@mapNotNull null
        streamId to Entry(original, extra)
    }.toMap()

    fun extraFor(streamId: Int): String? = (prefs.getString(streamId.toString(), null))?.substringAfter('\t', "")?.takeIf { it.isNotEmpty() }

    /** Der Anbieter auf [slot] ist entfernt. */
    fun forget(slot: Int) = replace(all().filterKeys { ProviderIds.slotOf(it) != slot })

    fun replace(entries: Map<Int, Entry>) {
        prefs.edit().clear().apply {
            entries.forEach { (streamId, entry) -> putString(streamId.toString(), "${entry.original.orEmpty()}\t${entry.extra}") }
        }.apply()
    }
}
