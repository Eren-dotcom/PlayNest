@file:OptIn(androidx.media3.common.util.UnstableApi::class)

package com.playnest.player.ui

import android.app.Activity
import android.app.PictureInPictureParams
import android.content.ContextWrapper
import android.content.pm.PackageManager
import android.net.Uri
import android.view.LayoutInflater
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.AutoFixHigh
import androidx.compose.material.icons.filled.ClosedCaption
import androidx.compose.material.icons.filled.Forward10
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PictureInPictureAlt
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Replay10
import androidx.compose.material.icons.filled.Repeat
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.VolumeOff
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.material.icons.filled.AspectRatio
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Flip
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.NightsStay
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material.icons.filled.ScreenRotation
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material.icons.filled.SwapVert
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.PlaylistPlay
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.ChildCare
import androidx.compose.material.icons.filled.Translate
import androidx.compose.material.icons.filled.ZoomIn
import com.playnest.player.data.DecoderMode
import com.playnest.player.subtitles.SubtitleTranslator
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.SliderDefaults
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.graphicsLayer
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
    queueItems: List<MediaItemEntity> = emptyList(),
    onPlayQueue: (List<MediaItemEntity>, Int) -> Unit = { _, _ -> },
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
    var captionLanguage by remember { mutableStateOf(viewModel.settings.value.subtitleLanguage) }
    var subtitleStyle by remember { mutableStateOf(SubtitleStyle(textSizeSp = viewModel.settings.value.captionSizeSp.toFloat())) }
    var subtitle by remember(item?.id) { mutableStateOf<ParsedSubtitle?>(null) }
    var sidecarSubtitle by remember(item?.id) { mutableStateOf<ParsedSubtitle?>(null) }
    var subtitleMode by remember(item?.id) { mutableStateOf(SubtitleMode.OFF) }
    var subtitleMessage by remember(item?.id) { mutableStateOf<String?>(null) }
    var pipMessage by remember { mutableStateOf<String?>(null) }
    // MX-style player tools
    var nightMode by remember { mutableStateOf(false) }
    var mirrorMode by remember { mutableStateOf(false) }
    var verticalFlip by remember { mutableStateOf(false) }
    var audioOnly by remember { mutableStateOf(false) }
    var abStartMs by remember(item?.id) { mutableStateOf<Long?>(null) }
    var abEndMs by remember(item?.id) { mutableStateOf<Long?>(null) }
    var customAspect by remember { mutableStateOf<Float?>(null) }
    var ratioOpen by remember { mutableStateOf(false) }
    var speedOpen by remember { mutableStateOf(false) }
    var sleepOpen by remember { mutableStateOf(false) }
    var customiseOpen by remember { mutableStateOf(false) }
    var smartEnhance by remember { mutableStateOf(false) }
    var bookmarkOpen by remember { mutableStateOf(false) }
    var queueOpen by remember { mutableStateOf(false) }
    var infoOpen by remember { mutableStateOf(false) }
    var renameOpen by remember { mutableStateOf(false) }
    var helpOpen by remember { mutableStateOf(false) }
    var shortcutsVisible by remember { mutableStateOf(true) }
    var bookmarkVersion by remember { mutableStateOf(0) }
    var zoomScale by remember { mutableStateOf(1f) }
    var zoomPanX by remember { mutableStateOf(0f) }
    var zoomPanY by remember { mutableStateOf(0f) }
    var kidsLock by remember { mutableStateOf(false) }
    var kidsUnlockProgress by remember { mutableStateOf(0) }
    var decoderOpen by remember { mutableStateOf(false) }
    var audioDelayOpen by remember { mutableStateOf(false) }
    var dualOpen by remember { mutableStateOf(false) }
    var secondSubtitle by remember(item?.id) { mutableStateOf<ParsedSubtitle?>(null) }
    var translateSecond by remember { mutableStateOf(false) }
    var translatedSecondText by remember { mutableStateOf<String?>(null) }
    var secondSubtitleRequest by remember { mutableStateOf<Uri?>(null) }
    var playerViewRef by remember { mutableStateOf<PlayerView?>(null) }
    val appSettings by viewModel.settings.collectAsState()
    val hiddenChips = remember(appSettings.hiddenPlayerChips) {
        appSettings.hiddenPlayerChips.split(',').filter { it.isNotBlank() }.toSet()
    }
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
    val secondSubtitlePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) secondSubtitleRequest = uri
    }
    LaunchedEffect(secondSubtitleRequest) {
        val uri = secondSubtitleRequest ?: return@LaunchedEffect
        val result = viewModel.loadSubtitleFile(uri)
        secondSubtitleRequest = null
        if (result.subtitle != null) {
            secondSubtitle = result.subtitle
            subtitleMessage = "Second subtitle loaded (dual subtitles on)"
        } else {
            subtitleMessage = result.error ?: "Could not load second subtitle"
        }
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

    LaunchedEffect(snapshot.currentPositionMs, abStartMs, abEndMs) {
        val start = abStartMs
        val end = abEndMs
        if (start != null && end != null && end > start &&
            snapshot.currentPositionMs >= end
        ) {
            connection.seekTo(start)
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

    val secondCues = remember(secondSubtitle, snapshot.currentPositionMs) {
        secondSubtitle?.let {
            SubtitleParser.activeCues(it, snapshot.currentPositionMs, 0L)
        } ?: emptyList()
    }
    val secondText = secondCues.joinToString("\n") { it.text }
    // One ML Kit client reused across cues (not recreated per caption).
    val subtitleTranslator = remember(appSettings.wifiOnlyDownloads) {
        SubtitleTranslator(wifiOnly = appSettings.wifiOnlyDownloads)
    }
    DisposableEffect(subtitleTranslator) {
        onDispose { subtitleTranslator.close() }
    }
    LaunchedEffect(secondText, translateSecond) {
        if (!translateSecond || secondText.isBlank()) {
            translatedSecondText = null
            return@LaunchedEffect
        }
        translatedSecondText = subtitleTranslator.translate(secondText)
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

    var seekPreviewDelta by remember { mutableStateOf<Long?>(null) }
    var speedBeforeLongPress by remember { mutableStateOf<Float?>(null) }
    var lastLiveSeekMs by remember { mutableStateOf(0L) }
    val latestPosition = rememberUpdatedState(snapshot.currentPositionMs)
    val latestDuration = rememberUpdatedState(snapshot.durationMs)
    val latestSpeed = rememberUpdatedState(snapshot.playbackSpeed)
    // Kids Lock must also block system Back, and partial unlock taps expire.
    BackHandler(enabled = kidsLock) {
        gestureFeedback = "Kids Lock: tap 5 times to unlock"
    }
    LaunchedEffect(kidsUnlockProgress, kidsLock) {
        if (kidsLock && kidsUnlockProgress in 1..4) {
            delay(3_000L)
            kidsUnlockProgress = 0
        }
    }
    // Polish: controls auto-hide while playing; feedback messages fade out.
    LaunchedEffect(controlsVisible, snapshot.isPlaying, panel, kidsLock) {
        if (controlsVisible && snapshot.isPlaying && panel == null && !kidsLock) {
            delay(3_500L)
            controlsVisible = false
        }
    }
    LaunchedEffect(gestureFeedback) {
        if (gestureFeedback != null) {
            delay(1_400L)
            gestureFeedback = null
        }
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
            onSeekPreview = { delta ->
                seekPreviewDelta = delta
                // Live scrub (optional): video follows the finger, throttled so
                // the decoder is not thrashed — still smooth like MX.
                if (delta != null && viewModel.settings.value.liveSwipeSeek) {
                    val now = System.currentTimeMillis()
                    if (now - lastLiveSeekMs > 250L) {
                        lastLiveSeekMs = now
                        val target = (latestPosition.value + delta)
                            .coerceIn(0L, latestDuration.value.coerceAtLeast(0L))
                        connection.seekTo(target)
                    }
                }
            },
            onLongPressSpeed = { active ->
                if (active) {
                    speedBeforeLongPress = latestSpeed.value
                    connection.setPlaybackSpeed(2f)
                    gestureFeedback = "2× speed"
                } else {
                    connection.setPlaybackSpeed(speedBeforeLongPress ?: 1f)
                    speedBeforeLongPress = null
                    gestureFeedback = null
                }
            },
            durationMs = { latestDuration.value },
            seekSensitivity = { viewModel.settings.value.seekSensitivity },
            onZoom = { factor, _, _ ->
                zoomScale = (zoomScale * factor).coerceIn(1f, 4f)
                if (zoomScale <= 1.01f) {
                    zoomScale = 1f; zoomPanX = 0f; zoomPanY = 0f
                }
                gestureFeedback = "Zoom ${(zoomScale * 100).toInt()}%"
            },
            isZoomed = { zoomScale > 1.01f },
            onPan = { dx, dy ->
                zoomPanX += dx; zoomPanY += dy
            },
        )
    }
    // AndroidView retains the factory listener. Read the latest detector at event time so
    // recomposition cannot leave an old detector enabled or holding stale callbacks.
    val currentGestures = rememberUpdatedState(gestures)
    val currentScreenLocked = rememberUpdatedState(screenLocked)
    val kidsLockState = rememberUpdatedState(kidsLock)

    Box(modifier = Modifier.fillMaxSize().background(Color.Black)) {
        AndroidView(
            modifier = Modifier.align(Alignment.Center)
                .then(
                    if (customAspect != null) {
                        Modifier.fillMaxWidth().aspectRatio(customAspect!!)
                    } else {
                        Modifier.fillMaxSize()
                    },
                )
                .graphicsLayer {
                    scaleX = (if (mirrorMode) -1f else 1f) * zoomScale
                    scaleY = (if (verticalFlip) -1f else 1f) * zoomScale
                    translationX = zoomPanX
                    translationY = zoomPanY
                },
            factory = { ctx ->
                val view = LayoutInflater.from(ctx).inflate(R.layout.playnest_player, null) as PlayerView
                playerViewRef = view
                view.isClickable = true
                view.setOnTouchListener { _, event ->
                    val activeGestures = currentGestures.value
                    activeGestures.enabled = !currentScreenLocked.value && !kidsLockState.value
                    activeGestures.onTouchEvent(event, view.width)
                    true
                }
                view
            },
            update = { view ->
                currentGestures.value.enabled = !screenLocked && !kidsLock
                view.player = connection.player
                view.resizeMode = resizeMode
                view.useController = false
                view.controllerAutoShow = false
            },
        )

        if (nightMode) {
            Box(
                modifier = Modifier.fillMaxSize().background(Color(0x8C1A0F00)),
            )
        }
        if (audioOnly) {
            Box(
                modifier = Modifier.fillMaxSize().background(Color.Black),
                contentAlignment = Alignment.Center,
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(
                        Icons.Filled.MusicNote, contentDescription = null,
                        tint = Mint, modifier = Modifier.size(64.dp),
                    )
                    Text(
                        "Audio only", color = Color.White,
                        style = MaterialTheme.typography.titleLarge,
                        modifier = Modifier.padding(top = 12.dp),
                    )
                    Text(
                        snapshot.currentTitle ?: item?.name ?: "",
                        color = Color(0xFFBDBDBD), maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(top = 4.dp, start = 32.dp, end = 32.dp),
                    )
                }
            }
        }

        if (snapshot.playbackState == Player.STATE_BUFFERING) {
            CircularProgressIndicator(
                color = Mint,
                modifier = Modifier.align(Alignment.Center).size(48.dp),
            )
        }

        seekPreviewDelta?.let { delta ->
            val target = (snapshot.currentPositionMs + delta)
                .coerceIn(0L, snapshot.durationMs.coerceAtLeast(0L))
            val sign = if (delta >= 0L) "+" else "-"
            Text(
                "${if (delta >= 0L) "⏩" else "⏪"} $sign${formatDuration(kotlin.math.abs(delta))}" +
                    "\n${formatDuration(target)} / ${formatDuration(snapshot.durationMs)}",
                color = Color.White,
                style = MaterialTheme.typography.titleLarge,
                textAlign = TextAlign.Center,
                modifier = Modifier
                    .align(Alignment.Center)
                    .background(Color(0xB3000000), RoundedCornerShape(12.dp))
                    .padding(horizontal = 24.dp, vertical = 14.dp),
            )
        }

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

        if (secondText.isNotBlank()) {
            Box(
                modifier = Modifier.fillMaxSize().padding(top = 72.dp),
                contentAlignment = Alignment.TopCenter,
            ) {
                Surface(
                    color = Color(0x99000000),
                    shape = RoundedCornerShape(5.dp),
                    modifier = Modifier.padding(horizontal = 24.dp),
                ) {
                    Text(
                        text = translatedSecondText ?: secondText,
                        color = Color(0xFFFFE082),
                        fontSize = subtitleStyle.textSizeSp.sp,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                    )
                }
            }
        }

        if (kidsLock) {
            Box(
                modifier = Modifier.fillMaxSize()
                    .background(Color.Transparent)
                    .clickable {
                        kidsUnlockProgress += 1
                        if (kidsUnlockProgress >= 5) {
                            kidsLock = false
                            kidsUnlockProgress = 0
                            controlsVisible = true
                            gestureFeedback = "Kids Lock off"
                        } else {
                            gestureFeedback = "Kids Lock: tap ${5 - kidsUnlockProgress} more times to unlock"
                        }
                    },
                contentAlignment = Alignment.TopCenter,
            ) {
                Text(
                    "🔒 Kids Lock",
                    color = Color.White,
                    modifier = Modifier.padding(top = 16.dp)
                        .background(Color(0xB3000000), RoundedCornerShape(16.dp))
                        .padding(horizontal = 14.dp, vertical = 6.dp),
                )
            }
        }

        if (screenLocked) {
            TextButton(
                onClick = { screenLocked = false; controlsVisible = true },
                modifier = Modifier.align(Alignment.TopEnd).padding(12.dp),
            ) { Text("Unlock", color = MaterialTheme.colorScheme.primary) }
        }

        if (controlsVisible || !snapshot.playWhenReady) {
            // Center play/pause — Style 14 fullscreen player.
            Box(
                modifier = Modifier.align(Alignment.Center).size(84.dp)
                    .clip(CircleShape)
                    .background(Color(0x33000000))
                    .border(2.dp, Color.White, CircleShape)
                    .clickable {
                        connection.togglePlay()
                        controlsVisible = true
                    },
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    if (snapshot.playWhenReady) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                    contentDescription = if (snapshot.playWhenReady) "Pause" else "Play",
                    tint = Color.White,
                    modifier = Modifier.size(42.dp),
                )
            }
        }

        if (controlsVisible) {
            Row(
                modifier = Modifier.fillMaxWidth()
                    .background(Color(0x99000000))
                    .padding(horizontal = 8.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = onBack) {
                    Icon(Icons.Filled.ArrowBack, contentDescription = "Back", tint = Color.White)
                }
                Spacer(modifier = Modifier.weight(1f))
                if (snapshot.mediaItemCount > 1) {
                    Text(
                        "${snapshot.currentMediaItemIndex + 1}/${snapshot.mediaItemCount}",
                        color = Color.White,
                        style = MaterialTheme.typography.labelLarge,
                    )
                }
                IconButton(onClick = { panel = PlayerPanel.MORE }) {
                    Icon(Icons.Filled.MoreVert, contentDescription = "More options", tint = Color.White)
                }
            }

            Column(
                modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                    .background(Color(0xD9111111))
                    .padding(horizontal = 20.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    snapshot.currentTitle ?: item?.name ?: "Local video",
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                    color = Color.White,
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold,
                )
                Text(
                    videoQualityLabel(snapshot),
                    style = MaterialTheme.typography.bodySmall,
                    color = Color(0xFFBDBDBD),
                )
                val duration = snapshot.durationMs.coerceAtLeast(1L)
                Slider(
                    value = scrubPosition.coerceIn(0f, duration.toFloat()),
                    onValueChange = { scrubbing = true; scrubPosition = it },
                    onValueChangeFinished = {
                        connection.seekTo(scrubPosition.toLong())
                        scrubbing = false
                    },
                    valueRange = 0f..duration.toFloat(),
                    colors = SliderDefaults.colors(
                        thumbColor = Mint,
                        activeTrackColor = Mint,
                        inactiveTrackColor = Color(0xFF444444),
                    ),
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(formatDuration(snapshot.currentPositionMs), color = Color.White, style = MaterialTheme.typography.bodySmall)
                    Spacer(modifier = Modifier.weight(1f))
                    Text(formatDuration(snapshot.durationMs), color = Color(0xFFBDBDBD), style = MaterialTheme.typography.bodySmall)
                }
                Row(
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(onClick = { connection.seekBy(-10_000L) }) {
                        Icon(Icons.Filled.Replay10, contentDescription = "Back 10 seconds", tint = Color.White, modifier = Modifier.size(30.dp))
                    }
                    Box(
                        modifier = Modifier.size(58.dp).clip(CircleShape)
                            .background(Color(0xFF222222))
                            .clickable { connection.togglePlay() },
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            if (snapshot.playWhenReady) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                            contentDescription = if (snapshot.playWhenReady) "Pause" else "Play",
                            tint = Color.White,
                            modifier = Modifier.size(32.dp),
                        )
                    }
                    IconButton(onClick = { connection.seekBy(10_000L) }) {
                        Icon(Icons.Filled.Forward10, contentDescription = "Forward 10 seconds", tint = Color.White, modifier = Modifier.size(30.dp))
                    }
                    IconButton(onClick = {
                        val modes = listOf(
                            AspectRatioFrameLayout.RESIZE_MODE_FIT,
                            AspectRatioFrameLayout.RESIZE_MODE_ZOOM,
                            AspectRatioFrameLayout.RESIZE_MODE_FIXED_WIDTH,
                            AspectRatioFrameLayout.RESIZE_MODE_FIXED_HEIGHT,
                        )
                        val currentIndex = modes.indexOf(resizeMode).coerceAtLeast(0)
                        resizeMode = modes[(currentIndex + 1) % modes.size]
                        gestureFeedback = resizeModeLabel(resizeMode)
                    }) {
                        Icon(Icons.Filled.AspectRatio, contentDescription = "Resize mode", tint = Color.White, modifier = Modifier.size(27.dp))
                    }
                    IconButton(onClick = { panel = PlayerPanel.MORE }) {
                        Icon(Icons.Filled.Settings, contentDescription = "Playback settings", tint = Color.White, modifier = Modifier.size(27.dp))
                    }
                }
                // Feature chips — subtitles & enhance first, like the user asked.
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    PlayerChip(Icons.Filled.ClosedCaption, "Subtitles") { panel = PlayerPanel.SUBTITLES }
                    PlayerChip(Icons.Filled.AutoFixHigh, "Enhance") { panel = PlayerPanel.ENHANCE }
                    PlayerChip(Icons.Filled.Tune, "Audio") { panel = PlayerPanel.AUDIO }
                    PlayerChip(Icons.Filled.Settings, "Tracks") { panel = PlayerPanel.TRACKS }
                    PlayerChip(Icons.Filled.PictureInPictureAlt, "PiP") {
                        enterPictureInPicture(context) { pipMessage = it }
                    }
                    PlayerChip(
                        if (snapshot.volume > 0f) Icons.Filled.VolumeUp else Icons.Filled.VolumeOff,
                        if (snapshot.volume > 0f) "Mute" else "Unmute",
                    ) { connection.setVolume(if (snapshot.volume > 0f) 0f else 1f) }
                }
                // MX-style tools row (customisable)
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    PlayerChip(Icons.Filled.AutoFixHigh, "Smart Enhance", smartEnhance) {
                        smartEnhance = !smartEnhance
                        val preset = if (smartEnhance) {
                            VideoEnhancementSettings(
                                enabled = true, brightness = 0.04f, contrast = 0.14f,
                                saturation = 0.18f, warmth = 0.03f, renderScale = 1.25f,
                            )
                        } else {
                            VideoEnhancementSettings()
                        }
                        enhancement = preset
                        connection.setVideoEffects(preset)
                        gestureFeedback = if (smartEnhance) {
                            "Smart Enhance enabled"
                        } else {
                            "Smart Enhance off"
                        }
                    }
                    if ("night" !in hiddenChips) PlayerChip(Icons.Filled.NightsStay, "Night Mode", nightMode) {
                        nightMode = !nightMode
                        gestureFeedback = if (nightMode) "Night Mode on" else "Night Mode off"
                    }
                    if ("ratio" !in hiddenChips) PlayerChip(Icons.Filled.AspectRatio, "Ratio") { ratioOpen = true }
                    if ("shuffle" !in hiddenChips) PlayerChip(Icons.Filled.Shuffle, "Shuffle", snapshot.shuffleModeEnabled) {
                        connection.toggleShuffle()
                    }
                    if ("loop" !in hiddenChips) PlayerChip(
                        Icons.Filled.Repeat,
                        "Loop: ${repeatModeLabel(snapshot.repeatMode)}",
                        snapshot.repeatMode != Player.REPEAT_MODE_OFF,
                    ) { connection.cycleRepeatMode() }
                    if ("mute" !in hiddenChips) PlayerChip(
                        if (snapshot.volume > 0f) Icons.Filled.VolumeOff else Icons.Filled.VolumeUp,
                        if (snapshot.volume > 0f) "Mute" else "Unmute",
                    ) { connection.setVolume(if (snapshot.volume > 0f) 0f else 1f) }
                    if ("sleep" !in hiddenChips) PlayerChip(Icons.Filled.Timer, "Sleep Timer") { sleepOpen = true }
                    if ("ab" !in hiddenChips) PlayerChip(
                        Icons.Filled.SwapHoriz,
                        when {
                            abStartMs == null -> "A-B Repeat"
                            abEndMs == null -> "Set B"
                            else -> "A-B On"
                        },
                        abEndMs != null,
                    ) {
                        when {
                            abStartMs == null -> {
                                abStartMs = snapshot.currentPositionMs
                                gestureFeedback = "A set at ${formatDuration(snapshot.currentPositionMs)}"
                            }
                            abEndMs == null -> {
                                if (snapshot.currentPositionMs > (abStartMs ?: 0L)) {
                                    abEndMs = snapshot.currentPositionMs
                                    gestureFeedback = "A-B repeat on"
                                } else {
                                    gestureFeedback = "B must be after A"
                                }
                            }
                            else -> {
                                abStartMs = null; abEndMs = null
                                gestureFeedback = "A-B repeat off"
                            }
                        }
                    }
                    if ("mirror" !in hiddenChips) PlayerChip(Icons.Filled.Flip, "Mirror", mirrorMode) {
                        mirrorMode = !mirrorMode
                    }
                    if ("flip" !in hiddenChips) PlayerChip(Icons.Filled.SwapVert, "Vertical Flip", verticalFlip) {
                        verticalFlip = !verticalFlip
                    }
                    if ("audiofx" !in hiddenChips) PlayerChip(Icons.Filled.GraphicEq, "Audio Effect") {
                        panel = PlayerPanel.AUDIO
                    }
                    if ("eq" !in hiddenChips) PlayerChip(Icons.Filled.Tune, "Equalizer") {
                        panel = PlayerPanel.AUDIO
                    }
                    if ("speed" !in hiddenChips) PlayerChip(Icons.Filled.Speed, "Speed ${snapshot.playbackSpeed}×") {
                        speedOpen = true
                    }
                    if ("shot" !in hiddenChips) PlayerChip(Icons.Filled.PhotoCamera, "Screenshot") {
                        pipMessage = savePlayerScreenshot(context, playerViewRef)
                    }
                    if ("audioonly" !in hiddenChips) PlayerChip(Icons.Filled.MusicNote, "Audio Only", audioOnly) {
                        audioOnly = !audioOnly
                    }
                    if ("rotate" !in hiddenChips) PlayerChip(Icons.Filled.ScreenRotation, "Rotate") {
                        rotateScreen(context)
                    }
                    if ("lock" !in hiddenChips) PlayerChip(Icons.Filled.Lock, "Lock") {
                        screenLocked = true; controlsVisible = false
                    }
                    PlayerChip(Icons.Filled.ChildCare, "Kids Lock", kidsLock) {
                        kidsLock = true
                        kidsUnlockProgress = 0
                        controlsVisible = false
                        gestureFeedback = "Kids Lock on — tap 5 times to unlock"
                    }
                    PlayerChip(Icons.Filled.ZoomIn, "Zoom ${(zoomScale * 100).toInt()}%") {
                        zoomScale = 1f; zoomPanX = 0f; zoomPanY = 0f
                        gestureFeedback = "Zoom reset (pinch to zoom, drag to pan)"
                    }
                    PlayerChip(
                        Icons.Filled.Settings,
                        "Decoder: ${appSettings.decoderMode.name.replace('_', '+')}",
                    ) { decoderOpen = true }
                    PlayerChip(
                        Icons.Filled.Tune,
                        "Audio Delay ${appSettings.audioDelayMs}ms",
                    ) { audioDelayOpen = true }
                    PlayerChip(Icons.Filled.Translate, "Dual Subtitles", secondSubtitle != null) {
                        dualOpen = true
                    }
                    PlayerChip(
                        Icons.Filled.PlayArrow,
                        if (appSettings.useVlcEngine) "VLC Engine: On" else "VLC Engine (all codecs)",
                        appSettings.useVlcEngine,
                    ) {
                        val next = !appSettings.useVlcEngine
                        // Pause Media3 first so both engines never play at once.
                        if (next) connection.pause()
                        viewModel.updateSettings { it.copy(useVlcEngine = next) }
                        gestureFeedback = if (next) {
                            "VLC all-codec engine on"
                        } else {
                            "VLC engine off — reopen the video for the normal player"
                        }
                    }
                    PlayerChip(Icons.Filled.Bookmark, "Bookmark") { bookmarkOpen = true }
                    PlayerChip(Icons.Filled.PlaylistPlay, "Queue") { queueOpen = true }
                    PlayerChip(
                        if (item?.favorite == true) Icons.Filled.Favorite else Icons.Filled.FavoriteBorder,
                        "Favourite", item?.favorite == true,
                    ) { item?.let { viewModel.toggleFavorite(it) } }
                    PlayerChip(Icons.Filled.Info, "Information") { infoOpen = true }
                    PlayerChip(Icons.Filled.Share, "Share") {
                        item?.let { pipMessage = shareVideo(context, it) }
                    }
                    PlayerChip(Icons.Filled.Edit, "Rename") { renameOpen = true }
                    PlayerChip(Icons.Filled.Info, "Help") { helpOpen = true }
                    PlayerChip(Icons.Filled.Edit, "Customise") { customiseOpen = true }
                }
                Row(
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(onClick = connection::previous, enabled = snapshot.hasPreviousMediaItem) {
                        Icon(Icons.Filled.SkipPrevious, contentDescription = "Previous", tint = Color.White)
                    }
                    IconButton(onClick = connection::next, enabled = snapshot.hasNextMediaItem) {
                        Icon(Icons.Filled.SkipNext, contentDescription = "Next", tint = Color.White)
                    }
                    TextButton(onClick = {
                        connection.setPlaybackSpeed(nextPlaybackSpeed(snapshot.playbackSpeed))
                    }) { Text("${snapshot.playbackSpeed}×", color = Color.White) }
                    IconButton(onClick = connection::cycleRepeatMode) {
                        Icon(
                            Icons.Filled.Repeat,
                            contentDescription = "Repeat: ${repeatModeLabel(snapshot.repeatMode)}",
                            tint = if (snapshot.repeatMode == Player.REPEAT_MODE_OFF) Color(0xFF9A9A9A) else Mint,
                        )
                    }
                    IconButton(onClick = connection::toggleShuffle) {
                        Icon(
                            Icons.Filled.Shuffle,
                            contentDescription = "Shuffle",
                            tint = if (snapshot.shuffleModeEnabled) Mint else Color(0xFF9A9A9A),
                        )
                    }
                    TextButton(
                        onClick = { seekAdjacentCue(-1) },
                        enabled = subtitle != null &&
                            (subtitleMode == SubtitleMode.SIDECAR || subtitleMode == SubtitleMode.CUSTOM),
                    ) { Text("‹ Cue", color = Color.White) }
                    TextButton(
                        onClick = { seekAdjacentCue(1) },
                        enabled = subtitle != null &&
                            (subtitleMode == SubtitleMode.SIDECAR || subtitleMode == SubtitleMode.CUSTOM),
                    ) { Text("Cue ›", color = Color.White) }
                }
                if (snapshot.errorMessage != null || snapshot.warning != null) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            snapshot.errorMessage ?: snapshot.warning.orEmpty(),
                            style = MaterialTheme.typography.bodySmall,
                            color = if (snapshot.errorMessage != null) MaterialTheme.colorScheme.error else Color(0xFFBDBDBD),
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        if (snapshot.isConnected && snapshot.errorMessage != null && retryItem != null) {
                            TextButton(onClick = connection::retry) { Text("Retry", color = Mint) }
                        }
                    }
                }
                pipMessage?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = Mint) }
            }
        }
    }

    if (decoderOpen) {
        AlertDialog(
            onDismissRequest = { decoderOpen = false },
            title = { Text("Decoder") },
            text = {
                Column {
                    listOf(
                        DecoderMode.HW to "HW — hardware decoder (battery friendly)",
                        DecoderMode.HW_PLUS to "HW+ — hardware + extra decoders (recommended)",
                        DecoderMode.SW to "SW — software decoder (fixes stubborn files, more battery)",
                    ).forEach { (mode, label) ->
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.fillMaxWidth()
                                .clickable {
                                    viewModel.updateSettings { it.copy(decoderMode = mode) }
                                    decoderOpen = false
                                    gestureFeedback = "Decoder ${mode.name.replace('_', '+')} — reopen video to apply"
                                }
                                .padding(vertical = 6.dp),
                        ) {
                            RadioButton(
                                selected = appSettings.decoderMode == mode,
                                onClick = {
                                    viewModel.updateSettings { it.copy(decoderMode = mode) }
                                    decoderOpen = false
                                },
                            )
                            Text(label, modifier = Modifier.padding(start = 8.dp))
                        }
                    }
                    Text(
                        "For files that still fail (AVI/WMV/RM/DTS), turn on the VLC Engine chip.",
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(top = 8.dp),
                    )
                }
            },
            confirmButton = { TextButton(onClick = { decoderOpen = false }) { Text("Close") } },
        )
    }
    if (audioDelayOpen) {
        AlertDialog(
            onDismissRequest = { audioDelayOpen = false },
            title = { Text("Audio delay (A/V sync)") },
            text = {
                Column {
                    Text("${appSettings.audioDelayMs} ms")
                    Slider(
                        value = appSettings.audioDelayMs.toFloat(),
                        onValueChange = { value ->
                            val delay = (value / 50f).toInt() * 50L
                            viewModel.updateSettings { it.copy(audioDelayMs = delay) }
                            connection.setAudioDelay(delay)
                        },
                        valueRange = -2000f..2000f,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        TextButton(onClick = {
                            val delay = (appSettings.audioDelayMs - 100L).coerceAtLeast(-2000L)
                            viewModel.updateSettings { it.copy(audioDelayMs = delay) }
                            connection.setAudioDelay(delay)
                        }) { Text("-100ms") }
                        TextButton(onClick = {
                            viewModel.updateSettings { it.copy(audioDelayMs = 0L) }
                            connection.setAudioDelay(0L)
                        }) { Text("Reset") }
                        TextButton(onClick = {
                            val delay = (appSettings.audioDelayMs + 100L).coerceAtMost(2000L)
                            viewModel.updateSettings { it.copy(audioDelayMs = delay) }
                            connection.setAudioDelay(delay)
                        }) { Text("+100ms") }
                    }
                    Text(
                        "Positive = audio later, negative = audio earlier. Useful for Bluetooth earbuds.",
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            },
            confirmButton = { TextButton(onClick = { audioDelayOpen = false }) { Text("Done") } },
        )
    }
    if (dualOpen) {
        AlertDialog(
            onDismissRequest = { dualOpen = false },
            title = { Text("Dual subtitles + translation") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "Primary subtitle shows at the bottom. Load a second subtitle " +
                            "file (SRT/VTT/ASS) to show it at the top at the same time.",
                        style = MaterialTheme.typography.bodySmall,
                    )
                    TextButton(onClick = {
                        dualOpen = false
                        secondSubtitlePicker.launch(arrayOf("*/*"))
                    }) { Text(if (secondSubtitle == null) "Load second subtitle" else "Change second subtitle") }
                    if (secondSubtitle != null) {
                        TextButton(onClick = {
                            secondSubtitle = null
                            translatedSecondText = null
                        }) { Text("Turn off second subtitle") }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Switch(
                            checked = translateSecond,
                            onCheckedChange = { translateSecond = it },
                        )
                        Text(
                            " Translate second subtitle to Hindi (Google ML Kit model downloads once, Wi-Fi only if set; then offline)",
                            modifier = Modifier.padding(start = 8.dp),
                        )
                    }
                }
            },
            confirmButton = { TextButton(onClick = { dualOpen = false }) { Text("Close") } },
        )
    }
    if (ratioOpen) {
        AlertDialog(
            onDismissRequest = { ratioOpen = false },
            title = { Text("Video ratio") },
            text = {
                Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                    val options: List<Triple<String, Int?, Float?>> = listOf(
                        Triple("Fit (original)", AspectRatioFrameLayout.RESIZE_MODE_FIT, null),
                        Triple("Fill screen (crop)", AspectRatioFrameLayout.RESIZE_MODE_ZOOM, null),
                        Triple("Stretch", AspectRatioFrameLayout.RESIZE_MODE_FILL, null),
                        Triple("16:9", AspectRatioFrameLayout.RESIZE_MODE_FILL, 16f / 9f),
                        Triple("4:3", AspectRatioFrameLayout.RESIZE_MODE_FILL, 4f / 3f),
                        Triple("21:9", AspectRatioFrameLayout.RESIZE_MODE_FILL, 21f / 9f),
                        Triple("1:1", AspectRatioFrameLayout.RESIZE_MODE_FILL, 1f),
                        Triple("9:16", AspectRatioFrameLayout.RESIZE_MODE_FILL, 9f / 16f),
                    )
                    options.forEach { (label, mode, aspect) ->
                        TextButton(
                            onClick = {
                                if (mode != null) resizeMode = mode
                                customAspect = aspect
                                gestureFeedback = label
                                ratioOpen = false
                            },
                            modifier = Modifier.fillMaxWidth(),
                        ) { Text(label, modifier = Modifier.fillMaxWidth()) }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { ratioOpen = false }) { Text("Close") } },
        )
    }
    if (speedOpen) {
        AlertDialog(
            onDismissRequest = { speedOpen = false },
            title = { Text("Playback speed") },
            text = {
                Column {
                    listOf(0.25f, 0.5f, 0.75f, 1f, 1.25f, 1.5f, 1.75f, 2f, 3f, 4f).forEach { speed ->
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.fillMaxWidth()
                                .clickable {
                                    connection.setPlaybackSpeed(speed)
                                    speedOpen = false
                                }
                                .padding(vertical = 6.dp),
                        ) {
                            RadioButton(
                                selected = snapshot.playbackSpeed == speed,
                                onClick = {
                                    connection.setPlaybackSpeed(speed)
                                    speedOpen = false
                                },
                            )
                            Text("${speed}×", modifier = Modifier.padding(start = 8.dp))
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { speedOpen = false }) { Text("Close") } },
        )
    }
    if (sleepOpen) {
        AlertDialog(
            onDismissRequest = { sleepOpen = false },
            title = { Text("Sleep timer") },
            text = {
                Column {
                    listOf(5, 10, 15, 30, 45, 60, 90).forEach { minutes ->
                        TextButton(
                            onClick = {
                                connection.setSleepTimer(minutes)
                                gestureFeedback = "Sleep timer: $minutes min"
                                sleepOpen = false
                            },
                            modifier = Modifier.fillMaxWidth(),
                        ) { Text("$minutes minutes", modifier = Modifier.fillMaxWidth()) }
                    }
                    TextButton(
                        onClick = {
                            connection.setSleepTimer(null)
                            gestureFeedback = "Sleep timer off"
                            sleepOpen = false
                        },
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text("Off", modifier = Modifier.fillMaxWidth()) }
                }
            },
            confirmButton = { TextButton(onClick = { sleepOpen = false }) { Text("Close") } },
        )
    }
    if (customiseOpen) {
        val allChips = listOf(
            "night" to "Night Mode", "ratio" to "Ratio", "shuffle" to "Shuffle",
            "loop" to "Loop", "mute" to "Mute", "sleep" to "Sleep Timer",
            "ab" to "A-B Repeat", "mirror" to "Mirror Mode", "flip" to "Vertical Flip",
            "audiofx" to "Audio Effect", "eq" to "Equalizer", "speed" to "Speed",
            "shot" to "Screenshot", "audioonly" to "Audio Only",
            "rotate" to "Rotate", "lock" to "Lock",
        )
        AlertDialog(
            onDismissRequest = { customiseOpen = false },
            title = { Text("Customise items") },
            text = {
                Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                    allChips.forEach { (id, label) ->
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.fillMaxWidth()
                                .clickable {
                                    val next = if (id in hiddenChips) hiddenChips - id else hiddenChips + id
                                    viewModel.updateSettings {
                                        it.copy(hiddenPlayerChips = next.joinToString(","))
                                    }
                                }
                                .padding(vertical = 4.dp),
                        ) {
                            Checkbox(
                                checked = id !in hiddenChips,
                                onCheckedChange = { shown ->
                                    val next = if (shown) hiddenChips - id else hiddenChips + id
                                    viewModel.updateSettings {
                                        it.copy(hiddenPlayerChips = next.joinToString(","))
                                    }
                                },
                            )
                            Text(label, modifier = Modifier.padding(start = 8.dp))
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { customiseOpen = false }) { Text("Done") } },
        )
    }


    if (bookmarkOpen && item != null) {
        val marks = remember(item.id, bookmarkVersion) { viewModel.bookmarks(item.id) }
        AlertDialog(
            onDismissRequest = { bookmarkOpen = false },
            title = { Text("Bookmarks") },
            text = {
                Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                    if (marks.isEmpty()) {
                        Text(
                            "No bookmarks yet for this video.",
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    marks.forEach { mark ->
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                        ) {
                            TextButton(
                                onClick = {
                                    connection.seekTo(mark)
                                    bookmarkOpen = false
                                },
                                modifier = Modifier.weight(1f),
                            ) { Text(formatDuration(mark), modifier = Modifier.fillMaxWidth()) }
                            TextButton(onClick = {
                                viewModel.removeBookmark(item.id, mark)
                                bookmarkVersion += 1
                            }) { Text("Delete") }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    viewModel.addBookmark(item.id, snapshot.currentPositionMs)
                    bookmarkVersion += 1
                    gestureFeedback = "Bookmark added at ${formatDuration(snapshot.currentPositionMs)}"
                }) { Text("Add at ${formatDuration(snapshot.currentPositionMs)}") }
            },
            dismissButton = { TextButton(onClick = { bookmarkOpen = false }) { Text("Close") } },
        )
    }
    if (queueOpen) {
        AlertDialog(
            onDismissRequest = { queueOpen = false },
            title = { Text("Playing queue") },
            text = {
                Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                    if (queueItems.isEmpty()) {
                        Text("Queue is empty.", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    queueItems.forEachIndexed { index, queueItem ->
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.fillMaxWidth()
                                .clickable {
                                    onPlayQueue(queueItems, index)
                                    queueOpen = false
                                }
                                .padding(vertical = 8.dp),
                        ) {
                            Text(
                                if (queueItem.id == item?.id) "▶" else "${index + 1}",
                                color = if (queueItem.id == item?.id) Mint
                                else MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.width(34.dp),
                            )
                            Column(Modifier.weight(1f)) {
                                Text(
                                    queueItem.name, maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    fontWeight = if (queueItem.id == item?.id) {
                                        androidx.compose.ui.text.font.FontWeight.Bold
                                    } else {
                                        androidx.compose.ui.text.font.FontWeight.Normal
                                    },
                                )
                                Text(
                                    videoMetaLine(queueItem),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { queueOpen = false }) { Text("Close") } },
        )
    }
    if (infoOpen) {
        AlertDialog(
            onDismissRequest = { infoOpen = false },
            title = { Text("Information") },
            text = {
                Text(
                    buildString {
                        appendLine("Name: ${item?.name ?: snapshot.currentTitle ?: "-"}")
                        appendLine("Quality: ${videoQualityLabel(snapshot)}")
                        appendLine("Duration: ${formatDuration(snapshot.durationMs)}")
                        appendLine("Position: ${formatDuration(snapshot.currentPositionMs)}")
                        if (item != null && item.sizeBytes > 0L) {
                            appendLine("Size: ${formatBytes(item.sizeBytes)}")
                        }
                        appendLine("Speed: ${snapshot.playbackSpeed}×")
                        appendLine("Decoder: Hardware with automatic software fallback")
                        appendLine("Queue: ${snapshot.currentMediaItemIndex + 1}/${snapshot.mediaItemCount}")
                        if (item != null) appendLine("Folder: ${folderLabel(item)}")
                    },
                )
            },
            confirmButton = { TextButton(onClick = { infoOpen = false }) { Text("Close") } },
        )
    }
    if (renameOpen && item != null) {
        var newName by remember(item.id) { mutableStateOf(item.name) }
        AlertDialog(
            onDismissRequest = { renameOpen = false },
            title = { Text("Rename") },
            text = {
                OutlinedTextField(
                    value = newName, onValueChange = { newName = it },
                    label = { Text("Video name in library") }, singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    viewModel.rename(item, newName)
                    renameOpen = false
                }) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { renameOpen = false }) { Text("Cancel") } },
        )
    }
    if (helpOpen) {
        AlertDialog(
            onDismissRequest = { helpOpen = false },
            title = { Text("Help") },
            text = {
                Text(
                    "• Tap: show/hide controls. Swipe left/right: smooth skip. Long-press: 2×.\n" +
                        "• Swipe left/right: seek. Left edge: brightness. Right edge: volume.\n" +
                        "• Smart Enhance: one-tap picture improvement. Enhance panel has AI upscale.\n" +
                        "• Subtitles: external file, embedded track, or offline AI captions.\n" +
                        "• Audio/Tracks: choose Hindi/Tamil/other audio tracks.\n" +
                        "• Decoder: hardware decoding with automatic software fallback — no manual switch needed.\n" +
                        "• Background play: press Home or use PiP; playback continues.\n" +
                        "• Cut/trim export is not in this version yet.",
                )
            },
            confirmButton = { TextButton(onClick = { helpOpen = false }) { Text("Close") } },
        )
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


@Composable
private fun PlayerChip(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    active: Boolean = false,
    onClick: () -> Unit,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.clip(RoundedCornerShape(20.dp))
            .background(if (active) MintDark else Color(0xFF232323))
            .clickable(onClick = onClick)
            .padding(horizontal = 13.dp, vertical = 8.dp),
    ) {
        Icon(icon, contentDescription = null, tint = Mint, modifier = Modifier.size(17.dp))
        Spacer(modifier = Modifier.width(6.dp))
        Text(label, color = if (active) Mint else Color.White, style = MaterialTheme.typography.labelLarge)
    }
}

private fun videoQualityLabel(snapshot: PlayerSnapshot): String {
    val group = snapshot.tracks.groups.firstOrNull { it.type == C.TRACK_TYPE_VIDEO }
    if (group != null) {
        for (index in 0 until group.length) {
            if (group.isTrackSelected(index)) {
                val format = group.getTrackFormat(index)
                val parts = mutableListOf<String>()
                if (format.height > 0) parts += "${format.height}p"
                else if (format.width > 0) parts += "${format.width}×${format.height}"
                if (format.frameRate > 0f) parts += "${format.frameRate.toInt()} fps"
                format.sampleMimeType?.substringAfterLast('/')?.uppercase()?.let { parts += it }
                if (parts.isNotEmpty()) return parts.joinToString("  •  ")
            }
        }
    }
    return "Offline playback"
}


private fun rotateScreen(context: android.content.Context) {
    var ctx: android.content.Context? = context
    while (ctx is ContextWrapper && ctx !is Activity) ctx = ctx.baseContext
    val activity = ctx as? Activity ?: return
    activity.requestedOrientation =
        if (activity.resources.configuration.orientation ==
            android.content.res.Configuration.ORIENTATION_LANDSCAPE
        ) {
            android.content.pm.ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
        } else {
            android.content.pm.ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
        }
}

/** Saves the current video frame to Pictures/PlayNest. Returns a user message. */
private fun savePlayerScreenshot(
    context: android.content.Context,
    playerView: PlayerView?,
): String {
    val surface = playerView?.videoSurfaceView as? android.view.TextureView
        ?: return "Screenshot is not available for this video"
    val bitmap = runCatching { surface.bitmap }.getOrNull()
        ?: return "Screenshot failed — no frame yet"
    return try {
        val name = "PlayNest-${System.currentTimeMillis()}.jpg"
        if (android.os.Build.VERSION.SDK_INT < 29) {
            // Android 8/9: MediaStore RELATIVE_PATH does not exist and public
            // Pictures needs a permission flow; app-specific storage always works.
            val dir = java.io.File(
                context.getExternalFilesDir(android.os.Environment.DIRECTORY_PICTURES) ?: context.filesDir,
                "PlayNest",
            ).apply { mkdirs() }
            val file = java.io.File(dir, name)
            val written = file.outputStream().use { out ->
                bitmap.compress(android.graphics.Bitmap.CompressFormat.JPEG, 92, out)
            }
            return if (written) {
                "Screenshot saved to ${file.absolutePath}"
            } else {
                "Screenshot failed — could not write the image"
            }
        }
        val values = android.content.ContentValues().apply {
            put(android.provider.MediaStore.Images.Media.DISPLAY_NAME, name)
            put(android.provider.MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
            if (android.os.Build.VERSION.SDK_INT >= 29) {
                put(
                    android.provider.MediaStore.Images.Media.RELATIVE_PATH,
                    android.os.Environment.DIRECTORY_PICTURES + "/PlayNest",
                )
            }
        }
        val uri = context.contentResolver.insert(
            android.provider.MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values,
        ) ?: return "Screenshot failed — storage unavailable"
        context.contentResolver.openOutputStream(uri)?.use { out ->
            bitmap.compress(android.graphics.Bitmap.CompressFormat.JPEG, 92, out)
        } ?: return "Screenshot failed — storage unavailable"
        "Screenshot saved to Pictures/PlayNest"
    } catch (error: Exception) {
        "Screenshot failed: ${error.message ?: "unknown error"}"
    } finally {
        bitmap.recycle()
    }
}


private fun shareVideo(context: android.content.Context, item: MediaItemEntity): String {
    return try {
        val uri = android.net.Uri.parse(item.uri)
        val intent = android.content.Intent(android.content.Intent.ACTION_SEND).apply {
            type = context.contentResolver.getType(uri) ?: "video/*"
            putExtra(android.content.Intent.EXTRA_STREAM, uri)
            // Grant via ClipData too: many targets only honour the clip grant.
            clipData = android.content.ClipData.newUri(
                context.contentResolver, item.name, uri,
            )
            addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(
            android.content.Intent.createChooser(intent, "Share video"),
        )
        "Choose an app to share with"
    } catch (error: Exception) {
        "Share failed: ${error.message ?: "no app could open this file"}"
    }
}
