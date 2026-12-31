package com.playnest.player.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.playnest.player.data.MediaItemEntity
import com.playnest.player.data.PlayNestViewModel
import com.playnest.player.data.PlaylistEntity

private const val FAVORITES_ID = "__favorites__"

@Composable
fun PlaylistsScreen(
    viewModel: PlayNestViewModel,
    items: List<MediaItemEntity>,
    onPlay: (MediaItemEntity) -> Unit,
    onPlayQueue: (List<MediaItemEntity>, Int) -> Unit,
    onBack: () -> Unit,
) {
    val playlists by viewModel.playlists.collectAsState()
    val playlistItems by viewModel.playlistItems.collectAsState()
    var openId by remember { mutableStateOf<String?>(null) }
    var createOpen by remember { mutableStateOf(false) }

    val byId = remember(items) { items.associateBy { it.id } }
    fun videosOf(playlistId: String): List<MediaItemEntity> =
        if (playlistId == FAVORITES_ID) {
            items.filter { it.favorite }
        } else {
            playlistItems.filter { it.playlistId == playlistId }
                .sortedBy { it.position }
                .mapNotNull { byId[it.mediaId] }
        }

    val openPlaylist = playlists.firstOrNull { it.id == openId }
    if (openId != null && (openId == FAVORITES_ID || openPlaylist != null)) {
        PlaylistDetail(
            viewModel = viewModel,
            title = if (openId == FAVORITES_ID) "Favorites" else openPlaylist!!.name,
            playlist = openPlaylist,
            videos = videosOf(openId!!),
            allItems = items,
            onBack = { openId = null },
            onPlayQueue = onPlayQueue,
            onDeleted = { openId = null },
        )
        return
    }

    val totalPlaylistVideos = playlists.sumOf { videosOf(it.id).size } + videosOf(FAVORITES_ID).size
    Column(
        Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)
            .padding(horizontal = 20.dp, vertical = 14.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) {
                Icon(Icons.Filled.ArrowBack, contentDescription = "Back")
            }
            Text(
                "Playlists", fontSize = 19.sp, fontWeight = FontWeight.SemiBold,
                modifier = Modifier.weight(1f),
            )
            IconButton(onClick = { createOpen = true }) {
                Box(
                    Modifier.size(34.dp).clip(CircleShape)
                        .border(1.2.dp, MaterialTheme.colorScheme.onSurfaceVariant, CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(Icons.Filled.Add, contentDescription = "New playlist", modifier = Modifier.size(20.dp))
                }
            }
        }
        Spacer(Modifier.height(10.dp))
        Text(
            "${playlists.size + 1} playlists  •  $totalPlaylistVideos videos",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            "Your Playlists", fontSize = 28.sp, fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(top = 4.dp, bottom = 12.dp),
        )
        LazyColumn(Modifier.weight(1f)) {
            item {
                PlaylistRow(
                    name = "Favorites",
                    count = videosOf(FAVORITES_ID).size,
                    cover = videosOf(FAVORITES_ID).firstOrNull(),
                    highlighted = true,
                    isFavorites = true,
                ) { openId = FAVORITES_ID }
            }
            items(playlists, key = { it.id }) { playlist ->
                PlaylistRow(
                    name = playlist.name,
                    count = videosOf(playlist.id).size,
                    cover = videosOf(playlist.id).firstOrNull(),
                    highlighted = false,
                    isFavorites = false,
                ) { openId = playlist.id }
            }
            if (playlists.isEmpty()) {
                item {
                    Text(
                        "Create your first playlist — Travel, Late Night, Editing Refs, anything.",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(vertical = 24.dp),
                    )
                }
            }
        }
        OutlinedButton(
            onClick = { createOpen = true },
            modifier = Modifier.fillMaxWidth().height(54.dp),
            shape = RoundedCornerShape(14.dp),
        ) {
            Icon(
                Icons.Filled.Add, contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
            )
            Spacer(Modifier.width(8.dp))
            Text("New Playlist", color = MaterialTheme.colorScheme.onBackground)
        }
    }

    if (createOpen) {
        var name by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { createOpen = false },
            title = { Text("New playlist") },
            text = {
                OutlinedTextField(
                    value = name, onValueChange = { name = it },
                    label = { Text("Playlist name") }, singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    if (name.isNotBlank()) viewModel.createPlaylist(name)
                    createOpen = false
                }) { Text("Create") }
            },
            dismissButton = { TextButton(onClick = { createOpen = false }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun PlaylistRow(
    name: String,
    count: Int,
    cover: MediaItemEntity?,
    highlighted: Boolean,
    isFavorites: Boolean,
    onClick: () -> Unit,
) {
    Column {
        Row(
            modifier = Modifier.fillMaxWidth()
                .then(
                    if (highlighted) {
                        Modifier.clip(RoundedCornerShape(14.dp))
                            .background(MaterialTheme.colorScheme.surface)
                            .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(14.dp))
                            .padding(10.dp)
                    } else {
                        Modifier.padding(vertical = 10.dp)
                    },
                )
                .clickable(onClick = onClick),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (cover != null) {
                VideoThumbnail(cover, Modifier.size(78.dp, 54.dp))
            } else {
                Box(
                    Modifier.size(78.dp, 54.dp).clip(RoundedCornerShape(10.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        if (isFavorites) Icons.Filled.Favorite else Icons.Filled.PlayArrow,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                    )
                }
            }
            Column(Modifier.padding(horizontal = 14.dp).weight(1f)) {
                Text(name, fontSize = 16.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    "$count video${if (count == 1) "" else "s"}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 2.dp),
                )
            }
            if (highlighted) {
                Box(
                    Modifier.size(8.dp).clip(CircleShape)
                        .background(MaterialTheme.colorScheme.primary),
                )
                Spacer(Modifier.width(8.dp))
            }
            Icon(
                Icons.Filled.ChevronRight, contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (!highlighted) {
            HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.55f))
        } else {
            Spacer(Modifier.height(6.dp))
        }
    }
}

@Composable
private fun PlaylistDetail(
    viewModel: PlayNestViewModel,
    title: String,
    playlist: PlaylistEntity?,
    videos: List<MediaItemEntity>,
    allItems: List<MediaItemEntity>,
    onBack: () -> Unit,
    onPlayQueue: (List<MediaItemEntity>, Int) -> Unit,
    onDeleted: () -> Unit,
) {
    val playlists by viewModel.playlists.collectAsState()
    var menuOpen by remember { mutableStateOf(false) }
    var renameOpen by remember { mutableStateOf(false) }
    var deleteOpen by remember { mutableStateOf(false) }
    var addOpen by remember { mutableStateOf(false) }
    var pendingDelete by remember { mutableStateOf<MediaItemEntity?>(null) }

    Column(
        Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)
            .padding(horizontal = 20.dp, vertical = 14.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) { Icon(Icons.Filled.ArrowBack, contentDescription = "Back") }
            Text(
                title, fontSize = 20.sp, fontWeight = FontWeight.Bold,
                maxLines = 1, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            if (playlist != null) {
                Box {
                    IconButton(onClick = { menuOpen = true }) {
                        Icon(Icons.Filled.MoreVert, contentDescription = "Playlist options")
                    }
                    DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                        DropdownMenuItem(
                            text = { Text("Rename playlist") },
                            onClick = { menuOpen = false; renameOpen = true },
                        )
                        DropdownMenuItem(
                            text = { Text("Delete playlist") },
                            onClick = { menuOpen = false; deleteOpen = true },
                        )
                    }
                }
            }
        }
        Text(
            "${videos.size} video${if (videos.size == 1) "" else "s"}" +
                if (videos.sumOf { it.durationMs } > 0L) {
                    "  •  ${formatDuration(videos.sumOf { it.durationMs })} total"
                } else "",
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(start = 12.dp, top = 2.dp),
        )
        Spacer(Modifier.height(14.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
            Button(
                onClick = { if (videos.isNotEmpty()) onPlayQueue(videos, 0) },
                enabled = videos.isNotEmpty(),
                modifier = Modifier.weight(1f).height(50.dp),
                shape = RoundedCornerShape(14.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary,
                ),
            ) {
                Icon(Icons.Filled.PlayArrow, contentDescription = null)
                Spacer(Modifier.width(6.dp)); Text("Play all")
            }
            if (playlist != null) {
                OutlinedButton(
                    onClick = { addOpen = true },
                    modifier = Modifier.weight(1f).height(50.dp),
                    shape = RoundedCornerShape(14.dp),
                ) {
                    Icon(Icons.Filled.Add, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                    Spacer(Modifier.width(6.dp)); Text("Add videos")
                }
            }
        }
        Spacer(Modifier.height(10.dp))
        if (videos.isEmpty()) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(
                    if (playlist == null) "No favorites yet — tap the heart on any video."
                    else "No videos yet — tap Add videos.",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        } else {
            LazyColumn {
                items(videos, key = { it.id }) { item ->
                    MediaRow(
                        item = item,
                        playlists = playlists,
                        onPlay = { onPlayQueue(videos, videos.indexOf(item).coerceAtLeast(0)) },
                        viewModel = viewModel,
                        onDelete = { pendingDelete = item },
                        onRemoveFromPlaylist = if (playlist != null) {
                            { viewModel.removeFromPlaylist(playlist.id, item) }
                        } else {
                            null
                        },
                    )
                }
            }
        }
    }

    if (renameOpen && playlist != null) {
        var name by remember { mutableStateOf(playlist.name) }
        AlertDialog(
            onDismissRequest = { renameOpen = false },
            title = { Text("Rename playlist") },
            text = {
                OutlinedTextField(
                    value = name, onValueChange = { name = it },
                    label = { Text("Playlist name") }, singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    viewModel.renamePlaylist(playlist.id, name); renameOpen = false
                }) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { renameOpen = false }) { Text("Cancel") } },
        )
    }
    if (deleteOpen && playlist != null) {
        AlertDialog(
            onDismissRequest = { deleteOpen = false },
            title = { Text("Delete playlist?") },
            text = { Text("\"${playlist.name}\" will be deleted. Videos stay in your library.") },
            confirmButton = {
                TextButton(onClick = {
                    viewModel.deletePlaylist(playlist.id); deleteOpen = false; onDeleted()
                }) { Text("Delete") }
            },
            dismissButton = { TextButton(onClick = { deleteOpen = false }) { Text("Cancel") } },
        )
    }
    if (addOpen && playlist != null) {
        val inPlaylist = videos.map { it.id }.toSet()
        AlertDialog(
            onDismissRequest = { addOpen = false },
            title = { Text("Add videos") },
            text = {
                LazyColumn(Modifier.height(380.dp)) {
                    items(allItems, key = { it.id }) { item ->
                        var checked by remember(item.id) { mutableStateOf(item.id in inPlaylist) }
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.fillMaxWidth()
                                .clickable {
                                    checked = !checked
                                    if (checked) viewModel.addToPlaylist(playlist.id, item)
                                    else viewModel.removeFromPlaylist(playlist.id, item)
                                }
                                .padding(vertical = 6.dp),
                        ) {
                            Checkbox(checked = checked, onCheckedChange = { value ->
                                checked = value
                                if (value) viewModel.addToPlaylist(playlist.id, item)
                                else viewModel.removeFromPlaylist(playlist.id, item)
                            })
                            VideoThumbnail(item, Modifier.size(56.dp, 36.dp))
                            Text(
                                item.name, maxLines = 2, overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(start = 10.dp).weight(1f),
                            )
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { addOpen = false }) { Text("Done") } },
        )
    }
    pendingDelete?.let { itemToDelete ->
        AlertDialog(
            onDismissRequest = { pendingDelete = null },
            title = { Text("Remove from library?") },
            text = { Text("${itemToDelete.name} will be removed from PlayNest. The original video will not be deleted.") },
            confirmButton = {
                TextButton(onClick = { viewModel.delete(itemToDelete); pendingDelete = null }) { Text("Remove") }
            },
            dismissButton = { TextButton(onClick = { pendingDelete = null }) { Text("Cancel") } },
        )
    }
}
