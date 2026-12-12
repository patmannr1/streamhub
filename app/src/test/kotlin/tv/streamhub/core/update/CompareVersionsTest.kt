package tv.streamhub.core.update

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CompareVersionsTest {

    @Test
    fun zahlenweiseStattAlsText() {
        assertTrue(compareVersions("v1.10.0", "1.9.15") > 0)
        assertTrue(compareVersions("0.9.15", "v0.9.16") < 0)
    }

    @Test
    fun fehlendeStellenUndAnhaenge() {
        assertEquals(0, compareVersions("v1.0", "1.0.0"))
        assertEquals(0, compareVersions("1.2.0-beta", "1.2.0"))
    }
}
