package io.github.kissoreo.paiseledger

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import io.github.kissoreo.paiseledger.ui.MainScreen
import io.github.kissoreo.paiseledger.ui.MainViewModel
import io.github.kissoreo.paiseledger.ui.PaiseLedgerTheme
import java.io.ByteArrayOutputStream
import java.io.InputStream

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

                // These are transient dialog values, never preferences or database fields.
                var pendingPdfBytes by remember { mutableStateOf<ByteArray?>(null) }
                var showPdfPassword by remember { mutableStateOf(false) }
                var pdfPassword by remember { mutableStateOf("") }

                fun discardPendingPdf() {
                    pendingPdfBytes?.fill(0.toByte())
                    pendingPdfBytes = null
                    pdfPassword = ""
                    showPdfPassword = false
                }

                val csvPicker = rememberLauncherForActivityResult(
                    contract = ActivityResultContracts.OpenDocument()
                ) { uri ->
                    if (uri != null) {
                        try {
                            val content = contentResolver.openInputStream(uri)?.bufferedReader()
                                ?.use { reader -> readCsvLimited(reader) }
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
                val pdfPicker = rememberLauncherForActivityResult(
                    contract = ActivityResultContracts.OpenDocument()
                ) { uri ->
                    if (uri != null) {
                        try {
                            val bytes = contentResolver.openInputStream(uri)?.use { input ->
                                readPdfLimited(input, MAX_PDF_BYTES)
                            } ?: throw IllegalArgumentException("Empty file")
                            pendingPdfBytes = bytes
                            pdfPassword = ""
                            showPdfPassword = true
                        } catch (_: Exception) {
                            ledgerViewModel.setCsvImportError(
                                "Could not read the PDF. Choose a file up to 10 MB."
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
                    onPickPdf = { pdfPicker.launch(arrayOf("application/pdf", "*/*")) },
                    onPickModel = { modelPicker.launch(arrayOf("*/*")) }
                )

                if (showPdfPassword) {
                    AlertDialog(
                        onDismissRequest = ::discardPendingPdf,
                        title = { Text("Import PDF statement") },
                        text = {
                            Column {
                                Text("Canara, Axis, or PhonePe PDF. The optional password is used only for this import and is not saved.")
                                OutlinedTextField(
                                    value = pdfPassword,
                                    onValueChange = { pdfPassword = it },
                                    label = { Text("PDF password (optional)") },
                                    singleLine = true,
                                    visualTransformation = PasswordVisualTransformation(),
                                    modifier = Modifier.fillMaxWidth()
                                )
                            }
                        },
                        confirmButton = {
                            Button(
                                onClick = {
                                    val bytes = pendingPdfBytes
                                    val passwordChars = pdfPassword.toCharArray()
                                    pendingPdfBytes = null
                                    pdfPassword = ""
                                    showPdfPassword = false
                                    if (bytes != null) {
                                        ledgerViewModel.loadPdf(bytes, passwordChars)
                                    }
                                }
                            ) {
                                Text("Review PDF")
                            }
                        },
                        dismissButton = {
                            TextButton(onClick = ::discardPendingPdf) {
                                Text("Cancel")
                            }
                        }
                    )
                }
            }
        }
    }

    private fun readCsvLimited(reader: java.io.BufferedReader): String {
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

    private fun readPdfLimited(input: InputStream, maxBytes: Int): ByteArray {
        val output = ByteArrayOutputStream()
        val buffer = ByteArray(8_192)
        while (true) {
            val count = input.read(buffer)
            if (count < 0) break
            if (output.size() + count > maxBytes) {
                throw IllegalArgumentException("PDF is too large")
            }
            output.write(buffer, 0, count)
        }
        if (output.size() == 0) throw IllegalArgumentException("Empty PDF")
        return output.toByteArray()
    }

    private companion object {
        const val MAX_CSV_CHARACTERS = 5_000_000
        const val MAX_PDF_BYTES = 10 * 1024 * 1024
    }
}
