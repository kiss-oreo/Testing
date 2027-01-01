package io.github.kissoreo.paiseledger.domain

import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CategoryNameDraftTest {
    private fun draft() = CategoryNameDraft(
        proposals = listOf(
            CategoryNameProposal("food", "Food", setOf(1, 2)),
            CategoryNameProposal("bill", "Bill", setOf(3)),
            CategoryNameProposal("travel", "Travel", setOf(4))
        ),
        rowSources = mapOf(
            1 to CategorySuggestionOrigin.RULE,
            2 to CategorySuggestionOrigin.RULE,
            3 to CategorySuggestionOrigin.AI,
            4 to CategorySuggestionOrigin.AI
        )
    )

    @Test
    fun `tick rename remove and merge only edit the draft`() {
        val original = draft()
        val renamed = original.update("food", "Meals")
        assertEquals("Meals", renamed.proposals.first { it.id == "food" }.name)
        assertEquals(
            original.proposals.first { it.id == "food" }.rowNumbers,
            renamed.proposals.first { it.id == "food" }.rowNumbers
        )

        val unticked = renamed.toggle("bill")
        assertFalse(unticked.proposals.first { it.id == "bill" }.selected)
        assertEquals(3, unticked.rowCount)

        val merged = unticked.merge("food", "travel")
        val travel = merged.proposals.single { it.id == "travel" }
        assertEquals(setOf(1, 2, 4), travel.rowNumbers)
        assertEquals(3, travel.rowCount)
        assertEquals(CategorySuggestionOrigin.RULE, merged.sources[1])
        assertEquals(CategorySuggestionOrigin.AI, merged.sources[4])

        val removed = merged.remove("bill")
        assertTrue(removed.proposals.none { it.id == "bill" })
        assertTrue(3 in removed.unassignedRowNumbers)
        assertEquals(original.rowSources, removed.sources)
    }

    @Test
    fun `cancelling a draft keeps every review row unchanged`() {
        val row = CsvReviewRow(
            rowNumber = 1,
            transaction = CsvTransaction(
                amountPaise = 100_000L,
                kind = TransactionKind.EXPENSE,
                description = "Fake narration",
                occurredOn = LocalDate.of(2026, 1, 15)
            )
        )
        val state = CsvImportState(rows = listOf(row), categoryNameDraft = draft())

        val cancelled = state.cancelCategoryNameDraft()

        assertNull(cancelled.categoryNameDraft)
        assertEquals(state.rows, cancelled.rows)
        assertFalse(cancelled.isSuggesting)
    }

    @Test
    fun `merging two selected names preserves every row exactly once`() {
        val merged = draft().merge("bill", "food")

        assertEquals(
            setOf(1, 2, 3),
            merged.proposals.single { it.id == "food" }.rowNumbers
        )
        assertEquals(3, merged.proposals.single { it.id == "food" }.rowCount)
        assertEquals(4, merged.rowCount)
        assertEquals(draft().rowSources, merged.sources)
        assertEquals(4, merged.proposals.flatMap { it.rowNumbers }.distinct().size)
    }
}
