package io.github.kissoreo.paiseledger.domain

import java.time.LocalDate
import java.util.Locale

class PdfParseException(message: String) : IllegalArgumentException(message)
class PdfImportException(message: String) : IllegalArgumentException(message)

enum class PdfBank(val displayName: String) {
    CANARA("Canara"),
    AXIS("Axis"),
    PHONEPE("PhonePe")
}

data class PdfImportTransaction(
    val source: PdfBank,
    val occurredOn: LocalDate?,
    val description: String,
    /** Positive imported amount in paise; direction is stored separately. */
    val amountPaise: Long,
    val kind: TransactionKind,
    val balancePaise: Long? = null,
    val utr: String? = null,
    val page: Int? = null,
    val warning: String? = null,
    val order: Int = 0,
    val transactionId: String? = null
)

data class PdfUnreadableRow(
    val source: PdfBank,
    val page: Int?,
    val rawText: String,
    val reason: String,
    val order: Int = 0,
    val amountText: String = "",
    val dateText: String = "",
    val kind: TransactionKind = TransactionKind.EXPENSE
)

data class PdfBalanceCheck(
    val openingBalancePaise: Long?,
    val creditsPaise: Long?,
    val debitsPaise: Long?,
    val closingBalancePaise: Long?,
    val expectedClosingPaise: Long?,
    /** Null means the statement does not contain enough readable evidence. */
    val matches: Boolean?,
    val reason: String? = null
) {
    fun displayText(): String {
        fun amount(value: Long?): String = value?.let(InrMoney::format) ?: "unreadable"
        val outcome = when (matches) {
            true -> "YES"
            false -> "NO"
            null -> "NOT VERIFIABLE"
        }
        val detail = reason?.let { " ($it)" }.orEmpty()
        return "Balance check: ${amount(openingBalancePaise)} + ${amount(creditsPaise)} - " +
            "${amount(debitsPaise)} = ${amount(expectedClosingPaise)}; closing " +
            "${amount(closingBalancePaise)} — $outcome$detail"
    }
}

data class PdfStatementResult(
    val bank: PdfBank,
    val transactions: List<PdfImportTransaction>,
    val unreadableRows: List<PdfUnreadableRow>,
    val balanceWarnings: List<String> = emptyList(),
    val duplicateWarnings: List<String> = emptyList(),
    val reconciliation: PdfBalanceCheck? = null
) {
    /** Every candidate transaction row is either readable or explicitly unreadable. */
    val rowsFound: Int
        get() = transactions.size + unreadableRows.size

    val rowsUnreadable: Int
        get() = unreadableRows.size

    val rowsRead: Int
        get() = transactions.size

    /** Builds review-only rows. Parsing never writes to the database. */
    fun reviewRows(): List<CsvReviewRow> {
        val entries = transactions.map { transaction ->
            val date = requireNotNull(transaction.occurredOn) { "Readable PDF row needs a date" }
            val row = CsvReviewRow(
                rowNumber = 0,
                transaction = CsvTransaction(
                    amountPaise = transaction.amountPaise,
                    currency = INR,
                    kind = transaction.kind,
                    description = transaction.description,
                    occurredOn = date
                ),
                warning = transaction.warning,
                reference = transaction.utr,
                transactionId = transaction.transactionId,
                sourceNote = "Imported from ${bank.displayName} PDF"
            )
            transaction.order to row
        } + unreadableRows.map { unreadable ->
            val row = CsvReviewRow.unreadable(
                rowNumber = 0,
                description = unreadable.rawText,
                amountText = unreadable.amountText,
                dateText = unreadable.dateText,
                kind = unreadable.kind,
                warning = unreadable.reason,
                reference = StatementReferenceRules.extractUtr(unreadable.rawText),
                transactionId = StatementReferenceRules.extractTransactionId(unreadable.rawText),
                sourceNote = "Imported from ${bank.displayName} PDF"
            )
            unreadable.order to row
        }
        val rows = entries.sortedBy { it.first }.mapIndexed { index, entry ->
            entry.second.copy(rowNumber = index + 1)
        }
        return CsvDuplicates.mark(rows, emptyList())
    }
}

/**
 * Parses positioned PDF text for the three currently supported statement layouts.
 * It deliberately has no Android, network, database, or AI dependency.
 */
object PdfStatementParser {
    private val tableDatePrefix = Regex(
        """^(\d{1,2}[-/]\d{1,2}[-/]\d{4})(?:\s+|$)"""
    )
    private val phoneDatePrefix = Regex(
        """^([A-Za-z]{3}\s+\d{1,2},\s*\d{4})(?:\s+|$)"""
    )
    private val openingBalance = Regex(
        """(?i)\b(opening\s+balance|balance\s+(?:b/?f|brought\s+forward)|brought\s+forward\s+balance)\b"""
    )
    private val pageFooter = Regex("""(?i)^\s*(?:page\s+\d+(?:\s+of\s+\d+)?|\d+\s*/\s*\d+)\s*$""")

