package com.playnest.player.data

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.OpenableColumns
import android.provider.MediaStore
import android.content.ContentUris
import android.os.Build
import androidx.documentfile.provider.DocumentFile
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID

@Entity(tableName = "media_items")
data class MediaItemEntity(
    @PrimaryKey val id: String,
    val name: String,
    val uri: String,
    val folderUri: String,
    val relativePath: String = "",
    val sizeBytes: Long,
    val durationMs: Long = 0L,
    val thumbnailPath: String? = null,
    val lastPositionMs: Long = 0L,
    val lastPlayedAt: Long = 0L,
    val playCount: Int = 0,
    val favorite: Boolean = false,
)

@Entity(tableName = "playlists")
data class PlaylistEntity(
    @PrimaryKey val id: String,
    val name: String,
    val createdAt: Long = System.currentTimeMillis(),
)

@Entity(tableName = "playlist_items", primaryKeys = ["playlistId", "mediaId"])
data class PlaylistItemEntity(
    val playlistId: String,
    val mediaId: String,
    val position: Int = 0,
    val addedAt: Long = System.currentTimeMillis(),
)

@Dao
interface PlaylistDao {
    @Query("SELECT * FROM playlists ORDER BY createdAt ASC")
    fun observePlaylists(): Flow<List<PlaylistEntity>>

    @Query("SELECT * FROM playlist_items ORDER BY playlistId ASC, position ASC, addedAt ASC")
    fun observeAllItems(): Flow<List<PlaylistItemEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertPlaylist(playlist: PlaylistEntity)

    @Query("UPDATE playlists SET name = :name WHERE id = :id")
    suspend fun renamePlaylist(id: String, name: String)

    @Query("DELETE FROM playlists WHERE id = :id")
    suspend fun deletePlaylist(id: String)

    @Query("DELETE FROM playlist_items WHERE playlistId = :playlistId")
    suspend fun deletePlaylistItems(playlistId: String)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertItem(item: PlaylistItemEntity)

    @Query("DELETE FROM playlist_items WHERE playlistId = :playlistId AND mediaId = :mediaId")
    suspend fun removeItem(playlistId: String, mediaId: String)

    @Query("DELETE FROM playlist_items WHERE mediaId = :mediaId")
    suspend fun removeMediaEverywhere(mediaId: String)

    @Query("SELECT COALESCE(MAX(position), -1) FROM playlist_items WHERE playlistId = :playlistId")
    suspend fun maxPosition(playlistId: String): Int
}

@Dao
interface MediaDao {
    @Query("SELECT * FROM media_items ORDER BY name COLLATE NOCASE ASC")
    fun observeAll(): Flow<List<MediaItemEntity>>

    @Query("SELECT * FROM media_items WHERE id = :id LIMIT 1")
    suspend fun findById(id: String): MediaItemEntity?

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insert(item: MediaItemEntity)

    @Query("UPDATE media_items SET lastPositionMs = :positionMs, lastPlayedAt = :playedAt WHERE id = :id")
    suspend fun updatePosition(id: String, positionMs: Long, playedAt: Long)

    @Query("UPDATE media_items SET lastPlayedAt = :playedAt, playCount = playCount + 1 WHERE id = :id")
    suspend fun markPlayed(id: String, playedAt: Long)

    @Query("UPDATE media_items SET name = :name WHERE id = :id")
    suspend fun rename(id: String, name: String)

    @Query("UPDATE media_items SET favorite = NOT favorite WHERE id = :id")
    suspend fun toggleFavorite(id: String)

    @Query("DELETE FROM media_items WHERE id = :id")
    suspend fun delete(id: String)

    @Query("UPDATE media_items SET lastPositionMs = 0, lastPlayedAt = 0, playCount = 0")
    suspend fun clearHistory()

    @Query("DELETE FROM media_items")
    suspend fun deleteAll()
}

@Database(entities = [MediaItemEntity::class, PlaylistEntity::class, PlaylistItemEntity::class], version = 3, exportSchema = false)
abstract class PlayNestDatabase : RoomDatabase() {
    abstract fun mediaDao(): MediaDao
    abstract fun playlistDao(): PlaylistDao
}

