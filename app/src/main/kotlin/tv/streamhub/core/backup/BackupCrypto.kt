package tv.streamhub.core.backup

import java.io.ByteArrayOutputStream
import java.io.IOException
import java.security.GeneralSecurityException
import java.security.SecureRandom
import java.text.Normalizer
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec
import kotlin.experimental.xor
import kotlin.io.encoding.Base64
import kotlin.io.encoding.ExperimentalEncodingApi
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/** Einspielen geht nicht - [message] steht so auf dem Handy. */
class BackupException(override val message: String) : Exception(message)

/**
 * Hülle der Sicherungsdatei. In ihr stehen Zugangsdaten, deshalb gibt es sie nur verschlüsselt:
 * AES-256-GCM, der Schlüssel entsteht aus dem Passwort (PBKDF2 mit HMAC-SHA256). Ein falsches
 * Passwort und eine veränderte Datei fallen beide an der Prüfsumme auf.
 */
@OptIn(ExperimentalEncodingApi::class)
object BackupCrypto {
    /** Kennung in der Datei - die Handy-Seite erkennt daran falsche Dateien, bevor sie sie schickt. */
    const val MARKER = "StreamHub-Sicherung"
    const val MIN_PASSWORD = 8

    private const val FORMAT = 1

    /** Rund eine Sekunde auf einem langsamen Stick - bremst das Durchprobieren von Passwörtern. */
    private const val ITERATIONS = 200_000
    private const val MAX_ITERATIONS = 2_000_000
    private const val SALT_BYTES = 16
    private const val IV_BYTES = 12
    private const val TAG_BITS = 128
    private const val MAX_PLAIN_BYTES = 32 * 1024 * 1024

    @Serializable
    private class Envelope(
        val art: String,
        val format: Int,
        @SerialName("runden") val iterations: Int,
        @SerialName("salz") val salt: String,
        val iv: String,
        @SerialName("daten") val data: String,
    )

    private val json = Json { ignoreUnknownKeys = true }

    fun seal(plain: String, password: String): String {
        val random = SecureRandom()
        val salt = ByteArray(SALT_BYTES).also(random::nextBytes)
        val iv = ByteArray(IV_BYTES).also(random::nextBytes)
        val packed = ByteArrayOutputStream().also { out -> GZIPOutputStream(out).use { it.write(plain.toByteArray()) } }.toByteArray()
        val sealed = cipher(Cipher.ENCRYPT_MODE, password, salt, iv, ITERATIONS).doFinal(packed)
        return json.encodeToString(
            Envelope(MARKER, FORMAT, ITERATIONS, Base64.UrlSafe.encode(salt), Base64.UrlSafe.encode(iv), Base64.UrlSafe.encode(sealed)),
        )
    }

    /** @throws BackupException mit einer Erklärung für den Nutzer */
    fun open(text: String, password: String): String {
        if (password.isEmpty()) throw BackupException("Bitte das Passwort der Sicherung eingeben.")
        // SerializationException ist eine IllegalArgumentException - genau wie kaputtes Base64.
        val envelope = try {
            json.decodeFromString<Envelope>(text.trim().removePrefix("\uFEFF")).takeIf { it.art == MARKER }
        } catch (e: IllegalArgumentException) {
            null
        } ?: throw BackupException("Das ist keine StreamHub-Sicherung.")
        if (envelope.format > FORMAT) {
            throw BackupException("Diese Sicherung stammt aus einer neueren StreamHub-Version. Bitte erst die App hier aktualisieren.")
        }
        if (envelope.iterations !in 1..MAX_ITERATIONS) throw BackupException(DAMAGED)
        try {
            val salt = Base64.UrlSafe.decode(envelope.salt)
            val iv = Base64.UrlSafe.decode(envelope.iv)
            val sealed = Base64.UrlSafe.decode(envelope.data)
            return unpack(cipher(Cipher.DECRYPT_MODE, password, salt, iv, envelope.iterations).doFinal(sealed))
        } catch (e: GeneralSecurityException) {
            throw BackupException("Das Passwort passt nicht zu dieser Sicherung, oder die Datei ist beschädigt.")
        } catch (e: IllegalArgumentException) {
            throw BackupException(DAMAGED)
        } catch (e: IOException) {
            throw BackupException(DAMAGED)
        }
    }

    private const val DAMAGED = "Die Sicherungsdatei ist beschädigt."

    private fun unpack(packed: ByteArray): String = GZIPInputStream(packed.inputStream()).use { input ->
        val out = ByteArrayOutputStream()
        val buffer = ByteArray(16 * 1024)
        while (true) {
            val count = input.read(buffer)
            if (count < 0) break
            out.write(buffer, 0, count)
            if (out.size() > MAX_PLAIN_BYTES) throw IOException("zu groß")
        }
        out.toByteArray().toString(Charsets.UTF_8)
    }

    private fun cipher(mode: Int, password: String, salt: ByteArray, iv: ByteArray, iterations: Int): Cipher {
        // Ein ä kann als ein Zeichen oder als a mit Punkten ankommen - je nach Handy.
        val secret = Normalizer.normalize(password, Normalizer.Form.NFC).toByteArray()
        return Cipher.getInstance("AES/GCM/NoPadding").apply {
            init(mode, SecretKeySpec(deriveKey(secret, salt, iterations), "AES"), GCMParameterSpec(TAG_BITS, iv))
        }
    }

    /** PBKDF2-HMAC-SHA256 für genau 32 Byte - Android bringt es erst ab Version 8 fertig mit. */
    internal fun deriveKey(password: ByteArray, salt: ByteArray, iterations: Int): ByteArray {
        val mac = Mac.getInstance("HmacSHA256").apply { init(SecretKeySpec(password, "HmacSHA256")) }
        mac.update(salt)
        val round = mac.doFinal(byteArrayOf(0, 0, 0, 1))
        val key = round.copyOf()
        repeat(iterations - 1) {
            mac.update(round)
            mac.doFinal(round, 0)
            for (i in key.indices) key[i] = key[i] xor round[i]
        }
        return key
    }
}
