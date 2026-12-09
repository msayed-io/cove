package com.example

import android.content.Context
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.unit.LayoutDirection
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.example.data.DownloadMetadataStore
import com.example.data.DownloadRepository
import com.example.ui.theme.CoveTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.io.File

@RunWith(AndroidJUnit4::class)
@Config(sdk = [34])
class FileActionsTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun `registerPendingDownload preserves original platform sourceUrl over CDN stream url`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val repo = DownloadRepository()
        val originalInstagramUrl = "https://www.instagram.com/reel/DfuYM5voV6X/?avpt=MXgwbDJ2aGhqd2tjMw=="
        val cdnStreamUrl = "https://scontent.cdninstagram.com/v/t50.2886-16/stream_video.mp4?efg=xyz"
        val tempFile = File(context.cacheDir, "test_reel_${System.currentTimeMillis()}.mp4").apply {
            writeBytes(byteArrayOf(1, 2, 3))
        }

        try {
            val item = repo.registerPendingDownload(
                context = context,
                downloadId = 99887766L,
                title = "انستجرام - DfuYM5voV6X",
                url = cdnStreamUrl,
                isVideo = true,
                isAudioOnly = false,
                thumbnailUrl = null,
                preferredPath = tempFile.absolutePath,
                sourceUrl = originalInstagramUrl
            )

            assertEquals(originalInstagramUrl, item.mediaUrl)
            val savedMeta = DownloadMetadataStore.get(tempFile.absolutePath, context)
            assertEquals(originalInstagramUrl, savedMeta?.sourceUrl)
        } finally {
            DownloadMetadataStore.remove(tempFile.absolutePath, context)
            tempFile.delete()
        }
    }

    @Test
    fun `mediaInfoBottomSheet places exit button on physical left, info capsule on physical right, and displays full original url`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val originalUrl = "https://www.instagram.com/reel/DfuYM5voV6X/?avpt=MXgwbDJ2aGhqd2tjMw=="
        val item = DownloadItem(
            id = 42L,
            title = "ريل تجريبي",
            mediaUrl = originalUrl,
            isVideo = true,
            statusText = "اكتمل بنجاح",
            progress = 1f,
            localUri = null,
            timestamp = System.currentTimeMillis()
        )

        composeRule.setContent {
            CoveTheme {
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                    MediaInfoBottomSheet(
                        item = item,
                        context = context,
                        onDismiss = {}
                    )
                }
            }
        }

        composeRule.onNodeWithTag("info_sheet_close_button").assertIsDisplayed()
        composeRule.onNodeWithText("معلومات").assertIsDisplayed()
        composeRule.onNodeWithTag("info_source_url_text").assertIsDisplayed()
        composeRule.onNodeWithText(originalUrl).assertIsDisplayed()
        composeRule.onNodeWithTag("info_copy_url_button").assertIsDisplayed()

        val closeBounds = composeRule.onNodeWithTag("info_sheet_close_button").fetchSemanticsNode().boundsInRoot
        val titleBounds = composeRule.onNodeWithText("معلومات").fetchSemanticsNode().boundsInRoot
        assertTrue(
            "Exit button (${closeBounds.left}) must be physically to the LEFT of معلومات capsule (${titleBounds.left})",
            closeBounds.right <= titleBounds.left
        )
    }
}
