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
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.unit.dp
import io.github.kissoreo.paiseledger.data.local.CategoryEntity
import io.github.kissoreo.paiseledger.domain.CsvCategoryRules
import io.github.kissoreo.paiseledger.domain.CsvImportState
import io.github.kissoreo.paiseledger.domain.CsvReviewRow
import io.github.kissoreo.paiseledger.domain.CsvReviewRules
import io.github.kissoreo.paiseledger.domain.InrMoney
import io.github.kissoreo.paiseledger.domain.LedgerDates
import io.github.kissoreo.paiseledger.domain.TransactionKind
import java.time.LocalDate

typealias CsvReviewEditHandler = (
    Int, String, TransactionKind, String, String, Long?, Boolean
) -> String?

@Composable
fun CsvImportScreen(
    state: CsvImportState,
    categories: List<CategoryEntity>,
    modelReady: Boolean,
    onPickFile: () -> Unit,
    onSuggestCategories: () -> Unit,
    onToggle: (Int, Boolean) -> Unit,
    onEdit: CsvReviewEditHandler,
    onRemove: (Int) -> Unit,
    onCategorySelected: (Int, Long?) -> Unit,
    onAcceptAi: (Int) -> Unit,
    onApplyCategoryToSelected: (Long) -> Unit,
    onAddCategory: (String) -> Unit,
    onSave: () -> Unit,
    onClear: () -> Unit
) {
    var applyCategoryId by remember { mutableStateOf<Long?>(null) }
    var newCategoryName by remember { mutableStateOf("") }
    var newCategoryError by remember { mutableStateOf<String?>(null) }
    var editingRow by remember { mutableStateOf<CsvReviewRow?>(null) }
    val includedCount = state.rows.count { it.included }
    val missingCategoryRows = CsvCategoryRules.missingCategoryRows(state.rows)
    val aiConfirmationRows = CsvCategoryRules.aiConfirmationRows(state.rows)
    val invalidRows = CsvReviewRules.invalidRows(state.rows)

    LaunchedEffect(state.isLoading) {
        if (state.isLoading) {
            applyCategoryId = null
            newCategoryName = ""
            newCategoryError = null
            editingRow = null
        }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item { Text("Import bank CSV", style = MaterialTheme.typography.headlineMedium) }
        item {
            Text("Choose a CSV from your device. Nothing is saved until you review and confirm.")
        }
        item {
            Button(
                onClick = onPickFile,
                enabled = !state.isLoading && !state.isSaving && !state.isSuggesting,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(if (state.rows.isEmpty()) "Choose CSV file" else "Choose another file")
            }
        }
        if (state.isLoading || state.isSaving || state.isSuggesting) {
            item {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(modifier = Modifier.size(20.dp))
                    Spacer(modifier = Modifier.size(8.dp))
                    Text(
                        when {
                            state.isSaving -> "Saving reviewed rows…"
                            state.isSuggesting -> "Suggesting categories on device…"
                            else -> "Reading CSV…"
                        }
                    )
                }
            }
        }
        val importError = state.error
        if (importError != null) {
            item { Text(importError, color = MaterialTheme.colorScheme.error) }
        }
        state.suggestionError?.let {
            item { Text(it, color = MaterialTheme.colorScheme.error) }
        }
        state.suggestionMessage?.let {
            item { Text(it, color = MaterialTheme.colorScheme.primary) }
        }

        if (state.rows.isNotEmpty()) {
            item {
                Text(
                    "Review ${state.rows.size} rows; $includedCount selected",
                    style = MaterialTheme.typography.titleMedium
                )
            }
            item { Text("Duplicate flags are warnings, not automatic deletions.") }
            if (missingCategoryRows.isNotEmpty()) {
                item {
                    Text(
                        "Category needed for row(s): ${missingCategoryRows.joinToString()}",
                        color = MaterialTheme.colorScheme.error
                    )
                }
            }
            if (invalidRows.isNotEmpty()) {
                item {
                    Text(
                        "Positive amount and description needed for row(s): ${invalidRows.joinToString()}",
                        color = MaterialTheme.colorScheme.error
                    )
                }
            }
            if (aiConfirmationRows.isNotEmpty()) {
                item {
                    Text(
                        "Accept or edit AI - check for row(s): ${aiConfirmationRows.joinToString()}",
                        color = MaterialTheme.colorScheme.error
                    )
                }
            }
            items(state.rows, key = { it.rowNumber }) { row ->
                CsvReviewCard(
                    row = row,
                    categories = categories,
                    enabled = !state.isSaving && !state.isSuggesting,
                    onToggle = { onToggle(row.rowNumber, it) },
                    onEdit = { editingRow = row },
                    onRemove = { onRemove(row.rowNumber) },
                    onCategorySelected = { categoryId ->
                        onCategorySelected(row.rowNumber, categoryId)
                    },
                    onAcceptAi = { onAcceptAi(row.rowNumber) }
                )
            }

            item {
                Text("Category assignment", style = MaterialTheme.typography.titleMedium)
            }
            item {
                CsvCategoryPicker(
                    categories = categories,
                    selectedId = applyCategoryId,
                    onSelected = { applyCategoryId = it },
                    placeholder = "Choose category for all selected rows",
                    enabled = !state.isSaving && !state.isSuggesting,
                    allowUnsure = false
                )
            }
            item {
                Button(
                    onClick = {
                        val categoryId = applyCategoryId
                        if (categoryId != null) onApplyCategoryToSelected(categoryId)
                    },
                    enabled = applyCategoryId != null && includedCount > 0 &&
                        !state.isSaving && !state.isSuggesting,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Apply to all selected rows")
                }
            }
            item {
                Text("Selected rows means Included. You can override any row's category afterwards.")
            }
            item {
                Text("Suggestions are drafts only. AI - check needs one tap to accept; you can override any row afterwards.")
            }
            item {
                Button(
                    onClick = onSuggestCategories,
                    enabled = includedCount > 0 &&
                        !state.isSaving && !state.isSuggesting,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Suggest categories")
                }
            }
            item {
                Text(
                    if (modelReady) {
                        "Uses history and keywords first, then only existing categories; nothing saves automatically."
                    } else {
                        "History and keyword drafts work now. Load a model on the AI tab for unresolved rows."
                    }
                )
            }

            item {
                Text(
                    "Create a category without leaving this review",
                    style = MaterialTheme.typography.titleMedium
                )
            }
            item {
                OutlinedTextField(
                    value = newCategoryName,
                    onValueChange = {
                        newCategoryName = it
                        newCategoryError = null
                    },
                    label = { Text("New category") },
                    enabled = !state.isSaving && !state.isSuggesting,
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }
            val categoryError = newCategoryError
            if (categoryError != null) {
                item { Text(categoryError, color = MaterialTheme.colorScheme.error) }
            }
            item {
                Button(
                    onClick = {
                        val name = newCategoryName.trim()
                        if (name.isBlank()) {
                            newCategoryError = "Enter a category name."
                        } else {
                            onAddCategory(name)
                            newCategoryName = ""
                            newCategoryError = null
                        }
                    },
                    enabled = !state.isSaving && !state.isSuggesting,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Add category")
                }
            }
            item {
                Button(
                    onClick = onSave,
                    enabled = includedCount > 0 && missingCategoryRows.isEmpty() &&
                        aiConfirmationRows.isEmpty() && invalidRows.isEmpty() &&
                        !state.isSaving && !state.isSuggesting,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Save $includedCount reviewed row${if (includedCount == 1) "" else "s"}")
                }
            }
            item {
                TextButton(onClick = onClear, enabled = !state.isSaving && !state.isSuggesting) {
                    Text("Clear review")
                }
            }
        } else if (!state.isLoading) {
            item {
                Text("Supported layouts include date, description, amount, debit/credit, and Dr/Cr columns.")
            }
            item {
                Text("Indian rupees only. Import text such as UPI, IMPS and NEFT stays in the narration.")
            }
        }
    }

    val activeEditingRow = editingRow?.let { draft ->
        state.rows.firstOrNull { it.rowNumber == draft.rowNumber }
    }
    activeEditingRow?.let { row ->
        CsvReviewEditorDialog(
            row = row,
            categories = categories,
            onDismiss = { editingRow = null },
            onSave = onEdit
        )
    }
}

