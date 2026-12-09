package com.example.data

import java.io.BufferedOutputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.OutputStream
import java.io.RandomAccessFile

/**
 * Writes the title, artist and cover art into an MP4/M4A file, in the iTunes `ilst` atom every
 * Android and desktop player reads.
 *
 * This is deliberately independent of FFmpeg: the audio bytes are copied untouched and only the
 * `moov` atom is rebuilt, so the cover and the names end up inside the file even if the bundled
 * FFmpeg cannot run on a device.
 *
 * Pure Kotlin (no Android types) so it can be unit tested.
 */
internal object Mp4Tagger {

    class Tags(val title: String?, val artist: String?, val cover: ByteArray?)

    /** The input is not an MP4 this writer can rewrite safely; the input file is never modified. */
    class UnsupportedFile(message: String) : IOException(message)

    private const val MAX_MOOV_BYTES = 64 shl 20
    private const val MAX_MOOF_BYTES = 16 shl 20
    private const val U32 = 0xFFFFFFFFL

    private const val TITLE = "©nam"
    private const val ARTIST = "©ART"
    private const val ALBUM_ARTIST = "aART"
    private const val COVER = "covr"

    private val containers = setOf("moov", "trak", "mdia", "minf", "stbl")

    private class Box(val type: String, val start: Long, val size: Long, val header: Int)
    private class Child(val type: String, val start: Int, val end: Int, val header: Int)

    /**
     * Copies [source] to [target] with [tags] added. Tags that are null or blank keep whatever the
     * file already carries. [target] is only complete when this returns normally.
     */
    fun write(source: File, target: File, tags: Tags) {
        RandomAccessFile(source, "r").use { input ->
            val boxes = readTopLevel(input)
            val moovBox = boxes.filter { it.type == "moov" }.singleOrNull()
                ?: throw UnsupportedFile("expected exactly one moov atom")
            if (moovBox.size > MAX_MOOV_BYTES) throw UnsupportedFile("moov atom is too large")

            val oldMoov = ByteArray(moovBox.size.toInt())
            input.seek(moovBox.start)
            input.readFully(oldMoov)
            val oldEnd = moovBox.start + moovBox.size

            val newMoov = rebuildMoov(oldMoov, moovBox.header, tags)
            val delta = newMoov.size.toLong() - moovBox.size
            patchChunkOffsets(newMoov, 8, newMoov.size, oldEnd, delta)

            var expected = 0L
            try {
                FileOutputStream(target).use { file ->
                    val out = BufferedOutputStream(file, 256 * 1024)
                    for (box in boxes) {
                        expected += when {
                            box === moovBox -> { out.write(newMoov); newMoov.size.toLong() }
                            // Optional random-access index holding absolute positions; players rebuild it.
                            box.type == "mfra" -> 0L
                            box.type == "moof" -> {
                                val moof = readBox(input, box, MAX_MOOF_BYTES)
                                patchFragment(moof, box.header, oldEnd, delta)
                                out.write(moof); box.size
                            }
                            box.type == "sidx" && box.start < moovBox.start -> {
                                val sidx = readBox(input, box, MAX_MOOF_BYTES)
                                patchIndexOffset(sidx, box.header, delta)
                                out.write(sidx); box.size
                            }
                            else -> { copy(input, box.start, box.size, out); box.size }
                        }
                    }
                    out.flush()
                    file.fd.sync()
                }
                if (target.length() != expected) throw IOException("tagged file has an unexpected size")
            } catch (error: Throwable) {
                target.delete()
                throw error
            }
        }
    }

    // ---------------------------------------------------------------- reading boxes

    private fun readTopLevel(file: RandomAccessFile): List<Box> {
        val length = file.length()
        val boxes = ArrayList<Box>()
        var position = 0L
        while (length - position >= 8) {
            file.seek(position)
            val size32 = file.readInt().toLong() and U32
            val type = ByteArray(4).also { file.readFully(it) }
            var header = 8
            var size = size32
            if (size32 == 1L) {
                size = file.readLong()
                header = 16
            } else if (size32 == 0L) {
                size = length - position
            }
            if (size < header || position + size > length) throw UnsupportedFile("damaged atom at $position")
            boxes += Box(String(type, Charsets.ISO_8859_1), position, size, header)
            position += size
        }
        if (boxes.isEmpty() || boxes[0].type != "ftyp") throw UnsupportedFile("not an MP4 file")
        return boxes
    }

    private fun readBox(file: RandomAccessFile, box: Box, limit: Int): ByteArray {
        if (box.size > limit) throw UnsupportedFile("${box.type} atom is too large")
        return ByteArray(box.size.toInt()).also {
            file.seek(box.start)
            file.readFully(it)
        }
    }

