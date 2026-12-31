@file:OptIn(androidx.media3.common.util.UnstableApi::class)

package com.playnest.player.player

import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Real A/V sync delay for PCM audio.
 * Positive delay: audio is held back (plays later than video).
 * Negative delay: the first samples after a flush are dropped (audio plays earlier).
 */
class AudioDelayProcessor : AudioProcessor {
    @Volatile var delayMs: Long = 0L

    private var sampleRate = 0
    private var channelCount = 0
    private var encoding = C.ENCODING_PCM_16BIT
    private var inputEnded = false
    private var skipBytes = 0L
    private val pending = ArrayDeque<Byte>()
    private var output: ByteBuffer = EMPTY

    override fun configure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat {
        sampleRate = inputAudioFormat.sampleRate
        channelCount = inputAudioFormat.channelCount
        encoding = inputAudioFormat.encoding
        flush()
        return inputAudioFormat
    }

    override fun isActive(): Boolean = encoding == C.ENCODING_PCM_16BIT && delayMs != 0L

    override fun queueInput(inputBuffer: ByteBuffer) {
        if (!isActive()) {
            output = inputBuffer
            return
        }
        val bytes = ByteArray(inputBuffer.remaining())
        inputBuffer.get(bytes)
        var start = 0
        if (skipBytes > 0L) {
            val skip = minOf(skipBytes, bytes.size.toLong()).toInt()
            start = skip
            skipBytes -= skip
        }
        for (i in start until bytes.size) pending.addLast(bytes[i])
        val holdBytes = if (delayMs > 0L) delayBytes() else 0L
        val emit = (pending.size - holdBytes).coerceAtLeast(0L).toInt()
        if (emit == 0) {
            output = EMPTY
            return
        }
        val out = ByteBuffer.allocateDirect(emit).order(ByteOrder.nativeOrder())
        repeat(emit) { out.put(pending.removeFirst()) }
        out.flip()
        output = out
    }

    override fun queueEndOfStream() {
        inputEnded = true
        if (pending.isNotEmpty()) {
            val out = ByteBuffer.allocateDirect(pending.size).order(ByteOrder.nativeOrder())
            while (pending.isNotEmpty()) out.put(pending.removeFirst())
            out.flip()
            output = out
        }
    }

    override fun getOutput(): ByteBuffer {
        val result = output
        output = EMPTY
        return result
    }

    override fun isEnded(): Boolean = inputEnded && pending.isEmpty() && !output.hasRemaining()

    override fun flush() {
        pending.clear()
        output = EMPTY
        inputEnded = false
        skipBytes = if (delayMs < 0L) delayBytes() else 0L
    }

    override fun reset() {
        flush()
        sampleRate = 0
        channelCount = 0
    }

    private fun delayBytes(): Long {
        val bytesPerMs = sampleRate.toLong() * channelCount.coerceAtLeast(1) * 2L / 1000L
        return bytesPerMs * kotlin.math.abs(delayMs)
    }

    private companion object {
        val EMPTY: ByteBuffer = ByteBuffer.allocateDirect(0).order(ByteOrder.nativeOrder())
    }
}
