package tv.streamhub.core.player

import java.io.IOException
import java.io.InterruptedIOException
import java.net.SocketTimeoutException
import java.net.URI
import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Prüft [LiveFeed] gegen einen nachgebauten Anbieter mit gestellter Uhr. Die Störungen sind die, die am 20.12.2026 auf
 * Shield und Fire TV mitgelesen wurden: 1-s-Stücke, verspätete Stücke, übersprungene Nummern, neue Zählung, hängende
 * Abrufe.
 */
class LiveFeedTest {

    private val entry = "http://anbieter.example/live/a/b/1.m3u8"
    private var clock = 1_000_000L
    private val stats = LiveFeedStats()
    private val log = mutableListOf<String>()
    private val requests = mutableListOf<Pair<Long, String>>()

    /** Ein Stück, das ab [from] in der Liste steht (bis das nächste kommt). */
    private class Shown(val from: Long, val number: Long, val seconds: Double, val content: Int)

    /** Streamserver mit Fahrplan; [delay] = Antwortzeit eines Abrufs in ms. */
    private inner class Server(val name: String, val plan: List<Shown>, val delay: (Long) -> Long = { 200 }) {
        fun list(at: Long): String {
            val piece = plan.last { it.from <= at }
            return "#EXTM3U\n#EXT-X-VERSION:3\n#EXT-X-TARGETDURATION:10\n#EXT-X-MEDIA-SEQUENCE:${piece.number}\n" +
                "#EXTINF:${piece.seconds},\n/hls/$name/${piece.content}.ts\n"
        }
    }

    private fun resolve(base: String, reference: String) = URI(base).resolve(reference).toString()

    private fun plan(count: Int, seconds: Double, firstNumber: Long = 100, firstContent: Int = 0, from: Long = clock - 1) =
        List(count) { Shown(from + (it * seconds * 1000).toLong(), firstNumber + it, seconds, firstContent + it) }

    /** Hauptadresse verweist auf [route] zum jeweiligen Zeitpunkt. */
    private fun feed(servers: List<Server>, route: (Long) -> Server = { servers.first() }) = LiveFeed(
        entry = entry,
        stats = stats,
        fetch = { address, quick ->
            requests += clock to address
            val server = if (address == entry) route(clock) else servers.first { it.name in address }
            val delay = server.delay(clock)
            if (quick && delay > 4_000) {
                clock += 4_000
                throw SocketTimeoutException("timeout")
            }
            val text = server.list(clock)
            clock += delay
            FetchedList(text, "http://${server.name}.example/play/${server.name}.m3u8")
        },
        now = { clock },
        sleep = { clock += it },
        resolve = ::resolve,
        log = { log += it },
    )

    private class Entry(val number: Long, val uri: String, val seconds: Double, val epoch: Long)

    /** Liest die Liste so, wie der Player es tut. */
    private fun read(text: String): List<Entry> {
        assertTrue(text, text.startsWith("#EXTM3U\n"))
        var number = -1L
        var epoch = -1L
        var seconds = 0.0
        val result = mutableListOf<Entry>()
        text.lines().forEach { line ->
            when {
                line.startsWith("#EXT-X-MEDIA-SEQUENCE:") -> number = line.substringAfter(':').toLong()
                line.startsWith("#EXT-X-DISCONTINUITY-SEQUENCE:") -> epoch = line.substringAfter(':').toLong()
                line == "#EXT-X-DISCONTINUITY" -> epoch++
                line.startsWith("#EXTINF:") -> seconds = line.substringAfter(':').substringBefore(',').toDouble()
                line.isNotEmpty() && !line.startsWith("#") -> result += Entry(number + result.size, line, seconds, epoch)
            }
        }
        return result
    }

    private class Result(
        val contents: List<Int>, val epochs: List<Long>, val stalls: Int, val stallMs: Long, val errors: List<String>,
    )

