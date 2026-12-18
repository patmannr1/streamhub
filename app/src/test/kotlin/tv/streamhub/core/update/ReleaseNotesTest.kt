package tv.streamhub.core.update

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ReleaseNotesTest {

    private val changelog = """
        # Änderungen

        Erklärung vor der ersten Version zählt nicht.

        ## 0.9.17

        - Update-Hinweis zeigt, was neu ist
          - auch für **übersprungene** Versionen

        ## [0.9.16] - 12.12.2026

        Erste öffentliche Ausgabe.

        * Live TV über [Xtream](https://example.org)
        ### Bekannt
        - `SMB` langsam

        ## v0.9.15
        - Empfang
    """.trimIndent()

    @Test
    fun zerlegtInVersionenOhneMarkdown() {
        val notes = parseChangelog(changelog)
        assertEquals(listOf("0.9.17", "0.9.16", "0.9.15"), notes.map { it.versionName })
        assertEquals(
            listOf("• Update-Hinweis zeigt, was neu ist", "    – auch für übersprungene Versionen"),
            notes[0].lines,
        )
        assertEquals(
            listOf("Erste öffentliche Ausgabe.", "", "• Live TV über Xtream", "Bekannt", "• SMB langsam"),
            notes[1].lines,
        )
    }

    @Test
    fun nurVersionenZwischenInstalliertUndAngeboten() {
        val notes = collectReleaseNotes(parseChangelog(changelog), installed = "0.9.15", offered = "0.9.17")
        assertEquals(listOf("0.9.17", "0.9.16"), notes.map { it.versionName })
    }

    @Test
    fun direktMitgegebenerTextWennDieVersionImChangelogFehlt() {
        val notes = collectReleaseNotes(
            parseChangelog(changelog),
            installed = "0.9.16",
            offered = "0.9.18",
            latestNotes = "Neu\r\n\r\n\r\n- Punkt\r\n",
        )
        assertEquals(listOf("0.9.18", "0.9.17"), notes.map { it.versionName })
        assertEquals(listOf("Neu", "", "• Punkt"), notes[0].lines)
    }

    @Test
    fun changelogGehtVorDemDirektenText() {
        val notes = collectReleaseNotes(parseChangelog(changelog), "0.9.16", "0.9.17", latestNotes = "anderer Text")
        assertEquals(listOf("0.9.17"), notes.map { it.versionName })
        assertTrue(notes[0].lines.first().startsWith("• Update-Hinweis"))
    }

    @Test
    fun ohneTexteNichts() {
        assertTrue(collectReleaseNotes(emptyList(), "0.9.16", "0.9.17", latestNotes = "  \n ").isEmpty())
    }
}
