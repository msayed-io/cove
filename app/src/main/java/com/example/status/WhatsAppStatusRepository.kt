package com.example.status

import android.content.Context
import android.content.SharedPreferences
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.system.Os
import android.util.Log
import com.example.DownloadItem
import com.example.api.NetworkModule
import com.example.data.DownloadMetadataStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileNotFoundException
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class WhatsAppStatusItem(
    val id: Long,
    val key: String,
    val fileName: String,
    val isVideo: Boolean,
    val sizeBytes: Long,
    val lastModified: Long,
    val localFilePath: String?,
    val safDocumentUri: Uri?,
    val durationMs: Long?,
    val isSaved: Boolean
)

sealed interface StatusSaveResult {
    data class Saved(val targetFile: File) : StatusSaveResult
    object AlreadySaved : StatusSaveResult
    data class Error(val message: String) : StatusSaveResult
}

/**
 * Lightweight persisted store for saved status keys (`fileName|sizeBytes`) and auto-save toggle.
 */
object WhatsAppStatusStore {
    private const val PREFS_NAME = "cove_whatsapp_status_prefs"
    private const val KEY_SAVED_KEYS = "saved_status_keys"
    private const val KEY_AUTO_SAVE_ENABLED = "auto_save_enabled"
    private const val MAX_STORED_KEYS = 1_500

    private val lock = Any()

    private fun prefs(context: Context): SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun buildKey(fileName: String, sizeBytes: Long): String = "$fileName|$sizeBytes"

    fun isSaved(context: Context, key: String): Boolean {
        synchronized(lock) {
            return prefs(context).getStringSet(KEY_SAVED_KEYS, emptySet())?.contains(key) == true
        }
    }

    fun getSavedKeys(context: Context): Set<String> {
        synchronized(lock) {
            return prefs(context).getStringSet(KEY_SAVED_KEYS, emptySet())?.toSet() ?: emptySet()
        }
    }

    fun markSaved(context: Context, key: String) {
        synchronized(lock) {
            val sp = prefs(context)
            val current = sp.getStringSet(KEY_SAVED_KEYS, emptySet())?.toMutableSet() ?: mutableSetOf()
            if (current.add(key)) {
                val trimmed = if (current.size > MAX_STORED_KEYS) {
                    current.toList().takeLast(MAX_STORED_KEYS).toSet()
                } else {
                    current
                }
                sp.edit().putStringSet(KEY_SAVED_KEYS, trimmed).apply()
            }
        }
    }

    fun isAutoSaveEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_AUTO_SAVE_ENABLED, false)

    fun setAutoSaveEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_AUTO_SAVE_ENABLED, enabled).apply()
    }
}

/**
 * Loads WhatsApp statuses from Direct or SAF sources, manages the SAF cache directory
 * (`cacheDir/wa-status/`), and saves statuses atomically into Cove's standard media folders.
 */
object WhatsAppStatusRepository {

    private const val TAG = "WhatsAppStatusRepo"
    private const val SAF_CACHE_DIR = "wa-status"
    private const val SAF_CACHE_MAX_AGE_MS = 24 * 60 * 60 * 1000L
    private const val SAF_CACHE_MAX_BYTES = 150L * 1024 * 1024
    private const val STATUS_NAME_PREFIX = "ستوري واتساب"
    private const val TEMP_COPY_PREFIX = ".cove-cover-status-tmp-"

    private val recentObservedSizes = LinkedHashMap<String, Long>()
    private val sizeLock = Any()

    data class LoadResult(
        val source: StatusSource,
        val items: List<WhatsAppStatusItem>
    )

