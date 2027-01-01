package io.github.kissoreo.paiseledger.domain

import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CsvSuggestionSummaryTest {
    private fun row(rowNumber: Int, categoryId: Long?) = CsvReviewRow(
        rowNumber = rowNumber,
        categoryId = categoryId,
        transaction = CsvTransaction(
            amountPaise = 100_000L,
            kind = TransactionKind.EXPENSE,
            description = "Fake row $rowNumber",
            occurredOn = LocalDate.of(2026, 1, 15)
        )
    )

    @Test
    fun `message counts preexisting categories as well as new suggestions`() {
        val original = listOf(row(1, 5L), row(2, 7L), row(3, null))
        val result = CategorySuggestionResult(
            suggestions = listOf(CategorySuggestion(3, 9L))
        )
        val updated = CategorySuggestionRules.applySuggestions(original, result.suggestions)

        val summary = CsvSuggestionSummary.from(updated, result)

        assertEquals(3, summary.confirmedRows)
        assertEquals(1, summary.ruleDrafts)
        assertTrue(summary.message.contains("cover 3 selected row(s)"))
        assertTrue(!summary.message.contains("cover 1 selected row(s)"))
    }

    @Test
    fun `no-new-suggestion message still reports all confirmed rows`() {
        val rows = listOf(row(1, 5L), row(2, 7L), row(3, 9L))
        val summary = CsvSuggestionSummary.from(
            rows,
            CategorySuggestionResult()
        )

        assertEquals(3, summary.confirmedRows)
        assertTrue(summary.message.contains("3 selected row(s)"))
    }
}
