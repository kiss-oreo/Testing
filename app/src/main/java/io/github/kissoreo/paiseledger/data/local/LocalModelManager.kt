package io.github.kissoreo.paiseledger.data.local

import android.content.Context
import android.net.Uri
import android.os.ParcelFileDescriptor
import dev.ffmpegkit.llama.Llama
import dev.ffmpegkit.llama.LlamaConfig
import dev.ffmpegkit.llama.LlamaModel
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

/**
 * Owns the native model and its read-only descriptor.
 *
 * llama.cpp's Android API accepts a filesystem path. `/proc/self/fd/N` is a path to
 * the already selected document, not a copy. Keeping the descriptor open for the
 * lifetime of the native model also keeps the original document alive while it loads.
 */
class LocalModelManager(context: Context) {
    private val resolver = context.contentResolver
    private var model: LlamaModel? = null
    private var modelDescriptor: ParcelFileDescriptor? = null
    private var nativeLoggingDisabled = false

    suspend fun load(uri: Uri) {
        ensureNativeLoggingDisabled()
        close()
        val descriptor = withContext(Dispatchers.IO) {
            resolver.openFileDescriptor(uri, "r")
                ?: throw IOException("The selected model could not be opened")
        }
        var loaded: LlamaModel? = null
        try {
            val path = "/proc/self/fd/${descriptor.fd}"
            // The published wrapper has no native cancellation callback. Keep this
            // critical section non-cancellable so a cancelled coroutine cannot lose
            // a native handle; the caller observes cancellation immediately after it.
            loaded = withContext(NonCancellable) {
                Llama.loadModel(path, MODEL_CONFIG)
            }
            currentCoroutineContext().ensureActive()
            modelDescriptor = descriptor
            model = loaded
        } catch (error: Throwable) {
            loaded?.let { candidate ->
                withContext(NonCancellable) { Llama.releaseModel(candidate) }
            }
            withContext(NonCancellable) { runCatching { descriptor.close() } }
            throw error
        }
    }

    @Synchronized
    private fun ensureNativeLoggingDisabled() {
        if (nativeLoggingDisabled) return
        // Load dependencies in the same order as the published wrapper. Failure is
        // deliberately fatal to model loading, never a fallback to noisy logging.
        for (library in listOf("ggml-base", "ggml-cpu", "ggml", "llama")) {
            runCatching { System.loadLibrary(library) }
        }
        System.loadLibrary("paise_ledger_privacy")
        if (!disableNativeLogging()) {
            throw IllegalStateException("Native logging protection is unavailable")
        }
        nativeLoggingDisabled = true
    }

    private external fun disableNativeLogging(): Boolean

    suspend fun complete(prompt: String): String {
        val current = model ?: throw IllegalStateException("Model is not loaded")
        return withContext(NonCancellable) {
            Llama.complete(current, prompt, maxTokens = MAX_TOKENS).text
        }
    }

    suspend fun unload() = withContext(Dispatchers.IO) { close() }

    /** Idempotent and safe to call after a failed or cancelled load. */
    fun close() {
        val oldModel = model
        val oldDescriptor = modelDescriptor
        model = null
        modelDescriptor = null
        try {
            oldModel?.let { Llama.releaseModel(it) }
        } finally {
            runCatching { oldDescriptor?.close() }
        }
    }

    private companion object {
        val MODEL_CONFIG = LlamaConfig(
            contextSize = 4_096,
            threads = 2,
            gpuLayers = 0,
            temperature = 0f,
            topP = 1f,
            topK = 1,
            seed = 0
        )
        const val MAX_TOKENS = 512
    }
}
