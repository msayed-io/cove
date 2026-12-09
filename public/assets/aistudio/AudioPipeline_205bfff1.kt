package com.example.data

import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.io.Closeable
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream

/**
 * Rules shared by every audio-only download, whatever its source: the file name, the working
 * files, the FFmpeg commands and the ranged download YouTube needs.
 *
 * Pure Kotlin (no Android types) so it can be unit tested.
 */
internal object AudioPipeline {

    const val EXTENSION = "m4a"

    /** Hidden prefix of the working files kept beside the final audio until it is ready. */
    const val STAGING_PREFIX = ".cove-audio-"

    /** YouTube throttles bigger requests; yt-dlp uses this same chunk size. */
    const val CHUNK_BYTES = 10L shl 20

    private const val MAX_NAME_BYTES = 180
    private const val FALLBACK_NAME = "مقطع صوتي"

    private val breaks = Regex("""[\p{Cc}\p{Z}]+""")
    private val separators = Regex("""[\\/:|]""")
    private val forbidden = Regex("""[*?"<>]""")

    // ---------------------------------------------------------------- names

    /** The real title as a file name: no prefix, no extension. */
    fun fileName(title: String): String {
        val safe = title.replace(breaks, " ")
            .replace(separators, "-")
            .replace(forbidden, "")
            .replace(breaks, " ")
            .trimStart('.', ' ') // a leading dot would hide the file
            .trim()
        return InstagramTitle.fit(safe, MAX_NAME_BYTES).ifEmpty { FALLBACK_NAME }
    }

    /** `<title>.m4a`, or `<title> (2).m4a` and so on when that name is already taken. */
    fun reserveFile(folder: File, title: String, claim: (File) -> Boolean): File {
        val name = fileName(title)
        var number = 1
        while (true) {
            val suffix = if (number == 1) "" else " ($number)"
            val candidate = File(folder, "$name$suffix.$EXTENSION")
            if (!candidate.exists() && claim(candidate)) return candidate
            number++
        }
    }

    // ---------------------------------------------------------------- working files

    private fun stagingStart(downloadId: Long) = "$STAGING_PREFIX$downloadId-"

    private fun queryValue(url: String, key: String): String? =
        url.substringAfter('?', "")
            .split('&')
            .firstOrNull { it.startsWith("$key=") }
            ?.substringAfter('=')

    /**
     * Working file for one stream of one download. The stream identity is part of the name, so a
     * retry resumes only the very same stream and never glues two formats together.
     */
    fun stagingFile(folder: File, downloadId: Long, streamUrl: String): File {
        val itag = queryValue(streamUrl, "itag")
        val length = queryValue(streamUrl, "clen")
        val identity = if (itag != null && length != null) "$itag-$length" else streamUrl.substringBefore('?')
        return File(folder, stagingStart(downloadId) + Integer.toHexString(identity.hashCode()))
    }

    /**
     * The finished file yt-dlp (or its fallback) left behind for [staging]. yt-dlp gives a file its
     * real extension only when it is complete, so that one wins over a leftover without extension.
     */
    fun downloadedSource(staging: File): File? {
        val candidates = staging.parentFile?.listFiles()
            ?.filter { it.isFile && it.length() > 0L }
            ?.filter { it.name == staging.name || it.name.startsWith(staging.name + ".") }
            ?.filterNot { it.name.endsWith(".part") || it.name.endsWith(".ytdl") || ".temp" in it.name }
            .orEmpty()
        return candidates.filter { it.name != staging.name }.maxByOrNull { it.length() }
            ?: candidates.firstOrNull()
    }

    fun temporaryOutput(folder: File, downloadId: Long): File =
        File(folder, stagingStart(downloadId) + "out.$EXTENSION")

    fun deleteStaging(folder: File, downloadId: Long) {
        folder.listFiles()
            ?.filter { it.name.startsWith(stagingStart(downloadId)) }
            ?.forEach { it.delete() }
    }

    // ---------------------------------------------------------------- FFmpeg

    data class Attempt(val withCover: Boolean, val copyAudio: Boolean)

