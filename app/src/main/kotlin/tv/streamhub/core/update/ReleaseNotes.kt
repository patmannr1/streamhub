package tv.streamhub.core.update

/** Was in einer Version neu ist - je Punkt eine Zeile, Markdown schon in Klartext umgesetzt. */
data class ReleaseNotes(val versionName: String, val lines: List<String>)

/** So viele Versionen zeigt der Update-Dialog höchstens (wer sehr lange nicht aktualisiert hat). */
internal const val MAX_RELEASE_NOTES = 10

private val VERSION_HEADING = Regex("""^##\s+\[?[vV]?(\d+(?:\.\d+)*)""")
private val LIST_ITEM = Regex("""^(\s*)[-*+]\s+(.*)$""")
private val HEADING = Regex("""^#{1,6}\s+(.*)$""")
private val LINK = Regex("""\[([^\]]+)]\([^)]*\)""")

/**
 * CHANGELOG.md in Versionen zerlegen. Eine Überschrift `## 0.9.17` (auch `## v0.9.17` oder
 * `## [0.9.17] - 14.12.2026`) beginnt eine Version, alles bis zur nächsten gehört dazu. Text vor der
 * ersten Versionsüberschrift (Titel, Erklärung) zählt nicht.
 */
internal fun parseChangelog(text: String): List<ReleaseNotes> {
    val result = mutableListOf<ReleaseNotes>()
    var version: String? = null
    val body = StringBuilder()
    fun flush() {
        val name = version ?: return
        result += ReleaseNotes(name, cleanNotes(body.toString()))
    }
    for (line in text.lines()) {
        val match = VERSION_HEADING.find(line)
        if (match != null) {
            flush()
            version = match.groupValues[1]
            body.clear()
        } else if (version != null) {
            body.append(line).append('\n')
        }
    }
    flush()
    return result
}

/**
 * Markdown aus CHANGELOG.md oder einem GitHub-Release als Zeilen für den Fernseher: Aufzählungen
 * werden zu "•", eingerückte zu "–", Hervorhebungen und Link-Adressen fallen weg. Leerzeilen am
 * Anfang und Ende entfallen, mehrere hintereinander werden zu einer.
 */
internal fun cleanNotes(text: String): List<String> {
    val lines = mutableListOf<String>()
    for (raw in text.lines()) {
        val line = raw.trimEnd()
        if (line.isBlank()) {
            if (lines.isNotEmpty() && lines.last().isNotEmpty()) lines += ""
            continue
        }
        val item = LIST_ITEM.find(line)
        val heading = HEADING.find(line)
        val plain = when {
            item != null -> {
                val nested = item.groupValues[1].replace("\t", "    ").length >= 2
                (if (nested) "    – " else "• ") + inline(item.groupValues[2])
            }
            heading != null -> inline(heading.groupValues[1])
            else -> inline(line.trim())
        }
        lines += plain
    }
    while (lines.isNotEmpty() && lines.last().isEmpty()) lines.removeAt(lines.lastIndex)
    return lines
}

private fun inline(text: String): String =
    text.replace(LINK, "$1").replace("**", "").replace("__", "").replace("`", "").trim()

/**
 * Die Versionen, die zwischen der installierten (ausschließlich) und der angebotenen (einschließlich)
 * liegen - neueste zuerst, höchstens [max]. Wer 0.9.14 hat und 0.9.17 angeboten bekommt, sieht
 * 0.9.17, 0.9.16 und 0.9.15.
 *
 * [latestNotes] ist der Text, der beim Veröffentlichen direkt mitgegeben wurde (Redis-Schlüssel
 * "notes" bzw. Text des neuesten GitHub-Release). Er zählt nur, wenn [entries] die angebotene Version
 * nicht enthält - etwa bei Updates, die noch ohne CHANGELOG.md veröffentlicht wurden.
 */
internal fun collectReleaseNotes(
    entries: List<ReleaseNotes>,
    installed: String,
    offered: String,
    latestNotes: String? = null,
    max: Int = MAX_RELEASE_NOTES,
): List<ReleaseNotes> {
    val between = entries
        .filter { it.lines.isNotEmpty() }
        .filter { compareVersions(it.versionName, installed) > 0 && compareVersions(it.versionName, offered) <= 0 }
        .sortedWith { a, b -> compareVersions(b.versionName, a.versionName) }
        // Doppelt vorhandene Version (etwa "0.9.17" und "v0.9.17"): die erste zählt.
        .fold(mutableListOf<ReleaseNotes>()) { kept, notes ->
            if (kept.none { compareVersions(it.versionName, notes.versionName) == 0 }) kept += notes
            kept
        }
    val hasOffered = between.any { compareVersions(it.versionName, offered) == 0 }
    val latest = latestNotes?.let(::cleanNotes)?.takeIf { it.isNotEmpty() }
    val all = if (!hasOffered && latest != null) listOf(ReleaseNotes(offered, latest)) + between else between
    return all.take(max)
}
