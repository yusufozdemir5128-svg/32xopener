package com.example.ui.browser

import android.graphics.Matrix
import android.view.TextureView
import android.view.ViewGroup
import androidx.annotation.OptIn
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import com.example.data.VideoAspectMode
import com.example.data.VideoDisplaySettings

/**
 * Renders an [ExoPlayer] stream onto a [TextureView] with custom aspect ratio transforms
 * (Original, 9:16, 16:9, Fullscreen center-crop).
 */
@OptIn(UnstableApi::class)
@Composable
internal fun FilteredVideoTextureSurface(
    player: ExoPlayer,
    displaySettings: VideoDisplaySettings,
    modifier: Modifier = Modifier,
    onFirstFrameRendered: () -> Unit = {}
) {
    var videoW by remember(player) { mutableIntStateOf(player.videoSize.width) }
    var videoH by remember(player) { mutableIntStateOf(player.videoSize.height) }
    var pixelRatio by remember(player) {
        mutableFloatStateOf(player.videoSize.pixelWidthHeightRatio.takeIf { it > 0f } ?: 1f)
    }
    var boundView by remember { mutableStateOf<TextureView?>(null) }

    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onVideoSizeChanged(videoSize: VideoSize) {
                videoW = videoSize.width
                videoH = videoSize.height
                pixelRatio = videoSize.pixelWidthHeightRatio.takeIf { it > 0f } ?: 1f
            }

            override fun onRenderedFirstFrame() {
                onFirstFrameRendered()
            }
        }
        player.addListener(listener)
        onDispose {
            player.removeListener(listener)
            boundView?.let { tv ->
                runCatching { player.clearVideoTextureView(tv) }
            }
            boundView = null
        }
    }

    AndroidView(
        modifier = modifier.fillMaxSize(),
        factory = { ctx ->
            TextureView(ctx).apply {
                keepScreenOn = true
                layoutParams = ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT
                )
                addOnLayoutChangeListener { v, _, _, _, _, _, _, _, _ ->
                    val tv = v as TextureView
                    val tag = tv.tag as? VideoSizeTag
                    applyTextureTransform(
                        view = tv,
                        videoWidth = tag?.w ?: 0,
                        videoHeight = tag?.h ?: 0,
                        pixelRatio = tag?.ratio ?: 1f,
                        mode = tag?.mode ?: VideoAspectMode.ORIGINAL
                    )
                }
                player.setVideoTextureView(this)
                boundView = this
            }
        },
        update = { tv ->
            if (boundView !== tv) {
                boundView = tv
                player.setVideoTextureView(tv)
            }
            tv.tag = VideoSizeTag(videoW, videoH, pixelRatio, displaySettings.aspectMode)
            applyTextureTransform(
                view = tv,
                videoWidth = videoW,
                videoHeight = videoH,
                pixelRatio = pixelRatio,
                mode = displaySettings.aspectMode
            )
        }
    )
}

private data class VideoSizeTag(
    val w: Int,
    val h: Int,
    val ratio: Float,
    val mode: VideoAspectMode
)

private fun applyTextureTransform(
    view: TextureView,
    videoWidth: Int,
    videoHeight: Int,
    pixelRatio: Float,
    mode: VideoAspectMode
) {
    val vw = view.width.toFloat()
    val vh = view.height.toFloat()
    if (vw <= 1f || vh <= 1f) return

    val naturalRatio = if (videoWidth > 0 && videoHeight > 0) {
        (videoWidth.toFloat() * pixelRatio) / videoHeight.toFloat()
    } else {
        vw / vh
    }
    val containerRatio = vw / vh

    val scaleX: Float
    val scaleY: Float

    when (mode) {
        VideoAspectMode.ORIGINAL -> {
            if (naturalRatio > containerRatio) {
                scaleX = 1f
                scaleY = containerRatio / naturalRatio
            } else {
                scaleX = naturalRatio / containerRatio
                scaleY = 1f
            }
        }
        VideoAspectMode.RATIO_9_16 -> {
            val targetRatio = 9f / 16f
            if (targetRatio > containerRatio) {
                scaleX = 1f
                scaleY = containerRatio / targetRatio
            } else {
                scaleX = targetRatio / containerRatio
                scaleY = 1f
            }
        }
        VideoAspectMode.RATIO_16_9 -> {
            val targetRatio = 16f / 9f
            if (targetRatio > containerRatio) {
                scaleX = 1f
                scaleY = containerRatio / targetRatio
            } else {
                scaleX = targetRatio / containerRatio
                scaleY = 1f
            }
        }
        VideoAspectMode.FULLSCREEN -> {
            // Center-crop fill so the entire container is covered with zero black bars
            if (naturalRatio > containerRatio) {
                scaleX = naturalRatio / containerRatio
                scaleY = 1f
            } else {
                scaleX = 1f
                scaleY = containerRatio / naturalRatio
            }
        }
    }

    val matrix = Matrix()
    matrix.setScale(scaleX, scaleY, vw / 2f, vh / 2f)
    view.setTransform(matrix)
}
