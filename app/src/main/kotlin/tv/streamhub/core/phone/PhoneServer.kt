package tv.streamhub.core.phone

import java.io.ByteArrayOutputStream
import java.io.Closeable
import java.io.IOException
import java.io.InputStream
import java.net.Inet4Address
import java.net.InetAddress
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.net.URLDecoder
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.concurrent.SynchronousQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** Anfrage vom Handy. [path] ohne Schlüssel und ohne führenden Schrägstrich ("" = Startseite). */
class PhoneRequest(val method: String, val path: String, val form: Map<String, String> = emptyMap())

class PhoneResponse(
    val status: Int,
    val body: String,
    val contentType: String = "text/html; charset=utf-8",
    val headers: Map<String, String> = emptyMap(),
) {
    companion object {
        fun page(html: String) = PhoneResponse(200, html)

        /** Nach einem Formular: das Neuladen der Ergebnisseite soll es nicht noch einmal abschicken. */
        fun redirect(to: String) = PhoneResponse(303, "", headers = mapOf("Location" to to))

        fun notFound() = PhoneResponse(404, PhoneHtml.message("Seite nicht gefunden", "Scanne den Code am Fernseher noch einmal."))
    }
}

/** Was der [PhoneServer] ausliefert. Wird von mehreren Threads gerufen. */
interface PhonePages {
    /** Das Handy wartet noch auf eine Antwort - der Server bleibt dafür nach dem Schließen kurz erreichbar. */
    val awaitingResult: Boolean get() = false

    /** So viel darf eine Anfrage höchstens mitbringen. Für Formulare reicht der Standard bei weitem. */
    val maxBody: Int get() = 16 * 1024

    /** Ein neuer Server geht auf: ein altes, abgeschlossenes Ergebnis nicht noch einmal zeigen. */
    fun onOpen() {}

    /** [base] = Pfad der Startseite, Verweise beginnen damit ("[base]/weiter"). */
    fun respond(request: PhoneRequest, base: String): PhoneResponse
}

/**
 * Kleiner Webserver fürs Handy: der Fernseher zeigt einen QR-Code, das Handy öffnet die Seite im
 * Heimnetz. Läuft nur, solange der Bildschirm mit dem Code offen ist (siehe rememberPhoneLink).
 *
 * Schutz: hört nur auf die Adresse im Heimnetz, zufälliger Port, und jede Adresse enthält einen
 * zufälligen Schlüssel, der nur im QR-Code steht - ohne ihn gibt es nichts als "nicht gefunden".
 * Eingaben kommen im Rumpf der Anfrage, nie in der Adresse, und werden nirgends protokolliert. Die
 * Übertragung im eigenen WLAN ist unverschlüsselt (ein Zertifikat für eine Heimnetz-Adresse gibt es
 * nicht) - wie bei den meisten Anbietern und Medienservern im Heimnetz ohnehin.
 */
