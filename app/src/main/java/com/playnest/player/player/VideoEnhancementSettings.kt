package com.playnest.player.player

/** Playback-only display settings. These values never describe edits to the source file. */
data class VideoEnhancementSettings(
    val enabled: Boolean = false,
    val brightness: Float = 0f,
    val contrast: Float = 0f,
    val saturation: Float = 0f,
    val warmth: Float = 0f,
    val renderScale: Float = 1f,
) {
    fun sanitized(): VideoEnhancementSettings = copy(
        brightness = brightness.finiteIn(-0.5f, 0.5f, 0f),
        contrast = contrast.finiteIn(-0.5f, 0.5f, 0f),
        saturation = saturation.finiteIn(-50f, 50f, 0f),
        warmth = warmth.finiteIn(-1f, 1f, 0f),
        renderScale = renderScale.finiteIn(1f, 2f, 1f),
    )

    private fun Float.finiteIn(minimum: Float, maximum: Float, fallback: Float): Float =
        if (isFinite()) coerceIn(minimum, maximum) else fallback

    fun isDefault(): Boolean {
        val value = sanitized()
        return !value.enabled ||
            (value.brightness == 0f && value.contrast == 0f && value.saturation == 0f &&
                value.warmth == 0f && value.renderScale == 1f)
    }
}
