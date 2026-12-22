package tv.streamhub.feature.setup

import tv.streamhub.core.phone.PhoneHtml
import tv.streamhub.core.phone.PhonePages
import tv.streamhub.core.phone.PhoneRequest
import tv.streamhub.core.phone.PhoneResponse

/**
 * Einrichten am Handy: dieselben Quellen und Felder wie am Fernseher, nur mit richtiger Tastatur.
 * [submit] stößt die Anmeldung an; ihr Ausgang kommt über [onResult] zurück und steht dann auf dem Handy.
 */
class SetupPhonePages(private val submit: (source: SetupSource, fields: Map<String, String>) -> Unit) : PhonePages {

    /** Am Fernseher schon gewählte Quelle - dann beginnt das Handy gleich mit deren Formular. */
    @Volatile var preselected: SetupSource? = null

    /** Ersteinrichtung: auf der Auswahlseite steht dann, wo man eine Sicherung einspielt. */
    @Volatile var mentionBackup = false

    private sealed interface State {
        data object Idle : State
        data class Working(val source: SetupSource) : State
        data class Failed(val source: SetupSource, val message: String) : State
        data class Done(val source: SetupSource) : State
    }

    @Volatile private var state: State = State.Idle

    /** Schon Getipptes für den zweiten Versuch - ohne Passwörter. */
    private val entered = mutableMapOf<SetupSource, Map<String, String>>()

    override val awaitingResult: Boolean get() = state is State.Working || state is State.Done

    @Synchronized
    override fun onOpen() {
        if (state is State.Done) {
            state = State.Idle
            entered.clear()
        }
    }

    @Synchronized
    fun onResult(result: SetupUiState) {
        val source = (state as? State.Working)?.source ?: return
        when (result) {
            is SetupUiState.Error -> state = State.Failed(source, result.message)
            is SetupUiState.Success -> state = State.Done(result.source)
            else -> Unit
        }
    }

    override fun respond(request: PhoneRequest, base: String): PhoneResponse {
        (state as? State.Done)?.let { return PhoneResponse.page(donePage(it.source)) }
        if (request.method == "POST") {
            val source = sourceAt(request.path) ?: return PhoneResponse.notFound()
            if (begin(source, request.form)) submit(source, request.form)
            return PhoneResponse.redirect("$base/$RESULT")
        }
        return when (request.path) {
            "" -> PhoneResponse.page(preselected?.let { formPage(it, base) } ?: choicePage(base))
            CHOICE -> PhoneResponse.page(choicePage(base))
            RESULT -> PhoneResponse.page(
                when (val now = state) {
                    is State.Working -> PhoneHtml.page(
                        title = "Einen Moment…",
                        body = "<p>${PhoneHtml.escape(now.source.form.checking)}</p>",
                        reloadTo = "$base/$RESULT",
                    )
                    is State.Failed -> formPage(now.source, base, now.message)
                    is State.Done -> donePage(now.source)
                    State.Idle -> choicePage(base)
                },
            )
            else -> sourceAt(request.path)?.let { PhoneResponse.page(formPage(it, base)) } ?: PhoneResponse.notFound()
        }
    }

    /** false: es läuft schon eine Anmeldung (doppelt getippt) - keine zweite daneben starten. */
    @Synchronized
    private fun begin(source: SetupSource, fields: Map<String, String>): Boolean {
        if (state is State.Working) return false
        entered[source] = fields.filterKeys { name -> source.form.fields.any { it.name == name && !it.secret } }
        state = State.Working(source)
        return true
    }

    private fun choicePage(base: String): String = PhoneHtml.page(
        title = "Was möchtest du einrichten?",
        body = "<p>Eins genügt – das andere lässt sich später ergänzen.</p>" +
            SetupSource.entries.joinToString("") { source ->
                """<a class="wahl" href="$base/${source.path}"><b>${PhoneHtml.escape(source.form.title)}</b>""" +
                    "<span>${PhoneHtml.escape(source.form.hint)}</span></a>"
            } +
            if (mentionBackup) {
                "<p>Du hast eine Sicherung von einem anderen Gerät? Wähle am Fernseher „Sicherung von einem anderen Gerät einspielen“.</p>"
            } else {
                ""
            },
    )

    @Synchronized
    private fun formPage(source: SetupSource, base: String, error: String? = null): String {
        val form = source.form
        val values = entered[source].orEmpty()
        return PhoneHtml.page(
            title = form.title,
            body = buildString {
                append("<p>${PhoneHtml.escape(form.explanation)}</p>")
                if (error != null) append("""<p class="fehler">${PhoneHtml.escape(error)}</p>""")
                // Kein autocomplete: sonst schlägt der Browser fremde Anmeldungen vor oder merkt sich diese.
                append("""<form method="post" action="$base/${source.path}" autocomplete="off">""")
                form.fields.forEach { append(field(it, values[it.name].orEmpty())) }
                if (form.fields.any { it.secret }) append(SHOW_PASSWORD)
                append("""<button class="knopf gold" type="submit">${PhoneHtml.escape(form.button)}</button></form>""")
                append("""<p><a href="$base/$CHOICE">Etwas anderes einrichten</a></p>""")
            },
        )
    }

