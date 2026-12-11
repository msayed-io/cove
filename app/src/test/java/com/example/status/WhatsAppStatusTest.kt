package com.example.status

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.LayoutDirection
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.example.ui.theme.CoveTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.io.File
import java.util.TimeZone
import kotlin.io.path.createTempDirectory

@RunWith(AndroidJUnit4::class)
@Config(sdk = [34])
class WhatsAppStatusTest {

    @get:Rule
    val composeRule = createComposeRule()

    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        context.getSharedPreferences("cove_whatsapp_status_prefs", Context.MODE_PRIVATE)
            .edit()
            .clear()
            .commit()
    }

    @Test
    fun `filterAndMergeCandidates excludes nomedia, zero-byte, unsupported, and writing files`() {
        val now = 1_700_000_000_000L
        val settledTime = now - 10_000L
        val justModified = now - 500L

        val candidates = listOf(
            StatusFileCandidate(".nomedia", 128L, settledTime, isVideo = false),
            StatusFileCandidate(".hidden.jpg", 500L, settledTime, isVideo = false),
            StatusFileCandidate("zero.jpg", 0L, settledTime, isVideo = false),
            StatusFileCandidate("notes.txt", 400L, settledTime, isVideo = false),
            StatusFileCandidate("audio.mp3", 1024L, settledTime, isVideo = false),
            StatusFileCandidate("growing.mp4", 2048L, settledTime, isVideo = true),
            StatusFileCandidate("brand_new_unsettled.jpg", 1024L, justModified, isVideo = false),
            StatusFileCandidate("valid_photo.JPG", 1024L, settledTime, isVideo = false),
            StatusFileCandidate("valid_webp.webp", 512L, settledTime - 1_000L, isVideo = false),
            StatusFileCandidate("valid_gif.gif", 256L, settledTime - 2_000L, isVideo = false),
            StatusFileCandidate("valid_video.mp4", 4096L, settledTime + 500L, isVideo = true),
            StatusFileCandidate("valid_3gp.3gp", 3072L, settledTime - 3_000L, isVideo = true),
            StatusFileCandidate("valid_mkv.mkv", 5120L, settledTime - 4_000L, isVideo = true)
        )

        val previousSizes = mapOf("growing.mp4" to 1024L)
        val filtered = WhatsAppStatusLocator.filterAndMergeCandidates(
            candidates = candidates,
            nowMs = now,
            previousSizes = previousSizes
        )

        val names = filtered.map { it.fileName }
        assertEquals(
            listOf(
                "valid_video.mp4",
                "valid_photo.JPG",
                "valid_webp.webp",
                "valid_gif.gif",
                "valid_3gp.3gp",
                "valid_mkv.mkv"
            ),
            names
        )
    }

    @Test
    fun `listDirectCandidates merges both paths, deduplicates by name, and sorts newest first`() {
        val root = createTempDirectory("wa_merge_test").toFile()
        try {
            val dir1 = File(root, "Android/media/com.whatsapp/WhatsApp/Media/.Statuses").apply { mkdirs() }
            val dir2 = File(root, "WhatsApp/Media/.Statuses").apply { mkdirs() }

            val now = System.currentTimeMillis()
            val olderShared = File(dir1, "shared.jpg").apply {
                writeBytes(byteArrayOf(1, 2, 3))
                setLastModified(now - 30_000L)
            }
            val newerShared = File(dir2, "shared.jpg").apply {
                writeBytes(byteArrayOf(1, 2, 3, 4))
                setLastModified(now - 10_000L)
            }
            val legacyOnly = File(dir2, "legacy_clip.mp4").apply {
                writeBytes(byteArrayOf(5, 6, 7))
                setLastModified(now - 20_000L)
            }
            val modernOnly = File(dir1, "modern_pic.png").apply {
                writeBytes(byteArrayOf(8, 9))
                setLastModified(now - 5_000L)
            }
            File(dir1, ".nomedia").apply { writeBytes(byteArrayOf(1)) }
            File(dir2, "empty.mp4").apply { createNewFile() }

            val (result, _) = WhatsAppStatusLocator.listDirectCandidates(
                dirs = listOf(dir1, dir2),
                nowMs = now
            )

            assertEquals(listOf("modern_pic.png", "shared.jpg", "legacy_clip.mp4"), result.map { it.fileName })
            // Kept newer duplicate from dir2
            assertEquals(newerShared.absolutePath, result[1].file?.absolutePath)
            assertFalse(result.any { it.file?.absolutePath == olderShared.absolutePath })
            assertEquals(legacyOnly.absolutePath, result[2].file?.absolutePath)
            assertEquals(modernOnly.absolutePath, result[0].file?.absolutePath)
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun `reserveUniqueStatusFile generates clean Arabic name and avoids conflicts`() {
        val tempDir = createTempDirectory("wa_naming_test").toFile()
        val prevTz = TimeZone.getDefault()
        try {
            TimeZone.setDefault(TimeZone.getTimeZone("UTC"))
            // 2026-12-09 16:20:00 UTC -> 1796833200000L
            val cal = java.util.Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply {
                set(2026, java.util.Calendar.DECEMBER, 9, 16, 20, 0)
                set(java.util.Calendar.MILLISECOND, 0)
            }
            val stem = WhatsAppStatusRepository.buildStatusDisplayTitle(cal.timeInMillis)
            assertEquals("ستوري واتساب 2026-12-09 16.20", stem)

            val first = WhatsAppStatusRepository.reserveUniqueStatusFile(tempDir, stem, "mp4")
            assertEquals("ستوري واتساب 2026-12-09 16.20.mp4", first.name)
            first.writeBytes(byteArrayOf(1))

            val second = WhatsAppStatusRepository.reserveUniqueStatusFile(tempDir, stem, "mp4")
            assertEquals("ستوري واتساب 2026-12-09 16.20 (2).mp4", second.name)
            second.writeBytes(byteArrayOf(1))

            val third = WhatsAppStatusRepository.reserveUniqueStatusFile(tempDir, stem, "mp4")
            assertEquals("ستوري واتساب 2026-12-09 16.20 (3).mp4", third.name)
        } finally {
            TimeZone.setDefault(prevTz)
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun `saved registry tracks saved keys, prevents duplicates, and defaults auto-save to false`() {
        assertFalse(WhatsAppStatusStore.isAutoSaveEnabled(context))
        WhatsAppStatusStore.setAutoSaveEnabled(context, true)
        assertTrue(WhatsAppStatusStore.isAutoSaveEnabled(context))

        val key = WhatsAppStatusStore.buildKey("status_1.mp4", 4096L)
        assertFalse(WhatsAppStatusStore.isSaved(context, key))
        WhatsAppStatusStore.markSaved(context, key)
        assertTrue(WhatsAppStatusStore.isSaved(context, key))
    }

    @Test
    fun `locate chooses Direct when readable, NeedsAccess on missing permission or Android 10 fallback, and Empty otherwise`() {
        val root = createTempDirectory("wa_locate_test").toFile()
        try {
            // 1. Neither dir exists, permission missing -> NeedsAccess(PERMISSION_REQUIRED)
            val noPerm = WhatsAppStatusLocator.locate(
                context = context,
                hasStoragePermission = false,
                storageRoot = root,
                sdkInt = Build.VERSION_CODES.UPSIDE_DOWN_CAKE
            )
            assertEquals(StatusSource.NeedsAccess(AccessReason.PERMISSION_REQUIRED), noPerm)

            // 2. Permission granted on Android 10 (API 29) with unreadable/non-existent dirs -> ANDROID_10_FALLBACK
            val android10Fallback = WhatsAppStatusLocator.locate(
                context = context,
                hasStoragePermission = true,
                storageRoot = root,
                sdkInt = Build.VERSION_CODES.Q
            )
            assertEquals(StatusSource.NeedsAccess(AccessReason.ANDROID_10_FALLBACK), android10Fallback)

            // 3. Permission granted on Android 14 (API 34) and dirs do not exist -> Empty
            val emptySource = WhatsAppStatusLocator.locate(
                context = context,
                hasStoragePermission = true,
                storageRoot = root,
                sdkInt = Build.VERSION_CODES.UPSIDE_DOWN_CAKE
            )
            assertEquals(StatusSource.Empty, emptySource)

            // 4. Create readable .Statuses dir -> Direct
            val mediaStatuses = File(root, "Android/media/com.whatsapp/WhatsApp/Media/.Statuses").apply { mkdirs() }
            val directSource = WhatsAppStatusLocator.locate(
                context = context,
                hasStoragePermission = true,
                storageRoot = root,
                sdkInt = Build.VERSION_CODES.UPSIDE_DOWN_CAKE
            )
            assertTrue(directSource is StatusSource.Direct)
            assertEquals(listOf(mediaStatuses), (directSource as StatusSource.Direct).dirs)
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun `resolveFallbackSource differentiates NeedsAccess and Empty cleanly`() {
        assertEquals(
            StatusSource.NeedsAccess(AccessReason.PERMISSION_REQUIRED),
            WhatsAppStatusLocator.resolveFallbackSource(
                hasStoragePermission = false,
                anyCandidateExists = true,
                sdkInt = Build.VERSION_CODES.R
            )
        )
        assertEquals(
            StatusSource.NeedsAccess(AccessReason.FOLDER_UNAVAILABLE),
            WhatsAppStatusLocator.resolveFallbackSource(
                hasStoragePermission = true,
                anyCandidateExists = true,
                sdkInt = Build.VERSION_CODES.R
            )
        )
    }

    @Test
    fun `saf permission check clears stale uri when persisted permission is missing`() {
        val root = createTempDirectory("wa_saf_test").toFile()
        try {
            val prefs = context.getSharedPreferences("cove_whatsapp_status_prefs", Context.MODE_PRIVATE)
            prefs.edit()
                .putString("saf_tree_uri", "content://com.android.externalstorage.documents/tree/primary%3AWhatsApp")
                .putString("saf_status_doc_id", "primary:WhatsApp/Media/.Statuses")
                .commit()

            // No persisted URI permissions in Robolectric ContentResolver -> falls back cleanly
            val source = WhatsAppStatusLocator.locate(
                context = context,
                hasStoragePermission = false,
                storageRoot = root,
                sdkInt = Build.VERSION_CODES.R
            )
            assertEquals(StatusSource.NeedsAccess(AccessReason.PERMISSION_REQUIRED), source)
            assertEquals(null, prefs.getString("saf_tree_uri", null))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun `saveStatus writes atomically to Cove Image, stores whatsapp-status metadata, and blocks duplicates`() = kotlinx.coroutines.test.runTest {
        com.example.api.NetworkModule.applicationContext = context
        val srcDir = createTempDirectory("wa_save_src").toFile()
        val coveBaseDir = createTempDirectory("wa_save_dest").toFile()
        var savedFile: File? = null
        try {
            val statusFile = File(srcDir, "IMG-20261209-WA0001.jpg").apply {
                writeBytes(byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xD9.toByte()))
            }
            val item = WhatsAppStatusItem(
                id = statusFile.absolutePath.hashCode().toLong(),
                key = WhatsAppStatusStore.buildKey(statusFile.name, statusFile.length()),
                fileName = statusFile.name,
                isVideo = false,
                sizeBytes = statusFile.length(),
                lastModified = 1_796_833_200_000L,
                localFilePath = statusFile.absolutePath,
                safDocumentUri = null,
                durationMs = null,
                isSaved = false
            )

            val firstResult = WhatsAppStatusRepository.saveStatus(
                context = context,
                item = item,
                refreshGalleryIndex = false,
                baseDirOverride = coveBaseDir
            )
            assertTrue("Expected Saved but got $firstResult", firstResult is StatusSaveResult.Saved)
            savedFile = (firstResult as StatusSaveResult.Saved).targetFile
            assertTrue(savedFile.exists())
            assertEquals("Cove Image", savedFile.parentFile?.name)
            assertTrue(savedFile.name.startsWith("ستوري واتساب "))
            assertTrue(WhatsAppStatusStore.isSaved(context, item.key))

            val meta = com.example.data.DownloadMetadataStore.get(savedFile.absolutePath, context)
            assertEquals("whatsapp-status", meta?.sourceUrl)

            val duplicateResult = WhatsAppStatusRepository.saveStatus(
                context = context,
                item = item,
                refreshGalleryIndex = false,
                baseDirOverride = coveBaseDir
            )
            assertEquals(StatusSaveResult.AlreadySaved, duplicateResult)
        } finally {
            savedFile?.let {
                com.example.data.DownloadMetadataStore.remove(it.absolutePath, context)
                it.delete()
            }
            coveBaseDir.deleteRecursively()
            srcDir.deleteRecursively()
        }
    }

    @Test
    fun `whatsAppStatusScreen renders core controls and permission state in dark and light themes`() {
        composeRule.setContent {
            CoveTheme(darkTheme = true) {
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                    WhatsAppStatusScreen(
                        hasPermissionState = false,
                        onRequestPermission = {},
                        onBack = {},
                        onOpenGallery = { _, _ -> }
                    )
                }
            }
        }
        composeRule.waitUntil(timeoutMillis = 5_000) {
            composeRule.onAllNodesWithTag("wa_status_permission_btn").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText("ستوريات واتساب").assertIsDisplayed()
        composeRule.onNodeWithTag("wa_status_back_button").assertIsDisplayed()
        composeRule.onNodeWithTag("wa_status_auto_save_switch").assertIsDisplayed()
        composeRule.onNodeWithTag("wa_status_permission_btn").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("wa_status_saf_secondary_btn").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun `whatsAppStatusScreen light theme renders auto-save switch and back button cleanly`() {
        var backClicked = false
        composeRule.setContent {
            CoveTheme(darkTheme = false) {
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                    WhatsAppStatusScreen(
                        hasPermissionState = false,
                        onRequestPermission = {},
                        onBack = { backClicked = true },
                        onOpenGallery = { _, _ -> }
                    )
                }
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithText("ستوريات واتساب").assertIsDisplayed()
        composeRule.onNodeWithTag("wa_status_back_button").performClick()
        assertTrue(backClicked)
    }

    @Test
    fun `statusGridTile corner save button and tile tap callbacks fire properly`() {
        var openCount = 0
        var saveCount = 0
        val sampleItem = WhatsAppStatusItem(
            id = 42L,
            key = "sample_video.mp4|1024",
            fileName = "sample_video.mp4",
            isVideo = true,
            sizeBytes = 1024L,
            lastModified = 1_796_833_200_000L,
            localFilePath = null,
            safDocumentUri = null,
            durationMs = 12_000L,
            isSaved = false
        )
        composeRule.setContent {
            CoveTheme(darkTheme = true) {
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                    StatusGridTile(
                        item = sampleItem,
                        thumbnailPath = null,
                        isSaving = false,
                        onOpen = { openCount++ },
                        onSave = { saveCount++ }
                    )
                }
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("wa_status_save_btn_sample_video.mp4").performClick()
        assertEquals(1, saveCount)
        assertEquals(0, openCount)

        composeRule.onNodeWithTag("wa_status_tile_sample_video.mp4").performClick()
        assertEquals(1, openCount)
    }

    @Test
    fun `toGalleryDownloadItem builds local DownloadItem matching scanDownloadedFiles`() {
        val imageItem = WhatsAppStatusItem(
            id = 100L,
            key = "photo.jpg|500",
            fileName = "photo.jpg",
            isVideo = false,
            sizeBytes = 500L,
            lastModified = 1_796_833_200_000L,
            localFilePath = "/tmp/.Statuses/photo.jpg",
            safDocumentUri = null,
            durationMs = null,
            isSaved = false
        )
        val imageGallery = WhatsAppStatusRepository.toGalleryDownloadItem(imageItem, "/tmp/.Statuses/photo.jpg")
        assertEquals("/tmp/.Statuses/photo.jpg", imageGallery.localUri)
        assertEquals("/tmp/.Statuses/photo.jpg", imageGallery.thumbnailUrl)
        assertFalse(imageGallery.isVideo)
        assertEquals("اكتمل بنجاح", imageGallery.statusText)

        val videoItem = imageItem.copy(id = 101L, fileName = "clip.mp4", isVideo = true)
        val videoGallery = WhatsAppStatusRepository.toGalleryDownloadItem(videoItem, "/tmp/.Statuses/clip.mp4")
        assertEquals("/tmp/.Statuses/clip.mp4", videoGallery.localUri)
        assertEquals(null, videoGallery.thumbnailUrl)
        assertTrue(videoGallery.isVideo)
    }
}


