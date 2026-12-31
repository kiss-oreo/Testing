package io.github.kissoreo.paiseledger.ui

import android.text.format.Formatter
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import io.github.kissoreo.paiseledger.data.local.CategoryEntity

@Composable
fun AiScreen(
    model: LocalModelUiState,
    fakeTest: FakeTransactionTestState,
    categories: List<CategoryEntity>,
    onPickModel: () -> Unit,
    onRemoveModel: () -> Unit,
    onLoadModel: () -> Unit,
    onUnloadModel: () -> Unit,
    onCancel: () -> Unit,
    onTestFake: (String) -> Unit
) {
    val context = LocalContext.current
    var fakeDescription by remember { mutableStateOf("Fake grocery purchase") }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Text("Local AI", style = MaterialTheme.typography.headlineMedium)
        Text("On-device GGUF inference only. No model or transaction text is uploaded.")
        Text(
            "Recommended model: Qwen3.5-0.8B-Instruct Q4_K_M",
            style = MaterialTheme.typography.titleSmall
        )
        Text("The selected GGUF stays at its chosen URI; the app does not copy it.")

        Card(modifier = Modifier.fillMaxWidth()) {
            Column(
                modifier = Modifier.padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text("GGUF model", style = MaterialTheme.typography.titleMedium)
                Text(
                    if (model.fileName.isBlank()) "No model selected" else model.fileName,
                    style = MaterialTheme.typography.bodyLarge
                )
                if (model.sizeBytes > 0L) {
                    Text("Size: ${Formatter.formatFileSize(context, model.sizeBytes)}")
                }
                Text("Status: ${model.status.label}")
                if (model.operation != null) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator()
                        Text(
                            " ${model.operation}…",
                            modifier = Modifier.padding(start = 8.dp)
                        )
                    }
                }
                model.error?.let {
                    Text(it, color = MaterialTheme.colorScheme.error)
                }
                model.diagnostic?.let {
                    Text(
                        "Native diagnostic: $it",
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall
                    )
                }
                Button(
                    onClick = onPickModel,
                    enabled = !model.isBusy && !model.isLoaded,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(if (model.uri == null) "Choose GGUF" else "Choose another GGUF")
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = onLoadModel,
                        enabled = model.canLoad,
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("Load")
                    }
                    OutlinedButton(
                        onClick = onUnloadModel,
                        enabled = model.canUnload,
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("Unload")
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton(onClick = onRemoveModel, enabled = model.canRemove) {
                        Text("Remove")
                    }
                    TextButton(
                        onClick = onCancel,
                        enabled = model.canCancel
                    ) {
                        Text(if (model.isCancelling) "Cancelling…" else "Cancel")
                    }
                }
            }
        }

        Card(modifier = Modifier.fillMaxWidth()) {
            Column(
                modifier = Modifier.padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text("Fake-transaction test", style = MaterialTheme.typography.titleMedium)
                Text("Test only: this description is not saved as a transaction.")
                OutlinedTextField(
                    value = fakeDescription,
                    onValueChange = { fakeDescription = it },
                    label = { Text("Fake transaction description") },
                    enabled = !fakeTest.isRunning && !model.isBusy,
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                if (categories.isEmpty()) {
                    Text("Add a category on Budgets before testing.")
                }
                Button(
                    onClick = { onTestFake(fakeDescription) },
                    enabled = model.isReady && !fakeTest.isRunning &&
                        fakeDescription.isNotBlank() && categories.isNotEmpty(),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Test fake transaction")
                }
                fakeTest.error?.let {
                    Text(it, color = MaterialTheme.colorScheme.error)
                }
                fakeTest.rawReply?.let { reply ->
                    Text(
                        "Raw model reply (AI test only):\n$reply",
                        style = MaterialTheme.typography.bodySmall
                    )
                }
                fakeTest.suggestedCategory?.let { category ->
                    Text("Suggested category: $category", style = MaterialTheme.typography.titleMedium)
                }
                fakeTest.elapsedMillis?.let { elapsed ->
                    Text("Elapsed time: ${elapsed} ms")
                }
                if (fakeTest.isRunning) {
                    Text("Running on device…")
                }
            }
        }

        Text("CSV suggestions are drafts. Review and override them before using Save.")
    }
}
