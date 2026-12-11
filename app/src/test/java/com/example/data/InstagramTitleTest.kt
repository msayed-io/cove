package com.example.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream

class InstagramTitleTest {

    @Test
    fun captionBecomesASingleLineAndKeepsItsText() {
        val title = InstagramTitle.fromCaption("  وصفة الكنافة 🍮\r\n\nالمقادير\u2028في أول تعليق #حلويات 50% ")

        assertEquals("وصفة الكنافة 🍮 المقادير في أول تعليق #حلويات 50%", title)
    }

    @Test
    fun missingOrBlankCaptionGivesNoTitle() {
        assertNull(InstagramTitle.fromCaption(null))
        assertNull(InstagramTitle.fromCaption(""))
        assertNull(InstagramTitle.fromCaption(" \n\t "))
    }

    @Test
    fun fileStemDropsCharactersThatBreakFileNamesOrOutputTemplates() {
        val stem = InstagramTitle.fileStem("a/b\\c:d*e?f\"g<h>i|j %(title)s \$HOME ~ #tag ❤️ 1️⃣\nنهاية")

        assertEquals("abcdefghij titles HOME tag 1 نهاية", stem)
        assertFalse(stem.any { it in "/\\:*?\"<>|%\$~#\n" })
    }

    @Test
    fun longCaptionsStayWithinTheFileSystemLimit() {
        listOf("وصف طويل جدا ".repeat(200), "a".repeat(2200), "漢".repeat(2200), "𝗯".repeat(2200)).forEach { caption ->
            val stem = InstagramTitle.fileStem(InstagramTitle.fromCaption(caption)!!)
            val longestName = "Media_1765000000000_$stem.thumb.jpg"

            assertTrue(stem.isNotEmpty())
            assertTrue(stem.toByteArray(Charsets.UTF_8).size <= 150)
            assertTrue(longestName.toByteArray(Charsets.UTF_8).size <= 255)
            // No half characters: encoding and decoding must give the same string back.
            assertEquals(stem, String(stem.toByteArray(Charsets.UTF_8), Charsets.UTF_8))
        }
    }

    @Test
    fun truncationPrefersAWordBoundary() {
        val stem = InstagramTitle.fileStem("كلمة ".repeat(100))

        assertTrue(stem.split(' ').all { it == "كلمة" })
    }

    @Test
    fun carouselNumberSurvivesTruncation() {
        val title = InstagramTitle.fromCaption("وصف طويل ".repeat(100))!!
        val first = InstagramTitle.fileStem(InstagramTitle.numbered(title, 1))
        val twelfth = InstagramTitle.fileStem(InstagramTitle.numbered(title, 12))

        assertTrue(first.endsWith(" (1)"))
        assertTrue(twelfth.endsWith(" (12)"))
        assertTrue(twelfth.toByteArray(Charsets.UTF_8).size <= 150)
    }

    @Test
    fun captionWithNothingUsableStillGivesAFileName() {
        assertEquals("انستجرام", InstagramTitle.fileStem("🔥🔥🔥"))
        assertEquals("انستجرام (2)", InstagramTitle.fileStem("🔥🔥🔥 (2)"))
    }

    @Test
    fun worstCaseTitleLeavesRoomInsideTheWorkManagerPayload() {
        listOf("و".repeat(2200), "🔥".repeat(2200), "漢".repeat(2200)).forEach { caption ->
            val title = InstagramTitle.numbered(InstagramTitle.fromCaption(caption)!!, 20)
            // Same encoding WorkManager's Data uses for strings; two very long CDN URLs on top.
            val bytes = ByteArrayOutputStream()
            DataOutputStream(bytes).use { out ->
                listOf(title, "u".repeat(2500), "t".repeat(2500), "s".repeat(200), "p".repeat(300))
                    .forEach(out::writeUTF)
            }

            assertTrue("payload was ${bytes.size()} bytes", bytes.size() < 10_240 - 300)
        }
    }

    @Test
    fun onlyInstagramPageLinksGetTheCaptionRules() {
        assertTrue(InstagramTitle.isInstagramSource("https://www.instagram.com/reel/abc/?igsh=1"))
        assertTrue(InstagramTitle.isInstagramSource("https://instagram.com/p/abc"))
        assertTrue(InstagramTitle.isInstagramSource("instagram.com/p/abc"))
        assertFalse(InstagramTitle.isInstagramSource("https://www.youtube.com/watch?v=abc"))
        assertFalse(InstagramTitle.isInstagramSource("https://youtube.com/redirect?q=instagram.com"))
        assertFalse(InstagramTitle.isInstagramSource("https://www.threads.net/@a/post/abc"))
        assertFalse(InstagramTitle.isInstagramSource("https://scontent.cdninstagram.com/v/a.jpg"))
    }
}

class ThreadsTitleTest {
    @Test
    fun threadsAndInstagramBothUseCaptionNaming() {
        assertTrue(InstagramTitle.isThreadsSource("https://www.threads.net/@a/post/abc"))
        assertTrue(InstagramTitle.isThreadsSource("https://threads.com/@a/post/abc?x=1"))
        assertTrue(InstagramTitle.isCaptionNamedSource("https://www.instagram.com/p/abc/"))
        assertTrue(InstagramTitle.isCaptionNamedSource("https://www.threads.net/t/abc"))
        assertFalse(InstagramTitle.isCaptionNamedSource("https://www.youtube.com/watch?v=abc"))
        assertFalse(InstagramTitle.isThreadsSource("https://notthreads.net/@a"))
    }

    @Test
    fun anEmptyCaptionFallsBackToThePlatformNotToAnInstagramName() {
        assertEquals("ثريدز", InstagramTitle.fileStem("😀", "https://www.threads.net/@a/post/abc"))
        assertEquals("انستجرام", InstagramTitle.fileStem("😀", "https://www.instagram.com/p/abc/"))
        assertEquals("ملاحظة جميلة (2)", InstagramTitle.fileStem("ملاحظة جميلة (2)", "https://www.threads.net/@a/post/abc"))
    }
}
