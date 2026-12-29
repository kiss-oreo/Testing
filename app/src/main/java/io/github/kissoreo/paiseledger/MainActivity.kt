package io.github.kissoreo.paiseledger

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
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
                val message by ledgerViewModel.message.collectAsStateWithLifecycle()
                MainScreen(
                    viewModel = ledgerViewModel,
                    state = state,
                    message = message
                )
            }
        }
    }
}
