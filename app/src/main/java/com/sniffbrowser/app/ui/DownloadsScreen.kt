package com.sniffbrowser.app.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.sniffbrowser.app.data.DownloadEntity
import com.sniffbrowser.app.data.DownloadCategory
import com.sniffbrowser.app.data.DownloadSettings
import com.sniffbrowser.app.data.DownloadStatus
import com.sniffbrowser.app.data.DownloadViewModel
import com.sniffbrowser.app.ui.theme.Accent
import com.sniffbrowser.app.ui.theme.Background
import com.sniffbrowser.app.ui.theme.Border
import com.sniffbrowser.app.ui.theme.SecondaryText
import com.sniffbrowser.app.ui.theme.Surface
import java.util.Locale

private val filters = listOf("Semua", "Mengunduh", "Selesai", "Video", "Audio", "Dokumen")

@Composable
fun DownloadsScreen(
    viewModel: DownloadViewModel,
    onBack: () -> Unit,
) {
    val downloads by viewModel.downloads.collectAsState()
    val speed by viewModel.speedBytesPerSecond.collectAsState()
    val settings by viewModel.settings.collectAsState()
    var selectedFilter by remember { mutableStateOf("Semua") }
    var searchQuery by remember { mutableStateOf("") }
    var showAddDialog by remember { mutableStateOf(false) }
    var showSettingsDialog by remember { mutableStateOf(false) }
    var enteredUrl by remember { mutableStateOf("") }
    var threadCount by remember { mutableStateOf("0") }
    var scheduleMinutes by remember { mutableStateOf("") }
    var referer by remember { mutableStateOf("") }
    var userAgent by remember { mutableStateOf("") }
    var cookie by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    var selectedId by remember { mutableStateOf<Long?>(null) }
    val configuration = LocalConfiguration.current
    val landscape = configuration.screenWidthDp > configuration.screenHeightDp
    val visibleItems = downloads.filter { item ->
        val filterMatches = when (selectedFilter) {
            "Mengunduh" -> item.status == DownloadStatus.DOWNLOADING.name
            "Selesai" -> item.status == DownloadStatus.COMPLETED.name
            "Video" -> item.category == DownloadCategory.VIDEOS.name
            "Audio" -> item.category == DownloadCategory.AUDIO.name
            "Dokumen" -> item.category == DownloadCategory.DOCUMENTS.name
            else -> true
        }
        filterMatches && (
            searchQuery.isBlank() ||
                item.fileName.contains(searchQuery, ignoreCase = true) ||
                item.url.contains(searchQuery, ignoreCase = true)
            )
    }
    val selected = visibleItems.firstOrNull { it.id == selectedId } ?: visibleItems.firstOrNull()

    Column(
        modifier = Modifier.fillMaxSize().background(Background).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onBack) {
                    Icon(Icons.Default.ArrowBack, "Kembali")
                }
                Column {
                    Text("Manajer Unduhan", style = MaterialTheme.typography.titleLarge)
                    Text(
                        "${formatSpeed(speed)}  •  ${
                            downloads.count { it.status == DownloadViewModel.STATUS_DOWNLOADING }
                        } aktif",
                        color = Accent,
                        style = MaterialTheme.typography.labelMedium,
                    )
                }
            }
            IconButton(onClick = { showAddDialog = true }) {
                Icon(Icons.Default.Add, "Tambah tautan", tint = Accent)
            }
            IconButton(onClick = { showSettingsDialog = true }) {
                Icon(Icons.Default.Download, "Pengaturan unduhan", tint = Accent)
            }
        }

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = viewModel::pauseAll, modifier = Modifier.weight(1f)) {
                Text("Jeda Semua")
            }
            OutlinedButton(onClick = viewModel::resumeAll, modifier = Modifier.weight(1f)) {
                Text("Lanjutkan Semua")
            }
        }

        OutlinedTextField(
            value = searchQuery,
            onValueChange = { searchQuery = it },
            modifier = Modifier.fillMaxWidth(),
            label = { Text("Cari unduhan") },
            singleLine = true,
        )
        error?.let { Text(it, color = MaterialTheme.colorScheme.error) }

        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(filters) { filter ->
                FilterChip(
                    selected = selectedFilter == filter,
                    onClick = { selectedFilter = filter },
                    label = { Text(filter) },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = Accent,
                        selectedLabelColor = Background,
                    ),
                )
            }
        }

        if (landscape) {
            Row(
                modifier = Modifier.weight(1f),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                DownloadList(
                    visibleItems,
                    selectedId,
                    { selectedId = it },
                    viewModel,
                    Modifier.weight(1f),
                )
                DownloadDetail(selected, viewModel, Modifier.weight(1f))
            }
        } else {
            DownloadList(
                visibleItems,
                selectedId,
                { selectedId = it },
                viewModel,
                Modifier.weight(1f),
            )
        }
    }

    if (showAddDialog) {
        AlertDialog(
            onDismissRequest = { showAddDialog = false },
            title = { Text("Tambah tautan") },
            text = {
                Column(
                    modifier = Modifier.heightIn(max = 520.dp).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    OutlinedTextField(
                        value = enteredUrl,
                        onValueChange = { enteredUrl = it; error = null },
                        label = { Text("URL unduhan") },
                        singleLine = true,
                        isError = error != null,
                    )
                    OutlinedTextField(
                        value = threadCount,
                        onValueChange = { threadCount = it.filter(Char::isDigit).take(2) },
                        label = { Text("Threads (0 = Smart Auto, 1–16)") },
                        singleLine = true,
                    )
                    OutlinedTextField(
                        value = scheduleMinutes,
                        onValueChange = { scheduleMinutes = it.filter(Char::isDigit).take(6) },
                        label = { Text("Mulai dalam menit (kosong = sekarang)") },
                        singleLine = true,
                    )
                    OutlinedTextField(
                        value = referer,
                        onValueChange = { referer = it },
                        label = { Text("Referer (opsional)") },
                        singleLine = true,
                    )
                    OutlinedTextField(
                        value = userAgent,
                        onValueChange = { userAgent = it },
                        label = { Text("User-Agent (opsional)") },
                        singleLine = true,
                    )
                    OutlinedTextField(
                        value = cookie,
                        onValueChange = { cookie = it },
                        label = { Text("Cookie (opsional)") },
                        singleLine = true,
                    )
                    error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    val count = threadCount.toIntOrNull() ?: 0
                    val parsedUrl = runCatching { java.net.URL(enteredUrl.trim()) }.getOrNull()
                    if (parsedUrl == null || parsedUrl.protocol !in setOf("http", "https") ||
                        parsedUrl.host.isNullOrBlank()
                    ) {
                        error = "Masukkan URL HTTP atau HTTPS yang valid."
                    } else if (count !in 0..16) {
                        error = "Jumlah threads harus 0–16."
                    } else {
                        val scheduledAt = scheduleMinutes.toLongOrNull()?.let {
                            System.currentTimeMillis() + it * 60_000L
                        }
                        viewModel.addDownload(
                            rawUrl = enteredUrl,
                            threadCount = count,
                            scheduledTimeMillis = scheduledAt,
                            referer = referer.takeIf(String::isNotBlank),
                            userAgent = userAgent.takeIf(String::isNotBlank),
                            cookie = cookie.takeIf(String::isNotBlank),
                        ) { error = it }
                        showAddDialog = false
                        enteredUrl = ""
                        scheduleMinutes = ""
                        referer = ""
                        userAgent = ""
                        cookie = ""
                    }
                }) { Text("Unduh", color = Accent) }
            },
            dismissButton = {
                TextButton(onClick = { showAddDialog = false }) { Text("Batal") }
            },
            containerColor = Surface,
        )
    }

    if (showSettingsDialog) {
        DownloadSettingsDialog(
            settings = settings,
            onSave = {
                viewModel.updateSettings(it)
                showSettingsDialog = false
            },
            onDismiss = { showSettingsDialog = false },
        )
    }
}

