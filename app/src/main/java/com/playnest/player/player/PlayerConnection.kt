@file:OptIn(androidx.media3.common.util.UnstableApi::class)

package com.playnest.player.player

import android.content.ComponentName
import android.content.Context
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Tracks
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.session.MediaController
import androidx.media3.session.SessionResult
import androidx.media3.session.SessionToken
import com.playnest.player.data.MediaItemEntity
import java.util.concurrent.Executor

data class PlayerSnapshot(
    val isConnected: Boolean = false,
    val isPlaying: Boolean = false,
    val playWhenReady: Boolean = false,
    val playbackState: Int = androidx.media3.common.Player.STATE_IDLE,
    val currentPositionMs: Long = 0L,
    val durationMs: Long = 0L,
    val bufferedPercentage: Int = 0,
    val playbackSpeed: Float = 1f,
    val volume: Float = 1f,
    val currentMediaId: String? = null,
    val currentTitle: String? = null,
    val mediaItemCount: Int = 0,
    val currentMediaItemIndex: Int = 0,
    val hasNextMediaItem: Boolean = false,
    val hasPreviousMediaItem: Boolean = false,
    val repeatMode: Int = androidx.media3.common.Player.REPEAT_MODE_OFF,
    val shuffleModeEnabled: Boolean = false,
    val tracks: Tracks = Tracks.EMPTY,
    val errorMessage: String? = null,
    val audio: AudioEffectState = AudioEffectState(),
    val videoEnhancement: VideoEnhancementSettings = VideoEnhancementSettings(),
    val effectError: String? = null,
    val warning: String? = null,
    val sleepTimerEndsAtMs: Long? = null,
)

/**
 * Main-thread-friendly connection to [PlaybackService]. The service, not this class, owns ExoPlayer.
 */
class PlayerConnection(context: Context) {
    private data class PlayRequest(
        val items: List<MediaItemEntity>,
        val startIndex: Int,
    )

    private val appContext = context.applicationContext
    private val mainHandler = Handler(Looper.getMainLooper())
    private val mainExecutor = Executor { command -> mainHandler.post(command) }
    private val token = SessionToken(
        appContext,
        ComponentName(appContext, PlaybackService::class.java),
    )
    // Crash guard: a playback-service bind failure must show an error in the UI,
    // never close the whole app on open.
    private val connectionFuture = runCatching {
        MediaController.Builder(appContext, token).buildAsync()
    }.getOrNull()
    private var controller: MediaController? = null
    private var pendingPlay: PlayRequest? = null
    private val disabledTrackTypes = mutableSetOf<Int>()
    private var closed = false

    private val _snapshot = kotlinx.coroutines.flow.MutableStateFlow(PlayerSnapshot())
    val snapshot: kotlinx.coroutines.flow.StateFlow<PlayerSnapshot> = _snapshot
    val player: androidx.media3.common.Player? get() = controller
    var lastRequestedItem: MediaItemEntity? = null
        private set
    private var requestedFromMediaId: String? = null
    private var lastRequestedItems: List<MediaItemEntity> = emptyList()
    private var lastRequestedStartIndex = 0
    private var commandErrorMessage: String? = null
    private val commandVersions = mutableMapOf<String, Long>()
    private var nextCommandVersion = 0L
    private var latestVideoStateVersion = 0L
    private var latestAudioStateVersion = 0L
    private var latestSleepTimerVersion = 0L

    private var lastSleepStateRequestMs = 0L

    private val ticker = object : Runnable {
        override fun run() {
            if (closed) return
            refresh()
            val timerEndsAt = _snapshot.value.sleepTimerEndsAtMs
            val now = System.currentTimeMillis()
            if (timerEndsAt != null && now - lastSleepStateRequestMs >= 1_000L) {
                lastSleepStateRequestMs = now
                requestState()
            }
            mainHandler.postDelayed(this, 250L)
        }
    }

