package tv.streamhub.core.network

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Formen, in denen Panels dieselben Angaben schicken - keine davon darf die Beschreibung kosten. */
class XtreamInfoTest {

    private fun vod(info: String) =
        NetworkModule.json.decodeFromString(XtreamVodInfoResponse.serializer(), """{"info":$info,"movie_data":{"stream_id":1}}""").info.xtreamInfo()

    private fun series(body: String) = NetworkModule.json.decodeFromString(XtreamSeriesInfoResponse.serializer(), body)

    @Test
    fun plotIsFoundUnderEveryUsualName() {
        assertEquals("Text", vod("""{"plot":"Text"}""").plot)
        assertEquals("Text", vod("""{"plot":"","description":"Text"}""").plot)
        assertEquals("Text", vod("""{"plot":null,"description":" ","overview":" Text "}""").plot)
        assertEquals("Text", vod("""{"plot":"N/A","description":"Text"}""").plot)
    }

    @Test
    fun oddSideFieldsDoNotCostThePlot() {
        for (side in listOf(
            """"backdrop_path":"https://x/a.jpg"""", """"backdrop_path":""""", """"backdrop_path":[null]""", """"backdrop_path":null""",
            """"genre":["Krimi","Drama"]""", """"duration":7200""", """"releasedate":{"a":1}""", """"cast":[]""",
        )) {
            assertEquals(side, "Text", vod("""{"plot":"Text",$side}""").plot)
        }
    }

    @Test
    fun valuesAreReadFromTextOrList() {
        assertEquals("https://x/a.jpg", vod("""{"backdrop_path":"https://x/a.jpg"}""").first("backdrop_path"))
        assertEquals("https://x/b.jpg", vod("""{"backdrop_path":[null,"","https://x/b.jpg"]}""").first("backdrop_path"))
        assertNull(vod("""{"backdrop_path":[]}""").first("backdrop_path"))
        assertEquals("Krimi, Drama", vod("""{"genre":["Krimi","Drama"]}""").text("genre"))
        assertEquals("A", vod("""{"cast":"","actors":"A"}""").text("cast", "actors"))
    }

    @Test
    fun emptyInfoBlockIsNoError() {
        for (info in listOf("[]", "null", "{}", "\"\"")) assertNull(info, vod(info).plot)
    }

    @Test
    fun placeholdersAreNoPlot() {
        for (text in listOf("", "  ", "N/A", "null", "None", "-", "...", "Keine Beschreibung.", "No description available.")) assertNull(text, usablePlot(text))
        assertEquals("Na ja.", usablePlot(" Na ja. "))
    }

    @Test
    fun episodesSurviveEveryShape() {
        val episode = """{"id":"7","episode_num":1,"title":"Eins","container_extension":"mkv"}"""
        assertEquals(setOf("1"), series("""{"info":{"plot":"T"},"episodes":{"1":[$episode]}}""").episodes.keys)
        assertEquals(setOf("0", "1"), series("""{"info":[],"episodes":[[$episode],[$episode]]}""").episodes.keys)
        assertTrue(series("""{"info":{"plot":"T"},"episodes":[]}""").episodes.isEmpty())
        assertTrue(series("""{"info":{"plot":"T"},"seasons":"","episodes":null}""").episodes.isEmpty())
        assertEquals("T", series("""{"info":{"plot":"T","backdrop_path":"x"}}""").info.xtreamInfo().plot)
    }

    @Test
    fun qualityComesFromTheFileDetails() {
        assertEquals(
            "4K · HDR · HEVC · Dolby Digital Plus 5.1 · 15,2\u00A0Mbit/s",
            vod("""{"video":{"width":3840,"height":1608,"codec_name":"hevc","color_transfer":"smpte2084"},"audio":{"codec_name":"eac3","channels":6},"bitrate":15234}""").quality,
        )
        assertEquals("Full HD · AAC Stereo · 8\u00A0Mbit/s", vod("""{"video":{"width":"1920","height":"800","codec_name":"h264"},"audio":{"codec_name":"aac","channels":"2"},"bitrate":"8000"}""").quality)
        assertEquals("HD", vod("""{"video":{"width":1280,"height":536},"audio":[],"bitrate":0}""").quality)
        assertEquals("SD", vod("""{"video":{"width":720,"height":576}}""").quality)
    }

    @Test
    fun missingFileDetailsAreNoQuality() {
        for (info in listOf("{}", "[]", """{"video":[],"audio":[],"bitrate":0}""", """{"video":null}""", """{"video":"h264","bitrate":5000}""")) assertNull(info, vod(info).quality)
    }
}