@Composable
private fun CsvReviewEditorDialog(
    row: CsvReviewRow,
    categories: List<CategoryEntity>,
    onDismiss: () -> Unit,
    onSave: CsvReviewEditHandler
) {
    val context = LocalContext.current
    var amount by remember(row.rowNumber) {
        mutableStateOf(InrMoney.format(row.transaction.amountPaise))
    }
    var kind by remember(row.rowNumber) { mutableStateOf(row.transaction.kind) }
    var date by remember(row.rowNumber) { mutableStateOf(row.transaction.occurredOn) }
    var dateText by remember(row.rowNumber) {
        mutableStateOf(LedgerDates.format(row.transaction.occurredOn))
    }
    var description by remember(row.rowNumber) {
        mutableStateOf(row.transaction.description)
    }
    var categoryId by remember(row.rowNumber) { mutableStateOf(row.categoryId) }
    var included by remember(row.rowNumber) { mutableStateOf(row.included) }
    var error by remember(row.rowNumber) { mutableStateOf<String?>(null) }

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
        val validationError = onSave(
            row.rowNumber,
            amount,
            kind,
            dateText,
            description,
            categoryId,
            included
        )
        if (validationError == null) onDismiss() else error = validationError
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Edit review row ${row.rowNumber}") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(
                    value = amount,
                    onValueChange = { amount = it; error = null },
                    label = { Text("Amount (INR)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(TransactionKind.EXPENSE, TransactionKind.INCOME).forEach { item ->
                        FilterChip(
                            selected = kind == item,
                            onClick = { kind = item },
                            label = {
                                Text(if (item == TransactionKind.INCOME) "Income" else "Expense")
                            }
                        )
                    }
                }
                OutlinedTextField(
                    value = dateText,
                    onValueChange = { dateText = it; error = null },
                    label = { Text("Date (DD/MM/YYYY)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    trailingIcon = {
                        TextButton(onClick = ::showDatePicker) { Text("Pick") }
                    }
                )
                OutlinedTextField(
                    value = description,
                    onValueChange = { description = it; error = null },
                    label = { Text("Description") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                CsvCategoryPicker(
                    categories = categories,
                    selectedId = categoryId,
                    onSelected = { categoryId = it; error = null },
                    placeholder = "Unsure",
                    allowUnsure = true
                )
                FilterChip(
                    selected = included,
                    onClick = { included = !included },
                    label = { Text(if (included) "Included" else "Excluded") }
                )
                error?.let {
                    Text(it, color = MaterialTheme.colorScheme.error)
                }
            }
        },
        confirmButton = {
            TextButton(onClick = ::save) { Text("Apply review edit") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}

@Composable
private fun CsvReviewCard(
    row: CsvReviewRow,
    categories: List<CategoryEntity>,
    enabled: Boolean,
    onToggle: (Boolean) -> Unit,
    onEdit: () -> Unit,
    onRemove: () -> Unit,
    onCategorySelected: (Long?) -> Unit,
    onAcceptAi: () -> Unit
) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                FilterChip(
                    selected = row.included,
                    onClick = { onToggle(!row.included) },
                    enabled = enabled,
                    label = { Text(if (row.included) "Included" else "Excluded") }
                )
                Spacer(modifier = Modifier.size(8.dp))
                Text("Row ${row.rowNumber}", style = MaterialTheme.typography.bodySmall)
            }
            if (row.duplicate) {
                Text("Possible duplicate", color = MaterialTheme.colorScheme.error)
            }
            Text(row.transaction.description, style = MaterialTheme.typography.titleMedium)
            val prefix = if (row.transaction.kind == TransactionKind.INCOME) "+" else "-"
            Text(
                "${LedgerDates.format(row.transaction.occurredOn)} • " +
                    prefix + InrMoney.format(row.transaction.amountPaise)
            )
            val aiProposal = row.aiProposal
            if (row.isAiCheck) {
                Text(
                    "AI - check",
                    color = MaterialTheme.colorScheme.primary,
                    style = MaterialTheme.typography.titleSmall
                )
                if (aiProposal != null) {
                    val proposedCategoryId = aiProposal.categoryId
                    val proposedCategory = categories.firstOrNull {
                        it.id == proposedCategoryId
                    }
                    Text("Proposed category: ${proposedCategory?.name ?: "Category unavailable"}")
                    Button(
                        onClick = onAcceptAi,
                        enabled = enabled && proposedCategory != null,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Accept AI - check")
                    }
                } else {
                    Text(
                        "Unsure: choose a category or edit this row before saving.",
                        color = MaterialTheme.colorScheme.error
                    )
                }
            }
            CsvCategoryPicker(
                categories = categories,
                selectedId = row.categoryId,
                onSelected = onCategorySelected,
                placeholder = if (row.isAiCheck) "AI - check" else "Unsure",
                enabled = enabled
            )
            if (aiProposal != null) {
                Text(
                    "Accept or edit AI - check before saving row ${row.rowNumber}.",
                    color = MaterialTheme.colorScheme.error
                )
            } else if (CsvCategoryRules.needsCategory(row) && !row.isAiCheck) {
                Text(
                    "Category needed for row ${row.rowNumber}",
                    color = MaterialTheme.colorScheme.error
                )
            }
            Row {
                TextButton(onClick = onEdit, enabled = enabled) {
                    Text("Edit row")
                }
                TextButton(onClick = onRemove, enabled = enabled) {
                    Text("Remove from review")
                }
            }
        }
    }
}

@Composable
private fun CsvCategoryPicker(
    categories: List<CategoryEntity>,
    selectedId: Long?,
    onSelected: (Long?) -> Unit,
    placeholder: String,
    enabled: Boolean = true,
    allowUnsure: Boolean = true,
    modifier: Modifier = Modifier
) {
    var expanded by remember { mutableStateOf(false) }
    val selectedCategory = categories.firstOrNull { it.id == selectedId }
    val displayName = selectedCategory?.name
        ?: if (selectedId == null) placeholder else "Category unavailable"

    Box(modifier = modifier) {
        OutlinedButton(
            onClick = { expanded = true },
            enabled = enabled && categories.isNotEmpty(),
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(displayName)
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            if (allowUnsure) {
                DropdownMenuItem(
                    text = { Text("Unsure") },
                    onClick = {
                        onSelected(null)
                        expanded = false
                    }
                )
            }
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
