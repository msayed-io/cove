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
import com.example.data.LocalAudioConverter
import com.example.data.LocalConversionState
import com.example.data.LocalConversionStatus
import com.example.ui.theme.CoveTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(sdk = [34])
class LocalAudioConversionTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun `appleRegularFileMenu shows convert to audio only for video items`() {
        var showConvert = true
        var clickedConvert = false

        composeRule.setContent {
            CoveTheme {
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                    AppleRegularFileMenu(
                        expanded = true,
                        canModifyFile = true,
                        showConvertToAudio = showConvert,
                        onDismiss = {},
                        onRename = {},
                        onShare = {},
                        onConvertToAudio = { clickedConvert = true },
                        onInfo = {},
                        onDelete = {}
                    )
                }
            }
        }

        composeRule.onNodeWithTag("menu_action_convert_audio").assertIsDisplayed()
        composeRule.onNodeWithText("تحويل إلى صوت").assertIsDisplayed()
        composeRule.onNodeWithTag("menu_action_convert_audio").performClick()
        assertTrue(clickedConvert)
    }

    @Test
    fun `appleRegularFileMenu hides convert to audio when showConvertToAudio is false`() {
        composeRule.setContent {
            CoveTheme {
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                    AppleRegularFileMenu(
                        expanded = true,
                        canModifyFile = true,
                        showConvertToAudio = false,
                        onDismiss = {},
                        onRename = {},
                        onShare = {},
                        onInfo = {},
                        onDelete = {}
                    )
                }
            }
        }

        composeRule.onNodeWithTag("menu_action_rename").assertIsDisplayed()
        composeRule.onNodeWithTag("menu_action_convert_audio").assertDoesNotExist()
    }

    @Test
    fun `convertToAudioBottomSheet matches MediaInfoBottomSheet header alignment and shows live progress`() {
        var dismissed = false
        val state = LocalConversionState(
            sourceItemId = 101L,
            sourceTitle = "مقطع ريلز تجريبي",
            sourcePath = "/tmp/non_existent_video.mp4",
            thumbnailPath = null,
            status = LocalConversionStatus.Converting(
                progress = 0.64f,
                stageText = "جاري استخراج الصوت بالسرعة القصوى..."
            )
        )

        composeRule.setContent {
            CoveTheme {
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                    ConvertToAudioBottomSheet(
                        conversionState = state,
                        onDismiss = { dismissed = true },
                        onRetry = {}
                    )
                }
            }
        }

        composeRule.onNodeWithTag("convert_sheet_close_button").assertIsDisplayed()
        composeRule.onNodeWithText("تحويل إلى صوت").assertIsDisplayed()
        composeRule.onNodeWithTag("convert_sheet_progress_bar").assertIsDisplayed()
        composeRule.onNodeWithTag("convert_sheet_percent_text").assertIsDisplayed()
        composeRule.onNodeWithText("64%").assertIsDisplayed()
        composeRule.onNodeWithTag("convert_sheet_stage_text").assertIsDisplayed()

        val closeBounds = composeRule.onNodeWithTag("convert_sheet_close_button").fetchSemanticsNode().boundsInRoot
        val titleBounds = composeRule.onNodeWithText("تحويل إلى صوت").fetchSemanticsNode().boundsInRoot
        assertTrue(
            "Close button (${closeBounds.right}) must be physically to the LEFT of تحويل إلى صوت capsule (${titleBounds.left})",
            closeBounds.right <= titleBounds.left
        )

        composeRule.onNodeWithTag("convert_sheet_close_button").performClick()
        assertTrue(dismissed)
    }

    @Test
    fun `convertToAudioBottomSheet shows completed actions and invokes play callback`() {
        var openedPath: String? = null
        val state = LocalConversionState(
            sourceItemId = 102L,
            sourceTitle = "مقطع محفوظ",
            sourcePath = "/tmp/video.mp4",
            thumbnailPath = null,
            status = LocalConversionStatus.Completed(
                outputPath = "/tmp/Cove Audio/مقطع محفوظ.m4a",
                outputTitle = "مقطع محفوظ (صوت)"
            )
        )

        composeRule.setContent {
            CoveTheme {
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                    ConvertToAudioBottomSheet(
                        conversionState = state,
                        onDismiss = {},
                        onRetry = {},
                        onOpenConvertedAudio = { openedPath = it }
                    )
                }
            }
        }

        composeRule.onNodeWithText("100%").assertIsDisplayed()
        composeRule.onNodeWithTag("convert_sheet_open_audio_button").assertIsDisplayed()
        composeRule.onNodeWithTag("convert_sheet_open_audio_button").performClick()
        assertEquals("/tmp/Cove Audio/مقطع محفوظ.m4a", openedPath)
    }

    @Test
    fun `ffmpeg progress parser and title cleaner handle valid and edge inputs`() {
        assertEquals(12_500_000L, LocalAudioConverter.parseFfmpegProgressTimeUs("out_time_us=12500000"))
        assertEquals(65_500_000L, LocalAudioConverter.parseFfmpegProgressTimeUs("out_time=00:01:05.500000"))
        assertNull(LocalAudioConverter.parseFfmpegProgressTimeUs("out_time_us=N/A"))
        assertNull(LocalAudioConverter.parseFfmpegProgressTimeUs("progress=continue"))

        assertEquals("تلاوة جميلة", LocalAudioConverter.cleanSourceTitle("تلاوة جميلة (صوت)", "fallback"))
        assertEquals("fallback", LocalAudioConverter.cleanSourceTitle("   ", "fallback"))
    }
}
