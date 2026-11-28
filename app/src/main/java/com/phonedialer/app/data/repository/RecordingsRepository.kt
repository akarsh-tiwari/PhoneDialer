package com.phonedialer.app.data.repository

import android.content.Context
import android.media.MediaMetadataRetriever
import android.os.Environment
import com.phonedialer.app.data.model.RecordingItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

class RecordingsRepository(private val context: Context) {

    fun getRecordingsDir(): File {
        val dir = context.getExternalFilesDir(Environment.DIRECTORY_RECORDINGS)
            ?: File(context.filesDir, "Recordings")
        if (!dir.exists()) dir.mkdirs()
        return dir
    }

    suspend fun getAllRecordings(): List<RecordingItem> = withContext(Dispatchers.IO) {
        val dir = getRecordingsDir()
        val files = dir.listFiles { file ->
            file.isFile && (
                file.extension.equals("m4a", true) ||
                    file.extension.equals("wav", true) ||
                    file.extension.equals("mp3", true) ||
                    file.extension.equals("3gp", true)
                )
        }?.sortedByDescending { it.lastModified() } ?: emptyList()

        files.map { file ->
            val durationMs = extractDuration(file)
            val baseName = file.nameWithoutExtension
            val parts = baseName.split("__")
            val displayName = parts.getOrNull(0)?.replace('_', ' ') ?: baseName
            val phoneNumber = parts.getOrNull(1) ?: ""

            RecordingItem(
                file = file,
                displayName = displayName,
                phoneNumber = phoneNumber,
                timestampMillis = file.lastModified(),
                durationMillis = durationMs,
                sizeBytes = file.length()
            )
        }
    }

    private fun extractDuration(file: File): Long {
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(file.absolutePath)
            retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
        } catch (_: Exception) {
            0L
        } finally {
            runCatching { retriever.release() }
        }
    }

    suspend fun deleteRecording(file: File): Boolean = withContext(Dispatchers.IO) {
        runCatching { file.delete() }.getOrDefault(false)
    }

    suspend fun renameRecording(file: File, newBaseName: String): Boolean = withContext(Dispatchers.IO) {
        val sanitized = newBaseName.trim().replace(Regex("[^a-zA-Z0-9 _\\-+]"), "")
        if (sanitized.isBlank()) return@withContext false
        val target = File(file.parentFile, "$sanitized.${file.extension}")
        if (target.exists()) return@withContext false
        runCatching { file.renameTo(target) }.getOrDefault(false)
    }
}
