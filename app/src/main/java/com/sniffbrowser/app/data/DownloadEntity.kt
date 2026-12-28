package com.sniffbrowser.app.data

import androidx.room.Entity
import androidx.room.PrimaryKey

enum class DownloadStatus {
    QUEUED,
    DOWNLOADING,
    PAUSED,
    COMPLETED,
    FAILED,
    SCHEDULED,
}

enum class DownloadCategory {
    VIDEOS,
    AUDIO,
    DOCUMENTS,
    OTHERS,
}

@Entity(tableName = "downloads")
data class DownloadEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val fileName: String,
    val url: String,
    val referer: String? = null,
    val origin: String? = null,
    val userAgent: String? = null,
    val cookie: String? = null,
    val audioUrl: String? = null,
    val savePath: String? = null,
    val totalBytes: Long = -1,
    val downloadedBytes: Long = 0,
    val status: String = DownloadStatus.QUEUED.name,
    val category: String = DownloadCategory.OTHERS.name,
    val threadCount: Int = 4,
    val supportsRange: Boolean = false,
    val segmentProgressJson: String = "[]",
    val errorMessage: String? = null,
    val createdAt: Long = System.currentTimeMillis(),
    val scheduledTimeMillis: Long? = null,
)