    private val playerListener = object : androidx.media3.common.Player.Listener {
        override fun onPlaybackStateChanged(playbackState: Int) = refresh()
        override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) = refresh()
        override fun onIsPlayingChanged(isPlaying: Boolean) = refresh()
        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) = refresh()
        override fun onTimelineChanged(timeline: androidx.media3.common.Timeline, reason: Int) = refresh()
        override fun onRepeatModeChanged(repeatMode: Int) = refresh()
        override fun onShuffleModeEnabledChanged(shuffleModeEnabled: Boolean) = refresh()
        override fun onTracksChanged(tracks: Tracks) = refresh()
        override fun onAudioSessionIdChanged(audioSessionId: Int) {
            refresh()
            requestState()
        }
        override fun onPlayerError(error: PlaybackException) {
            commandErrorMessage = null
            _snapshot.value = _snapshot.value.copy(errorMessage = playbackErrorMessage(error))
        }
    }

    private var pendingPlaybackSpeed: Float? = null

    init {
        if (connectionFuture == null) {
            _snapshot.value = _snapshot.value.copy(
                errorMessage = "Playback service could not start on this device",
            )
        }
        connectionFuture?.addListener({
            if (closed) return@addListener
            try {
                val connectedController = connectionFuture?.get() ?: return@addListener
                controller = connectedController
                connectedController.addListener(playerListener)
                _snapshot.value = _snapshot.value.copy(isConnected = true)
                refresh()
                disabledTrackTypes.toList().forEach { setTrackTypeDisabled(it, true) }
                val pending = pendingPlay
                pendingPlay = null
                if (pending != null) play(pending.items, pending.startIndex)
                requestState()
                pendingPlaybackSpeed?.let { speed ->
                    pendingPlaybackSpeed = null
                    connectedController.setPlaybackSpeed(speed)
                }
                mainHandler.post(ticker)
            } catch (error: Exception) {
                _snapshot.value = _snapshot.value.copy(
                    errorMessage = error.message ?: "Unable to connect to the playback service",
                )
            }
        }, mainExecutor)
    }

    fun play(item: MediaItemEntity) = play(listOf(item))

    /** Plays a validated local library queue, starting at the requested item. */
    fun play(items: List<MediaItemEntity>, startIndex: Int = 0) {
        if (closed || items.isEmpty()) return
        val safeStartIndex = startIndex.coerceIn(0, items.lastIndex)
        val request = PlayRequest(items, safeStartIndex)
        requestedFromMediaId = controller?.currentMediaItem?.mediaId
            ?: controller?.currentMediaItem?.localConfiguration?.uri?.toString()
            ?: _snapshot.value.currentMediaId
        lastRequestedItem = items[safeStartIndex]
        lastRequestedItems = items
        lastRequestedStartIndex = safeStartIndex
        commandErrorMessage = null
        _snapshot.value = _snapshot.value.copy(errorMessage = null, warning = null)
        val currentController = controller
        if (currentController == null) {
            pendingPlay = request
            return
        }
        pendingPlay = null
        val args = PlaybackCommands.arguments(PlaybackCommands.OPERATION_PLAY).apply {
            putStringArrayList(PlaybackCommands.EXTRA_QUEUE_URIS, ArrayList(items.map { it.uri }))
            putStringArrayList(PlaybackCommands.EXTRA_QUEUE_IDS, ArrayList(items.map { it.id }))
            putStringArrayList(PlaybackCommands.EXTRA_QUEUE_TITLES, ArrayList(items.map { it.name }))
            putLongArray(
                PlaybackCommands.EXTRA_QUEUE_START_MS,
                items.map { it.lastPositionMs.coerceAtLeast(0L) }.toLongArray(),
            )
            putInt(PlaybackCommands.EXTRA_START_INDEX, safeStartIndex)
        }
        send(args) { result, _ ->
            val warning = result.extras.getString(PlaybackCommands.EXTRA_WARNING)
            if (result.resultCode == SessionResult.RESULT_SUCCESS) {
                commandErrorMessage = null
                _snapshot.value = _snapshot.value.copy(errorMessage = null, warning = warning)
            } else {
                val message = warning ?: "Unable to open this local video"
                commandErrorMessage = message
                _snapshot.value = _snapshot.value.copy(
                    errorMessage = message,
                    warning = null,
                )
            }
        }
    }

    /** Re-prepares the last local queue and resumes at the last known position after an error. */
    fun retry() {
        val items = lastRequestedItems.ifEmpty {
            lastRequestedItem?.let { listOf(it) }.orEmpty()
        }
        if (items.isEmpty()) return
        val currentIndex = items.indexOfFirst { it.id == _snapshot.value.currentMediaId }
            .takeIf { it >= 0 } ?: lastRequestedStartIndex.coerceIn(0, items.lastIndex)
        val position = _snapshot.value.currentPositionMs
        val updated = items.mapIndexed { index, item ->
            if (index == currentIndex) {
                item.copy(lastPositionMs = if (position > 0L) position else item.lastPositionMs)
            } else {
                item
            }
        }
        play(updated, currentIndex)
    }

    fun pause() {
        controller?.pause()
        refresh()
    }

    fun togglePlay() {
        val currentController = controller ?: return
        if (currentController.playWhenReady) currentController.pause() else currentController.play()
        refresh()
    }

    fun next() {
        val currentController = controller ?: return
        // Queue navigation is snapshot-driven; do not keep prioritizing the original play request.
        lastRequestedItem = null
        requestedFromMediaId = null
        currentController.seekToNextMediaItem()
        refresh()
    }

    fun previous() {
        val currentController = controller ?: return
        lastRequestedItem = null
        requestedFromMediaId = null
        currentController.seekToPreviousMediaItem()
        refresh()
    }

    fun cycleRepeatMode() {
        val current = controller ?: return
        val nextMode = when (current.repeatMode) {
            androidx.media3.common.Player.REPEAT_MODE_OFF -> androidx.media3.common.Player.REPEAT_MODE_ALL
            androidx.media3.common.Player.REPEAT_MODE_ALL -> androidx.media3.common.Player.REPEAT_MODE_ONE
            else -> androidx.media3.common.Player.REPEAT_MODE_OFF
        }
        current.repeatMode = nextMode
        refresh()
    }

    fun toggleShuffle() {
        val current = controller ?: return
        current.shuffleModeEnabled = !current.shuffleModeEnabled
        refresh()
    }

    fun seekTo(positionMs: Long) {
        controller?.seekTo(positionMs.coerceAtLeast(0L))
        refresh()
    }

    fun seekBy(deltaMs: Long) {
        val current = _snapshot.value
        val duration = if (current.durationMs > 0L) current.durationMs else Long.MAX_VALUE
        val target = try {
            Math.addExact(current.currentPositionMs, deltaMs)
        } catch (_: ArithmeticException) {
            if (deltaMs < 0L) 0L else Long.MAX_VALUE
        }
        seekTo(target.coerceIn(0L, duration))
    }

    fun setPlaybackSpeed(speed: Float) {
        val safeSpeed = if (speed.isFinite()) speed.coerceIn(0.25f, 4f) else 1f
        val current = controller
        if (current == null) {
            pendingPlaybackSpeed = safeSpeed
            return
        }
        current.setPlaybackSpeed(safeSpeed)
        refresh()
    }

    fun setVolume(volume: Float) {
        val safeVolume = if (volume.isFinite()) volume.coerceIn(0f, 1f) else 1f
        controller?.volume = safeVolume
        refresh()
    }

    fun selectTrack(groupIndex: Int, trackIndex: Int) {
        val currentController = controller ?: return
        val group = _snapshot.value.tracks.groups.getOrNull(groupIndex) ?: return
        if (trackIndex !in 0 until group.length) return
        disabledTrackTypes -= group.type
        val parameters = currentController.trackSelectionParameters.buildUpon()
            .setTrackTypeDisabled(group.type, false)
            .setOverrideForType(TrackSelectionOverride(group.mediaTrackGroup, trackIndex))
            .build()
        currentController.trackSelectionParameters = parameters
        refresh()
    }

    fun setTrackTypeDisabled(trackType: Int, disabled: Boolean) {
        if (disabled) disabledTrackTypes += trackType else disabledTrackTypes -= trackType
        val currentController = controller ?: return
        val builder = currentController.trackSelectionParameters.buildUpon()
            .setTrackTypeDisabled(trackType, disabled)
        if (disabled) builder.clearOverridesOfType(trackType)
        currentController.trackSelectionParameters = builder.build()
        refresh()
    }

    fun setVideoEffects(settings: VideoEnhancementSettings) {
        val args = PlaybackCommands.arguments(PlaybackCommands.OPERATION_SET_VIDEO_EFFECTS).apply {
            putBoolean(PlaybackCommands.EXTRA_ENABLED, settings.enabled)
            putFloat(PlaybackCommands.EXTRA_BRIGHTNESS, settings.brightness)
            putFloat(PlaybackCommands.EXTRA_CONTRAST, settings.contrast)
            putFloat(PlaybackCommands.EXTRA_SATURATION, settings.saturation)
            putFloat(PlaybackCommands.EXTRA_WARMTH, settings.warmth)
            putFloat(PlaybackCommands.EXTRA_RENDER_SCALE, settings.renderScale)
        }
        send(args) { result, version ->
            if (version == latestVideoStateVersion) {
                _snapshot.value = _snapshot.value.copy(
                    warning = result.extras.getString(PlaybackCommands.EXTRA_WARNING),
                    effectError = result.extras.getString(PlaybackCommands.EXTRA_EFFECT_ERROR),
                )
            }
        }
    }

    fun setAudioEffects(loudnessDb: Float, equalizerEnabled: Boolean, bassBoostDb: Float) {
        val args = PlaybackCommands.arguments(PlaybackCommands.OPERATION_SET_AUDIO_EFFECTS).apply {
            putFloat(PlaybackCommands.EXTRA_LOUDNESS_DB, loudnessDb)
            putBoolean(PlaybackCommands.EXTRA_EQUALIZER_ENABLED, equalizerEnabled)
            putFloat(PlaybackCommands.EXTRA_BASS_BOOST_DB, bassBoostDb)
        }
        send(args) { result, version ->
            if (version == latestAudioStateVersion) updateAudioState(result.extras)
        }
    }

    fun resetAudioEffects() {
        setAudioEffects(0f, false, 0f)
    }

    fun requestState() {
        if (controller == null) return
        send(PlaybackCommands.arguments(PlaybackCommands.OPERATION_GET_STATE)) { result, version ->
            if (version == latestAudioStateVersion) updateAudioState(result.extras)
            val timerEndsAt = result.extras.getLong(PlaybackCommands.EXTRA_SLEEP_TIMER_ENDS_AT_MS)
            _snapshot.value = _snapshot.value.copy(
                effectError = if (version == latestVideoStateVersion) {
                    result.extras.getString(PlaybackCommands.EXTRA_EFFECT_ERROR)
                } else {
                    _snapshot.value.effectError
                },
                sleepTimerEndsAtMs = if (version == latestSleepTimerVersion &&
                    result.resultCode == SessionResult.RESULT_SUCCESS
                ) {
                    timerEndsAt.takeIf { it > 0L }
                } else {
                    _snapshot.value.sleepTimerEndsAtMs
                },
            )
        }
    }

    /** Schedules a pause in the service, which remains alive when the player screen closes. */
    fun setAudioDelay(delayMs: Long) {
        val args = PlaybackCommands.arguments(PlaybackCommands.OPERATION_SET_AUDIO_DELAY).apply {
            putLong(PlaybackCommands.EXTRA_AUDIO_DELAY_MS, delayMs.coerceIn(-2_000L, 2_000L))
        }
        send(args) { _, _ -> }
    }

    fun setSleepTimer(minutes: Int?) {
        val currentController = controller
        if (currentController == null) {
            _snapshot.value = _snapshot.value.copy(warning = "Playback service is still connecting")
            return
        }
        val args = PlaybackCommands.arguments(PlaybackCommands.OPERATION_SET_SLEEP_TIMER).apply {
            putInt(PlaybackCommands.EXTRA_SLEEP_TIMER_MINUTES, minutes ?: 0)
        }
        send(args) { result, version ->
            if (result.resultCode != SessionResult.RESULT_SUCCESS) {
                _snapshot.value = _snapshot.value.copy(
                    warning = result.extras.getString(PlaybackCommands.EXTRA_WARNING)
                        ?: "The sleep timer could not be changed",
                )
                return@send
            }
            val endsAt = result.extras.getLong(PlaybackCommands.EXTRA_SLEEP_TIMER_ENDS_AT_MS)
            _snapshot.value = _snapshot.value.copy(
                sleepTimerEndsAtMs = if (version == latestSleepTimerVersion) {
                    endsAt.takeIf { it > 0L }
                } else {
                    _snapshot.value.sleepTimerEndsAtMs
                },
                warning = result.extras.getString(PlaybackCommands.EXTRA_WARNING),
            )
            if (version == latestSleepTimerVersion) lastSleepStateRequestMs = 0L
        }
    }

    fun close() {
        if (closed) return
        closed = true
        mainHandler.removeCallbacks(ticker)
        controller?.removeListener(playerListener)
        connectionFuture?.let { MediaController.releaseFuture(it) }
        controller = null
        pendingPlay = null
        lastRequestedItems = emptyList()
        lastRequestedItem = null
        requestedFromMediaId = null
        disabledTrackTypes.clear()
        commandErrorMessage = null
        commandVersions.clear()
        _snapshot.value = _snapshot.value.copy(isConnected = false, errorMessage = null, warning = null)
    }

    private fun refresh() {
        val currentController = controller ?: return
        if (closed) return
        val item = currentController.currentMediaItem
        val currentMediaId = item?.mediaId ?: item?.localConfiguration?.uri?.toString()
        val requested = lastRequestedItem
        if (requested != null && pendingPlay == null &&
            (currentMediaId == requested.id ||
                (currentMediaId != null && currentMediaId != requestedFromMediaId))
        ) {
            // The request has either been observed or the user/system moved to another item.
            // Do not keep preferring the old request over the controller's actual selection.
            lastRequestedItem = null
            requestedFromMediaId = null
        }
        val duration = currentController.duration
        val metadata = item?.mediaMetadata ?: currentController.mediaMetadata
        _snapshot.value = _snapshot.value.copy(
            isConnected = true,
            isPlaying = currentController.isPlaying,
            playWhenReady = currentController.playWhenReady,
            playbackState = currentController.playbackState,
            currentPositionMs = currentController.currentPosition.coerceAtLeast(0L),
            durationMs = if (duration == C.TIME_UNSET) 0L else duration.coerceAtLeast(0L),
            bufferedPercentage = currentController.bufferedPercentage,
            playbackSpeed = currentController.playbackParameters.speed,
            volume = currentController.volume,
            currentMediaId = currentMediaId,
            currentTitle = metadata.title?.toString() ?: item?.mediaId,
            mediaItemCount = currentController.mediaItemCount.coerceAtLeast(0),
            currentMediaItemIndex = currentController.currentMediaItemIndex.coerceAtLeast(0),
            hasNextMediaItem = currentController.hasNextMediaItem(),
            hasPreviousMediaItem = currentController.hasPreviousMediaItem(),
            repeatMode = currentController.repeatMode,
            shuffleModeEnabled = currentController.shuffleModeEnabled,
            tracks = currentController.currentTracks,
            errorMessage = currentController.playerError?.let(::playbackErrorMessage) ?: commandErrorMessage,
        )
    }

    private fun playbackErrorMessage(error: PlaybackException): String {
        val detail = error.message?.takeIf { it.isNotBlank() }
        return when (error.errorCode) {
            PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED,
            PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED,
            PlaybackException.ERROR_CODE_DECODING_FORMAT_EXCEEDS_CAPABILITIES,
            PlaybackException.ERROR_CODE_DECODER_INIT_FAILED,
            PlaybackException.ERROR_CODE_DECODER_QUERY_FAILED,
            PlaybackException.ERROR_CODE_DECODING_FAILED,
            -> "This video uses a container or codec that this device cannot decode. Try another file or a device with broader codec support."
            PlaybackException.ERROR_CODE_IO_FILE_NOT_FOUND,
            PlaybackException.ERROR_CODE_IO_NO_PERMISSION,
            PlaybackException.ERROR_CODE_PERMISSION_DENIED,
            -> "The local video is missing or its read permission is no longer available. Choose it again."
            else -> detail ?: "Playback failed. Check the local file and try again."
        }
    }

    private fun send(
        args: Bundle,
        onResult: (SessionResult, Long) -> Unit = { _, _ -> },
    ) {
        val currentController = controller ?: return
        val operation = args.getString(PlaybackCommands.EXTRA_OPERATION).orEmpty()
        val version = ++nextCommandVersion
        commandVersions[operation] = version
        // Every response can contain video state. Audio and timer state have narrower producers;
        // a newer command must invalidate only the state categories it can overwrite.
        when (operation) {
            PlaybackCommands.OPERATION_GET_STATE -> {
                latestVideoStateVersion = version
                latestAudioStateVersion = version
                latestSleepTimerVersion = version
            }
            PlaybackCommands.OPERATION_SET_AUDIO_EFFECTS -> {
                latestVideoStateVersion = version
                latestAudioStateVersion = version
            }
            PlaybackCommands.OPERATION_SET_SLEEP_TIMER -> {
                latestVideoStateVersion = version
                latestSleepTimerVersion = version
            }
            else -> latestVideoStateVersion = version
        }
        val commandFuture = try {
            currentController.sendCustomCommand(PlaybackCommands.command, args)
        } catch (error: Exception) {
            if (commandVersions[operation] != version) return
            val message = error.message ?: "The playback command could not be completed"
            if (operation == PlaybackCommands.OPERATION_PLAY) {
                commandErrorMessage = message
                _snapshot.value = _snapshot.value.copy(errorMessage = message, warning = null)
            } else if (version == nextCommandVersion) {
                _snapshot.value = _snapshot.value.copy(warning = message)
            }
            return
        }
        commandFuture.addListener({
            if (closed || commandVersions[operation] != version) return@addListener
            try {
                val result = commandFuture.get()
                if (version == latestVideoStateVersion) updateVideoState(result.extras)
                onResult(result, version)
                if (result.resultCode != SessionResult.RESULT_SUCCESS &&
                    version == nextCommandVersion &&
                    _snapshot.value.warning == null && _snapshot.value.errorMessage == null
                ) {
                    _snapshot.value = _snapshot.value.copy(
                        warning = "The playback command could not be completed",
                    )
                }
            } catch (error: Exception) {
                if (commandVersions[operation] != version) return@addListener
                val message = error.message ?: "The playback command could not be completed"
                if (operation == PlaybackCommands.OPERATION_PLAY) {
                    commandErrorMessage = message
                    _snapshot.value = _snapshot.value.copy(errorMessage = message, warning = null)
                } else if (version == nextCommandVersion) {
                    _snapshot.value = _snapshot.value.copy(warning = message)
                }
            }
        }, mainExecutor)
    }

    private fun updateVideoState(extras: Bundle) {
        if (!extras.containsKey(PlaybackCommands.EXTRA_VIDEO_ENABLED)) return
        val current = _snapshot.value.videoEnhancement
        _snapshot.value = _snapshot.value.copy(
            videoEnhancement = VideoEnhancementSettings(
                enabled = extras.getBoolean(PlaybackCommands.EXTRA_VIDEO_ENABLED, current.enabled),
                brightness = extras.getFloat(PlaybackCommands.EXTRA_BRIGHTNESS, current.brightness),
                contrast = extras.getFloat(PlaybackCommands.EXTRA_CONTRAST, current.contrast),
                saturation = extras.getFloat(PlaybackCommands.EXTRA_SATURATION, current.saturation),
                warmth = extras.getFloat(PlaybackCommands.EXTRA_WARMTH, current.warmth),
                renderScale = extras.getFloat(PlaybackCommands.EXTRA_RENDER_SCALE, current.renderScale),
            ),
        )
    }

    private fun updateAudioState(extras: Bundle) {
        val current = _snapshot.value.audio
        _snapshot.value = _snapshot.value.copy(
            audio = AudioEffectState(
                sessionId = extras.getInt(
                    PlaybackCommands.EXTRA_AUDIO_SESSION_ID,
                    current.sessionId,
                ),
                loudnessSupported = extras.getBoolean(
                    PlaybackCommands.EXTRA_LOUDNESS_SUPPORTED,
                    current.loudnessSupported,
                ),
                equalizerSupported = extras.getBoolean(
                    PlaybackCommands.EXTRA_EQUALIZER_SUPPORTED,
                    current.equalizerSupported,
                ),
                loudnessDb = extras.getFloat(
                    PlaybackCommands.EXTRA_LOUDNESS_DB,
                    current.loudnessDb,
                ),
                equalizerEnabled = extras.getBoolean(
                    PlaybackCommands.EXTRA_EQUALIZER_ENABLED,
                    current.equalizerEnabled,
                ),
                bassBoostDb = extras.getFloat(
                    PlaybackCommands.EXTRA_BASS_BOOST_DB,
                    current.bassBoostDb,
                ),
                message = if (extras.containsKey(PlaybackCommands.EXTRA_AUDIO_MESSAGE)) {
                    extras.getString(PlaybackCommands.EXTRA_AUDIO_MESSAGE)
                } else {
                    current.message
                },
            ),
        )
    }
}
