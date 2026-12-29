package io.github.kissoreo.paiseledger.domain

/** Explicit category assignment and validation for the CSV review list. */
object CsvCategoryRules {
    fun assign(
        rows: List<CsvReviewRow>,
        rowNumber: Int,
        categoryId: Long?
    ): List<CsvReviewRow> = rows.map { row ->
        if (row.rowNumber == rowNumber) row.copy(categoryId = categoryId) else row
    }

    /** Applies only to included rows; excluded rows keep their existing choice. */
    fun applyToSelected(rows: List<CsvReviewRow>, categoryId: Long): List<CsvReviewRow> {
        require(categoryId > 0) { "Category ID must be positive" }
        return rows.map { row ->
            if (row.included) row.copy(categoryId = categoryId) else row
        }
    }

    fun needsCategory(row: CsvReviewRow): Boolean {
        val categoryId = row.categoryId
        return row.included && (categoryId == null || categoryId <= 0)
    }

    /** Included rows with no usable category, identified by their CSV row number. */
    fun missingCategoryRows(rows: List<CsvReviewRow>): List<Int> =
        rows.filter(::needsCategory).map { it.rowNumber }

    /** Included rows whose chosen category no longer exists. */
    fun invalidCategoryRows(
        rows: List<CsvReviewRow>,
        validCategoryIds: Set<Long>
    ): List<Int> = rows
        .filter { row ->
            val categoryId = row.categoryId
            row.included && categoryId != null && categoryId > 0 &&
                categoryId !in validCategoryIds
        }
        .map { it.rowNumber }
}
