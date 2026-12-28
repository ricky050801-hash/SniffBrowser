package com.sniffbrowser.app.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.sniffbrowser.app.data.DownloadEntity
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
    var selectedFilter by remember { mutableStateOf("Semua") }
    var showAddDialog by remember { mutableStateOf(false) }
    var enteredUrl by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    var selectedId by remember { mutableStateOf<Long?>(null) }
    val configuration = LocalConfiguration.current
    val landscape = configuration.screenWidthDp > configuration.screenHeightDp
    val visibleItems = downloads.filter {
        selectedFilter == "Semua" ||
            it.status == selectedFilter ||
            it.category == selectedFilter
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
        }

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
                    Modifier.weight(1f),
                )
                DownloadDetail(selected, Modifier.weight(1f))
            }
        } else {
            DownloadList(
                visibleItems,
                selectedId,
                { selectedId = it },
                Modifier.weight(1f),
            )
        }
    }

    if (showAddDialog) {
        AlertDialog(
            onDismissRequest = { showAddDialog = false },
            title = { Text("Tambah tautan") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = enteredUrl,
                        onValueChange = { enteredUrl = it; error = null },
                        label = { Text("URL unduhan") },
                        singleLine = true,
                        isError = error != null,
                    )
                    error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    viewModel.addDownload(enteredUrl) { error = it }
                    if (error == null) {
                        showAddDialog = false
                        enteredUrl = ""
                    }
                }) { Text("Unduh", color = Accent) }
            },
            dismissButton = {
                TextButton(onClick = { showAddDialog = false }) { Text("Batal") }
            },
            containerColor = Surface,
        )
    }
}

@Composable
private fun DownloadList(
    downloads: List<DownloadEntity>,
    selectedId: Long?,
    onSelect: (Long) -> Unit,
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
                                "Video" -> Icons.Default.Movie
                                "Audio" -> Icons.Default.GraphicEq
                                "Dokumen" -> Icons.Default.Description
                                else -> Icons.Default.Download
                            },
                            contentDescription = item.category,
                            tint = Accent,
                            modifier = Modifier.size(28.dp),
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(item.title, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(
                                "${item.category}  •  ${item.status}  •  ${
                                    formatBytes(item.bytesDownloaded)
                                }",
                                color = SecondaryText,
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DownloadDetail(download: DownloadEntity?, modifier: Modifier = Modifier) {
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
                Text(download.title, style = MaterialTheme.typography.titleMedium)
                Text(
                    download.url,
                    color = SecondaryText,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                )
                Text("Status: ${download.status}")
                Text("${formatBytes(download.bytesDownloaded)} dari ${formatBytes(download.totalBytes)}")
            }
        }
    }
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
