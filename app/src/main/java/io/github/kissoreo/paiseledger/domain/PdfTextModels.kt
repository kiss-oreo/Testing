package io.github.kissoreo.paiseledger.domain

import kotlin.math.abs
import kotlin.math.max

/** A single positioned glyph returned by the PDF text adapter. */
data class PdfGlyph(
    val text: String,
    val x: Float,
    val y: Float,
    val width: Float = (text.length * 5f),
    val height: Float = 10f
)

data class PdfTextPage(
    val number: Int,
    val glyphs: List<PdfGlyph>
)

data class PdfTextDocument(
    val pages: List<PdfTextPage>
)

data class PdfTextCell(
    val text: String,
    val x: Float,
    val endX: Float
)

data class PdfTextLine(
    val page: Int,
    val y: Float,
    val cells: List<PdfTextCell>,
    /** Original glyph geometry lets table parsers split merged numeric cells. */
    val glyphs: List<PdfGlyph> = emptyList()
) {
    val text: String
        get() = cells.joinToString(" ") { it.text }
}

/**
 * Builds lines and columns from glyph geometry. Large horizontal gaps separate
 * columns; smaller gaps remain spaces inside a cell. No bank names or amounts
 * are interpreted here.
 */
object PdfTextLayout {
    fun lines(
        document: PdfTextDocument,
        columnGap: Float = 18f,
        lineTolerance: Float = 3f
    ): List<PdfTextLine> {
        require(columnGap > 0f) { "Column gap must be positive" }
        require(lineTolerance > 0f) { "Line tolerance must be positive" }
        val positioned = document.pages.flatMap { page ->
            page.glyphs.filter { it.text.isNotBlank() }.map { glyph ->
                PositionedGlyph(page.number, glyph)
            }
        }.sortedWith(
            compareBy<PositionedGlyph> { it.page }
                .thenBy { it.glyph.y }
                .thenBy { it.glyph.x }
        )

        val groups = mutableListOf<MutableList<PositionedGlyph>>()
        positioned.forEach { item ->
            val current = groups.lastOrNull()
            if (current != null && current.first().page == item.page) {
                val averageY = current.sumOf { it.glyph.y.toDouble() } / current.size
                val tolerance = max(
                    lineTolerance,
                    max(current.first().glyph.height, item.glyph.height) * 0.35f
                )
                if (abs(averageY.toFloat() - item.glyph.y) <= tolerance) {
                    current += item
                    return@forEach
                }
            }
            groups += mutableListOf(item)
        }

        return groups.map { group ->
            val glyphs = group.sortedBy { it.glyph.x }
            val cells = cells(glyphs, columnGap)
            PdfTextLine(
                page = group.first().page,
                y = group.sumOf { it.glyph.y.toDouble() }.toFloat() / group.size,
                cells = cells,
                glyphs = glyphs.map { it.glyph }
            )
        }.filter { it.cells.isNotEmpty() }
            .sortedWith(compareBy<PdfTextLine> { it.page }.thenBy { it.y })
    }

    private data class PositionedGlyph(val page: Int, val glyph: PdfGlyph)

    private fun cells(glyphs: List<PositionedGlyph>, columnGap: Float): List<PdfTextCell> {
        val result = mutableListOf<PdfTextCell>()
        var text = StringBuilder()
        var startX = 0f
        var endX = 0f
        var height = 10f

        fun finish() {
            if (text.isNotBlank()) {
                result += PdfTextCell(text.toString().trim(), startX, endX)
            }
            text = StringBuilder()
        }

        glyphs.forEach { item ->
            val glyph = item.glyph
            val glyphEnd = glyph.x + max(glyph.width, 1f)
            if (text.isNotEmpty() && glyph.x - endX >= columnGap) {
                finish()
                // The glyph that crossed the column gap starts the new cell;
                // it must not be discarded along with the previous cell.
                startX = glyph.x
                endX = glyphEnd
                height = glyph.height
                text.append(glyph.text)
            } else {
                if (text.isEmpty()) {
                    startX = glyph.x
                    endX = glyphEnd
                    height = glyph.height
                } else {
                    val spaceGap = max(1.5f, height * 0.18f)
                    if (glyph.x - endX >= spaceGap) text.append(' ')
                    endX = max(endX, glyphEnd)
                    height = max(height, glyph.height)
                }
                text.append(glyph.text)
            }
        }
        finish()
        return result
    }
}
