package com.example.ui.browser

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.view.ViewGroup
import androidx.activity.compose.BackHandler
import androidx.annotation.OptIn
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.zIndex
import androidx.media3.common.MediaItem
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.PlayerView
import android.webkit.CookieManager
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.media3.datasource.DefaultHttpDataSource
import com.example.R
import com.example.downloads.LocalViewerTarget
import com.example.downloads.Media3DownloadInfra
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@OptIn(UnstableApi::class)
@Composable
fun LocalMediaViewerOverlay(
    target: LocalViewerTarget,
    onClose: () -> Unit,
    onOpenUrlInBrowser: (String) -> Unit = {}
) {
    BackHandler { onClose() }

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
                AndroidView(
                    modifier = Modifier
                        .fillMaxSize()
                        .navigationBarsPadding(),
                    factory = { ctx ->
                        PlayerView(ctx).apply {
                            this.player = player
                            useController = true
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
            }
            is LocalViewerTarget.RemoteVideo -> {
                val context = LocalContext.current
                val player = remember(target.url) {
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
                    ExoPlayer.Builder(context)
                        .setMediaSourceFactory(DefaultMediaSourceFactory(httpFactory))
                        .build()
                        .apply {
                            setMediaItem(mediaItem)
                            prepare()
                            playWhenReady = true
                        }
                }
                DisposableEffect(player) {
                    onDispose { player.release() }
                }
                AndroidView(
                    modifier = Modifier
                        .fillMaxSize()
                        .navigationBarsPadding(),
                    factory = { ctx ->
                        PlayerView(ctx).apply {
                            this.player = player
                            useController = true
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
            }
            is LocalViewerTarget.Media3Offline -> {
                val context = LocalContext.current
                var loadError by remember { mutableStateOf(false) }
                val player = remember(target.requestId) {
                    val download = runCatching {
                        Media3DownloadInfra.getDownloadManager(context)
                            .downloadIndex
                            .getDownload(target.requestId)
                    }.getOrNull()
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
                    AndroidView(
                        modifier = Modifier
                            .fillMaxSize()
                            .navigationBarsPadding(),
                        factory = { ctx ->
                            PlayerView(ctx).apply {
                                this.player = player
                                useController = true
                                keepScreenOn = true
                                layoutParams = ViewGroup.LayoutParams(
                                    ViewGroup.LayoutParams.MATCH_PARENT,
                                    ViewGroup.LayoutParams.MATCH_PARENT
                                )
                            }
                        }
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
        }

        // Translucent top bar with title & close button
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(Color.Black.copy(alpha = 0.55f))
                .statusBarsPadding()
                .padding(horizontal = 8.dp, vertical = 4.dp)
                .align(Alignment.TopCenter),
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
                        contentDescription = stringResource(R.string.menu_open_external),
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
        }
    }
}
