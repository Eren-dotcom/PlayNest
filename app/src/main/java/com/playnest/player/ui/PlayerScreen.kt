@file:OptIn(androidx.media3.common.util.UnstableApi::class)

package com.playnest.player.ui

import android.app.Activity
import android.app.PictureInPictureParams
import android.content.ContextWrapper
import android.content.pm.PackageManager
import android.net.Uri
import android.view.LayoutInflater
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.C
import androidx.media3.common.Player
import androidx.media3.common.Tracks
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import com.playnest.player.R
import com.playnest.player.data.AiUiState
import com.playnest.player.data.LocalVideoFormats
import com.playnest.player.data.MediaItemEntity
import com.playnest.player.data.PlayNestViewModel
import com.playnest.player.ai.WhisperModelCatalog
import com.playnest.player.ai.WhisperModelPrecision
import com.playnest.player.player.AudioEffectState
import com.playnest.player.player.PlayerConnection
import com.playnest.player.player.PlayerGestures
import com.playnest.player.player.PlaybackTimeParser
import com.playnest.player.player.PlayerSnapshot
import com.playnest.player.player.VideoEnhancementSettings
import com.playnest.player.subtitles.ParsedSubtitle
import com.playnest.player.subtitles.SubtitleParser
import com.playnest.player.subtitles.SubtitlePosition
import com.playnest.player.subtitles.SubtitleStyle
import kotlinx.coroutines.delay
import java.util.Locale
import kotlin.math.abs

private enum class PlayerPanel { SUBTITLES, ENHANCE, AUDIO, TRACKS, MORE }
private enum class SubtitleMode { OFF, SIDECAR, CUSTOM, EMBEDDED }

/** Associates a picker result with the video that was open when the picker was launched. */
private data class SubtitlePickerRequest(val uri: Uri, val itemId: String?)

