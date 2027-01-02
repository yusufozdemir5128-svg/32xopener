package com.example.ui.browser

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.ActivityInfo
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import android.widget.Toast
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.activity.compose.BackHandler
import androidx.annotation.OptIn
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.sp
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import androidx.media3.common.MediaItem
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.SeekParameters
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import android.webkit.CookieManager
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.media3.datasource.DefaultHttpDataSource
import com.example.R
import com.example.downloads.LocalViewerTarget
import com.example.downloads.Media3DownloadInfra
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private tailrec fun Context.findHostActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findHostActivity()
    else -> null
}

@OptIn(UnstableApi::class)
@Composable
fun LocalMediaViewerOverlay(
    target: LocalViewerTarget,
    onClose: () -> Unit,
    onOpenUrlInBrowser: (String) -> Unit = {},
    loadTimestamps: (String) -> List<Long> = { emptyList() },
    onSaveTimestamp: (String, Long) -> List<Long> = { _, _ -> emptyList() },
    onDeleteTimestamp: (String, Long) -> List<Long> = { _, _ -> emptyList() },
    loadShorts: (String) -> List<com.example.data.VideoShortSegment> = { emptyList() },
    onSaveShort: (com.example.data.VideoShortSegment) -> List<com.example.data.VideoShortSegment> = { emptyList() },
    onDeleteShort: (String, String) -> List<com.example.data.VideoShortSegment> = { _, _ -> emptyList() },
    videoDisplaySettings: com.example.data.VideoDisplaySettings = com.example.data.VideoDisplaySettings()
) {
    val isVideoTarget = target is LocalViewerTarget.VideoUri ||
        target is LocalViewerTarget.RemoteVideo ||
        target is LocalViewerTarget.Media3Offline
    val hostContext = LocalContext.current
    val hostView = LocalView.current
    val hostActivity = remember(hostContext) { hostContext.findHostActivity() }
    val originalOrientation = remember(hostActivity) {
        hostActivity?.requestedOrientation ?: ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
    }
    var isLandscapeFullscreen by remember(target) { mutableStateOf(false) }
    var topBarVisible by remember(target) { mutableStateOf(true) }

    DisposableEffect(isVideoTarget, isLandscapeFullscreen, hostActivity, hostView) {
        val window = hostActivity?.window
        if (isVideoTarget && hostActivity != null && window != null) {
            val insetsController = WindowCompat.getInsetsController(window, hostView)
            if (isLandscapeFullscreen) {
                hostActivity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                insetsController.systemBarsBehavior =
                    WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                insetsController.hide(WindowInsetsCompat.Type.systemBars())
            } else {
                hostActivity.requestedOrientation = originalOrientation
                insetsController.show(WindowInsetsCompat.Type.systemBars())
            }
        }
        onDispose { }
    }

    DisposableEffect(hostActivity, hostView) {
        onDispose {
            if (hostActivity != null) {
                hostActivity.requestedOrientation = originalOrientation
                hostActivity.window?.let { win ->
                    WindowCompat.getInsetsController(win, hostView)
                        .show(WindowInsetsCompat.Type.systemBars())
                }
            }
        }
    }

    BackHandler {
        if (isLandscapeFullscreen) {
            isLandscapeFullscreen = false
        } else {
            onClose()
        }
    }

    val playerPaddingModifier = Modifier.fillMaxSize()

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
            .zIndex(998f)
    ) {
        when (target) {
            is LocalViewerTarget.VideoUri -> {
                val context = LocalContext.current
                val player = remember(target.uri) {
                    ExoPlayer.Builder(context).build().apply {
                        setMediaItem(MediaItem.fromUri(target.uri))
                        prepare()
                        playWhenReady = true
                    }
                }
                DisposableEffect(player) {
                    onDispose { player.release() }
                }
                CustomVideoPlayerWithControls(
                    player = player,
                    videoKey = target.uri.toString(),
                    isLandscapeFullscreen = isLandscapeFullscreen,
                    onToggleFullscreen = { isLandscapeFullscreen = !isLandscapeFullscreen },
                    onControlsVisibilityChanged = { topBarVisible = it },
                    loadTimestamps = loadTimestamps,
                    onSaveTimestamp = onSaveTimestamp,
                    onDeleteTimestamp = onDeleteTimestamp,
                    loadShorts = loadShorts,
                    onSaveShort = onSaveShort,
                    onDeleteShort = onDeleteShort,
                    displaySettings = videoDisplaySettings,
                    localVideoUri = target.uri,
                    modifier = playerPaddingModifier
                )
            }
            is LocalViewerTarget.RemoteVideo -> {
                val context = LocalContext.current
                val remotePlayerBuilder = remember(target.url, target.pageUrl, target.userAgent, target.mimeType) {
                    { previewMode: Boolean ->
                        val cookies = runCatching { CookieManager.getInstance().getCookie(target.url) }.getOrNull()
                        val headers = HashMap<String, String>()
                        if (!target.userAgent.isNullOrBlank()) headers["User-Agent"] = target.userAgent
                        if (!cookies.isNullOrBlank()) headers["Cookie"] = cookies
                        if (target.pageUrl.isNotBlank()) headers["Referer"] = target.pageUrl
                        val httpFactory = DefaultHttpDataSource.Factory()
                            .setAllowCrossProtocolRedirects(true)
                            .setDefaultRequestProperties(headers)
                        val mediaItem = MediaItem.Builder()
                            .setUri(target.url)
                            .apply {
                                if (target.mimeType.isNotBlank()) setMimeType(target.mimeType)
                            }
                            .build()
                        val builder = ExoPlayer.Builder(context)
                            .setMediaSourceFactory(DefaultMediaSourceFactory(httpFactory))
                        if (previewMode) {
                            builder.setLoadControl(
                                DefaultLoadControl.Builder()
                                    .setBufferDurationsMs(1_500, 3_000, 250, 500)
                                    .build()
                            )
                        }
                        builder.build()
                            .apply {
                                setMediaItem(mediaItem)
                                if (previewMode) {
                                    volume = 0f
                                    playWhenReady = false
                                    setSeekParameters(SeekParameters.CLOSEST_SYNC)
                                } else {
                                    playWhenReady = true
                                }
                                prepare()
                            }
                    }
                }
                val player = remember(target.url) { remotePlayerBuilder(false) }
                DisposableEffect(player) {
                    onDispose { player.release() }
                }
                CustomVideoPlayerWithControls(
                    player = player,
                    videoKey = target.url,
                    isLandscapeFullscreen = isLandscapeFullscreen,
                    onToggleFullscreen = { isLandscapeFullscreen = !isLandscapeFullscreen },
                    onControlsVisibilityChanged = { topBarVisible = it },
                    loadTimestamps = loadTimestamps,
                    onSaveTimestamp = onSaveTimestamp,
                    onDeleteTimestamp = onDeleteTimestamp,
                    loadShorts = loadShorts,
                    onSaveShort = onSaveShort,
                    onDeleteShort = onDeleteShort,
                    displaySettings = videoDisplaySettings,
                    previewPlayerFactory = { remotePlayerBuilder(true) },
                    modifier = playerPaddingModifier
                )
            }
            is LocalViewerTarget.Media3Offline -> {
                val context = LocalContext.current
                var loadError by remember { mutableStateOf(false) }
                val downloadRecord = remember(target.requestId) {
                    runCatching {
                        Media3DownloadInfra.getDownloadManager(context)
                            .downloadIndex
                            .getDownload(target.requestId)
                    }.getOrNull()
                }
                val player = remember(target.requestId) {
                    val download = downloadRecord
                    if (download == null) {
                        loadError = true
                        null
                    } else {
                        val cacheFactory = Media3DownloadInfra.getReadOnlyCacheDataSourceFactory(context)
                        ExoPlayer.Builder(context)
                            .setMediaSourceFactory(
                                DefaultMediaSourceFactory(context).setDataSourceFactory(cacheFactory)
                            )
                            .build()
                            .apply {
                                setMediaItem(download.request.toMediaItem())
                                prepare()
                                playWhenReady = true
                            }
                    }
                }
                DisposableEffect(player) {
                    onDispose { player?.release() }
                }
                if (loadError || player == null) {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Text(
                            text = stringResource(R.string.downloads_open_failed),
                            color = Color.White
                        )
                    }
                } else {
                    CustomVideoPlayerWithControls(
                        player = player,
                        videoKey = "offline:${target.requestId}",
                        isLandscapeFullscreen = isLandscapeFullscreen,
                        onToggleFullscreen = { isLandscapeFullscreen = !isLandscapeFullscreen },
                        onControlsVisibilityChanged = { topBarVisible = it },
                        loadTimestamps = loadTimestamps,
                        onSaveTimestamp = onSaveTimestamp,
                        onDeleteTimestamp = onDeleteTimestamp,
                        loadShorts = loadShorts,
                        onSaveShort = onSaveShort,
                        onDeleteShort = onDeleteShort,
                        displaySettings = videoDisplaySettings,
                        previewPlayerFactory = downloadRecord?.let { download ->
                            {
                                val cacheFactory = Media3DownloadInfra.getReadOnlyCacheDataSourceFactory(context)
                                ExoPlayer.Builder(context)
                                    .setMediaSourceFactory(
                                        DefaultMediaSourceFactory(context).setDataSourceFactory(cacheFactory)
                                    )
                                    .setLoadControl(
                                        DefaultLoadControl.Builder()
                                            .setBufferDurationsMs(1_500, 3_000, 250, 500)
                                            .build()
                                    )
                                    .build()
                                    .apply {
                                        setMediaItem(download.request.toMediaItem())
                                        volume = 0f
                                        playWhenReady = false
                                        setSeekParameters(SeekParameters.CLOSEST_SYNC)
                                        prepare()
                                    }
                            }
                        },
                        modifier = playerPaddingModifier
                    )
                }
            }
            is LocalViewerTarget.ImageUri -> {
                val context = LocalContext.current
                var bitmap by remember { mutableStateOf<Bitmap?>(null) }
                var scale by remember { mutableFloatStateOf(1f) }
                var offsetX by remember { mutableFloatStateOf(0f) }
                var offsetY by remember { mutableFloatStateOf(0f) }

                LaunchedEffect(target.uri) {
                    bitmap = withContext(Dispatchers.IO) {
                        runCatching {
                            context.contentResolver.openInputStream(target.uri)?.use { stream ->
                                BitmapFactory.decodeStream(stream)
                            }
                        }.getOrNull()
                    }
                }

                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .pointerInput(Unit) {
                            detectTapGestures(
                                onDoubleTap = {
                                    scale = 1f
                                    offsetX = 0f
                                    offsetY = 0f
                                }
                            )
                        }
                        .pointerInput(Unit) {
                            detectTransformGestures { _, pan, zoom, _ ->
                                val nextScale = (scale * zoom).coerceIn(1f, 5f)
                                scale = nextScale
                                if (nextScale > 1f) {
                                    offsetX += pan.x
                                    offsetY += pan.y
                                } else {
                                    offsetX = 0f
                                    offsetY = 0f
                                }
                            }
                        },
                    contentAlignment = Alignment.Center
                ) {
                    val bmp = bitmap
                    if (bmp == null) {
                        CircularProgressIndicator(color = Color.White)
                    } else {
                        val imgBitmap = remember(bmp) { bmp.asImageBitmap() }
                        Image(
                            bitmap = imgBitmap,
                            contentDescription = target.title,
                            contentScale = ContentScale.Fit,
                            modifier = Modifier
                                .fillMaxSize()
                                .graphicsLayer(
                                    scaleX = scale,
                                    scaleY = scale,
                                    translationX = offsetX,
                                    translationY = offsetY
                                )
                        )
                    }
                }
            }
            is LocalViewerTarget.TextUri -> {
                val context = LocalContext.current
                var loadedText by remember { mutableStateOf<String?>(null) }
                var loadFailed by remember { mutableStateOf(false) }

                LaunchedEffect(target.uri) {
                    val result = withContext(Dispatchers.IO) {
                        runCatching {
                            val maxBytes = 2 * 1024 * 1024 // 2 MB cap for smooth Compose rendering
                            context.contentResolver.openInputStream(target.uri)?.use { stream ->
                                val buf = ByteArray(8192)
                                val out = java.io.ByteArrayOutputStream()
                                var total = 0
                                while (total < maxBytes) {
                                    val read = stream.read(buf, 0, minOf(buf.size, maxBytes - total))
                                    if (read <= 0) break
                                    out.write(buf, 0, read)
                                    total += read
                                }
                                val text = out.toString(Charsets.UTF_8.name())
                                if (total >= maxBytes) "$text\n\n... (dosya çok büyük, ilk 2 MB gösteriliyor)" else text
                            } ?: error("Dosya okunamadı")
                        }
                    }
                    result.onSuccess { loadedText = it }.onFailure { loadFailed = true }
                }

                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Color(0xFF111114))
                        .padding(top = 64.dp)
                        .navigationBarsPadding()
                ) {
                    val content = loadedText
                    when {
                        loadFailed -> Text(
                            text = stringResource(R.string.downloads_open_failed),
                            color = Color.White,
                            modifier = Modifier.align(Alignment.Center)
                        )
                        content == null -> CircularProgressIndicator(
                            color = Color.White,
                            modifier = Modifier.align(Alignment.Center)
                        )
                        else -> Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .verticalScroll(rememberScrollState())
                                .padding(horizontal = 16.dp, vertical = 12.dp)
                        ) {
                            SelectionContainer {
                                Text(
                                    text = content,
                                    color = Color(0xFFE4E4E7),
                                    fontFamily = FontFamily.Monospace,
                                    fontSize = 13.sp,
                                    lineHeight = 19.sp
                                )
                            }
                        }
                    }
                }
            }
            is LocalViewerTarget.PdfUri -> {
                val context = LocalContext.current
                var pages by remember { mutableStateOf<List<Bitmap>>(emptyList()) }
                var loading by remember { mutableStateOf(true) }
                var loadFailed by remember { mutableStateOf(false) }

                LaunchedEffect(target.uri) {
                    val result = withContext(Dispatchers.IO) {
                        runCatching {
                            val pfd: ParcelFileDescriptor = context.contentResolver
                                .openFileDescriptor(target.uri, "r")
                                ?: error("PDF açılamadı")
                            val rendered = ArrayList<Bitmap>()
                            pfd.use { fd ->
                                PdfRenderer(fd).use { renderer ->
                                    val count = minOf(renderer.pageCount, 80)
                                    for (i in 0 until count) {
                                        renderer.openPage(i).use { page ->
                                            val scale = minOf(2.0f, 1280f / page.width.coerceAtLeast(1))
                                            val w = (page.width * scale).toInt().coerceAtLeast(1)
                                            val h = (page.height * scale).toInt().coerceAtLeast(1)
                                            val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                                            bmp.eraseColor(android.graphics.Color.WHITE)
                                            page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                                            rendered.add(bmp)
                                        }
                                    }
                                }
                            }
                            rendered
                        }
                    }
                    result.onSuccess {
                        pages = it
                        loading = false
                    }.onFailure {
                        loadFailed = true
                        loading = false
                    }
                }

                DisposableEffect(Unit) {
                    onDispose {
                        pages.forEach { runCatching { if (!it.isRecycled) it.recycle() } }
                    }
                }

                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Color(0xFF1A1A1F))
                        .padding(top = 64.dp)
                        .navigationBarsPadding()
                ) {
                    when {
                        loading -> CircularProgressIndicator(
                            color = Color.White,
                            modifier = Modifier.align(Alignment.Center)
                        )
                        loadFailed || pages.isEmpty() -> Text(
                            text = stringResource(R.string.downloads_open_failed),
                            color = Color.White,
                            modifier = Modifier.align(Alignment.Center)
                        )
                        else -> LazyColumn(
                            modifier = Modifier.fillMaxSize(),
                            contentPadding = PaddingValues(12.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            itemsIndexed(pages) { index, bmp ->
                                val ratio = bmp.width.toFloat() / bmp.height.coerceAtLeast(1).toFloat()
                                val img = remember(bmp) { bmp.asImageBitmap() }
                                Image(
                                    bitmap = img,
                                    contentDescription = "PDF sayfa ${index + 1}",
                                    contentScale = ContentScale.FillWidth,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .aspectRatio(ratio)
                                        .clip(RoundedCornerShape(6.dp))
                                        .background(Color.White)
                                )
                            }
                        }
                    }
                }
            }
        }

        // Translucent top bar — auto-hides and reappears together with ExoPlayer controls for video targets
        AnimatedVisibility(
            visible = !isVideoTarget || topBarVisible,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier
                .fillMaxWidth()
                .align(Alignment.TopCenter)
        ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(Color.Black.copy(alpha = 0.55f))
                .then(if (isLandscapeFullscreen) Modifier else Modifier.statusBarsPadding())
                .padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            IconButton(
                onClick = onClose,
                modifier = Modifier.testTag("viewer_close_button")
            ) {
                Icon(
                    imageVector = Icons.Rounded.Close,
                    contentDescription = stringResource(R.string.viewer_close),
                    tint = Color.White
                )
            }
            Text(
                text = target.title,
                style = MaterialTheme.typography.titleSmall,
                color = Color.White,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            if (target is LocalViewerTarget.RemoteVideo) {
                IconButton(
                    onClick = {
                        onClose()
                        onOpenUrlInBrowser(target.url)
                    },
                    modifier = Modifier.testTag("viewer_open_in_browser_button")
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.OpenInNew,
                        contentDescription = stringResource(R.string.ctx_open_video_new_tab),
                        tint = Color.White
                    )
                }
            }
            if (target is LocalViewerTarget.ImageUri) {
                IconButton(onClick = { /* double-tap resets zoom */ }) {
                    Icon(
                        imageVector = Icons.Rounded.RestartAlt,
                        contentDescription = stringResource(R.string.viewer_reset_zoom),
                        tint = Color.White.copy(alpha = 0.7f)
                    )
                }
            }
            if (target is LocalViewerTarget.TextUri) {
                val context = LocalContext.current
                IconButton(
                    onClick = {
                        val txt = runCatching {
                            context.contentResolver.openInputStream(target.uri)?.use {
                                it.bufferedReader(Charsets.UTF_8).readText().take(500_000)
                            }
                        }.getOrNull()
                        if (!txt.isNullOrEmpty()) {
                            val cm = context.getSystemService(ClipboardManager::class.java)
                            cm?.setPrimaryClip(ClipData.newPlainText(target.title, txt))
                            Toast.makeText(
                                context,
                                context.getString(R.string.ctx_link_text_copied),
                                Toast.LENGTH_SHORT
                            ).show()
                        }
                    },
                    modifier = Modifier.testTag("viewer_copy_text_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.ContentCopy,
                        contentDescription = stringResource(R.string.ctx_copy_link_text),
                        tint = Color.White
                    )
                }
            }
        }
        }
    }
}
