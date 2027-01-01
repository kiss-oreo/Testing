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
            row.copy(
                categoryId = categoryId,
                aiProposal = null,
                aiCheck = false,
                matchReason = null,
                learnCategory = categoryId != null
            )
        } else {
            row
        }
    }

    /** Applies only to included rows; excluded rows keep their existing choice. */
    fun applyToSelected(rows: List<CsvReviewRow>, categoryId: Long): List<CsvReviewRow> {
        require(categoryId > 0) { "Category ID must be positive" }
        return rows.map { row ->
            if (row.included && !row.unreadable) {
                row.copy(
                    categoryId = categoryId,
                    aiProposal = null,
                    aiCheck = false,
                    matchReason = null,
                    learnCategory = true
                )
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
            ?: ShopNameMatcher.displayName(source.transaction.description)
            ?: return null
        val shopKey = ShopNameMatcher.key(source.transaction.description) ?: return null
        val targets = rows.filter { row ->
            row.rowNumber != rowNumber && row.included && !row.unreadable &&
                ShopNameMatcher.key(row.transaction.description) == shopKey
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
                ShopNameMatcher.key(row.transaction.description) == draft.shopKey
            ) {
                row.copy(
                    categoryId = draft.categoryId,
                    aiProposal = null,
                    aiCheck = false,
                    matchReason = null,
                    learnCategory = true
                )
            } else {
                row
            }
        }
    }

    /** Only explicit manual choices and accepted guesses may become future history. */
    fun confirmedHistory(rows: List<CsvReviewRow>): List<CategoryHistory> = rows.mapNotNull { row ->
        val categoryId = row.categoryId
        if (categoryId != null && row.learnCategory && !row.isPendingProposal &&
            !row.aiCheck && !row.unreadable
        ) {
            CategoryHistory(
                description = row.transaction.description,
                categoryId = categoryId,
                categoryName = null,
                isCorrection = true
            )
        } else {
            null
        }
    }

    /** Accepts a valid similar/AI proposal as one explicit review action. */
    fun acceptAiProposal(rows: List<CsvReviewRow>, rowNumber: Int): List<CsvReviewRow> =
        acceptProposals(rows, setOf(rowNumber))

    /** Accepts only the rows in an already confirmed Accept all list. */
    fun acceptProposals(
        rows: List<CsvReviewRow>,
        rowNumbers: Set<Int>
    ): List<CsvReviewRow> = rows.map { row ->
        if (row.rowNumber !in rowNumbers || row.unreadable) {
            row
        } else {
            val proposal = row.aiProposal
            if (proposal == null) row else row.copy(
                categoryId = proposal.categoryId,
                aiProposal = null,
                aiCheck = false,
                matchReason = row.matchReason ?: CategoryMatchReason.AI_CHECK,
                learnCategory = true
            )
        }
    }

    /** Builds the exact row list that the Accept all dialog must confirm. */
    fun acceptAllOffer(rows: List<CsvReviewRow>): CategoryAcceptAllDraft? {
        val proposals = rows.filter { row ->
            row.included && !row.unreadable && row.aiProposal != null
        }.map { row ->
            val proposal = requireNotNull(row.aiProposal)
            CategoryProposalAcceptance(
                rowNumber = row.rowNumber,
                categoryId = proposal.categoryId,
                reason = row.matchReason ?: CategoryMatchReason.AI_CHECK,
                shopName = ShopNameMatcher.displayName(row.transaction.description)
                    ?: row.transaction.description
            )
        }
        return if (proposals.isEmpty()) null else CategoryAcceptAllDraft(proposals)
    }

    fun needsAiConfirmation(row: CsvReviewRow): Boolean =
        row.included && !row.unreadable && row.aiProposal != null

    fun aiConfirmationRows(rows: List<CsvReviewRow>): List<Int> =
        rows.filter(::needsAiConfirmation).map { it.rowNumber }

    fun needsCategory(row: CsvReviewRow): Boolean {
        val categoryId = row.categoryId
        // A pending proposal is handled by the Accept action, not mislabeled as
        // an evidence-free Unsure row. AI Unsure still needs a category.
        return row.included && !row.unreadable && row.aiProposal == null &&
            (categoryId == null || categoryId <= 0)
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
