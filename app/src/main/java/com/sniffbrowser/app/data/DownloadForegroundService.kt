package com.sniffbrowser.app.data

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.app.AlarmManager
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.util.Log
import androidx.core.app.NotificationCompat
import com.sniffbrowser.app.MainActivity
import com.sniffbrowser.app.R
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import java.io.File

class DownloadForegroundService : Service() {
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val jobs = mutableMapOf<Long, kotlinx.coroutines.Job>()
    private lateinit var dao: DownloadDao
    private lateinit var preferences: DownloadPreferences
    private lateinit var notifications: NotificationManager
    private var wakeLock: PowerManager.WakeLock? = null
    private var pumpRunning = false
    private var pauseAllRequested = false
    private var monitorJob: Job? = null
    private var recoveredInterruptedDownloads = false
    private var latestStartId = 0
    private var speedBytesPerSecond = 0L
    private var previousBytes = 0L
    private var previousSampleAt = System.currentTimeMillis()

    override fun onCreate() {
        super.onCreate()
        notifications = getSystemService(NotificationManager::class.java)
        startForegroundSafely()
        dao = AppDatabase.get(this).downloadDao()
        preferences = DownloadPreferences(this)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (!startForegroundSafely()) return START_NOT_STICKY
        latestStartId = startId
        when (intent?.action) {
            ACTION_PAUSE -> serviceScope.launch { pause(intent.getLongExtra(EXTRA_ID, -1)) }
            ACTION_PAUSE_ALL -> serviceScope.launch { pauseAll() }
            ACTION_RESUME -> serviceScope.launch {
                val id = intent.getLongExtra(EXTRA_ID, -1)
                cancelWorker(id)
                dao.getById(id)?.let {
                    dao.update(it.copy(status = DownloadStatus.QUEUED.name, errorMessage = null))
                }
                pumpQueue()
            }
            ACTION_RESUME_ALL -> serviceScope.launch {
                dao.observeAll().first().filter {
                    it.status == DownloadStatus.PAUSED.name || it.status == DownloadStatus.FAILED.name
                }.forEach {
                    dao.update(it.copy(status = DownloadStatus.QUEUED.name, errorMessage = null))
                }
                pumpQueue()
            }
            ACTION_RETRY -> serviceScope.launch {
                val id = intent.getLongExtra(EXTRA_ID, -1)
                cancelWorker(id)
                dao.getById(id)?.let { item ->
                    val resetCompleted = item.status == DownloadStatus.COMPLETED.name
                    dao.update(
                        item.copy(
                            downloadedBytes = if (resetCompleted) 0 else item.downloadedBytes,
                            segmentProgressJson = if (resetCompleted) "[]" else item.segmentProgressJson,
                            status = DownloadStatus.QUEUED.name,
                            errorMessage = null,
                        ),
                    )
                }
                pumpQueue()
            }
            ACTION_UPDATE_LINK -> serviceScope.launch {
                val id = intent.getLongExtra(EXTRA_ID, -1)
                val url = intent.getStringExtra(EXTRA_URL)?.takeIf(String::isNotBlank) ?: return@launch
                cancelWorker(id)
                dao.getById(id)?.let { item ->
                    dao.update(
                        item.copy(
                            url = url,
                            status = DownloadStatus.QUEUED.name,
                            errorMessage = null,
                        ),
                    )
                }
                pumpQueue()
            }
            ACTION_DELETE -> serviceScope.launch {
                val id = intent.getLongExtra(EXTRA_ID, -1)
                cancelWorker(id)
                val item = dao.getById(id) ?: return@launch
                try {
                    if (intent.getBooleanExtra(EXTRA_DELETE_FILE, false)) {
                        removeSavedFile(item.savePath)
                    }
                    dao.delete(id)
                } catch (error: Exception) {
                    showErrorNotification(error.message ?: "Unduhan tidak dapat dihapus")
                }
            }
        }
        if (monitorJob == null) {
            monitorJob = serviceScope.launch {
                delay(100)
                while (isActive) {
                    enforceWifiPolicy()
                    recoverInterruptedDownloads()
                    pumpQueue()
                    refreshNotification()
                    val rows = dao.observeAll().first()
                    val pending = rows.filter {
                        it.status == DownloadStatus.QUEUED.name ||
                            it.status == DownloadStatus.DOWNLOADING.name
                    }
                    if (jobs.isEmpty() && pending.isEmpty()) {
                        scheduleNext(rows)
                        if (stopSelfResult(latestStartId)) {
                            monitorJob = null
                            break
                        }
                    }
                    delay(500)
                }
            }
        }
        return START_STICKY
    }

    private suspend fun pause(id: Long) {
        cancelWorker(id)
        dao.getById(id)?.takeIf {
            it.status == DownloadStatus.DOWNLOADING.name ||
                it.status == DownloadStatus.QUEUED.name ||
                it.status == DownloadStatus.SCHEDULED.name
        }?.let { dao.update(it.pausedCopy()) }
        pumpQueue()
    }

    private suspend fun cancelWorker(id: Long) {
        jobs[id]?.cancelAndJoin()
        jobs.remove(id)
    }

