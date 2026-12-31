package com.playnest.player.ai

import android.content.Context
import android.graphics.Bitmap
import android.graphics.ImageFormat
import android.graphics.Matrix
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.Image
import android.media.MediaMetadataRetriever
import android.net.Uri
import com.playnest.player.data.LocalMediaUri
import java.io.File
import java.io.IOException

data class EnhancedVideoResult(val file: File)

/** Offline, non-destructive AI video enhancement and upscaling. */
class AiVideoEnhancer(private val context: Context) {
    fun enhance(
        sourceUri: Uri,
        model: EnhancementModel,
        outputFile: File,
        isCancelled: () -> Boolean = { false },
        onStage: (String) -> Unit = {},
        onProgress: (Float) -> Unit = {},
    ): EnhancedVideoResult {
        require(LocalMediaUri.isSupported(sourceUri)) {
            "Only well-formed local content and file URIs can be enhanced"
        }
        if (sourceUri.scheme == "file" &&
            sourceUri.path?.let { File(it).canonicalFile } == outputFile.canonicalFile
        ) {
            throw IOException("The enhanced output must be different from the source video")
        }
        require(model.file.isFile) { "The imported enhancement model is missing" }
        val work = File(context.filesDir, "ai/work").apply { mkdirs() }
        val nonce = System.nanoTime()
        val videoOnly = File(work, "enhanced-video-$nonce.mp4")
        val muxed = File(work, "enhanced-muxed-$nonce.mp4")
        outputFile.parentFile?.mkdirs()
        var resolver: OnnxSuperResolver? = null
        try {
            onStage("Loading the local enhancement model…")
            onProgress(0.02f)
            val activeResolver = OnnxSuperResolver(model)
            resolver = activeResolver
            onStage("Enhancing video frames offline…")
            transcodeVideo(sourceUri, videoOnly, activeResolver, isCancelled, onProgress)
            if (isCancelled()) throw AiTaskCancelledException()
            onStage("Adding the original audio…")
            SampleMuxer.mux(context, sourceUri, videoOnly, muxed, isCancelled)
            replaceFile(muxed, outputFile, isCancelled)
            onProgress(1f)
            onStage("Enhanced copy ready")
            return EnhancedVideoResult(outputFile)
        } catch (error: Throwable) {
            runCatching { videoOnly.delete() }
            runCatching { muxed.delete() }
            throw error
        } finally {
            runCatching { resolver?.close() }
            runCatching { videoOnly.delete() }
            runCatching { muxed.delete() }
        }
    }

