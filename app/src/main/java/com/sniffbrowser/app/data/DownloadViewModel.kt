package com.sniffbrowser.app.data

import android.app.Application
import android.content.Intent
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.content.ActivityNotFoundException
import android.widget.Toast
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.io.File
import java.net.URL

data class DownloadSettings(
    val defaultThreads: Int = DownloadPreferences.AUTO_THREADS,
    val speedLimitKbPerSecond: Int = 0,
    val maxConcurrentDownloads: Int = 3,
    val wifiOnly: Boolean = false,
)

class DownloadViewModel(application: Application) : AndroidViewModel(application) {
    private val dao = AppDatabase.get(application).downloadDao()
    private val preferences = DownloadPreferences(application)

    val downloads: StateFlow<List<DownloadEntity>> =
        dao.observeAll().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    private val _speedBytesPerSecond = MutableStateFlow(0L)
    val speedBytesPerSecond: StateFlow<Long> = _speedBytesPerSecond

    private val _settings = MutableStateFlow(readSettings())
    val settings: StateFlow<DownloadSettings> = _settings

    init {
        viewModelScope.launch {
            try {
                val hasWork = dao.observeAll().first().any {
                    it.status == DownloadStatus.QUEUED.name ||
                        it.status == DownloadStatus.DOWNLOADING.name ||
                        it.status == DownloadStatus.SCHEDULED.name
                }
                if (hasWork) sendServiceCommand(DownloadForegroundService.ACTION_START)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                showMessage(error.message ?: "Antrean unduhan tidak dapat dimuat.")
            }
        }
        viewModelScope.launch(Dispatchers.IO) {
            try {
                var previousBytes = 0L
                var previousAt = System.currentTimeMillis()
                while (true) {
                    val current = downloads.value
                        .filter { it.status == DownloadStatus.DOWNLOADING.name }
                        .sumOf { it.downloadedBytes }
                    val now = System.currentTimeMillis()
                    _speedBytesPerSecond.value =
                        ((current - previousBytes).coerceAtLeast(0) * 1000 /
                            (now - previousAt).coerceAtLeast(1))
                    previousBytes = current
                    previousAt = now
                    delay(500)
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                showMessage(error.message ?: "Kecepatan unduhan tidak dapat diperbarui.")
            }
        }
    }

    fun addDownload(
        rawUrl: String,
        threadCount: Int = preferences.defaultThreads,
        scheduledTimeMillis: Long? = null,
        referer: String? = null,
        origin: String? = null,
        userAgent: String? = null,
        cookie: String? = null,
        audioUrl: String? = null,
        pageTitle: String? = null,
        onError: (String) -> Unit = { showMessage(it) },
    ) {
        val normalized = rawUrl.trim()
        val parsed = runCatching { URL(normalized) }.getOrNull()
        if (parsed == null || parsed.protocol !in setOf("http", "https") || parsed.host.isNullOrBlank()) {
            reportError(onError, "Masukkan URL HTTP atau HTTPS yang valid.")
            return
        }
        val normalizedAudioUrl = audioUrl?.trim()
        if (normalizedAudioUrl != null) {
            val audioParsed = runCatching { URL(normalizedAudioUrl) }.getOrNull()
            if (audioParsed == null || audioParsed.protocol !in setOf("http", "https") ||
                audioParsed.host.isNullOrBlank()
            ) {
                reportError(onError, "URL stream audio tidak valid.")
                return
            }
        }
        viewModelScope.launch {
            try {
                val urlName = parsed.path.substringAfterLast('/').takeIf(String::isNotBlank)
                val urlExtension = urlName?.substringAfterLast('.', "")?.takeIf {
                    it.isNotBlank() && it.length <= 8 && !it.contains('/')
                }
                val googleVideoAudio = parsed.host.endsWith(".googlevideo.com", ignoreCase = true) &&
                    Uri.parse(normalized).getQueryParameter("itag")
                        ?.let { it in setOf("139", "140", "141") } == true
                val forceMp4 = normalizedAudioUrl != null ||
                    normalized.contains(".m3u8", ignoreCase = true) ||
                    parsed.path.endsWith(".mpd", ignoreCase = true) ||
                    (parsed.host.endsWith(".googlevideo.com", ignoreCase = true) && !googleVideoAudio)
                val extension = when {
                    forceMp4 -> "mp4"
                    googleVideoAudio -> "m4a"
                    else -> urlExtension
                }
                val cleanTitle = pageTitle
                    ?.replace(Regex("[\\\\/:*?\"<>|\\p{Cntrl}]"), " ")
                    ?.trim()
                    ?.take(120)
                    ?.takeIf(String::isNotBlank)
                val filename = if (cleanTitle != null) {
                    val base = cleanTitle.substringBeforeLast('.', cleanTitle)
                    if (extension != null) "$base.$extension" else base
                } else if (normalizedAudioUrl != null || forceMp4) {
                    (urlName?.substringBeforeLast('.', urlName) ?: "download") + ".mp4"
                } else {
                    urlName ?: "download"
                }
                val scheduled = scheduledTimeMillis?.takeIf { it > System.currentTimeMillis() }
                val item = DownloadEntity(
                    fileName = filename,
                    url = normalized,
                    referer = referer,
                    origin = origin,
                    userAgent = userAgent,
                    cookie = cookie,
                    audioUrl = normalizedAudioUrl,
                    status = if (scheduled != null) {
                        DownloadStatus.SCHEDULED.name
                    } else {
                        DownloadStatus.QUEUED.name
                    },
                    category = categoryFor(filename).name,
                    threadCount = threadCount.coerceIn(0, 16),
                    scheduledTimeMillis = scheduled,
                )
                dao.insert(item)
                DownloadForegroundService.command(getApplication(), DownloadForegroundService.ACTION_START)
            } catch (exception: Exception) {
                if (exception is CancellationException) throw exception
                reportError(onError, exception.message ?: "Unduhan tidak dapat dimulai.")
            }
        }
    }

    fun pause(id: Long) = sendServiceCommand(DownloadForegroundService.ACTION_PAUSE, id)

    fun resume(id: Long) = sendServiceCommand(DownloadForegroundService.ACTION_RESUME, id)

    fun retry(id: Long) = sendServiceCommand(DownloadForegroundService.ACTION_RETRY, id)

    fun pauseAll() = sendServiceCommand(DownloadForegroundService.ACTION_PAUSE_ALL)

    fun resumeAll() = sendServiceCommand(DownloadForegroundService.ACTION_RESUME_ALL)

    fun updateLink(id: Long, newUrl: String, onError: (String) -> Unit = { showMessage(it) }) {
        val normalized = newUrl.trim()
        val parsed = runCatching { URL(normalized) }.getOrNull()
        if (parsed == null || parsed.protocol !in setOf("http", "https") || parsed.host.isNullOrBlank()) {
            reportError(onError, "Masukkan URL HTTP atau HTTPS yang valid.")
            return
        }
        sendServiceCommand(
            DownloadForegroundService.ACTION_UPDATE_LINK,
            id,
            normalized,
        )
    }

    fun delete(id: Long, alsoDeleteFile: Boolean) {
        sendServiceCommand(
            DownloadForegroundService.ACTION_DELETE,
            id,
            deleteFile = alsoDeleteFile,
        )
    }

    fun openFile(item: DownloadEntity) {
        try {
            val savedPath = item.savePath ?: run {
                showMessage("File unduhan tidak ditemukan.")
                return
            }
            val app = getApplication<Application>()
            if (savedPath.startsWith("content:")) {
                openUri(Uri.parse(savedPath), item.fileName)
                return
            }
            val file = File(savedPath)
            if (!file.exists()) {
                showMessage("File unduhan tidak ditemukan.")
                return
            }
            MediaScannerConnection.scanFile(app, arrayOf(file.absolutePath), null) { _, uri ->
                if (uri != null) openUri(uri, item.fileName)
                else showMessage("File belum tersedia untuk dibuka.")
            }
        } catch (error: Exception) {
            showMessage(error.message ?: "File unduhan tidak dapat dibuka.")
        }
    }

    fun updateSettings(settings: DownloadSettings) {
        try {
            preferences.defaultThreads = settings.defaultThreads
            preferences.speedLimitKbPerSecond = settings.speedLimitKbPerSecond
            preferences.maxConcurrentDownloads = settings.maxConcurrentDownloads
            preferences.wifiOnly = settings.wifiOnly
            _settings.value = readSettings()
        } catch (error: Exception) {
            showMessage(error.message ?: "Pengaturan unduhan tidak dapat disimpan.")
        }
    }

    private fun sendServiceCommand(
        action: String,
        id: Long? = null,
        url: String? = null,
        deleteFile: Boolean = false,
    ) {
        try {
            DownloadForegroundService.command(
                getApplication(),
                action,
                id,
                url,
                booleanValue = deleteFile,
            )
        } catch (error: Exception) {
            showMessage(error.message ?: "Perintah unduhan tidak dapat dijalankan.")
        }
    }

    private fun openUri(uri: Uri, filename: String) {
        val app = getApplication<Application>()
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, mimeType(filename))
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        try {
            if (intent.resolveActivity(app.packageManager) == null) {
                showMessage("Tidak ada aplikasi yang dapat membuka file ini.")
            } else {
                app.startActivity(intent)
            }
        } catch (_: ActivityNotFoundException) {
            showMessage("Tidak ada aplikasi yang dapat membuka file ini.")
        } catch (error: SecurityException) {
            showMessage(error.message ?: "Izin untuk membuka file ditolak.")
        }
    }

