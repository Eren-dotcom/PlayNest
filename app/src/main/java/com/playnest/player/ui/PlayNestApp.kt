package com.playnest.player.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.media3.common.Player
import com.playnest.player.data.MediaItemEntity
import com.playnest.player.data.PlayNestViewModel
import com.playnest.player.player.PlayerConnection

@Composable
fun PlayNestApp(
    connection: PlayerConnection,
    viewModel: PlayNestViewModel = viewModel(),
) {
    val items by viewModel.items.collectAsState()
    val importing by viewModel.importing.collectAsState()
    val message by viewModel.libraryMessage.collectAsState()
    val snapshot by connection.snapshot.collectAsState()
    var screen by remember { mutableStateOf(AppScreen.LIBRARY) }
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

    LaunchedEffect(snapshot.currentMediaId) {
        val id = snapshot.currentMediaId ?: return@LaunchedEffect
        val match = items.firstOrNull { it.id == id }
            ?: connection.lastRequestedItem?.takeIf { it.id == id }
        if (match != null) {
            selectedItem = match
            screen = AppScreen.PLAYER
        }
    }

    fun openItem(item: MediaItemEntity) {
        val previousItem = currentItem
        if (previousItem != null && previousItem.id != item.id &&
            snapshot.currentMediaId == previousItem.id
        ) {
            val position = if (snapshot.playbackState == Player.STATE_ENDED) {
                0L
            } else {
                snapshot.currentPositionMs.coerceAtLeast(0L)
            }
            viewModel.updatePosition(previousItem, position)
        }
        selectedItem = item
        viewModel.markPlayed(item)
        val queue = if (items.any { it.id == item.id }) items else listOf(item)
        val startIndex = queue.indexOfFirst { it.id == item.id }.coerceAtLeast(0)
        connection.play(queue, startIndex)
        screen = AppScreen.PLAYER
    }

    PlayNestTheme {
        when (screen) {
            AppScreen.LIBRARY -> LibraryScreen(
                viewModel = viewModel,
                items = items,
                importing = importing,
                message = message,
                onPlay = ::openItem,
            )
            AppScreen.PLAYER -> PlayerScreen(
                connection = connection,
                viewModel = viewModel,
                item = currentItem,
                onBack = {
                    val current = currentItem
                    if (current != null && snapshot.currentMediaId == current.id) {
                        val position = if (snapshot.playbackState == Player.STATE_ENDED) {
                            0L
                        } else {
                            snapshot.currentPositionMs.coerceAtLeast(0L)
                        }
                        viewModel.updatePosition(current, position)
                    }
                    screen = AppScreen.LIBRARY
                },
            )
        }
    }
}

private enum class AppScreen { LIBRARY, PLAYER }
