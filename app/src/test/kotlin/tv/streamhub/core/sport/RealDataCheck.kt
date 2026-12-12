package tv.streamhub.core.sport

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assume
import org.junit.Test
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

class RealDataCheck {
    @Test
    fun check() {
        val dir = System.getenv("SPORT_CHECK_DIR")?.let(::File) ?: return
        Assume.assumeTrue(dir.isDirectory)
        val json = Json { ignoreUnknownKeys = true }
        val zone = TimeZone.getTimeZone("Europe/Berlin")
        val senderRaw = File(dir, "sender.txt").readText().substringAfter('\n')
        val names = HashMap<String, String>()
        json.parseToJsonElement(senderRaw).jsonObject["sender"]!!.jsonArray.forEach { s ->
            val o = s.jsonObject
            o["e"]?.jsonArray?.forEach { e -> names.putIfAbsent(e.jsonPrimitive.content, o["n"]!!.jsonPrimitive.content) }
        }
        val programm = json.parseToJsonElement(File(dir, "programm.json").readText()).jsonObject["programm"]!!.jsonObject
        val now = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.ROOT).apply { timeZone = zone }.parse(System.getenv("SPORT_NOW") ?: "2026-11-28 19:10")!!.time
        val candidates = programm.entries.flatMap { (id, list) ->
            val name = names[id] ?: id
            list.jsonArray.map { e ->
                val a = e.jsonArray
                EpgCandidate(name, name, a[2].jsonPrimitive.content, a[0].jsonPrimitive.content.toLong() * 1000, a[1].jsonPrimitive.content.toLong() * 1000)
            }
        }.filter { c ->
            // Wie die Abfrage der App (EpgDao.sportCandidates).
            val t = c.title.lowercase()
            c.end > now - 28L * 3600_000 && listOf(" - ", "konferenz", " x ", " / ", " – ", " vs", "soccer", "fútbol", "futbol").any { it in t }
        }
        val fixtures = ArrayList<ApiMatch>()
        dir.listFiles()!!.filter { it.name.startsWith("espn_all_") }.forEach { fixtures += EspnSoccer.parseScoreboard(json, it.readText()) }
        EpgMatchParser.apiCompetitions.forEach { c ->
            val f = File(dir, "oldb_${c.apiShortcut}.json")
            if (f.exists()) runCatching { json.decodeFromString<List<OldbMatch>>(f.readText()).mapNotNull { it.toApiMatch(c) } }.getOrNull()?.let { fixtures += it }
        }
        SportBoardBuilder.build(fixtures, candidates, now, emptySet(), { it }, compareBy { it.name }, zone)
        val t0 = System.currentTimeMillis()
        val board = SportBoardBuilder.build(fixtures, candidates, now, emptySet(), { it.substringBefore(" HD").substringBefore(" UHD") }, compareBy { it.name }, zone)
        val ms = System.currentTimeMillis() - t0
        val fmt = SimpleDateFormat("EE HH:mm", Locale.GERMANY).apply { timeZone = zone }
        val out = StringBuilder("Spielpläne: ${fixtures.size}, Kandidaten: ${candidates.size}, Rechenzeit: $ms ms\n")
        fun section(t: String, l: List<SportMatch<String>>) {
            out.append("\n== $t (${l.size})\n")
            l.forEach { m ->
                out.append("${fmt.format(Date(m.kickoff))} | ${m.competition.label} | ${m.title} | Wappen ${if (m.homeIcon != null) "j" else "-"}${if (m.awayIcon != null) "j" else "-"} | ${m.channels.joinToString { (if (it.live) "" else "~") + it.name }}\n")
            }
        }
        section("Live", board.live); section("Heute", board.today); section("Morgen", board.tomorrow); section("Verpasst", board.missed)
        // Sieht nach Fußball aus, steht aber nirgends: die Lücken der Übersicht.
        val shown = board.all.flatMap { m -> m.channels.map { it.name to it.start } }.toSet()
        val football = Regex("""(?i)\b(fu(ß|ss)ball|soccer|football|futbol|calcio|liga|league|cup|pokal|serie a|premier)\b""")
        val gaps = candidates.filter { c ->
            c.end > now && c.start < SportBoardBuilder.dayStart(now, zone, 2) && (c.channelName to c.start) !in shown &&
                football.containsMatchIn(c.title) && EpgMatchParser.pairs(c.title).isNotEmpty()
        }.sortedBy { it.start }
        out.append("\n== Nicht zugeordnet (${gaps.size})\n")
        gaps.forEach { out.append("${fmt.format(Date(it.start))} | ${it.channelName} | ${it.title}\n") }
        File(dir, "board.txt").writeText(out.toString())

        // Mehrere Tage: für jeden Tag die Übersicht um 00:05 und 12:05 bauen, alles Gezeigte merken.
        val days = System.getenv("SPORT_DAYS")?.toIntOrNull() ?: return
        val allShown = HashSet<Pair<String, Long>>()
        val perDay = StringBuilder()
        val day0 = SportBoardBuilder.dayStart(now, zone, 0)
        val nl = "\n"
        for (d in 0 until days) {
            for (hour in listOf(0, 12)) {
                val at = SportBoardBuilder.dayStart(day0 + 2 * 3600_000L, zone, d) + hour * 3600_000L + 5 * 60_000L
                val b = SportBoardBuilder.build(fixtures, candidates, at, emptySet(), { it.substringBefore(" HD").substringBefore(" UHD") }, compareBy { it.name }, zone)
                (b.live + b.today).forEach { m ->
                    m.channels.forEach { allShown += it.name to it.start }
                    perDay.append("${fmt.format(Date(m.kickoff))} | ${m.competition.label} | ${m.title} | ${m.channels.joinToString { (if (it.live) "" else "~") + it.name }}").append(nl)
                }
            }
        }
        val liveWord = Regex("""(?i)\b(live|direto|directo|en vivo|na żywo|en direct|diretta)\b""")
        val end = SportBoardBuilder.dayStart(now, zone, days)
        val shownSameEntry = { c: EpgCandidate<String> -> (c.channelName to c.start) in allShown || allShown.any { it.first == c.channelName && kotlin.math.abs(it.second - c.start) < 10 * 60_000L } }
        val openGaps = candidates.filter { c ->
            c.start in now until end && !shownSameEntry(c) && football.containsMatchIn(c.title) &&
                (EpgMatchParser.pairs(c.title).isNotEmpty() || EpgMatchParser.leagueOnly(c.title) != null)
        }.sortedBy { it.start }
        val (withLive, without) = openGaps.partition { liveWord.containsMatchIn(it.title) }
        val text = StringBuilder("Tage: $days").append(nl).append(nl).append("== Spiele je Tag").append(nl)
        text.append(perDay.lines().distinct().joinToString(nl))
        text.append(nl).append(nl).append("== Nicht zugeordnet, mit Live-Wort (${withLive.size})").append(nl)
        withLive.forEach { text.append("${fmt.format(Date(it.start))} | ${it.channelName} | ${it.title}").append(nl) }
        text.append(nl).append("== Nicht zugeordnet, ohne Live-Wort (${without.size})").append(nl)
        without.forEach { text.append("${fmt.format(Date(it.start))} | ${it.channelName} | ${it.title}").append(nl) }
        File(dir, "days.txt").writeText(text.toString())
    }
}
