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
}
