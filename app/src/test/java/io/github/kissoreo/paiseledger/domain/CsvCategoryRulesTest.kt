package io.github.kissoreo.paiseledger.domain

import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Test

class CsvCategoryRulesTest {
    private fun row(
        rowNumber: Int,
        categoryId: Long?,
        included: Boolean = true
    ) = CsvReviewRow(
        rowNumber = rowNumber,
        categoryId = categoryId,
        included = included,
        transaction = CsvTransaction(
            amountPaise = 100_000L,
            kind = TransactionKind.EXPENSE,
            description = "Fake row $rowNumber",
            occurredOn = LocalDate.of(2026, 1, 15)
        )
    )

    @Test
    fun `apply to all selected rows can be overridden per row afterwards`() {
        val rows = listOf(row(2, null), row(3, null), row(4, 7L, included = false))

        val applied = CsvCategoryRules.applyToSelected(rows, 5L)
        assertEquals(listOf(5L, 5L, 7L), applied.map { it.categoryId })

        val overridden = CsvCategoryRules.assign(applied, 2, 9L)
        assertEquals(9L, overridden[0].categoryId)
        assertEquals(5L, overridden[1].categoryId)
        assertEquals(7L, overridden[2].categoryId)
    }

    @Test
    fun `missing category rows include only selected rows`() {
        val rows = listOf(
            row(2, null),
            row(3, null, included = false),
            row(4, 0L),
            row(5, 6L)
        )

        assertEquals(listOf(2, 4), CsvCategoryRules.missingCategoryRows(rows))
    }

    @Test
    fun `invalid category rows exclude missing and unselected rows`() {
        val rows = listOf(
            row(2, 6L),
            row(3, 6L, included = false),
            row(4, null),
            row(5, 5L)
        )

        assertEquals(listOf(2), CsvCategoryRules.invalidCategoryRows(rows, setOf(5L)))
    }

    @Test
    fun `a row category can be cleared for validation`() {
        val rows = CsvCategoryRules.assign(listOf(row(2, 5L)), 2, null)

        assertEquals(listOf(2), CsvCategoryRules.missingCategoryRows(rows))
    }
}
