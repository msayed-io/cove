package com.example

import android.app.Application
import android.content.Context
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.api.NetworkModule
import com.example.download.DownloadScheduler
import com.example.domain.ScrapedMedia
import com.example.domain.ScrapedItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class DownloadItem(
    val id: Long,
    val title: String,
    val mediaUrl: String,
    val isVideo: Boolean,
    val statusText: String,
    val progress: Float, // 0.0f to 1.0f, or -1.0f for indeterminate
    val localUri: String? = null,
    val timestamp: Long = System.currentTimeMillis(),
    val thumbnailUrl: String? = null,
    // Live telemetry (in-memory only) — mirrors what the ongoing notification shows.
    val bytesDownloaded: Long = -1L,
    val totalBytes: Long = -1L,
    val speedBytesPerSec: Long = -1L,
    val etaSeconds: Long = -1L,
    /** The user paused this download; its bytes are kept and "استئناف" continues it. */
    val isPaused: Boolean = false
)

sealed interface ScrapingState {
    object Idle : ScrapingState
    object Loading : ScrapingState
    data class Success(val media: ScrapedMedia) : ScrapingState
    data class Error(val message: String) : ScrapingState
}

sealed interface SearchState {
    object Idle : SearchState
}

class DownloadViewModel(application: Application) : AndroidViewModel(application) {
    private val context = application.applicationContext

    var inputUrl by mutableStateOf("")
    var requestedTab by mutableStateOf<ScreenTab?>(null)
    var browserUrl by mutableStateOf("https://www.google.com")
    
    private val _scrapingState = MutableStateFlow<ScrapingState>(ScrapingState.Idle)
    val scrapingState = _scrapingState.asStateFlow()

    private val downloadRepository = NetworkModule.downloadRepository
    val downloads = downloadRepository.downloadsFlow.asStateFlow()

    private val getStreamUseCase = NetworkModule.getStreamUseCase

    fun setUrl(url: String) {
        inputUrl = url
    }

    fun clearUrl() {
        inputUrl = ""
    }

    fun onUrlInput(url: String) {
        if (ContentFilter.isBlockedUrl(url) || ContentFilter.containsBlockedContent(url)) {
            android.widget.Toast.makeText(context, "عذراً، تم حظر هذا الرابط لتجنب الأغاني والموسيقى تماشياً مع قيمنا الإسلامية.", android.widget.Toast.LENGTH_LONG).show()
            return
        }
        inputUrl = url
        fetchMedia()
        requestedTab = ScreenTab.DOWNLOAD
    }

    fun fetchMedia() {
        val input = inputUrl.trim()
        if (input.isEmpty()) {
            _scrapingState.value = ScrapingState.Error("الرجاء إدخال رابط")
            return
        }

        if (ContentFilter.isBlockedUrl(input) || ContentFilter.containsBlockedContent(input)) {
            _scrapingState.value = ScrapingState.Error("عذراً، يُمنع تحميل الأغاني والموسيقى تماشياً مع قيمنا وأخلاقياتنا الإسلامية لتجنب الذنوب.")
            return
        }

        val extractedUrl = extractHttpUrl(input) ?: input
        val isWebUrl = android.util.Patterns.WEB_URL.matcher(input).matches() || extractHttpUrl(input) != null

        // Check if it's a URL
        if (isWebUrl) {
            _scrapingState.value = ScrapingState.Loading
            viewModelScope.launch {
                try {
                    val isYouTube = extractedUrl.contains("youtube.com", ignoreCase = true) ||
                        extractedUrl.contains("youtu.be", ignoreCase = true) ||
                        extractedUrl.contains("youtube-nocookie.com", ignoreCase = true)
                    if (isYouTube) {
                        val videoId = downloadRepository.extractYouTubeVideoId(extractedUrl)
                            ?: extractedUrl.substringAfterLast("/").substringBefore("?").substringBefore("&")

                        var media: ScrapedMedia? = null
                        try {
                            val streams = getStreamUseCase(videoId)
                            if (streams != null) {
                                if (ContentFilter.containsBlockedContent(streams.title)) {
                                    _scrapingState.value = ScrapingState.Error("عذراً، تم حظر هذا المحتوى لتضمينه مواد موسيقية/أغاني.")
                                    return@launch
                                }
                                media = ScrapedMedia(
                                    title = streams.title,
                                    mediaUrl = extractedUrl,
                                    isVideo = true,
                                    thumbnailUrl = streams.thumbnailUrl,
                                    sourceUrl = extractedUrl,
                                    items = listOf(ScrapedItem(url = extractedUrl, isVideo = true, thumbnailUrl = streams.thumbnailUrl, title = streams.title))
                                )
                            }
                        } catch (e: Exception) {
                            Log.w("DownloadViewModel", "getStreamUseCase failed, falling back to fetchMediaInfo: ${e.message}")
                        }

                        if (media == null) {
                            media = downloadRepository.fetchMediaInfo(extractedUrl)
                        }

                        if (ContentFilter.containsBlockedContent(media.title)) {
                            _scrapingState.value = ScrapingState.Error("عذراً، تم حظر هذا المحتوى لتضمينه مواد موسيقية/أغاني.")
                            return@launch
                        }
                        _scrapingState.value = ScrapingState.Success(media)
                    } else {
                        // For non-YouTube links, use our super fast and robust scraper
                        val media = downloadRepository.fetchMediaInfo(extractedUrl)
                        if (ContentFilter.containsBlockedContent(media.filterTitle)) {
                            _scrapingState.value = ScrapingState.Error("عذراً، تم حظر هذا المحتوى لتضمينه مواد موسيقية/أغاني.")
                            return@launch
                        }
                        _scrapingState.value = ScrapingState.Success(media)
                    }
                } catch (e: Exception) {
                    Log.e("DownloadViewModel", "Error fetching media", e)
                    _scrapingState.value = ScrapingState.Error("حدث خطأ: ${e.localizedMessage}")
                }
            }
        } else {
            // It's a search query - this will be handled by SearchViewModel in MainActivity
            requestedTab = ScreenTab.DOWNLOAD
        }
    }

