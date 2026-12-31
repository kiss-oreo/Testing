package io.github.kissoreo.paiseledger.domain

import java.util.Locale

/** A saved or reviewed category choice used only as deterministic suggestion input. */
data class CategoryHistory(val description: String, val categoryId: Long)

/**
 * Makes safe, deterministic drafts before asking the local model for help.
 * A rule that matches conflicting choices becomes Unsure rather than a guess.
 */
object CategorySuggestionPlanner {
    private val genericTokens = setOf(
        "bank", "credit", "debit", "deposit", "withdrawal", "transaction", "payment",
        "fake", "row", "upi", "imps", "neft", "online"
    )

    // These are description keywords, not category IDs. A category is used only
    // when it already exists in the user's ledger; conflicting matches become Unsure.
    private val keywordCategories = mapOf(
        "salary" to setOf("salary", "income"),
        "rent" to setOf("rent", "housing"),
        "grocery" to setOf("grocery", "groceries"),
        "groceries" to setOf("grocery", "groceries"),
        "supermarket" to setOf("grocery", "groceries"),
        "restaurant" to setOf("food", "dining", "restaurants"),
        "dining" to setOf("food", "dining", "restaurants"),
        "uber" to setOf("transport", "travel", "fuel"),
        "ola" to setOf("transport", "travel", "fuel"),
        "fuel" to setOf("transport", "travel", "fuel"),
        "petrol" to setOf("transport", "travel", "fuel"),
        "electricity" to setOf("utilities", "utility", "bills"),
        "utility" to setOf("utilities", "utility", "bills"),
        "medical" to setOf("medical", "health", "healthcare"),
        "pharmacy" to setOf("medical", "health", "healthcare"),
        "shopping" to setOf("shopping")
    )

    fun deterministicSuggestion(
        row: CsvReviewRow,
        categories: List<CategoryChoice>,
        history: List<CategoryHistory>
    ): CategorySuggestion? {
        val description = normalize(row.transaction.description)
        if (description.isBlank()) return null
        val validIds = categories.map { it.id }.toSet()

        // An exact saved narration is the strongest evidence of a past choice.
        val exactHistory = history.filter { normalize(it.description) == description }
        if (exactHistory.isNotEmpty()) {
            return decision(row, exactHistory.map { it.categoryId }, validIds)
        }

        // Then use a past narration contained in the new narration, with at
        // least one non-generic keyword. This is deliberately conservative.
        val relatedHistory = history.filter { fuzzyHistoryMatch(description, it.description) }
        if (relatedHistory.isNotEmpty()) {
            return decision(row, relatedHistory.map { it.categoryId }, validIds)
        }

        val keywordIds = keywordCandidates(description, categories)
        if (keywordIds.isNotEmpty()) {
            return decision(row, keywordIds.toList(), validIds)
        }
        return null
    }

    private fun keywordCandidates(
        description: String,
        categories: List<CategoryChoice>
    ): Set<Long> {
        val paddedDescription = " $description "
        val ids = mutableSetOf<Long>()
        categories.forEach { category ->
            val categoryName = normalize(category.name)
            if (categoryName.isNotBlank() && categoryName != "unsure" &&
                paddedDescription.contains(" $categoryName ")
            ) {
                ids += category.id
            }
        }
        keywordCategories.forEach { (keyword, wantedNames) ->
            if (paddedDescription.contains(" $keyword ")) {
                categories.forEach { category ->
                    val categoryName = normalize(category.name)
                    if (categoryName in wantedNames) ids += category.id
                }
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
        val currentTokens = tokens(current).toSet()
        val pastTokens = tokens(past).toSet()
        if (pastTokens.isEmpty() || !currentTokens.containsAll(pastTokens)) return false
        return pastTokens.any { it.length >= 3 && it !in genericTokens }
    }

    private fun tokens(value: String): List<String> =
        normalize(value).split(' ').filter { it.isNotBlank() }

    private fun normalize(value: String): String = value
        .lowercase(Locale.ROOT)
        .replace(Regex("[^\\p{L}\\p{N}]+"), " ")
        .trim()
}
