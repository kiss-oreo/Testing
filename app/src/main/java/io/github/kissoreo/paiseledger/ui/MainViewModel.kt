package io.github.kissoreo.paiseledger.ui

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import io.github.kissoreo.paiseledger.data.local.AppDatabase
import io.github.kissoreo.paiseledger.data.local.CsvImportRepository
import io.github.kissoreo.paiseledger.data.local.LocalModelFileErrorKind
import io.github.kissoreo.paiseledger.data.local.LocalModelFileException
import io.github.kissoreo.paiseledger.data.local.LocalModelFileInspector
import io.github.kissoreo.paiseledger.data.local.LocalModelFileMetadata
import io.github.kissoreo.paiseledger.data.local.LocalModelManager
import io.github.kissoreo.paiseledger.data.local.BudgetEntity
import io.github.kissoreo.paiseledger.data.local.CategoryEntity
import io.github.kissoreo.paiseledger.data.local.TransactionEntity
import io.github.kissoreo.paiseledger.domain.CategoryChoice
import io.github.kissoreo.paiseledger.domain.CategoryRules
import io.github.kissoreo.paiseledger.domain.CategorySuggestionException
import io.github.kissoreo.paiseledger.domain.CategorySuggestionInference
import io.github.kissoreo.paiseledger.domain.CategorySuggestionResult
import io.github.kissoreo.paiseledger.domain.CategorySuggestionRules
import io.github.kissoreo.paiseledger.domain.CsvCategoryRules
import io.github.kissoreo.paiseledger.domain.CsvDuplicates
import io.github.kissoreo.paiseledger.domain.CsvImportState
import io.github.kissoreo.paiseledger.domain.CsvParseException
import io.github.kissoreo.paiseledger.domain.CsvParser
import io.github.kissoreo.paiseledger.domain.CsvReviewRow
import io.github.kissoreo.paiseledger.domain.CsvTransaction
import io.github.kissoreo.paiseledger.domain.INR
import io.github.kissoreo.paiseledger.domain.TransactionKind
import java.io.IOException
import java.time.LocalDate
import java.time.YearMonth
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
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
    private val csvImportRepository = CsvImportRepository(database)
    private val modelFileInspector = LocalModelFileInspector(application)
    private val modelManager = LocalModelManager(application)
    private val categoryInference = CategorySuggestionInference { prompt, grammar ->
        modelManager.completeCategory(prompt, grammar)
    }
    private val modelPreferences = application.getSharedPreferences(
        "local_model_selection",
        android.content.Context.MODE_PRIVATE
    )

    private val _searchQuery = MutableStateFlow("")
    private val _selectedMonth = MutableStateFlow(YearMonth.now())
    private val _message = MutableStateFlow<String?>(null)
    private val _csvImport = MutableStateFlow(CsvImportState())
    private val _modelState = MutableStateFlow(LocalModelUiState())
    private val _fakeTestState = MutableStateFlow(FakeTransactionTestState())
    private var modelOperation: Job? = null

    val message: StateFlow<String?> = _message.asStateFlow()
    val csvImportState: StateFlow<CsvImportState> = _csvImport.asStateFlow()
    val modelState: StateFlow<LocalModelUiState> = _modelState.asStateFlow()
    val fakeTestState: StateFlow<FakeTransactionTestState> = _fakeTestState.asStateFlow()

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

    init {
        val savedUri = modelPreferences.getString(MODEL_URI_KEY, null)
        if (!savedUri.isNullOrBlank()) {
            // Revalidate the saved document and its persistable grant. Never auto-load it.
            selectModel(Uri.parse(savedUri))
        }
    }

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
            },
            error = null
        )
    }

    fun setCsvRowCategory(rowNumber: Int, categoryId: Long?) {
        _csvImport.value = _csvImport.value.copy(
            rows = CsvCategoryRules.assign(_csvImport.value.rows, rowNumber, categoryId),
            error = null
        )
    }

    fun applyCsvCategoryToSelected(categoryId: Long) {
        if (categoryId <= 0) {
            _csvImport.value = _csvImport.value.copy(error = "Choose a category first.")
            return
        }
        if (_csvImport.value.rows.none { it.included }) {
            _csvImport.value = _csvImport.value.copy(error = "Select at least one row first.")
            return
        }
        _csvImport.value = _csvImport.value.copy(
            rows = CsvCategoryRules.applyToSelected(_csvImport.value.rows, categoryId),
            error = null
        )
    }

    fun addCategoryFromImport(name: String) {
        if (CategoryRules.normalizeName(name) == null) {
            _csvImport.value = _csvImport.value.copy(error = "Enter a category name.")
            return
        }
        viewModelScope.launch {
            try {
                val categoryId = csvImportRepository.addCategory(name)
                if (categoryId == null) {
                    _csvImport.value = _csvImport.value.copy(error = "Enter a category name.")
                } else {
                    // Deliberately do not replace _csvImport: the review stays intact.
                    _message.value = "Category added. Assign it to review rows."
                }
            } catch (_: Exception) {
                _csvImport.value = _csvImport.value.copy(
                    error = "Could not add the category. Please try again."
                )
            }
        }
    }

    fun removeCsvRow(rowNumber: Int) {
        _csvImport.value = _csvImport.value.copy(
            rows = _csvImport.value.rows.filterNot { it.rowNumber == rowNumber },
            error = null
        )
    }

    fun clearCsvImport() {
        _csvImport.value = CsvImportState()
    }

    fun saveCsvImport() {
        val rows = _csvImport.value.rows
        viewModelScope.launch {
            _csvImport.value = _csvImport.value.copy(isSaving = true, error = null)
            try {
                val result = csvImportRepository.save(rows)
                if (result.error != null) {
                    _csvImport.value = _csvImport.value.copy(
                        isSaving = false,
                        error = result.error
                    )
                } else {
                    _csvImport.value = CsvImportState()
                    _message.value = "Imported ${result.insertedCount} transaction(s)."
                }
            } catch (_: Exception) {
                _csvImport.value = _csvImport.value.copy(
                    isSaving = false,
                    error = "Could not save the reviewed rows. Please try again."
                )
            }
        }
    }

    /** Selects a document without reading or copying the model into app storage. */
    fun selectModel(uri: Uri) {
        val previous = _modelState.value
        if (previous.isBusy || previous.isLoaded) {
            _modelState.update {
                it.copy(error = "Unload or cancel the current model operation first.")
            }
            return
        }
        _modelState.update {
            it.copy(
                status = LocalModelStatus.LOADING,
                isBusy = true,
                isCancelling = false,
                operation = "Opening model",
                error = null,
                diagnostic = null
            )
        }
        launchModelOperation {
            try {
                val metadata = modelFileInspector.inspect(uri)
                saveModelSelection(metadata)
                _modelState.value = LocalModelUiState(
                    uri = metadata.uri,
                    fileName = metadata.displayName,
                    sizeBytes = metadata.sizeBytes,
                    status = LocalModelStatus.READY,
                    selectionValid = true
                )
            } catch (_: CancellationException) {
                _modelState.value = previous.copy(
                    isBusy = false,
                    isCancelling = false,
                    operation = null
                )
            } catch (error: LocalModelFileException) {
                clearModelSelection()
                _modelState.value = LocalModelUiState(
                    uri = uri,
                    fileName = "Selected file",
                    status = LocalModelStatus.ERROR,
                    selectionValid = false,
                    error = modelErrorMessage(error)
                )
            } catch (_: Throwable) {
                clearModelSelection()
                _modelState.value = LocalModelUiState(
                    uri = uri,
                    fileName = "Selected file",
                    status = LocalModelStatus.ERROR,
                    selectionValid = false,
                    error = LocalModelFileException.READ_MESSAGE
                )
            } finally {
                modelOperation = null
            }
        }
    }

    fun loadModel() {
        val selection = _modelState.value
        val uri = selection.uri
        if (uri == null || !selection.canLoad || !beginModelOperation("Loading model")) return

        launchModelOperation {
            try {
                modelManager.load(uri)
                currentCoroutineContext().ensureActive()
                _modelState.update {
                    it.copy(
                        status = LocalModelStatus.READY,
                        isLoaded = true,
                        isBusy = false,
                        isCancelling = false,
                        operation = null,
                        error = null,
                        diagnostic = modelManager.diagnostic
                    )
                }
            } catch (_: CancellationException) {
                withContext(NonCancellable) { modelManager.close() }
                _modelState.update {
                    it.copy(
                        status = if (selection.selectionValid) {
                            LocalModelStatus.READY
                        } else {
                            LocalModelStatus.NOT_SELECTED
                        },
                        isLoaded = false,
                        isBusy = false,
                        isCancelling = false,
                        operation = null,
                        error = null,
                        diagnostic = modelManager.diagnostic
                    )
                }
                _message.value = "Model load cancelled."
            } catch (error: Throwable) {
                withContext(NonCancellable) { modelManager.close() }
                clearModelSelection()
                _modelState.update {
                    it.copy(
                        status = LocalModelStatus.ERROR,
                        selectionValid = false,
                        isLoaded = false,
                        isBusy = false,
                        isCancelling = false,
                        operation = null,
                        error = modelErrorMessage(error),
                        diagnostic = modelManager.diagnostic
                    )
                }
            } finally {
                modelOperation = null
            }
        }
    }

    fun unloadModel() {
        val selection = _modelState.value
        if (!selection.canUnload || !beginModelOperation("Unloading model")) return

        launchModelOperation {
            try {
                modelManager.unload()
                _modelState.update {
                    it.copy(
                        status = LocalModelStatus.READY,
                        isLoaded = false,
                        isBusy = false,
                        isCancelling = false,
                        operation = null,
                        error = null
                    )
                }
            } catch (_: CancellationException) {
                // Unloading is deliberately not cancellable; finish the native cleanup.
                withContext(NonCancellable) { modelManager.close() }
                _modelState.update {
                    it.copy(
                        status = LocalModelStatus.READY,
                        isLoaded = false,
                        isBusy = false,
                        isCancelling = false,
                        operation = null,
                        error = null
                    )
                }
            } catch (_: Throwable) {
                _modelState.update {
                    it.copy(
                        status = LocalModelStatus.ERROR,
                        isBusy = false,
                        isCancelling = false,
                        operation = null,
                        error = "Could not unload the model cleanly. Try again."
                    )
                }
            } finally {
                modelOperation = null
            }
        }
    }

    fun removeModel() {
        val selection = _modelState.value
        if (!selection.canRemove) return
        modelManager.close()
        clearModelSelection()
        _modelState.value = LocalModelUiState()
        _fakeTestState.value = FakeTransactionTestState()
    }

    /** Requests cancellation of loading, CSV suggestion, or fake-transaction inference. */
    fun cancelModelOperation() {
        val state = _modelState.value
        if (!state.canCancel || state.operation == "Unloading model") return
        _modelState.update { it.copy(isCancelling = true, error = null) }
        modelOperation?.cancel()
        _message.value = "Cancellation requested. No review rows will be changed."
    }

    /** Drafts suggestions for included CSV rows; it never calls the save repository. */
    fun suggestCsvCategories() {
        val model = _modelState.value
        val review = _csvImport.value
        if (!model.isReady || review.isSuggesting || review.isSaving) return
        val rows = review.rows.filter { it.included }
        if (rows.isEmpty()) {
            _csvImport.update {
                it.copy(suggestionError = "Select at least one row to suggest categories.")
            }
            return
        }
        val categories = categoryChoices()
        if (categories.isEmpty()) {
            _csvImport.update {
                it.copy(suggestionError = "Add an existing category on Budgets first.")
            }
            return
        }
        if (!beginModelOperation("Suggesting categories")) return
        _csvImport.update {
            it.copy(isSuggesting = true, suggestionError = null, suggestionMessage = null)
        }

        launchModelOperation {
            try {
                val result = inferCategories(rows, categories)
                currentCoroutineContext().ensureActive()
                _csvImport.update { current ->
                    val applied = result.suggestions.size
                    val message = when {
                        applied == 0 -> null
                        result.failedCount == 0 ->
                            "Draft suggestions applied to $applied row(s). " +
                                "Review or override them before saving."
                        else ->
                            "Draft suggestions applied to $applied row(s); " +
                                "${result.failedCount} row(s) could not be suggested. " +
                                "Review or override them before saving."
                    }
                    current.copy(
                        rows = CategorySuggestionRules.applySuggestions(
                            current.rows,
                            result.suggestions
                        ),
                        isSuggesting = false,
                        suggestionError = if (applied == 0) {
                            "The model response was not usable for any row. No rows were changed."
                        } else {
                            null
                        },
                        suggestionMessage = message
                    )
                }
                finishInference()
            } catch (_: CancellationException) {
                _csvImport.update {
                    it.copy(
                        isSuggesting = false,
                        suggestionError = "Suggestion cancelled. No rows were changed.",
                        suggestionMessage = null
                    )
                }
                finishInference()
            } catch (_: CategorySuggestionException) {
                _csvImport.update {
                    it.copy(
                        isSuggesting = false,
                        suggestionError = "The model response was not usable. No rows were changed.",
                        suggestionMessage = null
                    )
                }
                finishInference()
            } catch (_: Throwable) {
                _csvImport.update {
                    it.copy(
                        isSuggesting = false,
                        suggestionError = "The on-device suggestion failed. No rows were changed.",
                        suggestionMessage = null
                    )
                }
                finishInference()
            } finally {
                modelOperation = null
            }
        }
    }

    /** Runs a display-only fake transaction through the same strict category protocol. */
    fun testFakeTransaction(description: String) {
        val model = _modelState.value
        val test = _fakeTestState.value
        if (!model.isReady || test.isRunning) return
        if (description.isBlank()) {
            _fakeTestState.update { it.copy(error = "Enter a fake transaction description.") }
            return
        }
        val categories = categoryChoices()
        if (categories.isEmpty()) {
            _fakeTestState.update { it.copy(error = "Add an existing category on Budgets first.") }
            return
        }
        val row = CsvReviewRow(
            rowNumber = 1,
            transaction = CsvTransaction(
                amountPaise = 100_000L,
                kind = TransactionKind.EXPENSE,
                description = description.trim(),
                occurredOn = LocalDate.now()
            )
        )
        if (!beginModelOperation("Testing fake transaction")) return
        _fakeTestState.update {
            it.copy(
                isRunning = true,
                suggestedCategory = null,
                elapsedMillis = null,
                error = null,
                rawReply = null
            )
        }

        launchModelOperation {
            val startedAt = System.nanoTime()
            try {
                val result = inferCategories(listOf(row), categories) { _, reply ->
                    _fakeTestState.update { it.copy(rawReply = reply) }
                }
                currentCoroutineContext().ensureActive()
                val suggestion = result.suggestions.singleOrNull()
                if (suggestion == null) {
                    _fakeTestState.update {
                        it.copy(
                            isRunning = false,
                            suggestedCategory = null,
                            elapsedMillis = null,
                            error = "The model did not return a usable existing category."
                        )
                    }
                } else {
                    val categoryName = categories.first { it.id == suggestion.categoryId }.name
                    val elapsedMillis = (System.nanoTime() - startedAt) / 1_000_000L
                    _fakeTestState.update {
                        it.copy(
                            isRunning = false,
                            suggestedCategory = categoryName,
                            elapsedMillis = elapsedMillis,
                            error = null
                        )
                    }
                }
                finishInference()
            } catch (_: CancellationException) {
                _fakeTestState.update {
                    it.copy(isRunning = false, error = "Test cancelled. Nothing was saved.")
                }
                finishInference()
            } catch (_: CategorySuggestionException) {
                _fakeTestState.update {
                    it.copy(
                        isRunning = false,
                        error = "The model did not return a usable existing category."
                    )
                }
                finishInference()
            } catch (_: Throwable) {
                _fakeTestState.update {
                    it.copy(isRunning = false, error = "The on-device test failed. Try again.")
                }
                finishInference()
            } finally {
                modelOperation = null
            }
        }
    }

    private fun modelErrorMessage(error: Throwable): String = when (error) {
        is LocalModelFileException -> when (error.kind) {
            LocalModelFileErrorKind.PERMISSION -> LocalModelFileException.PERMISSION_MESSAGE
            LocalModelFileErrorKind.READ -> error.message ?: LocalModelFileException.READ_MESSAGE
            LocalModelFileErrorKind.FORMAT -> error.message ?: LocalModelFileException.FORMAT_MESSAGE
            LocalModelFileErrorKind.LOAD -> LocalModelFileException.LOAD_MESSAGE
        }
        is SecurityException -> LocalModelFileException.PERMISSION_MESSAGE
        is IOException -> LocalModelFileException.READ_MESSAGE
        else -> LocalModelFileException.LOAD_MESSAGE
    }

    private fun saveModelSelection(metadata: LocalModelFileMetadata) {
        modelPreferences.edit()
            .putString(MODEL_URI_KEY, metadata.uri.toString())
            .putString(MODEL_NAME_KEY, metadata.displayName)
            .putLong(MODEL_SIZE_KEY, metadata.sizeBytes)
            .apply()
    }

    private fun clearModelSelection() {
        modelPreferences.edit().clear().apply()
    }

    private fun categoryChoices(): List<CategoryChoice> = uiState.value.categories.map {
        CategoryChoice(it.id, it.name)
    }

    private suspend fun inferCategories(
        rows: List<CsvReviewRow>,
        categories: List<CategoryChoice>,
        onReply: (rowNumber: Int, reply: String) -> Unit = { _, _ -> }
    ): CategorySuggestionResult = categoryInference.run(rows, categories, onReply)

    private fun beginModelOperation(operation: String): Boolean {
        if (_modelState.value.isBusy) return false
        _modelState.update {
            it.copy(
                status = LocalModelStatus.LOADING,
                isBusy = true,
                isCancelling = false,
                operation = operation,
                error = null
            )
        }
        return true
    }

    private fun finishInference() {
        _modelState.update {
            it.copy(
                status = LocalModelStatus.READY,
                isBusy = false,
                isCancelling = false,
                operation = null,
                error = null
            )
        }
    }

    private fun launchModelOperation(block: suspend () -> Unit) {
        val job = viewModelScope.launch(start = CoroutineStart.LAZY) { block() }
        modelOperation = job
        job.start()
    }

    override fun onCleared() {
        val operation = modelOperation
        if (operation == null || operation.isCompleted) {
            modelManager.close()
        } else {
            // The native wrapper cannot be forcibly stopped. Wait for its completion
            // before releasing the model, avoiding a use-after-free during teardown.
            operation.invokeOnCompletion { modelManager.close() }
        }
        super.onCleared()
    }

    fun clearMessage() {
        _message.value = null
    }

    private companion object {
        const val MODEL_URI_KEY = "uri"
        const val MODEL_NAME_KEY = "name"
        const val MODEL_SIZE_KEY = "size"
    }
}
