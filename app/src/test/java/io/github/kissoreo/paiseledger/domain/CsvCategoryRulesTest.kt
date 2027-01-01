package io.github.kissoreo.paiseledger.domain

import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CsvCategoryRulesTest {
    private fun row(
        rowNumber: Int,
        categoryId: Long?,
        included: Boolean = true
    ) = CsvReviewRow(
        rowNumber = rowNumber,
        categoryId = categoryId,
        included = included,
        transaction = CsvTransaction(
            amountPaise = 100_000L,
            kind = TransactionKind.EXPENSE,
            description = "Fake row $rowNumber",
            occurredOn = LocalDate.of(2026, 1, 15)
        )
    )

    @Test
    fun `apply to all selected rows can be overridden per row afterwards`() {
        val rows = listOf(row(2, null), row(3, null), row(4, 7L, included = false))

        val applied = CsvCategoryRules.applyToSelected(rows, 5L)
        assertEquals(listOf(5L, 5L, 7L), applied.map { it.categoryId })

        val overridden = CsvCategoryRules.assign(applied, 2, 9L)
        assertEquals(9L, overridden[0].categoryId)
        assertEquals(5L, overridden[1].categoryId)
        assertEquals(7L, overridden[2].categoryId)
    }

    @Test
    fun `missing category rows include only selected rows`() {
        val rows = listOf(
            row(2, null),
            row(3, null, included = false),
            row(4, 0L),
            row(5, 6L)
        )

        assertEquals(listOf(2, 4), CsvCategoryRules.missingCategoryRows(rows))
    }

    @Test
    fun `invalid category rows exclude missing and unselected rows`() {
        val rows = listOf(
            row(2, 6L),
            row(3, 6L, included = false),
            row(4, null),
            row(5, 5L)
        )

        assertEquals(listOf(2), CsvCategoryRules.invalidCategoryRows(rows, setOf(5L)))
    }

    @Test
    fun `a row category can be cleared for validation`() {
        val rows = CsvCategoryRules.assign(listOf(row(2, 5L)), 2, null)

        assertEquals(listOf(2), CsvCategoryRules.missingCategoryRows(rows))
    }

    private fun shopRow(
        rowNumber: Int,
        description: String,
        included: Boolean = true
    ) = row(rowNumber, null, included).copy(
        transaction = row(rowNumber, null).transaction.copy(description = description)
    )

    @Test
    fun `same shop offer ignores reference IDs and applies only after confirmation`() {
        val rows = listOf(
            shopRow(2, "Paid to Fake Shop | Transaction ID: T000123"),
            shopRow(3, "Paid to Fake Shop | Transaction ID. T000456"),
            shopRow(4, "Paid to Other Shop | Transaction ID: T000789"),
            shopRow(5, "Paid to Fake Shop | Transaction ID: T000111", included = false)
        )
        val assigned = CsvCategoryRules.assign(rows, 2, 5L)

        val offer = CsvCategoryRules.sameShopCategoryOffer(assigned, 2, 5L)

        assertEquals(listOf(3), offer?.rowNumbers)
        assertEquals("Fake Shop", offer?.shopName)
        val applied = CsvCategoryRules.applyToSameShop(assigned, requireNotNull(offer))
        assertEquals(listOf(5L, 5L, null, null), applied.map { it.categoryId })
        assertTrue(applied[3].categoryId == null)
    }

    @Test
    fun `same shop offer is absent for unrelated or unreadable rows`() {
        val unrelated = listOf(
            shopRow(2, "Paid to Fake Shop"),
            shopRow(3, "Paid to Other Shop")
        )
        assertNull(CsvCategoryRules.sameShopCategoryOffer(unrelated, 2, 5L))

        val unreadable = shopRow(3, "Paid to Fake Shop").copy(
            unreadable = true,
            included = false
        )
        val rows = listOf(shopRow(2, "Paid to Fake Shop"), unreadable)
        assertNull(CsvCategoryRules.sameShopCategoryOffer(rows, 2, 5L))
    }
}