    fun detectBank(document: PdfTextDocument): PdfBank? {
        val lines = PdfTextLayout.lines(document)
        val text = lines.joinToString("\n") { it.text }.lowercase(Locale.ROOT)
        val canara = text.contains("particulars") &&
            (text.contains("deposits") || text.contains("withdrawals"))
        val axis = (text.contains("tran date") || text.contains("chq no") ||
            text.contains("cheque no")) && text.contains("debit") && text.contains("credit")
        val phonePe = text.contains("phonepe") ||
            ((text.contains("paid to") || text.contains("received from")) &&
                text.contains("transaction") && text.contains("utr"))
        return when {
            phonePe -> PdfBank.PHONEPE
            axis -> PdfBank.AXIS
            canara -> PdfBank.CANARA
            else -> null
        }
    }

    private fun isOpeningBalanceDescription(description: String): Boolean {
        val trimmed = description.trim()
        return openingBalance.find(trimmed)?.range?.first == 0
    }

    fun parse(document: PdfTextDocument, bank: PdfBank? = null): PdfStatementResult {
        require(document.pages.isNotEmpty()) { "PDF has no pages" }
        val selectedBank = bank ?: detectBank(document)
            ?: throw PdfParseException("Could not identify a supported Canara, Axis, or PhonePe statement.")
        val lines = PdfTextLayout.lines(document, columnGap = 8f, lineTolerance = 3f)
        if (lines.isEmpty()) throw PdfParseException("The PDF contains no readable text rows.")
        return when (selectedBank) {
            PdfBank.PHONEPE -> parsePhonePe(lines)
            PdfBank.CANARA, PdfBank.AXIS -> PdfTableParser.parse(lines, selectedBank)
        }
    }

    // ----------------------------- table statements -----------------------------

    private enum class TableColumn {
        DATE, CHEQUE, PARTICULARS, DEPOSIT, WITHDRAWAL, DEBIT, CREDIT, BALANCE, BRANCH
    }

    private data class ColumnAnchor(val column: TableColumn, val cell: PdfTextCell)
    private data class TableLayout(val anchors: Map<TableColumn, ColumnAnchor>)

    private data class ParsedAmount(
        val paise: Long,
        val marker: TransactionKind?,
        val cell: PdfTextCell
    )

    private data class AmountCandidate(
        val column: TableColumn?,
        val amount: ParsedAmount
    )

    private data class TableLineInfo(
        val date: LocalDate?,
        val dateText: String,
        val dateCellIndex: Int?,
        val descriptionParts: List<String>,
        val amounts: List<AmountCandidate>,
        val rawText: String
    )

    private data class PendingTableRow(
        val bank: PdfBank,
        val date: LocalDate?,
        val dateText: String,
        val page: Int,
        val order: Int,
        val descriptionParts: MutableList<String>,
        val amounts: MutableList<AmountCandidate>,
        val rawParts: MutableList<String>,
        val skip: Boolean = false
    )

    private data class TableOutcome(
        val transaction: PdfImportTransaction? = null,
        val unreadable: PdfUnreadableRow? = null
    )

