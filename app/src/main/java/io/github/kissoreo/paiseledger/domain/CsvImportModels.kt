package io.github.kissoreo.paiseledger.domain

import java.time.LocalDate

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

/** One row in the explicit Accept all confirmation list. */
data class CategoryProposalAcceptance(
    val rowNumber: Int,
    val categoryId: Long,
    val reason: CategoryMatchReason,
    val shopName: String
) {
    init {
        require(rowNumber > 0) { "Row number must be positive" }
        require(categoryId > 0L) { "Category ID must be positive" }
        require(shopName.isNotBlank()) { "Shop name is required" }
    }
}

data class CategoryAcceptAllDraft(val proposals: List<CategoryProposalAcceptance>) {
    init {
        require(proposals.isNotEmpty()) { "Accept all needs at least one proposal" }
        require(proposals.map { it.rowNumber }.distinct().size == proposals.size) {
            "Accept all rows must be unique"
        }
    }
}

data class CsvReviewRow(
    val rowNumber: Int,
    val transaction: CsvTransaction,
    val categoryId: Long? = null,
    val duplicate: Boolean = false,
    val included: Boolean = true,
    val aiProposal: AiCategoryProposal? = null,
    /** Marks an unconfirmed AI result, including AI Unsure. */
    val aiCheck: Boolean = false,
    /** Evidence shown beside the row; accepted guesses retain their original reason. */
    val matchReason: CategoryMatchReason? = null,
    /** True only for an explicit manual choice or an accepted guess. */
    val learnCategory: Boolean = categoryId != null && aiProposal == null && !aiCheck,
    /**
     * PDF rows can have unreadable fields. The transaction is a non-financial
     * placeholder in that case; display* uses the extracted fragments instead.
     * Such rows are never actionable until a reviewed edit validates them.
     */
    val unreadable: Boolean = false,
    val warning: String? = null,
    /** UTR/reference used by duplicate detection; transactionId is kept separately. */
    val reference: String? = null,
    val sourceNote: String? = null,
    val reviewAmountText: String? = null,
    val reviewDateText: String? = null,
    val transactionId: String? = null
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
        get() = aiCheck || (matchReason == null && aiProposal != null)

    /** Similar and AI guesses are both unconfirmed and must not be saved. */
    val isPendingProposal: Boolean
        get() = aiProposal != null

    val isUnreadable: Boolean
        get() = unreadable

    val displayAmountText: String
        get() = reviewAmountText ?: InrMoney.format(transaction.amountPaise)

    val displayDateText: String
        get() = reviewDateText ?: LedgerDates.format(transaction.occurredOn)

    companion object {
        /** A placeholder is never a transaction and can never reach a save/AI path. */
        fun unreadable(
            rowNumber: Int,
            description: String,
            amountText: String = "",
            dateText: String = "",
            kind: TransactionKind = TransactionKind.EXPENSE,
            warning: String? = null,
            reference: String? = null,
            sourceNote: String? = null,
            transactionId: String? = null
        ): CsvReviewRow {
            val safeDescription = description.trim().ifEmpty { "Unreadable statement row" }
            return CsvReviewRow(
                rowNumber = rowNumber,
                transaction = CsvTransaction(
                    amountPaise = 0L,
                    currency = INR,
                    kind = kind,
                    description = safeDescription,
                    // This sentinel is hidden by displayDateText and is never saved.
                    occurredOn = LocalDate.of(1970, 1, 1)
                ),
                included = false,
                unreadable = true,
                warning = warning,
                reference = reference,
                transactionId = transactionId,
                sourceNote = sourceNote,
                reviewAmountText = amountText,
                reviewDateText = dateText
            )
        }
    }
}

/** A confirmation request for other included rows with the same shop name. */
data class SameShopCategoryDraft(
    val sourceRowNumber: Int,
    val categoryId: Long,
    val shopName: String,
    val shopKey: String,
    val rowNumbers: List<Int>
) {
    init {
        require(categoryId > 0) { "Category ID must be positive" }
        require(shopKey.isNotBlank()) { "Shop key is required" }
        require(rowNumbers.isNotEmpty()) { "At least one other row is required" }
        require(sourceRowNumber !in rowNumbers) { "The source row is not an apply target" }
    }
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
    val categoryNameMessage: String? = null,
    /** Counts from the complete source, including every PDF page. */
    val rowsFound: Int? = null,
    val rowsRead: Int? = null,
    val rowsUnreadable: Int? = null,
    val balanceCheckMessage: String? = null,
    val sameShopCategoryDraft: SameShopCategoryDraft? = null,
    /** Explicit row list shown before accepting every pending guess. */
    val acceptAllDraft: CategoryAcceptAllDraft? = null
) {
    /** State-only cancellation; the caller does not invoke a repository or save API. */
    fun cancelCategoryNameDraft(): CsvImportState = copy(
        isSuggesting = false,
        acceptAllDraft = null,
        categoryNameDraft = null,
        categoryNameError = null,
        categoryNameMessage = null
    )
}
