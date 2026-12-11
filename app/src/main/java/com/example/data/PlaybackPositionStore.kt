package com.example.data

import android.content.Context
import android.content.SharedPreferences
import android.net.Uri
import org.json.JSONObject
import java.io.File
import java.util.Locale

/**
 * Persists exact playback timestamps per video/audio item across sessions, tabs, and app restarts.
 * Keeps entries bounded via LRU eviction and clears completed items automatically.
 */
class PlaybackPositionStore(prefs: SharedPreferences? = null) {

    data class SavedEntry(
        val positionMs: Long,
        val updatedAtMs: Long
    )

    private val lock = Any()
    @Volatile
    private var backingPrefs: SharedPreferences? = prefs
    private val entries = LinkedHashMap<String, SavedEntry>()

    init {
        prefs?.let { loadFromPrefsLocked(it) }
    }

    fun attachContext(context: Context) {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        synchronized(lock) {
            if (backingPrefs === prefs) return
            backingPrefs = prefs
            loadFromPrefsLocked(prefs)
        }
    }

    fun getSavedPosition(key: String): Long {
        if (key.isBlank()) return 0L
        synchronized(lock) {
            val entry = entries[key] ?: return 0L
            return if (entry.positionMs >= MIN_RESUME_POSITION_MS) entry.positionMs else 0L
        }
    }

    /**
     * Updates the in-memory timestamp immediately and optionally flushes to SharedPreferences.
     * Clears the entry if the user rewound near 0 or finished the video.
     */
    fun savePosition(
        key: String,
        positionMs: Long,
        durationMs: Long = 0L,
        flushToDisk: Boolean = true,
        nowMs: Long = System.currentTimeMillis()
    ) {
        if (key.isBlank()) return
        synchronized(lock) {
            if (shouldClearPosition(positionMs, durationMs)) {
                val removed = entries.remove(key) != null
                if (removed && flushToDisk) {
                    persistToPrefsLocked()
                }
                return
            }

            entries.remove(key)
            entries[key] = SavedEntry(positionMs = positionMs, updatedAtMs = nowMs)
            while (entries.size > MAX_ENTRIES) {
                val eldestKey = entries.entries.firstOrNull()?.key ?: break
                entries.remove(eldestKey)
            }
            if (flushToDisk) {
                persistToPrefsLocked()
            }
        }
    }

    fun clearPosition(key: String, flushToDisk: Boolean = true) {
        if (key.isBlank()) return
        synchronized(lock) {
            val removed = entries.remove(key) != null
            if (removed && flushToDisk) {
                persistToPrefsLocked()
            }
        }
    }

    fun flush() {
        synchronized(lock) {
            persistToPrefsLocked()
        }
    }

    private fun loadFromPrefsLocked(prefs: SharedPreferences) {
        val raw = prefs.getString(KEY_JSON_MAP, null) ?: return
        runCatching {
            val root = JSONObject(raw)
            val parsed = mutableListOf<Pair<String, SavedEntry>>()
            val keys = root.keys()
            while (keys.hasNext()) {
                val k = keys.next()
                val obj = root.optJSONObject(k) ?: continue
                val pos = obj.optLong("p", 0L)
                val updated = obj.optLong("u", 0L)
                if (k.isNotBlank() && pos >= MIN_RESUME_POSITION_MS) {
                    parsed.add(k to SavedEntry(positionMs = pos, updatedAtMs = updated))
                }
            }
            parsed.sortBy { it.second.updatedAtMs }
            val startIdx = (parsed.size - MAX_ENTRIES).coerceAtLeast(0)
            // Keep any fresher in-memory writes made before attachContext() was called.
            val existing = HashMap(entries)
            entries.clear()
            for (i in startIdx until parsed.size) {
                val (k, entry) = parsed[i]
                entries[k] = entry
            }
            for ((k, memEntry) in existing) {
                val diskEntry = entries[k]
                if (diskEntry == null || memEntry.updatedAtMs >= diskEntry.updatedAtMs) {
                    entries.remove(k)
                    entries[k] = memEntry
                }
            }
        }
    }

    private fun persistToPrefsLocked() {
        val prefs = backingPrefs ?: return
        runCatching {
            val root = JSONObject()
            for ((k, entry) in entries) {
                val obj = JSONObject()
                obj.put("p", entry.positionMs)
                obj.put("u", entry.updatedAtMs)
                root.put(k, obj)
            }
            prefs.edit().putString(KEY_JSON_MAP, root.toString()).apply()
        }
    }

    companion object {
        private const val PREFS_NAME = "cove_playback_positions"
        private const val KEY_JSON_MAP = "positions_v1"
        const val MIN_RESUME_POSITION_MS = 2_000L
        const val COMPLETION_END_MARGIN_MS = 3_000L
        const val COMPLETION_RATIO = 0.97f
        const val MAX_ENTRIES = 300

        val shared: PlaybackPositionStore by lazy { PlaybackPositionStore() }

        fun init(context: Context) {
            shared.attachContext(context)
        }

        fun shouldClearPosition(positionMs: Long, durationMs: Long): Boolean {
            if (positionMs < MIN_RESUME_POSITION_MS) return true
            if (durationMs > 0L) {
                if (positionMs >= durationMs) return true
                if (durationMs > MIN_RESUME_POSITION_MS && positionMs >= durationMs - COMPLETION_END_MARGIN_MS) {
                    return true
                }
                if (durationMs >= 20_000L && positionMs.toFloat() / durationMs.toFloat() >= COMPLETION_RATIO) {
                    return true
                }
            }
            return false
        }

        fun keyForLocalPath(pathOrUri: String): String {
            val trimmed = pathOrUri.trim()
            if (trimmed.isBlank()) return ""
            val rawPath = if (trimmed.startsWith("file://", ignoreCase = true)) {
                runCatching { Uri.parse(trimmed).path }.getOrNull()
                    ?: Uri.decode(trimmed.removePrefix("file://"))
            } else {
                trimmed
            }
            if (rawPath.isBlank()) return ""
            val file = File(rawPath)
            val normalized = if (file.exists()) {
                runCatching { file.canonicalPath }.getOrDefault(file.absolutePath)
            } else {
                file.absolutePath
            }
            return "local:$normalized"
        }

        fun keyForOnline(idOrUrl: String, fallbackUrl: String = ""): String {
            val primary = idOrUrl.trim()
            if (primary.startsWith("/") || primary.startsWith("file://", ignoreCase = true)) {
                return keyForLocalPath(primary)
            }
            if (primary.isNotBlank()) {
                return if (primary.startsWith("http://", ignoreCase = true) ||
                    primary.startsWith("https://", ignoreCase = true)
                ) {
                    "url:${primary.substringBefore('#')}"
                } else {
                    "online:$primary"
                }
            }
            val fallback = fallbackUrl.trim()
            if (fallback.startsWith("/") || fallback.startsWith("file://", ignoreCase = true)) {
                return keyForLocalPath(fallback)
            }
            return if (fallback.isNotBlank()) "url:${fallback.substringBefore('#')}" else ""
        }

        fun formatTimestamp(positionMs: Long): String {
            val safeSeconds = (positionMs / 1000L).coerceAtLeast(0L)
            val hours = safeSeconds / 3600L
            val minutes = (safeSeconds % 3600L) / 60L
            val seconds = safeSeconds % 60L
            return if (hours > 0L) {
                String.format(Locale.US, "%d:%02d:%02d", hours, minutes, seconds)
            } else {
                String.format(Locale.US, "%02d:%02d", minutes, seconds)
            }
        }
    }
}
