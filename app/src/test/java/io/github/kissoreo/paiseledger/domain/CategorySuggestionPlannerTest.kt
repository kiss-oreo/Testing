package io.github.kissoreo.paiseledger.domain

import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CategorySuggestionPlannerTest {
    private val categories = listOf(
        CategoryChoice(5L, "Food"),
        CategoryChoice(11L, "Bills"),
        CategoryChoice(13L, "Recharge")
    )

    private fun row(description: String) = CsvReviewRow(
        rowNumber = 1,
        transaction = CsvTransaction(
            amountPaise = 100_000L,
            kind = TransactionKind.EXPENSE,
            description = description,
            occurredOn = LocalDate.of(2026, 1, 15)
        )
    )

    @Test
    fun `plural category keywords resolve without AI`() {
        assertEquals(
            11L,
            CategorySuggestionPlanner.deterministicSuggestion(
                row("TNEB BILLS payment"), categories, emptyList()
            )?.categoryId
        )
        assertEquals(
            11L,
            CategorySuggestionPlanner.deterministicSuggestion(
                row("Airtel recharges"), categories, emptyList()
            )?.categoryId
        )
    }

    @Test
    fun `plural past narration is used before keyword rules`() {
        val history = listOf(CategoryHistory("TNEB BILL", 11L))
        val suggestion = CategorySuggestionPlanner.deterministicSuggestion(
            row("tneb bills payment"), categories, history
        )
        assertEquals(11L, suggestion?.categoryId)
    }

    @Test
    fun `merchant narrations without a dependable rule remain unresolved`() {
        val withoutRechargeCategory = categories.filter { it.id != 13L }
        assertNull(
            CategorySuggestionPlanner.deterministicSuggestion(
                row("TNEB payment"), withoutRechargeCategory, emptyList(),
                keywordRules = emptyList()
            )
        )
        assertNull(
            CategorySuggestionPlanner.deterministicSuggestion(
                row("Airtel recharge"), withoutRechargeCategory, emptyList(),
                keywordRules = emptyList()
            )
        )
        assertNull(
            CategorySuggestionPlanner.deterministicSuggestion(
                row("Airtel recharges"), withoutRechargeCategory, emptyList(),
                keywordRules = emptyList()
            )
        )
    }
}
