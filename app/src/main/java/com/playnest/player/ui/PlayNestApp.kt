package com.playnest.player.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.PlaylistPlay
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.VideoLibrary
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.media3.common.Player
import com.playnest.player.data.MediaItemEntity
import com.playnest.player.data.PlayNestViewModel
import com.playnest.player.player.PlayerConnection

private enum class AppTab(val label: String, val icon: ImageVector) {
    HOME("Home", Icons.Filled.Home),
    VIDEOS("Videos", Icons.Filled.VideoLibrary),
    PLAYLISTS("Playlists", Icons.Filled.PlaylistPlay),
    DOWNLOADS("Downloads", Icons.Filled.Download),
    SETTINGS("Settings", Icons.Filled.Settings),
}

@Composable
fun PlayNestApp(
    connection: PlayerConnection,
    viewModel: PlayNestViewModel = viewModel(),
) {
    val items by viewModel.items.collectAsState()
    val importing by viewModel.importing.collectAsState()
    val message by viewModel.libraryMessage.collectAsState()
    val settings by viewModel.settings.collectAsState()
    val snapshot by connection.snapshot.collectAsState()
    var tab by remember { mutableStateOf(AppTab.HOME) }
    var playerOpen by remember { mutableStateOf(false) }
    var selectedItem by remember { mutableStateOf<MediaItemEntity?>(null) }

    val requestedItem = connection.lastRequestedItem
    val showRequestedItem = requestedItem != null &&
        snapshot.currentMediaId != requestedItem?.id &&
        (snapshot.currentMediaId == null || selectedItem == null ||
            selectedItem?.id == snapshot.currentMediaId || selectedItem?.id == requestedItem?.id)
    val currentItem = if (showRequestedItem) {
        requestedItem
    } else {
        items.firstOrNull { it.id == snapshot.currentMediaId }
            ?: requestedItem?.takeIf { it.id == snapshot.currentMediaId }
            ?: selectedItem?.takeIf {
                snapshot.currentMediaId == null ||
                    snapshot.currentMediaId == it.id ||
                    requestedItem?.id == it.id
            }
    }

    // Library banners are transient: clear after a few seconds on screen.
    LaunchedEffect(message) {
        if (message != null) {
            kotlinx.coroutines.delay(5_000L)
            viewModel.clearLibraryMessage()
        }
    }

    LaunchedEffect(snapshot.currentMediaId) {
        val id = snapshot.currentMediaId ?: return@LaunchedEffect
        val match = items.firstOrNull { it.id == id }
            ?: connection.lastRequestedItem?.takeIf { it.id == id }
        if (match != null) {
            selectedItem = match
            playerOpen = true
        }
    }

    fun saveCurrentPosition() {
        val current = currentItem
        if (current != null && snapshot.currentMediaId == current.id) {
            val position = if (snapshot.playbackState == Player.STATE_ENDED) {
                0L
            } else {
                snapshot.currentPositionMs.coerceAtLeast(0L)
            }
            viewModel.updatePosition(current, position)
        }
    }

    fun openQueue(queue: List<MediaItemEntity>, startIndex: Int) {
        if (queue.isEmpty()) return
        val safeIndex = startIndex.coerceIn(0, queue.lastIndex)
        val item = queue[safeIndex]
        val previousItem = currentItem
        if (previousItem != null && previousItem.id != item.id &&
            snapshot.currentMediaId == previousItem.id
        ) {
            saveCurrentPosition()
        }
        selectedItem = item
        viewModel.markPlayed(item)
        if (settings.useVlcEngine) {
            // VLC all-codec engine plays in its own screen. Pause Media3 first
            // so the two engines never play audio at the same time.
            connection.pause()
            playerOpen = true
            return
        }
        val effectiveQueue = if (settings.resumePlayback) {
            queue
        } else {
            queue.map { it.copy(lastPositionMs = 0L) }
        }
        connection.play(effectiveQueue, safeIndex)
        if (settings.defaultSpeed != 1f) {
            connection.setPlaybackSpeed(settings.defaultSpeed)
        }
        playerOpen = true
    }

    fun openItem(item: MediaItemEntity) {
        val queue = if (items.any { it.id == item.id }) items else listOf(item)
        openQueue(queue, queue.indexOfFirst { it.id == item.id }.coerceAtLeast(0))
    }

    PlayNestTheme(appearance = settings.appearance) {
        if (playerOpen) {
            BackHandler {
                saveCurrentPosition()
                playerOpen = false
            }
            val vlcItem = selectedItem
            if (settings.useVlcEngine && vlcItem != null) {
                VlcPlayerScreen(
                    viewModel = viewModel,
                    item = vlcItem,
                    onBack = { playerOpen = false },
                )
            } else {
                PlayerScreen(
                    connection = connection,
                    viewModel = viewModel,
                    item = currentItem,
                    queueItems = items,
                    onPlayQueue = ::openQueue,
                    onBack = {
                        saveCurrentPosition()
                        playerOpen = false
                    },
                )
            }
        } else {
            BackHandler(enabled = tab != AppTab.HOME) { tab = AppTab.HOME }
            Scaffold(
                containerColor = MaterialTheme.colorScheme.background,
                bottomBar = {
                    NavigationBar(
                        containerColor = MaterialTheme.colorScheme.background,
                        tonalElevation = 0.dp,
                    ) {
                        AppTab.entries.forEach { entry ->
                            NavigationBarItem(
                                selected = tab == entry,
                                onClick = { tab = entry },
                                icon = { Icon(entry.icon, contentDescription = entry.label) },
                                label = { Text(entry.label) },
                                colors = NavigationBarItemDefaults.colors(
                                    selectedIconColor = MaterialTheme.colorScheme.primary,
                                    selectedTextColor = MaterialTheme.colorScheme.primary,
                                    indicatorColor = MaterialTheme.colorScheme.surfaceVariant,
                                    unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                    unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                ),
                            )
                        }
                    }
                },
            ) { padding ->
                Box(
                    Modifier.padding(padding)
                        .background(MaterialTheme.colorScheme.background),
                ) {
                    when (tab) {
                        AppTab.HOME -> LibraryScreen(
                            viewModel = viewModel,
                            items = items,
                            importing = importing,
                            message = message,
                            onPlay = ::openItem,
                            onOpenPlaylists = { tab = AppTab.PLAYLISTS },
                            onOpenSettings = { tab = AppTab.SETTINGS },
                        )
                        AppTab.VIDEOS -> VideosScreen(
                            viewModel = viewModel,
                            items = items,
                            onPlay = ::openItem,
                        )
                        AppTab.PLAYLISTS -> PlaylistsScreen(
                            viewModel = viewModel,
                            items = items,
                            onPlayQueue = ::openQueue,
                            onBack = { tab = AppTab.HOME },
                        )
                        AppTab.DOWNLOADS -> DownloadsScreen(
                            viewModel = viewModel,
                            items = items,
                            onOpenSettings = { tab = AppTab.SETTINGS },
                        )
                        AppTab.SETTINGS -> SettingsScreen(
                            viewModel = viewModel,
                            items = items,
                            onBack = { tab = AppTab.HOME },
                        )
                    }
                }
            }
        }
    }
}
