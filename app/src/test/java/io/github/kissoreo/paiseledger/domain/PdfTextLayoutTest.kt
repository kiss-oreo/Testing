package io.github.kissoreo.paiseledger.domain

import org.junit.Assert.assertEquals
import org.junit.Test

class PdfTextLayoutTest {
    @Test
    fun `glyph starting a new column is retained`() {
        val document = PdfTextDocument(
            listOf(
                PdfTextPage(
                    number = 1,
                    glyphs = listOf(
                        PdfGlyph("Date", x = 20f, y = 20f, width = 20f),
                        PdfGlyph("Particulars", x = 100f, y = 20f, width = 50f),
                        PdfGlyph("Deposits", x = 300f, y = 20f, width = 40f),
                        PdfGlyph("Withdrawals", x = 400f, y = 20f, width = 55f),
                        PdfGlyph("Balance", x = 500f, y = 20f, width = 35f)
                    )
                )
            )
        )

        val line = PdfTextLayout.lines(document, columnGap = 8f).single()
        assertEquals(
            listOf("Date", "Particulars", "Deposits", "Withdrawals", "Balance"),
            line.cells.map { it.text }
        )
    }
}
