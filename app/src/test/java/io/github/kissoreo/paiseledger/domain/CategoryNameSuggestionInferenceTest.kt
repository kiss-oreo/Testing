package io.github.kissoreo.paiseledger.domain

import java.time.LocalDate
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CategoryNameSuggestionInferenceTest {
    private val categories = listOf(
        CategoryChoice(5L, "Food"),
        CategoryChoice(11L, "Bills"),
        CategoryChoice(15L, "Salary")
    )

    private fun row(
        rowNumber: Int,
        description: String,
        kind: TransactionKind = TransactionKind.EXPENSE,
        categoryId: Long? = null
    ) = CsvReviewRow(
        rowNumber = rowNumber,
        categoryId = categoryId,
        transaction = CsvTransaction(
            amountPaise = 100_000L,
            kind = kind,
            description = description,
            occurredOn = LocalDate.of(2026, 1, 15)
        )
    )

    @Test
    fun `rules propose names first and AI is called only for leftovers`() = runTest {
        val rows = listOf(
            row(1, "restaurant dinner"),
            row(2, "petrol pump"),
            row(3, "TNEB bill"),
            row(4, "medical pharmacy"),
            row(5, "salary credit", TransactionKind.INCOME),
            row(6, "mysterious narration")
        )
        val prompts = mutableListOf<String>()
        val inference = CategoryNameSuggestionInference { prompt ->
            prompts += prompt
            "Travel"
        }

        val result = inference.run(rows, categories)

        assertEquals(2, prompts.size)
        assertTrue(prompts.all { it.contains("mysterious narration") })
        assertTrue(prompts.none { it.contains("restaurant dinner") })
        assertEquals(
            listOf("Food", "Fuel", "Bills", "Health", "Salary", "Travel"),
            result.draft.proposals.map { it.name }
        )
        assertEquals(6, result.proposedRowCount)
        assertEquals(listOf(6), result.needsAiRowNumbers)
        assertEquals(CategorySuggestionOrigin.AI, result.draft.sources[6])
        assertTrue(result.failedRowNumbers.isEmpty())
    }

    @Test
    fun `salary keyword does not apply to a debit`() = runTest {
        var calls = 0
        val inference = CategoryNameSuggestionInference { prompt ->
            calls++
            assertTrue(prompt.contains("salary"))
            "Salary"
        }

        val result = inference.run(
            listOf(row(1, "salary debit", TransactionKind.EXPENSE)),
            categories
        )

        assertEquals(0, calls)
        assertTrue(result.draft.proposals.isEmpty())
        assertEquals(CategorySuggestionOrigin.RULE, result.draft.sources[1])
        assertEquals(1, result.unresolvedRowCount)
        assertFalse(result.draft.sources.containsValue(CategorySuggestionOrigin.AI))
    }

    @Test
    fun `an existing singular category is reused for a plural rule`() = runTest {
        val inference = CategoryNameSuggestionInference { prompt ->
            assertTrue(prompt.contains("Bill"))
            "Bill"
        }
        val rows = listOf(row(1, "TNEB bill payment"))
        val existing = listOf(CategoryChoice(11L, "Bill"))

        val result = inference.run(rows, existing)

        assertEquals("Bill", result.draft.proposals.single().name)
        assertEquals(
            11L,
            CategoryNameConfirmationRules.resolve(result.draft, rows, existing)
                .single().existingCategoryId
        )
    }

    @Test
    fun `unusable AI replies stay unassigned and marked as failed`() = runTest {
        val inference = CategoryNameSuggestionInference { prompt ->
            assertTrue(prompt.contains("mysterious narration"))
            "not a category"
        }

        val result = inference.run(listOf(row(1, "mysterious narration")), categories)

        assertTrue(result.draft.proposals.isEmpty())
        assertEquals(listOf(1), result.failedRowNumbers)
        assertEquals(CategorySuggestionOrigin.AI, result.draft.sources[1])
        assertEquals(1, result.unresolvedRowCount)
    }

    @Test
    fun `without a model unresolved rows remain plain Unsure`() = runTest {
        var calls = 0
        val inference = CategoryNameSuggestionInference { prompt ->
            calls++
            "Food"
        }

        val result = inference.run(
            listOf(row(1, "mysterious narration")),
            categories,
            modelAvailable = false
        )

        assertEquals(0, calls)
        assertEquals(CategorySuggestionOrigin.RULE, result.draft.sources[1])
        assertEquals(listOf(1), result.failedRowNumbers)
        assertTrue(result.draft.proposals.isEmpty())
    }

    @Test
    fun `existing manual choices are not included in name proposals`() = runTest {
        var calls = 0
        val inference = CategoryNameSuggestionInference { prompt ->
            calls++
            "Food"
        }

        val result = inference.run(
            listOf(row(1, "restaurant", categoryId = 5L)),
            categories
        )

        assertEquals(0, calls)
        assertTrue(result.draft.proposals.isEmpty())
        assertTrue(result.draft.sources.isEmpty())
    }
}
