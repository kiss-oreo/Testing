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
import io.github.kissoreo.paiseledger.data.local.PdfStatementImporter
import io.github.kissoreo.paiseledger.data.local.KeywordRuleStore
import io.github.kissoreo.paiseledger.data.local.BudgetEntity
import io.github.kissoreo.paiseledger.data.local.CategoryEntity
import io.github.kissoreo.paiseledger.data.local.TransactionEntity
import io.github.kissoreo.paiseledger.domain.CategoryChoice
import io.github.kissoreo.paiseledger.domain.CategoryHistory
import io.github.kissoreo.paiseledger.domain.CategoryMatchReason
import io.github.kissoreo.paiseledger.domain.CategoryNameDraft
import io.github.kissoreo.paiseledger.domain.CategoryNameProposal
import io.github.kissoreo.paiseledger.domain.CategoryNameRules
import io.github.kissoreo.paiseledger.domain.CategoryNameSuggestionInference
import io.github.kissoreo.paiseledger.domain.CategoryRules
import io.github.kissoreo.paiseledger.domain.CategorySuggestionException
import io.github.kissoreo.paiseledger.domain.CategorySuggestionInference
import io.github.kissoreo.paiseledger.domain.CategorySuggestionOrigin
import io.github.kissoreo.paiseledger.domain.CategorySuggestionResult
import io.github.kissoreo.paiseledger.domain.CategorySuggestionRules
import io.github.kissoreo.paiseledger.domain.CsvCategoryRules
import io.github.kissoreo.paiseledger.domain.CsvDuplicates
import io.github.kissoreo.paiseledger.domain.CsvImportState
import io.github.kissoreo.paiseledger.domain.CsvParseException
import io.github.kissoreo.paiseledger.domain.CsvParser
import io.github.kissoreo.paiseledger.domain.CsvReviewEditException
import io.github.kissoreo.paiseledger.domain.CsvReviewRow
import io.github.kissoreo.paiseledger.domain.CsvReviewRules
import io.github.kissoreo.paiseledger.domain.CsvSuggestionSummary
import io.github.kissoreo.paiseledger.domain.CsvTransaction
import io.github.kissoreo.paiseledger.domain.INR
import io.github.kissoreo.paiseledger.domain.KeywordCategoryRule
import io.github.kissoreo.paiseledger.domain.KeywordCategoryRules
import io.github.kissoreo.paiseledger.domain.KeywordRuleException
import io.github.kissoreo.paiseledger.domain.PdfImportException
import io.github.kissoreo.paiseledger.domain.PdfParseException
import io.github.kissoreo.paiseledger.domain.ShopNameMatcher
import io.github.kissoreo.paiseledger.domain.TextMatcher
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
    private val keywordRuleStore = KeywordRuleStore(application)
    private val modelFileInspector = LocalModelFileInspector(application)
    private val modelManager = LocalModelManager(application)
    private val pdfStatementImporter = PdfStatementImporter(application)
    private val categoryInference = CategorySuggestionInference { prompt, grammar ->
        modelManager.completeCategory(prompt, grammar)
    }
    private val categoryNameInference = CategoryNameSuggestionInference { prompt ->
        modelManager.completeCategoryName(prompt)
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
    private val _keywordRules = MutableStateFlow(keywordRuleStore.load())
    private var modelOperation: Job? = null
    private var csvExistingTransactions: List<CsvTransaction> = emptyList()
    private var csvExistingReferences: Set<String> = emptySet()

    val message: StateFlow<String?> = _message.asStateFlow()
    val csvImportState: StateFlow<CsvImportState> = _csvImport.asStateFlow()
    val modelState: StateFlow<LocalModelUiState> = _modelState.asStateFlow()
    val fakeTestState: StateFlow<FakeTransactionTestState> = _fakeTestState.asStateFlow()
    val keywordRules: StateFlow<List<KeywordCategoryRule>> = _keywordRules.asStateFlow()

    val uiState: StateFlow<LedgerUiState> = combine(
        transactionDao.observeAll(),
        categoryDao.observeAll(),
        budgetDao.observeAll(),
        _searchQuery,
        _selectedMonth
    ) { transactions, categories, budgets, query, month ->
        val visible = if (query.isBlank()) {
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

    /** Saves validated editable rules offline and returns a safe validation error. */
    fun saveKeywordRules(text: String): String? {
        return try {
            val rules = KeywordCategoryRules.parse(text)
            if (!keywordRuleStore.save(rules)) {
                return "Could not save keyword rules. Please try again."
            }
            _keywordRules.value = rules
            null
        } catch (error: KeywordRuleException) {
            error.message ?: "Check the keyword rules."
        }
    }

    fun restoreKeywordRules() {
        val rules = KeywordCategoryRules.defaults
        if (keywordRuleStore.save(rules)) _keywordRules.value = rules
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
                // Saving an explicit transaction edit is a manual category choice,
                // even when the original row came from an automatic fill.
                transactionDao.update(transaction.copy(categoryConfirmed = true))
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
        if (_csvImport.value.isApplyingCategoryNames) return
        viewModelScope.launch {
            _csvImport.value = CsvImportState(isLoading = true)
            try {
                val parsed = withContext(Dispatchers.IO) { CsvParser.parse(content) }
                val (existing, existingReferences) = readExistingCsvTransactions()
                csvExistingTransactions = existing
                csvExistingReferences = existingReferences
                _csvImport.value = CsvImportState(
                    rows = CsvDuplicates.mark(parsed, existing, existingReferences),
                    rowsFound = parsed.size,
                    rowsRead = parsed.count { !it.unreadable },
                    rowsUnreadable = parsed.count { it.unreadable }
                )
                // Best-match drafts are prepared immediately after a successful
                // review load; saving still requires the explicit review action.
                suggestCsvCategories(automatic = true)
            } catch (error: CsvParseException) {
                _csvImport.value = CsvImportState(error = error.message ?: "Could not parse CSV.")
            } catch (_: Exception) {
                _csvImport.value = CsvImportState(
                    error = "Could not read the CSV. Check the file and try again."
                )
            }
        }
    }

    /**
     * Loads a PDF without retaining its bytes or password in review state. The
     * CharArray is wiped in finally; the temporary String is also dropped.
     */
    fun loadPdf(bytes: ByteArray, password: CharArray? = null) {
        if (_csvImport.value.isApplyingCategoryNames) {
            password?.fill('\u0000')
            bytes.fill(0.toByte())
            return
        }
        viewModelScope.launch {
            _csvImport.value = CsvImportState(isLoading = true)
            var temporaryPassword: String? = null
            try {
                temporaryPassword = password?.concatToString()
                val parsed = withContext(Dispatchers.IO) {
                    pdfStatementImporter.parse(bytes, temporaryPassword)
                }
                val (existing, existingReferences) = readExistingCsvTransactions()
                csvExistingTransactions = existing
                csvExistingReferences = existingReferences
                val rows = parsed.reviewRows()
                _csvImport.value = CsvImportState(
                    rows = CsvDuplicates.mark(rows, existing, existingReferences),
                    rowsFound = parsed.rowsFound,
                    rowsRead = parsed.rowsRead,
                    rowsUnreadable = parsed.rowsUnreadable,
                    balanceCheckMessage = parsed.reconciliation?.displayText()
                        ?: "Balance check: not available for this statement.",
                    suggestionMessage = buildString {
                        append("Rows found across all pages: ${parsed.rowsFound}; read: ${parsed.rowsRead}; unreadable: ${parsed.rowsUnreadable}. ")
                        append("Review ${rows.size} PDF row(s). Nothing is saved until you confirm.")
                        if (parsed.unreadableRows.isNotEmpty()) {
                            append(" Unreadable rows remain excluded until reviewed.")
                        }
                        parsed.reconciliation?.let { append(" ${it.displayText()}") }
                        if (parsed.balanceWarnings.isNotEmpty()) {
                            append(" Running-balance warnings need review.")
                        }
                        if (parsed.duplicateWarnings.isNotEmpty()) {
                            append(" Possible duplicate UTR(s) are flagged.")
                        }
                    }
                )
                suggestCsvCategories(automatic = true)
            } catch (error: CancellationException) {
                throw error
            } catch (error: PdfImportException) {
                _csvImport.value = CsvImportState(error = error.message ?: "Could not read the PDF.")
            } catch (error: PdfParseException) {
                _csvImport.value = CsvImportState(error = error.message ?: "Could not parse the PDF.")
            } catch (_: Exception) {
                _csvImport.value = CsvImportState(
                    error = "Could not read the PDF. Check the file and try again."
                )
            } finally {
                temporaryPassword = null
                password?.fill('\u0000')
                bytes.fill(0.toByte())
            }
        }
    }

    private suspend fun readExistingCsvTransactions(): Pair<List<CsvTransaction>, Set<String>> {
        val entities = transactionDao.observeAll().first()
        val transactions = entities.map { transaction ->
            CsvTransaction(
                amountPaise = transaction.amountPaise,
                currency = transaction.currency,
                kind = transaction.kind,
                description = transaction.description,
                occurredOn = transaction.occurredOn
            )
        }
        val references = entities.flatMap { transaction ->
            listOfNotNull(
                CsvDuplicates.extractUtr(transaction.description),
                CsvDuplicates.extractUtr(transaction.note)
            )
        }.mapNotNull { CsvDuplicates.normalizeUtr(it) }.toSet()
        return transactions to references
    }

    fun setCsvImportError(error: String) {
        if (_csvImport.value.isApplyingCategoryNames) return
        _csvImport.value = CsvImportState(error = error)
    }

    fun setCsvRowIncluded(rowNumber: Int, included: Boolean) {
        if (_csvImport.value.isApplyingCategoryNames) return
        _csvImport.value = _csvImport.value.copy(
            rows = _csvImport.value.rows.map { row ->
                if (row.rowNumber == rowNumber) row.copy(included = included) else row
            },
            sameShopCategoryDraft = null,
            acceptAllDraft = null,
            error = null,
            categoryNameDraft = null,
            categoryNameError = null,
            categoryNameMessage = null
        )
    }

    fun setCsvRowCategory(rowNumber: Int, categoryId: Long?) {
        if (_csvImport.value.isApplyingCategoryNames) return
        val current = _csvImport.value
        val rows = CsvCategoryRules.assign(current.rows, rowNumber, categoryId)
        val sameShopDraft = CsvCategoryRules.sameShopCategoryOffer(
            rows,
            rowNumber,
            categoryId
        )
        _csvImport.value = current.copy(
            rows = rows,
            sameShopCategoryDraft = sameShopDraft,
            acceptAllDraft = null,
            error = null,
            categoryNameDraft = null,
            categoryNameError = null,
            categoryNameMessage = null
        )
    }

    /** Applies a category only after the user confirms the same-shop offer. */
    fun applyCsvCategoryToSameShop() {
        val current = _csvImport.value
        val draft = current.sameShopCategoryDraft ?: return
        _csvImport.value = current.copy(
            rows = CsvCategoryRules.applyToSameShop(current.rows, draft),
            sameShopCategoryDraft = null,
            acceptAllDraft = null,
            suggestionMessage = "Applied the category to ${draft.rowNumbers.size} other same-shop row(s). Review and save explicitly.",
            error = null
        )
    }

    fun cancelCsvSameShopCategory() {
        _csvImport.value = _csvImport.value.copy(sameShopCategoryDraft = null)
    }

    /** Accepts one similar/AI proposal; saving still requires the explicit Save button. */
    fun acceptCsvAiSuggestion(rowNumber: Int) {
        if (_csvImport.value.isApplyingCategoryNames) return
        val current = _csvImport.value
        val row = current.rows.firstOrNull { it.rowNumber == rowNumber } ?: return
        val proposal = row.aiProposal ?: return
        val categoryId = proposal.categoryId
        val reason = row.matchReason ?: CategoryMatchReason.AI_CHECK
        if (categoryChoices().none { it.id == categoryId }) {
            _csvImport.value = current.copy(
                error = "That ${reason.label} category no longer exists. Choose another category."
            )
            return
        }
        _csvImport.value = current.copy(
            rows = CsvCategoryRules.acceptAiProposal(current.rows, rowNumber),
            sameShopCategoryDraft = null,
            acceptAllDraft = null,
            error = null,
            suggestionError = null,
            suggestionMessage = "${reason.label} accepted for row $rowNumber. Review and save explicitly.",
            categoryNameDraft = null,
            categoryNameError = null,
            categoryNameMessage = null
        )
    }

    /** Opens an explicit confirmation list for every pending similar/AI guess. */
    fun prepareCsvAcceptAll() {
        val current = _csvImport.value
        val draft = CsvCategoryRules.acceptAllOffer(current.rows) ?: return
        _csvImport.value = current.copy(
            acceptAllDraft = draft,
            sameShopCategoryDraft = null,
            error = null
        )
    }

    fun confirmCsvAcceptAll() {
        val current = _csvImport.value
        val draft = current.acceptAllDraft ?: return
        val validIds = categoryChoices().map { it.id }.toSet()
        if (draft.proposals.any { it.categoryId !in validIds }) {
            _csvImport.value = current.copy(
                error = "A proposed category no longer exists. Review the rows again."
            )
            return
        }
        val rowNumbers = draft.proposals.map { it.rowNumber }.toSet()
        _csvImport.value = current.copy(
            rows = CsvCategoryRules.acceptProposals(current.rows, rowNumbers),
            acceptAllDraft = null,
            sameShopCategoryDraft = null,
            error = null,
            suggestionError = null,
            suggestionMessage = "Accepted ${rowNumbers.size} proposed category(s). Review and save explicitly."
        )
    }

    fun cancelCsvAcceptAll() {
        _csvImport.value = _csvImport.value.copy(acceptAllDraft = null)
    }

    /** Applies a reviewed edit in memory and returns a safe validation message, if any. */
    fun updateCsvRow(
        rowNumber: Int,
        amountText: String,
        kind: TransactionKind,
        dateText: String,
        description: String,
        categoryId: Long?,
        included: Boolean
    ): String? {
        if (_csvImport.value.isApplyingCategoryNames) {
            return "Category name confirmation is in progress."
        }
        val current = _csvImport.value
        val row = current.rows.firstOrNull { it.rowNumber == rowNumber }
            ?: return "This review row is no longer available."
        return try {
            val edited = CsvReviewRules.update(
                row = row,
                amountText = amountText,
                kind = kind,
                dateText = dateText,
                description = description
            ).copy(
                categoryId = categoryId,
                included = included,
                // Editing invalidates an unconfirmed result; the new category is
                // an explicit manual choice and may be learned on save.
                aiProposal = null,
                aiCheck = false,
                matchReason = null,
                learnCategory = categoryId != null
            )
            val rows = current.rows.map { if (it.rowNumber == rowNumber) edited else it }
            val rechecked = CsvDuplicates.recheck(
                rows,
                csvExistingTransactions,
                csvExistingReferences
            )
            val sameShopDraft = CsvCategoryRules.sameShopCategoryOffer(
                rechecked,
                rowNumber,
                categoryId
            )
            _csvImport.value = current.copy(
                rows = rechecked,
                sameShopCategoryDraft = sameShopDraft,
                acceptAllDraft = null,
                error = null,
                suggestionError = null,
                suggestionMessage = null,
                categoryNameDraft = null,
                categoryNameError = null,
                categoryNameMessage = null
            )
            null
        } catch (error: CsvReviewEditException) {
            error.message ?: "Check this review row and try again."
        }
    }

    fun applyCsvCategoryToSelected(categoryId: Long) {
        if (_csvImport.value.isApplyingCategoryNames) return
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
            sameShopCategoryDraft = null,
            acceptAllDraft = null,
            error = null,
            categoryNameDraft = null,
            categoryNameError = null,
            categoryNameMessage = null
        )
    }

    fun addCategoryFromImport(name: String) {
        if (_csvImport.value.categoryNameDraft != null ||
            _csvImport.value.isApplyingCategoryNames
        ) {
            return
        }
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
        if (_csvImport.value.isApplyingCategoryNames) return
        val current = _csvImport.value
        _csvImport.value = current.copy(
            rows = CsvDuplicates.recheck(
                current.rows.filterNot { it.rowNumber == rowNumber },
                csvExistingTransactions,
                csvExistingReferences
            ),
            sameShopCategoryDraft = null,
            acceptAllDraft = null,
            error = null,
            categoryNameDraft = null,
            categoryNameError = null,
            categoryNameMessage = null
        )
    }

    fun clearCsvImport() {
        if (_csvImport.value.isApplyingCategoryNames) return
        csvExistingTransactions = emptyList()
        csvExistingReferences = emptySet()
        _csvImport.value = CsvImportState()
    }

    fun saveCsvImport() {
        if (_csvImport.value.categoryNameDraft != null ||
            _csvImport.value.acceptAllDraft != null ||
            _csvImport.value.sameShopCategoryDraft != null ||
            _csvImport.value.isApplyingCategoryNames
        ) {
            return
        }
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
                    csvExistingTransactions = emptyList()
                    csvExistingReferences = emptySet()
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
                error = null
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
                        error = null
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
                        error = null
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
                        error = modelErrorMessage(error)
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
    fun suggestCsvCategories(automatic: Boolean = false) {
        val model = _modelState.value
        val review = _csvImport.value
        if (review.isSuggesting || review.isSaving || review.isApplyingCategoryNames ||
            review.categoryNameDraft != null || review.acceptAllDraft != null ||
            review.sameShopCategoryDraft != null || model.isBusy
        ) {
            return
        }
        val modelAvailable = model.isReady
        val rows = review.rows.filter { it.included && !it.unreadable }
        if (rows.isEmpty()) {
            if (!automatic) {
                _csvImport.update {
                    it.copy(suggestionError = "Select at least one row to suggest categories.")
                }
            }
            return
        }
        if (modelAvailable && !beginModelOperation("Suggesting categories")) return
        _csvImport.update {
            it.copy(
                isSuggesting = true,
                suggestionError = null,
                suggestionMessage = if (automatic) review.suggestionMessage else null,
                acceptAllDraft = null,
                categoryNameDraft = null,
                categoryNameError = null,
                categoryNameMessage = null
            )
        }

        launchModelOperation {
            try {
                val currentCategoryEntities = categoryDao.getAll()
                val currentCategories = currentCategoryEntities.map {
                    CategoryChoice(it.id, it.name)
                }
                val categoryNames = currentCategoryEntities.associate { it.id to it.name }
                val reviewHistory = CsvCategoryRules.confirmedHistory(review.rows).map {
                    it.copy(categoryName = categoryNames[it.categoryId] ?: it.categoryName)
                }
                // A new review correction supersedes an older saved correction for
                // the same shop instead of producing conflicting history.
                val reviewShopKeys = reviewHistory.mapNotNull {
                    ShopNameMatcher.key(it.description)
                }.toSet()
                val savedHistory = transactionDao.observeAll().first().filter {
                    it.categoryConfirmed
                }.map {
                    CategoryHistory(
                        description = it.description,
                        categoryId = it.categoryId,
                        categoryName = categoryNames[it.categoryId]
                    )
                } + csvImportRepository.correctionHistory().filter {
                    ShopNameMatcher.key(it.description) !in reviewShopKeys
                }
                val result = inferCategories(
                    rows,
                    currentCategories,
                    savedHistory + reviewHistory,
                    modelAvailable = modelAvailable && currentCategories.isNotEmpty()
                )
                currentCoroutineContext().ensureActive()
                val missingDraft = missingCategoryDraft(result, currentCategories)
                val initialMessage = review.suggestionMessage
                _csvImport.update { current ->
                    val updatedRows = CategorySuggestionRules.applySuggestions(
                        current.rows,
                        result.suggestions
                    )
                    val summary = CsvSuggestionSummary.from(updatedRows, result)
                    current.copy(
                        rows = updatedRows,
                        sameShopCategoryDraft = null,
                        acceptAllDraft = null,
                        isSuggesting = false,
                        categoryNameDraft = missingDraft,
                        categoryNameError = null,
                        categoryNameMessage = null,
                        suggestionError = if (summary.noConfidentCategory) {
                            "No confident category. Rows are marked Unsure; review them or try again with a loaded model."
                        } else {
                            null
                        },
                        suggestionMessage = if (automatic && !initialMessage.isNullOrBlank()) {
                            "$initialMessage ${summary.message}"
                        } else {
                            summary.message
                        }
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

    /** Groups deterministic missing-name evidence into the existing review draft. */
    private fun missingCategoryDraft(
        result: CategorySuggestionResult,
        categories: List<CategoryChoice>
    ): CategoryNameDraft? {
        val missing = result.suggestions.filter { it.requestedCategoryName != null }
        if (missing.isEmpty()) return null
        val proposals = mutableListOf<CategoryNameProposal>()
        val sources = mutableMapOf<Int, CategorySuggestionOrigin>()
        for (suggestion in missing) {
            val rawName = suggestion.requestedCategoryName ?: continue
            val name = CategoryNameRules.canonicalName(rawName, categories) ?: return null
            val matches = proposals.filter { CategoryNameRules.equivalent(it.name, name) }
            if (matches.size > 1) return null
            val existing = matches.singleOrNull()
            if (existing != null) {
                val index = proposals.indexOf(existing)
                proposals[index] = existing.copy(
                    name = name,
                    rowNumbers = existing.rowNumbers + suggestion.rowNumber
                )
            } else {
                proposals += CategoryNameProposal(
                    id = "missing-${proposals.size + 1}",
                    name = name,
                    rowNumbers = setOf(suggestion.rowNumber)
                )
            }
            sources[suggestion.rowNumber] = CategorySuggestionOrigin.RULE
        }
        return CategoryNameDraft(proposals.toList(), sources.toMap())
    }

    /** Builds a reviewable name draft; it does not apply suggestions to review rows. */
    fun suggestCategoryNames() {
        val model = _modelState.value
        val review = _csvImport.value
        if (review.isSuggesting || review.isSaving || review.isApplyingCategoryNames ||
            review.categoryNameDraft != null || model.isBusy
        ) {
            return
        }
        val rows = review.rows.filter {
            it.included && !it.unreadable && it.categoryId == null &&
                !it.isPendingProposal && !it.aiCheck
        }
        if (rows.isEmpty()) {
            _csvImport.update {
                it.copy(
                    categoryNameDraft = null,
                    categoryNameError = null,
                    categoryNameMessage = "No rows need category names; existing choices were preserved."
                )
            }
            return
        }
        val modelAvailable = model.isReady
        if (modelAvailable && !beginModelOperation("Suggesting category names")) return
        _csvImport.update {
            it.copy(
                isSuggesting = true,
                categoryNameDraft = null,
                categoryNameError = null,
                categoryNameMessage = null,
                suggestionError = null,
                suggestionMessage = null
            )
        }

        launchModelOperation {
            try {
                val currentCategories = categoryDao.observeAll().first().map {
                    CategoryChoice(it.id, it.name)
                }
                val categoryNames = currentCategories.associate { it.id to it.name }
                val savedHistory = transactionDao.observeAll().first().filter {
                    it.categoryConfirmed
                }.map {
                    CategoryHistory(it.description, it.categoryId, categoryNames[it.categoryId])
                } + csvImportRepository.correctionHistory()
                val reviewHistory = CsvCategoryRules.confirmedHistory(review.rows).map {
                    it.copy(categoryName = categoryNames[it.categoryId] ?: it.categoryName)
                }
                val result = categoryNameInference.run(
                    rows = rows,
                    categories = currentCategories,
                    history = savedHistory + reviewHistory,
                    modelAvailable = modelAvailable,
                    keywordRules = _keywordRules.value
                )
                currentCoroutineContext().ensureActive()
                _csvImport.update { current ->
                    if (current.rows != review.rows) {
                        current.copy(
                            isSuggesting = false,
                            categoryNameError = "The review changed; suggest names again. No categories were created."
                        )
                    } else {
                        val failed = result.failedCount
                        current.copy(
                            isSuggesting = false,
                            categoryNameDraft = result.draft,
                            categoryNameError = null,
                            categoryNameMessage = buildString {
                                append(
                                    "Review ${result.draft.proposals.size} proposed name(s) covering " +
                                        "${result.proposedRowCount} row(s). Nothing is created until you confirm."
                                )
                                if (failed > 0) {
                                    append(" $failed AI response(s) were unusable; those rows remain Unsure/AI - check.")
                                }
                            }
                        )
                    }
                }
                finishInference()
            } catch (_: CancellationException) {
                _csvImport.update {
                    it.copy(
                        isSuggesting = false,
                        categoryNameDraft = null,
                        categoryNameError = "Suggestion cancelled. No categories or rows were changed.",
                        categoryNameMessage = null
                    )
                }
                finishInference()
            } catch (_: Throwable) {
                _csvImport.update {
                    it.copy(
                        isSuggesting = false,
                        categoryNameDraft = null,
                        categoryNameError = "The on-device name suggestion failed. No categories or rows were changed.",
                        categoryNameMessage = null
                    )
                }
                finishInference()
            } finally {
                modelOperation = null
            }
        }
    }

    fun updateCategoryName(proposalId: String, newName: String) {
        if (_csvImport.value.isApplyingCategoryNames) return
        _csvImport.update { current ->
            val draft = current.categoryNameDraft ?: return@update current
            current.copy(
                categoryNameDraft = draft.update(proposalId, newName),
                categoryNameError = null,
                categoryNameMessage = null
            )
        }
    }

    fun toggleCategoryName(proposalId: String) {
        if (_csvImport.value.isApplyingCategoryNames) return
        _csvImport.update { current ->
            val draft = current.categoryNameDraft ?: return@update current
            current.copy(
                categoryNameDraft = draft.toggle(proposalId),
                categoryNameError = null,
                categoryNameMessage = null
            )
        }
    }

    fun mergeCategoryNames(fromId: String, intoId: String) {
        if (_csvImport.value.isApplyingCategoryNames) return
        _csvImport.update { current ->
            val draft = current.categoryNameDraft ?: return@update current
            current.copy(
                categoryNameDraft = draft.merge(fromId, intoId),
                categoryNameError = null,
                categoryNameMessage = null
            )
        }
    }

    fun removeCategoryName(proposalId: String) {
        if (_csvImport.value.isApplyingCategoryNames) return
        _csvImport.update { current ->
            val draft = current.categoryNameDraft ?: return@update current
            current.copy(
                categoryNameDraft = draft.remove(proposalId),
                categoryNameError = null,
                categoryNameMessage = null
            )
        }
    }

    /** Cancelling a draft or an inference request has no database or row-save effect. */
    fun cancelCategoryNameSuggestions() {
        if (_csvImport.value.isApplyingCategoryNames) return
        if (_modelState.value.operation == "Suggesting category names") {
            modelOperation?.cancel()
        }
        _csvImport.update { it.cancelCategoryNameDraft() }
    }

    /** The only action that creates reviewed names; CSV rows still require Save. */
    fun confirmCategoryNames() {
        val current = _csvImport.value
        val draft = current.categoryNameDraft ?: return
        if (current.isApplyingCategoryNames || current.isSuggesting || current.isSaving ||
            draft.rowCount == 0
        ) {
            return
        }
        _csvImport.update {
            it.copy(isApplyingCategoryNames = true, categoryNameError = null)
        }
        viewModelScope.launch {
            try {
                val result = csvImportRepository.applyCategoryNames(current.rows, draft)
                if (result.error != null) {
                    _csvImport.update {
                        it.copy(
                            isApplyingCategoryNames = false,
                            categoryNameError = result.error
                        )
                    }
                } else {
                    val message = buildString {
                        append("Reviewed names cover ${result.matchedRowCount} row(s).")
                        if (result.createdCategoryCount > 0) {
                            append(" Created ${result.createdCategoryCount} category name(s); existing matches were reused.")
                        } else {
                            append(" Existing categories were reused; no duplicate names were created.")
                        }
                        if (result.aiCheckRowCount > 0) {
                            append(" ${result.aiCheckRowCount} proposed row(s) still need Accept or edit.")
                        }
                        if (result.unsureRowCount > 0) {
                            append(" ${result.unsureRowCount} row(s) remain Unsure.")
                        }
                        append(" Review and save explicitly.")
                    }
                    _csvImport.update {
                        it.copy(
                            rows = result.rows,
                            sameShopCategoryDraft = null,
                            acceptAllDraft = null,
                            categoryNameDraft = null,
                            isApplyingCategoryNames = false,
                            categoryNameError = null,
                            categoryNameMessage = message,
                            suggestionMessage = null
                        )
                    }
                }
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                _csvImport.update {
                    it.copy(
                        isApplyingCategoryNames = false,
                        categoryNameError = "Could not confirm the names. No CSV rows were saved."
                    )
                }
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
                error = null
            )
        }

        launchModelOperation {
            try {
                val currentCategories = categoryDao.observeAll().first().map {
                    CategoryChoice(it.id, it.name)
                }
                if (currentCategories.isEmpty()) {
                    throw CategorySuggestionException("No categories are available")
                }
                val categoryNames = currentCategories.associate { it.id to it.name }
                val history = transactionDao.observeAll().first().filter {
                    it.categoryConfirmed
                }.map {
                    CategoryHistory(it.description, it.categoryId, categoryNames[it.categoryId])
                } + csvImportRepository.correctionHistory()
                val result = inferCategories(listOf(row), currentCategories, history)
                currentCoroutineContext().ensureActive()
                val suggestion = result.suggestions.singleOrNull()
                if (suggestion == null) {
                    _fakeTestState.update {
                        it.copy(
                            isRunning = false,
                            suggestedCategory = null,
                            error = "The model did not return a usable existing category or Unsure."
                        )
                    }
                } else {
                    val baseName = if (suggestion.unsure) {
                        "Unsure"
                    } else {
                        currentCategories.first { it.id == suggestion.categoryId }.name
                    }
                    val categoryName = if (suggestion.origin == CategorySuggestionOrigin.AI) {
                        "AI - check: $baseName"
                    } else {
                        baseName
                    }
                    _fakeTestState.update {
                        it.copy(
                            isRunning = false,
                            suggestedCategory = categoryName,
                            error = if (suggestion.unsure && result.failedCount > 0) {
                                "No confident category; marked Unsure for review."
                            } else {
                                null
                            }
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
        history: List<CategoryHistory> = emptyList(),
        modelAvailable: Boolean = true,
        keywordRules: List<KeywordCategoryRule> = _keywordRules.value
    ): CategorySuggestionResult = categoryInference.run(
        rows,
        categories,
        history,
        modelAvailable,
        keywordRules
    )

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
        // Local-only suggestions do not own a model operation.
        if (!_modelState.value.isBusy) return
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
