package com.example.data

import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(sdk = [34])
class ShareScrapeClassificationTest {

    @Test
    fun `youtube adaptive-only or hls NewPipe streams still classify as video`() {
        val repo = DownloadRepository()

        assertTrue(
            "Adaptive DASH video without muxed streams must still classify as video",
            repo.classifyNewPipeYouTubeAsVideo(
                hasMuxedVideo = false,
                hasAdaptiveVideo = true,
                hasAudio = true,
                hasHls = false
            )
        )
        assertTrue(
            "HLS-only YouTube stream (e.g. Shorts/Live) must classify as video",
            repo.classifyNewPipeYouTubeAsVideo(
                hasMuxedVideo = false,
                hasAdaptiveVideo = false,
                hasAudio = false,
                hasHls = true
            )
        )
        assertTrue(
            "Audio-only YouTube stream must not fall back to image download",
            repo.classifyNewPipeYouTubeAsVideo(
                hasMuxedVideo = false,
                hasAdaptiveVideo = false,
                hasAudio = true,
                hasHls = false
            )
        )
        assertFalse(
            "Empty NewPipe stream set must trigger fallback instead of returning image-only",
            repo.classifyNewPipeYouTubeAsVideo(
                hasMuxedVideo = false,
                hasAdaptiveVideo = false,
                hasAudio = false,
                hasHls = false
            )
        )
    }

    @Test
    fun `extractYouTubeVideoId supports web, mobile, shorts, live, embed, and trailing slashes`() {
        val repo = DownloadRepository()

        assertEquals("dQw4w9WgXcQ", repo.extractYouTubeVideoId("https://youtu.be/dQw4w9WgXcQ?si=abc123"))
        assertEquals("dQw4w9WgXcQ", repo.extractYouTubeVideoId("https://youtu.be/dQw4w9WgXcQ/?si=abc123"))
        assertEquals("dQw4w9WgXcQ", repo.extractYouTubeVideoId("https://www.youtube.com/watch?v=dQw4w9WgXcQ&feature=shared"))
        assertEquals("dQw4w9WgXcQ", repo.extractYouTubeVideoId("https://m.youtube.com/watch?v=dQw4w9WgXcQ"))
        assertEquals("short123XYZ", repo.extractYouTubeVideoId("https://youtube.com/shorts/short123XYZ?si=foo"))
        assertEquals("live987ABC", repo.extractYouTubeVideoId("https://www.youtube.com/live/live987ABC?si=bar"))
        assertEquals("emb456", repo.extractYouTubeVideoId("https://WWW.YouTube.com/embed/emb456"))
        assertNull(repo.extractYouTubeVideoId("https://example.com/watch?v=dQw4w9WgXcQ"))
    }

    @Test
    fun `isDirectFastVideoUrl rejects embed html players and accepts direct streams`() {
        val repo = DownloadRepository()

        assertTrue(repo.isDirectFastVideoUrl("https://cdn.example.com/media/clip.mp4?token=123"))
        assertFalse(repo.isDirectFastVideoUrl("https://www.youtube.com/embed/abc123"))
        assertFalse(repo.isDirectFastVideoUrl("https://player.vimeo.com/video/123.html"))
        assertFalse(repo.isDirectFastVideoUrl("https://example.com/player/index.php"))
        assertFalse(repo.isDirectFastVideoUrl(""))
    }
}
