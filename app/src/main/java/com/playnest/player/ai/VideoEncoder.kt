package com.playnest.player.ai

import android.graphics.Bitmap
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaMuxer
import java.io.File
import java.io.IOException
import java.nio.ByteBuffer

/** H.264 byte-buffer/Image encoder and video-only muxer for offline enhancement. */
internal class VideoEncoder(
    outputFile: File,
    private val width: Int,
    private val height: Int,
    frameRate: Int,
    private val isCancelled: () -> Boolean,
) {
    private var codec: MediaCodec? = null
    private var muxer: MediaMuxer? = null
    private var outputTrack = -1
    private var muxerStarted = false
    private var outputEnded = false
    private var finished = false
    private var closed = false
    private var lastPresentationUs = -1L
    private var writtenSamples = 0L
    private var selectedLayout: VideoFrameConverter.EncoderLayout? = null
    private var useImageInput = false
    private val pendingSamples = mutableListOf<PendingSample>()
    private val bufferInfo = MediaCodec.BufferInfo()

    companion object {
        // Normal encoders publish INFO_OUTPUT_FORMAT_CHANGED before samples. If a device does
        // not, fail explicitly instead of retaining an entire video in RAM while waiting.
        private const val MAX_PENDING_SAMPLES = 64
    }

    init {
        try {
            outputFile.parentFile?.mkdirs()
            if (outputFile.exists() && !outputFile.delete()) {
                throw IOException("Cannot replace temporary video output")
            }
            val selected = VideoFrameConverter.selectEncoderColorFormat()
            selectedLayout = selected.layout
            useImageInput = selected.value ==
                MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible
            val activeCodec = MediaCodec.createByCodecName(selected.codecName)
            codec = activeCodec
            val format = MediaFormat.createVideoFormat("video/avc", width, height).apply {
                setInteger(MediaFormat.KEY_COLOR_FORMAT, selected.value)
                setInteger(MediaFormat.KEY_BIT_RATE, bitRate(width, height, frameRate))
                setInteger(MediaFormat.KEY_FRAME_RATE, frameRate.coerceIn(1, 60))
                setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
            }
            activeCodec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            activeCodec.start()
            muxer = MediaMuxer(outputFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
        } catch (error: Throwable) {
            close()
            throw error
        }
    }

    fun writeFrame(data: ByteArray, presentationTimeUs: Long) {
        check(!finished) { "Cannot write after encoder finish" }
        checkCancelled()
        require(data.isNotEmpty()) { "Cannot encode an empty video frame" }
        val presentation = nextPresentationTime(presentationTimeUs)
        val activeCodec = codec ?: throw IOException("Video encoder is closed")
        while (true) {
            checkCancelled()
            val inputIndex = activeCodec.dequeueInputBuffer(10_000L)
            if (inputIndex >= 0) {
                val input = activeCodec.getInputBuffer(inputIndex)
                    ?: throw IOException("Encoder returned no input buffer")
                if (data.size > input.capacity()) {
                    throw IOException("Encoded frame is larger than the codec input buffer")
                }
                input.clear()
                input.put(data)
                activeCodec.queueInputBuffer(inputIndex, 0, data.size, presentation, 0)
                drain(0L)
                return
            }
            drain(10_000L)
        }
    }

    fun writeBitmap(bitmap: Bitmap, presentationTimeUs: Long) {
        if (bitmap.width != width || bitmap.height != height) {
            throw IOException(
                "Enhanced frame dimensions changed from ${width}x$height to ${bitmap.width}x${bitmap.height}",
            )
        }
        if (useImageInput) {
            writeImageBitmap(bitmap, presentationTimeUs)
            return
        }
        val layout = selectedLayout
            ?: throw IOException("Video encoder is not initialized")
        writeFrame(VideoFrameConverter.encode(bitmap, layout), presentationTimeUs)
    }

    private fun writeImageBitmap(bitmap: Bitmap, presentationTimeUs: Long) {
        check(!finished) { "Cannot write after encoder finish" }
        checkCancelled()
        val presentation = nextPresentationTime(presentationTimeUs)
        val activeCodec = codec ?: throw IOException("Video encoder is closed")
        while (true) {
            checkCancelled()
            val inputIndex = activeCodec.dequeueInputBuffer(10_000L)
            if (inputIndex >= 0) {
                val image = activeCodec.getInputImage(inputIndex)
                    ?: throw IOException("Encoder did not provide a flexible input image")
                var closeImage = true
                try {
                    VideoFrameConverter.encode(bitmap, image)
                    // The accessors invalidate one another. Finish using the Image before
                    // querying this slot's capacity, as in Android's encoder CTS example.
                    val inputBuffer = activeCodec.getInputBuffer(inputIndex)
                        ?: throw IOException("Encoder returned no input buffer capacity")
                    // On Android, replacing the tracked Image with a ByteBuffer closes the
                    // Image. MediaCodec releases that ByteBuffer when the slot is queued.
                    closeImage = false
                    val inputCapacity = inputBuffer.capacity()
                    if (inputCapacity <= 0) {
                        throw IOException("Encoder returned an invalid input capacity")
                    }
                    activeCodec.queueInputBuffer(
                        inputIndex, 0, inputCapacity, presentation, 0,
                    )
                } finally {
                    // Before the accessor transfer, this Image is still ours to clean up.
                    // Afterwards MediaCodec owns its tracked buffer and image lifecycle.
                    if (closeImage) runCatching { image.close() }
                }
                drain(0L)
                return
            }
            drain(10_000L)
        }
    }

    fun finish() {
        if (finished) return
        checkCancelled()
        val activeCodec = codec ?: throw IOException("Video encoder is closed")
        while (true) {
            checkCancelled()
            val inputIndex = activeCodec.dequeueInputBuffer(10_000L)
            if (inputIndex >= 0) {
                // The timestamp of an empty EOS buffer is ignored by MediaCodec. Avoid adding
                // one here so a maximum presentation timestamp cannot overflow.
                activeCodec.queueInputBuffer(
                    inputIndex, 0, 0, lastPresentationUs.coerceAtLeast(0L),
                    MediaCodec.BUFFER_FLAG_END_OF_STREAM,
                )
                break
            }
            drain(10_000L)
        }
        // Some encoders emit their last sample together with EOS without a separate format-change
        // event. The output format is available at this point, so start the muxer before draining.
        if (!muxerStarted && pendingSamples.isNotEmpty()) startMuxer(activeCodec)
        while (!outputEnded) {
            checkCancelled()
            drain(10_000L)
        }
        if (!muxerStarted && pendingSamples.isNotEmpty()) startMuxer(activeCodec)
        if (!muxerStarted || writtenSamples == 0L) {
            throw IOException("Encoder produced no video frames")
        }
        finished = true
    }

    private fun nextPresentationTime(presentationTimeUs: Long): Long {
        if (lastPresentationUs == Long.MAX_VALUE && presentationTimeUs <= lastPresentationUs) {
            throw IOException("Video presentation time exceeds the supported range")
        }
        val presentation = if (presentationTimeUs <= lastPresentationUs) {
            lastPresentationUs + 1L
        } else {
            presentationTimeUs.coerceAtLeast(0L)
        }
        lastPresentationUs = presentation
        return presentation
    }

    private fun drain(timeoutUs: Long) {
        val activeCodec = codec ?: return
        val activeMuxer = muxer ?: return
        while (true) {
            checkCancelled()
            val index = activeCodec.dequeueOutputBuffer(bufferInfo, timeoutUs)
            when {
                index >= 0 -> {
                    val sample: PendingSample?
                    try {
                        sample = if (bufferInfo.size > 0 &&
                            bufferInfo.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG == 0
                        ) {
                            copySample(activeCodec, index, bufferInfo)
                        } else {
                            null
                        }
                    } finally {
                        activeCodec.releaseOutputBuffer(index, false)
                    }
                    if (sample != null) {
                        if (muxerStarted) {
                            writeSample(activeMuxer, sample)
                        } else {
                            if (pendingSamples.size >= MAX_PENDING_SAMPLES) {
                                throw IOException("Encoder did not provide an output format in time")
                            }
                            pendingSamples += sample
                        }
                    }
                    if (bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) {
                        outputEnded = true
                        return
                    }
                }
                index == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                    if (muxerStarted) throw IOException("Encoder changed its output format")
                    startMuxer(activeCodec)
                }
                index == MediaCodec.INFO_OUTPUT_BUFFERS_CHANGED -> Unit
                index == MediaCodec.INFO_TRY_AGAIN_LATER -> return
                else -> return
            }
        }
    }

    private fun copySample(
        activeCodec: MediaCodec,
        index: Int,
        info: MediaCodec.BufferInfo,
    ): PendingSample {
        val output = activeCodec.getOutputBuffer(index)
            ?: throw IOException("Encoder returned no output buffer")
        if (info.offset < 0 || info.size < 0 ||
            info.offset.toLong() + info.size > output.capacity()
        ) {
            throw IOException("Invalid encoded video buffer bounds")
        }
        val bytes = ByteArray(info.size)
        output.duplicate().apply {
            position(0)
            limit(capacity())
            position(info.offset)
            limit(info.offset + info.size)
            get(bytes)
        }
        val sampleInfo = MediaCodec.BufferInfo().apply {
            set(
                0,
                info.size,
                info.presentationTimeUs,
                info.flags and MediaCodec.BUFFER_FLAG_SYNC_FRAME,
            )
        }
        return PendingSample(bytes, sampleInfo)
    }

    private fun startMuxer(activeCodec: MediaCodec) {
        if (muxerStarted) return
        val activeMuxer = muxer ?: throw IOException("Video muxer is closed")
        outputTrack = activeMuxer.addTrack(activeCodec.outputFormat)
        activeMuxer.start()
        muxerStarted = true
        pendingSamples.forEach { writeSample(activeMuxer, it) }
        pendingSamples.clear()
    }

    private fun writeSample(activeMuxer: MediaMuxer, sample: PendingSample) {
        val output = ByteBuffer.wrap(sample.bytes)
        activeMuxer.writeSampleData(outputTrack, output, sample.info)
        writtenSamples++
    }

    private fun checkCancelled() {
        if (isCancelled()) throw AiTaskCancelledException()
    }

    fun close() {
        if (closed) return
        closed = true
        runCatching { if (muxerStarted) muxer?.stop() }
        runCatching { muxer?.release() }
        runCatching { codec?.stop() }
        runCatching { codec?.release() }
        muxer = null
        codec = null
        pendingSamples.clear()
    }

    private fun bitRate(width: Int, height: Int, frameRate: Int): Int {
        val requested = width.toLong() * height.toLong() * frameRate.coerceIn(1, 60) * 10L / 100L
        return requested.coerceIn(1_000_000L, 16_000_000L).toInt()
    }

    private data class PendingSample(
        val bytes: ByteArray,
        val info: MediaCodec.BufferInfo,
    )
}
