package io.github.kissoreo.paiseledger.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.room.withTransaction
import io.github.kissoreo.paiseledger.data.local.AppDatabase
import io.github.kissoreo.paiseledger.data.local.BudgetEntity
import io.github.kissoreo.paiseledger.data.local.CategoryEntity
import io.github.kissoreo.paiseledger.data.local.TransactionEntity
import io.github.kissoreo.paiseledger.domain.CategoryRules
import io.github.kissoreo.paiseledger.domain.CsvDuplicates
import io.github.kissoreo.paiseledger.domain.CsvImportState
import io.github.kissoreo.paiseledger.domain.CsvParseException
import io.github.kissoreo.paiseledger.domain.CsvParser
import io.github.kissoreo.paiseledger.domain.CsvTransaction
import io.github.kissoreo.paiseledger.domain.INR
import io.github.kissoreo.paiseledger.domain.TransactionKind
import java.time.LocalDate
import java.time.YearMonth
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class LedgerUiState(
    val allTransactions: List<TransactionEntity> = emptyList(),
    val visibleTransactions: List<TransactionEntity> = emptyList(),
    val categories: List<CategoryEntity> = emptyList(),
    val budgets: List<BudgetEntity> = emptyList(),
    val selectedMonth: YearMonth = YearMonth.now(),
    val searchQuery: String = ""
) {
    val monthTransactions: List<TransactionEntity>
        get() = allTransactions.filter { YearMonth.from(it.occurredOn) == selectedMonth }

    val budgetsForMonth: List<BudgetEntity>
        get() = budgets.filter { it.month == selectedMonth }

    val incomePaise: Long
        get() = monthTransactions
            .filter { it.kind == TransactionKind.INCOME }
            .fold(0L) { total, transaction -> Math.addExact(total, transaction.amountPaise) }

    val expensePaise: Long
        get() = monthTransactions
            .filter { it.kind == TransactionKind.EXPENSE }
            .fold(0L) { total, transaction -> Math.addExact(total, transaction.amountPaise) }

    val balancePaise: Long
        get() = Math.subtractExact(incomePaise, expensePaise)

    fun categoryName(categoryId: Long): String =
        categories.firstOrNull { it.id == categoryId }?.name ?: "Uncategorised"
}

class MainViewModel(application: Application) : AndroidViewModel(application) {
    private val database = AppDatabase.getDatabase(application)
    private val transactionDao = database.transactionDao()
    private val categoryDao = database.categoryDao()
    private val budgetDao = database.budgetDao()

    private val _searchQuery = MutableStateFlow("")
    private val _selectedMonth = MutableStateFlow(YearMonth.now())
    private val _message = MutableStateFlow<String?>(null)
    private val _csvImport = MutableStateFlow(CsvImportState())

    val message: StateFlow<String?> = _message.asStateFlow()
    val csvImportState: StateFlow<CsvImportState> = _csvImport.asStateFlow()

