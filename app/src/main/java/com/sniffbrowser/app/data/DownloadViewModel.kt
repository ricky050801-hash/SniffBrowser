package com.sniffbrowser.app.data

import android.app.Application
import android.app.DownloadManager
import android.net.Uri
import android.os.Environment
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class DownloadViewModel(application: Application) : AndroidViewModel(application) {
    private val downloadManager =
        application.getSystemService(DownloadManager::class.java)
    private val dao = AppDatabase.get(application).downloadDao()

    val downloads: StateFlow<List<DownloadEntity>> =
        dao.observeAll().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    private val _speedBytesPerSecond = MutableStateFlow(0L)
    val speedBytesPerSecond: StateFlow<Long> = _speedBytesPerSecond

    init {
        viewModelScope.launch(Dispatchers.IO) {
            val previousBytes = mutableMapOf<Long, Long>()
            while (true) {
                var speed = 0L
                downloads.value.filter { it.status == STATUS_DOWNLOADING }.forEach { item ->
                    val cursor = downloadManager.query(
                        DownloadManager.Query().setFilterById(item.downloadManagerId),
                    )
                    cursor.use {
                        if (it.moveToFirst()) {
                            val statusIndex =
                                it.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS)
                            val bytesIndex =
                                it.getColumnIndexOrThrow(DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR)
                            val totalIndex =
                                it.getColumnIndexOrThrow(DownloadManager.COLUMN_TOTAL_SIZE_BYTES)
                            val bytes = it.getLong(bytesIndex)
                            val total = it.getLong(totalIndex)
                            val status = when (it.getInt(statusIndex)) {
                                DownloadManager.STATUS_SUCCESSFUL -> STATUS_COMPLETE
                                DownloadManager.STATUS_FAILED -> STATUS_FAILED
                                else -> STATUS_DOWNLOADING
                            }
                            speed += (bytes - (previousBytes[item.downloadManagerId] ?: bytes))
                                .coerceAtLeast(0)
                            previousBytes[item.downloadManagerId] = bytes
                            if (item.bytesDownloaded != bytes || item.totalBytes != total ||
                                item.status != status
                            ) {
                                dao.update(item.copy(bytesDownloaded = bytes, totalBytes = total, status = status))
                            }
                        }
                    }
                }
                _speedBytesPerSecond.value = speed
                delay(1_000)
            }
        }
    }

    fun addDownload(rawUrl: String, onError: (String) -> Unit) {
        val uri = runCatching { Uri.parse(rawUrl.trim()) }.getOrNull()
        if (uri?.scheme !in setOf("http", "https") || uri?.host.isNullOrBlank()) {
            onError("Masukkan URL HTTP atau HTTPS yang valid.")
            return
        }
        val safeUri = uri ?: return
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val fileName = safeUri.lastPathSegment?.takeIf(String::isNotBlank) ?: "download"
                val request = DownloadManager.Request(safeUri)
                    .setTitle(fileName)
                    .setDescription(safeUri.host)
                    .setNotificationVisibility(
                        DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED,
                    )
                    .setDestinationInExternalPublicDir(
                        Environment.DIRECTORY_DOWNLOADS,
                        "Sniff Browser/$fileName",
                    )
                val id = downloadManager.enqueue(request)
                dao.insert(
                    DownloadEntity(
                        url = safeUri.toString(),
                        title = fileName,
                        category = categoryFor(fileName),
                        status = STATUS_DOWNLOADING,
                        downloadManagerId = id,
                    ),
                )
            } catch (exception: Exception) {
                onError(exception.message ?: "Unduhan tidak dapat dimulai.")
            }
        }
    }

    private fun categoryFor(fileName: String): String = when {
        fileName.matches(Regex("(?i).*\\.(mp4|mkv|webm|mov|avi)$")) -> "Video"
        fileName.matches(Regex("(?i).*\\.(mp3|m4a|aac|ogg|wav|flac)$")) -> "Audio"
        fileName.matches(Regex("(?i).*\\.(pdf|docx?|pptx?|xlsx?|txt|zip)$")) -> "Dokumen"
        else -> "File"
    }

    companion object {
        const val STATUS_DOWNLOADING = "Mengunduh"
        const val STATUS_COMPLETE = "Selesai"
        const val STATUS_FAILED = "Gagal"
    }
}
