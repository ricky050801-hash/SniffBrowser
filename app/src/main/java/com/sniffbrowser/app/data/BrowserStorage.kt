package com.sniffbrowser.app.data

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

data class SavedPage(val title: String, val url: String)

object BrowserStorage {
    private const val PREFERENCES = "browser_preferences"
    private const val BOOKMARKS = "browser_bookmarks"
    private const val HISTORY = "browser_history"

    fun saveBookmark(context: Context, page: SavedPage) {
        val pages = read(context, BOOKMARKS).filterNot { it.url == page.url }.toMutableList()
        pages.add(0, page)
        write(context, BOOKMARKS, pages.take(MAX_PAGES))
    }

    fun addHistory(context: Context, page: SavedPage) {
        if (page.url.isBlank()) return
        val pages = read(context, HISTORY).filterNot { it.url == page.url }.toMutableList()
        pages.add(0, page)
        write(context, HISTORY, pages.take(MAX_PAGES))
    }

    fun bookmarks(context: Context): List<SavedPage> = read(context, BOOKMARKS)

    fun history(context: Context): List<SavedPage> = read(context, HISTORY)

    private fun read(context: Context, key: String): List<SavedPage> {
        val value = context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE)
            .getString(key, "[]") ?: "[]"
        return runCatching {
            val array = JSONArray(value)
            List(array.length()) { index ->
                val item = array.getJSONObject(index)
                SavedPage(item.optString("title"), item.optString("url"))
            }
        }.getOrDefault(emptyList())
    }

    private fun write(context: Context, key: String, pages: List<SavedPage>) {
        val array = JSONArray()
        pages.forEach { page ->
            array.put(JSONObject().put("title", page.title).put("url", page.url))
        }
        context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE)
            .edit().putString(key, array.toString()).apply()
    }

    private const val MAX_PAGES = 100
}