@Composable
fun PlayerScreen(
    connection: PlayerConnection,
    viewModel: PlayNestViewModel,
    item: MediaItemEntity?,
    onBack: () -> Unit,
) {
    val snapshot by connection.snapshot.collectAsState()
    val aiState by viewModel.aiState.collectAsState()
    val context = LocalContext.current
    var panel by remember { mutableStateOf<PlayerPanel?>(null) }
    val controlsVisibleState = remember { mutableStateOf(true) }
    var controlsVisible by controlsVisibleState
    var screenLocked by remember { mutableStateOf(false) }
    var resizeMode by remember { mutableStateOf(AspectRatioFrameLayout.RESIZE_MODE_FIT) }
    var enhancement by remember(item?.id) { mutableStateOf(snapshot.videoEnhancement) }
    var enhancementDirty by remember(item?.id) { mutableStateOf(false) }
    var subtitleOffsetMs by remember { mutableStateOf(0L) }
    var captionLanguage by remember { mutableStateOf("") }
    var subtitleStyle by remember { mutableStateOf(SubtitleStyle()) }
    var subtitle by remember(item?.id) { mutableStateOf<ParsedSubtitle?>(null) }
    var sidecarSubtitle by remember(item?.id) { mutableStateOf<ParsedSubtitle?>(null) }
    var subtitleMode by remember(item?.id) { mutableStateOf(SubtitleMode.OFF) }
    var subtitleMessage by remember(item?.id) { mutableStateOf<String?>(null) }
    var pipMessage by remember { mutableStateOf<String?>(null) }
    var gestureFeedback by remember { mutableStateOf<String?>(null) }
    var scrubbing by remember { mutableStateOf(false) }
    var scrubPosition by remember { mutableStateOf(0f) }
    var lastSavedPosition by remember(item?.id) { mutableStateOf(item?.lastPositionMs ?: 0L) }

    var subtitlePickerRequest by remember(item?.id) {
        mutableStateOf<SubtitlePickerRequest?>(null)
    }
    var subtitleLoadGeneration by remember { mutableStateOf(0L) }

    fun invalidateSubtitleLoads() {
        subtitleLoadGeneration += 1
        subtitlePickerRequest = null
    }

    val subtitlePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            subtitleMessage = null
            invalidateSubtitleLoads()
            // Load before changing the active mode so a bad file does not discard working captions.
            subtitlePickerRequest = SubtitlePickerRequest(uri, item?.id)
        }
    }
    val whisperModelPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) viewModel.importWhisperModel(uri)
    }
    val enhancementModelPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) viewModel.importEnhancementModel(uri)
    }

    LaunchedEffect(item?.id) {
        lastSavedPosition = item?.lastPositionMs ?: 0L
        subtitle = null
        sidecarSubtitle = null
        subtitlePickerRequest = null
        subtitleOffsetMs = 0L
        subtitleMessage = null
        subtitleMode = SubtitleMode.OFF
        subtitleLoadGeneration += 1
        val generation = subtitleLoadGeneration
        if (item != null) {
            val result = viewModel.loadSubtitle(item)
            if (generation != subtitleLoadGeneration) return@LaunchedEffect
            subtitle = result.subtitle
            sidecarSubtitle = result.subtitle
            subtitleMessage = result.error
            subtitleMode = if (result.subtitle != null) SubtitleMode.SIDECAR else SubtitleMode.OFF
        }
    }

    LaunchedEffect(item?.id, snapshot.videoEnhancement) {
        if (!enhancementDirty) enhancement = snapshot.videoEnhancement
    }

    LaunchedEffect(item?.id, subtitlePickerRequest) {
        val request = subtitlePickerRequest ?: return@LaunchedEffect
        if (request.itemId != item?.id) return@LaunchedEffect
        val generation = subtitleLoadGeneration
        val result = viewModel.loadSubtitleFile(request.uri)
        // The item or the user's latest subtitle choice may have changed during the read.
        if (generation != subtitleLoadGeneration || request.itemId != item?.id) return@LaunchedEffect
        subtitlePickerRequest = null
        if (result.subtitle != null) {
            subtitle = result.subtitle
            subtitleMessage = null
            subtitleMode = SubtitleMode.CUSTOM
            connection.setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
        } else {
            // Keep the current subtitle and mode when an external file cannot be parsed.
            subtitleMessage = result.error ?: "This subtitle format could not be parsed"
        }
    }

    LaunchedEffect(aiState.captionUri, aiState.captionSourceId, item?.id) {
        val uri = aiState.captionUri ?: return@LaunchedEffect
        if (aiState.captionSourceId != item?.id) return@LaunchedEffect
        val generation = subtitleLoadGeneration
        val result = viewModel.loadSubtitleFile(uri)
        if (generation != subtitleLoadGeneration || aiState.captionSourceId != item?.id) return@LaunchedEffect
        if (result.subtitle != null) {
            subtitle = result.subtitle
            subtitleMessage = null
            subtitleMode = SubtitleMode.CUSTOM
            connection.setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
        } else {
            subtitleMessage = result.error ?: "The generated captions could not be read"
        }
    }

    LaunchedEffect(subtitleMode) {
        // OFF disables all captions; EMBEDDED is the only mode that enables the player's text renderer.
        connection.setTrackTypeDisabled(C.TRACK_TYPE_TEXT, subtitleMode != SubtitleMode.EMBEDDED)
    }

    LaunchedEffect(controlsVisible, panel, scrubbing) {
        if (controlsVisible && panel == null && !scrubbing) {
            delay(4_000L)
            controlsVisible = false
        }
    }

    LaunchedEffect(gestureFeedback) {
        if (gestureFeedback != null) {
            delay(900L)
            gestureFeedback = null
        }
    }

    LaunchedEffect(snapshot.currentPositionMs, snapshot.playbackState, item?.id) {
        val currentItem = item ?: return@LaunchedEffect
        if (snapshot.currentMediaId != currentItem.id) return@LaunchedEffect
        val position = positionForLibrary(snapshot)
        if (snapshot.playbackState != Player.STATE_ENDED &&
            abs(position - lastSavedPosition) >= 5_000L
        ) {
            lastSavedPosition = position
            viewModel.updatePosition(currentItem, position)
        }
    }

    LaunchedEffect(snapshot.playbackState, item?.id) {
        val currentItem = item ?: return@LaunchedEffect
        if (snapshot.currentMediaId == currentItem.id &&
            snapshot.playbackState == Player.STATE_ENDED
        ) {
            lastSavedPosition = 0L
            viewModel.updatePosition(currentItem, 0L)
        }
    }

    LaunchedEffect(snapshot.currentPositionMs, scrubbing) {
        if (!scrubbing) scrubPosition = snapshot.currentPositionMs.toFloat()
    }

    LaunchedEffect(snapshot.isPlaying, snapshot.playbackState, item?.id) {
        val currentItem = item ?: return@LaunchedEffect
        val position = positionForLibrary(snapshot)
        if (!snapshot.isPlaying && snapshot.currentMediaId == currentItem.id &&
            snapshot.playbackState != Player.STATE_ENDED && position > 0L
        ) {
            lastSavedPosition = position
            viewModel.updatePosition(currentItem, position)
        }
    }

    val latestSnapshot by rememberUpdatedState(snapshot)
    DisposableEffect(item?.id) {
        val disposedItem = item
        onDispose {
            val current = disposedItem
            val currentSnapshot = latestSnapshot
            if (current != null && currentSnapshot.currentMediaId == current.id &&
                (currentSnapshot.currentPositionMs > 0L ||
                    currentSnapshot.playbackState == Player.STATE_ENDED)
            ) {
                viewModel.updatePosition(current, positionForLibrary(currentSnapshot))
            }
        }
    }

    val retryItem = item ?: connection.lastRequestedItem
    val currentSubtitle = subtitle
    val activeCues = remember(currentSubtitle, subtitleMode, subtitleOffsetMs, snapshot.currentPositionMs) {
        if ((subtitleMode == SubtitleMode.SIDECAR || subtitleMode == SubtitleMode.CUSTOM) && currentSubtitle != null) {
            SubtitleParser.activeCues(currentSubtitle, snapshot.currentPositionMs, subtitleOffsetMs)
        } else {
            emptyList()
        }
    }

    val seekAdjacentCue: (Int) -> Unit = { direction ->
        val cues = subtitle
        if (cues != null &&
            (subtitleMode == SubtitleMode.SIDECAR || subtitleMode == SubtitleMode.CUSTOM)
        ) {
            val target = SubtitleParser.adjacentCue(
                cues,
                snapshot.currentPositionMs,
                subtitleOffsetMs,
                direction,
            )
            if (target != null) {
                val targetPosition = SubtitleParser.shiftTime(target.startMs, subtitleOffsetMs)
                if (targetPosition != null) {
                    connection.seekTo(targetPosition.coerceAtLeast(0L))
                    controlsVisible = true
                }
            }
        }
    }

    val selectTrack: (Int, Int) -> Unit = { groupIndex, trackIndex ->
        if (snapshot.tracks.groups.getOrNull(groupIndex)?.type == C.TRACK_TYPE_TEXT) {
            invalidateSubtitleLoads()
            subtitleMode = SubtitleMode.EMBEDDED
        }
        connection.selectTrack(groupIndex, trackIndex)
    }
    val disableTextTrack: (Int, Boolean) -> Unit = { type, disabled ->
        if (type == C.TRACK_TYPE_TEXT) {
            invalidateSubtitleLoads()
            subtitleMode = if (disabled) SubtitleMode.OFF else SubtitleMode.EMBEDDED
        }
        connection.setTrackTypeDisabled(type, disabled)
    }

    val gestures = remember(context, connection) {
        PlayerGestures(
            context,
            onTap = { controlsVisibleState.value = !controlsVisibleState.value },
            onSeekBy = connection::seekBy,
            onDoubleTap = connection::togglePlay,
            onBrightnessChange = { brightness ->
                gestureFeedback = "Brightness ${(brightness * 100f).toInt()}%"
            },
            onVolumeChange = { volume ->
                gestureFeedback = "Volume ${(volume * 100f).toInt()}%"
            },
        )
    }
    // AndroidView retains the factory listener. Read the latest detector at event time so
    // recomposition cannot leave an old detector enabled or holding stale callbacks.
    val currentGestures = rememberUpdatedState(gestures)
    val currentScreenLocked = rememberUpdatedState(screenLocked)

    Box(modifier = Modifier.fillMaxSize().background(Color.Black)) {
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { ctx ->
                val view = LayoutInflater.from(ctx).inflate(R.layout.playnest_player, null) as PlayerView
                view.isClickable = true
                view.setOnTouchListener { _, event ->
                    val activeGestures = currentGestures.value
                    activeGestures.enabled = !currentScreenLocked.value
                    activeGestures.onTouchEvent(event, view.width)
                    true
                }
                view
            },
            update = { view ->
                currentGestures.value.enabled = !screenLocked
                view.player = connection.player
                view.resizeMode = resizeMode
                view.useController = false
                view.controllerAutoShow = false
            },
        )

        gestureFeedback?.let { feedback ->
            Text(
                feedback,
                color = Color.White,
                style = MaterialTheme.typography.titleLarge,
                modifier = Modifier
                    .align(Alignment.Center)
                    .background(Color(0xB3000000), RoundedCornerShape(8.dp))
                    .padding(horizontal = 20.dp, vertical = 12.dp),
            )
        }

        if (activeCues.isNotEmpty()) {
            val alignment = when (subtitleStyle.position) {
                SubtitlePosition.TOP -> Alignment.TopCenter
                SubtitlePosition.MIDDLE -> Alignment.Center
                SubtitlePosition.BOTTOM -> Alignment.BottomCenter
                else -> Alignment.BottomCenter
            }
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = alignment) {
                Surface(
                    color = Color(subtitleStyle.backgroundColor),
                    shape = RoundedCornerShape(5.dp),
                    modifier = Modifier
                        .shadow(
                            elevation = if (subtitleStyle.shadow) 4.dp else 0.dp,
                            shape = RoundedCornerShape(5.dp),
                        )
                        .padding(horizontal = 24.dp, vertical = if (subtitleStyle.position == SubtitlePosition.BOTTOM) 104.dp else 24.dp),
                ) {
                    Text(
                        text = activeCues.joinToString("\n") { it.text },
                        color = Color(subtitleStyle.textColor),
                        fontSize = subtitleStyle.textSizeSp.sp,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                    )
                }
            }
        }

        if (screenLocked) {
            TextButton(
                onClick = { screenLocked = false; controlsVisible = true },
                modifier = Modifier.align(Alignment.TopEnd).padding(12.dp),
            ) { Text("Unlock", color = MaterialTheme.colorScheme.primary) }
        }

        if (controlsVisible) {
            Row(
                modifier = Modifier.fillMaxWidth().background(Color(0xCC0C0D0F)).padding(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TextButton(onClick = onBack) { Text("Library", color = MaterialTheme.colorScheme.primary) }
                Column(modifier = Modifier.weight(1f).padding(horizontal = 8.dp)) {
                    Text(snapshot.currentTitle ?: item?.name ?: "Local video", maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleLarge)
                    Text(
                        if (snapshot.mediaItemCount > 1) {
                            "${snapshot.currentMediaItemIndex + 1}/${snapshot.mediaItemCount} · OFFLINE"
                        } else {
                            "OFFLINE PLAYBACK"
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                TextButton(onClick = { panel = PlayerPanel.MORE }) { Text("More") }
            }

            Column(
                modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth().background(Color(0xE60C0D0F)).padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                val duration = snapshot.durationMs.coerceAtLeast(1L)
                Slider(
                    value = scrubPosition.coerceIn(0f, duration.toFloat()),
                    onValueChange = { scrubbing = true; scrubPosition = it },
                    onValueChangeFinished = {
                        connection.seekTo(scrubPosition.toLong())
                        scrubbing = false
                    },
                    valueRange = 0f..duration.toFloat(),
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(formatDuration(snapshot.currentPositionMs), style = MaterialTheme.typography.bodySmall)
                    Spacer(modifier = Modifier.weight(1f))
                    Text(formatDuration(snapshot.durationMs), style = MaterialTheme.typography.bodySmall)
                }
                Row(horizontalArrangement = Arrangement.SpaceEvenly, modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    TextButton(onClick = { connection.seekBy(-10_000L) }) { Text("−10s") }
                    Button(onClick = connection::togglePlay) { Text(if (snapshot.playWhenReady) "Pause" else "Play") }
                    TextButton(onClick = { connection.seekBy(10_000L) }) { Text("+10s") }
                    TextButton(onClick = {
                        connection.setPlaybackSpeed(nextPlaybackSpeed(snapshot.playbackSpeed))
                    }) { Text("${snapshot.playbackSpeed}×") }
                }
                Row(
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    TextButton(
                        onClick = connection::previous,
                        enabled = snapshot.hasPreviousMediaItem,
                    ) { Text("Previous") }
                    TextButton(
                        onClick = connection::next,
                        enabled = snapshot.hasNextMediaItem,
                    ) { Text("Next") }
                    TextButton(onClick = connection::cycleRepeatMode) {
                        Text("Repeat: ${repeatModeLabel(snapshot.repeatMode)}")
                    }
                    TextButton(onClick = connection::toggleShuffle) {
                        Text(if (snapshot.shuffleModeEnabled) "Shuffle ✓" else "Shuffle")
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    TextButton(
                        onClick = { connection.setVolume(if (snapshot.volume > 0f) 0f else 1f) },
                    ) { Text(if (snapshot.volume > 0f) "Mute" else "Unmute") }
                    Slider(
                        value = snapshot.volume.coerceIn(0f, 1f),
                        onValueChange = connection::setVolume,
                        valueRange = 0f..1f,
                        modifier = Modifier.weight(1f).padding(horizontal = 8.dp),
                    )
                    Text(
                        "${(snapshot.volume.coerceIn(0f, 1f) * 100f).toInt()}%",
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
                Row(horizontalArrangement = Arrangement.SpaceEvenly, modifier = Modifier.fillMaxWidth()) {
                    TextButton(
                        onClick = { seekAdjacentCue(-1) },
                        enabled = subtitle != null &&
                            (subtitleMode == SubtitleMode.SIDECAR || subtitleMode == SubtitleMode.CUSTOM),
                    ) { Text("Previous cue") }
                    TextButton(
                        onClick = { seekAdjacentCue(1) },
                        enabled = subtitle != null &&
                            (subtitleMode == SubtitleMode.SIDECAR || subtitleMode == SubtitleMode.CUSTOM),
                    ) { Text("Next cue") }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.fillMaxWidth()) {
                    TextButton(onClick = { panel = PlayerPanel.SUBTITLES }) { Text("Subtitles") }
                    TextButton(onClick = { panel = PlayerPanel.ENHANCE }) { Text("Enhance") }
                    TextButton(onClick = { panel = PlayerPanel.AUDIO }) { Text("Audio") }
                    TextButton(onClick = { panel = PlayerPanel.TRACKS }) { Text("Tracks") }
                    TextButton(onClick = { enterPictureInPicture(context) { pipMessage = it } }) { Text("PiP") }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        when {
                            snapshot.errorMessage != null -> snapshot.errorMessage
                            snapshot.warning != null -> snapshot.warning
                            else -> "Hardware decode with software fallback"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = if (snapshot.errorMessage != null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    if (snapshot.isConnected && snapshot.errorMessage != null && retryItem != null) {
                        TextButton(onClick = connection::retry) { Text("Retry") }
                    }
                    TextButton(onClick = {
                        val modes = listOf(
                            AspectRatioFrameLayout.RESIZE_MODE_FIT,
                            AspectRatioFrameLayout.RESIZE_MODE_ZOOM,
                            AspectRatioFrameLayout.RESIZE_MODE_FIXED_WIDTH,
                            AspectRatioFrameLayout.RESIZE_MODE_FIXED_HEIGHT,
                        )
                        val currentIndex = modes.indexOf(resizeMode).coerceAtLeast(0)
                        resizeMode = modes[(currentIndex + 1) % modes.size]
                    }) {
                        Text(resizeModeLabel(resizeMode))
                    }
                }
                pipMessage?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary) }
            }
        }
    }

    panel?.let { currentPanel ->
        AlertDialog(
            onDismissRequest = { panel = null },
            title = { Text(when (currentPanel) {
                PlayerPanel.SUBTITLES -> "Subtitles & AI captions"
                PlayerPanel.ENHANCE -> "AI & display enhancement"
                PlayerPanel.AUDIO -> "Clear audio"
                PlayerPanel.TRACKS -> "Audio, video & text tracks"
                PlayerPanel.MORE -> "Playback details"
                else -> "Playback details"
            }) },
            confirmButton = { TextButton(onClick = { panel = null }) { Text("Done") } },
            text = {
                Column(modifier = Modifier.verticalScroll(rememberScrollState()).padding(top = 8.dp)) {
                    when (currentPanel) {
                        PlayerPanel.SUBTITLES -> SubtitlesPanel(
                            snapshot = snapshot,
                            subtitle = subtitle,
                            sidecarAvailable = sidecarSubtitle != null,
                            mode = subtitleMode,
                            offsetMs = subtitleOffsetMs,
                            style = subtitleStyle,
                            message = subtitleMessage,
                            aiState = aiState,
                            item = item,
                            captionLanguage = captionLanguage,
                            onCaptionLanguageChange = { captionLanguage = it },
                            onImportWhisper = { whisperModelPicker.launch(null) },
                            onDownloadWhisper = { modelId, precision ->
                viewModel.downloadWhisperModel(modelId, precision)
            },
                            onGenerateCaptions = { item?.let { viewModel.generateCaptions(it, captionLanguage) } },
                            onCancelAi = viewModel::cancelAiTask,
                            onModeChange = {
                                invalidateSubtitleLoads()
                                subtitleMode = it
                            },
                            onUseSidecar = {
                                invalidateSubtitleLoads()
                                sidecarSubtitle?.let {
                                    subtitle = it
                                    subtitleMode = SubtitleMode.SIDECAR
                                    subtitleMessage = null
                                }
                            },
                            onChoose = { subtitlePicker.launch(arrayOf("*/*")) },
                            onOffsetChange = { subtitleOffsetMs = it },
                            onStyleChange = { subtitleStyle = it },
                            onSelectTrack = selectTrack,
                            onDisableText = disableTextTrack,
                            onSeek = connection::seekTo,
                        )
                        PlayerPanel.ENHANCE -> EnhancePanel(
                            settings = enhancement,
                            aiState = aiState,
                            item = item,
                            onChange = {
                                enhancement = it
                                enhancementDirty = true
                            },
                            onApply = {
                                enhancementDirty = false
                                connection.setVideoEffects(it)
                            },
                            onImportEnhancement = { enhancementModelPicker.launch(arrayOf("*/*")) },
                            onEnhanceVideo = { item?.let { viewModel.enhanceVideo(it) } },
                            onPlayEnhanced = {
                                val uri = aiState.enhancedVideoUri
                                val source = item
                                if (uri != null && source != null &&
                                    aiState.enhancedSourceId == source.id
                                ) {
                                    connection.play(source.copy(
                                        // The temporary enhanced file is not the source library row.
                                        // A distinct ID keeps the player on the enhanced item and
                                        // prevents resume writes from targeting the original row.
                                        id = uri.toString(),
                                        name = "${source.name} (AI enhanced)",
                                        uri = uri.toString(),
                                        folderUri = "",
                                        relativePath = "",
                                        sizeBytes = 0L,
                                        lastPositionMs = 0L,
                                        lastPlayedAt = 0L,
                                        playCount = 0,
                                        favorite = false,
                                        thumbnailPath = null,
                                    ))
                                    panel = null
                                }
                            },
                            onCancelAi = viewModel::cancelAiTask,
                            warning = snapshot.effectError ?: snapshot.warning,
                        )
                        PlayerPanel.AUDIO -> AudioPanel(
                            audio = snapshot.audio,
                            onApply = connection::setAudioEffects,
                            onReset = connection::resetAudioEffects,
                        )
                        PlayerPanel.TRACKS -> TracksPanel(snapshot = snapshot, onSelectTrack = selectTrack)
                        PlayerPanel.MORE -> MorePanel(
                            snapshot = snapshot,
                            locked = screenLocked,
                            onScreenLockChange = { locked ->
                                screenLocked = locked
                                if (locked) {
                                    controlsVisible = false
                                    panel = null
                                }
                            },
                            onSleepTimer = connection::setSleepTimer,
                            onJumpToTime = connection::seekTo,
                        )
                    }
                }
            },
        )
    }
}

private fun formatWhisperDownloadSize(bytes: Long): String = when {
    bytes >= 1_000_000_000L -> String.format(Locale.US, "%.2f GB", bytes / 1_000_000_000.0)
    else -> String.format(Locale.US, "%.0f MB", bytes / 1_000_000.0)
}

@Composable
private fun SubtitlesPanel(
    snapshot: PlayerSnapshot,
    subtitle: ParsedSubtitle?,
    sidecarAvailable: Boolean,
    mode: SubtitleMode,
    offsetMs: Long,
    style: SubtitleStyle,
    message: String?,
    aiState: AiUiState,
    item: MediaItemEntity?,
    captionLanguage: String,
    onCaptionLanguageChange: (String) -> Unit,
    onImportWhisper: () -> Unit,
    onDownloadWhisper: (String, WhisperModelPrecision) -> Unit,
    onGenerateCaptions: () -> Unit,
    onCancelAi: () -> Unit,
    onModeChange: (SubtitleMode) -> Unit,
    onUseSidecar: () -> Unit,
    onChoose: () -> Unit,
    onOffsetChange: (Long) -> Unit,
    onStyleChange: (SubtitleStyle) -> Unit,
    onSelectTrack: (Int, Int) -> Unit,
    onDisableText: (Int, Boolean) -> Unit,
    onSeek: (Long) -> Unit,
) {
    var showWhisperDownloads by remember { mutableStateOf(false) }
    var selectedWhisperModel by remember { mutableStateOf("small.en") }
    var selectedWhisperPrecision by remember { mutableStateOf(WhisperModelPrecision.INT8) }
    Text("AI captions transcribe the selected video’s audio on this device using an imported or downloaded Whisper model.", style = MaterialTheme.typography.bodyMedium)
    OutlinedTextField(
        value = captionLanguage,
        onValueChange = onCaptionLanguageChange,
        label = { Text("Language code (blank or auto = detect)") },
        singleLine = true,
        modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
    )
    Text(
        "Examples: en, hi, mr, ja. Use a supported Whisper code; blank or auto detects. English-only (.en) models use en.",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(top = 4.dp),
    )
    Row(horizontalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.fillMaxWidth()) {
        TextButton(onClick = onImportWhisper, enabled = !aiState.busy) { Text("Import Whisper folder…") }
        TextButton(
            onClick = { showWhisperDownloads = !showWhisperDownloads },
            enabled = !aiState.busy,
        ) {
            Text(if (showWhisperDownloads) "Hide download options" else "Download model…")
        }
    }
    Button(
        onClick = onGenerateCaptions,
        enabled = item != null && aiState.models.whisperReady && !aiState.busy,
        modifier = Modifier.fillMaxWidth(),
    ) { Text("Generate AI captions") }
    if (showWhisperDownloads) {
        HorizontalDivider(modifier = Modifier.padding(vertical = 12.dp))
        Text("Download an official Whisper model", style = MaterialTheme.typography.titleSmall)
        Text(
            "This uses the internet. Once installed, caption generation works offline.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 4.dp),
        )
        WhisperModelCatalog.options.forEach { option ->
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
            ) {
                RadioButton(
                    selected = selectedWhisperModel == option.id,
                    onClick = {
                        selectedWhisperModel = option.id
                        if (!option.supportsFp32) selectedWhisperPrecision = WhisperModelPrecision.INT8
                    },
                    enabled = !aiState.busy,
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        "${option.modelName} · ${option.languageLabel}",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    Text(
                        "${formatWhisperDownloadSize(option.archiveSizeBytes)} download",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
        val selectedOption = WhisperModelCatalog.find(selectedWhisperModel)
        Text("Model precision", style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 8.dp))
        Column {
            WhisperModelPrecision.entries.forEach { precision ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    RadioButton(
                        selected = selectedWhisperPrecision == precision,
                        onClick = { selectedWhisperPrecision = precision },
                        enabled = !aiState.busy &&
                            (precision != WhisperModelPrecision.FP32 || selectedOption?.supportsFp32 == true),
                    )
                    Text(
                        precision.label,
                        modifier = Modifier.padding(start = 4.dp),
                    )
                }
            }
        }
        Text(
            when {
                selectedOption?.supportsFp32 == false -> {
                    "Medium FP32 exceeds the 2 GiB extracted-model limit, so this model is INT8-only. Medium still needs substantial storage and memory."
                }
                selectedWhisperPrecision == WhisperModelPrecision.FP32 -> {
                    "FP32 may improve word accuracy, but it needs more storage and memory and may run slower."
                }
                else -> {
                    "INT8 is the default for smaller downloads and lower memory use. Small is a good phone default."
                }
            },
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 4.dp),
        )
        Text(
            "The current model is replaced only after a validated download.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 4.dp),
        )
        Button(
            onClick = { onDownloadWhisper(selectedWhisperModel, selectedWhisperPrecision) },
            enabled = !aiState.busy &&
                (selectedWhisperPrecision != WhisperModelPrecision.FP32 || selectedOption?.supportsFp32 == true),
            modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
        ) { Text("Download ${selectedWhisperPrecision.label} model") }
    }
    AiTaskStatus(aiState, onCancelAi)
    Text("Manual import needs one encoder ONNX, one decoder ONNX, and one tokens.txt file. Downloaded models and generated SRT stay in app-private storage.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 6.dp))
    HorizontalDivider(modifier = Modifier.padding(vertical = 12.dp))
    Text("External subtitles: SRT, VTT, ASS and SSA", style = MaterialTheme.typography.bodyMedium)
    Text("Choose a local file (up to 8 MB). It stays on this device; delay and style affect playback only.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 6.dp))
    Text("ASS/SSA override tags and advanced positioning are ignored; basic caption text and timing are shown.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 6.dp))
    Row(modifier = Modifier.padding(vertical = 8.dp)) {
        TextButton(onClick = onUseSidecar, enabled = sidecarAvailable) { Text(if (mode == SubtitleMode.SIDECAR) "Sidecar active" else "Use sidecar") }
        TextButton(onClick = onChoose) { Text("Load external subtitle…") }
        TextButton(onClick = { onModeChange(SubtitleMode.OFF); onDisableText(C.TRACK_TYPE_TEXT, true) }) { Text("Off") }
    }
    message?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
    subtitle?.let {
        Text("${it.format} · ${it.cues.size} cues", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
    }
    HorizontalDivider(modifier = Modifier.padding(vertical = 12.dp))
    Text("Timing offset: ${offsetMs / 1000f}s", style = MaterialTheme.typography.labelLarge)
    Slider(
        value = offsetMs / 1000f,
        onValueChange = { onOffsetChange((it * 1000L).toLong()) },
        valueRange = -10f..10f,
        steps = 39,
    )
    Text("Caption size: ${style.textSizeSp}sp", style = MaterialTheme.typography.labelLarge)
    Slider(value = style.textSizeSp, onValueChange = { onStyleChange(style.copy(textSizeSp = it)) }, valueRange = 14f..36f, steps = 21)
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text("Shadow", modifier = Modifier.weight(1f))
        Switch(checked = style.shadow, onCheckedChange = { onStyleChange(style.copy(shadow = it)) })
    }
    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        SubtitlePosition.entries.forEach { position ->
            TextButton(onClick = { onStyleChange(style.copy(position = position)) }) { Text(position.name.lowercase()) }
        }
    }
    HorizontalDivider(modifier = Modifier.padding(vertical = 12.dp))
    Text("Embedded text tracks", style = MaterialTheme.typography.titleLarge)
    TextButton(onClick = { onDisableText(C.TRACK_TYPE_TEXT, true) }) { Text("Disable embedded subtitles") }
    TrackList(snapshot.tracks, C.TRACK_TYPE_TEXT, onSelectTrack)
    if (subtitle != null) {
        HorizontalDivider(modifier = Modifier.padding(vertical = 12.dp))
        Text("Cue list · tap to seek", style = MaterialTheme.typography.titleLarge)
        subtitle.cues.take(100).forEach { cue ->
            val cuePosition = SubtitleParser.shiftTime(cue.startMs, offsetMs)
            TextButton(
                onClick = { cuePosition?.let { onSeek(it.coerceAtLeast(0L)) } },
                enabled = cuePosition != null,
            ) {
                val labelTime = cuePosition ?: cue.startMs
                Text("${SubtitleParser.formatTimestamp(labelTime)}  ${cue.text.take(80)}")
            }
        }
    }
    Text("AI captions use overlapping 30-second offline Whisper windows (5-second overlap) with duplicate-cue cleanup. Token timings are used when available; otherwise cues are bounded to the known audio window.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 12.dp))
}

@Composable
private fun EnhancePanel(
    settings: VideoEnhancementSettings,
    aiState: AiUiState,
    item: MediaItemEntity?,
    onChange: (VideoEnhancementSettings) -> Unit,
    onApply: (VideoEnhancementSettings) -> Unit,
    onImportEnhancement: () -> Unit,
    onEnhanceVideo: () -> Unit,
    onPlayEnhanced: () -> Unit,
    onCancelAi: () -> Unit,
    warning: String?,
) {
    Text("AI upscaling runs on each local video frame and writes a separate MP4. The source video is never modified.", style = MaterialTheme.typography.bodyMedium)
    Row(horizontalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.fillMaxWidth()) {
        TextButton(onClick = onImportEnhancement, enabled = !aiState.busy) { Text("Import ONNX model…") }
        Button(
            onClick = onEnhanceVideo,
            enabled = item != null && aiState.models.enhancementReady && !aiState.busy,
        ) { Text("Enhance video") }
    }
    if (aiState.enhancedVideoUri != null && aiState.enhancedSourceId == item?.id) {
        TextButton(onClick = onPlayEnhanced, enabled = !aiState.busy) { Text("Play enhanced copy") }
    }
    AiTaskStatus(aiState, onCancelAi)
    Text("Model contract: one float32 RGB image tensor, NCHW or NHWC, with a uniform integer output upscale. Input/output default to the 0..1 range.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 6.dp))
    HorizontalDivider(modifier = Modifier.padding(vertical = 12.dp))
    Text("GPU display effects for viewing only. These do not export or modify the original video.", style = MaterialTheme.typography.bodyMedium)
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text("Enable enhancement", modifier = Modifier.weight(1f))
        Switch(checked = settings.enabled, onCheckedChange = {
            val updated = settings.copy(enabled = it)
            onChange(updated)
            onApply(updated)
        })
    }
    EnhancementSlider("Brightness", settings.brightness, -0.5f..0.5f) { onChange(settings.copy(brightness = it)) }
    EnhancementSlider("Contrast", settings.contrast, -0.5f..0.5f) { onChange(settings.copy(contrast = it)) }
    EnhancementSlider("Saturation", settings.saturation, -50f..50f, steps = 19) { onChange(settings.copy(saturation = it)) }
    EnhancementSlider("Warmth", settings.warmth, -1f..1f) { onChange(settings.copy(warmth = it)) }
    EnhancementSlider("Render scale", settings.renderScale, 1f..2f, steps = 9) { onChange(settings.copy(renderScale = it)) }
    Button(onClick = { onApply(settings) }) { Text("Apply look") }
    TextButton(onClick = { val reset = VideoEnhancementSettings(); onChange(reset); onApply(reset) }) { Text("Original look") }
    warning?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 8.dp)) }
    Text("Render scale uses GPU interpolation, not AI detail recovery. Higher scales can reduce frame rate. AI upscaling requires the separately imported model above.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 12.dp))
}

@Composable
private fun AiTaskStatus(aiState: AiUiState, onCancel: () -> Unit) {
    if (aiState.busy) {
        Text(
            aiState.stage ?: "Offline AI task running",
            style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.padding(top = 8.dp),
        )
        Text("${(aiState.progress * 100f).toInt()}%", style = MaterialTheme.typography.labelLarge)
        TextButton(onClick = onCancel) { Text("Cancel") }
    }
    aiState.message?.let {
        Text(
            it,
            color = if (aiState.messageIsError) {
                MaterialTheme.colorScheme.error
            } else {
                MaterialTheme.colorScheme.onSurfaceVariant
            },
            style = MaterialTheme.typography.bodySmall,
        )
    }
}

@Composable
private fun EnhancementSlider(
    label: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    steps: Int = 19,
    onValueChange: (Float) -> Unit,
) {
    Text("$label: %.2f".format(value), style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(top = 8.dp))
    Slider(value = value, onValueChange = onValueChange, valueRange = range, steps = steps)
}

@Composable
private fun AudioPanel(
    audio: AudioEffectState,
    onApply: (Float, Boolean, Float) -> Unit,
    onReset: () -> Unit,
) {
    var loudness by remember(audio.loudnessDb) { mutableStateOf(audio.loudnessDb) }
    var bass by remember(audio.bassBoostDb) { mutableStateOf(audio.bassBoostDb) }
    var equalizerEnabled by remember(audio.equalizerEnabled) { mutableStateOf(audio.equalizerEnabled) }
    Text("Player-session equalizer and loudness controls. Original audio remains available and unchanged.", style = MaterialTheme.typography.bodyMedium)
    Text("Loudness: ${if (audio.loudnessSupported) "supported" else "unavailable"} · Equalizer: ${if (audio.equalizerSupported) "supported" else "unavailable"}", style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(top = 12.dp))
    EnhancementSlider("Loudness (dB)", loudness, -6f..6f) { loudness = it }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text("Equalizer / bass", modifier = Modifier.weight(1f))
        Switch(checked = equalizerEnabled, onCheckedChange = { equalizerEnabled = it })
    }
    EnhancementSlider("Bass boost (dB)", bass, -12f..12f) { bass = it }
    Button(onClick = { onApply(loudness, equalizerEnabled, bass) }) { Text("Apply audio") }
    TextButton(onClick = {
        loudness = 0f
        bass = 0f
        equalizerEnabled = false
        onReset()
    }) { Text("Original audio") }
    audio.message?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
    Text("Playback denoise/voice cleanup requires a separate local audio pipeline and is not claimed here. Android NoiseSuppressor is capture-only.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 12.dp))
}

@Composable
private fun TracksPanel(snapshot: PlayerSnapshot, onSelectTrack: (Int, Int) -> Unit) {
    Text("Codec and track support depend on the device. Decoder fallback is enabled.", style = MaterialTheme.typography.bodyMedium)
    Text("Audio tracks", style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(top = 16.dp))
    TrackList(snapshot.tracks, C.TRACK_TYPE_AUDIO, onSelectTrack)
    Text("Video tracks", style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(top = 16.dp))
    TrackList(snapshot.tracks, C.TRACK_TYPE_VIDEO, onSelectTrack)
    Text("Embedded text tracks", style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(top = 16.dp))
    TrackList(snapshot.tracks, C.TRACK_TYPE_TEXT, onSelectTrack)
    HorizontalDivider(modifier = Modifier.padding(vertical = 12.dp))
    Text("Position: ${formatDuration(snapshot.currentPositionMs)} / ${formatDuration(snapshot.durationMs)}", style = MaterialTheme.typography.bodySmall)
    Text("Buffered: ${snapshot.bufferedPercentage}% · Speed: ${snapshot.playbackSpeed}×", style = MaterialTheme.typography.bodySmall)
    snapshot.errorMessage?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
}

@Composable
private fun MorePanel(
    snapshot: PlayerSnapshot,
    locked: Boolean,
    onScreenLockChange: (Boolean) -> Unit,
    onSleepTimer: (Int?) -> Unit,
    onJumpToTime: (Long) -> Unit,
) {
    var jumpTime by remember { mutableStateOf("") }
    var jumpMessage by remember { mutableStateOf<String?>(null) }
    Text("Local playback diagnostics", style = MaterialTheme.typography.titleLarge)
    DiagnosticRow("Service", if (snapshot.isConnected) "connected" else "connecting")
    DiagnosticRow("State", snapshot.playbackState.toString())
    DiagnosticRow("Current item", snapshot.currentMediaId ?: "none")
    DiagnosticRow(
        "Queue",
        if (snapshot.mediaItemCount > 0) {
            "${snapshot.currentMediaItemIndex + 1} of ${snapshot.mediaItemCount}"
        } else {
            "single item"
        },
    )
    DiagnosticRow("Repeat", repeatModeLabel(snapshot.repeatMode))
    DiagnosticRow("Shuffle", if (snapshot.shuffleModeEnabled) "on" else "off")
    DiagnosticRow("Duration", formatDuration(snapshot.durationMs))
    DiagnosticRow("Buffered", "${snapshot.bufferedPercentage}%")
    DiagnosticRow("Audio session", snapshot.audio.sessionId.toString())
    snapshot.sleepTimerEndsAtMs?.let {
        DiagnosticRow("Sleep timer", "${formatDuration((it - System.currentTimeMillis()).coerceAtLeast(0L))} remaining")
    }
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 12.dp)) {
        Text("Screen lock", modifier = Modifier.weight(1f))
        Switch(checked = locked, onCheckedChange = onScreenLockChange)
    }
    Text("Sleep timer", style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(top = 12.dp))
    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        listOf(15, 30, 60).forEach { minutes ->
            TextButton(onClick = { onSleepTimer(minutes) }) { Text("$minutes min") }
        }
        TextButton(onClick = { onSleepTimer(null) }) { Text("Off") }
    }
    Text("Jump to time", style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(top = 12.dp))
    OutlinedTextField(
        value = jumpTime,
        onValueChange = {
            jumpTime = it
            jumpMessage = null
        },
        label = { Text("SS, MM:SS, or HH:MM:SS") },
        singleLine = true,
        modifier = Modifier.fillMaxWidth(),
    )
    Row(verticalAlignment = Alignment.CenterVertically) {
        TextButton(onClick = { jumpTime = formatDuration(snapshot.currentPositionMs) }) {
            Text("Use current")
        }
        TextButton(onClick = {
            val target = PlaybackTimeParser.parseToMs(jumpTime)
            jumpMessage = when {
                target == null -> "Enter a valid time, for example 12:30 or 01:02:03"
                snapshot.durationMs > 0L && target > snapshot.durationMs -> "That time is beyond this video"
                else -> {
                    onJumpToTime(target)
                    null
                }
            }
        }) { Text("Go to time") }
    }
    jumpMessage?.let {
        Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
    }
    Text(
        "Recognized: ${LocalVideoFormats.displayNames.joinToString(", ")}",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(top = 12.dp),
    )
    Text(
        "A recognized extension does not guarantee playback. Container demuxing and sample codecs depend on this device; unsupported files report an error instead of being transcoded.",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(top = 6.dp),
    )
    Text("Videos and subtitles stay local. Only optional Whisper model downloads use the internet; no streaming data source is used.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 12.dp))
}

@Composable
private fun DiagnosticRow(label: String, value: String) {
    Row(modifier = Modifier.fillMaxWidth().padding(vertical = 5.dp)) {
        Text(label, modifier = Modifier.weight(1f), color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun TrackList(tracks: Tracks, type: Int, onSelectTrack: (Int, Int) -> Unit) {
    val groups = tracks.groups.mapIndexedNotNull { groupIndex, group ->
        if (group.type != type) return@mapIndexedNotNull null
        groupIndex to group
    }
    if (groups.isEmpty()) {
        Text("No tracks of this type", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        return
    }
    groups.forEach { (groupIndex, group) ->
        repeat(group.length) { trackIndex ->
            val format = group.getTrackFormat(trackIndex)
            val label = format.label ?: format.language ?: format.sampleMimeType ?: "Track ${trackIndex + 1}"
            val details = buildString {
                if (type == C.TRACK_TYPE_VIDEO && format.width > 0 && format.height > 0) append("${format.width}×${format.height}  ")
                if (format.sampleMimeType != null) append(format.sampleMimeType)
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                TextButton(
                    onClick = { onSelectTrack(groupIndex, trackIndex) },
                    modifier = Modifier.weight(1f),
                ) {
                    Text((if (group.isTrackSelected(trackIndex)) "● " else "○ ") + label)
                }
                Text(details, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

private fun nextPlaybackSpeed(current: Float): Float {
    val speeds = listOf(0.25f, 0.5f, 0.75f, 1f, 1.25f, 1.5f, 2f, 3f, 4f)
    val currentIndex = speeds.indexOfFirst { abs(it - current) < 0.01f }
        .let { if (it < 0) speeds.indexOf(1f) else it }
    return speeds[(currentIndex + 1) % speeds.size]
}

private fun repeatModeLabel(mode: Int): String = when (mode) {
    Player.REPEAT_MODE_ALL -> "all"
    Player.REPEAT_MODE_ONE -> "one"
    else -> "off"
}

private fun resizeModeLabel(mode: Int): String = when (mode) {
    AspectRatioFrameLayout.RESIZE_MODE_ZOOM -> "Fill"
    AspectRatioFrameLayout.RESIZE_MODE_FIXED_WIDTH -> "Fixed width"
    AspectRatioFrameLayout.RESIZE_MODE_FIXED_HEIGHT -> "Fixed height"
    else -> "Fit"
}

private fun positionForLibrary(snapshot: PlayerSnapshot): Long =
    if (snapshot.playbackState == Player.STATE_ENDED) 0L
    else snapshot.currentPositionMs.coerceAtLeast(0L)

private fun enterPictureInPicture(context: android.content.Context, onMessage: (String) -> Unit) {
    var current: android.content.Context? = context
    var activity: Activity? = null
    while (current != null) {
        if (current is Activity) {
            activity = current
            break
        }
        val base = (current as? ContextWrapper)?.baseContext
        if (base === current) break
        current = base
    }
    val host = activity ?: run {
        onMessage("Picture-in-picture is unavailable in this context")
        return
    }
    if (!host.packageManager.hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE)) {
        onMessage("This device does not support picture-in-picture")
        return
    }
    runCatching {
        host.enterPictureInPictureMode(PictureInPictureParams.Builder().build())
    }.onFailure { onMessage("Picture-in-picture could not be started") }
}
