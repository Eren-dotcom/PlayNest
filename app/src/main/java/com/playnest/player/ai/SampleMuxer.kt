package com.playnest.player.ai

import android.content.Context
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import android.net.Uri
import java.io.File
import java.io.IOException
import java.nio.ByteBuffer

/** Interleaves an enhanced video-only file with the original compressed audio samples. */
internal object SampleMuxer {
    private const val MAX_SAMPLE_BYTES = 64 * 1024 * 1024

    fun mux(
        context: Context,
        sourceUri: Uri,
        videoOnly: File,
        output: File,
        isCancelled: () -> Boolean,
    ) {
        if (videoOnly.canonicalFile == output.canonicalFile) {
            throw IOException("The mux output must be different from the video-only file")
        }
        val source = MediaExtractor()
        val enhanced = MediaExtractor()
        var muxer: MediaMuxer? = null
        try {
            source.setDataSource(context, sourceUri, null)
            enhanced.setDataSource(videoOnly.absolutePath)
            val audioTrack = (0 until source.trackCount).firstOrNull { index ->
                source.getTrackFormat(index).getString(MediaFormat.KEY_MIME)
                    ?.startsWith("audio/") == true
            }
            if (audioTrack == null) {
                copyFile(videoOnly, output, isCancelled)
                return
            }
            if (enhanced.trackCount == 0) throw IOException("Enhanced video has no track")
            val enhancedVideoTrack = (0 until enhanced.trackCount).firstOrNull { index ->
                enhanced.getTrackFormat(index).getString(MediaFormat.KEY_MIME)
                    ?.startsWith("video/") == true
            } ?: throw IOException("Enhanced file has no video track")
            source.selectTrack(audioTrack)
            enhanced.selectTrack(enhancedVideoTrack)
            val audioFormat = source.getTrackFormat(audioTrack)
            val videoFormat = enhanced.getTrackFormat(enhancedVideoTrack)
            output.parentFile?.mkdirs()
            if (output.exists() && !output.delete()) throw IOException("Cannot replace mux output")
            val activeMuxer = MediaMuxer(output.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            muxer = activeMuxer
            val outputVideoTrack = activeMuxer.addTrack(videoFormat)
            val outputAudioTrack = activeMuxer.addTrack(audioFormat)
            activeMuxer.start()
            val videoCopier = SampleCopier(enhanced)
            val audioCopier = SampleCopier(source)
            while (videoCopier.hasSample || audioCopier.hasSample) {
                if (isCancelled()) throw AiTaskCancelledException()
                val writeAudio = audioCopier.hasSample &&
                    (!videoCopier.hasSample || audioCopier.presentationTimeUs <= videoCopier.presentationTimeUs)
                if (writeAudio) {
                    audioCopier.writeNext(activeMuxer, outputAudioTrack)
                } else {
                    videoCopier.writeNext(activeMuxer, outputVideoTrack)
                }
            }
            activeMuxer.stop()
            activeMuxer.release()
            muxer = null
        } finally {
            runCatching { muxer?.stop() }
            runCatching { muxer?.release() }
            source.release()
            enhanced.release()
        }
    }

    private fun copyFile(
        source: File,
        destination: File,
        isCancelled: () -> Boolean,
    ) {
        if (source.canonicalFile == destination.canonicalFile) {
            throw IOException("Cannot copy a file onto itself")
        }
        destination.parentFile?.mkdirs()
        if (destination.exists() && !destination.delete()) throw IOException("Cannot replace output")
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
    }

    private class SampleCopier(
        private val extractor: MediaExtractor,
    ) {
        private var buffer: ByteBuffer? = null

        val hasSample: Boolean get() = extractor.sampleTime >= 0L
        val presentationTimeUs: Long get() = extractor.sampleTime

        fun writeNext(muxer: MediaMuxer, outputTrack: Int) {
            if (!hasSample) return
            val sampleSize = extractor.sampleSize
            if (sampleSize <= 0) {
                extractor.advance()
                return
            }
            if (sampleSize > MAX_SAMPLE_BYTES) {
                throw IOException("A compressed media sample exceeds the safety limit")
            }
            val current = buffer
            if (current == null || current.capacity() < sampleSize) {
                buffer = ByteBuffer.allocate(sampleSize.toInt().coerceAtLeast(64 * 1024))
            }
            val target = buffer ?: throw IOException("Cannot allocate sample buffer")
            // readSampleData writes at the supplied offset but does not reset a previous limit.
            target.clear()
            val read = extractor.readSampleData(target, 0)
            if (read < 0) {
                extractor.advance()
                return
            }
            if (read > target.capacity()) throw IOException("Invalid compressed sample bounds")
            val presentation = extractor.sampleTime
            val sampleFlags = extractor.sampleFlags
            if (sampleFlags and MediaExtractor.SAMPLE_FLAG_ENCRYPTED != 0) {
                throw IOException("Encrypted media samples are not supported")
            }
            val flags = if (sampleFlags and MediaExtractor.SAMPLE_FLAG_SYNC != 0) {
                MediaCodec.BUFFER_FLAG_SYNC_FRAME
            } else {
                0
            }
            target.position(0)
            target.limit(read)
            val info = MediaCodec.BufferInfo().apply {
                set(0, read, presentation, flags)
            }
            muxer.writeSampleData(outputTrack, target, info)
            extractor.advance()
        }
    }
}
