package io.github.kissoreo.paiseledger.domain

import java.time.LocalDate
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CategorySuggestionSafetyTest {
    private val categories = listOf(
        CategoryChoice(5L, "Food"),
        CategoryChoice(7L, "Transport"),
        CategoryChoice(9L, "Groceries"),
        CategoryChoice(11L, "Bills"),
        CategoryChoice(13L, "Recharge"),
        CategoryChoice(19L, "Health")
    )

    private fun row(rowNumber: Int, description: String) = CsvReviewRow(
        rowNumber = rowNumber,
        transaction = CsvTransaction(
            amountPaise = 100_000L,
            kind = TransactionKind.EXPENSE,
            description = description,
            occurredOn = LocalDate.of(2026, 1, 15)
        )
    )

    @Test
    fun `requested editable keyword rules resolve before AI`() = runTest {
        val rows = listOf(
            row(1, "TNEB payment"),
            row(2, "Airtel recharge"),
            row(3, "medicals"),
            row(4, "pharmacy"),
            row(5, "biryani"),
            row(6, "tea stall"),
            row(7, "restaurant"),
            row(8, "hotel")
        )
        var calls = 0
        val inference = CategorySuggestionInference { _, _ ->
            calls++
            "Food"
        }

        val result = inference.run(rows, categories)

        assertEquals(0, calls)
        assertEquals(
            listOf(11L, 11L, 19L, 19L, 5L, 5L, 5L, 5L),
            result.suggestions.map { it.categoryId }
        )
        assertTrue(result.suggestions.all { it.origin == CategorySuggestionOrigin.RULE })
        assertTrue(result.needsAiRowNumbers.isEmpty())
    }

    @Test
    fun `an edited rule changes the deterministic category`() = runTest {
        var calls = 0
        val inference = CategorySuggestionInference { _, _ ->
            calls++
            "Bills"
        }
        val editedRule = KeywordCategoryRule(
            id = "edited-airtel",
            keywords = listOf("Airtel"),
            categoryName = "Food"
        )

        val result = inference.run(
            listOf(row(1, "Airtel recharge")),
            categories,
            keywordRules = listOf(editedRule)
        )

        assertEquals(0, calls)
        assertEquals(5L, result.suggestions.single().categoryId)
    }

    @Test
    fun `confirmed history overrides both keyword rules and AI`() = runTest {
        var calls = 0
        val inference = CategorySuggestionInference { _, _ ->
            calls++
            "Bills"
        }
        val history = listOf(CategoryHistory("TNEB payment", 5L))

        val result = inference.run(listOf(row(1, "TNEB payment")), categories, history)

        assertEquals(0, calls)
        assertEquals(5L, result.suggestions.single().categoryId)
        assertEquals(CategorySuggestionOrigin.RULE, result.suggestions.single().origin)
    }

    @Test
    fun `UPI person narrations stay Unsure without history`() = runTest {
        var calls = 0
        val inference = CategorySuggestionInference { _, _ ->
            calls++
            "Food"
        }
        val rows = listOf(
            row(1, "UPI payment to Ravi Kumar"),
            row(2, "UPI Ravi Kumar")
        )

        val result = inference.run(rows, categories)

        assertEquals(0, calls)
        assertEquals(2, result.unsureCount)
        assertTrue(result.suggestions.all { it.origin == CategorySuggestionOrigin.RULE })
        assertTrue(result.needsAiRowNumbers.isEmpty())
    }

    @Test
    fun `history can resolve a UPI person narration`() = runTest {
        var calls = 0
        val inference = CategorySuggestionInference { _, _ ->
            calls++
            "Bills"
        }
        val history = listOf(CategoryHistory("UPI payment to Ravi Kumar", 5L))

        val result = inference.run(
            listOf(row(1, "UPI payment to Ravi Kumar")),
            categories,
            history
        )

        assertEquals(0, calls)
        assertEquals(5L, result.suggestions.single().categoryId)
    }

    @Test
    fun `refund without history or a rule stays Unsure`() = runTest {
        var calls = 0
        val inference = CategorySuggestionInference { _, _ ->
            calls++
            "Food"
        }

        val result = inference.run(listOf(row(1, "Refund from merchant")), categories)

        assertEquals(0, calls)
        assertTrue(result.suggestions.single().unsure)
        assertEquals(CategorySuggestionOrigin.RULE, result.suggestions.single().origin)
    }

    @Test
    fun `refund stays Unsure even when its merchant has a keyword rule`() = runTest {
        var calls = 0
        val inference = CategorySuggestionInference { _, _ ->
            calls++
            "Food"
        }

        val result = inference.run(listOf(row(1, "Restaurant refund")), categories)

        assertEquals(0, calls)
        assertTrue(result.suggestions.single().unsure)
        assertEquals(CategorySuggestionOrigin.RULE, result.suggestions.single().origin)
    }

    @Test
    fun `reversed category order detects bias and returns Unsure`() = runTest {
        val prompts = mutableListOf<String>()
        val grammars = mutableListOf<String>()
        val inference = CategorySuggestionInference { prompt, grammar ->
            prompts += prompt
            grammars += grammar
            if (prompts.size == 1) "Food" else "Transport"
        }

        val result = inference.run(listOf(row(1, "Unknown narration")), categories)

        assertEquals(2, prompts.size)
        assertEquals(2, grammars.size)
        assertTrue(grammars[0] != grammars[1])
        assertTrue(prompts[0].indexOf("- Food") < prompts[0].indexOf("- Transport"))
        assertTrue(prompts[1].indexOf("- Food") > prompts[1].indexOf("- Transport"))
        assertTrue(result.suggestions.single().unsure)
        assertEquals(CategorySuggestionOrigin.AI, result.suggestions.single().origin)
        assertEquals(listOf(1), result.needsAiRowNumbers)
    }

    @Test
    fun `AI Unsure cannot be accepted as a category`() {
        val proposed = row(1, "Unknown narration").copy(aiCheck = true)

        val accepted = CsvCategoryRules.acceptAiProposal(listOf(proposed), 1)

        assertNull(accepted.single().categoryId)
        assertEquals(proposed.aiProposal, accepted.single().aiProposal)
        assertTrue(CsvCategoryRules.aiConfirmationRows(listOf(proposed)).isEmpty())
        assertEquals(listOf(1), CsvCategoryRules.missingCategoryRows(listOf(proposed)))
    }

    @Test
    fun `AI Unsure is labelled but is not an acceptance proposal`() = runTest {
        val inference = CategorySuggestionInference { _, _ -> "Unsure" }

        val result = inference.run(listOf(row(1, "Unknown narration")), categories)
        val proposed = CategorySuggestionRules.applySuggestions(
            listOf(row(1, "Unknown narration")),
            result.suggestions
        )

        assertEquals(CategorySuggestionOrigin.AI, result.suggestions.single().origin)
        assertNull(proposed.single().aiProposal)
        assertTrue(proposed.single().aiCheck)
        assertTrue(proposed.single().isAiCheck)
        assertTrue(CsvCategoryRules.aiConfirmationRows(proposed).isEmpty())
        assertEquals(listOf(1), CsvCategoryRules.missingCategoryRows(proposed))
    }

    @Test
    fun `agreed Bills for an unsupported shop payment becomes Unsure`() = runTest {
        val inference = CategorySuggestionInference { _, _ -> "Bills" }
        val original = row(1, "Paid to Fake Shop")

        val result = inference.run(listOf(original), categories)
        val proposed = CategorySuggestionRules.applySuggestions(
            listOf(original),
            result.suggestions
        )

        assertEquals(listOf(1), result.needsAiRowNumbers)
        assertTrue(result.suggestions.single().unsure)
        assertEquals(CategorySuggestionOrigin.AI, result.suggestions.single().origin)
        assertTrue(result.failedRowNumbers.isEmpty())
        assertNull(proposed.single().aiProposal)
        assertTrue(proposed.single().isAiCheck)
        assertEquals(listOf(1), CsvCategoryRules.missingCategoryRows(proposed))
    }

    @Test
    fun `shop narration with an applicable rule keeps deterministic support`() = runTest {
        var calls = 0
        val inference = CategorySuggestionInference { _, _ ->
            calls++
            "Food"
        }

        val result = inference.run(listOf(row(1, "Paid to Airtel")), categories)

        assertEquals(0, calls)
        assertEquals(11L, result.suggestions.single().categoryId)
        assertEquals(CategorySuggestionOrigin.RULE, result.suggestions.single().origin)
    }

    @Test
    fun `agreed AI result is AI check and needs one confirmation before history or save`() = runTest {
        val inference = CategorySuggestionInference { _, _ -> "Food" }
        val original = row(1, "Unknown narration")

        val result = inference.run(listOf(original), categories)
        val suggestion = result.suggestions.single()
        assertEquals(5L, suggestion.categoryId)
        assertEquals(CategorySuggestionOrigin.AI, suggestion.origin)

        val proposed = CategorySuggestionRules.applySuggestions(listOf(original), result.suggestions)
        assertNull(proposed.single().categoryId)
        assertEquals(5L, proposed.single().aiProposal?.categoryId)
        assertEquals(listOf(1), CsvCategoryRules.aiConfirmationRows(proposed))
        assertTrue(CsvCategoryRules.confirmedHistory(proposed).isEmpty())

        val accepted = CsvCategoryRules.acceptAiProposal(proposed, 1)
        assertEquals(5L, accepted.single().categoryId)
        assertNull(accepted.single().aiProposal)
        assertFalse(accepted.single().aiCheck)
        assertFalse(accepted.single().isAiCheck)
        assertEquals(1, CsvCategoryRules.confirmedHistory(accepted).size)
    }
}
