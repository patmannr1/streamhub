package tv.streamhub.core.livetv

/**
 * Die von Hand gelegte Reihenfolge der Lieblingssender: die streamIds der Favoriten, vorne zuerst.
 * Gespeichert als eine Zeile in list_prefs (siehe ListPrefEntity.FAVORITE_ORDER_KEY) - so nimmt der
 * Geräteabgleich sie ohne Weiteres mit, und die jüngere Reihenfolge gewinnt als Ganzes.
 */
object FavoriteOrder {

    fun parse(text: String?): List<Int> =
        text.orEmpty().split(',').mapNotNull { it.trim().toIntOrNull() }.distinct()

    fun format(ids: List<Int>): String = ids.joinToString(",")

    /** Jede Nummer der gespeicherten Zeile umschreiben (anderer Platz, anderes Gerät); null = weglassen. */
    fun translate(text: String?, change: (String) -> String?): String =
        text.orEmpty().split(',').map(String::trim).filter(String::isNotEmpty).mapNotNull(change).joinToString(",")

    /**
     * [items] in der Reihenfolge [order]. Was dort nicht vorkommt (nach dem Umsortieren neu dazu
     * gekommen), steht dahinter und behält untereinander seine Reihenfolge.
     */
    fun <T> sort(items: List<T>, order: List<Int>, id: (T) -> Int): List<T> {
        if (order.isEmpty()) return items
        val place = order.withIndex().associate { (index, streamId) -> streamId to index }
        return items.sortedBy { place[id(it)] ?: Int.MAX_VALUE }
    }

    /**
     * Was gespeichert wird: [arranged] (je Sender irgendeine seiner Varianten) übersetzt in die
     * tatsächlich gemerkten Favoriten. Favoriten, die gerade nicht zu sehen waren - ihr Sender fehlt
     * im Moment im Katalog -, stehen dahinter, untereinander wie in [previous].
     */
    fun toSave(arranged: List<Int>, groups: List<ChannelGroup>, previous: List<Int>, favorites: Set<Int>): List<Int> {
        val ids = arranged.flatMap { streamId ->
            groups.firstOrNull { it.contains(streamId) }?.variants?.map { it.streamId } ?: listOf(streamId)
        }
        return (ids + previous).filter { it in favorites }.distinct()
    }
}