    /**
     * Copying keeps the audio bits untouched and takes seconds, but only works for AAC; other
     * codecs need the encoding pass. The cover is dropped only if the file cannot be built with it.
     */
    fun attempts(hasCover: Boolean): List<Attempt> =
        (if (hasCover) listOf(true, false) else listOf(false))
            .flatMap { withCover -> listOf(Attempt(withCover, true), Attempt(withCover, false)) }

    fun ffmpegArguments(source: File, cover: File?, title: String, output: File, copyAudio: Boolean): List<String> {
        val arguments = mutableListOf("-hide_banner", "-loglevel", "error", "-y", "-i", source.absolutePath)
        if (cover != null) arguments += listOf("-i", cover.absolutePath)
        arguments += listOf("-map", "0:a:0")
        if (cover != null) arguments += listOf("-map", "1:v:0", "-c:v", "copy", "-disposition:v:0", "attached_pic")
        arguments += if (copyAudio) listOf("-c:a", "copy") else listOf("-c:a", "aac", "-b:a", "192k")
        arguments += listOf("-map_metadata", "0", "-metadata", "title=$title", "-f", "ipod", output.absolutePath)
        return arguments
    }

    /** FFmpeg's wording when the source has no audio track at all. */
    fun hasNoAudio(ffmpegError: String): Boolean = "matches no streams" in ffmpegError && "0:a:0" in ffmpegError

    /** True for MP4-family containers, which Android players open under an .m4a name. */
    fun isMp4(file: File): Boolean = runCatching {
        file.inputStream().use { input ->
            val head = ByteArray(8)
            input.read(head) == 8 && String(head, 4, 4, Charsets.US_ASCII) == "ftyp"
        }
    }.getOrDefault(false)

    // ---------------------------------------------------------------- ranged download

    fun needsRangedDownload(url: String): Boolean {
        val host = url.substringAfter("://").substringBefore('/').substringBefore('?').lowercase()
        return host == "googlevideo.com" || host.endsWith(".googlevideo.com")
    }

    class RangeReply(
        val code: Int,
        val contentRange: String?,
        val body: InputStream,
        private val onClose: Closeable
    ) : Closeable {
        override fun close() = onClose.close()
    }

    /** The server answered a ranged request with an error status. */
    class RangeRejected(val code: Int) : IOException("HTTP $code")

    /**
     * Downloads [target] as consecutive ranged requests, continuing from its current size.
     * [fetch] performs one request carrying the given `Range` header.
     */
    suspend fun downloadInRanges(
        target: File,
        fetch: (range: String) -> RangeReply,
        chunkBytes: Long = CHUNK_BYTES,
        onProgress: suspend (downloaded: Long, total: Long) -> Unit
    ) {
        var downloaded = if (target.exists()) target.length() else 0L
        var total = -1L
        val buffer = ByteArray(256 * 1024)

        while (total < 0L || downloaded < total) {
            currentCoroutineContext().ensureActive()
            val start = downloaded
            var finished = false

            fetch("bytes=$start-${start + chunkBytes - 1}").use { reply ->
                val announced = reply.contentRange?.substringAfterLast('/')?.toLongOrNull() ?: -1L
                // 416 with a matching size: an earlier attempt already fetched everything.
                if (reply.code == 416 && start > 0L && announced == start) {
                    total = start
                    return@use
                }
                if (reply.code != 200 && reply.code != 206) throw RangeRejected(reply.code)
                if (reply.code == 206 && reply.contentRange?.startsWith("bytes $start-") != true) {
                    throw RangeRejected(reply.code)
                }

                // 200 means the server ignored the range and is sending the whole file.
                val whole = reply.code == 200
                if (whole) downloaded = 0L
                if (!whole) total = announced

                FileOutputStream(target, !whole).use { output ->
                    while (true) {
                        val count = reply.body.read(buffer)
                        if (count < 0) break
                        output.write(buffer, 0, count)
                        downloaded += count
                        onProgress(downloaded, total)
                    }
                }
                // Without an announced size, a short chunk is the last one.
                finished = whole || (total < 0L && downloaded - start < chunkBytes)
            }

            if (finished) break
            if (downloaded == start && downloaded != total) throw IOException("empty reply from server")
        }
    }
}