    private suspend fun recoverInterruptedDownloads() {
        if (recoveredInterruptedDownloads) return
        dao.observeAll().first()
            .filter { it.status == DownloadStatus.DOWNLOADING.name }
            .forEach { dao.update(it.copy(status = DownloadStatus.QUEUED.name)) }
        recoveredInterruptedDownloads = true
    }

    private suspend fun pauseAll() {
        pauseAllRequested = true
        try {
            val active = jobs.values.toList()
            active.forEach { it.cancel() }
            active.forEach { it.join() }
            jobs.clear()
            dao.observeAll().first().let { downloads ->
                downloads.filter {
                    it.status == DownloadStatus.DOWNLOADING.name ||
                        it.status == DownloadStatus.QUEUED.name ||
                        it.status == DownloadStatus.SCHEDULED.name
                }.forEach { dao.update(it.pausedCopy()) }
            }
        } finally {
            pauseAllRequested = false
        }
    }

    private suspend fun enforceWifiPolicy() {
        if (!preferences.wifiOnly || isOnWifi() || jobs.isEmpty()) return
        pauseAllRequested = true
        try {
            val active = jobs.values.toList()
            active.forEach { it.cancel() }
            active.forEach { it.join() }
            jobs.clear()
            dao.observeAll().first()
                .filter { it.status == DownloadStatus.DOWNLOADING.name }
                .forEach {
                    dao.update(
                        it.copy(
                            downloadedBytes = if (it.supportsRange) it.downloadedBytes else 0,
                            status = DownloadStatus.QUEUED.name,
                            segmentProgressJson = if (it.supportsRange) it.segmentProgressJson else "[]",
                        ),
                    )
                }
        } finally {
            pauseAllRequested = false
        }
    }

    private fun DownloadEntity.pausedCopy(): DownloadEntity = copy(
        downloadedBytes = if (supportsRange) downloadedBytes else 0,
        status = DownloadStatus.PAUSED.name,
        segmentProgressJson = if (supportsRange) segmentProgressJson else "[]",
    )

    private suspend fun pumpQueue() {
        if (pumpRunning || pauseAllRequested) return
        pumpRunning = true
        try {
            val now = System.currentTimeMillis()
            val pendingItems = dao.getPending()
            pendingItems.forEach { item ->
                if (item.status == DownloadStatus.SCHEDULED.name &&
                    (item.scheduledTimeMillis ?: Long.MAX_VALUE) <= now
                ) {
                    dao.update(item.copy(status = DownloadStatus.QUEUED.name, scheduledTimeMillis = null))
                }
            }
            if (preferences.wifiOnly && !isOnWifi()) return
            val available = (preferences.maxConcurrentDownloads - jobs.size).coerceAtLeast(0)
            if (available == 0) return
            dao.getPending().asSequence()
                .filter { it.status == DownloadStatus.QUEUED.name && it.id !in jobs }
                .take(available)
                .forEach { item ->
                    val worker = serviceScope.launch {
                        try {
                            dao.update(item.copy(status = DownloadStatus.DOWNLOADING.name, errorMessage = null))
                            MultiThreadDownloader(this@DownloadForegroundService, preferences) { updated ->
                                dao.update(updated)
                            }.download(item)
                            dao.getById(item.id)?.let { completed ->
                                showCompleteNotification(completed)
                            }
                        } catch (cancelled: CancellationException) {
                            throw cancelled
                        } catch (error: Exception) {
                            if (!currentCoroutineContext().isActive) {
                                throw CancellationException("Download cancelled")
                            }
                            dao.getById(item.id)?.let { latest ->
                                dao.update(
                                    latest.copy(
                                        status = DownloadStatus.FAILED.name,
                                        errorMessage = error.message ?: "Unduhan gagal",
                                    ),
                                )
                            }
                        } finally {
                            jobs.remove(item.id)
                            pumpQueue()
                        }
                    }
                    jobs[item.id] = worker
                }
        } finally {
            pumpRunning = false
        }
    }

