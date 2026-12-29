package io.github.kissoreo.paiseledger.domain

import java.time.LocalDate
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CsvDuplicatesTest {
    private val date = LocalDate.of(2026, 1, 15)

    private fun transaction(
        description: String = "Fake merchant",
        amountPaise: Long = 100_000L
    ) = CsvTransaction(
        amountPaise = amountPaise,
        kind = TransactionKind.EXPENSE,
        description = description,
        occurredOn = date
    )

    @Test
    fun `flags existing and repeated rows but leaves them available for review`() {
        val rows = listOf(
            CsvReviewRow(2, transaction("  Fake   merchant ")),
            CsvReviewRow(3, transaction("Fake merchant")),
            CsvReviewRow(4, transaction("Fake different merchant"))
        )
        val marked = CsvDuplicates.mark(rows, listOf(transaction()))

        assertTrue(marked[0].duplicate)
        assertFalse(marked[0].included)
        assertTrue(marked[1].duplicate)
        assertFalse(marked[1].included)
        assertFalse(marked[2].duplicate)
        assertTrue(marked[2].included)
    }

    @Test
    fun `flags only the repeated occurrence within a file`() {
        val marked = CsvDuplicates.mark(
            listOf(CsvReviewRow(2, transaction()), CsvReviewRow(3, transaction())),
            emptyList()
        )

        assertFalse(marked[0].duplicate)
        assertTrue(marked[0].included)
        assertTrue(marked[1].duplicate)
        assertFalse(marked[1].included)
    }

    @Test
    fun `handles an existing zero amount without rejecting duplicate review`() {
        val marked = CsvDuplicates.mark(
            listOf(CsvReviewRow(2, transaction(amountPaise = 0L))),
            listOf(transaction(amountPaise = 0L))
        )

        assertTrue(marked.single().duplicate)
        assertFalse(marked.single().included)
    }
}
