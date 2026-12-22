package tv.streamhub.core.provider

/**
 * Mehrere Fernsehanbieter in einer Datenbank: jeder Anbieter hat einen Platz, und an jeder Nummer lässt
 * sich ablesen, zu welchem sie gehört.
 *
 * - Platz 0 ist der erste Anbieter. Seine Nummern stehen unverändert da - so bleiben Favoriten, Verlauf
 *   und Reihenfolgen gültig, die es schon gab, bevor ein zweiter Anbieter möglich war.
 * - Weitere Anbieter (Plätze 1-8) bekommen negative Zahlen: Vorzeichen, 3 Bit für den Platz, 28 Bit für
 *   die Nummer beim Anbieter. Xtream-Nummern sind viel kleiner als die mögliche Grenze.
 * - Kennungen, die Text sind (Kategorien, Folgen, Programm, Sendergruppen), bekommen `@{Platz}:` davor.
 *
 * Umgerechnet wird nur beim Laden vom Anbieter und beim Bauen einer Adresse; dazwischen kennt die App nur
 * die Nummer mit Platz.
 */
object ProviderIds {
    const val FIRST_SLOT = 0
    const val LAST_SLOT = 8
    val SLOTS = FIRST_SLOT..LAST_SLOT

    private const val ORIGINAL_BITS = 28
    private const val SLOT_MASK = 0x7

    /** Größte Nummer, die ein weiterer Anbieter vergeben darf. */
    const val MAX_EXTRA_ORIGINAL = (1 shl ORIGINAL_BITS) - 1

    /** SQL (GLOB): Kennungen weiterer Anbieter - ohne NOT davor also alles außer dem ersten. */
    const val EXTRA_TEXT_GLOB = "@[1-8]:*"

    // ---------- Zahlen (Sender, Filme, Serien) ----------

    /** Nummer beim Anbieter → Nummer in der App; null, wenn sie für einen weiteren Anbieter zu groß ist. */
    fun id(slot: Int, original: Int): Int? = when {
        slot == FIRST_SLOT -> original.takeIf { it >= 0 }
        slot !in SLOTS || original !in 0..MAX_EXTRA_ORIGINAL -> null
        else -> Int.MIN_VALUE or ((slot - 1) shl ORIGINAL_BITS) or original
    }

    fun slotOf(id: Int): Int = if (id >= 0) FIRST_SLOT else ((id ushr ORIGINAL_BITS) and SLOT_MASK) + 1

    fun originalOf(id: Int): Int = if (id >= 0) id else id and MAX_EXTRA_ORIGINAL

    /** Alle Nummern eines Platzes - für "BETWEEN" in den Abfragen. */
    fun range(slot: Int): IntRange =
        if (slot == FIRST_SLOT) 0..Int.MAX_VALUE else id(slot, 0)!!..id(slot, MAX_EXTRA_ORIGINAL)!!

    // ---------- Text (Kategorien, Folgen, Programm, Sendergruppen) ----------

    fun text(slot: Int, original: String): String = if (slot == FIRST_SLOT) original else "@$slot:$original"

    fun slotOf(text: String): Int =
        if (text.length >= 3 && text[0] == '@' && text[2] == ':' && text[1] in '1'..'8') text[1] - '0' else FIRST_SLOT

    fun originalOf(text: String): String = if (slotOf(text) == FIRST_SLOT) text else text.substring(3)

    // ---------- Schlüssel, in denen eine Kennung steckt ----------

    /** Vorsatz → steckt dahinter eine Zahl (gefolgt vom Ende oder von "_…") oder Text? */
    private val NUMBER_KEYS = listOf("live_", "timeshift_", "archive_", "vod_", "vod:", "series:")
    private val TEXT_KEYS = listOf("episode_", "cat:", "ch:")

    /**
     * Zu welchem Anbieter gehört dieser Schlüssel? Verstanden werden Verlauf (`live_1`, `archive_1_170…`,
     * `episode_1`), Merkliste (`vod:1`, `series:1`) und eigene Ordnung (`cat:5`, `ch:zdf hd`).
     * null = gehört zu keinem Fernsehanbieter (Medienserver, Freigabe, Lieblingsvereine …).
     */
    fun slotOfKey(key: String): Int? {
        NUMBER_KEYS.firstOrNull { key.startsWith(it) }?.let { prefix -> return numberIn(key, prefix)?.let(::slotOf) }
        TEXT_KEYS.firstOrNull { key.startsWith(it) }?.let { prefix -> return slotOf(key.removePrefix(prefix)) }
        return null
    }

    /** Derselbe Schlüssel auf einem anderen Platz; null, wenn er zu keinem Anbieter gehört oder dort nicht passt. */
    fun moveKey(key: String, slot: Int): String? {
        NUMBER_KEYS.firstOrNull { key.startsWith(it) }?.let { prefix ->
            val number = numberIn(key, prefix) ?: return null
            val moved = id(slot, originalOf(number)) ?: return null
            return prefix + moved + key.substring(prefix.length + number.toString().length)
        }
        TEXT_KEYS.firstOrNull { key.startsWith(it) }?.let { prefix ->
            return prefix + text(slot, originalOf(key.removePrefix(prefix)))
        }
        return null
    }

    /** Die Zahl hinter [prefix]; null, wenn dort keine (in der üblichen Schreibweise) steht. */
    private fun numberIn(key: String, prefix: String): Int? {
        val text = key.substring(prefix.length).substringBefore('_')
        return text.toIntOrNull()?.takeIf { it.toString() == text }
    }
}
