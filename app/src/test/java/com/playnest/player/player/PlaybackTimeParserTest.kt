package com.playnest.player.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import kotlin.random.Random

class PlaybackTimeParserTest {
    @Test
    fun parsesSecondsMinutesHoursAndFractions() {
        assertEquals(90_000L, PlaybackTimeParser.parseToMs("90"))
        assertEquals(123_000L, PlaybackTimeParser.parseToMs("02:03"))
        assertEquals(3_723_500L, PlaybackTimeParser.parseToMs("01:02:03.500"))
        assertEquals(1_050L, PlaybackTimeParser.parseToMs("1.05"))
        assertEquals(1_005L, PlaybackTimeParser.parseToMs("1.005"))
    }

    @Test
    fun rejectsMalformedNegativeAndOutOfRangeValues() {
        listOf("", " ", "-1", "1:60:00", "1:02:60", "1:2:3:4", "1.2.3", "NaN", "1:").forEach {
            assertNull(PlaybackTimeParser.parseToMs(it))
        }
    }

    @Test
    fun rejectsValuesThatOverflowMilliseconds() {
        assertNull(PlaybackTimeParser.parseToMs("9223372036854775807"))
        assertNull(PlaybackTimeParser.parseToMs("999999999999999999999:00:00"))
    }

    @Test
    fun generatedValidClockValuesRoundTripToMilliseconds() {
        val random = Random(271_708)
        repeat(500) {
            val hours = random.nextInt(0, 1_001)
            val minutes = random.nextInt(0, 60)
            val seconds = random.nextInt(0, 60)
            val millis = random.nextInt(0, 1_000)
            val input = "${hours.toString().padStart(2, '0')}:" +
                "${minutes.toString().padStart(2, '0')}:" +
                "${seconds.toString().padStart(2, '0')}.${millis.toString().padStart(3, '0')}"
            val expected = ((hours * 3_600L + minutes * 60L + seconds) * 1_000L) + millis
            assertEquals("input=$input", expected, PlaybackTimeParser.parseToMs(input))
        }
    }
}
