package io.github.kissoreo.paiseledger.domain

import java.io.EOFException
import java.io.InputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GgufSignatureTest {
    @Test
    fun `short and zero reads are accumulated to exactly four bytes`() {
        val input = ChunkedInputStream(
            bytes = byteArrayOf(0x47, 0x47, 0x55, 0x46, 0x7f),
            maxChunk = 2,
            zeroFirstRead = true
        )

        val signature = GgufSignature.readExactly(input)

        assertTrue(GgufSignature.isGguf(signature))
        assertEquals(4, input.position)
    }

    @Test
    fun `one byte reads are also supported`() {
        val input = ChunkedInputStream(
            bytes = byteArrayOf(0x47, 0x47, 0x55, 0x46),
            maxChunk = 1
        )

        assertTrue(GgufSignature.isGguf(GgufSignature.readExactly(input)))
        assertEquals(4, input.position)
    }

    @Test
    fun `premature EOF is distinguishable from a complete signature`() {
        val input = ChunkedInputStream(byteArrayOf(0x47, 0x47), maxChunk = 1)

        val error = runCatching { GgufSignature.readExactly(input) }.exceptionOrNull()

        assertTrue(error is EOFException)
    }

    @Test
    fun `non GGUF signature is rejected`() {
        assertFalse(GgufSignature.isGguf(byteArrayOf(0x50, 0x4b, 0x03, 0x04)))
    }

    private class ChunkedInputStream(
        private val bytes: ByteArray,
        private val maxChunk: Int,
        zeroFirstRead: Boolean = false
    ) : InputStream() {
        var position = 0
            private set
        private var zeroNextRead = zeroFirstRead

        override fun read(): Int {
            if (position >= bytes.size) return -1
            return bytes[position++].toInt() and 0xff
        }

        override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
            if (zeroNextRead) {
                zeroNextRead = false
                return 0
            }
            if (position >= bytes.size) return -1
            val count = minOf(length, maxChunk, bytes.size - position)
            bytes.copyInto(buffer, offset, position, position + count)
            position += count
            return count
        }
    }
}
