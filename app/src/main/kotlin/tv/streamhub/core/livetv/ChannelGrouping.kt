package tv.streamhub.core.livetv

import tv.streamhub.core.database.LiveChannelEntity
import tv.streamhub.core.provider.ProviderIds

/**
 * Ein Sender mit all seinen Qualitätsvarianten ("DE: ZDF HD (Sat)", "… (Kabel)", "… (low bit)").
 * [variants] ist immer absteigend nach Qualität sortiert (so steht es auch im Qualitäts-Menü);
 * [best] ist, was standardmäßig gespielt wird: die vom Nutzer gewählte Variante, sonst die beste.
 */
data class ChannelGroup(
    val key: String,
    val displayName: String,
    val variants: List<LiveChannelEntity>,
    val preferredStreamId: Int? = null,
    /** Name des Anbieters, wenn in derselben Liste ein gleichnamiger Sender eines anderen steht (siehe [ChannelGrouping.markTwins]). */
    val provider: String? = null,
) {
    val best: LiveChannelEntity
        get() = variants.firstOrNull { it.streamId == preferredStreamId } ?: variants.first()

    /** Für Kacheln und Listen: [displayName], bei Zwillingen mit dem Anbieter dahinter. */
    val label: String
        get() = provider?.let { "$displayName · $it" } ?: displayName

    fun contains(streamId: Int?): Boolean = streamId != null && variants.any { it.streamId == streamId }

    /** Name einer Variante im Qualitäts-Menü; gleichlautende werden (stabil nach ID) durchnummeriert. */
    fun labelOf(variant: LiveChannelEntity): String {
        val label = ChannelGrouping.variantLabel(variant)
        val same = variants.filter { ChannelGrouping.variantLabel(it) == label }.sortedBy { it.streamId }
        return if (same.size > 1) "$label ${same.indexOfFirst { it.streamId == variant.streamId } + 1}" else label
    }
}

/**
 * Fasst Senderdubletten zusammen. Anbieter führen denselben Sender mehrfach, unterschieden nur durch
 * einen Klammerzusatz. Zusammengefasst wird NUR, wenn der Zusatz eine Qualitäts-/Quellenangabe ist:
 * "(Österreich)", "(Turkish commentary)" oder "(Prime Vision)" sind eigene Sender und bleiben es.
 * Auch "RTL HD" und "RTL UHD" bleiben getrennt - der UHD-Kanal zeigt meist nur eine Hinweistafel,
 * als "beste Variante" von RTL wäre er ein schlechter Standard.
 *
 * Rangfolge (aus den realen Senderlisten abgeleitet, Anbieter nennen keine Bitraten): volle
 * Sendequalität (ohne Zusatz/Sat/Kabel/1080p) > HEVC > Web 1080p > Web > 720p > Web 720p > Backup >
 * Mobil > low bit. Bei Gleichstand gewinnt die Reihenfolge des Anbieters. Eine im Player von Hand
 * gewählte Variante ([preferred]) schlägt die Heuristik - sie kann im Einzelfall danebenliegen.
 */
object ChannelGrouping {

    private val trailingQualifier = Regex("""^(.*\S)\s*\(([^()]*)\)\s*$""")

    // Einmal anlegen statt bei jedem Aufruf: group/archiveKey laufen über alle Sender (einige
    // tausend), und jedes Regex(...) kompiliert das Muster neu - auf dem Fire TV Stick hing der
    // Hermes-Export daran so lange, dass Android die App wegen "reagiert nicht" beendete.
    private val qualifierSeparator = Regex("""[\s/+]+""")
    private val parenthesized = Regex("""\(.*?\)""")
    private val ampersandOrPlus = Regex("""[&+]""")
    private val qualityWords = Regex("""\b(hd|fhd|uhd|4k|hevc|h265)\b""")
    private val nonNameChars = Regex("""[^\p{L}\p{N}:]+""")
    private val whitespace = Regex("""\s+""")

    private val qualityVocabulary = setOf(
        "web", "sat", "kabel", "cable", "hevc", "h265", "h264", "backup", "mobil", "mobile",
        "low", "bit", "lowbit", "geo", "block", "raw",
        "720", "720p", "1080", "1080p", "1080i", "2160p", "4k", "uhd", "fhd", "hd", "sd",
    )

    /** Der Klammerzusatz, wenn er eine Qualitätsangabe ist - sonst null (dann gehört er zum Namen). */
    fun qualifier(name: String): String? {
        val label = trailingQualifier.matchEntire(name.trim())?.groupValues?.get(2)?.trim() ?: return null
        val tokens = label.lowercase().split(qualifierSeparator).filter { it.isNotBlank() }
        return label.takeIf { tokens.isNotEmpty() && tokens.all { it in qualityVocabulary } }
    }