    private fun showMessage(message: String) {
        Handler(Looper.getMainLooper()).post {
            Toast.makeText(getApplication<Application>(), message, Toast.LENGTH_LONG).show()
        }
    }

    private fun reportError(onError: (String) -> Unit, message: String) {
        try {
            onError(message)
        } catch (_: Exception) {
            showMessage(message)
        }
    }

    private fun readSettings() = DownloadSettings(
        defaultThreads = preferences.defaultThreads,
        speedLimitKbPerSecond = preferences.speedLimitKbPerSecond,
        maxConcurrentDownloads = preferences.maxConcurrentDownloads,
        wifiOnly = preferences.wifiOnly,
    )

    private fun categoryFor(fileName: String): DownloadCategory = when {
        fileName.matches(Regex("(?i).*\\.(mp4|mkv|webm|mov|avi|m4v)$")) -> DownloadCategory.VIDEOS
        fileName.matches(Regex("(?i).*\\.(mp3|m4a|aac|ogg|wav|flac)$")) -> DownloadCategory.AUDIO
        fileName.matches(Regex("(?i).*\\.(pdf|docx?|pptx?|xlsx?|txt|zip)$")) -> DownloadCategory.DOCUMENTS
        else -> DownloadCategory.OTHERS
    }

    private fun mimeType(filename: String): String = when {
        filename.endsWith(".pdf", ignoreCase = true) -> "application/pdf"
        filename.matches(Regex("(?i).*\\.(mp4|mkv|webm|mov|avi)$")) -> "video/*"
        filename.matches(Regex("(?i).*\\.(mp3|m4a|aac|ogg|wav|flac)$")) -> "audio/*"
        else -> "*/*"
    }

    companion object {
        const val STATUS_DOWNLOADING = "DOWNLOADING"
        const val STATUS_COMPLETE = "COMPLETED"
        const val STATUS_FAILED = "FAILED"
    }
}
