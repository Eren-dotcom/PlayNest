package com.playnest.player.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CaptionTimingTest {
    @Test
    fun `fallback cues stay inside the audio window and serialize as SRT`() {
        val cues = CaptionTiming.fromWindow(
            1_000L,
            10_000L,
            "Hello world. This is a local caption with enough words to test cue construction.",
        )

        assertTrue(cues.isNotEmpty())
        assertEquals(1_000L, cues.first().startMs)
        assertEquals(11_000L, cues.last().endMs)
        assertTrue(cues.all { it.endMs > it.startMs })
        assertTrue(CaptionTiming.toSrt(cues).contains("00:00:01,000 -->"))
    }

    @Test
    fun `token timestamps provide offset cues without inserting BPE spaces`() {
        val cues = CaptionTiming.fromWindow(
            2_000L,
            8_000L,
            "Hello world!",
            arrayOf("▁Hello", " world", "!"),
            floatArrayOf(0f, 1f, 2f),
            floatArrayOf(1f, 1f, 1f),
        )

        assertTrue(cues.isNotEmpty())
        assertEquals(2_000L, cues.first().startMs)
        assertTrue(cues.any { it.text.contains("Hello world") })
    }

    @Test
    fun `extreme timing values remain bounded`() {
        assertTrue(CaptionTiming.fromWindow(Long.MAX_VALUE, 1L, "overflow").isEmpty())

        val fallback = CaptionTiming.fromWindow(0L, Long.MAX_VALUE, "one two three")
        assertTrue(fallback.isNotEmpty())
        assertTrue(fallback.all { it.startMs >= 0L && it.endMs > it.startMs })

        val extremeTokens = CaptionTiming.fromWindow(
            0L,
            1_000L,
            "one two",
            arrayOf("one", "two"),
            floatArrayOf(Float.MAX_VALUE, Float.MAX_VALUE),
            floatArrayOf(Float.MAX_VALUE, Float.MAX_VALUE),
        )
        assertTrue(extremeTokens.all { it.startMs >= 0L && it.endMs > it.startMs && it.endMs <= 1_000L })
    }

    @Test
    fun `overlapping duplicate cues are merged and distinct cues do not overlap`() {
        val cleaned = CaptionTiming.cleanOverlappingCues(
            listOf(
                AiCaptionCue(1_000L, 3_000L, "Hello   world"),
                AiCaptionCue(2_000L, 4_000L, "Hello world"),
                AiCaptionCue(3_500L, 5_000L, "Next sentence"),
                AiCaptionCue(6_000L, 7_000L, "Hello world"),
                AiCaptionCue(7_000L, 7_000L, "invalid"),
            ),
        )

        assertEquals(
            listOf(
                AiCaptionCue(1_000L, 4_000L, "Hello world"),
                AiCaptionCue(4_000L, 5_000L, "Next sentence"),
                AiCaptionCue(6_000L, 7_000L, "Hello world"),
            ),
            cleaned,
        )

        val tokenSpacing = CaptionTiming.cleanOverlappingCues(
            listOf(
                AiCaptionCue(0L, 2_000L, "▁Hello   WORLD"),
                AiCaptionCue(1_000L, 3_000L, "hello world"),
            ),
        )
        assertEquals(1, tokenSpacing.size)
        assertEquals(3_000L, tokenSpacing.single().endMs)
    }

    @Test
    fun `contained duplicate fragments are removed without merging separate speech`() {
        val cleaned = CaptionTiming.cleanOverlappingCues(
            listOf(
                AiCaptionCue(0L, 5_000L, "Hello world again"),
                AiCaptionCue(1_000L, 2_000L, "Hello world"),
                AiCaptionCue(6_000L, 7_000L, "Hello world again"),
            ),
        )

        assertEquals(2, cleaned.size)
        assertEquals(0L, cleaned.first().startMs)
        assertEquals(6_000L, cleaned.last().startMs)
    }

    @Test
    fun `missing token timings use the bounded fallback`() {
        val cues = CaptionTiming.fromWindow(
            0L,
            4_000L,
            "No attention timestamps",
            arrayOf("No", " attention"),
            FloatArray(0),
        )

        assertEquals(1, cues.size)
        assertEquals(4_000L, cues.single().endMs)
    }
}
