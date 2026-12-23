package tv.streamhub.core.network

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runInterruptible
import kotlinx.serialization.DeserializationStrategy
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.json.DecodeSequenceMode
import kotlinx.serialization.json.decodeToSequence
import okhttp3.ResponseBody
import okio.ByteString.Companion.decodeHex

private val BYTE_ORDER_MARK = "efbbbf".decodeHex()

/**
 * Liest eine lange JSON-Liste vom Server Eintrag für Eintrag und behält nur, was [transform] daraus macht (null = weglassen).
 *
 * Ein Filmkatalog hat schnell hunderttausend Einträge. Auf dem üblichen Weg liegt erst die ganze Antwort als Text im
 * Speicher, daneben die gelesene Liste und dann noch die für die Datenbank - hier nur die letzte.
 */
@OptIn(ExperimentalSerializationApi::class)
internal suspend fun <T, R : Any> ResponseBody.mapJsonList(
    entry: DeserializationStrategy<T>,
    transform: (T) -> R?,
): List<R> = runInterruptible(Dispatchers.IO) {
    use { body ->
        val source = body.source()
        // Manche PHP-Panels stellen der Antwort eine Bytereihenfolge-Marke voran.
        if (source.rangeEquals(0, BYTE_ORDER_MARK)) source.skip(BYTE_ORDER_MARK.size.toLong())
        NetworkModule.json.decodeToSequence(source.inputStream(), entry, DecodeSequenceMode.ARRAY_WRAPPED)
            .mapNotNullTo(ArrayList()) { transform(it) }
    }
}

/** Gleiche Texte nur einmal behalten: Kategorie und Dateiendung stehen in jedem Eintrag eines Katalogs neu. */
internal class SharedTexts {
    private val known = HashMap<String, String>()

    fun of(text: String): String = known.getOrPut(text) { text }
}
