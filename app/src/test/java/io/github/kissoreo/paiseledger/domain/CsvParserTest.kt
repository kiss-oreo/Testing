package io.github.kissoreo.paiseledger.domain

import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class CsvParserTest {
    @Test
    fun `parses Indian grouped debit amount and quoted narration`() {
        val rows = CsvParser.parse(
            "Date,Description,Debit,Credit\n" +
                "15/01/2026,\"UPI/IMPS/NEFT fake merchant, test\",\"1,23,456.78\",\n"
        )

        assertEquals(1, rows.size)
        val transaction = rows.single().transaction
        assertEquals(12_345_678L, transaction.amountPaise)
        assertEquals(TransactionKind.EXPENSE, transaction.kind)
        assertEquals(LocalDate.of(2026, 1, 15), transaction.occurredOn)
        assertEquals("UPI/IMPS/NEFT fake merchant, test", transaction.description)
        assertNull(rows.single().categoryId)
    }

    @Test
    fun `parses separate credit column and Dr Cr marker`() {
        val rows = CsvParser.parse(
            "Date,Narration,Amount,Dr/Cr\n" +
                "16/01/2026,NEFT fake sender,\"12,345.67\",Cr\n" +
                "17/01/2026,IMPS fake recipient,\"1,000.00\",Dr\n"
        )

        assertEquals(TransactionKind.INCOME, rows[0].transaction.kind)
        assertEquals(1_234_567L, rows[0].transaction.amountPaise)
        assertEquals(TransactionKind.EXPENSE, rows[1].transaction.kind)
        assertEquals(100_000L, rows[1].transaction.amountPaise)
    }

    @Test
    fun `parses suffix marker negative amount and bank date`() {
        val rows = CsvParser.parse(
            "Date,Details,Amount\n" +
                "17/01/2026,IMPS fake recipient,\"1,000.00 Dr\"\n" +
                "18/01/2026,UPI fake payment,-250.50\n" +
                "19 Jan 2026,NEFT fake credit,\"2,000.00\" Cr\n"
        )

        assertEquals(100_000L, rows[0].transaction.amountPaise)
        assertEquals(TransactionKind.EXPENSE, rows[0].transaction.kind)
        assertEquals(25_050L, rows[1].transaction.amountPaise)
        assertEquals(TransactionKind.EXPENSE, rows[1].transaction.kind)
        assertEquals(200_000L, rows[2].transaction.amountPaise)
        assertEquals(TransactionKind.INCOME, rows[2].transaction.kind)
        assertEquals(LocalDate.of(2026, 1, 19), rows[2].transaction.occurredOn)
    }

    @Test
    fun `handles BOM CRLF escaped quotes and embedded commas`() {
        val rows = CsvParser.parse(
            "\uFEFFDate,Description,Debit,Credit\r\n" +
                "20/01/2026,\"Fake \"\"quoted\"\" UPI, test\",\"1,000.00\",\r\n"
        )

        assertEquals("Fake \"quoted\" UPI, test", rows.single().transaction.description)
        assertEquals(100_000L, rows.single().transaction.amountPaise)
    }

    @Test
    fun `parses semicolon delimited plural bank columns`() {
        val rows = CsvParser.parse(
            "Date;Particulars;Withdrawals;Deposits;Balance\n" +
                "21/01/2026;Fake UPI payment;1,23,456.78;0.00;9,00,000.00\n" +
                "22/01/2026;Fake NEFT receipt;0.00;2,00,000.00;11,00,000.00\n"
        )

        assertEquals(2, rows.size)
        assertEquals(TransactionKind.EXPENSE, rows[0].transaction.kind)
        assertEquals(12_345_678L, rows[0].transaction.amountPaise)
        assertEquals(TransactionKind.INCOME, rows[1].transaction.kind)
        assertEquals(20_000_000L, rows[1].transaction.amountPaise)
    }

    @Test
    fun `prefers description when reference column comes first`() {
        val rows = CsvParser.parse(
            "Date (DD/MM/YYYY),Reference No.,Description,Amount (INR),Dr/Cr\n" +
                "23/01/2026,FAKE123,Fake UPI payment,100.00,Dr\n"
        )

        assertEquals("Fake UPI payment | FAKE123", rows.single().transaction.description)
        assertEquals(TransactionKind.EXPENSE, rows.single().transaction.kind)
    }

    @Test
    fun `reports original row number after a blank line`() {
        val error = assertThrows(CsvParseException::class.java) {
            CsvParser.parse("Date,Description,Debit\n\nnot-a-date,Fake row,100.00\n")
        }

        assertTrue(error.message.orEmpty().contains("Row 3"))
    }

    @Test
    fun `rejects ambiguous or invalid rows without echoing financial text`() {
        val ambiguous = assertThrows(CsvParseException::class.java) {
            CsvParser.parse("Date,Description,Amount\n22/01/2026,Fake ambiguous,100.00\n")
        }
        assertTrue(ambiguous.message.orEmpty().contains("Dr/Cr"))

        val invalid = assertThrows(CsvParseException::class.java) {
            CsvParser.parse("Date,Description,Amount\n23/01/2026,Fake secret,not-an-amount\n")
        }
        assertFalse(invalid.message.orEmpty().contains("Fake secret"))
    }

    @Test
    fun `rejects zero and conflicting direction markers`() {
        val zero = assertThrows(CsvParseException::class.java) {
            CsvParser.parse("Date,Description,Debit\n24/01/2026,Fake zero,0.00\n")
        }
        assertTrue(zero.message.orEmpty().contains("greater than zero"))

        val conflict = assertThrows(CsvParseException::class.java) {
            CsvParser.parse(
                "Date,Description,Debit,Credit\n" +
                    "25/01/2026,Fake conflict,100.00,200.00\n"
            )
        }
        assertTrue(conflict.message.orEmpty().contains("both debit and credit"))
    }
}
