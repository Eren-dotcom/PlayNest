@file:OptIn(androidx.media3.common.util.UnstableApi::class)

package com.playnest.player.player

import android.app.PendingIntent
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.Process
import androidx.media3.common.AudioAttributes
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.mediacodec.MediaCodecInfo
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector
import androidx.media3.exoplayer.mediacodec.MediaCodecUtil
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import com.playnest.player.data.AppSettingsStore
import com.playnest.player.data.DecoderMode
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionResult
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import com.playnest.player.MainActivity
import com.playnest.player.data.LocalMediaUri

/** Owns the single ExoPlayer instance so playback can continue in the background. */
@UnstableApi
class PlaybackService : MediaSessionService() {
    private var player: ExoPlayer? = null
    private var mediaSession: MediaSession? = null
    private var audioEffects: AudioEffects? = null
    private val audioDelayProcessor = AudioDelayProcessor()
    private var enhancementSettings = VideoEnhancementSettings()
    private var effectsPipelineInitialized = false
    private var lastEffectError: String? = null
    private val mainHandler = Handler(Looper.getMainLooper())
    private var sleepTimer: Runnable? = null
    private var sleepTimerEndsAtMs: Long? = null
    private val queuedStartPositions = mutableMapOf<String, Long>()

    private val playerListener = object : Player.Listener {
        override fun onAudioSessionIdChanged(audioSessionId: Int) {
            audioEffects?.attach(audioSessionId)
        }

        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            val currentPlayer = player ?: return
            val mediaId = mediaItem?.mediaId ?: return
            val position = queuedStartPositions.remove(mediaId) ?: return
            // setMediaItems applies the initial start position. A same-position seek here is
            // harmless, but skipping every PLAYLIST_CHANGED transition would also skip resume
            // positions when the user presses Next or Previous.
            if (position > 0L && currentPlayer.currentMediaItemIndex >= 0) {
                runCatching {
                    currentPlayer.seekTo(currentPlayer.currentMediaItemIndex, position)
                }
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        val localLoadControl = DefaultLoadControl.Builder()
            .setBufferDurationsMs(
                /* minBufferMs = */ 2_000,
                /* maxBufferMs = */ 10_000,
                /* bufferForPlaybackMs = */ 1_000,
                /* bufferForPlaybackAfterRebufferMs = */ 2_500,
            )
            // Local files need no network bandwidth tuning; cap memory used by the buffer.
            .setTargetBufferBytes(8 * 1024 * 1024)
            .build()
        val settings = runCatching { AppSettingsStore(this).load() }.getOrNull()
        audioDelayProcessor.delayMs = settings?.audioDelayMs ?: 0L
        val exoPlayer = ExoPlayer.Builder(this)
            .setRenderersFactory(
                PlayNestRenderersFactory(
                    this,
                    settings?.decoderMode ?: DecoderMode.HW_PLUS,
                    audioDelayProcessor,
                ),
            )
            .setLoadControl(localLoadControl)
            .setAudioAttributes(AudioAttributes.DEFAULT, /* handleAudioFocus = */ true)
            .setHandleAudioBecomingNoisy(true)
            .build()
        player = exoPlayer
        audioEffects = AudioEffects(this)
        exoPlayer.addListener(playerListener)
        audioEffects?.attach(exoPlayer.audioSessionId)

        val session = MediaSession.Builder(this, exoPlayer)
            .setSessionActivity(
                PendingIntent.getActivity(
                    this,
                    0,
                    Intent(this, MainActivity::class.java),
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                ),
            )
            .setCallback(object : MediaSession.Callback {
                override fun onConnect(
                    session: MediaSession,
                    controller: MediaSession.ControllerInfo,
                ): MediaSession.ConnectionResult {
                    // The manifest exposes Media3 discovery for system media controls. Accept
                    // trusted controllers and this app's verified UID/package pair. Media3 1.4.1
                    // does not guarantee that its own controller is marked trusted on every API.
                    val ownController = isOwnController(controller)
                    val mediaNotificationController = session.isMediaNotificationController(controller)
                    if (!ownController && !mediaNotificationController && !controller.isTrusted) {
                        return MediaSession.ConnectionResult.reject()
                    }
                    // System controllers get standard playback controls. PlayNest's private
                    // local-file and effects commands are exposed only to this app.
                    val commands = if (ownController) {
                        MediaSession.ConnectionResult.DEFAULT_SESSION_COMMANDS
                            .buildUpon()
                            .add(PlaybackCommands.command)
                            .build()
                    } else {
                        MediaSession.ConnectionResult.DEFAULT_SESSION_COMMANDS
                    }
                    return MediaSession.ConnectionResult.AcceptedResultBuilder(session)
                        .setAvailableSessionCommands(commands)
                        .build()
                }

                override fun onCustomCommand(
                    session: MediaSession,
                    controller: MediaSession.ControllerInfo,
                    customCommand: SessionCommand,
                    args: Bundle,
                ): ListenableFuture<SessionResult> {
                    if (!isOwnController(controller) ||
                        customCommand.customAction != PlaybackCommands.ACTION
                    ) {
                        return result(SessionResult.RESULT_ERROR_NOT_SUPPORTED)
                    }
                    return when (args.getString(PlaybackCommands.EXTRA_OPERATION)) {
                        PlaybackCommands.OPERATION_PLAY -> playLocal(args)
                        PlaybackCommands.OPERATION_SET_VIDEO_EFFECTS -> setVideoEffects(args)
                        PlaybackCommands.OPERATION_SET_AUDIO_EFFECTS -> setAudioEffects(args)
                        PlaybackCommands.OPERATION_GET_STATE -> getState()
                        PlaybackCommands.OPERATION_SET_SLEEP_TIMER -> setSleepTimer(args)
                        PlaybackCommands.OPERATION_SET_AUDIO_DELAY -> setAudioDelay(args)
                        else -> result(SessionResult.RESULT_ERROR_BAD_VALUE)
                    }
                }
            })
            .build()
        mediaSession = session
    }

    private fun setAudioDelay(args: Bundle): ListenableFuture<SessionResult> {
        val delay = args.getLong(PlaybackCommands.EXTRA_AUDIO_DELAY_MS).coerceIn(-2_000L, 2_000L)
        audioDelayProcessor.delayMs = delay
        // Flush the audio pipeline so the new delay applies immediately.
        player?.let { current ->
            if (current.playbackState != Player.STATE_IDLE && current.currentMediaItem != null) {
                runCatching { current.seekTo(current.currentPosition) }
            }
        }
        return result(SessionResult.RESULT_SUCCESS)
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = mediaSession

    private fun isOwnController(controller: MediaSession.ControllerInfo): Boolean =
        controller.packageName == packageName && controller.uid == Process.myUid()

    override fun onTaskRemoved(rootIntent: Intent?) {
        val currentPlayer = player
        if (currentPlayer != null && !currentPlayer.playWhenReady) {
            stopSelf()
        }
    }

    override fun onDestroy() {
        sleepTimer?.let { mainHandler.removeCallbacks(it) }
        sleepTimer = null
        sleepTimerEndsAtMs = null
        queuedStartPositions.clear()
        player?.removeListener(playerListener)
        audioEffects?.release()
        mediaSession?.release()
        player?.release()
        mediaSession = null
        player = null
        audioEffects = null
        super.onDestroy()
    }

    /** Allows only well-formed local schemes accepted at the public playback boundary. */
    internal fun isSupportedLocalUri(uri: Uri): Boolean = LocalMediaUri.isSupported(uri)

    private fun playLocal(args: Bundle): ListenableFuture<SessionResult> {
        val currentPlayer = player ?: return result(SessionResult.RESULT_ERROR_INVALID_STATE)
        val hasQueue = args.containsKey(PlaybackCommands.EXTRA_QUEUE_URIS)
        val queueUris = args.getStringArrayList(PlaybackCommands.EXTRA_QUEUE_URIS)
        val uriValues: List<String> = if (hasQueue) {
            if (queueUris.isNullOrEmpty()) {
                return resultWithMessage(SessionResult.RESULT_ERROR_BAD_VALUE, "The playback queue is empty")
            }
            queueUris
        } else {
            listOfNotNull(args.getString(PlaybackCommands.EXTRA_URI))
        }
        if (uriValues.isEmpty()) {
            return resultWithMessage(SessionResult.RESULT_ERROR_BAD_VALUE, "No local video was supplied")
        }
        val uris = try {
            // Uri.parse is permissive. Resolve opaque and relative values explicitly rather than
            // allowing a malformed value to reach the player's media source factory.
            uriValues.map { value ->
                val parsed = Uri.parse(value)
                if (parsed.scheme.isNullOrBlank() || parsed.toString().isBlank()) {
                    throw IllegalArgumentException("A media URI is incomplete")
                }
                parsed
            }
        } catch (error: Exception) {
            return resultWithMessage(SessionResult.RESULT_ERROR_BAD_VALUE, "The playback queue contains an invalid URI")
        }
        if (uris.any { !isSupportedLocalUri(it) }) {
            return resultWithMessage(SessionResult.RESULT_ERROR_BAD_VALUE, "Only local content or file URIs can be played")
        }
        val ids = args.getStringArrayList(PlaybackCommands.EXTRA_QUEUE_IDS)
        val titles = args.getStringArrayList(PlaybackCommands.EXTRA_QUEUE_TITLES)
        val starts = args.getLongArray(PlaybackCommands.EXTRA_QUEUE_START_MS)
        if ((ids != null && ids.size != uris.size) ||
            (titles != null && titles.size != uris.size) ||
            (starts != null && starts.size != uris.size)
        ) {
            return resultWithMessage(SessionResult.RESULT_ERROR_BAD_VALUE, "The playback queue is incomplete")
        }
        val startIndex = if (hasQueue) {
            args.getInt(PlaybackCommands.EXTRA_START_INDEX, 0).coerceIn(0, uris.lastIndex)
        } else {
            0
        }
        return try {
            val mediaIds = uris.mapIndexed { index, uri ->
                ids?.getOrNull(index)?.takeIf { it.isNotBlank() }
                    ?: args.getString(PlaybackCommands.EXTRA_MEDIA_ID)
                        .takeIf { !hasQueue && !it.isNullOrBlank() }
                    ?: uri.toString()
            }
            if (mediaIds.distinct().size != mediaIds.size) {
                return resultWithMessage(
                    SessionResult.RESULT_ERROR_BAD_VALUE,
                    "Playback queue media IDs must be unique",
                )
            }
            val mediaItems = uris.mapIndexed { index, uri ->
                val title = titles?.getOrNull(index)?.takeIf { it.isNotBlank() }
                    ?: args.getString(PlaybackCommands.EXTRA_TITLE).takeIf { !hasQueue && !it.isNullOrBlank() }
                    ?: uri.lastPathSegment
                    ?: "Local video"
                MediaItem.Builder()
                    .setUri(uri)
                    .setMediaId(mediaIds[index])
                    .setMediaMetadata(MediaMetadata.Builder().setTitle(title).build())
                    .build()
            }
            queuedStartPositions.clear()
            uris.forEachIndexed { index, _ ->
                val position = starts?.getOrNull(index) ?: 0L
                if (position > 0L) queuedStartPositions[mediaIds[index]] = position
            }
            val startMs = if (hasQueue) {
                starts?.getOrNull(startIndex) ?: 0L
            } else {
                args.getLong(PlaybackCommands.EXTRA_START_MS, 0L)
            }.coerceAtLeast(0L)
            currentPlayer.setMediaItems(mediaItems, startIndex, startMs)

            // Media3 requires one effects call before prepare(), even when the list is empty.
            // This lets a later settings change use the normal renderer without a restart.
            val effectError = applyVideoEffects()
            currentPlayer.prepare()
            currentPlayer.play()
            resultWithWarning(if (enhancementSettings.enabled) effectError else null)
        } catch (error: Exception) {
            queuedStartPositions.clear()
            resultWithMessage(SessionResult.RESULT_ERROR_IO, error.message ?: "Unable to open local video")
        }
    }

    private fun setVideoEffects(args: Bundle): ListenableFuture<SessionResult> {
        val currentPlayer = player ?: return result(SessionResult.RESULT_ERROR_INVALID_STATE)
        enhancementSettings = VideoEnhancementSettings(
            enabled = args.getBoolean(PlaybackCommands.EXTRA_ENABLED),
            brightness = args.getFloat(PlaybackCommands.EXTRA_BRIGHTNESS),
            contrast = args.getFloat(PlaybackCommands.EXTRA_CONTRAST),
            saturation = args.getFloat(PlaybackCommands.EXTRA_SATURATION),
            warmth = args.getFloat(PlaybackCommands.EXTRA_WARMTH),
            renderScale = args.getFloat(PlaybackCommands.EXTRA_RENDER_SCALE, 1f),
        ).sanitized()

        if (!enhancementSettings.enabled) {
            if (!effectsPipelineInitialized) {
                lastEffectError = null
                return resultWithWarning(null)
            }
        } else if (!effectsPipelineInitialized && currentPlayer.playbackState != Player.STATE_IDLE) {
            return resultWithMessage(
                SessionResult.RESULT_ERROR_INVALID_STATE,
                lastEffectError ?: "Display effects could not be initialized on this device",
            )
        }
        val error = applyVideoEffects()
        return resultWithWarning(error)
    }

    private fun applyVideoEffects(): String? {
        val currentPlayer = player ?: return "Player is not available"
        val wasInitialized = effectsPipelineInitialized

        fun restoreOriginalRenderer() {
            try {
                currentPlayer.setVideoEffects(emptyList())
                effectsPipelineInitialized = true
            } catch (_: Exception) {
                effectsPipelineInitialized = wasInitialized
            } catch (_: LinkageError) {
                effectsPipelineInitialized = wasInitialized
            }
        }

        return try {
            val effects = if (enhancementSettings.enabled) {
                VideoEnhancementFactory.create(enhancementSettings)
            } else {
                emptyList()
            }
            currentPlayer.setVideoEffects(effects)
            effectsPipelineInitialized = true
            lastEffectError = null
            null
        } catch (error: Exception) {
            val message = error.message ?: "Display effects are not supported"
            lastEffectError = message
            // Keep local playback usable with the ordinary renderer if a device rejects an effect.
            restoreOriginalRenderer()
            message
        } catch (_: LinkageError) {
            val message = "Display effects are unavailable on this device"
            lastEffectError = message
            restoreOriginalRenderer()
            message
        }
    }

    private fun setSleepTimer(args: Bundle): ListenableFuture<SessionResult> {
        sleepTimer?.let { mainHandler.removeCallbacks(it) }
        sleepTimer = null
        sleepTimerEndsAtMs = null
        val minutes = args.getInt(PlaybackCommands.EXTRA_SLEEP_TIMER_MINUTES)
        if (minutes <= 0) return sleepTimerResult()

        val endsAt = System.currentTimeMillis() + minutes * 60_000L
        val timer = Runnable {
            sleepTimer = null
            sleepTimerEndsAtMs = null
            player?.pause()
        }
        sleepTimer = timer
        sleepTimerEndsAtMs = endsAt
        mainHandler.postDelayed(timer, minutes * 60_000L)
        return sleepTimerResult()
    }

    private fun sleepTimerResult(): ListenableFuture<SessionResult> =
        Futures.immediateFuture(
            SessionResult(
                SessionResult.RESULT_SUCCESS,
                Bundle().apply {
                    putLong(PlaybackCommands.EXTRA_SLEEP_TIMER_ENDS_AT_MS, sleepTimerEndsAtMs ?: 0L)
                    putAll(videoStateExtras())
                },
            ),
        )

    private fun setAudioEffects(args: Bundle): ListenableFuture<SessionResult> {
        val effects = audioEffects ?: return result(SessionResult.RESULT_ERROR_INVALID_STATE)
        val loudnessDb = args.getFloat(PlaybackCommands.EXTRA_LOUDNESS_DB)
        val equalizerEnabled = args.getBoolean(PlaybackCommands.EXTRA_EQUALIZER_ENABLED)
        val bassBoostDb = args.getFloat(PlaybackCommands.EXTRA_BASS_BOOST_DB)
        if (loudnessDb == 0f && !equalizerEnabled && bassBoostDb == 0f) {
            effects.reset()
        } else {
            effects.setLoudness(loudnessDb)
            effects.setEqualizer(equalizerEnabled, bassBoostDb)
        }
        return Futures.immediateFuture(
            SessionResult(SessionResult.RESULT_SUCCESS, stateExtras(effects.state)),
        )
    }

    private fun getState(): ListenableFuture<SessionResult> {
        val currentPlayer = player ?: return result(SessionResult.RESULT_ERROR_INVALID_STATE)
        val extras = stateExtras(audioEffects?.state ?: AudioEffectState()).apply {
            putInt(PlaybackCommands.EXTRA_AUDIO_SESSION_ID, currentPlayer.audioSessionId)
            putLong(PlaybackCommands.EXTRA_SLEEP_TIMER_ENDS_AT_MS, sleepTimerEndsAtMs ?: 0L)
            if (enhancementSettings.enabled) {
                lastEffectError?.let { putString(PlaybackCommands.EXTRA_EFFECT_ERROR, it) }
            }
        }
        return Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS, extras))
    }

