package tv.streamhub.core.sync

import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.Closeable
import java.io.File
import java.io.IOException
import java.net.InetSocketAddress
import java.net.Socket

/**
 * Winziger Redis-Client, der genau das kann, was Geräteabgleich, Selbst-Update und Sprachsteuerung
 * brauchen: HGETALL, HSET, GET, SET und LPOP.
 *
 * Bewusst ohne Bibliothek: das Redis-Protokoll (RESP2) ist ein paar Zeilen groß, und eine weitere
 * Abhängigkeit wiegt auf einem Fire TV Stick mit 1,3 GB RAM mehr, als sie hier einbringen würde.
 * Der Client ist NICHT threadsicher - pro Abgleich wird einer geöffnet und wieder geschlossen.
 */
class RedisClient(host: String, port: Int, timeoutMs: Int = TIMEOUT_MS) : Closeable {

    private val socket = Socket().apply {
        tcpNoDelay = true
        soTimeout = timeoutMs
        connect(InetSocketAddress(host, port), timeoutMs)
    }
    private val input = BufferedInputStream(socket.getInputStream())
    private val output = BufferedOutputStream(socket.getOutputStream())

    /** Alle Felder eines Hashes; leere Map, wenn es den Schlüssel (noch) nicht gibt. */
    fun hgetAll(key: String): Map<String, String> {
        send("HGETALL", key)
        val reply = readReply() as? List<*> ?: return emptyMap()
        val result = LinkedHashMap<String, String>(reply.size / 2)
        var i = 0
        while (i + 1 < reply.size) {
            val field = reply[i] as? String
            val value = reply[i + 1] as? String
            if (field != null && value != null) result[field] = value
            i += 2
        }
        return result
    }

    /** Zähler in einem Hash erhöhen (Empfangsmessung). */
    fun hincrBy(key: String, field: String, by: Long) {
        send("HINCRBY", key, field, by.toString())
        readReply()
    }

    /** Ablaufzeit eines Schlüssels setzen. */
    fun expire(key: String, seconds: Int) {
        send("EXPIRE", key, seconds.toString())
        readReply()
    }

    /** Schlüssel nach Muster (KEYS) - nur für kleine Mengen wie die Gerätestatus. */
    fun keys(pattern: String): List<String> {
        send("KEYS", pattern)
        return (readReply() as? List<*>)?.filterIsInstance<String>().orEmpty()
    }

    /** Ein Wert als Rohbytes (die App-Datei des Selbst-Updates); null = Schlüssel fehlt. */
    fun getBytes(key: String): ByteArray? {
        send("GET", key)
        val line = readLine()
        if (line.isEmpty()) throw IOException("Leere Antwort von Redis")
        val body = line.substring(1)
        return when (line[0]) {
            '$' -> {
                val length = body.toIntOrNull() ?: throw IOException("Ungültige Längenangabe: $body")
                if (length < 0) null else readBulkBytes(length)
            }
            '-' -> throw IOException("Redis meldet: $body")
            else -> throw IOException("Unerwartete Antwort: $line")
        }
    }

    fun get(key: String): String? = getBytes(key)?.toString(Charsets.UTF_8)

    /** Setzt mehrere Felder in einem Rutsch; bei leerer Map passiert nichts. */
    fun hset(key: String, values: Map<String, String>) {
        if (values.isEmpty()) return
        // In Blöcken, damit ein großer Erstabgleich nicht in einem riesigen Befehl landet.
        values.entries.chunked(HSET_CHUNK).forEach { chunk ->
            val args = ArrayList<String>(chunk.size * 2 + 2)
            args += "HSET"
            args += key
            chunk.forEach { (field, value) ->
                args += field
                args += value
            }
            send(*args.toTypedArray())
            readReply()
        }
    }

    /** [expireSeconds] = null: der Wert bleibt, bis er überschrieben wird. */
    fun set(key: String, value: String, expireSeconds: Int? = null) {
        if (expireSeconds != null) send("SET", key, value, "EX", expireSeconds.toString()) else send("SET", key, value)
        readReply()
    }

    /** Wie oben, nur kommt der Wert aus einer Datei - er geht stückweise hinaus und liegt nie ganz im Speicher. */
    fun set(key: String, value: File) {
        val length = value.length()
        writeHeader('*', 3)
        writeArgument("SET")
        writeArgument(key)
        writeHeader('$', length)
        val sent = value.inputStream().use { it.copyTo(output) }
        // Der Server wartet auf genau so viele Bytes wie angekündigt.
        if (sent != length) throw IOException("Datei änderte sich beim Senden ($sent statt $length Bytes)")
        output.write(LINE_END)
        output.flush()
        readReply()
    }

