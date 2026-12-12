package tv.streamhub.core.network

import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class JellyfinCompatTest {

    private fun send(base: String, request: Request): Request {
        var seen: Request? = null
        val client = OkHttpClient.Builder()
            .addInterceptor(JellyfinCompat(base.toHttpUrl(), "MediaBrowser Client=\"T\""))
            .addInterceptor { chain ->
                seen = chain.request()
                Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                    .body("".toResponseBody()).build()
            }
            .build()
        client.newCall(request).execute().close()
        return seen!!
    }

    @Test
    fun entferntEmbyPfadUndSetztAuthorization() {
        val out = send(
            "http://nas:8096/",
            Request.Builder().url("http://nas:8096/emby/Users/u1/Views").header("X-Emby-Token", "abc").build(),
        )
        assertEquals("/Users/u1/Views", out.url.encodedPath)
        assertNull(out.header("X-Emby-Token"))
        assertEquals("MediaBrowser Client=\"T\", Token=\"abc\"", out.header("Authorization"))
    }

    @Test
    fun beachtetBasisPfad() {
        val out = send(
            "http://nas/jellyfin/",
            Request.Builder().url("http://nas/jellyfin/emby/Users/AuthenticateByName")
                .header("X-Emby-Authorization", "MediaBrowser Client=\"X\"").build(),
        )
        assertEquals("/jellyfin/Users/AuthenticateByName", out.url.encodedPath)
        assertEquals("MediaBrowser Client=\"X\"", out.header("Authorization"))
    }
}