    suspend fun loadStatuses(
        context: Context,
        hasStoragePermission: Boolean
    ): LoadResult = withContext(Dispatchers.IO) {
        cleanupSafCache(context)

        val source = WhatsAppStatusLocator.locate(
            context = context,
            hasStoragePermission = hasStoragePermission
        )

        val previousSizes = synchronized(sizeLock) { recentObservedSizes.toMap() }
        val nowMs = System.currentTimeMillis()

        val (candidates, observedSizes) = when (source) {
            is StatusSource.Direct -> WhatsAppStatusLocator.listDirectCandidates(
                dirs = source.dirs,
                nowMs = nowMs,
                previousSizes = previousSizes
            )
            is StatusSource.Saf -> WhatsAppStatusLocator.listSafCandidates(
                context = context,
                treeUri = source.treeUri,
                statusDocumentId = source.statusDocumentId,
                nowMs = nowMs,
                previousSizes = previousSizes
            )
            is StatusSource.NeedsAccess, StatusSource.Empty -> emptyList<StatusFileCandidate>() to emptyMap()
        }

        synchronized(sizeLock) {
            recentObservedSizes.clear()
            recentObservedSizes.putAll(observedSizes)
        }

        val savedKeys = WhatsAppStatusStore.getSavedKeys(context)
        val items = candidates.map { candidate ->
            val key = WhatsAppStatusStore.buildKey(candidate.fileName, candidate.sizeBytes)
            val directPath = candidate.file?.absolutePath
            val stableIdSource = directPath ?: candidate.documentUri?.toString() ?: key
            val durationMs = if (candidate.isVideo && directPath != null) {
                extractVideoDurationMs(directPath)
            } else {
                null
            }
            WhatsAppStatusItem(
                id = stableIdSource.hashCode().toLong(),
                key = key,
                fileName = candidate.fileName,
                isVideo = candidate.isVideo,
                sizeBytes = candidate.sizeBytes,
                lastModified = candidate.lastModified,
                localFilePath = directPath,
                safDocumentUri = candidate.documentUri,
                durationMs = durationMs,
                isSaved = savedKeys.contains(key)
            )
        }

        LoadResult(source = source, items = items)
    }

    /**
     * Ensures a local `File` exists for [item]. For `Direct`, returns the original file path
     * without copying. For `Saf`, copies on demand into `cacheDir/wa-status/`.
     */
    suspend fun ensureReadableLocalFile(
        context: Context,
        item: WhatsAppStatusItem
    ): File? = withContext(Dispatchers.IO) {
        val directPath = item.localFilePath
        if (directPath != null) {
            val file = File(directPath)
            return@withContext if (file.isFile && file.length() > 0L) file else null
        }

        val docUri = item.safDocumentUri ?: return@withContext null
        val cacheDir = File(context.cacheDir, SAF_CACHE_DIR).apply { if (!exists()) mkdirs() }
        val safeName = "${(item.key.hashCode().toLong() and 0xFFFFFFFFL)}_${sanitizeCacheFileName(item.fileName)}"
        val cachedFile = File(cacheDir, safeName)
        if (cachedFile.isFile && cachedFile.length() == item.sizeBytes && item.sizeBytes > 0L) {
            cachedFile.setLastModified(System.currentTimeMillis())
            return@withContext cachedFile
        }

        val tempFile = File(cacheDir, ".tmp_${System.nanoTime()}_$safeName")
        try {
            val input = context.contentResolver.openInputStream(docUri) ?: return@withContext null
            input.use { stream ->
                copyStream(stream, tempFile)
            }
            if (tempFile.length() <= 0L) {
                tempFile.delete()
                return@withContext null
            }
            atomicRenameOrMove(tempFile, cachedFile)
            cachedFile
        } catch (t: Throwable) {
            Log.w(TAG, "Failed to cache SAF status ${item.fileName}", t)
            tempFile.delete()
            null
        }
    }

    /**
     * Builds a [DownloadItem] matching `DownloadRepository.scanDownloadedFiles()` for gallery display
     * without inserting into `downloadsFlow` or "ملفاتي".
     */
    fun toGalleryDownloadItem(item: WhatsAppStatusItem, localPath: String): DownloadItem {
        val displayTitle = buildStatusDisplayTitle(item.lastModified)
        return DownloadItem(
            id = localPath.hashCode().toLong(),
            title = displayTitle,
            mediaUrl = "",
            isVideo = item.isVideo,
            statusText = "اكتمل بنجاح",
            progress = 1f,
            localUri = localPath,
            timestamp = item.lastModified,
            thumbnailUrl = if (!item.isVideo) localPath else null
        )
    }

