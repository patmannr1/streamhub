package tv.streamhub.core.network

import kotlinx.coroutines.runBlocking
import okhttp3.ResponseBody
import okhttp3.ResponseBody.Companion.asResponseBody
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import okio.ForwardingSource
import okio.buffer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class JsonListTest {
    private fun read(body: ResponseBody): List<Pair<Int, String?>> = runBlocking {
        body.mapJsonList(XtreamVodStreamDto.serializer()) { dto -> dto.categoryId?.let { dto.streamId to dto.rating } }
    }

    @Test
    fun readsWhatPanelsSend() {
        val answer = """
            [ {"stream_id":7,"name":"Größe €","category_id":"9","rating":"7.1","added":"1699999999","extra":{"a":[1,2]}},
              {"stream_id":"8","name":null,"category_id":4,"rating":6.5,"added":1699999999},
              {"stream_id":9,"name":"ohne Kategorie","category_id":null} ]
        """
        assertEquals(listOf(7 to "7.1", 8 to "6.5"), read(answer.toResponseBody()))
    }

    @Test
    fun emptyListAndByteOrderMark() {
        assertEquals(emptyList<Any>(), read("[]".toResponseBody()))
        val marked = Buffer().writeByte(0xEF).writeByte(0xBB).writeByte(0xBF).writeUtf8("""[{"stream_id":1,"category_id":"2"}]""")
        assertEquals(listOf(1 to null), read(marked.readByteString().toResponseBody()))
    }

    /** Abgebrochene oder falsche Antworten dürfen den alten Katalog nicht ersetzen - also Fehler statt halber Liste. */
    @Test
    fun brokenAnswersFail() {
        listOf(
            """[{"stream_id":1,"category_id":"2"},{"stream_id":2,"cat""",
            """[{"stream_id":1,"category_id":"2"}""",
            """{"user_info":{"auth":0}}""",
            "<html>Wartung</html>",
            "",
        ).forEach { answer -> assertTrue(answer, runCatching { read(answer.toResponseBody()) }.isFailure) }
    }

    @Test
    fun bodyIsClosedAfterReading() {
        var closed = false
        val source = object : ForwardingSource(Buffer().writeUtf8("[]")) {
            override fun close() {
                closed = true
                super.close()
            }
        }
        read(source.buffer().asResponseBody())
        assertTrue(closed)
    }

    @Test
    fun sameTextsAreKeptOnce() {
        val texts = SharedTexts()
        val first = String(charArrayOf('m', 'k', 'v'))
        texts.of(first)
        assertSame(first, texts.of(String(charArrayOf('m', 'k', 'v'))))
    }
}
