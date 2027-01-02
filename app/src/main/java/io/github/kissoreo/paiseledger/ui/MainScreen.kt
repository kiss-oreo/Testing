package io.github.kissoreo.paiseledger.ui

import android.app.DatePickerDialog
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountBalanceWallet
import androidx.compose.material.icons.filled.Category
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.List
import androidx.compose.material.icons.filled.Psychology
import androidx.compose.material.icons.filled.UploadFile
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.kissoreo.paiseledger.data.local.BudgetEntity
import io.github.kissoreo.paiseledger.data.local.CategoryEntity
import io.github.kissoreo.paiseledger.data.local.TransactionEntity
import io.github.kissoreo.paiseledger.domain.CsvImportState
import io.github.kissoreo.paiseledger.domain.InrMoney
import io.github.kissoreo.paiseledger.domain.KeywordCategoryRule
import io.github.kissoreo.paiseledger.domain.LedgerDates
import io.github.kissoreo.paiseledger.domain.TransactionKind
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.util.Locale

@Composable
fun MainScreen(
    viewModel: MainViewModel,
    state: LedgerUiState,
    csvState: CsvImportState,
    modelState: LocalModelUiState,
    fakeTestState: FakeTransactionTestState,
    keywordRules: List<KeywordCategoryRule>,
    message: String?,
    onPickCsv: () -> Unit,
    onPickPdf: () -> Unit,
    onPickModel: () -> Unit
) {
    var tabIndex by remember { mutableStateOf(0) }
    var showTransactionEditor by remember { mutableStateOf(false) }
    var editingTransaction by remember { mutableStateOf<TransactionEntity?>(null) }
    var pendingTransactionDelete by remember { mutableStateOf<TransactionEntity?>(null) }
    var pendingCategoryDelete by remember { mutableStateOf<CategoryEntity?>(null) }
    var showCategoryManager by remember { mutableStateOf(false) }
    val snackbarHostState = remember { SnackbarHostState() }

    fun openAddTransaction() {
        editingTransaction = null
        showTransactionEditor = true
    }

    fun openEditTransaction(transaction: TransactionEntity) {
        editingTransaction = transaction
        showTransactionEditor = true
    }

    LaunchedEffect(message) {
        if (!message.isNullOrBlank()) {
            snackbarHostState.showSnackbar(message)
            viewModel.clearMessage()
        }
    }

    val tabs = listOf(
        "Dashboard" to Icons.Filled.Home,
        "Txns" to Icons.Filled.List,
        "Budgets" to Icons.Filled.AccountBalanceWallet,
        "AI" to Icons.Filled.Psychology,
        "Import" to Icons.Filled.UploadFile
    )

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        bottomBar = {
            NavigationBar {
                tabs.forEachIndexed { index, tab ->
                    NavigationBarItem(
                        selected = tabIndex == index,
                        onClick = { tabIndex = index },
                        icon = {
                            androidx.compose.material3.Icon(
                                imageVector = tab.second,
                                contentDescription = null,
                                modifier = Modifier.size(24.dp)
                            )
                        },
                        label = {
                            Text(
                                tab.first,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    )
                }
            }
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .padding(innerPadding)
                .fillMaxSize()
        ) {
            when (tabIndex) {
                0 -> DashboardScreen(
                    state = state,
                    onAdd = ::openAddTransaction,
                    onPreviousMonth = { viewModel.selectMonth(state.selectedMonth.minusMonths(1)) },
                    onNextMonth = { viewModel.selectMonth(state.selectedMonth.plusMonths(1)) }
                )
                1 -> TransactionsScreen(
                    state = state,
                    onSearch = viewModel::setSearchQuery,
                    onAdd = ::openAddTransaction,
                    onEdit = ::openEditTransaction,
                    onDelete = { pendingTransactionDelete = it }
                )
                2 -> {
                    if (showCategoryManager) {
                        CategoriesScreen(
                            state = state,
                            onBack = { showCategoryManager = false },
                            onAddCategory = viewModel::addCategory,
                            onRenameCategory = viewModel::renameCategory,
                            onDeleteCategory = { pendingCategoryDelete = it }
                        )
                    } else {
                        BudgetsScreen(
                            state = state,
                            onPreviousMonth = { viewModel.selectMonth(state.selectedMonth.minusMonths(1)) },
                            onNextMonth = { viewModel.selectMonth(state.selectedMonth.plusMonths(1)) },
                            onSaveBudget = viewModel::saveBudget,
                            onDeleteBudget = viewModel::deleteBudget,
                            onManageCategories = { showCategoryManager = true }
                        )
                    }
                }
                3 -> AiScreen(
                    model = modelState,
                    fakeTest = fakeTestState,
                    categories = state.categories,
                    keywordRules = keywordRules,
                    onSaveKeywordRules = viewModel::saveKeywordRules,
                    onRestoreKeywordRules = viewModel::restoreKeywordRules,
                    onPickModel = onPickModel,
                    onRemoveModel = viewModel::removeModel,
                    onLoadModel = viewModel::loadModel,
                    onUnloadModel = viewModel::unloadModel,
                    onCancel = viewModel::cancelModelOperation,
                    onTestFake = viewModel::testFakeTransaction
                )
                4 -> CsvImportScreen(
                    state = csvState,
                    categories = state.categories,
                    modelReady = modelState.isReady,
                    onPickFile = onPickCsv,
                    onPickPdf = onPickPdf,
                    onSuggestCategories = viewModel::suggestCsvCategories,
                    onSuggestCategoryNames = viewModel::suggestCategoryNames,
                    onUpdateCategoryName = viewModel::updateCategoryName,
                    onToggleCategoryName = viewModel::toggleCategoryName,
                    onMergeCategoryNames = viewModel::mergeCategoryNames,
                    onRemoveCategoryName = viewModel::removeCategoryName,
                    onConfirmCategoryNames = viewModel::confirmCategoryNames,
                    onCancelCategoryNames = viewModel::cancelCategoryNameSuggestions,
                    onToggle = viewModel::setCsvRowIncluded,
                    onEdit = viewModel::updateCsvRow,
                    onRemove = viewModel::removeCsvRow,
                    onCategorySelected = viewModel::setCsvRowCategory,
                    onAcceptAi = viewModel::acceptCsvAiSuggestion,
                    onAcceptAll = viewModel::prepareCsvAcceptAll,
                    onConfirmAcceptAll = viewModel::confirmCsvAcceptAll,
                    onCancelAcceptAll = viewModel::cancelCsvAcceptAll,
                    onApplyCategoryToSelected = viewModel::applyCsvCategoryToSelected,
                    onApplyCategoryToSameShop = viewModel::applyCsvCategoryToSameShop,
                    onCancelSameShopCategory = viewModel::cancelCsvSameShopCategory,
                    onAddCategory = viewModel::addCategoryFromImport,
                    onSave = viewModel::saveCsvImport,
                    onClear = viewModel::clearCsvImport
                )
            }
        }
    }

    if (showTransactionEditor) {
        TransactionEditorDialog(
            transaction = editingTransaction,
            categories = state.categories,
            onDismiss = {
                showTransactionEditor = false
                editingTransaction = null
            },
            onSave = { amountPaise, kind, categoryId, description, occurredOn, note ->
                val existing = editingTransaction
                if (existing == null) {
                    viewModel.addTransaction(
                        amountPaise = amountPaise,
                        kind = kind,
                        categoryId = categoryId,
                        description = description,
                        occurredOn = occurredOn,
                        note = note
                    )
                } else {
                    viewModel.updateTransaction(
                        existing.copy(
                            amountPaise = amountPaise,
                            kind = kind,
                            categoryId = categoryId,
                            description = description,
                            occurredOn = occurredOn,
                            note = note
                        )
                    )
                }
                showTransactionEditor = false
                editingTransaction = null
            }
        )
    }

    pendingTransactionDelete?.let { transaction ->
        ConfirmDeleteDialog(
            title = "Delete transaction?",
            message = "Delete this transaction? This cannot be undone.",
            onDismiss = { pendingTransactionDelete = null },
            onConfirm = {
                viewModel.deleteTransaction(transaction)
                pendingTransactionDelete = null
            }
        )
    }

    pendingCategoryDelete?.let { category ->
        ConfirmDeleteDialog(
            title = "Delete category?",
            message = "Delete this category? It must have no transactions or budgets.",
            onDismiss = { pendingCategoryDelete = null },
            onConfirm = {
                viewModel.deleteCategory(category)
                pendingCategoryDelete = null
            }
        )
    }
}

@Composable
private fun DashboardScreen(
    state: LedgerUiState,
    onAdd: () -> Unit,
    onPreviousMonth: () -> Unit,
    onNextMonth: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text("Dashboard", style = MaterialTheme.typography.headlineMedium)
        MonthSelector(state.selectedMonth, onPreviousMonth, onNextMonth)
        SummaryCard("Income", InrMoney.format(state.incomePaise))
        SummaryCard("Expenses", InrMoney.format(state.expensePaise))
        SummaryCard("Balance", InrMoney.format(state.balancePaise))
        Button(onClick = onAdd, modifier = Modifier.fillMaxWidth()) {
            Text("Add transaction")
        }
        Text("Recent this month", style = MaterialTheme.typography.titleLarge)
        if (state.monthTransactions.isEmpty()) {
            Text("No transactions in this month yet.")
        } else {
            state.monthTransactions.take(5).forEach { transaction ->
                TransactionCard(
                    transaction = transaction,
                    categoryName = state.categoryName(transaction.categoryId)
                )
            }
        }
        Text("Monthly budgets", style = MaterialTheme.typography.titleLarge)
        if (state.budgetsForMonth.isEmpty()) {
            Text("No budgets for this month.")
        } else {
            state.budgetsForMonth.forEach { budget ->
                val spent = state.monthTransactions
                    .filter { it.categoryId == budget.categoryId && it.kind == TransactionKind.EXPENSE }
                    .fold(0L) { total, transaction -> Math.addExact(total, transaction.amountPaise) }
                BudgetCard(
                    budget = budget,
                    categoryName = state.categoryName(budget.categoryId),
                    spentPaise = spent
                )
            }
        }
    }
}