    /**
     * Saves a single status atomically into Cove's `Cove Video` or `Cove Image` directory,
     * records metadata in [DownloadMetadataStore], refreshes [DownloadRepository.scanDownloadedFiles],
     * and marks the key in [WhatsAppStatusStore].
     */
    suspend fun saveStatus(
        context: Context,
        item: WhatsAppStatusItem,
        refreshGalleryIndex: Boolean = true,
        baseDirOverride: File? = null
    ): StatusSaveResult = withContext(Dispatchers.IO) {
        if (WhatsAppStatusStore.isSaved(context, item.key)) {
            return@withContext StatusSaveResult.AlreadySaved
        }

        val baseDir = baseDirOverride ?: runCatching {
            NetworkModule.downloadRepository.getCoveBaseDir(context)
        }.getOrElse {
            File(context.getExternalFilesDir(null) ?: context.filesDir, "Cove")
        }
        val subFolderName = if (item.isVideo) "Cove Video" else "Cove Image"
        val targetDir = File(baseDir, subFolderName)
        if (!targetDir.exists() && !targetDir.mkdirs()) {
            return@withContext StatusSaveResult.Error("تعذر الوصول إلى مجلد الحفظ في Cove.")
        }

        val extension = item.fileName.substringAfterLast('.', if (item.isVideo) "mp4" else "jpg").lowercase()
        val stem = buildStatusDisplayTitle(item.lastModified)
        val targetFile = reserveUniqueStatusFile(targetDir, stem, extension)
        val tempFile = File(targetDir, "$TEMP_COPY_PREFIX${System.nanoTime()}.$extension")

        try {
            val usableSpace = runCatching { targetDir.usableSpace }.getOrDefault(Long.MAX_VALUE)
            if (item.sizeBytes > 0L && usableSpace in 1L until item.sizeBytes + 512 * 1024L) {
                return@withContext StatusSaveResult.Error("مساحة التخزين ممتلئة، تعذر حفظ الستوري.")
            }

            if (item.localFilePath != null) {
                val srcFile = File(item.localFilePath)
                if (!srcFile.isFile || !srcFile.exists()) {
                    return@withContext StatusSaveResult.Error("اختفى الملف أو تم حذفه من واتساب.")
                }
                srcFile.inputStream().use { input ->
                    copyStream(input, tempFile)
                }
            } else if (item.safDocumentUri != null) {
                val input = context.contentResolver.openInputStream(item.safDocumentUri)
                    ?: return@withContext StatusSaveResult.Error("اختفى الملف أو تعذرت قراءته من المجلد المختار.")
                input.use { stream ->
                    copyStream(stream, tempFile)
                }
            } else {
                return@withContext StatusSaveResult.Error("تعذر العثور على مصدر الملف.")
            }

            if (tempFile.length() <= 0L) {
                tempFile.delete()
                return@withContext StatusSaveResult.Error("الملف فارغ أو اختفى أثناء النسخ.")
            }

            atomicRenameOrMove(tempFile, targetFile)

            DownloadMetadataStore.save(
                path = targetFile.absolutePath,
                sourceUrl = "whatsapp-status",
                customTitle = targetFile.nameWithoutExtension,
                downloadedAt = System.currentTimeMillis(),
                context = context
            )
            WhatsAppStatusStore.markSaved(context, item.key)
            if (refreshGalleryIndex) {
                NetworkModule.downloadRepository.scanDownloadedFiles()
            }
            StatusSaveResult.Saved(targetFile)
        } catch (e: FileNotFoundException) {
            tempFile.delete()
            StatusSaveResult.Error("اختفى الملف أو تم حذفه من واتساب أثناء الحفظ.")
        } catch (e: SecurityException) {
            tempFile.delete()
            StatusSaveResult.Error("إذن الوصول إلى التخزين مرفوض.")
        } catch (e: IOException) {
            tempFile.delete()
            val msg = e.message.orEmpty().lowercase()
            if (msg.contains("space") || msg.contains("enospc")) {
                StatusSaveResult.Error("مساحة التخزين ممتلئة، تعذر حفظ الستوري.")
            } else {
                StatusSaveResult.Error("تعذر حفظ الستوري: تأكد من توفر مساحة وأذونات التخزين.")
            }
        } catch (t: Throwable) {
            tempFile.delete()
            Log.e(TAG, "Unexpected error saving status ${item.fileName}", t)
            StatusSaveResult.Error("حدث خطأ غير متوقع أثناء حفظ الستوري.")
        }
    }

