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

/**
 * Keyword rules are considered before saved history and AI. A rule can name a
 * new category even when no equivalent category exists yet.
 */
object CategoryNamePlanner {
    fun decide(
        row: CsvReviewRow,
        categories: List<CategoryChoice>,
        history: List<CategoryHistory>,
        keywordRules: List<KeywordCategoryRule>
    ): CategoryNameDeterministicDecision {
        if (row.unreadable) return CategoryNameDeterministicDecision()
        val description = row.transaction.description
        if (description.isBlank()) return CategoryNameDeterministicDecision()

        val keywordMatches = keywordRules.filter { rule ->
            rule.keywords.any { keyword -> TextMatcher.containsWords(description, keyword) }
        }
        if (keywordMatches.isNotEmpty()) {
            val compatible = keywordMatches.filter { rule ->
                rule.requiredKind == null || rule.requiredKind == row.transaction.kind
            }
            // A credit-only salary rule must not turn a debit into Salary or
            // silently route that debit to another AI category.
            if (compatible.size != keywordMatches.size || compatible.isEmpty()) {
                return CategoryNameDeterministicDecision()
            }
            val names = compatible.map { rule ->
                CategoryNameRules.canonicalName(rule.categoryName, categories)
                    ?: return CategoryNameDeterministicDecision()
            }
            // Conflicting rules, including Bill/Bills when both exact existing
            // categories exist, stay reviewable instead of picking one arbitrarily.
            if (names.map { CategoryNameRules.key(it) }.distinct().size != 1) {
                return CategoryNameDeterministicDecision()
            }
            return CategoryNameDeterministicDecision(name = names.first())
        }

        // With no keyword match, retain the established history/refunds/UPI and
        // existing-category safeguards. Null means this row is an AI leftover.
        val deterministic = CategorySuggestionPlanner.deterministicSuggestion(
            row = row,
            categories = categories,
            history = history,
            keywordRules = emptyList()
        ) ?: return CategoryNameDeterministicDecision(needsAi = true)
        val categoryId = deterministic.categoryId ?: return CategoryNameDeterministicDecision()
        val category = categories.singleOrNull { it.id == categoryId }
            ?: return CategoryNameDeterministicDecision()
        return CategoryNameDeterministicDecision(name = category.name)
    }
}
