package com.example.downloads

import android.app.DownloadManager
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.database.Cursor
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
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
import android.provider.DocumentsContract
import android.media.MediaScannerConnection
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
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
import java.io.File
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

@OptIn(UnstableApi::class)
class XopenerDownloadManager(private val context: Context) {

    private val appContext = context.applicationContext
    private val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val systemDm = appContext.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager

    private val _downloads = MutableStateFlow(recoverStaleRecords(loadPersistedRecords()))
    val downloads: StateFlow<List<DownloadRecord>> = _downloads.asStateFlow()
    private val activeSafJobs = ConcurrentHashMap<String, Job>()
    private val recordUserAgents = ConcurrentHashMap<String, String>()

    init {
        XopenerSafDownloadService.currentSnapshotProvider = { buildActiveSafSnapshots() }
        XopenerSafDownloadService.activePauseAllCallback = { pauseAllActiveSafDownloads() }
        startProgressPoller()
    }

    private fun buildActiveSafSnapshots(): List<XopenerSafDownloadService.ActiveDownloadSnapshot> {
        return _downloads.value
            .filter {
                it.backend == DownloadBackend.SAF_CUSTOM &&
                    (it.status == DownloadStatus.DOWNLOADING || it.status == DownloadStatus.QUEUED)
            }
            .map {
                XopenerSafDownloadService.ActiveDownloadSnapshot(
                    id = it.id,
                    title = it.title,
                    progressPercent = it.progressPercent,
                    bytesDownloaded = it.bytesDownloaded,
                    totalBytes = it.totalBytes
                )
            }
    }

    private fun syncForegroundService() {
        XopenerSafDownloadService.sync(appContext, buildActiveSafSnapshots())
    }

    private fun pauseAllActiveSafDownloads() {
        _downloads.value
            .filter {
                it.backend == DownloadBackend.SAF_CUSTOM &&
                    (it.status == DownloadStatus.DOWNLOADING || it.status == DownloadStatus.QUEUED)
            }
            .forEach { pauseDownload(it) }
    }

    private fun recoverStaleRecords(records: List<DownloadRecord>): List<DownloadRecord> {
        var changed = false
        val fixed = records.map { r ->
            if (r.backend == DownloadBackend.SAF_CUSTOM &&
                (r.status == DownloadStatus.DOWNLOADING || r.status == DownloadStatus.QUEUED)
            ) {
                changed = true
                if (r.streamType == MediaStreamType.HLS) {
                    r.copy(status = DownloadStatus.PAUSED, errorMessage = null)
                } else if (r.bytesDownloaded > 0L) {
                    r.copy(status = DownloadStatus.PAUSED, errorMessage = null)
                } else {
                    r.copy(status = DownloadStatus.FAILED, errorMessage = "İndirme kesintiye uğradı")
                }
            } else r
        }
        if (changed) persistRecords(fixed)
        return fixed
    }

    private fun isVideoAsset(fileName: String, mimeType: String, streamType: MediaStreamType?): Boolean {
        if (streamType != null) return true
        val lowerMime = mimeType.lowercase(Locale.ROOT)
        if (lowerMime.startsWith("video/")) return true
        val lowerName = fileName.lowercase(Locale.ROOT)
        return VIDEO_EXTENSIONS.any { lowerName.endsWith(".$it") }
    }

