package com.playnest.player.ai

import android.content.Context
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream
import org.apache.commons.compress.compressors.bzip2.BZip2CompressorInputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URI
import java.security.MessageDigest
import java.util.UUID

/** Downloads and installs pinned official Whisper archives without replacing a good model on failure. */
class WhisperModelDownloader(context: Context) {
    private val appContext = context.applicationContext
    private val modelStore = AiModelStore(appContext)

    fun download(
        modelId: String,
        isCancelled: () -> Boolean = { false },
        onStage: (String) -> Unit = {},
        onProgress: (Float) -> Unit = {},
        precision: WhisperModelPrecision = WhisperModelPrecision.INT8,
    ): WhisperModel {
        val option = WhisperModelCatalog.find(modelId)
            ?: throw IllegalArgumentException("Unknown Whisper model: $modelId")
        if (precision == WhisperModelPrecision.FP32 && !option.supportsFp32) {
            throw IOException("FP32 for this model exceeds the 2 GiB limit; choose INT8")
        }
        val work = File(appContext.filesDir, "ai/downloads/${UUID.randomUUID()}")
        if (!work.mkdirs() && !work.isDirectory) {
            throw IOException("Cannot create app-private model download storage")
        }
        val archive = File(work, "model.tar.bz2")
        val extracted = File(work, "model")
        try {
            ensureDownloadStorage(option)
            onStage("Downloading ${option.modelName} · ${option.languageLabel} · ${precision.label}…")
            downloadArchive(option, archive, isCancelled, onProgress)

            onStage("Verifying and extracting model…")
            onProgress(0.85f)
            extractArchive(option, archive, extracted, precision, isCancelled)
            if (archive.exists() && !archive.delete()) {
                throw IOException("Cannot remove the temporary model archive")
            }
            option.defaultLanguage?.let { language ->
                File(extracted, "language.txt").writeText("$language\n", Charsets.UTF_8)
            }

            onStage("Installing Whisper model…")
            onProgress(0.95f)
            val installed = modelStore.installWhisperStaging(extracted)
            onProgress(1f)
            return installed
        } finally {
            work.deleteRecursively()
        }
    }

    private fun ensureDownloadStorage(option: WhisperModelOption) {
        // This is only the minimum: extraction needs additional space while the archive exists.
        if (appContext.filesDir.usableSpace < option.archiveSizeBytes) {
            throw IOException("Not enough free storage for this download; extraction needs additional space")
        }
    }

