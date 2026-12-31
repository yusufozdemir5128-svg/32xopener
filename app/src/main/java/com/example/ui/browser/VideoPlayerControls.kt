package com.example.ui.browser

import android.view.ViewGroup
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.annotation.OptIn
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.FormatListBulleted
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.BookmarkAdd
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.FastForward
import androidx.compose.material.icons.rounded.FastRewind
import androidx.compose.material.icons.rounded.Fullscreen
import androidx.compose.material.icons.rounded.FullscreenExit
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import com.example.R
import kotlinx.coroutines.delay

private const val SEEK_STEP_MS = 5_000L
private const val CONTROLS_HIDE_DELAY_MS = 3_200L
private const val SEEK_FEEDBACK_DELAY_MS = 700L
private val PLAYBACK_SPEEDS = listOf(0.5f, 0.75f, 1.0f, 1.25f, 1.5f, 2.0f)

internal fun formatPlayerTime(ms: Long): String {
    val totalSeconds = (ms.coerceAtLeast(0L)) / 1000L
    val hours = totalSeconds / 3600L
    val minutes = (totalSeconds % 3600L) / 60L
    val seconds = totalSeconds % 60L
    return if (hours > 0L) {
        "%d:%02d:%02d".format(hours, minutes, seconds)
    } else {
        "%02d:%02d".format(minutes, seconds)
    }
}

private fun formatSpeedLabel(speed: Float): String {
    val rounded = if (speed % 1f == 0f) {
        speed.toInt().toString()
    } else {
        speed.toString().trimEnd('0').trimEnd('.')
    }
    return "${rounded}x"
}

