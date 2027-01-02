package io.github.kissoreo.paiseledger.domain

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

/** Valid rows are retained even when another row receives an unusable reply. */
data class CategorySuggestionResult(
    val suggestions: List<CategorySuggestion> = emptyList(),
    val failedRowNumbers: List<Int> = emptyList(),
    /** Rows routed to AI because deterministic rules/history did not resolve them. */
    val needsAiRowNumbers: List<Int> = emptyList()
) {
    val failedCount: Int
        get() = failedRowNumbers.size

    val needsAiCount: Int
        get() = needsAiRowNumbers.size

    val unsureCount: Int
        get() = suggestions.count { it.unsure && it.requestedCategoryName == null }

    val aiCheckCount: Int
        get() = suggestions.count { it.origin == CategorySuggestionOrigin.AI }

    val missingCategoryRowNumbers: List<Int>
        get() = suggestions.filter { it.requestedCategoryName != null }.map { it.rowNumber }

    /** Only an actual category guess needs the Accept action; Unsure does not. */
    val aiGuessCount: Int
        get() = suggestions.count {
            it.origin == CategorySuggestionOrigin.AI && !it.unsure
        }

    val similarGuessCount: Int
        get() = suggestions.count {
            it.matchReason == CategoryMatchReason.SIMILAR && !it.unsure
        }
}

/**
 * Runs deterministic history/editable rules first, then asks each unresolved row
 * twice with reversed category order. AI proposals never become confirmed IDs here.
 */
class CategorySuggestionInference(
    private val complete: suspend (prompt: String, grammar: String) -> String
) {
    suspend fun run(
        rows: List<CsvReviewRow>,
        categories: List<CategoryChoice>,
        history: List<CategoryHistory> = emptyList(),
        modelAvailable: Boolean = true,
        keywordRules: List<KeywordCategoryRule> = KeywordCategoryRules.defaults
    ): CategorySuggestionResult {
        require(rows.isNotEmpty()) { "At least one row is required" }
        require(rows.map { it.rowNumber }.toSet().size == rows.size) {
            "Row numbers must be unique"
        }
        // An empty ledger can still use deterministic catalog evidence and its
        // explicit creation offer, but cannot run the existing-category AI grammar.
        val originalGrammar = if (categories.isEmpty()) "" else CategorySuggestionRules.grammar(categories)
        val suggestions = mutableListOf<CategorySuggestion>()
        val failedRows = mutableListOf<Int>()
        val pendingRows = mutableListOf<CsvReviewRow>()

        rows.filter { it.included && !it.unreadable }.forEach { row ->
            // A category or an unconfirmed review proposal is already a manual
            // review state and must not be overwritten by another suggestion run.
            if (row.categoryId != null || row.aiProposal != null || row.aiCheck) return@forEach
            val deterministic = CategorySuggestionPlanner.deterministicSuggestion(
                row,
                categories,
                history,
                keywordRules
            )
            if (deterministic == null) pendingRows += row else suggestions += deterministic
        }

        val needsAiRows = pendingRows.map { it.rowNumber }
        if (!modelAvailable || categories.isEmpty()) {
            // No AI result exists in this case, so these are plain Unsure drafts.
            pendingRows.forEach { row ->
                suggestions += CategorySuggestion(row.rowNumber, null, unsure = true)
                failedRows += row.rowNumber
            }
        } else {
            val reversedCategories = categories.reversed()
            val reversedGrammar = CategorySuggestionRules.grammar(reversedCategories)
            pendingRows.forEach { row ->
                currentCoroutineContext().ensureActive()
                val first = requestCategory(row, categories, originalGrammar)
                currentCoroutineContext().ensureActive()
                val second = requestCategory(row, reversedCategories, reversedGrammar)
                currentCoroutineContext().ensureActive()
                val (suggestion, failed) = reconcile(
                    row,
                    first,
                    second,
                    categories,
                    keywordRules
                )
                suggestions += suggestion
                if (failed) failedRows += row.rowNumber
            }
        }
        return CategorySuggestionResult(
            suggestions = suggestions.toList(),
            failedRowNumbers = failedRows.toList(),
            needsAiRowNumbers = needsAiRows
        )
    }

    private suspend fun requestCategory(
        row: CsvReviewRow,
        categories: List<CategoryChoice>,
        grammar: String
    ): AiResponse {
        val response = try {
            complete(CategorySuggestionRules.prompt(row, categories), grammar)
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            return AiResponse.invalid()
        }
        currentCoroutineContext().ensureActive()
        return try {
            val parsed = CategorySuggestionRules.parse(response, row, categories)
                .copy(
                    origin = CategorySuggestionOrigin.AI,
                    matchReason = CategoryMatchReason.AI_CHECK
                )
            AiResponse.valid(parsed)
        } catch (_: CategorySuggestionException) {
            AiResponse.invalid()
        }
    }

    private fun reconcile(
        row: CsvReviewRow,
        first: AiResponse,
        second: AiResponse,
        categories: List<CategoryChoice>,
        keywordRules: List<KeywordCategoryRule>
    ): Pair<CategorySuggestion, Boolean> {
        if (!first.isValid || !second.isValid || first.suggestion == null || second.suggestion == null) {
            return aiUnsure(row) to true
        }
        val firstSuggestion = requireNotNull(first.suggestion)
        val secondSuggestion = requireNotNull(second.suggestion)
        if (firstSuggestion.unsure || secondSuggestion.unsure) {
            // A valid Unsure, or category/Unsure disagreement, is never a guess.
            return aiUnsure(row) to false
        }
        if (firstSuggestion.categoryId == secondSuggestion.categoryId) {
            // Two copies of a fallback answer are not independent evidence. For an
            // explicit shop payment, require narration or an applicable user rule
            // to support the proposed category before making even a draft proposal.
            if (AmbiguousNarrationRules.isShopPayment(row.transaction.description) &&
                !hasClearSupport(row, firstSuggestion, categories, keywordRules)
            ) {
                return aiUnsure(row) to false
            }
            // Agreement is still only an AI proposal, not a confirmed category.
            return firstSuggestion to false
        }
        // Different categories after changing order indicate bias or ambiguity.
        return aiUnsure(row) to false
    }

    private fun hasClearSupport(
        row: CsvReviewRow,
        suggestion: CategorySuggestion,
        categories: List<CategoryChoice>,
        keywordRules: List<KeywordCategoryRule>
    ): Boolean {
        val categoryId = suggestion.categoryId ?: return false
        val category = categories.firstOrNull { it.id == categoryId } ?: return false
        val narration = StatementReferenceRules.categoryNarration(row.transaction.description)
        if (TextMatcher.containsWords(narration, category.name)) return true
        return keywordRules.any { rule ->
            (rule.requiredKind == null || rule.requiredKind == row.transaction.kind) &&
                TextMatcher.sameWords(rule.categoryName, category.name) &&
                rule.keywords.any { keyword ->
                    TextMatcher.containsWords(narration, keyword)
                }
        }
    }

    private fun aiUnsure(row: CsvReviewRow) = CategorySuggestion(
        row.rowNumber,
        null,
        unsure = true,
        origin = CategorySuggestionOrigin.AI,
        matchReason = CategoryMatchReason.AI_CHECK
    )

    private data class AiResponse(
        val suggestion: CategorySuggestion?,
        val isValid: Boolean
    ) {
        companion object {
            fun invalid() = AiResponse(null, false)
            fun valid(suggestion: CategorySuggestion) = AiResponse(suggestion, true)
        }
    }
}
