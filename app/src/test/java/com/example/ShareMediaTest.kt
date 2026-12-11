package com.example

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.io.File

@RunWith(AndroidJUnit4::class)
@Config(sdk = [34])
class ShareMediaTest {

    @Test
    fun `resolveShareMimeType returns concrete non-wildcard mime types for all media kinds`() {
        assertEquals("video/mp4", resolveShareMimeType(File("clip.mp4"), DownloadedMediaKind.VIDEO))
        assertEquals("video/mp4", resolveShareMimeType(File("CLIP.MP4"), DownloadedMediaKind.VIDEO))
        assertEquals("video/x-matroska", resolveShareMimeType(File("movie.mkv"), DownloadedMediaKind.VIDEO))
        assertEquals("audio/mp4", resolveShareMimeType(File("track.m4a"), DownloadedMediaKind.AUDIO))
        assertEquals("audio/mpeg", resolveShareMimeType(File("song.mp3"), DownloadedMediaKind.AUDIO))
        assertEquals("image/jpeg", resolveShareMimeType(File("photo.jpg"), DownloadedMediaKind.IMAGE))
        assertEquals("image/webp", resolveShareMimeType(File("pic.webp"), DownloadedMediaKind.IMAGE))
        // Fallback when file lacks extension uses concrete default, never wildcard /*
        assertEquals("video/mp4", resolveShareMimeType(File("no_ext_file"), DownloadedMediaKind.VIDEO))
        assertEquals("audio/mp4", resolveShareMimeType(File("no_ext_file"), DownloadedMediaKind.AUDIO))
        assertEquals("image/jpeg", resolveShareMimeType(File("no_ext_file"), DownloadedMediaKind.IMAGE))
    }

    @Test
    fun `buildShareMediaChooserIntent produces readable content uri and typed clipData for video audio and image`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val externalDownloadsDir = File(
            Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
            "Cove/Cove Video"
        ).apply { mkdirs() }

        val videoFile = File(externalDownloadsDir, "Media_170000_تجربة.mp4").apply {
            writeBytes("fake-mp4-bytes".toByteArray())
        }
        val audioFile = File(context.getExternalFilesDir(null), "Cove/Cove Audio/نشيد.m4a").apply {
            parentFile?.mkdirs()
            writeBytes("fake-m4a-bytes".toByteArray())
        }
        val noExtImageFile = File(context.cacheDir, "extensionless_status_photo").apply {
            writeBytes("fake-jpg-bytes".toByteArray())
        }

        try {
            assertShareIntentValid(context, videoFile, "فيديو تجربة", DownloadedMediaKind.VIDEO, "video/mp4", "fake-mp4-bytes")
            assertShareIntentValid(context, audioFile, "نشيد (صوت)", DownloadedMediaKind.AUDIO, "audio/mp4", "fake-m4a-bytes")
            assertShareIntentValid(context, noExtImageFile, "صورة حالة", DownloadedMediaKind.IMAGE, "image/jpeg", "fake-jpg-bytes")
        } finally {
            videoFile.delete()
            audioFile.delete()
            noExtImageFile.delete()
        }
    }

    @Suppress("DEPRECATION")
    private fun assertShareIntentValid(
        context: Context,
        file: File,
        title: String,
        kind: DownloadedMediaKind,
        expectedMime: String,
        expectedPayload: String
    ) {
        val chooser = buildShareMediaChooserIntent(context, file, title, kind)
        assertNotNull("Chooser intent must not be null for ${file.name}", chooser)
        chooser!!

        assertEquals(Intent.ACTION_CHOOSER, chooser.action)
        assertTrue(
            "Chooser must carry FLAG_GRANT_READ_URI_PERMISSION",
            (chooser.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION) != 0
        )
        assertNotNull("Chooser clipData must be populated for cross-app URI grant propagation", chooser.clipData)

        val target = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            chooser.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)
        } else {
            chooser.getParcelableExtra(Intent.EXTRA_INTENT)
        }
        assertNotNull("Chooser must wrap ACTION_SEND intent", target)
        target!!

        assertEquals(Intent.ACTION_SEND, target.action)
        assertEquals(expectedMime, target.type)
        assertFalse("Share intent type must never be a wildcard", target.type.orEmpty().endsWith("/*"))
        assertTrue((target.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION) != 0)
        assertNotNull(target.clipData)
        assertTrue(target.clipData!!.description.hasMimeType(expectedMime))

        val streamUri = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            target.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
        } else {
            target.getParcelableExtra(Intent.EXTRA_STREAM)
        }
        assertNotNull(streamUri)
        assertEquals("Share URI must be content://, never file://", "content", streamUri!!.scheme)
        assertEquals("${context.packageName}.fileprovider", streamUri.authority)
        assertEquals(expectedMime, context.contentResolver.getType(streamUri))

        val readBack = context.contentResolver.openInputStream(streamUri)?.use { it.readBytes().decodeToString() }
        assertEquals(expectedPayload, readBack)
    }
}
