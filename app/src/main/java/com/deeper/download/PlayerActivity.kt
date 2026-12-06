@file:OptIn(androidx.media3.common.util.UnstableApi::class)

package com.deeper.download

import android.app.PictureInPictureParams
import android.content.Context
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.OpenableColumns
import android.provider.Settings
import android.util.Rational
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.lifecycleScope
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.MimeTypes
import androidx.media3.common.Player
import com.deeper.download.core.PlaybackLogic
import com.deeper.download.platform.PlaybackHub
import com.deeper.download.platform.PlaybackService
import com.deeper.download.ui.DeeperTheme
import com.deeper.download.ui.PlayerActions
import com.deeper.download.ui.PlayerScreen
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/**
 * The built-in player for finished downloads: video with gestures, picture-in-picture and
 * saved position, or audio with a notification so it keeps playing in the background.
 */
class PlayerActivity : ComponentActivity() {
    private lateinit var player: Player
    private var title by mutableStateOf("")
    private var audioOnly by mutableStateOf(false)
    private var inPip by mutableStateOf(false)
    private var backgroundPlay by mutableStateOf(false)
    private var currentUri: String? = null

    private val settingsPrefs by lazy { getSharedPreferences("player", Context.MODE_PRIVATE) }
    private val positionPrefs by lazy { getSharedPreferences("player_positions", Context.MODE_PRIVATE) }

