package com.example.data

import android.graphics.BitmapFactory
import android.os.Build
import android.os.Environment
import android.util.Log
import com.example.DownloadItem
import com.example.domain.DownloadTelemetry
import com.yausername.youtubedl_android.YoutubeDL
import com.yausername.youtubedl_android.YoutubeDLRequest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.withContext
import java.io.File
import okhttp3.OkHttpClient
import java.util.concurrent.ConcurrentHashMap
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.Request
import java.util.regex.Pattern

import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody

class DownloadRepository {

    val downloadsFlow = MutableStateFlow<List<DownloadItem>>(emptyList())

    /** In-flight HTTP calls so a running download can be cancelled on demand. */
    private val activeCalls = ConcurrentHashMap<Long, okhttp3.Call>()
    /** FFmpeg post-processing processes, cancelled through the same download action. */
    private val activeArtworkProcesses = ConcurrentHashMap<Long, Process>()

    /** Downloads the user cancelled explicitly (never reported as failures). */
    private val cancelledByUser = ConcurrentHashMap.newKeySet<Long>()

    /** Downloads the user paused: their bytes are kept and nothing is retried automatically. */
    private val pausedByUser = ConcurrentHashMap.newKeySet<Long>()

    /** Guards the copy-on-write updates of [downloadsFlow] against parallel workers. */
    private val flowLock = Any()

    /** Audio file names promised to downloads that have not produced their file yet. */
    private val reservedAudioPaths = ConcurrentHashMap.newKeySet<String>()

    private companion object {
        const val PAUSED_STATUS = "متوقف مؤقتاً"
        private const val STALE_PART_MILLIS = 3 * 24 * 60 * 60 * 1000L
        /** Matches the live speed reported by yt-dlp, e.g. "at 2.35MiB/s". */
        private val SPEED_PATTERN = Pattern.compile("""at\s+([\d.]+)\s*([KMGT]?)i?B/s""", Pattern.CASE_INSENSITIVE)
    }

    init {
        scanDownloadedFiles()
        restorePausedDownloads()
    }