    val uiState: StateFlow<LedgerUiState> = combine(
        transactionDao.observeAll(),
        categoryDao.observeAll(),
        budgetDao.observeAll(),
        _searchQuery,
        _selectedMonth
    ) { transactions, categories, budgets, query, month ->
        val normalizedQuery = query.trim().lowercase()
        val visible = if (normalizedQuery.isEmpty()) {
            transactions
        } else {
            transactions.filter { transaction ->
                transaction.description.contains(normalizedQuery, ignoreCase = true) ||
                    transaction.note.contains(normalizedQuery, ignoreCase = true) ||
                    categories.firstOrNull { it.id == transaction.categoryId }?.name
                        ?.contains(normalizedQuery, ignoreCase = true) == true
            }
        }
        LedgerUiState(
            allTransactions = transactions,
            visibleTransactions = visible,
            categories = categories,
            budgets = budgets,
            selectedMonth = month,
            searchQuery = query
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = LedgerUiState()
    )

    fun setSearchQuery(query: String) {
        _searchQuery.value = query
    }

    fun selectMonth(month: YearMonth) {
        _selectedMonth.value = month
    }

    fun addTransaction(
        amountPaise: Long,
        kind: TransactionKind,
        categoryId: Long,
        description: String,
        occurredOn: LocalDate,
        note: String
    ) {
        viewModelScope.launch {
            if (amountPaise < 0 || categoryId <= 0 || description.isBlank()) {
                _message.value = "Enter an amount, category and description."
                return@launch
            }
            try {
                transactionDao.insert(
                    TransactionEntity(
                        amountPaise = amountPaise,
                        currency = INR,
                        kind = kind,
                        categoryId = categoryId,
                        description = description.trim(),
                        occurredOn = occurredOn,
                        note = note.trim()
                    )
                )
                _message.value = null
            } catch (_: Exception) {
                _message.value = "Could not save the transaction. Please try again."
            }
        }
    }

    fun updateTransaction(transaction: TransactionEntity) {
        viewModelScope.launch {
            if (transaction.amountPaise < 0 || transaction.categoryId <= 0 ||
                transaction.description.isBlank()
            ) {
                _message.value = "Enter an amount, category and description."
                return@launch
            }
            try {
                transactionDao.update(transaction)
                _message.value = null
            } catch (_: Exception) {
                _message.value = "Could not update the transaction. Please try again."
            }
        }
    }

    fun deleteTransaction(transaction: TransactionEntity) {
        viewModelScope.launch {
            try {
                transactionDao.delete(transaction)
                _message.value = null
            } catch (_: Exception) {
                _message.value = "Could not delete the transaction. Please try again."
            }
        }
    }

    fun addCategory(name: String) {
        val trimmed = CategoryRules.normalizeName(name)
        if (trimmed == null) {
            _message.value = "Enter a category name."
            return
        }
        viewModelScope.launch {
            try {
                categoryDao.insert(CategoryEntity(name = trimmed))
                _message.value = null
            } catch (_: Exception) {
                _message.value = "Could not add the category. Please try again."
            }
        }
    }

    fun renameCategory(category: CategoryEntity, newName: String) {
        val trimmed = CategoryRules.normalizeName(newName)
        if (trimmed == null) {
            _message.value = "Enter a category name."
            return
        }
        viewModelScope.launch {
            try {
                categoryDao.update(category.copy(name = trimmed))
                _message.value = null
            } catch (_: Exception) {
                _message.value = "Could not rename the category. Please try again."
            }
        }
    }

    fun deleteCategory(category: CategoryEntity) {
        viewModelScope.launch {
            try {
                val transactionCount = transactionDao.countForCategory(category.id)
                val budgetCount = budgetDao.countForCategory(category.id)
                if (!CategoryRules.canDelete(transactionCount, budgetCount)) {
                    _message.value = "Remove its transactions and budgets first."
                } else {
                    categoryDao.delete(category)
                    _message.value = null
                }
            } catch (_: Exception) {
                _message.value = "Could not delete the category. Please try again."
            }
        }
    }

    fun saveBudget(categoryId: Long, month: YearMonth, amountPaise: Long) {
        if (categoryId <= 0 || amountPaise < 0) {
            _message.value = "Choose a category and enter a valid budget."
            return
        }
        viewModelScope.launch {
            try {
                val existing = budgetDao.observeForMonth(month)
                    .first()
                    .firstOrNull { it.categoryId == categoryId }
                budgetDao.upsert(
                    BudgetEntity(
                        id = existing?.id ?: 0,
                        categoryId = categoryId,
                        month = month,
                        amountPaise = amountPaise,
                        currency = INR
                    )
                )
                _message.value = null
            } catch (_: Exception) {
                _message.value = "Could not save the budget. Please try again."
            }
        }
    }

    fun deleteBudget(budget: BudgetEntity) {
        viewModelScope.launch {
            try {
                budgetDao.delete(budget)
                _message.value = null
            } catch (_: Exception) {
                _message.value = "Could not delete the budget. Please try again."
            }
        }
    }

    fun loadCsv(content: String) {
        viewModelScope.launch {
            _csvImport.value = CsvImportState(isLoading = true)
            try {
                val parsed = withContext(Dispatchers.IO) { CsvParser.parse(content) }
                val existing = transactionDao.observeAll().first().map { transaction ->
                    CsvTransaction(
                        amountPaise = transaction.amountPaise,
                        currency = transaction.currency,
                        kind = transaction.kind,
                        description = transaction.description,
                        occurredOn = transaction.occurredOn
                    )
                }
                _csvImport.value = CsvImportState(
                    rows = CsvDuplicates.mark(parsed, existing)
                )
            } catch (error: CsvParseException) {
                _csvImport.value = CsvImportState(error = error.message ?: "Could not parse CSV.")
            } catch (_: Exception) {
                _csvImport.value = CsvImportState(
                    error = "Could not read the CSV. Check the file and try again."
                )
            }
        }
    }

    fun setCsvImportError(error: String) {
        _csvImport.value = CsvImportState(error = error)
    }

    fun setCsvRowIncluded(rowNumber: Int, included: Boolean) {
        _csvImport.value = _csvImport.value.copy(
            rows = _csvImport.value.rows.map { row ->
                if (row.rowNumber == rowNumber) row.copy(included = included) else row
            }
        )
    }

    fun removeCsvRow(rowNumber: Int) {
        _csvImport.value = _csvImport.value.copy(
            rows = _csvImport.value.rows.filterNot { it.rowNumber == rowNumber }
        )
    }

    fun clearCsvImport() {
        _csvImport.value = CsvImportState()
    }

    fun saveCsvImport(categoryId: Long) {
        if (categoryId <= 0) {
            _csvImport.value = _csvImport.value.copy(error = "Choose a category before saving.")
            return
        }
        val selected = _csvImport.value.rows.filter { it.included }
        if (selected.isEmpty()) {
            _csvImport.value = _csvImport.value.copy(error = "Select at least one row to import.")
            return
        }
        viewModelScope.launch {
            _csvImport.value = _csvImport.value.copy(isSaving = true, error = null)
            try {
                database.withTransaction {
                    selected.forEach { row ->
                        transactionDao.insert(
                            TransactionEntity(
                                amountPaise = row.transaction.amountPaise,
                                currency = INR,
                                kind = row.transaction.kind,
                                categoryId = categoryId,
                                description = row.transaction.description,
                                occurredOn = row.transaction.occurredOn,
                                note = "Imported from CSV"
                            )
                        )
                    }
                }
                _csvImport.value = CsvImportState()
                _message.value = "Imported ${selected.size} transaction(s)."
            } catch (_: Exception) {
                _csvImport.value = _csvImport.value.copy(
                    isSaving = false,
                    error = "Could not save the reviewed rows. Please try again."
                )
            }
        }
    }

    fun clearMessage() {
        _message.value = null
    }
}
