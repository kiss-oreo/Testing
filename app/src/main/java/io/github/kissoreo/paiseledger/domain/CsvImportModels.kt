package io.github.kissoreo.paiseledger.domain

import java.time.LocalDate
import java.util.Locale

data class CsvTransaction(
    val amountPaise: Long,
    val currency: String = INR,
    val kind: TransactionKind,
    val description: String,
    val occurredOn: LocalDate
) {
    init {
        // Zero is allowed only so existing ledger rows can participate in duplicate checks.
        // The parser separately rejects zero imported amounts.
        require(amountPaise >= 0) { "Amount cannot be negative" }
        require(currency == INR) { "Only INR is supported" }
        require(description.isNotBlank()) { "Description is required" }
    }
}

/** An AI proposal is deliberately separate from a confirmed category ID. */
data class AiCategoryProposal(val categoryId: Long?) {
    init {
        require(categoryId == null || categoryId > 0L) { "AI category ID must be positive" }
    }
}

data class CsvReviewRow(
    val rowNumber: Int,
    val transaction: CsvTransaction,
    val categoryId: Long? = null,
    val duplicate: Boolean = false,
    val included: Boolean = true,
    val aiProposal: AiCategoryProposal? = null
) {
    init {
        require(categoryId == null || aiProposal == null) {
            "An AI proposal must remain unconfirmed"
        }
    }
}

data class CsvImportState(
    val isLoading: Boolean = false,
    val isSaving: Boolean = false,
    val isSuggesting: Boolean = false,
    val rows: List<CsvReviewRow> = emptyList(),
    val error: String? = null,
    val suggestionError: String? = null,
    val suggestionMessage: String? = null
)

/** Flags possible duplicates without deleting or changing any transaction. */
object CsvDuplicates {
    private data class Key(
        val occurredOn: LocalDate,
        val amountPaise: Long,
        val kind: TransactionKind,
        val description: String
    )

    fun mark(
        rows: List<CsvReviewRow>,
        existing: List<CsvTransaction>
    ): List<CsvReviewRow> {
        val existingKeys = existing.map(::key).toSet()
        val seen = mutableSetOf<Key>()
        return rows.map { row ->
            val rowKey = key(row.transaction)
            val duplicate = rowKey in existingKeys || !seen.add(rowKey)
            row.copy(duplicate = duplicate, included = !duplicate)
        }
    }

    /** Rechecks warnings after an edit while preserving the reviewed inclusion choice. */
    fun recheck(
        rows: List<CsvReviewRow>,
        existing: List<CsvTransaction>
    ): List<CsvReviewRow> {
        val marked = mark(rows, existing)
        return rows.mapIndexed { index, row -> row.copy(duplicate = marked[index].duplicate) }
    }

    private fun key(transaction: CsvTransaction): Key = Key(
        occurredOn = transaction.occurredOn,
        amountPaise = transaction.amountPaise,
        kind = transaction.kind,
        description = transaction.description.trim()
            .replace(Regex("\\s+"), " ")
            .lowercase(Locale.ROOT)
    )
}
