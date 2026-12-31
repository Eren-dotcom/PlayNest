package com.playnest.player.player

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.media.AudioManager
import android.provider.Settings
import android.view.GestureDetector
import android.view.MotionEvent
import java.util.Collections
import java.util.IdentityHashMap

/**
 * Familiar local-player gestures: tap, double-tap, horizontal seek, left brightness and right volume.
 * Brightness changes only the current activity window; it does not require WRITE_SETTINGS.
 */
class PlayerGestures(
    context: Context,
    private val onTap: () -> Unit,
    private val onSeekBy: (Long) -> Unit,
    private val onDoubleTap: () -> Unit = {},
    private val onBrightnessChange: (Float) -> Unit = {},
    private val onVolumeChange: (Float) -> Unit = {},
) {
    private enum class VerticalSide { BRIGHTNESS, VOLUME }

    private val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private val activity = findActivity(context)
    private var verticalSide = VerticalSide.VOLUME
    private var surfaceWidth = 0
    var enabled: Boolean = true

    private val detector = GestureDetector(
        context,
        object : GestureDetector.SimpleOnGestureListener() {
            override fun onDown(event: MotionEvent?): Boolean {
                if (enabled && event != null) {
                    verticalSide = if (PlayerGestureMath.isBrightnessSide(event.x, surfaceWidth)) {
                        VerticalSide.BRIGHTNESS
                    } else {
                        VerticalSide.VOLUME
                    }
                }
                return true
            }

            override fun onSingleTapConfirmed(event: MotionEvent?): Boolean {
                if (enabled) onTap()
                return true
            }

            override fun onDoubleTap(event: MotionEvent?): Boolean {
                if (enabled) onDoubleTap()
                return true
            }

            override fun onScroll(
                initialEvent: MotionEvent?,
                currentEvent: MotionEvent?,
                distanceX: Float,
                distanceY: Float,
            ): Boolean {
                if (!enabled) return true
                if (kotlin.math.abs(distanceX) > kotlin.math.abs(distanceY) &&
                    kotlin.math.abs(distanceX) > 1f
                ) {
                    // A small, bounded seek per scroll event keeps high-bitrate local files responsive.
                    onSeekBy(PlayerGestureMath.seekDelta(distanceX))
                } else if (kotlin.math.abs(distanceY) > 1f) {
                    // Positive distanceY is an upward swipe: increase the selected value.
                    if (verticalSide == VerticalSide.BRIGHTNESS) {
                        adjustBrightness(distanceY)
                    } else {
                        adjustVolume(distanceY)
                    }
                }
                return true
            }
        },
    )

    fun onTouchEvent(event: MotionEvent, width: Int = surfaceWidth): Boolean {
        if (width > 0) surfaceWidth = width
        return detector.onTouchEvent(event)
    }

    private fun adjustVolume(verticalDistance: Float) {
        runCatching {
            val maximum = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
            if (maximum <= 0) return@runCatching
            val current = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC)
            val next = PlayerGestureMath.nextVolume(current, maximum, verticalDistance)
            if (next != current) {
                audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, next, 0)
                onVolumeChange(next.toFloat() / maximum)
            }
        }
    }

    private fun adjustBrightness(verticalDistance: Float) {
        val currentActivity = activity ?: return
        runCatching {
            val parameters = currentActivity.window.attributes
            val current = if (parameters.screenBrightness >= 0f) {
                parameters.screenBrightness
            } else {
                Settings.System.getInt(
                    currentActivity.contentResolver,
                    Settings.System.SCREEN_BRIGHTNESS,
                    128,
                ) / 255f
            }
            val next = PlayerGestureMath.nextBrightness(current, verticalDistance)
            parameters.screenBrightness = next
            currentActivity.window.attributes = parameters
            onBrightnessChange(next)
        }
    }

    private fun findActivity(context: Context): Activity? {
        val visited = Collections.newSetFromMap(IdentityHashMap<Context, Boolean>())
        var current: Context? = context
        while (current != null && visited.add(current)) {
            if (current is Activity) return current
            current = (current as? ContextWrapper)?.baseContext
        }
        return null
    }
}
