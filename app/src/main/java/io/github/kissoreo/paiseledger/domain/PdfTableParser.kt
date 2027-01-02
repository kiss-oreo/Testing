package io.github.kissoreo.paiseledger.domain

import java.time.LocalDate
import java.util.Locale
import kotlin.math.abs
import kotlin.math.max

/**
 * Position-based parser for bank table statements. In particular, it does not
 * depend on whitespace between right-aligned numeric cells: glyph positions and
 * header anchors determine the column before an amount is interpreted.
 */
internal object PdfTableParser {
    private enum class Column {
        DATE, CHEQUE, PARTICULARS, DEPOSIT, WITHDRAWAL, DEBIT, CREDIT, BALANCE, BRANCH
    }

    private enum class BalanceLabel { NONE, OPENING, CLOSING }

    private data class Anchor(val column: Column, val x: Float, val endX: Float) {
        val center: Float get() = (x + endX) / 2f
    }

    private data class Layout(val anchors: List<Anchor>) {
        fun anchor(column: Column): Anchor? = anchors.firstOrNull { it.column == column }
    }

    private data class Token(
        val text: String,
        val x: Float,
        val endX: Float,
        val sourceCell: Int = -1
    ) {
        val center: Float get() = (x + endX) / 2f
    }

    private data class AmountCandidate(
        val column: Column?,
        val paise: Long?,
        val marker: TransactionKind?,
        val text: String
    )

    private data class LineInfo(
        val line: PdfTextLine,
        val date: LocalDate?,
        val dateText: String,
        val descriptionParts: List<String>,
        val amounts: List<AmountCandidate>,
        val rawText: String,
        val balanceLabel: BalanceLabel,
        val metadata: Boolean
    ) {
        val description: String get() = descriptionParts.joinToString(" ").trim()
        val hasDirectionalAmount: Boolean get() = amounts.any {
            it.paise != null && it.column.isDirectional()
        }
    }

    private data class PreparedLine(val info: LineInfo?, val header: Boolean)

    private data class PendingRow(
        val bank: PdfBank,
        var date: LocalDate?,
        var dateText: String,
        val page: Int,
        val order: Int,
        val descriptionParts: MutableList<String>,
        val amounts: MutableList<AmountCandidate>,
        val rawParts: MutableList<String>
    ) {
        val hasDirectionalAmount: Boolean get() = amounts.any {
            it.paise != null && it.column.isDirectional()
        }
    }

    private data class TableOutcome(
        val transaction: PdfImportTransaction? = null,
        val unreadable: PdfUnreadableRow? = null
    )

    private val tableDatePrefix = Regex("""^(\d{1,2}[-/]\d{1,2}[-/]\d{4})(?:\s+|$)""")
    private val completeDate = Regex("""^\d{1,2}[-/]\d{1,2}[-/]\d{4}$""")
    private val openingBalance = Regex(
        """(?i)\b(opening\s+balance|balance\s+(?:b/?f|brought\s+forward)|brought\s+forward\s+balance)\b"""
    )
    private val closingBalance = Regex(
        """(?i)\b(closing\s+balance|balance\s+(?:c/?f|carried\s+forward)|carried\s+forward\s+balance)\b"""
    )
    private val pageFooter = Regex("""(?i)^\s*(?:page\s+\d+(?:\s+of\s+\d+)?|\d+\s*/\s*\d+)\s*$""")
    private val metadataWords = Regex(
        """(?i)\b(client|customer|account|phone|mobile|ifsc|address|pan|email)\b"""
    )
    private val metadataPunctuation = Regex(
        """(?i)\b(?:client|customer|account|phone|mobile|ifsc|address|pan|email)\s*[:#-]"""
    )

    private val directionalColumns = setOf(Column.DEPOSIT, Column.WITHDRAWAL, Column.DEBIT, Column.CREDIT)
    private val amountColumns = setOf(
        Column.DEPOSIT, Column.WITHDRAWAL, Column.DEBIT, Column.CREDIT, Column.BALANCE
    )

