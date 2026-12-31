package io.github.kissoreo.paiseledger.data.local

import androidx.room.withTransaction
import io.github.kissoreo.paiseledger.domain.CategoryRules
import io.github.kissoreo.paiseledger.domain.CsvCategoryRules
import io.github.kissoreo.paiseledger.domain.CsvReviewRow
import io.github.kissoreo.paiseledger.domain.CsvReviewRules
import io.github.kissoreo.paiseledger.domain.INR

data class CsvImportSaveResult(
    val insertedCount: Int = 0,
    val error: String? = null
)

/** Persists only explicitly categorized, reviewed CSV rows. */
class CsvImportRepository(private val database: AppDatabase) {
    private val transactionDao = database.transactionDao()
    private val categoryDao = database.categoryDao()

    /** Adding a category does not touch the in-memory review list. */
    suspend fun addCategory(name: String): Long? {
        val normalized = CategoryRules.normalizeName(name) ?: return null
        return categoryDao.insert(CategoryEntity(name = normalized))
    }

    suspend fun save(rows: List<CsvReviewRow>): CsvImportSaveResult {
        val selected = rows.filter { it.included }
        if (selected.isEmpty()) {
            return CsvImportSaveResult(error = "Select at least one row to import.")
        }
        val invalid = CsvReviewRules.invalidRows(rows)
        if (invalid.isNotEmpty()) {
            return CsvImportSaveResult(
                error = "Enter a positive amount and description for row(s): ${invalid.joinToString()}"
            )
        }
        val awaitingAi = CsvCategoryRules.aiConfirmationRows(rows)
        if (awaitingAi.isNotEmpty()) {
            return CsvImportSaveResult(
                error = "Accept or edit AI - check for row(s): ${awaitingAi.joinToString()}"
            )
        }
        val missing = CsvCategoryRules.missingCategoryRows(rows)
        if (missing.isNotEmpty()) {
            return CsvImportSaveResult(
                error = "Choose a category for row(s): ${missing.joinToString()}"
            )
        }

        return database.withTransaction {
            // Validate and insert in one transaction so deleted categories cannot be saved.
            val validCategoryIds = categoryDao.getAllIds().toSet()
            val invalid = CsvCategoryRules.invalidCategoryRows(selected, validCategoryIds)
            if (invalid.isNotEmpty()) {
                CsvImportSaveResult(
                    error = "Category no longer exists for row(s): ${invalid.joinToString()}"
                )
            } else {
                selected.forEach { row ->
                    transactionDao.insert(
                        TransactionEntity(
                            amountPaise = row.transaction.amountPaise,
                            currency = INR,
                            kind = row.transaction.kind,
                            categoryId = requireNotNull(row.categoryId),
                            description = row.transaction.description,
                            occurredOn = row.transaction.occurredOn,
                            note = "Imported from CSV"
                        )
                    )
                }
                CsvImportSaveResult(insertedCount = selected.size)
            }
        }
    }
}
