package com.helium.assistant.llm

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL

object ModelManager {
    // Plain base model for Phase 2 testing (free, unsloth Q4_K_M GGUF)
    const val BASE_MODEL_FILENAME = "Qwen3.5-2B-Q4_K_M.gguf"
    const val BASE_MODEL_URL =
        "https://huggingface.co/unsloth/Qwen3.5-2B-GGUF/resolve/main/Qwen3.5-2B-Q4_K_M.gguf"

    fun modelsDir(context: Context): File {
        val dir = File(context.filesDir, "models")
        if (!dir.exists()) dir.mkdirs()
        return dir
    }

    fun listModels(context: Context): List<File> =
        modelsDir(context).listFiles { f -> f.isFile && f.name.endsWith(".gguf", ignoreCase = true) }
            ?.sortedBy { it.name }
            ?: emptyList()

    suspend fun importModelFromUri(
        context: Context,
        uri: Uri,
        onProgress: (Float) -> Unit
    ): Result<File> = withContext(Dispatchers.IO) {
        try {
            val resolver = context.contentResolver
            var displayName = "helium_custom.gguf"
            var totalBytes = -1L

            resolver.query(uri, null, null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    val sizeIdx = cursor.getColumnIndex(OpenableColumns.SIZE)
                    if (nameIdx >= 0) displayName = cursor.getString(nameIdx) ?: displayName
                    if (sizeIdx >= 0) totalBytes = cursor.getLong(sizeIdx)
                }
            }
            if (!displayName.endsWith(".gguf", ignoreCase = true)) {
                displayName += ".gguf"
            }

            val dest = File(modelsDir(context), displayName)
            val tmp = File(modelsDir(context), "$displayName.part")

            resolver.openInputStream(uri)?.use { input ->
                FileOutputStream(tmp).use { output ->
                    val buf = ByteArray(1024 * 1024)
                    var copied = 0L
                    while (true) {
                        val read = input.read(buf)
                        if (read <= 0) break
                        output.write(buf, 0, read)
                        copied += read
                        if (totalBytes > 0) {
                            onProgress((copied.toFloat() / totalBytes).coerceIn(0f, 1f))
                        }
                    }
                }
            } ?: return@withContext Result.failure(IllegalStateException("Cannot open selected file"))

            if (dest.exists()) dest.delete()
            tmp.renameTo(dest)
            onProgress(1f)
            Result.success(dest)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun downloadBaseModel(
        context: Context,
        onProgress: (Float, String) -> Unit
    ): Result<File> = withContext(Dispatchers.IO) {
        val dest = File(modelsDir(context), BASE_MODEL_FILENAME)
        val tmp = File(modelsDir(context), "$BASE_MODEL_FILENAME.part")
        var conn: HttpURLConnection? = null
        try {
            var currentUrl = BASE_MODEL_URL
            var redirects = 0
            while (redirects < 5) {
                conn = (URL(currentUrl).openConnection() as HttpURLConnection).apply {
                    instanceFollowRedirects = false
                    connectTimeout = 20_000
                    readTimeout = 30_000
                }
                val code = conn.responseCode
                if (code in 300..399) {
                    val loc = conn.getHeaderField("Location") ?: break
                    conn.disconnect()
                    currentUrl = loc
                    redirects++
                } else {
                    break
                }
            }
            val activeConn = conn ?: return@withContext Result.failure(IllegalStateException("No connection"))
            if (activeConn.responseCode !in 200..299) {
                return@withContext Result.failure(RuntimeException("HTTP ${activeConn.responseCode}"))
            }
            val total = activeConn.contentLengthLong
            activeConn.inputStream.use { input ->
                FileOutputStream(tmp).use { output ->
                    val buf = ByteArray(256 * 1024)
                    var downloaded = 0L
                    while (true) {
                        val read = input.read(buf)
                        if (read <= 0) break
                        output.write(buf, 0, read)
                        downloaded += read
                        val mb = downloaded / (1024f * 1024f)
                        val progress = if (total > 0) (downloaded.toFloat() / total).coerceIn(0f, 1f) else 0f
                        onProgress(progress, "%.1f MB".format(mb))
                    }
                }
            }
            if (dest.exists()) dest.delete()
            tmp.renameTo(dest)
            Result.success(dest)
        } catch (e: Exception) {
            if (tmp.exists()) tmp.delete()
            Result.failure(e)
        } finally {
            conn?.disconnect()
        }
    }
}
