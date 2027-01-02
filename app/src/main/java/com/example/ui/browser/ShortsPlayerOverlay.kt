package com.example.ui.browser

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.util.LruCache
import androidx.activity.compose.BackHandler
import androidx.annotation.OptIn
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.pager.VerticalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Fullscreen
import androidx.compose.material.icons.rounded.FullscreenExit
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material.icons.rounded.VideoLibrary
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.media3.common.MediaItem
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.SeekParameters
import com.example.R
import com.example.data.VideoDisplaySettings
import com.example.data.VideoShortSegment
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.abs

private data class PlayableShortItem(
    val segment: VideoShortSegment,
    val uri: Uri,
    val videoTitle: String
)

private val shortsPosterCache = object : LruCache<String, Bitmap>(24) {}
private const val SHORTS_DOUBLE_TAP_WINDOW_MS = 280L

private tailrec fun Context.findShortsHostActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findShortsHostActivity()
    else -> null
}

/**
 * Full-screen vertical TikTok/YouTube-Shorts style player combining ALL multi-part video
 * segments in a shuffled random feed with independent color/aspect settings, fullscreen
 * double-tap video skipping, and frame-accurate stitched seek bar.
 */
@OptIn(UnstableApi::class)
@Composable
fun ShortsPlayerOverlay(
    videos: List<GalleryVideoItem>,
    allSegments: List<VideoShortSegment>,
    displaySettings: VideoDisplaySettings = VideoDisplaySettings(),
    onClose: () -> Unit
) {
    val context = LocalContext.current
    val hostView = LocalView.current
    val hostActivity = remember(context) { context.findShortsHostActivity() }
    val primaryColor = MaterialTheme.colorScheme.primary
    val scope = rememberCoroutineScope()

    var isShortsFullscreen by remember { mutableStateOf(false) }

    BackHandler {
        if (isShortsFullscreen) {
            isShortsFullscreen = false
        } else {
            onClose()
        }
    }

    // System bars handling: hide statusBar normally, hide BOTH status+nav bars in Shorts fullscreen
    DisposableEffect(hostActivity, hostView, isShortsFullscreen) {
        val window = hostActivity?.window
        if (window != null) {
            val ctrl = WindowCompat.getInsetsController(window, hostView)
            ctrl.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            if (isShortsFullscreen) {
                ctrl.hide(WindowInsetsCompat.Type.systemBars())
            } else {
                ctrl.hide(WindowInsetsCompat.Type.statusBars())
                ctrl.show(WindowInsetsCompat.Type.navigationBars())
            }
        }
        onDispose { }
    }

    DisposableEffect(hostActivity, hostView) {
        onDispose {
            hostActivity?.window?.let { win ->
                WindowCompat.getInsetsController(win, hostView).show(WindowInsetsCompat.Type.systemBars())
            }
        }
    }

    // Build randomized playable feed from all videos' segments
    val feed = remember(videos, allSegments) {
        val byUri = videos.associateBy { it.uri.toString() }
        val byKey = videos.associateBy { it.key }
        allSegments.mapNotNull { seg ->
            if (seg.validParts.isEmpty()) return@mapNotNull null
            val matched = byUri[seg.videoKey] ?: byKey[seg.videoKey]
            val uri = matched?.uri ?: runCatching {
                Uri.parse(seg.videoKey).takeIf { it.scheme == "content" || it.scheme == "file" }
            }.getOrNull() ?: return@mapNotNull null
            PlayableShortItem(
                segment = seg,
                uri = uri,
                videoTitle = matched?.name ?: seg.title.ifBlank { "Video" }
            )
        }.shuffled()
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
            .zIndex(999f)
            .testTag("shorts_player_overlay")
    ) {
        if (feed.isEmpty()) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(32.dp),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Icon(
                    imageVector = Icons.Rounded.VideoLibrary,
                    contentDescription = null,
                    tint = Color.White.copy(alpha = 0.45f),
                    modifier = Modifier.size(48.dp)
                )
                Text(
                    text = stringResource(R.string.shorts_empty_title),
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                    color = Color.White,
                    modifier = Modifier.padding(top = 14.dp)
                )
                Text(
                    text = stringResource(R.string.shorts_empty_desc),
                    style = MaterialTheme.typography.bodySmall,
                    color = Color.White.copy(alpha = 0.65f),
                    modifier = Modifier.padding(top = 6.dp)
                )
            }
            IconButton(
                onClick = onClose,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .statusBarsPadding()
                    .padding(8.dp)
                    .testTag("shorts_close_button")
            ) {
                Icon(
                    imageVector = Icons.Rounded.Close,
                    contentDescription = stringResource(R.string.action_close),
                    tint = Color.White,
                    modifier = Modifier.size(24.dp)
                )
            }
            return@Box
        }

        // Single shared ExoPlayer with EXACT seeking so short parts & bottom bar never snap back
        val player = remember {
            ExoPlayer.Builder(context).build().apply {
                setSeekParameters(SeekParameters.EXACT)
                playWhenReady = true
            }
        }
        DisposableEffect(player) {
            onDispose { player.release() }
        }

        val pagerState = rememberPagerState(
            initialPage = 0,
            pageCount = { feed.size }
        )

        var activePartIndex by remember { mutableIntStateOf(0) }
        var isPausedByUser by remember { mutableStateOf(false) }
        val lifecycleOwner = LocalLifecycleOwner.current
        DisposableEffect(lifecycleOwner, player) {
            val observer = LifecycleEventObserver { _, event ->
                if (event == Lifecycle.Event.ON_STOP) {
                    if (player.isPlaying || player.playWhenReady) {
                        player.pause()
                        isPausedByUser = true
                    }
                }
            }
            lifecycleOwner.lifecycle.addObserver(observer)
            onDispose {
                lifecycleOwner.lifecycle.removeObserver(observer)
            }
        }
        var showPlayPauseFlash by remember { mutableStateOf(false) }
        var flashTick by remember { mutableIntStateOf(0) }
        var skipFeedbackDir by remember { mutableIntStateOf(0) } // -1 prev, +1 next
        var skipFeedbackTick by remember { mutableIntStateOf(0) }

        // Virtual stitched timeline position [0..totalDurationMs] + async seek guard
        var virtualPosMs by remember { mutableLongStateOf(0L) }
        var isScrubbing by remember { mutableStateOf(false) }
        var scrubFraction by remember { mutableFloatStateOf(0f) }
        var seekGuardTargetAbsMs by remember { mutableStateOf<Long?>(null) }
        var seekGuardUntilMs by remember { mutableLongStateOf(0L) }
        var firstFrameReady by remember { mutableStateOf(false) }

        // Tap / double-tap tracking for fullscreen skip
        var pendingTapSide by remember { mutableIntStateOf(0) }
        var pendingTapTimeMs by remember { mutableLongStateOf(0L) }
        var singleTapJob by remember { mutableStateOf<Job?>(null) }

        val activeItem = feed[pagerState.currentPage.coerceIn(0, feed.lastIndex)]
        val activeTotalMs = remember(activeItem) { activeItem.segment.totalDurationMs.coerceAtLeast(1_000L) }
        val latestActiveItem by rememberUpdatedState(activeItem)
        val latestActiveTotalMs by rememberUpdatedState(activeTotalMs)
        val latestIsScrubbing by rememberUpdatedState(isScrubbing)
        val latestIsPaused by rememberUpdatedState(isPausedByUser)
        val latestIsFullscreen by rememberUpdatedState(isShortsFullscreen)

        val commitVirtualSeek: (Long) -> Unit = { targetVirtRaw ->
            val item = latestActiveItem
            val total = latestActiveTotalMs
            val clampedVirt = targetVirtRaw.coerceIn(0L, (total - 100L).coerceAtLeast(0L))
            val (pIdx, absMs) = item.segment.mapVirtualToPart(clampedVirt)
            activePartIndex = pIdx
            virtualPosMs = clampedVirt
            seekGuardTargetAbsMs = absMs
            seekGuardUntilMs = System.currentTimeMillis() + 1_100L
            player.seekTo(absMs)
            if (!latestIsPaused) {
                player.playWhenReady = true
            }
        }

        // Load media & seek to Part 0 start when user swipes to a new Short
        LaunchedEffect(pagerState.currentPage, feed) {
            val item = feed[pagerState.currentPage.coerceIn(0, feed.lastIndex)]
            val firstPart = item.segment.validParts.firstOrNull() ?: return@LaunchedEffect
            activePartIndex = 0
            isPausedByUser = false
            isScrubbing = false
            firstFrameReady = false
            virtualPosMs = 0L
            seekGuardTargetAbsMs = firstPart.startMs
            seekGuardUntilMs = System.currentTimeMillis() + 1_400L
            player.setMediaItem(MediaItem.fromUri(item.uri), firstPart.startMs)
            player.prepare()
            player.playWhenReady = true
        }

        // Seamless multi-part advancement + loop back to Part 0 (respecting async seek guard!)
        LaunchedEffect(player, pagerState.currentPage) {
            while (true) {
                val item = latestActiveItem
                val parts = item.segment.validParts
                if (parts.isNotEmpty() && !latestIsScrubbing) {
                    val safeIdx = activePartIndex.coerceIn(0, parts.lastIndex)
                    val curPart = parts[safeIdx]
                    val pos = player.currentPosition.coerceAtLeast(0L)
                    val nowMs = System.currentTimeMillis()
                    val guardTarget = seekGuardTargetAbsMs

                    if (guardTarget != null) {
                        if (abs(pos - guardTarget) <= 450L || nowMs >= seekGuardUntilMs) {
                            seekGuardTargetAbsMs = null
                        } else {
                            delay(50L)
                            continue
                        }
                    }

                    if (player.playbackState == ExoPlayer.STATE_READY || player.playbackState == ExoPlayer.STATE_ENDED) {
                        if (pos >= curPart.endMs - 60L || (!player.isPlaying && player.playbackState == ExoPlayer.STATE_ENDED)) {
                            val nextIdx = if (safeIdx + 1 < parts.size) safeIdx + 1 else 0
                            activePartIndex = nextIdx
                            val nextStart = parts[nextIdx].startMs
                            seekGuardTargetAbsMs = nextStart
                            seekGuardUntilMs = nowMs + 1_100L
                            player.seekTo(nextStart)
                            if (!latestIsPaused) {
                                player.playWhenReady = true
                            }
                            virtualPosMs = item.segment.mapPartToVirtual(nextIdx, nextStart)
                        } else if (pos < curPart.startMs - 750L) {
                            // Only gently re-sync if clearly outside current part after seek settled
                            seekGuardTargetAbsMs = curPart.startMs
                            seekGuardUntilMs = nowMs + 1_100L
                            player.seekTo(curPart.startMs)
                            virtualPosMs = item.segment.mapPartToVirtual(safeIdx, curPart.startMs)
                        } else {
                            virtualPosMs = item.segment.mapPartToVirtual(
                                safeIdx,
                                pos.coerceIn(curPart.startMs, curPart.endMs)
                            )
                        }
                    }
                }
                delay(65L)
            }
        }

        LaunchedEffect(flashTick) {
            if (flashTick > 0) {
                showPlayPauseFlash = true
                delay(650L)
                showPlayPauseFlash = false
            }
        }

        LaunchedEffect(skipFeedbackTick) {
            if (skipFeedbackTick > 0) {
                delay(600L)
                skipFeedbackDir = 0
            }
        }

        // Vertical TikTok-style smooth sliding pager
        VerticalPager(
            state = pagerState,
            beyondViewportPageCount = 1,
            modifier = Modifier.fillMaxSize()
        ) { page ->
            val pageItem = feed[page]
            val isCurrentPage = page == pagerState.currentPage

            val posterKey = "${pageItem.uri}_${pageItem.segment.validParts.firstOrNull()?.startMs ?: 0L}"
            var posterBitmap by remember(posterKey) { mutableStateOf(shortsPosterCache.get(posterKey)) }
            LaunchedEffect(posterKey) {
                if (posterBitmap == null) {
                    val loaded = withContext(Dispatchers.IO) {
                        runCatching {
                            val r = MediaMetadataRetriever()
                            try {
                                r.setDataSource(context, pageItem.uri)
                                val startUs = (pageItem.segment.validParts.firstOrNull()?.startMs ?: 0L) * 1000L
                                r.getFrameAtTime(startUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                            } finally {
                                runCatching { r.release() }
                            }
                        }.getOrNull()
                    }
                    if (loaded != null) {
                        shortsPosterCache.put(posterKey, loaded)
                        posterBitmap = loaded
                    }
                }
            }

            BoxWithConstraints(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black)
                    .pointerInput(page, pageItem.segment.id) {
                        awaitEachGesture {
                            val down = awaitFirstDown(requireUnconsumed = false)
                            if (!isCurrentPage) return@awaitEachGesture
                            val touchSlop = viewConfiguration.touchSlop
                            val downTime = System.currentTimeMillis()
                            val downX = down.position.x
                            val side = if (downX < size.width / 2f) -1 else 1
                            var totalDx = 0f
                            var totalDy = 0f
                            var horizontalLocked = false
                            var verticalDetected = false
                            var startVirtMs = 0L

                            while (true) {
                                val event = awaitPointerEvent()
                                val change = event.changes.firstOrNull { it.id == down.id } ?: break
                                if (!change.pressed) {
                                    if (horizontalLocked) {
                                        val targetVirt = (scrubFraction * latestActiveTotalMs.toFloat()).toLong()
                                        commitVirtualSeek(targetVirt)
                                        isScrubbing = false
                                    } else if (!verticalDetected && (System.currentTimeMillis() - downTime) < 420L) {
                                        // Clean tap / fullscreen double-tap handling
                                        if (latestIsFullscreen && feed.size > 1) {
                                            val now = System.currentTimeMillis()
                                            if (pendingTapSide == side && (now - pendingTapTimeMs) <= SHORTS_DOUBLE_TAP_WINDOW_MS) {
                                                singleTapJob?.cancel()
                                                pendingTapSide = 0
                                                pendingTapTimeMs = 0L
                                                val targetPage = if (side > 0) {
                                                    if (pagerState.currentPage < feed.lastIndex) pagerState.currentPage + 1 else 0
                                                } else {
                                                    if (pagerState.currentPage > 0) pagerState.currentPage - 1 else feed.lastIndex
                                                }
                                                skipFeedbackDir = side
                                                skipFeedbackTick++
                                                scope.launch { pagerState.animateScrollToPage(targetPage) }
                                            } else {
                                                pendingTapSide = side
                                                pendingTapTimeMs = now
                                                singleTapJob?.cancel()
                                                singleTapJob = scope.launch {
                                                    delay(SHORTS_DOUBLE_TAP_WINDOW_MS)
                                                    pendingTapSide = 0
                                                    val nextPaused = !isPausedByUser
                                                    isPausedByUser = nextPaused
                                                    player.playWhenReady = !nextPaused
                                                    flashTick++
                                                }
                                            }
                                        } else {
                                            val nextPaused = !isPausedByUser
                                            isPausedByUser = nextPaused
                                            player.playWhenReady = !nextPaused
                                            flashTick++
                                        }
                                    }
                                    break
                                }
                                val delta = change.positionChange()
                                totalDx += delta.x
                                totalDy += delta.y

                                if (!horizontalLocked) {
                                    if (abs(totalDx) > touchSlop && abs(totalDx) > abs(totalDy) * 1.35f) {
                                        horizontalLocked = true
                                        startVirtMs = virtualPosMs
                                        scrubFraction = (startVirtMs.toFloat() / latestActiveTotalMs.toFloat()).coerceIn(0f, 1f)
                                        isScrubbing = true
                                        change.consume()
                                    } else if (abs(totalDy) > touchSlop && abs(totalDy) > abs(totalDx)) {
                                        verticalDetected = true
                                        return@awaitEachGesture
                                    }
                                } else {
                                    change.consume()
                                    val w = size.width.coerceAtLeast(1).toFloat()
                                    val deltaFrac = (totalDx / w) * 0.85f
                                    scrubFraction = ((startVirtMs.toFloat() / latestActiveTotalMs.toFloat()) + deltaFrac)
                                        .coerceIn(0f, 1f)
                                }
                            }
                        }
                    }
            ) {
                if (!isCurrentPage || !firstFrameReady) {
                    posterBitmap?.let { bmp ->
                        if (!bmp.isRecycled) {
                            Image(
                                bitmap = bmp.asImageBitmap(),
                                contentDescription = null,
                                contentScale = ContentScale.Fit,
                                modifier = Modifier.fillMaxSize()
                            )
                        }
                    }
                }

                if (isCurrentPage) {
                    FilteredVideoTextureSurface(
                        player = player,
                        displaySettings = displaySettings,
                        onFirstFrameRendered = { firstFrameReady = true },
                        modifier = Modifier.fillMaxSize()
                    )
                }

                // Subtle bottom readability gradient
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .height(140.dp)
                        .background(
                            Brush.verticalGradient(
                                listOf(Color.Transparent, Color.Black.copy(alpha = 0.65f))
                            )
                        )
                )

                // Minimal caption bottom-left
                Column(
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .then(if (isShortsFullscreen) Modifier else Modifier.navigationBarsPadding())
                        .padding(start = 16.dp, end = 64.dp, bottom = 26.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    if (pageItem.segment.title.isNotBlank()) {
                        Text(
                            text = pageItem.segment.title,
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                            color = Color.White,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    val partCountLabel = if (pageItem.segment.validParts.size > 1) {
                        " · ${pageItem.segment.validParts.size} parça"
                    } else ""
                    Text(
                        text = "${pageItem.videoTitle}$partCountLabel",
                        style = MaterialTheme.typography.labelSmall,
                        color = Color.White.copy(alpha = 0.78f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }

        // Play/Pause brief center feedback on tap
        AnimatedVisibility(
            visible = showPlayPauseFlash || isPausedByUser,
            enter = fadeIn(tween(120)),
            exit = fadeOut(tween(180)),
            modifier = Modifier.align(Alignment.Center)
        ) {
            Surface(
                shape = CircleShape,
                color = Color.Black.copy(alpha = 0.45f),
                modifier = Modifier.size(64.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = if (isPausedByUser) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(34.dp)
                    )
                }
            }
        }

        // Fullscreen double-tap skip indicator (left = previous, right = next)
        AnimatedVisibility(
            visible = skipFeedbackDir != 0,
            enter = fadeIn(tween(90)),
            exit = fadeOut(tween(160)),
            modifier = Modifier
                .align(if (skipFeedbackDir < 0) Alignment.CenterStart else Alignment.CenterEnd)
                .padding(horizontal = 28.dp)
        ) {
            Surface(
                shape = RoundedCornerShape(999.dp),
                color = Color.Black.copy(alpha = 0.62f),
                border = BorderStroke(1.dp, Color.White.copy(alpha = 0.24f))
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Icon(
                        imageVector = if (skipFeedbackDir < 0) Icons.Rounded.SkipPrevious else Icons.Rounded.SkipNext,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(20.dp)
                    )
                    Text(
                        text = stringResource(
                            if (skipFeedbackDir < 0) R.string.shorts_prev else R.string.shorts_next
                        ),
                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                        color = Color.White
                    )
                }
            }
        }

        // Minimal timestamp pill when scrubbing
        AnimatedVisibility(
            visible = isScrubbing,
            enter = fadeIn(tween(80)),
            exit = fadeOut(tween(100)),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .then(if (isShortsFullscreen) Modifier else Modifier.navigationBarsPadding())
                .padding(bottom = 52.dp)
        ) {
            val targetVirtMs = (scrubFraction * activeTotalMs.toFloat()).toLong()
            Surface(
                shape = RoundedCornerShape(999.dp),
                color = Color.Black.copy(alpha = 0.75f),
                border = BorderStroke(1.dp, Color.White.copy(alpha = 0.22f))
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = formatPlayerTime(targetVirtMs),
                        style = MaterialTheme.typography.labelMedium.copy(
                            fontWeight = FontWeight.Bold,
                            fontFeatureSettings = "tnum"
                        ),
                        color = Color.White
                    )
                    Text(
                        text = "/ ${formatPlayerTime(activeTotalMs)}",
                        style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                        color = Color.White.copy(alpha = 0.7f)
                    )
                }
            }
        }

        // Subtle close button top-right
        IconButton(
            onClick = onClose,
            modifier = Modifier
                .align(Alignment.TopEnd)
                .then(if (isShortsFullscreen) Modifier else Modifier.statusBarsPadding())
                .padding(6.dp)
                .testTag("shorts_close_button")
        ) {
            Surface(
                shape = CircleShape,
                color = Color.Black.copy(alpha = 0.35f),
                modifier = Modifier.size(34.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = stringResource(R.string.action_close),
                        tint = Color.White,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
        }

        // Small fullscreen toggle button bottom-right (enables double-tap left/right video skip)
        IconButton(
            onClick = { isShortsFullscreen = !isShortsFullscreen },
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .then(if (isShortsFullscreen) Modifier else Modifier.navigationBarsPadding())
                .padding(end = 8.dp, bottom = 18.dp)
                .testTag("shorts_fullscreen_button")
        ) {
            Surface(
                shape = CircleShape,
                color = Color.Black.copy(alpha = 0.42f),
                border = BorderStroke(1.dp, Color.White.copy(alpha = 0.22f)),
                modifier = Modifier.size(34.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = if (isShortsFullscreen) Icons.Rounded.FullscreenExit else Icons.Rounded.Fullscreen,
                        contentDescription = stringResource(
                            if (isShortsFullscreen) R.string.shorts_exit_fullscreen else R.string.shorts_fullscreen
                        ),
                        tint = Color.White,
                        modifier = Modifier.size(19.dp)
                    )
                }
            }
        }

        // Ultra-thin interactive progress/seek bar along the very bottom (unified gesture so pager never interferes)
        val displayFraction = if (isScrubbing) {
            scrubFraction
        } else {
            (virtualPosMs.toFloat() / activeTotalMs.toFloat()).coerceIn(0f, 1f)
        }
        Box(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .then(if (isShortsFullscreen) Modifier else Modifier.navigationBarsPadding())
                .height(30.dp)
                .pointerInput(activeItem.segment.id, activeTotalMs) {
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        down.consume()
                        val w = size.width.coerceAtLeast(1).toFloat()
                        scrubFraction = (down.position.x / w).coerceIn(0f, 1f)
                        isScrubbing = true

                        while (true) {
                            val event = awaitPointerEvent()
                            val change = event.changes.firstOrNull { it.id == down.id } ?: break
                            change.consume()
                            val curW = size.width.coerceAtLeast(1).toFloat()
                            scrubFraction = (change.position.x / curW).coerceIn(0f, 1f)
                            if (!change.pressed) {
                                val targetVirt = (scrubFraction * latestActiveTotalMs.toFloat()).toLong()
                                commitVirtualSeek(targetVirt)
                                isScrubbing = false
                                break
                            }
                        }
                    }
                }
                .testTag("shorts_bottom_progress_bar"),
            contentAlignment = Alignment.BottomStart
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(if (isScrubbing) 5.dp else 3.dp)
                    .background(Color.White.copy(alpha = 0.28f))
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxHeight()
                        .fillMaxWidth(displayFraction)
                        .background(primaryColor)
                )
            }
        }
    }
}
