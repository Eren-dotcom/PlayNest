package com.playnest.player.subtitles

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SubtitleParserTest {
    @Test
    fun `parses SRT cues and multiline text`() {
        val parsed = SubtitleParser.parseAuto(
            "1\n00:00:01,000 --> 00:00:03,500\nHello\nworld\n\n" +
                "2\n00:00:04,000 --> 00:00:05,000\nNext\n",
        )

        assertEquals(SubtitleFormat.SRT, parsed.format)
        assertEquals(2, parsed.cues.size)
        assertEquals(1_000L, parsed.cues[0].startMs)
        assertEquals(3_500L, parsed.cues[0].endMs)
        assertEquals("Hello\nworld", parsed.cues[0].text)
    }

    @Test
    fun `parses WebVTT header and minute timestamps`() {
        val parsed = SubtitleParser.parseAuto(
            "WEBVTT\n\n00:01.250 --> 00:03.000\nA local caption\n",
        )

        assertEquals(SubtitleFormat.VTT, parsed.format)
        assertEquals(1, parsed.cues.size)
        assertEquals(1_250L, parsed.cues.single().startMs)
        assertEquals(3_000L, parsed.cues.single().endMs)
    }

    @Test
    fun `parses ASS dialogue with commas and override tags`() {
        val parsed = SubtitleParser.parseAuto(
            "[Script Info]\nTitle: test\n[V4+ Styles]\nFormat: Name, Fontname\n" +
                "[Events]\nFormat: Layer, Start, End, Style, Name, MarginL, MarginR, MarginV, Effect, Text\n" +
                "Dialogue: 0,0:00:01.50,0:00:04.25,Default,,0,0,0,,{\\i1}Hello, world\\Nsecond line\n",
        )

        assertEquals(SubtitleFormat.ASS, parsed.format)
        assertEquals(1, parsed.cues.size)
        assertEquals(1_500L, parsed.cues.single().startMs)
        assertEquals(4_250L, parsed.cues.single().endMs)
        assertEquals("Hello, world\nsecond line", parsed.cues.single().text)
    }

    @Test
    fun `offset and active cues follow playback position`() {
        val parsed = SubtitleParser.parseAuto("1\n00:00:02,000 --> 00:00:04,000\nHello\n")

        assertTrue(SubtitleParser.activeCues(parsed, 1_500L).isEmpty())
        assertEquals(1, SubtitleParser.activeCues(parsed, 2_500L, offsetMs = -500L).size)
        assertTrue(SubtitleParser.activeCues(parsed, 4_000L).isEmpty())
        assertEquals("Hello", SubtitleParser.adjacentCue(parsed, 1_000L, 0L, 1)?.text)
    }

    @Test
    fun `previous and next cue navigation uses playback position`() {
        val parsed = SubtitleParser.parseAuto(
            "1\n00:00:01,000 --> 00:00:02,000\nFirst\n\n" +
                "2\n00:00:03,000 --> 00:00:04,000\nSecond\n",
        )

        assertEquals("First", SubtitleParser.adjacentCue(parsed, 2_500L, 0L, -1)?.text)
        assertEquals("Second", SubtitleParser.adjacentCue(parsed, 2_500L, 0L, 1)?.text)
        assertEquals(3_000L, SubtitleParser.adjacentCue(parsed, 2_000L, -500L, 1)?.startMs)
    }

    @Test
    fun `timestamp validation rejects malformed values`() {
        assertEquals(3_723_004L, SubtitleParser.parseTimestamp("01:02:03.004"))
        assertNull(SubtitleParser.parseTimestamp("00:99:00,000"))
        assertNull(SubtitleParser.parseTimestamp("not a timestamp"))
        assertNull(SubtitleParser.parseTimestamp("+1:00:00,000"))
        assertNull(SubtitleParser.parseTimestamp("00:+1:00,000"))
        assertNull(SubtitleParser.parseTimestamp("9223372036854775807:00:00,000"))
    }

    @Test
    fun `SRT and VTT output round trip`() {
        val cues = listOf(SubtitleCue(1_000L, 2_500L, "Hello"))
        val srt = SubtitleParser.toSrt(cues)
        val vtt = SubtitleParser.toVtt(cues)

        assertEquals(cues, SubtitleParser.parseAuto(srt).cues)
        assertEquals(cues, SubtitleParser.parseAuto(vtt).cues)
        assertTrue(vtt.startsWith("WEBVTT"))
        assertTrue(vtt.contains("00:00:01.000 --> 00:00:02.500"))
    }

    @Test
    fun `hand written cues and overlapping captions are preserved`() {
        val noBlank = SubtitleParser.parseAuto(
            "1\n00:00:01,000 --> 00:00:02,000\nOne\n" +
                "2\n00:00:03,000 --> 00:00:04,000\nTwo\n",
        )
        assertEquals(listOf("One", "Two"), noBlank.cues.map { it.text })

        val overlap = SubtitleParser.parseAuto(
            "1\n00:00:01,000 --> 00:00:05,000\nA\n\n" +
                "2\n00:00:02,000 --> 00:00:03,000\nB\n",
        )
        assertEquals(2, SubtitleParser.activeCues(overlap, 2_500L).size)

        val withSettings = SubtitleParser.parseAuto(
            "WEBVTT\n\n00:00:01.000 --> 00:00:02.000 align:start position:10%\nHello\n",
        )
        assertEquals("Hello", withSettings.cues.single().text)
    }

    @Test
    fun `BOM and fractional timestamp precision are handled`() {
        val parsed = SubtitleParser.parseAuto(
            "\uFEFF1\n00:00:01,000 --> 00:00:02,000\nBOM\n",
        )
        assertEquals("BOM", parsed.cues.single().text)
        assertEquals(1_123L, SubtitleParser.parseTimestamp("00:00:01.1234"))
        assertNull(SubtitleParser.parseTimestamp("00:00:01.-1"))
    }

    @Test
    fun `offset arithmetic rejects overflow`() {
        val parsed = ParsedSubtitle(
            SubtitleFormat.SRT,
            listOf(SubtitleCue(0L, 10L, "Hello")),
        )
        assertEquals(7L, SubtitleParser.shiftTime(5L, 2L))
        assertNull(SubtitleParser.shiftTime(Long.MAX_VALUE, 1L))
        assertNull(SubtitleParser.shiftTime(Long.MIN_VALUE, -1L))
        assertTrue(SubtitleParser.activeCues(parsed, Long.MIN_VALUE, 1L).isEmpty())
        assertNull(SubtitleParser.adjacentCue(parsed, Long.MAX_VALUE, -1L, 1))
    }

    @Test
    fun `parses SSA external subtitles`() {
        val parsed = SubtitleParser.parseAuto(
            "[Script Info]\nTitle: local test\n[V4 Styles]\n" +
                "[Events]\nFormat: Marked, Start, End, Style, Name, MarginL, MarginR, MarginV, Effect, Text\n" +
                "Dialogue: Marked=0,0:00:02.00,0:00:05.50,Default,,0,0,0,,{\\i1}Hello, SSA\\Nworld\n",
        )

        assertEquals(SubtitleFormat.SSA, parsed.format)
        assertEquals(1, parsed.cues.size)
        assertEquals(2_000L, parsed.cues.single().startMs)
        assertEquals(5_500L, parsed.cues.single().endMs)
        assertEquals("Hello, SSA\nworld", parsed.cues.single().text)
    }
}
