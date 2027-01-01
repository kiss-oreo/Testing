package io.github.kissoreo.paiseledger.domain

import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CategoryNameConfirmationRulesTest {
    private fun row(
        rowNumber: Int,
        kind: TransactionKind = TransactionKind.EXPENSE
    ) = CsvReviewRow(
        rowNumber = rowNumber,
        transaction = CsvTransaction(
            amountPaise = 100_000L,
            kind = kind,
            description = "Fake narration $rowNumber",
            occurredOn = LocalDate.of(2026, 1, 15)
        )
    )

    private fun draft() = CategoryNameDraft(
        proposals = listOf(
            CategoryNameProposal("food", "Food", setOf(1, 2)),
            CategoryNameProposal("travel", "Travel", setOf(3))
        ),
        rowSources = mapOf(
            1 to CategorySuggestionOrigin.RULE,
            2 to CategorySuggestionOrigin.RULE,
            3 to CategorySuggestionOrigin.AI,
            4 to CategorySuggestionOrigin.RULE
        )
    )

    @Test
    fun `confirmation applies rule rows keeps AI check and counts actual rows`() {
        val rows = listOf(row(1), row(2), row(3), row(4))
        val draft = draft()
        val resolved = CategoryNameConfirmationRules.resolve(draft, rows, emptyList())

        val result = CategoryNameConfirmationRules.apply(
            rows,
            draft,
            resolved,
            mapOf("food" to 10L, "travel" to 11L)
        )

        assertEquals(10L, result.rows[0].categoryId)
        assertEquals(10L, result.rows[1].categoryId)
        assertNull(result.rows[2].categoryId)
        assertEquals(11L, result.rows[2].aiProposal?.categoryId)
        assertTrue(result.rows[2].isAiCheck)
        assertNull(result.rows[3].categoryId)
        assertTrue(!result.rows[3].isAiCheck)
        assertEquals(3, result.matchedRowCount)
        assertEquals(1, result.aiCheckRowCount)
        assertEquals(1, result.unsureRowCount)
    }

    @Test
    fun `an equivalent existing category is reused`() {
        val rows = listOf(row(1))
        val draft = CategoryNameDraft(
            listOf(CategoryNameProposal("bill", "Bills", setOf(1)))
        )
        val categories = listOf(CategoryChoice(11L, "Bill"))

        val resolved = CategoryNameConfirmationRules.resolve(draft, rows, categories)
        val result = CategoryNameConfirmationRules.apply(
            rows,
            draft,
            resolved,
            mapOf("bill" to 11L)
        )

        assertEquals("Bill", resolved.single().name)
        assertEquals(11L, resolved.single().existingCategoryId)
        assertEquals(11L, result.rows.single().categoryId)
    }

    @Test
    fun `near duplicate ticked names must be merged before confirmation`() {
        val rows = listOf(row(1), row(2))
        val draft = CategoryNameDraft(
            listOf(
                CategoryNameProposal("bill", "Bill", setOf(1)),
                CategoryNameProposal("bills", "Bills", setOf(2))
            )
        )

        val error = runCatching {
            CategoryNameConfirmationRules.resolve(draft, rows, emptyList())
        }.exceptionOrNull()

        assertTrue(error is CategoryNameException)
        assertTrue(error?.message.orEmpty().contains("Merge"))
    }

    @Test
    fun `unticked and removed names create no assignment`() {
        val rows = listOf(row(1), row(2))
        val original = CategoryNameDraft(
            listOf(
                CategoryNameProposal("food", "Food", setOf(1)),
                CategoryNameProposal("travel", "Travel", setOf(2))
            )
        )
        val draft = original.toggle("food").remove("travel")

        val result = CategoryNameConfirmationRules.apply(rows, draft, emptyList(), emptyMap())

        assertEquals(0, result.matchedRowCount)
        assertTrue(result.rows.all { it.categoryId == null && !it.isAiCheck })
    }
}
