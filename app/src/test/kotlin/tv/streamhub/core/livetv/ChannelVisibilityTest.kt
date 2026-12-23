package tv.streamhub.core.livetv

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import tv.streamhub.core.database.ListPrefEntity
import tv.streamhub.core.database.LiveChannelEntity
import tv.streamhub.core.provider.ProviderIds

class ChannelVisibilityTest {

    @Test
    fun separatorsAsProvidersWriteThem() {
        listOf(
            "*** WatchHD - Kids ***",
            "*** WatchHD Ex-Yu",
            "*** WatchHD DAZN NFL GUIDE***",
            "**** |EXYU| SRBIJA ****",
            "##########   UKRAINE   ##########",
            "TR: +++ Doku / Serien  / Movies +++",
            "  --- SPORT ---",
            "===== DE | KINO =====",
            "▬▬▬ BUNDESLIGA ▬▬▬",
            "* * * MUSIK * * *",
            "|DE| ###### SKY ######",
            "[AT] ---- ORF ----",
            "== KIDS ==",
            "★★ TOP ★★",
            "●●● NEWS",
            "----------",
        ).forEach { assertTrue(it, ChannelSeparators.matches(it)) }
    }

    @Test
    fun realChannelsStay() {
        listOf(
            "DE: ZDF HD (Sat)",
            "TR: SPOR SMART HD++",
            "DE: ProSieben MAXX",
            "FR: CANAL+ SPORT 360",
            "DE: RTL+ Event 1",
            "|DE| RTL HD",
            "[AT] ORF 1",
            "DE: S*HOT",
            "+1 TV",
            "24/7: Two and a Half Men",
            "ES: #0 HD",
            "UK: 4* Movies **",
            "DE - SKY - CINEMA",
            "★ DE: Sky Sport ★",
            "",
        ).forEach { assertFalse(it, ChannelSeparators.matches(it)) }
    }

    @Test
    fun switchBringsSeparatorsBack() {
        val groups = ChannelGrouping.group(listOf(channel(1, "*** SPORT ***"), channel(2, "DE: DAZN 1"), channel(3, "DE: Eurosport 1")))
        fun shown(visibility: ChannelVisibility) = groups.filter(visibility::shows).map { it.best.streamId }
        val hiddenByHand = setOf(ListPrefEntity.channelKey(groups[1].key))
        assertEquals(listOf(2, 3), shown(ChannelVisibility(emptySet(), hideSeparators = true)))
        assertEquals(listOf(1, 2, 3), shown(ChannelVisibility(emptySet(), hideSeparators = false)))
        assertEquals(listOf(1, 3), shown(ChannelVisibility(hiddenByHand, hideSeparators = false)))
        assertEquals(listOf(3), shown(ChannelVisibility(hiddenByHand, hideSeparators = true)))
    }

    @Test
    fun twinsCarryTheirProvider() {
        val second = checkNotNull(ProviderIds.id(1, 7))
        val groups = ChannelGrouping.group(listOf(channel(7, "DE: ZDF HD"), channel(second, "DE: ZDF HD"), channel(8, "DE: ARD HD")))
        val labels = mapOf(0 to "Erster", 1 to "Zweiter")
        assertEquals(
            listOf("DE: ZDF HD · Erster", "DE: ZDF HD · Zweiter", "DE: ARD HD"),
            ChannelGrouping.markTwins(groups, labels).map { it.label },
        )
        // Der eigentliche Name bleibt: er steht im Verlauf und wird vorgelesen.
        assertEquals("DE: ZDF HD", ChannelGrouping.markTwins(groups, labels).first().displayName)
        assertEquals(groups, ChannelGrouping.markTwins(groups, emptyMap()))
    }

    private fun channel(id: Int, name: String) =
        LiveChannelEntity(streamId = id, name = name, categoryId = "1", streamIcon = null, num = id)
}
