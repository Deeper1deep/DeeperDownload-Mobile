@file:OptIn(androidx.media3.common.util.UnstableApi::class)

package com.deeper.download.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.displayCutoutPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.AspectRatio
import androidx.compose.material.icons.filled.BrightnessMedium
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.ClosedCaption
import androidx.compose.material.icons.filled.ClosedCaptionOff
import androidx.compose.material.icons.filled.Forward10
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PictureInPictureAlt
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Replay10
import androidx.compose.material.icons.filled.ScreenRotation
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.C
import androidx.media3.common.PlaybackException
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.Tracks
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import com.deeper.download.R
import com.deeper.download.core.PlaybackLogic
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt

/** What the player screen needs from its activity (window brightness, device volume, PiP, rotation...). */
class PlayerActions(
    val onBack: () -> Unit,
    val onPip: (() -> Unit)?,
    val onRotate: () -> Unit,
    val onOpenExternal: () -> Unit,
    val onPickSubtitle: () -> Unit,
    val onBackgroundPlayChange: (Boolean) -> Unit,
    val getBrightness: () -> Float,
    val setBrightness: (Float) -> Unit,
    val getVolume: () -> Float,
    val setVolume: (Float) -> Unit,
)

private const val SEEK_STEP_MS = 10_000L
private const val SWIPE_SEEK_RANGE_MS = 90_000f

