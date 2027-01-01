package io.github.kissoreo.paiseledger.data.local

import androidx.room.withTransaction
import io.github.kissoreo.paiseledger.domain.CategoryChoice
import io.github.kissoreo.paiseledger.domain.CategoryHistory
import io.github.kissoreo.paiseledger.domain.CategoryNameApplyResult
import io.github.kissoreo.paiseledger.domain.CategoryNameConfirmationRules
import io.github.kissoreo.paiseledger.domain.CategoryNameDraft
import io.github.kissoreo.paiseledger.domain.CategoryNameException
import io.github.kissoreo.paiseledger.domain.CategoryRules
import io.github.kissoreo.paiseledger.domain.CsvCategoryRules
import io.github.kissoreo.paiseledger.domain.CsvReviewRow
import io.github.kissoreo.paiseledger.domain.CsvReviewRules
import io.github.kissoreo.paiseledger.domain.INR
import io.github.kissoreo.paiseledger.domain.ShopNameMatcher
import kotlinx.coroutines.CancellationException

data class CsvImportSaveResult(
    val insertedCount: Int = 0,
    val error: String? = null
)

/** Persists only explicitly categorized, reviewed statement rows. */
class CsvImportRepository(private val database: AppDatabase) {
    private val transactionDao = database.transactionDao()
    private val categoryDao = database.categoryDao()
    private val shopCorrectionDao = database.shopCorrectionDao()

    /** Persistent manual corrections, with the category name retained for creation offers. */
    suspend fun correctionHistory(): List<CategoryHistory> = shopCorrectionDao.getAll().map {
        CategoryHistory(
            description = it.shopName,
            categoryId = it.categoryId,
            categoryName = it.categoryName,
            isCorrection = true
        )
    }

    /** Adding a category does not touch the in-memory review list. */
    suspend fun addCategory(name: String): Long? {
        val normalized = CategoryRules.normalizeName(name) ?: return null
        return categoryDao.insert(CategoryEntity(name = normalized))
    }

    /**
     * Creates only names explicitly confirmed in a draft and returns row assignments
     * for the reviewer. CSV transactions are still inserted only by save().
     */
    suspend fun applyCategoryNames(
        rows: List<CsvReviewRow>,
        draft: CategoryNameDraft
    ): CategoryNameApplyResult {
        return try {
            database.withTransaction {
                val currentCategories = categoryDao.getAll().map {
                    CategoryChoice(it.id, it.name)
                }
                val resolved = CategoryNameConfirmationRules.resolve(
                    draft,
                    rows,
                    currentCategories
                )
                val categoryIds = mutableMapOf<String, Long>()
                var created = 0
                resolved.forEach { name ->
                    val categoryId = name.existingCategoryId ?: run {
                        val inserted = categoryDao.insert(CategoryEntity(name = name.name))
                        created += 1
                        inserted
                    }
                    categoryIds[name.proposalId] = categoryId
                }
                CategoryNameConfirmationRules.apply(
                    rows,
                    draft,
                    resolved,
                    categoryIds
                ).copy(createdCategoryCount = created)
            }
        } catch (error: CancellationException) {
            throw error
        } catch (error: CategoryNameException) {
            CategoryNameApplyResult(rows = rows, error = error.message)
        } catch (error: IllegalArgumentException) {
            CategoryNameApplyResult(
                rows = rows,
                error = error.message ?: "The category names could not be confirmed."
            )
        } catch (_: Exception) {
            CategoryNameApplyResult(
                rows = rows,
                error = "Could not create the reviewed category names. No rows were saved."
            )
        }
    }

    suspend fun save(rows: List<CsvReviewRow>): CsvImportSaveResult {
        val selected = rows.filter { it.included }
        if (selected.isEmpty()) {
            return CsvImportSaveResult(error = "Select at least one row to import.")
        }
        val invalid = CsvReviewRules.invalidRows(rows)
        if (invalid.isNotEmpty()) {
            return CsvImportSaveResult(
                error = "Enter a valid amount, date, and description for row(s): ${invalid.joinToString()}"
            )
        }
        val awaitingAi = CsvCategoryRules.aiConfirmationRows(rows)
        if (awaitingAi.isNotEmpty()) {
            return CsvImportSaveResult(
                error = "Accept or edit pending suggestion (similar or AI - check) for row(s): ${awaitingAi.joinToString()}"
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
                rememberCorrections(
                    selected,
                    categoryDao.getAll().associate { it.id to it }
                )
                selected.forEach { row ->
                    val referenceNotes = listOfNotNull(
                        row.transactionId?.let { "Transaction ID: $it" },
                        row.reference?.let { "UTR: $it" }
                    )
                    val source = row.sourceNote ?: "Imported from CSV"
                    val sourceNote = (listOf(source) + referenceNotes)
                        .joinToString(" | ")
                    transactionDao.insert(
                        TransactionEntity(
                            amountPaise = row.transaction.amountPaise,
                            currency = INR,
                            kind = row.transaction.kind,
                            categoryId = requireNotNull(row.categoryId),
                            description = row.transaction.description,
                            occurredOn = row.transaction.occurredOn,
                            note = sourceNote,
                            categoryConfirmed = row.learnCategory
                        )
                    )
                }
                CsvImportSaveResult(insertedCount = selected.size)
            }
        }
    }

    private suspend fun rememberCorrections(
        rows: List<CsvReviewRow>,
        categories: Map<Long, CategoryEntity>
    ) {
        rows.filter { row ->
            row.included && !row.unreadable && row.learnCategory &&
                row.categoryId != null && !row.isPendingProposal && !row.aiCheck
        }.forEach { row ->
            val categoryId = requireNotNull(row.categoryId)
            val category = categories[categoryId] ?: return@forEach
            val shopKey = ShopNameMatcher.key(row.transaction.description) ?: return@forEach
            val shopName = ShopNameMatcher.displayName(row.transaction.description)
                ?: row.transaction.description
            shopCorrectionDao.upsert(
                ShopCategoryCorrectionEntity(
                    shopKey = shopKey,
                    categoryId = categoryId,
                    categoryName = category.name,
                    shopName = shopName
                )
            )
        }
    }
}
