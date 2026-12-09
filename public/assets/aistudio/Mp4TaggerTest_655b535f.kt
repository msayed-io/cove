package com.example.data

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.io.File

class Mp4TaggerTest {
    @get:Rule val temp = TemporaryFolder()

    private fun int(v: Int) = byteArrayOf((v ushr 24).toByte(), (v ushr 16).toByte(), (v ushr 8).toByte(), v.toByte())
    private fun box(type: String, vararg parts: ByteArray): ByteArray {
        val payload = ByteArrayOutputStream().also { o -> parts.forEach { o.write(it) } }.toByteArray()
        return int(payload.size + 8) + type.toByteArray(Charsets.ISO_8859_1) + payload
    }
    private val audio = ByteArray(1000) { (it * 7).toByte() }

    /** ftyp + moov(trak..stco) + mdat, or moov after mdat. [existing] goes into udta as raw bytes. */
    private fun mp4(moovFirst: Boolean, existing: ByteArray = ByteArray(0)): File {
        val ftyp = box("ftyp", "M4A ".toByteArray(), int(0), "M4A mp42isom".toByteArray())
        val mdat = box("mdat", audio)
        fun moov(offset: Int): ByteArray {
            val stco = box("stco", int(0), int(1), int(offset))
            val trak = box("trak", box("mdia", box("minf", box("stbl", stco))))
            return box("moov", box("mvhd", ByteArray(100)), trak, existing)
        }
        val size = moov(0).size
        val bytes = if (moovFirst) ftyp + moov(ftyp.size + size + 8) + mdat else ftyp + mdat + moov(ftyp.size + 8)
        return temp.newFile().apply { writeBytes(bytes) }
    }

    private fun indexOf(data: ByteArray, needle: ByteArray): Int =
        (0..data.size - needle.size).firstOrNull { i -> needle.indices.all { data[i + it] == needle[it] } } ?: -1

    private fun chunkOffset(data: ByteArray): Int {
        val at = indexOf(data, "stco".toByteArray()) + 12
        return ((data[at].toInt() and 255) shl 24) or ((data[at + 1].toInt() and 255) shl 16) or
            ((data[at + 2].toInt() and 255) shl 8) or (data[at + 3].toInt() and 255)
    }

    @Test
    fun tagsAreWrittenAndAudioStaysReachable() {
        val source = mp4(moovFirst = true)
        val target = File(temp.root, "out.m4a")
        val cover = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 1, 2, 3)

        Mp4Tagger.write(source, target, Mp4Tagger.Tags("سورة الكهف", "الشيخ", cover))

        val data = target.readBytes()
        assertTrue(indexOf(data, "سورة الكهف".toByteArray()) > 0)
        assertTrue(indexOf(data, "الشيخ".toByteArray()) > 0)
        assertTrue(indexOf(data, "covr".toByteArray()) > 0 && indexOf(data, cover) > 0)
        assertArrayEquals(audio, data.copyOfRange(chunkOffset(data), chunkOffset(data) + audio.size))
    }

    @Test
    fun movieAtomAfterTheAudioNeedsNoOffsetChange() {
        val source = mp4(moovFirst = false)
        val target = File(temp.root, "out.m4a")
        val before = chunkOffset(source.readBytes())

        Mp4Tagger.write(source, target, Mp4Tagger.Tags("t", "a", null))

        val data = target.readBytes()
        assertEquals(before, chunkOffset(data))
        assertArrayEquals(audio, data.copyOfRange(before, before + audio.size))
    }

    @Test
    fun oldTagsAreKeptUnlessReplacedAndBlankValuesChangeNothing() {
        val entry = { type: String, text: String -> box(type, box("data", int(1), int(0), text.toByteArray())) }
        val meta = box("meta", int(0), box("hdlr", int(0), int(0), "mdir".toByteArray(), ByteArray(13)),
            box("ilst", entry("©nam", "old title"), entry("©cmt", "keep me")))
        val source = mp4(moovFirst = true, existing = box("udta", meta))
        val target = File(temp.root, "out.m4a")

        Mp4Tagger.write(source, target, Mp4Tagger.Tags("new title", " ", null))

        val data = target.readBytes()
        assertTrue(indexOf(data, "new title".toByteArray()) > 0)
        assertEquals(-1, indexOf(data, "old title".toByteArray()))
        assertTrue(indexOf(data, "keep me".toByteArray()) > 0)
        assertEquals(-1, indexOf(data, "aART".toByteArray()))
    }

    @Test
    fun filesThatAreNotMp4AreRejectedAndNothingIsLeftBehind() {
        val junk = temp.newFile().apply { writeBytes(ByteArray(300) { it.toByte() }) }
        val target = File(temp.root, "out.m4a")
        try {
            Mp4Tagger.write(junk, target, Mp4Tagger.Tags("t", "a", null))
            fail("expected UnsupportedFile")
        } catch (expected: Mp4Tagger.UnsupportedFile) {
        }
        assertFalse(target.exists())
    }
}
