package io.github.kissoreo.paiseledger.domain

import java.time.LocalDate
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CategorySuggestionInferenceTest {
    private val categories = listOf(
        CategoryChoice(5L, "Food"),
        CategoryChoice(7L, "Transport"),
        CategoryChoice(9L, "Groceries")
    )

    private fun row(rowNumber: Int) = CsvReviewRow(
        rowNumber = rowNumber,
        transaction = CsvTransaction(
            amountPaise = 100_000L,
            kind = TransactionKind.EXPENSE,
            description = "Fake row $rowNumber",
            occurredOn = LocalDate.of(2026, 1, 15)
        )
    )

    @Test
    fun `one bad reply does not discard suggestions for other rows`() = runTest {
        val rows = listOf(row(2), row(4), row(6))
        val replies = listOf("\"food\".", "Invented", "TRANSPORT")
        var nextReply = 0
        val prompts = mutableListOf<String>()
        val observedReplies = mutableListOf<String>()
        val inference = CategorySuggestionInference { prompt, grammar ->
            prompts += prompt
            assertTrue(grammar.contains("category ::= "))
            replies[nextReply++]
        }

        val result = inference.run(rows, categories) { _, reply ->
            observedReplies += reply
        }

        assertEquals(listOf(5L, 7L), result.suggestions.map { it.categoryId })
        assertEquals(listOf(2, 6), result.suggestions.map { it.rowNumber })
        assertEquals(listOf(4), result.failedRowNumbers)
        assertEquals(3, prompts.size)
        assertEquals(replies, observedReplies)
        assertTrue(prompts.all { it.contains("one category name") })
    }

    @Test
    fun `a fake test receives the raw reply before validation`() = runTest {
        val inference = CategorySuggestionInference { _, _ -> "not a category" }
        var rawReply: String? = null

        val result = inference.run(listOf(row(1)), categories) { _, reply ->
            rawReply = reply
        }

        assertEquals("not a category", rawReply)
        assertTrue(result.suggestions.isEmpty())
        assertEquals(listOf(1), result.failedRowNumbers)
    }
}
