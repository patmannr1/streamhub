package tv.streamhub.core.share

import android.net.Uri
import com.hierynomus.msdtyp.AccessMask
import com.hierynomus.msfscc.FileAttributes
import com.hierynomus.mssmb2.SMB2CreateDisposition
import com.hierynomus.mssmb2.SMB2ShareAccess
import com.hierynomus.security.bc.BCSecurityProvider
import com.hierynomus.smbj.SMBClient
import com.hierynomus.smbj.SmbConfig
import com.hierynomus.smbj.auth.AuthenticationContext
import com.hierynomus.smbj.session.Session
import com.hierynomus.smbj.share.DiskShare
import com.hierynomus.smbj.share.File
import tv.streamhub.core.security.ShareCredentials
import java.util.EnumSet
import java.util.concurrent.TimeUnit

/** Eintrag in einem Ordner der Freigabe. [path] relativ zur Freigabe, mit `/` getrennt. */
data class ShareEntry(
    val name: String,
    val path: String,
    val isFolder: Boolean,
    val size: Long,
) {
    val kind: ShareKind get() = if (isFolder) ShareKind.FOLDER else ShareKind.of(name)
}

enum class ShareKind {
    FOLDER, VIDEO, AUDIO, OTHER;

    companion object {
        private val VIDEO_EXT = setOf("mkv", "mp4", "m4v", "avi", "mov", "ts", "m2ts", "mts", "wmv", "webm", "mpg", "mpeg", "flv", "3gp")
        private val AUDIO_EXT = setOf("mp3", "flac", "m4a", "aac", "ogg", "oga", "opus", "wav", "wma", "alac")

        fun of(name: String): ShareKind = when (name.substringAfterLast('.', "").lowercase()) {
            in VIDEO_EXT -> VIDEO
            in AUDIO_EXT -> AUDIO
            else -> OTHER
        }
    }
}

/** Was man eintippt: `nas/filme`, `\\nas\filme\kinder` oder `smb://nas/filme` → Rechner, Freigabe, Unterordner. */
data class ShareAddress(val host: String, val share: String, val folder: String) {
    companion object {
        fun parse(input: String): ShareAddress? {
            val cleaned = input.trim()
                .removePrefix("smb://").removePrefix("SMB://")
                .replace('\\', '/')
                .trim('/')
            val parts = cleaned.split('/').filter { it.isNotBlank() }
            if (parts.size < 2) return null
            return ShareAddress(parts[0], parts[1], parts.drop(2).joinToString("/"))
        }
    }
}

/**
 * Zugriff auf EINE SMB-Freigabe (Windows-Freigabe, NAS) - fürs Durchblättern und für den Player.
 * Die Verbindung wird beim ersten Zugriff aufgebaut und wiederverwendet; reißt sie ab (NAS schläft,
 * WLAN weg), baut der nächste Zugriff sie neu auf.
 *
 * Abspieladressen haben die Form `smb://rechner/freigabe/pfad/zur/datei.mkv`; [SmbDataSource]
 * liest sie über diese Verbindung.
 */
object SmbShare {

    private val client by lazy {
        SMBClient(
            SmbConfig.builder()
                .withTimeout(20, TimeUnit.SECONDS)
                .withSoTimeout(30, TimeUnit.SECONDS)
                // Android bringt kein MD4 mit, das die NTLM-Anmeldung braucht - Bouncy Castle schon.
                .withSecurityProvider(BCSecurityProvider())
                .build(),
        )
    }

    @Volatile
    private var credentials: ShareCredentials? = null
    private var session: Session? = null
    private var disk: DiskShare? = null
    private val lock = Any()

    val isConfigured: Boolean get() = credentials != null

    fun configure(credentials: ShareCredentials?) {
        synchronized(lock) {
            if (credentials == this.credentials) return
            closeLocked()
            this.credentials = credentials
        }
    }

    /** Startordner: der Unterordner aus der eingegebenen Adresse ("" = oberste Ebene der Freigabe). */
    val rootPath: String get() = credentials?.let { ShareAddress.parse(it.address)?.folder }.orEmpty()

