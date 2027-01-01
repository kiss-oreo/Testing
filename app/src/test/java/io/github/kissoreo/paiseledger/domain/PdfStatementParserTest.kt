package io.github.kissoreo.paiseledger.domain

import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class PdfMoneyParserTest {
    @Test
    fun `parses Indian and conventional grouping without floating point`() {
        assertEquals(12_345_678L, PdfMoneyParser.parseInrPaise("₹1,23,456.78"))
        assertEquals(123_456_789L, PdfMoneyParser.parseInrPaise("₹12,34,567.89"))
        assertEquals(123_456L, PdfMoneyParser.parseInrPaise("1,234.56"))
        assertEquals(-2_000L, PdfMoneyParser.parseInrPaise("(₹20.00)"))
        assertNull(PdfMoneyParser.parseInrPaise("12,34,56"))
        assertNull(PdfMoneyParser.parseInrPaise("not money"))
    }

    @Test
    fun `parses strict statement dates`() {
        assertEquals(LocalDate.of(2026, 1, 16), PdfMoneyParser.parseDate("16-01-2026"))
        assertEquals(LocalDate.of(2026, 1, 16), PdfMoneyParser.parseDate("Jan 16, 2026"))
        assertNull(PdfMoneyParser.parseDate("31-02-2026"))
    }
}

class PdfStatementParserTest {
    private data class Cell(val text: String, val x: Float)
    private data class Row(val y: Float, val cells: List<Cell>)

    private fun row(y: Float, vararg cells: Pair<String, Float>): Row =
        Row(y, cells.map { Cell(it.first, it.second) })

    private fun page(number: Int, vararg rows: Row): PdfTextPage = PdfTextPage(
        number = number,
        glyphs = rows.flatMap { row ->
            row.cells.map { cell ->
                PdfGlyph(
                    text = cell.text,
                    x = cell.x,
                    y = row.y,
                    width = cell.text.length * 5f,
                    height = 10f
                )
            }
        }
    )

    private fun document(vararg pages: PdfTextPage) = PdfTextDocument(pages.toList())

    private fun canaraHeader(page: Int, y: Float = 20f) = row(
        y,
        "Date" to 20f,
        "Particulars" to 100f,
        "Deposits" to 300f,
        "Withdrawals" to 400f,
        "Balance" to 500f
    )

    @Test
    fun `canara handles pages opening balance multiline and negative balances`() {
        val result = PdfStatementParser.parse(
            document(
                page(
                    1,
                    canaraHeader(1),
                    row(40f, "15-01-2026" to 20f, "Opening Balance" to 100f, "₹1,00,000.00" to 500f),
                    row(55f, "16-01-2026" to 20f, "Fake merchant" to 100f, "₹1,20,000.00" to 400f, "-₹20,000.00" to 500f),
                    row(70f, "Chq: FAKE-123" to 100f)
                ),
                page(
                    2,
                    canaraHeader(2),
                    row(40f, "17-01-2026" to 20f, "Fake refund" to 100f, "₹5,000.00" to 300f, "-₹15,000.00" to 500f)
                )
            ),
            PdfBank.CANARA
        )

        assertEquals(2, result.transactions.size)
        assertTrue(result.unreadableRows.isEmpty())
        assertEquals(TransactionKind.EXPENSE, result.transactions[0].kind)
        assertEquals(12_000_000L, result.transactions[0].amountPaise)
        assertEquals(-2_000_000L, result.transactions[0].balancePaise)
        assertTrue(result.transactions[0].description.contains("Chq: FAKE-123"))
        assertEquals(TransactionKind.INCOME, result.transactions[1].kind)
        assertTrue(result.balanceWarnings.isEmpty())
        assertEquals(2, result.reviewRows().size)
    }

