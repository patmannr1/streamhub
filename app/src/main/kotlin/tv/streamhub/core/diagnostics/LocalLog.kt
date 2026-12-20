package tv.streamhub.core.diagnostics

import java.io.File

/**
 * Die letzten [keep] Protokollzeilen auf dem Gerät selbst - für den Fehlerbericht ("Problem melden")
 * und für alle ohne Heimserver, bei denen es sonst gar kein Protokoll gäbe. Eine Zeile je Eintrag.
 */
class LocalLog(private val file: File, private val keep: Int = 200) {
    private val lines = ArrayDeque<String>()
    private var loaded = false
    private var appended = 0

    @Synchronized
    fun add(line: String) {
        load()
        lines.addLast(line)
        while (lines.size > keep) lines.removeFirst()
        // Anhängen ist billig; alle [keep] Zeilen einmal neu schreiben, damit die Datei nicht wächst.
        runCatching {
            if (++appended >= keep) {
                file.writeText(lines.joinToString("") { "$it\n" })
                appended = 0
            } else {
                file.appendText("$line\n")
            }
        }
    }

    /** Die letzten [count] Zeilen, neueste zuerst. */
    @Synchronized
    fun recent(count: Int): List<String> {
        load()
        return lines.takeLast(count).reversed()
    }

    private fun load() {
        if (loaded) return
        loaded = true
        val stored = runCatching { if (file.exists()) file.readLines() else emptyList() }.getOrDefault(emptyList())
        appended = (stored.size - keep).coerceAtLeast(0)
        stored.takeLast(keep).filter { it.isNotBlank() }.forEach(lines::addLast)
    }
}
