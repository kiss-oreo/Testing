package io.github.kissoreo.paiseledger.domain

import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class CsvReviewRulesTest {
    private fun row(
        rowNumber: Int = 2,
        amountPaise: Long = 100_000L,
        included: Boolean = true
    ) = CsvReviewRow(
        rowNumber = rowNumber,
        transaction = CsvTransaction(
            amountPaise = amountPaise,
            kind = TransactionKind.EXPENSE,
            description = "Fake merchant",
            occurredOn = LocalDate.of(2026, 1, 15)
        ),
        included = included
    )

    @Test
    fun `review edit parses INR paise and strict date without touching review choices`() {
        val original = row().copy(categoryId = 5L, included = false)

        val edited = CsvReviewRules.update(
            original,
            amountText = "₹12,34,567.89",
            kind = TransactionKind.INCOME,
            dateText = "29/12/2026",
            description = "  Fake salary  "
        )

        assertEquals(123_456_789L, edited.transaction.amountPaise)
        assertEquals(TransactionKind.INCOME, edited.transaction.kind)
        assertEquals(LocalDate.of(2026, 12, 29), edited.transaction.occurredOn)
        assertEquals("Fake salary", edited.transaction.description)
        assertEquals(5L, edited.categoryId)
        assertFalse(edited.included)
    }

    @Test
    fun `review edit rejects invalid amounts dates and blank descriptions`() {
        assertThrows(CsvReviewEditException::class.java) {
            CsvReviewRules.update(row(), "0", TransactionKind.EXPENSE, "15/01/2026", "Fake")
        }
        assertThrows(CsvReviewEditException::class.java) {
            CsvReviewRules.update(row(), "-1", TransactionKind.EXPENSE, "15/01/2026", "Fake")
        }
        assertThrows(CsvReviewEditException::class.java) {
            CsvReviewRules.update(row(), "one", TransactionKind.EXPENSE, "15/01/2026", "Fake")
        }
        assertThrows(CsvReviewEditException::class.java) {
            CsvReviewRules.update(row(), "10", TransactionKind.EXPENSE, "31/02/2026", "Fake")
        }
        assertThrows(CsvReviewEditException::class.java) {
            CsvReviewRules.update(row(), "10", TransactionKind.EXPENSE, "15/01/2026", "  ")
        }
    }

    @Test
    fun `save validation ignores excluded rows but rejects selected zero amounts`() {
        val rows = listOf(row(2, 0L), row(3, 0L, included = false), row(4))

        assertEquals(listOf(2), CsvReviewRules.invalidRows(rows))
    }

    @Test
    fun `duplicate recheck preserves inclusion after an edit`() {
        val existing = listOf(row().transaction)
        val rows = listOf(row(2), row(3, amountPaise = 200_000L))

        val marked = CsvDuplicates.recheck(rows, existing)

        assertTrue(marked[0].duplicate)
        assertTrue(marked[0].included)
        assertFalse(marked[1].duplicate)
        assertTrue(marked[1].included)
    }
}
