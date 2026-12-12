package tv.streamhub.core.epg

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.io.File
import java.util.zip.GZIPInputStream
import javax.xml.parsers.DocumentBuilderFactory

class ExtraEpgMatcherTest {

    @Test
    fun matchesByName() {
        // Namen aus der Senderliste des Anbieters bzw. aus epg_ripper_DE1/CH1 (28.11.2026).
        val files = mapOf(
            "Sky.Sport.6.de" to listOf("Sky Sport 6"),
            "Sky.Sport.10.de" to listOf("Sky Sport 10"),
            "Sky.Sport.Austria.7.HD.de" to listOf("Sky Sport Austria 7 HD"),
            "blue.Sport.3.Live.ch" to listOf("blue Sport 3 Live"),
            "blue.Sport.3.direct.ch" to listOf("blue Sport 3 direct"),
            "RTLup.de" to listOf("RTL up"),
            "Movies.ch" to listOf("Movies"),
        )
        val wanted = listOf("DE: Sky Sport 6 HD", "DE: Sky Sport 10", "DE: Sky Sport Austria 7 HD", "CH: Blue Sport Event 3 HD", "DE: RTL up HD", "DE: Movies")
            .map(ExtraEpgMatcher::key).toSet()
        val found = ExtraEpgMatcher.match(wanted, files)
        assertEquals("Sky.Sport.6.de", found[ExtraEpgMatcher.key("DE: Sky Sport 6 HD")])
        assertEquals("Sky.Sport.10.de", found[ExtraEpgMatcher.key("DE: Sky Sport 10")])
        assertEquals("Sky.Sport.Austria.7.HD.de", found[ExtraEpgMatcher.key("DE: Sky Sport Austria 7 HD")])
        assertEquals("blue.Sport.3.Live.ch", found[ExtraEpgMatcher.key("CH: Blue Sport Event 3 HD")])
        assertEquals("RTLup.de", found[ExtraEpgMatcher.key("DE: RTL up HD")])
        // Sammelname - könnte irgendein Sender sein.
        assertNull(found[ExtraEpgMatcher.key("DE: Movies")])
    }

    /** Mit echten Dateien (nur, wenn EXTRA_EPG_CHECK_DIR gesetzt ist): ohne_programm.json und die epgshare01-Dateien im Unterordner quellen, Ergebnis in extra_check.txt. */
    @Test
    fun realData() {
        val dir = System.getenv("EXTRA_EPG_CHECK_DIR")?.let(::File) ?: return
        val missing = kotlinx.serialization.json.Json.parseToJsonElement(File(dir, "ohne_programm.json").readText())
            .let { it as kotlinx.serialization.json.JsonArray }.map { (it as kotlinx.serialization.json.JsonPrimitive).content }
        val keys = missing.groupBy(ExtraEpgMatcher::key)
        val open = keys.keys.toMutableSet()
        val out = StringBuilder()
        for (name in listOf("epg_ripper_DE1.xml.gz", "epg_ripper_CH1.xml.gz", "epg_ripper_AT1.xml.gz")) {
            val builder = DocumentBuilderFactory.newInstance().newDocumentBuilder().apply { setEntityResolver { _, _ -> org.xml.sax.InputSource(java.io.StringReader("")) } }
            val doc = builder.parse(GZIPInputStream(File(dir, "quellen/$name").inputStream()))
            val channels = doc.getElementsByTagName("channel")
            val names = HashMap<String, List<String>>()
            for (i in 0 until channels.length) {
                val el = channels.item(i) as org.w3c.dom.Element
                val dn = el.getElementsByTagName("display-name")
                names[el.getAttribute("id")] = (0 until dn.length).map { dn.item(it).textContent }
            }
            val found = ExtraEpgMatcher.match(open, names)
            open -= found.keys
            found.forEach { (k, id) -> out.append("$name | ${keys[k]} → $id\n") }
        }
        out.append("\nZugeordnet: ${keys.size - open.size} von ${keys.size} Namen\n")
        File(dir, "extra_check.txt").writeText(out.toString())
    }
}
