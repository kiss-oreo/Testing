package io.github.kissoreo.paiseledger.data.local

import androidx.test.core.app.ApplicationProvider
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle
import com.tom_roush.pdfbox.pdmodel.encryption.AccessPermission
import com.tom_roush.pdfbox.pdmodel.encryption.StandardProtectionPolicy
import com.tom_roush.pdfbox.pdmodel.font.PDType1Font
import io.github.kissoreo.paiseledger.domain.PdfImportException
import io.github.kissoreo.paiseledger.domain.TransactionKind
import java.io.ByteArrayOutputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class PdfStatementImporterTest {
    private lateinit var importer: PdfStatementImporter

    @Before
    fun setUp() {
        importer = PdfStatementImporter(ApplicationProvider.getApplicationContext())
    }

    @Test
    fun `made up PDF bytes are extracted through positioned text`() {
        val result = importer.parse(madeUpCanaraPdf())

        assertEquals(2, result.transactions.size)
        assertEquals(TransactionKind.INCOME, result.transactions[0].kind)
        assertEquals(10_000L, result.transactions[0].amountPaise)
        assertEquals(TransactionKind.EXPENSE, result.transactions[1].kind)
        assertEquals(2_000L, result.transactions[1].amountPaise)
        assertTrue(result.balanceWarnings.isEmpty())
    }

    @Test
    fun `password is transient and wrong password is not echoed`() {
        val bytes = madeUpCanaraPdf(password = "fake-user")
        val error = assertThrows(PdfImportException::class.java) {
            importer.parse(bytes, "wrong-fake-password")
        }
        assertFalse(error.message.orEmpty().contains("wrong-fake-password"))

        val result = importer.parse(bytes, "fake-user")
        assertEquals(2, result.transactions.size)
        assertTrue(result.reviewRows().none { row ->
            row.sourceNote?.contains("fake-user") == true
        })
    }

    @Test
    fun `made up Axis PDF handles merged numbers and last line date`() {
        val result = importer.parse(madeUpAxisPdf())

        assertEquals(1, result.transactions.size)
        assertEquals(0, result.unreadableRows.size)
        assertEquals(1, result.rowsFound)
        assertEquals(1, result.rowsRead)
        assertEquals(1_019L, result.transactions.single().amountPaise)
        assertTrue(result.transactions.single().description.contains("Fake merchant"))
        assertTrue(result.transactions.single().description.contains("remark"))
        assertFalse(result.transactions.single().description.contains("1595"))
        assertEquals(true, result.reconciliation?.matches)
    }

    @Test
    fun `made up Axis PDF reads 162 merged multiline rows`() {
        val items = mutableListOf(
            Triple("Tran Date", 20f, 7000f),
            Triple("Chq No", 90f, 7000f),
            Triple("Particulars", 160f, 7000f),
            Triple("Debit", 300f, 7000f),
            Triple("Credit", 380f, 7000f),
            Triple("Balance", 450f, 7000f),
            Triple("Init. Br.", 520f, 7000f),
            Triple("15-01-2026", 20f, 6960f),
            Triple("Opening Balance", 160f, 6960f),
            Triple(".00", 450f, 6960f)
        )
        repeat(162) { index ->
            val y = 6920f - index * 40f
            val balance = fakeAmount((index + 1) * 1_019L)
            items += Triple("Fake merchant", 160f, y)
            items += Triple("remark line one", 160f, y - 8f)
            items += Triple("16-01-2026", 20f, y - 16f)
            items += Triple("12345", 90f, y - 16f)
            items += Triple("remark line two", 160f, y - 16f)
            items += Triple("10.19 $balance 1595", 380f, y - 16f)
        }
        items += Triple("Closing Balance", 160f, 440f)
        items += Triple("1650.78", 450f, 440f)

        val result = importer.parse(madeUpPositionedPdf(*items.toTypedArray()))

        assertEquals(162, result.transactions.size)
        assertEquals(0, result.unreadableRows.size)
        assertEquals(162, result.rowsFound)
        assertEquals(162, result.rowsRead)
        assertEquals(0, result.rowsUnreadable)
        assertEquals(165_078L, result.reconciliation?.creditsPaise)
        assertEquals(0L, result.reconciliation?.debitsPaise)
        assertEquals(165_078L, result.reconciliation?.closingBalancePaise)
        assertEquals(true, result.reconciliation?.matches)
        assertTrue(result.transactions.all { transaction ->
            transaction.description.contains("Fake merchant") &&
                transaction.description.contains("remark line one") &&
                transaction.description.contains("remark line two") &&
                !transaction.description.contains("1595")
        })
    }

    @Test
    fun `made up Canara PDF excludes client and balance metadata`() {
        val result = importer.parse(madeUpCanaraMetadataPdf())

        assertEquals(1, result.transactions.size)
        assertEquals(0, result.unreadableRows.size)
        assertEquals(1, result.rowsFound)
        assertEquals(1, result.rowsRead)
        assertEquals(0, result.rowsUnreadable)
        assertEquals(true, result.reconciliation?.matches)
        assertTrue(result.reviewRows().none { it.unreadable })
    }

    /** Synthetic PDF content only; no real statement, name, reference, or password. */
    private fun madeUpCanaraPdf(password: String? = null): ByteArray {
        val document = PDDocument()
        try {
            val page = PDPage(PDRectangle.LETTER)
            document.addPage(page)
            val stream = PDPageContentStream(document, page)
            val font = PDType1Font.HELVETICA

            fun text(value: String, x: Float, y: Float) {
                stream.beginText()
                stream.setFont(font, 10f)
                stream.newLineAtOffset(x, y)
                stream.showText(value)
                stream.endText()
            }

            text("Date", 20f, 740f)
            text("Particulars", 100f, 740f)
            text("Deposits", 300f, 740f)
            text("Withdrawals", 400f, 740f)
            text("Balance", 500f, 740f)
            text("15-01-2026", 20f, 700f)
            text("Opening Balance", 100f, 700f)
            text("1000.00", 500f, 700f)
            text("16-01-2026", 20f, 660f)
            text("Fake merchant", 100f, 660f)
            text("100.00", 300f, 660f)
            text("1100.00", 500f, 660f)
            text("17-01-2026", 20f, 620f)
            text("Fake bill", 100f, 620f)
            text("20.00", 400f, 620f)
            text("1080.00", 500f, 620f)
            stream.close()

            if (password != null) {
                document.protect(
                    StandardProtectionPolicy("fake-owner", password, AccessPermission())
                )
            }
            val output = ByteArrayOutputStream()
            document.save(output)
            return output.toByteArray()
        } finally {
            document.close()
        }
    }

    private fun madeUpAxisPdf(): ByteArray = madeUpPositionedPdf(
        Triple("Tran Date", 20f, 740f),
        Triple("Chq No", 90f, 740f),
        Triple("Particulars", 160f, 740f),
        Triple("Debit", 300f, 740f),
        Triple("Credit", 380f, 740f),
        Triple("Balance", 450f, 740f),
        Triple("Init. Br.", 520f, 740f),
        Triple("15-01-2026", 20f, 700f),
        Triple("Opening Balance", 160f, 700f),
        Triple(".00", 450f, 700f),
        Triple("Fake merchant", 160f, 660f),
        Triple("remark line one", 160f, 645f),
        Triple("16-01-2026", 20f, 630f),
        Triple("12345", 90f, 630f),
        Triple("remark line two", 160f, 630f),
        Triple("10.19 10.19 1595", 380f, 630f),
        Triple("Closing Balance", 160f, 600f),
        Triple("10.19", 450f, 600f)
    )

    private fun madeUpCanaraMetadataPdf(): ByteArray = madeUpPositionedPdf(
        Triple("Date", 20f, 740f),
        Triple("Particulars", 100f, 740f),
        Triple("Deposits", 300f, 740f),
        Triple("Withdrawals", 400f, 740f),
        Triple("Balance", 500f, 740f),
        Triple("Client: Fake Client", 100f, 700f),
        Triple("Phone: 9876543210", 100f, 685f),
        Triple("IFSC: FAKE0001234", 100f, 670f),
        Triple("15-01-2026", 20f, 650f),
        Triple("Opening Balance", 100f, 650f),
        Triple(".00", 500f, 650f),
        Triple("16-01-2026", 20f, 620f),
        Triple("Fake deposit", 100f, 620f),
        Triple("10.00", 300f, 620f),
        Triple("10.00", 500f, 620f),
        Triple("Closing Balance", 100f, 590f),
        Triple("10.00", 500f, 590f),
        Triple("Account No: FAKE123", 100f, 570f),
        Triple("Phone: 9876543210", 100f, 555f)
    )

    private fun fakeAmount(paise: Long): String {
        val rupees = paise / 100L
        val fraction = (paise % 100L).toString().padStart(2, '0')
        return "$rupees.$fraction"
    }

    private fun madeUpPositionedPdf(vararg items: Triple<String, Float, Float>): ByteArray {
        val document = PDDocument()
        try {
            val pageHeight = maxOf(612f, items.maxOf { it.third } + 100f)
            val page = PDPage(PDRectangle(792f, pageHeight))
            document.addPage(page)
            val stream = PDPageContentStream(document, page)
            val font = PDType1Font.HELVETICA
            items.forEach { (value, x, y) ->
                stream.beginText()
                stream.setFont(font, 10f)
                stream.newLineAtOffset(x, y)
                stream.showText(value)
                stream.endText()
            }
            stream.close()
            val output = ByteArrayOutputStream()
            document.save(output)
            return output.toByteArray()
        } finally {
            document.close()
        }
    }
}
