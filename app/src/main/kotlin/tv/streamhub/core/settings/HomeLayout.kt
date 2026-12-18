package tv.streamhub.core.settings

/** Zeilen der Startseite, die sich in den Einstellungen ein-/ausblenden und umsortieren lassen. */
enum class HomeRowKind(val label: String) {
    STREAMING_APPS("Streaming-Apps"),
    CONTINUE_WATCHING("Weiterschauen"),
    NEW_EPISODES("Neue Folgen"),
    FAVORITES("Favoriten"),
    MEDIA_FAVORITES("Favoriten: Filme & Serien"),
    NOW_ON_TV("Jetzt im TV"),
    NEW_MOVIES("Neue Filme"),
    NEW_SERIES("Neue Serien"),
    EMBY_LATEST("Neu in Meine Medien"),
    RECENTLY_WATCHED("Zuletzt angesehen"),
    QUICK_LINKS("Schnellzugriff"),
}

/**
 * Reihenfolge und Sichtbarkeit der Startseiten-Zeilen. Gespeichert als "NAME,-NAME,…" (Minus =
 * ausgeblendet). Neue Zeilen aus späteren Versionen erscheinen am Ende, sichtbar. "Läuft gerade im …"
 * steht immer ganz oben und gehört nicht dazu.
 */
data class HomeLayout(val rows: List<Pair<HomeRowKind, Boolean>>) {
    val visible: List<HomeRowKind> get() = rows.filter { it.second }.map { it.first }

    fun toggle(kind: HomeRowKind) = HomeLayout(rows.map { if (it.first == kind) it.first to !it.second else it })

    /** [delta] -1 = eine Zeile nach oben, +1 = nach unten. */
    fun move(kind: HomeRowKind, delta: Int): HomeLayout {
        val index = rows.indexOfFirst { it.first == kind }
        val target = index + delta
        if (index < 0 || target !in rows.indices) return this
        return HomeLayout(rows.toMutableList().apply { add(target, removeAt(index)) })
    }

    fun serialize(): String = rows.joinToString(",") { (kind, shown) -> if (shown) kind.name else "-${kind.name}" }

    companion object {
        val DEFAULT = HomeLayout(HomeRowKind.entries.map { it to true })

        fun parse(stored: String?): HomeLayout {
            if (stored.isNullOrBlank()) return DEFAULT
            val parsed = stored.split(',').mapNotNull { token ->
                val hidden = token.startsWith("-")
                HomeRowKind.entries.firstOrNull { it.name == token.removePrefix("-") }?.let { it to !hidden }
            }.distinctBy { it.first }
            // Neue Zeilen aus späteren Versionen: hinter ihre Vorgängerin in der Grundreihenfolge
            // ("Neue Folgen" direkt unter "Weiterschauen"), sonst ans Ende - sichtbar. Die allererste
            // (Streaming-Apps) hat keine Vorgängerin und gehört nach oben.
            val rows = parsed.toMutableList()
            HomeRowKind.entries.forEachIndexed { index, kind ->
                if (rows.any { it.first == kind }) return@forEachIndexed
                if (index == 0) {
                    rows.add(0, kind to true)
                    return@forEachIndexed
                }
                val before = HomeRowKind.entries.getOrNull(index - 1)
                val at = rows.indexOfFirst { it.first == before }
                if (at >= 0) rows.add(at + 1, kind to true) else rows.add(kind to true)
            }
            return HomeLayout(rows)
        }
    }
}
