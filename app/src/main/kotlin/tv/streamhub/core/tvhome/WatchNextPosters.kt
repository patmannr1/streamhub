package tv.streamhub.core.tvhome

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.ParcelFileDescriptor
import java.io.File
import java.io.FileNotFoundException

/**
 * Gibt dem Startbildschirm des Fernsehers die Bilder zu [WatchNextRow]. Muss offen für andere Apps
 * sein - welche den Startbildschirm stellt, ist je nach Gerät verschieden. Herausgegeben werden nur
 * die Bilder aus dem eigenen Ordner, nur zum Lesen, unter nicht zu erratenden Namen.
 */
class WatchNextPosters : ContentProvider() {
    override fun onCreate(): Boolean = true

    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
        val name = uri.lastPathSegment?.takeIf(NAME::matches)
        if (mode != "r" || name == null) throw FileNotFoundException(uri.toString())
        return ParcelFileDescriptor.open(File(folder(context!!), name), ParcelFileDescriptor.MODE_READ_ONLY)
    }

    override fun getType(uri: Uri): String = "image/jpeg"
    override fun query(uri: Uri, projection: Array<String>?, selection: String?, args: Array<String>?, sort: String?): Cursor? = null
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun update(uri: Uri, values: ContentValues?, selection: String?, args: Array<String>?): Int = 0
    override fun delete(uri: Uri, selection: String?, args: Array<String>?): Int = 0

    companion object {
        private val NAME = Regex("[0-9a-f]{64}\\.jpg")

        fun folder(context: Context): File = File(context.filesDir, "tv-startseite").apply { mkdirs() }

        /** Gleiche Endung wie im Manifest. */
        fun uri(context: Context, name: String): Uri =
            Uri.Builder().scheme("content").authority("${context.packageName}.tvstartseite").appendPath(name).build()

        /** null = kein lesbares Bild. */
        fun isLandscape(file: File): Boolean? {
            val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(file.path, options)
            return if (options.outWidth > 0 && options.outHeight > 0) options.outWidth > options.outHeight else null
        }
    }
}