    fun parse(lines: List<PdfTextLine>, bank: PdfBank): PdfStatementResult {
        val prepared = prepare(lines, bank)
        val infos = prepared.mapNotNull { it.info }
        val dateOnLastLine = bank == PdfBank.AXIS && detectAxisDateOnLastLine(infos)
        val transactions = mutableListOf<PdfImportTransaction>()
        val unreadable = mutableListOf<PdfUnreadableRow>()
        val balanceIssues = mutableListOf<String>()
        var pending: PendingRow? = null
        var openingBalancePaise: Long? = null
        var closingBalancePaise: Long? = null
        var order = 0

        fun startRow(info: LineInfo): PendingRow = PendingRow(
            bank = bank,
            date = info.date,
            dateText = info.dateText,
            page = info.line.page,
            order = order++,
            descriptionParts = info.descriptionParts.toMutableList(),
            amounts = info.amounts.toMutableList(),
            rawParts = mutableListOf(info.rawText)
        ).also { pending = it }

        fun finishPending() {
            val current = pending ?: return
            pending = null
            val outcome = finishRow(current)
            outcome.transaction?.let(transactions::add)
            outcome.unreadable?.let(unreadable::add)
        }

        prepared.forEach { preparedLine ->
            if (preparedLine.header) return@forEach
            val info = preparedLine.info ?: return@forEach
            if (isPageFooter(info.line)) return@forEach

            // Balance rows are reconciliation anchors, never ledger rows or
            // unreadable transactions. This also handles undated opening rows.
            if (info.balanceLabel != BalanceLabel.NONE) {
                finishPending()
                val balance = info.amounts.firstOrNull {
                    it.column == Column.BALANCE && it.paise != null
                }?.paise
                when (info.balanceLabel) {
                    BalanceLabel.OPENING -> {
                        if (balance != null) openingBalancePaise = balance
                        else balanceIssues += "Opening balance is missing or unreadable."
                    }
                    BalanceLabel.CLOSING -> {
                        if (balance != null) closingBalancePaise = balance
                        else balanceIssues += "Closing balance is missing or unreadable."
                    }
                    BalanceLabel.NONE -> Unit
                }
                return@forEach
            }

            // Client/account/phone/IFSC details are statement metadata. Do not
            // turn their phone numbers or account digits into transaction rows.
            if (info.metadata) return@forEach

            val current = pending
            if (info.dateText.isNotEmpty()) {
                if (current != null && current.date == null && !current.hasDirectionalAmount) {
                    // Axis can print the date on the last description line. Fill
                    // the already-buffered row instead of starting a new one.
                    current.date = info.date
                    current.dateText = info.dateText
                    current.descriptionParts += info.descriptionParts
                    current.amounts += info.amounts
                    current.rawParts += info.rawText
                    if (dateOnLastLine && current.hasDirectionalAmount) finishPending()
                } else {
                    finishPending()
                    startRow(info)
                    if (dateOnLastLine && pending?.hasDirectionalAmount == true) finishPending()
                }
                return@forEach
            }

            if (current == null) {
                if (info.descriptionParts.isNotEmpty() || info.amounts.isNotEmpty()) {
                    startRow(info)
                }
                return@forEach
            }

            if (current.date == null) {
                current.descriptionParts += info.descriptionParts
                current.amounts += info.amounts
                current.rawParts += info.rawText
                // In the usual date-first layout an amount before any date is
                // an incomplete row, not a continuation of a later transaction.
                if (!dateOnLastLine && info.amounts.isNotEmpty()) finishPending()
                return@forEach
            }

            if (dateOnLastLine && current.hasDirectionalAmount) {
                finishPending()
                startRow(info)
                return@forEach
            }

            if (info.amounts.isNotEmpty() && current.hasDirectionalAmount) {
                finishPending()
                startRow(info)
                return@forEach
            }

            current.descriptionParts += info.descriptionParts
            current.amounts += info.amounts
            current.rawParts += info.rawText
        }
        finishPending()

        val credits = sumAmounts(transactions.filter { it.kind == TransactionKind.INCOME })
        val debits = sumAmounts(transactions.filter { it.kind == TransactionKind.EXPENSE })
        val opening = openingBalancePaise
        val creditTotal = credits
        val debitTotal = debits
        val expected = if (opening != null && creditTotal != null && debitTotal != null) {
            try {
                Math.subtractExact(Math.addExact(opening, creditTotal), debitTotal)
            } catch (_: ArithmeticException) {
                null
            }
        } else {
            null
        }
        val reason = when {
            openingBalancePaise == null && closingBalancePaise == null ->
                "opening and closing balances are missing"
            openingBalancePaise == null -> "opening balance is missing"
            closingBalancePaise == null -> "closing balance is missing"
            unreadable.isNotEmpty() -> "unreadable transaction rows remain"
            credits == null || debits == null || expected == null -> "amount total overflowed"
            else -> null
        }
        val reconciliation = PdfBalanceCheck(
            openingBalancePaise = openingBalancePaise,
            creditsPaise = credits,
            debitsPaise = debits,
            closingBalancePaise = closingBalancePaise,
            expectedClosingPaise = expected,
            matches = if (reason == null) expected == closingBalancePaise else null,
            reason = reason
        )
        val result = PdfStatementParser.finishResult(
            bank = bank,
            transactions = transactions,
            unreadable = unreadable,
            checkBalances = true,
            initialBalancePaise = openingBalancePaise,
            reconciliation = reconciliation
        )
        return if (balanceIssues.isEmpty()) result else result.copy(
            balanceWarnings = (result.balanceWarnings + balanceIssues).distinct()
        )
    }

