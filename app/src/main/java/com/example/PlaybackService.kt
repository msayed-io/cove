package com.example

import android.content.Intent
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import com.example.data.PlaybackPositionStore

class PlaybackService : MediaSessionService() {
    private var mediaSession: MediaSession? = null

    override fun onCreate() {
        super.onCreate()
        PlaybackPositionStore.init(this)
        val player = ExoPlayer.Builder(this)
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
                    .setUsage(C.USAGE_MEDIA)
                    .build(),
                true
            )
            .setHandleAudioBecomingNoisy(true)
            .build()

        player.addListener(object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                if (!isPlaying) {
                    savePlayerPosition(player)
                }
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                if (playbackState == Player.STATE_ENDED) {
                    val key = player.currentMediaItem?.mediaId
                    if (!key.isNullOrBlank()) {
                        PlaybackPositionStore.shared.clearPosition(key, flushToDisk = true)
                    }
                }
            }
        })

        mediaSession = MediaSession.Builder(this, player).build()
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? {
        return mediaSession
    }

    override fun onDestroy() {
        mediaSession?.run {
            savePlayerPosition(player)
            player.release()
            release()
            mediaSession = null
        }
        super.onDestroy()
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        val player = mediaSession?.player
        if (player != null) {
            savePlayerPosition(player)
            if (!player.playWhenReady || player.mediaItemCount == 0) {
                stopSelf()
            }
        }
    }

    private fun savePlayerPosition(player: Player) {
        val key = player.currentMediaItem?.mediaId ?: return
        if (key.isBlank()) return
        val state = player.playbackState
        if (state == Player.STATE_ENDED) {
            PlaybackPositionStore.shared.clearPosition(key, flushToDisk = true)
            return
        }
        if (state != Player.STATE_IDLE) {
            PlaybackPositionStore.shared.savePosition(
                key = key,
                positionMs = player.currentPosition.coerceAtLeast(0L),
                durationMs = player.duration,
                flushToDisk = true
            )
        }
    }
}