    private fun parseTable(lines: List<PdfTextLine>, bank: PdfBank): PdfStatementResult {
        val transactions = mutableListOf<PdfImportTransaction>()
        val unreadable = mutableListOf<PdfUnreadableRow>()
        var layout: TableLayout? = null
        var pending: PendingTableRow? = null
        var order = 0
        var openingBalancePaise: Long? = null

        fun finishPending() {
            val current = pending ?: return
            pending = null
            if (current.skip) {
                // Opening balance is a reconciliation anchor, never an imported row.
                current.amounts.filter { it.column == TableColumn.BALANCE }
                    .singleOrNull()?.amount?.paise?.let { openingBalancePaise = it }
                return
            }
            val outcome = finishTableRow(current)
            outcome.transaction?.let(transactions::add)
            outcome.unreadable?.let(unreadable::add)
        }

        lines.forEach { line ->
            val header = tableLayoutFromLine(line, bank)
            if (header != null) {
                // Keep a pending row across repeated page headers. A Chq or
                // particulars continuation may appear after the next header.
                layout = header
                return@forEach
            }
            if (isPageFooter(line) || isRepeatedTableHeader(line, bank)) return@forEach
            val activeLayout = layout
            val info = tableLineInfo(line, activeLayout, bank)
            val datePrefix = tableDatePrefix(line)

            if (datePrefix != null) {
                finishPending()
                val skip = isOpeningBalanceDescription(
                    info.descriptionParts.joinToString(" ")
                )
                pending = PendingTableRow(
                    bank = bank,
                    date = info.date,
                    dateText = info.dateText,
                    page = line.page,
                    order = order++,
                    descriptionParts = info.descriptionParts.toMutableList(),
                    amounts = info.amounts.toMutableList(),
                    rawParts = mutableListOf(info.rawText),
                    skip = skip
                )
                return@forEach
            }

            if (activeLayout == null && pending == null) {
                // Do not silently discard an undated row before a repeated header.
                // Account headings with digits alone are metadata, not transactions.
                val hasRowContent = info.amounts.isNotEmpty() ||
                    info.descriptionParts.any { part ->
                        val value = part.lowercase(Locale.ROOT)
                        value.contains("chq") || value.contains("utr") ||
                            value.contains("debit") || value.contains("credit")
                    }
                if (hasRowContent) {
                    unreadable += unreadableTableLine(info, line.page, order++, bank)
                }
                return@forEach
            }

            val current = pending
            if (current != null) {
                if (current.skip) return@forEach
                if (info.amounts.isNotEmpty() && current.amounts.isNotEmpty()) {
                    // A second dated-less amount row is not a continuation.
                    finishPending()
                    unreadable += unreadableTableLine(info, line.page, order++, bank)
                    return@forEach
                }
                current.descriptionParts += info.descriptionParts
                current.amounts += info.amounts
                current.rawParts += info.rawText
                return@forEach
            }

            if (looksLikeTableRow(info)) {
                unreadable += unreadableTableLine(info, line.page, order++, bank)
            }
            // Other lines are statement metadata, account headings, or footers.
        }
        finishPending()
        return finishResult(
            bank,
            transactions,
            unreadable,
            checkBalances = true,
            initialBalancePaise = openingBalancePaise
        )
    }

    private fun tableLayoutFromLine(line: PdfTextLine, bank: PdfBank): TableLayout? {
        val anchors = mutableMapOf<TableColumn, ColumnAnchor>()
        val cells = line.cells.sortedBy { it.x }
        var index = 0
        while (index < cells.size) {
            var matched = false
            val last = minOf(cells.lastIndex, index + 2)
            for (end in last downTo index) {
                val combined = cells.subList(index, end + 1).joinToString(" ") { it.text }
                val column = tableHeaderColumn(combined, bank) ?: continue
                val cell = PdfTextCell(combined, cells[index].x, cells[end].endX)
                anchors[column] = ColumnAnchor(column, cell)
                index = end + 1
                matched = true
                break
            }
            if (!matched) index++
        }
        val hasDate = anchors.containsKey(TableColumn.DATE)
        val hasParticulars = anchors.containsKey(TableColumn.PARTICULARS)
        val hasAmount = when (bank) {
            PdfBank.CANARA -> anchors.containsKey(TableColumn.DEPOSIT) &&
                anchors.containsKey(TableColumn.WITHDRAWAL)
            PdfBank.AXIS -> anchors.containsKey(TableColumn.DEBIT) &&
                anchors.containsKey(TableColumn.CREDIT)
            PdfBank.PHONEPE -> false
        }
        if (!hasDate || !hasParticulars || !hasAmount) return null
        if (!anchors.containsKey(TableColumn.BALANCE)) return null
        return TableLayout(anchors)
    }

    private fun tableHeaderColumn(text: String, bank: PdfBank): TableColumn? {
        val value = normalizeHeader(text)
        return when {
            value == "date" || value == "tran date" || value == "transaction date" -> TableColumn.DATE
            value == "particulars" || value == "particular" -> TableColumn.PARTICULARS
            value == "chq no" || value == "cheque no" || value == "cheque number" -> TableColumn.CHEQUE
            value == "deposits" || value == "deposit" || value == "deposit amount" ->
                if (bank == PdfBank.CANARA) TableColumn.DEPOSIT else null
            value == "withdrawals" || value == "withdrawal" || value == "withdrawal amount" ->
                if (bank == PdfBank.CANARA) TableColumn.WITHDRAWAL else null
            value == "debit" || value == "debit amount" ->
                if (bank == PdfBank.AXIS) TableColumn.DEBIT else null
            value == "credit" || value == "credit amount" ->
                if (bank == PdfBank.AXIS) TableColumn.CREDIT else null
            value == "balance" || value == "running balance" -> TableColumn.BALANCE
            value == "init br" || value == "initial branch" -> TableColumn.BRANCH
            else -> null
        }
    }

    private fun tableDatePrefix(line: PdfTextLine): Pair<LocalDate?, String>? {
        val match = line.cells.asSequence()
            .sortedBy { it.x }
            .map { it.text.trim() }
            .mapNotNull { tableDatePrefix.find(it) }
            .firstOrNull() ?: return null
        // Keep date-like malformed rows as pending unreadable rows instead of
        // treating them as continuations of the preceding transaction.
        val date = PdfMoneyParser.parseDate(match.groupValues[1])
        return date to match.groupValues[1]
    }

