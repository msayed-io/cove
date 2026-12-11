package com.example.data

import java.io.File
import java.io.IOException

/**
 * Working files of a download that is not finished yet.
 *
 * A download is written next to its final name as a hidden `.cove-part-<name>` file and only
 * takes the final name, in one atomic rename, once every byte has arrived. So an unfinished,
 * cancelled or failed download can never show up as a finished file, and a paused one keeps
 * its bytes for the resume.
 *
 * Pure Kotlin (no Android types) so it can be unit tested.
 */
internal object PartFiles {
    const val PREFIX = ".cove-part-"
    private const val RESUME_SUFFIX = ".resume"

    /** What the server told us about the file, to refuse resuming into a different file. */
    class ResumeInfo(val totalBytes: Long, val validator: String?)

    /** The hidden file the bytes are written to. */
    fun workFile(target: File): File = File(target.parentFile, PREFIX + target.name)

    fun isWorkFile(name: String): Boolean = name.startsWith(PREFIX)

    /** Partial files yt-dlp (older app versions) left next to a final name. */
    fun isForeignPartial(name: String): Boolean = name.endsWith(".part") || name.endsWith(".ytdl")

    /**
     * The work file of [target] and everything yt-dlp may place beside it (`.part`, `.ytdl`,
     * `.f137.mp4`...). The name must continue with a dot, so `x` never matches `x (1)`.
     */
    fun siblings(target: File): List<File> {
        val prefix = PREFIX + target.nameWithoutExtension
        return target.parentFile?.listFiles()?.filter {
            it.name.length > prefix.length && it.name.startsWith(prefix) && it.name[prefix.length] == '.'
        }.orEmpty()
    }

    /** Bytes already downloaded for [target]. */
    fun bytes(target: File): Long =
        siblings(target).filter { !it.name.endsWith(RESUME_SUFFIX) }.maxOfOrNull { it.length() } ?: 0L

    /** Removes [work] and its resume information (a partial that can no longer be continued). */
    fun deleteWork(work: File) {
        work.delete()
        resumeFile(work).delete()
    }

    /** Removes every working file of [target]. */
    fun discard(target: File) {
        siblings(target).forEach { it.delete() }
    }

    /** True when [work] belongs to one of the final files in [targets]. */
    fun belongsToAny(work: File, targets: Collection<File>): Boolean =
        targets.any { target -> target.parentFile == work.parentFile && work in siblings(target) }

    /** Gives the finished work file its final name. The old file of that name is replaced. */
    fun promote(work: File, target: File) {
        if (!work.isFile || work.length() == 0L) throw IOException("downloaded file is missing")
        if (target.exists() && !target.delete()) throw IOException("cannot replace ${target.name}")
        if (!work.renameTo(target)) throw IOException("cannot rename ${work.name}")
        siblings(target).forEach { it.delete() }
    }

    private fun resumeFile(work: File): File =
        File(work.parentFile, work.nameWithoutExtension + RESUME_SUFFIX)

    /** Remembers what [work] is a part of. Stored beside it, so [discard] removes it too. */
    fun saveResumeInfo(work: File, info: ResumeInfo) {
        resumeFile(work).writeText("${info.totalBytes}\n${info.validator.orEmpty()}")
    }

    fun readResumeInfo(work: File): ResumeInfo? = try {
        val lines = resumeFile(work).readText().lines()
        ResumeInfo(lines[0].trim().toLong(), lines.getOrNull(1)?.trim()?.ifEmpty { null })
    } catch (_: Exception) {
        null
    }
}
