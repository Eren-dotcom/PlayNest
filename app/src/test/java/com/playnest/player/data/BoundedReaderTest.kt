package com.playnest.player.data

import java.io.ByteArrayInputStream
import java.io.InputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class BoundedReaderTest {
    @Test
    fun `exact limit is accepted and oversized input is rejected`() {
        val exact = BoundedReader.readAtMost(ByteArrayInputStream("1234".toByteArray()), 4)
        assertEquals("1234", exact?.let { String(it, Charsets.UTF_8) })
        assertNull(BoundedReader.readAtMost(ByteArrayInputStream("12345".toByteArray()), 4))
    }

    @Test
    fun `empty input produces an empty byte array`() {
        val result = BoundedReader.readAtMost(ByteArrayInputStream(ByteArray(0)), 8)
        assertEquals(0L, (result?.size ?: -1).toLong())
    }

    @Test
    fun `zero length reads make progress without looping`() {
        val delegate = ByteArrayInputStream("ok".toByteArray())
        val input = object : InputStream() {
            private var firstRead = true

            override fun read(): Int = delegate.read()

            override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
                if (firstRead) {
                    firstRead = false
                    return 0
                }
                return delegate.read(buffer, offset, length)
            }
        }

        val result = BoundedReader.readAtMost(input, 8)
        assertEquals("ok", result?.let { String(it, Charsets.UTF_8) })
    }
}