/** The built-in player: video with gestures, or a clean audio screen. All controls work with one hand. */
@Composable
fun PlayerScreen(
    player: Player,
    title: String,
    audioOnly: Boolean,
    inPip: Boolean,
    backgroundPlay: Boolean,
    actions: PlayerActions,
) {
    var isPlaying by remember { mutableStateOf(player.isPlaying) }
    var buffering by remember { mutableStateOf(player.playbackState == Player.STATE_BUFFERING) }
    var error by remember { mutableStateOf<PlaybackException?>(player.playerError) }
    var hasText by remember { mutableStateOf(false) }
    var speed by remember { mutableFloatStateOf(player.playbackParameters.speed) }
    var position by remember { mutableLongStateOf(0L) }
    var duration by remember { mutableLongStateOf(0L) }
    var subsOn by remember { mutableStateOf(!player.trackSelectionParameters.disabledTrackTypes.contains(C.TRACK_TYPE_TEXT)) }

    var controlsVisible by remember { mutableStateOf(true) }
    var locked by remember { mutableStateOf(false) }
    var lockHint by remember { mutableStateOf(false) }
    var resizeMode by remember { mutableStateOf(AspectRatioFrameLayout.RESIZE_MODE_FIT) }
    var scrubbing by remember { mutableStateOf(false) }
    var scrubValue by remember { mutableFloatStateOf(0f) }
    var swipeSeekMs by remember { mutableLongStateOf(-1L) }
    var flash by remember { mutableStateOf<String?>(null) }
    var flashKey by remember { mutableStateOf(0) }
    var levelIcon by remember { mutableStateOf(0) }
    var levelPercent by remember { mutableStateOf(-1) }
    var boosting by remember { mutableStateOf(false) }
    var speedMenu by remember { mutableStateOf(false) }
    var moreMenu by remember { mutableStateOf(false) }

    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onIsPlayingChanged(value: Boolean) { isPlaying = value }
            override fun onPlaybackStateChanged(state: Int) { buffering = state == Player.STATE_BUFFERING }
            override fun onPlayerError(e: PlaybackException) { error = e }
            override fun onTracksChanged(tracks: Tracks) { hasText = tracks.groups.any { it.type == C.TRACK_TYPE_TEXT } }
            override fun onPlaybackParametersChanged(p: PlaybackParameters) { if (!boosting) speed = p.speed }
        }
        player.addListener(listener)
        onDispose { player.removeListener(listener) }
    }
    LaunchedEffect(player) {
        while (true) {
            position = player.currentPosition
            val d = player.duration
            duration = if (d == C.TIME_UNSET || d < 0L) 0L else d
            delay(250)
        }
    }
    // The controls fade away after a few seconds of playing.
    LaunchedEffect(controlsVisible, isPlaying, locked, scrubbing, speedMenu, moreMenu) {
        if (controlsVisible && isPlaying && !scrubbing && !speedMenu && !moreMenu && !audioOnly) {
            delay(4000)
            controlsVisible = false
        }
    }
    LaunchedEffect(lockHint) { if (lockHint) { delay(2500); lockHint = false } }
    LaunchedEffect(flashKey) { if (flash != null) { delay(650); flash = null } }
    LaunchedEffect(levelPercent) { if (levelPercent >= 0) { delay(900); levelPercent = -1 } }

    val liveLocked by rememberUpdatedState(locked)
    val liveInPip by rememberUpdatedState(inPip)
    val liveDuration by rememberUpdatedState(duration)
    val liveControls by rememberUpdatedState(controlsVisible)

    val fg = if (audioOnly) Deeper.colors.textPrimary else Color.White
    val accent = Deeper.colors.primary
    val showControls = audioOnly || controlsVisible

    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        Box(
            Modifier
                .fillMaxSize()
                .background(if (audioOnly) Deeper.colors.background else Color.Black),
        ) {
            if (audioOnly) {
                Column(
                    Modifier.fillMaxSize().statusBarsPadding().padding(horizontal = 32.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    Box(
                        Modifier.size(200.dp).clip(RoundedCornerShape(36.dp)).background(Deeper.colors.primaryContainer),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(Icons.Filled.MusicNote, null, tint = accent, modifier = Modifier.size(96.dp))
                    }
                    Spacer(Modifier.size(28.dp))
                    Text(
                        title,
                        color = fg,
                        fontSize = 20.sp,
                        textAlign = TextAlign.Center,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            } else {
                AndroidView(
                    factory = { ctx ->
                        PlayerView(ctx).apply {
                            useController = false
                            setShowBuffering(PlayerView.SHOW_BUFFERING_NEVER)
                            this.player = player
                        }
                    },
                    update = {
                        it.player = player
                        it.resizeMode = resizeMode
                        it.keepScreenOn = isPlaying
                    },
                    modifier = Modifier.fillMaxSize(),
                )
                // Gestures: tap shows the controls, double tap seeks 10 s (middle: pause), hold = 2x,
                // swipe sideways seeks, swipe up/down on the left changes brightness and on the right the volume.
                Box(
                    Modifier
                        .fillMaxSize()
                        .pointerInput(Unit) {
                            detectTapGestures(
                                onTap = {
                                    if (liveInPip) return@detectTapGestures
                                    if (liveLocked) {
                                        lockHint = !lockHint
                                    } else {
                                        controlsVisible = !liveControls
                                    }
                                },
                                onDoubleTap = { at ->
                                    if (liveLocked || liveInPip) return@detectTapGestures
                                    val third = size.width / 3f
                                    when {
                                        at.x < third -> {
                                            player.seekTo(PlaybackLogic.seekTarget(player.currentPosition, -SEEK_STEP_MS, liveDuration))
                                            flash = "-10"; flashKey++
                                        }
                                        at.x > 2f * third -> {
                                            player.seekTo(PlaybackLogic.seekTarget(player.currentPosition, SEEK_STEP_MS, liveDuration))
                                            flash = "+10"; flashKey++
                                        }
                                        else -> if (player.isPlaying) player.pause() else player.play()
                                    }
                                },
                                onPress = {
                                    if (liveLocked || liveInPip) {
                                        tryAwaitRelease()
                                    } else {
                                        coroutineScope {
                                            val job = launch {
                                                delay(500)
                                                if (player.isPlaying) {
                                                    boosting = true
                                                    player.setPlaybackSpeed(2f)
                                                }
                                            }
                                            tryAwaitRelease()
                                            job.cancel()
                                            if (boosting) {
                                                boosting = false
                                                player.setPlaybackSpeed(speed)
                                            }
                                        }
                                    }
                                },
                            )
                        }
                        .pointerInput(Unit) {
                            var mode = 0 // 0 not decided, 1 seek, 2 brightness, 3 volume
                            var accX = 0f
                            var accY = 0f
                            var startX = 0f
                            var startPos = 0L
                            var startLevel = 0f
                            detectDragGestures(
                                onDragStart = { at ->
                                    mode = 0; accX = 0f; accY = 0f; startX = at.x
                                },
                                onDragEnd = {
                                    if (mode == 1 && swipeSeekMs >= 0L) player.seekTo(swipeSeekMs)
                                    swipeSeekMs = -1L
                                    mode = 0
                                },
                                onDragCancel = { swipeSeekMs = -1L; mode = 0 },
                                onDrag = { change, drag ->
                                    if (liveLocked || liveInPip) return@detectDragGestures
                                    change.consume()
                                    accX += drag.x
                                    accY += drag.y
                                    if (mode == 0 && (abs(accX) > 28f || abs(accY) > 28f)) {
                                        mode = if (abs(accX) > abs(accY)) 1 else if (startX < size.width / 2f) 2 else 3
                                        startPos = player.currentPosition
                                        startLevel = if (mode == 2) actions.getBrightness() else actions.getVolume()
                                    }
                                    when (mode) {
                                        1 -> {
                                            val delta = (PlaybackLogic.swipeFraction(accX, size.width.toFloat()) * SWIPE_SEEK_RANGE_MS).toLong()
                                            swipeSeekMs = PlaybackLogic.seekTarget(startPos, delta, liveDuration)
                                        }
                                        2 -> {
                                            val v = (startLevel - PlaybackLogic.swipeFraction(accY, size.height * 0.8f)).coerceIn(0f, 1f)
                                            actions.setBrightness(v)
                                            levelIcon = 2; levelPercent = (v * 100).roundToInt()
                                        }
                                        3 -> {
                                            val v = (startLevel - PlaybackLogic.swipeFraction(accY, size.height * 0.8f)).coerceIn(0f, 1f)
                                            actions.setVolume(v)
                                            levelIcon = 3; levelPercent = (v * 100).roundToInt()
                                        }
                                    }
                                },
                            )
                        },
                )
            }

            // Short messages in the middle: seek flash, swipe seek, brightness / volume, 2x.
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                val label: String? = when {
                    swipeSeekMs >= 0L -> PlaybackLogic.clock(swipeSeekMs) + " / " + PlaybackLogic.clock(duration)
                    boosting -> "2x"
                    flash != null -> flash
                    else -> null
                }
                if (label != null) {
                    Pill { Text(label, color = Color.White, fontSize = 20.sp) }
                } else if (levelPercent >= 0) {
                    Pill {
                        Icon(if (levelIcon == 2) Icons.Filled.BrightnessMedium else Icons.Filled.VolumeUp, null, tint = Color.White)
                        Spacer(Modifier.width(10.dp))
                        Text("$levelPercent%", color = Color.White, fontSize = 18.sp)
                    }
                } else if (buffering && error == null) {
                    androidx.compose.material3.CircularProgressIndicator(color = accent, strokeWidth = 3.dp)
                }
            }

            // Locked: only an unlock button (after a tap).
            if (locked && !inPip) {
                AnimatedVisibility(
                    visible = lockHint,
                    enter = fadeIn(),
                    exit = fadeOut(),
                    modifier = Modifier.align(Alignment.CenterStart).displayCutoutPadding().padding(start = 24.dp),
                ) {
                    IconButton(
                        onClick = { locked = false; lockHint = false; controlsVisible = true },
                        modifier = Modifier.size(56.dp).clip(CircleShape).background(Color(0x99000000)),
                    ) { Icon(Icons.Filled.Lock, stringResource(R.string.player_unlock), tint = Color.White) }
                }
            }

            AnimatedVisibility(
                visible = showControls && !locked && !inPip,
                enter = fadeIn(),
                exit = fadeOut(),
                modifier = Modifier.fillMaxSize(),
            ) {
                Box(Modifier.fillMaxSize()) {
                    // Top bar
                    Row(
                        Modifier
                            .align(Alignment.TopCenter)
                            .fillMaxWidth()
                            .background(Brush.verticalGradient(listOf(if (audioOnly) Color.Transparent else Color(0xCC000000), Color.Transparent)))
                            .statusBarsPadding()
                            .displayCutoutPadding()
                            .padding(horizontal = 4.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        IconButton(onClick = actions.onBack) {
                            Icon(Icons.Filled.ArrowBack, stringResource(R.string.player_close), tint = fg)
                        }
                        Text(
                            if (audioOnly) "" else title,
                            color = fg,
                            fontSize = 16.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f).padding(horizontal = 4.dp),
                        )
                        if (hasText) {
                            IconButton(onClick = {
                                val params = player.trackSelectionParameters
                                if (subsOn) {
                                    player.trackSelectionParameters = params.buildUpon().setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true).build()
                                    subsOn = false
                                } else {
                                    val builder = params.buildUpon().setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
                                    player.currentTracks.groups.firstOrNull { it.type == C.TRACK_TYPE_TEXT && !it.isSelected }?.let {
                                        builder.setOverrideForType(TrackSelectionOverride(it.mediaTrackGroup, 0))
                                    }
                                    player.trackSelectionParameters = builder.build()
                                    subsOn = true
                                }
                            }) {
                                Icon(
                                    if (subsOn) Icons.Filled.ClosedCaption else Icons.Filled.ClosedCaptionOff,
                                    stringResource(R.string.player_subtitles),
                                    tint = if (subsOn) accent else fg,
                                )
                            }
                        }
                        actions.onPip?.let { pip ->
                            if (!audioOnly) {
                                IconButton(onClick = pip) {
                                    Icon(Icons.Filled.PictureInPictureAlt, stringResource(R.string.player_pip), tint = fg)
                                }
                            }
                        }
                        Box {
                            IconButton(onClick = { moreMenu = true }) {
                                Icon(Icons.Filled.MoreVert, stringResource(R.string.player_more), tint = fg)
                            }
                            DropdownMenu(expanded = moreMenu, onDismissRequest = { moreMenu = false }) {
                                DropdownMenuItem(
                                    text = { Text(stringResource(R.string.player_subtitles_load)) },
                                    onClick = { moreMenu = false; actions.onPickSubtitle() },
                                )
                                if (!audioOnly) {
                                    DropdownMenuItem(
                                        text = { Text(stringResource(R.string.player_background)) },
                                        trailingIcon = { if (backgroundPlay) Icon(Icons.Filled.Check, null) },
                                        onClick = { actions.onBackgroundPlayChange(!backgroundPlay) },
                                    )
                                }
                                DropdownMenuItem(
                                    text = { Text(stringResource(R.string.player_open_external)) },
                                    onClick = { moreMenu = false; actions.onOpenExternal() },
                                )
                            }
                        }
                    }

                    // Middle buttons
                    Row(
                        Modifier.align(if (audioOnly) Alignment.BottomCenter else Alignment.Center)
                            .then(if (audioOnly) Modifier.padding(bottom = 150.dp) else Modifier),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(28.dp),
                    ) {
                        IconButton(
                            onClick = { player.seekTo(PlaybackLogic.seekTarget(player.currentPosition, -SEEK_STEP_MS, duration)) },
                            modifier = Modifier.size(52.dp),
                        ) { Icon(Icons.Filled.Replay10, stringResource(R.string.player_rewind), tint = fg, modifier = Modifier.size(36.dp)) }
                        IconButton(
                            onClick = {
                                if (player.playbackState == Player.STATE_ENDED) player.seekTo(0L)
                                if (player.isPlaying) player.pause() else player.play()
                            },
                            modifier = Modifier.size(72.dp).clip(CircleShape).background(accent),
                        ) {
                            Icon(
                                if (isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                                stringResource(if (isPlaying) R.string.player_pause else R.string.player_play),
                                tint = Deeper.colors.onPrimary,
                                modifier = Modifier.size(42.dp),
                            )
                        }
                        IconButton(
                            onClick = { player.seekTo(PlaybackLogic.seekTarget(player.currentPosition, SEEK_STEP_MS, duration)) },
                            modifier = Modifier.size(52.dp),
                        ) { Icon(Icons.Filled.Forward10, stringResource(R.string.player_forward), tint = fg, modifier = Modifier.size(36.dp)) }
                    }

                    // Bottom bar
                    Column(
                        Modifier
                            .align(Alignment.BottomCenter)
                            .fillMaxWidth()
                            .background(Brush.verticalGradient(listOf(Color.Transparent, if (audioOnly) Color.Transparent else Color(0xCC000000))))
                            .navigationBarsPadding()
                            .displayCutoutPadding()
                            .padding(horizontal = 16.dp, vertical = 8.dp),
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                PlaybackLogic.clock(if (scrubbing) (scrubValue * duration).toLong() else position),
                                color = fg,
                                fontSize = 13.sp,
                            )
                            Slider(
                                value = if (scrubbing) scrubValue else if (duration > 0L) (position.toFloat() / duration).coerceIn(0f, 1f) else 0f,
                                onValueChange = { scrubbing = true; scrubValue = it },
                                onValueChangeFinished = {
                                    if (duration > 0L) player.seekTo((scrubValue * duration).toLong())
                                    scrubbing = false
                                },
                                colors = SliderDefaults.colors(
                                    thumbColor = accent,
                                    activeTrackColor = accent,
                                    inactiveTrackColor = fg.copy(alpha = 0.3f),
                                ),
                                modifier = Modifier.weight(1f).padding(horizontal = 8.dp),
                            )
                            Text(PlaybackLogic.clock(duration), color = fg, fontSize = 13.sp)
                        }
                        Row(
                            Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            if (!audioOnly) {
                                IconButton(onClick = { locked = true; controlsVisible = false; lockHint = true }) {
                                    Icon(Icons.Filled.LockOpen, stringResource(R.string.player_lock), tint = fg)
                                }
                            } else {
                                Spacer(Modifier.size(48.dp))
                            }
                            Box {
                                TextButton(onClick = { speedMenu = true }) {
                                    Icon(Icons.Filled.Speed, null, tint = fg, modifier = Modifier.size(20.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text(PlaybackLogic.speedLabel(speed), color = fg, fontSize = 15.sp)
                                }
                                DropdownMenu(expanded = speedMenu, onDismissRequest = { speedMenu = false }) {
                                    PlaybackLogic.SPEEDS.forEach { s ->
                                        DropdownMenuItem(
                                            text = { Text(PlaybackLogic.speedLabel(s)) },
                                            trailingIcon = { if (abs(s - speed) < 0.001f) Icon(Icons.Filled.Check, null) },
                                            onClick = { speedMenu = false; player.setPlaybackSpeed(s); speed = s },
                                        )
                                    }
                                }
                            }
                            if (!audioOnly) {
                                IconButton(onClick = {
                                    resizeMode = when (resizeMode) {
                                        AspectRatioFrameLayout.RESIZE_MODE_FIT -> AspectRatioFrameLayout.RESIZE_MODE_ZOOM
                                        AspectRatioFrameLayout.RESIZE_MODE_ZOOM -> AspectRatioFrameLayout.RESIZE_MODE_FILL
                                        else -> AspectRatioFrameLayout.RESIZE_MODE_FIT
                                    }
                                    flash = when (resizeMode) {
                                        AspectRatioFrameLayout.RESIZE_MODE_ZOOM -> "Zoom"
                                        AspectRatioFrameLayout.RESIZE_MODE_FILL -> "Stretch"
                                        else -> "Fit"
                                    }
                                    flashKey++
                                }) { Icon(Icons.Filled.AspectRatio, stringResource(R.string.player_aspect), tint = fg) }
                                IconButton(onClick = actions.onRotate) {
                                    Icon(Icons.Filled.ScreenRotation, stringResource(R.string.player_rotate), tint = fg)
                                }
                            } else {
                                Spacer(Modifier.size(48.dp))
                            }
                        }
                    }
                }
            }

            error?.let {
                Column(
                    Modifier.fillMaxSize().background(if (audioOnly) Deeper.colors.background else Color.Black).padding(32.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    Text(stringResource(R.string.player_error), color = fg, fontSize = 18.sp, textAlign = TextAlign.Center)
                    Spacer(Modifier.size(20.dp))
                    Button(onClick = actions.onOpenExternal) { Text(stringResource(R.string.player_open_external)) }
                    TextButton(onClick = actions.onBack) { Text(stringResource(R.string.player_close), color = fg) }
                }
            }
        }
    }
}

@Composable
private fun Pill(content: @Composable () -> Unit) {
    Row(
        Modifier.clip(RoundedCornerShape(24.dp)).background(Color(0xAA000000)).padding(horizontal = 20.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) { content() }
}
