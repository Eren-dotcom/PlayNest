@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package com.playnest.player.ui

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items as gridItems
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.ViewList
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.sp
import com.playnest.player.data.LibrarySort
import com.playnest.player.data.MediaItemEntity
import com.playnest.player.data.PlayNestViewModel
import com.playnest.player.data.PlaylistEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

enum class HomeFilter(val label: String) {
    ALL("All"), RECENT("Recent"), WATCHED("Watched"),
    DOWNLOADS("Imported"), FOLDERS("Folders"), FAVORITES("Favorites"),
}

fun sortedItems(items: List<MediaItemEntity>, sort: LibrarySort): List<MediaItemEntity> =
    when (sort) {
        LibrarySort.NAME -> items.sortedBy { it.name.lowercase() }
        LibrarySort.RECENT -> items.sortedByDescending { maxOf(it.lastPlayedAt, 0L) }
        LibrarySort.DURATION -> items.sortedByDescending { it.durationMs }
        LibrarySort.SIZE -> items.sortedByDescending { it.sizeBytes }
    }

@Composable
fun LibraryScreen(
    viewModel: PlayNestViewModel,
    items: List<MediaItemEntity>,
    importing: Boolean,
    message: String?,
    onPlay: (MediaItemEntity) -> Unit,
    onOpenPlaylists: () -> Unit = {},
    onOpenSettings: () -> Unit = {},
) {
    val settings by viewModel.settings.collectAsState()
    val playlists by viewModel.playlists.collectAsState()
    var query by remember { mutableStateOf("") }
    var searchOpen by remember { mutableStateOf(false) }
    var filter by remember { mutableStateOf(HomeFilter.ALL) }
    var pendingDelete by remember { mutableStateOf<MediaItemEntity?>(null) }
    var menuOpen by remember { mutableStateOf(false) }
    var sortOpen by remember { mutableStateOf(false) }
    val folderPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        uri?.let(viewModel::importFolder)
    }
    val filePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let(viewModel::importVideo)
    }
    val scanPermission = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions(),
    ) { grants ->
        // Proceed when video access (full or Android 14 partial "selected"
        // access) or legacy storage was granted. Otherwise still run the
        // scan so the user gets an honest permission error, not silence.
        val videoGranted = grants[android.Manifest.permission.READ_MEDIA_VIDEO] == true ||
            grants[android.Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED] == true ||
            grants[android.Manifest.permission.READ_EXTERNAL_STORAGE] == true
        if (videoGranted || grants.isNotEmpty()) {
            viewModel.scanDeviceMedia()
        }
    }
    fun launchScan() {
        val permissions = when {
            android.os.Build.VERSION.SDK_INT >= 34 -> arrayOf(
                android.Manifest.permission.READ_MEDIA_VIDEO,
                android.Manifest.permission.READ_MEDIA_AUDIO,
                android.Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED,
            )
            android.os.Build.VERSION.SDK_INT >= 33 -> arrayOf(
                android.Manifest.permission.READ_MEDIA_VIDEO,
                android.Manifest.permission.READ_MEDIA_AUDIO,
            )
            else -> arrayOf(android.Manifest.permission.READ_EXTERNAL_STORAGE)
        }
        scanPermission.launch(permissions)
    }

    val totalBytes = items.sumOf { it.sizeBytes }
    val filtered = remember(items, query, filter, settings.sort) {
        val base = items.filter { query.isBlank() || it.name.contains(query, ignoreCase = true) }
        val byFilter = when (filter) {
            HomeFilter.ALL -> base
            HomeFilter.RECENT -> base.filter { it.lastPlayedAt > 0L }
                .sortedByDescending { it.lastPlayedAt }
            HomeFilter.WATCHED -> base.filter { it.playCount > 0 || it.lastPositionMs > 0L }
            HomeFilter.DOWNLOADS -> base.filter { it.folderUri.isBlank() }
            HomeFilter.FOLDERS -> base
            HomeFilter.FAVORITES -> base.filter { it.favorite }
        }
        if (filter == HomeFilter.RECENT) byFilter else sortedItems(byFilter, settings.sort)
    }
    val continueWatching = items
        .filter { it.lastPositionMs > 0L && (it.durationMs == 0L || it.lastPositionMs < it.durationMs) }
        .sortedByDescending { it.lastPlayedAt }

    LazyColumn(
        modifier = Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background),
        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier.size(34.dp)
                        .clip(RoundedCornerShape(9.dp))
                        .background(MaterialTheme.colorScheme.primary),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        Icons.Filled.PlayArrow, contentDescription = null,
                        tint = MaterialTheme.colorScheme.onPrimary,
                        modifier = Modifier.size(20.dp),
                    )
                }
                Spacer(Modifier.width(10.dp))
                Text(
                    "Video", fontSize = 19.sp, fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onBackground,
                )
                Text(
                    " player", fontSize = 19.sp, fontWeight = FontWeight.Light,
                    color = MaterialTheme.colorScheme.onBackground,
                )
                Spacer(Modifier.weight(1f))
                IconButton(onClick = { searchOpen = !searchOpen; if (!searchOpen) query = "" }) {
                    Icon(Icons.Filled.Search, contentDescription = "Search")
                }
                Box {
                    IconButton(onClick = { menuOpen = true }) {
                        Icon(Icons.Filled.MoreVert, contentDescription = "More options")
                    }
                    DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                        DropdownMenuItem(
                            text = { Text("Choose folder") },
                            onClick = { menuOpen = false; folderPicker.launch(null) },
                        )
                        DropdownMenuItem(
                            text = { Text("Choose video file") },
                            onClick = { menuOpen = false; filePicker.launch(arrayOf("*/*")) },
                        )
                        DropdownMenuItem(
                            text = { Text("Scan device for videos") },
                            onClick = { menuOpen = false; launchScan() },
                        )
                        DropdownMenuItem(
                            text = { Text("Sort by") },
                            onClick = { menuOpen = false; sortOpen = true },
                        )
                        DropdownMenuItem(
                            text = { Text("Playlists") },
                            onClick = { menuOpen = false; onOpenPlaylists() },
                        )
                        DropdownMenuItem(
                            text = { Text("Settings") },
                            onClick = { menuOpen = false; onOpenSettings() },
                        )
                    }
                }
            }
        }
        item {
            Text(
                "Library", fontSize = 32.sp, fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onBackground,
            )
            Text(
                "${items.size} video${if (items.size == 1) "" else "s"}" +
                    if (totalBytes > 0L) "  •  ${formatBytes(totalBytes)}" else "",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 2.dp),
            )
        }
        if (searchOpen) {
            item {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    modifier = Modifier.fillMaxWidth(),
                    placeholder = { Text("Search your library") },
                    leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                )
            }
        }
        item {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(HomeFilter.entries.toList(), key = { it.name }) { entry ->
                    FilterChip(
                        selected = filter == entry,
                        onClick = { filter = entry },
                        label = { Text(entry.label) },
                        shape = CircleShape,
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = MaterialTheme.colorScheme.primary,
                            selectedLabelColor = MaterialTheme.colorScheme.onPrimary,
                        ),
                    )
                }
            }
        }
        if (importing) {
            item {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                    Spacer(Modifier.width(10.dp))
                    Text("Scanning your videos…", color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
        message?.let { text ->
            item {
                Text(
                    text, style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        if (items.isEmpty()) {
            item {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(vertical = 36.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Icon(
                        Icons.Filled.FolderOpen, contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(44.dp),
                    )
                    Text(
                        "Your library is empty", fontSize = 20.sp, fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(top = 14.dp),
                    )
                    Text(
                        "Scan your device, or choose a folder or video file.\nVideos stay local — no account, no upload.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 8.dp),
                    )
                    Spacer(Modifier.height(20.dp))
                    Button(
                        onClick = { launchScan() },
                        enabled = !importing,
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(14.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.primary,
                            contentColor = MaterialTheme.colorScheme.onPrimary,
                        ),
                    ) { Text("Scan device for videos") }
                    Spacer(Modifier.height(10.dp))
                    OutlinedButton(
                        onClick = { folderPicker.launch(null) },
                        enabled = !importing,
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(14.dp),
                    ) { Text("Choose folder") }
                    Spacer(Modifier.height(10.dp))
                    OutlinedButton(
                        onClick = { filePicker.launch(arrayOf("*/*")) },
                        enabled = !importing,
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(14.dp),
                    ) { Text("Choose video file") }
                }
            }
        } else {
            if (continueWatching.isNotEmpty() && query.isBlank() && filter == HomeFilter.ALL) {
                item {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            "Continue Watching", fontSize = 17.sp, fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.weight(1f),
                        )
                        TextButton(onClick = { filter = HomeFilter.WATCHED }) { Text("See all") }
                    }
                    Spacer(Modifier.height(8.dp))
                    ContinueWatchingHero(continueWatching.first()) { onPlay(continueWatching.first()) }
                    if (continueWatching.size > 1) {
                        LazyRow(
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            modifier = Modifier.padding(top = 14.dp),
                        ) {
                            items(continueWatching.drop(1), key = { it.id }) { item ->
                                ContinueWatchingCard(item) { onPlay(item) }
                            }
                        }
                    }
                }
            }
            if (filter == HomeFilter.FOLDERS) {
                val groups = filtered.groupBy { folderLabel(it) }
                    .entries.sortedBy { it.key.lowercase() }
                groups.forEach { (folder, groupItems) ->
                    item(key = "folder-$folder") {
                        Text(
                            folder, fontSize = 16.sp, fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.padding(top = 6.dp),
                        )
                        Text(
                            "${groupItems.size} video${if (groupItems.size == 1) "" else "s"}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    items(groupItems, key = { it.id }) { item ->
                        MediaRow(item, playlists, onPlay, viewModel, onDelete = { pendingDelete = item })
                    }
                }
            } else if (filtered.isEmpty()) {
                item {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(vertical = 40.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Text("No videos here yet", fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
                        Text(
                            when (filter) {
                                HomeFilter.FAVORITES -> "Tap the heart on a video to add it here."
                                HomeFilter.DOWNLOADS -> "Videos you add one by one will appear here."
                                HomeFilter.RECENT, HomeFilter.WATCHED -> "Play a video and it will appear here."
                                else -> "Try another search or filter."
                            },
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(top = 6.dp),
                        )
                        TextButton(onClick = { query = ""; filter = HomeFilter.ALL }) {
                            Text("Show all videos")
                        }
                    }
                }
            } else {
                items(filtered, key = { it.id }) { item ->
                    MediaRow(item, playlists, onPlay, viewModel, onDelete = { pendingDelete = item })
                }
            }
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                    OutlinedButton(
                        onClick = { folderPicker.launch(null) },
                        enabled = !importing, modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(12.dp),
                    ) {
                        Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp)); Text("Add folder")
                    }
                    OutlinedButton(
                        onClick = { filePicker.launch(arrayOf("*/*")) },
                        enabled = !importing, modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(12.dp),
                    ) {
                        Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp)); Text("Add video")
                    }
                }
            }
        }
        item { Spacer(Modifier.height(12.dp)) }
    }

    if (sortOpen) {
        AlertDialog(
            onDismissRequest = { sortOpen = false },
            title = { Text("Sort by") },
            text = {
                Column {
                    LibrarySort.entries.forEach { sort ->
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.fillMaxWidth()
                                .clickable {
                                    viewModel.updateSettings { it.copy(sort = sort) }
                                    sortOpen = false
                                }
                                .padding(vertical = 8.dp),
                        ) {
                            RadioButton(
                                selected = settings.sort == sort,
                                onClick = {
                                    viewModel.updateSettings { it.copy(sort = sort) }
                                    sortOpen = false
                                },
                            )
                            Text(
                                when (sort) {
                                    LibrarySort.NAME -> "Name"
                                    LibrarySort.RECENT -> "Recently played"
                                    LibrarySort.DURATION -> "Duration"
                                    LibrarySort.SIZE -> "File size"
                                },
                            )
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { sortOpen = false }) { Text("Done") } },
        )
    }

    pendingDelete?.let { itemToDelete ->
        AlertDialog(
            onDismissRequest = { pendingDelete = null },
            title = { Text("Remove from library?") },
            text = {
                Text("${itemToDelete.name} will be removed from PlayNest. The original video will not be deleted.")
            },
            confirmButton = {
                TextButton(onClick = { viewModel.delete(itemToDelete); pendingDelete = null }) {
                    Text("Remove")
                }
            },
            dismissButton = { TextButton(onClick = { pendingDelete = null }) { Text("Cancel") } },
        )
    }
}

