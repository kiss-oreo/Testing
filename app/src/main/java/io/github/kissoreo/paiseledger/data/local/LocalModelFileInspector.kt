package io.github.kissoreo.paiseledger.data.local

import android.content.Context
import android.content.Intent
import android.database.Cursor
import android.net.Uri
import android.provider.OpenableColumns
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

data class LocalModelFileMetadata(
    val uri: Uri,
    val displayName: String,
    val sizeBytes: Long
)

class LocalModelFileException(message: String) : Exception(message)

/** Reads only metadata and the four-byte GGUF signature; it never copies a model. */
class LocalModelFileInspector(private val context: Context) {
    suspend fun inspect(uri: Uri): LocalModelFileMetadata = withContext(Dispatchers.IO) {
        val resolver = context.contentResolver
        try {
            resolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        } catch (_: SecurityException) {
            throw LocalModelFileException(
                "This file does not allow persistent read access. Choose another GGUF."
            )
        } catch (_: Exception) {
            throw LocalModelFileException(
                "This file does not allow persistent read access. Choose another GGUF."
            )
        }

        var displayName = "GGUF model"
        var sizeBytes = -1L
        try {
            resolver.query(
                uri,
                arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE),
                null,
                null,
                null
            )?.use { cursor ->
                displayName = cursor.stringOrNull(OpenableColumns.DISPLAY_NAME)
                    ?.trim()
                    ?.takeIf { it.isNotEmpty() }
                    ?: displayName
                sizeBytes = cursor.longOrNull(OpenableColumns.SIZE) ?: -1L
            }
        } catch (_: Exception) {
            // Some document providers do not implement metadata queries. The descriptor
            // length and signature below still let us validate without copying.
        }

        if (sizeBytes <= 0L) {
            try {
                sizeBytes = resolver.openAssetFileDescriptor(uri, "r")?.use { it.length } ?: -1L
            } catch (_: Exception) {
                sizeBytes = -1L
            }
        }
        if (sizeBytes <= 0L) {
            throw LocalModelFileException("The selected model size is unavailable or empty.")
        }
        if (sizeBytes > MAX_MODEL_BYTES) {
            throw LocalModelFileException(
                "The selected model is too large. Choose a GGUF no larger than 1 GiB."
            )
        }

        try {
            val signature = resolver.openInputStream(uri)?.use { input ->
                input.readNBytes(GGUF_SIGNATURE.size)
            } ?: throw IOException("No input stream")
            if (!signature.contentEquals(GGUF_SIGNATURE)) {
                throw LocalModelFileException("The selected file is not a GGUF model.")
            }
        } catch (error: LocalModelFileException) {
            throw error
        } catch (_: Exception) {
            throw LocalModelFileException("Could not read the selected model. Choose another file.")
        }

        return@withContext LocalModelFileMetadata(uri, displayName, sizeBytes)
    }

    private fun Cursor.stringOrNull(column: String): String? {
        val index = getColumnIndex(column)
        return if (index >= 0 && !isNull(index)) getString(index) else null
    }

    private fun Cursor.longOrNull(column: String): Long? {
        val index = getColumnIndex(column)
        return if (index >= 0 && !isNull(index)) getLong(index) else null
    }

    private companion object {
        const val MAX_MODEL_BYTES = 1_073_741_824L // 1 GiB
        val GGUF_SIGNATURE = byteArrayOf(0x47, 0x47, 0x55, 0x46) // GGUF
    }
}
