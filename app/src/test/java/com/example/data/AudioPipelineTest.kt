package com.example.data

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream
import java.io.Closeable
import java.io.File

class AudioPipelineTest {

    @get:Rule
    val temp = TemporaryFolder()

    private val stream = "https://rr1---sn-a.googlevideo.com/videoplayback?itag=140&clen=100&sig=one"

    @Test
    fun fileNameKeepsTheRealTitle() {
        assertEquals("سورة الكهف - الشيخ فلان", AudioPipeline.fileName("سورة الكهف | الشيخ فلان"))
        assertEquals("Part 1- 2-255 why", AudioPipeline.fileName("Part 1: 2:255 \"why?\""))
        assertEquals("سطر أول سطر ثان", AudioPipeline.fileName("سطر أول\nسطر ثان"))
        assertEquals("hidden", AudioPipeline.fileName("..hidden"))
        assertEquals("مقطع صوتي", AudioPipeline.fileName(" ?* "))
    }

    @Test
    fun longFileNameStaysWithinTheFileSystemLimit() {
        val name = AudioPipeline.fileName("تلاوة خاشعة ".repeat(60))
        assertTrue("$name.m4a".toByteArray().size <= 255)
        assertTrue(name.startsWith("تلاوة خاشعة"))
    }

    @Test
    fun takenNamesAreNumbered() {
        val folder = temp.newFolder()
        File(folder, "درس.m4a").writeText("x")
        val claimed = mutableSetOf<String>()
        val claim = { file: File -> claimed.add(file.name) }

        assertEquals("درس (2).m4a", AudioPipeline.reserveFile(folder, "درس", claim).name)
        assertEquals("درس (3).m4a", AudioPipeline.reserveFile(folder, "درس", claim).name)
    }

    @Test
    fun workingFileFollowsTheStreamNotItsExpiringSignature() {
        val folder = temp.newFolder()
        val first = AudioPipeline.stagingFile(folder, 1, stream)

        assertTrue(first.name.startsWith(AudioPipeline.STAGING_PREFIX))
        assertEquals(first, AudioPipeline.stagingFile(folder, 1, stream.replace("sig=one", "sig=two")))
        assertNotEquals(first, AudioPipeline.stagingFile(folder, 1, stream.replace("itag=140", "itag=251")))
    }

    @Test
    fun cleanupTouchesOnlyItsOwnDownload() {
        val folder = temp.newFolder()
        val mine = AudioPipeline.stagingFile(folder, 1, stream).apply { writeText("x") }
        val other = AudioPipeline.stagingFile(folder, 11, stream).apply { writeText("x") }
        val finished = File(folder, "درس.m4a").apply { writeText("x") }

        AudioPipeline.deleteStaging(folder, 1)

        assertFalse(mine.exists())
        assertTrue(other.exists())
        assertTrue(finished.exists())
    }

    @Test
    fun partialFilesAreNotMistakenForTheDownload() {
        val folder = temp.newFolder()
        val staging = AudioPipeline.stagingFile(folder, 1, "https://example.com/page")
        File(folder, staging.name + ".webm.part").writeText("partial and large")
        File(folder, staging.name + ".webm.ytdl").writeText("state")
        val done = File(folder, staging.name + ".webm").apply { writeText("done") }

        assertEquals(done, AudioPipeline.downloadedSource(staging))
    }

    @Test
    fun aCompleteYtdlpFileWinsOverABiggerLeftover() {
        val folder = temp.newFolder()
        val staging = AudioPipeline.stagingFile(folder, 1, "https://example.com/page")
        staging.writeText("half of an older attempt, longer than the finished file")
        val done = File(folder, staging.name + ".m4a").apply { writeText("done") }

        assertEquals(done, AudioPipeline.downloadedSource(staging))
        done.delete()
        assertEquals(staging, AudioPipeline.downloadedSource(staging))
    }

