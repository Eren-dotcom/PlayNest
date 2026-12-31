package com.playnest.player.player

import kotlin.math.round

/** Pure gesture calculations kept separate from Android window and audio APIs. */
object PlayerGestureMath {
    fun isBrightnessSide(x: Float, width: Int): Boolean = width > 0 && x < width / 2f

    fun seekDelta(distanceX: Float): Long {
        if (!distanceX.isFinite()) return 0L
        return (-distanceX * 25L).toLong().coerceIn(-5_000L, 5_000L)
    }

    fun nextVolume(current: Int, maximum: Int, verticalDistance: Float): Int {
        if (maximum <= 0) return 0
        val fraction = if (verticalDistance.isFinite()) verticalDistance / 500f else 0f
        // Double keeps extreme synthetic distances from overflowing a Float before clamping.
        val next = round(current.toDouble() + fraction.toDouble() * maximum.toDouble())
        return next.coerceIn(0.0, maximum.toDouble()).toInt()
    }

    fun nextBrightness(current: Float, verticalDistance: Float): Float {
        val safeCurrent = if (current.isFinite()) current.coerceIn(0.01f, 1f) else 0.5f
        val fraction = if (verticalDistance.isFinite()) verticalDistance / 500f else 0f
        return (safeCurrent + fraction).coerceIn(0.01f, 1f)
    }
}