class PhoneServer private constructor(
    private val socket: ServerSocket,
    private val token: String,
    private val pages: PhonePages,
) : Closeable {

    val url: String = "http://${socket.inetAddress.hostAddress}:${socket.localPort}/$token"

    private val _contacted = MutableStateFlow(false)

    /** true, sobald ein Handy die Seite geöffnet hat. */
    val contacted: StateFlow<Boolean> = _contacted

    private val workers = ThreadPoolExecutor(0, MAX_CLIENTS, 10, TimeUnit.SECONDS, SynchronousQueue()) { task ->
        Thread(task, "StreamHub-Handy").apply { isDaemon = true }
    }

    private fun accept() {
        while (!socket.isClosed) {
            val client = try {
                socket.accept()
            } catch (e: IOException) {
                if (socket.isClosed) break
                Thread.sleep(ACCEPT_RETRY_MS)
                continue
            }
            // Alle Plätze belegt: abweisen statt anstellen, das Handy versucht es von selbst noch einmal.
            runCatching { workers.execute { serve(client) } }.onFailure { runCatching { client.close() } }
        }
    }

    private fun serve(client: Socket) {
        try {
            client.use {
                it.soTimeout = READ_TIMEOUT_MS
                val response = try {
                    // null: Verbindung auf Vorrat ohne Anfrage - Handybrowser öffnen gern zwei davon.
                    answer(read(it.getInputStream().buffered()) ?: return)
                } catch (e: BadRequest) {
                    PhoneResponse(e.status, PhoneHtml.message("Das hat nicht geklappt", "Die Anfrage war unvollständig oder zu groß."))
                }
                write(it, response)
            }
        } catch (_: IOException) {
            // Handy weg oder Zeit abgelaufen - nichts zu tun.
        }
    }

    private class BadRequest(val status: Int) : Exception()
    private class RawRequest(val method: String, val target: String, val body: String)

    private fun read(input: InputStream): RawRequest? {
        val head = ByteArrayOutputStream()
        var matched = 0
        while (matched < HEAD_END.size) {
            val byte = input.read()
            if (byte < 0) return null
            head.write(byte)
            if (head.size() > MAX_HEAD) throw BadRequest(431)
            matched = when (byte) {
                HEAD_END[matched] -> matched + 1
                HEAD_END[0] -> 1
                else -> 0
            }
        }
        val lines = head.toString("ISO-8859-1").split("\r\n")
        val (method, target) = lines.first().split(' ').takeIf { it.size == 3 } ?: throw BadRequest(400)
        val length = lines.drop(1)
            .firstOrNull { it.startsWith("content-length:", ignoreCase = true) }
            ?.substringAfter(':')?.trim()
            ?.let { it.toIntOrNull()?.takeIf { n -> n >= 0 } ?: throw BadRequest(400) } ?: 0
        // Platz für den Rumpf gibt es nur mit gültigem Schlüssel.
        if (length > (if (hasKey(target)) pages.maxBody else 0)) throw BadRequest(413)
        val body = ByteArray(length)
        var read = 0
        while (read < length) {
            val count = input.read(body, read, length - read)
            if (count < 0) throw BadRequest(400)
            read += count
        }
        return RawRequest(method, target, body.toString(Charsets.UTF_8))
    }

    private fun pathOf(target: String): String = target.substringBefore('?').trim('/')

    /** Gleich lange vergleichen, egal wo der erste Unterschied liegt. */
    private fun hasKey(target: String): Boolean =
        MessageDigest.isEqual(pathOf(target).substringBefore('/').toByteArray(), token.toByteArray())

    private fun answer(raw: RawRequest): PhoneResponse {
        val path = pathOf(raw.target)
        if (!hasKey(raw.target)) return PhoneResponse.notFound()
        if (raw.method != "GET" && raw.method != "POST") throw BadRequest(405)
        _contacted.value = true
        val form = if (raw.method == "POST") parseForm(raw.body) else emptyMap()
        return try {
            pages.respond(PhoneRequest(raw.method, path.substringAfter('/', ""), form), "/$token")
        } catch (e: RuntimeException) {
            PhoneResponse(500, PhoneHtml.message("Das hat nicht geklappt", "Bitte lade die Seite neu."))
        }
    }

    private fun parseForm(body: String): Map<String, String> = try {
        body.split('&').filter { it.isNotEmpty() }.associate { pair ->
            URLDecoder.decode(pair.substringBefore('='), "UTF-8") to URLDecoder.decode(pair.substringAfter('=', ""), "UTF-8")
        }
    } catch (e: IllegalArgumentException) {
        throw BadRequest(400)
    }

    private fun write(client: Socket, response: PhoneResponse) {
        val body = response.body.toByteArray()
        val head = buildString {
            append("HTTP/1.1 ${response.status} ${REASONS[response.status] ?: "Status"}\r\n")
            append("Content-Type: ${response.contentType}\r\n")
            append("Content-Length: ${body.size}\r\n")
            append("Connection: close\r\n")
            append("Cache-Control: no-store\r\n")
            append("X-Content-Type-Options: nosniff\r\n")
            append("Referrer-Policy: no-referrer\r\n")
            append("Content-Security-Policy: $CONTENT_POLICY\r\n")
            response.headers.forEach { (name, value) -> append("$name: $value\r\n") }
            append("\r\n")
        }
        client.getOutputStream().run {
            write(head.toByteArray(Charsets.ISO_8859_1))
            write(body)
            flush()
        }
    }

    /**
     * Schließen, sobald der Bildschirm zugeht - außer das Handy wartet noch auf sein Ergebnis: nach
     * einer geglückten Anmeldung wechselt der Fernseher sofort, das Handy fragt aber erst gleich nach.
     */
    fun finish() {
        if (!pages.awaitingResult) return close()
        thread(isDaemon = true, name = "StreamHub-Handy-Ende") {
            Thread.sleep(LINGER_MS)
            close()
        }
    }

    override fun close() {
        runCatching { socket.close() }
        workers.shutdown()
    }

    companion object {
        private const val MAX_CLIENTS = 8
        private const val READ_TIMEOUT_MS = 5_000
        private const val ACCEPT_RETRY_MS = 200L
        private const val LINGER_MS = 20_000L
        private const val MAX_HEAD = 16 * 1024
        private const val TOKEN_LENGTH = 10
        /** Ohne leicht verwechselbare Zeichen - zur Not tippt man die Adresse ab. */
        private const val TOKEN_CHARS = "abcdefghjkmnpqrstuvwxyz23456789"
        private val HEAD_END = intArrayOf('\r'.code, '\n'.code, '\r'.code, '\n'.code)
        private val REASONS = mapOf(
            200 to "OK", 303 to "See Other", 400 to "Bad Request", 404 to "Not Found", 405 to "Method Not Allowed",
            413 to "Content Too Large", 431 to "Request Header Fields Too Large", 500 to "Internal Server Error",
        )
        /** Nur das, was in der Seite selbst steht - nichts aus dem Internet nachladen. */
        private const val CONTENT_POLICY = "default-src 'none'; style-src 'unsafe-inline'; script-src 'unsafe-inline'; " +
            "form-action 'self'; base-uri 'none'; frame-ancestors 'none'"

        /** Startet auf einem freien Port von [address]. Nicht auf dem Hauptthread rufen. */
        fun start(address: InetAddress, pages: PhonePages): PhoneServer {
            val random = SecureRandom()
            val token = String(CharArray(TOKEN_LENGTH) { TOKEN_CHARS[random.nextInt(TOKEN_CHARS.length)] })
            pages.onOpen()
            val server = PhoneServer(ServerSocket(0, 16, address), token, pages)
            thread(isDaemon = true, name = "StreamHub-Handy-Annahme") { server.accept() }
            return server
        }
    }
}

