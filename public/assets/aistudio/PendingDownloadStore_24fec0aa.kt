package com.example.data

import android.content.Context
import android.util.Log
import com.example.api.NetworkModule
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString

/** Everything needed to start a download again: kept while it is running or paused. */
@Serializable
data class PendingDownload(
    val id: Long,
    val title: String,
    val url: String,
    val isVideo: Boolean,
    val isAudioOnly: Boolean,
    val thumbnailUrl: String? = null,
    val outputPath: String? = null,
    val sourceUrl: String = url,
    val paused: Boolean = false
)

/**
 * Persists the requests of unfinished downloads. A paused download has no WorkManager job, so
 * this is the only place that remembers it across a restart of the app.
 */
object PendingDownloadStore {
    private const val PREFS_NAME = "cove_pending_downloads"
    private val lock = Any()

    private fun prefs(context: Context? = NetworkModule.applicationContext) =
        context?.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun save(request: PendingDownload, context: Context? = NetworkModule.applicationContext) {
        val p = prefs(context) ?: return
        synchronized(lock) {
            try {
                p.edit().putString(request.id.toString(), NetworkModule.json.encodeToString(request)).apply()
            } catch (t: Throwable) {
                Log.w("PendingDownloadStore", "Failed to save ${request.id}", t)
            }
        }
    }

    fun get(id: Long, context: Context? = NetworkModule.applicationContext): PendingDownload? {
        val p = prefs(context) ?: return null
        synchronized(lock) {
            val raw = p.getString(id.toString(), null) ?: return null
            return runCatching { NetworkModule.json.decodeFromString<PendingDownload>(raw) }.getOrNull()
        }
    }

    fun all(context: Context? = NetworkModule.applicationContext): List<PendingDownload> {
        val p = prefs(context) ?: return emptyList()
        synchronized(lock) {
            return p.all.values.mapNotNull { raw ->
                runCatching { NetworkModule.json.decodeFromString<PendingDownload>(raw as String) }.getOrNull()
            }
        }
    }

    fun setPaused(id: Long, paused: Boolean, context: Context? = NetworkModule.applicationContext) {
        get(id, context)?.let { save(it.copy(paused = paused), context) }
    }

    fun remove(id: Long, context: Context? = NetworkModule.applicationContext) {
        val p = prefs(context) ?: return
        synchronized(lock) { p.edit().remove(id.toString()).apply() }
    }
}