@Composable
private fun DownloadList(
    downloads: List<DownloadEntity>,
    selectedId: Long?,
    onSelect: (Long) -> Unit,
    viewModel: DownloadViewModel,
    modifier: Modifier = Modifier,
) {
    if (downloads.isEmpty()) {
        Box(modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text("Belum ada unduhan", color = SecondaryText)
        }
    } else {
        LazyColumn(modifier, verticalArrangement = Arrangement.spacedBy(10.dp)) {
            items(downloads, key = { it.id }) { item ->
                val isSelected = item.id == selectedId
                Card(
                    onClick = { onSelect(item.id) },
                    colors = CardDefaults.cardColors(
                        containerColor = if (isSelected) Border else Surface,
                    ),
                    border = BorderStroke(1.dp, Border),
                    shape = RoundedCornerShape(14.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Icon(
                            when (item.category) {
                                DownloadCategory.VIDEOS.name -> Icons.Default.Movie
                                DownloadCategory.AUDIO.name -> Icons.Default.GraphicEq
                                DownloadCategory.DOCUMENTS.name -> Icons.Default.Description
                                else -> Icons.Default.Download
                            },
                            contentDescription = item.category,
                            tint = Accent,
                            modifier = Modifier.size(28.dp),
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(item.fileName, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(
                                "${categoryLabel(item.category)}  •  ${statusLabel(item.status)}  •  ${
                                    formatBytes(item.downloadedBytes)
                                }",
                                color = SecondaryText,
                                style = MaterialTheme.typography.bodySmall,
                            )
                            if (item.totalBytes > 0) {
                                LinearProgressIndicator(
                                    progress = {
                                        (item.downloadedBytes.toFloat() / item.totalBytes).coerceIn(0f, 1f)
                                    },
                                    modifier = Modifier.fillMaxWidth(),
                                )
                            }
                        }
                        DownloadActions(item, viewModel)
                    }
                }
            }
        }
    }
}

