package com.example.status

import android.app.Application
import android.net.Uri
import android.os.Build
import android.os.FileObserver
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.DownloadItem
import com.example.hasStoragePermission
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

enum class StatusFilterTab(val label: String) {
    ALL("الكل"),
    IMAGES("صور"),
    VIDEOS("فيديو")
}

data class WhatsAppStatusUiState(
    val source: StatusSource = StatusSource.Empty,
    val isLoading: Boolean = true,
    val isRefreshing: Boolean = false,
    val items: List<WhatsAppStatusItem> = emptyList(),
    val selectedTab: StatusFilterTab = StatusFilterTab.ALL,
    val autoSaveEnabled: Boolean = false,
    val savingIds: Set<Long> = emptySet(),
    val isSavingAll: Boolean = false,
    val safCachedPaths: Map<String, String> = emptyMap(),
    val errorMessage: String? = null,
    val statusMessage: String? = null
) {
    val filteredItems: List<WhatsAppStatusItem>
        get() = when (selectedTab) {
            StatusFilterTab.ALL -> items
            StatusFilterTab.IMAGES -> items.filter { !it.isVideo }
            StatusFilterTab.VIDEOS -> items.filter { it.isVideo }
        }

    val unsavedCount: Int
        get() = items.count { !it.isSaved }
}

class WhatsAppStatusViewModel(application: Application) : AndroidViewModel(application) {
    private val appContext = application.applicationContext

    private val _uiState = MutableStateFlow(
        WhatsAppStatusUiState(
            autoSaveEnabled = WhatsAppStatusStore.isAutoSaveEnabled(appContext)
        )
    )
    val uiState: StateFlow<WhatsAppStatusUiState> = _uiState.asStateFlow()

    private val observers = mutableListOf<FileObserver>()
    private var observedPaths: Set<String> = emptySet()
    private var observerDebounceJob: Job? = null
    private var refreshJob: Job? = null
    private val cachingInFlight = HashSet<String>()

    fun refreshStatuses(hasPermission: Boolean = hasStoragePermission(appContext), triggerAutoSave: Boolean = false) {
        refreshJob?.cancel()
        refreshJob = viewModelScope.launch {
            _uiState.update { state ->
                state.copy(
                    isLoading = state.items.isEmpty() && state.isLoading,
                    isRefreshing = true
                )
            }

            try {
                val result = WhatsAppStatusRepository.loadStatuses(
                    context = appContext,
                    hasStoragePermission = hasPermission
                )
                _uiState.update { state ->
                    state.copy(
                        source = result.source,
                        isLoading = false,
                        isRefreshing = false,
                        items = result.items
                    )
                }

                if (result.source is StatusSource.Direct) {
                    startDirectObservers(result.source.dirs)
                } else {
                    stopObservers()
                }

                if (triggerAutoSave && WhatsAppStatusStore.isAutoSaveEnabled(appContext)) {
                    StatusAutoSaveWorker.triggerImmediateIfEnabled(appContext)
                }
            } catch (se: SecurityException) {
                _uiState.update {
                    it.copy(
                        isLoading = false,
                        isRefreshing = false,
                        source = StatusSource.NeedsAccess(AccessReason.PERMISSION_REQUIRED),
                        errorMessage = "إذن الوصول إلى التخزين مرفوض."
                    )
                }
            } catch (t: Throwable) {
                _uiState.update {
                    it.copy(
                        isLoading = false,
                        isRefreshing = false,
                        errorMessage = "تعذر قراءة حالات واتساب حالياً."
                    )
                }
            }
        }
    }

    fun selectTab(tab: StatusFilterTab) {
        _uiState.update { it.copy(selectedTab = tab) }
    }

    fun setAutoSaveEnabled(enabled: Boolean) {
        WhatsAppStatusStore.setAutoSaveEnabled(appContext, enabled)
        _uiState.update { it.copy(autoSaveEnabled = enabled) }
        StatusAutoSaveWorker.setAutoSaveSchedule(appContext, enabled)
        _uiState.update {
            it.copy(
                statusMessage = if (enabled) {
                    "تم تفعيل الحفظ التلقائي للستوريات"
                } else {
                    "تم إيقاف الحفظ التلقائي"
                }
            )
        }
    }

    fun saveStatus(item: WhatsAppStatusItem) {
        if (item.isSaved || _uiState.value.savingIds.contains(item.id)) return
        viewModelScope.launch {
            _uiState.update { it.copy(savingIds = it.savingIds + item.id) }
            val result = WhatsAppStatusRepository.saveStatus(appContext, item, refreshGalleryIndex = true)
            when (result) {
                is StatusSaveResult.Saved -> {
                    _uiState.update { state ->
                        state.copy(
                            savingIds = state.savingIds - item.id,
                            items = state.items.map {
                                if (it.key == item.key) it.copy(isSaved = true) else it
                            },
                            statusMessage = "تم حفظ الستوري في ملفاتي"
                        )
                    }
                }
                StatusSaveResult.AlreadySaved -> {
                    _uiState.update { state ->
                        state.copy(
                            savingIds = state.savingIds - item.id,
                            items = state.items.map {
                                if (it.key == item.key) it.copy(isSaved = true) else it
                            }
                        )
                    }
                }
                is StatusSaveResult.Error -> {
                    _uiState.update { state ->
                        state.copy(
                            savingIds = state.savingIds - item.id,
                            errorMessage = result.message
                        )
                    }
                }
            }
        }
    }

