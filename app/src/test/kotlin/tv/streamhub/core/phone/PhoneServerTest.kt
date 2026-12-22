package tv.streamhub.core.phone

import com.google.zxing.qrcode.decoder.Decoder
import java.net.Inet4Address
import java.net.InetAddress
import java.net.Socket
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PhoneServerTest {
    private class Echo(override var awaitingResult: Boolean = false) : PhonePages {
        val requests = mutableListOf<PhoneRequest>()
        override fun respond(request: PhoneRequest, base: String): PhoneResponse {
            synchronized(requests) { requests += request }
            if (request.path == "kaputt") error("Fehler")
            if (request.method == "POST") return PhoneResponse.redirect("$base/ergebnis")
            return PhoneResponse.page("Pfad=${request.path} Umlaut=ä")
        }
    }

    private val pages = Echo()
    private val server = PhoneServer.start(InetAddress.getLoopbackAddress(), pages)
    private val port = server.url.substringAfterLast(':').substringBefore('/').toInt()
    private val token = server.url.substringAfterLast('/')

    @After fun stop() = server.close()

    private fun send(raw: String): String = Socket(InetAddress.getLoopbackAddress(), port).use { socket ->
        socket.soTimeout = 3_000
        socket.getOutputStream().apply { write(raw.toByteArray()); flush() }
        socket.getInputStream().readBytes().toString(Charsets.UTF_8)
    }

    private fun get(path: String) = send("GET $path HTTP/1.1\r\nHost: x\r\n\r\n")

    private fun post(path: String, body: String, length: Int = body.toByteArray().size) =
        send("POST $path HTTP/1.1\r\nContent-Length: $length\r\n\r\n$body")

    @Test fun servesPagesOnlyWithTheKey() {
        assertTrue(get("/").startsWith("HTTP/1.1 404"))
        assertTrue(get("/favicon.ico").startsWith("HTTP/1.1 404"))
        assertTrue(get("/${token}x").startsWith("HTTP/1.1 404"))
        assertTrue(pages.requests.isEmpty())
        assertFalse("falscher Schlüssel zählt nicht als Besuch", server.contacted.value)

        val page = get("/$token")
        assertTrue(page, page.startsWith("HTTP/1.1 200 OK") && page.endsWith("Pfad= Umlaut=ä"))
        assertTrue(page, "Cache-Control: no-store" in page && "Referrer-Policy: no-referrer" in page)
        assertTrue(get("/$token/auswahl?x=1").endsWith("Pfad=auswahl Umlaut=ä"))
        assertTrue(server.contacted.value)
    }

    @Test fun readsFormsAndRedirects() {
        val answer = post("/$token/iptv", "adresse=http%3A%2F%2Fa%3A80&passwort=a%2Bb+c%26%C3%A4&leer=")
        assertTrue(answer, answer.startsWith("HTTP/1.1 303") && "Location: /$token/ergebnis" in answer)
        assertEquals(mapOf("adresse" to "http://a:80", "passwort" to "a+b c&ä", "leer" to ""), pages.requests.single().form)
    }

    @Test fun refusesBrokenRequests() {
        assertTrue(send("DELETE /$token HTTP/1.1\r\n\r\n").startsWith("HTTP/1.1 405"))
        assertTrue(send("Unsinn\r\n\r\n").startsWith("HTTP/1.1 400"))
        assertTrue(post("/$token", "a=%ZZ").startsWith("HTTP/1.1 400"))
        assertTrue(post("/$token", "", length = 999_999).startsWith("HTTP/1.1 413"))
        assertTrue(send("POST /$token HTTP/1.1\r\nContent-Length: -5\r\n\r\n").startsWith("HTTP/1.1 400"))
        assertTrue(get("/$token/kaputt").startsWith("HTTP/1.1 500"))
        assertTrue("danach geht es weiter", get("/$token").startsWith("HTTP/1.1 200"))
    }

    @Test fun largeUploadsNeedTheKeyAndAPageThatWantsThem() {
        val wide = object : PhonePages {
            override val maxBody = 200_000
            override fun respond(request: PhoneRequest, base: String) = PhoneResponse.page("n=${request.form["datei"]?.length}")
        }
        val body = "datei=" + "x".repeat(150_000)
        assertTrue(post("/$token", body.take(0), length = 150_000).startsWith("HTTP/1.1 413"))
        PhoneServer.start(InetAddress.getLoopbackAddress(), wide).use { other ->
            val otherPort = other.url.substringAfterLast(':').substringBefore('/').toInt()
            fun upload(path: String, text: String) = Socket(InetAddress.getLoopbackAddress(), otherPort).use { socket ->
                socket.soTimeout = 3_000
                socket.getOutputStream().apply {
                    write("POST $path HTTP/1.1\r\nContent-Length: ${body.length}\r\n\r\n$text".toByteArray())
                    flush()
                }
                socket.getInputStream().readBytes().toString(Charsets.UTF_8)
            }
            assertTrue(upload("/${other.url.substringAfterLast('/')}", body).endsWith("n=150000"))
            // Ohne Schlüssel wird schon am Kopf abgewiesen - der Rumpf käme gar nicht mehr an.
            assertTrue(upload("/falsch", "").startsWith("HTTP/1.1 413"))
        }
    }

    @Test fun idleConnectionsDoNotBlockTheNextOne() {
        val idle = List(3) { Socket(InetAddress.getLoopbackAddress(), port) }
        try {
            assertTrue(get("/$token").startsWith("HTTP/1.1 200"))
        } finally {
            idle.forEach { it.close() }
        }
    }

    @Test fun staysReachableOnlyWhileThePhoneWaits() {
        pages.awaitingResult = true
        server.finish()
        assertTrue(get("/$token/ergebnis").startsWith("HTTP/1.1 200"))
        pages.awaitingResult = false
        server.finish()
        assertTrue(runCatching { get("/$token") }.isFailure)
    }

    @Test fun everyServerHasItsOwnKey() {
        PhoneServer.start(InetAddress.getLoopbackAddress(), Echo()).use { other ->
            assertFalse(other.url.substringAfterLast('/') == token)
        }
    }

    private fun ip(text: String) = InetAddress.getByName(text) as Inet4Address

    @Test fun picksTheHomeNetworkAddress() {
        val lan = ip("192.168.1.5")
        val wifi = ip("192.168.1.6")
        assertEquals(lan, LanAddress.choose(listOf("wlan0" to wifi, "eth0" to lan)))
        assertEquals(wifi, LanAddress.choose(listOf("tun0" to ip("10.8.0.2"), "wlan0" to wifi)))
        assertNull(LanAddress.choose(listOf("wlan0" to ip("8.8.8.8"), "wg0" to ip("10.0.0.2"), "rmnet0" to ip("10.1.1.1"))))
        assertNull(LanAddress.choose(emptyList()))
    }

    @Test fun qrCodeReadsBackTheAddress() {
        val url = "http://192.168.100.123:45678/abcdefghjk"
        val code = QrCode.of(url)
        val fields = Array(code.size) { y -> BooleanArray(code.size) { x -> code.isDark(x, y) } }
        assertEquals(url, Decoder().decode(fields).text)
        assertTrue("grob genug für jede Kamera: ${code.size} Felder", code.size <= 33)
    }

    @Test fun escapesHtml() {
        assertEquals("&lt;b a=&quot;1&quot;&gt;&amp;&#39;", PhoneHtml.escape("<b a=\"1\">&'"))
    }
}
