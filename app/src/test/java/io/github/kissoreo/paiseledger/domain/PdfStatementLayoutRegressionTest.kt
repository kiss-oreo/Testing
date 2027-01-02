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
    fun `axis merged debit balance and branch cell remains one expense`() {
        val result = PdfStatementParser.parse(
            document(
                page(
                    1,
                    axisHeader(),
                    row(35f, cell("15-01-2026", 20f), cell("Opening Balance", 160f), cell("10.00", 480f)),
                    row(
                        50f,
                        cell("16-01-2026", 20f),
                        cell("12345", 90f),
                        cell("Fake debit", 160f),
                        cell("2.00 8.00 1595", 300f, width = 200f)
                    ),
                    row(65f, cell("Closing Balance", 160f), cell("8.00", 480f))
                )
            ),
            PdfBank.AXIS
        )

        assertEquals(1, result.transactions.size)
        assertEquals(0, result.unreadableRows.size)
        assertEquals(1, result.rowsFound)
        assertEquals(1, result.rowsRead)
        val transaction = result.transactions.single()
        assertEquals(TransactionKind.EXPENSE, transaction.kind)
        assertEquals(200L, transaction.amountPaise)
        assertEquals(800L, transaction.balancePaise)
        assertEquals(1_000L, result.reconciliation?.openingBalancePaise)
        assertEquals(0L, result.reconciliation?.creditsPaise)
        assertEquals(200L, result.reconciliation?.debitsPaise)
        assertEquals(800L, result.reconciliation?.closingBalancePaise)
        assertEquals(true, result.reconciliation?.matches)
    }

    @Test
    fun `axis separate conflicting directional cells stay unreadable`() {
        val result = PdfStatementParser.parse(
            document(
                page(
                    1,
                    axisHeader(),
                    row(
                        40f,
                        cell("16-01-2026", 20f),
                        cell("Fake ambiguous row", 160f),
                        cell("2.00", 300f),
                        cell("3.00", 380f),
                        cell("8.00", 480f)
                    )
                )
            ),
            PdfBank.AXIS
        )

        assertEquals(0, result.transactions.size)
        assertEquals(1, result.unreadableRows.size)
        assertEquals(1, result.rowsFound)
        assertEquals(0, result.rowsRead)
    }

    @Test
    fun `axis UPI row keeps payee and remark but not references or timestamp`() {
        val result = PdfStatementParser.parse(
            document(
                page(
                    1,
                    axisHeader(),
                    row(
                        40f,
                        cell("16-01-2026", 20f),
                        cell("12345", 90f),
                        cell("UPI/123456789012/Fake Payee/restaurant/2026-01-16 10:19:00", 160f),
                        cell("10.00", 380f),
                        cell("10.00", 480f)
                    ),
                    row(55f, cell("Transaction ID: T000123", 160f)),
                    row(70f, cell("UTR: FAKE-UTR-123456", 160f))
                )
            ),
            PdfBank.AXIS
        )

        val transaction = result.transactions.single()
        assertEquals(0, result.unreadableRows.size)
        assertTrue(transaction.description.contains("Fake Payee"))
        assertTrue(transaction.description.contains("restaurant"))
        assertFalse(transaction.description.contains("123456789012"))
        assertFalse(transaction.description.contains("2026-01-16"))
        assertFalse(transaction.description.contains("10:19:00"))
        assertFalse(transaction.description.contains("T000123"))
        assertFalse(transaction.description.contains("FAKE-UTR-123456"))
        assertEquals("T000123", transaction.transactionId)
        assertEquals("FAKE-UTR-123456", transaction.utr)
    }

    @Test
    fun `axis reads all 162 multiline rows with merged numeric cells`() {
        val rows = mutableListOf(
            axisHeader(),
            row(35f, cell("15-01-2026", 20f), cell("Opening Balance", 160f), cell(".00", 480f))
        )
        repeat(162) { index ->
            val y = 50f + index * 40f
            val balance = fakeAmount((index + 1) * 1_019L)
            rows += row(y, cell("Fake merchant", 160f))
            rows += row(y + 8f, cell("remark line one", 160f))
            rows += row(
                y + 16f,
                cell("16-01-2026", 20f),
                cell("12345", 90f),
                cell("remark line two", 160f),
                cell("10.19 $balance 1595", 380f, width = 200f)
            )
        }
        val closing = fakeAmount(162 * 1_019L)
        rows += row(50f + 162 * 40f + 10f, cell("Closing Balance", 160f), cell(closing, 480f))

        val result = PdfStatementParser.parse(
            document(page(1, *rows.toTypedArray())),
            PdfBank.AXIS
        )

        assertEquals(162, result.transactions.size)
        assertEquals(0, result.unreadableRows.size)
        assertEquals(162, result.rowsFound)
        assertEquals(162, result.rowsRead)
        assertEquals(0, result.rowsUnreadable)
        assertEquals(165_078L, result.reconciliation?.creditsPaise)
        assertEquals(0L, result.reconciliation?.debitsPaise)
        assertEquals(165_078L, result.reconciliation?.closingBalancePaise)
        assertEquals(true, result.reconciliation?.matches)
        assertTrue(result.balanceWarnings.isEmpty())
    }

    @Test
    fun `axis reads 162 merged debit rows without false unreadable rows`() {
        val openingPaise = 200_000L
        val rows = mutableListOf(
            axisHeader(),
            row(35f, cell("15-01-2026", 20f), cell("Opening Balance", 160f), cell("2,000.00", 480f))
        )
        repeat(162) { index ->
            val y = 50f + index * 40f
            val balance = fakeAmount(openingPaise - (index + 1) * 1_019L)
            rows += row(y, cell("Fake merchant", 160f))
            rows += row(y + 8f, cell("remark line one", 160f))
            rows += row(
                y + 16f,
                cell("16-01-2026", 20f),
                cell("12345", 90f),
                cell("remark line two", 160f),
                cell("10.19 $balance 1595", 300f, width = 200f)
            )
        }
        val closing = fakeAmount(openingPaise - 162 * 1_019L)
        rows += row(50f + 162 * 40f + 10f, cell("Closing Balance", 160f), cell(closing, 480f))

        val result = PdfStatementParser.parse(
            document(page(1, *rows.toTypedArray())),
            PdfBank.AXIS
        )

        assertEquals(162, result.transactions.size)
        assertEquals(0, result.unreadableRows.size)
        assertEquals(162, result.rowsFound)
        assertEquals(162, result.rowsRead)
        assertEquals(0, result.rowsUnreadable)
        assertEquals(0L, result.reconciliation?.creditsPaise)
        assertEquals(165_078L, result.reconciliation?.debitsPaise)
        assertEquals(200_000L, result.reconciliation?.openingBalancePaise)
        assertEquals(34_922L, result.reconciliation?.closingBalancePaise)
        assertEquals(true, result.reconciliation?.matches)
        assertTrue(result.balanceWarnings.isEmpty())
    }

    @Test
    fun `canara metadata and balance rows are not transactions or unreadable`() {
        val result = canaraWithClosing("8.00")

        assertEquals(2, result.transactions.size)
        assertEquals(0, result.unreadableRows.size)
        assertEquals(2, result.rowsFound)
        assertEquals(2, result.rowsRead)
        assertEquals(0, result.rowsUnreadable)
        assertEquals(0L, result.reconciliation?.openingBalancePaise)
        assertEquals(1_000L, result.reconciliation?.creditsPaise)
        assertEquals(200L, result.reconciliation?.debitsPaise)
        assertEquals(800L, result.reconciliation?.closingBalancePaise)
        assertEquals(true, result.reconciliation?.matches)
        assertTrue(result.reviewRows().none { it.unreadable })
    }

    @Test
    fun `canara reconciliation reports a mismatch without deleting rows`() {
        val result = canaraWithClosing("9.00")

        assertEquals(2, result.transactions.size)
        assertEquals(0, result.unreadableRows.size)
        assertEquals(false, result.reconciliation?.matches)
        assertTrue(result.reconciliation?.displayText().orEmpty().contains("NO"))
        assertEquals(2, result.reviewRows().count { it.included })
    }

    private fun fakeAmount(paise: Long): String {
        val rupees = paise / 100L
        val fraction = (paise % 100L).toString().padStart(2, '0')
        return "$rupees.$fraction"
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
                row(
                    72f,
                    cell("17-01-2026", 20f),
                    cell("Fake withdrawal", 100f),
                    cell("2.00", 400f),
                    cell("8.00", 500f)
                ),
                row(84f, cell("Closing Balance", 100f), cell(closing, 500f)),
                row(92f, cell("Account No: FAKE123", 100f)),
                row(100f, cell("Phone: 9876543210", 100f))
            )
        ),
        PdfBank.CANARA
    )
}