    private fun prepare(lines: List<PdfTextLine>, bank: PdfBank): List<PreparedLine> {
        var layout: Layout? = null
        return lines.map { line ->
            val header = headerLayout(line, bank)
            if (header != null) layout = header
            val info = if (header == null && layout != null) {
                lineInfo(line, layout!!, bank)
            } else {
                null
            }
            PreparedLine(info = info, header = header != null)
        }
    }

    private fun detectAxisDateOnLastLine(infos: List<LineInfo>): Boolean {
        val firstDate = infos.indexOfFirst {
            it.dateText.isNotEmpty() && it.balanceLabel == BalanceLabel.NONE
        }
        if (firstDate > 0 && infos.take(firstDate).any { info ->
            info.balanceLabel == BalanceLabel.NONE && info.dateText.isEmpty() &&
                info.descriptionParts.isNotEmpty() && info.amounts.isEmpty() && !info.metadata
        }) return true
        return infos.indices.any { index ->
            val info = infos[index]
            if (info.dateText.isEmpty() || info.descriptionParts.isNotEmpty() ||
                info.balanceLabel != BalanceLabel.NONE || index == 0
            ) return@any false
            val previous = infos[index - 1]
            previous.balanceLabel == BalanceLabel.NONE && previous.dateText.isEmpty() &&
                previous.descriptionParts.isNotEmpty() && previous.amounts.isEmpty() && !previous.metadata
        }
    }

