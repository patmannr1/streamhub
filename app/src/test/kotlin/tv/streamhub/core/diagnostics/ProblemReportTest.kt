package tv.streamhub.core.diagnostics

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ProblemReportTest {
    private val secrets = ProblemReport.secretsOf(
        "http://line.beispiel-iptv.tv:8080", "Maxi77", "s3cr3t", "http://host.example/get.php?username=kuno&password=pw99&type=m3u_plus",
        "192.168.1.20/Filme", "max", null, "",
    )
    private val clean = ProblemReport.cleaner(secrets)

    @Test fun removesAddressesNamesAndTitles() {
        val samples = listOf(
            "VOD „Geheimer Film (2020)“: ERROR_CODE_IO - Response code: 404 bei 12 s, Adresse http://line.beispiel-iptv.tv:8080/movie/Maxi77/s3cr3t/991.mkv",
            "java.net.UnknownHostException: Unable to resolve host \"anderer.server.net\": No address associated with hostname",
            "java.net.ConnectException: Failed to connect to nas-keller/192.168.1.20:8096",
            "Freigabe \\\\NAS\\Filme nicht erreichbar, smb://192.168.1.20/Filme/Urlaub.mkv",
            "Anmeldung als MAXI77 bei LINE.beispiel-iptv.tv abgelehnt, Konto max, Nutzer kuno, pw99",
            "Adresse fe80:0:0:0:1c2b:3d4e:5f60:7182 oder 10.0.0.7",
        )
        val all = samples.joinToString("\n", transform = clean)
        listOf("Geheimer", "beispiel-iptv", "maxi77", "s3cr3t", "anderer.server", "nas-keller", "192.168", "Urlaub", "kuno", "pw99", "10.0.0.7", "1c2b", "Konto max")
            .forEach { assertFalse("$it steht noch in:\n$all", all.contains(it, ignoreCase = true)) }
        assertTrue(all, "ERROR_CODE_IO - Response code: 404 bei 12 s, Adresse http://***.mkv" in all)
        assertTrue(all, "UnknownHostException" in all && "ConnectException" in all)
    }

    @Test fun keepsWhatHelps() {
        listOf(
            "maximal 60 fps, Modus 5 (59.94 Hz)",
            "2026-12-18 21:30:15 ton: Dolby Digital Plus per FFmpeg dekodiert",
            "at tv.streamhub.feature.player.PlayerScreenKt.PlayerScreen(PlayerScreen.kt:912)",
            "1920×1080 · 59,94 Hz · angeboten: 60 / 59,94 / 50 / 23,98 Hz",
        ).forEach { assertEquals(it, clean(it)) }
    }

    @Test fun buildsAReadableReport() {
        val report = ProblemReport.build(
            facts = listOf("StreamHub" to "0.9.20 (44, oeffentlich)", "Gerät" to "Amazon AFTKA"),
            crash = "2026-12-18 20:00:00" to "StreamHub 0.9.20, Thread main: java.lang.IllegalStateException: s3cr3t",
            log = listOf(Triple("2026-12-18 21:00:00", "wiedergabe", "„Film“: kaputt")),
            secrets = secrets,
        )
        assertTrue(report, "Gerät: Amazon AFTKA\n" in report && "IllegalStateException: ***" in report)
        assertTrue(report, "2026-12-18 21:00:00 wiedergabe: „…“: kaputt\n" in report)
        assertEquals("ein Codeblock auf GitHub", 2, Regex("```").findAll(report).count())
        val empty = ProblemReport.build(emptyList(), null, emptyList(), emptySet())
        assertTrue("Letzter Absturz: keiner" in empty && "keine\n" in empty)
    }

    @Test fun localLogSurvivesRestartsAndStaysSmall() {
        val file = File.createTempFile("protokoll", ".jsonl").apply { delete() }
        try {
            LocalLog(file, keep = 5).run { (1..23).forEach { add("z$it") } }
            assertTrue(file.readLines().size <= 10)
            val reopened = LocalLog(file, keep = 5)
            assertEquals(listOf("z23", "z22", "z21"), reopened.recent(3))
            reopened.add("z24")
            assertEquals(listOf("z24", "z23", "z22", "z21", "z20"), reopened.recent(50))
        } finally {
            file.delete()
        }
    }
}
