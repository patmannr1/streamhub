package tv.streamhub.core.livetv

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class M3uParserTest {

    private fun parse(text: String) = M3uParser.parse(text.reader().buffered())

    @Test
    fun liestKopfSenderUndGruppen() {
        val list = parse(
            """
            ﻿#EXTM3U url-tvg="http://epg.example/guide.xml.gz,http://zweite.xml"
            #EXTINF:-1 tvg-id="das.erste" tvg-logo="http://logo/1.png" group-title="Deutschland",Das Erste HD
            http://tv.example/live/1.ts
            #EXTINF:-1,Ohne Gruppe, mit Komma
            #EXTGRP:Nachrichten
            http://tv.example/live/2.m3u8
            #EXTINF:-1 group-title="Filme",Ein Film
            http://tv.example/movie/3.mkv
            """.trimIndent(),
        )
        assertEquals("http://epg.example/guide.xml.gz", list.epgUrl)
        assertEquals(2, list.entries.size)
        val first = list.entries[0]
        assertEquals("Das Erste HD", first.name)
        assertEquals("Deutschland", first.group)
        assertEquals("das.erste", first.tvgId)
        assertEquals("http://logo/1.png", first.logo)
        val second = list.entries[1]
        assertEquals("mit Komma", second.name)
        assertEquals("Nachrichten", second.group)
        assertNull(second.tvgId)
    }

    @Test
    fun kommaImAttributTrenntNichtDenNamen() {
        val list = parse("#EXTM3U\n#EXTINF:-1 group-title=\"A, B\",Sender\nhttp://x/1\n")
        assertEquals("Sender", list.entries.single().name)
        assertEquals("A, B", list.entries.single().group)
    }

    @Test
    fun feste_Nummer_weicht_bei_Kollision_aus() {
        val id = M3uParser.stableId("http://x/1", emptySet())
        assertEquals(id, M3uParser.stableId("http://x/1", emptySet()))
        assertEquals(id + 1, M3uParser.stableId("http://x/1", setOf(id)))
    }
}