@Composable
private fun TransactionsScreen(
    state: LedgerUiState,
    onSearch: (String) -> Unit,
    onAdd: () -> Unit,
    onEdit: (TransactionEntity) -> Unit,
    onDelete: (TransactionEntity) -> Unit
) {
    Column(modifier = Modifier.fillMaxSize().padding(16.dp)) {
        Text("Transactions", style = MaterialTheme.typography.headlineMedium)
        Spacer(modifier = Modifier.size(12.dp))
        OutlinedTextField(
            value = state.searchQuery,
            onValueChange = onSearch,
            label = { Text("Search description, note or category") },
            modifier = Modifier.fillMaxWidth(),
            singleLine = true
        )
        Spacer(modifier = Modifier.size(8.dp))
        Button(onClick = onAdd, modifier = Modifier.fillMaxWidth()) {
            Text("Add transaction")
        }
        Spacer(modifier = Modifier.size(12.dp))
        LazyColumn(modifier = Modifier.fillMaxSize()) {
            if (state.visibleTransactions.isEmpty()) {
                item {
                    Text("No matching transactions.")
                }
            }
            items(state.visibleTransactions, key = { it.id }) { transaction ->
                TransactionCard(
                    transaction = transaction,
                    categoryName = state.categoryName(transaction.categoryId),
                    onEdit = { onEdit(transaction) },
                    onDelete = { onDelete(transaction) },
                    modifier = Modifier.padding(vertical = 4.dp)
                )
            }
        }
    }
}

