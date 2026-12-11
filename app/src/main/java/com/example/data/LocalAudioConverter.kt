package com.example.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.media.MediaMuxer
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.system.Os
import android.util.Log
import android.widget.Toast
import androidx.annotation.OptIn
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.transformer.AudioEncoderSettings
import androidx.media3.transformer.Composition
import androidx.media3.transformer.DefaultEncoderFactory
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.ProgressHolder
import androidx.media3.transformer.Transformer
import com.example.DownloadItem
import com.example.api.NetworkModule
import com.yausername.ffmpeg.FFmpeg
import com.yausername.youtubedl_android.YoutubeDL
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import kotlin.coroutines.resume

sealed interface LocalConversionStatus {
    data class Converting(
        val progress: Float,
        val stageText: String
    ) : LocalConversionStatus

    data class Completed(
        val outputPath: String,
        val outputTitle: String
    ) : LocalConversionStatus

    data class Failed(
        val message: String
    ) : LocalConversionStatus
}

data class LocalConversionState(
    val sourceItemId: Long,
    val sourceTitle: String,
    val sourcePath: String,
    val thumbnailPath: String?,
    val status: LocalConversionStatus,
    val startedAt: Long = System.currentTimeMillis()
)

/**
 * Manages local video-to-audio conversions in an application-scoped background coroutine scope
 * so closing or minimizing the progress sheet never interrupts the conversion.
 */
object LocalAudioConversionManager {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val mainHandler = Handler(Looper.getMainLooper())
    private val idCounter = AtomicLong(1L)

    private val _conversions = MutableStateFlow<Map<Long, LocalConversionState>>(emptyMap())
    val conversions: StateFlow<Map<Long, LocalConversionState>> = _conversions.asStateFlow()

    private val activeJobs = mutableMapOf<Long, Job>()

    fun startOrAttach(context: Context, item: DownloadItem): LocalConversionState? {
        val existing = _conversions.value[item.id]
        if (existing != null && existing.status is LocalConversionStatus.Converting) {
            return existing
        }

        val sourcePath = item.localUri ?: return null
        val appContext = context.applicationContext
        val conversionId = -(System.currentTimeMillis() * 1000L + (idCounter.getAndIncrement() % 1000L))

        val initialState = LocalConversionState(
            sourceItemId = item.id,
            sourceTitle = item.title,
            sourcePath = sourcePath,
            thumbnailPath = resolveLocalThumbnailPath(sourcePath, item.thumbnailUrl),
            status = LocalConversionStatus.Converting(
                progress = 0.03f,
                stageText = "جاري تحضير محرك الصوت..."
            )
        )
        _conversions.update { it + (item.id to initialState) }

        val job = scope.launch {
            try {
                val result = LocalAudioConverter.convertVideoToAudio(
                    context = appContext,
                    sourceItem = item,
                    conversionId = conversionId
                ) { progress, stageText ->
                    updateConversionStatus(
                        item.id,
                        LocalConversionStatus.Converting(progress.coerceIn(0f, 0.99f), stageText)
                    )
                }

                updateConversionStatus(
                    item.id,
                    LocalConversionStatus.Completed(
                        outputPath = result.outputFile.absolutePath,
                        outputTitle = result.displayTitle
                    )
                )

                mainHandler.post {
                    Toast.makeText(
                        appContext,
                        "تم تحويل وحفظ الصوت بنجاح: ${result.displayTitle}",
                        Toast.LENGTH_SHORT
                    ).show()
                }
            } catch (t: Throwable) {
                if (t is kotlinx.coroutines.CancellationException) throw t
                val message = t.message?.takeIf { it.isNotBlank() } ?: "تعذر تحويل الفيديو إلى صوت"
                Log.e("LocalAudioConverter", "Conversion failed for ${item.localUri}", t)
                updateConversionStatus(item.id, LocalConversionStatus.Failed(message))
            } finally {
                synchronized(activeJobs) {
                    activeJobs.remove(item.id)
                }
            }
        }

        synchronized(activeJobs) {
            activeJobs[item.id] = job
        }
        return initialState
    }

