package com.example.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException

class PartFilesTest {
    @get:Rule val temp = TemporaryFolder()

    private fun file(name: String, size: Int = 10) = File(temp.root, name).apply { writeBytes(ByteArray(size)) }

    @Test
    fun theWorkFileIsHiddenAndNeverTheFinalName() {
        val target = File(temp.root, "Media_1_x.mp4")
        val work = PartFiles.workFile(target)

        assertEquals(".cove-part-Media_1_x.mp4", work.name)
        assertTrue(PartFiles.isWorkFile(work.name))
        assertFalse(PartFiles.isWorkFile(target.name))
    }

    @Test
    fun siblingsAreOnlyThoseOfTheSameDownload() {
        val target = File(temp.root, "Media_1_x.mp4")
        val mine = listOf(".cove-part-Media_1_x.mp4", ".cove-part-Media_1_x.mp4.part", ".cove-part-Media_1_x.f137.mp4", ".cove-part-Media_1_x.resume")
            .map { file(it) }
        file(".cove-part-Media_1_x (1).mp4") // another carousel item of the same post
        file("Media_1_x.mp4")

        assertEquals(mine.map { it.name }.toSet(), PartFiles.siblings(target).map { it.name }.toSet())
    }

    @Test
    fun discardRemovesOnlyTheUnfinishedFilesOfThatDownload() {
        val target = File(temp.root, "Media_1_x.mp4")
        file(".cove-part-Media_1_x.mp4"); file(".cove-part-Media_1_x.resume")
        val other = file(".cove-part-Media_1_x (1).mp4")
        val finished = file("Media_1_x.mp4")

        PartFiles.discard(target)

        assertEquals(listOf(".cove-part-Media_1_x (1).mp4", "Media_1_x.mp4"), temp.root.list()!!.sorted())
        assertTrue(other.exists() && finished.exists())
    }

    @Test
    fun bytesCountsThePartialDataNotTheResumeNote() {
        val target = File(temp.root, "Media_1_x.mp4")
        file(".cove-part-Media_1_x.mp4", 700)
        file(".cove-part-Media_1_x.resume", 30)

        assertEquals(700L, PartFiles.bytes(target))
        assertEquals(0L, PartFiles.bytes(File(temp.root, "Media_9_none.mp4")))
    }

    @Test
    fun promoteGivesTheFinalNameAtomicallyAndReplacesAnOldFile() {
        val target = file("Media_1_x.mp4", 5)
        val work = file(".cove-part-Media_1_x.mp4", 50)
        file(".cove-part-Media_1_x.resume")

        PartFiles.promote(work, target)

        assertEquals(50L, target.length())
        assertEquals(listOf("Media_1_x.mp4"), temp.root.list()!!.toList())
    }

    @Test
    fun promoteRefusesAMissingOrEmptyDownload() {
        val target = File(temp.root, "Media_1_x.mp4")
        try {
            PartFiles.promote(File(temp.root, ".cove-part-Media_1_x.mp4"), target)
            fail("expected IOException")
        } catch (expected: IOException) {
        }
        assertFalse(target.exists())
    }

    @Test
    fun resumeInformationSurvivesAndIsRemovedWithThePartial() {
        val work = file(".cove-part-Media_1_x.mp4")
        assertNull(PartFiles.readResumeInfo(work))

        PartFiles.saveResumeInfo(work, PartFiles.ResumeInfo(1234L, "\"abc\""))
        val read = PartFiles.readResumeInfo(work)!!
        assertEquals(1234L, read.totalBytes)
        assertEquals("\"abc\"", read.validator)

        PartFiles.saveResumeInfo(work, PartFiles.ResumeInfo(99L, null))
        assertNull(PartFiles.readResumeInfo(work)!!.validator)

        PartFiles.deleteWork(work)
        assertTrue(temp.root.list()!!.isEmpty())
    }

    @Test
    fun foreignPartialsOfOlderVersionsAreRecognised() {
        assertTrue(PartFiles.isForeignPartial("Media_1_x.mp4.part"))
        assertTrue(PartFiles.isForeignPartial("Media_1_x.mp4.ytdl"))
        assertFalse(PartFiles.isForeignPartial("Media_1_x.mp4"))
    }
}