@Composable
private fun BudgetsScreen(
    state: LedgerUiState,
    onPreviousMonth: () -> Unit,
    onNextMonth: () -> Unit,
    onSaveBudget: (Long, YearMonth, Long) -> Unit,
    onDeleteBudget: (BudgetEntity) -> Unit,
    onManageCategories: () -> Unit
) {
    var amount by remember(state.selectedMonth) { mutableStateOf("") }
    var categoryId by remember(state.selectedMonth) { mutableStateOf(0L) }
    var error by remember(state.selectedMonth) { mutableStateOf<String?>(null) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Text("Budgets", style = MaterialTheme.typography.headlineMedium)
        Button(onClick = onManageCategories, modifier = Modifier.fillMaxWidth()) {
            Text("Manage categories")
        }
        MonthSelector(state.selectedMonth, onPreviousMonth, onNextMonth)
        Text("Add or update a category budget", style = MaterialTheme.typography.titleMedium)
        CategoryPicker(
            categories = state.categories,
            selectedId = categoryId,
            onSelected = { categoryId = it }
        )
        OutlinedTextField(
            value = amount,
            onValueChange = { amount = it },
            label = { Text("Budget amount (INR)") },
            modifier = Modifier.fillMaxWidth(),
            singleLine = true
        )
        error?.let {
            Text(it, color = MaterialTheme.colorScheme.error)
        }
        Button(
            onClick = {
                val parsed = try {
                    InrMoney.parse(amount)
                } catch (_: Exception) {
                    error = "Enter a valid amount, for example 12,34,567.89."
                    return@Button
                }
                if (parsed < 0) {
                    error = "Budget cannot be negative."
                    return@Button
                }
                if (categoryId <= 0) {
                    error = "Choose a category."
                    return@Button
                }
                error = null
                onSaveBudget(categoryId, state.selectedMonth, parsed)
                amount = ""
            },
            modifier = Modifier.fillMaxWidth()
        ) {
            Text("Save budget")
        }
        Text("Budgets for this month", style = MaterialTheme.typography.titleLarge)
        if (state.budgetsForMonth.isEmpty()) {
            Text("No budgets for this month.")
        } else {
            state.budgetsForMonth.forEach { budget ->
                val spent = state.monthTransactions
                    .filter { it.categoryId == budget.categoryId && it.kind == TransactionKind.EXPENSE }
                    .fold(0L) { total, transaction -> Math.addExact(total, transaction.amountPaise) }
                BudgetCard(
                    budget = budget,
                    categoryName = state.categoryName(budget.categoryId),
                    spentPaise = spent,
                    onDelete = { onDeleteBudget(budget) }
                )
            }
        }
    }
}