    fun verifySafFolderWritable(treeUriStr: String): Boolean {
        return runCatching {
            val treeUri = Uri.parse(treeUriStr)
            val hasPerm = appContext.contentResolver.persistedUriPermissions.any {
                it.uri == treeUri && it.isWritePermission
            }
            if (!hasPerm) return@runCatching false
            val docId = DocumentsContract.getTreeDocumentId(treeUri)
            val docUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, docId)
            appContext.contentResolver.query(
                docUri,
                arrayOf(DocumentsContract.Document.COLUMN_DOCUMENT_ID, DocumentsContract.Document.COLUMN_FLAGS),
                null,
                null,
                null
            )?.use { cursor ->
                if (!cursor.moveToFirst()) return@runCatching false
                val flagsIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_FLAGS)
                val flags = if (flagsIdx >= 0) cursor.getInt(flagsIdx) else 0
                (flags and DocumentsContract.Document.FLAG_DIR_SUPPORTS_CREATE) != 0 || flagsIdx < 0
            } ?: false
        }.getOrDefault(false)
    }

    private fun writeFileToSingleDestination(
        sourceFile: File,
        fileName: String,
        mimeType: String,
        targetTreeUri: String?
    ): Uri {
        val primaryUri: Uri = if (!targetTreeUri.isNullOrBlank()) {
            if (!verifySafFolderWritable(targetTreeUri)) {
                error(appContext.getString(R.string.video_download_folder_missing_toast))
            }
            val treeUri = Uri.parse(targetTreeUri)
            val docId = DocumentsContract.getTreeDocumentId(treeUri)
            val parentDocUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, docId)
            val created = runCatching {
                DocumentsContract.createDocument(
                    appContext.contentResolver,
                    parentDocUri,
                    mimeType,
                    fileName
                )
            }.getOrNull() ?: if (mimeType != "application/octet-stream") {
                runCatching {
                    DocumentsContract.createDocument(
                        appContext.contentResolver,
                        parentDocUri,
                        "application/octet-stream",
                        fileName
                    )
                }.getOrNull()
            } else {
                null
            }
            created ?: error(appContext.getString(R.string.video_download_folder_missing_toast))
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val values = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, fileName)
                put(MediaStore.Downloads.MIME_TYPE, mimeType)
                put(MediaStore.Downloads.RELATIVE_PATH, "${Environment.DIRECTORY_DOWNLOADS}/$SUBFOLDER_NAME")
                put(MediaStore.Downloads.IS_PENDING, 1)
            }
            appContext.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                ?: error("İndirilenler klasöründe dosya oluşturulamadı")
        } else {
            val downloadsDir = File(
                Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
                SUBFOLDER_NAME
            ).apply { mkdirs() }
            val dest = File(downloadsDir, fileName)
            sourceFile.copyTo(dest, overwrite = true)
            MediaScannerConnection.scanFile(appContext, arrayOf(dest.absolutePath), arrayOf(mimeType), null)
            Uri.fromFile(dest)
        }

        if (!targetTreeUri.isNullOrBlank() || Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            var written = 0L
            sourceFile.inputStream().use { input ->
                val out = appContext.contentResolver.openOutputStream(primaryUri, "w")
                    ?: error("Dosya yazma akışı açılamadı")
                out.use { output ->
                    written = input.copyTo(output, 64 * 1024)
                    output.flush()
                }
            }
            if (written <= 0L) {
                error("Dosya yazılamadı (0 bayt)")
            }
            if (targetTreeUri.isNullOrBlank() && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val done = ContentValues().apply { put(MediaStore.Downloads.IS_PENDING, 0) }
                runCatching { appContext.contentResolver.update(primaryUri, done, null, null) }
            }
        }

        return primaryUri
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
        streamType: MediaStreamType? = null,
        customFileName: String? = null,
        targetTreeUri: String? = null
    ): Result<DownloadRecord> {
        val cleanUrl = url.trim().replace(" ", "%20")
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

        val baseFileName = customFileName?.trim()?.takeIf { it.isNotBlank() }
            ?: URLUtil.guessFileName(cleanUrl, contentDisposition, resolvedMime)

        var fileName = sanitizeFileName(baseFileName)
        if (fileName.isBlank()) {
            val ext = MimeTypeMap.getSingleton().getExtensionFromMimeType(resolvedMime)
                ?: streamType?.defaultExt?.removePrefix(".")
                ?: "bin"
            fileName = "xopener_${System.currentTimeMillis()}.$ext"
        }

        val displayTitle = customFileName?.trim()?.takeIf { it.isNotBlank() }
            ?: suggestedTitle?.trim()?.takeIf { it.isNotBlank() }
            ?: fileName

        // Stream via resumable HTTP so every download supports real Pause/Stop and HTTP Range Resume
        return if (!targetTreeUri.isNullOrBlank()) {
            enqueueSafCustomDownload(
                url = cleanUrl,
                fileName = fileName,
                displayTitle = displayTitle,
                mimeType = resolvedMime,
                treeUriStr = targetTreeUri,
                userAgent = userAgent,
                referer = referer,
                streamType = streamType
            )
        } else {
            enqueueDirectHttpFallbackDownload(
                url = cleanUrl,
                fileName = fileName,
                displayTitle = displayTitle,
                mimeType = resolvedMime,
                userAgent = userAgent,
                referer = referer,
                streamType = streamType
            )
        }
    }

    private fun enqueueDirectHttpFallbackDownload(
        url: String,
        fileName: String,
        displayTitle: String,
        mimeType: String,
        userAgent: String?,
        referer: String?,
        streamType: MediaStreamType?
    ): Result<DownloadRecord> {
        return runCatching {
            val outUri: Uri = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val values = ContentValues().apply {
                    put(MediaStore.Downloads.DISPLAY_NAME, fileName)
                    put(MediaStore.Downloads.MIME_TYPE, mimeType)
                    put(MediaStore.Downloads.RELATIVE_PATH, "${Environment.DIRECTORY_DOWNLOADS}/$SUBFOLDER_NAME")
                    put(MediaStore.Downloads.IS_PENDING, 1)
                }
                appContext.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                    ?: error("İndirilenler klasöründe dosya oluşturulamadı")
            } else {
                val downloadsDir = File(
                    Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
                    SUBFOLDER_NAME
                ).apply { mkdirs() }
                Uri.fromFile(File(downloadsDir, fileName))
            }

            val record = DownloadRecord(
                title = displayTitle,
                url = url,
                fileName = fileName,
                mimeType = mimeType,
                backend = DownloadBackend.SAF_CUSTOM,
                status = DownloadStatus.DOWNLOADING,
                streamType = streamType,
                localUri = outUri.toString(),
                referer = referer,
                targetTreeUri = null
            )
            if (!userAgent.isNullOrBlank()) recordUserAgents[record.id] = userAgent
            prependRecord(record)
            syncForegroundService()
            launchResumableHttpJob(record, outUri, startBytes = 0L, isSafDocument = false)
            record
        }
    }

    private fun enqueueSafCustomDownload(
        url: String,
        fileName: String,
        displayTitle: String,
        mimeType: String,
        treeUriStr: String,
        userAgent: String?,
        referer: String?,
        streamType: MediaStreamType?
    ): Result<DownloadRecord> {
        return runCatching {
            if (!verifySafFolderWritable(treeUriStr)) {
                error(appContext.getString(R.string.video_download_folder_missing_toast))
            }
            val treeUri = Uri.parse(treeUriStr)
            val docId = DocumentsContract.getTreeDocumentId(treeUri)
            val parentDocUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, docId)
            val createdUri = runCatching {
                DocumentsContract.createDocument(
                    appContext.contentResolver,
                    parentDocUri,
                    mimeType,
                    fileName
                )
            }.getOrNull() ?: if (mimeType != "application/octet-stream") {
                runCatching {
                    DocumentsContract.createDocument(
                        appContext.contentResolver,
                        parentDocUri,
                        "application/octet-stream",
                        fileName
                    )
                }.getOrNull()
            } else {
                null
            } ?: error(appContext.getString(R.string.video_download_folder_missing_toast))

            val record = DownloadRecord(
                title = displayTitle,
                url = url,
                fileName = fileName,
                mimeType = mimeType,
                backend = DownloadBackend.SAF_CUSTOM,
                status = DownloadStatus.DOWNLOADING,
                streamType = streamType,
                localUri = createdUri.toString(),
                referer = referer,
                targetTreeUri = treeUriStr
            )
            if (!userAgent.isNullOrBlank()) recordUserAgents[record.id] = userAgent
            prependRecord(record)
            syncForegroundService()
            launchResumableHttpJob(record, createdUri, startBytes = 0L, isSafDocument = true)
            record
        }
    }

    private fun launchResumableHttpJob(
        record: DownloadRecord,
        outUri: Uri,
        startBytes: Long,
        isSafDocument: Boolean
    ) {
        activeSafJobs.remove(record.id)?.cancel()
        val ua = recordUserAgents[record.id]
        val job = scope.launch {
            var conn: HttpURLConnection? = null
            var downloaded = startBytes.coerceAtLeast(0L)
            var total = record.totalBytes
            try {
                val cookies = runCatching { CookieManager.getInstance().getCookie(record.url) }.getOrNull()
                conn = (URL(record.url).openConnection() as HttpURLConnection).apply {
                    connectTimeout = 15_000
                    readTimeout = 30_000
                    instanceFollowRedirects = true
                    setRequestProperty("Accept", "*/*")
                    if (!ua.isNullOrBlank()) setRequestProperty("User-Agent", ua)
                    if (!cookies.isNullOrBlank()) setRequestProperty("Cookie", cookies)
                    if (!record.referer.isNullOrBlank()) setRequestProperty("Referer", record.referer)
                    if (downloaded > 0L) setRequestProperty("Range", "bytes=$downloaded-")
                }
                val code = conn.responseCode
                val isPartial = downloaded > 0L && code == HttpURLConnection.HTTP_PARTIAL
                if (!isPartial && downloaded > 0L) {
                    // Server does not support Range resume — restart from beginning
                    downloaded = 0L
                }
                if (code == HttpURLConnection.HTTP_PARTIAL) {
                    val contentRange = conn.getHeaderField("Content-Range")
                    val rangeTotal = contentRange?.substringAfterLast('/')?.trim()?.toLongOrNull()
                    if (rangeTotal != null && rangeTotal > 0L) {
                        total = rangeTotal
                    } else if (conn.contentLengthLong > 0L) {
                        total = downloaded + conn.contentLengthLong
                    }
                } else if (conn.contentLengthLong > 0L) {
                    total = conn.contentLengthLong
                }

                var lastEmitMs = 0L
                conn.inputStream.use { input ->
                    val output = if (isPartial) {
                        if (outUri.scheme == "file" && outUri.path != null) {
                            java.io.FileOutputStream(File(outUri.path!!), true)
                        } else {
                            runCatching { appContext.contentResolver.openOutputStream(outUri, "wa") }
                                .getOrNull()
                                ?: appContext.contentResolver.openOutputStream(outUri, "w")
                                ?: error("Dosya yazma akışı açılamadı")
                        }
                    } else {
                        appContext.contentResolver.openOutputStream(outUri, "w")
                            ?: error("Dosya yazma akışı açılamadı")
                    }
                    output.use { out ->
                        val buf = ByteArray(16 * 1024)
                        while (isActive) {
                            val read = input.read(buf)
                            if (read <= 0) break
                            out.write(buf, 0, read)
                            downloaded += read
                            val now = System.currentTimeMillis()
                            if (now - lastEmitMs >= 350L) {
                                lastEmitMs = now
                                val pct = if (total > 0L) {
                                    ((downloaded * 100L) / total).toInt().coerceIn(0, 99)
                                } else 0
                                updateRecord(record.id) {
                                    it.copy(
                                        status = DownloadStatus.DOWNLOADING,
                                        bytesDownloaded = downloaded,
                                        totalBytes = total,
                                        progressPercent = pct
                                    )
                                }
                                syncForegroundService()
                            }
                        }
                        out.flush()
                    }
                }

                if (!isActive) {
                    val pct = if (total > 0L) ((downloaded * 100L) / total).toInt().coerceIn(0, 99) else 0
                    updateRecord(record.id) {
                        it.copy(
                            status = DownloadStatus.PAUSED,
                            bytesDownloaded = downloaded,
                            totalBytes = total,
                            progressPercent = pct
                        )
                    }
                    syncForegroundService()
                    return@launch
                }

                if (!isSafDocument && outUri.scheme == "content" && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    val done = ContentValues().apply { put(MediaStore.Downloads.IS_PENDING, 0) }
                    runCatching { appContext.contentResolver.update(outUri, done, null, null) }
                } else if (outUri.scheme == "file" && outUri.path != null) {
                    MediaScannerConnection.scanFile(
                        appContext,
                        arrayOf(outUri.path!!),
                        arrayOf(record.mimeType),
                        null
                    )
                }
                val finalTotal = if (total > 0L) total else downloaded
                updateRecord(record.id) {
                    it.copy(
                        status = DownloadStatus.COMPLETED,
                        bytesDownloaded = downloaded,
                        totalBytes = finalTotal,
                        progressPercent = 100,
                        errorMessage = null
                    )
                }
                recordUserAgents.remove(record.id)
                syncForegroundService()
                XopenerSafDownloadService.notifyCompleted(appContext, record.id, record.title, finalTotal)
            } catch (t: Throwable) {
                if (t is kotlinx.coroutines.CancellationException) {
                    val pct = if (total > 0L) ((downloaded * 100L) / total).toInt().coerceIn(0, 99) else 0
                    updateRecord(record.id) {
                        it.copy(
                            status = DownloadStatus.PAUSED,
                            bytesDownloaded = downloaded,
                            totalBytes = total,
                            progressPercent = pct
                        )
                    }
                    syncForegroundService()
                } else {
                    if (downloaded == 0L) {
                        deleteDownloadUri(outUri, isSafDocument)
                    }
                    val errMsg = t.localizedMessage ?: "İndirme hatası"
                    updateRecord(record.id) {
                        it.copy(
                            status = DownloadStatus.FAILED,
                            bytesDownloaded = downloaded,
                            totalBytes = total,
                            errorMessage = errMsg
                        )
                    }
                    syncForegroundService()
                    XopenerSafDownloadService.notifyFailed(appContext, record.id, record.title, errMsg)
                }
            } finally {
                conn?.disconnect()
                activeSafJobs.remove(record.id, coroutineContext[Job])
                syncForegroundService()
            }
        }
        activeSafJobs[record.id] = job
    }

    private fun deleteDownloadUri(uri: Uri, isSafDocument: Boolean) {
        runCatching {
            when {
                isSafDocument || DocumentsContract.isDocumentUri(appContext, uri) -> {
                    DocumentsContract.deleteDocument(appContext.contentResolver, uri)
                }
                uri.scheme == "file" && uri.path != null -> {
                    File(uri.path!!).delete()
                }
                else -> {
                    appContext.contentResolver.delete(uri, null, null)
                }
            }
        }
    }

    /**
     * Saves a staged local temp file (from blob:/data: browser downloads) to either the
     * user's chosen SAF folder or the system Downloads directory.
     */
    fun enqueueStagedFileDownload(
        tempFilePath: String,
        fileName: String,
        mimeType: String,
        targetTreeUri: String?
    ): Result<DownloadRecord> {
        val tempFile = File(tempFilePath)
        if (!tempFile.exists() || tempFile.length() == 0L) {
            return Result.failure(IllegalArgumentException(appContext.getString(R.string.downloads_open_failed)))
        }
        val resolvedMime = mimeType.takeIf { it.isNotBlank() && it != "application/octet-stream" }
            ?: guessMimeFromUrl(fileName)
            ?: "application/octet-stream"
        val cleanName = sanitizeFileName(fileName).ifBlank {
            val ext = MimeTypeMap.getSingleton().getExtensionFromMimeType(resolvedMime) ?: "bin"
            "xopener_${System.currentTimeMillis()}.$ext"
        }
        val fileSize = tempFile.length()

        return runCatching {
            val outUri = writeFileToSingleDestination(
                sourceFile = tempFile,
                fileName = cleanName,
                mimeType = resolvedMime,
                targetTreeUri = targetTreeUri
            )
            runCatching { tempFile.delete() }

            val record = DownloadRecord(
                title = cleanName,
                url = "blob://saved/$cleanName",
                fileName = cleanName,
                mimeType = resolvedMime,
                backend = DownloadBackend.SAF_CUSTOM,
                status = DownloadStatus.COMPLETED,
                bytesDownloaded = fileSize,
                totalBytes = fileSize,
                progressPercent = 100,
                localUri = outUri.toString()
            )
            prependRecord(record)
            record
        }
    }

    fun sanitizeFileName(raw: String): String {
        return raw.replace(Regex("[^a-zA-Z0-9._\\-\\sğüşöçıİĞÜŞÖÇ]"), "_")
            .trim()
            .take(100)
    }

    fun suggestFileName(url: String, contentDisposition: String?, mimeType: String?): String {
        val resolvedMime = mimeType?.takeIf { it.isNotBlank() && it != "application/octet-stream" }
            ?: guessMimeFromUrl(url)
            ?: "application/octet-stream"
        val guessed = sanitizeFileName(URLUtil.guessFileName(url, contentDisposition, resolvedMime))
        return guessed.ifBlank {
            val ext = MimeTypeMap.getSingleton().getExtensionFromMimeType(resolvedMime) ?: "bin"
            "xopener_${System.currentTimeMillis()}.$ext"
        }
    }

    fun enqueueMediaStream(
        media: DetectedMedia,
        pageTitle: String? = null,
        userAgent: String? = null,
        customFileName: String? = null,
        targetTreeUri: String? = null,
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

        val cleanTitle = customFileName?.trim()?.takeIf { it.isNotBlank() }
            ?: pageTitle?.trim()?.takeIf { it.isNotBlank() && it.length <= 80 }
            ?: media.title.ifBlank { "video" }

        if (media.type == MediaStreamType.MP4) {
            val safeName = sanitizeFileName(cleanTitle)
                .removeSuffix(".mp4")
                .take(75)
                .ifBlank { "video" }
            val result = enqueueDirectDownload(
                url = media.url,
                userAgent = userAgent,
                contentDisposition = "attachment; filename=\"$safeName.mp4\"",
                mimeType = "video/mp4",
                suggestedTitle = "$safeName.mp4",
                referer = media.pageUrl.takeIf { it.isNotBlank() },
                streamType = MediaStreamType.MP4,
                customFileName = "$safeName.mp4",
                targetTreeUri = targetTreeUri
            )
            onResult(result)
            return
        }

        // HLS -> download & remux into a real playable MP4 saved to BOTH Downloads/xopener & Movies/xopener!
        // Falls back to Media3 only for encrypted HLS or DASH streams.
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

            if (media.type == MediaStreamType.HLS) {
                if (!targetTreeUri.isNullOrBlank() && !verifySafFolderWritable(targetTreeUri)) {
                    withContext(Dispatchers.Main) {
                        onResult(
                            Result.failure(
                                IllegalStateException(
                                    appContext.getString(R.string.video_download_folder_missing_toast)
                                )
                            )
                        )
                    }
                    return@launch
                }
                val safeBase = sanitizeFileName(cleanTitle)
                    .removeSuffix(".m3u8")
                    .removeSuffix(".mp4")
                    .removeSuffix(".ts")
                    .take(70)
                    .ifBlank { "video_${System.currentTimeMillis()}" }
                val record = DownloadRecord(
                    title = cleanTitle,
                    url = media.url,
                    fileName = "$safeBase.ts",
                    mimeType = "video/mp2t",
                    backend = DownloadBackend.SAF_CUSTOM,
                    status = DownloadStatus.DOWNLOADING,
                    streamType = MediaStreamType.HLS,
                    referer = media.pageUrl.takeIf { it.isNotBlank() },
                    targetTreeUri = targetTreeUri
                )
                if (!userAgent.isNullOrBlank()) recordUserAgents[record.id] = userAgent
                prependRecord(record)
                syncForegroundService()
                withContext(Dispatchers.Main) { onResult(Result.success(record)) }

                val hlsJob = scope.launch {
                    val workDir = File(appContext.cacheDir, "hls_export_${record.id}").apply { mkdirs() }
                    var lastEmitMs = 0L
                    try {
                        val hlsRes = HlsMp4Downloader.downloadToFile(
                            playlistUrl = media.url,
                            workDir = workDir,
                            baseName = safeBase,
                            userAgent = userAgent,
                            cookies = cookies,
                            referer = media.pageUrl.takeIf { it.isNotBlank() },
                            isCancelled = { !isActive },
                            onProgress = { bytes, pct ->
                                val now = System.currentTimeMillis()
                                if (now - lastEmitMs >= 350L || pct >= 95) {
                                    lastEmitMs = now
                                    updateRecord(record.id) {
                                        it.copy(
                                            status = DownloadStatus.DOWNLOADING,
                                            bytesDownloaded = bytes,
                                            progressPercent = pct
                                        )
                                    }
                                    syncForegroundService()
                                }
                            }
                        )
                        val finalName = "$safeBase${hlsRes.fileExtension}"
                        val primaryUri = writeFileToSingleDestination(
                            sourceFile = hlsRes.outputFile,
                            fileName = finalName,
                            mimeType = hlsRes.mimeType,
                            targetTreeUri = targetTreeUri
                        )
                        updateRecord(record.id) {
                            it.copy(
                                fileName = finalName,
                                mimeType = hlsRes.mimeType,
                                status = DownloadStatus.COMPLETED,
                                bytesDownloaded = hlsRes.bytesWritten,
                                totalBytes = hlsRes.bytesWritten,
                                progressPercent = 100,
                                localUri = primaryUri.toString(),
                                targetTreeUri = targetTreeUri,
                                errorMessage = null
                            )
                        }
                        recordUserAgents.remove(record.id)
                        syncForegroundService()
                        XopenerSafDownloadService.notifyCompleted(
                            appContext,
                            record.id,
                            record.title,
                            hlsRes.bytesWritten
                        )
                    } catch (_: HlsMp4Downloader.HlsEncryptedException) {
                        // Only unsupported SAMPLE-AES / DRM streams fall back to Media3 offline cache
                        fallbackEnqueueMedia3(record.id, media, cleanTitle, userAgent, cookies)
                        syncForegroundService()
                    } catch (_: kotlinx.coroutines.CancellationException) {
                        updateRecord(record.id) { it.copy(status = DownloadStatus.PAUSED) }
                        syncForegroundService()
                    } catch (t: Throwable) {
                        val errMsg = t.localizedMessage ?: "HLS indirme hatası"
                        updateRecord(record.id) {
                            it.copy(
                                status = DownloadStatus.FAILED,
                                errorMessage = errMsg
                            )
                        }
                        syncForegroundService()
                        XopenerSafDownloadService.notifyFailed(appContext, record.id, record.title, errMsg)
                    } finally {
                        runCatching { workDir.deleteRecursively() }
                        activeSafJobs.remove(record.id, coroutineContext[Job])
                        syncForegroundService()
                    }
                }
                activeSafJobs[record.id] = hlsJob
                return@launch
            }

            enqueueMedia3Internal(media, cleanTitle, userAgent, cookies, onResult)
        }
    }

    private fun fallbackEnqueueMedia3(
        existingRecordId: String,
        media: DetectedMedia,
        cleanTitle: String,
        userAgent: String?,
        cookies: String?
    ) {
        val reqId = "m3_" + UUID.randomUUID().toString()
        val safeMime = when (media.type) {
            MediaStreamType.HLS -> MimeTypes.APPLICATION_M3U8
            MediaStreamType.DASH -> MimeTypes.APPLICATION_MPD
            else -> MimeTypes.VIDEO_MP4
        }
        val fileName = sanitizeFileName(cleanTitle).take(70).ifBlank { "stream" } + media.type.defaultExt
        runCatching {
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
                false
            )
            updateRecord(existingRecordId) {
                it.copy(
                    fileName = fileName,
                    mimeType = safeMime,
                    backend = DownloadBackend.MEDIA3,
                    status = DownloadStatus.QUEUED,
                    media3RequestId = reqId,
                    errorMessage = null
                )
            }
        }.onFailure { t ->
            updateRecord(existingRecordId) {
                it.copy(status = DownloadStatus.FAILED, errorMessage = t.localizedMessage ?: "İndirme hatası")
            }
        }
    }

    private suspend fun enqueueMedia3Internal(
        media: DetectedMedia,
        cleanTitle: String,
        userAgent: String?,
        cookies: String?,
        onResult: (Result<DownloadRecord>) -> Unit
    ) {
        val reqId = "m3_" + UUID.randomUUID().toString()
        val safeMime = when (media.type) {
            MediaStreamType.HLS -> MimeTypes.APPLICATION_M3U8
            MediaStreamType.DASH -> MimeTypes.APPLICATION_MPD
            else -> MimeTypes.VIDEO_MP4
        }
        val ext = media.type.defaultExt
        val fileName = sanitizeFileName(cleanTitle).take(70).ifBlank { "stream" } + ext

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
                false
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
        when (record.backend) {
            DownloadBackend.MEDIA3 -> {
                if (record.media3RequestId != null) {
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
            DownloadBackend.SAF_CUSTOM -> {
                activeSafJobs.remove(record.id)?.cancel()
                updateRecord(record.id) { it.copy(status = DownloadStatus.PAUSED) }
                syncForegroundService()
            }
            DownloadBackend.DOWNLOAD_MANAGER -> {
                if (record.systemDownloadId >= 0L) {
                    runCatching { systemDm.remove(record.systemDownloadId) }
                }
                updateRecord(record.id) {
                    it.copy(status = DownloadStatus.PAUSED, systemDownloadId = -1L)
                }
            }
        }
    }

    fun resumeDownload(record: DownloadRecord) {
        when (record.backend) {
            DownloadBackend.MEDIA3 -> {
                if (record.media3RequestId != null) {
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
            DownloadBackend.SAF_CUSTOM -> {
                val uriStr = record.localUri
                if (record.streamType != MediaStreamType.HLS &&
                    !uriStr.isNullOrBlank() &&
                    (record.url.startsWith("http://") || record.url.startsWith("https://"))
                ) {
                    val uri = Uri.parse(uriStr)
                    val isSafDoc = runCatching { DocumentsContract.isDocumentUri(appContext, uri) }.getOrDefault(false)
                    updateRecord(record.id) { it.copy(status = DownloadStatus.DOWNLOADING, errorMessage = null) }
                    syncForegroundService()
                    launchResumableHttpJob(
                        record = record.copy(status = DownloadStatus.DOWNLOADING),
                        outUri = uri,
                        startBytes = record.bytesDownloaded.coerceAtLeast(0L),
                        isSafDocument = isSafDoc
                    )
                } else {
                    retryDownload(record, recordUserAgents[record.id]) {}
                }
            }
            DownloadBackend.DOWNLOAD_MANAGER -> {
                if (record.url.startsWith("http://") || record.url.startsWith("https://")) {
                    retryDownload(record, recordUserAgents[record.id]) {}
                }
            }
        }
    }

    fun removeDownload(record: DownloadRecord) {
        recordUserAgents.remove(record.id)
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
            DownloadBackend.SAF_CUSTOM -> {
                activeSafJobs.remove(record.id)?.cancel()
                record.localUri?.let { uriStr ->
                    val uri = Uri.parse(uriStr)
                    val isSafDoc = runCatching { DocumentsContract.isDocumentUri(appContext, uri) }.getOrDefault(false)
                    deleteDownloadUri(uri, isSafDoc)
                }
                record.secondaryMediaUri?.let { secStr ->
                    val secUri = Uri.parse(secStr)
                    deleteDownloadUri(secUri, isSafDocument = false)
                }
            }
        }
        val next = _downloads.value.filterNot { it.id == record.id }
        _downloads.value = next
        persistRecords(next)
    }

    fun retryDownload(record: DownloadRecord, userAgent: String? = null, onResult: (Result<DownloadRecord>) -> Unit) {
        val preservedTreeUri = record.targetTreeUri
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
                targetTreeUri = preservedTreeUri,
                onResult = onResult
            )
        } else {
            val res = enqueueDirectDownload(
                url = record.url,
                userAgent = userAgent,
                mimeType = record.mimeType,
                suggestedTitle = record.title,
                referer = record.referer,
                targetTreeUri = preservedTreeUri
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
                DownloadBackend.SAF_CUSTOM -> rec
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
                        secondaryMediaUri = o.optString("secondaryMediaUri").takeIf { it.isNotBlank() },
                        systemDownloadId = o.optLong("systemDownloadId", -1L),
                        media3RequestId = o.optString("media3RequestId").takeIf { it.isNotBlank() },
                        referer = o.optString("referer").takeIf { it.isNotBlank() },
                        targetTreeUri = o.optString("targetTreeUri").takeIf { it.isNotBlank() },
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
                    r.secondaryMediaUri?.let { put("secondaryMediaUri", it) }
                    put("systemDownloadId", r.systemDownloadId)
                    r.media3RequestId?.let { put("media3RequestId", it) }
                    r.referer?.let { put("referer", it) }
                    r.targetTreeUri?.let { put("targetTreeUri", it) }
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
        private const val SUBFOLDER_NAME = "xopener"
        private val VIDEO_EXTENSIONS = setOf("mp4", "mkv", "webm", "mov", "avi", "m4v", "3gp", "ts", "flv", "wmv")
    }
}
