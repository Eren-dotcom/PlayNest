package com.playnest.player.ai

import android.content.Context
import android.net.Uri
import androidx.documentfile.provider.DocumentFile
import com.playnest.player.data.LocalMediaUri
import java.io.File
import java.io.IOException
import java.util.UUID

data class WhisperModel(
    val root: File,
    val encoder: File,
    val decoder: File,
    val tokens: File,
    val language: String = "",
)

data class EnhancementModel(
    val file: File,
    /** Input and output tensor value ranges. The default contract is RGB float in 0..1. */
    val inputRange: AiValueRange = AiValueRange.ZERO_TO_ONE,
    val outputRange: AiValueRange = AiValueRange.ZERO_TO_ONE,
)

enum class AiValueRange {
    ZERO_TO_ONE,
    ZERO_TO_255,
    MINUS_ONE_TO_ONE,
}

data class AiModelStatus(
    val whisperReady: Boolean = false,
    val enhancementReady: Boolean = false,
)

/**
 * Owns only app-private model copies. Source documents remain owned by the user's SAF provider.
 */
class AiModelStore(context: Context) {
    private val appContext = context.applicationContext
    private val root = File(appContext.filesDir, "ai/models")
    private val whisperRoot = File(root, "whisper")
    private val enhancementRoot = File(root, "enhancement")

    private val maxImportedFiles = 256
    internal val maxImportedBytes = 2L * 1024L * 1024L * 1024L

    @Synchronized
    fun status(): AiModelStatus = AiModelStatus(
        whisperReady = findWhisper(whisperRoot) != null,
        enhancementReady = findEnhancement(enhancementRoot) != null,
    )

    @Synchronized
    fun whisperModel(language: String? = null): WhisperModel? {
        val model = findWhisper(whisperRoot) ?: return null
        val requested = language?.trim().orEmpty()
        return if (requested.isEmpty()) model else model.copy(language = requested)
    }

    @Synchronized
    fun enhancementModel(): EnhancementModel? = findEnhancement(enhancementRoot)

    @Synchronized
    fun importWhisperFolder(
        treeUri: Uri,
        isCancelled: () -> Boolean = { false },
    ): WhisperModel {
        if (!LocalMediaUri.isSupported(treeUri)) {
            throw IllegalArgumentException("Choose a local Whisper folder")
        }
        if (isCancelled()) throw AiTaskCancelledException()
        val source = DocumentFile.fromTreeUri(appContext, treeUri)
            ?: throw IOException("The selected model folder is not available")
        val staging = File(root, "whisper-import-${UUID.randomUUID()}")
        try {
            if (!staging.mkdirs() && !staging.isDirectory) throw IOException("Cannot create model directory")
            copyTree(source, staging, isCancelled)
            if (isCancelled()) throw AiTaskCancelledException()
            val imported = findWhisper(staging)
                ?: throw IOException(
                    "Choose a Whisper folder containing one encoder ONNX, one decoder ONNX, and one tokens.txt file",
                )
            replaceDirectory(whisperRoot, staging)
            return imported.copy(root = whisperRoot).let { model ->
                model.copy(
                    encoder = File(whisperRoot, relativeTo(staging, model.encoder)),
                    decoder = File(whisperRoot, relativeTo(staging, model.decoder)),
                    tokens = File(whisperRoot, relativeTo(staging, model.tokens)),
                )
            }
        } finally {
            if (staging.exists()) staging.deleteRecursively()
        }
    }

    /** Installs a fully validated download without disturbing the current model on failure. */
    @Synchronized
    internal fun installWhisperStaging(staging: File): WhisperModel {
        if (!staging.isDirectory || findWhisper(staging) == null) {
            throw IOException("The downloaded Whisper model is incomplete")
        }
        replaceDirectory(whisperRoot, staging)
        return whisperModel() ?: throw IOException("The downloaded Whisper model could not be installed")
    }

    @Synchronized
    fun importEnhancementModel(
        uri: Uri,
        isCancelled: () -> Boolean = { false },
    ): EnhancementModel {
        if (!LocalMediaUri.isSupported(uri)) {
            throw IllegalArgumentException("Choose a local ONNX model file")
        }
        if (isCancelled()) throw AiTaskCancelledException()
        val source = DocumentFile.fromSingleUri(appContext, uri)
            ?: throw IOException("The selected model is not available")
        val stagingRoot = File(root, "enhancement-import-${UUID.randomUUID()}")
        val staging = File(stagingRoot, "model.onnx")
        try {
            if (!stagingRoot.mkdirs() && !stagingRoot.isDirectory) {
                throw IOException("Cannot create model directory")
            }
            copyFile(source, staging, maxImportedBytes, isCancelled)
            if (isCancelled()) throw AiTaskCancelledException()
            if (staging.length() == 0L) throw IOException("The selected ONNX model is empty")
            replaceDirectory(enhancementRoot, stagingRoot)
            return EnhancementModel(File(enhancementRoot, "model.onnx"))
        } finally {
            if (stagingRoot.exists()) stagingRoot.deleteRecursively()
        }
    }

