package com.sniffbrowser.app.data

import android.content.Context
import android.webkit.WebResourceResponse
import java.io.ByteArrayInputStream
import java.util.Locale

object BraveAdBlocker {
    private const val PREFERENCES = "browser_preferences"
    private const val KEY_ENABLED = "brave_adblock_enabled"
    private const val KEY_CLOUDFLARE = "cloudflare_verification_mode"
    private val blockedHosts = setOf(
        "doubleclick.net",
        "googlesyndication.com",
        "googleadservices.com",
        "adservice.google.com",
        "pagead2.googlesyndication.com",
        "adnxs.com",
        "popads.net",
        "popcash.net",
        "exoclick.com",
        "juicyads.com",
        "trafficjunky.com",
        "taboola.com",
        "outbrain.com",
        "mgid.com",
        "criteo.com",
        "scorecardresearch.com",
        "analytics.google.com",
    )

    fun isEnabled(context: Context): Boolean =
        preferences(context).getBoolean(KEY_ENABLED, true)

    fun setEnabled(context: Context, enabled: Boolean) {
        preferences(context).edit().putBoolean(KEY_ENABLED, enabled).apply()
    }

    fun isCloudflareVerificationMode(context: Context): Boolean =
        preferences(context).getBoolean(KEY_CLOUDFLARE, false)

    fun setCloudflareVerificationMode(context: Context, enabled: Boolean) {
        preferences(context).edit().putBoolean(KEY_CLOUDFLARE, enabled).apply()
    }

    fun shouldBlock(context: Context, url: String): Boolean {
        if (!isEnabled(context) || isCloudflareVerificationMode(context)) return false
        val host = runCatching { android.net.Uri.parse(url).host }.getOrNull()
            ?.lowercase(Locale.ROOT) ?: return false
        return blockedHosts.any { host == it || host.endsWith(".$it") }
    }

    fun emptyResponse(): WebResourceResponse =
        WebResourceResponse("text/plain", "UTF-8", ByteArrayInputStream(ByteArray(0)))

    private fun preferences(context: Context) =
        context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE)
}