    /**
     * Generates a readable Arabic file title such as `ستوري واتساب 2026-12-09 16.20`.
     */
    fun buildStatusDisplayTitle(timestampMs: Long): String {
        val safeTs = if (timestampMs > 0L) timestampMs else System.currentTimeMillis()
        val formatted = SimpleDateFormat("yyyy-MM-dd HH.mm", Locale.US).format(Date(safeTs))
        return "$STATUS_NAME_PREFIX $formatted"
    }

    /**
     * Reserves `<stem>.<ext>`, or `<stem> (2).<ext>`, `<stem> (3).<ext>`, etc. to avoid conflicts.
     */
    fun reserveUniqueStatusFile(
        targetDir: File,
        stem: String,
        extension: String,
        isTaken: (File) -> Boolean = { it.exists() }
    ): File {
        val cleanExt = extension.trimStart('.').ifBlank { "mp4" }
        var index = 1
        while (true) {
            val suffix = if (index == 1) "" else " ($index)"
            val candidate = File(targetDir, "$stem$suffix.$cleanExt")
            if (!isTaken(candidate)) {
                return candidate
            }
            index++
        }
    }

    fun cleanupSafCache(
        context: Context,
        nowMs: Long = System.currentTimeMillis(),
        maxAgeMs: Long = SAF_CACHE_MAX_AGE_MS,
        maxTotalBytes: Long = SAF_CACHE_MAX_BYTES
    ) {
        val cacheDir = File(context.cacheDir, SAF_CACHE_DIR)
        if (!cacheDir.isDirectory) return
        val files = cacheDir.listFiles()?.filter { it.isFile }?.toMutableList() ?: return

        val iterator = files.iterator()
        while (iterator.hasNext()) {
            val f = iterator.next()
            if (nowMs - f.lastModified() > maxAgeMs) {
                runCatching { f.delete() }
                iterator.remove()
            }
        }

        var totalBytes = files.sumOf { it.length() }
        if (totalBytes > maxTotalBytes) {
            files.sortBy { it.lastModified() }
            for (oldest in files) {
                if (totalBytes <= maxTotalBytes) break
                val len = oldest.length()
                if (runCatching { oldest.delete() }.getOrDefault(false)) {
                    totalBytes -= len
                }
            }
        }
    }

    private fun extractVideoDurationMs(path: String): Long? {
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(path)
            retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull()
        } catch (_: Throwable) {
            null
        } finally {
            runCatching { retriever.release() }
        }
    }

    private fun sanitizeCacheFileName(name: String): String =
        name.replace(Regex("[^\\w.\\-]"), "_")

    private fun copyStream(input: InputStream, target: File) {
        FileOutputStream(target).use { output ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                output.write(buffer, 0, read)
            }
            output.fd.sync()
        }
    }

    private fun atomicRenameOrMove(tempFile: File, targetFile: File) {
        val renamedViaOs = runCatching {
            Os.rename(tempFile.absolutePath, targetFile.absolutePath)
            targetFile.exists() && targetFile.length() > 0L
        }.getOrDefault(false)
        if (!renamedViaOs && !tempFile.renameTo(targetFile)) {
            tempFile.copyTo(targetFile, overwrite = true)
            tempFile.delete()
        }
    }
}