    private fun isOnWifi(): Boolean {
        val manager = getSystemService(ConnectivityManager::class.java)
        val network = manager.activeNetwork ?: return false
        val capabilities = manager.getNetworkCapabilities(network) ?: return false
        return capabilities.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)
    }

    private suspend fun scheduleNext(rows: List<DownloadEntity>) {
        val nextTime = rows.asSequence()
            .filter { it.status == DownloadStatus.SCHEDULED.name }
            .mapNotNull { it.scheduledTimeMillis }
            .minOrNull() ?: return
        val alarm = getSystemService(AlarmManager::class.java)
        val pendingIntent = PendingIntent.getForegroundService(
            this,
            SCHEDULE_PENDING_INTENT_ID,
            Intent(this, DownloadForegroundService::class.java).setAction(ACTION_START),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        alarm.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, nextTime, pendingIntent)
    }

    private suspend fun removeSavedFile(path: String?) = withContext(Dispatchers.IO) {
        if (path.isNullOrBlank()) return@withContext
        val deleted = if (path.startsWith("content:")) {
            contentResolver.delete(Uri.parse(path), null, null) > 0
        } else {
            File(path).delete()
        }
        if (!deleted) error("File unduhan tidak dapat dihapus")
    }

    private suspend fun refreshNotification() {
        val rows = dao.observeAll().first()
        val active = rows.filter { it.status == DownloadStatus.DOWNLOADING.name }
        val bytes = active.sumOf { it.downloadedBytes }
        val now = System.currentTimeMillis()
        val elapsed = (now - previousSampleAt).coerceAtLeast(1)
        speedBytesPerSecond = ((bytes - previousBytes).coerceAtLeast(0) * 1000 / elapsed)
        previousBytes = bytes
        previousSampleAt = now
        notifications.notify(NOTIFICATION_ID, buildNotification(active))
        updateWakeLock(active.isNotEmpty())
    }

    private fun buildNotification(active: List<DownloadEntity> = emptyList()): Notification {
        val total = active.sumOf { it.totalBytes.coerceAtLeast(0) }
        val downloaded = active.sumOf { it.downloadedBytes }
        val percent = if (total > 0) (downloaded * 100 / total).toInt() else 0
        val pauseIntent = PendingIntent.getForegroundService(
            this,
            1,
            Intent(this, DownloadForegroundService::class.java).setAction(ACTION_PAUSE_ALL),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle(if (active.isEmpty()) "Sniff Browser" else "Mengunduh ${active.size} file")
            .setContentText("${formatSpeed(speedBytesPerSecond)} • $percent%")
            .setProgress(100, percent, total <= 0)
            .setOngoing(active.isNotEmpty())
            .setOnlyAlertOnce(true)
            .addAction(0, "Jeda semua", pauseIntent)
            .setContentIntent(
                PendingIntent.getActivity(
                    this,
                    0,
                    Intent(this, MainActivity::class.java),
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                ),
            )
            .build()
    }

    private fun showCompleteNotification(item: DownloadEntity) {
        val notification = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle("Unduhan selesai")
            .setContentText(item.fileName)
            .setAutoCancel(true)
            .build()
        notifications.notify((item.id % Int.MAX_VALUE).toInt(), notification)
    }

    private fun showErrorNotification(message: String) {
        notifications.notify(
            (NOTIFICATION_ID + 1),
            NotificationCompat.Builder(this, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_launcher_foreground)
                .setContentTitle("Aksi unduhan gagal")
                .setContentText(message)
                .setAutoCancel(true)
                .build(),
        )
    }

    private fun updateWakeLock(shouldHold: Boolean) {
        if (shouldHold && wakeLock?.isHeld != true) {
            wakeLock = getSystemService(PowerManager::class.java)
                .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "SniffBrowser:Downloads")
                .also { it.acquire() }
        } else if (!shouldHold && wakeLock?.isHeld == true) {
            wakeLock?.release()
        }
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            notifications.createNotificationChannel(
                NotificationChannel(CHANNEL_ID, "Unduhan", NotificationManager.IMPORTANCE_LOW),
            )
        }
    }

    private fun startForegroundSafely(): Boolean = try {
        createNotificationChannel()
        val notification = buildNotification()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC,
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
        true
    } catch (error: Exception) {
        Log.e(TAG, "Unable to promote download service to foreground", error)
        stopSelf()
        false
    }

    private fun formatSpeed(bytes: Long): String =
        if (bytes < 1024) "$bytes B/s" else String.format("%.1f KB/s", bytes / 1024.0)

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        updateWakeLock(false)
        stopForeground(STOP_FOREGROUND_REMOVE)
        serviceScope.cancel()
        super.onDestroy()
    }

    companion object {
        private const val TAG = "DownloadForegroundService"
        private const val CHANNEL_ID = "download_progress"
        private const val NOTIFICATION_ID = 4100
        const val ACTION_PAUSE = "com.sniffbrowser.app.download.PAUSE"
        const val ACTION_START = "com.sniffbrowser.app.download.START"
        const val ACTION_PAUSE_ALL = "com.sniffbrowser.app.download.PAUSE_ALL"
        const val ACTION_RESUME = "com.sniffbrowser.app.download.RESUME"
        const val ACTION_RESUME_ALL = "com.sniffbrowser.app.download.RESUME_ALL"
        const val ACTION_RETRY = "com.sniffbrowser.app.download.RETRY"
        const val ACTION_UPDATE_LINK = "com.sniffbrowser.app.download.UPDATE_LINK"
        const val ACTION_DELETE = "com.sniffbrowser.app.download.DELETE"
        const val EXTRA_ID = "download_id"
        private const val EXTRA_URL = "download_url"
        private const val EXTRA_DELETE_FILE = "delete_file"
        private const val SCHEDULE_PENDING_INTENT_ID = 2

        fun command(
            context: Context,
            action: String,
            id: Long? = null,
            url: String? = null,
            booleanValue: Boolean = false,
        ) {
            val intent = Intent(context, DownloadForegroundService::class.java).setAction(action)
            if (id != null) intent.putExtra(EXTRA_ID, id)
            if (url != null) intent.putExtra(EXTRA_URL, url)
            if (action == ACTION_DELETE) intent.putExtra(EXTRA_DELETE_FILE, booleanValue)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }
    }
}
