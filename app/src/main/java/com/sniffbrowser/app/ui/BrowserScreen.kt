package com.sniffbrowser.app.ui

import android.webkit.WebView
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.ArrowForward
import androidx.compose.material.icons.filled.BookmarkBorder
import androidx.compose.material.icons.filled.DesktopWindows
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Tab
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.sniffbrowser.app.ui.theme.Accent
import com.sniffbrowser.app.ui.theme.Border
import com.sniffbrowser.app.ui.theme.SecondaryText
import com.sniffbrowser.app.ui.theme.Surface
import java.net.URLEncoder

private const val HOME_URL = "https://www.google.com"

@Composable
fun BrowserScreen(
    webView: WebView,
    openDownloads: () -> Unit,
    openNewTab: () -> Unit,
) {
    var address by remember { mutableStateOf(webView.url ?: HOME_URL) }
    var isLoading by remember { mutableStateOf(false) }
    var menuExpanded by remember { mutableStateOf(false) }
    var desktopMode by remember { mutableStateOf(false) }
    var mediaCount by remember { mutableIntStateOf(0) }
    var tabCount by remember { mutableIntStateOf(1) }
    var dialogMessage by remember { mutableStateOf<String?>(null) }

    Column(modifier = Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(
                modifier = Modifier.weight(1f).background(Surface, RoundedCornerShape(14.dp))
                    .padding(horizontal = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Default.Search, null, tint = SecondaryText)
                BasicTextField(
                    value = address,
                    onValueChange = { address = it },
                    modifier = Modifier.weight(1f).padding(horizontal = 8.dp, vertical = 12.dp),
                    singleLine = true,
                    textStyle = MaterialTheme.typography.bodyMedium.copy(color = Color.White),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Go),
                    keyboardActions = KeyboardActions(onGo = { webView.loadUrl(resolveUrl(address)) }),
                    decorationBox = { inner ->
                        if (address.isEmpty()) Text("URL atau cari di Google", color = SecondaryText)
                        inner()
                    },
                )
                IconButton(onClick = {
                    if (isLoading) webView.stopLoading() else webView.reload()
                    isLoading = !isLoading
                }) {
                    Icon(
                        if (isLoading) Icons.Default.Stop else Icons.Default.Refresh,
                        contentDescription = if (isLoading) "Berhenti" else "Muat ulang",
                        tint = Color.White,
                    )
                }
            }
            OutlinedButton(
                onClick = { mediaCount += 1 },
                shape = RoundedCornerShape(12.dp),
                border = BorderStroke(1.dp, Border),
                contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 10.dp),
            ) {
                Icon(Icons.Default.Download, null, tint = Accent)
                Text("$mediaCount", color = Accent, modifier = Modifier.padding(start = 4.dp))
            }
            androidx.compose.foundation.layout.Box {
                IconButton(onClick = { menuExpanded = true }) {
                    Icon(Icons.Default.MoreVert, "Menu", tint = Color.White)
                }
                DropdownMenu(expanded = menuExpanded, onDismissRequest = { menuExpanded = false }) {
                    DropdownMenuItem(
                        text = { Text("Tab Baru") },
                        onClick = {
                            tabCount++
                            openNewTab()
                            menuExpanded = false
                        },
                    )
                    DropdownMenuItem(
                        text = { Text(if (desktopMode) "Mode Seluler" else "Mode Desktop") },
                        leadingIcon = { Icon(Icons.Default.DesktopWindows, null) },
                        onClick = {
                            desktopMode = !desktopMode
                            webView.settings.userAgentString =
                                if (desktopMode) DESKTOP_USER_AGENT else null
                            webView.reload()
                            menuExpanded = false
                        },
                    )
                    DropdownMenuItem(
                        text = { Text("Bookmark") },
                        leadingIcon = { Icon(Icons.Default.BookmarkBorder, null) },
                        onClick = { dialogMessage = "Bookmark tersimpan"; menuExpanded = false },
                    )
                    DropdownMenuItem(
                        text = { Text("Pengaturan") },
                        onClick = { dialogMessage = "Pengaturan browser"; menuExpanded = false },
                    )
                }
            }
        }

        AndroidView(
            factory = { webView },
            modifier = Modifier.weight(1f).fillMaxWidth(),
        )

        Row(
            modifier = Modifier.fillMaxWidth()
                .background(Surface, RoundedCornerShape(topStart = 16.dp, topEnd = 16.dp))
                .padding(horizontal = 12.dp, vertical = 4.dp),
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
            IconButton(onClick = { dialogMessage = "Jumlah tab: $tabCount" }) {
                Icon(Icons.Default.Tab, "Tab", tint = Color.White)
            }
            IconButton(onClick = openDownloads) {
                Icon(Icons.Default.Download, "Manajer Unduhan", tint = Color.White)
            }
        }
    }

    dialogMessage?.let { message ->
        AlertDialog(
            onDismissRequest = { dialogMessage = null },
            title = { Text(message) },
            confirmButton = { TextButton(onClick = { dialogMessage = null }) { Text("OK") } },
            containerColor = Surface,
        )
    }
}

private fun resolveUrl(input: String): String {
    val value = input.trim()
    return when {
        value.startsWith("http://") || value.startsWith("https://") -> value
        value.contains('.') && !value.contains(' ') -> "https://$value"
        else -> "https://www.google.com/search?q=${URLEncoder.encode(value, "UTF-8")}"
    }
}

private const val DESKTOP_USER_AGENT =
    "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 Chrome/131.0.0.0 Safari/537.36"
