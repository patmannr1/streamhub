package tv.streamhub.core.livetv

import java.io.BufferedReader

/** Ein Sender aus einer M3U-Wiedergabeliste. */
data class M3uEntry(
    val name: String,
    val url: String,
    val group: String?,
    val logo: String?,
    /** `tvg-id` - verbindet den Sender mit dem Programm (XMLTV `channel`). */
    val tvgId: String?,
)

data class M3uPlaylist(
    val entries: List<M3uEntry>,
    /** Programmadresse aus dem Kopf (`url-tvg` / `x-tvg-url`), falls die Liste eine nennt. */
    val epgUrl: String?,
)

/**
 * Liest eine (erweiterte) M3U-Liste zeilenweise - Anbieterlisten sind oft viele MB groß, deshalb
 * kein Einlesen am Stück. Verstanden werden `#EXTM3U`-Kopf, `#EXTINF` mit den üblichen
 * `tvg-*`/`group-title`-Feldern und `#EXTGRP`; alles andere wird übersprungen.
 *
 * Filme und Serien, die manche Anbieter mit in die Liste packen (Adresse endet auf .mp4, .mkv …),
 * bleiben draußen: Live TV ist für Sender gedacht.
 */
object M3uParser {

    private val ATTRIBUTE = Regex("""([A-Za-z0-9_-]+)="([^"]*)"""")
    private val FILE_EXTENSIONS = setOf("mp4", "mkv", "avi", "mov", "wmv", "m4v", "webm", "flv", "mpg", "mpeg")

    fun parse(reader: BufferedReader): M3uPlaylist {
        val entries = ArrayList<M3uEntry>()
        var epgUrl: String? = null
        var pendingInfo: String? = null
        var pendingGroup: String? = null
        var first = true
        while (true) {
            val raw = reader.readLine() ?: break
            val line = (if (first) raw.removePrefix("﻿") else raw).trim()
            first = false
            when {
                line.isEmpty() -> Unit
                line.startsWith("#EXTM3U", ignoreCase = true) -> {
                    val attrs = attributes(line)
                    epgUrl = (attrs["url-tvg"] ?: attrs["x-tvg-url"])
                        ?.split(',')?.firstOrNull()?.trim()?.takeIf { it.isNotEmpty() }
                }
                line.startsWith("#EXTINF", ignoreCase = true) -> {
                    pendingInfo = line
                    pendingGroup = null
                }
                line.startsWith("#EXTGRP:", ignoreCase = true) -> pendingGroup = line.substringAfter(':').trim()
                line.startsWith("#") -> Unit
                else -> {
                    val info = pendingInfo
                    pendingInfo = null
                    if (!isStreamUrl(line) || isFile(line)) continue
                    val attrs = info?.let(::attributes).orEmpty()
                    val title = info?.let(::titleOf)?.takeIf { it.isNotEmpty() }
                        ?: attrs["tvg-name"]?.takeIf { it.isNotBlank() }
                        ?: line.substringAfterLast('/').substringBefore('?')
                    entries += M3uEntry(
                        name = title,
                        url = line,
                        group = (attrs["group-title"] ?: pendingGroup)?.trim()?.takeIf { it.isNotEmpty() },
                        logo = attrs["tvg-logo"]?.trim()?.takeIf { it.isNotEmpty() },
                        tvgId = attrs["tvg-id"]?.trim()?.takeIf { it.isNotEmpty() },
                    )
                }
            }
        }
        return M3uPlaylist(entries, epgUrl)
    }

    private fun attributes(line: String): Map<String, String> =
        ATTRIBUTE.findAll(line).associate { it.groupValues[1].lowercase() to it.groupValues[2] }

    /** Der Name steht hinter dem letzten Komma außerhalb von Anführungszeichen. */
    private fun titleOf(info: String): String {
        var quoted = false
        var comma = -1
        info.forEachIndexed { i, c ->
            if (c == '"') quoted = !quoted else if (c == ',' && !quoted) comma = i
        }
        return if (comma >= 0) info.substring(comma + 1).trim() else ""
    }

    private fun isStreamUrl(line: String): Boolean = line.contains("://")

    private fun isFile(url: String): Boolean =
        url.substringBefore('?').substringAfterLast('/').substringAfterLast('.', "").lowercase() in FILE_EXTENSIONS

    /**
     * Feste Sender-Nummer aus der Adresse: dieselbe Adresse gibt nach jedem Neuladen dieselbe
     * Nummer, Favoriten und Verlauf bleiben also erhalten, auch wenn sich die Reihenfolge ändert.
     */
    fun stableId(url: String, taken: Set<Int>, max: Int = Int.MAX_VALUE): Int {
        var id = (url.hashCode() and max).coerceAtLeast(1)
        while (id in taken) id = if (id == max) 1 else id + 1
        return id
    }
}
