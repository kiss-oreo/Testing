package io.github.kissoreo.paiseledger.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Synthetic positioned text only; no real statement or reference data. */
class PdfStatementLayoutRegressionTest {
    private data class Cell(val text: String, val x: Float, val width: Float)
    private data class Row(val y: Float, val cells: List<Cell>)

    private fun cell(text: String, x: Float, width: Float? = null) = Cell(
        text = text,
        x = x,
        width = width ?: text.length * 5f
    )

    private fun row(y: Float, vararg cells: Cell) = Row(y, cells.toList())

    private fun page(number: Int, vararg rows: Row) = PdfTextPage(
        number = number,
        glyphs = rows.flatMap { row ->
            row.cells.map { cell ->
                PdfGlyph(
                    text = cell.text,
                    x = cell.x,
                    y = row.y,
                    width = cell.width,
                    height = 10f
                )
            }
        }
    )

    private fun document(vararg pages: PdfTextPage) = PdfTextDocument(pages.toList())

    private fun axisHeader(y: Float = 20f) = row(
        y,
        cell("Tran Date", 20f),
        cell("Chq No", 90f),
        cell("Particulars", 160f),
        cell("Debit", 300f),
        cell("Credit", 380f),
        cell("Balance", 480f),
        cell("Init. Br.", 600f)
    )

    private fun canaraHeader(y: Float = 20f) = row(
        y,
        cell("Date", 20f),
        cell("Particulars", 100f),
        cell("Deposits", 300f),
        cell("Withdrawals", 400f),
        cell("Balance", 500f)
    )

    @Test
    fun `axis merged right aligned cells and last line date stay one readable row`() {
        val result = PdfStatementParser.parse(
            document(
                page(
                    1,
                    axisHeader(),
                    row(
                        35f,
                        cell("15-01-2026", 20f),
                        cell("Opening Balance", 160f),
                        cell(".00", 480f)
                    ),
                    row(50f, cell("Fake merchant", 160f)),
                    row(62f, cell("remark line one", 160f)),
                    row(
                        75f,
                        cell("16-01-2026", 20f),
                        cell("12345", 90f),
                        cell("remark line two", 160f),
                        // One extracted cell, as on the phone; glyph/header
                        // positions still identify credit, balance and branch.
                        cell("10.19 10.19 1595", 380f, width = 200f)
                    ),
                    row(90f, cell("Closing Balance", 160f), cell("10.19", 480f))
                )
            ),
            PdfBank.AXIS
        )

        assertEquals(1, result.transactions.size)
        assertEquals(0, result.unreadableRows.size)
        assertEquals(1, result.rowsFound)
        assertEquals(1, result.rowsRead)
        assertEquals(0, result.rowsUnreadable)
        val transaction = result.transactions.single()
        assertEquals(TransactionKind.INCOME, transaction.kind)
        assertEquals(1_019L, transaction.amountPaise)
        assertEquals(1_019L, transaction.balancePaise)
        assertTrue(transaction.description.contains("Fake merchant"))
        assertTrue(transaction.description.contains("remark line one"))
        assertTrue(transaction.description.contains("remark line two"))
        assertFalse(transaction.description.contains("10.19"))
        assertFalse(transaction.description.contains("1595"))
        assertEquals(0L, result.reconciliation?.openingBalancePaise)
        assertEquals(1_019L, result.reconciliation?.creditsPaise)
        assertEquals(0L, result.reconciliation?.debitsPaise)
        assertEquals(1_019L, result.reconciliation?.closingBalancePaise)
        assertEquals(true, result.reconciliation?.matches)
        assertTrue(result.reconciliation?.displayText().orEmpty().contains("YES"))
    }

    @Test
    fun `canara metadata and balance rows are not transactions or unreadable`() {
        val result = canaraWithClosing("10.00")

        assertEquals(1, result.transactions.size)
        assertEquals(0, result.unreadableRows.size)
        assertEquals(1, result.rowsFound)
        assertEquals(1, result.rowsRead)
        assertEquals(0, result.rowsUnreadable)
        assertEquals(0L, result.reconciliation?.openingBalancePaise)
        assertEquals(1_000L, result.reconciliation?.creditsPaise)
        assertEquals(0L, result.reconciliation?.debitsPaise)
        assertEquals(1_000L, result.reconciliation?.closingBalancePaise)
        assertEquals(true, result.reconciliation?.matches)
        assertTrue(result.reviewRows().none { it.unreadable })
    }

    @Test
    fun `canara reconciliation reports a mismatch without deleting rows`() {
        val result = canaraWithClosing("9.00")

        assertEquals(1, result.transactions.size)
        assertEquals(0, result.unreadableRows.size)
        assertEquals(false, result.reconciliation?.matches)
        assertTrue(result.reconciliation?.displayText().orEmpty().contains("NO"))
        assertEquals(1, result.reviewRows().count { it.included })
    }

    private fun canaraWithClosing(closing: String): PdfStatementResult = PdfStatementParser.parse(
        document(
            page(
                1,
                canaraHeader(),
                row(30f, cell("Client: Fake Client", 100f)),
                row(38f, cell("Phone: 9876543210", 100f)),
                row(46f, cell("IFSC: FAKE0001234", 100f)),
                row(
                    54f,
                    cell("15-01-2026", 20f),
                    cell("Opening Balance", 100f),
                    cell(".00", 500f)
                ),
                row(
                    66f,
                    cell("16-01-2026", 20f),
                    cell("Fake deposit", 100f),
                    cell("10.00", 300f),
                    cell("10.00", 500f)
                ),
                row(78f, cell("Closing Balance", 100f), cell(closing, 500f)),
                row(86f, cell("Account No: FAKE123", 100f)),
                row(94f, cell("Phone: 9876543210", 100f))
            )
        ),
        PdfBank.CANARA
    )
}
