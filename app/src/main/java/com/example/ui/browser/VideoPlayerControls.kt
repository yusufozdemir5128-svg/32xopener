package com.example.ui.browser

import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.util.LruCache
import android.view.ViewGroup
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.annotation.OptIn
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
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
import androidx.compose.material.icons.rounded.ContentCut
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.FastForward
import androidx.compose.material.icons.rounded.FastRewind
import androidx.compose.material.icons.rounded.Fullscreen
import androidx.compose.material.icons.rounded.FullscreenExit
import androidx.compose.material.icons.rounded.Movie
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
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import com.example.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.abs
import kotlin.math.roundToInt

private const val SEEK_REWIND_STEP_MS = 5_000L
private const val SEEK_FORWARD_STEP_MS = 10_000L
private const val DOUBLE_TAP_WINDOW_MS = 300L
private const val MULTI_TAP_STREAK_WINDOW_MS = 850L
private const val CONTROLS_HIDE_DELAY_MS = 3_200L
private const val SEEK_FEEDBACK_DELAY_MS = 950L
private val PLAYBACK_SPEEDS = listOf(0.5f, 0.75f, 1.0f, 1.25f, 1.5f, 2.0f)

private val PREVIEW_CARD_WIDTH = 168.dp
private val PREVIEW_CARD_HEIGHT = 96.dp
private val SWIPE_EDGE_EXCLUSION = 24.dp

private enum class ScrubSource {
    NONE,
    SLIDER,
    SWIPE
}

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