    private fun downloadArchive(
        option: WhisperModelOption,
        archive: File,
        isCancelled: () -> Boolean,
        onProgress: (Float) -> Unit,
    ) {
        val connection = openHttps(option.url)
        try {
            val announcedSize = connection.contentLengthLong
            if (announcedSize >= 0L && announcedSize != option.archiveSizeBytes) {
                throw IOException("The model server returned an unexpected archive size")
            }
            val digest = MessageDigest.getInstance("SHA-256")
            var total = 0L
            var lastPercent = -1
            FileOutputStream(archive).buffered().use { output ->
                connection.inputStream.buffered().use { input ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        checkCancelled(isCancelled)
                        var count = input.read(buffer)
                        if (count < 0) break
                        if (count == 0) {
                            val single = input.read()
                            if (single < 0) break
                            buffer[0] = single.toByte()
                            count = 1
                        }
                        if (count.toLong() > option.archiveSizeBytes - total) {
                            throw IOException("Downloaded archive exceeds the expected size")
                        }
                        digest.update(buffer, 0, count)
                        output.write(buffer, 0, count)
                        total += count
                        val percent = ((total.toDouble() / option.archiveSizeBytes) * 100.0).toInt()
                        if (percent != lastPercent) {
                            lastPercent = percent
                            onProgress((percent / 100f) * 0.80f)
                        }
                    }
                }
            }
            if (total != option.archiveSizeBytes) {
                throw IOException("Downloaded archive is incomplete; no model was installed")
            }
            val actualHash = digest.digest().joinToString("") { "%02x".format(it) }
            if (actualHash != option.sha256) {
                throw IOException("Downloaded archive failed SHA-256 verification; no model was installed")
            }
        } finally {
            connection.disconnect()
        }
    }

    private fun extractArchive(
        option: WhisperModelOption,
        archive: File,
        destination: File,
        precision: WhisperModelPrecision,
        isCancelled: () -> Boolean,
    ) {
        if (!destination.mkdirs() && !destination.isDirectory) {
            throw IOException("Cannot create model extraction storage")
        }
        val selected = mutableSetOf<WhisperFileKind>()
        var totalBytes = 0L
        FileInputStream(archive).buffered().use { fileInput ->
            BZip2CompressorInputStream(fileInput).use { bzipInput ->
                TarArchiveInputStream(bzipInput).use { tarInput ->
                    while (true) {
                        checkCancelled(isCancelled)
                        val entry = tarInput.getNextEntry() ?: break
                        val kind = whisperFileKind(entry.name, option, precision) ?: continue
                        if (!entry.isFile) {
                            throw IOException("The model archive contains a non-regular required file")
                        }
                        if (!selected.add(kind)) {
                            throw IOException("The model archive contains duplicate required files")
                        }
                        val expectedSize = entry.size
                        if (expectedSize <= 0L) {
                            throw IOException("The model archive contains an empty required file")
                        }
                        val remaining = modelStore.maxImportedBytes - totalBytes
                        if (expectedSize > remaining) {
                            throw IOException("Extracted model exceeds the 2 GiB storage limit")
                        }
                        ensureEntryStorage(destination, expectedSize)
                        val output = File(destination, whisperOutputName(kind, precision))
                        val written = copyEntry(
                            input = tarInput,
                            output = output,
                            maximumBytes = remaining,
                            isCancelled = isCancelled,
                        )
                        if (written != expectedSize) {
                            throw IOException("The model archive contains a truncated required file")
                        }
                        totalBytes += written
                    }
                }
            }
        }
        val missing = WhisperFileKind.values().filter { it !in selected }
        if (missing.isNotEmpty()) {
            throw IOException("The model archive is missing ${missing.joinToString { it.name.lowercase() }}")
        }
        WhisperFileKind.values().forEach { kind ->
            val file = File(destination, whisperOutputName(kind, precision))
            if (!file.isFile || file.length() == 0L) {
                throw IOException("The downloaded Whisper model is incomplete")
            }
        }
    }

    private fun ensureEntryStorage(destination: File, requiredBytes: Long) {
        if (destination.usableSpace < requiredBytes) {
            throw IOException("Not enough free storage to extract the model; no model was installed")
        }
    }

    private fun copyEntry(
        input: InputStream,
        output: File,
        maximumBytes: Long,
        isCancelled: () -> Boolean,
    ): Long {
        var total = 0L
        output.outputStream().buffered().use { stream ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                checkCancelled(isCancelled)
                var count = input.read(buffer)
                if (count < 0) break
                if (count == 0) {
                    val single = input.read()
                    if (single < 0) break
                    buffer[0] = single.toByte()
                    count = 1
                }
                if (count.toLong() > maximumBytes - total) {
                    throw IOException("Extracted model exceeds the 2 GiB storage limit")
                }
                stream.write(buffer, 0, count)
                total += count
            }
        }
        return total
    }

    private fun checkCancelled(isCancelled: () -> Boolean) {
        if (isCancelled()) throw AiTaskCancelledException()
    }

    private fun openHttps(initialUrl: String, redirectCount: Int = 0): HttpURLConnection {
        if (redirectCount > MAX_REDIRECTS) {
            throw IOException("The model server returned too many redirects")
        }
        val uri = URI(initialUrl)
        if (uri.scheme != "https" || uri.host !in allowedHosts) {
            throw IOException("Unsafe model download URL")
        }
        val connection = uri.toURL().openConnection() as HttpURLConnection
        try {
            connection.connectTimeout = 30_000
            connection.readTimeout = 60_000
            connection.instanceFollowRedirects = false
            connection.useCaches = false
            connection.requestMethod = "GET"
            connection.setRequestProperty("Accept", "application/octet-stream")
            connection.setRequestProperty("User-Agent", "PlayNest/1.0")
            val response = connection.responseCode
            if (response in 300..399) {
                val location = connection.getHeaderField("Location")
                    ?: throw IOException("The model server returned an invalid redirect")
                connection.disconnect()
                return openHttps(uri.resolve(location).toString(), redirectCount + 1)
            }
            if (response != HttpURLConnection.HTTP_OK) {
                throw IOException("Model server returned HTTP $response; no model was installed")
            }
            return connection
        } catch (error: Exception) {
            connection.disconnect()
            throw error
        }
    }

    companion object {
        private const val MAX_REDIRECTS = 5
        private val allowedHosts = setOf(
            "github.com",
            "release-assets.githubusercontent.com",
            "objects.githubusercontent.com",
        )
    }
}
