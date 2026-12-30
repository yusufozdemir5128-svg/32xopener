package com.example.downloads

import android.media.MediaMetadataRetriever
import android.net.Uri
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale

data class StreamMetadata(
    val sizeBytes: Long? = null,
    val durationMs: Long? = null,
    val qualityLabel: String? = null
)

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

    private val AD_STREAM_TOKENS = arrayOf(
        "/vast",
        "/vpaid",
        "/preroll",
        "/midroll",
        "/postroll",
        "/ad_video",
        "/ad-video",
        "/video-ad",
        "/videoad",
        "/ads/",
        "/adserver",
        "/advert",
        "doubleclick",
        "googlesyndication",
        "imasdk",
        "exosrv",
        "exoclick",
        "trafficjunky",
        "tsyndicate",
        "realsrv",
        "juicyads",
        "adsterra",
        "popads",
        "propellerads"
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

    private val URL_QUALITY_REGEX = Regex(
        """(?:^|[^a-z0-9])(4k|2160p?|1440p?|1080p?|720p?|540p?|480p?|360p?|240p?)(?:[^a-z0-9]|$)""",
        RegexOption.IGNORE_CASE
    )
    private val URL_DIMS_REGEX = Regex("""(\d{3,4})x(\d{3,4})""", RegexOption.IGNORE_CASE)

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

    fun isLikelyAdStream(url: String, pageHost: String? = null): Boolean {
        val lower = url.lowercase(Locale.ROOT)
        if (AD_STREAM_TOKENS.any { lower.contains(it) }) return true
        val uri = runCatching { Uri.parse(url) }.getOrNull() ?: return false
        val path = uri.path?.lowercase(Locale.ROOT).orEmpty()
        if (path.contains("banner") || path.contains("promo") || path.contains("splash") ||
            path.contains("preview_thumb") || path.contains("hover")
        ) {
            return true
        }
        return false
    }

    fun isDirectVideoPath(requestUri: Uri): Boolean {
        val pathLower = requestUri.path?.lowercase(Locale.ROOT).orEmpty()
        return pathLower.endsWith(".mp4") ||
            pathLower.endsWith(".m3u8") ||
            pathLower.endsWith(".mpd") ||
            pathLower.endsWith(".webm") ||
            pathLower.endsWith(".mov") ||
            pathLower.endsWith(".mkv") ||
            pathLower.endsWith(".m4v") ||
            pathLower.endsWith(".flv")
    }

    fun heightToQualityLabel(height: Int, width: Int = 0): String? {
        val h = when {
            height > 0 && width > 0 -> minOf(height, width).let { shortSide ->
                // Standard landscape uses height; portrait videos use shorter side for tier naming
                if (width >= height) height else shortSide
            }
            height > 0 -> height
            width >= 3840 -> 2160
            width >= 2560 -> 1440
            width >= 1920 -> 1080
            width >= 1280 -> 720
            width >= 854 -> 480
            width >= 640 -> 360
            width >= 426 -> 240
            else -> 0
        }
        if (h <= 0) return null
        return when {
            h >= 2000 -> "4K"
            h >= 1350 -> "1440p"
            h >= 1000 -> "1080p"
            h >= 680 -> "720p"
            h >= 500 -> "540p"
            h >= 440 -> "480p"
            h >= 320 -> "360p"
            h >= 200 -> "240p"
            else -> "${h}p"
        }
    }

    fun guessQualityFromUrl(url: String): String? {
        val dims = URL_DIMS_REGEX.find(url)
        if (dims != null) {
            val w = dims.groupValues[1].toIntOrNull() ?: 0
            val h = dims.groupValues[2].toIntOrNull() ?: 0
            if (w in 200..4320 && h in 140..4320) {
                return heightToQualityLabel(h, w)
            }
        }
        val m = URL_QUALITY_REGEX.find(url) ?: return null
        val tok = m.groupValues[1].lowercase(Locale.ROOT)
        return when {
            tok.startsWith("4k") || tok.startsWith("2160") -> "4K"
            tok.startsWith("1440") -> "1440p"
            tok.startsWith("1080") -> "1080p"
            tok.startsWith("720") -> "720p"
            tok.startsWith("540") -> "540p"
            tok.startsWith("480") -> "480p"
            tok.startsWith("360") -> "360p"
            tok.startsWith("240") -> "240p"
            else -> null
        }
    }

    fun qualityRank(label: String?): Int {
        return when (label?.uppercase(Locale.ROOT)) {
            "4K", "2160P" -> 2160
            "1440P" -> 1440
            "1080P" -> 1080
            "720P" -> 720
            "540P" -> 540
            "480P" -> 480
            "360P" -> 360
            "240P" -> 240
            else -> label?.filter { it.isDigit() }?.toIntOrNull() ?: 0
        }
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
            pathLower.endsWith(".m3u8") || queryLower.contains(".m3u8") ||
                queryLower.contains("format=hls") || queryLower.contains("type=m3u8") ||
                pathLower.contains("/hls/") && queryLower.contains("m3u8") -> MediaStreamType.HLS
            pathLower.endsWith(".mpd") || queryLower.contains(".mpd") ||
                queryLower.contains("format=dash") || queryLower.contains("type=mpd") -> MediaStreamType.DASH
            pathLower.endsWith(".mp4") || pathLower.endsWith(".m4v") ||
                pathLower.endsWith(".webm") || pathLower.endsWith(".mov") ||
                pathLower.endsWith(".mkv") || pathLower.endsWith(".flv") ||
                queryLower.contains("mime=video") || queryLower.contains("format=mp4") ||
                queryLower.contains(".mp4") || queryLower.contains("type=mp4") -> MediaStreamType.MP4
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

        val detectedMime = when {
            pathLower.endsWith(".webm") -> "video/webm"
            pathLower.endsWith(".mov") -> "video/quicktime"
            pathLower.endsWith(".mkv") -> "video/x-matroska"
            else -> type.mimeType
        }

        return DetectedMedia(
            url = fullUrl,
            type = type,
            title = cleanTitle,
            mimeType = detectedMime,
            pageUrl = pageUrl.orEmpty(),
            qualityLabel = guessQualityFromUrl(fullUrl),
            isLikelyAd = isLikelyAdStream(fullUrl, pageHost)
        )
    }

    /**
     * Converts a DOM/JS-discovered video element source into a DetectedMedia entry.
     * Supports extensionless CDN URLs when backed by a real <video> element!
     */
    fun detectFromDom(
        rawUrl: String,
        pageUrl: String?,
        titleHint: String?,
        width: Int,
        height: Int,
        durationSec: Double,
        mimeHint: String?
    ): DetectedMedia? {
        val cleanUrl = rawUrl.trim()
        val uri = runCatching { Uri.parse(cleanUrl) }.getOrNull() ?: return null
        val scheme = uri.scheme?.lowercase(Locale.ROOT) ?: return null
        if (scheme != "http" && scheme != "https") return null

        val reqHost = uri.host?.lowercase(Locale.ROOT) ?: return null
        val pageHost = pageUrl?.let { runCatching { Uri.parse(it).host?.lowercase(Locale.ROOT) }.getOrNull() }
        if (isYouTubeHost(reqHost) || isYouTubeHost(pageHost)) return null
        if (hasDrmTokenInUrl(cleanUrl)) return null

        val pathLower = uri.path?.lowercase(Locale.ROOT).orEmpty()
        if (EXCLUDED_SEGMENT_EXTS.any { pathLower.endsWith(it) }) return null
        val queryLower = uri.encodedQuery?.lowercase(Locale.ROOT).orEmpty()
        val mimeLower = mimeHint?.lowercase(Locale.ROOT).orEmpty()

        val type = when {
            pathLower.endsWith(".m3u8") || queryLower.contains(".m3u8") ||
                mimeLower.contains("mpegurl") -> MediaStreamType.HLS
            pathLower.endsWith(".mpd") || queryLower.contains(".mpd") ||
                mimeLower.contains("dash+xml") -> MediaStreamType.DASH
            else -> MediaStreamType.MP4
        }

        val fallbackTitle = uri.lastPathSegment
            ?.substringBefore('?')
            ?.substringBeforeLast('.')
            ?.replace('_', ' ')
            ?.replace('-', ' ')
            ?.trim()
            ?.takeIf { it.isNotBlank() && it.length <= 80 }
            ?: reqHost.removePrefix("www.")

        val title = titleHint?.trim()?.takeIf { it.isNotBlank() && it.length <= 90 } ?: fallbackTitle
        val quality = heightToQualityLabel(height, width) ?: guessQualityFromUrl(cleanUrl)
        val durationMs = if (durationSec > 0.0 && durationSec.isFinite()) {
            (durationSec * 1000.0).toLong()
        } else null
        val isShortAd = durationMs != null && durationMs in 1_000L..12_000L && isLikelyAdStream(cleanUrl, pageHost)
        val isAd = isShortAd || isLikelyAdStream(cleanUrl, pageHost)

        val resolvedMime = when {
            mimeLower.startsWith("video/") -> mimeLower
            pathLower.endsWith(".webm") -> "video/webm"
            pathLower.endsWith(".mov") -> "video/quicktime"
            pathLower.endsWith(".mkv") -> "video/x-matroska"
            else -> type.mimeType
        }

        return DetectedMedia(
            url = cleanUrl,
            type = type,
            title = title,
            mimeType = resolvedMime,
            pageUrl = pageUrl.orEmpty(),
            durationMs = durationMs,
            qualityLabel = quality,
            isLikelyAd = isAd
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

    /**
     * Fetches best-effort file size (bytes), video duration (ms), and quality label (e.g. "720p").
     */
    fun fetchStreamMetadata(
        media: DetectedMedia,
        userAgent: String?,
        cookies: String?
    ): StreamMetadata {
        return when (media.type) {
            MediaStreamType.MP4 -> fetchMp4Metadata(media, userAgent, cookies)
            MediaStreamType.HLS -> fetchHlsMetadata(media, userAgent, cookies)
            MediaStreamType.DASH -> fetchDashMetadata(media, userAgent, cookies)
        }
    }

    private fun fetchMp4Metadata(
        media: DetectedMedia,
        userAgent: String?,
        cookies: String?
    ): StreamMetadata {
        var sizeBytes: Long? = media.sizeBytes
        if (sizeBytes == null) {
            runCatching {
                val conn = (URL(media.url).openConnection() as HttpURLConnection).apply {
                    requestMethod = "HEAD"
                    connectTimeout = 5_000
                    readTimeout = 5_000
                    instanceFollowRedirects = true
                    if (!userAgent.isNullOrBlank()) setRequestProperty("User-Agent", userAgent)
                    if (!cookies.isNullOrBlank()) setRequestProperty("Cookie", cookies)
                    if (media.pageUrl.isNotBlank()) setRequestProperty("Referer", media.pageUrl)
                }
                try {
                    val len = conn.contentLengthLong
                    if (len > 0L) sizeBytes = len
                } finally {
                    conn.disconnect()
                }
            }
        }
        if (sizeBytes == null) {
            runCatching {
                val conn = (URL(media.url).openConnection() as HttpURLConnection).apply {
                    requestMethod = "GET"
                    connectTimeout = 5_000
                    readTimeout = 5_000
                    instanceFollowRedirects = true
                    setRequestProperty("Range", "bytes=0-0")
                    if (!userAgent.isNullOrBlank()) setRequestProperty("User-Agent", userAgent)
                    if (!cookies.isNullOrBlank()) setRequestProperty("Cookie", cookies)
                    if (media.pageUrl.isNotBlank()) setRequestProperty("Referer", media.pageUrl)
                }
                try {
                    val range = conn.getHeaderField("Content-Range")
                    val totalStr = range?.substringAfterLast('/')?.trim()
                    totalStr?.toLongOrNull()?.takeIf { it > 0L }?.let { sizeBytes = it }
                } finally {
                    conn.disconnect()
                }
            }
        }
        var durationMs: Long? = media.durationMs
        var qualityLabel: String? = media.qualityLabel
        if (durationMs == null || qualityLabel == null) {
            runCatching {
                val retriever = MediaMetadataRetriever()
                try {
                    val headers = HashMap<String, String>()
                    if (!userAgent.isNullOrBlank()) headers["User-Agent"] = userAgent
                    if (!cookies.isNullOrBlank()) headers["Cookie"] = cookies
                    if (media.pageUrl.isNotBlank()) headers["Referer"] = media.pageUrl
                    retriever.setDataSource(media.url, headers)
                    if (durationMs == null) {
                        durationMs = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                            ?.toLongOrNull()
                            ?.takeIf { it > 0L }
                    }
                    if (qualityLabel == null) {
                        val w = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: 0
                        val h = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: 0
                        qualityLabel = heightToQualityLabel(h, w)
                    }
                } finally {
                    runCatching { retriever.release() }
                }
            }
        }
        return StreamMetadata(
            sizeBytes = sizeBytes,
            durationMs = durationMs,
            qualityLabel = qualityLabel ?: guessQualityFromUrl(media.url)
        )
    }

    private fun fetchHlsMetadata(
        media: DetectedMedia,
        userAgent: String?,
        cookies: String?
    ): StreamMetadata {
        val text = fetchTextSnippet(media.url, userAgent, cookies, media.pageUrl, 131_072)
            ?: return StreamMetadata(media.sizeBytes, media.durationMs, media.qualityLabel ?: guessQualityFromUrl(media.url))

        val bwRegex = Regex("BANDWIDTH=(\\d+)", RegexOption.IGNORE_CASE)
        val maxBandwidthBps = bwRegex.findAll(text).mapNotNull { it.groupValues[1].toLongOrNull() }.maxOrNull()

        // Extract highest advertised resolution from master playlist (RESOLUTION=1920x1080)
        val resRegex = Regex("RESOLUTION=(\\d+)x(\\d+)", RegexOption.IGNORE_CASE)
        var bestH = 0
        var bestW = 0
        resRegex.findAll(text).forEach { match ->
            val w = match.groupValues[1].toIntOrNull() ?: 0
            val h = match.groupValues[2].toIntOrNull() ?: 0
            if (h > bestH || (h == bestH && w > bestW)) {
                bestH = h
                bestW = w
            }
        }
        val quality = if (bestH > 0 || bestW > 0) {
            heightToQualityLabel(bestH, bestW)
        } else {
            media.qualityLabel ?: guessQualityFromUrl(media.url)
        }

        var playlistText = text
        if (!text.contains("#EXTINF:", ignoreCase = true)) {
            val variantLine = text.lineSequence()
                .map { it.trim() }
                .firstOrNull { it.isNotEmpty() && !it.startsWith("#") }
            if (variantLine != null) {
                val resolvedUrl = runCatching {
                    URL(URL(media.url), variantLine).toString()
                }.getOrNull()
                if (resolvedUrl != null) {
                    fetchTextSnippet(resolvedUrl, userAgent, cookies, media.pageUrl, 262_144)?.let {
                        playlistText = it
                    }
                }
            }
        }

        val extInfRegex = Regex("#EXTINF:([0-9.]+)", RegexOption.IGNORE_CASE)
        val totalSeconds = extInfRegex.findAll(playlistText)
            .mapNotNull { it.groupValues[1].toDoubleOrNull() }
            .sum()
        val durationMs = if (totalSeconds > 0.0) (totalSeconds * 1000.0).toLong() else media.durationMs
        val estimatedSize = if (durationMs != null && maxBandwidthBps != null && maxBandwidthBps > 0L) {
            (maxBandwidthBps / 8L) * (durationMs / 1000L)
        } else media.sizeBytes
        return StreamMetadata(estimatedSize, durationMs, quality)
    }

    private fun fetchDashMetadata(
        media: DetectedMedia,
        userAgent: String?,
        cookies: String?
    ): StreamMetadata {
        val text = fetchTextSnippet(media.url, userAgent, cookies, media.pageUrl, 131_072)
            ?: return StreamMetadata(media.sizeBytes, media.durationMs, media.qualityLabel ?: guessQualityFromUrl(media.url))

        val durMatch = Regex("""mediaPresentationDuration="([^"]+)"""", RegexOption.IGNORE_CASE).find(text)
        val durationMs = durMatch?.groupValues?.getOrNull(1)?.let { parseIso8601DurationMs(it) } ?: media.durationMs
        val maxBandwidthBps = Regex("""bandwidth="(\d+)"""", RegexOption.IGNORE_CASE)
            .findAll(text)
            .mapNotNull { it.groupValues[1].toLongOrNull() }
            .maxOrNull()
        val maxHeight = Regex("""height="(\d+)"""", RegexOption.IGNORE_CASE)
            .findAll(text)
            .mapNotNull { it.groupValues[1].toIntOrNull() }
            .maxOrNull() ?: 0
        val maxWidth = Regex("""width="(\d+)"""", RegexOption.IGNORE_CASE)
            .findAll(text)
            .mapNotNull { it.groupValues[1].toIntOrNull() }
            .maxOrNull() ?: 0
        val quality = if (maxHeight > 0 || maxWidth > 0) {
            heightToQualityLabel(maxHeight, maxWidth)
        } else {
            media.qualityLabel ?: guessQualityFromUrl(media.url)
        }
        val estimatedSize = if (durationMs != null && maxBandwidthBps != null && maxBandwidthBps > 0L) {
            (maxBandwidthBps / 8L) * (durationMs / 1000L)
        } else media.sizeBytes
        return StreamMetadata(estimatedSize, durationMs, quality)
    }

    private fun parseIso8601DurationMs(raw: String): Long? {
        val m = Regex("""PT(?:(\d+(?:\.\d+)?)H)?(?:(\d+(?:\.\d+)?)M)?(?:(\d+(?:\.\d+)?)S)?""", RegexOption.IGNORE_CASE)
            .find(raw) ?: return null
        val h = m.groupValues[1].toDoubleOrNull() ?: 0.0
        val min = m.groupValues[2].toDoubleOrNull() ?: 0.0
        val s = m.groupValues[3].toDoubleOrNull() ?: 0.0
        val totalMs = ((h * 3600.0) + (min * 60.0) + s) * 1000.0
        return if (totalMs > 0.0) totalMs.toLong() else null
    }

    private fun fetchTextSnippet(
        url: String,
        userAgent: String?,
        cookies: String?,
        referer: String,
        maxChars: Int
    ): String? {
        return runCatching {
            val conn = (URL(url).openConnection() as HttpURLConnection).apply {
                connectTimeout = 5_000
                readTimeout = 5_000
                instanceFollowRedirects = true
                if (!userAgent.isNullOrBlank()) setRequestProperty("User-Agent", userAgent)
                if (!cookies.isNullOrBlank()) setRequestProperty("Cookie", cookies)
                if (referer.isNotBlank()) setRequestProperty("Referer", referer)
            }
            try {
                val sb = StringBuilder()
                BufferedReader(InputStreamReader(conn.inputStream)).use { br ->
                    val buf = CharArray(4096)
                    while (sb.length < maxChars) {
                        val read = br.read(buf)
                        if (read <= 0) break
                        sb.append(buf, 0, read)
                    }
                }
                sb.toString()
            } finally {
                conn.disconnect()
            }
        }.getOrNull()
    }
}