    private fun videoStateExtras(): Bundle = Bundle().apply {
        putBoolean(PlaybackCommands.EXTRA_VIDEO_ENABLED, enhancementSettings.enabled)
        putFloat(PlaybackCommands.EXTRA_BRIGHTNESS, enhancementSettings.brightness)
        putFloat(PlaybackCommands.EXTRA_CONTRAST, enhancementSettings.contrast)
        putFloat(PlaybackCommands.EXTRA_SATURATION, enhancementSettings.saturation)
        putFloat(PlaybackCommands.EXTRA_WARMTH, enhancementSettings.warmth)
        putFloat(PlaybackCommands.EXTRA_RENDER_SCALE, enhancementSettings.renderScale)
    }

    private fun stateExtras(state: AudioEffectState): Bundle = Bundle().apply {
        putInt(PlaybackCommands.EXTRA_AUDIO_SESSION_ID, state.sessionId)
        putBoolean(PlaybackCommands.EXTRA_LOUDNESS_SUPPORTED, state.loudnessSupported)
        putBoolean(PlaybackCommands.EXTRA_EQUALIZER_SUPPORTED, state.equalizerSupported)
        putFloat(PlaybackCommands.EXTRA_LOUDNESS_DB, state.loudnessDb)
        putBoolean(PlaybackCommands.EXTRA_EQUALIZER_ENABLED, state.equalizerEnabled)
        putFloat(PlaybackCommands.EXTRA_BASS_BOOST_DB, state.bassBoostDb)
        putString(PlaybackCommands.EXTRA_AUDIO_MESSAGE, state.message)
        putLong(PlaybackCommands.EXTRA_SLEEP_TIMER_ENDS_AT_MS, sleepTimerEndsAtMs ?: 0L)
        putAll(videoStateExtras())
    }