    private fun lineInfo(line: PdfTextLine, layout: Layout, bank: PdfBank): LineInfo {
        val assignments = assignTokens(tokenize(line), layout, bank, line.cells)
        val grouped = assignments.groupBy({ it.first }, { it.second })
        val cells = grouped.mapValues { (_, tokens) ->
            val sorted = tokens.sortedBy { it.x }
            PdfTextCell(
                text = sorted.joinToString(" ") { it.text },
                x = sorted.minOf { it.x },
                endX = sorted.maxOf { it.endX }
            )
        }
        val dateCell = cells[Column.DATE]?.text.orEmpty()
        val dateMatch = tableDatePrefix.find(dateCell.trim())
        val dateText = dateMatch?.groupValues?.get(1).orEmpty()
        val date = dateMatch?.let { PdfMoneyParser.parseDate(it.groupValues[1]) }

        val descriptionTokens = buildList {
            addAll(grouped[Column.CHEQUE].orEmpty())
            addAll(grouped[Column.PARTICULARS].orEmpty())
            val dateRemainder = dateMatch?.let {
                dateCell.substring(it.range.last + 1).trim()
            }.orEmpty()
            if (dateRemainder.isNotBlank()) {
                add(Token(dateRemainder, cells[Column.DATE]?.x ?: 0f, cells[Column.DATE]?.endX ?: 0f))
            }
        }.sortedBy { it.x }
        val descriptionParts = descriptionTokens.map { it.text }.filter { it.isNotBlank() }

        val amounts = amountColumns.mapNotNull { column ->
            val tokens = grouped[column].orEmpty()
            if (tokens.isEmpty()) return@mapNotNull null
            parseAmountGroup(tokens, column)
        } + grouped[null].orEmpty().mapNotNull { token ->
            if (!isNumericToken(token.text)) return@mapNotNull null
            AmountCandidate(null, parseAmountText(token.text)?.paise, null, token.text)
        }
        val description = descriptionParts.joinToString(" ")
        val balanceLabel = when {
            openingBalance.containsMatchIn(description) || openingBalance.containsMatchIn(line.text) ->
                BalanceLabel.OPENING
            closingBalance.containsMatchIn(description) || closingBalance.containsMatchIn(line.text) ->
                BalanceLabel.CLOSING
            else -> BalanceLabel.NONE
        }
        val metadata = isMetadata(line, description, dateText, amounts, balanceLabel)
        return LineInfo(
            line = line,
            date = date,
            dateText = dateText,
            descriptionParts = descriptionParts,
            amounts = amounts,
            rawText = line.text,
            balanceLabel = balanceLabel,
            metadata = metadata
        )
    }

    private fun assignTokens(
        tokens: List<Token>,
        layout: Layout,
        bank: PdfBank,
        cells: List<PdfTextCell>
    ): List<Pair<Column?, Token>> {
        val orderedAnchors = layout.anchors.sortedBy { it.x }
        val orderedTokens = tokens.sortedBy { it.x }
        val baseColumns = orderedTokens.map { chooseColumn(it, layout, bank) }
        val mergedColumns = mergedNumericColumns(orderedTokens, baseColumns, layout, cells)
        val usedNumericColumns = mutableSetOf<Column>()
        return orderedTokens.mapIndexed { index, token ->
            val overridden = mergedColumns.containsKey(index)
            var column = mergedColumns[index] ?: baseColumns[index]
            if (isNumericToken(token.text) && column.isNumericTableColumn()) {
                val numericColumn = requireNotNull(column)
                if (overridden) {
                    // A merged cell has already been assigned as a complete
                    // sequence. Do not silently move a conflicting token.
                    usedNumericColumns += numericColumn
                } else if (!usedNumericColumns.add(numericColumn)) {
                    val currentX = layout.anchor(numericColumn)?.x
                    val next = orderedAnchors.firstOrNull { anchor ->
                        anchor.column.isNumericTableColumn() && anchor.column !in usedNumericColumns &&
                            currentX != null && anchor.x > currentX
                    }
                    if (next != null) {
                        column = next.column
                        usedNumericColumns += next.column
                    }
                }
            }
            column to token
        }
    }

