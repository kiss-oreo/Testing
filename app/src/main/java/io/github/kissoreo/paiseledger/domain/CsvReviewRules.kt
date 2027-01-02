package io.github.kissoreo.paiseledger.domain

class CsvReviewEditException(message: String) : IllegalArgumentException(message)

/**
 * Deterministic validation and editing for rows in the CSV review list.
 * AI never participates in amount, date, description, or duplicate decisions.
 */
object CsvReviewRules {
    fun update(
        row: CsvReviewRow,
        amountText: String,
        kind: TransactionKind,
        dateText: String,
        description: String
    ): CsvReviewRow {
        val amountPaise = try {
            InrMoney.parse(amountText)
        } catch (_: Exception) {
            throw CsvReviewEditException("Enter a valid INR amount, for example 12,34,567.89.")
        }
        if (amountPaise <= 0L) {
            throw CsvReviewEditException("Imported amounts must be greater than zero.")
        }

        val occurredOn = try {
            LedgerDates.parseDisplay(dateText)
        } catch (_: Exception) {
            throw CsvReviewEditException("Enter a valid date as DD/MM/YYYY.")
        }
        val cleanDescription = description.trim()
        if (cleanDescription.isBlank()) {
            throw CsvReviewEditException("Enter a description.")
        }

        return row.copy(
            transaction = CsvTransaction(
                amountPaise = amountPaise,
                currency = INR,
                kind = kind,
                description = cleanDescription,
                occurredOn = occurredOn
            ),
            // A reviewed edit is the only way an unreadable PDF fragment becomes valid.
            unreadable = false,
            reviewAmountText = null,
            reviewDateText = null,
            warning = if (row.unreadable) null else row.warning
        )
    }

    /** Selected rows must have a positive amount and a non-blank description before saving. */
    fun invalidRows(rows: List<CsvReviewRow>): List<Int> = rows
        .filter { row ->
            row.included &&
                (row.unreadable || row.transaction.amountPaise <= 0L ||
                    row.transaction.description.isBlank())
        }
        .map { it.rowNumber }
}
