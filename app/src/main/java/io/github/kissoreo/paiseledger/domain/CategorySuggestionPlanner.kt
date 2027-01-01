package io.github.kissoreo.paiseledger.domain

import java.util.Locale

/** A saved or reviewed category choice used only as deterministic suggestion input. */
data class CategoryHistory(val description: String, val categoryId: Long)

/**
 * Makes safe, deterministic drafts before asking the local model for help.
 * History and explicit user rules always take precedence over AI. Ambiguous or
 * conflicting evidence becomes Unsure rather than a guess.
 */
object CategorySuggestionPlanner {
    private val genericTokens = setOf(
        "bank", "credit", "debit", "deposit", "withdrawal", "transaction", "payment",
        "fake", "row", "upi", "imps", "neft", "online"
    )

    fun deterministicSuggestion(
        row: CsvReviewRow,
        categories: List<CategoryChoice>,
        history: List<CategoryHistory>,
        keywordRules: List<KeywordCategoryRule> = KeywordCategoryRules.defaults
    ): CategorySuggestion? {
        if (row.unreadable || row.transaction.description.isBlank()) return null
        val description = row.transaction.description
        val validIds = categories.map { it.id }.toSet()

        // A saved/confirmed narration is the strongest evidence of a past choice.
        val exactHistory = history.filter {
            TextMatcher.sameWords(it.description, description)
        }
        if (exactHistory.isNotEmpty()) {
            return decision(row, exactHistory.map { it.categoryId }, validIds)
        }

        // Then use a past narration contained in the new narration, with at
        // least one non-generic keyword. This is deliberately conservative.
        val relatedHistory = history.filter {
            fuzzyHistoryMatch(description, it.description)
        }
        if (relatedHistory.isNotEmpty()) {
            return decision(row, relatedHistory.map { it.categoryId }, validIds)
        }

        // A refund is not evidence for the merchant's category. Only matching
        // saved history above can override this guard.
        if (AmbiguousNarrationRules.isRefund(description)) {
            return CategorySuggestion(row.rowNumber, null, unsure = true)
        }

        // Explicit editable rules take precedence over category-name substring
        // matching. If their target is absent or rules conflict, stay Unsure.
        // They also identify known merchants in UPI narrations; an unrecognized
        // UPI/person narration still remains Unsure below.
        val keywordMatches = keywordRules.filter { rule ->
            rule.keywords.any { keyword -> TextMatcher.containsWords(description, keyword) }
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
            return CategorySuggestion(row.rowNumber, null, unsure = true)
        }

        // An unrecognized UPI narration may be a payment to a person. It is not
        // safe to send it to a fallback category model without history/rule support.
        if (AmbiguousNarrationRules.isUpi(description)) {
            return CategorySuggestion(row.rowNumber, null, unsure = true)
        }

        // A complete existing category name is still a deterministic rule when
        // no editable rule or ambiguous-narration guard applies.
        val categoryIds = categoryNameCandidates(description, categories)
        if (categoryIds.isNotEmpty()) {
            return decision(row, categoryIds.toList(), validIds)
        }
        return null
    }

    private fun keywordDecision(
        row: CsvReviewRow,
        matchingRules: List<KeywordCategoryRule>,
        categories: List<CategoryChoice>
    ): CategorySuggestion {
        val targetIds = matchingRules.map { rule ->
            categories.filter { category ->
                TextMatcher.sameWords(category.name, rule.categoryName)
            }.map { it.id }
        }
        val distinctIds = targetIds.flatten().distinct()
        return if (targetIds.all { it.size == 1 } && distinctIds.size == 1) {
            CategorySuggestion(row.rowNumber, distinctIds.single())
        } else {
            // A missing target, duplicate category name, or conflicting rule is
            // not safe to resolve with a different AI category.
            CategorySuggestion(row.rowNumber, null, unsure = true)
        }
    }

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

    private fun decision(
        row: CsvReviewRow,
        candidateIds: List<Long>,
        validIds: Set<Long>
    ): CategorySuggestion {
        val distinctIds = candidateIds.distinct()
        val valid = distinctIds.filter { it in validIds }
        return if (distinctIds.size == 1 && valid.size == 1) {
            CategorySuggestion(row.rowNumber, valid.single())
        } else {
            // Conflicting history or a deleted/ambiguous category is not safe to guess.
            CategorySuggestion(row.rowNumber, null, unsure = true)
        }
    }

    private fun fuzzyHistoryMatch(current: String, past: String): Boolean {
        val currentTokens = tokens(current)
        val pastTokens = tokens(past)
        if (pastTokens.isEmpty()) return false
        val contained = pastTokens.all { pastToken ->
            currentTokens.any { currentToken ->
                TextMatcher.tokensEquivalent(currentToken, pastToken)
            }
        }
        if (!contained) return false
        return pastTokens.any { pastToken ->
            pastToken.length >= 3 && genericTokens.none { generic ->
                TextMatcher.tokensEquivalent(generic, pastToken)
            }
        }
    }

    private fun tokens(value: String): List<String> =
        normalize(value).split(' ').filter { it.isNotBlank() }

    private fun normalize(value: String): String = value
        .lowercase(Locale.ROOT)
        .replace(Regex("[^\\p{L}\\p{N}]+"), " ")
        .trim()
}