    /** Anmelden und den Startordner lesen - für die Einrichtung. Wirft mit verständlicher Meldung. */
    fun test(credentials: ShareCredentials): Int {
        val address = ShareAddress.parse(credentials.address)
            ?: throw IllegalArgumentException("Bitte Rechner und Freigabe angeben, z. B. nas/filme.")
        val connection = client.connect(address.host)
        connection.use {
            val session = it.authenticate(auth(credentials))
            val share = session.connectShare(address.share) as? DiskShare
                ?: throw IllegalArgumentException("\"${address.share}\" ist keine Ordner-Freigabe.")
            share.use { disk -> return disk.list(smbPath(address.folder)).size }
        }
    }

    fun list(path: String): List<ShareEntry> = withShare { share ->
        share.list(smbPath(path))
            .filter { it.fileName != "." && it.fileName != ".." && !it.fileName.startsWith(".") }
            .filter { it.fileAttributes and FileAttributes.FILE_ATTRIBUTE_HIDDEN.value == 0L }
            .map { info ->
                ShareEntry(
                    name = info.fileName,
                    path = if (path.isEmpty()) info.fileName else "$path/${info.fileName}",
                    isFolder = info.fileAttributes and FileAttributes.FILE_ATTRIBUTE_DIRECTORY.value != 0L,
                    size = info.endOfFile,
                )
            }
            .sortedWith(compareBy<ShareEntry>({ !it.isFolder }, { it.name.lowercase() }))
    }

    /** Datei zum Lesen öffnen - der Aufrufer schließt sie. */
    fun open(path: String): File = withShare { share ->
        share.openFile(
            smbPath(path),
            EnumSet.of(AccessMask.GENERIC_READ),
            null,
            SMB2ShareAccess.ALL,
            SMB2CreateDisposition.FILE_OPEN,
            null,
        )
    }

    /** Abspieladresse für einen Eintrag. */
    fun playbackUri(entry: ShareEntry): String? {
        val address = credentials?.let { ShareAddress.parse(it.address) } ?: return null
        val builder = Uri.Builder().scheme(SCHEME).authority(address.host).appendPath(address.share)
        entry.path.split('/').forEach { builder.appendPath(it) }
        return builder.build().toString()
    }

    /** Pfad in der Freigabe aus einer Abspieladresse (Rechner und Freigabe fallen weg). */
    fun pathOf(uri: Uri): String = uri.pathSegments.drop(1).joinToString("/")

    private fun <T> withShare(block: (DiskShare) -> T): T {
        // Ein Versuch mit der bestehenden Verbindung, bei einem Fehler einer mit einer neuen.
        val first = runCatching { block(shareLocked()) }
        first.getOrNull()?.let { return it }
        synchronized(lock) { closeLocked() }
        return block(shareLocked())
    }

    private fun shareLocked(): DiskShare = synchronized(lock) {
        disk?.takeIf { it.isConnected }?.let { return it }
        val creds = credentials ?: throw IllegalStateException("Keine Freigabe eingerichtet")
        val address = ShareAddress.parse(creds.address) ?: throw IllegalStateException("Ungültige Freigabe-Adresse")
        closeLocked()
        val session = client.connect(address.host).authenticate(auth(creds))
        this.session = session
        (session.connectShare(address.share) as DiskShare).also { disk = it }
    }

    private fun closeLocked() {
        runCatching { disk?.close() }
        runCatching { session?.connection?.close() }
        disk = null
        session = null
    }

    private fun auth(creds: ShareCredentials): AuthenticationContext =
        if (creds.username.isBlank()) {
            AuthenticationContext.guest()
        } else {
            // "DOMÄNE\name" oder "name" - ohne Domäne nimmt Windows den Rechner selbst.
            val domain = creds.username.substringBefore('\\', "").takeIf { it.isNotEmpty() }
            AuthenticationContext(creds.username.substringAfter('\\'), creds.password.toCharArray(), domain)
        }

    private fun smbPath(path: String) = path.replace('/', '\\')

    const val SCHEME = "smb"
}
