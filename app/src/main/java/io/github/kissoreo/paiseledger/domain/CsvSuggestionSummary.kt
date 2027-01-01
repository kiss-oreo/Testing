package io.github.kissoreo.paiseledger.domain

/** Actual review-state counts used by the CSV suggestion message. */
data class CsvSuggestionSummary(
    val ruleDrafts: Int,
    val confirmedRows: Int,
    val aiChecks: Int,
    val aiGuesses: Int,
    val unsure: Int,
    val failed: Int,
    val needsAi: Int,
    val noNewSuggestions: Boolean
) {
    val noConfidentCategory: Boolean
        get() = failed > 0 && ruleDrafts == 0 && confirmedRows == 0 && aiChecks == 0

    val message: String
        get() = when {
            noNewSuggestions ->
                "No new category drafts were needed. $confirmedRows selected row(s) have confirmed categories; no rows were changed."
            aiChecks > 0 && failed > 0 ->
                "$ruleDrafts new rule/history draft(s); confirmed categories cover $confirmedRows selected row(s); " +
                    "AI - check: $aiChecks; $failed AI response(s) need review."
            aiChecks > 0 ->
                "$ruleDrafts new rule/history draft(s); confirmed categories cover $confirmedRows selected row(s); " +
                    "AI - check: $aiChecks ($aiGuesses category proposal(s)). Accept proposals before saving."
            failed > 0 && ruleDrafts == 0 && confirmedRows == 0 ->
                "No confident category; $unsure row(s) marked Unsure" +
                    (if (needsAi > 0) "; $needsAi row(s) need AI" else "") +
                    ". Review or choose a category before saving."
            failed > 0 ->
                "$ruleDrafts new rule/history draft(s); confirmed categories cover $confirmedRows selected row(s); " +
                    "$unsure row(s) marked Unsure; $failed row(s) need AI/manual review."
            unsure > 0 ->
                "Draft suggestions now cover $confirmedRows selected row(s) ($ruleDrafts new); " +
                    "$unsure row(s) remain Unsure. Choose categories before saving those rows."
            else ->
                "Draft suggestions now cover $confirmedRows selected row(s) ($ruleDrafts new). " +
                    "Review or override them before saving."
        }

    companion object {
        fun from(rows: List<CsvReviewRow>, result: CategorySuggestionResult) = CsvSuggestionSummary(
            ruleDrafts = result.suggestions.count {
                !it.unsure && it.origin == CategorySuggestionOrigin.RULE
            },
            // Include categories chosen before this run; counting only new suggestions
            // previously produced the incorrect "applied to 1 row" message.
            confirmedRows = rows.count {
                it.included && it.categoryId != null && !it.isAiCheck
            },
            aiChecks = rows.count { it.included && it.isAiCheck },
            aiGuesses = rows.count { it.included && it.aiProposal != null },
            unsure = rows.count {
                it.included && it.categoryId == null && !it.isAiCheck
            },
            failed = result.failedCount,
            needsAi = result.needsAiCount,
            noNewSuggestions = result.suggestions.isEmpty()
        )
    }
}
