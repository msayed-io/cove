package com.example

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.unit.LayoutDirection
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import androidx.test.core.app.ApplicationProvider
import coil.Coil
import com.example.api.NetworkModule
import com.example.ui.theme.CoveTheme
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.io.FileOutputStream

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w412dp-h915dp-xxhdpi")
class MyFilesBackdropTest {

    @get:Rule
    val composeRule = createComposeRule()

    private fun createTempJpeg(dir: File, name: String): File {
        val file = File(dir, name)
        val bmp = Bitmap.createBitmap(32, 32, Bitmap.Config.ARGB_8888).apply {
            eraseColor(android.graphics.Color.BLUE)
        }
        FileOutputStream(file).use { out ->
            bmp.compress(Bitmap.CompressFormat.JPEG, 90, out)
        }
        bmp.recycle()
        return file
    }

    @Test
    fun `mediaApp disables coil hardware bitmaps globally for software backdrop capture compatibility`() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        assertTrue("Application must be MediaApp", app is MediaApp)
        val imageLoader = Coil.imageLoader(app)
        assertFalse(
            "Coil default allowHardware must be false so ComposeView.draw(softwareCanvas) never draws HARDWARE bitmaps",
            imageLoader.defaults.allowHardware
        )
    }

    @Test
    fun `myFilesScreen with non-empty downloads draws onto software backdrop canvas without throwing`() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val cacheSubdir = File(app.cacheDir, "my_files_backdrop_test").apply { mkdirs() }
        val imgFile = createTempJpeg(cacheSubdir, "sample_image.jpg")
        val thumbFile = createTempJpeg(cacheSubdir, "sample_audio.thumb.jpg")
        val audioFile = File(cacheSubdir, "sample_audio.m4a").apply { writeBytes(byteArrayOf(0, 1, 2, 3)) }

        try {
            val viewModel = DownloadViewModel(app)
            val items = listOf(
                DownloadItem(
                    id = 101L,
                    title = "صورة تجريبية",
                    mediaUrl = "https://example.com/image.jpg",
                    isVideo = false,
                    statusText = "اكتمل بنجاح",
                    progress = 1f,
                    localUri = imgFile.absolutePath,
                    timestamp = 1700000002000L,
                    thumbnailUrl = imgFile.absolutePath
                ),
                DownloadItem(
                    id = 102L,
                    title = "صوت تجريبي (صوت)",
                    mediaUrl = "https://example.com/audio.m4a",
                    isVideo = false,
                    statusText = "اكتمل بنجاح",
                    progress = 1f,
                    localUri = audioFile.absolutePath,
                    timestamp = 1700000001000L,
                    thumbnailUrl = thumbFile.absolutePath
                )
            )

            var hostView: View? = null
            composeRule.setContent {
                hostView = LocalView.current
                CoveTheme(darkTheme = true) {
                    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                        MyFilesScreen(
                            downloads = items,
                            hasPermissionState = true,
                            onRequestPermission = {},
                            fileSearchQuery = "",
                            onFileSearchQueryChange = {},
                            selectedFileTab = "الكل",
                            onSelectedFileTabChange = {},
                            viewModel = viewModel,
                            context = app,
                            onOpenGallery = {}
                        )
                    }
                }
            }

            composeRule.waitForIdle()
            composeRule.onNodeWithText("صورة تجريبية").assertIsDisplayed()
            composeRule.onNodeWithText("صوت تجريبي (صوت)").assertIsDisplayed()

            // Simulate ExpandingLabelPillNavBar.captureBackdropNow() software Canvas draw
            composeRule.runOnIdle {
                val view = requireNotNull(hostView)
                val bmp = Bitmap.createBitmap(
                    view.width.coerceAtLeast(1),
                    view.height.coerceAtLeast(1),
                    Bitmap.Config.ARGB_8888
                )
                val canvas = Canvas(bmp)
                view.draw(canvas)
                bmp.recycle()
            }
        } finally {
            cacheSubdir.deleteRecursively()
        }
    }

    @Test
    fun `mainScreen switching to history tab with populated downloads renders and draws software backdrop cleanly`() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val cacheSubdir = File(app.cacheDir, "main_screen_history_test").apply { mkdirs() }
        val imgFile = createTempJpeg(cacheSubdir, "history_item.jpg")
        val viewModelStore = ViewModelStore()
        val owner = object : ViewModelStoreOwner {
            override val viewModelStore: ViewModelStore = viewModelStore
        }

        val originalDownloads = NetworkModule.downloadRepository.downloadsFlow.value
        try {
            val downloadViewModel = DownloadViewModel(app)
            val searchViewModel = SearchViewModel(app)

            var hostView: View? = null
            composeRule.setContent {
                hostView = LocalView.current
                CoveTheme(darkTheme = true) {
                    CompositionLocalProvider(
                        LocalLayoutDirection provides LayoutDirection.Rtl,
                        LocalViewModelStoreOwner provides owner
                    ) {
                        MainScreen(
                            viewModel = downloadViewModel,
                            searchViewModel = searchViewModel
                        )
                    }
                }
            }

            composeRule.waitForIdle()
            composeRule.runOnUiThread {
                NetworkModule.downloadRepository.downloadsFlow.value = listOf(
                    DownloadItem(
                        id = 201L,
                        title = "ملف تنزيلات اختباري",
                        mediaUrl = "https://example.com/item.jpg",
                        isVideo = false,
                        statusText = "اكتمل بنجاح",
                        progress = 1f,
                        localUri = imgFile.absolutePath,
                        timestamp = System.currentTimeMillis(),
                        thumbnailUrl = imgFile.absolutePath
                    )
                )
                downloadViewModel.requestedTab = ScreenTab.HISTORY
            }
            composeRule.mainClock.advanceTimeBy(1000L)
            composeRule.waitForIdle()
            composeRule.onNodeWithText("ملف تنزيلات اختباري").assertIsDisplayed()

            composeRule.runOnIdle {
                val view = requireNotNull(hostView)
                val bmp = Bitmap.createBitmap(
                    view.width.coerceAtLeast(1),
                    view.height.coerceAtLeast(1),
                    Bitmap.Config.ARGB_8888
                )
                val canvas = Canvas(bmp)
                view.draw(canvas)
                bmp.recycle()
            }
        } finally {
            NetworkModule.downloadRepository.downloadsFlow.value = originalDownloads
            cacheSubdir.deleteRecursively()
        }
    }
}
