package io.github.kissoreo.paiseledger.domain

/** The deterministic part of a name suggestion, before any AI request. */
data class CategoryNameDeterministicDecision(
    val name: String? = null,
    val needsAi: Boolean = false
) {
    init {
        require(name == null || !needsAi) { "A decision is either a name or AI leftover" }
    }
}

/** Uses the same history → similar → word → AI evidence order as category drafts. */
object CategoryNamePlanner {
    fun decide(
        row: CsvReviewRow,
        categories: List<CategoryChoice>,
        history: List<CategoryHistory>,
        keywordRules: List<KeywordCategoryRule>
    ): CategoryNameDeterministicDecision {
        if (row.unreadable || row.transaction.description.isBlank()) {
            return CategoryNameDeterministicDecision()
        }
        val deterministic = CategorySuggestionPlanner.deterministicSuggestion(
            row = row,
            categories = categories,
            history = history,
            keywordRules = keywordRules
        ) ?: return CategoryNameDeterministicDecision(needsAi = true)

        // Similar evidence remains a guess and must not be confirmed by the
        // separate name-creation flow without its Accept action.
        if (deterministic.matchReason == CategoryMatchReason.SIMILAR) {
            return CategoryNameDeterministicDecision()
        }
        deterministic.requestedCategoryName?.let { name ->
            // A missing deterministic category is explicitly reviewable; it is
            // not sent to AI merely because the ledger lacks that category.
            return CategoryNameDeterministicDecision(name = name)
        }
        if (deterministic.unsure) return CategoryNameDeterministicDecision()
        val categoryId = deterministic.categoryId ?: return CategoryNameDeterministicDecision()
        val category = categories.singleOrNull { it.id == categoryId }
            ?: return CategoryNameDeterministicDecision()
        return CategoryNameDeterministicDecision(name = category.name)
    }
}