@OptIn(UnstableApi::class)
@Composable
internal fun CustomVideoPlayerWithControls(
    player: ExoPlayer,
    videoKey: String,
    isLandscapeFullscreen: Boolean,
    onToggleFullscreen: () -> Unit,
    onControlsVisibilityChanged: (Boolean) -> Unit,
    loadTimestamps: (String) -> List<Long>,
    onSaveTimestamp: (String, Long) -> List<Long>,
    onDeleteTimestamp: (String, Long) -> List<Long>,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val primaryColor = MaterialTheme.colorScheme.primary

    var isPlaying by remember(player) { mutableStateOf(player.isPlaying) }
    var currentPosMs by remember(player) { mutableLongStateOf(player.currentPosition.coerceAtLeast(0L)) }
    var durationMs by remember(player) { mutableLongStateOf(player.duration.takeIf { it > 0L } ?: 0L) }
    var playbackSpeed by remember(player) { mutableFloatStateOf(player.playbackParameters.speed) }

    var controlsVisible by remember(videoKey) { mutableStateOf(true) }
    var interactionTick by remember(videoKey) { mutableIntStateOf(0) }
    var isSeeking by remember(videoKey) { mutableStateOf(false) }
    var seekFraction by remember(videoKey) { mutableFloatStateOf(0f) }

    var showSpeedMenu by remember(videoKey) { mutableStateOf(false) }
    var showTimestampsPanel by remember(videoKey) { mutableStateOf(false) }
    var savedTimestamps by remember(videoKey) { mutableStateOf(loadTimestamps(videoKey)) }

    // Double-tap seek feedback state: -1 left (-5s), +1 right (+5s), 0 hidden
    var seekFeedbackSide by remember(videoKey) { mutableIntStateOf(0) }
    var seekFeedbackAccumMs by remember(videoKey) { mutableLongStateOf(0L) }
    var seekFeedbackTick by remember(videoKey) { mutableIntStateOf(0) }

    BackHandler(enabled = showTimestampsPanel) {
        showTimestampsPanel = false
        interactionTick++
    }

    LaunchedEffect(controlsVisible) {
        onControlsVisibilityChanged(controlsVisible)
    }

    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onIsPlayingChanged(playing: Boolean) {
                isPlaying = playing
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                val dur = player.duration
                if (dur > 0L) durationMs = dur
                currentPosMs = player.currentPosition.coerceAtLeast(0L)
            }

            override fun onEvents(p: Player, events: Player.Events) {
                val dur = p.duration
                if (dur > 0L) durationMs = dur
                if (!isSeeking) {
                    currentPosMs = p.currentPosition.coerceAtLeast(0L)
                }
                isPlaying = p.isPlaying
                playbackSpeed = p.playbackParameters.speed
            }
        }
        player.addListener(listener)
        onDispose {
            player.removeListener(listener)
        }
    }

    LaunchedEffect(player, isPlaying, isSeeking) {
        while (true) {
            if (!isSeeking) {
                currentPosMs = player.currentPosition.coerceAtLeast(0L)
            }
            val dur = player.duration
            if (dur > 0L) durationMs = dur
            if (!isPlaying) break
            delay(250L)
        }
    }

    LaunchedEffect(controlsVisible, isPlaying, showSpeedMenu, showTimestampsPanel, isSeeking, interactionTick) {
        if (controlsVisible && isPlaying && !showSpeedMenu && !showTimestampsPanel && !isSeeking) {
            delay(CONTROLS_HIDE_DELAY_MS)
            controlsVisible = false
        }
    }

    LaunchedEffect(seekFeedbackTick) {
        if (seekFeedbackTick > 0) {
            delay(SEEK_FEEDBACK_DELAY_MS)
            seekFeedbackSide = 0
            seekFeedbackAccumMs = 0L
        }
    }

    val performDoubleTapSeek: (Int) -> Unit = { direction ->
        val rawTarget = player.currentPosition + (direction * SEEK_STEP_MS)
        val maxPos = player.duration.takeIf { it > 0L } ?: Long.MAX_VALUE
        val targetPos = rawTarget.coerceIn(0L, maxPos)
        player.seekTo(targetPos)
        currentPosMs = targetPos
        if (seekFeedbackSide == direction) {
            seekFeedbackAccumMs += SEEK_STEP_MS
        } else {
            seekFeedbackSide = direction
            seekFeedbackAccumMs = SEEK_STEP_MS
        }
        seekFeedbackTick++
    }

    Box(modifier = modifier.fillMaxSize()) {
        // Underlying ExoPlayer surface (zero XML controls, zero dim)
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { ctx ->
                PlayerView(ctx).apply {
                    this.player = player
                    useController = false
                    keepScreenOn = true
                    layoutParams = ViewGroup.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.MATCH_PARENT
                    )
                }
            },
            update = { pv ->
                if (pv.player !== player) pv.player = player
            }
        )

        // Full-screen tap & double-tap gesture detector (completely transparent, zero dim)
        Box(
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(videoKey) {
                    detectTapGestures(
                        onTap = {
                            if (showTimestampsPanel) {
                                showTimestampsPanel = false
                                interactionTick++
                            } else {
                                controlsVisible = !controlsVisible
                                if (controlsVisible) interactionTick++
                            }
                        },
                        onDoubleTap = { offset ->
                            if (offset.x < size.width / 2f) {
                                performDoubleTapSeek(-1)
                            } else {
                                performDoubleTapSeek(1)
                            }
                        }
                    )
                }
        )

        // Double-tap seek feedback badge — left half (-5 sn)
        AnimatedVisibility(
            visible = seekFeedbackSide == -1,
            enter = fadeIn() + scaleIn(initialScale = 0.85f),
            exit = fadeOut() + scaleOut(targetScale = 0.9f),
            modifier = Modifier
                .align(Alignment.CenterStart)
                .padding(start = 32.dp)
        ) {
            SeekFeedbackPill(
                isForward = false,
                seconds = (seekFeedbackAccumMs / 1000L).toInt().coerceAtLeast(5)
            )
        }

        // Double-tap seek feedback badge — right half (+5 sn)
        AnimatedVisibility(
            visible = seekFeedbackSide == 1,
            enter = fadeIn() + scaleIn(initialScale = 0.85f),
            exit = fadeOut() + scaleOut(targetScale = 0.9f),
            modifier = Modifier
                .align(Alignment.CenterEnd)
                .padding(end = 32.dp)
        ) {
            SeekFeedbackPill(
                isForward = true,
                seconds = (seekFeedbackAccumMs / 1000L).toInt().coerceAtLeast(5)
            )
        }

        // Center Play / Pause button ONLY (no scrim, no rewind/forward, no prev/next)
        AnimatedVisibility(
            visible = controlsVisible && !showTimestampsPanel,
            enter = fadeIn() + scaleIn(initialScale = 0.9f),
            exit = fadeOut() + scaleOut(targetScale = 0.92f),
            modifier = Modifier.align(Alignment.Center)
        ) {
            Surface(
                onClick = {
                    if (player.playbackState == Player.STATE_ENDED) {
                        player.seekTo(0L)
                        player.playWhenReady = true
                        player.play()
                    } else if (player.isPlaying) {
                        player.pause()
                    } else {
                        player.play()
                    }
                    interactionTick++
                },
                shape = CircleShape,
                color = Color.Black.copy(alpha = 0.45f),
                border = BorderStroke(1.dp, Color.White.copy(alpha = 0.25f)),
                modifier = Modifier
                    .size(64.dp)
                    .testTag("viewer_play_pause_button")
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                        contentDescription = stringResource(
                            if (isPlaying) R.string.viewer_pause else R.string.viewer_play
                        ),
                        tint = Color.White,
                        modifier = Modifier.size(36.dp)
                    )
                }
            }
        }

        // Compact floating bottom control bar (no full-screen scrim, video remains 100% bright)
        AnimatedVisibility(
            visible = controlsVisible && !showTimestampsPanel,
            enter = fadeIn() + slideInVertically { it / 3 },
            exit = fadeOut() + slideOutVertically { it / 3 },
            modifier = Modifier
                .fillMaxWidth()
                .align(Alignment.BottomCenter)
        ) {
            val displayedPosMs = if (isSeeking && durationMs > 0L) {
                (seekFraction * durationMs).toLong()
            } else {
                currentPosMs
            }
            val sliderValue = if (isSeeking) {
                seekFraction
            } else if (durationMs > 0L) {
                (currentPosMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)
            } else {
                0f
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .then(if (isLandscapeFullscreen) Modifier else Modifier.navigationBarsPadding())
                    .padding(horizontal = 12.dp, vertical = 8.dp)
            ) {
                Slider(
                    value = sliderValue,
                    onValueChange = { fraction ->
                        isSeeking = true
                        seekFraction = fraction
                        interactionTick++
                    },
                    onValueChangeFinished = {
                        if (durationMs > 0L) {
                            val target = (seekFraction * durationMs).toLong().coerceIn(0L, durationMs)
                            player.seekTo(target)
                            currentPosMs = target
                        }
                        isSeeking = false
                        interactionTick++
                    },
                    enabled = durationMs > 0L,
                    colors = SliderDefaults.colors(
                        thumbColor = primaryColor,
                        activeTrackColor = primaryColor,
                        inactiveTrackColor = Color.White.copy(alpha = 0.35f),
                        disabledThumbColor = Color.White.copy(alpha = 0.4f),
                        disabledActiveTrackColor = Color.White.copy(alpha = 0.2f),
                        disabledInactiveTrackColor = Color.White.copy(alpha = 0.2f)
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(32.dp)
                        .testTag("viewer_seek_slider")
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    // Time pill
                    Surface(
                        shape = RoundedCornerShape(999.dp),
                        color = Color.Black.copy(alpha = 0.50f)
                    ) {
                        val timeText = if (durationMs > 0L) {
                            "${formatPlayerTime(displayedPosMs)} / ${formatPlayerTime(durationMs)}"
                        } else {
                            formatPlayerTime(displayedPosMs)
                        }
                        Text(
                            text = timeText,
                            style = MaterialTheme.typography.labelMedium.copy(
                                fontFeatureSettings = "tnum",
                                fontWeight = FontWeight.Medium
                            ),
                            color = Color.White,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                        )
                    }

                    // Action pills on the right: [Timestamps List] [Save Bookmark] [Settings] [Fullscreen]
                    Surface(
                        shape = RoundedCornerShape(999.dp),
                        color = Color.Black.copy(alpha = 0.50f)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            // 1. Saved Timestamps List button (left of Bookmark button)
                            IconButton(
                                onClick = {
                                    savedTimestamps = loadTimestamps(videoKey)
                                    showTimestampsPanel = true
                                    interactionTick++
                                },
                                modifier = Modifier.testTag("viewer_timestamps_list_button")
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Rounded.FormatListBulleted,
                                        contentDescription = stringResource(R.string.viewer_timestamps_list),
                                        tint = Color.White,
                                        modifier = Modifier.size(22.dp)
                                    )
                                    if (savedTimestamps.isNotEmpty()) {
                                        Box(
                                            modifier = Modifier
                                                .align(Alignment.TopEnd)
                                                .clip(CircleShape)
                                                .background(primaryColor)
                                                .padding(horizontal = 4.dp, vertical = 1.dp)
                                        ) {
                                            Text(
                                                text = savedTimestamps.size.coerceAtMost(99).toString(),
                                                color = MaterialTheme.colorScheme.onPrimary,
                                                fontSize = 9.sp,
                                                lineHeight = 10.sp,
                                                fontWeight = FontWeight.Bold
                                            )
                                        }
                                    }
                                }
                            }

                            // 2. Save Timestamp Bookmark button (directly left of Settings)
                            IconButton(
                                onClick = {
                                    val pos = player.currentPosition.coerceAtLeast(0L)
                                    savedTimestamps = onSaveTimestamp(videoKey, pos)
                                    Toast.makeText(
                                        context,
                                        context.getString(
                                            R.string.viewer_timestamp_saved,
                                            formatPlayerTime(pos)
                                        ),
                                        Toast.LENGTH_SHORT
                                    ).show()
                                    interactionTick++
                                },
                                modifier = Modifier.testTag("viewer_save_timestamp_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.BookmarkAdd,
                                    contentDescription = stringResource(R.string.viewer_save_timestamp),
                                    tint = primaryColor,
                                    modifier = Modifier.size(22.dp)
                                )
                            }

                            // 3. Settings button (Playback Speed)
                            Box {
                                IconButton(
                                    onClick = {
                                        showSpeedMenu = true
                                        interactionTick++
                                    },
                                    modifier = Modifier.testTag("viewer_settings_button")
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Settings,
                                        contentDescription = stringResource(R.string.viewer_settings),
                                        tint = Color.White,
                                        modifier = Modifier.size(22.dp)
                                    )
                                }

                                DropdownMenu(
                                    expanded = showSpeedMenu,
                                    onDismissRequest = {
                                        showSpeedMenu = false
                                        interactionTick++
                                    }
                                ) {
                                    Text(
                                        text = stringResource(R.string.viewer_speed_title),
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)
                                    )
                                    PLAYBACK_SPEEDS.forEach { speed ->
                                        val selected = kotlin.math.abs(playbackSpeed - speed) < 0.01f
                                        DropdownMenuItem(
                                            text = {
                                                Text(
                                                    text = formatSpeedLabel(speed),
                                                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                                                    color = if (selected) {
                                                        MaterialTheme.colorScheme.primary
                                                    } else {
                                                        MaterialTheme.colorScheme.onSurface
                                                    }
                                                )
                                            },
                                            trailingIcon = if (selected) {
                                                {
                                                    Icon(
                                                        imageVector = Icons.Rounded.Check,
                                                        contentDescription = null,
                                                        tint = MaterialTheme.colorScheme.primary,
                                                        modifier = Modifier.size(18.dp)
                                                    )
                                                }
                                            } else null,
                                            onClick = {
                                                player.setPlaybackSpeed(speed)
                                                playbackSpeed = speed
                                                showSpeedMenu = false
                                                interactionTick++
                                            }
                                        )
                                    }
                                }
                            }

                            // 4. Fullscreen / Rotate button
                            IconButton(
                                onClick = {
                                    onToggleFullscreen()
                                    interactionTick++
                                },
                                modifier = Modifier.testTag("viewer_fullscreen_button")
                            ) {
                                Icon(
                                    imageVector = if (isLandscapeFullscreen) {
                                        Icons.Rounded.FullscreenExit
                                    } else {
                                        Icons.Rounded.Fullscreen
                                    },
                                    contentDescription = stringResource(
                                        if (isLandscapeFullscreen) {
                                            R.string.viewer_exit_fullscreen
                                        } else {
                                            R.string.viewer_fullscreen
                                        }
                                    ),
                                    tint = Color.White,
                                    modifier = Modifier.size(24.dp)
                                )
                            }
                        }
                    }
                }
            }
        }

        // Transparent tap-to-dismiss layer when the timestamps list is open (keeps video bright)
        if (showTimestampsPanel) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null
                    ) {
                        showTimestampsPanel = false
                        interactionTick++
                    }
            )
        }

        // Modern vertical Saved Timestamps panel (bottom sheet in portrait, right-side panel in landscape)
        if (isLandscapeFullscreen) {
            AnimatedVisibility(
                visible = showTimestampsPanel,
                enter = slideInHorizontally { it } + fadeIn(),
                exit = slideOutHorizontally { it } + fadeOut(),
                modifier = Modifier
                    .align(Alignment.CenterEnd)
                    .fillMaxHeight()
                    .widthIn(min = 260.dp, max = 320.dp)
                    .padding(12.dp)
            ) {
                TimestampsListCard(
                    timestamps = savedTimestamps,
                    durationMs = durationMs,
                    shape = RoundedCornerShape(20.dp),
                    onSelect = { ts ->
                        player.seekTo(ts)
                        currentPosMs = ts
                        showTimestampsPanel = false
                        controlsVisible = true
                        interactionTick++
                    },
                    onDelete = { ts ->
                        savedTimestamps = onDeleteTimestamp(videoKey, ts)
                    },
                    onClose = {
                        showTimestampsPanel = false
                        interactionTick++
                    },
                    modifier = Modifier
                        .fillMaxHeight()
                        .statusBarsPadding()
                )
            }
        } else {
            AnimatedVisibility(
                visible = showTimestampsPanel,
                enter = slideInVertically { it } + fadeIn(),
                exit = slideOutVertically { it } + fadeOut(),
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
            ) {
                TimestampsListCard(
                    timestamps = savedTimestamps,
                    durationMs = durationMs,
                    shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
                    onSelect = { ts ->
                        player.seekTo(ts)
                        currentPosMs = ts
                        showTimestampsPanel = false
                        controlsVisible = true
                        interactionTick++
                    },
                    onDelete = { ts ->
                        savedTimestamps = onDeleteTimestamp(videoKey, ts)
                    },
                    onClose = {
                        showTimestampsPanel = false
                        interactionTick++
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 420.dp)
                        .navigationBarsPadding()
                )
            }
        }
    }
}

