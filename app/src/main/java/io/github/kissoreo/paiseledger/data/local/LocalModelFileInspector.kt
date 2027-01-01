package io.github.kissoreo.paiseledger.data.local

import android.content.Context
import android.content.Intent
import android.database.Cursor
import android.net.Uri
import android.provider.OpenableColumns
import io.github.kissoreo.paiseledger.domain.GgufSignature
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

data class LocalModelFileMetadata(
    val uri: Uri,
    val displayName: String,
    val sizeBytes: Long
)

enum class LocalModelFileErrorKind {
    PERMISSION,
    READ,
    FORMAT,
    LOAD
}

/** A fixed, content-free error suitable for displaying without logging file data. */
class LocalModelFileException(
    val kind: LocalModelFileErrorKind,
    message: String
) : Exception(message) {
    companion object {
        const val PERMISSION_MESSAGE =
            "Permission denied: persistent read access was not granted. " +
                "Choose a GGUF that allows persistent access."
        const val READ_MESSAGE =
            "Could not read the selected model. Check the file and try again."
        const val FORMAT_MESSAGE = "The selected file is not a valid GGUF model."
        const val LOAD_MESSAGE =
            "The GGUF could not be loaded on this device. Try a smaller model or another file."

        fun permission() = LocalModelFileException(
            LocalModelFileErrorKind.PERMISSION,
            PERMISSION_MESSAGE
        )

        fun read() = LocalModelFileException(LocalModelFileErrorKind.READ, READ_MESSAGE)
        fun format() = LocalModelFileException(LocalModelFileErrorKind.FORMAT, FORMAT_MESSAGE)
        fun load() = LocalModelFileException(LocalModelFileErrorKind.LOAD, LOAD_MESSAGE)
    }
}

/** Reads only metadata and the four-byte GGUF signature; it never copies a model. */
class LocalModelFileInspector(private val context: Context) {
    suspend fun inspect(uri: Uri): LocalModelFileMetadata = withContext(Dispatchers.IO) {
        val resolver = context.contentResolver
        try {
            resolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        } catch (error: CancellationException) {
            throw error
        } catch (_: SecurityException) {
            throw LocalModelFileException.permission()
        } catch (_: Exception) {
            throw LocalModelFileException.permission()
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
            } catch (_: SecurityException) {
                throw LocalModelFileException.permission()
            } catch (_: Exception) {
                sizeBytes = -1L
            }
        }
        if (sizeBytes <= 0L) {
            throw LocalModelFileException(
                LocalModelFileErrorKind.READ,
                "The selected model size is unavailable or empty."
            )
        }
        if (sizeBytes > MAX_MODEL_BYTES) {
            throw LocalModelFileException(
                LocalModelFileErrorKind.READ,
                "The selected model is too large. Choose a GGUF no larger than 1 GiB."
            )
        }

        val signature = try {
            val input = resolver.openInputStream(uri)
                ?: throw IOException("No input stream")
            input.use { GgufSignature.readExactly(it) }
        } catch (error: LocalModelFileException) {
            throw error
        } catch (error: CancellationException) {
            throw error
        } catch (_: java.io.EOFException) {
            throw LocalModelFileException(
                LocalModelFileErrorKind.FORMAT,
                "The selected file is too short to be a GGUF model."
            )
        } catch (_: SecurityException) {
            throw LocalModelFileException.permission()
        } catch (_: Exception) {
            throw LocalModelFileException.read()
        }
        if (!GgufSignature.isGguf(signature)) {
            throw LocalModelFileException.format()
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
    }
}