    private fun transcodeVideo(
        sourceUri: Uri,
        outputFile: File,
        resolver: OnnxSuperResolver,
        isCancelled: () -> Boolean,
        onProgress: (Float) -> Unit,
    ) {
        val extractor = MediaExtractor()
        var decoder: MediaCodec? = null
        var encoder: VideoEncoder? = null
        try {
            extractor.setDataSource(context, sourceUri, null)
            val videoTrack = (0 until extractor.trackCount).firstOrNull { index ->
                extractor.getTrackFormat(index).getString(MediaFormat.KEY_MIME)
                    ?.startsWith("video/") == true
            } ?: throw IOException("This file has no decodable video track")
            extractor.selectTrack(videoTrack)
            val inputFormat = extractor.getTrackFormat(videoTrack)
            val mime = inputFormat.getString(MediaFormat.KEY_MIME)
                ?: throw IOException("The video track has no MIME type")
            val metadata = readMetadata(sourceUri)
            val decoderInstance = MediaCodec.createDecoderByType(mime)
            decoder = decoderInstance
            decoderInstance.configure(inputFormat, null, null, 0)
            decoderInstance.start()
            val frameRate = if (inputFormat.containsKey(MediaFormat.KEY_FRAME_RATE)) {
                inputFormat.getInteger(MediaFormat.KEY_FRAME_RATE).coerceIn(1, 60)
            } else {
                30
            }
            val bufferInfo = MediaCodec.BufferInfo()
            var inputEnded = false
            var decoderEnded = false
            var frameCount = 0L

            while (!decoderEnded) {
                if (isCancelled()) throw AiTaskCancelledException()
                if (!inputEnded) {
                    val inputIndex = decoderInstance.dequeueInputBuffer(10_000L)
                    if (inputIndex >= 0) {
                        val input = decoderInstance.getInputBuffer(inputIndex)
                            ?: throw IOException("Video decoder returned no input buffer")
                        input.clear()
                        val size = extractor.readSampleData(input, 0)
                        if (size < 0) {
                            decoderInstance.queueInputBuffer(
                                inputIndex, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM,
                            )
                            inputEnded = true
                        } else {
                            val presentation = extractor.sampleTime
                            val flags = if (extractor.sampleFlags and MediaExtractor.SAMPLE_FLAG_SYNC != 0) {
                                MediaCodec.BUFFER_FLAG_SYNC_FRAME
                            } else {
                                0
                            }
                            decoderInstance.queueInputBuffer(inputIndex, 0, size, presentation, flags)
                            extractor.advance()
                        }
                    }
                }

                val outputIndex = decoderInstance.dequeueOutputBuffer(bufferInfo, 10_000L)
                when {
                    outputIndex >= 0 -> {
                        try {
                            if (bufferInfo.size > 0 &&
                                bufferInfo.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG == 0
                            ) {
                                val frame = decodeFrame(decoderInstance, outputIndex, bufferInfo)
                                processFrame(
                                    frame = frame,
                                    presentationTimeUs = bufferInfo.presentationTimeUs,
                                    rotation = metadata.first,
                                    frameRate = frameRate,
                                    outputFile = outputFile,
                                    resolver = resolver,
                                    encoder = encoder,
                                    isCancelled = isCancelled,
                                    onEncoded = { created -> encoder = created },
                                    onProgress = {
                                        if (metadata.second > 0L) {
                                            val fraction = (bufferInfo.presentationTimeUs.toDouble() /
                                                metadata.second).coerceIn(0.0, 0.98)
                                            onProgress(0.05f + 0.85f * fraction.toFloat())
                                        }
                                    },
                                )
                                frameCount++
                            }
                        } finally {
                            decoderInstance.releaseOutputBuffer(outputIndex, false)
                        }
                        if (bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) {
                            decoderEnded = true
                        }
                    }
                    outputIndex == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> Unit
                    outputIndex == MediaCodec.INFO_OUTPUT_BUFFERS_CHANGED -> Unit
                    outputIndex == MediaCodec.INFO_TRY_AGAIN_LATER -> Unit
                    else -> Unit
                }
            }
            if (frameCount == 0L) throw IOException("No video frames could be decoded")
            encoder?.finish()
            if (encoder == null) throw IOException("No enhanced frames were encoded")
            onProgress(0.90f)
        } finally {
            runCatching { decoder?.stop() }
            runCatching { decoder?.release() }
            runCatching { encoder?.close() }
            extractor.release()
        }
    }

    private fun decodeFrame(
        decoder: MediaCodec,
        outputIndex: Int,
        info: MediaCodec.BufferInfo,
    ): Bitmap {
        val format = decoder.outputFormat
        val colorFormat = if (format.containsKey(MediaFormat.KEY_COLOR_FORMAT)) {
            format.getInteger(MediaFormat.KEY_COLOR_FORMAT)
        } else {
            0
        }
        val flexible = colorFormat == MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible
        if (flexible || colorFormat == 0) {
            val decoded = decodeImage(decoder.getOutputImage(outputIndex), format)
            if (decoded != null) return decoded
            if (flexible) {
                throw IOException("Flexible video decoder output did not provide a YUV image")
            }
            // Some codecs omit KEY_COLOR_FORMAT but still expose a byte buffer. The image
            // accessor has invalidated any prior image, so it is safe to try that fallback.
        }
        val output = decoder.getOutputBuffer(outputIndex)
        if (output != null) return VideoFrameConverter.decodeToBitmap(output, info, format)
        val decoded = decodeImage(decoder.getOutputImage(outputIndex), format)
        if (decoded != null) return decoded
        throw IOException("Video decoder returned no output buffer or YUV image")
    }

