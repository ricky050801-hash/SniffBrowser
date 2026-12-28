package com.sniffbrowser.app

import android.annotation.SuppressLint
import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import android.os.Message
import android.widget.Toast
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import com.sniffbrowser.app.data.BraveAdBlocker
import com.sniffbrowser.app.data.BrowserStorage
import com.sniffbrowser.app.data.DownloadViewModel
import com.sniffbrowser.app.data.MediaPlaybackService
import com.sniffbrowser.app.data.MediaSniffer
import com.sniffbrowser.app.data.MediaSnifferBridge
import com.sniffbrowser.app.data.YouTubeEnhancer
import com.sniffbrowser.app.ui.DownloadsScreen
import com.sniffbrowser.app.ui.SmartBrowserScreen
import com.sniffbrowser.app.ui.theme.Background
import com.sniffbrowser.app.ui.theme.SniffBrowserTheme

class MainActivity : ComponentActivity() {
    private val downloadsViewModel by viewModels<DownloadViewModel>()
    private val browserTabs = mutableStateListOf<WebView>()
    private val blockedCounts = mutableStateListOf<Int>()
    private var selectedTabIndex by mutableIntStateOf(0)
    private var pageVersion by mutableIntStateOf(0)
    private var adBlockEnabled by mutableStateOf(true)
    private var cloudflareMode by mutableStateOf(false)
    private var playbackWebView: WebView? = null
    private var customView: View? = null
    private var customViewCallback: WebChromeClient.CustomViewCallback? = null

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), REQUEST_NOTIFICATIONS)
        }
        if (Build.VERSION.SDK_INT <= Build.VERSION_CODES.P &&
            checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(arrayOf(Manifest.permission.WRITE_EXTERNAL_STORAGE), REQUEST_STORAGE)
        }
        adBlockEnabled = BraveAdBlocker.isEnabled(this)
        cloudflareMode = BraveAdBlocker.isCloudflareVerificationMode(this)
        MediaPlaybackService.playbackCommand = { playing ->
            runOnUiThread {
                playbackWebView?.evaluateJavascript(
                    "(function(){document.querySelectorAll('video,audio').forEach(e=>{if(${playing})e.play().catch(()=>{});else e.pause()})})()",
                    null,
                )
            }
        }
        createBrowserTab(HOME_URL)

        setContent {
            SniffBrowserTheme {
                Surface(modifier = Modifier.fillMaxSize(), color = Background) {
                    val navController = rememberNavController()
                    NavHost(navController, startDestination = "browser") {
                        composable("browser") {
                            val currentWebView = selectedWebView()
                            if (currentWebView != null) {
                                SmartBrowserScreen(
                                    webView = currentWebView,
                                    openDownloads = { navController.navigate("downloads") },
                                    openNewTab = { createBrowserTab(HOME_URL) },
                                    closeTab = { closeCurrentTab() },
                                    selectTab = { selectTab(it) },
                                    tabCount = browserTabs.size,
                                    currentTab = selectedTabIndex + 1,
                                    pageVersion = pageVersion,
                                    blockedAdsCount = blockedCounts.getOrElse(selectedTabIndex) { 0 },
                                    adBlockEnabled = adBlockEnabled,
                                    cloudflareMode = cloudflareMode,
                                    onAdBlockChanged = {
                                        BraveAdBlocker.setEnabled(this@MainActivity, it)
                                        adBlockEnabled = it
                                        currentWebView.reload()
                                    },
                                    onCloudflareChanged = {
                                        BraveAdBlocker.setCloudflareVerificationMode(
                                            this@MainActivity,
                                            it,
                                        )
                                        cloudflareMode = it
                                        currentWebView.reload()
                                    },
                                    onDownloadMedia = { item, audioUrl ->
                                        try {
                                            downloadsViewModel.addDownload(
                                                rawUrl = item.url,
                                                referer = item.referer ?: currentWebView.url,
                                                userAgent = item.userAgent,
                                                audioUrl = audioUrl,
                                                pageTitle = currentWebView.title,
                                            )
                                        } catch (error: Exception) {
                                            Toast.makeText(
                                                this@MainActivity,
                                                error.message ?: "Unduhan tidak dapat dimulai.",
                                                Toast.LENGTH_LONG,
                                            ).show()
                                        }
                                    },
                                )
                            }
                        }
                        composable("downloads") {
                            DownloadsScreen(downloadsViewModel) {
                                navController.popBackStack()
                            }
                        }
                    }
                }
            }
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun createBrowserTab(initialUrl: String? = HOME_URL): WebView {
        val view = WebView(this).apply {
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.mediaPlaybackRequiresUserGesture = false
            settings.javaScriptCanOpenWindowsAutomatically = false
            settings.setSupportMultipleWindows(true)
            addJavascriptInterface(
                MediaSnifferBridge(this) { playing, title ->
                    if (playing) playbackWebView = this@apply
                    else if (playbackWebView === this@apply) playbackWebView = null
                    MediaPlaybackService.update(
                        this@MainActivity,
                        title.ifBlank { "Media browser" },
                        playing,
                    )
                },
                "SniffMedia",
            )
            webViewClient = object : WebViewClient() {
                override fun shouldInterceptRequest(
                    view: WebView,
                    request: android.webkit.WebResourceRequest,
                ): android.webkit.WebResourceResponse? {
                    val url = request.url.toString()
                    val cloudflareVerificationMode =
                        BraveAdBlocker.isCloudflareVerificationMode(this@MainActivity)
                    if (BraveAdBlocker.shouldBlock(this@MainActivity, url) ||
                        (!cloudflareVerificationMode && YouTubeEnhancer.shouldBlockAdRequest(url))
                    ) {
                        val index = browserTabs.indexOf(view)
                        if (index >= 0) runOnUiThread {
                            if (index < blockedCounts.size) blockedCounts[index]++
                        }
                        return BraveAdBlocker.emptyResponse()
                    }
                    val acceptHeader = request.requestHeaders.entries
                        .firstOrNull { it.key.equals("Accept", ignoreCase = true) }?.value
                    MediaSniffer.capture(
                        view,
                        url,
                        request.requestHeaders,
                        acceptHeader = acceptHeader,
                        isForMainFrame = request.isForMainFrame,
                    )
                    return super.shouldInterceptRequest(view, request)
                }

                override fun onPageStarted(view: WebView, url: String?, favicon: android.graphics.Bitmap?) {
                    super.onPageStarted(view, url, favicon)
                    MediaSniffer.updatePageContext(
                        view,
                        url.orEmpty(),
                        view.settings.userAgentString.orEmpty(),
                    )
                    runOnUiThread { pageVersion++ }
                }

                override fun onPageFinished(view: WebView, url: String?) {
                    super.onPageFinished(view, url)
                    view.evaluateJavascript(MediaSniffer.javascript(), null)
                    if (!BraveAdBlocker.isCloudflareVerificationMode(this@MainActivity)) {
                        view.evaluateJavascript(YouTubeEnhancer.backgroundScript(), null)
                        if (YouTubeEnhancer.isYouTube(url)) {
                            view.evaluateJavascript(YouTubeEnhancer.script(), null)
                        }
                    }
                    BrowserStorage.addHistory(
                        this@MainActivity,
                        com.sniffbrowser.app.data.SavedPage(view.title.orEmpty(), url.orEmpty()),
                    )
                    runOnUiThread { pageVersion++ }
                }
            }
            webChromeClient = object : WebChromeClient() {
                override fun onProgressChanged(view: WebView, newProgress: Int) {
                    super.onProgressChanged(view, newProgress)
                    runOnUiThread { pageVersion++ }
                }

                override fun onReceivedTitle(view: WebView, title: String?) {
                    super.onReceivedTitle(view, title)
                    runOnUiThread { pageVersion++ }
                }

                override fun onCreateWindow(
                    view: WebView,
                    isDialog: Boolean,
                    isUserGesture: Boolean,
                    resultMsg: Message,
                ): Boolean {
                    if (!isUserGesture) return false
                    val transport = resultMsg.obj as? WebView.WebViewTransport ?: return false
                    val target = createBrowserTab(null)
                    transport.webView = target
                    resultMsg.sendToTarget()
                    return true
                }

                override fun onShowCustomView(view: View, callback: CustomViewCallback) {
                    if (customView != null) {
                        callback.onCustomViewHidden()
                        return
                    }
                    customView = view
                    customViewCallback = callback
                    (window.decorView as ViewGroup).addView(
                        view,
                        ViewGroup.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.MATCH_PARENT,
                        ),
                    )
                    view.systemUiVisibility =
                        View.SYSTEM_UI_FLAG_FULLSCREEN or
                            View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or
                            View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                }

                override fun onHideCustomView() {
                    (customView?.parent as? ViewGroup)?.removeView(customView)
                    customView = null
                    customViewCallback?.onCustomViewHidden()
                    customViewCallback = null
                    window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_VISIBLE
                }
            }
            setDownloadListener { url, userAgent, _, _, _ ->
                try {
                    downloadsViewModel.addDownload(
                        rawUrl = url,
                        referer = this.url,
                        userAgent = userAgent,
                        pageTitle = this.title,
                    )
                } catch (error: Exception) {
                    Toast.makeText(
                        this@MainActivity,
                        error.message ?: "Unduhan tidak dapat dimulai.",
                        Toast.LENGTH_LONG,
                    ).show()
                }
            }
        }
        browserTabs.add(view)
        blockedCounts.add(0)
        selectedTabIndex = browserTabs.lastIndex
        MediaSniffer.updatePageContext(
            view,
            initialUrl.orEmpty(),
            view.settings.userAgentString.orEmpty(),
        )
        initialUrl?.let(view::loadUrl)
        return view
    }

    private fun selectedWebView(): WebView? = browserTabs.getOrNull(selectedTabIndex)

    private fun selectTab(index: Int) {
        if (index in browserTabs.indices) {
            selectedTabIndex = index
            pageVersion++
        }
    }

    private fun closeCurrentTab() {
        val current = selectedWebView() ?: return
        if (browserTabs.size == 1) {
            MediaSniffer.clear(current)
            current.loadUrl(HOME_URL)
            blockedCounts[0] = 0
            return
        }
        if (playbackWebView === current) {
            playbackWebView = null
            MediaPlaybackService.update(this, "", false)
        }
        browserTabs.removeAt(selectedTabIndex)
        blockedCounts.removeAt(selectedTabIndex)
        current.stopLoading()
        current.removeJavascriptInterface("SniffMedia")
        current.webChromeClient = null
        current.webViewClient = WebViewClient()
        current.destroy()
        selectedTabIndex = selectedTabIndex.coerceAtMost(browserTabs.lastIndex)
        pageVersion++
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        if (customView != null) {
            (selectedWebView()?.webChromeClient as? WebChromeClient)?.onHideCustomView()
        } else if (selectedWebView()?.canGoBack() == true) {
            selectedWebView()?.goBack()
        } else {
            super.onBackPressed()
        }
    }

    override fun onDestroy() {
        MediaPlaybackService.playbackCommand = null
        playbackWebView = null
        browserTabs.toList().forEach { view ->
            view.apply {
                stopLoading()
                removeJavascriptInterface("SniffMedia")
                webChromeClient = null
                destroy()
            }
        }
        browserTabs.clear()
        blockedCounts.clear()
        super.onDestroy()
    }
}

private const val HOME_URL = "https://www.google.com"
private const val REQUEST_NOTIFICATIONS = 100
private const val REQUEST_STORAGE = 101
