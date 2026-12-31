package com.playnest.player.ai

import kotlin.math.floor
import kotlin.math.roundToInt

/**
 * Converts decoded signed 16-bit PCM to mono floating-point samples at a fixed rate.
 *
 * The small ring buffer keeps interpolation state across MediaCodec output buffers. No audio
 * samples are retained after they are no longer needed by the resampler.
 */
class Pcm16Resampler(private val outputRate: Int = 16_000) {
    init {
        require(outputRate > 0) { "Output sample rate must be positive" }
    }

    private var inputRate: Int? = null
    private var inputChannels: Int? = null
    private var storage = FloatArray(8_192)
    private var head = 0
    private var size = 0
    private var frontIndex = 0L
    private var totalFrames = 0L
    private var nextPosition = 0.0
    private var finished = false

    fun push(samples: ShortArray, channels: Int, rate: Int, emit: (Float) -> Unit) {
        check(!finished) { "Cannot push PCM after finish()" }
        require(rate > 0) { "Input sample rate must be positive" }
        require(channels in 1..8) { "Unsupported PCM channel count: $channels" }
        require(samples.size % channels == 0) { "Incomplete PCM frame" }

        val currentRate = inputRate
        val currentChannels = inputChannels
        if ((currentRate != null && currentRate != rate) ||
            (currentChannels != null && currentChannels != channels)
        ) {
            throw IllegalArgumentException("Audio format changed during decoding")
        }
        if (currentRate == null) {
            inputRate = rate
            inputChannels = channels
            nextPosition = 0.0
            frontIndex = 0L
            totalFrames = 0L
        }

        val frameCount = samples.size / channels
        val newTotalFrames = try {
            Math.addExact(totalFrames, frameCount.toLong())
        } catch (_: ArithmeticException) {
            throw IllegalStateException("PCM frame count exceeds the supported range")
        }
        try {
            ensureCapacity(frameCount)
        } catch (_: ArithmeticException) {
            throw IllegalStateException("PCM buffer exceeds the supported size")
        }
        if (channels == 1) {
            samples.forEach { append(it.toFloat() / 32_768f) }
        } else {
            var offset = 0
            repeat(frameCount) {
                var sum = 0f
                repeat(channels) {
                    sum += samples[offset + it].toFloat() / 32_768f
                }
                append(sum / channels)
                offset += channels
            }
        }
        totalFrames = newTotalFrames
        drain(emit, finish = false)
    }

    fun finish(emit: (Float) -> Unit) {
        check(!finished) { "finish() called twice" }
        finished = true
        drain(emit, finish = true)
        clear()
    }

    private fun drain(emit: (Float) -> Unit, finish: Boolean) {
        val rate = inputRate ?: return
        val step = rate.toDouble() / outputRate.toDouble()
        while (nextPosition < totalFrames.toDouble() &&
            (finish || nextPosition + 1.0 < totalFrames.toDouble())
        ) {
            val relative = nextPosition - frontIndex.toDouble()
            val index = floor(relative).toInt()
            if (index < 0 || index >= size) break
            val nextIndex = if (finish) minOf(index + 1, size - 1) else index + 1
            if (nextIndex >= size) break
            val fraction = (relative - index).toFloat()
            val left = get(index)
            val right = get(nextIndex)
            emit(left + (right - left) * fraction)
            nextPosition += step
            discardBeforeInterpolationPoint()
        }
    }

    private fun discardBeforeInterpolationPoint() {
        val keepFrom = maxOf(0L, floor(nextPosition).toLong() - 1L)
        while (frontIndex < keepFrom && size > 0) {
            head = (head + 1) % storage.size
            size--
            frontIndex++
        }
    }

    private fun ensureCapacity(frameCount: Int) {
        val required = Math.addExact(size, frameCount)
        if (required <= storage.size) return
        var newSize = storage.size
        while (newSize < required) {
            newSize = Math.multiplyExact(newSize, 2)
        }
        val replacement = FloatArray(newSize)
        repeat(size) { replacement[it] = get(it) }
        storage = replacement
        head = 0
    }

    private fun append(value: Float) {
        storage[(head + size) % storage.size] = value
        size++
    }

    private fun get(index: Int): Float = storage[(head + index) % storage.size]

    private fun clear() {
        storage = FloatArray(8_192)
        head = 0
        size = 0
        frontIndex = 0L
        totalFrames = 0L
        nextPosition = 0.0
        inputRate = null
        inputChannels = null
    }
}

/** Writes resampled floats as little-endian signed 16-bit PCM. */
class Pcm16Writer(private val output: java.io.OutputStream) : java.io.Closeable {
    private val buffered = java.io.BufferedOutputStream(output, 64 * 1024)

    fun write(sample: Float) {
        val value = (sample.coerceIn(-1f, 1f) * 32_767f).roundToInt().toShort()
        val unsigned = value.toInt() and 0xFFFF
        buffered.write(unsigned and 0xFF)
        buffered.write((unsigned ushr 8) and 0xFF)
    }

    override fun close() = buffered.close()
}
