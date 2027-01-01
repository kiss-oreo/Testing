package io.github.kissoreo.paiseledger.data.local

import android.content.Context
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.io.MemoryUsageSetting
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.encryption.InvalidPasswordException
import com.tom_roush.pdfbox.text.PDFTextStripper
import com.tom_roush.pdfbox.text.TextPosition
import io.github.kissoreo.paiseledger.domain.PdfGlyph
import io.github.kissoreo.paiseledger.domain.PdfImportException
import io.github.kissoreo.paiseledger.domain.PdfParseException
import io.github.kissoreo.paiseledger.domain.PdfStatementParser
import io.github.kissoreo.paiseledger.domain.PdfStatementResult
import io.github.kissoreo.paiseledger.domain.PdfTextDocument
import io.github.kissoreo.paiseledger.domain.PdfTextPage
import java.io.ByteArrayInputStream
import java.io.Writer

/**
 * Offline PDF extraction boundary. PDF bytes, passwords, and extracted rows are
 * never written to disk by this class. PDFBox uses main memory only.
 */
class PdfStatementImporter(context: Context) {
    init {
        PDFBoxResourceLoader.init(context.applicationContext)
    }

    fun parse(bytes: ByteArray, password: String? = null): PdfStatementResult {
        if (bytes.isEmpty() || bytes.size > MAX_PDF_BYTES) {
            throw PdfImportException("Choose a non-empty PDF no larger than 10 MB.")
        }
        var document: PDDocument? = null
        try {
            ByteArrayInputStream(bytes).use { input ->
                // This overload always uses setupMainMemoryOnly(); it never creates
                // a ScratchFile temporary PDF or persists the supplied password.
                document = PDDocument.load(
                    input,
                    password,
                    MemoryUsageSetting.setupMainMemoryOnly()
                )
                return PdfStatementParser.parse(positionedText(document!!))
            }
        } catch (error: PdfParseException) {
            throw error
        } catch (_: InvalidPasswordException) {
            throw PdfImportException("The PDF password is incorrect. Try again without saving it.")
        } catch (_: Exception) {
            // Do not propagate PDFBox exception text: it can contain document data.
            throw PdfImportException("Could not read this PDF. Check the file or password and try again.")
        } finally {
            try {
                document?.close()
            } catch (_: Exception) {
                // The import result/error is more useful than a close failure.
            }
        }
    }

    private fun positionedText(document: PDDocument): PdfTextDocument {
        val glyphsByPage = mutableMapOf<Int, MutableList<PdfGlyph>>()
        val stripper = object : PDFTextStripper() {
            init {
                setSortByPosition(true)
            }

            override fun processTextPosition(text: TextPosition) {
                val unicode = text.unicode
                if (unicode.isNullOrEmpty()) return
                val page = getCurrentPageNo()
                glyphsByPage.getOrPut(page) { mutableListOf() }.add(
                    PdfGlyph(
                        text = unicode,
                        x = text.xDirAdj,
                        y = text.yDirAdj,
                        width = text.widthDirAdj,
                        height = text.heightDir
                    )
                )
                // Deliberately do not call super: no plain-text transcript is built.
            }

            override fun writePage() {
                // Glyph collection above is the only extraction output.
            }
        }
        stripper.writeText(document, DiscardingWriter)
        return PdfTextDocument(
            pages = (1..document.numberOfPages).map { page ->
                PdfTextPage(page, glyphsByPage[page].orEmpty())
            }
        )
    }

    private object DiscardingWriter : Writer() {
        override fun write(cbuf: CharArray, off: Int, len: Int) = Unit
        override fun flush() = Unit
        override fun close() = Unit
    }

    private companion object {
        const val MAX_PDF_BYTES = 10 * 1024 * 1024
    }
}
