package io.github.kissoreo.paiseledger.domain

/** Validates and applies a reviewed name draft without performing I/O. */
object CategoryNameConfirmationRules {
    /**
     * Resolves selected names against the current categories. A single equivalent
     * existing category is reused; ambiguous or duplicate final names are errors.
     */
    fun resolve(
        draft: CategoryNameDraft,
        rows: List<CsvReviewRow>,
        categories: List<CategoryChoice>
    ): List<ResolvedCategoryName> {
        val rowsByNumber = rows.associateBy { it.rowNumber }
        require(rowsByNumber.size == rows.size) { "CSV row numbers must be unique" }
        draft.sources.keys.forEach { rowNumber ->
            val row = rowsByNumber[rowNumber]
                ?: throw CategoryNameException("This review row is no longer available.")
            require(row.included) { "Review inclusion changed; suggest names again." }
            require(row.categoryId == null && !row.isAiCheck) {
                "A manual or AI review choice changed; suggest names again."
            }
        }

        val resolved = draft.selectedProposals.map { proposal ->
            require(proposal.rowNumbers.all { it in draft.sources }) {
                "A proposed row is missing from this suggestion draft."
            }
            val normalized = CategoryNameRules.normalizeName(proposal.name)
                ?: throw CategoryNameException(
                    "Use a short category name with at most 40 characters and 4 words."
                )
            val canonical = CategoryNameRules.canonicalName(normalized, categories)
                ?: throw CategoryNameException(
                    "More than one existing category is similar to ${proposal.name}. Choose it explicitly."
                )
            val existing = CategoryNameRules.existingMatches(canonical, categories)
                .firstOrNull { it.name == canonical }
            ResolvedCategoryName(
                proposalId = proposal.id,
                name = canonical,
                rowNumbers = proposal.rowNumbers,
                existingCategoryId = existing?.id
            )
        }

        // Two ticked proposals must not resolve to the same existing category or
        // to near-duplicate new names. Ask the reviewer to merge them instead.
        resolved.forEachIndexed { index, current ->
            resolved.drop(index + 1).forEach { other ->
                val sameExisting = current.existingCategoryId != null &&
                    current.existingCategoryId == other.existingCategoryId
                if (sameExisting || CategoryNameRules.equivalent(current.name, other.name)) {
                    throw CategoryNameException(
                        "Merge ${current.name} and ${other.name} before confirming."
                    )
                }
            }
        }
        return resolved
    }

    /** Applies IDs after the repository has created/reused every resolved name. */
    fun apply(
        rows: List<CsvReviewRow>,
        draft: CategoryNameDraft,
        resolved: List<ResolvedCategoryName>,
        categoryIds: Map<String, Long>
    ): CategoryNameApplyResult {
        val selectedRows = draft.selectedRowNumbers
        val byProposal = resolved.associate { it.proposalId to it }
        require(byProposal.keys == draft.selectedProposals.map { it.id }.toSet()) {
            "Every selected name must be resolved"
        }
        val updated = rows.map { row ->
            val source = draft.sources[row.rowNumber]
            if (source == null) {
                row
            } else {
                val proposal = draft.selectedProposals.firstOrNull {
                    row.rowNumber in it.rowNumbers
                }
                if (proposal == null) {
                    // Unticked, removed, and unclear rows are never silently categorized.
                    if (source == CategorySuggestionOrigin.AI) {
                        row.copy(categoryId = null, aiProposal = null, aiCheck = true)
                    } else {
                        row.copy(categoryId = null, aiProposal = null, aiCheck = false)
                    }
                } else {
                    val name = requireNotNull(byProposal[proposal.id])
                    val categoryId = requireNotNull(categoryIds[proposal.id]) {
                        "Missing category ID for ${name.name}"
                    }
                    require(categoryId > 0) { "Category ID must be positive" }
                    if (source == CategorySuggestionOrigin.AI ||
                        row.matchReason == CategoryMatchReason.SIMILAR
                    ) {
                        // The name was reviewed, but a similar/AI row match still
                        // needs its own explicit Accept action.
                        row.copy(
                            categoryId = null,
                            aiProposal = AiCategoryProposal(categoryId),
                            aiCheck = true,
                            matchReason = row.matchReason ?: CategoryMatchReason.AI_CHECK,
                            learnCategory = false
                        )
                    } else {
                        row.copy(
                            categoryId = categoryId,
                            aiProposal = null,
                            aiCheck = false,
                            matchReason = row.matchReason,
                            // Creating a missing word/history category does not by
                            // itself turn an automatic fill into learned history.
                            learnCategory = false
                        )
                    }
                }
            }
        }
        val reviewedRows = updated.filter { it.rowNumber in draft.sources }
        return CategoryNameApplyResult(
            rows = updated,
            createdCategoryCount = 0,
            matchedRowCount = selectedRows.size,
            aiCheckRowCount = reviewedRows.count { it.isAiCheck },
            unsureRowCount = reviewedRows.count {
                it.categoryId == null && !it.isAiCheck
            }
        )
    }
}

class CategoryNameException(message: String) : IllegalArgumentException(message)
