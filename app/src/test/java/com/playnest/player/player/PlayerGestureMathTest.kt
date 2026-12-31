package com.playnest.player.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class PlayerGestureMathTest {
    @Test
    fun leftHalfSelectsBrightnessAndRightHalfSelectsVolume() {
        assertTrue(PlayerGestureMath.isBrightnessSide(499f, 1000))
        assertFalse(PlayerGestureMath.isBrightnessSide(500f, 1000))
        assertFalse(PlayerGestureMath.isBrightnessSide(10f, 0))
    }

    @Test
    fun seekingIsBoundedAndIgnoresNonFiniteInput() {
        assertEquals(-2_500L, PlayerGestureMath.seekDelta(100f))
        assertEquals(5_000L, PlayerGestureMath.seekDelta(-1_000f))
        assertEquals(0L, PlayerGestureMath.seekDelta(Float.NaN))
    }

    @Test
    fun verticalSwipesAdjustVolumeWithinStreamBounds() {
        assertEquals(7, PlayerGestureMath.nextVolume(5, 10, 100f))
        assertEquals(3, PlayerGestureMath.nextVolume(5, 10, -100f))
        assertEquals(0, PlayerGestureMath.nextVolume(0, 10, -1_000f))
        assertEquals(10, PlayerGestureMath.nextVolume(10, 10, 1_000f))
        assertEquals(0, PlayerGestureMath.nextVolume(4, 0, 100f))
        assertEquals(0, PlayerGestureMath.nextVolume(-4, -1, 100f))
    }

    @Test
    fun brightnessFollowsSwipeDirectionAndStaysVisible() {
        assertEquals(0.7f, PlayerGestureMath.nextBrightness(0.5f, 100f), 0.0001f)
        assertEquals(0.3f, PlayerGestureMath.nextBrightness(0.5f, -100f), 0.0001f)
        assertEquals(0.01f, PlayerGestureMath.nextBrightness(0.5f, -1_000f), 0.0001f)
        assertEquals(1f, PlayerGestureMath.nextBrightness(0.5f, 1_000f), 0.0001f)
        assertEquals(0.5f, PlayerGestureMath.nextBrightness(Float.NaN, 0f), 0.0001f)
    }

    @Test
    fun generatedVolumeInputsStayWithinStreamBounds() {
        val random = Random(271_706)
        repeat(500) {
            val maximum = random.nextInt(1, 1_001)
            val current = random.nextInt(0, maximum + 1)
            val distance = when (it % 5) {
                0 -> Float.NaN
                1 -> Float.POSITIVE_INFINITY
                2 -> Float.NEGATIVE_INFINITY
                3 -> Float.MAX_VALUE
                else -> random.nextFloat() * 4_000f - 2_000f
            }
            val result = PlayerGestureMath.nextVolume(current, maximum, distance)
            assertTrue(result in 0..maximum)
        }
    }

    @Test
    fun generatedBrightnessInputsStayVisible() {
        val random = Random(271_707)
        repeat(500) {
            val current = random.nextFloat()
            val distance = when (it % 4) {
                0 -> Float.NaN
                1 -> Float.POSITIVE_INFINITY
                2 -> Float.NEGATIVE_INFINITY
                else -> random.nextFloat() * 4_000f - 2_000f
            }
            val result = PlayerGestureMath.nextBrightness(current, distance)
            assertTrue(
                "brightness out of bounds: current=$current, distance=$distance, result=$result",
                result in 0.01f..1f,
            )
        }
    }
}