@Composable
private fun DownloadDetail(
    download: DownloadEntity?,
    viewModel: DownloadViewModel,
    modifier: Modifier = Modifier,
) {
    Card(
        modifier = modifier.fillMaxSize(),
        colors = CardDefaults.cardColors(containerColor = Surface),
        border = BorderStroke(1.dp, Border),
        shape = RoundedCornerShape(16.dp),
    ) {
        if (download == null) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text("Pilih unduhan untuk melihat detail", color = SecondaryText)
            }
        } else {
            Column(
                Modifier.fillMaxWidth().padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Icon(Icons.Default.Download, null, tint = Accent)
                Text(download.fileName, style = MaterialTheme.typography.titleMedium)
                Text(
                    download.url,
                    color = SecondaryText,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                )
                Text("Status: ${statusLabel(download.status)}")
                Text("${formatBytes(download.downloadedBytes)} dari ${formatBytes(download.totalBytes)}")
                download.scheduledTimeMillis?.let {
                    Text("Mulai: ${java.text.DateFormat.getDateTimeInstance().format(java.util.Date(it))}")
                }
                download.errorMessage?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                if (download.totalBytes > 0) {
                    LinearProgressIndicator(
                        progress = { (download.downloadedBytes.toFloat() / download.totalBytes).coerceIn(0f, 1f) },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                DownloadActions(download, viewModel)
            }
        }
    }
}