    private val subtitlePicker = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) addSubtitle(uri)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        if (Build.VERSION.SDK_INT >= 28) {
            val attrs = window.attributes
            attrs.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            window.attributes = attrs
        }
        player = PlaybackHub.player(this)
        backgroundPlay = settingsPrefs.getBoolean("background", false)
        if (!handleIntent(intent)) {
            finish()
            return
        }
        runCatching { startService(Intent(this, PlaybackService::class.java)) }
        addOnPictureInPictureModeChangedListener { info -> inPip = info.isInPictureInPictureMode }

        val pipAvailable = Build.VERSION.SDK_INT >= 26 &&
            packageManager.hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE)
        val actions = PlayerActions(
            onBack = { finish() },
            onPip = if (pipAvailable) ({ enterPip() }) else null,
            onRotate = { rotate() },
            onOpenExternal = { openExternal() },
            onPickSubtitle = { subtitlePicker.launch(arrayOf("*/*")) },
            onBackgroundPlayChange = { on ->
                backgroundPlay = on
                settingsPrefs.edit().putBoolean("background", on).apply()
            },
            getBrightness = { brightness() },
            setBrightness = { setBrightness(it) },
            getVolume = { volume() },
            setVolume = { setVolume(it) },
        )
        setContent {
            BackHandler { finish() }
            DeeperTheme {
                PlayerScreen(
                    player = player,
                    title = title,
                    audioOnly = audioOnly,
                    inPip = inPip,
                    backgroundPlay = backgroundPlay,
                    actions = actions,
                )
            }
        }
        // Remember where the viewer is, so the next open continues from there.
        lifecycleScope.launch {
            while (isActive) {
                delay(5_000)
                if (player.isPlaying) savePosition()
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIntent(intent)
    }

    /** Loads the file named by [intent]. False when there is nothing to play. */
    private fun handleIntent(intent: Intent?): Boolean {
        val uri = intent?.dataString ?: return false
        title = intent.getStringExtra(EXTRA_TITLE).orEmpty()
        audioOnly = intent.getBooleanExtra(EXTRA_AUDIO, false)
        applySystemBars()
        if (uri == currentUri && player.mediaItemCount > 0) return true
        savePosition()
        currentUri = uri
        val item = MediaItem.Builder()
            .setUri(uri)
            .setMediaMetadata(MediaMetadata.Builder().setTitle(title).build())
            .build()
        val start = positionPrefs.getLong(POS_PREFIX + uri, 0L)
        player.setMediaItem(item, start)
        player.prepare()
        player.playWhenReady = true
        return true
    }

    private fun applySystemBars() {
        val controller = WindowInsetsControllerCompat(window, window.decorView)
        controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        if (audioOnly) controller.show(WindowInsetsCompat.Type.systemBars()) else controller.hide(WindowInsetsCompat.Type.systemBars())
    }

    override fun onStart() {
        super.onStart()
        PlaybackHub.screenVisible = true
    }

    override fun onStop() {
        super.onStop()
        PlaybackHub.screenVisible = false
        savePosition()
        if (Build.VERSION.SDK_INT >= 24 && isInPictureInPictureMode) {
            // The little window was closed.
            player.pause()
            finishAndRemoveTask()
            return
        }
        if (!audioOnly && !backgroundPlay && !isChangingConfigurations) player.pause()
    }

    override fun onDestroy() {
        savePosition()
        if (isFinishing) {
            PlaybackHub.screenVisible = false
            val keepPlaying = audioOnly && player.isPlaying
            if (!keepPlaying) {
                player.stop()
                player.clearMediaItems()
                runCatching { stopService(Intent(this, PlaybackService::class.java)) }
            }
        }
        super.onDestroy()
    }

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        if (!audioOnly && player.isPlaying) enterPip()
    }

    private fun enterPip() {
        if (audioOnly || Build.VERSION.SDK_INT < 26) return
        if (!packageManager.hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE)) return
        val size = (player as? androidx.media3.exoplayer.ExoPlayer)?.videoSize
        var ratio = if (size != null && size.width > 0 && size.height > 0) size.width.toFloat() / size.height else 16f / 9f
        ratio = ratio.coerceIn(0.45f, 2.3f)
        val params = PictureInPictureParams.Builder()
            .setAspectRatio(Rational((ratio * 1000).roundToInt(), 1000))
            .build()
        runCatching { enterPictureInPictureMode(params) }
    }

    private fun rotate() {
        requestedOrientation = if (resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE) {
            ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT
        } else {
            ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        }
    }

    private fun openExternal() {
        val uri = currentUri ?: return
        player.pause()
        val view = Intent(Intent.ACTION_VIEW)
            .setDataAndType(Uri.parse(uri), if (audioOnly) "audio/*" else "video/*")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        runCatching { startActivity(Intent.createChooser(view, null)) }
    }

    private fun savePosition() {
        val uri = currentUri ?: return
        if (player.mediaItemCount == 0) return
        val duration = player.duration
        val start = PlaybackLogic.resumeStartMs(player.currentPosition, if (duration == C.TIME_UNSET) 0L else duration)
        val edit = positionPrefs.edit()
        if (positionPrefs.all.size > 400) edit.clear()
        if (duration != C.TIME_UNSET && PlaybackLogic.shouldRemember(duration) && start > 0L) {
            edit.putLong(POS_PREFIX + uri, start)
        } else {
            edit.remove(POS_PREFIX + uri)
        }
        edit.apply()
    }

    private fun addSubtitle(uri: Uri) {
        val current = player.currentMediaItem ?: return
        val name = runCatching {
            contentResolver.query(uri, null, null, null, null)?.use { c ->
                val index = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (index >= 0 && c.moveToFirst()) c.getString(index) else null
            }
        }.getOrNull() ?: uri.lastPathSegment.orEmpty()
        val mime = when {
            name.endsWith(".vtt", ignoreCase = true) -> MimeTypes.TEXT_VTT
            name.endsWith(".ssa", ignoreCase = true) || name.endsWith(".ass", ignoreCase = true) -> MimeTypes.TEXT_SSA
            else -> MimeTypes.APPLICATION_SUBRIP
        }
        val subtitle = MediaItem.SubtitleConfiguration.Builder(uri)
            .setMimeType(mime)
            .setSelectionFlags(C.SELECTION_FLAG_DEFAULT)
            .build()
        val position = player.currentPosition
        val wasPlaying = player.playWhenReady
        player.setMediaItem(current.buildUpon().setSubtitleConfigurations(listOf(subtitle)).build(), position)
        player.prepare()
        player.playWhenReady = wasPlaying
        player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
            .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
            .build()
    }

    private fun brightness(): Float {
        val set = window.attributes.screenBrightness
        if (set >= 0f) return set
        val system = runCatching { Settings.System.getInt(contentResolver, Settings.System.SCREEN_BRIGHTNESS) }.getOrDefault(128)
        return (system / 255f).coerceIn(0f, 1f)
    }

    private fun setBrightness(value: Float) {
        val attrs = window.attributes
        attrs.screenBrightness = value.coerceIn(0.02f, 1f)
        window.attributes = attrs
    }

    private fun volume(): Float {
        val audio = getSystemService(Context.AUDIO_SERVICE) as AudioManager
        val max = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
        return audio.getStreamVolume(AudioManager.STREAM_MUSIC).toFloat() / max
    }

    private fun setVolume(value: Float) {
        val audio = getSystemService(Context.AUDIO_SERVICE) as AudioManager
        val max = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
        audio.setStreamVolume(AudioManager.STREAM_MUSIC, (value.coerceIn(0f, 1f) * max).roundToInt(), 0)
    }

    companion object {
        const val EXTRA_TITLE = "deeper.player.title"
        const val EXTRA_AUDIO = "deeper.player.audio"
        private const val POS_PREFIX = "pos:"

        /** The intent that opens [uri] in the player. */
        fun intent(context: Context, uri: Uri, title: String, audio: Boolean): Intent =
            Intent(context, PlayerActivity::class.java)
                .setData(uri)
                .putExtra(EXTRA_TITLE, title)
                .putExtra(EXTRA_AUDIO, audio)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
    }
}