    @Test
    fun `axis uses positioned debit credit and ignores cheque number`() {
        val result = PdfStatementParser.parse(
            document(
                page(
                    1,
                    row(
                        20f,
                        "Tran Date" to 20f,
                        "Chq No" to 90f,
                        "Particulars" to 160f,
                        "Debit" to 320f,
                        "Credit" to 420f,
                        "Balance" to 520f,
                        "Init. Br." to 620f
                    ),
                    row(40f, "16-01-2026" to 20f, "12345" to 90f, "Fake bill" to 160f, "₹1,000.00" to 320f, "₹9,000.00" to 520f),
                    row(55f, "17-01-2026" to 20f, "12346" to 90f, "Fake salary" to 160f, "₹2,000.00" to 420f, "₹11,000.00" to 520f)
                )
            ),
            PdfBank.AXIS
        )

        assertEquals(2, result.transactions.size)
        assertEquals(TransactionKind.EXPENSE, result.transactions[0].kind)
        assertEquals(TransactionKind.INCOME, result.transactions[1].kind)
        assertEquals(100_000L, result.transactions[0].amountPaise)
        assertTrue(result.transactions[0].description.contains("Fake bill"))
        // Cheque references stay as narration; they are not parsed as amounts.
        assertTrue(result.transactions[0].description.contains("12345"))
        assertFalse(result.transactions[0].description.contains("₹1,000.00"))
        assertTrue(result.balanceWarnings.isEmpty())
    }

    @Test
    fun `phonepe reads names directions references and repeated utr`() {
        val result = PdfStatementParser.parse(
            document(
                page(
                    1,
                    row(20f, "Jan 16, 2026" to 20f, "Paid to Fake Merchant" to 120f),
                    row(35f, "DEBIT ₹1,23,456.78" to 120f),
                    row(50f, "Transaction ID: FAKE-TXN-123" to 120f),
                    row(65f, "UTR: FAKE-UTR-123456" to 120f),
                    row(80f, "Feb 02, 2026" to 20f, "Received from Fake Sender" to 120f),
                    row(95f, "CREDIT ₹2,000.00" to 120f),
                    row(110f, "Transaction ID: FAKE-TXN-456" to 120f),
                    row(125f, "UTR: FAKE-UTR-123456" to 120f)
                )
            ),
            PdfBank.PHONEPE
        )

        assertEquals(2, result.transactions.size)
        assertEquals(TransactionKind.EXPENSE, result.transactions[0].kind)
        assertEquals(TransactionKind.INCOME, result.transactions[1].kind)
        assertEquals(12_345_678L, result.transactions[0].amountPaise)
        assertTrue(result.transactions[0].description.contains("Fake Merchant"))
        assertEquals("FAKE-UTR-123456", result.transactions[0].utr)
        val aiPrompt = CategorySuggestionRules.prompt(
            result.reviewRows().first(),
            listOf(CategoryChoice(1L, "Fake category"))
        )
        assertFalse(aiPrompt.contains("Jan 16, 2026"))
        assertFalse(aiPrompt.contains("1,23,456.78"))
        assertFalse(aiPrompt.contains("FAKE-TXN-123"))
        assertFalse(aiPrompt.contains("FAKE-UTR-123456"))
        assertEquals(1, result.duplicateWarnings.size)
        val rows = result.reviewRows()
        assertTrue(rows[0].duplicate == false)
        assertTrue(rows[1].duplicate)
        assertFalse(rows[1].included)
    }

    @Test
    fun `phonepe reference punctuation and positioned dates stay out of descriptions`() {
        val result = PdfStatementParser.parse(
            document(
                page(
                    1,
                    row(
                        20f,
                        "PhonePe" to 0f,
                        "Jan 16, 2026" to 100f,
                        "Paid to Fake Shop" to 240f
                    ),
                    row(35f, "DEBIT ₹10.00" to 120f),
                    row(50f, "Transaction ID. T000123" to 120f),
                    row(65f, "UTR FAKE-UTR-123456" to 120f)
                ),
                page(
                    2,
                    row(20f, "Feb 02, 2026" to 20f, "Received from Fake Sender" to 120f),
                    row(35f, "CREDIT ₹20.00" to 120f),
                    row(50f, "Transaction ID T000456" to 120f),
                    row(65f, "UTR. FAKE-UTR-654321" to 120f)
                )
            ),
            PdfBank.PHONEPE
        )

        assertEquals(2, result.transactions.size)
        assertEquals(2, result.rowsFound)
        assertEquals(0, result.rowsUnreadable)
        assertEquals("Paid to Fake Shop", result.transactions[0].description)
        assertEquals("Received from Fake Sender", result.transactions[1].description)
        assertEquals("T000123", result.transactions[0].transactionId)
        assertEquals("T000456", result.transactions[1].transactionId)
        assertEquals("FAKE-UTR-123456", result.transactions[0].utr)
        assertEquals("FAKE-UTR-654321", result.transactions[1].utr)
        assertTrue(result.transactions.all { it.warning == null })
        assertTrue(result.transactions.all { !it.description.contains("Transaction ID") })
        assertTrue(result.transactions.all { !it.description.contains("UTR") })
        val reviewRows = result.reviewRows()
        assertEquals("T000123", reviewRows[0].transactionId)
        assertEquals("FAKE-UTR-123456", reviewRows[0].reference)
        assertEquals("T000456", reviewRows[1].transactionId)
        assertEquals("FAKE-UTR-654321", reviewRows[1].reference)
    }