private val migration1To2 = object : Migration(1, 2) {
    override fun migrate(database: SupportSQLiteDatabase) {
        database.execSQL("ALTER TABLE media_items ADD COLUMN thumbnailPath TEXT")
    }
}

private val migration2To3 = object : Migration(2, 3) {
    override fun migrate(database: SupportSQLiteDatabase) {
        database.execSQL(
            "CREATE TABLE IF NOT EXISTS playlists (" +
                "id TEXT NOT NULL PRIMARY KEY, name TEXT NOT NULL, createdAt INTEGER NOT NULL)",
        )
        database.execSQL(
            "CREATE TABLE IF NOT EXISTS playlist_items (" +
                "playlistId TEXT NOT NULL, mediaId TEXT NOT NULL, " +
                "position INTEGER NOT NULL, addedAt INTEGER NOT NULL, " +
                "PRIMARY KEY(playlistId, mediaId))",
        )
    }
}

object PlayNestDatabaseProvider {
    @Volatile
    private var instance: PlayNestDatabase? = null

    fun get(context: Context): PlayNestDatabase = instance ?: synchronized(this) {
        instance ?: Room.databaseBuilder(
            context.applicationContext,
            PlayNestDatabase::class.java,
            "playnest.db",
        ).addMigrations(migration1To2, migration2To3).fallbackToDestructiveMigration().build().also { instance = it }
    }
}

