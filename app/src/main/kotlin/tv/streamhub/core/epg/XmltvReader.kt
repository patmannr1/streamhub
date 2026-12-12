package tv.streamhub.core.epg

import android.util.Xml
import org.xmlpull.v1.XmlPullParser
import java.io.InputStream

data class XmltvProgramme(
    val channel: String,
    val startMillis: Long,
    val endMillis: Long,
    val title: String,
    val subtitle: String?,
    val description: String?,
)

/**
 * Liest `<programme>`-Einträge aus einer XMLTV-Datei, einen nach dem anderen - die Datei eines
 * großen Anbieters ist schnell dreistellig in MB, sie darf nie als Ganzes im Speicher landen.
 *
 * [accept] entscheidet schon am Start-Tag (Kennung + Zeiten), ob ein Eintrag gebraucht wird; für
 * alle anderen werden Titel und Beschreibung gar nicht erst als Text gelesen.
 */
class XmltvReader(
    input: InputStream,
    /** Sender-Einträge (`<channel id>` mit `<display-name>`) - stehen in XMLTV vor den Sendungen. */
    private val onChannel: ((id: String, names: List<String>) -> Unit)? = null,
    private val accept: (channel: String, startMillis: Long, endMillis: Long) -> Boolean,
) {
    private var channelId: String? = null
    private val channelNames = ArrayList<String>()

    private val parser: XmlPullParser = Xml.newPullParser().apply {
        setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, false)
        // Anbieterdateien enthalten gern HTML-Entitäten (&nbsp;) - streng gelesen wäre das ein
        // Abbruch mitten im Import.
        runCatching { setFeature(FEATURE_RELAXED, true) }
        setInput(input, null)
    }

    /** Alle gelesenen Einträge, auch die verworfenen - für die Statistik. */
    var seen = 0
        private set

    fun next(): XmltvProgramme? {
        var wanted = false
        var channel = ""
        var start = 0L
        var stop = 0L
        var title: String? = null
        var subtitle: String? = null
        var description: String? = null
        while (true) {
            when (parser.next()) {
                XmlPullParser.END_DOCUMENT -> return null
                XmlPullParser.START_TAG -> when (parser.name) {
                    "channel" -> if (onChannel != null) {
                        channelId = parser.getAttributeValue(null, "id")
                        channelNames.clear()
                    }
                    "display-name" -> if (channelId != null) text()?.trim()?.takeIf { it.isNotEmpty() }?.let { channelNames += it }
                    "programme" -> {
                        seen++
                        channel = parser.getAttributeValue(null, "channel").orEmpty()
                        start = parseXmltvTime(parser.getAttributeValue(null, "start")) ?: -1L
                        stop = parseXmltvTime(parser.getAttributeValue(null, "stop")) ?: -1L
                        wanted = channel.isNotEmpty() && start >= 0 && stop > start && accept(channel, start, stop)
                        title = null
                        subtitle = null
                        description = null
                    }
                    "title" -> if (wanted && title == null) title = text()
                    "sub-title" -> if (wanted && subtitle == null) subtitle = text()
                    "desc" -> if (wanted && description == null) description = text()
                }
                XmlPullParser.END_TAG -> if (parser.name == "channel" && channelId != null) {
                    onChannel?.invoke(channelId!!, channelNames.toList())
                    channelId = null
                } else if (wanted && parser.name == "programme") {
                    wanted = false
                    val name = title?.trim()
                    if (!name.isNullOrEmpty()) {
                        return XmltvProgramme(
                            channel = channel,
                            startMillis = start,
                            endMillis = stop,
                            title = name,
                            subtitle = subtitle?.trim()?.takeIf { it.isNotEmpty() },
                            description = description?.trim()?.takeIf { it.isNotEmpty() }?.take(MAX_DESCRIPTION),
                        )
                    }
                }
            }
        }
    }

    private fun text(): String? = runCatching { parser.nextText() }.getOrNull()

    companion object {
        private const val FEATURE_RELAXED = "http://xmlpull.org/v1/doc/features.html#relaxed"

        /** Für Raster und Suche reicht der Anfang; ganze Inhaltsangaben gibt es über die Sender-API. */
        const val MAX_DESCRIPTION = 600
    }
}

/**
 * "20261001201500 +0200" → Epoch-Millis. Ohne Zeitzonenangabe gilt laut XMLTV UTC.
 *
 * Von Hand statt SimpleDateFormat: bei einigen hunderttausend Einträgen ist das auf dem Fire TV
 * Stick der Unterschied zwischen Sekunden und Minuten.
 */
internal fun parseXmltvTime(value: String?): Long? {
    if (value == null || value.length < 12) return null
    fun digits(from: Int, count: Int): Int {
        if (from + count > value.length) return -1
        var result = 0
        for (i in from until from + count) {
            val c = value[i]
            if (c !in '0'..'9') return -1
            result = result * 10 + (c - '0')
        }
        return result
    }
    val year = digits(0, 4)
    val month = digits(4, 2)
    val day = digits(6, 2)
    val hour = digits(8, 2)
    val minute = digits(10, 2)
    if (year < 0 || month !in 1..12 || day !in 1..31 || hour < 0 || minute < 0) return null
    val second = digits(12, 2).coerceAtLeast(0)

    var offsetMinutes = 0
    val sign = value.indexOfAny(charArrayOf('+', '-'), startIndex = 12)
    if (sign >= 0) {
        val h = digits(sign + 1, 2)
        val m = digits(sign + 3, 2)
        if (h >= 0 && m >= 0) offsetMinutes = (h * 60 + m) * (if (value[sign] == '-') -1 else 1)
    }
    val seconds = daysFromCivil(year, month, day) * 86_400L + hour * 3600L + minute * 60L + second - offsetMinutes * 60L
    return seconds * 1000L
}

/** Tage seit 1970-01-01 für ein Datum im gregorianischen Kalender (Algorithmus von H. Hinnant). */
private fun daysFromCivil(year: Int, month: Int, day: Int): Long {
    val y = if (month <= 2) year - 1 else year
    val era = (if (y >= 0) y else y - 399) / 400
    val yoe = y - era * 400
    val doy = (153 * (month + if (month > 2) -3 else 9) + 2) / 5 + day - 1
    val doe = yoe * 365 + yoe / 4 - yoe / 100 + doy
    return era * 146_097L + doe - 719_468L
}