    @Test
    fun `phonepe warns only when both references are missing`() {
        val result = PdfStatementParser.parse(
            document(
                page(
                    1,
                    row(20f, "Jan 16, 2026" to 20f, "Paid to Fake One" to 120f),
                    row(35f, "DEBIT ₹1.00" to 120f),
                    row(50f, "Transaction ID: T000001" to 120f)
                ),
                page(
                    2,
                    row(20f, "Jan 17, 2026" to 20f, "Paid to Fake Two" to 120f),
                    row(35f, "DEBIT ₹2.00" to 120f),
                    row(50f, "UTR: FAKE-UTR-200001" to 120f)
                ),
                page(
                    3,
                    row(20f, "Jan 18, 2026" to 20f, "Paid to Fake Three" to 120f),
                    row(35f, "DEBIT ₹3.00" to 120f)
                )
            ),
            PdfBank.PHONEPE
        )

        assertEquals(3, result.transactions.size)
        assertNull(result.transactions[0].warning)
        assertNull(result.transactions[1].warning)
        assertTrue(result.transactions[2].warning.orEmpty().contains("both missing"))
        assertEquals("T000001", result.transactions[0].transactionId)
        assertEquals("FAKE-UTR-200001", result.transactions[1].utr)
        assertTrue(result.transactions.all { !it.description.contains("T00000") })
    }

    @Test
    fun `phonepe accounts for readable and unreadable rows on every page`() {
        val result = PdfStatementParser.parse(
            document(
                page(
                    1,
                    row(20f, "Jan 16, 2026" to 20f, "Paid to Fake Good One" to 120f),
                    row(35f, "DEBIT ₹10.00" to 120f),
                    row(50f, "Transaction ID: T000101" to 120f),
                    row(65f, "UTR: FAKE-UTR-100001" to 120f),
                    row(80f, "Jan 17, 2026" to 20f, "Paid to Fake Broken One" to 120f),
                    row(95f, "DEBIT" to 120f),
                    row(110f, "Transaction ID: T000102" to 120f)
                ),
                page(
                    2,
                    row(20f, "Jan 18, 2026" to 20f, "Received from Fake Good Two" to 120f),
                    row(35f, "CREDIT ₹20.00" to 120f),
                    row(50f, "Transaction ID: T000201" to 120f),
                    row(65f, "UTR: FAKE-UTR-200001" to 120f),
                    row(80f, "Jan 19, 2026" to 20f, "Received from Fake Broken Two" to 120f),
                    row(95f, "CREDIT" to 120f),
                    row(110f, "UTR: FAKE-UTR-200002" to 120f)
                )
            ),
            PdfBank.PHONEPE
        )

        assertEquals(2, result.transactions.size)
        assertEquals(2, result.unreadableRows.size)
        assertEquals(4, result.rowsFound)
        assertEquals(2, result.rowsUnreadable)
        assertEquals(listOf(1, 2), result.unreadableRows.map { it.page })
        assertEquals(4, result.reviewRows().size)
        assertEquals(2, result.reviewRows().count { it.unreadable })
    }

    @Test
    fun `phonepe page boundary does not absorb an undated next page row`() {
        val result = PdfStatementParser.parse(
            document(
                page(
                    1,
                    row(20f, "Jan 16, 2026" to 20f, "Paid to Fake Page One" to 120f),
                    row(35f, "DEBIT ₹10.00" to 120f),
                    row(50f, "Transaction ID: T000301" to 120f),
                    row(65f, "UTR: FAKE-UTR-300001" to 120f)
                ),
                page(
                    2,
                    row(20f, "Paid to Fake Undated" to 120f),
                    row(35f, "DEBIT ₹5.00" to 120f)
                )
            ),
            PdfBank.PHONEPE
        )

        assertEquals(1, result.transactions.size)
        assertEquals(1, result.unreadableRows.size)
        assertEquals(2, result.unreadableRows.single().page)
        assertEquals(2, result.rowsFound)
        assertEquals(1, result.rowsUnreadable)
    }

