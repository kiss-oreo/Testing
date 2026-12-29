package io.github.kissoreo.paiseledger.ui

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
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import io.github.kissoreo.paiseledger.data.local.CategoryEntity
import io.github.kissoreo.paiseledger.domain.CsvImportState
import io.github.kissoreo.paiseledger.domain.CsvReviewRow
import io.github.kissoreo.paiseledger.domain.InrMoney
import io.github.kissoreo.paiseledger.domain.LedgerDates
import io.github.kissoreo.paiseledger.domain.TransactionKind

@Composable
fun CsvImportScreen(
    state: CsvImportState,
    categories: List<CategoryEntity>,
    onPickFile: () -> Unit,
    onToggle: (Int, Boolean) -> Unit,
    onRemove: (Int) -> Unit,
    onSave: (Long) -> Unit,
    onClear: () -> Unit
) {
    var categoryId by remember { mutableStateOf(0L) }
    var categoryMenu by remember { mutableStateOf(false) }
    val selectedCategory = categories.firstOrNull { it.id == categoryId }
    val includedCount = state.rows.count { it.included }

    Column(
        modifier = Modifier.fillMaxSize().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Text("Import bank CSV", style = MaterialTheme.typography.headlineMedium)
        Text("Choose a CSV from your device. Nothing is saved until you review and confirm.")
        Button(onClick = onPickFile, enabled = !state.isLoading && !state.isSaving) {
            Text(if (state.rows.isEmpty()) "Choose CSV file" else "Choose another file")
        }
        if (state.isLoading || state.isSaving) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(modifier = Modifier.size(20.dp))
                Spacer(modifier = Modifier.size(8.dp))
                Text(if (state.isSaving) "Saving reviewed rows…" else "Reading CSV…")
            }
        }
        state.error?.let {
            Text(it, color = MaterialTheme.colorScheme.error)
        }

        if (state.rows.isNotEmpty()) {
            Text(
                "Review ${state.rows.size} rows; $includedCount selected",
                style = MaterialTheme.typography.titleMedium
            )
            Text("Duplicate flags are warnings, not automatic deletions.")
            LazyColumn(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(state.rows, key = { it.rowNumber }) { row ->
                    CsvReviewCard(
                        row = row,
                        onToggle = { onToggle(row.rowNumber, it) },
                        onRemove = { onRemove(row.rowNumber) }
                    )
                }
            }
            Spacer(modifier = Modifier.size(4.dp))
            Box {
                OutlinedButton(
                    onClick = { categoryMenu = true },
                    enabled = categories.isNotEmpty(),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(selectedCategory?.name ?: "Choose category for imported rows")
                }
                DropdownMenu(expanded = categoryMenu, onDismissRequest = { categoryMenu = false }) {
                    categories.forEach { category ->
                        DropdownMenuItem(
                            text = { Text(category.name) },
                            onClick = {
                                categoryId = category.id
                                categoryMenu = false
                            }
                        )
                    }
                }
            }
            Button(
                onClick = { onSave(categoryId) },
                enabled = includedCount > 0 && categoryId > 0 && !state.isSaving,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("Save $includedCount reviewed row${if (includedCount == 1) "" else "s"}")
            }
            TextButton(onClick = onClear, enabled = !state.isSaving) {
                Text("Clear review")
            }
        } else if (!state.isLoading) {
            Text("Supported layouts include date, description, amount, debit/credit, and Dr/Cr columns.")
            Text("Indian rupees only. Import text such as UPI, IMPS and NEFT stays in the narration.")
        }
    }
}

@Composable
private fun CsvReviewCard(
    row: CsvReviewRow,
    onToggle: (Boolean) -> Unit,
    onRemove: () -> Unit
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
            TextButton(onClick = onRemove) { Text("Remove from review") }
        }
    }
}
