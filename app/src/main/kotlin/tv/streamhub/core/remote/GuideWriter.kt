package tv.streamhub.core.remote

import kotlinx.serialization.json.JsonPrimitive
import tv.streamhub.core.database.EpgExportRow

/**
 * Schreibt das Programm für die Sprachsteuerung, eine Sendung nach der anderen:
 * `{"stand":…,"programm":{"ZDF.de":[[beginn_s,ende_s,"Titel","Episodentitel"|null],…],…}}`
 *
 * Bei über tausend Sendern sind das gut 8 Mio. Zeichen. Als ein Text im Speicher zusammengesetzt und verschickt,
 * lag das Ganze mehrfach nebeneinander - auf einem Fire TV Stick (höchstens 192 MB für die ganze App) zu viel.
 *
 * Die Sendungen eines Senders müssen hintereinander kommen.
 */
internal class GuideWriter(private val out: Appendable, stand: Long) {
    private var currentId: String? = null

    init {
        out.append("{\"stand\":").append(stand.toString()).append(",\"programm\":{")
    }

    fun add(row: EpgExportRow) {
        if (row.epgChannelId == currentId) {
            out.append(',')
        } else {
            if (currentId != null) out.append("],")
            out.append(JsonPrimitive(row.epgChannelId).toString()).append(":[")
            currentId = row.epgChannelId
        }
        out.append('[').append((row.startMillis / 1000).toString())
        out.append(',').append((row.endMillis / 1000).toString())
        out.append(',').append(JsonPrimitive(row.title).toString())
        out.append(',').append(row.subtitle?.takeIf { it.isNotBlank() }?.let { JsonPrimitive(it).toString() } ?: "null")
        out.append(']')
    }

    fun finish() {
        if (currentId != null) out.append(']')
        out.append("}}")
    }
}
