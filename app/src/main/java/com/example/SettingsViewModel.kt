package com.example

import android.app.Application
import android.os.Environment
import android.os.StatFs
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import coil.Coil
import coil.annotation.ExperimentalCoilApi
import com.example.api.NetworkModule
import com.yausername.youtubedl_android.YoutubeDL
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale

data class StorageStats(
    val videoBytes: Long = 0L,
    val videoCount: Int = 0,
    val audioBytes: Long = 0L,
    val audioCount: Int = 0,
    val imageBytes: Long = 0L,
    val imageCount: Int = 0,
    val availableBytes: Long = 0L,
    val savePath: String = "",
    val cacheBytes: Long = 0L,
    val isLoading: Boolean = true
) {
    val totalMediaBytes: Long
        get() = videoBytes + audioBytes + imageBytes
    val totalMediaCount: Int
        get() = videoCount + audioCount + imageCount
}

sealed interface ExtractorUpdateState {
    object Idle : ExtractorUpdateState
    object Updating : ExtractorUpdateState
    data class Success(val message: String) : ExtractorUpdateState
    data class Error(val message: String) : ExtractorUpdateState
}

class SettingsViewModel(application: Application) : AndroidViewModel(application) {
    private val appContext = application.applicationContext

    private val _storageStats = MutableStateFlow(StorageStats())
    val storageStats: StateFlow<StorageStats> = _storageStats.asStateFlow()

    private val _extractorState = MutableStateFlow<ExtractorUpdateState>(ExtractorUpdateState.Idle)
    val extractorState: StateFlow<ExtractorUpdateState> = _extractorState.asStateFlow()

    private val _isClearingCache = MutableStateFlow(false)
    val isClearingCache: StateFlow<Boolean> = _isClearingCache.asStateFlow()

    init {
        refreshStorageAndCacheStats()
    }

    fun refreshStorageAndCacheStats() {
        viewModelScope.launch {
            val stats = withContext(Dispatchers.IO) {
                computeStorageStats()
            }
            _storageStats.value = stats
        }
    }

    @OptIn(ExperimentalCoilApi::class)
    fun clearAppCache(onDone: (String) -> Unit = {}) {
        if (_isClearingCache.value) return
        viewModelScope.launch {
            _isClearingCache.value = true
            val freedBytes = withContext(Dispatchers.IO) {
                var cleared = 0L
                runCatching {
                    val loader = Coil.imageLoader(appContext)
                    loader.memoryCache?.clear()
                    loader.diskCache?.clear()
                }
                val cacheRoot = appContext.cacheDir
                if (cacheRoot.exists()) {
                    cleared += deleteChildrenSafely(cacheRoot)
                }
                appContext.externalCacheDir?.let { extCache ->
                    if (extCache.exists()) {
                        cleared += deleteChildrenSafely(extCache)
                    }
                }
                cleared
            }
            refreshStorageAndCacheStats()
            _isClearingCache.value = false
            val formatted = formatStorageSize(freedBytes)
            onDone(if (freedBytes > 0L) "تم تنظيف $formatted من الذاكرة المؤقتة" else "الذاكرة المؤقتة نظيفة بالفعل")
        }
    }

    fun updateExtractorEngine() {
        if (_extractorState.value is ExtractorUpdateState.Updating) return
        viewModelScope.launch {
            _extractorState.value = ExtractorUpdateState.Updating
            val result = withContext(Dispatchers.IO) {
                try {
                    val ytdl = YoutubeDL.getInstance()
                    ytdl.init(appContext)
                    val status = try {
                        ytdl.updateYoutubeDL(appContext, YoutubeDL.UpdateChannel.NIGHTLY)
                    } catch (_: Throwable) {
                        ytdl.updateYoutubeDL(appContext, YoutubeDL.UpdateChannel.STABLE)
                    }
                    val msg = when (status) {
                        YoutubeDL.UpdateStatus.DONE -> "تم تحديث المحرك لأحدث إصدار"
                        YoutubeDL.UpdateStatus.ALREADY_UP_TO_DATE -> "المحرك محدّث بالفعل"
                        else -> "تمت مراجعة التحديثات"
                    }
                    ExtractorUpdateState.Success(msg)
                } catch (e: Throwable) {
                    ExtractorUpdateState.Error("تعذر التحديث: التحقق من الاتصال")
                }
            }
            _extractorState.value = result
        }
    }

