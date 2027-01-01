package io.github.kissoreo.paiseledger.data.local

import android.content.Context
import android.net.Uri
import android.os.ParcelFileDescriptor
import dev.ffmpegkit.llama.LlamaConfig
import io.github.kissoreo.paiseledger.domain.CategorySuggestionRules
import java.io.IOException
import org.json.JSONObject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

/**
 * Owns the native model, its inference context, and the read-only SAF descriptor.
 *
 * The native bridge duplicates the already-open descriptor and uses llama.cpp's
 * FILE* loader. It never asks the native engine to reopen a model path and never
 * copies the document into app storage.
 */
class LocalModelManager(context: Context) {
    private val resolver = context.contentResolver
    private var nativeHandle: Long? = null
    private var modelDescriptor: ParcelFileDescriptor? = null
    private var nativeLoggingDisabled = false

    suspend fun load(uri: Uri) {
        ensureNativeLoggingDisabled()
        close()
        val descriptor = withContext(Dispatchers.IO) {
            resolver.openFileDescriptor(uri, "r")
                ?: throw IOException("The selected model could not be opened")
        }
        var handle = 0L
        try {
            // The published wrapper has no native cancellation callback. Keep this
            // critical section non-cancellable so a cancelled coroutine cannot lose
            // a native handle; the caller observes cancellation immediately after it.
            handle = withContext(NonCancellable) {
                withContext(Dispatchers.Default) {
                    nativeLoadModel(
                        descriptor.fd,
                        MODEL_CONFIG.contextSize,
                        MODEL_CONFIG.threads,
                        MODEL_CONFIG.gpuLayers
                    )
                }
            }
            if (handle == 0L) {
                throw LocalModelFileException.load()
            }
            currentCoroutineContext().ensureActive()
            nativeHandle = handle
            modelDescriptor = descriptor
            handle = 0L // Ownership transferred to the manager.
        } catch (error: Throwable) {
            if (handle != 0L) {
                withContext(NonCancellable) {
                    runCatching { nativeReleaseModel(handle) }
                }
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
        System.loadLibrary("llama_jni")
        System.loadLibrary("paise_ledger_privacy")
        System.loadLibrary("paise_ledger_model")
        if (!disableNativeLogging()) {
            throw IllegalStateException("Native logging protection is unavailable")
        }
        nativeLoggingDisabled = true
    }

    private external fun disableNativeLogging(): Boolean
    private external fun nativeLoadModel(
        fd: Int,
        contextSize: Int,
        threads: Int,
        gpuLayers: Int
    ): Long

    private external fun nativeComplete(
        handle: Long,
        prompt: String,
        systemPrompt: String,
        maxTokens: Int,
        temperature: Float,
        topP: Float,
        topK: Int,
        seed: Int
    ): String

    private external fun nativeCompleteCategory(
        handle: Long,
        prompt: String,
        grammar: String,
        maxTokens: Int
    ): String

    private external fun nativeReleaseModel(handle: Long)

    suspend fun complete(prompt: String): String {
        val handle = nativeHandle ?: throw IllegalStateException("Model is not loaded")
        return withContext(NonCancellable) {
            withContext(Dispatchers.Default) {
                val json = nativeComplete(
                    handle,
                    prompt,
                    "",
                    MAX_TOKENS,
                    MODEL_CONFIG.temperature,
                    MODEL_CONFIG.topP,
                    MODEL_CONFIG.topK,
                    MODEL_CONFIG.seed
                )
                nativeText(json)
            }
        }
    }

    /** Runs a chat-templated, category-constrained completion with a bounded reply. */
    suspend fun completeCategory(prompt: String, grammar: String): String {
        val handle = nativeHandle ?: throw IllegalStateException("Model is not loaded")
        return withContext(NonCancellable) {
            withContext(Dispatchers.Default) {
                val json = nativeCompleteCategory(
                    handle,
                    prompt,
                    grammar,
                    CategorySuggestionRules.MAX_REPLY_TOKENS
                )
                nativeText(json)
            }
        }
    }

    /** Bounded completion for a single short category name; response validation is in domain. */
    suspend fun completeCategoryName(prompt: String): String {
        val handle = nativeHandle ?: throw IllegalStateException("Model is not loaded")
        return withContext(NonCancellable) {
            withContext(Dispatchers.Default) {
                val json = nativeComplete(
                    handle,
                    prompt,
                    "",
                    CATEGORY_NAME_MAX_TOKENS,
                    MODEL_CONFIG.temperature,
                    MODEL_CONFIG.topP,
                    MODEL_CONFIG.topK,
                    MODEL_CONFIG.seed
                )
                nativeText(json)
            }
        }
    }

    private fun nativeText(json: String): String {
        val result = JSONObject(json)
        if (result.has("error")) {
            throw IOException("Native inference failed")
        }
        return result.optString("text")
    }

    suspend fun unload() = withContext(Dispatchers.IO) { close() }

    /** Idempotent and safe to call after a failed or cancelled load. */
    fun close() {
        val oldHandle = nativeHandle
        val oldDescriptor = modelDescriptor
        nativeHandle = null
        modelDescriptor = null
        try {
            oldHandle?.let { nativeReleaseModel(it) }
        } finally {
            runCatching { oldDescriptor?.close() }
        }
    }

    private companion object {
        val MODEL_CONFIG = LlamaConfig(
            contextSize = 2_048,
            threads = 2,
            gpuLayers = 0,
            temperature = 0f,
            topP = 1f,
            topK = 1,
            seed = 0
        )
        const val MAX_TOKENS = 512
        const val CATEGORY_NAME_MAX_TOKENS = 32
    }
}