    @Test
    fun ffmpegOnlyBuildsTheContainer() {
        val copy = AudioPipeline.ffmpegArguments(File("in"), "العنوان", File("out.m4a"), true)

        assertEquals("copy", copy[copy.indexOf("-c:a") + 1])
        assertEquals("ipod", copy[copy.indexOf("-f") + 1])
        assertTrue("title=العنوان" in copy)
        // The cover is Mp4Tagger's job: FFmpeg never receives a second input.
        assertFalse("attached_pic" in copy)
        assertEquals(1, copy.count { it == "-i" })
        val encode = AudioPipeline.ffmpegArguments(File("in"), "t", File("o"), false)
        assertEquals("aac", encode[encode.indexOf("-c:a") + 1])
    }

    @Test
    fun workingFilesOfADownloadAreAllCleanedTogether() {
        val folder = temp.newFolder()
        val files = listOf(
            AudioPipeline.temporaryOutput(folder, 7),
            AudioPipeline.taggedOutput(folder, 7),
            AudioPipeline.stagingFile(folder, 7, stream)
        ).onEach { it.writeText("x") }
        val other = File(folder, "kept.m4a").apply { writeText("x") }

        AudioPipeline.deleteStaging(folder, 7)

        assertTrue(files.none { it.exists() })
        assertTrue(other.exists())
        assertTrue(files.all { it.name.startsWith(AudioPipeline.STAGING_PREFIX) })
    }

    @Test
    fun onlyYoutubeMediaServersAreReadInRanges() {
        assertTrue(AudioPipeline.needsRangedDownload(stream))
        assertFalse(AudioPipeline.needsRangedDownload("https://evilgooglevideo.com/a"))
        assertFalse(AudioPipeline.needsRangedDownload("https://scontent.cdninstagram.com/v.mp4"))
    }

    private val data = ByteArray(2_500) { (it % 251).toByte() }

    private fun reply(code: Int, contentRange: String?, body: ByteArray) =
        AudioPipeline.RangeReply(code, contentRange, ByteArrayInputStream(body), Closeable { })

    private fun serve(range: String): AudioPipeline.RangeReply {
        val from = range.removePrefix("bytes=").substringBefore('-').toInt()
        val to = minOf(range.substringAfter('-').toInt(), data.size - 1)
        return if (from >= data.size) reply(416, "bytes */${data.size}", ByteArray(0))
        else reply(206, "bytes $from-$to/${data.size}", data.copyOfRange(from, to + 1))
    }

    private fun download(target: File, fetch: (String) -> AudioPipeline.RangeReply): List<String> {
        val ranges = mutableListOf<String>()
        runBlocking {
            AudioPipeline.downloadInRanges(target, { ranges += it; fetch(it) }, chunkBytes = 1_000) { _, _ -> }
        }
        return ranges
    }

    @Test
    fun downloadsChunkByChunk() {
        val target = File(temp.newFolder(), "a")

        val ranges = download(target, ::serve)

        assertEquals(listOf("bytes=0-999", "bytes=1000-1999", "bytes=2000-2999"), ranges)
        assertArrayEquals(data, target.readBytes())
    }

    @Test
    fun resumesFromWhatIsAlreadyOnDisk() {
        val target = File(temp.newFolder(), "a").apply { writeBytes(data.copyOfRange(0, 1_500)) }

        assertEquals(listOf("bytes=1500-2499"), download(target, ::serve))
        assertArrayEquals(data, target.readBytes())
    }

    @Test
    fun aCompleteFileIsNotDownloadedAgain() {
        val target = File(temp.newFolder(), "a").apply { writeBytes(data) }

        assertEquals(1, download(target, ::serve).size)
        assertArrayEquals(data, target.readBytes())
    }

    @Test
    fun aServerIgnoringRangesDoesNotDuplicateBytes() {
        val target = File(temp.newFolder(), "a").apply { writeBytes(data.copyOfRange(0, 700)) }

        download(target) { reply(200, null, data) }

        assertArrayEquals(data, target.readBytes())
    }

    @Test
    fun anErrorStatusIsReported() {
        val target = File(temp.newFolder(), "a")

        val error = assertThrows(AudioPipeline.RangeRejected::class.java) {
            download(target) { reply(403, null, ByteArray(0)) }
        }
        assertEquals(403, error.code)
    }
}