    /**
     * A PDF text adapter can return several right-aligned values in one cell.
     * Their individual nearest-header assignments can then skip Balance and
     * look like both Debit and Credit. Use the cell boundary and the table's
     * numeric order to recover Amount + Balance + optional Init. Br. only for
     * that merged cell; separate, ambiguous cells are left for review.
     */
    private fun mergedNumericColumns(
        tokens: List<Token>,
        baseColumns: List<Column?>,
        layout: Layout,
        cells: List<PdfTextCell>
    ): Map<Int, Column> {
        val entriesByCell = tokens.mapIndexedNotNull { index, token ->
            val column = baseColumns[index]
            if (token.sourceCell >= 0 && isNumericToken(token.text) &&
                column.isNumericTableColumn()
            ) {
                token.sourceCell to (index to column)
            } else {
                null
            }
        }.groupBy({ it.first }, { it.second })
        val result = mutableMapOf<Int, Column>()
        entriesByCell.forEach { (cellIndex, entries) ->
            if (entries.size !in 2..3) return@forEach
            val indices = entries.map { it.first }
            if (indices != (indices.first()..indices.last()).toList()) return@forEach
            val cell = cells.getOrNull(cellIndex) ?: return@forEach
            val balanceAnchor = layout.anchor(Column.BALANCE) ?: return@forEach
            val contentEnd = max(cell.endX, tokens[indices.last()].endX)
            // A merged amount/balance cell must reach the Balance header. This
            // prevents two ordinary directional cells from being reinterpreted.
            if (contentEnd < balanceAnchor.x - 2f) return@forEach
            val base = entries.map { it.second }
            val directional = base.firstOrNull { it.isDirectional() } ?: return@forEach
            if (!base.first().isDirectional()) return@forEach
            val directionalAnchor = layout.anchor(directional) ?: return@forEach
            if (directionalAnchor.x >= balanceAnchor.x) return@forEach
            // Geometry must not require jumping backwards through the table.
            if (base.zipWithNext().any { (left, right) ->
                val leftAnchor = layout.anchor(requireNotNull(left))
                val rightAnchor = layout.anchor(requireNotNull(right))
                leftAnchor == null || rightAnchor == null || rightAnchor.x < leftAnchor.x
            }) return@forEach
            val branchAnchor = layout.anchor(Column.BRANCH)
            val sequence = when (entries.size) {
                2 -> listOf(directional, Column.BALANCE)
                3 -> {
                    if (branchAnchor == null || branchAnchor.x <= balanceAnchor.x) {
                        return@forEach
                    }
                    listOf(directional, Column.BALANCE, Column.BRANCH)
                }
                else -> return@forEach
            }
            sequence.forEachIndexed { offset, column ->
                result[indices[offset]] = column
            }
        }
        return result
    }

    private fun chooseColumn(token: Token, layout: Layout, bank: PdfBank): Column? {
        val dateAnchor = layout.anchor(Column.DATE)
        if (dateAnchor != null && completeDate.matches(token.text.trim())) return Column.DATE
        if (isNumericToken(token.text)) {
            val candidates = layout.anchors.filter { it.column != Column.DATE }
            if (candidates.isEmpty()) return null
            val selected = candidates.minByOrNull { anchor ->
                when (anchor.column) {
                    Column.PARTICULARS -> abs(token.x - anchor.x) + abs(token.endX - anchor.endX) * 0.15f
                    Column.BRANCH -> abs(token.endX - anchor.endX) + abs(token.center - anchor.center) * 0.05f
                    else -> abs(token.endX - anchor.endX) + abs(token.center - anchor.center) * 0.05f
                }
            }
            return selected?.column
        }
        if (isDirectionMarker(token.text)) {
            val candidates = layout.anchors.filter { it.column in directionalColumns }
            return candidates.minByOrNull {
                abs(token.center - it.center) + abs(token.endX - it.endX) * 0.25f
            }?.column
        }

        // Narration is text, not an amount. Keep it in the text columns even if
        // a long remark extends into the horizontal space of a numeric header.
        val textColumns = layout.anchors.filter {
            it.column == Column.DATE || it.column == Column.CHEQUE ||
                it.column == Column.PARTICULARS || it.column == Column.BRANCH
        }
        if (textColumns.isNotEmpty()) {
            return textColumns.minByOrNull { abs(token.x - it.x) }?.column
        }
        return layout.anchors.minByOrNull { abs(token.center - it.center) }?.column
    }

