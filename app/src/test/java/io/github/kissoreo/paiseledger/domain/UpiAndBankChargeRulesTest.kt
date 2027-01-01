package io.github.kissoreo.paiseledger.domain

import java.time.LocalDate
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class UpiAndBankChargeRulesTest {
    private fun row(description: String) = CsvReviewRow(
        rowNumber = 1,
        transaction = CsvTransaction(
            amountPaise = 1_000L,
            kind = TransactionKind.EXPENSE,
            description = description,
            occurredOn = LocalDate.of(2026, 1, 16)
        )
    )

    @Test
    fun `UPI payee and remark survive without IDs or timestamps`() {
        val narration = "UPI/123456789012/Fake Payee/restaurant/2026-01-16 10:19:00"
        val parsed = UpiNarrationRules.parse(narration)

        assertEquals("Fake Payee", parsed?.payee)
        assertEquals("restaurant", parsed?.remark)
        val clean = StatementReferenceRules.categoryNarration(narration)
        assertTrue(clean.contains("Fake Payee"))
        assertTrue(clean.contains("restaurant"))
        assertFalse(clean.contains("123456789012"))
        assertFalse(clean.contains("2026-01-16"))
        assertFalse(clean.contains("10:19:00"))
    }

    @Test
    fun `UPI remark keyword is deterministic and prompt excludes metadata`() = runTest {
        val categories = listOf(CategoryChoice(5L, "Food"))
        val original = row("UPI/123456789012/Fake Payee/restaurant/2026-01-16 10:19:00")
        var calls = 0
        val inference = CategorySuggestionInference { _, _ ->
            calls++
            "Food"
        }

        val result = inference.run(listOf(original), categories)
        val prompt = CategorySuggestionRules.prompt(original, categories)

        assertEquals(0, calls)
        assertEquals(5L, result.suggestions.single().categoryId)
        assertTrue(result.needsAiRowNumbers.isEmpty())
        assertTrue(prompt.contains("Fake Payee"))
        assertTrue(prompt.contains("restaurant"))
        assertFalse(prompt.contains("123456789012"))
        assertFalse(prompt.contains("2026-01-16"))
        assertFalse(prompt.contains("10:19:00"))
    }

    @Test
    fun `SMS charges and bank fees resolve to Bank Charges without AI`() = runTest {
        val categories = listOf(
            CategoryChoice(5L, "Food"),
            CategoryChoice(23L, "Bank Charges")
        )
        var calls = 0
        val inference = CategorySuggestionInference { _, _ ->
            calls++
            "Food"
        }
        val rows = listOf(row("SMS CHARGES"), row("bank fees")).mapIndexed { index, row ->
            row.copy(rowNumber = index + 1)
        }

        val result = inference.run(rows, categories)

        assertEquals(0, calls)
        assertEquals(listOf(23L, 23L), result.suggestions.map { it.categoryId })
        assertTrue(result.needsAiRowNumbers.isEmpty())
        assertTrue(result.suggestions.all { it.matchReason == CategoryMatchReason.WORD })
    }
}