@Composable
private fun CategoriesScreen(
    state: LedgerUiState,
    onBack: (() -> Unit)? = null,
    onAddCategory: (String) -> Unit,
    onRenameCategory: (CategoryEntity, String) -> Unit,
    onDeleteCategory: (CategoryEntity) -> Unit
) {
    var name by remember { mutableStateOf("") }
    var renamingCategory by remember { mutableStateOf<CategoryEntity?>(null) }
    var renameText by remember { mutableStateOf("") }
    var renameError by remember { mutableStateOf<String?>(null) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            onBack?.let {
                TextButton(onClick = it) { Text("← Budgets") }
            }
            Text("Categories", style = MaterialTheme.typography.headlineMedium)
        }
        Text("INR only. Amounts are stored as paise.")
        OutlinedTextField(
            value = name,
            onValueChange = { name = it },
            label = { Text("New category") },
            modifier = Modifier.fillMaxWidth(),
            singleLine = true
        )
        Button(
            onClick = {
                onAddCategory(name)
                if (name.isNotBlank()) name = ""
            },
            modifier = Modifier.fillMaxWidth()
        ) {
            Text("Add category")
        }
        state.categories.forEach { category ->
            Card(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier.padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = category.name,
                        modifier = Modifier.weight(1f),
                        style = MaterialTheme.typography.titleMedium
                    )
                    TextButton(
                        onClick = {
                            renamingCategory = category
                            renameText = category.name
                            renameError = null
                        }
                    ) {
                        Text("Rename")
                    }
                    TextButton(onClick = { onDeleteCategory(category) }) {
                        Text("Delete")
                    }
                }
            }
        }
    }

    val categoryToRename = renamingCategory
    if (categoryToRename != null) {
        AlertDialog(
            onDismissRequest = { renamingCategory = null },
            title = { Text("Rename category") },
            text = {
                Column {
                    OutlinedTextField(
                        value = renameText,
                        onValueChange = {
                            renameText = it
                            renameError = null
                        },
                        label = { Text("Category name") },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true
                    )
                    renameError?.let {
                        Text(it, color = MaterialTheme.colorScheme.error)
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        if (renameText.isBlank()) {
                            renameError = "Enter a category name."
                        } else {
                            onRenameCategory(categoryToRename, renameText)
                            renamingCategory = null
                        }
                    }
                ) {
                    Text("Save")
                }
            },
            dismissButton = {
                TextButton(onClick = { renamingCategory = null }) {
                    Text("Cancel")
                }
            }
        )
    }
}