    @Test
    fun `unreadable row is reviewable excluded and rejected by AI prompt`() {
        val result = PdfStatementParser.parse(
            document(
                page(
                    1,
                    canaraHeader(1),
                    row(40f, "16-01-2026" to 20f, "Fake unreadable row" to 100f),
                    row(55f, "17-01-2026" to 20f, "Fake valid row" to 100f, "₹10.00" to 300f, "₹90.00" to 500f)
                )
            ),
            PdfBank.CANARA
        )

        assertEquals(1, result.unreadableRows.size)
        val rows = result.reviewRows()
        assertEquals(2, rows.size)
        val unreadable = rows.first { it.unreadable }
        assertFalse(unreadable.included)
        assertTrue(unreadable.displayAmountText.isEmpty())
        assertThrows(IllegalArgumentException::class.java) {
            CategorySuggestionRules.prompt(unreadable, listOf(CategoryChoice(1L, "Fake")))
        }
    }

    @Test
    fun `balance mismatch is a warning not an automatic deletion`() {
        val result = PdfStatementParser.parse(
            document(
                page(
                    1,
                    canaraHeader(1),
                    row(40f, "16-01-2026" to 20f, "Fake one" to 100f, "₹10.00" to 300f, "₹90.00" to 500f),
                    row(55f, "17-01-2026" to 20f, "Fake two" to 100f, "₹5.00" to 400f, "₹80.00" to 500f)
                )
            ),
            PdfBank.CANARA
        )

        assertEquals(2, result.transactions.size)
        assertEquals(1, result.balanceWarnings.size)
        assertTrue(result.transactions.any { it.warning?.contains("Running balance") == true })
        assertEquals(2, result.reviewRows().count { it.included })
    }

    @Test
    fun `opening balance anchors checks without becoming a transaction`() {
        val result = PdfStatementParser.parse(
            document(
                page(
                    1,
                    canaraHeader(1),
                    row(40f, "15-01-2026" to 20f, "Opening Balance" to 100f, "₹100.00" to 500f),
                    row(55f, "16-01-2026" to 20f, "Fake deposit" to 100f, "₹10.00" to 300f, "₹999.00" to 500f)
                )
            ),
            PdfBank.CANARA
        )

        assertEquals(1, result.transactions.size)
        assertTrue(result.unreadableRows.isEmpty())
        assertEquals(1, result.balanceWarnings.size)
        assertEquals(1, result.reviewRows().size)
    }

    @Test
    fun `invalid calendar date stays unreadable for review`() {
        val result = PdfStatementParser.parse(
            document(
                page(
                    1,
                    canaraHeader(1),
                    row(40f, "31-02-2026" to 20f, "Fake bad date" to 100f, "₹10.00" to 300f, "₹90.00" to 500f)
                )
            ),
            PdfBank.CANARA
        )

        assertTrue(result.transactions.isEmpty())
        assertEquals(1, result.unreadableRows.size)
        assertEquals("31-02-2026", result.unreadableRows.single().dateText)
        assertFalse(result.reviewRows().single().included)
    }

    @Test
    fun `duplicate utr can be checked against saved references`() {
        val rows = listOf(
            CsvReviewRow(
                1,
                CsvTransaction(100L, kind = TransactionKind.EXPENSE, description = "Fake one", occurredOn = LocalDate.of(2026, 1, 1)),
                reference = "FAKE-UTR-123456"
            ),
            CsvReviewRow(
                2,
                CsvTransaction(200L, kind = TransactionKind.INCOME, description = "Fake two", occurredOn = LocalDate.of(2026, 1, 2)),
                reference = "FAKE-UTR-123456"
            )
        )
        val marked = CsvDuplicates.mark(rows, emptyList())
        assertFalse(marked[0].duplicate)
        assertTrue(marked[1].duplicate)
        assertFalse(marked[1].included)
    }
}
