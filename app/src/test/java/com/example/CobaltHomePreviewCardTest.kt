package com.example

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.LayoutDirection
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.example.domain.ScrapedItem
import com.example.domain.ScrapedMedia
import com.example.ui.theme.CoveTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(sdk = [34])
class CobaltHomePreviewCardTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun `cobaltTopBar shows Cove title cleanly without extra icon`() {
        composeRule.setContent {
            CoveTheme(darkTheme = true) {
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                    CobaltTopBar()
                }
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Cove").assertIsDisplayed()
    }

    @Test
    fun `cobaltPreviewCard for single image hides video and audio options and downloads full-res image`() {
        var captured: List<DownloadRequest> = emptyList()
        val imageMedia = ScrapedMedia(
            title = "صورة عالية الدقة",
            mediaUrl = "https://cdn.example.com/photo.jpg",
            isVideo = false,
            thumbnailUrl = "https://cdn.example.com/photo.jpg",
            sourceUrl = "https://x.com/user/status/123",
            items = listOf(
                ScrapedItem(
                    url = "https://cdn.example.com/photo.jpg",
                    isVideo = false,
                    thumbnailUrl = "https://cdn.example.com/photo.jpg",
                    title = "صورة عالية الدقة"
                )
            )
        )

        composeRule.setContent {
            CoveTheme(darkTheme = true) {
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                    CobaltPreviewCard(
                        media = imageMedia,
                        defaultAudioOnly = true,
                        onStartDownloads = { captured = it }
                    )
                }
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithText("صورة عالية الدقة").assertIsDisplayed()
        composeRule.onNodeWithText("صورة").assertIsDisplayed()
        composeRule.onNodeWithText("تحميل الصورة بدقة كاملة").assertIsDisplayed()
        composeRule.onNodeWithText("تنزيل الصورة").assertIsDisplayed()
        composeRule.onNodeWithText("فيديو").assertDoesNotExist()
        composeRule.onNodeWithText("تنزيل الصوت فقط (M4A)").assertDoesNotExist()

        composeRule.onNodeWithTag("preview_download_button").performClick()
        composeRule.waitForIdle()

        assertEquals(1, captured.size)
        assertFalse(captured.first().isVideo)
        assertFalse(captured.first().isAudioOnly)
        assertEquals("https://cdn.example.com/photo.jpg", captured.first().url)
    }

    @Test
    fun `cobaltPreviewCard for video shows video and audio toggle and respects selection`() {
        var captured: List<DownloadRequest> = emptyList()
        val videoMedia = ScrapedMedia(
            title = "مقطع تجريبي",
            mediaUrl = "https://www.tiktok.com/@user/video/456",
            isVideo = true,
            thumbnailUrl = "https://cdn.example.com/thumb.jpg",
            sourceUrl = "https://www.tiktok.com/@user/video/456",
            items = listOf(
                ScrapedItem(
                    url = "https://www.tiktok.com/@user/video/456",
                    isVideo = true,
                    thumbnailUrl = "https://cdn.example.com/thumb.jpg",
                    title = "مقطع تجريبي"
                )
            )
        )

        composeRule.setContent {
            CoveTheme(darkTheme = true) {
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                    CobaltPreviewCard(
                        media = videoMedia,
                        defaultAudioOnly = false,
                        onStartDownloads = { captured = it }
                    )
                }
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithText("تنزيل الصوت فقط (M4A)").assertIsDisplayed()
        composeRule.onNodeWithText("تنزيل الصوت فقط (M4A)").performClick()
        composeRule.onNodeWithTag("preview_download_button").performClick()
        composeRule.waitForIdle()

        assertEquals(1, captured.size)
        assertFalse(captured.first().isVideo)
        assertTrue(captured.first().isAudioOnly)
    }

    @Test
    fun `cobaltPreviewCard for multi-item carousel shows select-all and downloads all selected items with per-item types`() {
        var captured: List<DownloadRequest> = emptyList()
        val carouselMedia = ScrapedMedia(
            title = "منشور كاروسيل",
            mediaUrl = "https://cdn.example.com/1.jpg",
            isVideo = false,
            thumbnailUrl = "https://cdn.example.com/1.jpg",
            sourceUrl = "https://www.instagram.com/p/ABC123/",
            items = listOf(
                ScrapedItem("https://cdn.example.com/1.jpg", false, "https://cdn.example.com/1.jpg", "عنصر 1"),
                ScrapedItem("https://cdn.example.com/2.mp4", true, "https://cdn.example.com/2.jpg", "عنصر 2"),
                ScrapedItem("https://cdn.example.com/3.jpg", false, "https://cdn.example.com/3.jpg", "عنصر 3")
            )
        )

        composeRule.setContent {
            CoveTheme(darkTheme = true) {
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                    CobaltPreviewCard(
                        media = carouselMedia,
                        defaultAudioOnly = false,
                        onStartDownloads = { captured = it }
                    )
                }
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithText("منشور متعدد (3)").assertIsDisplayed()
        composeRule.onNodeWithText("تحديد الكل (3/3)").assertIsDisplayed()
        composeRule.onNodeWithText("تنزيل الصوت فقط (M4A)").assertDoesNotExist()

        composeRule.onNodeWithTag("preview_download_button").performClick()
        composeRule.waitForIdle()

        assertEquals(3, captured.size)
        assertFalse(captured[0].isVideo)
        assertTrue(captured[1].isVideo)
        assertFalse(captured[2].isVideo)
    }
}
