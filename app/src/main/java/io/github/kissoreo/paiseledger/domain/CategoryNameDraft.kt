package io.github.kissoreo.paiseledger.domain

/**
 * One editable category-name proposal. Selection and naming are review state only;
 * this type has no database or row-save API.
 */
data class CategoryNameProposal(
    val id: String,
    var name: String,
    val rowNumbers: Set<Int>,
    var selected: Boolean = true
) {
    val rowCount: Int get() = rowNumbers.size

    init {
        require(id.isNotBlank()) { "Proposal ID must not be blank" }
        require(rowNumbers.isNotEmpty()) { "A proposed name needs at least one row" }
        require(rowNumbers.all { it > 0 }) { "CSV row numbers must be positive" }
    }
}

/**
 * Editable names plus the origin of every row considered by the suggestion run.
 * Rows omitted from all selected proposals remain Unsure (or AI - check when their
 * origin was AI). Keeping origins per row makes merging names lossless.
 */
data class CategoryNameDraft(
    val proposals: List<CategoryNameProposal> = emptyList(),
    val rowSources: Map<Int, CategorySuggestionOrigin> = emptyMap()
) {
    constructor(proposals: List<CategoryNameProposal>) : this(
        proposals = proposals,
        rowSources = proposals.flatMap { proposal ->
            proposal.rowNumbers.map { it to CategorySuggestionOrigin.RULE }
        }.toMap()
    )

    init {
        require(proposals.map { it.id }.distinct().size == proposals.size) {
            "Proposal IDs must be unique"
        }
        val proposedRows = proposals.flatMap { it.rowNumbers }
        require(proposedRows.distinct().size == proposedRows.size) {
            "A CSV row cannot belong to two proposed names"
        }
        require(proposedRows.all { it in sources }) {
            "Every proposed row must have a source"
        }
    }

    /** Sources for every row in this draft, including unticked and removed names. */
    val sources: Map<Int, CategorySuggestionOrigin>
        get() = rowSources.ifEmpty {
            proposals.flatMap { proposal ->
                proposal.rowNumbers.map { it to CategorySuggestionOrigin.RULE }
            }.toMap()
        }

    val selectedProposals: List<CategoryNameProposal>
        get() = proposals.filter { it.selected }

    val selectedRowNumbers: Set<Int>
        get() = selectedProposals.flatMap { it.rowNumbers }.toSet()

    /** Number of rows actually covered by ticked names, not the number of names. */
    val rowCount: Int get() = selectedRowNumbers.size

    val unassignedRowNumbers: Set<Int>
        get() = sources.keys - selectedRowNumbers

    fun update(proposalId: String, newName: String): CategoryNameDraft = copy(
        proposals = proposals.map { proposal ->
            if (proposal.id == proposalId) proposal.copy(name = newName) else proposal
        }
    )

    /** Tick/untick without discarding the name, so it can be reviewed again. */
    fun toggle(proposalId: String): CategoryNameDraft = copy(
        proposals = proposals.map { proposal ->
            if (proposal.id == proposalId) proposal.copy(selected = !proposal.selected) else proposal
        }
    )

    fun remove(proposalId: String): CategoryNameDraft = copy(
        proposals = proposals.filterNot { it.id == proposalId }
    )

    /**
     * Merges rows without duplicating them. If either side was unticked, the merged
     * name starts unticked; the reviewer can explicitly tick it afterwards.
     */
    fun merge(fromId: String, intoId: String): CategoryNameDraft {
        require(fromId != intoId) { "Choose two different proposed names" }
        val from = proposals.firstOrNull { it.id == fromId } ?: return this
        val into = proposals.firstOrNull { it.id == intoId } ?: return this
        return copy(
            proposals = proposals.filterNot { it.id == fromId }.map { proposal ->
                if (proposal.id == intoId) {
                    proposal.copy(
                        rowNumbers = proposal.rowNumbers + from.rowNumbers,
                        selected = proposal.selected && from.selected
                    )
                } else {
                    proposal
                }
            }.sortedBy { it.id }
        )
    }
}

/** A validated name and its row/source mapping, before database IDs are assigned. */
data class ResolvedCategoryName(
    val proposalId: String,
    val name: String,
    val rowNumbers: Set<Int>,
    val existingCategoryId: Long?
)

data class CategoryNameApplyResult(
    val rows: List<CsvReviewRow>,
    val createdCategoryCount: Int = 0,
    val matchedRowCount: Int = 0,
    val aiCheckRowCount: Int = 0,
    val unsureRowCount: Int = 0,
    val error: String? = null
)