    private fun decodeImage(image: Image?, format: MediaFormat): Bitmap? {
        if (image == null) return null
        return try {
            if (image.format == ImageFormat.YUV_420_888) {
                VideoFrameConverter.decodeToBitmap(image, format)
            } else {
                null
            }
        } finally {
            // MediaCodec images are limited shared resources, including on conversion failure.
            runCatching { image.close() }
        }
    }

    private fun processFrame(
        frame: Bitmap,
        presentationTimeUs: Long,
        rotation: Int,
        frameRate: Int,
        outputFile: File,
        resolver: OnnxSuperResolver,
        encoder: VideoEncoder?,
        isCancelled: () -> Boolean,
        onEncoded: (VideoEncoder) -> Unit,
        onProgress: () -> Unit,
    ) {
        var rotated: Bitmap? = null
        var enhanced: Bitmap? = null
        var normalized: Bitmap? = null
        try {
            val rotatedFrame = rotate(frame, rotation)
            rotated = rotatedFrame
            val enhancedFrame = resolver.upscale(rotatedFrame, isCancelled)
            enhanced = enhancedFrame
            val normalizedFrame = evenSized(enhancedFrame)
            normalized = normalizedFrame
            val activeEncoder = encoder ?: VideoEncoder(
                outputFile,
                normalizedFrame.width,
                normalizedFrame.height,
                frameRate,
                isCancelled,
            ).also { onEncoded(it) }
            activeEncoder.writeBitmap(normalizedFrame, presentationTimeUs)
            onProgress()
        } finally {
            normalized?.let { bitmap ->
                if (bitmap !== enhanced && bitmap !== rotated && bitmap !== frame) bitmap.recycle()
            }
            enhanced?.let { bitmap ->
                if (bitmap !== rotated && bitmap !== frame) bitmap.recycle()
            }
            rotated?.let { bitmap -> if (bitmap !== frame) bitmap.recycle() }
            frame.recycle()
        }
    }

    private fun rotate(source: Bitmap, degrees: Int): Bitmap {
        val normalized = ((degrees % 360) + 360) % 360
        if (normalized == 0) return source
        if (normalized !in setOf(90, 180, 270)) return source
        val matrix = Matrix().apply { postRotate(normalized.toFloat()) }
        return Bitmap.createBitmap(source, 0, 0, source.width, source.height, matrix, true)
    }

    private fun evenSized(source: Bitmap): Bitmap {
        val width = source.width - source.width % 2
        val height = source.height - source.height % 2
        if (width < 2 || height < 2) throw IOException("Enhanced frame is too small to encode")
        if (width == source.width && height == source.height) return source
        return Bitmap.createBitmap(source, 0, 0, width, height)
    }

    private fun readMetadata(uri: Uri): Pair<Int, Long> {
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(context, uri)
            val rotation = retriever.extractMetadata(
                MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION,
            )?.toIntOrNull() ?: 0
            val durationMs = retriever.extractMetadata(
                MediaMetadataRetriever.METADATA_KEY_DURATION,
            )?.toLongOrNull()
            val durationUs = durationMs?.let { value ->
                try {
                    Math.multiplyExact(value, 1_000L).coerceAtLeast(0L)
                } catch (_: ArithmeticException) {
                    0L
                }
            } ?: 0L
            rotation to durationUs
        } catch (_: Exception) {
            0 to 0L
        } finally {
            runCatching { retriever.release() }
        }
    }

    private fun replaceFile(
        source: File,
        destination: File,
        isCancelled: () -> Boolean,
    ) {
        if (source.canonicalFile == destination.canonicalFile) {
            throw IOException("Cannot replace a file with itself")
        }
        if (isCancelled()) throw AiTaskCancelledException()
        if (destination.exists() && !destination.delete()) {
            throw IOException("Cannot replace the previous enhanced video")
        }
        if (!source.renameTo(destination)) {
            try {
                source.inputStream().use { input ->
                    destination.outputStream().use { output ->
                        val buffer = ByteArray(64 * 1024)
                        while (true) {
                            if (isCancelled()) throw AiTaskCancelledException()
                            val count = input.read(buffer)
                            if (count < 0) break
                            if (count > 0) output.write(buffer, 0, count)
                        }
                    }
                }
            } catch (error: Throwable) {
                runCatching { destination.delete() }
                throw error
            }
            source.delete()
        }
    }
}