@Composable
private fun MonthSelector(
    month: YearMonth,
    onPrevious: () -> Unit,
    onNext: () -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        TextButton(onClick = onPrevious) { Text("←") }
        Text(
            text = month.format(DateTimeFormatter.ofPattern("MMMM uuuu", Locale.getDefault())),
            style = MaterialTheme.typography.titleMedium
        )
        TextButton(onClick = onNext) { Text("→") }
    }
}

@Composable
private fun SummaryCard(label: String, value: String) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(label, style = MaterialTheme.typography.labelLarge)
            Text(value, style = MaterialTheme.typography.headlineSmall)
        }
    }
}

@Composable
private fun TransactionCard(
    transaction: TransactionEntity,
    categoryName: String,
    onEdit: (() -> Unit)? = null,
    onDelete: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    Card(modifier = modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(verticalAlignment = Alignment.Top) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(transaction.description, style = MaterialTheme.typography.titleMedium)
                    Text(
                        "$categoryName • ${LedgerDates.format(transaction.occurredOn)}",
                        style = MaterialTheme.typography.bodySmall
                    )
                }
                val prefix = if (transaction.kind == TransactionKind.INCOME) "+" else "-"
                Text(
                    text = prefix + InrMoney.format(transaction.amountPaise),
                    style = MaterialTheme.typography.titleMedium
                )
            }
            if (transaction.note.isNotBlank()) {
                Text(
                    transaction.note,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.bodySmall
                )
            }
            if (onEdit != null || onDelete != null) {
                Row {
                    onEdit?.let {
                        TextButton(onClick = it) { Text("Edit") }
                    }
                    onDelete?.let {
                        TextButton(onClick = it) { Text("Delete") }
                    }
                }
            }
        }
    }
}

@Composable
private fun BudgetCard(
    budget: BudgetEntity,
    categoryName: String,
    spentPaise: Long,
    onDelete: (() -> Unit)? = null
) {
    val remaining = Math.subtractExact(budget.amountPaise, spentPaise)
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(categoryName, style = MaterialTheme.typography.titleMedium)
            Text("Spent ${InrMoney.format(spentPaise)} of ${InrMoney.format(budget.amountPaise)}")
            Text("Remaining ${InrMoney.format(remaining)}")
            onDelete?.let {
                TextButton(onClick = it) { Text("Delete budget") }
            }
        }
    }
}

@Composable
private fun CategoryPicker(
    categories: List<CategoryEntity>,
    selectedId: Long,
    onSelected: (Long) -> Unit
) {
    var expanded by remember { mutableStateOf(false) }
    val selectedName = categories.firstOrNull { it.id == selectedId }?.name ?: "Select category"
    Box {
        OutlinedButton(
            onClick = { expanded = true },
            enabled = categories.isNotEmpty(),
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(selectedName)
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            categories.forEach { category ->
                DropdownMenuItem(
                    text = { Text(category.name) },
                    onClick = {
                        onSelected(category.id)
                        expanded = false
                    }
                )
            }
        }
    }
}

