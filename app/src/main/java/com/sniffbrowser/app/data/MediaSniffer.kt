package com.sniffbrowser.app.data

import android.net.Uri
import android.util.Log
import android.webkit.JavascriptInterface
import android.webkit.WebView
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.net.URI
import java.net.URLDecoder
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.WeakHashMap

enum class MediaKind(val label: String) {
    VIDEO("Video"),
    AUDIO("Audio"),
    FILE("File"),
}

data class DetectedMedia(
    val url: String,
    val kind: MediaKind,
    val extension: String,
    val quality: String?,
    val estimatedBytes: Long?,
    val userAgent: String,
    val referer: String?,
    val estimatedBitrate: Long? = null,
)

object MediaSniffer {
    private val states = WeakHashMap<WebView, MutableStateFlow<List<DetectedMedia>>>()
    private val pageContexts = WeakHashMap<WebView, Pair<String, String>>()
    private val playlistScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val playlistClient = OkHttpClient.Builder()
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(8, TimeUnit.SECONDS)
        .callTimeout(12, TimeUnit.SECONDS)
        .build()
    private val playlistsBeingInspected = ConcurrentHashMap.newKeySet<String>()

    @Synchronized
    fun updatePageContext(webView: WebView, pageUrl: String, userAgent: String) {
        pageContexts[webView] = pageUrl to userAgent
    }

    @Synchronized
    fun stateFor(webView: WebView): kotlinx.coroutines.flow.StateFlow<List<DetectedMedia>> =
        states.getOrPut(webView) { MutableStateFlow(emptyList()) }.asStateFlow()

    @Synchronized
    fun clear(webView: WebView) {
        states[webView]?.value = emptyList()
    }

    @Synchronized
    fun remove(webView: WebView, item: DetectedMedia) {
        states[webView]?.update { items -> items.filterNot { it.url == item.url } }
    }

    fun capture(
        webView: WebView,
        url: String,
        headers: Map<String, String> = emptyMap(),
        contentLength: Long? = null,
        acceptHeader: String? = null,
        isForMainFrame: Boolean = false,
        responseContentType: String? = null,
        declaredContentType: String? = null,
    ) {
        if (!shouldCapture(
                url,
                acceptHeader,
                isForMainFrame,
                responseContentType,
                declaredContentType,
            )
        ) return
        val (pageUrl, defaultUserAgent) = synchronized(this) {
            pageContexts[webView] ?: ("" to "")
        }
        val item = parse(
            url = url,
            userAgent = headers.entries.firstOrNull { it.key.equals("User-Agent", true) }
                ?.value?.takeIf(String::isNotBlank) ?: defaultUserAgent,
            referer = headers.entries.firstOrNull { it.key.equals("Referer", true) }
                ?.value?.takeIf(String::isNotBlank) ?: pageUrl,
            contentLength = contentLength,
        ) ?: return
        val flow = synchronized(this) {
            states.getOrPut(webView) { MutableStateFlow(emptyList()) }
        }
        synchronized(this) {
            flow.update { current ->
                if (current.any { dedupeKey(it.url) == dedupeKey(item.url) }) current
                else current + item
            }
        }
        if (item.extension == "m3u8" && playlistsBeingInspected.add(item.url)) {
            inspectMasterPlaylist(item.url, item, flow)
        }
    }

    fun shouldCapture(
        url: String,
        acceptHeader: String? = null,
        isForMainFrame: Boolean = false,
        responseContentType: String? = null,
        declaredContentType: String? = null,
    ): Boolean {
        if (isForMainFrame) return false
        if (listOf(responseContentType, declaredContentType).any { contentType ->
                contentType?.substringBefore(';')?.trim()
                    ?.equals("text/html", ignoreCase = true) == true
            }
        ) return false
        if (acceptHeader.orEmpty().split(',').any {
                it.substringBefore(';').trim().equals("text/html", ignoreCase = true)
            }
        ) return false
        return parse(url) != null
    }