    private fun tableLineInfo(
        line: PdfTextLine,
        layout: TableLayout?,
        bank: PdfBank
    ): TableLineInfo {
        val cells = line.cells.sortedBy { it.x }
        val foundDateCellIndex = cells.indexOfFirst {
            tableDatePrefix.find(it.text.trim()) != null
        }
        val dateMatch = if (foundDateCellIndex >= 0) {
            tableDatePrefix.find(cells[foundDateCellIndex].text.trim())
        } else {
            null
        }
        val date = dateMatch?.let { PdfMoneyParser.parseDate(it.groupValues[1]) }
        val dateText = dateMatch?.groupValues?.get(1).orEmpty()
        val dateCellIndex = if (dateMatch != null) foundDateCellIndex else null
        val amountColumns = when (bank) {
            PdfBank.CANARA -> listOf(TableColumn.DEPOSIT, TableColumn.WITHDRAWAL, TableColumn.BALANCE)
            PdfBank.AXIS -> listOf(TableColumn.DEBIT, TableColumn.CREDIT, TableColumn.BALANCE)
            PdfBank.PHONEPE -> emptyList()
        }
        val candidates = mutableListOf<AmountCandidate>()
        val candidateIndexes = mutableSetOf<Int>()
        cells.forEachIndexed { index, cell ->
            if (index == dateCellIndex) return@forEachIndexed
            val parsed = parseAmountCell(cell.text) ?: return@forEachIndexed
            if (!isAmountRegion(cell, layout, bank)) return@forEachIndexed
            val column = nearestAmountColumn(cell, amountColumns, layout)
            candidates += AmountCandidate(column, parsed.copy(cell = cell))
            candidateIndexes += index
        }
        val descriptionParts = mutableListOf<String>()
        cells.forEachIndexed { index, cell ->
            if (index in candidateIndexes) return@forEachIndexed
            // A leading logo/account label is metadata, not particulars.
            if (dateMatch != null && index < foundDateCellIndex) return@forEachIndexed
            val trimmedCell = cell.text.trim()
            val text = if (index == dateCellIndex && dateMatch != null) {
                trimmedCell.substring(dateMatch.range.last + 1).trim()
            } else {
                trimmedCell
            }
            if (text.isNotEmpty()) descriptionParts += text
        }
        return TableLineInfo(
            date = date,
            dateText = dateText,
            dateCellIndex = dateCellIndex,
            descriptionParts = descriptionParts,
            amounts = candidates,
            rawText = line.text
        )
    }

    private fun isAmountRegion(cell: PdfTextCell, layout: TableLayout?, bank: PdfBank): Boolean {
        val anchors = layout?.anchors ?: return true
        val particulars = anchors[TableColumn.PARTICULARS]?.cell
        if (particulars != null && cell.endX < particulars.x + 4f) return false
        val amountColumns = when (bank) {
            PdfBank.CANARA -> listOf(TableColumn.DEPOSIT, TableColumn.WITHDRAWAL, TableColumn.BALANCE)
            PdfBank.AXIS -> listOf(TableColumn.DEBIT, TableColumn.CREDIT, TableColumn.BALANCE)
            PdfBank.PHONEPE -> emptyList()
        }
        val amountAnchors = amountColumns.mapNotNull { anchors[it]?.cell }
        if (amountAnchors.isEmpty()) return true
        // Cheque/branch columns to the left of Particulars are not amounts.
        return amountAnchors.any { anchor ->
            val centerDistance = abs((cell.x + cell.endX) / 2f - (anchor.x + anchor.endX) / 2f)
            val edgeDistance = abs(cell.endX - anchor.endX)
            minOf(centerDistance, edgeDistance) <= 90f
        }
    }

    private fun nearestAmountColumn(
        cell: PdfTextCell,
        columns: List<TableColumn>,
        layout: TableLayout?
    ): TableColumn? {
        val anchors = layout?.anchors ?: return null
        return columns.mapNotNull { column -> anchors[column]?.let { column to it.cell } }
            .minByOrNull { (_, anchor) ->
                val centerDistance = abs((cell.x + cell.endX) / 2f - (anchor.x + anchor.endX) / 2f)
                val edgeDistance = abs(cell.endX - anchor.endX)
                minOf(centerDistance, edgeDistance * 1.15f)
            }?.first
    }