/** Die Adresse, unter der ein Handy im selben Heimnetz dieses Gerät erreicht. */
object LanAddress {
    /** VPN, Mobilfunk, Wi-Fi Direct & Co.: dort kommt das Handy nicht an. */
    private val UNREACHABLE = listOf("tun", "tap", "ppp", "wg", "p2p", "rmnet", "ccmni", "dummy", "docker", "br-", "veth")

    fun find(): Inet4Address? {
        val interfaces = runCatching { NetworkInterface.getNetworkInterfaces()?.toList() }.getOrNull().orEmpty()
        return choose(
            interfaces
                .filter { nic -> runCatching { nic.isUp && !nic.isLoopback }.getOrDefault(false) }
                .flatMap { nic -> nic.inetAddresses.toList().filterIsInstance<Inet4Address>().map { nic.name to it } },
        )
    }

    /** Kabel vor WLAN vor allem anderen; nur private Adressen (10.x, 172.16-31.x, 192.168.x). */
    internal fun choose(candidates: List<Pair<String, Inet4Address>>): Inet4Address? = candidates
        .filter { (name, address) -> address.isSiteLocalAddress && UNREACHABLE.none { name.startsWith(it) } }
        .minByOrNull { (name, _) -> if (name.startsWith("eth")) 0 else if (name.startsWith("wlan")) 1 else 2 }
        ?.second
}
