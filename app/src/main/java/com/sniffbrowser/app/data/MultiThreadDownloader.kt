package com.sniffbrowser.app.data

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.Dispatchers
import okhttp3.Call
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.net.URLDecoder
import java.nio.ByteBuffer
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

class MultiThreadDownloader(
    private val context: Context,
    private val preferences: DownloadPreferences,
    private val onProgress: suspend (DownloadEntity) -> Unit,
) {
    private val client = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    suspend fun download(initial: DownloadEntity) = withContext(Dispatchers.IO) {
        if (initial.audioUrl != null || initial.url.contains(".m3u8", ignoreCase = true) ||
            initial.url.contains(".mpd", ignoreCase = true)
        ) {
            downloadWithFfmpeg(initial)
            return@withContext
        }
        val metadata = inspect(initial)
        val fileName = sanitizeFileName(metadata.fileName ?: initial.fileName)
        val threads = when {
            !metadata.supportsRange || metadata.totalBytes <= MULTI_THREAD_THRESHOLD -> 1
            initial.threadCount == DownloadPreferences.AUTO_THREADS -> 6
            else -> initial.threadCount.coerceIn(1, 16)
        }
        val current = initial.copy(
            fileName = fileName,
            category = categoryFor(fileName),
            totalBytes = metadata.totalBytes,
            supportsRange = metadata.supportsRange,
            threadCount = threads,
            errorMessage = null,
        )
        val target = DownloadTarget(context, fileName, current.savePath)
        var savedPath = target.path
        var totalBytes = metadata.totalBytes
        val positions = if (initial.supportsRange && metadata.supportsRange) {
            readPositions(initial.segmentProgressJson, threads)
        } else {
            MutableList(1) { 0L }
        }
        if (!metadata.supportsRange || threads == 1) {
            positions[0] = if (!metadata.supportsRange) 0L else positions.firstOrNull() ?: 0L
        }

        try {
            target.open().use { file ->
                if (target.usedMediaStoreFallback) positions.fill(0L)
                if (metadata.supportsRange && totalBytes > 0) file.setLength(totalBytes)
                else if (!metadata.supportsRange) file.setLength(0)
                savedPath = target.path
                onProgress(
                    current.copy(
                        savePath = savedPath,
                        totalBytes = totalBytes,
                        downloadedBytes = positions.sum(),
                        status = DownloadStatus.DOWNLOADING.name,
                        segmentProgressJson = positions.toJson(),
                    ),
                )
                val channel = file.channel
                val activeCalls = ConcurrentHashMap.newKeySet<Call>()
                val job = currentCoroutineContext()[Job]
                val cancellation = job?.invokeOnCompletion { cause ->
                    if (cause is CancellationException) activeCalls.forEach(Call::cancel)
                }
                val progressMutex = Mutex()
                var lastReportedAt = 0L

                suspend fun report(force: Boolean = false) {
                    progressMutex.withLock {
                        val now = System.currentTimeMillis()
                        if (force || now - lastReportedAt >= REPORT_INTERVAL_MS) {
                            lastReportedAt = now
                            savedPath = target.path
                            onProgress(
                                current.copy(
                                    savePath = savedPath,
                                    totalBytes = totalBytes,
                                    downloadedBytes = positions.sum(),
                                    status = DownloadStatus.DOWNLOADING.name,
                                    segmentProgressJson = positions.toJson(),
                                ),
                            )
                        }
                    }
                }

                try {
                    val count = if (threads > 1) threads else 1
                    coroutineScope {
                        val segments = (0 until count).toList()
                        val jobs: List<Job> = segments.map { index ->
                            launch(Dispatchers.IO) {
                                val segmentStart =
                                    if (count == 1) 0L else metadata.totalBytes * index / count
                                val segmentEnd =
                                    if (count == 1) metadata.totalBytes - 1
                                    else metadata.totalBytes * (index + 1) / count - 1
                                val segmentLength = (segmentEnd - segmentStart + 1).coerceAtLeast(0)
                                var position = positions.getOrElse(index) { 0L }
                                    .coerceIn(0L, segmentLength)
                                if (metadata.totalBytes > 0 && position >= segmentLength) return@launch
                                val call = client.newCall(
                                    requestFor(current).apply {
                                        if (metadata.supportsRange && metadata.totalBytes > 0) {
                                            header("Range", "bytes=${segmentStart + position}-$segmentEnd")
                                        }
                                    }.build(),
                                )
                                activeCalls.add(call)
                                try {
                                    call.execute().use { response ->
                                        check(response.isSuccessful) { "HTTP ${response.code}" }
                                        if (metadata.supportsRange && metadata.totalBytes > 0) {
                                            check(response.code == 206) {
                                                "Server stopped honoring byte ranges"
                                            }
                                        }
                                        val body = response.body ?: error("Respons server kosong")
                                        val input = body.byteStream()
                                        val buffer = ByteArray(BUFFER_SIZE)
                                        while (true) {
                                            currentCoroutineContext().ensureActive()
                                            val read = input.read(buffer)
                                            if (read < 0) break
                                            if (read == 0) continue
                                            GlobalSpeedLimiter.acquire(
                                                read,
                                                preferences.speedLimitKbPerSecond,
                                            )
                                            val byteBuffer = ByteBuffer.wrap(buffer, 0, read)
                                            var writePosition = segmentStart + position
                                            while (byteBuffer.hasRemaining()) {
                                                val written = channel.write(byteBuffer, writePosition)
                                                writePosition += written
                                            }
                                            position += read
                                            positions[index] = position
                                            if (metadata.supportsRange && metadata.totalBytes > 0) {
                                                check(position <= segmentLength) {
                                                    "Server returned more bytes than requested"
                                                }
                                            } else if (metadata.totalBytes <= 0) {
                                                totalBytes = positions.sum()
                                            }
                                            report()
                                        }
                                    }
                                    if (metadata.totalBytes > 0) {
                                        check(position == segmentLength) {
                                            "Unduhan terputus sebelum selesai"
                                        }
                                    }
                                } finally {
                                    activeCalls.remove(call)
                                }
                            }
                        }
                        jobs.forEach { it.join() }
                    }
                    report(force = true)
                } finally {
                    cancellation?.dispose()
                    activeCalls.forEach(Call::cancel)
                }
            }
        } finally {
            target.close()
        }
        target.finish()
        onProgress(
            current.copy(
                savePath = savedPath,
                totalBytes = totalBytes,
                downloadedBytes = positions.sum(),
                status = DownloadStatus.COMPLETED.name,
                segmentProgressJson = positions.toJson(),
                errorMessage = null,
            ),
        )
    }

    private suspend fun inspect(item: DownloadEntity): Metadata {
        var headLength = -1L
        var fileName: String? = null
        val head = requestFor(item).head().build()
        runCatching {
            client.newCall(head).execute().use { response ->
                if (response.isSuccessful) {
                    headLength = response.header("Content-Length")?.toLongOrNull() ?: -1L
                    fileName = response.header("Content-Disposition")?.let(::filenameFromHeader)
                }
            }
        }
        val probe = requestFor(item).header("Range", "bytes=0-0").build()
        client.newCall(probe).execute().use { response ->
            if (!response.isSuccessful) error("HTTP ${response.code} saat memeriksa tautan")
            fileName = response.header("Content-Disposition")?.let(::filenameFromHeader) ?: fileName
            val contentRange = response.header("Content-Range")
            val total = contentRange?.substringAfterLast('/')?.toLongOrNull()
                ?: if (response.code == 206) headLength
                else response.header("Content-Length")?.toLongOrNull() ?: headLength
            return Metadata(
                totalBytes = total,
                supportsRange = response.code == 206 && total > 0,
                fileName = fileName,
            )
        }
    }

    private fun requestFor(item: DownloadEntity): Request.Builder =
        Request.Builder().url(item.url).apply {
            header("User-Agent", item.userAgent?.takeIf(String::isNotBlank) ?: DEFAULT_USER_AGENT)
            header("Accept-Encoding", "identity")
            item.referer?.takeIf(String::isNotBlank)?.let { header("Referer", it) }
            item.origin?.takeIf(String::isNotBlank)?.let { header("Origin", it) }
            item.cookie?.takeIf(String::isNotBlank)?.let { header("Cookie", it) }
        }

    private suspend fun downloadWithFfmpeg(item: DownloadEntity) {
        val fileName = sanitizeFileName(item.fileName)
        val target = DownloadTarget(context, fileName, item.savePath)
        val temporary = File(context.cacheDir, "ffmpeg-${item.id}-${System.nanoTime()}.mp4")
        try {
            onProgress(item.copy(status = DownloadStatus.DOWNLOADING.name, errorMessage = null))
            HlsDashMerger.merge(
                videoUrl = item.url,
                audioUrl = item.audioUrl,
                outputFile = temporary,
                headers = mapOf(
                    "User-Agent" to (item.userAgent?.takeIf(String::isNotBlank) ?: DEFAULT_USER_AGENT),
                    "Referer" to item.referer.orEmpty(),
                    "Origin" to item.origin.orEmpty(),
                ).filterValues(String::isNotBlank),
            )
            target.open().use { output ->
                output.setLength(0)
                temporary.inputStream().channel.use { input ->
                    var position = 0L
                    while (position < input.size()) {
                        val copied = output.channel.transferFrom(input, position, input.size() - position)
                        check(copied > 0) { "Tidak dapat menyalin hasil FFmpeg ke file unduhan" }
                        position += copied
                    }
                    output.fd.sync()
                    val size = output.length()
                    onProgress(
                        item.copy(
                            fileName = fileName,
                            savePath = target.path,
                            totalBytes = size,
                            downloadedBytes = size,
                            status = DownloadStatus.DOWNLOADING.name,
                        ),
                    )
                }
            }
            target.finish()
            onProgress(
                item.copy(
                    fileName = fileName,
                    savePath = target.path,
                    totalBytes = temporary.length(),
                    downloadedBytes = temporary.length(),
                    status = DownloadStatus.COMPLETED.name,
                    errorMessage = null,
                ),
            )
        } finally {
            target.close()
            if (temporary.exists() && !temporary.delete()) {
                temporary.deleteOnExit()
            }
        }
    }

    private fun filenameFromHeader(value: String): String? {
        val extended = Regex("filename\\*=UTF-8''([^;]+)", RegexOption.IGNORE_CASE)
            .find(value)?.groupValues?.getOrNull(1)
            ?.let { runCatching { URLDecoder.decode(it, Charsets.UTF_8.name()) }.getOrNull() }
        val plain = Regex("filename\\s*=\\s*\"?([^\";]+)", RegexOption.IGNORE_CASE)
            .find(value)?.groupValues?.getOrNull(1)
        return (extended ?: plain)?.substringAfterLast('/')?.substringAfterLast('\\')
            ?.replace(Regex("[\\\\/:*?\"<>|\\p{Cntrl}]"), "_")
            ?.trim()?.takeIf(String::isNotBlank)
    }

    private fun sanitizeFileName(value: String): String =
        value.substringAfterLast('/').substringAfterLast('\\')
            .replace(Regex("[\\\\/:*?\"<>|\\p{Cntrl}]"), "_")
            .trim()
            .ifBlank { "download" }

    private fun categoryFor(fileName: String): String = when {
        fileName.matches(Regex("(?i).*\\.(mp4|mkv|webm|mov|avi|m4v)$")) ->
            DownloadCategory.VIDEOS.name
        fileName.matches(Regex("(?i).*\\.(mp3|m4a|aac|ogg|wav|flac)$")) ->
            DownloadCategory.AUDIO.name
        fileName.matches(Regex("(?i).*\\.(pdf|docx?|pptx?|xlsx?|txt|zip)$")) ->
            DownloadCategory.DOCUMENTS.name
        else -> DownloadCategory.OTHERS.name
    }

    private fun readPositions(json: String, count: Int): MutableList<Long> =
        runCatching {
            val array = JSONArray(json)
            MutableList(count) { index -> array.optLong(index, 0).coerceAtLeast(0) }
        }.getOrElse { MutableList(count) { 0L } }

    private fun List<Long>.toJson() = JSONArray().also { array ->
        forEach(array::put)
    }.toString()

    private data class Metadata(val totalBytes: Long, val supportsRange: Boolean, val fileName: String?)

    private class DownloadTarget(
        private val context: Context,
        private val fileName: String,
        existingPath: String?,
    ) {
        var path: String = existingPath.orEmpty()
            private set
        private var pendingUri: Uri? = existingPath?.takeIf { it.startsWith("content:") }?.let(Uri::parse)
        private var stagingFile: File? = null
        var usedMediaStoreFallback: Boolean = false
            private set

        fun open(): RandomAccessFile {
            if (path.isBlank()) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    return openMediaStore()
                }
                path = legacyDestination().absolutePath
            }
            if (path.startsWith("content:")) {
                val uri = Uri.parse(path)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    context.contentResolver.update(
                        uri,
                        ContentValues().apply { put(MediaStore.Downloads.IS_PENDING, 1) },
                        null,
                        null,
                    )
                }
                return RandomAccessFile(stagingFile(uri), "rw")
            }
            return try {
                RandomAccessFile(File(path), "rw")
            } catch (error: IOException) {
                if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) throw error
                path = ""
                usedMediaStoreFallback = true
                openMediaStore()
            } catch (error: SecurityException) {
                if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) throw error
                path = ""
                usedMediaStoreFallback = true
                openMediaStore()
            }
        }

        fun finish() {
            pendingUri?.let { uri ->
                val stage = stagingFile
                    ?: error("File sementara untuk unduhan tidak ditemukan")
                context.contentResolver.openOutputStream(uri, "wt")?.use { output ->
                    stage.inputStream().use { input -> input.copyTo(output) }
                } ?: error("Tidak dapat menulis file unduhan")
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    context.contentResolver.update(
                        uri,
                        ContentValues().apply { put(MediaStore.Downloads.IS_PENDING, 0) },
                        null,
                        null,
                    )
                }
                check(stage.delete()) { "File sementara unduhan tidak dapat dibersihkan" }
            }
        }

        fun close() = Unit

        private fun openMediaStore(): RandomAccessFile {
            val values = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, fileName)
                put(MediaStore.Downloads.MIME_TYPE, "application/octet-stream")
                put(
                    MediaStore.Downloads.RELATIVE_PATH,
                    "${Environment.DIRECTORY_DOWNLOADS}/SniffBrowser",
                )
                put(MediaStore.Downloads.IS_PENDING, 1)
            }
            val uri = context.contentResolver.insert(
                MediaStore.Downloads.EXTERNAL_CONTENT_URI,
                values,
            ) ?: error("Tidak dapat membuat file di folder Downloads")
            pendingUri = uri
            path = uri.toString()
            return RandomAccessFile(stagingFile(uri), "rw")
        }

        private fun legacyDestination(): File {
            val directory = File(
                Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
                "SniffBrowser",
            )
            check((directory.exists() && directory.isDirectory) || directory.mkdirs()) {
                "Tidak dapat membuat folder unduhan"
            }
            return File(directory, fileName)
        }

        private fun stagingFile(uri: Uri): File = stagingFile ?: File(
            context.cacheDir,
            "download-${uri.hashCode()}-${fileName.hashCode()}.part",
        ).also { stagingFile = it }
    }

    private object GlobalSpeedLimiter {
        private val mutex = Mutex()
        private var nextAvailableNanos = 0L

        suspend fun acquire(bytes: Int, limitKbPerSecond: Int) {
            if (limitKbPerSecond <= 0) return
            val delayMs = mutex.withLock {
                val now = System.nanoTime()
                val start = maxOf(now, nextAvailableNanos)
                nextAvailableNanos = start + bytes * 1_000_000_000L / (limitKbPerSecond * 1024L)
                ((start - now) / 1_000_000L).coerceAtLeast(0)
            }
            if (delayMs > 0) delay(delayMs)
        }
    }

    companion object {
        private const val DEFAULT_USER_AGENT = "SniffBrowser/1.0 (Android)"
        private const val MULTI_THREAD_THRESHOLD = 1024L * 1024
        private const val BUFFER_SIZE = 64 * 1024
        private const val REPORT_INTERVAL_MS = 500L
    }
}
