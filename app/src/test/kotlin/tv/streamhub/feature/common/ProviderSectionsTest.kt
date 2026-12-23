package tv.streamhub.feature.common

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ProviderSectionsTest {

    private val labels = mapOf(0 to "Erster", 1 to "Zweiter")

    private fun index(categories: List<String>, labels: Map<Int, String>, wanted: String, pinned: Set<String> = emptySet()) =
        providerSectionIndex(categories, labels, { it }, { it in pinned }, wanted)

    @Test
    fun oneProviderHasNoHeadings() {
        assertEquals(1, index(listOf("10", "11", "12"), emptyMap(), "11"))
        assertNull(index(listOf("10"), emptyMap(), "99"))
    }

    @Test
    fun headingsCount() {
        val categories = listOf("11", "10", "@1:10", "@1:11")
        assertEquals(1, index(categories, labels, "11"))
        assertEquals(2, index(categories, labels, "10"))
        // Zwei Überschriften und zwei Kategorien des ersten Anbieters davor.
        assertEquals(4, index(categories, labels, "@1:10"))
        assertEquals(5, index(categories, labels, "@1:11"))
    }

    @Test
    fun pinnedOnesStandAboveTheHeadings() {
        val categories = listOf("@1:11", "10", "11", "@1:10")
        val pinned = setOf("@1:11")
        assertEquals(0, index(categories, labels, "@1:11", pinned))
        assertEquals(2, index(categories, labels, "10", pinned))
        assertEquals(5, index(categories, labels, "@1:10", pinned))
    }
}
