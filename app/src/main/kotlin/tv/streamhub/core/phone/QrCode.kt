package tv.streamhub.core.phone

import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel

/** QR-Code als Quadrat aus [size] × [size] Feldern, ohne den weißen Rand (siehe [QUIET]). */
class QrCode private constructor(val size: Int, private val dark: BooleanArray) {
    fun isDark(x: Int, y: Int): Boolean = dark[y * size + x]

    companion object {
        /** So viele Felder Rand verlangt die Norm ringsum - ohne ihn erkennen viele Kameras nichts. */
        const val QUIET = 4

        fun of(text: String): QrCode {
            val hints = mapOf(EncodeHintType.MARGIN to 0, EncodeHintType.ERROR_CORRECTION to ErrorCorrectionLevel.M)
            // Größe 0: ein Punkt je Feld - vergrößert wird erst beim Zeichnen.
            val matrix = QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, 0, 0, hints)
            return QrCode(matrix.width, BooleanArray(matrix.width * matrix.width) { matrix.get(it % matrix.width, it / matrix.width) })
        }
    }
}
