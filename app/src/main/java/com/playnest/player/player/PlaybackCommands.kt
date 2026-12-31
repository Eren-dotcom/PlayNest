@file:OptIn(androidx.media3.common.util.UnstableApi::class)

package com.playnest.player.player

import android.os.Bundle
import androidx.media3.session.SessionCommand

/** Commands sent from the UI controller to the service-owned ExoPlayer. */
object PlaybackCommands {
    const val ACTION = "com.playnest.player.action.PLAYNEST"
    val command = SessionCommand(ACTION, Bundle.EMPTY)

    const val EXTRA_OPERATION = "operation"
    const val OPERATION_PLAY = "play"
    const val OPERATION_SET_VIDEO_EFFECTS = "set_video_effects"
    const val OPERATION_SET_AUDIO_EFFECTS = "set_audio_effects"
    const val OPERATION_GET_STATE = "get_state"
    const val OPERATION_SET_SLEEP_TIMER = "set_sleep_timer"
    const val OPERATION_SET_AUDIO_DELAY = "set_audio_delay"

    const val EXTRA_URI = "uri"
    const val EXTRA_MEDIA_ID = "media_id"
    const val EXTRA_TITLE = "title"
    const val EXTRA_START_MS = "start_ms"
    const val EXTRA_START_INDEX = "start_index"
    const val EXTRA_QUEUE_URIS = "queue_uris"
    const val EXTRA_QUEUE_IDS = "queue_ids"
    const val EXTRA_QUEUE_TITLES = "queue_titles"
    const val EXTRA_QUEUE_START_MS = "queue_start_ms"
    const val EXTRA_SLEEP_TIMER_MINUTES = "sleep_timer_minutes"
    const val EXTRA_SLEEP_TIMER_ENDS_AT_MS = "sleep_timer_ends_at_ms"
    const val EXTRA_AUDIO_DELAY_MS = "audio_delay_ms"

    const val EXTRA_ENABLED = "enabled"
    const val EXTRA_VIDEO_ENABLED = "video_enabled"
    const val EXTRA_BRIGHTNESS = "brightness"
    const val EXTRA_CONTRAST = "contrast"
    const val EXTRA_SATURATION = "saturation"
    const val EXTRA_WARMTH = "warmth"
    const val EXTRA_RENDER_SCALE = "render_scale"

    const val EXTRA_LOUDNESS_DB = "loudness_db"
    const val EXTRA_EQUALIZER_ENABLED = "equalizer_enabled"
    const val EXTRA_BASS_BOOST_DB = "bass_boost_db"

    const val EXTRA_AUDIO_SESSION_ID = "audio_session_id"
    const val EXTRA_LOUDNESS_SUPPORTED = "loudness_supported"
    const val EXTRA_EQUALIZER_SUPPORTED = "equalizer_supported"
    const val EXTRA_AUDIO_MESSAGE = "audio_message"
    const val EXTRA_EFFECT_ERROR = "effect_error"
    const val EXTRA_WARNING = "warning"

    fun arguments(operation: String): Bundle = Bundle().apply {
        putString(EXTRA_OPERATION, operation)
    }
}
