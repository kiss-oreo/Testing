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
import androidx.compose.material3.Checkbox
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
import io.github.kissoreo.paiseledger.domain.CategoryChoice
import io.github.kissoreo.paiseledger.domain.CategoryMatchReason
import io.github.kissoreo.paiseledger.domain.CategoryNameDraft
import io.github.kissoreo.paiseledger.domain.CategoryNameRules
import io.github.kissoreo.paiseledger.domain.CategorySuggestionOrigin
import io.github.kissoreo.paiseledger.domain.CsvCategoryRules
import io.github.kissoreo.paiseledger.domain.CsvImportState
import io.github.kissoreo.paiseledger.domain.CsvReviewRow
import io.github.kissoreo.paiseledger.domain.CsvReviewRules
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
    onPickPdf: () -> Unit,
    onSuggestCategories: () -> Unit,
    onSuggestCategoryNames: () -> Unit,
    onUpdateCategoryName: (String, String) -> Unit,
    onToggleCategoryName: (String) -> Unit,
    onMergeCategoryNames: (String, String) -> Unit,
    onRemoveCategoryName: (String) -> Unit,
    onConfirmCategoryNames: () -> Unit,
    onCancelCategoryNames: () -> Unit,
    onToggle: (Int, Boolean) -> Unit,
    onEdit: CsvReviewEditHandler,
    onRemove: (Int) -> Unit,
    onCategorySelected: (Int, Long?) -> Unit,
    onAcceptAi: (Int) -> Unit,
    onAcceptAll: () -> Unit,
    onConfirmAcceptAll: () -> Unit,
    onCancelAcceptAll: () -> Unit,
    onApplyCategoryToSelected: (Long) -> Unit,
    onApplyCategoryToSameShop: () -> Unit,
    onCancelSameShopCategory: () -> Unit,
    onAddCategory: (String) -> Unit,
    onSave: () -> Unit,
    onClear: () -> Unit
) {
    var applyCategoryId by remember { mutableStateOf<Long?>(null) }
    var newCategoryName by remember { mutableStateOf("") }
    var newCategoryError by remember { mutableStateOf<String?>(null) }
    var editingRow by remember { mutableStateOf<CsvReviewRow?>(null) }
    val includedCount = state.rows.count { it.included }
    val unreadableCount = state.rows.count { it.unreadable }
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
        item { Text("Import bank statements", style = MaterialTheme.typography.headlineMedium) }
        item {
            Text("Choose a CSV or Canara, Axis, or PhonePe PDF. Offline and INR only. Nothing is saved until you review and confirm.")
        }
        item {
            Button(
                onClick = onPickFile,
                enabled = !state.isLoading && !state.isSaving && !state.isSuggesting &&
                    !state.isApplyingCategoryNames && state.categoryNameDraft == null,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(if (state.rows.isEmpty()) "Choose CSV file" else "Choose another CSV")
            }
        }
        item {
            OutlinedButton(
                onClick = onPickPdf,
                enabled = !state.isLoading && !state.isSaving && !state.isSuggesting &&
                    !state.isApplyingCategoryNames && state.categoryNameDraft == null,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(if (state.rows.isEmpty()) "Choose PDF statement" else "Choose another PDF")
            }
        }
        if (state.isLoading || state.isSaving || state.isSuggesting ||
            state.isApplyingCategoryNames
        ) {
            item {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(modifier = Modifier.size(20.dp))
                    Spacer(modifier = Modifier.size(8.dp))
                    Text(
                        when {
                            state.isSaving -> "Saving reviewed rows…"
                            state.isApplyingCategoryNames -> "Confirming category names…"
                            state.isSuggesting -> "Suggesting categories on device…"
                            else -> "Reading statement…"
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
        state.categoryNameError?.let {
            if (state.categoryNameDraft == null) {
                item { Text(it, color = MaterialTheme.colorScheme.error) }
            }
        }
        state.categoryNameMessage?.let {
            item { Text(it, color = MaterialTheme.colorScheme.primary) }
        }

        if (state.rows.isNotEmpty()) {
            item {
                Text(
                    "Rows found: ${state.rowsFound ?: state.rows.size} • " +
                        "Read: ${state.rowsRead ?: (state.rows.size - unreadableCount)} • " +
                        "Unreadable: ${state.rowsUnreadable ?: unreadableCount}\n" +
                        "Review ${state.rows.size} rows; $includedCount selected",
                    style = MaterialTheme.typography.titleMedium
                )
            }
            state.balanceCheckMessage?.let { message ->
                item { Text(message, style = MaterialTheme.typography.bodySmall) }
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
                        "Valid amount, date, and description needed for row(s): ${invalidRows.joinToString()}",
                        color = MaterialTheme.colorScheme.error
                    )
                }
            }
            if (aiConfirmationRows.isNotEmpty()) {
                item {
                    Text(
                        "Accept or edit pending suggestion for row(s): ${aiConfirmationRows.joinToString()}",
                        color = MaterialTheme.colorScheme.error
                    )
                }
            }
            items(state.rows, key = { it.rowNumber }) { row ->
                CsvReviewCard(
                    row = row,
                    categories = categories,
                    enabled = !state.isSaving && !state.isSuggesting && !state.isApplyingCategoryNames && state.categoryNameDraft == null,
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
                    enabled = !state.isSaving && !state.isSuggesting && !state.isApplyingCategoryNames && state.categoryNameDraft == null,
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
                        !state.isSaving && !state.isSuggesting && !state.isApplyingCategoryNames && state.categoryNameDraft == null,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Apply to all selected rows")
                }
            }
            item {
                Text("Selected rows means Included. You can override any row's category afterwards.")
            }
            item {
                Text("Suggestions are drafts only. similar and AI - check need one tap to accept; you can override any row afterwards.")
            }
            if (aiConfirmationRows.isNotEmpty()) {
                item {
                    Button(
                        onClick = onAcceptAll,
                        enabled = !state.isSaving && !state.isSuggesting &&
                            !state.isApplyingCategoryNames && state.categoryNameDraft == null,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Accept all")
                    }
                }
            }
            item {
                Button(
                    onClick = onSuggestCategories,
                    enabled = includedCount > 0 && !state.isSaving && !state.isSuggesting &&
                        !state.isApplyingCategoryNames && state.categoryNameDraft == null,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Suggest categories")
                }
            }
            item {
                Text(
                    if (modelReady) {
                        "Best match: same-shop history, similar history, built-in offline words, then AI. Nothing saves automatically."
                    } else {
                        "History, similar review, and built-in offline words work now. Load a model for unresolved rows."
                    }
                )
            }
            item {
                Button(
                    onClick = onSuggestCategoryNames,
                    enabled = includedCount > 0 && !state.isSaving && !state.isSuggesting &&
                        !state.isApplyingCategoryNames && state.categoryNameDraft == null,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Suggest category names")
                }
            }
            item {
                Text(
                    "Name suggestions propose new or existing names for review. Tick, rename, merge, or remove them before creating anything. History, similar review, and built-in words precede AI; similar always needs acceptance."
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
                    enabled = !state.isSaving && !state.isSuggesting && !state.isApplyingCategoryNames && state.categoryNameDraft == null,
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
                    enabled = !state.isSaving && !state.isSuggesting && !state.isApplyingCategoryNames && state.categoryNameDraft == null,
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
                        state.acceptAllDraft == null && state.sameShopCategoryDraft == null &&
                        !state.isSaving && !state.isSuggesting && !state.isApplyingCategoryNames && state.categoryNameDraft == null,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Save $includedCount reviewed row${if (includedCount == 1) "" else "s"}")
                }
            }
            item {
                TextButton(onClick = onClear, enabled = !state.isSaving && !state.isSuggesting && !state.isApplyingCategoryNames && state.categoryNameDraft == null) {
                    Text("Clear review")
                }
            }
        } else if (!state.isLoading) {
            item {
                Text("CSV layouts and positioned-text Canara, Axis, and PhonePe PDF statements are supported. Google Pay is not enabled yet.")
            }
            item {
                Text("Indian rupees only. Import text such as UPI, IMPS and NEFT stays in the narration.")
            }
        }
    }

    state.sameShopCategoryDraft?.let { draft ->
        val categoryName = categories.firstOrNull { it.id == draft.categoryId }?.name
            ?: "the chosen category"
        AlertDialog(
            onDismissRequest = onCancelSameShopCategory,
            title = { Text("Apply to the same shop?") },
            text = {
                Text(
                    "Apply $categoryName to ${draft.rowNumbers.size} other row(s) named " +
                        "${draft.shopName}? Transaction IDs and UTRs are ignored. " +
                        "Excluded and unreadable rows will not change."
                )
            },
            confirmButton = {
                Button(onClick = onApplyCategoryToSameShop) {
                    Text("Apply to same shop")
                }
            },
            dismissButton = {
                TextButton(onClick = onCancelSameShopCategory) {
                    Text("Keep only this row")
                }
            }
        )
    }

    state.acceptAllDraft?.let { draft ->
        val confirmationList = draft.proposals.joinToString("\n") { proposal ->
            val categoryName = categories.firstOrNull { it.id == proposal.categoryId }?.name
                ?: "Category unavailable"
            "Row ${proposal.rowNumber} • ${proposal.shopName} → $categoryName (${proposal.reason.label})"
        }
        AlertDialog(
            onDismissRequest = onCancelAcceptAll,
            title = { Text("Accept all category guesses?") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Confirm each row below. Transaction IDs and UTRs are not shop keys.")
                    Text(confirmationList)
                    state.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                }
            },
            confirmButton = {
                Button(onClick = onConfirmAcceptAll) { Text("Accept all") }
            },
            dismissButton = {
                TextButton(onClick = onCancelAcceptAll) { Text("Cancel") }
            }
        )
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

    state.categoryNameDraft?.let { draft ->
        CategoryNameDraftDialog(
            draft = draft,
            categories = categories,
            enabled = !state.isApplyingCategoryNames && !state.isSaving,
            error = state.categoryNameError,
            onToggle = onToggleCategoryName,
            onRename = onUpdateCategoryName,
            onMerge = onMergeCategoryNames,
            onRemove = onRemoveCategoryName,
            onConfirm = onConfirmCategoryNames,
            onCancel = onCancelCategoryNames
        )
    }
}

@Composable
private fun CategoryNameDraftDialog(
    draft: CategoryNameDraft,
    categories: List<CategoryEntity>,
    enabled: Boolean,
    error: String?,
    onToggle: (String) -> Unit,
    onRename: (String, String) -> Unit,
    onMerge: (String, String) -> Unit,
    onRemove: (String) -> Unit,
    onConfirm: () -> Unit,
    onCancel: () -> Unit
) {
    var mergeMenuFor by remember { mutableStateOf<String?>(null) }
    AlertDialog(
        onDismissRequest = onCancel,
        title = { Text("Review category names") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    "${draft.rowCount} row(s) covered by ticked names. Nothing has been created or saved."
                )
                if (draft.proposals.isEmpty()) {
                    Text("No names were proposed. Unclear rows remain Unsure; cancel to leave the review unchanged.")
                }
                draft.proposals.forEach { proposal ->
                    Card(modifier = Modifier.fillMaxWidth()) {
                        Column(modifier = Modifier.padding(10.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Checkbox(
                                    checked = proposal.selected,
                                    onCheckedChange = { onToggle(proposal.id) },
                                    enabled = enabled
                                )
                                Text(
                                    "${proposal.rowCount} row(s) • ${if (proposal.selected) "ticked" else "unticked"}",
                                    style = MaterialTheme.typography.titleSmall
                                )
                            }
                            OutlinedTextField(
                                value = proposal.name,
                                onValueChange = { onRename(proposal.id, it) },
                                label = { Text("Category name") },
                                enabled = enabled,
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )
                            val existing = CategoryNameRules.existingMatches(
                                proposal.name,
                                categories.map { CategoryChoice(it.id, it.name) }
                            )
                            if (existing.isNotEmpty()) {
                                Text("Reuses existing: ${existing.joinToString { it.name }}")
                            }
                            val aiRows = proposal.rowNumbers.count {
                                draft.sources[it] == CategorySuggestionOrigin.AI
                            }
                            if (aiRows > 0) {
                                Text("$aiRows AI - check row(s) will still need Accept or edit.")
                            }
                            Text("Rows: ${proposal.rowNumbers.sorted().joinToString()}")
                            Row {
                                Box {
                                    TextButton(
                                        onClick = { mergeMenuFor = proposal.id },
                                        enabled = enabled && draft.proposals.size > 1
                                    ) {
                                        Text("Merge into…")
                                    }
                                    DropdownMenu(
                                        expanded = mergeMenuFor == proposal.id,
                                        onDismissRequest = { mergeMenuFor = null }
                                    ) {
                                        draft.proposals.filterNot { it.id == proposal.id }.forEach { target ->
                                            DropdownMenuItem(
                                                text = { Text(target.name) },
                                                onClick = {
                                                    onMerge(proposal.id, target.id)
                                                    mergeMenuFor = null
                                                }
                                            )
                                        }
                                    }
                                }
                                TextButton(
                                    onClick = { onRemove(proposal.id) },
                                    enabled = enabled
                                ) {
                                    Text("Remove")
                                }
                            }
                        }
                    }
                }
                error?.let {
                    Text(it, color = MaterialTheme.colorScheme.error)
                }
            }
        },
        confirmButton = {
            Button(
                onClick = onConfirm,
                enabled = enabled && draft.rowCount > 0
            ) {
                Text("Create names & match rows")
            }
        },
        dismissButton = {
            TextButton(onClick = onCancel, enabled = enabled) {
                Text("Cancel")
            }
        }
    )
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
        mutableStateOf(row.displayAmountText)
    }
    var kind by remember(row.rowNumber) { mutableStateOf(row.transaction.kind) }
    var date by remember(row.rowNumber) {
        mutableStateOf(if (row.unreadable) LocalDate.now() else row.transaction.occurredOn)
    }
    var dateText by remember(row.rowNumber) {
        mutableStateOf(row.displayDateText)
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
            val references = listOfNotNull(
                row.transactionId?.let { "Transaction ID: $it" },
                row.reference?.let { "UTR: $it" }
            ).joinToString(" • ")
            if (references.isNotEmpty()) {
                Text(references, style = MaterialTheme.typography.bodySmall)
            }
            if (row.unreadable) {
                Text(
                    "Unreadable row: edit the extracted fields before including it.",
                    color = MaterialTheme.colorScheme.error
                )
                Text("Date: ${row.displayDateText.ifBlank { "not readable" }}")
                Text("Amount: ${row.displayAmountText.ifBlank { "not readable" }}")
            } else {
                val prefix = if (row.transaction.kind == TransactionKind.INCOME) "+" else "-"
                Text("${row.displayDateText} • $prefix${row.displayAmountText}")
            }
            row.warning?.let {
                Text(it, color = MaterialTheme.colorScheme.error)
            }
            row.matchReason?.let { reason ->
                Text("Match: ${reason.label}", style = MaterialTheme.typography.bodySmall)
            }
            val aiProposal = row.aiProposal
            val pendingReason = row.matchReason ?: CategoryMatchReason.AI_CHECK
            if ((row.isAiCheck || row.isPendingProposal) && !row.unreadable) {
                Text(
                    pendingReason.label,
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
                        Text(
                            if (pendingReason == CategoryMatchReason.SIMILAR) {
                                "Accept similar"
                            } else {
                                "Accept AI - check"
                            }
                        )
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
                placeholder = if (row.isAiCheck || row.isPendingProposal) {
                    pendingReason.label
                } else {
                    "Unsure"
                },
                enabled = enabled && !row.unreadable
            )
            if (aiProposal != null) {
                Text(
                    "Accept or edit ${pendingReason.label} before saving row ${row.rowNumber}.",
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
