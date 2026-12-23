package tv.streamhub.core.remote

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Test
import tv.streamhub.core.database.EpgExportRow

class GuideWriterTest {
    private fun write(vararg rows: EpgExportRow) = buildString {
        val guide = GuideWriter(this, stand = 1_766_400_000_000)
        rows.forEach(guide::add)
        guide.finish()
    }

    /** Genau diese Form liest die Sprachsteuerung - Zeichen für Zeichen wie bisher. */
    @Test
    fun formatIsUnchanged() {
        assertEquals(
            """{"stand":1766400000000,"programm":{"ARD.de":[[100,200,"Tagesschau",null],[200,300,"Tatort","Der \"Fall\""]],"ZDF.de":[[100,250,"heute",null]]}}""",
            write(
                EpgExportRow("ARD.de", 100_000, 200_000, "Tagesschau", null),
                EpgExportRow("ARD.de", 200_000, 300_999, "Tatort", "Der \"Fall\""),
                EpgExportRow("ZDF.de", 100_000, 250_000, "heute", " "),
            ),
        )
    }

    @Test
    fun withoutProgrammesItIsStillValid() {
        assertEquals("""{"stand":1766400000000,"programm":{}}""", write())
    }

    @Test
    fun oddCharactersSurvive() {
        val title = "Zeile\nzwei \\ Größe „€“ 🎄"
        val row = Json.parseToJsonElement(write(EpgExportRow("@3:a\"b", 0, 1_000, title, null)))
            .jsonObject.getValue("programm").jsonObject.getValue("@3:a\"b").jsonArray.single().jsonArray
        assertEquals(title, row[2].jsonPrimitive.content)
        assertEquals(JsonNull, row[3])
    }
}