    fun getState(sourceItemId: Long): LocalConversionState? = _conversions.value[sourceItemId]

    fun clearFinishedState(sourceItemId: Long) {
        val current = _conversions.value[sourceItemId] ?: return
        if (current.status !is LocalConversionStatus.Converting) {
            _conversions.update { it - sourceItemId }
        }
    }

    private fun updateConversionStatus(itemId: Long, status: LocalConversionStatus) {
        _conversions.update { map ->
            val current = map[itemId] ?: return@update map
            map + (itemId to current.copy(status = status))
        }
    }

    private fun resolveLocalThumbnailPath(sourcePath: String, thumbnailUrl: String?): String? {
        val sourceFile = File(sourcePath)
        val companion = File(sourceFile.parentFile, sourceFile.nameWithoutExtension + ".thumb.jpg")
        if (companion.isFile && companion.length() > 0L) return companion.absolutePath
        if (!thumbnailUrl.isNullOrBlank() &&
            !thumbnailUrl.startsWith("http://", ignoreCase = true) &&
            !thumbnailUrl.startsWith("https://", ignoreCase = true) &&
            File(thumbnailUrl).isFile
        ) {
            return thumbnailUrl
        }
        return sourcePath
    }
}

/**
 * Purely offline local video-to-audio converter using a 3-tier native-first engine:
 * 1. Direct lossless AAC remux via Android MediaExtractor + MediaMuxer (zero distortion, instant).
 * 2. Jetpack Media3 Transformer (hardware-accelerated native audio extraction & AAC transcoding
 *    with real-time progress across MP4/WebM/MKV/Opus/Vorbis/MP3/FLAC/PCM without subprocesses).
 * 3. Bundled FFmpeg fallback (only if Media3 cannot decode an exotic codec like AC-3/DTS).
 *
 * Then applies the exact same .m4a naming ([AudioPipeline]) and cover/tag embedding ([Mp4Tagger])
 * used by the audio download pipeline without modifying any download-path file.
 */
internal object LocalAudioConverter {

    private const val TAG = "LocalAudioConverter"
    private const val TARGET_AAC_BITRATE = 192_000

    class ConversionResult(
        val outputFile: File,
        val displayTitle: String
    )

    class ConversionException(message: String) : Exception(message)

    private data class AudioTrackInspection(
        val trackCount: Int,
        val hasAudioTrack: Boolean,
        val audioMime: String?
    )