    private fun copy(file: RandomAccessFile, start: Long, size: Long, out: OutputStream) {
        val buffer = ByteArray(256 * 1024)
        file.seek(start)
        var left = size
        while (left > 0) {
            val count = file.read(buffer, 0, minOf(buffer.size.toLong(), left).toInt())
            if (count < 0) throw IOException("unexpected end of file")
            out.write(buffer, 0, count)
            left -= count
        }
    }

    private fun parseChildren(buffer: ByteArray, from: Int, to: Int): List<Child> {
        val children = ArrayList<Child>()
        var position = from
        // Fewer than 8 bytes left can only be padding.
        while (to - position >= 8) {
            val size32 = u32(buffer, position)
            val type = String(buffer, position + 4, 4, Charsets.ISO_8859_1)
            var header = 8
            var size = size32
            if (size32 == 1L) {
                if (to - position < 16) throw UnsupportedFile("damaged atom $type")
                size = u64(buffer, position + 8)
                header = 16
            } else if (size32 == 0L) {
                size = (to - position).toLong()
            }
            if (size < header || position + size > to) throw UnsupportedFile("damaged atom $type")
            children += Child(type, position, position + size.toInt(), header)
            position += size.toInt()
        }
        return children
    }

    // ---------------------------------------------------------------- building tags

    private fun rebuildMoov(moov: ByteArray, header: Int, tags: Tags): ByteArray {
        val children = parseChildren(moov, header, moov.size)
        val body = ByteArrayOutputStream()
        var oldUdta: Child? = null
        for (child in children) {
            if (child.type == "udta") {
                if (oldUdta == null) oldUdta = child
            } else {
                body.write(moov, child.start, child.end - child.start)
            }
        }
        body.write(buildUdta(moov, oldUdta, tags))
        return box("moov", body.toByteArray())
    }

    private fun buildUdta(moov: ByteArray, old: Child?, tags: Tags): ByteArray {
        val title = tags.title?.trim()?.takeIf { it.isNotEmpty() }
        val artist = tags.artist?.trim()?.takeIf { it.isNotEmpty() }
        val cover = tags.cover?.takeIf { it.isNotEmpty() }

        val replaced = buildSet {
            if (title != null) add(TITLE)
            if (artist != null) { add(ARTIST); add(ALBUM_ARTIST) }
            if (cover != null) add(COVER)
        }

        val udta = ByteArrayOutputStream()
        val entries = ByteArrayOutputStream()
        if (old != null) {
            for (child in parseChildren(moov, old.start + old.header, old.end)) {
                if (child.type == "meta") {
                    for (entry in existingEntries(moov, child)) {
                        if (entry.type !in replaced) entries.write(moov, entry.start, entry.end - entry.start)
                    }
                } else {
                    udta.write(moov, child.start, child.end - child.start)
                }
            }
        }

        if (title != null) entries.write(textEntry(TITLE, title))
        if (artist != null) {
            entries.write(textEntry(ARTIST, artist))
            entries.write(textEntry(ALBUM_ARTIST, artist))
        }
        if (cover != null) entries.write(coverEntry(cover))

        val meta = ByteArrayOutputStream()
        meta.write(ByteArray(4)) // version and flags
        meta.write(handler())
        meta.write(box("ilst", entries.toByteArray()))
        udta.write(box("meta", meta.toByteArray()))
        return box("udta", udta.toByteArray())
    }

    /** The tags an earlier writer (FFmpeg, yt-dlp) already stored in iTunes style; others are dropped. */
    private fun existingEntries(buffer: ByteArray, meta: Child): List<Child> = try {
        val payload = meta.start + meta.header
        // ISO files start with version/flags; old QuickTime files go straight to the child atoms.
        val quickTime = meta.end - payload >= 8 &&
            String(buffer, payload + 4, 4, Charsets.ISO_8859_1) == "hdlr"
        val children = parseChildren(buffer, if (quickTime) payload else payload + 4, meta.end)
        val handler = children.firstOrNull { it.type == "hdlr" }
        val ilst = children.firstOrNull { it.type == "ilst" }
        val isItunes = handler != null && handler.end - handler.start >= handler.header + 12 &&
            String(buffer, handler.start + handler.header + 8, 4, Charsets.ISO_8859_1) == "mdir"
        if (isItunes && ilst != null) parseChildren(buffer, ilst.start + ilst.header, ilst.end) else emptyList()
    } catch (damaged: UnsupportedFile) {
        emptyList()
    }

    private fun handler(): ByteArray {
        val payload = ByteArrayOutputStream()
        payload.write(ByteArray(8)) // version/flags, pre_defined
        payload.write("mdir".toByteArray(Charsets.ISO_8859_1))
        payload.write("appl".toByteArray(Charsets.ISO_8859_1))
        payload.write(ByteArray(8))
        payload.write(0) // empty name
        return box("hdlr", payload.toByteArray())
    }

