package io.github.kissoreo.paiseledger.domain

import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException
import java.time.format.ResolverStyle
import java.util.Locale

class CsvParseException(message: String) : IllegalArgumentException(message)

/** Parser for common Indian bank-statement CSV layouts. No data is persisted here. */
object CsvParser {
    private val DATE_HEADERS = setOf(
        "date", "transaction date", "txn date", "value date", "posting date",
        "booking date", "date of transaction", "date of txn"
    )
    private val DESCRIPTION_HEADERS = setOf(
        "description", "narration", "particulars", "particular", "details",
        "transaction details", "remarks"
    )
    private val REFERENCE_HEADERS = setOf(
        "reference", "reference number", "reference no", "ref no", "ref number",
        "txn reference", "transaction reference", "upi reference", "imps reference",
        "neft reference", "upi ref", "upi ref no", "imps ref", "imps ref no",
        "neft ref", "neft ref no", "cheque number", "cheque no", "utr", "utr number"
    )
    private val AMOUNT_HEADERS = setOf(
        "amount", "transaction amount", "txn amount", "value", "transaction value", "amt"
    )
    private val DEBIT_HEADERS = setOf(
        "debit", "debits", "debit amount", "withdrawal", "withdrawals",
        "withdrawal amount", "dr", "dr amount", "money out", "outflow", "paid"
    )
    private val CREDIT_HEADERS = setOf(
        "credit", "credits", "credit amount", "deposit", "deposits", "deposit amount",
        "cr", "cr amount", "money in", "inflow", "received"
    )
    private val DIRECTION_HEADERS = setOf(
        "dr cr", "drcr", "dr cr marker", "d c", "type", "transaction type", "direction",
        "debit credit"
    )

    private val DATE_FORMATTERS = listOf(
        dateFormatter("dd/MM/uuuu", Locale.ROOT),
        dateFormatter("dd-MM-uuuu", Locale.ROOT),
        dateFormatter("dd MMM uuuu", Locale.ENGLISH),
        dateFormatter("dd-MMM-uuuu", Locale.ENGLISH),
        dateFormatter("uuuu-MM-dd", Locale.ROOT)
    )

    fun parse(input: String): List<CsvReviewRow> {
        val records = parseRecords(input)
        if (records.isEmpty()) throw CsvParseException("CSV contains no rows")

        val headerIndex = records.indexOfFirst { record -> isHeader(record) }
        if (headerIndex < 0) {
            throw CsvParseException("CSV needs date, description and amount headers")
        }

        val headers = records[headerIndex].map(::normalizeHeader)
        val dateIndex = findHeader(headers, DATE_HEADERS)
        val descriptionIndex = findHeader(headers, DESCRIPTION_HEADERS)
            ?: findHeader(headers, REFERENCE_HEADERS)
        val referenceIndex = findHeader(headers, REFERENCE_HEADERS)
        val amountIndex = findHeader(headers, AMOUNT_HEADERS)
        val debitIndex = findHeader(headers, DEBIT_HEADERS)
        val creditIndex = findHeader(headers, CREDIT_HEADERS)
        val directionIndex = findHeader(headers, DIRECTION_HEADERS)
        if (dateIndex == null || descriptionIndex == null ||
            (amountIndex == null && debitIndex == null && creditIndex == null)
        ) {
            throw CsvParseException("CSV needs date, description and amount columns")
        }

        // Keep original record indexes so blank lines do not shift row-number errors.
        val dataRows = records.mapIndexedNotNull { index, record ->
            if (index > headerIndex && record.any { it.isNotBlank() }) index to record else null
        }
        if (dataRows.isEmpty()) throw CsvParseException("CSV contains no transactions")

        val rows = dataRows.map { (index, record) ->
            parseRow(
                record = record,
                rowNumber = index + 1,
                dateIndex = dateIndex,
                descriptionIndex = descriptionIndex,
                referenceIndex = referenceIndex,
                amountIndex = amountIndex,
                debitIndex = debitIndex,
                creditIndex = creditIndex,
                directionIndex = directionIndex
            )
        }
        // The ViewModel adds checks against transactions already in Room.
        return CsvDuplicates.mark(rows, emptyList())
    }

    private fun isHeader(record: List<String>): Boolean {
        val headers = record.map(::normalizeHeader)
        return headers.any { it in DATE_HEADERS } &&
            headers.any { it in DESCRIPTION_HEADERS || it in REFERENCE_HEADERS } &&
            (headers.any { it in AMOUNT_HEADERS } ||
                headers.any { it in DEBIT_HEADERS } ||
                headers.any { it in CREDIT_HEADERS })
    }