    private fun parseAmountCell(raw: String): ParsedAmount? {
        var value = raw.trim()
        if (value.isEmpty()) return null
        var marker: TransactionKind? = null
        val prefix = Regex("(?i)^(dr|cr)\\.?\\s+").find(value)
        if (prefix != null) {
            marker = if (prefix.groupValues[1].equals("dr", true)) {
                TransactionKind.EXPENSE
            } else {
                TransactionKind.INCOME
            }
            value = value.substring(prefix.range.last + 1)
        }
        val suffix = Regex("(?i)\\s+(dr|cr)\\.?$").find(value)
        if (suffix != null) {
            val suffixKind = if (suffix.groupValues[1].equals("dr", true)) {
                TransactionKind.EXPENSE
            } else {
                TransactionKind.INCOME
            }
            if (marker != null && marker != suffixKind) return null
            marker = suffixKind
            value = value.substring(0, suffix.range.first)
        }
        val paise = PdfMoneyParser.parseInrPaise(value) ?: return null
        return ParsedAmount(paise, marker, PdfTextCell(raw, 0f, 0f))
    }

    private fun finishTableRow(pending: PendingTableRow): TableOutcome {
        val raw = pending.rawParts.joinToString(" | ")
        val rawDescription = pending.descriptionParts.joinToString(" ").trim()
        val description = StatementReferenceRules.removeReferences(rawDescription)
        val transactionId = StatementReferenceRules.extractTransactionId(rawDescription)
        val utr = StatementReferenceRules.extractUtr(rawDescription)
        val amounts = pending.amounts
        val directional = amounts.filter { candidate ->
            candidate.column == TableColumn.DEPOSIT || candidate.column == TableColumn.WITHDRAWAL ||
                candidate.column == TableColumn.DEBIT || candidate.column == TableColumn.CREDIT
        }
        val balances = amounts.filter { it.column == TableColumn.BALANCE }
        val unknownAmounts = amounts.filter { it.column == null }
        val expectedKind = when (directional.singleOrNull()?.column) {
            TableColumn.DEPOSIT, TableColumn.CREDIT -> TransactionKind.INCOME
            TableColumn.WITHDRAWAL, TableColumn.DEBIT -> TransactionKind.EXPENSE
            else -> null
        }
        val reason = when {
            pending.date == null -> "The transaction date is unreadable."
            description.isBlank() -> "The transaction particulars are unreadable."
            unknownAmounts.isNotEmpty() -> "An amount column could not be identified from its position."
            directional.size != 1 || expectedKind == null -> "Expected one deposit/withdrawal or debit/credit amount."
            balances.size > 1 -> "More than one running balance was found."
            directional.single().amount.paise <= 0L -> "The transaction amount must be greater than zero."
            directional.single().amount.marker != null &&
                directional.single().amount.marker != expectedKind -> "Dr/Cr marker conflicts with its column."
            else -> null
        }
        if (reason != null) {
            return TableOutcome(
                unreadable = PdfUnreadableRow(
                    source = pending.bank,
                    page = pending.page,
                    rawText = raw,
                    reason = reason,
                    order = pending.order,
                    amountText = amounts.joinToString(" ") { it.amount.cell.text },
                    dateText = pending.dateText,
                    kind = expectedKind ?: TransactionKind.EXPENSE
                )
            )
        }
        val amount = directional.single().amount
        val balance = balances.singleOrNull()?.amount?.paise
        val warning = if (balance == null) {
            "Running balance is missing or unreadable; review manually."
        } else {
            null
        }
        return TableOutcome(
            transaction = PdfImportTransaction(
                source = pending.bank,
                occurredOn = pending.date,
                description = description,
                amountPaise = amount.paise,
                kind = expectedKind!!,
                balancePaise = balance,
                utr = utr,
                transactionId = transactionId,
                page = pending.page,
                warning = warning,
                order = pending.order
            )
        )
    }

    private fun unreadableTableLine(
        info: TableLineInfo,
        page: Int,
        order: Int,
        bank: PdfBank
    ): PdfUnreadableRow =
        PdfUnreadableRow(
            source = bank,
            page = page,
            rawText = info.rawText,
            reason = "The row is missing a readable date or positioned amount.",
            order = order,
            amountText = info.amounts.joinToString(" ") { it.amount.cell.text },
            dateText = info.dateText
        )

    private fun looksLikeTableRow(info: TableLineInfo): Boolean =
        info.amounts.isNotEmpty() || info.descriptionParts.any { part ->
            val value = part.lowercase(Locale.ROOT)
            value.contains("chq") || value.contains("utr") || value.contains("debit") ||
                value.contains("credit") || value.any { it.isDigit() }
        }

    private fun isRepeatedTableHeader(line: PdfTextLine, bank: PdfBank): Boolean {
        val value = normalizeHeader(line.text)
        return (value.contains("particulars") && value.contains("date")) ||
            (bank == PdfBank.AXIS && value.contains("tran date") && value.contains("debit"))
    }

