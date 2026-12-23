package tv.streamhub.core.sync

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.BufferedInputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.concurrent.thread

/** Gegen einen nachgebauten Server, der die Befehle so streng liest wie Redis: Anzahl, Länge in Bytes, Inhalt. */
class RedisClientTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val received = CopyOnWriteArrayList<List<String>>()
    private val server = ServerSocket(0, 1, InetAddress.getLoopbackAddress())
    private val worker = thread(isDaemon = true) {
        runCatching {
            server.accept().use { socket ->
                val input = BufferedInputStream(socket.getInputStream())
                fun line(): String = buildString {
                    while (true) {
                        val c = input.read()
                        if (c == -1) error("Ende")
                        if (c == '\r'.code) { check(input.read() == '\n'.code); return@buildString }
                        append(c.toChar())
                    }
                }
                while (true) {
                    val count = line().also { check(it[0] == '*') }.drop(1).toInt()
                    received += List(count) {
                        val length = line().also { check(it[0] == '$') }.drop(1).toInt()
                        val bytes = ByteArray(length)
                        var read = 0
                        while (read < length) read += input.read(bytes, read, length - read).also { check(it > 0) }
                        check(input.read() == '\r'.code && input.read() == '\n'.code)
                        String(bytes, Charsets.UTF_8)
                    }
                    socket.getOutputStream().write("+OK\r\n".toByteArray())
                }
            }
        }
    }

    @After
    fun stop() = server.close()

    private fun client() = RedisClient("127.0.0.1", server.localPort)

    @Test
    fun aLargeFileArrivesCompletely() {
        val text = buildString { repeat(120_000) { append("Sendung ").append(it).append(" – Größe €🎄\n") } }
        val file = folder.newFile().apply { writeText(text) }
        client().use { redis ->
            redis.set("programm", file)
            redis.set("stand", "danach geht es weiter")
        }
        worker.join(5_000)
        assertEquals(2, received.size)
        assertEquals(listOf("SET", "programm"), received[0].take(2))
        assertTrue("Inhalt gleich", received[0][2] == text)
        assertEquals(listOf("SET", "stand", "danach geht es weiter"), received[1])
    }

    @Test
    fun lengthsCountBytesNotCharacters() {
        client().use { redis ->
            redis.set("schlüssel", "Köln €", expireSeconds = 60)
            redis.hset("hash", linkedMapOf("ä" to "ö", "leer" to ""))
        }
        worker.join(5_000)
        assertEquals(listOf("SET", "schlüssel", "Köln €", "EX", "60"), received[0])
        assertEquals(listOf("HSET", "hash", "ä", "ö", "leer", ""), received[1])
    }
}
