package tv.streamhub.feature.settings

/** Was die Statusseite zeigt: Zeilen "Bezeichnung: Wert" (warn = auffällig) und die letzten Protokolleinträge. */
data class StatusReport(
    val lines: List<StatusLine>,
    val log: List<Triple<String, String, String>>,
)

data class StatusLine(val label: String, val value: String, val warn: Boolean = false)