    suspend fun convertVideoToAudio(
        context: Context,
        sourceItem: DownloadItem,
        conversionId: Long,
        onProgress: (progress: Float, stageText: String) -> Unit
    ): ConversionResult = withContext(Dispatchers.IO) {
        val sourcePath = sourceItem.localUri
            ?: throw ConversionException("مسار ملف الفيديو غير متوفر")
        val sourceFile = File(sourcePath)
        if (!sourceFile.isFile || sourceFile.length() <= 0L) {
            throw ConversionException("ملف الفيديو غير موجود على الجهاز")
        }

        AppSettingsStore.init(context)

        val baseDir = NetworkModule.downloadRepository.getCoveBaseDir(context)
        val audioDir = File(baseDir, "Cove Audio")
        if (!audioDir.exists() && !audioDir.mkdirs()) {
            throw ConversionException("تعذر إنشاء مجلد حفظ الصوتيات")
        }

        val cleanTitle = cleanSourceTitle(sourceItem.title, sourceFile.nameWithoutExtension)
        val outputFile = AudioPipeline.reserveFile(audioDir, cleanTitle) { candidate ->
            NetworkModule.downloadRepository.downloadsFlow.value.none {
                it.localUri == candidate.absolutePath
            }
        }
        val displayTitle = "$cleanTitle (صوت)"

        onProgress(0.05f, "جاري فحص مسار الصوت والغلاف محلياً...")

        var durationMs = 0L
        var artist = ""
        var hasAudioMetadata: Boolean? = null
        var coverBytes: ByteArray? = null

        val retriever = MediaMetadataRetriever()
        try {
            retriever.setDataSource(sourceFile.absolutePath)
            durationMs = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                ?.toLongOrNull() ?: 0L
            hasAudioMetadata = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_AUDIO)
                ?.equals("yes", ignoreCase = true)
            artist = listOf(
                MediaMetadataRetriever.METADATA_KEY_ARTIST,
                MediaMetadataRetriever.METADATA_KEY_ALBUMARTIST,
                MediaMetadataRetriever.METADATA_KEY_AUTHOR
            ).firstNotNullOfOrNull { key ->
                retriever.extractMetadata(key)?.trim()?.takeIf { it.isNotEmpty() }
            }.orEmpty()

            if (AppSettingsStore.current.embedAudioArtwork) {
                coverBytes = extractLocalCoverBytes(
                    sourceFile = sourceFile,
                    thumbnailUrl = sourceItem.thumbnailUrl,
                    retriever = retriever,
                    durationMs = durationMs
                )
            }
        } catch (t: Throwable) {
            Log.w(TAG, "Metadata inspection partially failed for ${sourceFile.name}", t)
        } finally {
            runCatching { retriever.release() }
        }

        val inspection = inspectAudioTrack(sourceFile)
        if (inspection != null && inspection.trackCount > 0 && !inspection.hasAudioTrack && hasAudioMetadata != true) {
            throw ConversionException("هذا الفيديو لا يحتوي على مسار صوتي")
        }

        val temporary = AudioPipeline.temporaryOutput(audioDir, conversionId)
        val tagged = AudioPipeline.taggedOutput(audioDir, conversionId)

