package io.github.kissoreo.paiseledger.domain

import java.time.LocalDate
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BestMatchSyntheticShopTest {
    private val categories = listOf(
        CategoryChoice(1L, "Hardware"),
        CategoryChoice(2L, "Traders"),
        CategoryChoice(3L, "Stores"),
        CategoryChoice(4L, "Medicals"),
        CategoryChoice(5L, "Cinemas"),
        CategoryChoice(6L, "Travels"),
        CategoryChoice(7L, "Bhavan"),
        CategoryChoice(8L, "Food"),
        CategoryChoice(9L, "Bills")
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
    fun `same invented shop uses history and ignores reference IDs`() = runTest {
        var calls = 0
        val inference = CategorySuggestionInference { _, _ ->
            calls++
            "Bills"
        }
        val history = listOf(
            CategoryHistory(
                "Paid to Zqx Shop | Transaction ID: T000123",
                8L,
                "Food"
            )
        )

        val result = inference.run(
            listOf(row(1, "Paid to Zqx Shop | UTR: FAKE-UTR-999999")),
            categories,
            history
        )

        assertEquals(0, calls)
        assertEquals(8L, result.suggestions.single().categoryId)
        assertEquals(CategoryMatchReason.HISTORY, result.suggestions.single().matchReason)
    }

    @Test
    fun `a typo in an invented shop is similar and needs acceptance`() = runTest {
        val inference = CategorySuggestionInference { _, _ -> "Bills" }
        val history = listOf(CategoryHistory("Zqx Shop", 8L, "Food"))
        val original = row(1, "Zqx Shpo")

        val result = inference.run(listOf(original), categories, history, modelAvailable = false)
        val suggestion = result.suggestions.single()
        assertEquals(CategoryMatchReason.SIMILAR, suggestion.matchReason)
        val proposed = CategorySuggestionRules.applySuggestions(listOf(original), result.suggestions)

        assertNull(proposed.single().categoryId)
        assertEquals(8L, proposed.single().aiProposal?.categoryId)
        assertTrue(proposed.single().isPendingProposal)
        assertTrue(CsvCategoryRules.confirmedHistory(proposed).isEmpty())

        val accepted = CsvCategoryRules.acceptAiProposal(proposed, 1)
        assertEquals(8L, accepted.single().categoryId)
        assertTrue(accepted.single().learnCategory)
        assertEquals(1, CsvCategoryRules.confirmedHistory(accepted).size)
    }

    @Test
    fun `original offline catalog covers requested merchant groups`() = runTest {
        val rows = listOf(
            row(1, "Havells"),
            row(2, "IndiaMART"),
            row(3, "DMart"),
            row(4, "Medplus"),
            row(5, "PVR"),
            row(6, "IRCTC"),
            row(7, "society maintenance")
        )

        val result = CategorySuggestionInference { _, _ -> "Food" }.run(
            rows,
            categories,
            modelAvailable = false
        )

        assertEquals(listOf(1L, 2L, 3L, 4L, 5L, 6L, 7L), result.suggestions.map { it.categoryId })
        assertTrue(result.suggestions.all { it.matchReason == CategoryMatchReason.WORD })
        assertTrue(result.needsAiRowNumbers.isEmpty())
    }

    @Test
    fun `missing catalog category produces a creation offer not a fallback`() = runTest {
        val existing = listOf(CategoryChoice(8L, "Food"), CategoryChoice(9L, "Bills"))
        val result = CategorySuggestionInference { _, _ -> "Food" }.run(
            listOf(row(1, "Havells")),
            existing,
            modelAvailable = false
        )
        val suggestion = result.suggestions.single()

        assertEquals("Hardware", suggestion.requestedCategoryName)
        assertEquals(CategoryMatchReason.WORD, suggestion.matchReason)
        assertEquals(listOf(1), result.missingCategoryRowNumbers)
        assertEquals(0, result.unsureCount)
        assertNull(suggestion.categoryId)
    }

    @Test
    fun `automatic word fill is not learned as shop history`() = runTest {
        val original = row(1, "Havells")
        val result = CategorySuggestionInference { _, _ -> "Food" }.run(
            listOf(original),
            categories,
            modelAvailable = false
        )
        val applied = CategorySuggestionRules.applySuggestions(listOf(original), result.suggestions)

        assertEquals(1L, applied.single().categoryId)
        assertFalse(applied.single().learnCategory)
        assertTrue(CsvCategoryRules.confirmedHistory(applied).isEmpty())
    }

    @Test
    fun `Accept all confirms an explicit list of similar and AI proposals`() {
        val similar = row(1, "Zqx Shpo").copy(
            aiProposal = AiCategoryProposal(8L),
            aiCheck = true,
            matchReason = CategoryMatchReason.SIMILAR
        )
        val ai = row(2, "Vbn Unknown").copy(
            aiProposal = AiCategoryProposal(9L),
            aiCheck = true,
            matchReason = CategoryMatchReason.AI_CHECK
        )
        val rows = listOf(similar, ai)

        val draft = CsvCategoryRules.acceptAllOffer(rows)
        assertEquals(listOf(1, 2), draft?.proposals?.map { it.rowNumber })
        assertEquals(
            listOf(CategoryMatchReason.SIMILAR, CategoryMatchReason.AI_CHECK),
            draft?.proposals?.map { it.reason }
        )
        val accepted = CsvCategoryRules.acceptProposals(
            rows,
            draft!!.proposals.map { it.rowNumber }.toSet()
        )
        assertTrue(accepted.all { it.categoryId != null && it.learnCategory })
    }

    @Test
    fun `two invented shops remain Unsure while catalog rows are filled`() = runTest {
        val rows = listOf(
            row(1, "Zqx Shop One"),
            row(2, "Vbn Shop Two"),
            row(3, "Havells"),
            row(4, "Medplus")
        )
        val result = CategorySuggestionInference { _, _ -> "Food" }.run(
            rows,
            categories,
            modelAvailable = false
        )
        val applied = CategorySuggestionRules.applySuggestions(rows, result.suggestions)
        val unsure = applied.count {
            it.included && it.categoryId == null && !it.isPendingProposal
        }

        assertEquals(2, unsure)
        assertEquals(listOf(1L, 4L), applied.filter { it.categoryId != null }.map { it.categoryId })
        assertTrue(applied.take(2).all { it.categoryId == null })
    }

    @Test
    fun `different numeric and one letter shop suffixes are not similar`() {
        assertFalse(ShopNameMatcher.similar("Zqx Shop 1", "Zqx Shop 2"))
        assertFalse(ShopNameMatcher.similar("Zqx Shop A", "Zqx Shop B"))
    }

    @Test
    fun `AI prompts keep references out of narration`() {
        val original = row(
            1,
            "Paid to Zqx Shop | Transaction ID: T000123 | UTR: FAKE-UTR-123456"
        )

        val categoryPrompt = CategorySuggestionRules.prompt(original, categories)
        val namePrompt = CategoryNameSuggestionRules.prompt(original, categories.map { it.name })

        assertTrue(categoryPrompt.contains("Zqx Shop"))
        assertTrue(namePrompt.contains("Zqx Shop"))
        assertFalse(categoryPrompt.contains("T000123"))
        assertFalse(categoryPrompt.contains("FAKE-UTR-123456"))
        assertFalse(namePrompt.contains("T000123"))
        assertFalse(namePrompt.contains("FAKE-UTR-123456"))
    }

    @Test
    fun `unsupported invented shop cannot be pushed to Food by AI`() = runTest {
        val inference = CategorySuggestionInference { _, _ -> "Food" }
        val original = row(1, "Paid to Zqx Shop")

        val result = inference.run(listOf(original), categories)
        val applied = CategorySuggestionRules.applySuggestions(listOf(original), result.suggestions)

        assertTrue(result.suggestions.single().unsure)
        assertNull(applied.single().aiProposal)
        assertNull(applied.single().categoryId)
        assertTrue(applied.single().isAiCheck)
    }
}