@Composable
fun VideosScreen(
    viewModel: PlayNestViewModel,
    items: List<MediaItemEntity>,
    onPlay: (MediaItemEntity) -> Unit,
) {
    val settings by viewModel.settings.collectAsState()
    val playlists by viewModel.playlists.collectAsState()
    var query by remember { mutableStateOf("") }
    var grid by remember { mutableStateOf(false) }
    var pendingDelete by remember { mutableStateOf<MediaItemEntity?>(null) }
    val filtered = remember(items, query, settings.sort) {
        sortedItems(
            items.filter { query.isBlank() || it.name.contains(query, ignoreCase = true) },
            settings.sort,
        )
    }
    Column(
        modifier = Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)
            .padding(horizontal = 20.dp, vertical = 14.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Videos", fontSize = 28.sp, fontWeight = FontWeight.Bold)
                Text(
                    "${filtered.size} video${if (filtered.size == 1) "" else "s"}" +
                        if (items.sumOf { it.sizeBytes } > 0L) "  •  ${formatBytes(items.sumOf { it.sizeBytes })}" else "",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
            IconButton(onClick = { grid = !grid }) {
                Icon(
                    if (grid) Icons.Filled.ViewList else Icons.Filled.GridView,
                    contentDescription = if (grid) "List view" else "Grid view",
                )
            }
        }
        Spacer(Modifier.height(12.dp))
        OutlinedTextField(
            value = query, onValueChange = { query = it },
            modifier = Modifier.fillMaxWidth(),
            placeholder = { Text("Search videos") },
            leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
            singleLine = true, shape = RoundedCornerShape(14.dp),
        )
        Spacer(Modifier.height(10.dp))
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(LibrarySort.entries.toList(), key = { it.name }) { sort ->
                FilterChip(
                    selected = settings.sort == sort,
                    onClick = { viewModel.updateSettings { it.copy(sort = sort) } },
                    label = {
                        Text(
                            when (sort) {
                                LibrarySort.NAME -> "Name"
                                LibrarySort.RECENT -> "Recent"
                                LibrarySort.DURATION -> "Duration"
                                LibrarySort.SIZE -> "Size"
                            },
                        )
                    },
                    shape = CircleShape,
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = MaterialTheme.colorScheme.primary,
                        selectedLabelColor = MaterialTheme.colorScheme.onPrimary,
                    ),
                )
            }
        }
        Spacer(Modifier.height(8.dp))
        if (filtered.isEmpty()) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(
                    if (items.isEmpty()) "No videos yet — add a folder from Home."
                    else "No videos match your search.",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        } else if (grid) {
            LazyVerticalGrid(
                columns = GridCells.Fixed(2),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
                contentPadding = PaddingValues(bottom = 16.dp),
            ) {
                gridItems(filtered, key = { it.id }) { item ->
                    Column(Modifier.clickable { onPlay(item) }) {
                        VideoThumbnail(item, Modifier.fillMaxWidth().aspectRatio(16f / 10f))
                        Text(
                            item.name, maxLines = 2, overflow = TextOverflow.Ellipsis,
                            fontWeight = FontWeight.Medium, modifier = Modifier.padding(top = 8.dp),
                        )
                        Text(
                            videoMetaLine(item), style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        } else {
            LazyColumn(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                items(filtered, key = { it.id }) { item ->
                    MediaRow(item, playlists, onPlay, viewModel, onDelete = { pendingDelete = item })
                }
            }
        }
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

@Composable
private fun ContinueWatchingHero(item: MediaItemEntity, onPlay: () -> Unit) {
    Column(Modifier.fillMaxWidth().clickable(onClick = onPlay)) {
        Box {
            VideoThumbnail(item, Modifier.fillMaxWidth().aspectRatio(16f / 9f))
            if (item.durationMs > 0L) {
                Text(
                    formatDuration(item.durationMs),
                    color = Color.White, fontSize = 12.sp,
                    modifier = Modifier.align(Alignment.BottomEnd)
                        .padding(10.dp)
                        .background(Color(0xB3000000), RoundedCornerShape(6.dp))
                        .padding(horizontal = 7.dp, vertical = 3.dp),
                )
            }
            Box(
                modifier = Modifier.align(Alignment.Center).size(56.dp)
                    .clip(CircleShape).background(Color(0x66000000))
                    .border(1.5.dp, Color.White, CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Filled.PlayArrow, contentDescription = "Resume", tint = Color.White, modifier = Modifier.size(30.dp))
            }
        }
        if (item.durationMs > 0L) {
            LinearProgressIndicator(
                progress = { (item.lastPositionMs.toFloat() / item.durationMs.toFloat()).coerceIn(0f, 1f) },
                modifier = Modifier.fillMaxWidth().height(3.dp),
                color = MaterialTheme.colorScheme.primary,
                trackColor = MaterialTheme.colorScheme.surfaceVariant,
            )
        }
        Text(
            item.name, fontSize = 16.sp, fontWeight = FontWeight.SemiBold,
            maxLines = 1, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = 10.dp),
        )
        Text(
            continueMetaLine(item), style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 2.dp),
        )
    }
}

@Composable
private fun ContinueWatchingCard(item: MediaItemEntity, onPlay: () -> Unit) {
    Column(Modifier.width(200.dp).clickable(onClick = onPlay)) {
        VideoThumbnail(item, Modifier.fillMaxWidth().height(112.dp))
        if (item.durationMs > 0L) {
            LinearProgressIndicator(
                progress = { (item.lastPositionMs.toFloat() / item.durationMs.toFloat()).coerceIn(0f, 1f) },
                modifier = Modifier.fillMaxWidth().height(3.dp),
                color = MaterialTheme.colorScheme.primary,
                trackColor = MaterialTheme.colorScheme.surfaceVariant,
            )
        }
        Text(
            item.name, maxLines = 1, overflow = TextOverflow.Ellipsis,
            fontWeight = FontWeight.Medium, modifier = Modifier.padding(top = 8.dp),
        )
        Text(
            continueMetaLine(item), style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
fun MediaRow(
    item: MediaItemEntity,
    playlists: List<PlaylistEntity>,
    onPlay: (MediaItemEntity) -> Unit,
    viewModel: PlayNestViewModel,
    onDelete: () -> Unit,
    onRemoveFromPlaylist: (() -> Unit)? = null,
) {
    var menuOpen by remember { mutableStateOf(false) }
    var playlistPickerOpen by remember { mutableStateOf(false) }
    Column {
        Row(
            modifier = Modifier.fillMaxWidth().clickable { onPlay(item) }.padding(vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box {
                VideoThumbnail(item, Modifier.size(86.dp, 54.dp))
                val formatLabel = item.relativePath.substringAfterLast('.', "")
                    .uppercase().takeIf { it.length in 2..5 }
                if (formatLabel != null) {
                    Text(
                        formatLabel, color = Color(0xFF111111), fontSize = 9.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.align(Alignment.TopStart).padding(4.dp)
                            .background(Color(0xFF7EE0B8), RoundedCornerShape(4.dp))
                            .padding(horizontal = 4.dp, vertical = 1.dp),
                    )
                }
                if (item.playCount > 0 && item.lastPositionMs == 0L) {
                    Text(
                        "Watched", color = Color.White, fontSize = 9.sp,
                        modifier = Modifier.align(Alignment.TopEnd).padding(4.dp)
                            .background(Color(0xB3000000), RoundedCornerShape(4.dp))
                            .padding(horizontal = 4.dp, vertical = 1.dp),
                    )
                }
                if (item.durationMs > 0L) {
                    Text(
                        formatDuration(item.durationMs), color = Color.White, fontSize = 10.sp,
                        modifier = Modifier.align(Alignment.BottomEnd).padding(4.dp)
                            .background(Color(0xB3000000), RoundedCornerShape(4.dp))
                            .padding(horizontal = 4.dp, vertical = 1.dp),
                    )
                }
            }
            Column(Modifier.padding(horizontal = 13.dp).weight(1f)) {
                Text(
                    item.name, maxLines = 2, overflow = TextOverflow.Ellipsis,
                    fontSize = 15.sp, fontWeight = FontWeight.Medium,
                )
                Text(
                    videoMetaLine(item), style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 3.dp),
                )
                if (item.durationMs > 0L && item.lastPositionMs > 0L) {
                    LinearProgressIndicator(
                        progress = {
                            (item.lastPositionMs.toFloat() / item.durationMs.toFloat()).coerceIn(0f, 1f)
                        },
                        modifier = Modifier.fillMaxWidth().padding(top = 6.dp).height(2.5.dp),
                        color = MaterialTheme.colorScheme.primary,
                        trackColor = MaterialTheme.colorScheme.surfaceVariant,
                    )
                }
            }
            IconButton(onClick = { viewModel.toggleFavorite(item) }) {
                Icon(
                    if (item.favorite) Icons.Filled.Favorite else Icons.Filled.FavoriteBorder,
                    contentDescription = if (item.favorite) "Remove favorite" else "Add favorite",
                    tint = if (item.favorite) MaterialTheme.colorScheme.primary
                    else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(20.dp),
                )
            }
            Box {
                IconButton(onClick = { menuOpen = true }) {
                    Icon(Icons.Filled.MoreVert, contentDescription = "Video options")
                }
                DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                    DropdownMenuItem(text = { Text("Play") }, onClick = { menuOpen = false; onPlay(item) })
                    DropdownMenuItem(
                        text = { Text(if (item.favorite) "Remove from Favorites" else "Add to Favorites") },
                        onClick = { menuOpen = false; viewModel.toggleFavorite(item) },
                    )
                    DropdownMenuItem(
                        text = { Text("Add to playlist") },
                        onClick = { menuOpen = false; playlistPickerOpen = true },
                    )
                    if (onRemoveFromPlaylist != null) {
                        DropdownMenuItem(
                            text = { Text("Remove from this playlist") },
                            onClick = { menuOpen = false; onRemoveFromPlaylist() },
                        )
                    }
                    DropdownMenuItem(
                        text = { Text("Remove from library") },
                        onClick = { menuOpen = false; onDelete() },
                    )
                }
            }
        }
        HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.55f))
    }
    if (playlistPickerOpen) {
        var newName by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { playlistPickerOpen = false },
            title = { Text("Add to playlist") },
            text = {
                Column {
                    if (playlists.isEmpty()) {
                        Text(
                            "No playlists yet. Create one below.",
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    playlists.forEach { playlist ->
                        TextButton(
                            onClick = {
                                viewModel.addToPlaylist(playlist.id, item)
                                playlistPickerOpen = false
                            },
                            modifier = Modifier.fillMaxWidth(),
                        ) { Text(playlist.name, modifier = Modifier.fillMaxWidth()) }
                    }
                    Spacer(Modifier.height(10.dp))
                    OutlinedTextField(
                        value = newName, onValueChange = { newName = it },
                        label = { Text("New playlist name") }, singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        if (newName.isNotBlank()) {
                            val id = viewModel.createPlaylist(newName)
                            viewModel.addToPlaylist(id, item)
                        }
                        playlistPickerOpen = false
                    },
                ) { Text("Create & add") }
            },
            dismissButton = {
                TextButton(onClick = { playlistPickerOpen = false }) { Text("Cancel") }
            },
        )
    }
}

@Composable
fun VideoThumbnail(item: MediaItemEntity, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val bitmap by produceState<Bitmap?>(initialValue = null, item.id, item.thumbnailPath) {
        value = withContext(Dispatchers.IO) {
            // Cached file first; if it was cleared (or never generated, e.g.
            // older scanned rows), regenerate it so tiles never stay grey.
            val cached = item.thumbnailPath?.let { path ->
                runCatching { BitmapFactory.decodeFile(path) }.getOrNull()
            }
            cached ?: regenerateThumbnail(context, item)
        }
    }
    Box(
        modifier = modifier.clip(RoundedCornerShape(10.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant),
        contentAlignment = Alignment.Center,
    ) {
        val image = bitmap
        if (image != null) {
            Image(
                bitmap = image.asImageBitmap(), contentDescription = null,
                contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize(),
            )
        } else {
            Icon(
                Icons.Filled.PlayArrow, contentDescription = null,
                tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(28.dp),
            )
        }
    }
}

fun folderLabel(item: MediaItemEntity): String {
    val dir = item.relativePath.substringBeforeLast('/', "")
    return dir.substringAfterLast('/').ifBlank {
        if (item.folderUri.isBlank()) "Imported files" else "Library folder"
    }
}

fun videoMetaLine(item: MediaItemEntity): String = buildString {
    if (item.lastPlayedAt > 0L) append(relativeDay(item.lastPlayedAt))
    if (item.durationMs > 0L) {
        if (isNotEmpty()) append("  •  ")
        append(formatDuration(item.durationMs))
    }
    if (item.sizeBytes > 0L) {
        if (isNotEmpty()) append("  •  ")
        append(formatBytes(item.sizeBytes))
    }
    if (isEmpty()) append(folderLabel(item))
}

fun continueMetaLine(item: MediaItemEntity): String = buildString {
    if (item.lastPlayedAt > 0L) append(relativeDay(item.lastPlayedAt))
    val leftMs = item.durationMs - item.lastPositionMs
    if (item.durationMs > 0L && leftMs > 0L) {
        if (isNotEmpty()) append("  •  ")
        append("${formatDuration(leftMs)} left")
    }
}

fun relativeDay(timeMs: Long): String {
    val now = System.currentTimeMillis()
    val diff = now - timeMs
    return when {
        diff < 60_000L -> "Just now"
        diff < 3_600_000L -> "${diff / 60_000L} min ago"
        diff < 86_400_000L -> "${diff / 3_600_000L} hr ago"
        diff < 2 * 86_400_000L -> "Yesterday"
        diff < 7 * 86_400_000L -> "${diff / 86_400_000L} days ago"
        else -> SimpleDateFormat("MMM d", Locale.getDefault()).format(Date(timeMs))
    }
}

fun formatDuration(durationMs: Long): String {
    val totalSeconds = durationMs.coerceAtLeast(0L) / 1000L
    val hours = totalSeconds / 3600L
    val minutes = (totalSeconds / 60L) % 60L
    val seconds = totalSeconds % 60L
    return if (hours > 0L) "%d:%02d:%02d".format(hours, minutes, seconds)
    else "%d:%02d".format(minutes, seconds)
}

fun formatBytes(bytes: Long): String = when {
    bytes >= 1024L * 1024L * 1024L -> "%.1f GB".format(bytes / (1024.0 * 1024.0 * 1024.0))
    bytes >= 1024L * 1024L -> "%.1f MB".format(bytes / (1024.0 * 1024.0))
    bytes >= 1024L -> "%.0f KB".format(bytes / 1024.0)
    else -> "$bytes B"
}

/** Regenerates a missing thumbnail from the video itself and caches it. */
private fun regenerateThumbnail(
    context: android.content.Context,
    item: MediaItemEntity,
): Bitmap? {
    val retriever = MediaMetadataRetriever()
    var frame: Bitmap? = null
    var scaled: Bitmap? = null
    return try {
        retriever.setDataSource(context, Uri.parse(item.uri))
        frame = retriever.getFrameAtTime(0L)
        val source = frame ?: return null
        val scale = minOf(320f / source.width, 180f / source.height)
        val width = (source.width * scale).toInt().coerceAtLeast(1)
        val height = (source.height * scale).toInt().coerceAtLeast(1)
        val scaledBitmap = Bitmap.createScaledBitmap(source, width, height, true)
        scaled = scaledBitmap
        runCatching {
            val directory = java.io.File(context.filesDir, "thumbnails").apply { mkdirs() }
            val output = java.io.File(
                directory,
                "${java.util.UUID.nameUUIDFromBytes(item.uri.toByteArray())}.jpg",
            )
            output.outputStream().use { stream ->
                scaledBitmap.compress(Bitmap.CompressFormat.JPEG, 80, stream)
            }
        }
        scaledBitmap
    } catch (_: Exception) {
        null
    } catch (_: OutOfMemoryError) {
        null
    } finally {
        if (frame != null && scaled !== frame) runCatching { frame.recycle() }
        runCatching { retriever.release() }
    }
}
