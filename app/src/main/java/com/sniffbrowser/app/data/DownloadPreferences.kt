package com.sniffbrowser.app.data

import android.content.Context

class DownloadPreferences(context: Context) {
    private val preferences = context.getSharedPreferences("download_settings", Context.MODE_PRIVATE)

    var defaultThreads: Int
        get() = preferences.getInt(KEY_THREADS, 0).coerceIn(0, 16)
        set(value) {
            preferences.edit().putInt(KEY_THREADS, value.coerceIn(0, 16)).apply()
        }

    var speedLimitKbPerSecond: Int
        get() = preferences.getInt(KEY_SPEED_LIMIT, 0).coerceAtLeast(0)
        set(value) {
            preferences.edit().putInt(KEY_SPEED_LIMIT, value.coerceAtLeast(0)).apply()
        }

    var maxConcurrentDownloads: Int
        get() = preferences.getInt(KEY_CONCURRENT, 3).coerceIn(1, 5)
        set(value) {
            preferences.edit().putInt(KEY_CONCURRENT, value.coerceIn(1, 5)).apply()
        }

    var wifiOnly: Boolean
        get() = preferences.getBoolean(KEY_WIFI_ONLY, false)
        set(value) {
            preferences.edit().putBoolean(KEY_WIFI_ONLY, value).apply()
        }

    companion object {
        const val AUTO_THREADS = 0
        private const val KEY_THREADS = "default_threads"
        private const val KEY_SPEED_LIMIT = "speed_limit_kbps"
        private const val KEY_CONCURRENT = "max_concurrent"
        private const val KEY_WIFI_ONLY = "wifi_only"
    }
}
