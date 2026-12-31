package io.github.kissoreo.paiseledger.domain

import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CategorySuggestionUnsureTest {
    private val categories = listOf(CategoryChoice(5L, "Food"), CategoryChoice(7L, "Transport"))

    private fun row(rowNumber: Int, included: Boolean = true) = CsvReviewRow(
        rowNumber = rowNumber,
        categoryId = 5L,
        included = included,
        transaction = CsvTransaction(
            amountPaise = 100_000L,
            kind = TransactionKind.INCOME,
            description = "Fake salary",
            occurredOn = LocalDate.of(2026, 1, 15)
        )
    )

    @Test
    fun `Unsure is accepted only as a complete harmless reply`() {
        listOf("Unsure", " unsure ", "\"Unsure\"", "Unsure.").forEach { reply ->
            val result = CategorySuggestionRules.parse(reply, 2, categories)
            assertTrue(result.unsure)
            assertNull(result.categoryId)
        }
        val error = runCatching {
            CategorySuggestionRules.parse("I am Unsure about Food", 2, categories)
        }.exceptionOrNull()
        assertTrue(error is CategorySuggestionException)
    }

    @Test
    fun `prompt supplies income or expense and grammar permits Unsure`() {
        val prompt = CategorySuggestionRules.prompt(row(2), categories)
        val grammar = CategorySuggestionRules.grammar(categories)

        assertTrue(prompt.contains("Income (money in)"))
        assertTrue(prompt.contains("type is income"))
        assertTrue(prompt.contains("or exactly Unsure"))
        // The grammar represents each code point as a quoted literal.
        assertTrue(grammar.contains("\"U\""))
        assertTrue(grammar.contains("\"s\""))
        assertFalse(grammar.contains("Income (money in)"))
    }

    @Test
    fun `applying Unsure clears only an included draft category`() {
        val rows = listOf(row(2), row(4, included = false))
        val result = CategorySuggestionRules.applySuggestions(
            rows,
            listOf(CategorySuggestion(2, null, unsure = true), CategorySuggestion(4, null, unsure = true))
        )

        assertNull(result[0].categoryId)
        assertEquals(5L, result[1].categoryId)
    }
}
