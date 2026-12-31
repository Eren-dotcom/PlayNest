package com.playnest.player.ui

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.ClosedCaption
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.HelpOutline
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.PlayCircleOutline
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.playnest.player.BuildConfig
import com.playnest.player.data.AppearanceMode
import com.playnest.player.data.DecoderMode
import com.playnest.player.data.MediaItemEntity
import com.playnest.player.data.PlayNestViewModel
import java.io.File

private enum class SettingsPage { MAIN, APPEARANCE, PLAYBACK, SUBTITLES, DOWNLOADS, STORAGE, PRIVACY, SUPPORT }

@Composable
fun SettingsScreen(
    viewModel: PlayNestViewModel,
    items: List<MediaItemEntity>,
    onBack: () -> Unit,
) {
    val settings by viewModel.settings.collectAsState()
    val aiState by viewModel.aiState.collectAsState()
    val context = LocalContext.current
    var page by remember { mutableStateOf(SettingsPage.MAIN) }
    val libraryBytes = items.sumOf { it.sizeBytes }
    val appBytes by produceState(initialValue = 0L, page) {
        value = viewModel.appStorageBytes()
    }
    val notificationLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        viewModel.updateSettings { it.copy(notifications = granted) }
    }

    Column(
        Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)
            .padding(horizontal = 20.dp, vertical = 14.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { if (page == SettingsPage.MAIN) onBack() else page = SettingsPage.MAIN }) {
                Icon(Icons.Filled.ArrowBack, contentDescription = "Back")
            }
            Text(
                when (page) {
                    SettingsPage.MAIN -> "Settings"
                    SettingsPage.APPEARANCE -> "Appearance"
                    SettingsPage.PLAYBACK -> "Playback"
                    SettingsPage.SUBTITLES -> "Subtitles"
                    SettingsPage.DOWNLOADS -> "Downloads"
                    SettingsPage.STORAGE -> "Storage"
                    SettingsPage.PRIVACY -> "Privacy"
                    SettingsPage.SUPPORT -> "Support"
                },
                fontSize = 19.sp, fontWeight = FontWeight.SemiBold,
                modifier = Modifier.weight(1f),
            )
            Spacer(Modifier.width(48.dp))
        }
        Spacer(Modifier.height(8.dp))
        Column(Modifier.verticalScroll(rememberScrollState())) {
            when (page) {
                SettingsPage.MAIN -> {
                    SettingsRow(Icons.Filled.DarkMode, "Appearance", when (settings.appearance) {
                        AppearanceMode.DARK -> "Dark"
                        AppearanceMode.LIGHT -> "Light"
                        AppearanceMode.SYSTEM -> "System"
                    }) { page = SettingsPage.APPEARANCE }
                    SettingsRow(
                        Icons.Filled.PlayCircleOutline, "Playback",
                        if (settings.defaultSpeed == 1f) "Default" else "${settings.defaultSpeed}×",
                    ) { page = SettingsPage.PLAYBACK }
                    SettingsRow(
                        Icons.Filled.ClosedCaption, "Subtitles",
                        settings.subtitleLanguage.ifBlank { "Auto" },
                    ) { page = SettingsPage.SUBTITLES }
                    SettingsRow(
                        Icons.Filled.Download, "Downloads",
                        if (settings.wifiOnlyDownloads) "Wi-Fi only" else "Any network",
                    ) { page = SettingsPage.DOWNLOADS }
                    SettingsRow(
                        Icons.Filled.Storage, "Storage",
                        formatBytes(libraryBytes + appBytes),
                    ) { page = SettingsPage.STORAGE }
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth().padding(vertical = 14.dp),
                    ) {
                        Icon(Icons.Filled.Notifications, contentDescription = null, modifier = Modifier.size(24.dp))
                        Text("Notifications", fontSize = 16.sp, modifier = Modifier.padding(start = 16.dp).weight(1f))
                        Switch(
                            checked = settings.notifications,
                            onCheckedChange = { enabled ->
                                if (enabled && Build.VERSION.SDK_INT >= 33 &&
                                    ContextCompat.checkSelfPermission(
                                        context, Manifest.permission.POST_NOTIFICATIONS,
                                    ) != PackageManager.PERMISSION_GRANTED
                                ) {
                                    notificationLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                                } else {
                                    viewModel.updateSettings { it.copy(notifications = enabled) }
                                }
                            },
                            colors = SwitchDefaults.colors(
                                checkedThumbColor = MaterialTheme.colorScheme.onPrimary,
                                checkedTrackColor = MaterialTheme.colorScheme.primary,
                            ),
                        )
                    }
                    HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.55f))
                    SettingsRow(Icons.Filled.Lock, "Privacy", null) { page = SettingsPage.PRIVACY }
                    SettingsRow(Icons.Filled.HelpOutline, "Support", null) { page = SettingsPage.SUPPORT }
                    Spacer(Modifier.height(36.dp))
                    Column(
                        Modifier.fillMaxWidth(),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Text("Video Player", color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(
                            "PlayNest · Version ${BuildConfig.VERSION_NAME}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Spacer(Modifier.height(20.dp))
                }
                SettingsPage.APPEARANCE -> {
                    Text(
                        "Style 14 — Simple Dark Charcoal Minimal (#111111, white, mint #7EE0B8) is the default look.",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(12.dp))
                    AppearanceMode.entries.forEach { mode ->
                        ChoiceRow(
                            label = when (mode) {
                                AppearanceMode.DARK -> "Dark (charcoal)"
                                AppearanceMode.LIGHT -> "Light"
                                AppearanceMode.SYSTEM -> "Follow system"
                            },
                            selected = settings.appearance == mode,
                        ) { viewModel.updateSettings { it.copy(appearance = mode) } }
                    }
                }
                SettingsPage.PLAYBACK -> {
                    Text("Default speed", fontWeight = FontWeight.SemiBold)
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(0.5f, 0.75f, 1f, 1.25f, 1.5f, 2f).forEach { speed ->
                            val selected = settings.defaultSpeed == speed
                            Box(
                                Modifier
                                    .background(
                                        if (selected) MaterialTheme.colorScheme.primary
                                        else MaterialTheme.colorScheme.surfaceVariant,
                                        RoundedCornerShape(20.dp),
                                    )
                                    .clickable {
                                        viewModel.updateSettings { it.copy(defaultSpeed = speed) }
                                    }
                                    .padding(horizontal = 13.dp, vertical = 8.dp),
                            ) {
                                Text(
                                    "${speed}×",
                                    color = if (selected) MaterialTheme.colorScheme.onPrimary
                                    else MaterialTheme.colorScheme.onSurface,
                                )
                            }
                        }
                    }
                    Spacer(Modifier.height(18.dp))
                    ToggleRow(
                        "Resume where you left off",
                        "Continue Watching picks up from your last position.",
                        settings.resumePlayback,
                    ) { value -> viewModel.updateSettings { it.copy(resumePlayback = value) } }
                    Spacer(Modifier.height(18.dp))
                    Text("Swipe-to-skip sensitivity", fontWeight = FontWeight.SemiBold)
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(0.5f to "Low", 1f to "Normal", 1.8f to "High").forEach { (value, label) ->
                            val selected = settings.seekSensitivity == value
                            Box(
                                Modifier
                                    .background(
                                        if (selected) MaterialTheme.colorScheme.primary
                                        else MaterialTheme.colorScheme.surfaceVariant,
                                        RoundedCornerShape(20.dp),
                                    )
                                    .clickable {
                                        viewModel.updateSettings { it.copy(seekSensitivity = value) }
                                    }
                                    .padding(horizontal = 14.dp, vertical = 8.dp),
                            ) {
                                Text(
                                    label,
                                    color = if (selected) MaterialTheme.colorScheme.onPrimary
                                    else MaterialTheme.colorScheme.onSurface,
                                )
                            }
                        }
                    }
                    Spacer(Modifier.height(14.dp))
                    ToggleRow(
                        "Live swipe scrub",
                        "Video follows your finger while swiping. Off = preview first, seek on release (smoothest).",
                        settings.liveSwipeSeek,
                    ) { value -> viewModel.updateSettings { it.copy(liveSwipeSeek = value) } }
                    Spacer(Modifier.height(18.dp))
                    Text("Decoder", fontWeight = FontWeight.SemiBold)
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(
                            DecoderMode.HW to "HW",
                            DecoderMode.HW_PLUS to "HW+",
                            DecoderMode.SW to "SW",
                        ).forEach { (mode, label) ->
                            val selected = settings.decoderMode == mode
                            Box(
                                Modifier
                                    .background(
                                        if (selected) MaterialTheme.colorScheme.primary
                                        else MaterialTheme.colorScheme.surfaceVariant,
                                        RoundedCornerShape(20.dp),
                                    )
                                    .clickable {
                                        viewModel.updateSettings { it.copy(decoderMode = mode) }
                                    }
                                    .padding(horizontal = 14.dp, vertical = 8.dp),
                            ) {
                                Text(
                                    label,
                                    color = if (selected) MaterialTheme.colorScheme.onPrimary
                                    else MaterialTheme.colorScheme.onSurface,
                                )
                            }
                        }
                    }
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "HW+ is recommended. SW fixes stubborn files but uses more battery. " +
                            "Applies when a video is reopened.",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        style = MaterialTheme.typography.bodySmall,
                    )
                    Spacer(Modifier.height(14.dp))
                    ToggleRow(
                        "VLC all-codec engine",
                        "Play with libVLC for AVI/WMV/RM/DTS and other formats the normal player cannot decode.",
                        settings.useVlcEngine,
                    ) { value -> viewModel.updateSettings { it.copy(useVlcEngine = value) } }
                    Spacer(Modifier.height(12.dp))
                    Text(
                        "In the player: swipe left/right to skip smoothly, long-press for 2×, swipe left/right to seek, " +
                            "left edge for brightness, right edge for volume. " +
                            "Sleep timer, repeat, shuffle, PiP and screen lock are in the player's More panel.",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                SettingsPage.SUBTITLES -> {
                    Text(
                        "External subtitles (SRT, VTT, ASS, SSA), embedded tracks and offline AI captions " +
                            "are all in the player's Subtitles panel. These defaults apply there.",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(16.dp))
                    var language by remember(settings.subtitleLanguage) {
                        mutableStateOf(settings.subtitleLanguage)
                    }
                    OutlinedTextField(
                        value = language,
                        onValueChange = { language = it.trim().take(8) },
                        label = { Text("AI caption language code (blank = auto)") },
                        placeholder = { Text("en, hi, mr, ja…") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Spacer(Modifier.height(8.dp))
                    OutlinedButton(onClick = {
                        viewModel.updateSettings { it.copy(subtitleLanguage = language) }
                    }) { Text("Save language") }
                    Spacer(Modifier.height(20.dp))
                    Text("Caption size: ${settings.captionSizeSp}sp", fontWeight = FontWeight.SemiBold)
                    Slider(
                        value = settings.captionSizeSp.toFloat(),
                        onValueChange = { value ->
                            viewModel.updateSettings { it.copy(captionSizeSp = value.toInt()) }
                        },
                        valueRange = 12f..32f,
                        steps = 19,
                    )
                    Text(
                        "Whisper model: ${if (aiState.models.whisperReady) "ready (offline captions available)" else "not downloaded yet — open a video → Subtitles to download or import one"}",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 12.dp),
                    )
                }
                SettingsPage.DOWNLOADS -> {
                    ToggleRow(
                        "Wi-Fi only downloads",
                        "AI model downloads wait for Wi-Fi. Playback never uses the internet.",
                        settings.wifiOnlyDownloads,
                    ) { value -> viewModel.updateSettings { it.copy(wifiOnlyDownloads = value) } }
                    Spacer(Modifier.height(14.dp))
                    Text(
                        "Only the optional Whisper AI caption model is ever downloaded. " +
                            "Videos and subtitles are never downloaded or uploaded.",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(14.dp))
                    Text(
                        "Whisper model: ${if (aiState.models.whisperReady) "downloaded & ready" else "not downloaded"}",
                    )
                    Text(
                        "Enhancement model: ${if (aiState.models.enhancementReady) "imported & ready" else "not imported"}",
                        modifier = Modifier.padding(top = 6.dp),
                    )
                }
                SettingsPage.STORAGE -> {
                    StorageLine("Library videos", "${items.size} videos · ${formatBytes(libraryBytes)}")
                    StorageLine("App data (thumbnails, AI models, captions, enhanced copies)", formatBytes(appBytes))
                    Spacer(Modifier.height(18.dp))
                    var clearCacheOpen by remember { mutableStateOf(false) }
                    var clearHistoryOpen by remember { mutableStateOf(false) }
                    var clearLibraryOpen by remember { mutableStateOf(false) }
                    OutlinedButton(onClick = { clearCacheOpen = true }, modifier = Modifier.fillMaxWidth()) {
                        Text("Clear thumbnail cache")
                    }
                    Spacer(Modifier.height(10.dp))
                    OutlinedButton(onClick = { clearHistoryOpen = true }, modifier = Modifier.fillMaxWidth()) {
                        Text("Clear watch history")
                    }
                    Spacer(Modifier.height(10.dp))
                    OutlinedButton(onClick = { clearLibraryOpen = true }, modifier = Modifier.fillMaxWidth()) {
                        Text("Clear library (keeps original videos)")
                    }
                    if (clearCacheOpen) ConfirmDialog(
                        "Clear thumbnail cache?",
                        "Thumbnails will be regenerated when you add videos again.",
                        onDismiss = { clearCacheOpen = false },
                    ) { viewModel.clearThumbnailCache(); clearCacheOpen = false }
                    if (clearHistoryOpen) ConfirmDialog(
                        "Clear watch history?",
                        "Resume positions and play counts will be reset.",
                        onDismiss = { clearHistoryOpen = false },
                    ) { viewModel.clearHistory(); clearHistoryOpen = false }
                    if (clearLibraryOpen) ConfirmDialog(
                        "Clear library?",
                        "All videos will be removed from PlayNest. Original files stay on your device.",
                        onDismiss = { clearLibraryOpen = false },
                    ) { viewModel.clearLibrary(); clearLibraryOpen = false }
                }
                SettingsPage.PRIVACY -> {
                    Text(
                        "PlayNest is local-first.\n\n" +
                            "• Videos and subtitles stay on this device — never uploaded.\n" +
                            "• No account, no ads, no tracking.\n" +
                            "• The only network use is the optional Whisper AI model download you start yourself.\n" +
                            "• AI captions and AI enhancement run fully offline on your phone.\n" +
                            "• Removing a video from the library never deletes the original file.",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                SettingsPage.SUPPORT -> {
                    val crashFile = remember { File(context.filesDir, "crash/latest.txt") }
                    var crashText by remember { mutableStateOf<String?>(null) }
                    Text(
                        "If the app ever closes unexpectedly, the reason is saved here on your device. " +
                            "Share it with the developer to get it fixed fast.",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(14.dp))
                    OutlinedButton(
                        onClick = {
                            crashText = runCatching {
                                if (crashFile.isFile) crashFile.readText().take(6000)
                                else "No crash recorded. The app has not closed unexpectedly on this install."
                            }.getOrDefault("Could not read the crash log.")
                        },
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text("View last crash report") }
                    Spacer(Modifier.height(16.dp))
                    Text("Quick help", fontWeight = FontWeight.SemiBold)
                    Text(
                        "• Video not playing? Some AVI/WMV/RM files use codecs Android cannot decode — try MP4/MKV/WebM.\n" +
                            "• No subtitles? Open the video → Subtitles → load an SRT/VTT file, or generate AI captions.\n" +
                            "• Enhance greyed out? Import a super-resolution ONNX model in the Enhance panel first; " +
                            "display look effects work without any model.\n" +
                            "• Library empty after update? Re-add your folder from Home — originals are untouched.",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 8.dp),
                    )
                    crashText?.let { text ->
                        AlertDialog(
                            onDismissRequest = { crashText = null },
                            title = { Text("Last crash report") },
                            text = {
                                Text(
                                    text, fontSize = 12.sp,
                                    modifier = Modifier.heightIn(max = 420.dp)
                                        .verticalScroll(rememberScrollState()),
                                )
                            },
                            confirmButton = {
                                TextButton(onClick = { crashText = null }) { Text("Close") }
                            },
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun DownloadsScreen(
    viewModel: PlayNestViewModel,
    items: List<MediaItemEntity>,
    onOpenSettings: () -> Unit,
) {
    val settings by viewModel.settings.collectAsState()
    val aiState by viewModel.aiState.collectAsState()
    val context = LocalContext.current
    val appBytes by produceState(initialValue = 0L) { value = viewModel.appStorageBytes() }
    val localFiles by produceState(initialValue = emptyList<Pair<String, Long>>()) {
        value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            listOf("ai/enhanced" to "Enhanced video", "ai/captions" to "AI captions")
                .flatMap { (dir, label) ->
                    File(context.filesDir, dir).listFiles()
                        ?.filter { it.isFile }
                        ?.map { "$label · ${it.name}" to it.length() }
                        .orEmpty()
                }
        }
    }
    Column(
        Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)
            .padding(horizontal = 20.dp, vertical = 14.dp)
            .verticalScroll(rememberScrollState()),
    ) {
        Text("Downloads", fontSize = 28.sp, fontWeight = FontWeight.Bold)
        Text(
            if (settings.wifiOnlyDownloads) "Wi-Fi only" else "Any network",
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 2.dp),
        )
        Spacer(Modifier.height(18.dp))
        Text("AI models", fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(8.dp))
        DownloadRow(
            "Whisper captions model",
            if (aiState.models.whisperReady) "Downloaded · offline captions ready"
            else "Not downloaded — open a video → Subtitles",
            aiState.models.whisperReady,
        )
        DownloadRow(
            "Enhancement (upscale) model",
            if (aiState.models.enhancementReady) "Imported · AI enhance ready"
            else "Not imported — open a video → Enhance",
            aiState.models.enhancementReady,
        )
        Spacer(Modifier.height(18.dp))
        Text("On this device", fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(8.dp))
        DownloadRow(
            "Library", "${items.size} videos · ${formatBytes(items.sumOf { it.sizeBytes })}", true,
        )
        DownloadRow("App data", formatBytes(appBytes), true)
        localFiles.forEach { (name, size) ->
            DownloadRow(name, formatBytes(size), true)
        }
        if (localFiles.isEmpty()) {
            Text(
                "Enhanced copies and AI caption files you create will appear here.",
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 10.dp),
            )
        }
        Spacer(Modifier.height(22.dp))
        OutlinedButton(onClick = onOpenSettings, modifier = Modifier.fillMaxWidth()) {
            Icon(Icons.Filled.FolderOpen, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text("Download settings")
        }
    }
}

@Composable
private fun DownloadRow(title: String, subtitle: String, ready: Boolean) {
    Column {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp),
        ) {
            Box(
                Modifier.size(42.dp)
                    .background(MaterialTheme.colorScheme.surfaceVariant, RoundedCornerShape(10.dp)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    Icons.Filled.Download, contentDescription = null,
                    tint = if (ready) MaterialTheme.colorScheme.primary
                    else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(20.dp),
                )
            }
            Column(Modifier.padding(start = 14.dp).weight(1f)) {
                Text(title, fontWeight = FontWeight.Medium)
                Text(
                    subtitle, style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (ready) {
                Box(
                    Modifier.size(8.dp)
                        .background(MaterialTheme.colorScheme.primary, RoundedCornerShape(4.dp)),
                )
            }
        }
        HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.55f))
    }
}

@Composable
private fun SettingsRow(
    icon: ImageVector,
    title: String,
    value: String?,
    onClick: () -> Unit,
) {
    Column {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 16.dp),
        ) {
            Icon(icon, contentDescription = null, modifier = Modifier.size(24.dp))
            Text(title, fontSize = 16.sp, modifier = Modifier.padding(start = 16.dp).weight(1f))
            value?.let {
                Text(it, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.width(4.dp))
            }
            Icon(
                Icons.Filled.ChevronRight, contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.55f))
    }
}

@Composable
private fun ChoiceRow(label: String, selected: Boolean, onClick: () -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 10.dp),
    ) {
        RadioButton(selected = selected, onClick = onClick)
        Text(label, modifier = Modifier.padding(start = 8.dp))
    }
}

@Composable
private fun ToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onChange: (Boolean) -> Unit,
) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.weight(1f)) {
            Text(title, fontWeight = FontWeight.Medium)
            Text(
                subtitle, style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Switch(
            checked = checked, onCheckedChange = onChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = MaterialTheme.colorScheme.onPrimary,
                checkedTrackColor = MaterialTheme.colorScheme.primary,
            ),
        )
    }
}

@Composable
private fun StorageLine(title: String, value: String) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth().padding(vertical = 10.dp),
    ) {
        Text(title, modifier = Modifier.weight(1f))
        Text(value, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.55f))
}

@Composable
private fun ConfirmDialog(
    title: String,
    text: String,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { Text(text) },
        confirmButton = { TextButton(onClick = onConfirm) { Text("Yes, do it") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
