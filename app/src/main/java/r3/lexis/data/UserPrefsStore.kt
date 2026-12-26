package r3.lexis.data

import android.content.Context
import org.json.JSONArray

/**
 * Lightweight SharedPreferences-backed storage for recent lookups and bookmarked words.
 */
class UserPrefsStore(context: Context) {
    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun loadRecent(): List<String> = readStringList(KEY_RECENT)

    fun loadBookmarks(): List<String> = readStringList(KEY_BOOKMARKS)

    fun addRecent(word: String): List<String> {
        val cleaned = word.trim()
        if (cleaned.isEmpty()) return loadRecent()
        val updated = buildList {
            add(cleaned)
            for (item in loadRecent()) {
                if (!item.equals(cleaned, ignoreCase = true) && size < MAX_RECENT) {
                    add(item)
                }
            }
        }
        writeStringList(KEY_RECENT, updated)
        return updated
    }

    fun clearRecent(): List<String> {
        writeStringList(KEY_RECENT, emptyList())
        return emptyList()
    }

    fun toggleBookmark(word: String): List<String> {
        val cleaned = word.trim()
        if (cleaned.isEmpty()) return loadBookmarks()
        val current = loadBookmarks()
        val exists = current.any { it.equals(cleaned, ignoreCase = true) }
        val updated = if (exists) {
            current.filterNot { it.equals(cleaned, ignoreCase = true) }
        } else {
            listOf(cleaned) + current
        }
        writeStringList(KEY_BOOKMARKS, updated)
        return updated
    }

    private fun readStringList(key: String): List<String> {
        val raw = prefs.getString(key, null) ?: return emptyList()
        return try {
            val arr = JSONArray(raw)
            List(arr.length()) { arr.optString(it) }.filter { it.isNotBlank() }
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun writeStringList(key: String, list: List<String>) {
        val arr = JSONArray()
        for (item in list) arr.put(item)
        prefs.edit().putString(key, arr.toString()).apply()
    }

    companion object {
        private const val PREFS_NAME = "lexis_prefs"
        private const val KEY_RECENT = "recent_words"
        private const val KEY_BOOKMARKS = "bookmarks"
        private const val MAX_RECENT = 30
    }
}
