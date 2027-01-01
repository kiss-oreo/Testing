package io.github.kissoreo.paiseledger.domain

import java.io.EOFException
import java.io.InputStream

/** API-26-compatible reading and validation of the four-byte GGUF signature. */
object GgufSignature {
    const val SIZE = 4
    private val expected = byteArrayOf(0x47, 0x47, 0x55, 0x46) // GGUF

    /**
     * Reads exactly [SIZE] bytes, continuing when a provider returns a short read.
     * An EOF before a complete signature is reported separately from an I/O failure.
     */
    fun readExactly(input: InputStream): ByteArray {
        val result = ByteArray(SIZE)
        var offset = 0
        while (offset < SIZE) {
            val count = input.read(result, offset, SIZE - offset)
            when {
                count < 0 -> throw EOFException()
                count == 0 -> {
                    // Some providers may return zero for a nonzero request. Fall back
                    // to the single-byte method rather than looping forever.
                    val next = input.read()
                    if (next < 0) throw EOFException()
                    result[offset] = next.toByte()
                    offset++
                }
                else -> offset += count
            }
        }
        return result
    }

    fun isGguf(signature: ByteArray): Boolean =
        signature.size == SIZE && expected.indices.all { signature[it] == expected[it] }
}
