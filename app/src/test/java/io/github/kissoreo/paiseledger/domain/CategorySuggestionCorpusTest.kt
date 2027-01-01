package io.github.kissoreo.paiseledger.domain

import java.time.LocalDate
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Fake narrations only; this is a rules report, not a model-accuracy benchmark. */
class CategorySuggestionCorpusTest {
    private data class FakeNarration(val text: String, val expectedCategory: String)

    private val categories = listOf(
        CategoryChoice(5L, "Food"),
        CategoryChoice(7L, "Transport"),
        CategoryChoice(8L, "Fuel"),
        CategoryChoice(9L, "Groceries"),
        CategoryChoice(11L, "Bills"),
        CategoryChoice(13L, "Recharge"),
        CategoryChoice(15L, "Salary"),
        CategoryChoice(17L, "Rent"),
        CategoryChoice(19L, "Health"),
        CategoryChoice(21L, "Shopping"),
        CategoryChoice(23L, "Entertainment")
    )

    private val corpus = listOf(
        FakeNarration("TNEB bill payment", "Bills"),
        FakeNarration("TNEB bills payment", "Bills"),
        FakeNarration("Airtel recharge", "Bills"),
        FakeNarration("Airtel recharges", "Bills"),
        FakeNarration("Monthly electricity bill", "Bills"),
        FakeNarration("Grocery store", "Groceries"),
        FakeNarration("Supermarket groceries", "Groceries"),
        FakeNarration("Uber ride", "Transport"),
        FakeNarration("Petrol pump", "Fuel"),
        FakeNarration("Salary credit", "Salary"),
        FakeNarration("House rent", "Rent"),
        FakeNarration("Pharmacy medicine", "Health"),
        FakeNarration("Online shopping", "Shopping"),
        FakeNarration("Restaurant dinner", "Food"),
        FakeNarration("TNEB payment", "Bills"),
        FakeNarration("Airtel payment", "Bills"),
        FakeNarration("Cafe coffee", "Food"),
        FakeNarration("Book store", "Shopping"),
        FakeNarration("Cab ride", "Transport"),
        FakeNarration("Movie tickets", "Entertainment")
    )

    @Test
    fun `rules only corpus reports resolved rows and rows needing AI`() = runTest {
        val rows = corpus.mapIndexed { index, narration ->
            CsvReviewRow(
                rowNumber = index + 1,
                transaction = CsvTransaction(
                    amountPaise = 100_000L,
                    kind = if (narration.expectedCategory == "Salary") {
                        TransactionKind.INCOME
                    } else {
                        TransactionKind.EXPENSE
                    },
                    description = narration.text,
                    occurredOn = LocalDate.of(2026, 1, 15)
                )
            )
        }
        var aiCalls = 0
        val inference = CategorySuggestionInference { _, _ ->
            aiCalls++
            "Food"
        }

        val result = inference.run(rows, categories, modelAvailable = false)
        val resolved = result.suggestions.filter { !it.unsure }
        val missing = result.suggestions.filter { it.requestedCategoryName != null }
        val needsAi = result.needsAiRowNumbers

        assertEquals(20, corpus.size)
        assertEquals(0, aiCalls)
        assertEquals(16, resolved.size)
        assertEquals(listOf(18), missing.map { it.rowNumber })
        assertEquals("Stores", missing.single().requestedCategoryName)
        assertEquals(listOf(17, 19, 20), needsAi)
        assertEquals(listOf(17, 19, 20), result.failedRowNumbers)
        assertEquals(3, result.unsureCount)
        assertEquals(20, result.suggestions.size)
        assertEquals(20, resolved.size + needsAi.size + missing.size)
        assertEquals(
            needsAi,
            result.suggestions.filter { it.unsure && it.requestedCategoryName == null }.map { it.rowNumber }
        )
        resolved.forEach { suggestion ->
            val expected = categories.single {
                it.name == corpus[suggestion.rowNumber - 1].expectedCategory
            }
            assertEquals(expected.id, suggestion.categoryId)
        }
        result.suggestions.filter { it.unsure && it.requestedCategoryName == null }.forEach { suggestion ->
            assertTrue(suggestion.rowNumber in needsAi)
        }
        println("FAKE_CORPUS rules=${resolved.size} needsAI=${needsAi.size} missing=${missing.size}")
    }
}