@Composable
private fun ConfirmDeleteDialog(
    title: String,
    message: String,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { Text(message) },
        confirmButton = {
            TextButton(onClick = onConfirm) { Text("Delete") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}

@Composable
private fun TransactionEditorDialog(
    transaction: TransactionEntity?,
    categories: List<CategoryEntity>,
    onDismiss: () -> Unit,
    onSave: (Long, TransactionKind, Long, String, LocalDate, String) -> Unit
) {
    val context = LocalContext.current
    var amount by remember(transaction?.id) {
        mutableStateOf(transaction?.let { InrMoney.format(it.amountPaise) } ?: "")
    }
    var kind by remember(transaction?.id) {
        mutableStateOf(transaction?.kind ?: TransactionKind.EXPENSE)
    }
    var categoryId by remember(transaction?.id) {
        mutableStateOf(transaction?.categoryId ?: 0L)
    }
    var description by remember(transaction?.id) {
        mutableStateOf(transaction?.description ?: "")
    }
    var note by remember(transaction?.id) {
        mutableStateOf(transaction?.note ?: "")
    }
    var date by remember(transaction?.id) {
        mutableStateOf(transaction?.occurredOn ?: LocalDate.now())
    }
    var dateText by remember(transaction?.id) {
        mutableStateOf(LedgerDates.format(transaction?.occurredOn ?: LocalDate.now()))
    }
    var error by remember(transaction?.id) { mutableStateOf<String?>(null) }

    fun showDatePicker() {
        DatePickerDialog(
            context,
            { _, year, month, dayOfMonth ->
                val selected = LocalDate.of(year, month + 1, dayOfMonth)
                date = selected
                dateText = LedgerDates.format(selected)
            },
            date.year,
            date.monthValue - 1,
            date.dayOfMonth
        ).show()
    }

    fun save() {
        val parsedAmount = try {
            InrMoney.parse(amount)
        } catch (_: Exception) {
            error = "Enter a valid amount, for example 12,34,567.89."
            return
        }
        if (parsedAmount < 0) {
            error = "Transaction amount cannot be negative; choose Income or Expense."
            return
        }
        val parsedDate = try {
            LedgerDates.parseDisplay(dateText)
        } catch (_: Exception) {
            error = "Enter a date as DD/MM/YYYY."
            return
        }
        if (description.isBlank()) {
            error = "Enter a description."
            return
        }
        if (categoryId <= 0) {
            error = "Choose a category."
            return
        }
        error = null
        onSave(
            parsedAmount,
            kind,
            categoryId,
            description.trim(),
            parsedDate,
            note.trim()
        )
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (transaction == null) "Add transaction" else "Edit transaction") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(
                    value = amount,
                    onValueChange = { amount = it },
                    label = { Text("Amount (INR)") },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(TransactionKind.EXPENSE, TransactionKind.INCOME).forEach { item ->
                        FilterChip(
                            selected = kind == item,
                            onClick = { kind = item },
                            label = {
                                Text(if (item == TransactionKind.EXPENSE) "Expense" else "Income")
                            }
                        )
                    }
                }
                CategoryPicker(
                    categories = categories,
                    selectedId = categoryId,
                    onSelected = { categoryId = it }
                )
                OutlinedTextField(
                    value = dateText,
                    onValueChange = { dateText = it },
                    label = { Text("Date (DD/MM/YYYY)") },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    trailingIcon = {
                        TextButton(onClick = { showDatePicker() }) { Text("Pick") }
                    }
                )
                OutlinedTextField(
                    value = description,
                    onValueChange = { description = it },
                    label = { Text("Description") },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true
                )
                OutlinedTextField(
                    value = note,
                    onValueChange = { note = it },
                    label = { Text("Note (optional)") },
                    modifier = Modifier.fillMaxWidth()
                )
                error?.let {
                    Text(it, color = MaterialTheme.colorScheme.error)
                }
                if (categories.isEmpty()) {
                    Text("Add a category first.")
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { save() }, enabled = categories.isNotEmpty()) {
                Text("Save")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}
