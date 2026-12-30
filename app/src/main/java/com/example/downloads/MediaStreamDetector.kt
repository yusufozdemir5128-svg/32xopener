package com.example.downloads

import android.net.Uri
import java.util.Locale

object MediaStreamDetector {

    private val YOUTUBE_HOSTS = arrayOf(
        "youtube.com",
        "youtu.be",
        "youtube-nocookie.com",
        "googlevideo.com",
        "ytimg.com",
        "youtubei.googleapis.com"
    )

    private val DRM_URL_TOKENS = arrayOf(
        "widevine",
        "playready",
        "fairplay",
        "clearkey",
        "/drm/",
        "drm=",
        "drm_",
        "license",
        "laurl",
        "cenc",
        "encrypted",
        "streamingkeydelivery",
        "wv_",
        "eme="
    )

    private val EXCLUDED_SEGMENT_EXTS = arrayOf(
        ".ts",
        ".m4s",
        ".aac",
        ".vtt",
        ".srt",
        ".jpg",
        ".jpeg",
        ".png",
        ".webp",
        ".gif",
        ".svg",
        ".css",
        ".js",
        ".json"
    )

    private val HLS_DRM_MARKERS = arrayOf(
        "method=sample-aes",
        "method=sample-aes-ctr",
        "method=sample-aes-cenc",
        "com.apple.streamingkeydelivery",
        "com.widevine",
        "com.microsoft.playready",
        "urn:uuid:edef8ba9-79d6-4ace-a3c8-27dcd51d21ed",
        "urn:uuid:9a04f079-9840-4286-ab92-e65be0885f95"
    )

    private val DASH_DRM_MARKERS = arrayOf(
        "<contentprotection",
        "edef8ba9-79d6-4ace-a3c8-27dcd51d21ed",
        "9a04f079-9840-4286-ab92-e65be0885f95",
        "com.widevine",
        "com.microsoft.playready"
    )

    fun isYouTubeHost(host: String?): Boolean {
        val h = host?.lowercase(Locale.ROOT)?.removePrefix("www.") ?: return false
        return YOUTUBE_HOSTS.any { h == it || h.endsWith(".$it") }
    }

    fun isYouTubeUrl(url: String): Boolean {
        val host = runCatching { Uri.parse(url).host }.getOrNull()
        return isYouTubeHost(host)
    }

    fun hasDrmTokenInUrl(url: String): Boolean {
        val lower = url.lowercase(Locale.ROOT)
        return DRM_URL_TOKENS.any { lower.contains(it) }
    }

    fun isDirectVideoPath(requestUri: Uri): Boolean {
        val pathLower = requestUri.path?.lowercase(Locale.ROOT).orEmpty()
        return pathLower.endsWith(".mp4") || pathLower.endsWith(".m3u8") || pathLower.endsWith(".mpd")
    }

    fun detectStream(
        requestUri: Uri,
        pageUrl: String?,
        pageHost: String?
    ): DetectedMedia? {
        val scheme = requestUri.scheme?.lowercase(Locale.ROOT) ?: return null
        if (scheme != "http" && scheme != "https") return null

        val reqHost = requestUri.host?.lowercase(Locale.ROOT) ?: return null
        // Strictly exclude YouTube pages and YouTube CDN video streams
        if (isYouTubeHost(reqHost) || isYouTubeHost(pageHost)) return null

        val fullUrl = requestUri.toString()
        if (hasDrmTokenInUrl(fullUrl)) return null

        val pathLower = requestUri.path?.lowercase(Locale.ROOT).orEmpty()
        if (EXCLUDED_SEGMENT_EXTS.any { pathLower.endsWith(it) }) return null

        val queryLower = requestUri.encodedQuery?.lowercase(Locale.ROOT).orEmpty()

        val type: MediaStreamType = when {
            pathLower.endsWith(".m3u8") || queryLower.contains(".m3u8") -> MediaStreamType.HLS
            pathLower.endsWith(".mpd") || queryLower.contains(".mpd") -> MediaStreamType.DASH
            pathLower.endsWith(".mp4") -> MediaStreamType.MP4
            else -> return null
        }

        // Ignore tiny ad-preview / tracking URLs
        if (pathLower.contains("/pixel") || pathLower.contains("/beacon") || pathLower.contains("/analytics")) {
            return null
        }

        val rawName = requestUri.lastPathSegment
            ?.substringBefore('?')
            ?.takeIf { it.isNotBlank() && it.length <= 80 }
            ?: "video${type.defaultExt}"

        val cleanTitle = rawName
            .substringBeforeLast('.')
            .replace('_', ' ')
            .replace('-', ' ')
            .trim()
            .ifBlank { reqHost.removePrefix("www.") }

        return DetectedMedia(
            url = fullUrl,
            type = type,
            title = cleanTitle,
            mimeType = type.mimeType,
            pageUrl = pageUrl.orEmpty()
        )
    }

    /**
     * Checks whether a fetched HLS/DASH manifest text declares DRM protection.
     */
    fun isManifestDrmProtected(type: MediaStreamType, manifestSnippet: String): Boolean {
        val lower = manifestSnippet.lowercase(Locale.ROOT)
        return when (type) {
            MediaStreamType.HLS -> HLS_DRM_MARKERS.any { lower.contains(it) }
            MediaStreamType.DASH -> DASH_DRM_MARKERS.any { lower.contains(it) }
            MediaStreamType.MP4 -> false
        }
    }
}