    private fun field(field: SetupField, value: String): String =
        "<label>${PhoneHtml.escape(field.label)}" +
            """<input name="${field.name}" type="${if (field.secret) "password" else "text"}" value="${PhoneHtml.escape(value)}" """ +
            """placeholder="${PhoneHtml.escape(field.example)}" ${if (field.address) """inputmode="url" """ else ""}""" +
            """${if (field.optional) "" else "required "}autocapitalize="none" autocorrect="off" spellcheck="false" """ +
            """autocomplete="${if (field.secret) "new-password" else "off"}"></label>"""

    private fun donePage(source: SetupSource): String = PhoneHtml.message(
        title = "Geschafft!",
        text = "${source.form.title} ist eingerichtet. Am Fernseher geht es jetzt weiter – diese Seite kannst du schließen.",
    )

    private fun sourceAt(path: String): SetupSource? = SetupSource.entries.firstOrNull { it.path == path }

    private companion object {
        const val CHOICE = "auswahl"
        const val RESULT = "ergebnis"
        const val SHOW_PASSWORD = """<label class="zeile"><input type="checkbox" onchange="document.""" +
            """querySelector('input[name=${SetupField.PASSWORD}]').type=this.checked?'text':'password'">Passwort anzeigen</label>"""
    }
}

private val SetupSource.path: String get() = name.lowercase().replace('_', '-')

/** Ein Eingabefeld. Am Handy darf nur fehlen, was auch am Fernseher leer bleiben darf ([optional]). */
internal class SetupField(
    val name: String,
    val label: String,
    val example: String = "",
    val address: Boolean = false,
    val optional: Boolean = false,
) {
    val secret: Boolean get() = name == PASSWORD

    companion object {
        const val ADDRESS = "adresse"
        const val GUIDE = "programm"
        const val USER = "benutzer"
        const val PASSWORD = "passwort"
    }
}

internal class SetupForm(
    val title: String,
    val hint: String,
    val explanation: String,
    val button: String,
    val checking: String,
    val fields: List<SetupField>,
)

internal val SetupSource.form: SetupForm
    get() = when (this) {
        SetupSource.IPTV -> SetupForm(
            title = "IPTV-Anbieter",
            hint = "Live TV, Filme und Serien mit Xtream-Codes-Zugangsdaten",
            explanation = "Die Xtream-Codes-Zugangsdaten deines Anbieters.",
            button = "Anmelden",
            checking = "Der Fernseher prüft die Zugangsdaten.",
            fields = listOf(
                SetupField(SetupField.ADDRESS, "Server-Adresse", "http://server:port", address = true),
                SetupField(SetupField.USER, "Benutzername"),
                SetupField(SetupField.PASSWORD, "Passwort"),
            ),
        )
        SetupSource.PLAYLIST -> SetupForm(
            title = "M3U-Wiedergabeliste",
            hint = "Live TV aus einer M3U-Adresse, wahlweise mit Programm",
            explanation = "Nennt die Liste ihr Programm selbst, kann das zweite Feld leer bleiben.",
            button = "Liste laden",
            checking = "Der Fernseher lädt die Liste. Bei großen Listen dauert das etwas.",
            fields = listOf(
                SetupField(SetupField.ADDRESS, "Adresse der Liste", "http://…/liste.m3u", address = true),
                SetupField(SetupField.GUIDE, "Programm-Adresse (XMLTV, freiwillig)", "http://…/epg.xml.gz", address = true, optional = true),
            ),
        )
        SetupSource.MEDIA_SERVER -> SetupForm(
            title = "Medienserver (Emby oder Jellyfin)",
            hint = "Eigene Filme, Serien, Musik und Fotos",
            explanation = "Dein Emby- oder Jellyfin-Server im Heimnetz und dein Benutzer dort. Welcher es ist, erkennt die App selbst.",
            button = "Verbinden",
            checking = "Der Fernseher verbindet sich mit dem Medienserver.",
            fields = listOf(
                SetupField(SetupField.ADDRESS, "Server-Adresse", "192.168.1.20:8096", address = true),
                SetupField(SetupField.USER, "Benutzername"),
                SetupField(SetupField.PASSWORD, "Passwort (leer lassen, wenn keins vergeben ist)", optional = true),
            ),
        )
        SetupSource.SHARE -> SetupForm(
            title = "Netzwerkordner (PC oder NAS)",
            hint = "Filme, Serien und Musik direkt aus einer Freigabe",
            explanation = "Rechner und Freigabe, wahlweise mit Unterordner. Ohne Benutzer wird als Gast angemeldet.",
            button = "Verbinden",
            checking = "Der Fernseher verbindet sich mit der Freigabe.",
            fields = listOf(
                SetupField(SetupField.ADDRESS, "Rechner/Freigabe", "192.168.1.20/filme", address = true),
                SetupField(SetupField.USER, "Benutzername (leer = Gast)", optional = true),
                SetupField(SetupField.PASSWORD, "Passwort", optional = true),
            ),
        )
    }