    private fun findWhisper(directory: File): WhisperModel? {
        if (!directory.isDirectory) return null
        val files = directory.walkTopDown().filter { it.isFile }
            .take(maxImportedFiles + 1).toList()
        if (files.size > maxImportedFiles) return null
        val encoders = files.filter { it.name.endsWith(".onnx", true) && it.name.contains("encoder", true) }
        val decoders = files.filter { it.name.endsWith(".onnx", true) && it.name.contains("decoder", true) }
        val tokens = files.filter { it.name.endsWith(".txt", true) && it.name.contains("token", true) }
        if (encoders.size != 1 || decoders.size != 1 || tokens.size != 1) return null
        val language = files.firstOrNull { it.name.equals("language.txt", true) }
            ?.let(::readLanguage).orEmpty()
        return WhisperModel(directory, encoders.single(), decoders.single(), tokens.single(), language)
    }

    private fun findEnhancement(directory: File): EnhancementModel? {
        if (!directory.isDirectory) return null
        val models = directory.walkTopDown().filter {
            it.isFile && it.name.endsWith(".onnx", true)
        }.take(maxImportedFiles + 1).toList()
        if (models.size != 1) return null
        return EnhancementModel(models.single())
    }

    private fun readLanguage(file: File): String {
        // Language metadata is tiny; never let a misleadingly named large file exhaust memory.
        if (!file.isFile || file.length() > 64L) return ""
        return runCatching {
            file.inputStream().buffered().use { input ->
                val bytes = ByteArray(64)
                val count = input.read(bytes)
                if (count <= 0) "" else String(bytes, 0, count, Charsets.UTF_8).trim().take(32)
            }
        }.getOrNull().orEmpty()
    }

    private fun copyTree(
        source: DocumentFile,
        destination: File,
        isCancelled: () -> Boolean,
    ) {
        var count = 0
        var totalBytes = 0L
        val pending = java.util.ArrayDeque<Pair<DocumentFile, File>>()
        val visited = mutableSetOf<String>()
        pending.addLast(source to destination)

        // Iterative traversal avoids stack overflow and cyclic SAF provider graphs.
        while (pending.isNotEmpty()) {
            if (isCancelled()) throw AiTaskCancelledException()
            val (folder, target) = pending.removeFirst()
            if (!visited.add(folder.uri.toString())) continue
            folder.listFiles().forEach { document ->
                if (isCancelled()) throw AiTaskCancelledException()
                val name = document.name ?: throw IOException("A model file has no name")
                requireSafeName(name)
                val output = File(target, name)
                when {
                    document.isDirectory -> {
                        if (!output.mkdirs() && !output.isDirectory) throw IOException("Cannot create $name")
                        pending.addLast(document to output)
                    }
                    document.isFile -> {
                        if (isCancelled()) throw AiTaskCancelledException()
                        count++
                        if (count > maxImportedFiles) throw IOException("Model folder contains too many files")
                        val remaining = maxImportedBytes - totalBytes
                        if (remaining <= 0L) throw IOException("Model folder is too large")
                        val copied = copyFile(document, output, remaining, isCancelled)
                        totalBytes += copied
                    }
                }
            }
        }
    }

    private fun copyFile(
        source: DocumentFile,
        destination: File,
        maximumBytes: Long = maxImportedBytes,
        isCancelled: () -> Boolean = { false },
    ): Long {
        require(maximumBytes >= 0L)
        if (isCancelled()) throw AiTaskCancelledException()
        val input = appContext.contentResolver.openInputStream(source.uri)
            ?: throw IOException("Cannot read ${source.name ?: "model"}")
        return input.use { stream ->
            destination.outputStream().use { output ->
                val buffer = ByteArray(64 * 1024)
                var total = 0L
                while (true) {
                    if (isCancelled()) throw AiTaskCancelledException()
                    val count = stream.read(buffer)
                    if (count < 0) break
                    if (count == 0) {
                        val single = stream.read()
                        if (single < 0) break
                        if (total + 1L > maximumBytes) {
                            throw IOException("Model file exceeds the import size limit")
                        }
                        output.write(single)
                        total++
                        continue
                    }
                    if (total + count.toLong() > maximumBytes) {
                        throw IOException("Model file exceeds the import size limit")
                    }
                    output.write(buffer, 0, count)
                    total += count
                }
                total
            }
        }
    }

    private fun replaceDirectory(destination: File, staging: File) {
        root.mkdirs()
        val backup = File(root, "${destination.name}-backup-${UUID.randomUUID()}")
        var oldModelMoved = false
        try {
            if (destination.exists()) {
                if (!destination.renameTo(backup)) {
                    throw IOException("Cannot replace the previous model")
                }
                oldModelMoved = true
            }
            if (!staging.renameTo(destination)) {
                throw IOException("Cannot install the imported model")
            }
            if (backup.exists()) backup.deleteRecursively()
        } catch (error: Throwable) {
            // A failed staging rename must not strand the only known-good model in a backup.
            if (oldModelMoved && !destination.exists() && backup.exists()) {
                runCatching { backup.renameTo(destination) }
            }
            throw error
        }
    }

    private fun relativeTo(parent: File, child: File): String =
        child.relativeTo(parent).path

    private fun requireSafeName(name: String) {
        if (name.isBlank() || name == "." || name == ".." || name.contains('/') || name.contains('\\')) {
            throw IOException("Unsafe model file name")
        }
    }
}
