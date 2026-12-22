package tv.streamhub.feature.backup

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import tv.streamhub.core.backup.BackupCrypto
import tv.streamhub.core.backup.RestoreResult
import tv.streamhub.core.phone.PhoneHtml
import tv.streamhub.core.phone.PhonePages
import tv.streamhub.core.phone.PhoneRequest
import tv.streamhub.core.phone.PhoneResponse

sealed interface BackupState {
    data object Idle : BackupState
    data object Restoring : BackupState
    data class Failed(val message: String) : BackupState
    data class Restored(val result: RestoreResult) : BackupState
}

/**
 * Sicherung am Handy speichern und wieder einspielen. [canSave] = hier ist schon etwas eingerichtet;
 * auf einem frischen Gerät gibt es nur das Einspielen.
 *
 * [create] rechnet im Thread des Handy-Servers und darf dauern. [restore] stößt nur an - der Ausgang
 * kommt über [onState] zurück.
 */
class BackupPhonePages(
    private val canSave: Boolean,
    private val create: (password: String) -> String,
    private val restore: (file: String, password: String, takeAccess: Boolean) -> Unit,
) : PhonePages {

    @Volatile private var state: BackupState = BackupState.Idle

    private class SavedFile(val name: String, val content: String)

    /** Zuletzt erstellte Sicherung - zum Herunterladen, solange der Bildschirm offen ist. */
    @Volatile private var file: SavedFile? = null

    override val maxBody: Int get() = MAX_UPLOAD_BYTES

    override val awaitingResult: Boolean get() = state is BackupState.Restoring || state is BackupState.Restored

    override fun onOpen() {
        file = null
        if (state is BackupState.Restored) state = BackupState.Idle
    }

    fun onState(new: BackupState) {
        state = new
    }

    override fun respond(request: PhoneRequest, base: String): PhoneResponse {
        if (request.method == "POST") {
            return when (request.path) {
                SAVE -> if (canSave) save(request, base) else PhoneResponse.notFound()
                RESTORE -> {
                    if (begin()) restore(request.form["datei"].orEmpty(), request.form["passwort"].orEmpty(), request.form["zugaenge"] == "ja")
                    PhoneResponse.redirect("$base/$RESULT")
                }
                else -> PhoneResponse.notFound()
            }
        }
        val saved = file
        return when (request.path) {
            "" -> PhoneResponse.page(if (canSave) choicePage(base) else restorePage(base))
            SAVE -> if (canSave) PhoneResponse.page(savePage(base)) else PhoneResponse.notFound()
            FILE -> PhoneResponse.page(if (saved != null) filePage(base, saved.name) else savePage(base))
            RESTORE -> PhoneResponse.page(restorePage(base))
            RESULT -> PhoneResponse.page(
                when (val now = state) {
                    BackupState.Restoring -> PhoneHtml.page(
                        title = "Einen Moment…",
                        body = "<p>Der Fernseher entschlüsselt die Sicherung und prüft die Zugänge.</p>",
                        reloadTo = "$base/$RESULT",
                    )
                    is BackupState.Failed -> restorePage(base, now.message)
                    is BackupState.Restored -> donePage(now.result)
                    BackupState.Idle -> restorePage(base)
                },
            )
            saved?.name -> PhoneResponse(
                status = 200,
                body = saved!!.content,
                contentType = "application/json; charset=utf-8",
                headers = mapOf("Content-Disposition" to "attachment; filename=\"${saved.name}\""),
            )
            else -> PhoneResponse.notFound()
        }
    }

    /** false: es wird schon eingespielt (doppelt getippt). */
    @Synchronized
    private fun begin(): Boolean {
        if (state is BackupState.Restoring) return false
        state = BackupState.Restoring
        return true
    }

    private fun save(request: PhoneRequest, base: String): PhoneResponse {
        val password = request.form["passwort"].orEmpty()
        if (password.length < BackupCrypto.MIN_PASSWORD) {
            return PhoneResponse.page(savePage(base, "Das Passwort braucht mindestens ${BackupCrypto.MIN_PASSWORD} Zeichen."))
        }
        val name = "streamhub-sicherung-${SimpleDateFormat("yyyy-MM-dd", Locale.GERMANY).format(Date())}.json"
        file = SavedFile(name, create(password))
        return PhoneResponse.redirect("$base/$FILE")
    }

    private fun choicePage(base: String): String = PhoneHtml.page(
        title = "Sichern und übertragen",
        body = "<p>Neues oder zweites Gerät? Erst hier speichern, dann dort einspielen.</p>" +
            """<a class="wahl" href="$base/$SAVE"><b>Sicherung speichern</b><span>Alles von diesem Fernseher in eine Datei auf dem Handy</span></a>""" +
            """<a class="wahl" href="$base/$RESTORE"><b>Sicherung einspielen</b><span>Eine gespeicherte Datei auf diesen Fernseher übernehmen</span></a>""",
    )

    private fun savePage(base: String, error: String? = null): String = PhoneHtml.page(
        title = "Sicherung speichern",
        body = buildString {
            append("<p>In der Datei stehen auch deine Zugangsdaten. Deshalb wird sie verschlüsselt: Denk dir dafür ein Passwort aus. ")
            append("Ohne dieses Passwort lässt sich die Sicherung nicht mehr öffnen.</p>")
            error(error)
            append("""<form method="post" action="$base/$SAVE" autocomplete="off" onsubmit="this.querySelector('button').textContent='Wird erstellt…'">""")
            append(password("Passwort für diese Sicherung (mindestens ${BackupCrypto.MIN_PASSWORD} Zeichen)", BackupCrypto.MIN_PASSWORD))
            append(SHOW_PASSWORD)
            append("""<button class="knopf gold" type="submit">Sicherung erstellen</button></form>""")
        },
    )

    private fun filePage(base: String, name: String): String = PhoneHtml.page(
        title = "Sicherung ist fertig",
        body = """<a class="knopf gold" href="$base/$name" download="$name">Datei speichern</a>""" +
            "<p>Sie liegt danach meist im Ordner „Downloads“ auf dem Handy. Lass die Seite am Fernseher offen, bis sie gespeichert ist.</p>" +
            "<p>Auf dem anderen Gerät: StreamHub öffnen, „Sicherung einspielen“ wählen (bei der Einrichtung oder unter „Sichern und übertragen“ in den Einstellungen) " +
            "und den Code dort mit dem Handy scannen.</p>",
    )

    private fun restorePage(base: String, error: String? = null): String = PhoneHtml.page(
        title = "Sicherung einspielen",
        body = buildString {
            append("<p>Wähle die Datei „streamhub-sicherung-…“ und gib ihr Passwort ein.")
            if (canSave) append(" Startseite und Reihenfolgen werden ersetzt, deine Favoriten bleiben und werden ergänzt.")
            append("</p>")
            error(error)
            append("""<p class="fehler" id="f" hidden></p>""")
            append("""<form method="post" action="$base/$RESTORE" autocomplete="off" onsubmit="return senden(this)">""")
            append("""<label>Sicherungsdatei<input type="file" id="d" required></label><input type="hidden" name="datei">""")
            append(password("Passwort der Sicherung"))
            append(SHOW_PASSWORD)
            if (canSave) {
                append("""<label class="zeile"><input type="checkbox" name="zugaenge" value="ja" checked>""")
                append("Zugänge übernehmen (Fernsehanbieter kommen dazu, Medienserver und Freigabe werden ersetzt)</label>")
            } else {
                append("""<input type="hidden" name="zugaenge" value="ja">""")
            }
            append("""<button class="knopf gold" type="submit">Einspielen</button></form><script>$UPLOAD</script>""")
        },
    )

    private fun donePage(result: RestoreResult): String = PhoneHtml.page(
        title = "Geschafft!",
        body = buildString {
            append("<p>${PhoneHtml.escape(result.summary)}</p>")
            result.warnings.forEach { append("""<p class="fehler">${PhoneHtml.escape(it)}</p>""") }
            append("<p>Am Fernseher geht es jetzt weiter – diese Seite kannst du schließen.</p>")
        },
    )

    private fun StringBuilder.error(message: String?) {
        if (message != null) append("""<p class="fehler">${PhoneHtml.escape(message)}</p>""")
    }

    private fun password(label: String, minLength: Int = 1): String =
        """<label>$label<input name="passwort" type="password" required minlength="$minLength" autocapitalize="none" """ +
            """autocorrect="off" spellcheck="false" autocomplete="new-password"></label>"""

    private companion object {
        const val SAVE = "sichern"
        const val FILE = "datei"
        const val RESTORE = "einspielen"
        const val RESULT = "ergebnis"

        /** Mit Reserve: tausende Einträge im Verlauf ergeben gepackt ein paar hundert Kilobyte. */
        const val MAX_UPLOAD_BYTES = 4 * 1024 * 1024

        const val SHOW_PASSWORD = """<label class="zeile"><input type="checkbox" onchange="document.""" +
            """querySelector('input[name=passwort]').type=this.checked?'text':'password'">Passwort anzeigen</label>"""

        /** Die Datei liest das Handy selbst und schickt ihren Text als Formularfeld mit. */
        const val UPLOAD = "function fehler(t){var f=document.getElementById('f');f.textContent=t;f.hidden=false;f.scrollIntoView()}" +
            "function senden(form){var d=document.getElementById('d').files[0];if(!d)return false;" +
            "if(d.size>3000000){fehler('Das ist keine StreamHub-Sicherung.');return false}" +
            "var r=new FileReader();r.onerror=function(){fehler('Die Datei ließ sich nicht lesen.')};" +
            "r.onload=function(){if(r.result.indexOf('${BackupCrypto.MARKER}')<0){fehler('Das ist keine StreamHub-Sicherung.');return}" +
            "form.elements.datei.value=r.result;form.querySelector('button').textContent='Wird übertragen…';form.submit()};" +
            "r.readAsText(d);return false}"
    }
}
