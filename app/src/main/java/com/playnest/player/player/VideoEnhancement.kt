@file:OptIn(androidx.media3.common.util.UnstableApi::class)

package com.playnest.player.player

import androidx.media3.effect.Brightness
import androidx.media3.effect.Contrast
import androidx.media3.common.Effect
import androidx.media3.effect.HslAdjustment
import androidx.media3.effect.RgbAdjustment
import androidx.media3.effect.ScaleAndRotateTransformation

/** Builds real Media3 frame effects for the ExoPlayer preview pipeline. */
object VideoEnhancementFactory {
    fun create(settings: VideoEnhancementSettings): List<Effect> {
        val value = settings.sanitized()
        if (!value.enabled || value.isDefault()) return emptyList()
        val effects = mutableListOf<Effect>()

        if (value.renderScale != 1f) {
            effects += ScaleAndRotateTransformation.Builder()
                .setScale(value.renderScale, value.renderScale)
                .build()
        }
        if (value.brightness != 0f) effects += Brightness(value.brightness)
        if (value.contrast != 0f) effects += Contrast(value.contrast)
        if (value.saturation != 0f) {
            effects += HslAdjustment.Builder()
                .adjustSaturation(value.saturation)
                .build()
        }
        if (value.warmth != 0f) {
            val warmth = value.warmth
            effects += RgbAdjustment.Builder()
                .setRedScale(1f + warmth * 0.15f)
                .setGreenScale(1f)
                .setBlueScale(1f - warmth * 0.15f)
                .build()
        }
        return effects
    }
}
