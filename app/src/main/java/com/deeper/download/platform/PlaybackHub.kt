@file:OptIn(androidx.media3.common.util.UnstableApi::class)

package com.deeper.download.platform

import android.content.Context
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.exoplayer.ExoPlayer

/**
 * Owns the one player of the built-in player screen. The screen and the background
 * service (notification, lock-screen controls) share it, so sound keeps going when the
 * screen is closed.
 */
object PlaybackHub {
    @Volatile
    private var player: ExoPlayer? = null

    /** True while the player screen is on screen; the service only stops itself when it is not. */
    @Volatile
    var screenVisible: Boolean = false

    fun player(context: Context): ExoPlayer {
        player?.let { return it }
        return synchronized(this) {
            player ?: build(context.applicationContext).also { player = it }
        }
    }

    private fun build(context: Context): ExoPlayer =
        ExoPlayer.Builder(context)
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(C.USAGE_MEDIA)
                    .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
                    .build(),
                true,
            )
            .setHandleAudioBecomingNoisy(true)
            .setSeekBackIncrementMs(10_000L)
            .setSeekForwardIncrementMs(10_000L)
            .setWakeMode(C.WAKE_MODE_LOCAL)
            .build()

    /** Stops playback and frees the player. A later [player] call builds a fresh one. */
    fun release() {
        synchronized(this) {
            player?.let {
                runCatching { it.stop() }
                runCatching { it.release() }
            }
            player = null
        }
    }
}