@Composable
private fun SeekFeedbackPill(
    isForward: Boolean,
    seconds: Int
) {
    Surface(
        shape = RoundedCornerShape(999.dp),
        color = Color.Black.copy(alpha = 0.55f),
        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.2f))
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Icon(
                imageVector = if (isForward) Icons.Rounded.FastForward else Icons.Rounded.FastRewind,
                contentDescription = null,
                tint = Color.White,
                modifier = Modifier.size(22.dp)
            )
            Text(
                text = if (isForward) "+$seconds sn" else "-$seconds sn",
                style = MaterialTheme.typography.labelLarge.copy(
                    fontWeight = FontWeight.SemiBold,
                    fontFeatureSettings = "tnum"
                ),
                color = Color.White
            )
        }
    }
}

@Composable
private fun TimestampsListCard(
    timestamps: List<Long>,
    durationMs: Long,
    shape: RoundedCornerShape,
    onSelect: (Long) -> Unit,
    onDelete: (Long) -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier
) {
    val primaryColor = MaterialTheme.colorScheme.primary
    val containerColor = Color(0xEE141418)

    Surface(
        shape = shape,
        color = containerColor,
        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.12f)),
        tonalElevation = 8.dp,
        modifier = modifier.testTag("viewer_timestamps_panel")
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            // Header
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 18.dp, end = 6.dp, top = 10.dp, bottom = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Bookmark,
                        contentDescription = null,
                        tint = primaryColor,
                        modifier = Modifier.size(20.dp)
                    )
                    Text(
                        text = stringResource(R.string.viewer_timestamps_list),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = Color.White,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (timestamps.isNotEmpty()) {
                        Surface(
                            shape = RoundedCornerShape(999.dp),
                            color = primaryColor.copy(alpha = 0.22f)
                        ) {
                            Text(
                                text = timestamps.size.toString(),
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontWeight = FontWeight.Bold,
                                    fontFeatureSettings = "tnum"
                                ),
                                color = primaryColor,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                            )
                        }
                    }
                }
                IconButton(
                    onClick = onClose,
                    modifier = Modifier.testTag("viewer_timestamps_close_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = stringResource(R.string.viewer_close),
                        tint = Color.White.copy(alpha = 0.85f)
                    )
                }
            }

            HorizontalDivider(color = Color.White.copy(alpha = 0.08f))

            if (timestamps.isEmpty()) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 24.dp, vertical = 32.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.BookmarkAdd,
                        contentDescription = null,
                        tint = Color.White.copy(alpha = 0.45f),
                        modifier = Modifier.size(34.dp)
                    )
                    Text(
                        text = stringResource(R.string.viewer_timestamps_empty),
                        style = MaterialTheme.typography.bodyMedium,
                        color = Color.White.copy(alpha = 0.7f)
                    )
                }
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxWidth(),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(
                        items = timestamps,
                        key = { it }
                    ) { ts ->
                        val percent = if (durationMs > 0L) {
                            ((ts.toFloat() / durationMs.toFloat()) * 100f).toInt().coerceIn(0, 100)
                        } else {
                            null
                        }
                        Surface(
                            onClick = { onSelect(ts) },
                            shape = RoundedCornerShape(14.dp),
                            color = Color.White.copy(alpha = 0.07f),
                            border = BorderStroke(1.dp, Color.White.copy(alpha = 0.08f)),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("viewer_timestamp_item_$ts")
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(start = 12.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                // Primary-accent time badge
                                Surface(
                                    shape = RoundedCornerShape(10.dp),
                                    color = primaryColor.copy(alpha = 0.2f)
                                ) {
                                    Text(
                                        text = formatPlayerTime(ts),
                                        style = MaterialTheme.typography.labelLarge.copy(
                                            fontWeight = FontWeight.Bold,
                                            fontFeatureSettings = "tnum"
                                        ),
                                        color = primaryColor,
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                                    )
                                }

                                Spacer(modifier = Modifier.width(12.dp))

                                Column(modifier = Modifier.weight(1f)) {
                                    if (percent != null) {
                                        Text(
                                            text = "%$percent",
                                            style = MaterialTheme.typography.bodySmall.copy(
                                                fontFeatureSettings = "tnum"
                                            ),
                                            color = Color.White.copy(alpha = 0.7f)
                                        )
                                    }
                                }

                                Icon(
                                    imageVector = Icons.Rounded.PlayArrow,
                                    contentDescription = stringResource(R.string.viewer_play),
                                    tint = Color.White.copy(alpha = 0.85f),
                                    modifier = Modifier.size(20.dp)
                                )

                                IconButton(
                                    onClick = { onDelete(ts) },
                                    modifier = Modifier.testTag("viewer_delete_timestamp_$ts")
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.DeleteOutline,
                                        contentDescription = stringResource(R.string.viewer_delete_timestamp),
                                        tint = Color.White.copy(alpha = 0.65f),
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
