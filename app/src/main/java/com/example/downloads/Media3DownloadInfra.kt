package com.example.downloads

import android.content.Context
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.database.StandaloneDatabaseProvider
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.cache.Cache
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.cache.NoOpCacheEvictor
import androidx.media3.datasource.cache.SimpleCache
import androidx.media3.exoplayer.offline.DefaultDownloadIndex
import androidx.media3.exoplayer.offline.DefaultDownloaderFactory
import androidx.media3.exoplayer.offline.DownloadManager
import androidx.media3.exoplayer.offline.DownloadNotificationHelper
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors

@OptIn(UnstableApi::class)
object Media3DownloadInfra {
    const val NOTIFICATION_CHANNEL_ID = "xopener_media_downloads"
    const val FOREGROUND_NOTIFICATION_ID = 4201

    @Volatile
    private var initialized = false

    private lateinit var databaseProvider: StandaloneDatabaseProvider
    private lateinit var cache: SimpleCache
    private lateinit var httpDataSourceFactory: DefaultHttpDataSource.Factory
    private lateinit var manager: DownloadManager
    private lateinit var notifHelper: DownloadNotificationHelper

    // Store per-request optional Cookie/Referer/User-Agent headers for HLS/DASH streams
    private val extraHeadersByRequestId = ConcurrentHashMap<String, Map<String, String>>()

    fun ensureInitialized(context: Context) {
        if (initialized) return
        synchronized(this) {
            if (initialized) return
            val appContext = context.applicationContext
            databaseProvider = StandaloneDatabaseProvider(appContext)
            val downloadDir = File(appContext.filesDir, "xopener_media3_downloads").apply { mkdirs() }
            cache = SimpleCache(downloadDir, NoOpCacheEvictor(), databaseProvider)
            httpDataSourceFactory = DefaultHttpDataSource.Factory()
                .setAllowCrossProtocolRedirects(true)
                .setConnectTimeoutMs(20_000)
                .setReadTimeoutMs(30_000)

            val downloadIndex = DefaultDownloadIndex(databaseProvider)
            val cacheDataSourceFactory = CacheDataSource.Factory()
                .setCache(cache)
                .setUpstreamDataSourceFactory(httpDataSourceFactory)
                .setCacheWriteDataSinkFactory(null)

            val executor = Executors.newFixedThreadPool(2)
            val downloaderFactory = DefaultDownloaderFactory(cacheDataSourceFactory, executor)
            manager = DownloadManager(appContext, downloadIndex, downloaderFactory).apply {
                maxParallelDownloads = 2
            }
            notifHelper = DownloadNotificationHelper(appContext, NOTIFICATION_CHANNEL_ID)
            initialized = true
        }
    }

    fun applyRequestHeaders(requestId: String, userAgent: String?, cookies: String?, referer: String?) {
        val headers = HashMap<String, String>()
        if (!cookies.isNullOrBlank()) headers["Cookie"] = cookies
        if (!referer.isNullOrBlank()) headers["Referer"] = referer
        if (headers.isNotEmpty()) {
            extraHeadersByRequestId[requestId] = headers
            runCatching { httpDataSourceFactory.setDefaultRequestProperties(headers) }
        }
        if (!userAgent.isNullOrBlank()) {
            runCatching { httpDataSourceFactory.setUserAgent(userAgent) }
        }
    }

    fun getDownloadManager(context: Context): DownloadManager {
        ensureInitialized(context)
        return manager
    }

    fun getDownloadCache(context: Context): Cache {
        ensureInitialized(context)
        return cache
    }

    fun getReadOnlyCacheDataSourceFactory(context: Context): DataSource.Factory {
        ensureInitialized(context)
        return CacheDataSource.Factory()
            .setCache(cache)
            .setUpstreamDataSourceFactory(httpDataSourceFactory)
            .setCacheWriteDataSinkFactory(null)
    }

    fun getNotificationHelper(context: Context): DownloadNotificationHelper {
        ensureInitialized(context)
        return notifHelper
    }
}