    private fun extractHttpUrl(text: String): String? {
        val matcher = java.util.regex.Pattern
            .compile("https?://[\\w\\-]+(\\.[\\w\\-]+)+[/#?]?\\S*", java.util.regex.Pattern.CASE_INSENSITIVE)
            .matcher(text)
        return if (matcher.find()) {
            matcher.group().trim().trimEnd('.', ',', ')', ';', '!', '?', '"', '\'', '»', '›')
        } else {
            null
        }
    }

    fun downloadMedia(media: ScrapedMedia) {
        downloadUrl(
            title = media.title,
            url = media.mediaUrl,
            isVideo = media.isVideo,
            isAudioOnly = false,
            thumbnailUrl = media.thumbnailUrl,
            sourceUrl = media.sourceUrl.ifBlank { media.mediaUrl }
        )
    }

    fun downloadUrl(
        title: String,
        url: String,
        isVideo: Boolean,
        isAudioOnly: Boolean,
        thumbnailUrl: String? = null,
        sourceUrl: String = url
    ) {
        _scrapingState.value = ScrapingState.Idle
        inputUrl = "" // Clear after trigger
        val effectiveSourceUrl = sourceUrl.ifBlank { url }

        viewModelScope.launch {
            try {
                val downloadId = DownloadScheduler.generateDownloadId()

                // Register the item off the main thread (resolves folders / writes a probe file)
                // so the UI can show it instantly; the worker reuses the very same entry and
                // output path, which is what makes resuming work.
                val item = withContext(Dispatchers.IO) {
                    downloadRepository.registerPendingDownload(
                        context = context,
                        downloadId = downloadId,
                        title = title,
                        url = url,
                        isVideo = isVideo,
                        isAudioOnly = isAudioOnly,
                        thumbnailUrl = thumbnailUrl,
                        sourceUrl = effectiveSourceUrl
                    )
                }

                DownloadScheduler.enqueue(
                    context = context,
                    downloadId = downloadId,
                    title = title,
                    url = url,
                    isVideo = isVideo,
                    isAudioOnly = isAudioOnly,
                    thumbnailUrl = thumbnailUrl,
                    outputPath = item.localUri,
                    sourceUrl = effectiveSourceUrl
                )
            } catch (e: Exception) {
                Log.e("DownloadViewModel", "Failed to enqueue background download", e)
                android.widget.Toast.makeText(
                    context,
                    "تعذر بدء التنزيل: ${e.localizedMessage ?: e.message}",
                    android.widget.Toast.LENGTH_LONG
                ).show()
            }
        }
    }

    fun downloadDirectUrl(ctx: Context, title: String, url: String, isVideo: Boolean, isAudioOnly: Boolean, thumbnailUrl: String? = null) {
        downloadUrl(title, url, isVideo, isAudioOnly, thumbnailUrl)
    }

    /** Cancels a running or paused background download and removes its card immediately. */
    fun cancelDownload(id: Long) {
        try {
            downloadRepository.markCancelledByUser(id)
            downloadRepository.stopActiveNetworkTask(id)
            DownloadScheduler.cancel(context, id)
            downloadRepository.cancelAndRemoveDownload(id)
            com.example.download.DownloadNotifications.cancelProgress(context, id)
        } catch (e: Exception) {
            Log.e("DownloadViewModel", "Failed to cancel download $id", e)
        }
    }

    /** Pauses a running download. Its bytes are kept so that [resumeDownload] continues from them. */
    fun pauseDownload(id: Long) {
        try {
            downloadRepository.pauseDownload(id)
            DownloadScheduler.cancel(context, id)
            com.example.download.DownloadNotifications.cancelProgress(context, id)
        } catch (e: Exception) {
            Log.e("DownloadViewModel", "Failed to pause download $id", e)
        }
    }

    /** Continues a paused download from the bytes already on the device. */
    fun resumeDownload(id: Long) {
        val pending = downloadRepository.prepareResume(id)
        if (pending == null) {
            android.widget.Toast.makeText(context, "تعذر استئناف هذا التنزيل، أعد تنزيله", android.widget.Toast.LENGTH_LONG).show()
            return
        }
        DownloadScheduler.enqueue(
            context = context,
            downloadId = pending.id,
            title = pending.title,
            url = pending.url,
            isVideo = pending.isVideo,
            isAudioOnly = pending.isAudioOnly,
            thumbnailUrl = pending.thumbnailUrl,
            outputPath = pending.outputPath,
            sourceUrl = pending.sourceUrl,
            replace = true
        )
    }

    fun renameDownload(id: Long, newTitle: String, onResult: (Boolean) -> Unit = {}) {
        viewModelScope.launch {
            val success = withContext(Dispatchers.IO) {
                downloadRepository.renameItem(context, id, newTitle)
            }
            onResult(success)
        }
    }

    fun deleteDownload(id: Long) {
        viewModelScope.launch {
            try {
                // Stop any pending/running work before removing the entry and its file.
                DownloadScheduler.cancel(context, id)
            } catch (e: Exception) {
                Log.w("DownloadViewModel", "Failed to cancel work for $id", e)
            }
            downloadRepository.deleteItem(id)
        }
    }

    override fun onCleared() {
        super.onCleared()
    }
}
