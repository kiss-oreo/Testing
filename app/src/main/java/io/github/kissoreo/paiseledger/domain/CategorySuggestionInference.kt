package io.github.kissoreo.paiseledger.domain

import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

/** Valid rows are retained even when another row receives an unusable reply. */
data class CategorySuggestionResult(
    val suggestions: List<CategorySuggestion> = emptyList(),
    val failedRowNumbers: List<Int> = emptyList()
) {
    val failedCount: Int
        get() = failedRowNumbers.size
}

/**
 * Runs one independent model request per row.
 *
 * Native inference failures still abort the operation. A reply that merely fails
 * validation is recorded as a failed row and does not discard other suggestions.
 * The optional reply callback is used only by the AI fake-transaction test; CSV
 * callers leave it empty and never display or log model replies.
 */
class CategorySuggestionInference(
    private val complete: suspend (prompt: String, grammar: String) -> String
) {
    suspend fun run(
        rows: List<CsvReviewRow>,
        categories: List<CategoryChoice>,
        onReply: (rowNumber: Int, reply: String) -> Unit = { _, _ -> }
    ): CategorySuggestionResult {
        require(rows.isNotEmpty()) { "At least one row is required" }
        require(rows.map { it.rowNumber }.toSet().size == rows.size) {
            "Row numbers must be unique"
        }
        val grammar = CategorySuggestionRules.grammar(categories)
        val suggestions = mutableListOf<CategorySuggestion>()
        val failedRows = mutableListOf<Int>()

        rows.forEach { row ->
            currentCoroutineContext().ensureActive()
            val response = complete(
                CategorySuggestionRules.prompt(row, categories),
                grammar
            )
            currentCoroutineContext().ensureActive()
            onReply(row.rowNumber, response)
            try {
                suggestions += CategorySuggestionRules.parse(response, row, categories)
            } catch (_: CategorySuggestionException) {
                failedRows += row.rowNumber
            }
        }
        return CategorySuggestionResult(suggestions.toList(), failedRows.toList())
    }
}