    fun saveAllUnsaved() {
        val unsaved = _uiState.value.items.filter { !it.isSaved }
        if (unsaved.isEmpty() || _uiState.value.isSavingAll) return

        viewModelScope.launch {
            _uiState.update { it.copy(isSavingAll = true) }
            var savedCount = 0
            var firstError: String? = null
            val savedKeys = HashSet<String>()

            for (item in unsaved) {
                when (val result = WhatsAppStatusRepository.saveStatus(appContext, item, refreshGalleryIndex = false)) {
                    is StatusSaveResult.Saved -> {
                        savedCount++
                        savedKeys.add(item.key)
                    }
                    StatusSaveResult.AlreadySaved -> {
                        savedKeys.add(item.key)
                    }
                    is StatusSaveResult.Error -> {
                        if (firstError == null) firstError = result.message
                    }
                }
            }

            if (savedCount > 0) {
                withContext(Dispatchers.IO) {
                    com.example.api.NetworkModule.downloadRepository.scanDownloadedFiles()
                }
            }

            _uiState.update { state ->
                state.copy(
                    isSavingAll = false,
                    items = state.items.map {
                        if (savedKeys.contains(it.key)) it.copy(isSaved = true) else it
                    },
                    statusMessage = if (savedCount > 0) "تم حفظ $savedCount ستوري في ملفاتي" else null,
                    errorMessage = if (savedCount == 0) firstError else null
                )
            }
        }
    }

    fun onSafTreePicked(uri: Uri?) {
        if (uri == null) return
        viewModelScope.launch {
            val accepted = withContext(Dispatchers.IO) {
                WhatsAppStatusLocator.acceptAndPersistSafTree(appContext, uri)
            }
            if (accepted != null) {
                refreshStatuses(hasStoragePermission(appContext), triggerAutoSave = true)
            } else {
                _uiState.update {
                    it.copy(
                        errorMessage = "المجلد المختار لا يحتوي على مجلد .Statuses. يرجى اختيار مجلد WhatsApp أو .Statuses."
                    )
                }
            }
        }
    }

    fun ensureSafThumbnail(item: WhatsAppStatusItem) {
        if (item.localFilePath != null || item.safDocumentUri == null) return
        if (_uiState.value.safCachedPaths.containsKey(item.key)) return
        synchronized(cachingInFlight) {
            if (!cachingInFlight.add(item.key)) return
        }
        viewModelScope.launch {
            try {
                val cached = WhatsAppStatusRepository.ensureReadableLocalFile(appContext, item)
                if (cached != null) {
                    _uiState.update { state ->
                        state.copy(safCachedPaths = state.safCachedPaths + (item.key to cached.absolutePath))
                    }
                }
            } finally {
                synchronized(cachingInFlight) {
                    cachingInFlight.remove(item.key)
                }
            }
        }
    }

    fun prepareGalleryLaunch(
        tappedItem: WhatsAppStatusItem,
        displayedItems: List<WhatsAppStatusItem>,
        onReady: (List<DownloadItem>, DownloadItem) -> Unit
    ) {
        viewModelScope.launch {
            val targetFile = WhatsAppStatusRepository.ensureReadableLocalFile(appContext, tappedItem)
            if (targetFile == null || !targetFile.isFile) {
                _uiState.update {
                    it.copy(errorMessage = "اختفى هذا الملف أو تعذّر فتحه من واتساب.")
                }
                refreshStatuses()
                return@launch
            }

            val galleryItems = withContext(Dispatchers.IO) {
                val out = mutableListOf<DownloadItem>()
                for (item in displayedItems) {
                    val file = if (item.key == tappedItem.key) {
                        targetFile
                    } else {
                        WhatsAppStatusRepository.ensureReadableLocalFile(appContext, item)
                    }
                    if (file != null && file.isFile) {
                        out.add(WhatsAppStatusRepository.toGalleryDownloadItem(item, file.absolutePath))
                    }
                }
                out
            }

            val tappedGalleryItem = galleryItems.firstOrNull { it.localUri == targetFile.absolutePath }
                ?: WhatsAppStatusRepository.toGalleryDownloadItem(tappedItem, targetFile.absolutePath)

            onReady(galleryItems.ifEmpty { listOf(tappedGalleryItem) }, tappedGalleryItem)
        }
    }

    fun stopWatching() {
        stopObservers()
    }

    fun consumeError() {
        _uiState.update { it.copy(errorMessage = null) }
    }

    fun consumeStatusMessage() {
        _uiState.update { it.copy(statusMessage = null) }
    }

    private fun startDirectObservers(dirs: List<File>) {
        val paths = dirs.map { it.absolutePath }.toSet()
        if (paths == observedPaths && observers.isNotEmpty()) return
        stopObservers()
        observedPaths = paths

        val eventMask = FileObserver.CLOSE_WRITE or FileObserver.MOVED_TO or FileObserver.DELETE
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val observer = object : FileObserver(dirs, eventMask) {
                override fun onEvent(event: Int, path: String?) {
                    scheduleObserverRefresh()
                }
            }
            runCatching {
                observer.startWatching()
                observers.add(observer)
            }
        } else {
            for (dir in dirs) {
                @Suppress("DEPRECATION")
                val observer = object : FileObserver(dir.absolutePath, eventMask) {
                    override fun onEvent(event: Int, path: String?) {
                        scheduleObserverRefresh()
                    }
                }
                runCatching {
                    observer.startWatching()
                    observers.add(observer)
                }
            }
        }
    }

    private fun scheduleObserverRefresh() {
        observerDebounceJob?.cancel()
        observerDebounceJob = viewModelScope.launch {
            delay(800L)
            refreshStatuses(hasStoragePermission(appContext), triggerAutoSave = false)
        }
    }

    private fun stopObservers() {
        observerDebounceJob?.cancel()
        observers.forEach { obs -> runCatching { obs.stopWatching() } }
        observers.clear()
        observedPaths = emptySet()
    }

    override fun onCleared() {
        stopObservers()
        super.onCleared()
    }
}
