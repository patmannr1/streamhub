package tv.streamhub.core.autostart

import android.app.ActivityManager
import android.app.Application
import android.content.ActivityNotFoundException
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import android.os.Process
import android.os.SystemClock
import android.provider.Settings
import android.util.Log
import androidx.core.content.ContextCompat
import tv.streamhub.MainActivity

/**
 * StreamHub von selbst öffnen, wenn das Gerät aufwacht oder neu startet (Einstellung "Autostart").
 *
 * Dass das Gerät aufwacht, meldet Android nur Apps, die gerade laufen - deshalb der kleine
 * [AutostartService]. Er läuft in einem eigenen Prozess, der nichts von der App lädt: So kann Android
 * das eigentliche StreamHub bei knappem Speicher weiterhin beenden, statt es dauerhaft festzuhalten.
 */
object Autostart {
    private const val TAG = "Autostart"
    private const val EXTRA_REASON = "tv.streamhub.autostart"

    /** Wie im Manifest (android:process). */
    private const val PROCESS_SUFFIX = ":autostart"

    /** So lange nach dem Hochfahren gilt eine Neustart-Meldung als echt. */
    internal const val JUST_BOOTED_MS = 10 * 60_000L

    /**
     * Ab Android 10 darf eine App nicht mehr aus dem Hintergrund nach vorn kommen - es sei denn, sie darf
     * "über anderen Apps einblenden". Ohne die Erlaubnis bleibt sie einfach im Hintergrund.
     */
    fun needsPermission(context: Context): Boolean =
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && !Settings.canDrawOverlays(context)

    /** Öffnet die Seite für die Erlaubnis; false = dieses Gerät hat keine. */
    fun openPermissionPage(context: Context): Boolean {
        val own = Uri.fromParts("package", context.packageName, null)
        return listOf(
            Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, own),
            Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION),
            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, own),
        ).any { page ->
            try {
                context.startActivity(page)
                true
            } catch (_: ActivityNotFoundException) {
                false
            } catch (_: SecurityException) {
                false
            }
        }
    }

    /** Einstellung übernehmen - bei jedem App-Start und bei jeder Änderung. */
    fun apply(context: Context, enabled: Boolean) {
        // Der Empfänger für den Neustart läuft, bevor die App ihre Einstellungen lesen könnte - der Schalter ist er selbst.
        context.packageManager.setComponentEnabledSetting(
            ComponentName(context, BootReceiver::class.java),
            if (enabled) PackageManager.COMPONENT_ENABLED_STATE_ENABLED else PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
            PackageManager.DONT_KILL_APP,
        )
        if (enabled) startWatching(context) else context.stopService(Intent(context, AutostartService::class.java))
    }

    internal fun startWatching(context: Context) {
        // Neuere Android-Versionen verbieten den Start aus dem Hintergrund (etwa beim nächtlichen
        // Programm-Import) - dann holt ihn der nächste App-Start nach.
        runCatching { ContextCompat.startForegroundService(context, Intent(context, AutostartService::class.java)) }
            .onFailure { Log.w(TAG, "Wächter nicht gestartet: $it") }
    }

    internal fun openApp(context: Context, reason: String) {
        if (isPlaying(context)) {
            Log.i(TAG, "$reason: Es spielt schon etwas, StreamHub bleibt im Hintergrund")
            return
        }
        // Gar nicht erst versuchen: Eine laufende App bekäme den Start sonst zugestellt, bliebe aber im Hintergrund.
        if (needsPermission(context)) {
            Log.w(TAG, "$reason: Erlaubnis zum Einblenden über anderen Apps fehlt")
            return
        }
        runCatching {
            context.startActivity(
                Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK).putExtra(EXTRA_REASON, reason),
            )
        }.onFailure { Log.w(TAG, "$reason: StreamHub ließ sich nicht öffnen: $it") }
    }

    /** Es spielt schon etwas anderes - Musik vom Handy oder eine App, mit deren Taste das Gerät geweckt wurde. */
    fun isPlaying(context: Context): Boolean =
        (context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager)?.isMusicActive == true

    /** Was StreamHub geöffnet hat ("Aufwachen", "Neustart"); null = kein Autostart. */
    fun reasonOf(intent: Intent?): String? = intent?.getStringExtra(EXTRA_REASON)

    /** true im Prozess des Wächters - dort bleibt alles, was zur App gehört, ungeladen. */
    fun isWatcherProcess(context: Context): Boolean {
        val name = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            Application.getProcessName()
        } else {
            val manager = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
            manager.runningAppProcesses?.firstOrNull { it.pid == Process.myPid() }?.processName
        }
        return name?.endsWith(PROCESS_SUFFIX) == true
    }
}

/** Nach dem Neustart des Geräts. Ab Werk abgeschaltet, siehe [Autostart.apply]. */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED) return
        Autostart.startWatching(context)
        // Die Shield schickt diese Meldung einer App auch nach deren Update noch einmal, mitten im Betrieb.
        if (SystemClock.elapsedRealtime() < Autostart.JUST_BOOTED_MS) Autostart.openApp(context, "Neustart")
    }
}
