package io.github.kissoreo.paiseledger.domain

/** A saved or reviewed category choice used only as deterministic suggestion input. */
data class CategoryHistory(
    val description: String,
    val categoryId: Long,
    val categoryName: String? = null,
    /** A persistent manual correction overrides older transaction history. */
    val isCorrection: Boolean = false
)

/**
 * Makes safe, deterministic drafts before asking the local model for help.
 * Evidence order is exact shop history, very similar shop history, then the
 * built-in/ editable word rules. Conflicting evidence becomes Unsure.
 */
object CategorySuggestionPlanner {
    fun deterministicSuggestion(
        row: CsvReviewRow,
        categories: List<CategoryChoice>,
        history: List<CategoryHistory>,
        keywordRules: List<KeywordCategoryRule> = KeywordCategoryRules.defaults
    ): CategorySuggestion? {
        if (row.unreadable || row.transaction.description.isBlank()) return null
        val description = StatementReferenceRules.categoryNarration(row.transaction.description)
        val validIds = categories.map { it.id }.toSet()

        // A saved/confirmed choice for the same shop is strongest. Persistent
        // corrections supersede older transaction choices for that shop.
        val exactHistory = prioritizedHistory(
            history.filter { ShopNameMatcher.exact(it.description, description) }
        )
        if (exactHistory.isNotEmpty()) {
            return historyDecision(row, exactHistory, categories, validIds, CategoryMatchReason.HISTORY)
        }

        // A typo-level or formatting-level shop match is only a proposal. The
        // inference/review layer keeps it unconfirmed until one tap to accept.
        val relatedHistory = prioritizedHistory(
            history.filter { ShopNameMatcher.similar(it.description, description) }
        )
        if (relatedHistory.isNotEmpty()) {
            return historyDecision(row, relatedHistory, categories, validIds, CategoryMatchReason.SIMILAR)
        }

        // A refund is not evidence for the merchant's category. Only matching
        // saved history above can override this guard.
        if (AmbiguousNarrationRules.isRefund(description)) {
            return unsure(row)
        }

        // Explicit editable rules retain their established deterministic
        // behavior. They are word evidence, not automatically learned history.
        val keywordMatches = keywordRules.filter { rule ->
            rule.keywords.any { keyword ->
                TextMatcher.containsWords(description, keyword)
            }
        }
        val matchingRules = keywordMatches.filter { rule ->
            rule.requiredKind == null || rule.requiredKind == row.transaction.kind
        }
        if (matchingRules.size == keywordMatches.size && matchingRules.isNotEmpty()) {
            return keywordDecision(row, matchingRules, categories)
        }
        if (keywordMatches.isNotEmpty()) {
            // A kind-restricted rule (for example salary credit only) must not
            // fall through to another category or an AI guess.
            return unsure(row)
        }

        // The original offline merchant catalog is the next deterministic
        // source. It can name a missing category for the explicit create flow.
        val catalogMatch = MerchantCategoryCatalog.match(description)
        if (catalogMatch != null) {
            return wordDecision(row, catalogMatch.categoryName, CategoryMatchReason.WORD, categories)
        }

        // An unrecognized UPI narration may be a payment to a person. Known
        // catalog/rule merchants above are safe; an unknown person is not AI-routed.
        if (AmbiguousNarrationRules.isUpi(description)) {
            return unsure(row)
        }

        // A complete existing category name remains a deterministic word rule.
        val narration = description
        val categoryIds = categoryNameCandidates(narration, categories)
        if (categoryIds.isNotEmpty()) {
            return decision(row, categoryIds.toList(), validIds, CategoryMatchReason.WORD)
        }
        return null
    }

    private fun keywordDecision(
        row: CsvReviewRow,
        matchingRules: List<KeywordCategoryRule>,
        categories: List<CategoryChoice>
    ): CategorySuggestion {
        val names = matchingRules.map { rule ->
            CategoryNameRules.canonicalName(rule.categoryName, categories)
                ?: return unsure(row)
        }
        if (names.map { CategoryNameRules.key(it) }.distinct().size != 1) {
            return unsure(row)
        }
        return wordDecision(row, names.first(), CategoryMatchReason.WORD, categories)
    }