    private fun result(code: Int = SessionResult.RESULT_SUCCESS): ListenableFuture<SessionResult> =
        Futures.immediateFuture(SessionResult(code))

    private fun resultWithMessage(code: Int, message: String): ListenableFuture<SessionResult> =
        Futures.immediateFuture(
            SessionResult(
                code,
                Bundle().apply {
                    putString(PlaybackCommands.EXTRA_WARNING, message)
                    putLong(PlaybackCommands.EXTRA_SLEEP_TIMER_ENDS_AT_MS, sleepTimerEndsAtMs ?: 0L)
                    putAll(videoStateExtras())
                },
            ),
        )

    private fun resultWithWarning(message: String? = lastEffectError): ListenableFuture<SessionResult> {
        val extras = Bundle()
        message?.let { extras.putString(PlaybackCommands.EXTRA_WARNING, it) }
        if (enhancementSettings.enabled) {
            lastEffectError?.let { extras.putString(PlaybackCommands.EXTRA_EFFECT_ERROR, it) }
        }
        extras.putLong(PlaybackCommands.EXTRA_SLEEP_TIMER_ENDS_AT_MS, sleepTimerEndsAtMs ?: 0L)
        extras.putAll(videoStateExtras())
        return Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS, extras))
    }
}


/**
 * MX-style decoder modes:
 * HW = hardware decoders first, HW+ = hardware + extension renderers preferred,
 * SW = software decoders first (fixes files hardware rejects, uses more battery).
 */
