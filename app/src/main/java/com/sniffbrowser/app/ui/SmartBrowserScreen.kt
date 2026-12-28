@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package com.sniffbrowser.app.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.net.Uri
import android.webkit.WebView
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.ArrowForward
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.DesktopWindows
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Tab
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import android.widget.Toast
import androidx.compose.ui.viewinterop.AndroidView
import com.sniffbrowser.app.data.BrowserStorage
import com.sniffbrowser.app.data.DetectedMedia
import com.sniffbrowser.app.data.MediaKind
import com.sniffbrowser.app.data.MediaSniffer
import com.sniffbrowser.app.data.SavedPage
import com.sniffbrowser.app.ui.theme.Accent
import com.sniffbrowser.app.ui.theme.Border
import com.sniffbrowser.app.ui.theme.SecondaryText
import com.sniffbrowser.app.ui.theme.Surface
import org.json.JSONArray
import org.json.JSONTokener
import java.net.URLEncoder

@Composable
fun SmartBrowserScreen(
    webView: WebView,
    openDownloads: () -> Unit,
    openNewTab: () -> Unit,
    closeTab: () -> Unit,
    selectTab: (Int) -> Unit,
    tabCount: Int,
    currentTab: Int,
    pageVersion: Int,
    blockedAdsCount: Int,
    adBlockEnabled: Boolean,
    cloudflareMode: Boolean,
    onAdBlockChanged: (Boolean) -> Unit,
    onCloudflareChanged: (Boolean) -> Unit,
    onDownloadMedia: (DetectedMedia, String?) -> Unit,
) {
    val context = LocalContext.current
    val media by MediaSniffer.stateFor(webView).collectAsState()
    var address by remember(webView) { mutableStateOf(webView.url ?: HOME_URL) }
    var loading by remember { mutableStateOf(false) }
    var desktop by remember(webView) { mutableStateOf(false) }
    var menu by remember { mutableStateOf(false) }
    var mediaSheet by remember { mutableStateOf(false) }
    var filter by remember { mutableStateOf("Semua") }
    var tabDialog by remember { mutableStateOf(false) }
    var savedPages by remember { mutableStateOf<List<SavedPage>?>(null) }
    var showingHistory by remember { mutableStateOf(false) }
    var grabResult by remember { mutableStateOf<String?>(null) }
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val startMediaDownload: (DetectedMedia, String?) -> Unit = { item, audioUrl ->
        mediaSheet = false
        Toast.makeText(context, "Mulai mengunduh...", Toast.LENGTH_SHORT).show()
        onDownloadMedia(item, audioUrl)
    }

    LaunchedEffect(webView, pageVersion) {
        address = webView.url ?: address
        loading = webView.progress in 1..99
    }

    Column(Modifier.fillMaxSize()) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            Row(
                Modifier.weight(1f).background(Surface, RoundedCornerShape(14.dp))
                    .padding(horizontal = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Default.Search, null, tint = SecondaryText)
                BasicTextField(
                    value = address,
                    onValueChange = { address = it },
                    modifier = Modifier.weight(1f).padding(horizontal = 6.dp, vertical = 12.dp),
                    singleLine = true,
                    textStyle = MaterialTheme.typography.bodyMedium.copy(color = Color.White),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Go),
                    keyboardActions = KeyboardActions(onGo = {
                        webView.loadUrl(resolveUrl(address))
                    }),
                    decorationBox = { inner ->
                        if (address.isEmpty()) Text("URL atau cari di Google", color = SecondaryText)
                        inner()
                    },
                )
                IconButton(onClick = {
                    if (loading) webView.stopLoading() else webView.reload()
                    loading = !loading
                }) {
                    Icon(
                        if (loading) Icons.Default.Stop else Icons.Default.Refresh,
                        if (loading) "Berhenti" else "Muat ulang",
                        tint = Color.White,
                    )
                }
            }
            OutlinedButton(
                onClick = { mediaSheet = true },
                shape = RoundedCornerShape(12.dp),
                border = BorderStroke(1.dp, Color(0xFFFFC107)),
                contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 8.dp),
            ) {
                Icon(Icons.Default.Download, "Media terdeteksi", tint = Color(0xFFFFC107))
                Text("${media.size}", color = Color(0xFFFFC107))
            }
            Box {
                IconButton(onClick = { menu = true }) {
                    Icon(Icons.Default.MoreVert, "Menu", tint = Color.White)
                }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    DropdownMenuItem(text = { Text("Tab Baru") }, onClick = {
                        openNewTab(); menu = false
                    })
                    DropdownMenuItem(text = { Text("Tutup Tab") }, onClick = {
                        closeTab(); menu = false
                    })
                    DropdownMenuItem(
                        text = { Text("Mode Desktop: ${if (desktop) "ON" else "OFF"}") },
                        leadingIcon = { Icon(Icons.Default.DesktopWindows, null) },
                        onClick = {
                            desktop = !desktop
                            webView.settings.userAgentString = if (desktop) DESKTOP_USER_AGENT else null
                            webView.reload()
                            menu = false
                        },
                    )
                    DropdownMenuItem(
                        text = { Text("Adblock Brave (${if (adBlockEnabled) "ON" else "OFF"})") },
                        onClick = { onAdBlockChanged(!adBlockEnabled); menu = false },
                    )
                    DropdownMenuItem(
                        text = { Text("Mode Verifikasi Cloudflare: ${if (cloudflareMode) "ON" else "OFF"}") },
                        onClick = { onCloudflareChanged(!cloudflareMode); menu = false },
                    )
                    DropdownMenuItem(
                        text = { Text("Iklan/pelacak diblokir: $blockedAdsCount") },
                        onClick = { menu = false },
                    )
                    DropdownMenuItem(text = { Text("Simpan Bookmark") }, onClick = {
                        BrowserStorage.saveBookmark(
                            context,
                            SavedPage(webView.title.orEmpty(), webView.url.orEmpty()),
                        )
                        menu = false
                    })
                    DropdownMenuItem(text = { Text("Bookmark") }, onClick = {
                        showingHistory = false
                        savedPages = BrowserStorage.bookmarks(context)
                        menu = false
                    })
                    DropdownMenuItem(text = { Text("Riwayat") }, onClick = {
                        showingHistory = true
                        savedPages = BrowserStorage.history(context)
                        menu = false
                    })
                    DropdownMenuItem(text = { Text("Grab Semua Link di Halaman") }, onClick = {
                        webView.evaluateJavascript(
                            "(function(){return JSON.stringify(Array.from(document.querySelectorAll('a[href]')).map(a=>a.href).filter(Boolean))})()",
                        ) { result ->
                            val links = runCatching {
                                val parsed = JSONTokener(result).nextValue()
                                JSONArray(parsed.toString()).let { array ->
                                    List(array.length()) { array.getString(it) }.distinct()
                                }
                            }.getOrDefault(emptyList())
                            grabResult = links.joinToString("\n").ifBlank { "Tidak ada tautan." }
                        }
                        menu = false
                    })
                    DropdownMenuItem(text = { Text("Unduhan") }, onClick = {
                        openDownloads(); menu = false
                    })
                }
            }
        }

        key(webView) {
            AndroidView(factory = { webView }, modifier = Modifier.weight(1f).fillMaxWidth())
        }

        Row(
            Modifier.fillMaxWidth()
                .background(Surface, RoundedCornerShape(topStart = 16.dp, topEnd = 16.dp))
                .padding(horizontal = 8.dp, vertical = 3.dp),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = { if (webView.canGoBack()) webView.goBack() }) {
                Icon(Icons.Default.ArrowBack, "Mundur", tint = Color.White)
            }
            IconButton(onClick = { if (webView.canGoForward()) webView.goForward() }) {
                Icon(Icons.Default.ArrowForward, "Maju", tint = Color.White)
            }
            IconButton(onClick = { webView.loadUrl(HOME_URL) }) {
                Icon(Icons.Default.Home, "Beranda", tint = Accent)
            }
            IconButton(onClick = { tabDialog = true }) {
                Icon(Icons.Default.Tab, "Tab $currentTab dari $tabCount", tint = Color.White)
            }
            IconButton(onClick = openDownloads) {
                Icon(Icons.Default.Download, "Unduhan", tint = Color.White)
            }
        }
    }

    if (mediaSheet) {
        val visibleItems = media.filter { filter == "Semua" || it.kind.label == filter }
        val video = media.firstOrNull { it.kind == MediaKind.VIDEO && it.quality != "Audio M4A" }
        val audio = media.firstOrNull { it.kind == MediaKind.AUDIO || it.quality == "Audio M4A" }
        ModalBottomSheet(
            onDismissRequest = { mediaSheet = false },
            sheetState = sheetState,
            containerColor = Surface,
        ) {
            Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Media Terdeteksi (${media.size})", Modifier.weight(1f))
                    TextButton(onClick = { MediaSniffer.clear(webView) }) { Text("Bersihkan") }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf("Semua", "Video", "Audio", "File").forEach { label ->
                        FilterChip(
                            selected = filter == label,
                            onClick = { filter = label },
                            label = { Text(label) },
                        )
                    }
                }
                if (video != null && audio != null) {
                    OutlinedButton(
                        modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
                        onClick = { startMediaDownload(video, audio.url) },
                    ) { Text("Unduh & Gabung Video + Audio (MP4)") }
                }
                LazyColumn(Modifier.heightIn(max = 480.dp)) {
                    items(visibleItems, key = { it.url }) { item ->
                        val fileExtension = if (
                            item.kind == MediaKind.AUDIO || item.quality == "Audio M4A"
                        ) "m4a" else "mp4"
                        val cleanTitle = webView.title.orEmpty()
                            .replace(Regex("[\\\\/:*?\"<>|\\p{Cntrl}]"), " ")
                            .trim()
                            .replace(Regex("(?i)\\.(mp4|m4a|m3u8)$"), "")
                            .take(100)
                            .ifBlank { "Media terdeteksi" }
                        val fileTitle = "$cleanTitle.$fileExtension"
                        val format = when {
                            item.kind == MediaKind.AUDIO || item.quality == "Audio M4A" -> "M4A"
                            item.extension.equals("m3u8", ignoreCase = true) -> "MP4 (HLS)"
                            item.kind == MediaKind.VIDEO -> "MP4"
                            else -> item.extension.uppercase()
                        }
                        val estimate = item.estimatedBitrate?.let {
                            "${(it / 1000).coerceAtLeast(1)} kbps"
                        } ?: item.estimatedBytes?.let { "~ ${formatBytes(it)}" }
                            ?: "Ukuran belum diketahui"
                        val source = Uri.parse(item.url).host ?: item.url
                        Column(
                            Modifier.fillMaxWidth().padding(vertical = 7.dp)
                                .background(Color(0xFF242424), RoundedCornerShape(12.dp))
                                .padding(12.dp),
                        ) {
                            Text(
                                fileTitle,
                                color = Color.White,
                                fontWeight = FontWeight.Bold,
                                maxLines = 2,
                            )
                            Row(
                                modifier = Modifier.padding(top = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(7.dp),
                            ) {
                                Box(
                                    Modifier.background(Color(0xFFFFC107), RoundedCornerShape(8.dp))
                                        .padding(horizontal = 9.dp, vertical = 5.dp),
                                ) {
                                    Text(
                                        item.quality ?: if (fileExtension == "m4a") "Audio M4A" else item.kind.label,
                                        color = Color(0xFF211800),
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 12.sp,
                                    )
                                }
                                Box(
                                    Modifier.background(Color(0xFF383838), RoundedCornerShape(8.dp))
                                        .padding(horizontal = 8.dp, vertical = 5.dp),
                                ) {
                                    Text(format, color = Color.White, fontSize = 12.sp)
                                }
                                Text(
                                    estimate,
                                    color = SecondaryText,
                                    fontSize = 12.sp,
                                )
                            }
                            Text(
                                source,
                                modifier = Modifier.padding(top = 6.dp),
                                color = SecondaryText,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                fontSize = 12.sp,
                            )
                            Row(
                                modifier = Modifier.padding(top = 5.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                Button(
                                    onClick = { startMediaDownload(item, null) },
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = Color(0xFFFFC107),
                                        contentColor = Color(0xFF211800),
                                    ),
                                ) {
                                    Text("Unduh", fontWeight = FontWeight.Bold)
                                }
                                TextButton(onClick = { copyToClipboard(context, item.url) }) {
                                    Icon(Icons.Default.ContentCopy, null)
                                    Text("Salin Link")
                                }
                                TextButton(onClick = { MediaSniffer.remove(webView, item) }) {
                                    Icon(Icons.Default.Close, null)
                                    Text("Hapus")
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    savedPages?.let { pages ->
        AlertDialog(
            onDismissRequest = { savedPages = null },
            title = { Text(if (showingHistory) "Riwayat" else "Bookmark") },
            text = {
                LazyColumn(Modifier.heightIn(max = 400.dp)) {
                    items(pages) { page ->
                        Column(Modifier.fillMaxWidth().clickable {
                            webView.loadUrl(page.url)
                            savedPages = null
                        }.padding(vertical = 8.dp)) {
                            Text(page.title.ifBlank { page.url }, maxLines = 1)
                            Text(page.url, color = SecondaryText, maxLines = 1)
                        }
                    }
                    if (pages.isEmpty()) item { Text("Belum ada data.") }
                }
            },
            confirmButton = { TextButton(onClick = { savedPages = null }) { Text("Tutup") } },
            containerColor = Surface,
        )
    }

    if (tabDialog) {
        AlertDialog(
            onDismissRequest = { tabDialog = false },
            title = { Text("Tab terbuka: $tabCount") },
            text = {
                Column {
                    repeat(tabCount) { index ->
                        TextButton(onClick = { selectTab(index); tabDialog = false }) {
                            Text("${if (index == currentTab - 1) "● " else ""}Tab ${index + 1}")
                        }
                    }
                    TextButton(onClick = { openNewTab(); tabDialog = false }) {
                        Text("Tambah Tab")
                    }
                    TextButton(onClick = { closeTab(); tabDialog = false }) {
                        Text("Tutup Tab Ini")
                    }
                }
            },
            confirmButton = { TextButton(onClick = { tabDialog = false }) { Text("Selesai") } },
            containerColor = Surface,
        )
    }

    grabResult?.let { links ->
        AlertDialog(
            onDismissRequest = { grabResult = null },
            title = { Text("Tautan halaman") },
            text = { Text(links, maxLines = 12) },
            confirmButton = {
                TextButton(onClick = { copyToClipboard(context, links); grabResult = null }) {
                    Text("Salin Semua")
                }
            },
            dismissButton = { TextButton(onClick = { grabResult = null }) { Text("Tutup") } },
            containerColor = Surface,
        )
    }
}

private fun copyToClipboard(context: Context, text: String) {
    context.getSystemService(ClipboardManager::class.java)
        .setPrimaryClip(ClipData.newPlainText("Sniff Browser", text))
}

private fun formatBytes(bytes: Long): String = when {
    bytes >= 1024L * 1024 * 1024 -> "%.1f GB".format(bytes / (1024.0 * 1024 * 1024))
    bytes >= 1024L * 1024 -> "%.1f MB".format(bytes / (1024.0 * 1024))
    else -> "%.0f KB".format(bytes / 1024.0)
}

private fun resolveUrl(input: String): String {
    val value = input.trim()
    return when {
        value.startsWith("http://") || value.startsWith("https://") -> value
        value.contains('.') && !value.contains(' ') -> "https://$value"
        else -> "https://www.google.com/search?q=${URLEncoder.encode(value, "UTF-8")}"
    }
}

private const val HOME_URL = "https://www.google.com"
private const val DESKTOP_USER_AGENT =
    "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 Chrome/131.0.0.0 Safari/537.36"
