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

/** A real AI category guess, deliberately separate from a confirmed category ID. */
data class AiCategoryProposal(val categoryId: Long) {
    init {
        require(categoryId > 0L) { "AI category ID must be positive" }
    }
}

data class CsvReviewRow(
    val rowNumber: Int,
    val transaction: CsvTransaction,
    val categoryId: Long? = null,
    val duplicate: Boolean = false,
    val included: Boolean = true,
    val aiProposal: AiCategoryProposal? = null,
    /** Marks an AI result, including AI Unsure, without confirming a category. */
    val aiCheck: Boolean = false
) {
    init {
        require(categoryId == null || aiProposal == null) {
            "An AI proposal must remain unconfirmed"
        }
        require(!aiCheck || categoryId == null) {
            "AI - check must remain unconfirmed"
        }
    }

    /** True for every AI result; a null proposal means the AI result was Unsure. */
    val isAiCheck: Boolean
        get() = aiCheck || aiProposal != null
}

data class CsvImportState(
    val isLoading: Boolean = false,
    val isSaving: Boolean = false,
    val isSuggesting: Boolean = false,
    val rows: List<CsvReviewRow> = emptyList(),
    val error: String? = null,
    val suggestionError: String? = null,
    val suggestionMessage: String? = null,
    /** Reviewed names are draft state until the explicit confirmation action. */
    val categoryNameDraft: CategoryNameDraft? = null,
    val isApplyingCategoryNames: Boolean = false,
    val categoryNameError: String? = null,
    val categoryNameMessage: String? = null
) {
    /** State-only cancellation; the caller does not invoke a repository or save API. */
    fun cancelCategoryNameDraft(): CsvImportState = copy(
        isSuggesting = false,
        categoryNameDraft = null,
        categoryNameError = null,
        categoryNameMessage = null
    )
}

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