    private fun parseRow(
        record: List<String>,
        rowNumber: Int,
        dateIndex: Int,
        descriptionIndex: Int,
        referenceIndex: Int?,
        amountIndex: Int?,
        debitIndex: Int?,
        creditIndex: Int?,
        directionIndex: Int?
    ): CsvReviewRow {
        val occurredOn = parseDate(cell(record, dateIndex))
            ?: throw CsvParseException("Row $rowNumber: invalid or missing date")

        val descriptionCell = cell(record, descriptionIndex)
        val referenceCell = cell(record, referenceIndex)
        val description = when {
            descriptionCell.isBlank() && referenceCell.isBlank() -> ""
            descriptionCell.isBlank() -> referenceCell
            referenceCell.isBlank() || referenceCell == descriptionCell -> descriptionCell
            else -> "$descriptionCell | $referenceCell"
        }
        if (description.isBlank()) {
            throw CsvParseException("Row $rowNumber: missing description")
        }

        val debitText = cell(record, debitIndex)
        val creditText = cell(record, creditIndex)
        val amountText = cell(record, amountIndex)
        val debitPresent = debitText.isNotBlank() && !isZeroAmount(debitText)
        val creditPresent = creditText.isNotBlank() && !isZeroAmount(creditText)
        val amountPresent = amountText.isNotBlank() && !isZeroAmount(amountText)
        val sourceKind: TransactionKind?
        val amountSource: String
        when {
            debitPresent && creditPresent ->
                throw CsvParseException("Row $rowNumber: both debit and credit are filled")
            debitPresent -> {
                amountSource = debitText
                sourceKind = TransactionKind.EXPENSE
            }
            creditPresent -> {
                amountSource = creditText
                sourceKind = TransactionKind.INCOME
            }
            amountPresent -> {
                amountSource = amountText
                sourceKind = null
            }
            debitText.isNotBlank() || creditText.isNotBlank() || amountText.isNotBlank() ->
                throw CsvParseException("Row $rowNumber: amount must be greater than zero")
            else -> throw CsvParseException("Row $rowNumber: missing amount")
        }

        val parsed = parseAmount(amountSource, rowNumber)
        if (parsed.value == 0L) {
            throw CsvParseException("Row $rowNumber: amount must be greater than zero")
        }
        val direction = directionFromText(cell(record, directionIndex))
        val descriptionDirection = directionFromDescription(description)
        val explicitKinds = listOfNotNull(
            sourceKind,
            direction,
            parsed.marker,
            descriptionDirection
        ).distinct()
        if (explicitKinds.size > 1) {
            throw CsvParseException("Row $rowNumber: conflicting Dr/Cr markers")
        }

        val kind = explicitKinds.singleOrNull() ?: when {
            parsed.value < 0 -> TransactionKind.EXPENSE
            else -> throw CsvParseException(
                "Row $rowNumber: add Dr/Cr or use debit/credit columns"
            )
        }
        if (parsed.value < 0 && kind == TransactionKind.INCOME) {
            throw CsvParseException("Row $rowNumber: negative credit amount")
        }
        val amountPaise = try {
            if (parsed.value < 0) Math.negateExact(parsed.value) else parsed.value
        } catch (_: ArithmeticException) {
            throw CsvParseException("Row $rowNumber: amount is too large")
        }

        return CsvReviewRow(
            rowNumber = rowNumber,
            transaction = CsvTransaction(
                amountPaise = amountPaise,
                currency = INR,
                kind = kind,
                description = description,
                occurredOn = occurredOn
            )
        )
    }

    private data class ParsedAmount(val value: Long, val marker: TransactionKind?)

    private fun isZeroAmount(raw: String): Boolean {
        val withoutMarkers = raw.trim().replace(Regex("(?i)(dr|cr)\\.?"), "")
        return try {
            InrMoney.parse(withoutMarkers) == 0L
        } catch (_: Exception) {
            false
        }
    }

    private fun parseAmount(raw: String, rowNumber: Int): ParsedAmount {
        var value = raw.trim()
        var marker: TransactionKind? = null

        val prefix = Regex("^(Dr|Cr)\\.?\\s*", RegexOption.IGNORE_CASE)
        val prefixMatch = prefix.find(value)
        if (prefixMatch != null) {
            val remainder = value.substring(prefixMatch.range.last + 1)
            if (remainder.firstOrNull()?.isDigit() == true ||
                remainder.startsWith("-") || remainder.startsWith("+")
            ) {
                marker = if (prefixMatch.groupValues[1].equals("Dr", true)) {
                    TransactionKind.EXPENSE
                } else {
                    TransactionKind.INCOME
                }
                value = remainder
            }
        }

        val trimmedValue = value.trimEnd()
        val suffix = Regex("(Dr|Cr)\\.?$", RegexOption.IGNORE_CASE)
        val suffixMatch = suffix.find(trimmedValue)
        if (suffixMatch != null) {
            val beforeMarker = trimmedValue.substring(0, suffixMatch.range.first).trimEnd()
            if (beforeMarker.lastOrNull()?.isDigit() == true) {
                val suffixKind = if (suffixMatch.groupValues[1].equals("Dr", true)) {
                    TransactionKind.EXPENSE
                } else {
                    TransactionKind.INCOME
                }
                if (marker != null && marker != suffixKind) {
                    throw CsvParseException("Row $rowNumber: conflicting Dr/Cr markers")
                }
                marker = suffixKind
                value = beforeMarker
            }
        }

        val normalized = value.replace(Regex("\\s+"), "")
        val parsed = try {
            InrMoney.parse(normalized)
        } catch (_: Exception) {
            throw CsvParseException("Row $rowNumber: invalid amount")
        }
        return ParsedAmount(parsed, marker)
    }