    // ------------------------------- PhonePe -------------------------------

    private data class PhonePeBlock(
        val date: LocalDate?,
        val dateText: String,
        val page: Int,
        val order: Int,
        val rawParts: MutableList<String>
    )

    private class PhonePeCollector {
        val transactions = mutableListOf<PdfImportTransaction>()
        val unreadable = mutableListOf<PdfUnreadableRow>()
        private var current: PhonePeBlock? = null
        private var orphan: PhonePeBlock? = null
        private var currentPage: Int? = null
        private var order = 0

        fun consume(line: PdfTextLine) {
            if (currentPage != null && currentPage != line.page) {
                // A new page must not absorb an undated next-page row into the
                // previous block. Incomplete blocks remain reviewable instead.
                finishCurrent()
                finishOrphan()
            }
            currentPage = line.page
            if (isPageFooter(line)) return
            // Positioned statements can put a logo or other cell before the date.
            // Inspect every cell, but keep the date prefix anchored to that cell.
            val match = line.cells.asSequence()
                .map { it.text.trim() }
                .mapNotNull { phoneDatePrefix.find(it) }
                .firstOrNull()
            if (match != null) {
                finishCurrent()
                finishOrphan()
                val date = PdfMoneyParser.parseDate(match.groupValues[1])
                current = PhonePeBlock(
                    date = date,
                    dateText = match.groupValues[1],
                    page = line.page,
                    order = order++,
                    rawParts = mutableListOf(line.text)
                )
                return
            }
            val normalized = normalizeHeader(line.text)
            val columnHeader = normalized.contains("date") &&
                (normalized.contains("description") || normalized.contains("debit") ||
                    normalized.contains("credit") || normalized.contains("transaction"))
            if (columnHeader || normalized == "transaction id utr" ||
                normalized == "date transaction id utr"
            ) return
            val block = current
            if (block != null) {
                block.rawParts += line.text
                return
            }
            if (looksLikePhonePeContent(line.text)) {
                if (orphan == null) {
                    orphan = PhonePeBlock(null, "", line.page, order++, mutableListOf())
                }
                orphan!!.rawParts += line.text
            }
        }

        fun finish() {
            finishCurrent()
            finishOrphan()
        }

        private fun finishOrphan() {
            val block = orphan ?: return
            orphan = null
            unreadable += PdfUnreadableRow(
                source = PdfBank.PHONEPE,
                page = block.page,
                rawText = block.rawParts.joinToString(" | "),
                reason = "A PhonePe transaction row has no readable date.",
                order = block.order
            )
        }

        private fun finishCurrent() {
            val block = current ?: return
            current = null
            val raw = block.rawParts.joinToString("\n")
            val hasTransactionName = Regex(
                """(?i)\b(?:Paid\s+to|Received\s+from)\b"""
            ).containsMatchIn(raw)
            if (openingBalance.containsMatchIn(raw) && !hasTransactionName) return
            val outcome = parsePhonePeBlock(block, raw)
            outcome.transaction?.let(transactions::add)
            outcome.unreadable?.let(unreadable::add)
        }
    }

    private fun parsePhonePe(lines: List<PdfTextLine>): PdfStatementResult {
        val collector = PhonePeCollector()
        lines.forEach(collector::consume)
        collector.finish()
        return finishResult(PdfBank.PHONEPE, collector.transactions, collector.unreadable, checkBalances = false)
    }