class MediaLibraryRepository(
    private val context: Context,
    private val dao: MediaDao,
) {
    private val subtitleExtensions = listOf("srt", "vtt", "ass", "ssa")
    private val maxSubtitleBytes = 8 * 1024 * 1024

    /** Imports only videos below the user-selected SAF tree; it never copies or modifies media. */
    suspend fun importFolder(treeUri: Uri): Int = withContext(Dispatchers.IO) {
        if (!LocalMediaUri.isSupported(treeUri)) {
            throw IllegalArgumentException("Choose a local folder using the system document picker")
        }
        runCatching {
            context.contentResolver.takePersistableUriPermission(
                treeUri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION,
            )
        }
        val root = DocumentFile.fromTreeUri(context, treeUri)
            ?: throw IllegalArgumentException("The selected folder is not available")
        val imported = mutableListOf<MediaItemEntity>()
        val pending = java.util.ArrayDeque<Pair<DocumentFile, String>>()
        val visited = mutableSetOf<String>()
        pending.addLast(root to "")

        // Iterative traversal avoids stack overflow and protects against cyclic/broken providers.
        while (pending.isNotEmpty()) {
            coroutineContext.ensureActive()
            val (folder, relativeDirectory) = pending.removeFirst()
            if (!visited.add(folder.uri.toString())) continue
            folder.listFiles().forEach { file ->
                coroutineContext.ensureActive()
                val relativePath = if (relativeDirectory.isEmpty()) file.name.orEmpty()
                else "$relativeDirectory/${file.name.orEmpty()}"
                when {
                    file.isDirectory -> pending.addLast(file to relativePath)
                    file.isFile && file.name?.let { LocalVideoFormats.isVideo(it) } == true -> {
                        val uri = file.uri
                        imported += MediaItemEntity(
                            id = uri.toString(),
                            name = file.name?.substringBeforeLast('.')?.takeIf { it.isNotBlank() }
                                ?: file.name
                                ?: uri.lastPathSegment
                                ?: "Untitled video",
                            uri = uri.toString(),
                            folderUri = treeUri.toString(),
                            relativePath = relativePath,
                            sizeBytes = file.length(),
                            durationMs = readDuration(uri),
                            thumbnailPath = createThumbnail(uri),
                        )
                    }
                }
            }
        }

        imported.forEach { dao.insert(it) }
        imported.size
    }


    /**
     * Auto-scan: reads the system media store (videos + audio on internal storage,
     * SD card and USB volumes Android has indexed) and adds anything new.
     * Existing rows keep position/favorite (INSERT IGNORE). No files are copied.
     */
    data class ScanResult(val added: Int, val warning: String? = null)

    suspend fun scanDeviceMedia(): ScanResult = withContext(Dispatchers.IO) {
        var added = 0
        var successfulQueries = 0
        val failures = mutableListOf<String>()
        val collections = listOf(
            MediaStore.Video.Media.EXTERNAL_CONTENT_URI to true,
            MediaStore.Audio.Media.EXTERNAL_CONTENT_URI to false,
        )
        for ((collection, isVideoCollection) in collections) {
            val projection = mutableListOf(
                MediaStore.MediaColumns._ID,
                MediaStore.MediaColumns.DISPLAY_NAME,
                MediaStore.MediaColumns.SIZE,
            )
            if (Build.VERSION.SDK_INT >= 29) {
                projection += MediaStore.MediaColumns.DURATION
                projection += MediaStore.MediaColumns.RELATIVE_PATH
            }
            try {
                val cursor = context.contentResolver.query(
                    collection, projection.toTypedArray(), null, null,
                    MediaStore.MediaColumns.DATE_MODIFIED + " DESC",
                ) ?: throw IllegalStateException("MediaStore returned no cursor")
                successfulQueries++
                cursor.use { cursor ->
                    val idCol = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns._ID)
                    val nameCol = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.DISPLAY_NAME)
                    val sizeCol = cursor.getColumnIndex(MediaStore.MediaColumns.SIZE)
                    val durationCol = cursor.getColumnIndex(MediaStore.MediaColumns.DURATION)
                    val pathCol = cursor.getColumnIndex(MediaStore.MediaColumns.RELATIVE_PATH)
                    while (cursor.moveToNext()) {
                        coroutineContext.ensureActive()
                        val name = cursor.getString(nameCol)?.takeIf { it.isNotBlank() } ?: continue
                        if (!LocalVideoFormats.isMedia(name)) continue
                        val uri = ContentUris.withAppendedId(collection, cursor.getLong(idCol))
                        val before = dao.findById(uri.toString())
                        dao.insert(
                            MediaItemEntity(
                                id = uri.toString(),
                                name = name.substringBeforeLast('.', name).ifBlank { name },
                                uri = uri.toString(),
                                folderUri = "",
                                relativePath = if (pathCol >= 0) {
                                    (cursor.getString(pathCol) ?: "") + name
                                } else {
                                    name
                                },
                                sizeBytes = if (sizeCol >= 0) cursor.getLong(sizeCol) else 0L,
                                durationMs = if (durationCol >= 0) {
                                    cursor.getLong(durationCol).coerceAtLeast(0L)
                                } else {
                                    0L
                                },
                                // Same thumbnail generation as import (videos only).
                                thumbnailPath = if (isVideoCollection) {
                                    before?.thumbnailPath ?: createThumbnail(uri)
                                } else {
                                    null
                                },
                            ),
                        )
                        if (before == null) added++
                    }
                }
            } catch (error: kotlinx.coroutines.CancellationException) {
                throw error
            } catch (error: SecurityException) {
                failures += if (isVideoCollection) "videos" else "audio"
            } catch (error: Exception) {
                failures += (if (isVideoCollection) "videos" else "audio") +
                    " (${error.message ?: "query failed"})"
            }
        }
        if (successfulQueries == 0) {
            throw SecurityException(
                "Scan could not read your media library. Grant PlayNest media " +
                    "permission (or select videos) and retry.",
            )
        }
        ScanResult(
            added = added,
            warning = if (failures.isEmpty()) null else
                "Could not scan ${failures.joinToString(", ")} — check media permission.",
        )
    }

    /**
     * Imports one user-selected local video without copying it. A MIME type can identify a video
     * when a content provider does not include a useful filename or extension.
     */
    suspend fun importLocalVideo(
        uri: Uri,
        displayName: String? = null,
        mimeType: String? = null,
    ): MediaItemEntity = withContext(Dispatchers.IO) {
        if (!LocalMediaUri.isSupported(uri)) {
            throw IllegalArgumentException("Only well-formed local content or file videos can be imported")
        }
        if (uri.scheme == "content") {
            runCatching {
                context.contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION,
                )
            }
        }
        val resolvedName = displayName?.takeIf { it.isNotBlank() }
            ?: queryDisplayName(uri)?.takeIf { it.isNotBlank() }
            ?: uri.lastPathSegment?.takeIf { it.isNotBlank() }
            ?: "Local video"
        val resolvedType = mimeType ?: context.contentResolver.getType(uri)
        if (!LocalVideoFormats.isVideo(resolvedName) &&
            !LocalVideoFormats.isVideo(uri.toString()) &&
            (resolvedType?.startsWith("video/", ignoreCase = true) != true &&
                resolvedType?.startsWith("audio/", ignoreCase = true) != true)
        ) {
            throw IllegalArgumentException("Choose a video or audio file; this file type is not recognized")
        }
        val item = MediaItemEntity(
            id = uri.toString(),
            name = resolvedName.substringBeforeLast('.', resolvedName).takeIf { it.isNotBlank() }
                ?: resolvedName,
            uri = uri.toString(),
            // A single document has no folder tree for automatic sidecar discovery.
            folderUri = "",
            relativePath = resolvedName,
            sizeBytes = querySize(uri),
            durationMs = readDuration(uri),
            thumbnailPath = createThumbnail(uri),
        )
        dao.insert(item)
        // OnConflictStrategy.IGNORE preserves an existing row's position and favorite state.
        dao.findById(item.id) ?: item
    }

    /** Finds a sidecar next to the video first, then elsewhere in the selected library tree. */
    fun findSubtitle(item: MediaItemEntity): Uri? {
        if (item.folderUri.isBlank() || item.folderUri == item.uri) return null
        val folderUri = Uri.parse(item.folderUri)
        if (!LocalMediaUri.isSupported(folderUri)) return null
        val root = DocumentFile.fromTreeUri(context, folderUri) ?: return null
        val sourceFileName = item.relativePath.substringAfterLast('/').takeIf { it.isNotEmpty() }
        val baseName = sourceFileName?.let { fileName ->
            fileName.substringBeforeLast('.', fileName)
        } ?: item.name
        val relativeDirectory = item.relativePath.substringBeforeLast('/', "")
        var localFolder = root
        var folderPathValid = true
        relativeDirectory.split('/').filter { it.isNotEmpty() }.forEach { segment ->
            val next = localFolder.findFile(segment)
            if (next == null || !next.isDirectory) {
                folderPathValid = false
            } else {
                localFolder = next
            }
        }
        if (folderPathValid) {
            val localMatch = findSubtitleIn(localFolder, baseName)
            if (localMatch != null) return localMatch
        }
        if (localFolder.uri != root.uri || !folderPathValid) {
            val rootMatch = findSubtitleIn(root, baseName)
            if (rootMatch != null) return rootMatch
        }
        return findSubtitleRecursive(root, baseName)
    }

    fun readText(uri: Uri): String? {
        if (!LocalMediaUri.isSupported(uri)) return null
        val bytes = context.contentResolver.openInputStream(uri)?.use { input ->
            BoundedReader.readAtMost(input, maxSubtitleBytes)
        } ?: return null
        val charset = when {
            bytes.size >= 2 && bytes[0] == 0xFF.toByte() && bytes[1] == 0xFE.toByte() -> Charsets.UTF_16LE
            bytes.size >= 2 && bytes[0] == 0xFE.toByte() && bytes[1] == 0xFF.toByte() -> Charsets.UTF_16BE
            else -> Charsets.UTF_8
        }
        return String(bytes, charset).removePrefix("\uFEFF")
    }

    suspend fun updatePosition(item: MediaItemEntity, positionMs: Long) {
        val safePosition = positionMs.coerceAtLeast(0L)
        dao.updatePosition(item.id, safePosition, System.currentTimeMillis())
    }

    suspend fun markPlayed(item: MediaItemEntity) {
        dao.markPlayed(item.id, System.currentTimeMillis())
    }

    suspend fun toggleFavorite(item: MediaItemEntity) {
        dao.toggleFavorite(item.id)
    }

    /** Removes only the library row. The user's original video is never deleted. */
    suspend fun delete(item: MediaItemEntity) {
        dao.delete(item.id)
        item.thumbnailPath?.let { path ->
            runCatching { File(path).delete() }
        }
    }

    private fun findSubtitleIn(folder: DocumentFile, baseName: String): Uri? {
        val files = folder.listFiles()
        for (extension in subtitleExtensions) {
            val expected = "$baseName.$extension"
            for (file in files) {
                if (file.isFile && file.name?.equals(expected, ignoreCase = true) == true) return file.uri
            }
        }
        return null
    }

    private fun findSubtitleRecursive(root: DocumentFile, baseName: String): Uri? {
        val pending = java.util.ArrayDeque<DocumentFile>()
        val visited = mutableSetOf<String>()
        pending.addLast(root)
        while (pending.isNotEmpty()) {
            val folder = pending.removeFirst()
            if (!visited.add(folder.uri.toString())) continue
            val directMatch = findSubtitleIn(folder, baseName)
            if (directMatch != null) return directMatch
            folder.listFiles().forEach { file ->
                if (file.isDirectory) pending.addLast(file)
            }
        }
        return null
    }

    private fun queryDisplayName(uri: Uri): String? {
        if (uri.scheme != "content") return null
        return runCatching {
            context.contentResolver.query(
                uri,
                arrayOf(OpenableColumns.DISPLAY_NAME),
                null,
                null,
                null,
            )?.use { cursor ->
                val column = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (cursor.moveToFirst() && column >= 0) cursor.getString(column) else null
            }
        }.getOrNull()
    }

    private fun querySize(uri: Uri): Long {
        if (uri.scheme != "content") return runCatching { File(uri.path).length() }.getOrDefault(0L)
        return runCatching {
            context.contentResolver.query(
                uri,
                arrayOf(OpenableColumns.SIZE),
                null,
                null,
                null,
            )?.use { cursor ->
                val column = cursor.getColumnIndex(OpenableColumns.SIZE)
                if (cursor.moveToFirst() && column >= 0 && !cursor.isNull(column)) {
                    cursor.getLong(column).coerceAtLeast(0L)
                } else {
                    0L
                }
            } ?: 0L
        }.getOrDefault(0L)
    }

    private fun createThumbnail(uri: Uri): String? {
        val retriever = MediaMetadataRetriever()
        var frame: Bitmap? = null
        var scaled: Bitmap? = null
        return try {
            retriever.setDataSource(context, uri)
            frame = retriever.getFrameAtTime(0L)
            val source = frame ?: return null
            val targetWidth = 320
            val targetHeight = 180
            val scale = minOf(targetWidth.toFloat() / source.width, targetHeight.toFloat() / source.height)
            val width = (source.width * scale).toInt().coerceAtLeast(1)
            val height = (source.height * scale).toInt().coerceAtLeast(1)
            val scaledFrame = Bitmap.createScaledBitmap(source, width, height, true)
            scaled = scaledFrame
            val directory = File(context.filesDir, "thumbnails").apply { mkdirs() }
            val output = File(directory, "${UUID.nameUUIDFromBytes(uri.toString().toByteArray())}.jpg")
            val written = output.outputStream().use { stream ->
                scaledFrame.compress(Bitmap.CompressFormat.JPEG, 80, stream)
            }
            if (!written) {
                output.delete()
                return null
            }
            output.absolutePath
        } catch (_: Exception) {
            null
        } catch (_: OutOfMemoryError) {
            // A thumbnail is optional; never let a large decoded frame break library import.
            null
        } finally {
            if (scaled != null && scaled !== frame) scaled.recycle()
            frame?.recycle()
            runCatching { retriever.release() }
        }
    }

    private fun readDuration(uri: Uri): Long {
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(context, uri)
            retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                ?.toLongOrNull()?.coerceAtLeast(0L) ?: 0L
        } catch (_: Exception) {
            0L
        } finally {
            runCatching { retriever.release() }
        }
    }
}
