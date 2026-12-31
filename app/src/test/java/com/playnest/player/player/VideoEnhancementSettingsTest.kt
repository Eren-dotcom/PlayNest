package com.playnest.player.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VideoEnhancementSettingsTest {
    @Test
    fun `settings are bounded before reaching the GPU pipeline`() {
        val settings = VideoEnhancementSettings(
            enabled = true,
            brightness = 4f,
            contrast = -4f,
            saturation = 100f,
            warmth = -4f,
            renderScale = 8f,
        ).sanitized()

        assertEquals(0.5f, settings.brightness, 0.0001f)
        assertEquals(-0.5f, settings.contrast, 0.0001f)
        assertEquals(50f, settings.saturation, 0.0001f)
        assertEquals(-1f, settings.warmth, 0.0001f)
        assertEquals(2f, settings.renderScale, 0.0001f)
        assertEquals(
            0f,
            VideoEnhancementSettings(brightness = Float.NaN).sanitized().brightness,
            0.0001f,
        )
        assertEquals(
            1f,
            VideoEnhancementSettings(renderScale = Float.POSITIVE_INFINITY).sanitized().renderScale,
            0.0001f,
        )
    }

    @Test
    fun `disabled or neutral settings are a no op`() {
        assertTrue(VideoEnhancementSettings().isDefault())
        assertTrue(VideoEnhancementSettings(enabled = true).isDefault())
        assertTrue(VideoEnhancementSettings(enabled = true, brightness = Float.NaN).isDefault())
        assertFalse(VideoEnhancementSettings(enabled = true, brightness = 0.1f).isDefault())
    }
}
