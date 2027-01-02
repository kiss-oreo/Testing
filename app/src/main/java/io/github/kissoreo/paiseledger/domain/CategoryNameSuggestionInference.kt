package io.github.kissoreo.paiseledger.domain

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

/** A display-only name draft plus diagnostics; it never writes rows or categories. */
data class CategoryNameSuggestionResult(
    val draft: CategoryNameDraft,
    val needsAiRowNumbers: List<Int> = emptyList(),
    val failedRowNumbers: List<Int> = emptyList()
) {
    val proposedRowCount: Int get() = draft.rowCount
    val unresolvedRowCount: Int get() = draft.unassignedRowNumbers.size
    val aiCheckRowCount: Int get() = draft.sources.count {
        it.value == CategorySuggestionOrigin.AI
    }
    val failedCount: Int get() = failedRowNumbers.size
}

/**
 * Plans names deterministically first, then asks the local model only for rows
 * left over. The returned draft is not applied to the CSV review until confirmed.
 */
class CategoryNameSuggestionInference(
    private val complete: suspend (prompt: String) -> String
) {
    suspend fun run(
        rows: List<CsvReviewRow>,
        categories: List<CategoryChoice>,
        history: List<CategoryHistory> = emptyList(),
        modelAvailable: Boolean = true,
        keywordRules: List<KeywordCategoryRule> = KeywordCategoryRules.defaults
    ): CategoryNameSuggestionResult {
        require(rows.isNotEmpty()) { "At least one row is required" }
        require(rows.map { it.rowNumber }.toSet().size == rows.size) {
            "Row numbers must be unique"
        }

        val proposals = mutableListOf<CategoryNameProposal>()
        val rowSources = mutableMapOf<Int, CategorySuggestionOrigin>()
        val pendingRows = mutableListOf<CsvReviewRow>()
        val needsAiRows = mutableListOf<Int>()
        val failedRows = mutableListOf<Int>()
        var nextId = 1

        fun addProposal(rawName: String, row: CsvReviewRow, source: CategorySuggestionOrigin): Boolean {
            val normalized = CategoryNameRules.normalizeName(rawName) ?: return false
            val canonical = CategoryNameRules.canonicalName(normalized, categories) ?: return false
            val matches = proposals.filter { CategoryNameRules.equivalent(it.name, canonical) }
            if (matches.size > 1) return false
            val existing = matches.singleOrNull()
            if (existing != null) {
                val index = proposals.indexOf(existing)
                proposals[index] = existing.copy(
                    name = canonical,
                    rowNumbers = existing.rowNumbers + row.rowNumber
                )
            } else {
                proposals += CategoryNameProposal(
                    id = "name-${nextId++}",
                    name = canonical,
                    rowNumbers = setOf(row.rowNumber)
                )
            }
            rowSources[row.rowNumber] = source
            return true
        }

        // Existing manual choices and existing AI review markers are preserved.
        val candidates = rows.filter { row ->
            row.included && !row.unreadable && row.categoryId == null &&
                !row.isPendingProposal && !row.aiCheck
        }
        candidates.forEach { row ->
            val decision = CategoryNamePlanner.decide(row, categories, history, keywordRules)
            when {
                decision.name != null -> {
                    rowSources[row.rowNumber] = CategorySuggestionOrigin.RULE
                    if (!addProposal(decision.name, row, CategorySuggestionOrigin.RULE)) {
                        // The source remains RULE: an ambiguous rule is not an AI leftover.
                        rowSources[row.rowNumber] = CategorySuggestionOrigin.RULE
                    }
                }
                decision.needsAi -> {
                    pendingRows += row
                    needsAiRows += row.rowNumber
                }
                else -> rowSources[row.rowNumber] = CategorySuggestionOrigin.RULE
            }
        }

        fun knownNames(): List<String> = (categories.map { it.name } + proposals.map { it.name })
            .filter { it.isNotBlank() }
            .distinct()

        suspend fun requestName(
            row: CsvReviewRow,
            names: List<String>
        ): CategoryNameSuggestionRules.ParsedName {
            val response = try {
                complete(CategoryNameSuggestionRules.prompt(row, names))
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                return CategoryNameSuggestionRules.ParsedName.invalid()
            }
            currentCoroutineContext().ensureActive()
            return CategoryNameSuggestionRules.parse(response, names)
        }

        if (!modelAvailable) {
            // No AI result exists in this case, so these are plain Unsure rows.
            pendingRows.forEach { row ->
                rowSources[row.rowNumber] = CategorySuggestionOrigin.RULE
                failedRows += row.rowNumber
            }
        } else {
            pendingRows.forEach { row ->
                currentCoroutineContext().ensureActive()
                val first = requestName(row, knownNames())
                currentCoroutineContext().ensureActive()
                val second = requestName(row, knownNames().reversed())
                currentCoroutineContext().ensureActive()

                val outcome = reconcile(first, second)
                if (outcome.failed) failedRows += row.rowNumber
                rowSources[row.rowNumber] = CategorySuggestionOrigin.AI
                val proposedName = outcome.name
                if (proposedName != null &&
                    !addProposal(proposedName, row, CategorySuggestionOrigin.AI)
                ) {
                    // An ambiguous name is not safely mergeable; leave the row Unsure.
                    failedRows += row.rowNumber
                }
            }
        }

        return CategoryNameSuggestionResult(
            draft = CategoryNameDraft(proposals.toList(), rowSources.toMap()),
            needsAiRowNumbers = needsAiRows.toList(),
            failedRowNumbers = failedRows.toList()
        )
    }

    private data class AiNameOutcome(
        val name: String?,
        val failed: Boolean
    )

    private fun reconcile(
        first: CategoryNameSuggestionRules.ParsedName,
        second: CategoryNameSuggestionRules.ParsedName
    ): AiNameOutcome {
        if (!first.valid || !second.valid) return AiNameOutcome(null, failed = true)
        if (first.unsure || second.unsure) return AiNameOutcome(null, failed = false)
        val firstName = first.name ?: return AiNameOutcome(null, failed = true)
        val secondName = second.name ?: return AiNameOutcome(null, failed = true)
        if (!CategoryNameRules.equivalent(firstName, secondName)) {
            // Changing known-name order produced different names: do not guess.
            return AiNameOutcome(null, failed = false)
        }
        return AiNameOutcome(firstName, failed = false)
    }
}