    /**
     * Ein Player im Kleinen, mit den Regeln von Media3: lädt Stück für Stück nach der Nummer der Liste; fehlt die
     * nächste schon wieder, ist das der Abbruch "BehindLiveWindow"; bleibt die Liste 28 s unverändert, "PlaylistStuck".
     * Spielt ab 0,5 s Vorrat, nach einem Hänger erst ab 8 s und der Extrapause aus [ResumeDelay].
     */
    private fun play(feed: LiveFeed, untilMs: Long): Result {
        val contents = mutableListOf<Int>()
        val epochs = mutableListOf<Long>()
        val errors = mutableListOf<String>()
        var bufferMs = 0L
        var playing = false
        var started = false
        var stalls = 0
        var stallMs = 0L
        var last = clock
        val delay = ResumeDelay()
        fun pass() {
            while (last < clock) {
                val step = minOf(50L, clock - last)
                last += step
                if (playing) {
                    bufferMs -= step
                    if (bufferMs <= 0) {
                        bufferMs = 0
                        playing = false
                        stalls++
                        delay.mayResume(false, 0, last)
                    }
                } else {
                    if (started) stallMs += step
                    playing = if (started) delay.mayResume(bufferMs >= 8_000, bufferMs - 8_000, last) else bufferMs >= 500
                    started = started || playing
                }
            }
        }
        var next = -1L
        var known = emptyList<Entry>()
        var changedAt = clock
        var text = feed.start()
        while (clock < untilMs) {
            pass()
            val entries = read(text)
            if (known.isNotEmpty()) {
                // Die Nummern dürfen nie zurückspringen, und bekannte Stücke behalten Nummer, Inhalt und Abschnitt.
                assertTrue(entries.first().number >= known.first().number)
                assertTrue(entries.last().number >= known.last().number)
                entries.forEach { new ->
                    known.firstOrNull { it.number == new.number }?.let {
                        assertEquals(it.uri, new.uri)
                        assertEquals(it.epoch, new.epoch)
                    }
                }
            }
            if (known.isEmpty() || entries.last().number > known.last().number) changedAt = clock
            if (clock - changedAt > 28_000) {
                errors += "PlaylistStuck"
                break
            }
            known = entries
            if (next < 0) next = entries.first().number
            if (next < entries.first().number) {
                errors += "BehindLiveWindow"
                next = entries.last().number
            }
            entries.filter { it.number >= next }.forEach {
                contents += it.uri.substringAfterLast('/').removeSuffix(".ts").toInt()
                epochs += it.epoch
                bufferMs += (it.seconds * 1000).toLong()
                next = it.number + 1
            }
            text = feed.next()
        }
        pass()
        return Result(contents, epochs, stalls, stallMs, errors)
    }

    @Test
    fun steadyProviderPlaysThroughWithoutLosingAnything() {
        val server = Server("s1", plan(70, 9.6))
        val end = clock + 600_000
        val result = play(feed(listOf(server)), end)

        assertEquals((0 until result.contents.size).toList(), result.contents)
        assertTrue(result.contents.size >= 62)
        assertEquals(emptyList<String>(), result.errors)
        assertEquals(setOf(0L), result.epochs.toSet())
        assertEquals(0, stats.missed.get())
        // Schonend fragen: nicht mehr als das Dispatcharr-Skript (nach halber Dauer, dann alle 1,5 s).
        assertTrue("${requests.size} Abrufe", requests.size in 120..330)
        assertTrue("nur der erste Abruf geht an die Hauptadresse", requests.drop(1).none { it.second == entry })
    }

    @Test
    fun oneSecondPiecesAreAllCollected() {
        // Shield, DAZN 2: Liste mit nur einem 1-s-Stück. Bisher 15 Neuverbindungen in sechs Minuten.
        val server = Server("s1", plan(400, 1.0), delay = { 230 })
        val result = play(feed(listOf(server)), clock + 360_000)

        assertEquals(emptyList<String>(), result.errors)
        assertEquals(0, stats.missed.get())
        assertEquals((0 until result.contents.size).toList(), result.contents)
        assertTrue("${result.stalls} Aussetzer", result.stalls <= 1)
    }

    @Test
    fun oneSecondPiecesSurviveSlowAnswers() {
        val random = Random(7)
        val server = Server("s1", plan(400, 1.0), delay = { if (random.nextInt(12) == 0) 2_000 else 230 })
        val result = play(feed(listOf(server)), clock + 360_000)

        // Was in der langsamen Antwort verstreicht, ist weg - aber ohne Abbruch.
        assertEquals(emptyList<String>(), result.errors)
        assertEquals(result.contents.sorted().distinct(), result.contents)
        assertTrue(stats.missed.get() > 0)
        assertTrue("${result.contents.size} Stücke", result.contents.size > 250)
    }

    @Test
    fun skippedNumberBecomesAJumpInsteadOfAReconnect() {
        // Fire TV, KiKA: die Nummer springt um zwei - bisher BehindLiveWindow und neue Verbindung.
        val shown = plan(40, 9.6).filterNot { it.number == 110L }
        val result = play(feed(listOf(Server("s1", shown))), clock + 300_000)

        assertEquals(emptyList<String>(), result.errors)
        assertEquals(1, stats.missed.get())
        assertFalse(10 in result.contents)
        assertTrue(listOf(8, 9, 11, 12).all { it in result.contents })
        val at = result.contents.indexOf(11)
        assertEquals("Bruchstelle markiert", result.epochs[at - 1] + 1, result.epochs[at])
        assertTrue(log.toString(), log.any { it.startsWith("1 Stück beim Anbieter verpasst") })
    }