    fun baseName(name: String): String =
        if (qualifier(name) != null) trailingQualifier.matchEntire(name.trim())!!.groupValues[1].trim() else name.trim()

    fun groupKey(name: String): String = baseName(name).lowercase()

    /** Schlüssel eines Senders. Derselbe Sender bei zwei Anbietern bleibt zweimal stehen - es sind zwei Verbindungen. */
    fun groupKey(channel: LiveChannelEntity): String =
        ProviderIds.text(ProviderIds.slotOf(channel.streamId), groupKey(channel.name))

    /**
     * Großzügiger Schlüssel, um denselben Sender über Kategorien hinweg zu finden - fürs Archiv:
     * "DE: Welt HD" hat keins, "DE: WELT HD (HEVC)" in einer anderen Kategorie schon. Der
     * Ländervorsatz bleibt (DE ≠ AT); Klammerzusätze, HD/FHD/UHD/HEVC und Satzzeichen fallen weg,
     * "&" und "+" gelten als gleich ("Crime+Investigation" = "Crime & Investigation"). Es zählt
     * nur exakte Gleichheit - "Welt" passt also nicht zu "Welt der Wunder".
     */
    fun archiveKey(name: String): String =
        baseName(name).lowercase()
            .replace(parenthesized, " ")
            .replace(ampersandOrPlus, " ")
            .replace(qualityWords, " ")
            .replace(nonNameChars, " ")
            .trim()
            .replace(whitespace, " ")

    /** Das Archiv eines Senders wird nur beim selben Anbieter gesucht, siehe [archiveKey]. */
    fun archiveKey(channel: LiveChannelEntity): String =
        ProviderIds.text(ProviderIds.slotOf(channel.streamId), archiveKey(channel.name))

    /** Anzeige im Qualitäts-Menü: der Zusatz, oder "Standard" für die Variante ohne Zusatz. */
    fun variantLabel(channel: LiveChannelEntity): String = qualifier(channel.name) ?: "Standard"

    fun score(name: String): Int {
        val q = qualifier(name)?.lowercase() ?: return 80
        val isWeb = "web" in q
        return when {
            "low" in q -> 10
            "mobil" in q -> 20
            "backup" in q -> 30
            isWeb && "720" in q -> 45
            "720" in q -> 50
            isWeb && "geo" in q -> 58
            isWeb && "1080" in q -> 65
            isWeb -> 60
            "hevc" in q || "h265" in q -> 70
            "sd" == q -> 40
            // Sat, Kabel, 1080p, FHD ...: volle Sendequalität wie die Variante ohne Zusatz.
            else -> 80
        }
    }

    /**
     * Derselbe Sender von zwei Anbietern steht in den Favoriten zweimal gleich da - dann gehört der
     * Anbieter dazu. [labels]: Platz → Name, leer bei nur einem Anbieter.
     */
    fun markTwins(groups: List<ChannelGroup>, labels: Map<Int, String>): List<ChannelGroup> {
        if (labels.isEmpty()) return groups
        fun slotOf(group: ChannelGroup) = ProviderIds.slotOf(group.best.streamId)
        val slots = groups.groupBy({ it.displayName.lowercase() }, ::slotOf)
        return groups.map { group ->
            if (slots.getValue(group.displayName.lowercase()).distinct().size < 2) group else group.copy(provider = labels[slotOf(group)])
        }
    }

    /**
     * Gruppen in der Reihenfolge ihres ersten Auftretens. [preferred]: groupKey → streamId der vom
     * Nutzer gewählten Variante; sie wird zu [ChannelGroup.best], sofern sie (noch) existiert.
     */
    fun group(channels: List<LiveChannelEntity>, preferred: Map<String, Int> = emptyMap()): List<ChannelGroup> {
        val byKey = LinkedHashMap<String, MutableList<LiveChannelEntity>>()
        for (channel in channels) byKey.getOrPut(groupKey(channel)) { mutableListOf() }.add(channel)
        return byKey.map { (key, members) ->
            // sortedByDescending ist stabil: bei gleichem Score bleibt die Anbieter-Reihenfolge.
            ChannelGroup(
                key = key,
                displayName = baseName(members.first().name),
                variants = members.sortedByDescending { score(it.name) },
                preferredStreamId = preferred[key],
            )
        }
    }
}
