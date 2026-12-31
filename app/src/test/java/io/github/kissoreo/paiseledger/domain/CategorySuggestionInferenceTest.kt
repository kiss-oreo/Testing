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

    private fun row(rowNumber: Int, description: String = "Fake row $rowNumber") = CsvReviewRow(
        rowNumber = rowNumber,
        transaction = CsvTransaction(
            amountPaise = 100_000L,
            kind = TransactionKind.EXPENSE,
            description = description,
            occurredOn = LocalDate.of(2026, 1, 15)
        )
    )

    @Test
    fun `one bad reply does not discard suggestions for other rows`() = runTest {
        val rows = listOf(row(2), row(4), row(6))
        val replies = listOf("\"food\".", "\"food\".", "Invented", "Invented", "TRANSPORT", "TRANSPORT")
        var nextReply = 0
        val prompts = mutableListOf<String>()
        val inference = CategorySuggestionInference { prompt, grammar ->
            prompts += prompt
            assertTrue(grammar.contains("category ::= "))
            replies[nextReply++]
        }

        val result = inference.run(rows, categories)

        assertEquals(listOf(5L, null, 7L), result.suggestions.map { it.categoryId })
        assertEquals(listOf(2, 4, 6), result.suggestions.map { it.rowNumber })
        assertEquals(listOf(4), result.failedRowNumbers)
        assertEquals(listOf(2, 4, 6), result.needsAiRowNumbers)
        assertEquals(6, prompts.size)
        assertTrue(prompts.all { it.contains("one category name") })
        assertTrue(prompts.all { it.contains("Expense (money out)") })
    }

    @Test
    fun `an unusable reply fails only its row`() = runTest {
        val inference = CategorySuggestionInference { _, _ -> "not a category" }

        val result = inference.run(listOf(row(1)), categories)

        assertEquals(1, result.suggestions.size)
        assertTrue(result.suggestions.single().unsure)
        assertEquals(listOf(1), result.failedRowNumbers)
        assertEquals(listOf(1), result.needsAiRowNumbers)
    }

    @Test
    fun `saved narration is used before AI and does not call the model`() = runTest {
        var calls = 0
        val inference = CategorySuggestionInference { _, _ ->
            calls++
            "Transport"
        }
        val history = listOf(CategoryHistory("  Fake   merchant ", 7L))

        val result = inference.run(
            listOf(row(2, "Fake merchant")),
            categories,
            history
        )

        assertEquals(0, calls)
        assertEquals(listOf(7L), result.suggestions.map { it.categoryId })
        assertTrue(result.failedRowNumbers.isEmpty())
    }

    @Test
    fun `related past narration and keyword rules also precede AI`() = runTest {
        var calls = 0
        val inference = CategorySuggestionInference { _, _ ->
            calls++
            "Food"
        }
        val history = listOf(CategoryHistory("Fake merchant", 7L))

        val related = inference.run(
            listOf(row(2, "Fake merchant online")),
            categories,
            history
        )
        val keyword = inference.run(listOf(row(3, "Fake grocery purchase")), categories)

        assertEquals(0, calls)
        assertEquals(listOf(7L), related.suggestions.map { it.categoryId })
        assertEquals(listOf(9L), keyword.suggestions.map { it.categoryId })
    }

    @Test
    fun `conflicting history becomes Unsure instead of an AI guess`() = runTest {
        var calls = 0
        val inference = CategorySuggestionInference { _, _ ->
            calls++
            "Food"
        }
        val history = listOf(
            CategoryHistory("Fake merchant", 5L),
            CategoryHistory("Fake merchant", 7L)
        )

        val result = inference.run(listOf(row(2, "Fake merchant")), categories, history)

        assertEquals(0, calls)
        assertEquals(1, result.unsureCount)
        assertEquals(null, result.suggestions.single().categoryId)
        assertTrue(result.failedRowNumbers.isEmpty())
    }

    @Test
    fun `existing review category is preserved without another model request`() = runTest {
        var calls = 0
        val inference = CategorySuggestionInference { _, _ ->
            calls++
            "Food"
        }

        val result = inference.run(listOf(row(2).copy(categoryId = 9L)), categories)

        assertEquals(0, calls)
        assertTrue(result.suggestions.isEmpty())
    }

    @Test
    fun `local rules still draft rows when no model is available`() = runTest {
        var calls = 0
        val inference = CategorySuggestionInference { _, _ ->
            calls++
            "Food"
        }
        val history = listOf(CategoryHistory("Fake merchant", 7L))

        val result = inference.run(
            listOf(row(2, "Fake merchant"), row(3, "Unknown narration")),
            categories,
            history,
            modelAvailable = false
        )

        assertEquals(0, calls)
        assertEquals(listOf(7L, null), result.suggestions.map { it.categoryId })
        assertEquals(listOf(3), result.failedRowNumbers)
        assertEquals(listOf(3), result.needsAiRowNumbers)
    }

    @Test
    fun `only unresolved merchant narrations reach AI and Unsure is retained`() = runTest {
        var calls = 0
        val inference = CategorySuggestionInference { _, _ ->
            calls++
            "Unsure"
        }
        val unresolvedCategories = listOf(
            CategoryChoice(5L, "Food"),
            CategoryChoice(7L, "Transport"),
            CategoryChoice(9L, "Groceries")
        )

        val result = inference.run(
            listOf(row(1, "TNEB payment"), row(2, "Airtel recharge")),
            unresolvedCategories,
            keywordRules = emptyList()
        )

        assertEquals(4, calls)
        assertEquals(listOf(1, 2), result.needsAiRowNumbers)
        assertEquals(2, result.unsureCount)
        assertTrue(result.failedRowNumbers.isEmpty())
    }

    @Test
    fun `Unsure is a valid bounded reply rather than a failed row`() = runTest {
        val inference = CategorySuggestionInference { _, _ -> " Unsure. " }

        val result = inference.run(listOf(row(1)), categories)

        assertEquals(1, result.unsureCount)
        assertEquals(null, result.suggestions.single().categoryId)
        assertTrue(result.failedRowNumbers.isEmpty())
    }
}