    @Test
    fun latePieceKeepsTheConnection() {
        // 22 s nichts Neues (bisher nach 17,5 s PlaylistStuck), danach geht es mit der nächsten Nummer weiter.
        val before = plan(10, 9.6)
        val after = plan(30, 9.6, firstNumber = 110, firstContent = 10, from = before.last().from + 22_000)
        val result = play(feed(listOf(Server("s1", before + after))), clock + 300_000)

        assertEquals(emptyList<String>(), result.errors)
        assertEquals((0 until result.contents.size).toList(), result.contents)
        // Einer gleich am Anfang (Einstieg genau zu Beginn eines Stücks), einer durch die Verspätung.
        assertTrue("${result.stalls} Aussetzer", result.stalls <= 2)
        assertTrue("Hauptadresse wurde gefragt", stats.renewals.get() >= 1)
    }

    @Test
    fun deadStreamServerIsReplacedThroughTheMainAddress() {
        val dead = Server("s1", plan(10, 9.6))
        val healthy = Server("s2", plan(60, 9.6))
        val start = clock
        val result = play(feed(listOf(dead, healthy)) { if (it < start + 50_000) dead else healthy }, clock + 400_000)

        assertEquals(emptyList<String>(), result.errors)
        assertEquals(1, stats.renewals.get())
        assertEquals("gleiche Zählung, also nahtlos", (0 until result.contents.size).toList(), result.contents)
        assertTrue(result.contents.size > 38)
    }

    @Test
    fun restartedNumberingIsFollowed() {
        val before = plan(10, 9.6, firstNumber = 17_260)
        val after = plan(40, 9.6, firstNumber = 0, firstContent = 100, from = before.last().from + 9_600)
        val result = play(feed(listOf(Server("s1", before + after))), clock + 300_000)

        assertEquals(emptyList<String>(), result.errors)
        assertEquals(1, stats.switches.get())
        assertTrue(result.contents.count { it >= 100 } >= 18)
        assertEquals(2, result.epochs.toSet().size)
    }

    @Test
    fun alternatingServerGroupsDoNotMakeThePictureJump() {
        // Zwei Gruppen, um 600 Stücke versetzt, jede zweite Antwort von der falschen.
        val own = plan(60, 9.6, firstNumber = 1_000)
        val other = plan(60, 9.6, firstNumber = 1_600, firstContent = 500)
        var call = 0
        val a = Server("s1", own)
        val b = Server("s1b", other)
        val mixed = LiveFeed(
            entry = entry,
            stats = stats,
            fetch = { _, _ ->
                val text = (if (call++ % 2 == 0) a else b).list(clock)
                clock += 200
                FetchedList(text, entry)
            },
            now = { clock },
            sleep = { clock += it }, resolve = ::resolve,
        )
        val result = play(mixed, clock + 400_000)

        assertEquals(emptyList<String>(), result.errors)
        assertEquals(0, stats.switches.get())
        assertTrue(result.contents.none { it >= 500 })
        assertEquals(result.contents.sorted().distinct(), result.contents)
        assertEquals(0, stats.missed.get())
    }

    @Test
    fun hangingRequestIsAskedAgainInsteadOfWaitedFor() {
        val start = clock
        val server = Server("s1", plan(60, 9.6), delay = { if (it - start in 60_000..62_000) 22_000 else 200 })
        val result = play(feed(listOf(server)), clock + 300_000)

        assertEquals(emptyList<String>(), result.errors)
        assertEquals(0, stats.missed.get())
        assertTrue("${result.stalls} Aussetzer", result.stalls <= 1)
    }

    @Test
    fun serverWithShortPiecesIsSwappedAtTheStart() {
        val short = Server("s1", plan(300, 1.0))
        val long = Server("s2", plan(40, 9.6, firstNumber = 20_000, firstContent = 1_000))
        var call = 0
        val result = play(feed(listOf(short, long)) { if (call++ == 0) short else long }, clock + 200_000)

        assertEquals(emptyList<String>(), result.errors)
        assertTrue(result.contents.all { it >= 1_000 })
        assertEquals(setOf(0L), result.epochs.toSet())
    }

    @Test
    fun resumeWaitsLongerWhenItKeepsHappening() {
        val delay = ResumeDelay(stepMs = 3_000, maxMs = 9_000, forgetMs = 600_000)
        fun waited(from: Long): Long {
            delay.mayResume(false, 0, from)
            return generateSequence(from) { it + 100 }.first { delay.mayResume(true, 0, it) } - from
        }
        assertEquals(listOf(3_000L, 6_000L, 9_000L, 9_000L), listOf(0L, 60_000L, 120_000L, 180_000L).map(::waited))
        assertEquals("nach zehn ruhigen Minuten wieder von vorn", 3_000L, waited(900_000))
        delay.mayResume(false, 0, 910_000)
        assertTrue("genug Vorrat: gleich weiter", delay.mayResume(true, 20_000, 910_000))
    }