@Composable
private fun DownloadSettingsDialog(
    settings: DownloadSettings,
    onSave: (DownloadSettings) -> Unit,
    onDismiss: () -> Unit,
) {
    var threads by remember(settings.defaultThreads) { mutableStateOf(settings.defaultThreads.toString()) }
    var speedLimit by remember(settings.speedLimitKbPerSecond) {
        mutableStateOf(settings.speedLimitKbPerSecond.toString())
    }
    var concurrent by remember(settings.maxConcurrentDownloads) {
        mutableStateOf(settings.maxConcurrentDownloads.toString())
    }
    var wifiOnly by remember(settings.wifiOnly) { mutableStateOf(settings.wifiOnly) }
    var error by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Pengaturan Unduhan") },
        text = {
            Column(
                modifier = Modifier.heightIn(max = 520.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedTextField(
                    value = threads,
                    onValueChange = { threads = it.filter(Char::isDigit).take(2) },
                    label = { Text("Koneksi default (0 = Auto, 1–16)") },
                    singleLine = true,
                )
                OutlinedTextField(
                    value = speedLimit,
                    onValueChange = { speedLimit = it.filter(Char::isDigit).take(7) },
                    label = { Text("Batas kecepatan KB/s (0 = tanpa batas)") },
                    singleLine = true,
                )
                OutlinedTextField(
                    value = concurrent,
                    onValueChange = { concurrent = it.filter(Char::isDigit).take(1) },
                    label = { Text("Unduhan bersamaan (1–5)") },
                    singleLine = true,
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Unduh hanya lewat Wi-Fi", modifier = Modifier.weight(1f))
                    Switch(checked = wifiOnly, onCheckedChange = { wifiOnly = it })
                }
                error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val threadValue = threads.toIntOrNull()
                val speedValue = speedLimit.toIntOrNull()
                val concurrentValue = concurrent.toIntOrNull()
                if (threadValue == null || threadValue !in 0..16 ||
                    speedValue == null || speedValue < 0 ||
                    concurrentValue == null || concurrentValue !in 1..5
                ) {
                    error = "Periksa koneksi (0–16), batas kecepatan, dan unduhan bersamaan (1–5)."
                } else {
                    onSave(
                        DownloadSettings(
                            defaultThreads = threadValue,
                            speedLimitKbPerSecond = speedValue,
                            maxConcurrentDownloads = concurrentValue,
                            wifiOnly = wifiOnly,
                        ),
                    )
                }
            }) { Text("Simpan", color = Accent) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Batal") } },
        containerColor = Surface,
    )
}

@Composable
private fun DownloadActions(item: DownloadEntity, viewModel: DownloadViewModel) {
    val clipboard = LocalClipboardManager.current
    var expanded by remember { mutableStateOf(false) }
    var showUpdateDialog by remember { mutableStateOf(false) }
    var showDeleteDialog by remember { mutableStateOf(false) }
    var updatedUrl by remember(item.id, item.url) { mutableStateOf(item.url) }
    var deleteFile by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    Box {
        IconButton(onClick = { expanded = true }) {
            Icon(Icons.Default.MoreVert, contentDescription = "Aksi unduhan", tint = Accent)
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            when (item.status) {
                DownloadStatus.DOWNLOADING.name,
                DownloadStatus.QUEUED.name,
                DownloadStatus.SCHEDULED.name -> DropdownMenuItem(
                    text = { Text("Jeda") },
                    onClick = { expanded = false; viewModel.pause(item.id) },
                )
                DownloadStatus.PAUSED.name -> DropdownMenuItem(
                    text = { Text("Lanjutkan") },
                    onClick = { expanded = false; viewModel.resume(item.id) },
                )
            }
            DropdownMenuItem(
                text = { Text("Perbarui Link") },
                onClick = { expanded = false; showUpdateDialog = true },
            )
            DropdownMenuItem(
                text = { Text("Coba Lagi") },
                onClick = { expanded = false; viewModel.retry(item.id) },
            )
            if (item.status == DownloadStatus.COMPLETED.name && item.savePath != null) {
                DropdownMenuItem(
                    text = { Text("Buka File") },
                    onClick = { expanded = false; viewModel.openFile(item) },
                )
            }
            DropdownMenuItem(
                text = { Text("Salin Link") },
                onClick = {
                    clipboard.setText(AnnotatedString(item.url))
                    expanded = false
                },
            )
            DropdownMenuItem(
                text = { Text("Hapus") },
                onClick = {
                    expanded = false
                    deleteFile = false
                    showDeleteDialog = true
                },
            )
        }
    }

    if (showUpdateDialog) {
        AlertDialog(
            onDismissRequest = { showUpdateDialog = false },
            title = { Text("Perbarui Link") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = updatedUrl,
                        onValueChange = { updatedUrl = it; error = null },
                        label = { Text("URL baru") },
                        singleLine = true,
                        isError = error != null,
                    )
                    error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    val parsedUrl = runCatching { java.net.URL(updatedUrl.trim()) }.getOrNull()
                    if (parsedUrl == null ||
                        parsedUrl.protocol !in setOf("http", "https") ||
                        parsedUrl.host.isNullOrBlank()
                    ) {
                        error = "Masukkan URL HTTP atau HTTPS yang valid."
                    } else {
                        viewModel.updateLink(item.id, updatedUrl) { error = it }
                        showUpdateDialog = false
                    }
                }) { Text("Perbarui", color = Accent) }
            },
            dismissButton = { TextButton(onClick = { showUpdateDialog = false }) { Text("Batal") } },
            containerColor = Surface,
        )
    }

    if (showDeleteDialog) {
        AlertDialog(
            onDismissRequest = { showDeleteDialog = false },
            title = { Text("Hapus unduhan?") },
            text = {
                Column {
                    Text(item.fileName)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = deleteFile, onCheckedChange = { deleteFile = it })
                        Text("Hapus juga file dari penyimpanan")
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    viewModel.delete(item.id, deleteFile)
                    showDeleteDialog = false
                }) { Text("Hapus", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteDialog = false }) { Text("Batal") }
            },
            containerColor = Surface,
        )
    }
}

private fun statusLabel(status: String): String = when (status) {
    DownloadStatus.QUEUED.name -> "Antrean"
    DownloadStatus.DOWNLOADING.name -> "Mengunduh"
    DownloadStatus.PAUSED.name -> "Dijeda"
    DownloadStatus.COMPLETED.name -> "Selesai"
    DownloadStatus.FAILED.name -> "Gagal"
    DownloadStatus.SCHEDULED.name -> "Terjadwal"
    else -> status
}

private fun categoryLabel(category: String): String = when (category) {
    DownloadCategory.VIDEOS.name -> "Video"
    DownloadCategory.AUDIO.name -> "Audio"
    DownloadCategory.DOCUMENTS.name -> "Dokumen"
    else -> "Lainnya"
}

private fun formatSpeed(bytes: Long): String = "${formatBytes(bytes)}/s"

private fun formatBytes(bytes: Long): String {
    if (bytes < 0) return "—"
    if (bytes < 1024) return "$bytes B"
    val units = listOf("KB", "MB", "GB")
    var value = bytes.toDouble()
    var unit = 0
    do {
        value /= 1024
        unit++
    } while (value >= 1024 && unit < units.size)
    return String.format(Locale.getDefault(), "%.1f %s", value, units[unit - 1])
}
