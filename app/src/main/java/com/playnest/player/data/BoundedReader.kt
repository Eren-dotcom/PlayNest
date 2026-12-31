package com.playnest.player.data

import java.io.ByteArrayOutputStream
import java.io.InputStream

/** Reads at most [maxBytes], plus one byte to detect an oversized input. */
object BoundedReader {
    fun readAtMost(input: InputStream, maxBytes: Int): ByteArray? {
        require(maxBytes >= 0)
        val output = ByteArrayOutputStream()
        val buffer = ByteArray(16 * 1024)
        val limit = maxBytes.toLong() + 1L
        while (output.size().toLong() <= maxBytes) {
            val remaining = (limit - output.size()).coerceAtMost(buffer.size.toLong()).toInt()
            val count = input.read(buffer, 0, remaining)
            if (count < 0) break
            if (count == 0) {
                // A provider can return zero for a non-blocking read; make progress or stop.
                val singleByte = input.read()
                if (singleByte < 0) break
                output.write(singleByte)
            } else {
                output.write(buffer, 0, count)
            }
        }
        return if (output.size().toLong() > maxBytes) null else output.toByteArray()
    }
}
