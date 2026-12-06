@file:OptIn(androidx.media3.common.util.UnstableApi::class)

package com.deeper.download.platform

import android.app.PendingIntent
import android.content.Intent
import android.os.Handler
import android.os.Looper
import androidx.media3.common.Player
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import com.deeper.download.PlayerActivity

/**
 * Keeps sound playing when the player screen is closed or the phone is locked, with a
 * notification (play, pause, seek) and lock-screen controls. Stops itself a while after
 * playback pauses with the screen closed.
 */
class PlaybackService : MediaSessionService() {
    private var session: MediaSession? = null
    private val handler = Handler(Looper.getMainLooper())
    private val stopIfIdle = Runnable {
        val p = session?.player
        if (!PlaybackHub.screenVisible && (p == null || !p.isPlaying)) stopSelf()
    }
    private val listener = object : Player.Listener {
        override fun onIsPlayingChanged(isPlaying: Boolean) {
            handler.removeCallbacks(stopIfIdle)
            if (!isPlaying && !PlaybackHub.screenVisible) handler.postDelayed(stopIfIdle, IDLE_STOP_MS)
        }
    }

    override fun onCreate() {
        super.onCreate()
        val player = PlaybackHub.player(this)
        player.addListener(listener)
        val open = PendingIntent.getActivity(
            this,
            0,
            Intent(this, PlayerActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        session = MediaSession.Builder(this, player).setSessionActivity(open).build()
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = session

    override fun onTaskRemoved(rootIntent: Intent?) {
        val p = session?.player
        if (p == null || !p.playWhenReady || p.mediaItemCount == 0) stopSelf()
    }

    override fun onDestroy() {
        handler.removeCallbacks(stopIfIdle)
        session?.player?.removeListener(listener)
        session?.release()
        session = null
        PlaybackHub.release()
        super.onDestroy()
    }

    private companion object {
        const val IDLE_STOP_MS = 5 * 60 * 1000L
    }
}
