package tv.streamhub.core.share

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ShareAddressTest {

    @Test
    fun verstehtAlleSchreibweisen() {
        val expected = ShareAddress("nas", "video", "kinder/serien")
        assertEquals(expected, ShareAddress.parse("nas/video/kinder/serien"))
        assertEquals(expected, ShareAddress.parse("""\\nas\video\kinder\serien\"""))
        assertEquals(expected, ShareAddress.parse("smb://nas/video/kinder/serien/"))
        assertEquals(ShareAddress("192.168.1.20", "filme", ""), ShareAddress.parse(" 192.168.1.20/filme "))
    }

    @Test
    fun ohneFreigabeUngueltig() {
        assertNull(ShareAddress.parse("nas"))
        assertNull(ShareAddress.parse(""))
    }

    @Test
    fun dateiartNachEndung() {
        assertEquals(ShareKind.VIDEO, ShareKind.of("Film.MKV"))
        assertEquals(ShareKind.AUDIO, ShareKind.of("lied.flac"))
        assertEquals(ShareKind.OTHER, ShareKind.of("cover.jpg"))
    }
}
