package tv.streamhub.feature.backup

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import tv.streamhub.core.backup.RestoreResult
import tv.streamhub.core.phone.PhoneRequest

class BackupPhonePagesTest {
    private val restored = mutableListOf<Triple<String, String, Boolean>>()
    private fun pages(canSave: Boolean) = BackupPhonePages(
        canSave = canSave,
        create = { password -> "Inhalt für $password" },
        restore = { file, password, takeAccess -> restored += Triple(file, password, takeAccess) },
    )

    private fun BackupPhonePages.get(path: String = "") = respond(PhoneRequest("GET", path), "/k")
    private fun BackupPhonePages.post(path: String, vararg fields: Pair<String, String>) =
        respond(PhoneRequest("POST", path, fields.toMap()), "/k")

    @Test fun savesAFileForDownload() {
        val pages = pages(canSave = true)
        assertTrue("/k/sichern" in pages.get().body && "/k/einspielen" in pages.get().body)
        assertTrue("mindestens 8 Zeichen" in pages.post("sichern", "passwort" to "kurz").body)
        assertEquals("/k/datei", pages.post("sichern", "passwort" to "lang genug").headers["Location"])

        val name = Regex("""href="/k/(streamhub-sicherung-\d{4}-\d\d-\d\d\.json)"""").find(pages.get("datei").body)!!.groupValues[1]
        val file = pages.get(name)
        assertEquals("Inhalt für lang genug", file.body)
        assertEquals("attachment; filename=\"$name\"", file.headers["Content-Disposition"])

        pages.onOpen()
        assertEquals("beim nächsten Besuch ist die Datei weg", 404, pages.get(name).status)
        assertTrue("Sicherung speichern" in pages.get("datei").body)
    }

    @Test fun freshDeviceOnlyRestores() {
        val pages = pages(canSave = false)
        assertTrue("type=\"file\"" in pages.get().body)
        assertTrue("Zugänge kommen immer mit", "type=\"hidden\" name=\"zugaenge\" value=\"ja\"" in pages.get().body)
        assertEquals(404, pages.get("sichern").status)
        assertEquals(404, pages.post("sichern", "passwort" to "lang genug").status)
    }

    @Test fun restoresOnceAndReportsBack() {
        val pages = pages(canSave = true)
        pages.post("einspielen", "datei" to "{}", "passwort" to "geheim-1", "zugaenge" to "ja")
        pages.post("einspielen", "datei" to "{}", "passwort" to "geheim-1")
        assertEquals("doppelt getippt zählt einmal", listOf(Triple("{}", "geheim-1", true)), restored)
        assertTrue("http-equiv=\"refresh\"" in pages.get("ergebnis").body)
        assertTrue(pages.awaitingResult)

        pages.onState(BackupState.Failed("Passwort <falsch>"))
        assertTrue("Passwort &lt;falsch&gt;" in pages.get("ergebnis").body)
        assertFalse("geheim-1" in pages.get("ergebnis").body)
        assertFalse(pages.awaitingResult)

        pages.post("einspielen", "datei" to "{}", "passwort" to "x")
        assertFalse("Häkchen weg = Zugänge bleiben", restored.last().third)
        pages.onState(BackupState.Restored(RestoreResult(providerChanged = false, ready = true, summary = "3 Lieblingssender", warnings = listOf("A & B"))))
        val done = pages.get("ergebnis").body
        assertTrue("Geschafft" in done && "3 Lieblingssender" in done && "A &amp; B" in done)
        assertTrue("das Handy fragt erst gleich nach", pages.awaitingResult)
        pages.onOpen()
        assertFalse(pages.awaitingResult)
    }
}
