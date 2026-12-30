package com.example.downloads

import android.app.DownloadManager
import android.content.Context
import android.content.Intent
import android.database.Cursor
import android.net.Uri
import android.os.Environment
import android.webkit.CookieManager
import android.webkit.MimeTypeMap
import android.webkit.URLUtil
import androidx.annotation.OptIn
import androidx.core.net.toUri
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.offline.Download
import androidx.media3.exoplayer.offline.DownloadRequest
import androidx.media3.exoplayer.offline.DownloadService
import com.example.R
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale
import java.util.UUID

@OptIn(UnstableApi::class)
class XopenerDownloadManager(private val context: Context) {

    private val appContext = context.applicationContext
    private val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val systemDm = appContext.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager

    private val _downloads = MutableStateFlow(loadPersistedRecords())
    val downloads: StateFlow<List<DownloadRecord>> = _downloads.asStateFlow()

    init {
        startProgressPoller()
    }

    private fun startProgressPoller() {
        scope.launch {
            while (isActive) {
                refreshStatuses()
                val hasActive = _downloads.value.any {
                    it.status == DownloadStatus.QUEUED || it.status == DownloadStatus.DOWNLOADING
                }
                delay(if (hasActive) 800L else 3500L)
            }
        }
    }

    fun enqueueDirectDownload(
        url: String,
        userAgent: String? = null,
        contentDisposition: String? = null,
        mimeType: String? = null,
        suggestedTitle: String? = null,
        referer: String? = null,
        streamType: MediaStreamType? = null
    ): Result<DownloadRecord> {
        val cleanUrl = url.trim()
        if (!cleanUrl.startsWith("http://") && !cleanUrl.startsWith("https://")) {
            return Result.failure(IllegalArgumentException(appContext.getString(R.string.downloads_open_failed)))
        }
        if (MediaStreamDetector.isYouTubeUrl(cleanUrl)) {
            return Result.failure(IllegalArgumentException(appContext.getString(R.string.downloads_youtube_blocked)))
        }
        if (MediaStreamDetector.hasDrmTokenInUrl(cleanUrl)) {
            return Result.failure(IllegalArgumentException(appContext.getString(R.string.downloads_drm_blocked)))
        }

        val resolvedMime = mimeType?.takeIf { it.isNotBlank() && it != "application/octet-stream" }
            ?: guessMimeFromUrl(cleanUrl)
            ?: streamType?.mimeType
            ?: "application/octet-stream"

        var fileName = URLUtil.guessFileName(cleanUrl, contentDisposition, resolvedMime)
            .replace(Regex("[^a-zA-Z0-9._\\-\\sğüşöçıİĞÜŞÖÇ]"), "_")
            .trim()
            .take(100)
        if (fileName.isBlank()) {
            val ext = MimeTypeMap.getSingleton().getExtensionFromMimeType(resolvedMime)
                ?: streamType?.defaultExt?.removePrefix(".")
                ?: "bin"
            fileName = "xopener_${System.currentTimeMillis()}.$ext"
        }

        val displayTitle = suggestedTitle?.trim()?.takeIf { it.isNotBlank() } ?: fileName

        return runCatching {
            val request = DownloadManager.Request(cleanUrl.toUri()).apply {
                setTitle(displayTitle)
                setDescription(appContext.getString(R.string.downloads_status_downloading))
                setMimeType(resolvedMime)
                setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, fileName)
                setAllowedOverMetered(true)
                setAllowedOverRoaming(true)
                runCatching {
                    val cookies = CookieManager.getInstance().getCookie(cleanUrl)
                    if (!cookies.isNullOrBlank()) addRequestHeader("Cookie", cookies)
                }
                if (!userAgent.isNullOrBlank()) addRequestHeader("User-Agent", userAgent)
                if (!referer.isNullOrBlank()) addRequestHeader("Referer", referer)
            }
            val sysId = systemDm.enqueue(request)
            val record = DownloadRecord(
                title = displayTitle,
                url = cleanUrl,
                fileName = fileName,
                mimeType = resolvedMime,
                backend = DownloadBackend.DOWNLOAD_MANAGER,
                status = DownloadStatus.QUEUED,
                streamType = streamType,
                systemDownloadId = sysId,
                referer = referer
            )
            prependRecord(record)
            record
        }
    }

    fun enqueueMediaStream(
        media: DetectedMedia,
        pageTitle: String? = null,
        userAgent: String? = null,
        onResult: (Result<DownloadRecord>) -> Unit
    ) {
        if (MediaStreamDetector.isYouTubeUrl(media.url) || MediaStreamDetector.isYouTubeUrl(media.pageUrl)) {
            onResult(Result.failure(IllegalArgumentException(appContext.getString(R.string.downloads_youtube_blocked))))
            return
        }
        if (MediaStreamDetector.hasDrmTokenInUrl(media.url)) {
            onResult(Result.failure(IllegalArgumentException(appContext.getString(R.string.downloads_drm_blocked))))
            return
        }

        val cleanTitle = pageTitle?.trim()?.takeIf { it.isNotBlank() && it.length <= 80 }
            ?: media.title.ifBlank { "video" }

        if (media.type == MediaStreamType.MP4) {
            val safeName = cleanTitle
                .replace(Regex("[^a-zA-Z0-9._\\-\\sğüşöçıİĞÜŞÖÇ]"), "_")
                .trim()
                .take(70)
                .ifBlank { "video" }
            val result = enqueueDirectDownload(
                url = media.url,
                userAgent = userAgent,
                contentDisposition = "attachment; filename=\"$safeName.mp4\"",
                mimeType = "video/mp4",
                suggestedTitle = "$cleanTitle.mp4",
                referer = media.pageUrl.takeIf { it.isNotBlank() },
                streamType = MediaStreamType.MP4
            )
            onResult(result)
            return
        }

        // HLS / DASH -> inspect manifest for DRM first, then enqueue via Media3 DownloadService
        scope.launch {
            val cookies = runCatching { CookieManager.getInstance().getCookie(media.url) }.getOrNull()
            val drmCheck = checkManifestForDrm(media, userAgent, cookies)
            if (drmCheck) {
                withContext(Dispatchers.Main) {
                    onResult(
                        Result.failure(
                            IllegalStateException(appContext.getString(R.string.downloads_drm_blocked))
                        )
                    )
                }
                return@launch
            }

            val reqId = "m3_" + UUID.randomUUID().toString()
            val safeMime = when (media.type) {
                MediaStreamType.HLS -> MimeTypes.APPLICATION_M3U8
                MediaStreamType.DASH -> MimeTypes.APPLICATION_MPD
                else -> MimeTypes.VIDEO_MP4
            }
            val ext = media.type.defaultExt
            val fileName = cleanTitle
                .replace(Regex("[^a-zA-Z0-9._\\-\\sğüşöçıİĞÜŞÖÇ]"), "_")
                .trim()
                .take(70)
                .ifBlank { "stream" } + ext

            try {
                Media3DownloadInfra.ensureInitialized(appContext)
                Media3DownloadInfra.applyRequestHeaders(
                    requestId = reqId,
                    userAgent = userAgent,
                    cookies = cookies,
                    referer = media.pageUrl.takeIf { it.isNotBlank() }
                )

                val request = DownloadRequest.Builder(reqId, media.url.toUri())
                    .setMimeType(safeMime)
                    .build()

                DownloadService.sendAddDownload(
                    appContext,
                    XopenerMediaDownloadService::class.java,
                    request,
                    /* foreground = */ false
                )

                val record = DownloadRecord(
                    title = cleanTitle,
                    url = media.url,
                    fileName = fileName,
                    mimeType = safeMime,
                    backend = DownloadBackend.MEDIA3,
                    status = DownloadStatus.QUEUED,
                    streamType = media.type,
                    media3RequestId = reqId,
                    referer = media.pageUrl.takeIf { it.isNotBlank() }
                )
                prependRecord(record)
                withContext(Dispatchers.Main) { onResult(Result.success(record)) }
            } catch (t: Throwable) {
                withContext(Dispatchers.Main) { onResult(Result.failure(t)) }
            }
        }
    }

    private fun checkManifestForDrm(
        media: DetectedMedia,
        userAgent: String?,
        cookies: String?
    ): Boolean {
        return runCatching {
            val conn = (URL(media.url).openConnection() as HttpURLConnection).apply {
                connectTimeout = 8_000
                readTimeout = 8_000
                instanceFollowRedirects = true
                if (!userAgent.isNullOrBlank()) setRequestProperty("User-Agent", userAgent)
                if (!cookies.isNullOrBlank()) setRequestProperty("Cookie", cookies)
                if (media.pageUrl.isNotBlank()) setRequestProperty("Referer", media.pageUrl)
            }
            try {
                val sb = StringBuilder()
                BufferedReader(InputStreamReader(conn.inputStream)).use { br ->
                    val buf = CharArray(2048)
                    while (sb.length < 32_768) {
                        val read = br.read(buf)
                        if (read <= 0) break
                        sb.append(buf, 0, read)
                    }
                }
                MediaStreamDetector.isManifestDrmProtected(media.type, sb.toString())
            } finally {
                conn.disconnect()
            }
        }.getOrDefault(false)
    }

    fun pauseDownload(record: DownloadRecord) {
        if (record.backend == DownloadBackend.MEDIA3 && record.media3RequestId != null) {
            runCatching {
                DownloadService.sendSetStopReason(
                    appContext,
                    XopenerMediaDownloadService::class.java,
                    record.media3RequestId,
                    STOP_REASON_USER_PAUSED,
                    /* foreground = */ false
                )
                updateRecord(record.id) { it.copy(status = DownloadStatus.PAUSED) }
            }
        }
    }

    fun resumeDownload(record: DownloadRecord) {
        if (record.backend == DownloadBackend.MEDIA3 && record.media3RequestId != null) {
            runCatching {
                DownloadService.sendSetStopReason(
                    appContext,
                    XopenerMediaDownloadService::class.java,
                    record.media3RequestId,
                    Download.STOP_REASON_NONE,
                    /* foreground = */ false
                )
                updateRecord(record.id) { it.copy(status = DownloadStatus.QUEUED) }
            }
        }
    }

    fun removeDownload(record: DownloadRecord) {
        when (record.backend) {
            DownloadBackend.DOWNLOAD_MANAGER -> {
                if (record.systemDownloadId >= 0L) {
                    runCatching { systemDm.remove(record.systemDownloadId) }
                }
            }
            DownloadBackend.MEDIA3 -> {
                record.media3RequestId?.let { reqId ->
                    runCatching {
                        DownloadService.sendRemoveDownload(
                            appContext,
                            XopenerMediaDownloadService::class.java,
                            reqId,
                            /* foreground = */ false
                        )
                    }
                }
            }
        }
        val next = _downloads.value.filterNot { it.id == record.id }
        _downloads.value = next
        persistRecords(next)
    }

    fun retryDownload(record: DownloadRecord, userAgent: String? = null, onResult: (Result<DownloadRecord>) -> Unit) {
        removeDownload(record)
        val type = record.streamType
        if (type != null) {
            enqueueMediaStream(
                media = DetectedMedia(
                    url = record.url,
                    type = type,
                    title = record.title,
                    mimeType = record.mimeType,
                    pageUrl = record.referer.orEmpty()
                ),
                pageTitle = record.title,
                userAgent = userAgent,
                onResult = onResult
            )
        } else {
            val res = enqueueDirectDownload(
                url = record.url,
                userAgent = userAgent,
                mimeType = record.mimeType,
                suggestedTitle = record.title,
                referer = record.referer
            )
            onResult(res)
        }
    }

    fun clearCompleted() {
        val next = _downloads.value.filterNot {
            it.status == DownloadStatus.COMPLETED || it.status == DownloadStatus.FAILED
        }
        _downloads.value = next
        persistRecords(next)
    }

    fun getDownloadedContentUri(record: DownloadRecord): Uri? {
        if (record.backend == DownloadBackend.DOWNLOAD_MANAGER && record.systemDownloadId >= 0L) {
            val liveUri = runCatching { systemDm.getUriForDownloadedFile(record.systemDownloadId) }.getOrNull()
            if (liveUri != null) return liveUri
        }
        return record.localUri?.takeIf { it.isNotBlank() }?.let { Uri.parse(it) }
    }

    fun buildShareIntent(record: DownloadRecord): Intent? {
        val uri = getDownloadedContentUri(record) ?: return null
        return Intent(Intent.ACTION_SEND).apply {
            type = record.mimeType.ifBlank { "*/*" }
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    }

    private fun refreshStatuses() {
        val current = _downloads.value
        if (current.isEmpty()) return

        var changed = false
        val m3Map = HashMap<String, Download>()
        val hasM3 = current.any { it.backend == DownloadBackend.MEDIA3 }
        if (hasM3) {
            runCatching {
                val m3 = Media3DownloadInfra.getDownloadManager(appContext)
                m3.downloadIndex.getDownloads().use { cursor ->
                    while (cursor.moveToNext()) {
                        val d = cursor.download
                        m3Map[d.request.id] = d
                    }
                }
            }
        }

        val sysIds = current.filter {
            it.backend == DownloadBackend.DOWNLOAD_MANAGER && it.systemDownloadId >= 0L
        }.map { it.systemDownloadId }.toLongArray()
        val sysMap = HashMap<Long, SysSnap>()
        if (sysIds.isNotEmpty()) {
            runCatching {
                val query = DownloadManager.Query().setFilterById(*sysIds)
                systemDm.query(query)?.use { c ->
                    while (c.moveToNext()) {
                        val id = c.getLong(c.getColumnIndexOrThrow(DownloadManager.COLUMN_ID))
                        val status = c.getInt(c.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS))
                        val bytes = c.getLong(c.getColumnIndexOrThrow(DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR))
                        val total = c.getLong(c.getColumnIndexOrThrow(DownloadManager.COLUMN_TOTAL_SIZE_BYTES))
                        val localUri = runCatching {
                            c.getString(c.getColumnIndexOrThrow(DownloadManager.COLUMN_LOCAL_URI))
                        }.getOrNull()
                        sysMap[id] = SysSnap(status, bytes, total, localUri)
                    }
                }
            }
        }

        val updated = current.map { rec ->
            when (rec.backend) {
                DownloadBackend.DOWNLOAD_MANAGER -> {
                    val snap = sysMap[rec.systemDownloadId] ?: return@map rec
                    val newStatus = when (snap.status) {
                        DownloadManager.STATUS_PENDING -> DownloadStatus.QUEUED
                        DownloadManager.STATUS_RUNNING -> DownloadStatus.DOWNLOADING
                        DownloadManager.STATUS_PAUSED -> DownloadStatus.PAUSED
                        DownloadManager.STATUS_SUCCESSFUL -> DownloadStatus.COMPLETED
                        DownloadManager.STATUS_FAILED -> DownloadStatus.FAILED
                        else -> rec.status
                    }
                    val pct = when {
                        newStatus == DownloadStatus.COMPLETED -> 100
                        snap.total > 0L -> ((snap.bytes * 100L) / snap.total).toInt().coerceIn(0, 99)
                        else -> rec.progressPercent
                    }
                    val resolvedUri = if (newStatus == DownloadStatus.COMPLETED) {
                        runCatching { systemDm.getUriForDownloadedFile(rec.systemDownloadId)?.toString() }
                            .getOrNull() ?: snap.localUri ?: rec.localUri
                    } else rec.localUri
                    val nextRec = rec.copy(
                        status = newStatus,
                        bytesDownloaded = snap.bytes.coerceAtLeast(0L),
                        totalBytes = snap.total,
                        progressPercent = pct,
                        localUri = resolvedUri
                    )
                    if (nextRec != rec) changed = true
                    nextRec
                }
                DownloadBackend.MEDIA3 -> {
                    val d = m3Map[rec.media3RequestId] ?: return@map rec
                    val newStatus = when (d.state) {
                        Download.STATE_QUEUED, Download.STATE_RESTARTING -> DownloadStatus.QUEUED
                        Download.STATE_DOWNLOADING -> DownloadStatus.DOWNLOADING
                        Download.STATE_STOPPED -> DownloadStatus.PAUSED
                        Download.STATE_COMPLETED -> DownloadStatus.COMPLETED
                        Download.STATE_FAILED -> DownloadStatus.FAILED
                        Download.STATE_REMOVING -> DownloadStatus.PAUSED
                        else -> rec.status
                    }
                    val rawPct = d.percentDownloaded
                    val pct = when {
                        newStatus == DownloadStatus.COMPLETED -> 100
                        rawPct >= 0f -> rawPct.toInt().coerceIn(0, 99)
                        else -> rec.progressPercent
                    }
                    val nextRec = rec.copy(
                        status = newStatus,
                        bytesDownloaded = d.bytesDownloaded.coerceAtLeast(0L),
                        totalBytes = d.contentLength,
                        progressPercent = pct
                    )
                    if (nextRec != rec) changed = true
                    nextRec
                }
            }
        }

        if (changed) {
            _downloads.value = updated
            persistRecords(updated)
        }
    }

    private fun prependRecord(record: DownloadRecord) {
        val next = (listOf(record) + _downloads.value).take(MAX_DOWNLOAD_HISTORY)
        _downloads.value = next
        persistRecords(next)
    }

    private fun updateRecord(id: String, transform: (DownloadRecord) -> DownloadRecord) {
        val next = _downloads.value.map { if (it.id == id) transform(it) else it }
        _downloads.value = next
        persistRecords(next)
    }

    private fun guessMimeFromUrl(url: String): String? {
        val ext = MimeTypeMap.getFileExtensionFromUrl(url)?.lowercase(Locale.ROOT)
        if (ext.isNullOrBlank()) return null
        return MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext)
    }

    private fun loadPersistedRecords(): List<DownloadRecord> {
        val raw = prefs.getString(KEY_RECORDS_JSON, null) ?: return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            val list = ArrayList<DownloadRecord>(arr.length())
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val backend = runCatching { DownloadBackend.valueOf(o.getString("backend")) }
                    .getOrDefault(DownloadBackend.DOWNLOAD_MANAGER)
                val status = runCatching { DownloadStatus.valueOf(o.getString("status")) }
                    .getOrDefault(DownloadStatus.COMPLETED)
                val streamType = o.optString("streamType").takeIf { it.isNotBlank() }?.let {
                    runCatching { MediaStreamType.valueOf(it) }.getOrNull()
                }
                list.add(
                    DownloadRecord(
                        id = o.optString("id", UUID.randomUUID().toString()),
                        title = o.optString("title", "Dosya"),
                        url = o.optString("url", ""),
                        fileName = o.optString("fileName", "dosya"),
                        mimeType = o.optString("mimeType", "application/octet-stream"),
                        backend = backend,
                        status = status,
                        streamType = streamType,
                        bytesDownloaded = o.optLong("bytesDownloaded", 0L),
                        totalBytes = o.optLong("totalBytes", -1L),
                        progressPercent = o.optInt("progressPercent", 0),
                        localUri = o.optString("localUri").takeIf { it.isNotBlank() },
                        systemDownloadId = o.optLong("systemDownloadId", -1L),
                        media3RequestId = o.optString("media3RequestId").takeIf { it.isNotBlank() },
                        referer = o.optString("referer").takeIf { it.isNotBlank() },
                        createdAt = o.optLong("createdAt", System.currentTimeMillis()),
                        errorMessage = o.optString("errorMessage").takeIf { it.isNotBlank() }
                    )
                )
            }
            list
        }.getOrDefault(emptyList())
    }

    private fun persistRecords(list: List<DownloadRecord>) {
        runCatching {
            val arr = JSONArray()
            list.take(MAX_DOWNLOAD_HISTORY).forEach { r ->
                val o = JSONObject().apply {
                    put("id", r.id)
                    put("title", r.title)
                    put("url", r.url)
                    put("fileName", r.fileName)
                    put("mimeType", r.mimeType)
                    put("backend", r.backend.name)
                    put("status", r.status.name)
                    r.streamType?.let { put("streamType", it.name) }
                    put("bytesDownloaded", r.bytesDownloaded)
                    put("totalBytes", r.totalBytes)
                    put("progressPercent", r.progressPercent)
                    r.localUri?.let { put("localUri", it) }
                    put("systemDownloadId", r.systemDownloadId)
                    r.media3RequestId?.let { put("media3RequestId", it) }
                    r.referer?.let { put("referer", it) }
                    put("createdAt", r.createdAt)
                    r.errorMessage?.let { put("errorMessage", it) }
                }
                arr.put(o)
            }
            prefs.edit().putString(KEY_RECORDS_JSON, arr.toString()).apply()
        }
    }

    private data class SysSnap(
        val status: Int,
        val bytes: Long,
        val total: Long,
        val localUri: String?
    )

    companion object {
        private const val PREFS_NAME = "xopener_downloads_prefs"
        private const val KEY_RECORDS_JSON = "records_json"
        private const val MAX_DOWNLOAD_HISTORY = 100
        private const val STOP_REASON_USER_PAUSED = 1
    }
}