    fun getCoveBaseDir(context: android.content.Context? = null): File {
        val targetCtx = context ?: com.example.api.NetworkModule.applicationContext
        val baseDir = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            if (Environment.isExternalStorageManager()) {
                File(Environment.getExternalStorageDirectory(), "Cove")
            } else {
                File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), "Cove")
            }
        } else {
            File(Environment.getExternalStorageDirectory(), "Cove")
        }

        // Test if we can write to this directory. If not, use external files dir as robust fallback.
        try {
            if (!baseDir.exists()) {
                baseDir.mkdirs()
            }
            val testFile = File(baseDir, ".write_test_" + System.currentTimeMillis())
            if (testFile.createNewFile()) {
                testFile.delete()
                return baseDir
            }
        } catch (e: Exception) {
            Log.e("DownloadRepository", "Cannot write to public directory, falling back to app-specific external storage", e)
        }

        // Fallback to app-specific external storage which is always writable without permissions
        if (targetCtx != null) {
            val appSpecificDir = File(targetCtx.getExternalFilesDir(null), "Cove")
            if (!appSpecificDir.exists()) {
                appSpecificDir.mkdirs()
            }
            return appSpecificDir
        }
        return baseDir
    }

    fun scanDownloadedFiles() {
        try {
            // Capture currently active downloading items or failed items so they don't disappear from the UI
            val activeItems = downloadsFlow.value.filter {
                val isDownloading = it.progress < 1f && !it.statusText.contains("فشل") && it.statusText != "اكتمل بنجاح"
                val isFailed = it.statusText.contains("فشل")
                isDownloading || isFailed
            }
            val activePaths = activeItems.mapNotNull { it.localUri }.toSet()
            // Final files of downloads that are still running or paused: their working files stay.
            val pendingTargets = PendingDownloadStore.all().mapNotNull { it.outputPath?.let(::File) }

            val items = mutableListOf<DownloadItem>()
            val subFolders = listOf("Cove Video", "Cove Audio", "Cove Image")

            // Scan the root directory, public downloads folder, and app-specific files directory so no files are lost
            val rootDir = File(Environment.getExternalStorageDirectory(), "Cove")
            val fallbackDir = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), "Cove")
            val appSpecificDir = com.example.api.NetworkModule.applicationContext?.let { File(it.getExternalFilesDir(null), "Cove") }

            val directoriesToScan = mutableListOf<File>()
            directoriesToScan.add(rootDir)
            directoriesToScan.add(fallbackDir)
            if (appSpecificDir != null) {
                directoriesToScan.add(appSpecificDir)
            }

            val scannedPaths = mutableSetOf<String>()

            for (baseDir in directoriesToScan) {
                if (!baseDir.exists()) continue
                for (subFolderName in subFolders) {
                    val folder = File(baseDir, subFolderName)
                    if (folder.exists() && folder.isDirectory) {
                        // Earlier versions saved the full-size image a second time as a companion
                        // "thumbnail"; a byte-identical copy is removed before the scan.
                        if (subFolderName == "Cove Image") {
                            folder.listFiles()?.forEach { if (it.name.endsWith(".thumb.jpg")) removeDuplicateCompanion(it) }
                        }
                        val files = folder.listFiles() ?: continue
                        for (file in files) {
                            if (file.isFile && file.length() > 0 && !scannedPaths.contains(file.absolutePath)) {
                                scannedPaths.add(file.absolutePath)

                                // Companion thumbnails and in-progress atomic replacement files are not media items.
                                if (file.name.endsWith(".thumb.jpg") || file.name.startsWith(".cove-cover-")) continue
                                // Unfinished downloads are never listed as files. Orphans are cleared after days.
                                if (PartFiles.isWorkFile(file.name)) {
                                    if (System.currentTimeMillis() - file.lastModified() > STALE_PART_MILLIS &&
                                        !PartFiles.belongsToAny(file, pendingTargets)
                                    ) file.delete()
                                    continue
                                }
                                if (PartFiles.isForeignPartial(file.name)) continue
                                if (file.name.startsWith(AudioPipeline.STAGING_PREFIX)) {
                                    // Leftovers of an abandoned audio download are cleared after a day.
                                    if (System.currentTimeMillis() - file.lastModified() > 24 * 60 * 60 * 1000L) file.delete()
                                    continue
                                }

                                // If this path is currently being downloaded actively, do NOT replace it with a completed state from disk scan
                                if (activePaths.contains(file.absolutePath)) {
                                    continue
                                }

                                val name = file.name
                                val isVideo = subFolderName == "Cove Video"
                                val isAudio = subFolderName == "Cove Audio"

                                var cleanTitle = name
                                if (name.startsWith("Media_")) {
                                    val parts = name.split("_")
                                    if (parts.size >= 3) {
                                        val titleWithExt = parts.drop(2).joinToString("_")
                                        cleanTitle = titleWithExt.substringBeforeLast(".")
                                    }
                                } else if (isAudio) {
                                    cleanTitle = name.substringBeforeLast(".")
                                }
                                if (cleanTitle.isEmpty()) {
                                    cleanTitle = name.substringBeforeLast(".")
                                }

                                val companionThumb = File(file.parentFile, file.name.substringBeforeLast(".") + ".thumb.jpg")
                                val thumbPath = if (companionThumb.exists()) companionThumb.absolutePath else (if (!isVideo && !isAudio) file.absolutePath else null)
                                val metadata = DownloadMetadataStore.get(file.absolutePath)
                                val displayTitle = metadata?.customTitle?.takeIf { it.isNotBlank() }
                                    ?: if (isAudio) "$cleanTitle (صوت)" else cleanTitle
                                val savedTimestamp = metadata?.downloadedAt?.takeIf { it > 0L } ?: file.lastModified()

                                val item = DownloadItem(
                                    id = file.absolutePath.hashCode().toLong(),
                                    title = displayTitle,
                                    mediaUrl = metadata?.sourceUrl.orEmpty(),
                                    isVideo = isVideo,
                                    statusText = "اكتمل بنجاح",
                                    progress = 1f,
                                    localUri = file.absolutePath,
                                    timestamp = savedTimestamp,
                                    thumbnailUrl = thumbPath
                                )
                                items.add(item)
                            }
                        }
                    }
                }
            }

            // Add all the active items to the final scanned list
            items.addAll(activeItems)

            items.sortByDescending { it.timestamp }
            synchronized(flowLock) {
                downloadsFlow.value = items
            }
        } catch (e: Exception) {
            Log.e("DownloadRepository", "Failed to scan downloaded files", e)
        }
    }

    /**
     * Turns the downloaded [source] (any container) into the final .m4a with the cover, title and
     * artist inside. FFmpeg only normalises the container (AAC is copied untouched); the tags are
     * then written by [Mp4Tagger], so a missing or broken FFmpeg can no longer cost the cover.
     * The work happens on temporary files, so the final name only ever holds a complete file.
     */
    private suspend fun finalizeAudio(
        context: android.content.Context,
        downloadId: Long,
        title: String,
        artist: String,
        source: File,
        videoUrl: String,
        thumbnailUrl: String?,
        outputFile: File
    ) {
        val folder = outputFile.parentFile ?: throw DownloadException(false, "تعذر تحديد مسار حفظ الملف")
        AppSettingsStore.init(context)
        val cover = if (AppSettingsStore.current.embedAudioArtwork) {
            prepareCover(context, downloadId, videoUrl, thumbnailUrl)
        } else {
            null
        }
        val temporary = AudioPipeline.temporaryOutput(folder, downloadId)
        val tagged = AudioPipeline.taggedOutput(folder, downloadId)
        try {
            var audio: File? = null
            var error = ""
            for (copyAudio in listOf(true, false)) {
                val failure = runFfmpeg(
                    context,
                    downloadId,
                    AudioPipeline.ffmpegArguments(source, title, temporary, copyAudio)
                )
                if (failure == null && temporary.length() > 0L) {
                    audio = temporary
                    break
                }
                error = failure.orEmpty()
                Log.w("DownloadRepository", "Audio container (copy=$copyAudio) failed: $error")
            }
            if (audio == null) {
                if (AudioPipeline.hasNoAudio(error)) {
                    throw DownloadException(false, "هذا المقطع لا يحتوي على صوت")
                }
                // A finished download is never thrown away because FFmpeg could not run.
                if (!AudioPipeline.isMp4(source)) throw DownloadException(false, "تعذر تجهيز ملف الصوت")
                audio = source
            }

            val result = try {
                Mp4Tagger.write(audio, tagged, Mp4Tagger.Tags(title, artist, cover?.readBytes()))
                Log.i("DownloadRepository", "Audio tags written: cover=${cover != null}, artist=${artist.isNotBlank()}")
                tagged
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                Log.w("DownloadRepository", "Could not write audio tags", failure)
                audio
            }
            android.system.Os.rename(result.absolutePath, outputFile.absolutePath)
        } finally {
            cover?.delete()
            temporary.delete()
            tagged.delete()
        }
    }

    /** Runs the bundled FFmpeg. Returns null on success, otherwise its error output. */
    private suspend fun runFfmpeg(
        context: android.content.Context,
        downloadId: Long,
        arguments: List<String>
    ): String? {
        var process: Process? = null
        try {
            // This extracts the FFmpeg shared-library package from the AAR into noBackupFilesDir.
            com.yausername.ffmpeg.FFmpeg.getInstance().init(context)

            val ffmpeg = File(context.applicationInfo.nativeLibraryDir, "libffmpeg.so")
            val ffmpegLibraryDir = File(context.noBackupFilesDir, "youtubedl-android/packages/ffmpeg/usr/lib")
            if (!ffmpeg.isFile || !ffmpegLibraryDir.isDirectory) {
                return "FFmpeg runtime is not initialized"
            }

            val libraryPaths = listOf(
                context.applicationInfo.nativeLibraryDir,
                ffmpegLibraryDir.absolutePath,
                File(context.noBackupFilesDir, "youtubedl-android/packages/python/usr/lib").absolutePath
            )
            val running = ProcessBuilder(listOf(ffmpeg.absolutePath) + arguments)
                .redirectErrorStream(true)
                .apply {
                    environment()["LD_LIBRARY_PATH"] = libraryPaths.joinToString(File.pathSeparator)
                    environment()["TMPDIR"] = context.cacheDir.absolutePath
                    environment()["HOME"] = context.noBackupFilesDir.absolutePath
                }
                .start()
            process = running
            activeArtworkProcesses[downloadId] = running

            val output = running.inputStream.bufferedReader().use { it.readText() }
            val exitCode = running.waitFor()
            currentCoroutineContext().ensureActive()
            if (isCancelledByUser(downloadId)) {
                throw kotlinx.coroutines.CancellationException("تم إلغاء التنزيل")
            }
            return if (exitCode == 0) null else "exit $exitCode: ${output.takeLast(800)}"
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            if (isCancelledByUser(downloadId)) {
                throw kotlinx.coroutines.CancellationException("تم إلغاء التنزيل")
            }
            return error.message ?: error.toString()
        } finally {
            process?.let { running ->
                activeArtworkProcesses.remove(downloadId, running)
                running.destroy()
            }
        }
    }

    /** The best cover available as a JPEG, or null: a missing cover never fails the download. */
    private suspend fun prepareCover(
        context: android.content.Context,
        downloadId: Long,
        videoUrl: String,
        thumbnailUrl: String?
    ): File? = try {
        downloadBestCover(context, downloadId, videoUrl, thumbnailUrl)?.let(::asJpeg)
    } catch (cancelled: kotlinx.coroutines.CancellationException) {
        throw cancelled
    } catch (error: Exception) {
        Log.w("DownloadRepository", "Could not prepare the audio cover", error)
        null
    }

    /** Players read JPEG covers reliably; WebP/PNG thumbnails are converted first. */
    private fun asJpeg(image: File): File? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(image.absolutePath, bounds)
        if (bounds.outMimeType == "image/jpeg") return image

        val bitmap = BitmapFactory.decodeFile(image.absolutePath)
        val jpeg = bitmap?.let {
            val target = File(image.parentFile, image.nameWithoutExtension + "-cover.jpg")
            java.io.FileOutputStream(target).use { out ->
                it.compress(android.graphics.Bitmap.CompressFormat.JPEG, 92, out)
            }
            target
        }
        image.delete()
        return jpeg
    }

    /** Tries YouTube's best stills (when it is a YouTube link) plus the given thumbnail; keeps the largest. */
    private suspend fun downloadBestCover(
        context: android.content.Context,
        downloadId: Long,
        videoUrl: String,
        fallbackThumbnailUrl: String?
    ): File? {
        val candidates = linkedSetOf<String>()
        extractYouTubeVideoId(videoUrl)?.let { id ->
            listOf("maxresdefault", "hq720", "sddefault", "hqdefault").forEach { name ->
                candidates += "https://i.ytimg.com/vi/$id/$name.jpg"
            }
        }
        fallbackThumbnailUrl?.takeIf { it.isNotBlank() }?.let(candidates::add)

        var bestFile: File? = null
        var bestArea = 0L
        try {
            for ((index, candidate) in candidates.withIndex()) {
                currentCoroutineContext().ensureActive()
                val file = File.createTempFile("cove-cover-${downloadId}-${index}-", ".jpg", context.cacheDir)
                var keepFile = false
                try {
                    val request = Request.Builder()
                        .url(candidate)
                        .header("User-Agent", "Mozilla/5.0")
                        .build()
                    val call = com.example.api.NetworkModule.okHttpClient.newCall(request)
                    activeCalls[downloadId] = call
                    call.execute().use { response ->
                        if (!response.isSuccessful) return@use
                        val body = response.body ?: return@use
                        body.byteStream().use { input ->
                            java.io.FileOutputStream(file).use { output ->
                                val buffer = ByteArray(16 * 1024)
                                var total = 0L
                                while (true) {
                                    val count = input.read(buffer)
                                    if (count < 0) break
                                    total += count
                                    if (total > 12L * 1024 * 1024) {
                                        throw java.io.IOException("thumbnail exceeds size limit")
                                    }
                                    output.write(buffer, 0, count)
                                }
                            }
                        }
                    }
                    activeCalls.remove(downloadId)

                    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                    BitmapFactory.decodeFile(file.absolutePath, bounds)
                    val width = bounds.outWidth
                    val height = bounds.outHeight
                    val area = if (width > 0 && height > 0) width.toLong() * height.toLong() else 0L
                    if (area > bestArea) {
                        bestFile?.delete()
                        bestFile = file
                        bestArea = area
                        keepFile = true
                    }
                    // Stop once we have a genuinely high-resolution frame.
                    if (bestArea >= 1280L * 720L) return bestFile
                } catch (error: Exception) {
                    if (error is kotlinx.coroutines.CancellationException || isCancelledByUser(downloadId)) {
                        throw kotlinx.coroutines.CancellationException("تم إلغاء التنزيل")
                    }
                    Log.w("DownloadRepository", "Could not fetch cover candidate $candidate", error)
                } finally {
                    activeCalls.remove(downloadId)
                    if (!keepFile) file.delete()
                }
            }
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            bestFile?.delete()
            throw cancelled
        }
        return bestFile
    }

    private fun isYouTubeUrl(url: String): Boolean {
        val lower = url.lowercase()
        return lower.contains("youtube.com") || lower.contains("youtu.be") || lower.contains("youtube-nocookie.com")
    }

    private fun isDirectImageUrl(url: String): Boolean {
        val lower = url.lowercase().trim()
        val cleanUrl = lower.substringBefore("?").substringBefore("#")
        if (cleanUrl.endsWith(".jpg") || cleanUrl.endsWith(".jpeg") ||
            cleanUrl.endsWith(".png") || cleanUrl.endsWith(".webp") ||
            cleanUrl.endsWith(".gif")
        ) {
            return true
        }
        val query = lower.substringAfter("?", "")
        return lower.contains(".jpg?") || lower.contains(".jpeg?") ||
            lower.contains(".png?") || lower.contains(".webp?") ||
            lower.contains(".gif?") ||
            Regex("(?:^|&)format=(?:jpg|jpeg|png|webp|gif)(?:&|$)").containsMatchIn(query)
    }

    private fun isDirectFileUrl(url: String): Boolean {
        if (isDirectImageUrl(url)) return true
        val cleanUrl = url.lowercase().substringBefore("?").substringBefore("#")
        return cleanUrl.endsWith(".mp4") || cleanUrl.endsWith(".webm") ||
               cleanUrl.endsWith(".mkv") || cleanUrl.endsWith(".mov") ||
               cleanUrl.endsWith(".m4a") || cleanUrl.endsWith(".mp3") ||
               url.contains(".mp4?", ignoreCase = true) ||
               url.contains(".m4a?", ignoreCase = true) ||
               url.contains(".mp3?", ignoreCase = true)
    }

    internal fun extractYouTubeVideoId(url: String): String? {
        val clean = url.trim()
        if (!isYouTubeUrl(clean)) return null
        val lower = clean.lowercase()
        return try {
            val rawId = when {
                lower.contains("youtu.be/") -> {
                    val idx = lower.indexOf("youtu.be/") + "youtu.be/".length
                    clean.substring(idx)
                }
                lower.contains("/shorts/") -> {
                    val idx = lower.indexOf("/shorts/") + "/shorts/".length
                    clean.substring(idx)
                }
                lower.contains("/live/") -> {
                    val idx = lower.indexOf("/live/") + "/live/".length
                    clean.substring(idx)
                }
                lower.contains("/embed/") -> {
                    val idx = lower.indexOf("/embed/") + "/embed/".length
                    clean.substring(idx)
                }
                lower.contains("/v/") -> {
                    val idx = lower.indexOf("/v/") + "/v/".length
                    clean.substring(idx)
                }
                lower.contains("v=") -> {
                    val idx = lower.indexOf("v=") + "v=".length
                    clean.substring(idx)
                }
                else -> return null
            }
            rawId.substringBefore("?").substringBefore("&").substringBefore("#").substringBefore("/").trim()
                .takeIf { it.isNotEmpty() }
        } catch (e: Exception) {
            null
        }
    }

    suspend fun fetchYouTubeOEmbed(url: String): com.example.domain.ScrapedMedia? = withContext(Dispatchers.IO) {
        try {
            val videoId = extractYouTubeVideoId(url) ?: return@withContext null
            val oembedUrl = "https://www.youtube.com/oembed?url=https://www.youtube.com/watch?v=$videoId&format=json"
            val request = Request.Builder()
                .url(oembedUrl)
                .header("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/122.0.0.0 Safari/537.36")
                .build()
            com.example.api.NetworkModule.okHttpClient.newCall(request).execute().use { response ->
                if (response.isSuccessful) {
                    val body = response.body?.string() ?: return@withContext null
                    val json = com.example.api.NetworkModule.json.parseToJsonElement(body).jsonObject
                    val title = json["title"]?.jsonPrimitive?.content ?: "فيديو يوتيوب"
                    val author = json["author_name"]?.jsonPrimitive?.content ?: ""
                    val thumbnailUrl = "https://img.youtube.com/vi/$videoId/hqdefault.jpg"
                    val watchUrl = "https://www.youtube.com/watch?v=$videoId"
                    val originalSourceUrl = url.trim().ifBlank { watchUrl }
                    return@withContext com.example.domain.ScrapedMedia(
                        title = title,
                        mediaUrl = watchUrl,
                        isVideo = true,
                        thumbnailUrl = thumbnailUrl,
                        sourceUrl = originalSourceUrl,
                        items = listOf(com.example.domain.ScrapedItem(watchUrl, true, thumbnailUrl, title))
                    )
                }
            }
        } catch (e: Exception) {
            Log.e("DownloadRepository", "YouTube oEmbed fallback failed: ${e.message}")
        }
        null
    }

    /** The channel name of a YouTube link (oEmbed, one tiny request), or "" when unknown. */
    private suspend fun fetchYouTubeChannelName(url: String): String = withContext(Dispatchers.IO) {
        try {
            val videoId = extractYouTubeVideoId(url) ?: return@withContext ""
            val request = Request.Builder()
                .url("https://www.youtube.com/oembed?url=https://www.youtube.com/watch?v=$videoId&format=json")
                .header("User-Agent", "Mozilla/5.0")
                .build()
            val client = com.example.api.NetworkModule.okHttpClient.newBuilder()
                .callTimeout(6, java.util.concurrent.TimeUnit.SECONDS)
                .build()
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return@use ""
                val body = response.body?.string() ?: return@use ""
                com.example.api.NetworkModule.json.parseToJsonElement(body).jsonObject["author_name"]
                    ?.jsonPrimitive?.content.orEmpty()
            }
        } catch (e: Exception) {
            Log.w("DownloadRepository", "Could not read the channel name: ${e.message}")
            ""
        }
    }

    suspend fun fetchYouTubeStreamFromPiped(videoId: String, isVideo: Boolean, isAudioOnly: Boolean): String? = withContext(Dispatchers.IO) {
        val instances = listOf(
            "https://pipedapi.kavin.rocks",
            "https://api.piped.private.coffee",
            "https://pipedapi.mha.fi",
            "https://piped-api.garudalinux.org",
            "https://pipedapi.drgns.space",
            "https://pipedapi.astral.yous.org",
            "https://pipedapi.adminforge.de"
        )
        for (baseUrl in instances) {
            try {
                val request = Request.Builder()
                    .url("$baseUrl/streams/$videoId")
                    .header("User-Agent", "Mozilla/5.0")
                    .build()
                com.example.api.NetworkModule.okHttpClient.newCall(request).execute().use { response ->
                    if (response.isSuccessful) {
                        val body = response.body?.string() ?: return@use
                        val json = com.example.api.NetworkModule.json.parseToJsonElement(body).jsonObject
                        if (isAudioOnly) {
                            val audioStreams = json["audioStreams"]?.jsonArray
                            val bestAudio = audioStreams?.firstOrNull { elem ->
                                val mime = elem.jsonObject["mimeType"]?.jsonPrimitive?.content ?: ""
                                mime.contains("mp4") || mime.contains("m4a")
                            }?.jsonObject?.get("url")?.jsonPrimitive?.content
                                ?: audioStreams?.firstOrNull()?.jsonObject?.get("url")?.jsonPrimitive?.content
                            if (!bestAudio.isNullOrEmpty()) return@withContext bestAudio
                        } else if (isVideo) {
                            val videoStreams = json["videoStreams"]?.jsonArray
                            val bestVideo = videoStreams?.firstOrNull { elem ->
                                val mime = elem.jsonObject["mimeType"]?.jsonPrimitive?.content ?: ""
                                mime.contains("mp4")
                            }?.jsonObject?.get("url")?.jsonPrimitive?.content
                                ?: videoStreams?.firstOrNull()?.jsonObject?.get("url")?.jsonPrimitive?.content
                            if (!bestVideo.isNullOrEmpty()) return@withContext bestVideo
                        }
                    }
                }
            } catch (e: Exception) {
                Log.w("DownloadRepository", "Piped $baseUrl failed: ${e.message}")
            }
        }
        null
    }

    suspend fun fetchYouTubeStreamFromInvidious(videoId: String, isVideo: Boolean, isAudioOnly: Boolean): String? = withContext(Dispatchers.IO) {
        val instances = listOf(
            "https://invidious.nerdvpn.de",
            "https://inv.tux.stream",
            "https://invidious.drgns.space",
            "https://vid.puffyan.us",
            "https://inv.us.projectsegfau.lt",
            "https://invidious.io.lol"
        )
        for (baseUrl in instances) {
            try {
                val request = Request.Builder()
                    .url("$baseUrl/api/v1/videos/$videoId")
                    .header("User-Agent", "Mozilla/5.0")
                    .build()
                com.example.api.NetworkModule.okHttpClient.newCall(request).execute().use { response ->
                    if (response.isSuccessful) {
                        val body = response.body?.string() ?: return@use
                        val json = com.example.api.NetworkModule.json.parseToJsonElement(body).jsonObject

                        if (isAudioOnly) {
                            val adaptive = json["adaptiveFormats"]?.jsonArray
                            val audioFormat = adaptive?.firstOrNull { elem ->
                                val type = elem.jsonObject["type"]?.jsonPrimitive?.content ?: ""
                                type.contains("audio")
                            }?.jsonObject?.get("url")?.jsonPrimitive?.content
                            if (!audioFormat.isNullOrEmpty()) return@withContext audioFormat
                        } else {
                            val formatStreams = json["formatStreams"]?.jsonArray
                            val mp4Stream = formatStreams?.firstOrNull { elem ->
                                val container = elem.jsonObject["container"]?.jsonPrimitive?.content ?: ""
                                container.contains("mp4")
                            }?.jsonObject?.get("url")?.jsonPrimitive?.content
                            if (!mp4Stream.isNullOrEmpty()) return@withContext mp4Stream

                            val adaptive = json["adaptiveFormats"]?.jsonArray
                            val videoFormat = adaptive?.firstOrNull { elem ->
                                val type = elem.jsonObject["type"]?.jsonPrimitive?.content ?: ""
                                type.contains("video/mp4")
                            }?.jsonObject?.get("url")?.jsonPrimitive?.content
                            if (!videoFormat.isNullOrEmpty()) return@withContext videoFormat
                        }
                    }
                }
            } catch (e: Exception) {
                Log.w("DownloadRepository", "Invidious $baseUrl failed: ${e.message}")
            }
        }
        null
    }

    suspend fun fetchYouTubeStreamFromCobalt(url: String, isAudioOnly: Boolean): String? = withContext(Dispatchers.IO) {
        val instances = listOf(
            "https://api.cobalt.tools",
            "https://co.wuk.sh",
            "https://cobalt.api.red"
        )
        for (baseUrl in instances) {
            try {
                val jsonPayload = if (isAudioOnly) {
                    """{"url":"$url","downloadMode":"audio"}"""
                } else {
                    """{"url":"$url"}"""
                }
                val mediaType = "application/json; charset=utf-8".toMediaType()
                val body = jsonPayload.toRequestBody(mediaType)
                val request = Request.Builder()
                    .url(baseUrl)
                    .header("Accept", "application/json")
                    .header("Content-Type", "application/json")
                    .header("User-Agent", "Mozilla/5.0")
                    .post(body)
                    .build()
                com.example.api.NetworkModule.okHttpClient.newCall(request).execute().use { response ->
                    if (response.isSuccessful) {
                        val bodyStr = response.body?.string() ?: return@use
                        val json = com.example.api.NetworkModule.json.parseToJsonElement(bodyStr).jsonObject
                        val status = json["status"]?.jsonPrimitive?.content ?: ""
                        val directUrl = json["url"]?.jsonPrimitive?.content
                        val pickerUrl = json["picker"]?.jsonArray?.firstOrNull()?.jsonObject?.get("url")?.jsonPrimitive?.content
                        val finalUrl = if ((status == "tunnel" || status == "redirect" || status == "stream") && !directUrl.isNullOrEmpty()) directUrl else pickerUrl
                        if (!finalUrl.isNullOrEmpty()) return@withContext finalUrl
                    }
                }
            } catch (e: Exception) {
                Log.w("DownloadRepository", "Cobalt $baseUrl failed: ${e.message}")
            }
        }
        null
    }

    /**
     * [onUploader] (audio downloads only) receives the channel/uploader name the extractor already
     * knows, so the artist costs no extra request.
     */
    suspend fun resolveDirectUrl(
        context: android.content.Context,
        url: String,
        isVideo: Boolean,
        isAudioOnly: Boolean,
        onUploader: ((String) -> Unit)? = null
    ): String? = withContext(Dispatchers.IO) {
        val lowerUrl = url.lowercase()
        val isYouTube = lowerUrl.contains("youtube.com") || lowerUrl.contains("youtu.be")

        if (isYouTube) {
            // 1. Try NewPipe
            try {
                val streamExtractor = org.schabi.newpipe.extractor.ServiceList.YouTube.getStreamExtractor(url)
                streamExtractor.fetchPage()
                runCatching { streamExtractor.uploaderName }.getOrNull()
                    ?.takeIf { it.isNotBlank() }?.let { onUploader?.invoke(it) }

                if (isAudioOnly) {
                    val audioStreams = streamExtractor.audioStreams
                    val bestAudio = audioStreams?.firstOrNull { it.getFormat()?.getName()?.contains("m4a", true) == true }
                        ?: audioStreams?.firstOrNull { it.getFormat()?.getName()?.contains("mp3", true) == true }
                        ?: audioStreams?.firstOrNull()
                    if (bestAudio != null) {
                        Log.d("DownloadRepository", "Resolved YouTube audio stream via NewPipe: ${bestAudio.content}")
                        return@withContext bestAudio.content
                    }
                } else if (isVideo) {
                    AppSettingsStore.init(context)
                    val maxHeight = AppSettingsStore.current.videoQuality.maxHeight
                    val videoStreams = streamExtractor.videoStreams
                    val heightFiltered = if (maxHeight != null) {
                        videoStreams?.filter { stream ->
                            val parsedHeight = Regex("(\\d+)").find(stream.getResolution() ?: "")?.groupValues?.getOrNull(1)?.toIntOrNull()
                            parsedHeight == null || parsedHeight <= maxHeight
                        }
                    } else {
                        videoStreams
                    }
                    // Prioritize muxed formats (formats with both video and audio)
                    val muxedVideo = heightFiltered?.firstOrNull { it.getFormat()?.getName()?.contains("mp4", true) == true && !it.isVideoOnly }
                        ?: heightFiltered?.firstOrNull { !it.isVideoOnly }
                        ?: videoStreams?.firstOrNull { it.getFormat()?.getName()?.contains("mp4", true) == true && !it.isVideoOnly }
                        ?: videoStreams?.firstOrNull { !it.isVideoOnly }
                        ?: videoStreams?.firstOrNull { it.getFormat()?.getName()?.contains("mp4", true) == true }
                        ?: videoStreams?.firstOrNull()
                    if (muxedVideo != null) {
                        Log.d("DownloadRepository", "Resolved YouTube muxed video stream via NewPipe: ${muxedVideo.content}")
                        return@withContext muxedVideo.content
                    }
                }
            } catch (e: Exception) {
                Log.e("DownloadRepository", "NewPipe resolveDirectUrl failed for $url: ${e.message}")
            }

            // 2. Try YoutubeDL with TV/mweb client fallback
            try {
                try {
                    com.yausername.youtubedl_android.YoutubeDL.getInstance().init(context)
                } catch (e: Exception) {
                    Log.e("DownloadRepository", "YoutubeDL init error", e)
                }
                AppSettingsStore.init(context)
                val maxHeight = AppSettingsStore.current.videoQuality.maxHeight
                val request = YoutubeDLRequest(url)
                request.addOption("--extractor-args", "youtube:player_client=tv_embedded,mweb,ios,tv")
                request.addOption("--no-check-certificates")
                request.addOption("--geo-bypass")
                request.addOption("-g")
                if (isAudioOnly) {
                    request.addOption("-f", "bestaudio[ext=m4a]/bestaudio/best")
                } else {
                    val formatSpec = if (maxHeight != null) {
                        "best[height<=$maxHeight][ext=mp4]/best[ext=mp4]/best[vcodec!=none][acodec!=none]/best"
                    } else {
                        "best[ext=mp4]/best[vcodec!=none][acodec!=none]/best"
                    }
                    request.addOption("-f", formatSpec)
                }
                val info = YoutubeDL.getInstance().getInfo(request)
                info.uploader?.takeIf { it.isNotBlank() }?.let { onUploader?.invoke(it) }
                var directUrl = info.url
                if (directUrl == null && info.formats != null) {
                    directUrl = info.formats?.lastOrNull { (it.ext == "mp4" || it.ext == "m4a") && it.vcodec != "none" && it.acodec != "none" }?.url
                        ?: info.formats?.lastOrNull { it.ext == "mp4" }?.url
                }
                if (!directUrl.isNullOrEmpty()) {
                    Log.d("DownloadRepository", "Resolved YouTube stream via YoutubeDL TV client")
                    return@withContext directUrl
                }
            } catch (e: Exception) {
                Log.e("DownloadRepository", "YoutubeDL resolveDirectUrl failed: ${e.message}")
            }

            // 3. Fallback to Piped API
            val videoId = extractYouTubeVideoId(url)
            if (videoId != null) {
                val pipedUrl = fetchYouTubeStreamFromPiped(videoId, isVideo, isAudioOnly)
                if (pipedUrl != null) {
                    Log.d("DownloadRepository", "Resolved YouTube stream via Piped fallback")
                    return@withContext pipedUrl
                }

                // 4. Fallback to Invidious API
                val invidiousUrl = fetchYouTubeStreamFromInvidious(videoId, isVideo, isAudioOnly)
                if (invidiousUrl != null) {
                    Log.d("DownloadRepository", "Resolved YouTube stream via Invidious fallback")
                    return@withContext invidiousUrl
                }
            }

            // 5. Fallback to Cobalt API
            val cobaltUrl = fetchYouTubeStreamFromCobalt(url, isAudioOnly)
            if (cobaltUrl != null) {
                Log.d("DownloadRepository", "Resolved YouTube stream via Cobalt fallback")
                return@withContext cobaltUrl
            }
        }
        null
    }

    /**
     * Raised by [downloadUrl] so callers can distinguish a transient network problem
     * (worth retrying with exponential backoff) from a permanent failure.
     */
    class DownloadException(val retryable: Boolean, message: String) : Exception(message)

    /**
     * Creates (or returns) the StateFlow entry of a download so the Compose UI can
     * display it immediately — before the background worker even starts running.
     */
    fun registerPendingDownload(
        context: android.content.Context,
        downloadId: Long,
        title: String,
        url: String,
        isVideo: Boolean,
        isAudioOnly: Boolean,
        thumbnailUrl: String? = null,
        preferredPath: String? = null,
        sourceUrl: String = url
    ): DownloadItem {
        downloadsFlow.value.firstOrNull { it.id == downloadId }?.let { return it }

        val effectiveSourceUrl = sourceUrl.ifBlank { url }
        val item = buildDownloadItem(
            context = context,
            downloadId = downloadId,
            title = title,
            url = url,
            isVideo = isVideo,
            isAudioOnly = isAudioOnly,
            thumbnailUrl = thumbnailUrl,
            preferredPath = preferredPath,
            sourceUrl = effectiveSourceUrl
        )

        if (isCancelledByUser(downloadId)) {
            return item
        }

        // Kept until the download ends, so a paused download can be started again later.
        PendingDownloadStore.save(
            PendingDownload(
                id = downloadId,
                title = title,
                url = url,
                isVideo = isVideo,
                isAudioOnly = isAudioOnly,
                thumbnailUrl = thumbnailUrl,
                outputPath = item.localUri,
                sourceUrl = effectiveSourceUrl
            ),
            context
        )

        synchronized(flowLock) {
            downloadsFlow.value.firstOrNull { it.id == downloadId }?.let { return it }

            val currentList = downloadsFlow.value.toMutableList()
            // A previous disk scan (e.g. after a process restart) may already list this exact
            // file under a path-derived id — keep a single entry per file.
            item.localUri?.let { path -> currentList.removeAll { it.id != downloadId && it.localUri == path } }
            currentList.add(0, item)
            downloadsFlow.value = currentList
        }
        return item
    }

    /** An image saved a second time as `<name>.thumb.jpg` is deleted; anything different is kept. */
    private fun removeDuplicateCompanion(companion: File) {
        try {
            val stem = companion.name.removeSuffix(".thumb.jpg")
            val original = listOf("jpg", "jpeg", "png", "webp")
                .map { File(companion.parentFile, "$stem.$it") }
                .firstOrNull { it.isFile && it.length() == companion.length() }
            if (original != null) companion.delete()
        } catch (t: Throwable) {
            Log.w("DownloadRepository", "Could not check companion ${companion.name}", t)
        }
    }

    /** Shows the downloads that were paused before the app was closed. */
    private fun restorePausedDownloads() {
        try {
            val restored = PendingDownloadStore.all().filter { it.paused }
                .filter { pending -> downloadsFlow.value.none { it.id == pending.id } }
                .mapNotNull { pending ->
                    val path = pending.outputPath ?: return@mapNotNull null
                    val target = File(path)
                    val bytes = PartFiles.bytes(target)
                    val total = PartFiles.readResumeInfo(PartFiles.workFile(target))?.totalBytes ?: -1L
                    DownloadItem(
                        id = pending.id,
                        title = if (pending.isAudioOnly) "${pending.title} (صوت)" else pending.title,
                        mediaUrl = pending.sourceUrl,
                        isVideo = pending.isVideo && !pending.isAudioOnly,
                        statusText = PAUSED_STATUS,
                        progress = if (total > 0L) (bytes.toFloat() / total).coerceIn(0f, 0.99f) else 0f,
                        localUri = path,
                        thumbnailUrl = pending.thumbnailUrl,
                        bytesDownloaded = bytes,
                        totalBytes = total,
                        isPaused = true
                    )
                }
            if (restored.isNotEmpty()) {
                synchronized(flowLock) { downloadsFlow.value = restored + downloadsFlow.value }
            }
        } catch (t: Throwable) {
            Log.w("DownloadRepository", "Failed to restore paused downloads", t)
        }
    }

    /** Builds the download entry (shared by the UI pre-registration and the engine itself). */
    private fun buildDownloadItem(
        context: android.content.Context,
        downloadId: Long,
        title: String,
        url: String,
        isVideo: Boolean,
        isAudioOnly: Boolean,
        thumbnailUrl: String?,
        preferredPath: String? = null,
        sourceUrl: String = url
    ): DownloadItem {
        val outputFile = if (!preferredPath.isNullOrBlank()) {
            File(preferredPath)
        } else {
            val coveDir = getCoveBaseDir(context)
            val subDirName = if (isAudioOnly) "Cove Audio" else (if (isVideo) "Cove Video" else "Cove Image")
            val targetDir = File(coveDir, subDirName)
            if (!targetDir.exists()) {
                targetDir.mkdirs()
            }

            if (isAudioOnly) {
                // Real title, no "Media_<time>" prefix; numbered only when the name is taken.
                AudioPipeline.reserveFile(targetDir, title) { candidate ->
                    downloadsFlow.value.none { it.localUri == candidate.absolutePath } &&
                        reservedAudioPaths.add(candidate.absolutePath)
                }
            } else {
                val extension = if (isVideo) "mp4" else "jpg"
                // Instagram and Threads titles are captions (long, multi-line), so they have their own rules.
                val sanitizedTitle = if (InstagramTitle.isCaptionNamedSource(sourceUrl)) {
                    InstagramTitle.fileStem(title, sourceUrl)
                } else {
                    title.take(30).replace(Regex("[^\\w\\s\\u0600-\\u06FF]"), "").trim()
                }
                val fileName = "Media_${System.currentTimeMillis()}_$sanitizedTitle.$extension"
                File(targetDir, fileName)
            }
        }

        val displayTitle = if (isAudioOnly) "$title (صوت)" else title
        val effectiveSourceUrl = sourceUrl.ifBlank { url }
        val now = System.currentTimeMillis()
        DownloadMetadataStore.save(
            path = outputFile.absolutePath,
            sourceUrl = effectiveSourceUrl,
            customTitle = displayTitle,
            downloadedAt = now,
            context = context
        )
        return DownloadItem(
            id = downloadId,
            title = displayTitle,
            mediaUrl = effectiveSourceUrl,
            isVideo = isVideo && !isAudioOnly,
            statusText = "جاري التحضير...",
            progress = 0f,
            localUri = outputFile.absolutePath,
            timestamp = now,
            thumbnailUrl = thumbnailUrl
        )
    }

    /** Updates only the human readable status of an item (worker lifecycle messages). */
    fun markDownloadStatus(id: Long, statusText: String) {
        updateItem(id) { it.copy(statusText = statusText) }
    }

    fun markCancelledByUser(id: Long) {
        cancelledByUser.add(id)
    }

    fun isPausedByUser(id: Long): Boolean = pausedByUser.contains(id)

    /**
     * Pauses a running download: the network side stops, the bytes already downloaded stay in the
     * hidden working file. The caller also cancels the WorkManager job so nothing retries.
     */
    fun pauseDownload(id: Long) {
        pausedByUser.add(id)
        PendingDownloadStore.setPaused(id, true)
        stopActiveNetworkTask(id)
        updateItem(id) { it.copy(isPaused = true, statusText = PAUSED_STATUS, speedBytesPerSec = -1L, etaSeconds = -1L) }
    }

    /** Marks a paused download as running again and returns what is needed to schedule it. */
    fun prepareResume(id: Long): PendingDownload? {
        val pending = PendingDownloadStore.get(id) ?: return null
        pausedByUser.remove(id)
        cancelledByUser.remove(id)
        PendingDownloadStore.setPaused(id, false)
        updateItem(id) { it.copy(isPaused = false, statusText = "جاري الاستئناف...") }
        return pending
    }

    /**
     * Throws away everything an unfinished download wrote. Called when the user cancels (the work
     * may not be running at that moment) and when a download fails for good. Never touches a
     * finished file.
     */
    fun discardPartial(id: Long) {
        val path = downloadsFlow.value.firstOrNull { it.id == id }?.localUri
            ?: PendingDownloadStore.get(id)?.outputPath
        PendingDownloadStore.remove(id)
        val target = path?.let(::File) ?: return
        PartFiles.discard(target)
        target.parentFile?.let { AudioPipeline.deleteStaging(it, id) }
        reservedAudioPaths.remove(target.absolutePath)
    }

    /**
     * Cancels a download and immediately removes its card from [downloadsFlow], along with any
     * partial working files and pending metadata, so cancelled downloads disappear right away.
     */
    fun cancelAndRemoveDownload(id: Long) {
        cancelledByUser.add(id)
        pausedByUser.remove(id)
        stopActiveNetworkTask(id)
        val path = downloadsFlow.value.firstOrNull { it.id == id }?.localUri
            ?: PendingDownloadStore.get(id)?.outputPath
        discardPartial(id)
        if (!path.isNullOrBlank()) {
            DownloadMetadataStore.remove(path)
        }
        synchronized(flowLock) {
            val currentList = downloadsFlow.value.toMutableList()
            if (currentList.removeAll { it.id == id }) {
                downloadsFlow.value = currentList
            }
        }
    }

    fun isCancelledByUser(id: Long): Boolean = cancelledByUser.contains(id)

    /**
     * Tears down the network side of a running download: the OkHttp call and/or the
     * yt-dlp/aria2c child process registered under the same id. Safe to call repeatedly.
     */
    fun stopActiveNetworkTask(id: Long) {
        try {
            activeCalls.remove(id)?.cancel()
        } catch (t: Throwable) {
            Log.w("DownloadRepository", "Failed to cancel HTTP call for $id", t)
        }
        try {
            YoutubeDL.getInstance().destroyProcessById(id.toString())
        } catch (t: Throwable) {
            Log.w("DownloadRepository", "Failed to destroy yt-dlp process for $id", t)
        }
        try {
            activeArtworkProcesses.remove(id)?.destroy()
        } catch (t: Throwable) {
            Log.w("DownloadRepository", "Failed to stop FFmpeg artwork process for $id", t)
        }
    }

    suspend fun downloadUrl(
        context: android.content.Context,
        title: String,
        url: String,
        isVideo: Boolean,
        isAudioOnly: Boolean,
        thumbnailUrl: String? = null,
        taskId: Long? = null,
        outputPathOverride: String? = null,
        sourceUrl: String = url,
        onTelemetry: (suspend (DownloadTelemetry) -> Unit)? = null
    ): DownloadItem = withContext(Dispatchers.IO) {
        if (taskId != null && isCancelledByUser(taskId)) {
            throw kotlinx.coroutines.CancellationException("Download $taskId cancelled by user")
        }
        val effectiveSourceUrl = sourceUrl.ifBlank { url }
        // Reuse the entry registered by the UI/worker, otherwise create one exactly
        // like before (same naming, same folders, same ordering).
        val newItem = taskId?.let { id -> downloadsFlow.value.firstOrNull { it.id == id } }
            ?: run {
                val generatedId = taskId ?: System.currentTimeMillis().toString().hashCode().toLong()
                val item = buildDownloadItem(
                    context = context,
                    downloadId = generatedId,
                    title = title,
                    url = url,
                    isVideo = isVideo,
                    isAudioOnly = isAudioOnly,
                    thumbnailUrl = thumbnailUrl,
                    preferredPath = outputPathOverride,
                    sourceUrl = effectiveSourceUrl
                )
                synchronized(flowLock) {
                    val currentList = downloadsFlow.value.toMutableList()
                    currentList.add(0, item)
                    downloadsFlow.value = currentList
                }
                item
            }

        val downloadId = newItem.id
        val outputUri = newItem.localUri
        if (outputUri.isNullOrBlank()) {
            throw DownloadException(false, "تعذر تحديد مسار حفظ الملف")
        }

        val outputFile = File(outputUri)
        outputFile.parentFile?.let { parent -> if (!parent.exists()) parent.mkdirs() }

        // A brand new attempt clears any previous cancellation flag.
        cancelledByUser.remove(downloadId)
        pausedByUser.remove(downloadId)
        updateItem(downloadId) { it.copy(statusText = "جاري التحضير...", isPaused = false) }

        try {
            if (isAudioOnly) {
                downloadAudio(context, downloadId, title, url, thumbnailUrl, outputFile, onTelemetry)
                reservedAudioPaths.remove(outputFile.absolutePath)
            } else {
                // Keep v1.2.12's direct-resolution-first download flow.
                var targetUrl = url
                var isResolvedDirect = isDirectFileUrl(url)

                if (!isResolvedDirect) {
                    val resolved = resolveDirectUrl(context, url, isVideo, isAudioOnly)
                    if (resolved != null) {
                        targetUrl = resolved
                        isResolvedDirect = true
                        Log.d("DownloadRepository", "Resolved direct stream URL: $targetUrl")
                    }
                }

                // Everything is written to a hidden working file and only takes its final name once
                // complete: a cancelled, failed or interrupted download is never listed as a file.
                val workFile = PartFiles.workFile(outputFile)
                if (isResolvedDirect) {
                    downloadDirectStream(
                        downloadId = downloadId,
                        targetUrl = targetUrl,
                        outputFile = workFile,
                        isVideo = isVideo,
                        isAudioOnly = isAudioOnly,
                        onTelemetry = onTelemetry
                    )
                } else {
                    downloadWithYoutubeDl(
                        context = context,
                        downloadId = downloadId,
                        targetUrl = targetUrl,
                        originalUrl = url,
                        outputFile = workFile,
                        isVideo = isVideo,
                        isAudioOnly = isAudioOnly,
                        onTelemetry = onTelemetry
                    )
                }
                PartFiles.promote(workFile, outputFile)
            }

            // Companion thumbnails are for videos only: audio carries its cover inside, and a photo
            // is its own thumbnail (saving it again would leave a second identical image).
            AppSettingsStore.init(context)
            if (AppSettingsStore.current.saveCompanionThumbnails && !isAudioOnly && isVideo && !thumbnailUrl.isNullOrEmpty() && outputFile.exists()) {
                try {
                    val companionThumb = File(outputFile.parentFile, outputFile.name.substringBeforeLast(".") + ".thumb.jpg")
                    if (!companionThumb.exists()) {
                        val thumbReq = okhttp3.Request.Builder()
                            .url(thumbnailUrl)
                            .header("User-Agent", "Mozilla/5.0")
                            .build()
                        com.example.api.NetworkModule.okHttpClient.newCall(thumbReq).execute().use { tResp ->
                            if (tResp.isSuccessful) {
                                tResp.body?.byteStream()?.use { input ->
                                    java.io.FileOutputStream(companionThumb).use { output ->
                                        input.copyTo(output)
                                    }
                                }
                            }
                        }
                    }
                } catch (te: Exception) {
                    Log.w("DownloadRepository", "Could not cache companion thumbnail: ${te.message}")
                }
            }

            // Complete
            val finalThumb = if (isAudioOnly) {
                thumbnailUrl?.takeIf { it.isNotBlank() }
            } else if (!isVideo) {
                outputFile.absolutePath
            } else if (!thumbnailUrl.isNullOrEmpty()) {
                val companionThumb = File(outputFile.parentFile, outputFile.name.substringBeforeLast(".") + ".thumb.jpg")
                if (companionThumb.exists()) companionThumb.absolutePath else thumbnailUrl
            } else null

            PendingDownloadStore.remove(downloadId, context)
            val finalBytes = if (outputFile.exists()) outputFile.length() else -1L
            val completedAt = System.currentTimeMillis()
            val persistedSourceUrl = effectiveSourceUrl.ifBlank { newItem.mediaUrl }.ifBlank { url }
            DownloadMetadataStore.save(
                path = outputFile.absolutePath,
                sourceUrl = persistedSourceUrl,
                customTitle = newItem.title,
                downloadedAt = completedAt,
                context = context
            )
            updateItem(downloadId) {
                it.copy(
                    mediaUrl = persistedSourceUrl,
                    progress = 1f,
                    statusText = "اكتمل بنجاح",
                    thumbnailUrl = finalThumb,
                    timestamp = completedAt,
                    bytesDownloaded = finalBytes,
                    totalBytes = if (finalBytes > 0) finalBytes else -1L,
                    speedBytesPerSec = -1L,
                    etaSeconds = -1L
                )
            }
            emitTelemetry(
                onTelemetry,
                DownloadTelemetry(
                    progress = 1f,
                    bytesDownloaded = finalBytes,
                    totalBytes = if (finalBytes > 0) finalBytes else -1L,
                    statusText = "اكتمل بنجاح"
                )
            )

            // Immediately scan the downloaded file to notify the media provider (Gallery)
            if (outputFile.exists()) {
                android.media.MediaScannerConnection.scanFile(
                    context,
                    arrayOf(outputFile.absolutePath),
                    null
                ) { path, uri ->
                    Log.d("DownloadRepository", "Media scan completed for path: $path, uri: $uri")
                }
            }

            return@withContext newItem.copy(thumbnailUrl = finalThumb)
        } catch (e: kotlinx.coroutines.CancellationException) {
            // Cooperative cancellation — never reported as a failure.
            // A user cancel discards the partial data; a pause or a system stop keeps it for the resume.
            if (isCancelledByUser(downloadId)) discardPartial(downloadId)
            throw e
        } catch (e: Exception) {
            Log.e("DownloadRepository", "Download failed for $url", e)

            val cancelled = isCancelledByUser(downloadId)
            val paused = isPausedByUser(downloadId)
            val message = when {
                cancelled -> "تم إلغاء التنزيل"
                paused -> PAUSED_STATUS
                else -> "فشل التحميل: ${e.message}"
            }
            // Working files are kept only while the download can still continue (a pause, or a
            // failure that is retried); otherwise nothing of it may stay on the device.
            if (cancelled || (!paused && !isRetryable(e))) discardPartial(downloadId)
            updateItem(downloadId) { it.copy(statusText = message) }

            throw DownloadException(
                retryable = !cancelled && !paused && isRetryable(e),
                message = message
            )
        }
    }

    /**
     * Every audio-only download, from any source: fetch the source stream into a hidden working
     * file, then build the finished .m4a from it.
     */
    private suspend fun downloadAudio(
        context: android.content.Context,
        downloadId: Long,
        title: String,
        url: String,
        thumbnailUrl: String?,
        outputFile: File,
        onTelemetry: (suspend (DownloadTelemetry) -> Unit)?
    ) {
        val folder = outputFile.parentFile ?: throw DownloadException(false, "تعذر تحديد مسار حفظ الملف")
        var artist = ""
        val streamUrl = if (isDirectFileUrl(url)) url else resolveDirectUrl(context, url, false, true) { artist = it }
        val staging = AudioPipeline.stagingFile(folder, downloadId, streamUrl ?: url)

        if (streamUrl != null) {
            fetchAudioStream(downloadId, streamUrl, staging, onTelemetry)
        } else {
            downloadWithYoutubeDl(
                context = context,
                downloadId = downloadId,
                targetUrl = url,
                originalUrl = url,
                outputFile = staging,
                isVideo = false,
                isAudioOnly = true,
                onTelemetry = onTelemetry
            )
        }
        val source = AudioPipeline.downloadedSource(staging)
            ?: throw DownloadException(true, "لم يكتمل تنزيل ملف الصوت")

        val status = "جاري إضافة الغلاف والاسم..."
        updateItem(downloadId) { it.copy(progress = -1f, statusText = status, speedBytesPerSec = -1L, etaSeconds = -1L) }
        emitTelemetry(onTelemetry, DownloadTelemetry(progress = -1f, statusText = status))

        if (artist.isBlank()) artist = fetchYouTubeChannelName(url)
        finalizeAudio(context, downloadId, title, artist, source, url, thumbnailUrl, outputFile)
        AudioPipeline.deleteStaging(folder, downloadId)
    }

    /** YouTube's media servers are read in ranges (full speed); everything else in one request. */
    private suspend fun fetchAudioStream(
        downloadId: Long,
        streamUrl: String,
        target: File,
        onTelemetry: (suspend (DownloadTelemetry) -> Unit)?
    ) {
        if (AudioPipeline.needsRangedDownload(streamUrl)) {
            try {
                downloadAudioInRanges(downloadId, streamUrl, target, onTelemetry)
                return
            } catch (rejected: AudioPipeline.RangeRejected) {
                if (rejected.code >= 500 || rejected.code == 429 || rejected.code == 408) {
                    throw DownloadException(true, "فشل الاتصال بالخادم: رمز الخطأ ${rejected.code}")
                }
                // A server that refuses ranges still gets the previous single request.
                Log.w("DownloadRepository", "Ranged audio download refused: HTTP ${rejected.code}")
                target.delete()
            }
        }
        downloadDirectStream(
            downloadId = downloadId,
            targetUrl = streamUrl,
            outputFile = target,
            isVideo = false,
            isAudioOnly = true,
            onTelemetry = onTelemetry
        )
    }

    private suspend fun downloadAudioInRanges(
        downloadId: Long,
        streamUrl: String,
        target: File,
        onTelemetry: (suspend (DownloadTelemetry) -> Unit)?
    ) {
        var lastProgressUpdate = 0L
        var lastSpeedSampleAt = System.currentTimeMillis()
        var lastSpeedSampleBytes = if (target.exists()) target.length() else 0L
        var speed = -1L
        val statusText = "جاري تحميل الصوت..."

        try {
            AudioPipeline.downloadInRanges(
                target = target,
                fetch = { range ->
                    if (isCancelledByUser(downloadId)) {
                        throw kotlinx.coroutines.CancellationException("تم إلغاء التنزيل")
                    }
                    val request = Request.Builder()
                        .url(streamUrl)
                        .header("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/122.0.0.0 Safari/537.36")
                        .header("Range", range)
                        .build()
                    val call = com.example.api.NetworkModule.okHttpClient.newCall(request)
                    activeCalls[downloadId] = call
                    val response = call.execute()
                    AudioPipeline.RangeReply(
                        code = response.code,
                        contentRange = response.header("Content-Range"),
                        body = response.body?.byteStream() ?: ByteArray(0).inputStream(),
                        onClose = response
                    )
                }
            ) { downloaded, total ->
                val now = System.currentTimeMillis()
                val sampleElapsed = now - lastSpeedSampleAt
                if (sampleElapsed >= 500L) {
                    speed = ((downloaded - lastSpeedSampleBytes) * 1000L) / sampleElapsed
                    lastSpeedSampleAt = now
                    lastSpeedSampleBytes = downloaded
                }
                if (now - lastProgressUpdate > 200) {
                    lastProgressUpdate = now
                    val progress = if (total > 0L) downloaded.toFloat() / total.toFloat() else -1f
                    val eta = if (speed > 0L && total > 0L) (total - downloaded) / speed else -1L
                    updateItem(downloadId) {
                        it.copy(
                            progress = progress,
                            statusText = statusText,
                            bytesDownloaded = downloaded,
                            totalBytes = total,
                            speedBytesPerSec = speed,
                            etaSeconds = eta
                        )
                    }
                    emitTelemetry(
                        onTelemetry,
                        DownloadTelemetry(
                            progress = progress,
                            bytesDownloaded = downloaded,
                            totalBytes = total,
                            speedBytesPerSec = speed,
                            etaSeconds = eta,
                            statusText = statusText
                        )
                    )
                }
            }
        } finally {
            activeCalls.remove(downloadId)
        }
    }

    /**
     * Direct HTTP download (images, muxed videos, resolved streams).
     *
     * Supports resuming: an interrupted file is continued through a Range request
     * instead of restarting from scratch.
     */
    private suspend fun downloadDirectStream(
        downloadId: Long,
        targetUrl: String,
        outputFile: File,
        isVideo: Boolean,
        isAudioOnly: Boolean,
        onTelemetry: (suspend (DownloadTelemetry) -> Unit)?
    ) {
        val client = com.example.api.NetworkModule.okHttpClient
        var existingBytes = if (outputFile.exists()) outputFile.length() else 0L
        // What the first request learned about the file; used to refuse resuming into a different one.
        // Only the hidden work files of [PartFiles] carry it; audio keeps its own staging files.
        val tracksResume = PartFiles.isWorkFile(outputFile.name)
        val savedInfo = if (tracksResume && existingBytes > 0L) PartFiles.readResumeInfo(outputFile) else null

        val requestBuilder = okhttp3.Request.Builder()
            .url(targetUrl)
            .header("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/122.0.0.0 Safari/537.36")
        if (existingBytes > 0L) {
            requestBuilder.header("Range", "bytes=$existingBytes-")
            // The server answers 200 with the whole file when the file is no longer the same one.
            savedInfo?.validator?.let { requestBuilder.header("If-Range", it) }
        }

        val call = client.newCall(requestBuilder.build())
        activeCalls[downloadId] = call

        val statusTextPrefix = if (isAudioOnly) "جاري تحميل الصوت..." else (if (isVideo) "جاري تحميل الفيديو..." else "جاري تحميل الصورة...")

        try {
            call.execute().use { response ->
                if (response.code == 416 && existingBytes > 0L) {
                    // The server refused our resume offset (the file changed server-side).
                    PartFiles.deleteWork(outputFile)
                    throw DownloadException(true, "فشل الاتصال بالخادم: رمز الخطأ 416")
                }

                if (existingBytes > 0L && (response.code == 401 || response.code == 403 || response.code == 410)) {
                    // The signed link expired while the download was paused.
                    PartFiles.deleteWork(outputFile)
                    throw DownloadException(false, "انتهت صلاحية رابط التنزيل. أعد التنزيل من البداية")
                }

                if (!response.isSuccessful) {
                    throw DownloadException(
                        retryable = response.code >= 500 || response.code == 429 || response.code == 408,
                        message = "فشل الاتصال بالخادم: رمز الخطأ ${response.code}"
                    )
                }

                val body = response.body ?: throw DownloadException(false, "محتوى الملف فارغ")
                if (isVideo && !isAudioOnly && body.contentType()?.type?.equals("image", ignoreCase = true) == true) {
                    throw DownloadException(false, "رفض الخادم ملف صورة عند طلب فيديو؛ لم يتم حفظه كفيديو.")
                }

                val isResuming = response.code == 206 && existingBytes > 0L
                if (isResuming) {
                    val serverTotal = response.header("Content-Range")?.substringAfter('/')?.trim()?.toLongOrNull()
                    if (savedInfo != null && serverTotal != null && serverTotal != savedInfo.totalBytes) {
                        // A different file than the one the partial data belongs to.
                        PartFiles.deleteWork(outputFile)
                        throw DownloadException(true, "تغيّر الملف على الخادم، سيُعاد التنزيل من البداية")
                    }
                } else {
                    // The server ignored our Range header → restart instead of corrupting the file.
                    existingBytes = 0L
                }

                val contentLength = body.contentLength()
                val totalBytes = if (contentLength > 0L) existingBytes + contentLength else -1L
                if (tracksResume && !isResuming && totalBytes > 0L) {
                    try {
                        PartFiles.saveResumeInfo(
                            outputFile,
                            PartFiles.ResumeInfo(totalBytes, response.header("ETag") ?: response.header("Last-Modified"))
                        )
                    } catch (t: Throwable) {
                        Log.w("DownloadRepository", "Could not store resume information", t)
                    }
                }

                val inputStream = body.byteStream()
                val outputStream = java.io.FileOutputStream(outputFile, isResuming)
                val buffer = ByteArray(262144) // 256 KB high-speed buffer

                var bytesRead: Int
                var totalRead = existingBytes
                var lastProgressUpdate = 0L
                var lastSpeedSampleAt = System.currentTimeMillis()
                var lastSpeedSampleBytes = totalRead
                var speed = -1L

                try {
                    while (inputStream.read(buffer).also { bytesRead = it } != -1) {
                        outputStream.write(buffer, 0, bytesRead)
                        totalRead += bytesRead

                        val now = System.currentTimeMillis()

                        val sampleElapsed = now - lastSpeedSampleAt
                        if (sampleElapsed >= 500L) {
                            speed = ((totalRead - lastSpeedSampleBytes) * 1000L) / sampleElapsed
                            lastSpeedSampleAt = now
                            lastSpeedSampleBytes = totalRead
                        }

                        if (now - lastProgressUpdate > 200) { // Throttle UI updates to 5Hz for high performance
                            lastProgressUpdate = now

                            val progress = if (totalBytes > 0L) totalRead.toFloat() / totalBytes.toFloat() else -1f
                            val eta = if (speed > 0L && totalBytes > 0L) (totalBytes - totalRead) / speed else -1L

                            updateItem(downloadId) {
                                it.copy(
                                    progress = progress,
                                    statusText = statusTextPrefix,
                                    bytesDownloaded = totalRead,
                                    totalBytes = totalBytes,
                                    speedBytesPerSec = speed,
                                    etaSeconds = eta
                                )
                            }
                            emitTelemetry(
                                onTelemetry,
                                DownloadTelemetry(
                                    progress = progress,
                                    bytesDownloaded = totalRead,
                                    totalBytes = totalBytes,
                                    speedBytesPerSec = speed,
                                    etaSeconds = eta,
                                    statusText = statusTextPrefix
                                )
                            )
                        }
                    }
                    outputStream.flush()
                } finally {
                    try {
                        outputStream.close()
                    } catch (t: Throwable) {
                        Log.w("DownloadRepository", "Failed to close output stream", t)
                    }
                    try {
                        inputStream.close()
                    } catch (t: Throwable) {
                        Log.w("DownloadRepository", "Failed to close input stream", t)
                    }
                }
            }
        } finally {
            activeCalls.remove(downloadId)
        }
    }

    /**
     * yt-dlp / ffmpeg / aria2c download for everything that is not a plain file URL,
     * with the original emergency direct-stream fallback preserved.
     */
    private suspend fun downloadWithYoutubeDl(
        context: android.content.Context,
        downloadId: Long,
        targetUrl: String,
        originalUrl: String,
        outputFile: File,
        isVideo: Boolean,
        isAudioOnly: Boolean,
        onTelemetry: (suspend (DownloadTelemetry) -> Unit)?
    ) {
        // Ensure YoutubeDL, FFmpeg, and Aria2c are fully initialized before starting download
        try {
            YoutubeDL.getInstance().init(context)
            com.yausername.ffmpeg.FFmpeg.getInstance().init(context)
            com.yausername.aria2c.Aria2c.getInstance().init(context)
        } catch (e: Throwable) {
            Log.e("DownloadRepository", "Failed to initialize YoutubeDL/FFmpeg/Aria2c", e)
        }

        // Video/Audio download acceleration using YoutubeDL
        val request = YoutubeDLRequest(targetUrl)
        request.addOption("--extractor-args", "youtube:player_client=tv,mweb,ios,android,web")
        request.addOption("--no-check-certificates")
        request.addOption("--geo-bypass")
        request.addOption("--user-agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/122.0.0.0 Safari/537.36")
        request.addOption("--add-header", "Referer: https://www.youtube.com/")
        request.addOption("--buffer-size", "1024k")
        request.addOption("--concurrent-fragments", "16")

        if (isAudioOnly) {
            // Only the source is fetched here (AAC preferred); finalizeAudio builds the .m4a.
            request.addOption("-f", "bestaudio[ext=m4a]/bestaudio/best")
            request.addOption("--fixup", "never")
        } else if (isVideo) {
            AppSettingsStore.init(context)
            val maxHeight = AppSettingsStore.current.videoQuality.maxHeight
            val videoFormatSpec = if (maxHeight != null) {
                "bestvideo[height<=$maxHeight][ext=mp4]+bestaudio[ext=m4a]/best[height<=$maxHeight][ext=mp4]/best[ext=mp4]/bestvideo[ext=mp4]+bestaudio[ext=m4a]/best"
            } else {
                "best[ext=mp4]/bestvideo[ext=mp4]+bestaudio[ext=m4a]/best"
            }
            request.addOption("-f", videoFormatSpec)
            request.addOption("--merge-output-format", "mp4")
        }

        // Ensure ffmpeg is located by YoutubeDL
        try {
            val ffmpegDir = java.io.File(context.noBackupFilesDir, "youtubedl-android/packages/ffmpeg")
            if (ffmpegDir.exists()) {
                request.addOption("--ffmpeg-location", ffmpegDir.absolutePath)
            }
        } catch (e: Exception) {
            Log.w("DownloadRepository", "Failed to check ffmpeg package dir", e)
        }

        // For audio, outputFile is the working-file stem and yt-dlp appends the real extension.
        request.addOption("-o", if (isAudioOnly) "${outputFile.absolutePath}.%(ext)s" else outputFile.absolutePath)

        var lastProgressUpdate = 0L
        var lastSizeSampleAt = System.currentTimeMillis()
        var lastSizeSample = currentOutputSize(outputFile)
        var speed = -1L
        var lastEta = -1L

        // The yt-dlp progress callback is a plain (non-suspending) lambda, so telemetry is
        // handed over through a conflated channel and emitted from an actual coroutine.
        val telemetryChannel = Channel<DownloadTelemetry>(Channel.CONFLATED)

        coroutineScope {
            val telemetryCollector = launch {
                for (telemetry in telemetryChannel) {
                    updateItem(downloadId) { item ->
                        item.copy(
                            progress = telemetry.progress,
                            statusText = telemetry.statusText,
                            bytesDownloaded = telemetry.bytesDownloaded,
                            speedBytesPerSec = telemetry.speedBytesPerSec,
                            etaSeconds = telemetry.etaSeconds
                        )
                    }
                    emitTelemetry(onTelemetry, telemetry)
                }
            }

            try {
                YoutubeDL.getInstance().execute(request, downloadId.toString()) { progress, eta, line ->
                    val now = System.currentTimeMillis()

                    // yt-dlp prints the live speed inside the progress line:
                    // "[download]  45.2% of 120.00MiB at 2.35MiB/s ETA 00:32"
                    val parsedSpeed = parseSpeedFromLine(line)
                    if (parsedSpeed > 0L) {
                        speed = parsedSpeed
                    } else {
                        val sampleElapsed = now - lastSizeSampleAt
                        if (sampleElapsed >= 1000L) {
                            val size = currentOutputSize(outputFile)
                            if (size >= lastSizeSample) {
                                speed = ((size - lastSizeSample) * 1000L) / sampleElapsed
                            }
                            lastSizeSample = size
                            lastSizeSampleAt = now
                        }
                    }
                    if (eta > 0L) {
                        lastEta = eta
                    }

                    if (now - lastProgressUpdate > 200) {
                        lastProgressUpdate = now
                        val p = progress / 100f
                        val normalized = if (p < 0f) 0f else p
                        val bytesSoFar = currentOutputSize(outputFile).takeIf { it > 0L } ?: -1L

                        // trySend never blocks: a slow consumer simply loses intermediate ticks.
                        telemetryChannel.trySend(
                            DownloadTelemetry(
                                progress = normalized,
                                bytesDownloaded = bytesSoFar,
                                speedBytesPerSec = speed,
                                etaSeconds = lastEta,
                                statusText = "جاري التحميل..."
                            )
                        )
                    }
                }
            } catch (ytdlErr: Exception) {
                Log.w("DownloadRepository", "YoutubeDL execute failed: ${ytdlErr.message}. Attempting fallback direct stream download...")

                val emergencyUrl = resolveDirectUrl(context, originalUrl, isVideo, isAudioOnly)
                if (emergencyUrl.isNullOrEmpty()) {
                    throw DownloadException(true, ytdlErr.message ?: "فشل التحميل")
                }

                // Start the fallback from a clean file so the resumed stream cannot be mixed
                // with partially written yt-dlp output.
                try {
                    if (outputFile.exists()) outputFile.delete()
                } catch (t: Throwable) {
                    Log.w("DownloadRepository", "Failed to reset partial file before fallback", t)
                }

                if (isAudioOnly) {
                    fetchAudioStream(downloadId, emergencyUrl, outputFile, onTelemetry)
                } else {
                    downloadDirectStream(
                        downloadId = downloadId,
                        targetUrl = emergencyUrl,
                        outputFile = outputFile,
                        isVideo = isVideo,
                        isAudioOnly = isAudioOnly,
                        onTelemetry = onTelemetry
                    )
                }
            } finally {
                telemetryChannel.close()
                telemetryCollector.join()
            }
        }
    }

    /** Current on-disk size of an in-flight yt-dlp download (handles .part temp files). */
    private fun currentOutputSize(outputFile: File): Long {
        val directSize = if (outputFile.exists()) outputFile.length() else 0L
        val partSize = try {
            outputFile.parentFile?.listFiles()
                ?.filter { it.name.startsWith(outputFile.name) && it.name.contains(".part") }
                ?.maxOfOrNull { it.length() }
                ?: 0L
        } catch (t: Throwable) {
            0L
        }
        return maxOf(directSize, partSize)
    }

    /** Extracts the download speed (bytes/second) from a raw yt-dlp progress line. */
    private fun parseSpeedFromLine(line: String?): Long {
        if (line.isNullOrBlank()) return -1L
        val matcher = SPEED_PATTERN.matcher(line)
        if (!matcher.find()) return -1L
        val value = matcher.group(1)?.toDoubleOrNull() ?: return -1L
        val multiplier = when (matcher.group(2)?.uppercase()) {
            "K" -> 1024.0
            "M" -> 1024.0 * 1024
            "G" -> 1024.0 * 1024 * 1024
            "T" -> 1024.0 * 1024 * 1024 * 1024
            else -> 1.0
        }
        return (value * multiplier).toLong()
    }

    /** Emits live telemetry, never letting a UI/notification failure break the download. */
    private suspend fun emitTelemetry(
        callback: (suspend (DownloadTelemetry) -> Unit)?,
        telemetry: DownloadTelemetry
    ) {
        try {
            callback?.invoke(telemetry)
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (t: Throwable) {
            Log.w("DownloadRepository", "Telemetry callback failed: ${t.message}")
        }
    }

    /** Classifies failures: transient network errors are worth a background retry. */
    private fun isRetryable(t: Throwable): Boolean = when (t) {
        is DownloadException -> t.retryable
        is java.io.IOException -> true
        else -> false
    }

    private fun updateItem(id: Long, update: (DownloadItem) -> DownloadItem) {
        synchronized(flowLock) {
            val currentList = downloadsFlow.value.toMutableList()
            val index = currentList.indexOfFirst { it.id == id }
            if (index != -1) {
                currentList[index] = update(currentList[index])
                downloadsFlow.value = currentList
            }
        }
    }

    fun renameItem(context: android.content.Context?, id: Long, newTitleInput: String): Boolean {
        val cleanDisplayTitle = newTitleInput.trim()
        if (cleanDisplayTitle.isEmpty()) return false

        val item = downloadsFlow.value.find { it.id == id } ?: return false
        val currentPath = item.localUri ?: return false
        val oldFile = File(currentPath)
        if (!oldFile.exists()) return false

        val parentDir = oldFile.parentFile ?: return false
        val extension = oldFile.extension
        val sanitizedBase = cleanDisplayTitle
            .replace(Regex("[\\\\/:*?\"<>|]"), "")
            .trim()
            .take(80)
            .dropLastWhile { it.isHighSurrogate() } // never keep half of an emoji
            .ifBlank { "Media_${System.currentTimeMillis()}" }

        val targetName = if (extension.isNotEmpty()) "$sanitizedBase.$extension" else sanitizedBase
        var newFile = File(parentDir, targetName)

        if (newFile.absolutePath != oldFile.absolutePath && newFile.exists()) {
            val uniqueBase = "${sanitizedBase}_${System.currentTimeMillis() % 10000}"
            val uniqueName = if (extension.isNotEmpty()) "$uniqueBase.$extension" else uniqueBase
            newFile = File(parentDir, uniqueName)
        }

        val renamedOnDisk = if (newFile.absolutePath == oldFile.absolutePath) {
            true
        } else {
            runCatching { oldFile.renameTo(newFile) }.getOrDefault(false)
        }
        if (!renamedOnDisk) return false

        // Keep companion thumbnail synced with the new file base name if present.
        var updatedThumbUrl = item.thumbnailUrl
        val oldCompanionThumb = File(parentDir, oldFile.nameWithoutExtension + ".thumb.jpg")
        val newCompanionThumb = File(parentDir, newFile.nameWithoutExtension + ".thumb.jpg")
        if (oldCompanionThumb.exists() && oldCompanionThumb.absolutePath != newCompanionThumb.absolutePath) {
            runCatching { oldCompanionThumb.renameTo(newCompanionThumb) }
        }
        if (newCompanionThumb.exists()) {
            updatedThumbUrl = newCompanionThumb.absolutePath
        } else if (item.thumbnailUrl == oldFile.absolutePath) {
            updatedThumbUrl = newFile.absolutePath
        }

        reservedAudioPaths.remove(oldFile.absolutePath)
        DownloadMetadataStore.migrate(
            oldPath = oldFile.absolutePath,
            newPath = newFile.absolutePath,
            newCustomTitle = cleanDisplayTitle,
            context = context
        )

        synchronized(flowLock) {
            val currentList = downloadsFlow.value.toMutableList()
            val index = currentList.indexOfFirst { it.id == id }
            if (index != -1) {
                currentList[index] = currentList[index].copy(
                    title = cleanDisplayTitle,
                    localUri = newFile.absolutePath,
                    thumbnailUrl = updatedThumbUrl
                )
                downloadsFlow.value = currentList
            }
        }

        if (context != null) {
            runCatching {
                android.media.MediaScannerConnection.scanFile(
                    context,
                    arrayOf(oldFile.absolutePath, newFile.absolutePath),
                    null,
                    null
                )
            }
        }
        return true
    }

    fun deleteItem(id: Long) {
        val item = downloadsFlow.value.find { it.id == id }

        // Remove the entry under the lock, then touch the disk outside of it.
        synchronized(flowLock) {
            val currentList = downloadsFlow.value.toMutableList()
            if (currentList.removeAll { it.id == id }) {
                downloadsFlow.value = currentList
            }
        }

        pausedByUser.remove(id)
        PendingDownloadStore.remove(id)
        item?.localUri?.let { path ->
            reservedAudioPaths.remove(path)
            DownloadMetadataStore.remove(path)
            try {
                val file = File(path)
                PartFiles.discard(file)
                if (file.exists()) {
                    file.delete()
                }
                val companionThumb = File(file.parentFile, file.nameWithoutExtension + ".thumb.jpg")
                if (companionThumb.exists()) {
                    companionThumb.delete()
                }
            } catch (e: Exception) {
                Log.e("DownloadRepository", "Failed to delete file on disk", e)
            }
        }
    }

    private fun extractInstagramShortcode(url: String): String? {
        val patterns = listOf(
            Pattern.compile("instagram\\.com/p/([^/?#]+)", Pattern.CASE_INSENSITIVE),
            Pattern.compile("instagram\\.com/reel/([^/?#]+)", Pattern.CASE_INSENSITIVE),
            Pattern.compile("instagram\\.com/reels/([^/?#]+)", Pattern.CASE_INSENSITIVE),
            Pattern.compile("instagram\\.com/tv/([^/?#]+)", Pattern.CASE_INSENSITIVE)
        )
        for (pattern in patterns) {
            val matcher = pattern.matcher(url)
            if (matcher.find()) {
                return matcher.group(1)
            }
        }
        return null
    }

    private fun extractThreadsPostId(url: String): String? {
        val patterns = listOf(
            Pattern.compile("threads\\.(?:net|com)/@[^/]+/post/([^/?#]+)", Pattern.CASE_INSENSITIVE),
            Pattern.compile("threads\\.(?:net|com)/t/([^/?#]+)", Pattern.CASE_INSENSITIVE)
        )
        for (pattern in patterns) {
            val matcher = pattern.matcher(url)
            if (matcher.find()) {
                return matcher.group(1)
            }
        }
        return null
    }

    private fun fetchInstagramPageMedia(pageUrl: String, shortcode: String): com.example.domain.ScrapedMedia? =
        fetchSocialPostPageMedia(pageUrl, shortcode, isThreads = false)

    private fun fetchThreadsPageMedia(pageUrl: String, postCode: String): com.example.domain.ScrapedMedia? =
        fetchSocialPostPageMedia(pageUrl, postCode, isThreads = true)

    /** Reads the canonical post page and resolves its structured, per-item media JSON. */
    private fun fetchSocialPostPageMedia(
        pageUrl: String,
        postCode: String,
        isThreads: Boolean
    ): com.example.domain.ScrapedMedia? {
        val platformTitle = if (isThreads) "ثريدز - $postCode" else "انستجرام - $postCode"
        try {
            val request = Request.Builder()
                .url(pageUrl.trim())
                .header(
                    "User-Agent",
                    "Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/139.0.0.0 Safari/537.36"
                )
                .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
                .header("Sec-Fetch-Mode", "navigate")
                .build()

            com.example.api.NetworkModule.okHttpClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    Log.w("DownloadRepository", "Social post page returned HTTP ${response.code} for $postCode")
                    return null
                }
                val html = response.body?.string() ?: return null
                val resolvedItems = if (isThreads) {
                    SocialMediaPostResolver.resolveThreadsPage(html, postCode)
                } else {
                    SocialMediaPostResolver.resolveInstagramPage(html, postCode)
                } ?: return null

                // Instagram and Threads posts are named after their caption; the platform label
                // remains the fallback for posts without one.
                val captionTitle = InstagramTitle.fromCaption(resolvedItems.first().caption)
                val items = resolvedItems.mapIndexed { index, item ->
                    val itemTitle = when {
                        resolvedItems.size == 1 -> captionTitle ?: platformTitle
                        captionTitle != null -> InstagramTitle.numbered(captionTitle, index + 1)
                        else -> "$platformTitle ${index + 1}"
                    }
                    com.example.domain.ScrapedItem(
                        url = item.url,
                        isVideo = item.isVideo,
                        thumbnailUrl = item.thumbnailUrl,
                        title = itemTitle
                    )
                }
                val first = items.firstOrNull() ?: return null
                return com.example.domain.ScrapedMedia(
                    title = captionTitle ?: platformTitle,
                    mediaUrl = first.url,
                    isVideo = first.isVideo,
                    thumbnailUrl = first.thumbnailUrl,
                    sourceUrl = pageUrl.trim(),
                    items = items,
                    // Screen the same text as before: the substring-based content filter would
                    // reject ordinary captions (for example "السعودية" contains "عود").
                    filterTitle = platformTitle
                )
            }
        } catch (e: Exception) {
            Log.e("DownloadRepository", "${if (isThreads) "Threads" else "Instagram"} page resolver failed for $postCode", e)
        }
        return null
    }

    private suspend fun fetchCobaltUrl(videoUrl: String, isAudioOnly: Boolean = false): String? = withContext(Dispatchers.IO) {
        // Cobalt API is dead/auth-required, returning null
        null
    }

    suspend fun fetchMediaInfo(url: String): com.example.domain.ScrapedMedia = withContext(Dispatchers.IO) {
        val lowerUrl = url.lowercase().trim()

        // 0. Filter out search engines and empty URLs
        if (lowerUrl.isEmpty() || lowerUrl.contains("google.com/search") || lowerUrl.contains("google.com/?") || lowerUrl.contains("bing.com/search") || lowerUrl.contains("duckduckgo.com/?")) {
            throw Exception("الرابط المدخل عبارة عن صفحة بحث وليس فيديو أو ملف وسائط.")
        }

        // 1. Check if the URL is a direct file link (extremely fast, zero overhead)
        val cleanDirect = lowerUrl.substringBefore("?").substringBefore("#")
        if (isDirectImageUrl(url)) {
            val rawName = cleanDirect.substringAfterLast("/")
            val title = if (rawName.length > 3 && !rawName.equals("media", ignoreCase = true)) rawName else "صورة مشتركة"
            return@withContext com.example.domain.ScrapedMedia(
                title = title,
                mediaUrl = url,
                isVideo = false,
                thumbnailUrl = url,
                sourceUrl = url,
                items = listOf(com.example.domain.ScrapedItem(url, false, url, title))
            )
        }
        if (cleanDirect.endsWith(".mp4") || cleanDirect.endsWith(".webm") || cleanDirect.endsWith(".mkv") || cleanDirect.endsWith(".mov") ||
            lowerUrl.contains(".mp4?") || lowerUrl.contains(".webm?")) {
            val title = cleanDirect.substringAfterLast("/")
            return@withContext com.example.domain.ScrapedMedia(
                title = if (title.length > 3) title else "فيديو مشترك",
                mediaUrl = url,
                isVideo = true,
                thumbnailUrl = "",
                sourceUrl = url,
                items = listOf(com.example.domain.ScrapedItem(url, true, "", if (title.length > 3) title else "فيديو مشترك"))
            )
        }

        val isInstagramUrl = lowerUrl.contains("instagram.com")
        val isThreadsUrl = lowerUrl.contains("threads.net") || lowerUrl.contains("threads.com")

        // 2. Resolve public Instagram/Threads posts from the canonical page JSON.
        // Media type is decided per post/carousel item; a video cover is never used as its file.
        if (isInstagramUrl) {
            val shortcode = extractInstagramShortcode(url)
            if (shortcode != null) {
                fetchInstagramPageMedia(url, shortcode)?.let { return@withContext it }
            }
        }
        if (isThreadsUrl) {
            val postCode = extractThreadsPostId(url)
            if (postCode != null) {
                fetchThreadsPageMedia(url, postCode)?.let { return@withContext it }
            }
        }

        val isYouTube = isYouTubeUrl(url)

        // 3. YouTube URLs handling
        if (isYouTube) {
            // A. NewPipe Extractor
            try {
                val streamExtractor = org.schabi.newpipe.extractor.ServiceList.YouTube.getStreamExtractor(url)
                streamExtractor.fetchPage()

                val videoStreams = runCatching { streamExtractor.videoStreams }.getOrNull().orEmpty()
                val videoOnlyStreams = runCatching { streamExtractor.videoOnlyStreams }.getOrNull().orEmpty()
                val audioStreams = runCatching { streamExtractor.audioStreams }.getOrNull().orEmpty()
                val hlsUrl = runCatching { streamExtractor.hlsUrl }.getOrNull().orEmpty()

                val isVideoInfo = classifyNewPipeYouTubeAsVideo(
                    hasMuxedVideo = videoStreams.isNotEmpty(),
                    hasAdaptiveVideo = videoOnlyStreams.isNotEmpty(),
                    hasAudio = audioStreams.isNotEmpty(),
                    hasHls = hlsUrl.isNotBlank()
                )
                if (!isVideoInfo) {
                    throw IllegalStateException("NewPipe returned no playable streams for $url")
                }

                val bestThumb = runCatching {
                    streamExtractor.thumbnails
                        ?.maxByOrNull { it.width.toLong() * it.height.toLong() }
                        ?.url
                        ?: streamExtractor.thumbnails?.firstOrNull()?.url
                }.getOrNull().orEmpty().ifBlank {
                    extractYouTubeVideoId(url)?.let { "https://img.youtube.com/vi/$it/hqdefault.jpg" }.orEmpty()
                }
                val title = runCatching { streamExtractor.name }.getOrNull()?.takeIf { it.isNotBlank() } ?: "بدون عنوان"

                return@withContext com.example.domain.ScrapedMedia(
                    title = title,
                    mediaUrl = url,
                    isVideo = true,
                    thumbnailUrl = bestThumb,
                    sourceUrl = url,
                    items = listOf(com.example.domain.ScrapedItem(url, true, bestThumb, title))
                )
            } catch (e: Exception) {
                Log.e("DownloadRepository", "NewPipe fetchMediaInfo failed for $url: ${e.message}")
            }

            // B. YoutubeDL with tv,mweb player clients
            try {
                try {
                    com.yausername.youtubedl_android.YoutubeDL.getInstance().init(com.example.api.NetworkModule.applicationContext!!)
                } catch (e: Exception) {
                    Log.e("DownloadRepository", "Failed to init YoutubeDL for media info", e)
                }
                val request = YoutubeDLRequest(url)
                request.addOption("--extractor-args", "youtube:player_client=tv,mweb,ios,android,web")
                request.addOption("--no-check-certificates")
                request.addOption("--geo-bypass")
                val info = YoutubeDL.getInstance().getInfo(request)

                val ext = info.ext?.lowercase() ?: ""
                val hasMediaFormats = info.formats?.any { it.vcodec != "none" || it.acodec != "none" } == true
                val isImageOrStoryboard = ext in setOf("jpg", "jpeg", "png", "webp", "gif", "mhtml")
                if (isImageOrStoryboard && !hasMediaFormats && info.url.isNullOrBlank()) {
                    throw IllegalStateException("YoutubeDL returned non-media info ($ext) for $url")
                }

                val thumb = info.thumbnail?.takeIf { it.isNotBlank() }
                    ?: extractYouTubeVideoId(url)?.let { "https://img.youtube.com/vi/$it/hqdefault.jpg" }.orEmpty()

                return@withContext com.example.domain.ScrapedMedia(
                    title = info.title ?: "بدون عنوان",
                    mediaUrl = url,
                    isVideo = true,
                    thumbnailUrl = thumb,
                    sourceUrl = url,
                    items = listOf(com.example.domain.ScrapedItem(url, true, thumb, info.title ?: ""))
                )
            } catch (e: Exception) {
                Log.e("DownloadRepository", "YoutubeDL fetchMediaInfo failed for url: $url: ${e.message}")
            }

            // C. YouTube oEmbed Fallback (Guaranteed Title & Thumbnail)
            val oembedMedia = fetchYouTubeOEmbed(url)
            if (oembedMedia != null) {
                Log.d("DownloadRepository", "Retrieved YouTube media info via oEmbed fallback")
                return@withContext oembedMedia
            }
        }

        // 4. Try fast HTML scraper ONLY when a direct video URL (og:video) is present.
        // Never short-circuit on og:image alone: video sites (Facebook, TikTok, X, etc.) expose
        // og:image cover thumbnails in unauthenticated HTML, which previously bypassed YoutubeDL.
        if (!isYouTube && !isInstagramUrl && !isThreadsUrl) {
            val fastMedia = fetchMediaInfoFast(url)
            if (fastMedia != null) {
                Log.d("DownloadRepository", "Fast media scraper succeeded for $url")
                return@withContext fastMedia
            }
        }

        // 5. Fallback to youtube-dl for other platforms
        try {
            try {
                com.yausername.youtubedl_android.YoutubeDL.getInstance().init(com.example.api.NetworkModule.applicationContext!!)
            } catch (e: Exception) {
                Log.e("DownloadRepository", "Failed to init YoutubeDL for media info", e)
            }
            val request = YoutubeDLRequest(url)
            request.addOption("--no-check-certificates")
            val info = YoutubeDL.getInstance().getInfo(request)

            val ext = info.ext?.lowercase()?.trim() ?: ""
            val hasMediaFormats = info.formats?.any {
                (it.vcodec != null && it.vcodec != "none") || (it.acodec != null && it.acodec != "none")
            } == true
            val isVideoInfo = if (isYouTube) {
                true
            } else {
                classifyYoutubeDlNonYouTubeAsVideo(
                    ext = ext,
                    directUrl = info.url,
                    hasMediaFormats = hasMediaFormats
                )
            }

            // For Instagram yt-dlp's title is only "Video by <user>"; the caption is `description`.
            val extractorTitle = info.title ?: "بدون عنوان"
            val captionTitle = if (isInstagramUrl || isThreadsUrl) InstagramTitle.fromCaption(info.description) else null
            val resolvedMediaUrl = if (!isVideoInfo) {
                info.url?.takeIf { isDirectFileUrl(it) } ?: url
            } else {
                url
            }
            val resolvedThumb = info.thumbnail?.takeIf { it.isNotBlank() }
                ?: if (!isVideoInfo && isDirectFileUrl(resolvedMediaUrl)) resolvedMediaUrl else ""

            return@withContext com.example.domain.ScrapedMedia(
                title = captionTitle ?: extractorTitle,
                mediaUrl = resolvedMediaUrl,
                isVideo = isVideoInfo,
                thumbnailUrl = resolvedThumb,
                sourceUrl = url,
                items = listOf(com.example.domain.ScrapedItem(resolvedMediaUrl, isVideoInfo, resolvedThumb, captionTitle ?: info.title ?: "")),
                filterTitle = extractorTitle
            )
        } catch (e: Exception) {
            Log.e("DownloadRepository", "Failed to fetch media info for url: $url", e)

            // If both the structured page resolver and the existing extractor fail,
            // do not guess from a URL shape or save a cover image under a video extension.
            if (isInstagramUrl) {
                throw Exception("تعذر استخراج ملف الوسائط الأصلي من Instagram. تأكد أن المنشور عام ثم أعد المحاولة.")
            }
            if (isThreadsUrl) {
                throw Exception("تعذر استخراج ملف الوسائط الأصلي من Threads. تأكد أن المنشور عام ثم أعد المحاولة.")
            }

            // Only fall back to an HTML og:image for non-video webpages after yt-dlp fails.
            if (!isYouTube && !isLikelyVideoPageUrl(url)) {
                fetchImageFallbackFromHtml(url)?.let { return@withContext it }
            }

            val msg = e.message ?: ""
            if (msg.contains("Unsupported URL") || msg.contains("generic information extractor")) {
                throw Exception("الرابط غير مدعوم أو لا يحتوي على وسائط قابلة للتنزيل.")
            }
            throw Exception("عذراً، فشل جلب معلومات الوسائط: ${e.localizedMessage ?: e.message}")
        }
    }

    /**
     * NewPipe separates muxed [videoStreams] from adaptive [videoOnlyStreams], [audioStreams], and [hlsUrl].
     * Any playable stream means the link is a real YouTube media stream, never a cover image.
     */
    internal fun classifyNewPipeYouTubeAsVideo(
        hasMuxedVideo: Boolean,
        hasAdaptiveVideo: Boolean,
        hasAudio: Boolean,
        hasHls: Boolean
    ): Boolean = hasMuxedVideo || hasAdaptiveVideo || hasAudio || hasHls

    internal fun classifyYoutubeDlNonYouTubeAsVideo(
        ext: String?,
        directUrl: String?,
        hasMediaFormats: Boolean = false
    ): Boolean {
        val cleanExt = ext?.lowercase()?.trim().orEmpty()
        if (cleanExt in setOf("jpg", "jpeg", "png", "webp", "gif", "bmp", "avif")) {
            return false
        }
        if (!hasMediaFormats && !directUrl.isNullOrBlank() && isDirectImageUrl(directUrl)) {
            return false
        }
        return true
    }

    private fun isLikelyVideoPageUrl(url: String): Boolean {
        val lower = url.lowercase()
        return lower.contains("/reel") ||
            lower.contains("/watch") ||
            lower.contains("/video") ||
            lower.contains("fb.watch") ||
            lower.contains("tiktok.com") ||
            lower.contains("vimeo.com") ||
            lower.contains("dailymotion.com") ||
            lower.contains("twitch.tv")
    }

    internal fun isDirectFastVideoUrl(videoUrl: String): Boolean {
        val trimmed = videoUrl.trim()
        if (!trimmed.startsWith("http://", ignoreCase = true) && !trimmed.startsWith("https://", ignoreCase = true)) {
            return false
        }
        val path = trimmed.lowercase().substringBefore("?").substringBefore("#")
        if (path.endsWith(".html") || path.endsWith(".htm") || path.endsWith(".php") ||
            path.contains("/embed/") || path.contains("/player/")
        ) {
            return false
        }
        return true
    }

    private fun findMetaTag(html: String, attributeValue: String): String? {
        val patterns = listOf(
            Pattern.compile("<meta\\s+[^>]*property=[\"']$attributeValue[\"']\\s+[^>]*content=[\"']([^\"']+)[\"']", Pattern.CASE_INSENSITIVE),
            Pattern.compile("<meta\\s+[^>]*content=[\"']([^\"']+)[\"']\\s+[^>]*property=[\"']$attributeValue[\"']", Pattern.CASE_INSENSITIVE),
            Pattern.compile("<meta\\s+[^>]*name=[\"']$attributeValue[\"']\\s+[^>]*content=[\"']([^\"']+)[\"']", Pattern.CASE_INSENSITIVE),
            Pattern.compile("<meta\\s+[^>]*content=[\"']([^\"']+)[\"']\\s+[^>]*name=[\"']$attributeValue[\"']", Pattern.CASE_INSENSITIVE)
        )
        for (pattern in patterns) {
            val m = pattern.matcher(html)
            if (m.find()) {
                return m.group(1)
            }
        }
        return null
    }

    private fun decodeHtmlEntities(input: String): String {
        return input
            .replace("&amp;", "&")
            .replace("&quot;", "\"")
            .replace("&apos;", "'")
            .replace("&#39;", "'")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
    }

    private fun extractHtmlTitle(html: String): String {
        var title = findMetaTag(html, "og:title") ?: findMetaTag(html, "twitter:title")
        if (title.isNullOrEmpty()) {
            val m = Pattern.compile("<title>([^<]+)</title>", Pattern.CASE_INSENSITIVE).matcher(html)
            if (m.find()) {
                title = m.group(1)
            }
        }
        return title?.let { decodeHtmlEntities(it) } ?: "وسائط مشتركة"
    }

    private fun fetchMediaInfoFast(url: String): com.example.domain.ScrapedMedia? {
        try {
            val client = com.example.api.NetworkModule.okHttpClient
            val request = Request.Builder()
                .url(url)
                .header("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/115.0.0.0 Safari/537.36")
                .build()

            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return null
                val html = response.body?.string() ?: return null

                val rawVideoUrl = findMetaTag(html, "og:video:secure_url")
                    ?: findMetaTag(html, "og:video:url")
                    ?: findMetaTag(html, "og:video")
                val videoUrl = rawVideoUrl?.let { decodeHtmlEntities(it) }?.takeIf { isDirectFastVideoUrl(it) }
                    ?: return null

                val title = extractHtmlTitle(html)
                val imageUrl = (findMetaTag(html, "og:image") ?: findMetaTag(html, "twitter:image") ?: findMetaTag(html, "og:image:secure_url"))
                    ?.let { decodeHtmlEntities(it) } ?: ""

                return com.example.domain.ScrapedMedia(
                    title = title,
                    mediaUrl = videoUrl,
                    isVideo = true,
                    thumbnailUrl = imageUrl,
                    sourceUrl = url,
                    items = listOf(com.example.domain.ScrapedItem(
                        url = videoUrl,
                        isVideo = true,
                        thumbnailUrl = imageUrl,
                        title = title
                    ))
                )
            }
        } catch (e: Exception) {
            Log.e("DownloadRepository", "Fast HTML scraper failed for $url", e)
        }
        return null
    }

    private fun fetchImageFallbackFromHtml(url: String): com.example.domain.ScrapedMedia? {
        try {
            val client = com.example.api.NetworkModule.okHttpClient
            val request = Request.Builder()
                .url(url)
                .header("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/115.0.0.0 Safari/537.36")
                .build()

            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return null
                val html = response.body?.string() ?: return null

                val ogType = findMetaTag(html, "og:type")?.lowercase().orEmpty()
                if (ogType.startsWith("video")) return null

                val rawImageUrl = (
                    findMetaTag(html, "og:image:secure_url")
                        ?: findMetaTag(html, "og:image")
                        ?: findMetaTag(html, "twitter:image:src")
                        ?: findMetaTag(html, "twitter:image")
                    )
                    ?.let { decodeHtmlEntities(it).trim() }
                    ?.takeIf { it.isNotBlank() }
                    ?: return null
                val imageUrl = runCatching {
                    val resolved = java.net.URI(url).resolve(rawImageUrl).toString()
                    if (resolved.startsWith("http", ignoreCase = true)) resolved else null
                }.getOrNull() ?: return null

                val title = extractHtmlTitle(html)
                return com.example.domain.ScrapedMedia(
                    title = title,
                    mediaUrl = imageUrl,
                    isVideo = false,
                    thumbnailUrl = imageUrl,
                    sourceUrl = url,
                    items = listOf(com.example.domain.ScrapedItem(
                        url = imageUrl,
                        isVideo = false,
                        thumbnailUrl = imageUrl,
                        title = title
                    ))
                )
            }
        } catch (e: Exception) {
            Log.e("DownloadRepository", "HTML image fallback failed for $url", e)
        }
        return null
    }
}
