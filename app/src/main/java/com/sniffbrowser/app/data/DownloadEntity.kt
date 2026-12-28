package com.sniffbrowser.app.data

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "downloads")
data class DownloadEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val url: String,
    val title: String,
    val category: String,
    val status: String,
    val downloadManagerId: Long,
    val bytesDownloaded: Long = 0,
    val totalBytes: Long = -1,
    val createdAt: Long = System.currentTimeMillis(),
)
