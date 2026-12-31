package io.github.kissoreo.paiseledger.domain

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
        get() = suggestions.count { it.unsure }
}

/**
 * Runs deterministic history/keyword rules first, then one independent model
 * request per unresolved row. Existing manual choices and excluded rows are kept.
 * Native inference failures abort; an unusable or unavailable reply leaves an explicit
 * Unsure draft and records the row as needing AI/manual review.
 */
class CategorySuggestionInference(
    private val complete: suspend (prompt: String, grammar: String) -> String
) {
    suspend fun run(
        rows: List<CsvReviewRow>,
        categories: List<CategoryChoice>,
        history: List<CategoryHistory> = emptyList(),
        modelAvailable: Boolean = true
    ): CategorySuggestionResult {
        require(rows.isNotEmpty()) { "At least one row is required" }
        require(rows.map { it.rowNumber }.toSet().size == rows.size) {
            "Row numbers must be unique"
        }
        val grammar = CategorySuggestionRules.grammar(categories)
        val suggestions = mutableListOf<CategorySuggestion>()
        val failedRows = mutableListOf<Int>()
        val pendingRows = mutableListOf<CsvReviewRow>()

        rows.filter { it.included }.forEach { row ->
            // A category already chosen in this review is a manual override.
            if (row.categoryId != null) return@forEach
            val deterministic = CategorySuggestionPlanner.deterministicSuggestion(
                row,
                categories,
                history
            )
            if (deterministic == null) pendingRows += row else suggestions += deterministic
        }

        val needsAiRows = pendingRows.map { it.rowNumber }
        if (!modelAvailable) {
            // Local rules still produce drafts; unresolved rows remain explicitly Unsure.
            pendingRows.forEach { row ->
                suggestions += CategorySuggestion(row.rowNumber, null, unsure = true)
                failedRows += row.rowNumber
            }
        } else {
            pendingRows.forEach { row ->
                currentCoroutineContext().ensureActive()
                val response = complete(
                    CategorySuggestionRules.prompt(row, categories),
                    grammar
                )
                currentCoroutineContext().ensureActive()
                try {
                    suggestions += CategorySuggestionRules.parse(response, row, categories)
                } catch (_: CategorySuggestionException) {
                    // Never guess: retain a reviewable Unsure draft for this row.
                    suggestions += CategorySuggestion(row.rowNumber, null, unsure = true)
                    failedRows += row.rowNumber
                }
            }
        }
        return CategorySuggestionResult(
            suggestions = suggestions.toList(),
            failedRowNumbers = failedRows.toList(),
            needsAiRowNumbers = needsAiRows
        )
    }
}
