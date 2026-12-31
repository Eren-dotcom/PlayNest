package com.playnest.player.player

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.media.AudioManager
import android.provider.Settings
import android.view.GestureDetector
import android.view.ScaleGestureDetector
import android.view.MotionEvent
import java.util.Collections
import java.util.IdentityHashMap
import kotlin.math.abs

/**
 * MX-style smooth player gestures:
 * - Tap: show/hide controls.
 * - Double-tap left/right side: skip -10s / +10s (repeat taps accumulate in the UI).
 *   Double-tap center: play/pause.
 * - Horizontal swipe: smooth seek preview — the video does NOT jump around while
 *   swiping; one clean seek happens on release, exactly like MX Player.
 * - Long-press: 2x speed while held, restore on release.
 * - Vertical swipe left/right: brightness / volume.
 */
class PlayerGestures(
    context: Context,
    private val onTap: () -> Unit,
    private val onSeekBy: (Long) -> Unit,
    private val onDoubleTap: () -> Unit = {},
    private val onBrightnessChange: (Float) -> Unit = {},
    private val onVolumeChange: (Float) -> Unit = {},
    private val onDoubleTapSide: (Int) -> Unit = {},
    private val onSeekPreview: (Long?) -> Unit = {},
    private val onLongPressSpeed: (Boolean) -> Unit = {},
    private val durationMs: () -> Long = { 0L },
    private val seekSensitivity: () -> Float = { 1f },
    private val onZoom: (Float, Float, Float) -> Unit = { _, _, _ -> },
    private val isZoomed: () -> Boolean = { false },
    private val onPan: (Float, Float) -> Unit = { _, _ -> },
) {
    private enum class VerticalSide { BRIGHTNESS, VOLUME }
    private enum class Mode { NONE, SEEK, VERTICAL }

    private val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private val activity = findActivity(context)
    private var verticalSide = VerticalSide.VOLUME
    private var surfaceWidth = 0
    private var mode = Mode.NONE
    private var seekDeltaMs = 0L
    private var longPressActive = false
    private var scaling = false
    var enabled: Boolean = true

    private val detector = GestureDetector(
        context,
        object : GestureDetector.SimpleOnGestureListener() {
            override fun onDown(event: MotionEvent): Boolean {
                mode = Mode.NONE
                seekDeltaMs = 0L
                if (enabled) {
                    verticalSide = if (PlayerGestureMath.isBrightnessSide(event.x, surfaceWidth)) {
                        VerticalSide.BRIGHTNESS
                    } else {
                        VerticalSide.VOLUME
                    }
                }
                return true
            }

            override fun onSingleTapConfirmed(event: MotionEvent): Boolean {
                if (enabled) onTap()
                return true
            }

            override fun onDoubleTap(event: MotionEvent): Boolean {
                if (!enabled) return true
                val width = surfaceWidth.coerceAtLeast(1)
                // Skipping is swipe-only (user preference). Double-tap only
                // toggles play/pause in the center; sides do nothing.
                if (event.x in width * 0.35f..width * 0.65f) onDoubleTap()
                return true
            }

            override fun onLongPress(event: MotionEvent) {
                if (!enabled) return
                longPressActive = true
                onLongPressSpeed(true)
            }

            override fun onScroll(
                initialEvent: MotionEvent?,
                currentEvent: MotionEvent,
                distanceX: Float,
                distanceY: Float,
            ): Boolean {
                if (!enabled || initialEvent == null || scaling) return true
                if (isZoomed()) {
                    onPan(-distanceX, -distanceY)
                    return true
                }
                val totalX = currentEvent.x - initialEvent.x
                val totalY = currentEvent.y - initialEvent.y
                if (mode == Mode.NONE) {
                    if (abs(totalX) < 24f && abs(totalY) < 24f) return true
                    mode = if (abs(totalX) >= abs(totalY)) Mode.SEEK else Mode.VERTICAL
                }
                when (mode) {
                    Mode.SEEK -> {
                        // Preview only — no seeking while the finger moves (smooth).
                        seekDeltaMs = seekDeltaForDrag(totalX)
                        onSeekPreview(seekDeltaMs)
                    }
                    Mode.VERTICAL -> {
                        if (abs(distanceY) > 1f) {
                            if (verticalSide == VerticalSide.BRIGHTNESS) {
                                adjustBrightness(distanceY)
                            } else {
                                adjustVolume(distanceY)
                            }
                        }
                    }
                    Mode.NONE -> Unit
                }
                return true
            }
        },
    )

    private val scaleDetector = ScaleGestureDetector(
        context,
        object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
            override fun onScaleBegin(detector: ScaleGestureDetector): Boolean {
                scaling = true
                mode = Mode.NONE
                onSeekPreview(null)
                return true
            }

            override fun onScale(detector: ScaleGestureDetector): Boolean {
                if (enabled) onZoom(detector.scaleFactor, detector.focusX, detector.focusY)
                return true
            }

            override fun onScaleEnd(detector: ScaleGestureDetector) {
                scaling = false
            }
        },
    )

    /** Full-width swipe seeks about 2 minutes on short videos, more on long movies. */
    private fun seekDeltaForDrag(dragX: Float): Long {
        val width = surfaceWidth.coerceAtLeast(1).toFloat()
        val duration = durationMs()
        val fullSwipeMs = when {
            duration <= 0L -> 120_000L
            else -> (duration / 20L).coerceIn(60_000L, 600_000L)
        }
        return (dragX / width * fullSwipeMs * seekSensitivity().coerceIn(0.25f, 3f)).toLong()
    }

    fun onTouchEvent(event: MotionEvent, width: Int = surfaceWidth): Boolean {
        if (width > 0) surfaceWidth = width
        scaleDetector.onTouchEvent(event)
        val handled = if (scaling || event.pointerCount > 1) true else detector.onTouchEvent(event)
        when (event.actionMasked) {
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                if (longPressActive) {
                    longPressActive = false
                    onLongPressSpeed(false)
                }
                if (mode == Mode.SEEK) {
                    // One clean seek on release — this is what makes skipping smooth.
                    if (seekDeltaMs != 0L) onSeekBy(seekDeltaMs)
                    seekDeltaMs = 0L
                    onSeekPreview(null)
                }
                mode = Mode.NONE
            }
        }
        return handled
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
