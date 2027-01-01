package io.github.kissoreo.paiseledger.data.local

import org.junit.Assert.assertEquals
import org.junit.Test

class LocalModelFileExceptionTest {
    @Test
    fun `permission read format and load errors have distinct messages`() {
        val errors = listOf(
            LocalModelFileException.permission(),
            LocalModelFileException.read(),
            LocalModelFileException.format(),
            LocalModelFileException.load()
        )

        assertEquals(
            listOf(
                LocalModelFileErrorKind.PERMISSION,
                LocalModelFileErrorKind.READ,
                LocalModelFileErrorKind.FORMAT,
                LocalModelFileErrorKind.LOAD
            ),
            errors.map { it.kind }
        )
        assertEquals(4, errors.map { it.message }.toSet().size)
    }
}
