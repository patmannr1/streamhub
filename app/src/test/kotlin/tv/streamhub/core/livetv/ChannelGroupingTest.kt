package tv.streamhub.core.livetv

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ChannelGroupingTest {

    @Test
    fun archiveKeyMatchesSameChannelAcrossCategories() {
        assertEquals("de: welt", ChannelGrouping.archiveKey("DE: WELT HD (HEVC)"))
        assertEquals("de: welt", ChannelGrouping.archiveKey("DE: Welt HD"))
        assertEquals("de: welt der wunder", ChannelGrouping.archiveKey("DE: Welt der Wunder"))
    }

    @Test
    fun archiveKeyTreatsAmpersandAndPlusAlike() {
        assertEquals("crime investigation", ChannelGrouping.archiveKey("Crime+Investigation"))
        assertEquals("crime investigation", ChannelGrouping.archiveKey("Crime & Investigation"))
    }

    @Test
    fun qualifierOnlyForQualityLabels() {
        assertEquals("Web 1080p", ChannelGrouping.qualifier("DE: ZDF HD (Web 1080p)"))
        assertEquals("low bit", ChannelGrouping.qualifier("DE: ZDF (low bit)"))
        assertEquals("HEVC/H265", ChannelGrouping.qualifier("DE: ZDF (HEVC/H265)"))
        assertNull(ChannelGrouping.qualifier("DE: ORF 1 (Österreich)"))
        assertEquals("de: zdf hd", ChannelGrouping.groupKey("DE: ZDF HD (Sat)"))
        assertEquals("de: orf 1 (österreich)", ChannelGrouping.groupKey("DE: ORF 1 (Österreich)"))
    }
}
