package io.github.kissoreo.paiseledger.domain

/** Explicit category assignment and validation for the CSV review list. */
object CsvCategoryRules {
    fun assign(
        rows: List<CsvReviewRow>,
        rowNumber: Int,
        categoryId: Long?
    ): List<CsvReviewRow> = rows.map { row ->
        if (row.rowNumber == rowNumber) {
            // Choosing or clearing a category is an explicit review decision.
            row.copy(categoryId = categoryId, aiProposal = null, aiCheck = false)
        } else {
            row
        }
    }

    /** Applies only to included rows; excluded rows keep their existing choice. */
    fun applyToSelected(rows: List<CsvReviewRow>, categoryId: Long): List<CsvReviewRow> {
        require(categoryId > 0) { "Category ID must be positive" }
        return rows.map { row ->
            if (row.included && !row.unreadable) {
                row.copy(categoryId = categoryId, aiProposal = null, aiCheck = false)
            } else {
                row
            }
        }
    }

    /**
     * Builds an optional, explicit confirmation for other readable/included rows
     * with the same shop name. Reference IDs never participate in the key.
     */
    fun sameShopCategoryOffer(
        rows: List<CsvReviewRow>,
        rowNumber: Int,
        categoryId: Long?
    ): SameShopCategoryDraft? {
        if (categoryId == null || categoryId <= 0L) return null
        val source = rows.firstOrNull { it.rowNumber == rowNumber } ?: return null
        if (!source.included || source.unreadable) return null
        val shopName = StatementReferenceRules.shopName(source.transaction.description)
            ?: return null
        val shopKey = StatementReferenceRules.shopKey(source.transaction.description)
            ?: return null
        val targets = rows.filter { row ->
            row.rowNumber != rowNumber && row.included && !row.unreadable &&
                StatementReferenceRules.shopKey(row.transaction.description) == shopKey
        }
        if (targets.isEmpty()) return null
        return SameShopCategoryDraft(
            sourceRowNumber = rowNumber,
            categoryId = categoryId,
            shopName = shopName,
            shopKey = shopKey,
            rowNumbers = targets.map { it.rowNumber }
        )
    }

    /** Applies only the confirmed targets and re-checks their shop key. */
    fun applyToSameShop(
        rows: List<CsvReviewRow>,
        draft: SameShopCategoryDraft
    ): List<CsvReviewRow> {
        val targets = draft.rowNumbers.toSet()
        return rows.map { row ->
            if (row.rowNumber in targets && row.included && !row.unreadable &&
                StatementReferenceRules.shopKey(row.transaction.description) == draft.shopKey
            ) {
                row.copy(categoryId = draft.categoryId, aiProposal = null, aiCheck = false)
            } else {
                row
            }
        }
    }

    /** Only confirmed/manual/rule-reviewed choices may become future history. */
    fun confirmedHistory(rows: List<CsvReviewRow>): List<CategoryHistory> = rows.mapNotNull { row ->
        val categoryId = row.categoryId
        if (categoryId != null && !row.isAiCheck && !row.unreadable) {
            CategoryHistory(row.transaction.description, categoryId)
        } else {
            null
        }
    }

    /** Accepts a valid AI proposal as one explicit review action. */
    fun acceptAiProposal(rows: List<CsvReviewRow>, rowNumber: Int): List<CsvReviewRow> =
        rows.map { row ->
            if (row.rowNumber != rowNumber || row.unreadable) {
                row
            } else {
                val proposal = row.aiProposal
                if (proposal == null) row else row.copy(
                    categoryId = proposal.categoryId,
                    aiProposal = null,
                    aiCheck = false
                )
            }
        }

    fun needsAiConfirmation(row: CsvReviewRow): Boolean =
        row.included && !row.unreadable && row.aiProposal != null

    fun aiConfirmationRows(rows: List<CsvReviewRow>): List<Int> =
        rows.filter(::needsAiConfirmation).map { it.rowNumber }

    fun needsCategory(row: CsvReviewRow): Boolean {
        val categoryId = row.categoryId
        return row.included && !row.unreadable && (categoryId == null || categoryId <= 0)
    }

    /** Included rows with no usable category, identified by their CSV row number. */
    fun missingCategoryRows(rows: List<CsvReviewRow>): List<Int> =
        rows.filter(::needsCategory).map { it.rowNumber }

    /** Included rows whose chosen category no longer exists. */
    fun invalidCategoryRows(
        rows: List<CsvReviewRow>,
        validCategoryIds: Set<Long>
    ): List<Int> = rows
        .filter { row ->
            val categoryId = row.categoryId
            row.included && categoryId != null && categoryId > 0 &&
                categoryId !in validCategoryIds
        }
        .map { it.rowNumber }
}
