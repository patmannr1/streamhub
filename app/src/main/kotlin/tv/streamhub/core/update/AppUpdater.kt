package tv.streamhub.core.update

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.util.Log
import tv.streamhub.BuildConfig
import tv.streamhub.MainActivity
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit
import tv.streamhub.core.autostart.Autostart
import tv.streamhub.core.sync.RedisClient
import tv.streamhub.core.sync.SyncSettingsStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import java.security.MessageDigest

/**
 * Ein angebotenes Update. [changes] enthält alle Versionen zwischen der installierten und dieser,
 * neueste zuerst - leer, wenn beim Veröffentlichen nichts dazu hinterlegt wurde.
 */
data class AvailableUpdate(val versionCode: Int, val versionName: String, val changes: List<ReleaseNotes>)

sealed interface UpdateResult {
    /** Datei liegt beim Paketinstaller - als Nächstes fragt Android selbst nach. */
    data object Started : UpdateResult
    /** Ab Android 8 muss jede App einzeln Installationen erlaubt bekommen. */
    data object NeedsPermission : UpdateResult
    data class Failed(val message: String) : UpdateResult
}

/**
 * Selbst-Update über das Heimnetz: die neueste Version liegt im Redis auf dem Heimserver (dieselbe
 * Instanz wie der Geräteabgleich, abgelegt von tools/publish-update.sh), beide Geräte fragen beim
 * Start nach.
 *
 * Sicherheit: Redis hat kein Passwort, jeder im Heimnetz könnte dort etwas ablegen. Android
 * installiert ein Update aber nur, wenn es mit demselben Schlüssel signiert ist wie die installierte
 * App - eine untergeschobene Datei lehnt der Paketinstaller ab. Die Prüfsumme fängt zusätzlich
 * abgebrochene Übertragungen ab.
 *
 * Öffentliche Ausgabe ([BuildConfig.UPDATE_GITHUB_REPO] gesetzt): stattdessen das neueste Release
 * des GitHub-Projekts. Neuer ist es, wenn die Versionsnummer im Tag (`v1.2.0`) größer ist als die
 * installierte; installiert wird die erste .apk darin. Auch hier schützt die Signatur.
 */
