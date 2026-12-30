package com.example.downloads

import android.net.Uri
import java.util.UUID

enum class MediaStreamType(val badge: String, val defaultExt: String, val mimeType: String) {
    MP4("MP4", ".mp4", "video/mp4"),
    HLS("HLS", ".m3u8", "application/x-mpegURL"),
    DASH("DASH", ".mpd", "application/dash+xml")
}

data class DetectedMedia(
    val url: String,
    val type: MediaStreamType,
    val title: String,
    val mimeType: String,
    val pageUrl: String,
    val detectedAt: Long = System.currentTimeMillis()
)

enum class DownloadBackend {
    DOWNLOAD_MANAGER,
    MEDIA3
}

enum class DownloadStatus {
    QUEUED,
    DOWNLOADING,
    PAUSED,
    COMPLETED,
    FAILED
}

data class DownloadRecord(
    val id: String = UUID.randomUUID().toString(),
    val title: String,
    val url: String,
    val fileName: String,
    val mimeType: String,
    val backend: DownloadBackend,
    val status: DownloadStatus = DownloadStatus.QUEUED,
    val streamType: MediaStreamType? = null,
    val bytesDownloaded: Long = 0L,
    val totalBytes: Long = -1L,
    val progressPercent: Int = 0,
    val localUri: String? = null,
    val systemDownloadId: Long = -1L,
    val media3RequestId: String? = null,
    val referer: String? = null,
    val createdAt: Long = System.currentTimeMillis(),
    val errorMessage: String? = null
)

sealed interface LocalViewerTarget {
    val title: String

    data class VideoUri(
        val uri: Uri,
        override val title: String
    ) : LocalViewerTarget

    data class Media3Offline(
        val requestId: String,
        override val title: String
    ) : LocalViewerTarget

    data class ImageUri(
        val uri: Uri,
        override val title: String
    ) : LocalViewerTarget
}
