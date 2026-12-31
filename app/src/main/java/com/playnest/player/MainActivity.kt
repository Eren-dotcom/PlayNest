package com.playnest.player

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.lifecycle.lifecycleScope
import com.playnest.player.data.LocalMediaUri
import com.playnest.player.data.MediaItemEntity
import com.playnest.player.data.MediaLibraryRepository
import com.playnest.player.data.PlayNestDatabaseProvider
import com.playnest.player.player.PlayerConnection
import com.playnest.player.ui.PlayNestApp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    private lateinit var playerConnection: PlayerConnection
    private val localLibrary by lazy {
        MediaLibraryRepository(
            applicationContext,
            PlayNestDatabaseProvider.get(applicationContext).mediaDao(),
        )
    }
    private var localIntentVersion = 0L

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        playerConnection = PlayerConnection(this)
        setContent {
            PlayNestApp(connection = playerConnection)
        }
        handleLocalIntent(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleLocalIntent(intent)
    }

    override fun onDestroy() {
        if (::playerConnection.isInitialized) playerConnection.close()
        super.onDestroy()
    }

    private fun handleLocalIntent(intent: Intent?) {
        if (intent?.action != Intent.ACTION_VIEW) return
        // Invalidate any older import even when this intent is malformed or remote. Otherwise an
        // older coroutine can still start playback after a newer VIEW intent was delivered.
        val version = ++localIntentVersion
        val uri = intent.data ?: return
        // PlayNest deliberately accepts local content/file documents only. URLs are not a
        // streaming or download feature and are rejected here.
        if (!LocalMediaUri.isSupported(uri)) return
        // Only accept intents that actually carry a media type and, for
        // content URIs, a read grant (flag or ClipData). A bare VIEW intent
        // from another app must not push arbitrary URIs into the library.
        val type = intent.type
        if (type != null && !type.startsWith("video/") && !type.startsWith("audio/")) return
        if (uri.scheme == "content") {
            val hasGrantFlag =
                intent.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION != 0
            val clip = intent.clipData
            val inClipData = clip != null && (0 until clip.itemCount).any {
                clip.getItemAt(it).uri == uri
            }
            if (!hasGrantFlag && !inClipData) return
        }
        if (uri.scheme == "content") {
            runCatching {
                contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION,
                )
            }
        }
        val fallback = MediaItemEntity(
            id = uri.toString(),
            name = uri.lastPathSegment?.substringBeforeLast('.', uri.lastPathSegment.orEmpty())
                ?.takeIf { it.isNotBlank() } ?: "Local video",
            uri = uri.toString(),
            folderUri = "",
            relativePath = uri.lastPathSegment.orEmpty(),
            sizeBytes = 0L,
        )
        // Import metadata when possible, but never let a thumbnail/metadata failure block playback.
        lifecycleScope.launch {
            val item = try {
                localLibrary.importLocalVideo(uri, mimeType = intent.type)
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                fallback
            }
            if (version == localIntentVersion) playerConnection.play(item)
        }
    }
}
