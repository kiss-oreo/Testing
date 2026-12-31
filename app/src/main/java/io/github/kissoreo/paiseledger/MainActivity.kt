package io.github.kissoreo.paiseledger

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import io.github.kissoreo.paiseledger.ui.MainScreen
import io.github.kissoreo.paiseledger.ui.MainViewModel
import io.github.kissoreo.paiseledger.ui.PaiseLedgerTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            PaiseLedgerTheme {
                val ledgerViewModel: MainViewModel = viewModel()
                val state by ledgerViewModel.uiState.collectAsStateWithLifecycle()
                val csvState by ledgerViewModel.csvImportState.collectAsStateWithLifecycle()
                val modelState by ledgerViewModel.modelState.collectAsStateWithLifecycle()
                val fakeTestState by ledgerViewModel.fakeTestState.collectAsStateWithLifecycle()
                val keywordRules by ledgerViewModel.keywordRules.collectAsStateWithLifecycle()
                val message by ledgerViewModel.message.collectAsStateWithLifecycle()
                val csvPicker = rememberLauncherForActivityResult(
                    contract = ActivityResultContracts.OpenDocument()
                ) { uri ->
                    if (uri != null) {
                        try {
                            val content = contentResolver.openInputStream(uri)?.bufferedReader()
                                ?.use { reader -> readLimited(reader) }
                                ?: throw IllegalArgumentException("Empty file")
                            ledgerViewModel.loadCsv(content)
                        } catch (_: Exception) {
                            // Do not log or display the selected file's financial contents.
                            ledgerViewModel.setCsvImportError(
                                "Could not read the CSV. Choose a file up to 5 MB."
                            )
                        }
                    }
                }
                val modelPicker = rememberLauncherForActivityResult(
                    contract = ActivityResultContracts.OpenDocument()
                ) { uri ->
                    // A null result is a normal picker cancellation; leave the app usable.
                    if (uri != null) ledgerViewModel.selectModel(uri)
                }
                MainScreen(
                    viewModel = ledgerViewModel,
                    state = state,
                    csvState = csvState,
                    modelState = modelState,
                    fakeTestState = fakeTestState,
                    keywordRules = keywordRules,
                    message = message,
                    onPickCsv = { csvPicker.launch(arrayOf("*/*")) },
                    onPickModel = { modelPicker.launch(arrayOf("*/*")) }
                )
            }
        }
    }

    private fun readLimited(reader: java.io.BufferedReader): String {
        val content = StringBuilder()
        val buffer = CharArray(8_192)
        while (true) {
            val count = reader.read(buffer)
            if (count < 0) break
            if (content.length + count > MAX_CSV_CHARACTERS) {
                throw IllegalArgumentException("CSV is too large")
            }
            content.append(buffer, 0, count)
        }
        return content.toString()
    }

    private companion object {
        const val MAX_CSV_CHARACTERS = 5_000_000
    }
}