    fun parse(
        url: String,
        userAgent: String = "",
        referer: String? = null,
        contentLength: Long? = null,
    ): DetectedMedia? {
        val uri = runCatching { Uri.parse(url) }.getOrNull() ?: return null
        val host = uri.host?.lowercase(Locale.ROOT) ?: return null
        val path = uri.path.orEmpty().lowercase(Locale.ROOT)
        if (host in setOf("youtube.com", "www.youtube.com", "m.youtube.com") &&
            (path == "/watch" || path.startsWith("/embed/"))
        ) return null
        if ((host == "youtube-nocookie.com" || host == "www.youtube-nocookie.com") &&
            path.startsWith("/embed/")
        ) return null
        if (host == "youtu.be" || host.endsWith(".youtu.be")) return null

        val isGoogleVideo = host == "googlevideo.com" || host.endsWith(".googlevideo.com")
        val itag = uri.getQueryParameter("itag")
        val isGoogleVideoAudio = isGoogleVideo &&
            itag?.let { value -> value in setOf("139", "140", "141") } == true
        val extension = when {
            isGoogleVideoAudio -> "m4a"
            isGoogleVideo && path.endsWith("/videoplayback") -> "mp4"
            else -> path.substringAfterLast('.', "").takeIf { it.isNotBlank() } ?: return null
        }
        val normalizedExtension = extension.lowercase(Locale.ROOT)
        val kind = when {
            isGoogleVideoAudio -> MediaKind.AUDIO
            normalizedExtension in setOf("m3u8", "mpd", "mp4", "mkv", "webm", "mov", "m4v") ->
                MediaKind.VIDEO
            normalizedExtension in setOf("m4a", "mp3", "aac", "ogg", "wav", "flac") ->
                MediaKind.AUDIO
            normalizedExtension in setOf("zip", "rar", "7z", "apk", "pdf") -> MediaKind.FILE
            else -> return null
        }
        val quality = if (isGoogleVideo) when (itag) {
            "37", "137", "248", "299", "303" -> "1080p"
            "22", "136", "247", "298", "302" -> "720p"
            "135", "244" -> "480p"
            "18", "134", "160", "243" -> "360p"
            "140", "141", "139" -> "Audio M4A"
            else -> itag?.let { "itag $it" }
        } else resolutionFromUrl(url)
        val normalizedUrl = if (isGoogleVideo && path.endsWith("/videoplayback")) {
            removeRangeParameter(url)
        } else {
            url
        }
        return DetectedMedia(
            url = normalizedUrl,
            kind = kind,
            extension = normalizedExtension,
            quality = quality,
            estimatedBytes = contentLength?.takeIf { it > 0 },
            userAgent = userAgent,
            referer = referer,
        )
    }

