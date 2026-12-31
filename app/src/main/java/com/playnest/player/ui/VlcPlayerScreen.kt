package com.playnest.player.ui

import android.net.Uri
import android.os.ParcelFileDescriptor
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.playnest.player.data.DecoderMode
import com.playnest.player.data.MediaItemEntity
import com.playnest.player.data.PlayNestViewModel
import kotlinx.coroutines.delay
import org.videolan.libvlc.LibVLC
import org.videolan.libvlc.Media
import org.videolan.libvlc.MediaPlayer
import org.videolan.libvlc.util.VLCVideoLayout

/**
 * All-codec fallback engine (libVLC). Used when the user enables "VLC Engine"
 * for files Media3 cannot decode (AVI/WMV/RM/DTS/TrueHD and similar).
 * The normal Media3 player stays the default for battery/HDR/subtitle features.
 */
@Composable
fun VlcPlayerScreen(
    viewModel: PlayNestViewModel,
    item: MediaItemEntity,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    val settings by viewModel.settings.collectAsState()
    var isPlaying by remember { mutableStateOf(false) }
    var positionMs by remember { mutableStateOf(item.lastPositionMs) }
    var durationMs by remember { mutableStateOf(item.durationMs) }
    var error by remember { mutableStateOf<String?>(null) }
    var speed by remember { mutableStateOf(1f) }

    val libVlc = remember {
        runCatching {
            LibVLC(
                context.applicationContext,
                arrayListOf("--file-caching=1500", "--network-caching=1500"),
            )
        }.getOrNull()
    }
    val mediaPlayer = remember(libVlc) {
        libVlc?.let { runCatching { MediaPlayer(it) }.getOrNull() }
    }
    var fileDescriptor by remember { mutableStateOf<ParcelFileDescriptor?>(null) }

    DisposableEffect(item.id, mediaPlayer) {
        val player = mediaPlayer
        val vlc = libVlc
        if (player == null || vlc == null) {
            error = "VLC engine could not start on this device."
        } else {
            runCatching {
                val uri = Uri.parse(item.uri)
                val pfd = context.contentResolver.openFileDescriptor(uri, "r")
                fileDescriptor = pfd
                val media = if (pfd != null) {
                    Media(vlc, pfd.fileDescriptor)
                } else {
                    Media(vlc, uri)
                }
                media.setHWDecoderEnabled(settings.decoderMode != DecoderMode.SW, false)
                player.media = media
                media.release()
                player.setAudioDelay(settings.audioDelayMs * 1000L)
                player.play()
                if (item.lastPositionMs > 0L) player.time = item.lastPositionMs
                isPlaying = true
            }.onFailure {
                error = "VLC engine could not open this file: ${it.message ?: "unknown error"}"
            }
        }
        onDispose {
            runCatching {
                val player2 = mediaPlayer
                if (player2 != null) {
                    // Never overwrite a saved position with 0 after an error.
                    val pos = runCatching { player2.time }.getOrDefault(0L)
                    if (pos > 0L) viewModel.updatePosition(item, pos)
                    player2.stop()
                    player2.detachViews()
                    player2.release()
                }
            }
            // FD lifetime: libVLC demuxer reads are async, so closing the FD
            // immediately after release() can be a native use-after-close.
            // Close it on a short delay, after native teardown settles.
            val pfd = fileDescriptor
            if (pfd != null) {
                Thread {
                    runCatching { Thread.sleep(2_000L) }
                    runCatching { pfd.close() }
                }.apply { isDaemon = true }.start()
            }
            runCatching { libVlc?.release() }
        }
    }

    LaunchedEffect(mediaPlayer) {
        while (true) {
            delay(500L)
            val player = mediaPlayer ?: break
            runCatching {
                isPlaying = player.isPlaying
                positionMs = player.time.coerceAtLeast(0L)
                val length = player.length
                if (length > 0L) durationMs = length
            }
        }
    }

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        if (mediaPlayer != null) {
            AndroidView(
                factory = { ctx ->
                    VLCVideoLayout(ctx).also { layout ->
                        runCatching { mediaPlayer.attachViews(layout, null, true, false) }
                    }
                },
                modifier = Modifier.fillMaxSize(),
            )
        }

        Row(
            Modifier.fillMaxWidth().padding(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = {
                val pos = runCatching { mediaPlayer?.time ?: 0L }.getOrDefault(0L)
                if (pos > 0L) viewModel.updatePosition(item, pos)
                onBack()
            }) {
                Icon(Icons.Filled.ArrowBack, contentDescription = "Back", tint = Color.White)
            }
            Column(Modifier.weight(1f)) {
                Text(item.name, color = Color.White, maxLines = 1)
                Text(
                    "VLC all-codec engine • ${settings.decoderMode.name.replace('_', '+')} • embedded subtitles",
                    color = Color(0xFFBDBDBD),
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            TextButton(onClick = {
                val steps = listOf(0.25f, 0.5f, 0.75f, 1f, 1.25f, 1.5f, 2f, 3f, 4f)
                val index = steps.indexOf(speed).takeIf { it >= 0 } ?: 3
                speed = steps[(index + 1) % steps.size]
                runCatching { mediaPlayer?.rate = speed }
            }) { Text("${speed}×", color = Color.White) }
        }

        error?.let { message ->
            Text(
                message,
                color = Color.White,
                modifier = Modifier.align(Alignment.Center).padding(24.dp),
            )
        }

        Column(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Slider(
                value = if (durationMs > 0L) {
                    (positionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)
                } else {
                    0f
                },
                onValueChange = { fraction ->
                    if (durationMs > 0L) {
                        val target = (fraction * durationMs).toLong()
                        positionMs = target
                        runCatching { mediaPlayer?.time = target }
                    }
                },
            )
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(formatDuration(positionMs), color = Color.White)
                Box(
                    Modifier.size(64.dp).clip(CircleShape)
                        .background(Color(0x33000000))
                        .clickable {
                            val player = mediaPlayer ?: return@clickable
                            runCatching {
                                if (player.isPlaying) player.pause() else player.play()
                                isPlaying = player.isPlaying
                            }
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        if (isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                        contentDescription = if (isPlaying) "Pause" else "Play",
                        tint = Color.White,
                        modifier = Modifier.size(34.dp),
                    )
                }
                Text(formatDuration(durationMs), color = Color.White)
            }
        }
    }
}