    /** Element hinten an eine Liste hängen (legt sie bei Bedarf an). */
    fun rpush(key: String, value: String) {
        send("RPUSH", key, value)
        readReply()
    }

    /** Elemente [start] bis [stop] einer Liste; leer, wenn es sie nicht gibt. */
    fun lrange(key: String, start: Int, stop: Int): List<String> {
        send("LRANGE", key, start.toString(), stop.toString())
        return (readReply() as? List<*>)?.filterIsInstance<String>().orEmpty()
    }

    /** Element vorn in eine Liste stellen (legt sie bei Bedarf an). */
    fun lpush(key: String, value: String) {
        send("LPUSH", key, value)
        readReply()
    }

    /** Liste auf die Einträge [start] bis [stop] kürzen. */
    fun ltrim(key: String, start: Int, stop: Int) {
        send("LTRIM", key, start.toString(), stop.toString())
        readReply()
    }

    /** Vorderstes Element einer Liste entnehmen; null = Liste leer oder nicht vorhanden. */
    fun lpop(key: String): String? {
        send("LPOP", key)
        return readReply() as? String
    }

    override fun close() {
        runCatching { socket.close() }
    }

    private fun send(vararg args: String) {
        writeHeader('*', args.size.toLong())
        args.forEach(::writeArgument)
        output.flush()
    }

    private fun writeArgument(value: String) {
        // Längenangabe in BYTES, nicht in Zeichen - Umlaute in Titeln zählen doppelt.
        val bytes = value.toByteArray(Charsets.UTF_8)
        writeHeader('$', bytes.size.toLong())
        output.write(bytes)
        output.write(LINE_END)
    }

    private fun writeHeader(type: Char, count: Long) {
        output.write("$type$count".toByteArray(Charsets.US_ASCII))
        output.write(LINE_END)
    }

    private fun readReply(): Any? {
        val line = readLine()
        if (line.isEmpty()) throw IOException("Leere Antwort von Redis")
        val body = line.substring(1)
        return when (line[0]) {
            '+' -> body
            '-' -> throw IOException("Redis meldet: $body")
            ':' -> body.toLongOrNull()
            '$' -> {
                val length = body.toIntOrNull() ?: throw IOException("Ungültige Längenangabe: $body")
                if (length < 0) null else readBulk(length)
            }
            '*' -> {
                val count = body.toIntOrNull() ?: throw IOException("Ungültige Listenlänge: $body")
                if (count < 0) null else List(count) { readReply() }
            }
            else -> throw IOException("Unerwartete Antwort: $line")
        }
    }

    /** Nur für Präfixzeilen (Typ + Länge) - die sind reines ASCII. Inhalte kommen über [readBulk]. */
    private fun readLine(): String {
        val line = StringBuilder()
        while (true) {
            val b = input.read()
            if (b == -1) throw IOException("Verbindung von Redis beendet")
            if (b == CR) {
                if (input.read() != LF) throw IOException("Ungültiges Zeilenende")
                return line.toString()
            }
            line.append(b.toChar())
        }
    }

    private fun readBulk(length: Int): String = String(readBulkBytes(length), Charsets.UTF_8)

    private fun readBulkBytes(length: Int): ByteArray {
        val bytes = ByteArray(length)
        var read = 0
        while (read < length) {
            val chunk = input.read(bytes, read, length - read)
            if (chunk == -1) throw IOException("Verbindung von Redis beendet")
            read += chunk
        }
        input.read()
        input.read()
        return bytes
    }

    companion object {
        private const val CR = '\r'.code
        private const val LF = '\n'.code
        private val LINE_END = byteArrayOf(CR.toByte(), LF.toByte())
        private const val HSET_CHUNK = 100
        const val TIMEOUT_MS = 4000
        const val DEFAULT_PORT = 6379

        /** "192.168.1.10:6379" oder nur "192.168.1.10" - Port ist optional. Leer = kein Server. */
        fun parseAddress(address: String): Pair<String, Int>? {
            val trimmed = address.trim()
            if (trimmed.isEmpty()) return null
            val host = trimmed.substringBefore(':').trim()
            if (host.isEmpty()) return null
            val port = trimmed.substringAfter(':', "").trim().let {
                if (it.isEmpty()) DEFAULT_PORT else it.toIntOrNull() ?: return null
            }
            return host to port
        }
    }
}
