package tv.streamhub.core.backup

import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BackupCryptoTest {
    private fun messageOf(text: String, password: String): String =
        try {
            BackupCrypto.open(text, password)
            error("hätte scheitern müssen")
        } catch (e: BackupException) {
            e.message
        }

    @Test fun keyMatchesTheStandard() {
        // RFC 7914, Abschnitt 11 (die ersten 32 Byte).
        assertEquals(
            "55ac046e56e3089fec1691c22544b605f94185216dde0465e68b9d57c20dacbc",
            BackupCrypto.deriveKey("passwd".toByteArray(), "salt".toByteArray(), 1).joinToString("") { "%02x".format(it) },
        )
        val salt = ByteArray(16) { it.toByte() }
        val expected = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
            .generateSecret(PBEKeySpec("Weihnachten24".toCharArray(), salt, 1_000, 256)).encoded
        assertArrayEquals(expected, BackupCrypto.deriveKey("Weihnachten24".toByteArray(), salt, 1_000))
    }

    @Test fun roundTripHidesEverything() {
        val plain = """{"password":"geheim123","name":"Müller 🎬"}"""
        val sealed = BackupCrypto.seal(plain, "sommer-2026")
        assertEquals(plain, BackupCrypto.open(sealed, "sommer-2026"))
        assertEquals("Byte-Order-Marke und Leerzeichen stören nicht", plain, BackupCrypto.open("\uFEFF$sealed\n", "sommer-2026"))
        assertTrue(BackupCrypto.MARKER in sealed)
        assertFalse("geheim123" in sealed)
        assertNotEquals("jedes Mal neues Salz", sealed, BackupCrypto.seal(plain, "sommer-2026"))
    }

    @Test fun umlautsMayBeComposedOrNot() {
        assertEquals("x", BackupCrypto.open(BackupCrypto.seal("x", "f\u00fcrdich"), "fu\u0308rdich"))
    }

    @Test fun explainsWhatIsWrong() {
        val sealed = BackupCrypto.seal("inhalt", "richtig-1")
        assertTrue("Passwort" in messageOf(sealed, "falsch-12"))
        assertTrue("Passwort" in messageOf(sealed, ""))
        val data = sealed.substringAfter("\"daten\":\"").first()
        val broken = sealed.replace("\"daten\":\"$data", "\"daten\":\"${if (data == 'A') 'B' else 'A'}")
        assertTrue("beschädigt" in messageOf(broken, "richtig-1"))
        assertTrue("beschädigt" in messageOf(sealed.replace("\"iv\":\"", "\"iv\":\"!"), "richtig-1"))
        assertTrue("beschädigt" in messageOf(sealed.replace("200000", "999999999"), "richtig-1"))
        assertTrue("neueren" in messageOf(sealed.replace("\"format\":1", "\"format\":2"), "richtig-1"))
        listOf("", "irgendein Text", "{}", "[1]", sealed.dropLast(20), sealed.replace(BackupCrypto.MARKER, "Anderes")).forEach {
            assertEquals("Das ist keine StreamHub-Sicherung.", messageOf(it, "richtig-1"))
        }
    }
}
