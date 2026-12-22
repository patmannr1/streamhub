package tv.streamhub.core.player

import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import tv.streamhub.core.network.EmbyItemDto
import tv.streamhub.core.network.JellyfinSegmentsResponse

class IntroSpanTest {

    private val json = Json { ignoreUnknownKeys = true }

    private fun emby(chapters: String): IntroSpan? =
        IntroSpan.fromEmby(json.decodeFromString<EmbyItemDto>("""{"Id":"1","Name":"Folge","Chapters":$chapters}""").chapters.orEmpty())

    private fun jellyfin(items: String): IntroSpan? =
        IntroSpan.fromJellyfin(json.decodeFromString<JellyfinSegmentsResponse>("""{"Items":$items,"TotalRecordCount":1,"StartIndex":0}""").items)

    @Test
    fun `Emby - Vorspann zwischen gewoehnlichen Kapiteln`() {
        val span = emby(
            """[
              {"StartPositionTicks":0,"Name":"Kapitel 1","MarkerType":"Chapter","ChapterIndex":0},
              {"StartPositionTicks":620000000,"Name":"IntroStart","MarkerType":"IntroStart","ChapterIndex":1},
              {"StartPositionTicks":1520000000,"Name":"IntroEnd","MarkerType":"IntroEnd","ChapterIndex":2},
              {"StartPositionTicks":24000000000,"Name":"CreditsStart","MarkerType":"CreditsStart","ChapterIndex":3}
            ]""",
        )
        assertEquals(IntroSpan(62_000, 152_000), span)
    }

    @Test
    fun `Emby - ohne vollstaendige Marken kein Vorspann`() {
        assertNull(emby("[]"))
        assertNull(emby("null"))
        assertNull(emby("""[{"StartPositionTicks":0,"Name":"Kapitel 1"}]"""))
        assertNull(emby("""[{"StartPositionTicks":620000000,"MarkerType":"IntroStart"}]"""))
        // Ende vor Anfang: unbrauchbar.
        assertNull(emby("""[{"StartPositionTicks":620000000,"MarkerType":"IntroStart"},{"StartPositionTicks":10000000,"MarkerType":"IntroEnd"}]"""))
    }

    @Test
    fun `Jellyfin - nur der Vorspann zaehlt`() {
        val span = jellyfin(
            """[
              {"Id":"a","ItemId":"1","Type":"Outro","StartTicks":24000000000,"EndTicks":24900000000},
              {"Id":"b","ItemId":"1","Type":"Intro","StartTicks":0,"EndTicks":450000000}
            ]""",
        )
        assertEquals(IntroSpan(0, 45_000), span)
        assertNull(jellyfin("""[{"Type":"Recap","StartTicks":0,"EndTicks":450000000}]"""))
    }

    @Test
    fun `wenige Sekunden sind eine Fehlerkennung`() {
        assertNull(jellyfin("""[{"Type":"Intro","StartTicks":0,"EndTicks":30000000}]"""))
    }

    @Test
    fun `der Knopf steht erst von selbst da, danach nur mit der Einblendung`() {
        val span = IntroSpan(60_000, 150_000)
        assertFalse(span.offeredAt(59_999, overlayVisible = true))
        assertTrue(span.offeredAt(60_000, overlayVisible = false))
        assertTrue(span.offeredAt(69_999, overlayVisible = false))
        assertFalse(span.offeredAt(70_000, overlayVisible = false))
        assertTrue(span.offeredAt(100_000, overlayVisible = true))
        assertFalse(span.offeredAt(149_000, overlayVisible = true))
        assertFalse(span.offeredAt(200_000, overlayVisible = true))
    }
}