    private fun computeStorageStats(): StorageStats {
        val repo = NetworkModule.downloadRepository
        val activeBase = repo.getCoveBaseDir(appContext)

        val candidateBases = linkedSetOf<File>().apply {
            add(activeBase)
            add(File(Environment.getExternalStorageDirectory(), "Cove"))
            add(File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), "Cove"))
            appContext.getExternalFilesDir(null)?.let { add(File(it, "Cove")) }
        }

        val seenFiles = HashSet<String>()
        var videoBytes = 0L
        var videoCount = 0
        var audioBytes = 0L
        var audioCount = 0
        var imageBytes = 0L
        var imageCount = 0

        for (base in candidateBases) {
            if (!base.exists()) continue
            listOf("Cove Video", "Cove Audio", "Cove Image").forEach { sub ->
                val dir = File(base, sub)
                if (!dir.exists() || !dir.isDirectory) return@forEach
                dir.listFiles()?.forEach { file ->
                    if (!file.isFile || file.length() <= 0L) return@forEach
                    if (!seenFiles.add(file.absolutePath)) return@forEach
                    if (file.name.endsWith(".thumb.jpg") || file.name.startsWith(".cove-cover-") || file.name.startsWith(".cove-staging-")) {
                        return@forEach
                    }
                    when (sub) {
                        "Cove Video" -> {
                            videoBytes += file.length()
                            videoCount++
                        }
                        "Cove Audio" -> {
                            audioBytes += file.length()
                            audioCount++
                        }
                        "Cove Image" -> {
                            imageBytes += file.length()
                            imageCount++
                        }
                    }
                }
            }
        }

        val avail = runCatching {
            val stat = StatFs(activeBase.absolutePath)
            stat.availableBytes
        }.getOrDefault(0L)

        val cacheSize = dirSize(appContext.cacheDir) + (appContext.externalCacheDir?.let(::dirSize) ?: 0L)

        return StorageStats(
            videoBytes = videoBytes,
            videoCount = videoCount,
            audioBytes = audioBytes,
            audioCount = audioCount,
            imageBytes = imageBytes,
            imageCount = imageCount,
            availableBytes = avail,
            savePath = activeBase.absolutePath,
            cacheBytes = cacheSize,
            isLoading = false
        )
    }

    private fun dirSize(dir: File?): Long {
        if (dir == null || !dir.exists()) return 0L
        if (dir.isFile) return dir.length()
        var total = 0L
        dir.listFiles()?.forEach { child ->
            total += if (child.isDirectory) dirSize(child) else child.length()
        }
        return total
    }

    private fun deleteChildrenSafely(dir: File): Long {
        var deleted = 0L
        dir.listFiles()?.forEach { child ->
            deleted += deleteRecursivelyCounted(child)
        }
        return deleted
    }

    private fun deleteRecursivelyCounted(target: File): Long {
        var total = 0L
        if (target.isDirectory) {
            target.listFiles()?.forEach { child ->
                total += deleteRecursivelyCounted(child)
            }
        } else {
            total += target.length()
        }
        runCatching { target.delete() }
        return total
    }
}

internal fun formatStorageSize(bytes: Long): String {
    if (bytes <= 0L) return "0 MB"
    val gb = bytes / (1024.0 * 1024.0 * 1024.0)
    if (gb >= 1.0) return String.format(Locale.US, "%.2f GB", gb)
    val mb = bytes / (1024.0 * 1024.0)
    if (mb >= 1.0) return String.format(Locale.US, "%.1f MB", mb)
    val kb = bytes / 1024.0
    return String.format(Locale.US, "%.0f KB", kb.coerceAtLeast(1.0))
}
