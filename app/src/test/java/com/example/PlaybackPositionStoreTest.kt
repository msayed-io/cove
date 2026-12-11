package com.example

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.example.data.PlaybackPositionStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(sdk = [34])
class PlaybackPositionStoreTest {

    @Test
    fun `persists and restores exact video position across fresh store instances`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val prefs = context.getSharedPreferences("test_playback_positions_1", Context.MODE_PRIVATE)
        prefs.edit().clear().commit()

        val keyFromPath = PlaybackPositionStore.keyForLocalPath("/storage/emulated/0/Download/Cove/Cove Video/clip.mp4")
        val keyFromFileUri = PlaybackPositionStore.keyForLocalPath("file:///storage/emulated/0/Download/Cove/Cove Video/clip.mp4")
        assertEquals(keyFromPath, keyFromFileUri)

        val writerStore = PlaybackPositionStore(prefs)
        writerStore.savePosition(key = keyFromPath, positionMs = 134_500L, durationMs = 300_000L, flushToDisk = true)

        // Simulate app restart with a fresh store reading the same SharedPreferences
        val readerStore = PlaybackPositionStore(prefs)
        assertEquals(134_500L, readerStore.getSavedPosition(keyFromFileUri))
        assertEquals("02:14", PlaybackPositionStore.formatTimestamp(134_500L))
    }

    @Test
    fun `clears saved position when user finishes video or rewinds near start`() {
        val store = PlaybackPositionStore()
        val key = PlaybackPositionStore.keyForOnline("dQw4w9WgXcQ")

        store.savePosition(key, positionMs = 45_000L, durationMs = 120_000L)
        assertEquals(45_000L, store.getSavedPosition(key))

        // Finishing near end clears position so rewatch starts cleanly from 0
        store.savePosition(key, positionMs = 118_000L, durationMs = 120_000L)
        assertEquals(0L, store.getSavedPosition(key))

        // Rewinding below minimum resume threshold clears saved position
        store.savePosition(key, positionMs = 52_000L, durationMs = 120_000L)
        assertEquals(52_000L, store.getSavedPosition(key))
        store.savePosition(key, positionMs = 1_200L, durationMs = 120_000L)
        assertEquals(0L, store.getSavedPosition(key))
    }

    @Test
    fun `enforces LRU bound of MAX_ENTRIES`() {
        val store = PlaybackPositionStore()
        for (i in 0..(PlaybackPositionStore.MAX_ENTRIES + 10)) {
            store.savePosition("online:vid_$i", positionMs = 10_000L + i, durationMs = 120_000L, nowMs = 1000L + i)
        }
        assertEquals(0L, store.getSavedPosition("online:vid_0"))
        assertTrue(store.getSavedPosition("online:vid_${PlaybackPositionStore.MAX_ENTRIES + 10}") > 0L)
    }

    @Test
    fun `playerViewModel formats and clears resume banner on restart`() {
        val store = PlaybackPositionStore()
        val localPath = "/tmp/sample_resume_video.mp4"
        val key = PlaybackPositionStore.keyForLocalPath(localPath)
        store.savePosition(key, positionMs = 75_000L, durationMs = 200_000L)

        val vm = PlayerViewModel(store)
        vm.playLocalFile(android.net.Uri.parse("file://$localPath"), "فيديو تجريبي")

        val banner = vm.resumedBanner.value
        assertEquals(key, banner?.mediaKey)
        assertEquals(75_000L, banner?.positionMs)
        assertEquals("01:15", banner?.formattedTime)

        vm.restartFromBeginning()
        assertEquals(null, vm.resumedBanner.value)
        assertEquals(0L, store.getSavedPosition(key))
    }
}
