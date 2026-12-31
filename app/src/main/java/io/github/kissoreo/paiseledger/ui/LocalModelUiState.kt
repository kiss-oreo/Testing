package io.github.kissoreo.paiseledger.ui

import android.net.Uri

enum class LocalModelStatus(val label: String) {
    NOT_SELECTED("not selected"),
    LOADING("loading"),
    READY("ready"),
    ERROR("error")
}

data class LocalModelUiState(
    val uri: Uri? = null,
    val fileName: String = "",
    val sizeBytes: Long = 0L,
    val status: LocalModelStatus = LocalModelStatus.NOT_SELECTED,
    val selectionValid: Boolean = false,
    val isLoaded: Boolean = false,
    val isBusy: Boolean = false,
    val isCancelling: Boolean = false,
    val operation: String? = null,
    val error: String? = null,
    val diagnostic: String? = null
) {
    val canLoad: Boolean
        get() = uri != null && selectionValid && !isLoaded && !isBusy

    val canUnload: Boolean
        get() = isLoaded && !isBusy

    val canRemove: Boolean
        get() = uri != null && !isLoaded && !isBusy

    val canCancel: Boolean
        get() = isBusy && !isCancelling && operation != "Unloading model"

    val isReady: Boolean
        get() = status == LocalModelStatus.READY && isLoaded && !isBusy
}

data class FakeTransactionTestState(
    val isRunning: Boolean = false,
    val suggestedCategory: String? = null,
    val elapsedMillis: Long? = null,
    val error: String? = null,
    /** Raw reply is displayed only in the AI fake-transaction test card. */
    val rawReply: String? = null
)
