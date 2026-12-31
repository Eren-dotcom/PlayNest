@file:OptIn(androidx.media3.common.util.UnstableApi::class)

package com.playnest.player.player

import android.content.Context
import android.media.AudioManager
import android.media.audiofx.Equalizer
import android.media.audiofx.LoudnessEnhancer
import androidx.media3.common.C

/** The last known state of the player-session audio effects. */
data class AudioEffectState(
    val sessionId: Int = C.AUDIO_SESSION_ID_UNSET,
    val loudnessSupported: Boolean = false,
    val equalizerSupported: Boolean = false,
    val loudnessDb: Float = 0f,
    val equalizerEnabled: Boolean = false,
    val bassBoostDb: Float = 0f,
    val message: String? = null,
)

/**
 * Applies bounded playback-time effects to ExoPlayer's audio session.
 *
 * Android's NoiseSuppressor is deliberately not used here: it is for captured microphone audio,
 * not for cleaning a video's playback audio. No source audio is rewritten.
 */
class AudioEffects(context: Context) {
    private var loudnessEnhancer: LoudnessEnhancer? = null
    private var equalizer: Equalizer? = null
    private var sessionId: Int = C.AUDIO_SESSION_ID_UNSET
    private var desiredLoudnessDb = 0f
    private var desiredEqualizerEnabled = false
    private var desiredBassBoostDb = 0f
    private var loudnessSupported = false
    private var equalizerSupported = false
    private var message: String? = null

    @Volatile
    var state: AudioEffectState = AudioEffectState()
        private set

    fun attach(newSessionId: Int) {
        if (newSessionId == sessionId) return
        detachEffects()
        sessionId = newSessionId
        message = null
        if (!isUsableSession(newSessionId)) {
            publishState()
            return
        }

        try {
            loudnessEnhancer = LoudnessEnhancer(newSessionId)
            loudnessSupported = true
            runCatching { loudnessEnhancer?.setTargetGain((desiredLoudnessDb * 100).toInt()) }
                .onFailure { message = "The device rejected the loudness setting" }
        } catch (_: Exception) {
            loudnessSupported = false
            message = "Loudness enhancement is unavailable on this device"
        }

        try {
            equalizer = Equalizer(0, newSessionId)
            equalizerSupported = true
            applyEqualizer()
        } catch (_: Exception) {
            equalizerSupported = false
            message = "Equalizer is unavailable on this device"
        }
        publishState()
    }

    fun setLoudness(db: Float) {
        desiredLoudnessDb = if (db.isFinite()) db.coerceIn(-6f, 6f) else 0f
        if (loudnessEnhancer == null || !loudnessSupported) {
            message = "Loudness enhancement is unavailable on this device"
        } else {
            runCatching { loudnessEnhancer?.setTargetGain((desiredLoudnessDb * 100).toInt()) }
                .onFailure { message = "The device rejected the loudness setting" }
        }
        publishState()
    }

    fun setEqualizer(enabled: Boolean, bassBoostDb: Float) {
        desiredEqualizerEnabled = enabled
        desiredBassBoostDb = if (bassBoostDb.isFinite()) bassBoostDb.coerceIn(-12f, 12f) else 0f
        if (equalizer == null || !equalizerSupported) {
            message = "Equalizer is unavailable on this device"
        } else {
            applyEqualizer()
        }
        publishState()
    }

    fun reset() {
        desiredLoudnessDb = 0f
        desiredEqualizerEnabled = false
        desiredBassBoostDb = 0f
        message = null
        runCatching { loudnessEnhancer?.setTargetGain(0) }
            .onFailure { message = "The device could not reset loudness enhancement" }
        if (equalizer != null) {
            runCatching { equalizer?.enabled = false }
                .onFailure { message = "The device could not reset the equalizer" }
            applyEqualizer()
        }
        publishState()
    }

    fun release() {
        detachEffects()
        desiredLoudnessDb = 0f
        desiredEqualizerEnabled = false
        desiredBassBoostDb = 0f
        message = null
        publishState()
    }

    private fun applyEqualizer() {
        val effect = equalizer ?: return
        try {
            effect.enabled = desiredEqualizerEnabled
            if (!desiredEqualizerEnabled) return
            val bandCount = effect.numberOfBands.toInt()
            if (bandCount == 0) return
            // Boost the band nearest 100 Hz, or the lowest band on devices without a bass band.
            var selectedBand = 0
            var smallestDistance = Int.MAX_VALUE
            for (band in 0 until bandCount) {
                val distance = kotlin.math.abs(effect.getCenterFreq(band.toShort()) - 100)
                if (distance < smallestDistance) {
                    smallestDistance = distance
                    selectedBand = band
                }
            }
            val band = selectedBand.toShort()
            val range = effect.getBandLevelRange()
            val level = (desiredBassBoostDb / 12f * range[1]).toInt().toShort()
            val boundedLevel = if (level < range[0]) range[0] else if (level > range[1]) range[1] else level
            effect.setBandLevel(band, boundedLevel)
        } catch (_: Exception) {
            message = "The device rejected the equalizer setting"
        }
    }

    private fun detachEffects() {
        runCatching { loudnessEnhancer?.release() }
        runCatching { equalizer?.release() }
        loudnessEnhancer = null
        equalizer = null
        loudnessSupported = false
        equalizerSupported = false
        sessionId = C.AUDIO_SESSION_ID_UNSET
    }

    private fun publishState() {
        state = AudioEffectState(
            sessionId = sessionId,
            loudnessSupported = loudnessSupported,
            equalizerSupported = equalizerSupported,
            loudnessDb = desiredLoudnessDb,
            equalizerEnabled = desiredEqualizerEnabled,
            bassBoostDb = desiredBassBoostDb,
            message = message,
        )
    }

    private fun isUsableSession(id: Int): Boolean =
        id != C.AUDIO_SESSION_ID_UNSET && id != AudioManager.ERROR && id > 0
}
