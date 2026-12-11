package com.example

import android.app.Activity
import android.content.ComponentName
import android.content.Context
import android.content.pm.ActivityInfo
import android.net.Uri
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.example.api.NetworkModule
import com.example.data.PlaybackPositionStore
import com.example.domain.SearchResult
import com.example.domain.StreamInfo
import com.google.common.util.concurrent.ListenableFuture
import com.google.common.util.concurrent.MoreExecutors
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

data class PlayableItem(
    val id: String, // videoId for online, or path for local
    val title: String,
    val artist: String,
    val url: String, // resolved stream URL or local file path
    val thumbnailUrl: String,
    val isLocal: Boolean,
    val durationSeconds: Long = 0L,
    val viewCountText: String = ""
)

data class ResumedPlaybackBanner(
    val mediaKey: String,
    val positionMs: Long,
    val formattedTime: String,
    val eventId: Long = System.nanoTime()
)

class PlayerViewModel internal constructor(
    private val positionStore: PlaybackPositionStore
) : ViewModel() {

    constructor() : this(PlaybackPositionStore.shared)

    private var controllerFuture: ListenableFuture<MediaController>? = null
    private val _player = MutableStateFlow<Player?>(null)
    val player = _player.asStateFlow()

    private val _isPlaying = MutableStateFlow(false)
    val isPlaying = _isPlaying.asStateFlow()

    private val _isResolvingStream = MutableStateFlow(false)
    val isResolvingStream = _isResolvingStream.asStateFlow()

    private val _isBuffering = MutableStateFlow(false)
    val isBuffering = _isBuffering.asStateFlow()

    private val _playbackError = MutableStateFlow<String?>(null)
    val playbackError = _playbackError.asStateFlow()

    private val _currentMediaItem = MutableStateFlow<MediaItem?>(null)
    val currentMediaItem = _currentMediaItem.asStateFlow()

    // Real-time playback status flows
    private val _playbackPosition = MutableStateFlow(0L)
    val playbackPosition = _playbackPosition.asStateFlow()

    private val _playbackDuration = MutableStateFlow(0L)
    val playbackDuration = _playbackDuration.asStateFlow()

    private val _playbackProgress = MutableStateFlow(0f)
    val playbackProgress = _playbackProgress.asStateFlow()

    private val _resumedBanner = MutableStateFlow<ResumedPlaybackBanner?>(null)
    val resumedBanner = _resumedBanner.asStateFlow()

    // Fullscreen player sheet visible state
    private val _showFullPlayer = MutableStateFlow(false)
    val showFullPlayer = _showFullPlayer.asStateFlow()

    // Playback Queue state management
    private val _playQueue = MutableStateFlow<List<PlayableItem>>(emptyList())
    val playQueue = _playQueue.asStateFlow()

    private val _currentIndex = MutableStateFlow(-1)
    val currentIndex = _currentIndex.asStateFlow()

    private val getPlaybackStreamUseCase = NetworkModule.getPlaybackStreamUseCase
    private var streamResolveJob: Job? = null
    private var streamResolveGeneration = 0L
    private var pendingMediaItem: MediaItem? = null
    private var pendingStartPositionMs: Long = 0L
    private var pendingResumeSeekMs: Long = 0L
    private var currentPlaybackKey: String? = null
    private var lastDiskFlushAtMs: Long = 0L
    private var orientationBeforePlayer: Int? = null

    init {
        // Continuous position polling & periodic disk save flow running in VM scope
        viewModelScope.launch {
            while (true) {
                try {
                    _player.value?.let { p ->
                        _isPlaying.value = p.isPlaying
                        _isBuffering.value = p.playbackState == Player.STATE_BUFFERING
                        val pos = p.currentPosition.coerceAtLeast(0L)
                        _playbackPosition.value = pos
                        val dur = p.duration
                        if (dur > 0) {
                            _playbackDuration.value = dur
                            _playbackProgress.value = (pos.toFloat() / dur).coerceIn(0f, 1f)
                        }

                        val key = currentPlaybackKey ?: p.currentMediaItem?.mediaId
                        if (!key.isNullOrBlank() &&
                            p.isPlaying &&
                            p.playbackState != Player.STATE_IDLE &&
                            p.playbackState != Player.STATE_ENDED
                        ) {
                            val now = System.currentTimeMillis()
                            val shouldFlush = now - lastDiskFlushAtMs >= DISK_SAVE_INTERVAL_MS
                            positionStore.savePosition(
                                key = key,
                                positionMs = pos,
                                durationMs = dur,
                                flushToDisk = shouldFlush,
                                nowMs = now
                            )
                            if (shouldFlush) {
                                lastDiskFlushAtMs = now
                            }
                        }
                    }
                } catch (_: Exception) {
                    // Ignore background binder errors during active session transitions.
                }
                delay(400)
            }
        }
    }

    fun setShowFullPlayer(show: Boolean) {
        _showFullPlayer.value = show
        if (!show) {
            persistCurrentPosition()
            if (_isResolvingStream.value) {
                streamResolveGeneration++
                streamResolveJob?.cancel()
                streamResolveJob = null
                _isResolvingStream.value = false
            }
        }
    }

    fun toggleVideoOrientation(activity: Activity, currentlyLandscape: Boolean) {
        if (orientationBeforePlayer == null) {
            orientationBeforePlayer = activity.requestedOrientation
        }
        activity.requestedOrientation = if (currentlyLandscape) {
            ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT
        } else {
            ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        }
    }

    fun restoreVideoOrientation(activity: Activity) {
        orientationBeforePlayer?.let { activity.requestedOrientation = it }
        orientationBeforePlayer = null
    }

    fun initController(context: Context) {
        positionStore.attachContext(context)
        if (controllerFuture != null) return

        val isUnderTest = try {
            Class.forName("org.robolectric.Robolectric") != null
        } catch (_: Exception) {
            false
        }
        if (isUnderTest) return

        try {
            val sessionToken = SessionToken(context, ComponentName(context, PlaybackService::class.java))
            controllerFuture = MediaController.Builder(context, sessionToken).buildAsync()
            controllerFuture?.addListener({
                try {
                    val controller = controllerFuture?.get() ?: return@addListener
                    _player.value = controller
                    _isPlaying.value = controller.isPlaying
                    _isBuffering.value = controller.playbackState == Player.STATE_BUFFERING
                    _currentMediaItem.value = controller.currentMediaItem
                    if (currentPlaybackKey.isNullOrBlank()) {
                        currentPlaybackKey = controller.currentMediaItem?.mediaId
                    }
                    controller.addListener(object : Player.Listener {
                        override fun onIsPlayingChanged(isPlaying: Boolean) {
                            _isPlaying.value = isPlaying
                            if (!isPlaying) {
                                persistCurrentPosition()
                            }
                        }

                        override fun onPlaybackStateChanged(playbackState: Int) {
                            _isBuffering.value = playbackState == Player.STATE_BUFFERING
                            if (playbackState == Player.STATE_READY && pendingResumeSeekMs > 0L) {
                                val targetSeek = pendingResumeSeekMs
                                pendingResumeSeekMs = 0L
                                if (controller.currentPosition < 1_000L) {
                                    controller.seekTo(targetSeek)
                                    _playbackPosition.value = targetSeek
                                    val dur = controller.duration
                                    if (dur > 0L) {
                                        _playbackDuration.value = dur
                                        _playbackProgress.value = (targetSeek.toFloat() / dur).coerceIn(0f, 1f)
                                    }
                                }
                            } else if (playbackState == Player.STATE_ENDED) {
                                val key = currentPlaybackKey ?: controller.currentMediaItem?.mediaId
                                if (!key.isNullOrBlank()) {
                                    positionStore.clearPosition(key, flushToDisk = true)
                                }
                                _resumedBanner.value = null
                                pendingResumeSeekMs = 0L
                            }
                        }

                        override fun onPlayerError(error: PlaybackException) {
                            _isBuffering.value = false
                            _playbackError.value = error.localizedMessage ?: "تعذر تشغيل هذا المقطع."
                        }

                        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                            _currentMediaItem.value = mediaItem
                            val incomingKey = mediaItem?.mediaId
                            if (!incomingKey.isNullOrBlank()) {
                                currentPlaybackKey = incomingKey
                            }
                            _playbackPosition.value = controller.currentPosition.coerceAtLeast(0L)
                            val dur = controller.duration
                            _playbackDuration.value = if (dur > 0) dur else 0L
                            _playbackProgress.value = if (dur > 0) {
                                (controller.currentPosition.toFloat() / dur).coerceIn(0f, 1f)
                            } else {
                                0f
                            }
                        }
                    })
                    pendingMediaItem?.let { pending ->
                        val startPos = pendingStartPositionMs
                        pendingMediaItem = null
                        pendingStartPositionMs = 0L
                        startMediaItem(pending, startPos)
                    }
                } catch (e: Exception) {
                    Log.e("PlayerViewModel", "Failed to get controller", e)
                }
            }, MoreExecutors.directExecutor())
        } catch (e: Exception) {
            Log.e("PlayerViewModel", "Failed to initialize media controller", e)
        }
    }

    fun playFromSearchResult(result: SearchResult) {
        val item = PlayableItem(
            id = result.videoId,
            title = result.title,
            artist = result.uploaderName,
            url = "",
            thumbnailUrl = result.thumbnailUrl,
            isLocal = false,
            durationSeconds = result.durationSeconds
        )
        playQueueItem(item, listOf(item), 0)
    }

    fun playStream(info: StreamInfo) {
        _playbackError.value = null
        _isResolvingStream.value = false
        val key = PlaybackPositionStore.keyForOnline(info.videoId, info.primaryPlayUrl)
        play(
            url = info.primaryPlayUrl,
            title = info.title,
            artist = info.uploader,
            thumbnail = info.thumbnailUrl,
            playbackKey = key
        )
    }

    fun playLocalFile(uri: Uri, title: String) {
        _playbackError.value = null
        _isResolvingStream.value = false
        val key = PlaybackPositionStore.keyForLocalPath(uri.toString())
        play(
            url = uri.toString(),
            title = title,
            artist = "تنزيلات Cove",
            thumbnail = "",
            playbackKey = key
        )
    }

    fun openLocalMedia(uri: Uri, title: String) {
        val activePlayer = _player.value ?: return
        val sameUri = activePlayer.currentMediaItem?.localConfiguration?.uri == uri
        if (!sameUri ||
            activePlayer.playbackState == Player.STATE_IDLE ||
            activePlayer.playbackState == Player.STATE_ENDED
        ) {
            playLocalFile(uri, title)
            return
        }
        val key = PlaybackPositionStore.keyForLocalPath(uri.toString())
        currentPlaybackKey = key
        val pos = activePlayer.currentPosition.coerceAtLeast(0L)
        if (!activePlayer.isPlaying) {
            if (pos >= PlaybackPositionStore.MIN_RESUME_POSITION_MS) {
                _resumedBanner.value = ResumedPlaybackBanner(
                    mediaKey = key,
                    positionMs = pos,
                    formattedTime = PlaybackPositionStore.formatTimestamp(pos)
                )
            }
            activePlayer.play()
        }
    }

    fun playQueueItem(item: PlayableItem, queue: List<PlayableItem>, index: Int) {
        persistCurrentPosition()
        streamResolveGeneration++
        val requestGeneration = streamResolveGeneration
        streamResolveJob?.cancel()
        streamResolveJob = null

        val updatedQueue = queue.toMutableList()
        if (index in updatedQueue.indices) updatedQueue[index] = item
        _playQueue.value = updatedQueue
        _currentIndex.value = index
        _showFullPlayer.value = true
        _playbackError.value = null
        _isBuffering.value = false

        val itemKey = if (item.isLocal) {
            PlaybackPositionStore.keyForLocalPath(item.url.ifBlank { item.id })
        } else {
            PlaybackPositionStore.keyForOnline(item.id, item.url)
        }

        if (item.isLocal || item.url.isNotBlank()) {
            _isResolvingStream.value = false
            play(
                url = item.url,
                title = item.title,
                artist = item.artist,
                thumbnail = item.thumbnailUrl,
                playbackKey = itemKey
            )
            return
        }

        // Open the player immediately and resolve one time in the background.
        _isResolvingStream.value = true
        streamResolveJob = viewModelScope.launch {
            try {
                val info = getPlaybackStreamUseCase(item.id)
                if (requestGeneration != streamResolveGeneration) return@launch
                if (info == null || info.primaryPlayUrl.isBlank()) {
                    _playbackError.value = "تعذر الحصول على رابط التشغيل. حاول مرة أخرى."
                    return@launch
                }

                val resolvedItem = item.copy(
                    title = info.title.ifBlank { item.title },
                    artist = info.uploader.ifBlank { item.artist },
                    url = info.primaryPlayUrl,
                    thumbnailUrl = info.thumbnailUrl.ifBlank { item.thumbnailUrl },
                    durationSeconds = info.durationSeconds.takeIf { it > 0L } ?: item.durationSeconds
                )
                val currentQueue = _playQueue.value.toMutableList()
                if (index in currentQueue.indices) {
                    currentQueue[index] = resolvedItem
                    _playQueue.value = currentQueue
                }
                _playbackError.value = null
                play(
                    url = resolvedItem.url,
                    title = resolvedItem.title,
                    artist = resolvedItem.artist,
                    thumbnail = resolvedItem.thumbnailUrl,
                    playbackKey = PlaybackPositionStore.keyForOnline(resolvedItem.id, resolvedItem.url)
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (requestGeneration == streamResolveGeneration) {
                    _playbackError.value = e.localizedMessage ?: "تعذر تجهيز البث. حاول مرة أخرى."
                    Log.e("PlayerViewModel", "Failed to resolve playback stream", e)
                }
            } finally {
                if (requestGeneration == streamResolveGeneration) {
                    _isResolvingStream.value = false
                    streamResolveJob = null
                }
            }
        }
    }

    fun retryCurrentQueueItem() {
        val index = _currentIndex.value
        val queue = _playQueue.value
        if (index !in queue.indices) return
        val item = queue[index].copy(url = "")
        val retryQueue = queue.toMutableList().apply { this[index] = item }
        playQueueItem(item, retryQueue, index)
    }

    fun playNext() {
        val queue = _playQueue.value
        val index = _currentIndex.value
        if (queue.isNotEmpty() && index < queue.size - 1) {
            playQueueItem(queue[index + 1], queue, index + 1)
        }
    }

    fun playPrevious() {
        val queue = _playQueue.value
        val index = _currentIndex.value
        if (queue.isNotEmpty() && index > 0) {
            playQueueItem(queue[index - 1], queue, index - 1)
        }
    }

    fun seekTo(positionMs: Long) {
        val safePos = positionMs.coerceAtLeast(0L)
        pendingResumeSeekMs = 0L
        _player.value?.let { p ->
            p.seekTo(safePos)
            _playbackPosition.value = safePos
            val dur = p.duration.takeIf { it > 0L } ?: _playbackDuration.value
            _playbackProgress.value = if (dur > 0) (safePos.toFloat() / dur).coerceIn(0f, 1f) else 0f
            val key = currentPlaybackKey ?: p.currentMediaItem?.mediaId
            if (!key.isNullOrBlank()) {
                positionStore.savePosition(key, safePos, dur, flushToDisk = true)
                lastDiskFlushAtMs = System.currentTimeMillis()
            }
        }
    }

    fun restartFromBeginning() {
        pendingResumeSeekMs = 0L
        _resumedBanner.value = null
        val key = currentPlaybackKey ?: _player.value?.currentMediaItem?.mediaId
        if (!key.isNullOrBlank()) {
            positionStore.clearPosition(key, flushToDisk = true)
        }
        _player.value?.let { p ->
            p.seekTo(0L)
            _playbackPosition.value = 0L
            _playbackProgress.value = 0f
            if (!p.isPlaying) {
                p.play()
            }
        }
    }

    fun dismissResumedBanner() {
        _resumedBanner.value = null
    }

    fun pauseAndSave() {
        persistCurrentPosition()
        _player.value?.pause()
    }

    fun stopPlaybackAndSave() {
        persistCurrentPosition()
        pendingResumeSeekMs = 0L
        _resumedBanner.value = null
        _player.value?.let { p ->
            p.stop()
            p.clearMediaItems()
        }
        _currentMediaItem.value = null
        currentPlaybackKey = null
        _playbackPosition.value = 0L
        _playbackDuration.value = 0L
        _playbackProgress.value = 0f
        _isPlaying.value = false
        _isBuffering.value = false
    }

    fun persistCurrentPosition() {
        val p = _player.value
        val key = currentPlaybackKey ?: p?.currentMediaItem?.mediaId ?: _currentMediaItem.value?.mediaId
        if (key.isNullOrBlank()) return
        if (p != null) {
            val state = p.playbackState
            if (state == Player.STATE_ENDED) {
                positionStore.clearPosition(key, flushToDisk = true)
                return
            }
            if (state != Player.STATE_IDLE) {
                val pos = p.currentPosition.coerceAtLeast(0L)
                val dur = p.duration
                positionStore.savePosition(key, pos, dur, flushToDisk = true)
                lastDiskFlushAtMs = System.currentTimeMillis()
                return
            }
        }
        val fallbackPos = _playbackPosition.value
        val fallbackDur = _playbackDuration.value
        if (fallbackPos >= PlaybackPositionStore.MIN_RESUME_POSITION_MS) {
            positionStore.savePosition(key, fallbackPos, fallbackDur, flushToDisk = true)
            lastDiskFlushAtMs = System.currentTimeMillis()
        }
    }

    private fun play(
        url: String,
        title: String,
        artist: String,
        thumbnail: String,
        playbackKey: String = PlaybackPositionStore.keyForOnline(url)
    ) {
        if (url.isBlank()) {
            _playbackError.value = "رابط التشغيل غير صالح."
            return
        }
        persistCurrentPosition()

        val resolvedKey = playbackKey.ifBlank { PlaybackPositionStore.keyForOnline(url) }
        currentPlaybackKey = resolvedKey

        val savedPositionMs = positionStore.getSavedPosition(resolvedKey)
        pendingResumeSeekMs = savedPositionMs
        _resumedBanner.value = if (savedPositionMs >= PlaybackPositionStore.MIN_RESUME_POSITION_MS) {
            ResumedPlaybackBanner(
                mediaKey = resolvedKey,
                positionMs = savedPositionMs,
                formattedTime = PlaybackPositionStore.formatTimestamp(savedPositionMs)
            )
        } else {
            null
        }

        val mediaItem = MediaItem.Builder()
            .setMediaId(resolvedKey)
            .setUri(url)
            .setMediaMetadata(
                androidx.media3.common.MediaMetadata.Builder()
                    .setTitle(title)
                    .setArtist(artist)
                    .setArtworkUri(Uri.parse(thumbnail))
                    .build()
            )
            .build()

        _currentMediaItem.value = mediaItem
        _playbackPosition.value = savedPositionMs
        _playbackDuration.value = 0L
        _playbackProgress.value = 0f
        _playbackError.value = null
        _isBuffering.value = true
        startMediaItem(mediaItem, savedPositionMs)
    }

    private fun startMediaItem(mediaItem: MediaItem, startPositionMs: Long = 0L) {
        val activePlayer = _player.value
        if (activePlayer == null) {
            pendingMediaItem = mediaItem
            pendingStartPositionMs = startPositionMs
            return
        }
        try {
            if (startPositionMs > 0L) {
                activePlayer.setMediaItem(mediaItem, startPositionMs)
            } else {
                activePlayer.setMediaItem(mediaItem)
            }
            activePlayer.prepare()
            activePlayer.play()
        } catch (e: Exception) {
            _isBuffering.value = false
            _playbackError.value = e.localizedMessage ?: "تعذر بدء تشغيل هذا المقطع."
            Log.e("PlayerViewModel", "Failed to start media item", e)
        }
    }

    override fun onCleared() {
        persistCurrentPosition()
        streamResolveJob?.cancel()
        controllerFuture?.let { MediaController.releaseFuture(it) }
        super.onCleared()
    }

    private companion object {
        const val DISK_SAVE_INTERVAL_MS = 1_800L
    }
}
