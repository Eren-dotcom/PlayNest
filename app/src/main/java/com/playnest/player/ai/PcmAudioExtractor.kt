package com.playnest.player.ai

import android.content.Context
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import com.playnest.player.data.LocalMediaUri
import java.io.IOException
import java.nio.ByteOrder

class AiTaskCancelledException : IOException("AI task was cancelled")

/** Decodes a local audio track to bounded, streaming 16 kHz mono PCM. */
object PcmAudioExtractor {
    const val TARGET_SAMPLE_RATE = 16_000

    fun extract(
        context: Context,
        sourceUri: Uri,
        outputFile: java.io.File,
        isCancelled: () -> Boolean = { false },
        onPositionUs: (Long) -> Unit = {},
    ): Long {
        require(LocalMediaUri.isSupported(sourceUri)) {
            "Only well-formed local content and file URIs can be transcribed"
        }
        val extractor = MediaExtractor()
        var codec: MediaCodec? = null
        var writer: Pcm16Writer? = null
        var lastPositionUs = 0L
        outputFile.parentFile?.mkdirs()

        fun checkCancelled() {
            if (isCancelled()) throw AiTaskCancelledException()
        }

        try {
            extractor.setDataSource(context, sourceUri, null)
            val audioTrack = (0 until extractor.trackCount).firstOrNull { index ->
                extractor.getTrackFormat(index).getString(MediaFormat.KEY_MIME)
                    ?.startsWith("audio/") == true
            } ?: throw IOException("This video has no decodable audio track")
            extractor.selectTrack(audioTrack)
            val inputFormat = extractor.getTrackFormat(audioTrack)
            val mime = inputFormat.getString(MediaFormat.KEY_MIME)
                ?: throw IOException("The audio track has no MIME type")
            val decoder = MediaCodec.createDecoderByType(mime).also { codec = it }
            decoder.configure(inputFormat, null, null, 0)
            decoder.start()

            val resampler = Pcm16Resampler(TARGET_SAMPLE_RATE)
            writer = Pcm16Writer(outputFile.outputStream())
            val bufferInfo = MediaCodec.BufferInfo()
            var inputEnded = false
            var outputEnded = false

            while (!outputEnded) {
                checkCancelled()
                if (!inputEnded) {
                    val inputIndex = decoder.dequeueInputBuffer(10_000L)
                    if (inputIndex >= 0) {
                        val inputBuffer = decoder.getInputBuffer(inputIndex)
                            ?: throw IOException("Audio decoder returned no input buffer")
                        inputBuffer.clear()
                        val size = extractor.readSampleData(inputBuffer, 0)
                        if (size < 0) {
                            decoder.queueInputBuffer(
                                inputIndex, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM,
                            )
                            inputEnded = true
                        } else {
                            lastPositionUs = maxOf(lastPositionUs, extractor.sampleTime)
                            onPositionUs(lastPositionUs)
                            decoder.queueInputBuffer(
                                inputIndex, 0, size, extractor.sampleTime, 0,
                            )
                            extractor.advance()
                        }
                    }
                }

                val outputIndex = decoder.dequeueOutputBuffer(bufferInfo, 10_000L)
                when {
                    outputIndex >= 0 -> {
                        try {
                            if (bufferInfo.size > 0 &&
                                bufferInfo.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG == 0
                            ) {
                                val outputBuffer = decoder.getOutputBuffer(outputIndex)
                                    ?: throw IOException("Audio decoder returned no output buffer")
                                val bytes = outputBuffer.duplicate()
                                bytes.position(0)
                                bytes.limit(bytes.capacity())
                                val end = bufferInfo.offset.toLong() + bufferInfo.size.toLong()
                                if (bufferInfo.offset < 0 || bufferInfo.size <= 0 ||
                                    end > bytes.capacity()
                                ) {
                                    throw IOException("Invalid audio decoder buffer bounds")
                                }
                                bytes.position(bufferInfo.offset)
                                bytes.limit(end.toInt())
                                val outputFormat = decoder.outputFormat
                                val channels = if (outputFormat.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
                                    outputFormat.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                                } else {
                                    1
                                }
                                val rate = outputFormat.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                                val encoding = if (outputFormat.containsKey(MediaFormat.KEY_PCM_ENCODING)) {
                                    outputFormat.getInteger(MediaFormat.KEY_PCM_ENCODING)
                                } else {
                                    android.media.AudioFormat.ENCODING_PCM_16BIT
                                }
                                if (encoding != android.media.AudioFormat.ENCODING_PCM_16BIT) {
                                    throw IOException("Unsupported decoded audio encoding: $encoding")
                                }
                                val pcm = bytes.order(ByteOrder.nativeOrder()).asShortBuffer()
                                val samples = ShortArray(pcm.remaining())
                                pcm.get(samples)
                                val currentWriter = writer
                                    ?: throw IOException("Audio output is closed")
                                resampler.push(samples, channels, rate) { currentWriter.write(it) }
                            }
                        } finally {
                            decoder.releaseOutputBuffer(outputIndex, false)
                        }
                        if (bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) {
                            outputEnded = true
                        }
                    }
                    outputIndex == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        // The next output buffer uses decoder.outputFormat.
                    }
                    outputIndex == MediaCodec.INFO_OUTPUT_BUFFERS_CHANGED -> {
                        // getOutputBuffer() is used instead of the deprecated array API.
                    }
                    outputIndex == MediaCodec.INFO_TRY_AGAIN_LATER -> Unit
                    else -> Unit
                }
            }
            val activeWriter = writer ?: throw IOException("Audio output is closed")
            resampler.finish { activeWriter.write(it) }
            activeWriter.close()
            writer = null
            return lastPositionUs
        } catch (error: Throwable) {
            runCatching { writer?.close() }
            writer = null
            outputFile.delete()
            throw error
        } finally {
            runCatching { codec?.stop() }
            runCatching { codec?.release() }
            runCatching { writer?.close() }
            extractor.release()
        }
    }
}