    private fun parseAmountGroup(tokens: List<Token>, column: Column): AmountCandidate {
        val text = tokens.sortedBy { it.x }.joinToString(" ") { it.text }
        val combined = parseAmountText(text)
        if (combined != null) return combined.copy(column = column, text = text)
        val individual = tokens.mapNotNull { token ->
            parseAmountText(token.text)?.let { it.copy(column = column, text = token.text) }
        }
        if (individual.size == 1 && tokens.size <= 2 &&
            tokens.all { isDirectionMarker(it.text) || parseAmountText(it.text) != null }
        ) {
            return individual.single()
        }
        return AmountCandidate(column, null, null, text)
    }

    private fun parseAmountText(raw: String): AmountCandidate? {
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
        return AmountCandidate(null, paise, marker, raw)
    }

    private fun finishRow(pending: PendingRow): TableOutcome {
        val raw = pending.rawParts.joinToString(" | ")
        val rawDescription = pending.descriptionParts.joinToString(" ").trim()
        val transactionId = StatementReferenceRules.extractTransactionId(rawDescription)
        val utr = StatementReferenceRules.extractUtr(rawDescription)
        val description = StatementReferenceRules.categoryNarration(rawDescription)
        val directional = pending.amounts.filter {
            it.column.isDirectional() && it.paise != null
        }
        val balances = pending.amounts.filter { it.column == Column.BALANCE && it.paise != null }
        val unknown = pending.amounts.filter { it.paise == null || it.column == null }
        val expectedKind = when (directional.singleOrNull()?.column) {
            Column.DEPOSIT, Column.CREDIT -> TransactionKind.INCOME
            Column.WITHDRAWAL, Column.DEBIT -> TransactionKind.EXPENSE
            else -> null
        }
        val reason = when {
            pending.date == null -> "The transaction date is unreadable."
            description.isBlank() -> "The transaction particulars are unreadable."
            unknown.isNotEmpty() -> "An amount column could not be identified from its position."
            directional.size != 1 || expectedKind == null ->
                "Expected one deposit/withdrawal or debit/credit amount."
            balances.size > 1 -> "More than one running balance was found."
            directional.single().paise!! <= 0L -> "The transaction amount must be greater than zero."
            directional.single().marker != null &&
                directional.single().marker != expectedKind -> "Dr/Cr marker conflicts with its column."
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
                    amountText = pending.amounts.joinToString(" ") { it.text },
                    dateText = pending.dateText,
                    kind = expectedKind ?: TransactionKind.EXPENSE
                )
            )
        }
        val amount = directional.single()
        val balance = balances.singleOrNull()?.paise
        return TableOutcome(
            transaction = PdfImportTransaction(
                source = pending.bank,
                occurredOn = pending.date,
                description = description,
                amountPaise = amount.paise!!,
                kind = expectedKind!!,
                balancePaise = balance,
                utr = utr,
                transactionId = transactionId,
                page = pending.page,
                warning = if (balance == null) {
                    "Running balance is missing or unreadable; review manually."
                } else {
                    null
                },
                order = pending.order
            )
        )
    }

    private fun isMetadata(
        line: PdfTextLine,
        description: String,
        dateText: String,
        amounts: List<AmountCandidate>,
        balanceLabel: BalanceLabel
    ): Boolean {
        if (balanceLabel != BalanceLabel.NONE || isPageFooter(line)) return false
        val hasDirectional = amounts.any { it.paise != null && it.column.isDirectional() }
        if (hasDirectional) return false
        if (!metadataWords.containsMatchIn(line.text)) return false
        // A dated transaction with an amount is never metadata. Undated client
        // details and labelled phone/IFSC/account rows are always metadata.
        return dateText.isEmpty() || metadataPunctuation.containsMatchIn(line.text) ||
            description.equals(line.text.trim(), ignoreCase = true)
    }

    private fun isPageFooter(line: PdfTextLine): Boolean = pageFooter.matches(line.text)

    private fun headerLayout(line: PdfTextLine, bank: PdfBank): Layout? {
        val tokens = tokenize(line)
        val anchors = mutableListOf<Anchor>()
        var index = 0
        while (index < tokens.size) {
            val match = matchHeader(tokens, index, bank)
            if (match == null) {
                index++
                continue
            }
            anchors += Anchor(
                column = match.column,
                x = tokens[index].x,
                endX = tokens[match.endIndex].endX
            )
            index = match.endIndex + 1
        }
        val distinct = anchors.distinctBy { it.column }.sortedBy { it.x }
        val columns = distinct.map { it.column }.toSet()
        val valid = columns.contains(Column.DATE) && columns.contains(Column.PARTICULARS) &&
            columns.contains(Column.BALANCE) && when (bank) {
                PdfBank.AXIS -> columns.contains(Column.DEBIT) && columns.contains(Column.CREDIT)
                PdfBank.CANARA -> columns.contains(Column.DEPOSIT) && columns.contains(Column.WITHDRAWAL)
                PdfBank.PHONEPE -> false
            }
        return if (valid) Layout(distinct) else null
    }

    private data class HeaderMatch(val column: Column, val endIndex: Int)

    private fun matchHeader(tokens: List<Token>, index: Int, bank: PdfBank): HeaderMatch? {
        val current = normalizeToken(tokens[index].text)
        val next = tokens.getOrNull(index + 1)?.let { normalizeToken(it.text) }.orEmpty()
        fun one(column: Column) = HeaderMatch(column, index)
        fun two(column: Column) = HeaderMatch(column, index + 1)
        return when {
            current == "trandate" || current == "transactiondate" -> one(Column.DATE)
            (current == "tran" || current == "transaction") && next == "date" -> two(Column.DATE)
            current == "date" -> one(Column.DATE)
            current == "chqno" || current == "chequeno" || current == "chequenumber" -> one(Column.CHEQUE)
            (current == "chq" || current == "cheque") && next in setOf("no", "number") -> two(Column.CHEQUE)
            current == "chq" || current == "cheque" -> one(Column.CHEQUE)
            current == "particular" || current == "particulars" -> one(Column.PARTICULARS)
            current in setOf("deposit", "deposits", "depositamount") && bank == PdfBank.CANARA ->
                one(Column.DEPOSIT)
            current in setOf("withdrawal", "withdrawals", "withdrawalamount") && bank == PdfBank.CANARA ->
                one(Column.WITHDRAWAL)
            current in setOf("debit", "debitamount") && bank == PdfBank.AXIS -> one(Column.DEBIT)
            current in setOf("credit", "creditamount") && bank == PdfBank.AXIS -> one(Column.CREDIT)
            current == "balance" || current == "runningbalance" -> one(Column.BALANCE)
            current == "initbr" || current == "initialbranch" -> one(Column.BRANCH)
            (current == "init" || current == "initial") && next in setOf("br", "branch") -> two(Column.BRANCH)
            current == "init" || current == "initial" -> one(Column.BRANCH)
            else -> null
        }
    }

    private fun normalizeToken(value: String): String = value
        .lowercase(Locale.ROOT)
        .replace(Regex("[^a-z0-9]+"), "")

    private fun tokenize(line: PdfTextLine): List<Token> {
        val fromGlyphs = tokenizeGlyphs(line.glyphs)
        return if (fromGlyphs.isNotEmpty()) {
            fromGlyphs.map { token ->
                token.copy(sourceCell = sourceCell(token, line.cells))
            }
        } else {
            tokenizeCells(line.cells)
        }
    }

    private fun sourceCell(token: Token, cells: List<PdfTextCell>): Int {
        val containing = cells.mapIndexedNotNull { index, cell ->
            if (token.x >= cell.x - 1f && token.endX <= cell.endX + 1f) index else null
        }
        if (containing.isNotEmpty()) {
            return containing.minByOrNull { index ->
                cells[index].endX - cells[index].x
            } ?: -1
        }
        return cells.mapIndexedNotNull { index, cell ->
            if (token.center >= cell.x - 1f && token.center <= cell.endX + 1f) {
                index to cell.x
            } else {
                null
            }
        }.maxByOrNull { it.second }?.first ?: -1
    }

    private fun tokenizeCells(cells: List<PdfTextCell>): List<Token> = cells
        .mapIndexed { index, cell -> index to cell }
        .sortedBy { it.second.x }
        .flatMap { (index, cell) ->
            splitText(cell.text, cell.x, max(cell.endX - cell.x, 1f), index)
        }

    private fun tokenizeGlyphs(glyphs: List<PdfGlyph>): List<Token> {
        if (glyphs.isEmpty()) return emptyList()
        val result = mutableListOf<Token>()
        var buffer = StringBuilder()
        var startX = 0f
        var endX = 0f
        var previousEnd: Float? = null

        fun finish() {
            if (buffer.isNotBlank()) {
                result += Token(buffer.toString().trim(), startX, endX)
            }
            buffer = StringBuilder()
            previousEnd = null
        }

        glyphs.sortedBy { it.x }.forEach { glyph ->
            val text = glyph.text
            val width = max(glyph.width, 1f)
            val hasSpace = text.any { it.isWhitespace() }
            val numericChunk = text.length > 1 && text.any { it.isDigit() } && !hasSpace
            if (hasSpace || numericChunk) {
                finish()
                result += splitText(text, glyph.x, width)
                previousEnd = null
                return@forEach
            }
            val gap = previousEnd?.let { glyph.x - it } ?: 0f
            if (buffer.isNotEmpty() && gap >= 1.5f) finish()
            if (buffer.isEmpty()) startX = glyph.x
            buffer.append(text)
            endX = max(endX, glyph.x + width)
            previousEnd = endX
        }
        finish()
        return result
    }

    private fun splitText(
        text: String,
        x: Float,
        width: Float,
        sourceCell: Int = -1
    ): List<Token> {
        if (text.isBlank()) return emptyList()
        val characterWidth = width / text.length.coerceAtLeast(1)
        return Regex("""\S+""").findAll(text).map { match ->
            Token(
                text = match.value,
                x = x + match.range.first * characterWidth,
                endX = x + (match.range.last + 1) * characterWidth,
                sourceCell = sourceCell
            )
        }.toList()
    }

    private fun isNumericToken(value: String): Boolean {
        var cleaned = value.trim()
            .replace("₹", "")
            .replace(Regex("(?i)^rs\\.?"), "")
            .replace(Regex("(?i)(dr|cr)\\.?$"), "")
            .replace(Regex("(?i)^(dr|cr)\\.?"), "")
        if (cleaned.isEmpty()) return false
        cleaned = cleaned.replace("−", "-")
        return cleaned.any { it.isDigit() } && cleaned.all {
            it.isDigit() || it in setOf(',', '.', '-', '+', '(', ')')
        }
    }

    private fun Column?.isDirectional(): Boolean = when (this) {
        Column.DEPOSIT, Column.WITHDRAWAL, Column.DEBIT, Column.CREDIT -> true
        else -> false
    }

    private fun Column?.isNumericTableColumn(): Boolean = when (this) {
        Column.DEPOSIT, Column.WITHDRAWAL, Column.DEBIT, Column.CREDIT,
        Column.BALANCE, Column.BRANCH -> true
        else -> false
    }

    private fun isDirectionMarker(value: String): Boolean =
        value.trim().lowercase(Locale.ROOT).trim('.', ':', '-') in setOf("dr", "cr")

    private fun sumAmounts(transactions: List<PdfImportTransaction>): Long? {
        var total = 0L
        return try {
            transactions.forEach { transaction ->
                total = Math.addExact(total, transaction.amountPaise)
            }
            total
        } catch (_: ArithmeticException) {
            null
        }
    }
}