    private fun inspectMasterPlaylist(
        playlistUrl: String,
        source: DetectedMedia,
        flow: MutableStateFlow<List<DetectedMedia>>,
    ) {
        playlistScope.launch {
            try {
                val request = Request.Builder().url(playlistUrl)
                    .header("User-Agent", source.userAgent.ifBlank { DEFAULT_USER_AGENT })
                    .apply { source.referer?.takeIf(String::isNotBlank)?.let { header("Referer", it) } }
                    .build()
                val variants = playlistClient.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) return@use emptyList()
                    val body = response.body ?: return@use emptyList()
                    val lines = mutableListOf<String>()
                    val reader = body.charStream().buffered()
                    var totalChars = 0
                    while (totalChars < MAX_PLAYLIST_CHARS) {
                        val line = reader.readLine() ?: break
                        totalChars += line.length + 1
                        lines += line
                    }
                    parseMasterVariants(playlistUrl, source, lines)
                }
                if (variants.isNotEmpty()) {
                    flow.update { current ->
                        if (current.none { it.url == playlistUrl }) return@update current
                        val variantUrls = variants.mapTo(HashSet()) { it.url }
                        val retained = current.filterNot {
                            it.url == playlistUrl || it.url in variantUrls
                        }
                        (retained + variants).distinctBy { dedupeKey(it.url) }
                    }
                }
            } catch (error: IOException) {
                Log.w(TAG, "Could not inspect HLS master playlist; keeping original stream", error)
            } finally {
                playlistsBeingInspected.remove(playlistUrl)
            }
        }
    }

    private fun parseMasterVariants(
        playlistUrl: String,
        source: DetectedMedia,
        lines: List<String>,
    ): List<DetectedMedia> {
        if (lines.none { it.startsWith("#EXT-X-STREAM-INF", ignoreCase = true) }) return emptyList()
        val base = runCatching { URI(playlistUrl) }.getOrNull() ?: return emptyList()
        val variants = mutableListOf<DetectedMedia>()
        var attributes: String? = null
        for (line in lines) {
            if (line.startsWith("#EXT-X-STREAM-INF", ignoreCase = true)) {
                attributes = line.substringAfter(':', "")
                continue
            }
            val info = attributes ?: continue
            if (line.isBlank() || line.startsWith("#")) continue
            attributes = null
            val variantUrl = runCatching { base.resolve(line).toString() }.getOrNull() ?: continue
            val resolution = Regex(
                """(?:^|,)\s*RESOLUTION\s*=\s*(\d+)x(\d+)""",
                RegexOption.IGNORE_CASE,
            )
                .find(info)
            val height = resolution?.groupValues?.getOrNull(2)?.toIntOrNull()
            val quality = height?.let { "${it}p" } ?: resolutionFromUrl(variantUrl)
            val bitrate = Regex("""(?:^|,)\s*BANDWIDTH\s*=\s*(\d+)""", RegexOption.IGNORE_CASE)
                .find(info)?.groupValues?.getOrNull(1)?.toLongOrNull()
            val parsed = parse(
                variantUrl,
                source.userAgent,
                source.referer,
            ) ?: continue
            variants += parsed.copy(
                quality = quality ?: parsed.quality,
                estimatedBitrate = bitrate,
            )
        }
        return variants.distinctBy { dedupeKey(it.url) }
    }

    private fun resolutionFromUrl(url: String): String? =
        Regex("""(?:^|[/_.?&=-])(1080|720|480|360)p(?:[/_.?&=-]|$)""", RegexOption.IGNORE_CASE)
            .find(url)?.groupValues?.getOrNull(1)?.let { "${it}p" }

    fun javascript(): String = """
        (function() {
          if (window.__sniffBrowserMediaInstalled) return;
          window.__sniffBrowserMediaInstalled = true;
          const send = (url, kind, type) => {
            try { if (url && window.SniffMedia) window.SniffMedia.found(String(url), kind || '', type || ''); } catch (_) {}
          };
          const scan = (root) => {
            try {
              root.querySelectorAll('video,audio,source').forEach(el => {
                const mime = (el.getAttribute('type') || '').toLowerCase();
                if (mime === 'text/html' || mime.startsWith('text/html;')) return;
                if (el.currentSrc) send(el.currentSrc, el.tagName.toLowerCase(), mime);
                if (el.src) send(el.src, el.tagName.toLowerCase(), mime);
                if (el.getAttribute('src')) send(el.getAttribute('src'), el.tagName.toLowerCase(), mime);
              });
              root.querySelectorAll('a[href]').forEach(el => send(el.href, 'link'));
              root.querySelectorAll('iframe').forEach(frame => {
                try { if (frame.contentDocument) scan(frame.contentDocument); } catch (_) {}
              });
            } catch (_) {}
          };
          scan(document);
          new MutationObserver(() => scan(document)).observe(document, {subtree:true, childList:true, attributes:true, attributeFilter:['src']});
          document.addEventListener('loadedmetadata', e => {
            const el = e.target;
            if (el && (el.currentSrc || el.src)) send(el.currentSrc || el.src, el.tagName.toLowerCase());
          }, true);
        })();
    """.trimIndent()

    fun dedupeKey(url: String): String {
        val uri = runCatching { Uri.parse(url) }.getOrNull()
        val host = uri?.host.orEmpty()
        val parsedUri = uri ?: return url
        if (host.endsWith("googlevideo.com", ignoreCase = true) &&
            parsedUri.path?.endsWith("/videoplayback") == true
        ) {
            val id = parsedUri.getQueryParameter("id").orEmpty()
            val itag = parsedUri.getQueryParameter("itag").orEmpty()
            if (id.isNotBlank() && itag.isNotBlank()) return "$id:$itag"
        }
        return url
    }

    private fun removeRangeParameter(url: String): String {
        val query = Uri.parse(url).encodedQuery ?: return url
        val kept = query.split('&').filterNot { part ->
            runCatching {
                URLDecoder.decode(part.substringBefore('='), Charsets.UTF_8.name())
                    .equals("range", ignoreCase = true)
            }.getOrDefault(false)
        }
        return Uri.parse(url).buildUpon().clearQuery()
            .encodedQuery(kept.joinToString("&").takeIf(String::isNotEmpty))
            .build().toString()
    }

    private const val DEFAULT_USER_AGENT = "SniffBrowser/1.0 (Android)"
    private const val MAX_PLAYLIST_CHARS = 512 * 1024
    private const val TAG = "MediaSniffer"
}

class MediaSnifferBridge(
    private val webView: WebView,
    private val onPlaybackState: (Boolean, String) -> Unit,
) {
    @JavascriptInterface
    fun found(
        url: String,
        @Suppress("UNUSED_PARAMETER") source: String,
        contentType: String,
    ) {
        MediaSniffer.capture(webView, url, declaredContentType = contentType)
    }

    @JavascriptInterface
    fun playback(playing: Boolean, title: String?) {
        onPlaybackState(playing, title.orEmpty())
    }
}
