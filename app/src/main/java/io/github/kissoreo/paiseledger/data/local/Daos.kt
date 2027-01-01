package io.github.kissoreo.paiseledger.data.local

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Update
import androidx.room.Upsert
import io.github.kissoreo.paiseledger.domain.TextMatcher
import java.time.YearMonth
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine

@Dao
abstract class TransactionDao {
    @Query("SELECT * FROM transactions ORDER BY occurredOn DESC, id DESC")
    abstract fun observeAll(): Flow<List<TransactionEntity>>

    @Query("SELECT * FROM categories ORDER BY name COLLATE NOCASE, id")
    abstract fun observeCategoriesForSearch(): Flow<List<CategoryEntity>>

    /**
     * Keeps the DAO search API while using the same deterministic matcher as the UI.
     * SQLite LIKE is deliberately not used because it is not plural-aware.
     */
    fun search(query: String): Flow<List<TransactionEntity>> = combine(
        observeAll(),
        observeCategoriesForSearch()
    ) { transactions, categories ->
        if (query.isBlank()) {
            transactions
        } else {
            transactions.filter { transaction ->
                val categoryName = categories.firstOrNull { it.id == transaction.categoryId }?.name
                TextMatcher.matchesAny(
                    listOf(transaction.description, transaction.note, categoryName),
                    query
                )
            }
        }
    }

    @Query("SELECT * FROM transactions WHERE id = :id")
    abstract suspend fun findById(id: Long): TransactionEntity?

    @Query("SELECT COUNT(*) FROM transactions WHERE categoryId = :categoryId")
    abstract suspend fun countForCategory(categoryId: Long): Int

    @Insert
    abstract suspend fun insert(transaction: TransactionEntity): Long

    @Update
    abstract suspend fun update(transaction: TransactionEntity)

    @Delete
    abstract suspend fun delete(transaction: TransactionEntity)
}

@Dao
interface CategoryDao {
    @Query("SELECT * FROM categories ORDER BY name COLLATE NOCASE, id")
    fun observeAll(): Flow<List<CategoryEntity>>

    @Query("SELECT id FROM categories")
    suspend fun getAllIds(): List<Long>

    @Query("SELECT * FROM categories ORDER BY name COLLATE NOCASE, id")
    suspend fun getAll(): List<CategoryEntity>

    @Insert
    suspend fun insert(category: CategoryEntity): Long

    @Update
    suspend fun update(category: CategoryEntity)

    @Delete
    suspend fun delete(category: CategoryEntity)
}

@Dao
interface ShopCorrectionDao {
    @Query("SELECT * FROM shop_category_corrections ORDER BY shopKey")
    suspend fun getAll(): List<ShopCategoryCorrectionEntity>

    @Query("SELECT * FROM shop_category_corrections WHERE shopKey = :shopKey")
    suspend fun find(shopKey: String): ShopCategoryCorrectionEntity?

    @Upsert
    suspend fun upsert(correction: ShopCategoryCorrectionEntity)
}

@Dao
interface BudgetDao {
    @Query("SELECT * FROM budgets ORDER BY month DESC, categoryId")
    fun observeAll(): Flow<List<BudgetEntity>>

    @Query("SELECT * FROM budgets WHERE month = :month ORDER BY categoryId")
    fun observeForMonth(month: YearMonth): Flow<List<BudgetEntity>>

    @Query("SELECT COUNT(*) FROM budgets WHERE categoryId = :categoryId")
    suspend fun countForCategory(categoryId: Long): Int

    @Upsert
    suspend fun upsert(budget: BudgetEntity)

    @Delete
    suspend fun delete(budget: BudgetEntity)
}
