package com.example.data

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.io.File

@RunWith(AndroidJUnit4::class)
@Config(sdk = [34])
class CancelDownloadRemovalTest {

    @Test
    fun `cancelAndRemoveDownload immediately removes item, clears pending and partial files, and survives disk rescan`() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val repo = DownloadRepository()
        val tempDir = File(app.cacheDir, "cancel_removal_test").apply { mkdirs() }
        val targetFile = File(tempDir, "Media_test_clip.mp4")
        val partFile = PartFiles.workFile(targetFile)

        try {
            val downloadId = 987654321L
            val registered = repo.registerPendingDownload(
                context = app,
                downloadId = downloadId,
                title = "اختبار الإلغاء",
                url = "https://example.com/clip.mp4",
                isVideo = true,
                isAudioOnly = false,
                thumbnailUrl = null,
                preferredPath = targetFile.absolutePath,
                sourceUrl = "https://example.com/post/1"
            )
            partFile.writeBytes(byteArrayOf(1, 2, 3, 4))

            assertTrue(repo.downloadsFlow.value.any { it.id == downloadId })
            assertEquals(targetFile.absolutePath, registered.localUri)
            assertTrue(PendingDownloadStore.get(downloadId, app) != null)
            assertTrue(partFile.exists())

            // Cancel and remove
            repo.cancelAndRemoveDownload(downloadId)

            // Item must disappear immediately from downloadsFlow without waiting for restart
            assertFalse(
                "Cancelled download must be removed from downloadsFlow immediately",
                repo.downloadsFlow.value.any { it.id == downloadId }
            )
            assertNull("PendingDownloadStore must not retain cancelled item", PendingDownloadStore.get(downloadId, app))
            assertFalse("Partial work file must be deleted on cancel", partFile.exists())

            // Rescanning disk must not resurrect the cancelled item
            repo.scanDownloadedFiles()
            assertFalse(
                "scanDownloadedFiles must not restore cancelled download",
                repo.downloadsFlow.value.any { it.id == downloadId }
            )

            // Late worker registration or downloadUrl for the same cancelled id must not re-add it
            repo.registerPendingDownload(
                context = app,
                downloadId = downloadId,
                title = "اختبار الإلغاء",
                url = "https://example.com/clip.mp4",
                isVideo = true,
                isAudioOnly = false,
                preferredPath = targetFile.absolutePath
            )
            assertFalse(
                "Late registerPendingDownload must not re-insert cancelled download",
                repo.downloadsFlow.value.any { it.id == downloadId }
            )

            val threwCancellation = runCatching {
                runBlocking {
                    repo.downloadUrl(
                        context = app,
                        title = "اختبار الإلغاء",
                        url = "https://example.com/clip.mp4",
                        isVideo = true,
                        isAudioOnly = false,
                        taskId = downloadId,
                        outputPathOverride = targetFile.absolutePath
                    )
                }
            }.exceptionOrNull()
            assertTrue(
                "Late downloadUrl for cancelled taskId must abort via CancellationException",
                threwCancellation is CancellationException
            )
            assertFalse(repo.downloadsFlow.value.any { it.id == downloadId })
        } finally {
            PendingDownloadStore.remove(987654321L, app)
            DownloadMetadataStore.remove(targetFile.absolutePath, app)
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun `classifyYoutubeDlNonYouTubeAsVideo distinguishes images from videos across formats`() {
        val repo = DownloadRepository()

        assertFalse(repo.classifyYoutubeDlNonYouTubeAsVideo(ext = "jpg", directUrl = "https://cdn.example.com/pic.jpg"))
        assertFalse(repo.classifyYoutubeDlNonYouTubeAsVideo(ext = "webp", directUrl = "https://cdn.example.com/pic.webp"))
        assertFalse(
            repo.classifyYoutubeDlNonYouTubeAsVideo(
                ext = "",
                directUrl = "https://pbs.twimg.com/media/AbCdEf?format=jpg&name=large",
                hasMediaFormats = false
            )
        )
        assertTrue(
            repo.classifyYoutubeDlNonYouTubeAsVideo(
                ext = "mp4",
                directUrl = "https://cdn.example.com/video.mp4",
                hasMediaFormats = true
            )
        )
        assertTrue(
            repo.classifyYoutubeDlNonYouTubeAsVideo(
                ext = "unknown_video",
                directUrl = "https://cdn.example.com/stream",
                hasMediaFormats = true
            )
        )
    }
}