private fun formatDeltaTime(deltaMs: Long): String {
    val sign = if (deltaMs >= 0L) "+" else "-"
    return "$sign${formatPlayerTime(abs(deltaMs))}"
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
    loadShorts: (String) -> List<com.example.data.VideoShortSegment> = { emptyList() },
    onSaveShort: (com.example.data.VideoShortSegment) -> List<com.example.data.VideoShortSegment> = { emptyList() },
    onDeleteShort: (String, String) -> List<com.example.data.VideoShortSegment> = { _, _ -> emptyList() },
    displaySettings: com.example.data.VideoDisplaySettings = com.example.data.VideoDisplaySettings(),
    modifier: Modifier = Modifier,
    localVideoUri: Uri? = null,
    previewPlayerFactory: (() -> ExoPlayer?)? = null
) {
    val context = LocalContext.current
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    val primaryColor = MaterialTheme.colorScheme.primary

    var isPlaying by remember(player) { mutableStateOf(player.isPlaying) }
    var currentPosMs by remember(player) { mutableLongStateOf(player.currentPosition.coerceAtLeast(0L)) }
    var durationMs by remember(player) { mutableLongStateOf(player.duration.takeIf { it > 0L } ?: 0L) }
    var playbackSpeed by remember(player) { mutableFloatStateOf(player.playbackParameters.speed) }

    var controlsVisible by remember(videoKey) { mutableStateOf(true) }
    var interactionTick by remember(videoKey) { mutableIntStateOf(0) }

    // Deferred scrub state (slider OR horizontal swipe — main player never seeks until finger lifts)
    var isSeeking by remember(videoKey) { mutableStateOf(false) }
    var scrubSource by remember(videoKey) { mutableStateOf(ScrubSource.NONE) }
    var seekFraction by remember(videoKey) { mutableFloatStateOf(0f) }
    var seekTargetMs by remember(videoKey) { mutableLongStateOf(0L) }
    var seekOriginMs by remember(videoKey) { mutableLongStateOf(0L) }

    var showSpeedMenu by remember(videoKey) { mutableStateOf(false) }
    var showTimestampsPanel by remember(videoKey) { mutableStateOf(false) }
    var showSegmentsPanel by remember(videoKey) { mutableStateOf(false) }
    var savedTimestamps by remember(videoKey) { mutableStateOf(loadTimestamps(videoKey)) }
    var savedSegments by remember(videoKey) { mutableStateOf(loadShorts(videoKey)) }

    // YouTube-style multi-tap streak state:
    // Left half: 2nd tap = -5s, each extra tap = -5s
    // Right half: 2nd tap = +10s, each extra tap = +10s
    var seekFeedbackSide by remember(videoKey) { mutableIntStateOf(0) }
    var seekFeedbackAccumMs by remember(videoKey) { mutableLongStateOf(0L) }
    var seekFeedbackTick by remember(videoKey) { mutableIntStateOf(0) }
    var lastStreakTapMs by remember(videoKey) { mutableLongStateOf(0L) }
    var streakTargetPosMs by remember(videoKey) { mutableLongStateOf(0L) }
    var pendingTapSide by remember(videoKey) { mutableIntStateOf(0) }
    var pendingTapTimeMs by remember(videoKey) { mutableLongStateOf(0L) }
    var singleTapToggleJob by remember(videoKey) { mutableStateOf<Job?>(null) }

    // Frame preview backing resources (pre-warmed in background so preview window opens instantly)
    val retrieverLock = remember(localVideoUri) { Any() }
    var localRetriever by remember(localVideoUri) { mutableStateOf<MediaMetadataRetriever?>(null) }
    var localRetrieverReleased by remember(localVideoUri) { mutableStateOf(false) }
    val localThumbCache = remember(videoKey) { LruCache<Long, Bitmap>(24) }
    var localPreviewBitmap by remember(videoKey) { mutableStateOf<Bitmap?>(null) }
    var localPreviewLoading by remember(videoKey) { mutableStateOf(false) }

    var previewPlayer by remember(videoKey) { mutableStateOf<ExoPlayer?>(null) }
    var previewPlayerReady by remember(videoKey) { mutableStateOf(false) }

    val latestDurationMs by rememberUpdatedState(durationMs)
    val latestShowTimestamps by rememberUpdatedState(showTimestampsPanel || showSegmentsPanel)
    val latestShowSpeedMenu by rememberUpdatedState(showSpeedMenu)
    val latestPreviewFactory by rememberUpdatedState(previewPlayerFactory)

    // Pre-warm MediaMetadataRetriever for local videos on IO right after opening
    LaunchedEffect(localVideoUri) {
        val uri = localVideoUri ?: return@LaunchedEffect
        withContext(Dispatchers.IO) {
            runCatching {
                synchronized(retrieverLock) {
                    if (!localRetrieverReleased && localRetriever == null) {
                        localRetriever = MediaMetadataRetriever().apply {
                            setDataSource(context, uri)
                        }
                    }
                }
            }
        }
    }

    DisposableEffect(localVideoUri) {
        onDispose {
            localRetrieverReleased = true
            localThumbCache.evictAll()
            val toRelease = synchronized(retrieverLock) {
                val r = localRetriever
                localRetriever = null
                r
            }
            if (toRelease != null) {
                runCatching { toRelease.release() }
            }
        }
    }

    DisposableEffect(videoKey) {
        onDispose {
            singleTapToggleJob?.cancel()
            previewPlayer?.release()
            previewPlayer = null
        }
    }

    // Pre-warm muted paused preview ExoPlayer shortly after playback starts (never delays initial video start)
    LaunchedEffect(videoKey, localVideoUri) {
        if (localVideoUri != null || previewPlayer != null) return@LaunchedEffect
        delay(650L)
        if (previewPlayer == null) {
            val created = runCatching { latestPreviewFactory?.invoke() }.getOrNull()
            if (created != null) {
                created.addListener(object : Player.Listener {
                    override fun onRenderedFirstFrame() {
                        previewPlayerReady = true
                    }
                })
                previewPlayer = created
            }
        }
    }

    // Also ensure previewPlayer exists immediately if user scrubs before the 650ms pre-warm fires
    LaunchedEffect(isSeeking, localVideoUri, videoKey) {
        if (isSeeking && localVideoUri == null && previewPlayer == null) {
            val created = runCatching { latestPreviewFactory?.invoke() }.getOrNull()
            if (created != null) {
                created.addListener(object : Player.Listener {
                    override fun onRenderedFirstFrame() {
                        previewPlayerReady = true
                    }
                })
                previewPlayer = created
            }
        }
    }

    // Fast cached thumbnail decode for local video URI (0ms delay on cache hit or initial scrub)
    val thumbBucketStepMs = remember(durationMs) {
        if (durationMs > 0L) (durationMs / 120L).coerceIn(500L, 10_000L) else 1_000L
    }
    val localScrubBucket = seekTargetMs / thumbBucketStepMs
    LaunchedEffect(isSeeking, localScrubBucket, localVideoUri) {
        val uri = localVideoUri ?: return@LaunchedEffect
        if (!isSeeking) {
            localPreviewLoading = false
            return@LaunchedEffect
        }
        val cached = localThumbCache.get(localScrubBucket)
        if (cached != null && !cached.isRecycled) {
            localPreviewBitmap = cached
            localPreviewLoading = false
            return@LaunchedEffect
        }
        localPreviewLoading = localPreviewBitmap == null
        val requestedMs = seekTargetMs.coerceAtLeast(0L)
        val bmp = withContext(Dispatchers.IO) {
            runCatching {
                val retriever = synchronized(retrieverLock) {
                    if (localRetrieverReleased) return@runCatching null
                    localRetriever ?: MediaMetadataRetriever().also {
                        it.setDataSource(context, uri)
                        localRetriever = it
                    }
                }
                synchronized(retrieverLock) {
                    if (localRetrieverReleased || localRetriever !== retriever) return@runCatching null
                    val timeUs = requestedMs * 1000L
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
                        retriever.getScaledFrameAtTime(
                            timeUs,
                            MediaMetadataRetriever.OPTION_CLOSEST_SYNC,
                            256,
                            144
                        )
                    } else {
                        retriever.getFrameAtTime(
                            timeUs,
                            MediaMetadataRetriever.OPTION_CLOSEST_SYNC
                        )
                    }
                }
            }.getOrNull()
        }
        if (bmp != null) {
            localThumbCache.put(localScrubBucket, bmp)
            if (isSeeking) {
                localPreviewBitmap = bmp
            }
        }
        localPreviewLoading = false
    }

    // Responsive seek for remote/offline preview ExoPlayer (instant initial seek, light 25ms throttle while dragging)
    val remoteBucketStepMs = remember(durationMs) {
        if (durationMs > 0L) (durationMs / 160L).coerceIn(250L, 4_000L) else 500L
    }
    val remoteScrubBucket = seekTargetMs / remoteBucketStepMs
    LaunchedEffect(isSeeking, remoteScrubBucket, previewPlayer) {
        val pp = previewPlayer ?: return@LaunchedEffect
        if (!isSeeking) return@LaunchedEffect
        runCatching {
            pp.seekTo(seekTargetMs.coerceAtLeast(0L))
        }
        delay(25L)
    }

    BackHandler(enabled = showTimestampsPanel || showSegmentsPanel) {
        showTimestampsPanel = false
        showSegmentsPanel = false
        interactionTick++
    }

    LaunchedEffect(controlsVisible, isSeeking) {
        onControlsVisibilityChanged(controlsVisible && !isSeeking)
    }

    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onIsPlayingChanged(playing: Boolean) {
                isPlaying = playing
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                val dur = player.duration
                if (dur > 0L) durationMs = dur
                if (!isSeeking) {
                    currentPosMs = player.currentPosition.coerceAtLeast(0L)
                }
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

    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner, player) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) {
                if (player.isPlaying || player.playWhenReady) {
                    player.pause()
                    isPlaying = false
                }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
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

    val performStreakSeek: (Int) -> Unit = { direction ->
        val stepMs = if (direction < 0) SEEK_REWIND_STEP_MS else SEEK_FORWARD_STEP_MS
        val maxPos = player.duration.takeIf { it > 0L } ?: Long.MAX_VALUE
        val now = System.currentTimeMillis()
        val continuingStreak = seekFeedbackSide == direction &&
            (now - lastStreakTapMs) <= MULTI_TAP_STREAK_WINDOW_MS
        val basePos = if (continuingStreak) streakTargetPosMs else player.currentPosition.coerceAtLeast(0L)
        val targetPos = (basePos + (direction * stepMs)).coerceIn(0L, maxPos)
        player.seekTo(targetPos)
        currentPosMs = targetPos
        streakTargetPosMs = targetPos
        lastStreakTapMs = now
        if (continuingStreak) {
            seekFeedbackAccumMs += stepMs
        } else {
            seekFeedbackSide = direction
            seekFeedbackAccumMs = stepMs
        }
        seekFeedbackTick++
    }

    val commitScrubSeek: () -> Unit = {
        val dur = durationMs
        if (dur > 0L) {
            val target = seekTargetMs.coerceIn(0L, dur)
            player.seekTo(target)
            currentPosMs = target
        }
        isSeeking = false
        scrubSource = ScrubSource.NONE
        interactionTick++
    }

    val edgeExclusionPx = remember(density) { with(density) { SWIPE_EDGE_EXCLUSION.toPx() } }

    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        val containerWidthPx = with(density) { maxWidth.toPx() }.coerceAtLeast(1f)

        // Underlying ExoPlayer TextureView surface with real-time color grading & custom aspect ratio
        FilteredVideoTextureSurface(
            player = player,
            displaySettings = displaySettings,
            modifier = Modifier.fillMaxSize()
        )

        // Full-screen gesture layer: YouTube-style multi-tap streak + horizontal swipe-to-scrub
        Box(
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(videoKey) {
                    val touchSlop = viewConfiguration.touchSlop
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        val downPos = down.position
                        val downTime = System.currentTimeMillis()
                        val side = if (downPos.x < size.width / 2f) -1 else 1
                        val nearSystemEdge = downPos.x < edgeExclusionPx ||
                            downPos.x > size.width - edgeExclusionPx

                        var pointerId = down.id
                        var totalDx = 0f
                        var totalDy = 0f
                        var draggingHorizontal = false
                        var draggingVertical = false
                        var cancelled = false
                        var startPosMs = 0L

                        while (true) {
                            val event = awaitPointerEvent()
                            val change = event.changes.firstOrNull { it.id == pointerId } ?: break
                            if (!change.pressed) {
                                break
                            }
                            if (change.isConsumed && !draggingHorizontal) {
                                cancelled = true
                                break
                            }
                            val delta = change.positionChange()
                            totalDx += delta.x
                            totalDy += delta.y

                            if (!draggingHorizontal && !draggingVertical) {
                                val canScrub = !nearSystemEdge &&
                                    !latestShowTimestamps &&
                                    !latestShowSpeedMenu &&
                                    latestDurationMs > 0L
                                if (canScrub && abs(totalDx) > touchSlop && abs(totalDx) > abs(totalDy) * 1.25f) {
                                    draggingHorizontal = true
                                    singleTapToggleJob?.cancel()
                                    pendingTapSide = 0
                                    pendingTapTimeMs = 0L
                                    startPosMs = player.currentPosition.coerceAtLeast(0L)
                                    seekOriginMs = startPosMs
                                    seekTargetMs = startPosMs
                                    seekFraction = (startPosMs.toFloat() / latestDurationMs.toFloat()).coerceIn(0f, 1f)
                                    isSeeking = true
                                    scrubSource = ScrubSource.SWIPE
                                } else if (abs(totalDy) > touchSlop && abs(totalDy) > abs(totalDx)) {
                                    draggingVertical = true
                                }
                            }

                            if (draggingHorizontal) {
                                change.consume()
                                val dur = latestDurationMs
                                if (dur > 0L) {
                                    // Half-screen swipe (center -> edge) scrubs ~30% of total video duration
                                    // (full screen width ≈ 66% of video duration, ~20x faster than before)
                                    val rangeMs = (dur * 0.66f).toLong().coerceAtLeast(1_000L)
                                    val offsetMs = ((totalDx / size.width.toFloat().coerceAtLeast(1f)) * rangeMs).toLong()
                                    val target = (startPosMs + offsetMs).coerceIn(0L, dur)
                                    seekTargetMs = target
                                    seekFraction = (target.toFloat() / dur.toFloat()).coerceIn(0f, 1f)
                                }
                            }
                        }

                        if (draggingHorizontal) {
                            if (cancelled) {
                                isSeeking = false
                                scrubSource = ScrubSource.NONE
                            } else {
                                commitScrubSeek()
                            }
                        } else if (!draggingVertical && !cancelled) {
                            val elapsed = System.currentTimeMillis() - downTime
                            if (elapsed < 450L) {
                                if (latestShowTimestamps) {
                                    singleTapToggleJob?.cancel()
                                    pendingTapSide = 0
                                    showTimestampsPanel = false
                                    interactionTick++
                                } else {
                                    val now = System.currentTimeMillis()
                                    val activeStreakSameSide = seekFeedbackSide == side &&
                                        (now - lastStreakTapMs) <= MULTI_TAP_STREAK_WINDOW_MS
                                    val secondTapSameSide = pendingTapSide == side &&
                                        (now - pendingTapTimeMs) <= DOUBLE_TAP_WINDOW_MS

                                    if (activeStreakSameSide || secondTapSameSide) {
                                        singleTapToggleJob?.cancel()
                                        pendingTapSide = 0
                                        pendingTapTimeMs = 0L
                                        performStreakSeek(side)
                                    } else {
                                        pendingTapSide = side
                                        pendingTapTimeMs = now
                                        singleTapToggleJob?.cancel()
                                        singleTapToggleJob = scope.launch {
                                            delay(DOUBLE_TAP_WINDOW_MS)
                                            pendingTapSide = 0
                                            controlsVisible = !controlsVisible
                                            if (controlsVisible) interactionTick++
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
        )

        // Multi-tap seek feedback badge — left half (-5 / -10 / -15...)
        AnimatedVisibility(
            visible = seekFeedbackSide == -1 && !isSeeking,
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

        // Multi-tap seek feedback badge — right half (+10 / +20 / +30...)
        AnimatedVisibility(
            visible = seekFeedbackSide == 1 && !isSeeking,
            enter = fadeIn() + scaleIn(initialScale = 0.85f),
            exit = fadeOut() + scaleOut(targetScale = 0.9f),
            modifier = Modifier
                .align(Alignment.CenterEnd)
                .padding(end = 32.dp)
        ) {
            SeekFeedbackPill(
                isForward = true,
                seconds = (seekFeedbackAccumMs / 1000L).toInt().coerceAtLeast(10)
            )
        }

        // Center Play / Pause button ONLY (no scrim, hidden while actively scrubbing)
        AnimatedVisibility(
            visible = controlsVisible && !showTimestampsPanel && !isSeeking,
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

        // YouTube-style floating scrub preview card (snappy open for BOTH timeline slider drag & horizontal swipe)
        AnimatedVisibility(
            visible = isSeeking && durationMs > 0L,
            enter = fadeIn(animationSpec = tween(durationMillis = 70)),
            exit = fadeOut(animationSpec = tween(durationMillis = 90)),
            modifier = Modifier
                .fillMaxSize()
        ) {
            val previewWidthPx = with(density) { PREVIEW_CARD_WIDTH.toPx() }
            val edgeMarginPx = with(density) { 12.dp.toPx() }
            val targetOffsetX = if (scrubSource == ScrubSource.SLIDER) {
                val trackCenterPx = edgeMarginPx + seekFraction * (containerWidthPx - 2f * edgeMarginPx)
                val maxLeft = (containerWidthPx - previewWidthPx - edgeMarginPx).coerceAtLeast(edgeMarginPx)
                (trackCenterPx - previewWidthPx / 2f).coerceIn(edgeMarginPx, maxLeft)
            } else {
                ((containerWidthPx - previewWidthPx) / 2f).coerceAtLeast(0f)
            }
            val bottomPadding = if (scrubSource == ScrubSource.SLIDER) {
                if (isLandscapeFullscreen) 96.dp else 132.dp
            } else {
                0.dp
            }
            val alignModifier = if (scrubSource == ScrubSource.SLIDER) {
                Modifier
                    .align(Alignment.BottomStart)
                    .padding(bottom = bottomPadding)
                    .offset { IntOffset(targetOffsetX.roundToInt(), 0) }
            } else {
                Modifier.align(Alignment.Center)
            }

            Box(modifier = Modifier.fillMaxSize()) {
                ScrubPreviewCard(
                    targetMs = seekTargetMs,
                    originMs = seekOriginMs,
                    durationMs = durationMs,
                    localBitmap = if (localVideoUri != null) localPreviewBitmap else null,
                    previewPlayer = if (localVideoUri == null) previewPlayer else null,
                    previewPlayerReady = previewPlayerReady,
                    primaryColor = primaryColor,
                    modifier = alignModifier
                )
            }
        }

        // Compact floating bottom control bar (also revealed during horizontal swipe so user sees timeline scrub)
        AnimatedVisibility(
            visible = (controlsVisible || isSeeking) && !showTimestampsPanel,
            enter = fadeIn() + slideInVertically { it / 3 },
            exit = fadeOut() + slideOutVertically { it / 3 },
            modifier = Modifier
                .fillMaxWidth()
                .align(Alignment.BottomCenter)
        ) {
            val displayedPosMs = if (isSeeking && durationMs > 0L) {
                seekTargetMs.coerceIn(0L, durationMs)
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
                        val dur = durationMs
                        if (dur > 0L) {
                            if (!isSeeking) {
                                seekOriginMs = player.currentPosition.coerceAtLeast(0L)
                                isSeeking = true
                                scrubSource = ScrubSource.SLIDER
                            }
                            seekFraction = fraction.coerceIn(0f, 1f)
                            seekTargetMs = (seekFraction * dur).toLong().coerceIn(0L, dur)
                        }
                        interactionTick++
                    },
                    onValueChangeFinished = {
                        commitScrubSeek()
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
                            // 0. Shorts Segments Editor button (left of Timestamps List)
                            IconButton(
                                onClick = {
                                    savedSegments = loadShorts(videoKey)
                                    showTimestampsPanel = false
                                    showSegmentsPanel = true
                                    interactionTick++
                                },
                                modifier = Modifier.testTag("viewer_segments_button")
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        imageVector = Icons.Rounded.ContentCut,
                                        contentDescription = stringResource(R.string.shorts_editor_title),
                                        tint = Color.White,
                                        modifier = Modifier.size(21.dp)
                                    )
                                    if (savedSegments.isNotEmpty()) {
                                        Box(
                                            modifier = Modifier
                                                .align(Alignment.TopEnd)
                                                .clip(CircleShape)
                                                .background(primaryColor)
                                                .padding(horizontal = 4.dp, vertical = 1.dp)
                                        ) {
                                            Text(
                                                text = savedSegments.size.coerceAtMost(99).toString(),
                                                color = MaterialTheme.colorScheme.onPrimary,
                                                fontSize = 9.sp,
                                                lineHeight = 10.sp,
                                                fontWeight = FontWeight.Bold
                                            )
                                        }
                                    }
                                }
                            }

                            // 1. Saved Timestamps List button (left of Bookmark button)
                            IconButton(
                                onClick = {
                                    savedTimestamps = loadTimestamps(videoKey)
                                    showSegmentsPanel = false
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

        // Transparent tap-to-dismiss layer when the Shorts segments panel is open (keeps video bright)
        if (showSegmentsPanel) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null
                    ) {
                        showSegmentsPanel = false
                        interactionTick++
                    }
            )
        }

        // Modern multi-part Shorts segments editor (bottom sheet in portrait, right-side panel in landscape)
        if (isLandscapeFullscreen) {
            AnimatedVisibility(
                visible = showSegmentsPanel,
                enter = slideInHorizontally { it } + fadeIn(),
                exit = slideOutHorizontally { it } + fadeOut(),
                modifier = Modifier
                    .align(Alignment.CenterEnd)
                    .fillMaxHeight()
                    .widthIn(min = 320.dp, max = 380.dp)
                    .padding(12.dp)
            ) {
                VideoSegmentsEditorCard(
                    videoKey = videoKey,
                    segments = savedSegments,
                    currentPositionProvider = { player.currentPosition.coerceAtLeast(0L) },
                    durationMs = durationMs,
                    shape = RoundedCornerShape(20.dp),
                    onSaveSegment = { seg ->
                        savedSegments = onSaveShort(seg)
                        Toast.makeText(
                            context,
                            context.getString(R.string.shorts_editor_saved_toast),
                            Toast.LENGTH_SHORT
                        ).show()
                    },
                    onDeleteSegment = { segId ->
                        savedSegments = onDeleteShort(videoKey, segId)
                    },
                    onPreviewSegment = { seg ->
                        seg.validParts.firstOrNull()?.let { p ->
                            player.seekTo(p.startMs)
                            currentPosMs = p.startMs
                            showSegmentsPanel = false
                            controlsVisible = true
                            interactionTick++
                        }
                    },
                    onClose = {
                        showSegmentsPanel = false
                        interactionTick++
                    },
                    modifier = Modifier
                        .fillMaxHeight()
                        .statusBarsPadding()
                        .imePadding()
                )
            }
        } else {
            AnimatedVisibility(
                visible = showSegmentsPanel,
                enter = slideInVertically { it } + fadeIn(),
                exit = slideOutVertically { it } + fadeOut(),
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .imePadding()
            ) {
                VideoSegmentsEditorCard(
                    videoKey = videoKey,
                    segments = savedSegments,
                    currentPositionProvider = { player.currentPosition.coerceAtLeast(0L) },
                    durationMs = durationMs,
                    shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
                    onSaveSegment = { seg ->
                        savedSegments = onSaveShort(seg)
                        Toast.makeText(
                            context,
                            context.getString(R.string.shorts_editor_saved_toast),
                            Toast.LENGTH_SHORT
                        ).show()
                    },
                    onDeleteSegment = { segId ->
                        savedSegments = onDeleteShort(videoKey, segId)
                    },
                    onPreviewSegment = { seg ->
                        seg.validParts.firstOrNull()?.let { p ->
                            player.seekTo(p.startMs)
                            currentPosMs = p.startMs
                            showSegmentsPanel = false
                            controlsVisible = true
                            interactionTick++
                        }
                    },
                    onClose = {
                        showSegmentsPanel = false
                        interactionTick++
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 480.dp)
                        .navigationBarsPadding()
                )
            }
        }
    }
}

@OptIn(UnstableApi::class)
@Composable
private fun ScrubPreviewCard(
    targetMs: Long,
    originMs: Long,
    durationMs: Long,
    localBitmap: Bitmap?,
    previewPlayer: ExoPlayer?,
    previewPlayerReady: Boolean,
    primaryColor: Color,
    modifier: Modifier = Modifier
) {
    val deltaMs = targetMs - originMs
    val progress = if (durationMs > 0L) (targetMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f) else 0f

    Column(
        modifier = modifier
            .width(PREVIEW_CARD_WIDTH)
            .testTag("viewer_scrub_preview_card"),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Surface(
            shape = RoundedCornerShape(12.dp),
            color = Color(0xFF101014),
            border = BorderStroke(1.5.dp, Color.White.copy(alpha = 0.85f)),
            shadowElevation = 10.dp,
            modifier = Modifier
                .width(PREVIEW_CARD_WIDTH)
                .height(PREVIEW_CARD_HEIGHT)
        ) {
            Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center
            ) {
                // Dark fallback placeholder shown until first frame arrives
                Icon(
                    imageVector = Icons.Rounded.Movie,
                    contentDescription = null,
                    tint = Color.White.copy(alpha = 0.35f),
                    modifier = Modifier.size(30.dp)
                )

                if (localBitmap != null && !localBitmap.isRecycled) {
                    val imgBitmap = remember(localBitmap) { localBitmap.asImageBitmap() }
                    Image(
                        bitmap = imgBitmap,
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                } else if (previewPlayer != null) {
                    AndroidView(
                        modifier = Modifier
                            .fillMaxSize()
                            .alpha(if (previewPlayerReady) 1f else 0f),
                        factory = { ctx ->
                            PlayerView(ctx).apply {
                                useController = false
                                resizeMode = AspectRatioFrameLayout.RESIZE_MODE_ZOOM
                                player = previewPlayer
                                layoutParams = ViewGroup.LayoutParams(
                                    ViewGroup.LayoutParams.MATCH_PARENT,
                                    ViewGroup.LayoutParams.MATCH_PARENT
                                )
                            }
                        },
                        update = { pv ->
                            if (pv.player !== previewPlayer) {
                                pv.player = previewPlayer
                            }
                        }
                    )
                }

                // Thin theme-colored progress indicator along bottom edge of thumbnail
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .fillMaxWidth()
                        .height(3.dp)
                        .background(Color.White.copy(alpha = 0.25f))
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxHeight()
                            .fillMaxWidth(progress)
                            .background(primaryColor)
                    )
                }
            }
        }

        // Timestamp + relative delta pill
        Surface(
            shape = RoundedCornerShape(999.dp),
            color = Color.Black.copy(alpha = 0.78f),
            border = BorderStroke(1.dp, Color.White.copy(alpha = 0.18f))
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    text = formatPlayerTime(targetMs),
                    style = MaterialTheme.typography.labelMedium.copy(
                        fontWeight = FontWeight.Bold,
                        fontFeatureSettings = "tnum"
                    ),
                    color = Color.White
                )
                if (abs(deltaMs) >= 1_000L) {
                    Text(
                        text = formatDeltaTime(deltaMs),
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontWeight = FontWeight.SemiBold,
                            fontFeatureSettings = "tnum"
                        ),
                        color = primaryColor
                    )
                }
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