class AppUpdater(
    private val context: Context,
    private val settingsStore: SyncSettingsStore,
    private val githubRepo: String = BuildConfig.UPDATE_GITHUB_REPO,
) {
    /** Gibt es überhaupt einen Weg zu Updates? (Heimserver oder GitHub) */
    suspend fun isAvailable(): Boolean = githubRepo.isNotBlank() || address() != null

    private val http by lazy {
        OkHttpClient.Builder().connectTimeout(15, TimeUnit.SECONDS).readTimeout(60, TimeUnit.SECONDS).build()
    }

    /** Aus der letzten GitHub-Abfrage: Adresse der .apk und (falls GitHub sie nennt) ihre Prüfsumme. */
    @Volatile
    private var githubAsset: Pair<String, String?>? = null

    fun installedVersionName(): String =
        runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName }.getOrNull().orEmpty()

    @Suppress("DEPRECATION")
    private fun installedVersionCode(): Long = runCatching {
        val info = context.packageManager.getPackageInfo(context.packageName, 0)
        if (Build.VERSION.SDK_INT >= 28) info.longVersionCode else info.versionCode.toLong()
    }.getOrDefault(0L)

    private suspend fun address(): Pair<String, Int>? =
        RedisClient.parseAddress(settingsStore.settings.first().address)

    /** null = keine neuere Version, oder der Server ist nicht erreichbar (kein Fehler fürs Fernsehen). */
    suspend fun check(): AvailableUpdate? = withContext(Dispatchers.IO) {
        if (githubRepo.isNotBlank()) return@withContext checkGithub()
        val (host, port) = address() ?: return@withContext null
        runCatching {
            RedisClient(host, port).use { redis ->
                val code = redis.get(KEY_VERSION_CODE)?.trim()?.toIntOrNull() ?: return@use null
                if (code <= installedVersionCode()) return@use null
                val name = redis.get(KEY_VERSION_NAME)?.trim()?.takeIf { it.isNotEmpty() } ?: code.toString()
                // Ganze CHANGELOG.md (seit publish-update.sh sie mit ablegt): so sieht auch, wer
                // Versionen übersprungen hat, alles dazwischen. Ältere Updates haben nur "notes".
                val changelog = runCatching { redis.get(KEY_CHANGELOG) }.getOrNull()
                AvailableUpdate(
                    versionCode = code,
                    versionName = name,
                    changes = collectReleaseNotes(
                        entries = changelog?.let(::parseChangelog).orEmpty(),
                        installed = installedVersionName(),
                        offered = name,
                        latestNotes = redis.get(KEY_NOTES),
                    ),
                )
            }
        }.onFailure { Log.w(TAG, "Update-Prüfung fehlgeschlagen", it) }.getOrNull()
    }

    suspend fun downloadAndInstall(): UpdateResult = withContext(Dispatchers.IO) {
        if (Build.VERSION.SDK_INT >= 26 && !context.packageManager.canRequestPackageInstalls()) {
            return@withContext UpdateResult.NeedsPermission
        }
        val (apk, expectedSha) = if (githubRepo.isNotBlank()) {
            val (url, sha) = githubAsset ?: return@withContext UpdateResult.Failed("Bitte zuerst nach Updates suchen")
            runCatching {
                http.newCall(Request.Builder().url(url).build()).execute().use { response ->
                    if (!response.isSuccessful) throw IllegalStateException("GitHub antwortet mit ${response.code}")
                    response.body?.bytes() to sha
                }
            }.getOrElse { return@withContext UpdateResult.Failed("Download fehlgeschlagen: ${it.message}") }
        } else {
            val (host, port) = address() ?: return@withContext UpdateResult.Failed("Keine Server-Adresse eingestellt")
            runCatching {
                RedisClient(host, port, timeoutMs = DOWNLOAD_TIMEOUT_MS).use { redis -> redis.getBytes(KEY_APK) to redis.get(KEY_SHA256) }
            }.getOrElse { return@withContext UpdateResult.Failed("Server nicht erreichbar: ${it.message}") }
        }
        if (apk == null) return@withContext UpdateResult.Failed("Auf dem Server liegt keine App-Datei")
        if (expectedSha != null && sha256(apk) != expectedSha.trim().lowercase()) {
            return@withContext UpdateResult.Failed("Die Datei kam unvollständig an - bitte noch einmal versuchen")
        }

        runCatching {
            val installer = context.packageManager.packageInstaller
            val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL)
                .apply { setAppPackageName(context.packageName) }
            val sessionId = installer.createSession(params)
            installer.openSession(sessionId).use { session ->
                session.openWrite("streamhub.apk", 0, apk.size.toLong()).use { out ->
                    out.write(apk)
                    session.fsync(out)
                }
                // MUTABLE: der Paketinstaller trägt Status und Bestätigungsdialog in den Intent ein.
                val flags = PendingIntent.FLAG_UPDATE_CURRENT or
                    (if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0)
                val callback = PendingIntent.getBroadcast(
                    context,
                    sessionId,
                    Intent(context, UpdateStatusReceiver::class.java),
                    flags,
                )
                session.commit(callback.intentSender)
            }
            UpdateResult.Started
        }.getOrElse { UpdateResult.Failed("Installation nicht möglich: ${it.message}") }
    }

    /** Öffnet die Systemseite, auf der man StreamHub Installationen erlaubt (Android 8+). */
    fun openInstallPermissionSettings() {
        if (Build.VERSION.SDK_INT < 26) return
        runCatching {
            context.startActivity(
                Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${context.packageName}"))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
        }
    }

    /** Neuestes Release bei GitHub - null, wenn es nicht neuer ist oder keine .apk enthält. */
    private fun checkGithub(): AvailableUpdate? = runCatching {
        val request = Request.Builder()
            .url("https://api.github.com/repos/$githubRepo/releases/latest")
            .header("Accept", "application/vnd.github+json")
            .build()
        http.newCall(request).execute().use { response ->
            if (!response.isSuccessful) return@use null
            val release = Json.parseToJsonElement(response.body?.string().orEmpty()).jsonObject
            val tag = release["tag_name"]?.jsonPrimitive?.contentOrNull ?: return@use null
            if (compareVersions(tag, installedVersionName()) <= 0) return@use null
            val asset = release["assets"]?.jsonArray?.map { it.jsonObject }
                ?.firstOrNull { it["name"]?.jsonPrimitive?.contentOrNull.orEmpty().endsWith(".apk", ignoreCase = true) }
                ?: return@use null
            val url = asset["browser_download_url"]?.jsonPrimitive?.contentOrNull ?: return@use null
            // "sha256:…" - neuere GitHub-Antworten nennen die Prüfsumme der Datei mit.
            val sha = asset["digest"]?.jsonPrimitive?.contentOrNull?.removePrefix("sha256:")
            githubAsset = url to sha
            val name = tag.removePrefix("v")
            AvailableUpdate(
                // GitHub kennt keinen versionCode - verglichen wird über die Versionsnummer im Tag.
                versionCode = 0,
                versionName = name,
                changes = collectReleaseNotes(
                    entries = githubReleaseNotes(),
                    installed = installedVersionName(),
                    offered = name,
                    latestNotes = release["body"]?.jsonPrimitive?.contentOrNull,
                ),
            )
        }
    }.onFailure { Log.w(TAG, "GitHub-Update-Prüfung fehlgeschlagen", it) }.getOrNull()

    /**
     * Texte der letzten GitHub-Releases - für alle Versionen, die seit der installierten dazugekommen
     * sind. Entwürfe und Vorabversionen zählen nicht (die bietet auch "latest" nicht an). Geht die
     * Abfrage schief, bleibt es beim Text des neuesten Release.
     */
    private fun githubReleaseNotes(): List<ReleaseNotes> = runCatching {
        val request = Request.Builder()
            .url("https://api.github.com/repos/$githubRepo/releases?per_page=$GITHUB_RELEASES_PAGE")
            .header("Accept", "application/vnd.github+json")
            .build()
        http.newCall(request).execute().use { response ->
            if (!response.isSuccessful) return@use emptyList<ReleaseNotes>()
            Json.parseToJsonElement(response.body?.string().orEmpty()).jsonArray.mapNotNull { element ->
                val release = element.jsonObject
                val draft = release["draft"]?.jsonPrimitive?.contentOrNull == "true"
                val prerelease = release["prerelease"]?.jsonPrimitive?.contentOrNull == "true"
                if (draft || prerelease) return@mapNotNull null
                val tag = release["tag_name"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
                val body = release["body"]?.jsonPrimitive?.contentOrNull.orEmpty()
                ReleaseNotes(tag.removePrefix("v").removePrefix("V"), cleanNotes(body))
            }
        }
    }.onFailure { Log.w(TAG, "GitHub-Änderungsliste nicht geladen", it) }.getOrDefault(emptyList())

    private fun sha256(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

    companion object {
        private const val TAG = "AppUpdater"
        const val KEY_VERSION_CODE = "streamhub:update:versionCode"
        const val KEY_VERSION_NAME = "streamhub:update:versionName"
        const val KEY_NOTES = "streamhub:update:notes"
        /** Die ganze CHANGELOG.md, abgelegt von tools/publish-update.sh. */
        const val KEY_CHANGELOG = "streamhub:update:changelog"
        const val KEY_APK = "streamhub:update:apk"
        const val KEY_SHA256 = "streamhub:update:sha256"
        private const val DOWNLOAD_TIMEOUT_MS = 30_000
        /** Wer mehr als so viele Releases übersprungen hat, sieht die ältesten nicht mehr. */
        private const val GITHUB_RELEASES_PAGE = 30
    }
}

/** Antwort des Paketinstallers: verlangt er eine Bestätigung, deren Dialog zeigen. */
class UpdateStatusReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, Int.MIN_VALUE)) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                @Suppress("DEPRECATION")
                val confirm = intent.getParcelableExtra<Intent>(Intent.EXTRA_INTENT) ?: return
                context.startActivity(confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }
            PackageInstaller.STATUS_SUCCESS -> Unit
            else -> Log.w(
                "AppUpdater",
                "Update nicht installiert ($status): ${intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE)}",
            )
        }
    }
}

/**
 * Nach dem Update ist die App beendet - Android startet sie nicht von selbst neu. Dieser Empfänger
 * holt sie wieder nach vorn (wo das System es erlaubt; sonst öffnet man sie einfach neu).
 */
class PackageReplacedReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        // Von außen eingespielt, während eine andere App spielt: nicht dazwischenplatzen.
        if (intent.action != Intent.ACTION_MY_PACKAGE_REPLACED || Autostart.isPlaying(context)) return
        runCatching {
            context.startActivity(Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    }
}

/**
 * "v1.10.2" gegen "1.9.15": Zahl für Zahl, fehlende Stellen zählen als 0. Anhänge wie "-beta"
 * werden ignoriert. > 0 = [a] ist neuer.
 */
internal fun compareVersions(a: String, b: String): Int {
    fun parts(v: String) = v.trim().removePrefix("v").removePrefix("V").substringBefore('-').substringBefore('+')
        .split('.').map { it.toIntOrNull() ?: 0 }
    val x = parts(a)
    val y = parts(b)
    for (i in 0 until maxOf(x.size, y.size)) {
        val diff = x.getOrElse(i) { 0 }.compareTo(y.getOrElse(i) { 0 })
        if (diff != 0) return diff
    }
    return 0
}