    private fun textEntry(type: String, value: String): ByteArray =
        box(type, box("data", dataPayload(1, value.toByteArray(Charsets.UTF_8))))

    private fun coverEntry(image: ByteArray): ByteArray {
        val isPng = image.size > 8 && image[0] == 0x89.toByte() && image[1] == 'P'.code.toByte()
        return box(COVER, box("data", dataPayload(if (isPng) 14 else 13, image)))
    }

    private fun dataPayload(indicator: Int, bytes: ByteArray): ByteArray {
        val out = ByteArrayOutputStream()
        out.write(int(indicator))
        out.write(int(0)) // locale
        out.write(bytes)
        return out.toByteArray()
    }

    private fun box(type: String, payload: ByteArray): ByteArray {
        val total = payload.size.toLong() + 8
        if (total > U32) throw UnsupportedFile("atom $type is too large")
        val out = ByteArrayOutputStream(total.toInt())
        out.write(int(total.toInt()))
        out.write(type.toByteArray(Charsets.ISO_8859_1))
        out.write(payload)
        return out.toByteArray()
    }

    // ---------------------------------------------------------------- keeping positions valid

    /** Adding tags makes `moov` bigger; every absolute position after it moves by [delta]. */
    private fun patchChunkOffsets(buffer: ByteArray, from: Int, to: Int, moovEnd: Long, delta: Long) {
        if (delta == 0L) return
        for (child in parseChildren(buffer, from, to)) {
            val payload = child.start + child.header
            when (child.type) {
                in containers -> patchChunkOffsets(buffer, payload, child.end, moovEnd, delta)
                "stco", "co64" -> {
                    val wide = child.type == "co64"
                    val width = if (wide) 8 else 4
                    val count = u32(buffer, payload + 4)
                    val first = payload + 8
                    if (first + count * width > child.end) throw UnsupportedFile("damaged ${child.type}")
                    for (index in 0 until count.toInt()) {
                        val at = first + index * width
                        val value = if (wide) u64(buffer, at) else u32(buffer, at)
                        if (value >= moovEnd) {
                            val moved = value + delta
                            if (moved < 0L || (!wide && moved > U32)) throw UnsupportedFile("offset overflow")
                            if (wide) putLong(buffer, at, moved) else putInt(buffer, at, moved)
                        }
                    }
                }
            }
        }
    }

    /** Fragments may name their base position absolutely (tfhd base-data-offset). */
    private fun patchFragment(moof: ByteArray, header: Int, moovEnd: Long, delta: Long) {
        if (delta == 0L) return
        for (traf in parseChildren(moof, header, moof.size)) {
            if (traf.type != "traf") continue
            for (child in parseChildren(moof, traf.start + traf.header, traf.end)) {
                if (child.type != "tfhd") continue
                val payload = child.start + child.header
                val flags = u32(moof, payload) and 0xFFFFFFL
                if (flags and 0x1L != 0L) {
                    val value = u64(moof, payload + 8)
                    if (value >= moovEnd) putLong(moof, payload + 8, value + delta)
                }
            }
        }
    }

    /** A segment index placed before `moov` measures its distance to the first fragment. */
    private fun patchIndexOffset(sidx: ByteArray, header: Int, delta: Long) {
        if (delta == 0L) return
        val payload = header
        if (sidx[payload].toInt() == 0) {
            putInt(sidx, payload + 16, u32(sidx, payload + 16) + delta)
        } else {
            putLong(sidx, payload + 20, u64(sidx, payload + 20) + delta)
        }
    }

    // ---------------------------------------------------------------- bytes

    private fun u32(buffer: ByteArray, at: Int): Long =
        ((buffer[at].toLong() and 0xFF) shl 24) or ((buffer[at + 1].toLong() and 0xFF) shl 16) or
            ((buffer[at + 2].toLong() and 0xFF) shl 8) or (buffer[at + 3].toLong() and 0xFF)

    private fun u64(buffer: ByteArray, at: Int): Long = (u32(buffer, at) shl 32) or u32(buffer, at + 4)

    private fun int(value: Int): ByteArray =
        byteArrayOf((value ushr 24).toByte(), (value ushr 16).toByte(), (value ushr 8).toByte(), value.toByte())

    private fun putInt(buffer: ByteArray, at: Int, value: Long) {
        int(value.toInt()).copyInto(buffer, at)
    }

    private fun putLong(buffer: ByteArray, at: Int, value: Long) {
        int((value ushr 32).toInt()).copyInto(buffer, at)
        int(value.toInt()).copyInto(buffer, at + 4)
    }
}
