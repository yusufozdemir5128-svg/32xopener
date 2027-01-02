package com.example.downloads

import java.io.BufferedInputStream
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL
import java.nio.ByteBuffer
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * Downloads HLS (.m3u8) playlists cleanly into real standalone files:
 * - Supports unencrypted AND standard AES-128 CBC encrypted HLS streams (RFC 8216),
 *   decrypting segments on the fly so they save directly into the user's chosen folder.
 * - MPEG-TS streams are saved as `.ts` (video/mp2t), fMP4 (#EXT-X-MAP) as `.mp4` (video/mp4).
 * - Retries transient segment errors so brief background network switches do not abort downloads.
 */
object HlsMp4Downloader {

    data class HlsResult(
        val outputFile: File,
        val mimeType: String,
        val fileExtension: String,
        val bytesWritten: Long
    )

    class HlsEncryptedException(message: String) : Exception(message)

    private data class AesKeySpec(
        val method: String,
        val keyUri: String?,
        val ivHex: String?
    )

    private data class SegmentEntry(
        val url: String,
        val sequenceNumber: Long,
        val keySpec: AesKeySpec?
    )

    private data class ParsedPlaylist(
        val initMapUrl: String?,
        val initMapKeySpec: AesKeySpec?,
        val segments: List<SegmentEntry>
    )

    fun downloadToFile(
        playlistUrl: String,
        workDir: File,
        baseName: String,
        userAgent: String?,
        cookies: String?,
        referer: String?,
        isCancelled: () -> Boolean,
        onProgress: (downloadedBytes: Long, percent: Int) -> Unit
    ): HlsResult {
        workDir.mkdirs()

        // 1. Fetch playlist and follow master playlist to highest-bandwidth variant if needed
        var activeUrl = playlistUrl
        var playlistText = fetchTextWithRetry(activeUrl, userAgent, cookies, referer, isCancelled)

        if (playlistText.contains("#EXT-X-STREAM-INF")) {
            val bestVariant = pickBestVariantUrl(activeUrl, playlistText)
            if (bestVariant != null) {
                activeUrl = bestVariant
                playlistText = fetchTextWithRetry(activeUrl, userAgent, cookies, referer, isCancelled)
            }
        }

        // Reject only DRM / unsupported encryption (SAMPLE-AES etc.); standard AES-128 is decrypted inline!
        if (hasUnsupportedDrmEncryption(playlistText)) {
            throw HlsEncryptedException("DRM / SAMPLE-AES şifreli HLS akışı")
        }

        val parsed = parseMediaPlaylist(activeUrl, playlistText)
        if (parsed.segments.isEmpty()) {
            error("HLS oynatma listesinde indirilebilir parça bulunamadı")
        }

        val isFmp4 = parsed.initMapUrl != null
        val ext = if (isFmp4) ".mp4" else ".ts"
        val mime = if (isFmp4) "video/mp4" else "video/mp2t"
        val outFile = File(workDir, "${baseName}_stream$ext")
        val keyCache = HashMap<String, ByteArray>()
        var totalBytes = 0L

        try {
            FileOutputStream(outFile).use { out ->
                if (parsed.initMapUrl != null) {
                    val bytes = downloadSegmentBytes(
                        url = parsed.initMapUrl,
                        keySpec = parsed.initMapKeySpec,
                        sequenceNumber = 0L,
                        keyCache = keyCache,
                        userAgent = userAgent,
                        cookies = cookies,
                        referer = referer,
                        isCancelled = isCancelled
                    )
                    out.write(bytes)
                    totalBytes += bytes.size
                }

                val segCount = parsed.segments.size
                parsed.segments.forEachIndexed { idx, seg ->
                    if (isCancelled()) throw kotlinx.coroutines.CancellationException()
                    val bytes = downloadSegmentBytes(
                        url = seg.url,
                        keySpec = seg.keySpec,
                        sequenceNumber = seg.sequenceNumber,
                        keyCache = keyCache,
                        userAgent = userAgent,
                        cookies = cookies,
                        referer = referer,
                        isCancelled = isCancelled
                    )
                    out.write(bytes)
                    totalBytes += bytes.size
                    val pct = (((idx + 1).toFloat() / segCount.toFloat()) * 95f).toInt().coerceIn(1, 95)
                    onProgress(totalBytes, pct)
                }
                out.flush()
            }

            if (isCancelled()) throw kotlinx.coroutines.CancellationException()
            if (!outFile.exists() || outFile.length() == 0L) {
                error("Video parçaları indirilemedi (0 bayt)")
            }

            onProgress(outFile.length(), 98)
            return HlsResult(
                outputFile = outFile,
                mimeType = mime,
                fileExtension = ext,
                bytesWritten = outFile.length()
            )
        } catch (t: Throwable) {
            runCatching { outFile.delete() }
            throw t
        }
    }

    private fun hasUnsupportedDrmEncryption(playlist: String): Boolean {
        return playlist.lineSequence().any { raw ->
            val line = raw.trim()
            if (!line.startsWith("#EXT-X-KEY:")) return@any false
            val method = extractAttr(line, "METHOD")?.uppercase() ?: "NONE"
            method != "NONE" && method != "AES-128"
        }
    }

    private fun pickBestVariantUrl(masterUrl: String, masterText: String): String? {
        var pendingBandwidth = -1L
        var bestBandwidth = -1L
        var bestUrl: String? = null
        masterText.lineSequence().forEach { raw ->
            val line = raw.trim()
            if (line.isEmpty()) return@forEach
            if (line.startsWith("#EXT-X-STREAM-INF:")) {
                val bwMatch = Regex("""BANDWIDTH=(\d+)""", RegexOption.IGNORE_CASE).find(line)
                pendingBandwidth = bwMatch?.groupValues?.getOrNull(1)?.toLongOrNull() ?: 0L
            } else if (!line.startsWith("#") && pendingBandwidth >= 0L) {
                val resolved = resolveUrl(masterUrl, line)
                if (resolved != null && pendingBandwidth >= bestBandwidth) {
                    bestBandwidth = pendingBandwidth
                    bestUrl = resolved
                }
                pendingBandwidth = -1L
            }
        }
        return bestUrl
    }

    private fun parseMediaPlaylist(baseUrl: String, text: String): ParsedPlaylist {
        var mediaSequence = 0L
        var activeKey: AesKeySpec? = null
        var initMap: String? = null
        var initMapKey: AesKeySpec? = null
        val segments = ArrayList<SegmentEntry>()

        text.lineSequence().forEach { raw ->
            val line = raw.trim()
            if (line.isEmpty()) return@forEach
            when {
                line.startsWith("#EXT-X-MEDIA-SEQUENCE:") -> {
                    mediaSequence = line.substringAfter(':').trim().toLongOrNull() ?: 0L
                }
                line.startsWith("#EXT-X-KEY:") -> {
                    val method = extractAttr(line, "METHOD")?.uppercase() ?: "NONE"
                    activeKey = if (method == "NONE") {
                        null
                    } else {
                        val keyUriRaw = extractQuotedOrUnquotedAttr(line, "URI")
                        val resolvedKeyUri = keyUriRaw?.let { resolveUrl(baseUrl, it) }
                        val ivRaw = extractAttr(line, "IV")
                        AesKeySpec(method = method, keyUri = resolvedKeyUri, ivHex = ivRaw)
                    }
                }
                line.startsWith("#EXT-X-MAP:") -> {
                    val mapRel = extractQuotedOrUnquotedAttr(line, "URI")
                    if (!mapRel.isNullOrBlank()) {
                        initMap = resolveUrl(baseUrl, mapRel)
                        initMapKey = activeKey
                    }
                }
                !line.startsWith("#") -> {
                    resolveUrl(baseUrl, line)?.let { resolved ->
                        val seq = mediaSequence + segments.size
                        segments.add(SegmentEntry(url = resolved, sequenceNumber = seq, keySpec = activeKey))
                    }
                }
            }
        }
        return ParsedPlaylist(initMapUrl = initMap, initMapKeySpec = initMapKey, segments = segments)
    }

    private fun extractAttr(line: String, name: String): String? {
        val m = Regex("""(?:^|[,:])\s*$name=([^,\s"]+)""", RegexOption.IGNORE_CASE).find(line)
        return m?.groupValues?.getOrNull(1)?.trim()
    }

    private fun extractQuotedOrUnquotedAttr(line: String, name: String): String? {
        val quoted = Regex("""(?:^|[,:])\s*$name="([^"]+)"""", RegexOption.IGNORE_CASE).find(line)
        if (quoted != null) return quoted.groupValues.getOrNull(1)?.trim()
        return extractAttr(line, name)
    }

    private fun resolveUrl(baseUrl: String, relative: String): String? {
        return runCatching {
            val trimmed = relative.trim()
            if (trimmed.startsWith("http://") || trimmed.startsWith("https://")) {
                trimmed
            } else {
                URI(baseUrl).resolve(trimmed).toString()
            }
        }.getOrNull()
    }

    private fun fetchTextWithRetry(
        urlStr: String,
        userAgent: String?,
        cookies: String?,
        referer: String?,
        isCancelled: () -> Boolean
    ): String {
        var lastError: Throwable? = null
        repeat(3) { attempt ->
            if (isCancelled()) throw kotlinx.coroutines.CancellationException()
            try {
                return fetchText(urlStr, userAgent, cookies, referer)
            } catch (t: Throwable) {
                if (t is kotlinx.coroutines.CancellationException) throw t
                lastError = t
                if (attempt < 2) {
                    runCatching { Thread.sleep(450L * (attempt + 1)) }
                }
            }
        }
        throw lastError ?: IllegalStateException("Akış listesi alınamadı")
    }

    private fun fetchText(
        urlStr: String,
        userAgent: String?,
        cookies: String?,
        referer: String?
    ): String {
        val conn = openConnection(urlStr, userAgent, cookies, referer, readTimeoutMs = 20_000)
        return try {
            val code = conn.responseCode
            if (code !in 200..299) error("Akış listesi alınamadı (HTTP $code)")
            conn.inputStream.bufferedReader().use { it.readText() }
        } finally {
            conn.disconnect()
        }
    }

    private fun downloadSegmentBytes(
        url: String,
        keySpec: AesKeySpec?,
        sequenceNumber: Long,
        keyCache: MutableMap<String, ByteArray>,
        userAgent: String?,
        cookies: String?,
        referer: String?,
        isCancelled: () -> Boolean
    ): ByteArray {
        val raw = fetchBytesWithRetry(url, userAgent, cookies, referer, isCancelled)
        if (keySpec == null || keySpec.method != "AES-128") return raw
        val keyUri = keySpec.keyUri ?: throw HlsEncryptedException("AES-128 anahtar adresi bulunamadı")
        val keyBytes = keyCache.getOrPut(keyUri) {
            fetchBytesWithRetry(keyUri, userAgent, cookies, referer, isCancelled)
        }
        if (keyBytes.size != 16) {
            throw HlsEncryptedException("Geçersiz AES-128 anahtar uzunluğu (${keyBytes.size})")
        }
        val ivBytes = buildIvBytes(keySpec.ivHex, sequenceNumber)
        val cipher = Cipher.getInstance("AES/CBC/PKCS5Padding")
        cipher.init(
            Cipher.DECRYPT_MODE,
            SecretKeySpec(keyBytes, "AES"),
            IvParameterSpec(ivBytes)
        )
        return cipher.doFinal(raw)
    }

    private fun buildIvBytes(ivHex: String?, sequenceNumber: Long): ByteArray {
        if (!ivHex.isNullOrBlank()) {
            val cleaned = ivHex.removePrefix("0x").removePrefix("0X").padStart(32, '0').takeLast(32)
            val parsed = ByteArray(16)
            for (i in 0 until 16) {
                val hi = cleaned[i * 2].digitToIntOrNull(16) ?: 0
                val lo = cleaned[i * 2 + 1].digitToIntOrNull(16) ?: 0
                parsed[i] = ((hi shl 4) or lo).toByte()
            }
            return parsed
        }
        // RFC 8216 §5.2: Default IV is big-endian 128-bit representation of media sequence number
        val buf = ByteBuffer.allocate(16)
        buf.putLong(0L)
        buf.putLong(sequenceNumber)
        return buf.array()
    }

    private fun fetchBytesWithRetry(
        urlStr: String,
        userAgent: String?,
        cookies: String?,
        referer: String?,
        isCancelled: () -> Boolean
    ): ByteArray {
        var lastError: Throwable? = null
        repeat(3) { attempt ->
            if (isCancelled()) throw kotlinx.coroutines.CancellationException()
            try {
                val conn = openConnection(urlStr, userAgent, cookies, referer, readTimeoutMs = 30_000)
                return try {
                    val code = conn.responseCode
                    if (code !in 200..299) error("Video parçası indirilemedi (HTTP $code)")
                    BufferedInputStream(conn.inputStream, 32 * 1024).use { it.readBytes() }
                } finally {
                    conn.disconnect()
                }
            } catch (t: Throwable) {
                if (t is kotlinx.coroutines.CancellationException) throw t
                lastError = t
                if (attempt < 2) {
                    runCatching { Thread.sleep(450L * (attempt + 1)) }
                }
            }
        }
        throw lastError ?: IllegalStateException("Video parçası indirilemedi")
    }

    private fun openConnection(
        urlStr: String,
        userAgent: String?,
        cookies: String?,
        referer: String?,
        readTimeoutMs: Int
    ): HttpURLConnection {
        return (URL(urlStr).openConnection() as HttpURLConnection).apply {
            connectTimeout = 15_000
            readTimeout = readTimeoutMs
            instanceFollowRedirects = true
            setRequestProperty("Accept", "*/*")
            if (!userAgent.isNullOrBlank()) setRequestProperty("User-Agent", userAgent)
            if (!cookies.isNullOrBlank()) setRequestProperty("Cookie", cookies)
            if (!referer.isNullOrBlank()) setRequestProperty("Referer", referer)
        }
    }
}
