package com.example.data

import android.content.Context
import android.util.Log
import com.example.api.NetworkModule
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString

@Serializable
data class DownloadFileMetadata(
    val sourceUrl: String = "",
    val customTitle: String? = null,
    val downloadedAt: Long = 0L
)

/**
 * Persists per-file metadata (original source URL, custom renamed title, download timestamp)
 * across app restarts so that files scanned from disk retain their exact origin URL.
 */
object DownloadMetadataStore {
    private const val PREFS_NAME = "cove_download_metadata"
    private val lock = Any()

    private fun prefs(context: Context? = NetworkModule.applicationContext) =
        context?.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun save(
        path: String,
        sourceUrl: String,
        customTitle: String? = null,
        downloadedAt: Long = System.currentTimeMillis(),
        context: Context? = NetworkModule.applicationContext
    ) {
        if (path.isBlank()) return
        val p = prefs(context) ?: return
        synchronized(lock) {
            try {
                val existing = get(path, context)
                val merged = DownloadFileMetadata(
                    sourceUrl = sourceUrl.ifBlank { existing?.sourceUrl.orEmpty() },
                    customTitle = customTitle?.takeIf { it.isNotBlank() } ?: existing?.customTitle,
                    downloadedAt = if (downloadedAt > 0L) downloadedAt else (existing?.downloadedAt ?: System.currentTimeMillis())
                )
                p.edit().putString(path, NetworkModule.json.encodeToString(merged)).apply()
            } catch (t: Throwable) {
                Log.w("DownloadMetadataStore", "Failed to save metadata for $path", t)
            }
        }
    }

    fun get(
        path: String,
        context: Context? = NetworkModule.applicationContext
    ): DownloadFileMetadata? {
        if (path.isBlank()) return null
        val p = prefs(context) ?: return null
        synchronized(lock) {
            val raw = p.getString(path, null) ?: return null
            return runCatching {
                NetworkModule.json.decodeFromString<DownloadFileMetadata>(raw)
            }.getOrNull()
        }
    }

    fun migrate(
        oldPath: String,
        newPath: String,
        newCustomTitle: String?,
        context: Context? = NetworkModule.applicationContext
    ) {
        if (oldPath.isBlank() || newPath.isBlank()) return
        val p = prefs(context) ?: return
        synchronized(lock) {
            try {
                val existing = get(oldPath, context)
                val updated = DownloadFileMetadata(
                    sourceUrl = existing?.sourceUrl.orEmpty(),
                    customTitle = newCustomTitle?.takeIf { it.isNotBlank() } ?: existing?.customTitle,
                    downloadedAt = existing?.downloadedAt ?: 0L
                )
                val editor = p.edit()
                if (oldPath != newPath) {
                    editor.remove(oldPath)
                }
                editor.putString(newPath, NetworkModule.json.encodeToString(updated))
                editor.apply()
            } catch (t: Throwable) {
                Log.w("DownloadMetadataStore", "Failed to migrate metadata $oldPath -> $newPath", t)
            }
        }
    }

    fun remove(
        path: String,
        context: Context? = NetworkModule.applicationContext
    ) {
        if (path.isBlank()) return
        val p = prefs(context) ?: return
        synchronized(lock) {
            p.edit().remove(path).apply()
        }
    }
}