    private fun parsePhonePeBlock(block: PhonePeBlock, raw: String): TableOutcome {
        val paidMatches = Regex("(?i)\\bPaid\\s+to\\b").findAll(raw).toList()
        val receivedMatches = Regex("(?i)\\bReceived\\s+from\\b").findAll(raw).toList()
        val nameMatches = paidMatches + receivedMatches
        val directions = Regex("(?i)\\b(DEBIT|CREDIT)\\b").findAll(raw).map {
            if (it.groupValues[1].equals("debit", true)) TransactionKind.EXPENSE else TransactionKind.INCOME
        }.toList().distinct()
        val amountMatches = phoneAmountPattern.findAll(raw).map { it.value }.toList()
        val transactionId = StatementReferenceRules.extractTransactionId(raw)
        val utr = StatementReferenceRules.extractUtr(raw)
        val name = nameMatches.singleOrNull()?.let { match ->
            extractPhonePeName(raw, match)
        }?.trim()
        val reason = when {
            block.date == null -> "The PhonePe transaction date is unreadable."
            nameMatches.size != 1 -> "Expected one Paid to or Received from name."
            name.isNullOrBlank() -> "The PhonePe name is unreadable."
            directions.size != 1 -> "Expected one DEBIT or CREDIT marker."
            amountMatches.size != 1 -> "Expected one ₹ amount."
            PdfMoneyParser.parseInrPaise(amountMatches.single()) == null -> "The ₹ amount is unreadable."
            PdfMoneyParser.parseInrPaise(amountMatches.single())!! <= 0L -> "The transaction amount must be greater than zero."
            else -> null
        }
        if (reason != null) {
            return TableOutcome(
                unreadable = PdfUnreadableRow(
                    source = PdfBank.PHONEPE,
                    page = block.page,
                    rawText = raw,
                    reason = reason,
                    order = block.order,
                    amountText = amountMatches.joinToString(" "),
                    dateText = block.dateText
                )
            )
        }
        val amountPaise = PdfMoneyParser.parseInrPaise(amountMatches.single())!!
        val kind = directions.single()
        val prefix = if (paidMatches.isNotEmpty()) "Paid to" else "Received from"
        // References are metadata, never merchant narration or AI evidence.
        val description = "$prefix $name"
        val missingReference = if (transactionId == null && utr == null) {
            "Transaction ID and UTR are both missing; review manually."
        } else {
            null
        }
        return TableOutcome(
            transaction = PdfImportTransaction(
                source = PdfBank.PHONEPE,
                occurredOn = block.date,
                description = description,
                amountPaise = amountPaise,
                kind = kind,
                utr = utr,
                transactionId = transactionId,
                page = block.page,
                warning = missingReference,
                order = block.order
            )
        )
    }

    private val phoneAmountPattern = Regex(
        """(?i)(?:₹|\bRs\.?\s*)\s*\(?\s*-?\s*[\d,]+(?:\.\d{1,2})?\s*\)?"""
    )
    private fun extractPhonePeName(raw: String, match: MatchResult): String? {
        val after = raw.substring(match.range.last + 1)
        // The first nonblank line is either the name or metadata. Never skip
        // metadata and accidentally turn a later reference into a name.
        val candidate = after.lines().firstOrNull { it.isNotBlank() }?.trim() ?: return null
        if (isPhonePeMetadata(candidate)) return null
        val cleaned = candidate
            .split(Regex("(?i)\\b(?:DEBIT|CREDIT|Transaction\\s+ID|UTR)\\b|₹|\\bRs\\.?"))
            .firstOrNull().orEmpty().trim(' ', ':', '-')
        return cleaned.ifEmpty { null }
    }

    private fun isPhonePeMetadata(value: String): Boolean {
        val normalized = value.lowercase(Locale.ROOT)
        return normalized.startsWith("transaction id") || normalized.startsWith("utr") ||
            normalized.startsWith("debit") || normalized.startsWith("credit") ||
            phoneAmountPattern.find(value)?.range?.first == 0
    }

    private fun looksLikePhonePeContent(text: String): Boolean {
        val value = text.lowercase(Locale.ROOT)
        return value.contains("paid to") || value.contains("received from") ||
            value.contains("transaction id") || value.contains("utr") ||
            value.contains("debit") || value.contains("credit") || phoneAmountPattern.containsMatchIn(text)
    }

    // --------------------------- shared final checks ---------------------------

    internal fun finishResult(
        bank: PdfBank,
        transactions: List<PdfImportTransaction>,
        unreadable: List<PdfUnreadableRow>,
        checkBalances: Boolean,
        initialBalancePaise: Long? = null,
        reconciliation: PdfBalanceCheck? = null
    ): PdfStatementResult {
        var checked = transactions.sortedBy { it.order }
        val balanceWarnings = if (checkBalances) {
            val (updated, warnings) = checkRunningBalances(checked, initialBalancePaise)
            checked = updated
            warnings
        } else {
            emptyList()
        }
        val duplicateWarnings = mutableListOf<String>()
        val byUtr = checked.mapNotNull { transaction ->
            transaction.utr?.let { CsvDuplicates.normalizeUtr(it) }?.let { it to transaction }
        }.groupBy({ it.first }, { it.second })
        val duplicateRows = mutableSetOf<Int>()
        byUtr.forEach { (_, rows) ->
            if (rows.size > 1) {
                rows.forEach { duplicateRows += it.order }
                duplicateWarnings += "Possible duplicate UTR on page(s) ${rows.mapNotNull { it.page }.distinct().sorted().joinToString()}."
            }
        }
        if (duplicateRows.isNotEmpty()) {
            checked = checked.map { transaction ->
                if (transaction.order in duplicateRows) {
                    transaction.copy(warning = addWarning(transaction.warning, "Possible duplicate UTR; review before import."))
                } else {
                    transaction
                }
            }
        }
        return PdfStatementResult(
            bank = bank,
            transactions = checked,
            unreadableRows = unreadable.sortedBy { it.order },
            balanceWarnings = balanceWarnings,
            duplicateWarnings = duplicateWarnings.distinct(),
            reconciliation = reconciliation
        )
    }

