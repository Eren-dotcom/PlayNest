package com.playnest.player.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class Pcm16ResamplerTest {
    @Test
    fun `converts stereo frames to mono without losing chunk state`() {
        val resampler = Pcm16Resampler(16_000)
        val output = mutableListOf<Float>()
        resampler.push(shortArrayOf(32_767, -32_768, 16_384, 16_384), 2, 16_000) { output += it }
        resampler.finish { output += it }

        assertEquals(2, output.size)
        assertTrue(abs(output[0]) < 0.001f)
        assertTrue(abs(output[1] - 0.5f) < 0.001f)
    }

    @Test
    fun `resamples a full audio window at the requested rate`() {
        val resampler = Pcm16Resampler(16_000)
        val output = mutableListOf<Float>()
        val input = ShortArray(44_100) { (it % 200 - 100).toShort() }
        // Deliberately split the input to exercise interpolation across buffers.
        resampler.push(input.copyOf(20_000), 1, 44_100) { output += it }
        resampler.push(input.copyOfRange(20_000, input.size), 1, 44_100) { output += it }
        resampler.finish { output += it }

        assertTrue(output.size in 15_900..16_100)
    }

    @Test
    fun `rejects mid stream format changes`() {
        val channelsChanged = Pcm16Resampler(16_000)
        channelsChanged.push(shortArrayOf(0), 1, 16_000) {}
        try {
            channelsChanged.push(shortArrayOf(0, 0), 2, 16_000) {}
            throw AssertionError("channel change was accepted")
        } catch (_: IllegalArgumentException) {
            // Expected: the decoder must not reinterpret existing interpolation state.
        }

        val rateChanged = Pcm16Resampler(16_000)
        rateChanged.push(shortArrayOf(0), 1, 16_000) {}
        try {
            rateChanged.push(shortArrayOf(0), 1, 44_100) {}
            throw AssertionError("rate change was accepted")
        } catch (_: IllegalArgumentException) {
            // Expected.
        }
    }

    @Test
    fun `writes little endian signed PCM`() {
        val bytes = java.io.ByteArrayOutputStream()
        Pcm16Writer(bytes).use { writer ->
            writer.write(0f)
            writer.write(1f)
            writer.write(-1f)
        }
        val data = bytes.toByteArray()
        assertEquals(6, data.size)
        assertEquals(0, data[0].toInt())
        assertEquals(0xFF, data[2].toInt() and 0xFF)
        assertEquals(0x7F, data[3].toInt() and 0xFF)
        assertEquals(0x01, data[4].toInt() and 0xFF)
        assertEquals(0x80, data[5].toInt() and 0xFF)
    }
}