        try {
            var audio: File? = null
            var noAudioDetected = false

            // Tier 1: Direct lossless AAC remux (instant, zero re-encoding, bit-identical)
            if (inspection?.audioMime.equals(MediaFormat.MIMETYPE_AUDIO_AAC, ignoreCase = true)) {
                onProgress(0.10f, "جاري استخراج الصوت الأصلي بدون فقدان للجودة...")
                if (temporary.exists()) temporary.delete()
                if (remuxAacWithMediaMuxer(sourceFile, temporary, durationMs, onProgress)) {
                    audio = temporary
                }
            }

            // Tier 2: Jetpack Media3 Transformer (modern hardware-accelerated extraction & AAC transcode)
            if (audio == null) {
                currentCoroutineContext().ensureActive()
                onProgress(0.12f, "جاري استخراج الصوت عبر محرك Media3 المتطور...")
                if (temporary.exists()) temporary.delete()
                val media3Error = runMedia3Transformer(
                    context = context,
                    sourceFile = sourceFile,
                    outputFile = temporary,
                    onProgress = onProgress
                )
                if (media3Error == null && temporary.isFile && temporary.length() > 0L) {
                    audio = temporary
                } else {
                    Log.w(TAG, "Media3 Transformer fallback needed: $media3Error")
                }
            }

            // Tier 3: Bundled FFmpeg fallback (for exotic codecs not supported by platform MediaCodec)
            if (audio == null) {
                onProgress(0.18f, "جاري استخراج الصوت بالمحرك البديل...")
                for (copyAudio in listOf(true, false)) {
                    currentCoroutineContext().ensureActive()
                    if (temporary.exists()) temporary.delete()

                    val failure = runFfmpegWithProgress(
                        context = context,
                        source = sourceFile,
                        title = cleanTitle,
                        output = temporary,
                        copyAudio = copyAudio,
                        durationMs = durationMs,
                        onProgress = onProgress
                    )
                    if (failure == null && temporary.isFile && temporary.length() > 0L) {
                        audio = temporary
                        break
                    }
                    val error = failure.orEmpty()
                    Log.w(TAG, "FFmpeg local convert (copy=$copyAudio) failed: $error")
                    if (AudioPipeline.hasNoAudio(error)) {
                        noAudioDetected = true
                        break
                    }
                    if (error.contains("FFmpeg runtime is not initialized", ignoreCase = true)) {
                        break
                    }
                }
            }

            if (noAudioDetected) {
                throw ConversionException("هذا الفيديو لا يحتوي على مسار صوتي")
            }

            if (audio == null || !audio.isFile || audio.length() <= 0L) {
                throw ConversionException("تعذر استخراج الصوت من هذا الفيديو")
            }

            onProgress(0.91f, "جاري دمج الغلاف والاسم في الملف الصوتي...")

            val finalTempResult = try {
                Mp4Tagger.write(audio, tagged, Mp4Tagger.Tags(cleanTitle, artist, coverBytes))
                Log.i(TAG, "Local audio tagged: cover=${coverBytes != null}, artist=${artist.isNotBlank()}")
                tagged
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                Log.w(TAG, "Could not write audio tags locally, keeping extracted m4a", failure)
                audio
            }

            onProgress(0.96f, "جاري حفظ الملف في مجلد الصوتيات...")

            moveAtomically(finalTempResult, outputFile)

            val savedAt = System.currentTimeMillis()
            DownloadMetadataStore.save(
                path = outputFile.absolutePath,
                sourceUrl = sourceItem.mediaUrl,
                customTitle = displayTitle,
                downloadedAt = savedAt,
                context = context
            )

            runCatching {
                MediaScannerConnection.scanFile(
                    context,
                    arrayOf(outputFile.absolutePath),
                    arrayOf("audio/mp4"),
                    null
                )
            }

            NetworkModule.downloadRepository.scanDownloadedFiles()
            onProgress(1f, "تم التحويل والحفظ بنجاح!")

            ConversionResult(outputFile = outputFile, displayTitle = displayTitle)
        } finally {
            temporary.delete()
            tagged.delete()
            AudioPipeline.deleteStaging(audioDir, conversionId)
        }
    }

    internal fun cleanSourceTitle(rawTitle: String, fallbackName: String): String {
        val stripped = rawTitle.trim()
            .removeSuffix(" (صوت)")
            .trim()
        return stripped.ifBlank { fallbackName.ifBlank { "مقطع صوتي" } }
    }

    internal fun parseFfmpegProgressTimeUs(line: String): Long? {
        val trimmed = line.trim()
        if (trimmed.startsWith("out_time_us=")) {
            val raw = trimmed.substringAfter("out_time_us=").trim()
            return raw.toLongOrNull()?.takeIf { it >= 0L }
        }
        if (trimmed.startsWith("out_time=")) {
            val raw = trimmed.substringAfter("out_time=").trim()
            val parts = raw.split(':')
            if (parts.size == 3) {
                val hours = parts[0].toLongOrNull() ?: return null
                val minutes = parts[1].toLongOrNull() ?: return null
                val seconds = parts[2].toDoubleOrNull() ?: return null
                val totalSec = hours * 3600.0 + minutes * 60.0 + seconds
                if (totalSec >= 0.0) return (totalSec * 1_000_000.0).toLong()
            }
        }
        return null
    }

    private fun inspectAudioTrack(sourceFile: File): AudioTrackInspection? {
        val extractor = MediaExtractor()
        return try {
            extractor.setDataSource(sourceFile.absolutePath)
            val count = extractor.trackCount
            var foundMime: String? = null
            for (i in 0 until count) {
                val mime = extractor.getTrackFormat(i).getString(MediaFormat.KEY_MIME).orEmpty()
                if (mime.startsWith("audio/", ignoreCase = true)) {
                    foundMime = mime
                    break
                }
            }
            AudioTrackInspection(
                trackCount = count,
                hasAudioTrack = foundMime != null,
                audioMime = foundMime
            )
        } catch (t: Throwable) {
            Log.w(TAG, "MediaExtractor inspection failed for ${sourceFile.name}", t)
            null
        } finally {
            runCatching { extractor.release() }
        }
    }

    @OptIn(UnstableApi::class)
    private suspend fun runMedia3Transformer(
        context: Context,
        sourceFile: File,
        outputFile: File,
        onProgress: (Float, String) -> Unit
    ): String? {
        val handlerThread = HandlerThread("CoveMedia3AudioExtractor").apply { start() }
        val looper = handlerThread.looper
        val handler = Handler(looper)
        val finished = AtomicBoolean(false)

        return try {
            suspendCancellableCoroutine { continuation ->
                var transformerRef: Transformer? = null
                val progressHolder = ProgressHolder()

                val progressRunnable = object : Runnable {
                    override fun run() {
                        if (finished.get()) return
                        val transformer = transformerRef ?: return
                        when (transformer.getProgress(progressHolder)) {
                            Transformer.PROGRESS_STATE_AVAILABLE -> {
                                val pct = progressHolder.progress.coerceIn(0, 100)
                                val mapped = (0.12f + (pct / 100f) * 0.77f).coerceIn(0.12f, 0.89f)
                                onProgress(mapped, "جاري استخراج الصوت وتحسين الجودة...")
                            }
                            Transformer.PROGRESS_STATE_NOT_STARTED -> {
                                return
                            }
                        }
                        if (!finished.get()) {
                            handler.postDelayed(this, 120L)
                        }
                    }
                }

                continuation.invokeOnCancellation {
                    if (finished.compareAndSet(false, true)) {
                        handler.removeCallbacks(progressRunnable)
                        handler.post {
                            runCatching { transformerRef?.cancel() }
                        }
                    }
                }

                handler.post {
                    try {
                        val mediaItem = MediaItem.fromUri(Uri.fromFile(sourceFile))
                        val editedMediaItem = EditedMediaItem.Builder(mediaItem)
                            .setRemoveVideo(true)
                            .build()

                        val encoderFactory = DefaultEncoderFactory.Builder(context)
                            .setRequestedAudioEncoderSettings(
                                AudioEncoderSettings.Builder()
                                    .setBitrate(TARGET_AAC_BITRATE)
                                    .build()
                            )
                            .setEnableFallback(true)
                            .build()

                        val listener = object : Transformer.Listener {
                            override fun onCompleted(composition: Composition, exportResult: ExportResult) {
                                if (finished.compareAndSet(false, true)) {
                                    handler.removeCallbacks(progressRunnable)
                                    onProgress(0.89f, "اكتمل استخراج المسار الصوتي...")
                                    if (continuation.isActive) {
                                        continuation.resume(null)
                                    }
                                }
                            }

                            override fun onError(
                                composition: Composition,
                                exportResult: ExportResult,
                                exportException: ExportException
                            ) {
                                if (finished.compareAndSet(false, true)) {
                                    handler.removeCallbacks(progressRunnable)
                                    val err = "Media3(${exportException.errorCodeName}): ${exportException.message}"
                                    if (continuation.isActive) {
                                        continuation.resume(err)
                                    }
                                }
                            }
                        }

                        val transformer = Transformer.Builder(context)
                            .setAudioMimeType(MimeTypes.AUDIO_AAC)
                            .setEncoderFactory(encoderFactory)
                            .setLooper(looper)
                            .addListener(listener)
                            .build()

                        transformerRef = transformer
                        transformer.start(editedMediaItem, outputFile.absolutePath)
                        handler.postDelayed(progressRunnable, 120L)
                    } catch (t: Throwable) {
                        if (finished.compareAndSet(false, true)) {
                            handler.removeCallbacks(progressRunnable)
                            if (continuation.isActive) {
                                continuation.resume(t.message ?: t.toString())
                            }
                        }
                    }
                }
            }
        } finally {
            finished.set(true)
            handler.removeCallbacksAndMessages(null)
            runCatching { handlerThread.quitSafely() }
        }
    }

    private suspend fun runFfmpegWithProgress(
        context: Context,
        source: File,
        title: String,
        output: File,
        copyAudio: Boolean,
        durationMs: Long,
        onProgress: (Float, String) -> Unit
    ): String? = coroutineScope {
        var process: Process? = null
        try {
            // Ensure both python/usr/lib (libcrypto, libexpat, libandroid-support) and ffmpeg/usr/lib exist
            runCatching { YoutubeDL.getInstance().init(context) }
            FFmpeg.getInstance().init(context)

            val ffmpeg = File(context.applicationInfo.nativeLibraryDir, "libffmpeg.so")
            val ffmpegLibraryDir = File(context.noBackupFilesDir, "youtubedl-android/packages/ffmpeg/usr/lib")
            if (!ffmpeg.isFile || !ffmpegLibraryDir.isDirectory) {
                return@coroutineScope "FFmpeg runtime is not initialized"
            }

            val libraryPaths = listOf(
                context.applicationInfo.nativeLibraryDir,
                ffmpegLibraryDir.absolutePath,
                File(context.noBackupFilesDir, "youtubedl-android/packages/python/usr/lib").absolutePath
            )

            val baseArgs = AudioPipeline.ffmpegArguments(source, title, output, copyAudio)
            val argsWithProgress = buildList {
                baseArgs.forEach { arg ->
                    if (arg == "-i") {
                        add("-progress")
                        add("pipe:1")
                        add("-nostats")
                    }
                    add(arg)
                }
            }

            val running = ProcessBuilder(listOf(ffmpeg.absolutePath) + argsWithProgress)
                .redirectErrorStream(false)
                .apply {
                    environment()["LD_LIBRARY_PATH"] = libraryPaths.joinToString(File.pathSeparator)
                    environment()["TMPDIR"] = context.cacheDir.absolutePath
                    environment()["HOME"] = context.noBackupFilesDir.absolutePath
                }
                .start()
            process = running

            val stderrDeferred = async(Dispatchers.IO) {
                runCatching { running.errorStream.bufferedReader().use { it.readText() } }.getOrDefault("")
            }

            val stageLabel = if (copyAudio) {
                "جاري استخراج الصوت بالسرعة القصوى..."
            } else {
                "جاري ترميز الصوت إلى M4A عالي النقاء..."
            }

            var lastReported = 0.18f
            running.inputStream.bufferedReader().use { reader ->
                while (true) {
                    currentCoroutineContext().ensureActive()
                    val line = reader.readLine() ?: break
                    val timeUs = parseFfmpegProgressTimeUs(line)
                    if (timeUs != null && durationMs > 0L) {
                        val totalUs = durationMs * 1000L
                        val fraction = (timeUs.toDouble() / totalUs.toDouble()).toFloat().coerceIn(0f, 1f)
                        val mapped = (0.18f + fraction * 0.70f).coerceIn(0.18f, 0.88f)
                        if (mapped - lastReported >= 0.01f || mapped >= 0.87f) {
                            lastReported = mapped
                            onProgress(mapped, stageLabel)
                        }
                    } else if (line.trim() == "progress=end") {
                        onProgress(0.88f, stageLabel)
                    }
                }
            }

            val stderrOutput = stderrDeferred.await()
            val exitCode = running.waitFor()
            currentCoroutineContext().ensureActive()

            if (exitCode == 0) {
                onProgress(0.89f, stageLabel)
                null
            } else {
                "exit $exitCode: ${stderrOutput.takeLast(800)}"
            }
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            throw cancelled
        } catch (t: Throwable) {
            t.message ?: t.toString()
        } finally {
            process?.destroy()
        }
    }

    private suspend fun remuxAacWithMediaMuxer(
        sourceFile: File,
        outputFile: File,
        durationMs: Long,
        onProgress: (Float, String) -> Unit
    ): Boolean {
        val extractor = MediaExtractor()
        var muxer: MediaMuxer? = null
        return try {
            extractor.setDataSource(sourceFile.absolutePath)
            var audioTrackIndex = -1
            var audioFormat: MediaFormat? = null
            for (i in 0 until extractor.trackCount) {
                val format = extractor.getTrackFormat(i)
                val mime = format.getString(MediaFormat.KEY_MIME).orEmpty()
                if (mime.startsWith("audio/", ignoreCase = true)) {
                    audioTrackIndex = i
                    audioFormat = format
                    break
                }
            }
            if (audioTrackIndex == -1 || audioFormat == null) {
                throw ConversionException("هذا الفيديو لا يحتوي على مسار صوتي")
            }
            val mime = audioFormat.getString(MediaFormat.KEY_MIME).orEmpty()
            if (!mime.equals(MediaFormat.MIMETYPE_AUDIO_AAC, ignoreCase = true)) {
                return false
            }

            extractor.selectTrack(audioTrackIndex)
            muxer = MediaMuxer(outputFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            val muxerTrack = muxer.addTrack(audioFormat)
            muxer.start()

            val initialCapacity = if (audioFormat.containsKey(MediaFormat.KEY_MAX_INPUT_SIZE)) {
                audioFormat.getInteger(MediaFormat.KEY_MAX_INPUT_SIZE).coerceIn(256 * 1024, 2 * 1024 * 1024)
            } else {
                1024 * 1024
            }
            var buffer = ByteBuffer.allocate(initialCapacity)
            val info = MediaCodec.BufferInfo()
            val totalUs = durationMs * 1000L
            var lastReported = 0.10f
            var lastPtsUs = 0L

            while (true) {
                currentCoroutineContext().ensureActive()

                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    val needed = extractor.sampleSize
                    if (needed > buffer.capacity() && needed <= 8 * 1024 * 1024) {
                        buffer = ByteBuffer.allocate(needed.toInt())
                    }
                }

                val sampleSize = try {
                    extractor.readSampleData(buffer, 0)
                } catch (oomOrSmall: IllegalArgumentException) {
                    val bigger = (buffer.capacity() * 2).coerceAtMost(8 * 1024 * 1024)
                    if (bigger > buffer.capacity()) {
                        buffer = ByteBuffer.allocate(bigger)
                        extractor.readSampleData(buffer, 0)
                    } else {
                        throw oomOrSmall
                    }
                }
                if (sampleSize < 0) break

                val rawPts = extractor.sampleTime.coerceAtLeast(0L)
                val monotonicPts = if (rawPts < lastPtsUs) lastPtsUs else rawPts
                lastPtsUs = monotonicPts

                info.offset = 0
                info.size = sampleSize
                info.presentationTimeUs = monotonicPts
                info.flags = if ((extractor.sampleFlags and MediaExtractor.SAMPLE_FLAG_SYNC) != 0) {
                    MediaCodec.BUFFER_FLAG_KEY_FRAME
                } else {
                    0
                }
                muxer.writeSampleData(muxerTrack, buffer, info)

                if (totalUs > 0L) {
                    val fraction = (monotonicPts.toDouble() / totalUs.toDouble()).toFloat().coerceIn(0f, 1f)
                    val mapped = (0.10f + fraction * 0.79f).coerceIn(0.10f, 0.89f)
                    if (mapped - lastReported >= 0.02f || mapped >= 0.88f) {
                        lastReported = mapped
                        onProgress(mapped, "جاري استخراج الصوت الأصلي بالسرعة القصوى...")
                    }
                }
                extractor.advance()
            }

            muxer.stop()
            outputFile.isFile && outputFile.length() > 0L && AudioPipeline.isMp4(outputFile)
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            outputFile.delete()
            throw cancelled
        } catch (ce: ConversionException) {
            outputFile.delete()
            throw ce
        } catch (t: Throwable) {
            Log.w(TAG, "MediaMuxer AAC remux failed, falling back to Media3 Transformer", t)
            outputFile.delete()
            false
        } finally {
            runCatching { muxer?.release() }
            runCatching { extractor.release() }
        }
    }

    private fun extractLocalCoverBytes(
        sourceFile: File,
        thumbnailUrl: String?,
        retriever: MediaMetadataRetriever,
        durationMs: Long
    ): ByteArray? {
        val companionThumb = File(sourceFile.parentFile, sourceFile.nameWithoutExtension + ".thumb.jpg")
        if (companionThumb.isFile && companionThumb.length() > 0L) {
            fileToJpegBytes(companionThumb)?.let { return it }
        }

        if (!thumbnailUrl.isNullOrBlank() &&
            !thumbnailUrl.startsWith("http://", ignoreCase = true) &&
            !thumbnailUrl.startsWith("https://", ignoreCase = true)
        ) {
            val localThumb = File(thumbnailUrl)
            if (localThumb.isFile && localThumb.length() > 0L) {
                fileToJpegBytes(localThumb)?.let { return it }
            }
        }

        runCatching { retriever.embeddedPicture }.getOrNull()?.takeIf { it.isNotEmpty() }?.let { raw ->
            bytesToJpegBytes(raw)?.let { return it }
        }

        val frameTimeUs = when {
            durationMs <= 0L -> 1_000_000L
            durationMs < 5_000L -> (durationMs * 1000L) / 5L
            else -> 1_000_000L
        }
        val frame = runCatching {
            retriever.getFrameAtTime(frameTimeUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                ?: retriever.getFrameAtTime(0L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
        }.getOrNull() ?: return null

        return try {
            val safeBitmap = if (
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
                frame.config == Bitmap.Config.HARDWARE
            ) {
                frame.copy(Bitmap.Config.ARGB_8888, false)
            } else {
                frame
            }
            try {
                ByteArrayOutputStream().use { out ->
                    safeBitmap.compress(Bitmap.CompressFormat.JPEG, 92, out)
                    out.toByteArray().takeIf { it.isNotEmpty() }
                }
            } finally {
                if (safeBitmap !== frame) safeBitmap.recycle()
            }
        } finally {
            frame.recycle()
        }
    }

    private fun fileToJpegBytes(imageFile: File): ByteArray? = runCatching {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(imageFile.absolutePath, bounds)
        if (bounds.outMimeType == "image/jpeg") {
            return@runCatching imageFile.readBytes().takeIf { it.isNotEmpty() }
        }
        val bmp = BitmapFactory.decodeFile(imageFile.absolutePath) ?: return@runCatching null
        try {
            ByteArrayOutputStream().use { out ->
                bmp.compress(Bitmap.CompressFormat.JPEG, 92, out)
                out.toByteArray().takeIf { it.isNotEmpty() }
            }
        } finally {
            bmp.recycle()
        }
    }.getOrNull()

    private fun bytesToJpegBytes(raw: ByteArray): ByteArray? = runCatching {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(raw, 0, raw.size, bounds)
        if (bounds.outMimeType == "image/jpeg") return@runCatching raw
        val bmp = BitmapFactory.decodeByteArray(raw, 0, raw.size) ?: return@runCatching null
        try {
            ByteArrayOutputStream().use { out ->
                bmp.compress(Bitmap.CompressFormat.JPEG, 92, out)
                out.toByteArray().takeIf { it.isNotEmpty() }
            }
        } finally {
            bmp.recycle()
        }
    }.getOrNull()

    private fun moveAtomically(source: File, destination: File) {
        try {
            Os.rename(source.absolutePath, destination.absolutePath)
        } catch (t: Throwable) {
            FileInputStream(source).use { input ->
                FileOutputStream(destination).use { output ->
                    input.copyTo(output, bufferSize = 256 * 1024)
                    output.fd.sync()
                }
            }
            source.delete()
        }
    }
}