    private fun checkRunningBalances(
        transactions: List<PdfImportTransaction>,
        initialBalancePaise: Long?
    ): Pair<List<PdfImportTransaction>, List<String>> {
        if (transactions.isEmpty() ||
            (transactions.size < 2 && initialBalancePaise == null)
        ) return transactions to emptyList()
        val chronological = transactions.sortedWith(
            compareBy<PdfImportTransaction> { it.occurredOn?.toEpochDay() ?: Long.MIN_VALUE }
                .thenBy { it.order }
        )
        // Dates establish chronology even when a bank prints newest rows first.
        // Try reversing only same-date groups; never reverse different dates to
        // make a bad running balance appear valid.
        val candidates = mutableListOf(chronological)
        val dateGroups = chronological.indexedGroups { it.occurredOn }
        dateGroups.forEach { range ->
            if (range.count() > 1) {
                candidates += chronological.withRangeReversed(range)
            }
        }
        if (dateGroups.size > 1 && dateGroups.any { it.count() > 1 }) {
            candidates += chronological.withAllDateGroupsReversed(dateGroups)
        }
        val distinctCandidates = candidates.distinct()
        val evaluated = distinctCandidates.map { sequence ->
            sequence to balanceMismatches(sequence, initialBalancePaise)
        }
        val best = evaluated.minByOrNull { it.second.size } ?: return transactions to emptyList()
        if (best.second.isEmpty()) return transactions to emptyList()
        val badOrders = best.first.mapIndexedNotNull { index, transaction ->
            if (index in best.second) transaction.order else null
        }.toSet()
        val warnings = best.first.filter { it.order in badOrders }.mapNotNull { it.page }
            .distinct().sorted().map { page ->
                "Page $page: running balance does not match adjacent rows; review manually."
            }
        val updated = transactions.map { transaction ->
            if (transaction.order in badOrders) {
                transaction.copy(warning = addWarning(transaction.warning, "Running balance mismatch; review manually."))
            } else {
                transaction
            }
        }
        return updated to warnings
    }

    /** Returns indexes in the candidate sequence whose running balance does not reconcile. */
    private fun balanceMismatches(
        sequence: List<PdfImportTransaction>,
        initialBalancePaise: Long?
    ): Set<Int> {
        val mismatches = mutableSetOf<Int>()
        fun signedAmount(transaction: PdfImportTransaction): Long = when (transaction.kind) {
            TransactionKind.INCOME -> transaction.amountPaise
            TransactionKind.EXPENSE -> -transaction.amountPaise
        }

        if (initialBalancePaise != null && sequence.isNotEmpty()) {
            val first = sequence.first()
            val firstBalance = first.balancePaise
            if (firstBalance != null) {
                val expected = try {
                    Math.addExact(initialBalancePaise, signedAmount(first))
                } catch (_: ArithmeticException) {
                    mismatches += 0
                    null
                }
                if (expected != null && expected != firstBalance) mismatches += 0
            }
        }
        for (index in 1 until sequence.size) {
            val previous = sequence[index - 1]
            val current = sequence[index]
            val previousBalance = previous.balancePaise ?: continue
            val currentBalance = current.balancePaise ?: continue
            val expected = try {
                Math.addExact(previousBalance, signedAmount(current))
            } catch (_: ArithmeticException) {
                mismatches += index
                continue
            }
            if (expected != currentBalance) mismatches += index
        }
        return mismatches
    }

    private fun <T> List<T>.indexedGroups(key: (T) -> Any?): List<IntRange> {
        if (isEmpty()) return emptyList()
        val groups = mutableListOf<IntRange>()
        var start = 0
        for (index in 1..size) {
            if (index == size || key(this[index]) != key(this[start])) {
                groups += start until index
                start = index
            }
        }
        return groups
    }

    private fun <T> List<T>.withRangeReversed(range: IntRange): List<T> {
        val middle = subList(range.first, range.last + 1).reversed()
        return take(range.first) + middle + drop(range.last + 1)
    }

    private fun <T> List<T>.withAllDateGroupsReversed(groups: List<IntRange>): List<T> =
        groups.fold(this) { current, range -> current.withRangeReversed(range) }

    private fun addWarning(existing: String?, new: String): String =
        listOfNotNull(existing, new).joinToString("; ")

    private fun normalizeHeader(value: String): String = value
        .lowercase(Locale.ROOT)
        .replace(Regex("[^a-z0-9]+"), " ")
        .trim()
        .replace(Regex("\\s+"), " ")

    private fun isPageFooter(line: PdfTextLine): Boolean = pageFooter.matches(line.text)

    private fun abs(value: Float): Float = if (value < 0f) -value else value
}