@UnstableApi
private class PlayNestRenderersFactory(
    context: android.content.Context,
    private val mode: DecoderMode,
    private val audioDelayProcessor: AudioDelayProcessor,
) : DefaultRenderersFactory(context) {
    init {
        setEnableDecoderFallback(true)
        setExtensionRendererMode(
            if (mode == DecoderMode.HW_PLUS) EXTENSION_RENDERER_MODE_PREFER
            else EXTENSION_RENDERER_MODE_ON,
        )
        setMediaCodecSelector { mimeType, requiresSecureDecoder, requiresTunnelingDecoder ->
            val infos = MediaCodecUtil.getDecoderInfos(
                mimeType, requiresSecureDecoder, requiresTunnelingDecoder,
            )
            fun isSoftware(info: MediaCodecInfo): Boolean {
                val name = info.name.lowercase()
                return name.startsWith("c2.android") || name.startsWith("omx.google") ||
                    name.startsWith("c2.google")
            }
            when (mode) {
                DecoderMode.SW -> infos.sortedBy { if (isSoftware(it)) 0 else 1 }
                else -> infos.sortedBy { if (isSoftware(it)) 1 else 0 }
            }
        }
    }

    override fun buildAudioSink(
        context: android.content.Context,
        enableFloatOutput: Boolean,
        enableAudioTrackPlaybackParams: Boolean,
    ): AudioSink = DefaultAudioSink.Builder(context)
        // Float output bypasses custom processors; PCM keeps audio delay working.
        .setEnableFloatOutput(false)
        .setEnableAudioTrackPlaybackParams(enableAudioTrackPlaybackParams)
        .setAudioProcessors(arrayOf(audioDelayProcessor))
        .build()
}