    @Test
    fun providerThatNeverComesBackIsReportedToThePlayer() {
        val result = play(feed(listOf(Server("s1", plan(5, 9.6)))), clock + 300_000)

        assertEquals(listOf("PlaylistStuck"), result.errors)
        assertEquals((0..4).toList(), result.contents)
    }

    @Test
    fun refusedListGoesToThePlayerAsIs() {
        val original = IOException("404")
        var refuse = false
        var asked = 0
        val server = Server("s1", plan(50, 9.6))
        val feed = LiveFeed(
            entry, stats,
            fetch = { address, _ ->
                asked++
                if (refuse) throw ListRefused(404, original)
                FetchedList(server.list(clock), "http://s1.example/$address".replace(entry, "s1"))
            },
            now = { clock }, sleep = { clock += it }, resolve = ::resolve,
        )
        feed.start()
        refuse = true
        asked = 0
        val thrown = assertThrows(ListRefused::class.java) { feed.next() }
        assertEquals(original, thrown.original)
        assertEquals("erst der Streamserver, dann die Hauptadresse", 2, asked)
    }

    @Test
    fun cancelledRequestStopsWithoutAskingAgain() {
        val server = Server("s1", plan(50, 9.6))
        var asked = 0
        var cancelled = false
        val feed = LiveFeed(
            entry, stats,
            fetch = { _, _ ->
                asked++
                if (cancelled) throw IOException("Abruf fehlgeschlagen", InterruptedIOException("thread interrupted"))
                FetchedList(server.list(clock), entry)
            },
            now = { clock }, sleep = { clock += it }, resolve = ::resolve,
        )
        feed.start()
        cancelled = true
        asked = 0
        assertThrows(IOException::class.java) { feed.next() }
        assertEquals(1, asked)
        assertTrue(InterruptedIOException("x").isInterruption())
        assertFalse(IOException(SocketTimeoutException("timeout")).isInterruption())
    }

    @Test
    fun ordinaryListsAreLeftToThePlayer() {
        val text = "#EXTM3U\n#EXT-X-TARGETDURATION:10\n#EXT-X-MEDIA-SEQUENCE:7\n" +
            (1..4).joinToString("") { "#EXTINF:10,\n$it.ts\n" }
        val feed = LiveFeed(entry, stats, { _, _ -> FetchedList(text, entry) }, { clock }, { clock += it }, ::resolve)

        assertEquals(text.replace("DURATION:10", "DURATION:5"), feed.start())
        assertFalse(feed.collecting)
        assertEquals(0L, clock - 1_000_000L)
    }

    @Test
    fun onlyPlainListsAreRead() {
        assertNull(parsePlainLiveList("<html>Wartung</html>"))
        assertNull(parsePlainLiveList("#EXTM3U\n#EXT-X-STREAM-INF:BANDWIDTH=1\nhoch.m3u8\n"))
        assertNull(parsePlainLiveList("#EXTM3U\n#EXT-X-KEY:METHOD=AES-128,URI=\"k\"\n#EXTINF:9,\n1.ts\n"))
        assertNull(parsePlainLiveList("#EXTM3U\n#EXT-X-MAP:URI=\"init.mp4\"\n#EXTINF:9,\n1.m4s\n"))
        assertEquals(emptyList<HlsPiece>(), parsePlainLiveList("#EXTM3U\n#EXT-X-MEDIA-SEQUENCE:5\n"))
        assertEquals(
            listOf(HlsPiece(5, "a.ts?t=1", 9.6, 2), HlsPiece(6, "b.ts", 10.0, 3)),
            parsePlainLiveList(
                "\uFEFF#EXTM3U\r\n#EXT-X-MEDIA-SEQUENCE:5\r\n#EXT-X-DISCONTINUITY-SEQUENCE:2\r\n#EXT-X-KEY:METHOD=NONE\r\n" +
                    "#EXTINF:9.600000,\r\na.ts?t=1\r\n#EXT-X-DISCONTINUITY\r\nb.ts\r\n",
            ),
        )
    }

    @Test
    fun pieceAddressesAreResolvedAgainstTheAnsweringServer() {
        val text = read(feed(listOf(Server("s1", plan(3, 9.6)))).start())
        assertEquals("http://s1.example/hls/s1/0.ts", text.single().uri)
    }

    @Test
    fun summaryNamesOnlyWhatHappened() {
        assertNull(stats.summary())
        stats.missed.set(1)
        stats.renewals.set(2)
        assertEquals("1 Stück verpasst · 2× Server neu angefragt", stats.summary())
    }
}