    private fun historyDecision(
        row: CsvReviewRow,
        history: List<CategoryHistory>,
        categories: List<CategoryChoice>,
        validIds: Set<Long>,
        reason: CategoryMatchReason
    ): CategorySuggestion {
        val distinctIds = history.map { it.categoryId }.distinct()
        if (distinctIds.size != 1) return unsure(row, reason)
        val categoryId = distinctIds.single()
        if (categoryId in validIds) {
            return CategorySuggestion(
                row.rowNumber,
                categoryId,
                origin = CategorySuggestionOrigin.RULE,
                matchReason = reason
            )
        }

        // A persistent correction retains its category name even if that category
        // was later deleted. Offer creation instead of dropping the evidence.
        val names = history.mapNotNull { it.categoryName }
            .map { CategoryNameRules.normalizeName(it) ?: it }
            .distinctBy { CategoryNameRules.key(it) }
        if (names.size == 1) {
            val existing = CategoryNameRules.existingMatches(names.single(), categories).filter {
                !it.name.equals("Unsure", ignoreCase = true)
            }
            return when {
                existing.size == 1 -> CategorySuggestion(
                    row.rowNumber,
                    existing.single().id,
                    origin = CategorySuggestionOrigin.RULE,
                    matchReason = reason
                )
                existing.size > 1 -> unsure(row, reason)
                else -> missingCategory(row, names.single(), reason)
            }
        }
        return unsure(row, reason)
    }

    private fun wordDecision(
        row: CsvReviewRow,
        categoryName: String,
        reason: CategoryMatchReason,
        categories: List<CategoryChoice>
    ): CategorySuggestion {
        val matches = CategoryNameRules.existingMatches(categoryName, categories).filter {
            !it.name.equals("Unsure", ignoreCase = true)
        }
        val exact = matches.filter { CategoryNameRules.key(it.name) == CategoryNameRules.key(categoryName) }
        val selected = when {
            exact.size == 1 -> exact.single()
            matches.size == 1 -> matches.single()
            matches.size > 1 -> return unsure(row, reason)
            else -> null
        }
        if (selected != null) {
            return CategorySuggestion(
                row.rowNumber,
                selected.id,
                origin = CategorySuggestionOrigin.RULE,
                matchReason = reason
            )
        }
        return missingCategory(row, categoryName, reason)
    }

    private fun missingCategory(
        row: CsvReviewRow,
        categoryName: String,
        reason: CategoryMatchReason
    ): CategorySuggestion {
        val normalized = CategoryNameRules.normalizeName(categoryName) ?: return unsure(row, reason)
        return CategorySuggestion(
            row.rowNumber,
            null,
            unsure = true,
            origin = CategorySuggestionOrigin.RULE,
            matchReason = reason,
            requestedCategoryName = normalized
        )
    }

    private fun decision(
        row: CsvReviewRow,
        candidateIds: List<Long>,
        validIds: Set<Long>,
        reason: CategoryMatchReason
    ): CategorySuggestion {
        val distinctIds = candidateIds.distinct()
        val valid = distinctIds.filter { it in validIds }
        return if (distinctIds.size == 1 && valid.size == 1) {
            CategorySuggestion(
                row.rowNumber,
                valid.single(),
                origin = CategorySuggestionOrigin.RULE,
                matchReason = reason
            )
        } else {
            // Conflicting history or a deleted/ambiguous category is not safe to guess.
            unsure(row, reason)
        }
    }

    private fun prioritizedHistory(matches: List<CategoryHistory>): List<CategoryHistory> {
        val corrections = matches.filter { it.isCorrection }
        return if (corrections.isEmpty()) matches else corrections
    }

    private fun unsure(
        row: CsvReviewRow,
        reason: CategoryMatchReason? = null
    ) = CategorySuggestion(
        row.rowNumber,
        null,
        unsure = true,
        origin = CategorySuggestionOrigin.RULE,
        matchReason = reason
    )

    private fun categoryNameCandidates(
        description: String,
        categories: List<CategoryChoice>
    ): Set<Long> {
        val ids = mutableSetOf<Long>()
        categories.forEach { category ->
            if (category.name.isNotBlank() && !category.name.equals("Unsure", ignoreCase = true) &&
                TextMatcher.containsWords(description, category.name)
            ) {
                ids += category.id
            }
        }
        return ids
    }
}