    private fun dateFormatter(pattern: String, locale: Locale): DateTimeFormatter =
        DateTimeFormatter.ofPattern(pattern, locale).withResolverStyle(ResolverStyle.STRICT)

    private fun parseDate(value: String): LocalDate? {
        val text = value.trim()
        for (formatter in DATE_FORMATTERS) {
            try {
                return LocalDate.parse(text, formatter)
            } catch (_: DateTimeParseException) {
                // Try the next supported bank-statement layout.
            }
        }
        return null
    }

    private fun directionFromText(value: String): TransactionKind? = when (normalizeHeader(value)) {
        "dr", "d", "debit", "debits", "withdrawal", "withdrawals", "money out", "outflow" ->
            TransactionKind.EXPENSE
        "cr", "c", "credit", "credits", "deposit", "deposits", "money in", "inflow" ->
            TransactionKind.INCOME
        else -> null
    }

    private fun directionFromDescription(description: String): TransactionKind? {
        val value = description.trim()
        return when {
            value.startsWith("Dr ", true) || value.endsWith(" Dr", true) -> TransactionKind.EXPENSE
            value.startsWith("Cr ", true) || value.endsWith(" Cr", true) -> TransactionKind.INCOME
            else -> null
        }
    }

    private fun cell(record: List<String>, index: Int?): String =
        if (index == null || index >= record.size) "" else record[index].trim()

    private fun findHeader(headers: List<String>, aliases: Set<String>): Int? {
        val index = headers.indexOfFirst { it in aliases }
        return if (index < 0) null else index
    }

    private fun normalizeHeader(value: String): String = value
        .trim()
        .removePrefix("\uFEFF")
        .replace(Regex("\\([^)]*\\)"), " ")
        .lowercase(Locale.ROOT)
        .replace(Regex("[^a-z0-9]+"), " ")
        .trim()
        .replace(Regex("\\s+"), " ")

    private fun detectDelimiter(input: String): Char {
        val lines = input.lineSequence().filter { it.isNotBlank() }.take(10).toList()
        val headerLine = lines.firstOrNull { line ->
            val lower = line.lowercase(Locale.ROOT)
            lower.contains("date") &&
                (lower.contains("description") || lower.contains("narration") ||
                    lower.contains("particular") || lower.contains("details") ||
                    lower.contains("reference") || lower.contains("ref"))
        } ?: lines.firstOrNull() ?: return ','
        var bestDelimiter = ','
        var bestCount = 0
        listOf(',', ';', '\t').forEach { candidate ->
            val count = countUnquoted(headerLine, candidate)
            if (count > bestCount) {
                bestCount = count
                bestDelimiter = candidate
            }
        }
        return bestDelimiter
    }

    private fun countUnquoted(line: String, delimiter: Char): Int {
        var count = 0
        var inQuotes = false
        var index = 0
        while (index < line.length) {
            val char = line[index]
            if (char == '"') {
                if (inQuotes && index + 1 < line.length && line[index + 1] == '"') {
                    index++
                } else {
                    inQuotes = !inQuotes
                }
            } else if (!inQuotes && char == delimiter) {
                count++
            }
            index++
        }
        return count
    }

    /** RFC4180-style records, including quoted delimiters, quotes and multiline fields. */
    private fun parseRecords(input: String): List<List<String>> {
        val text = input.removePrefix("\uFEFF")
        val delimiter = detectDelimiter(text)
        val records = mutableListOf<List<String>>()
        var record = mutableListOf<String>()
        var field = StringBuilder()
        var inQuotes = false
        var index = 0

        while (index < text.length) {
            val char = text[index]
            if (inQuotes) {
                if (char == '"') {
                    if (index + 1 < text.length && text[index + 1] == '"') {
                        field.append('"')
                        index++
                    } else {
                        inQuotes = false
                    }
                } else {
                    field.append(char)
                }
            } else {
                when (char) {
                    '"' -> if (field.isBlank()) {
                        field.setLength(0)
                        inQuotes = true
                    } else {
                        field.append(char)
                    }
                    delimiter -> {
                        record.add(field.toString())
                        field = StringBuilder()
                    }
                    '\r', '\n' -> {
                        record.add(field.toString())
                        field = StringBuilder()
                        records.add(record)
                        record = mutableListOf()
                        if (char == '\r' && index + 1 < text.length && text[index + 1] == '\n') {
                            index++
                        }
                    }
                    else -> field.append(char)
                }
            }
            index++
        }
        if (inQuotes) throw CsvParseException("CSV has an unclosed quoted field")
        if (field.isNotEmpty() || record.isNotEmpty()) {
            record.add(field.toString())
            records.add(record)
        }
        return records
    }
}
