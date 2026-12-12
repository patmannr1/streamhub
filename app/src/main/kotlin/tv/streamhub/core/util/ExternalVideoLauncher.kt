package tv.streamhub.core.util

import android.content.Context
import android.content.Intent
import android.net.Uri

/** Öffnet eine Trailer-URL extern - StreamHub hat bewusst keinen eigenen Video-Player dafür. */
object ExternalVideoLauncher {
    fun open(context: Context, url: String) {
        // SmartTube zuerst: werbefrei und ohne die Systemabfrage "womit öffnen?".
        if (SmartTubeLauncher.openVideo(context, url)) return
        // Sonst der gewohnte Weg (YouTube-App oder Browser). runCatching, weil startActivity
        // abstürzt, wenn gar keine App die Adresse beansprucht.
        runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }
    }
}
