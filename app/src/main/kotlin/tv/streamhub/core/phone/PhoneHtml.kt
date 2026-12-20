package tv.streamhub.core.phone

/** Rahmen der Handy-Seiten: ein Dokument ohne alles, was nachgeladen werden müsste. */
object PhoneHtml {
    fun escape(text: String): String = buildString(text.length + 16) {
        text.forEach { c ->
            when (c) {
                '&' -> append("&amp;")
                '<' -> append("&lt;")
                '>' -> append("&gt;")
                '"' -> append("&quot;")
                '\'' -> append("&#39;")
                else -> append(c)
            }
        }
    }

    /** [body] ist fertiges HTML - Texte von außen vorher durch [escape]. [reloadTo]: nach einer Sekunde dorthin. */
    fun page(title: String, body: String, reloadTo: String? = null): String = """
        |<!DOCTYPE html>
        |<html lang="de"><head><meta charset="utf-8">
        |<meta name="viewport" content="width=device-width, initial-scale=1">
        |${if (reloadTo != null) """<meta http-equiv="refresh" content="1; url=${escape(reloadTo)}">""" else ""}
        |<title>${escape(title)} – StreamHub</title>
        |<style>$STYLE</style></head>
        |<body><main><p class="marke">STREAMHUB</p><h1>${escape(title)}</h1>
        |$body
        |</main></body></html>
    """.trimMargin()

    fun message(title: String, text: String): String = page(title, "<p>${escape(text)}</p>")

    private const val STYLE =
        "*{box-sizing:border-box}" +
            "body{margin:0;background:#0a0a0c;color:#f2f2f2;font:17px/1.45 system-ui,sans-serif}" +
            "main{max-width:520px;margin:0 auto;padding:24px 20px 48px}" +
            ".marke{margin:0;color:#e0b45c;font-size:13px;font-weight:600;letter-spacing:.14em}" +
            "h1{margin:4px 0 12px;font-size:25px;line-height:1.25}" +
            "p{margin:0 0 16px;color:#a8a8b0}" +
            "a{color:#e0b45c}" +
            "label{display:block;margin:0 0 16px;font-size:15px;color:#a8a8b0}" +
            "input,textarea{display:block;width:100%;margin-top:6px;padding:13px 14px;border:1px solid #33333a;border-radius:8px;" +
            "background:#1e1e23;color:#f2f2f2;font:inherit;font-size:17px}" +
            "textarea{height:48vh;font:13px/1.4 ui-monospace,monospace}" +
            "input:focus,textarea:focus{outline:2px solid #e0b45c;outline-offset:-1px}" +
            "label.zeile{display:flex;align-items:center;gap:10px}label.zeile input{width:20px;height:20px;margin:0;accent-color:#e0b45c}" +
            ".knopf{display:block;width:100%;margin:0 0 12px;padding:14px 18px;border:0;border-radius:26px;background:#1e1e23;" +
            "color:#f2f2f2;font:inherit;font-weight:600;text-align:center;text-decoration:none}" +
            ".gold{background:#e0b45c;color:#1a1300}" +
            ".wahl{display:block;margin:0 0 12px;padding:14px 16px;border-radius:12px;background:#1e1e23;color:#f2f2f2;text-decoration:none}" +
            ".wahl b{display:block}.wahl span{font-size:14px;color:#a8a8b0}" +
            ".fehler{padding:12px 14px;border-radius:8px;background:#4a1515;color:#ffd6d6}"
}
