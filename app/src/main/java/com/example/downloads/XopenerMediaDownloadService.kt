package com.example.downloads

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.os.Build
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.offline.Download
import androidx.media3.exoplayer.offline.DownloadManager
import androidx.media3.exoplayer.offline.DownloadService
import androidx.media3.exoplayer.scheduler.Scheduler
import com.example.R

@OptIn(UnstableApi::class)
class XopenerMediaDownloadService : DownloadService(
    Media3DownloadInfra.FOREGROUND_NOTIFICATION_ID,
    DEFAULT_FOREGROUND_NOTIFICATION_UPDATE_INTERVAL,
    Media3DownloadInfra.NOTIFICATION_CHANNEL_ID,
    R.string.downloads_channel_name,
    R.string.downloads_channel_desc
) {
    override fun onCreate() {
        createChannelIfNeeded()
        super.onCreate()
    }

    private fun createChannelIfNeeded() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
            val existing = nm.getNotificationChannel(Media3DownloadInfra.NOTIFICATION_CHANNEL_ID)
            if (existing == null) {
                val channel = NotificationChannel(
                    Media3DownloadInfra.NOTIFICATION_CHANNEL_ID,
                    getString(R.string.downloads_channel_name),
                    NotificationManager.IMPORTANCE_LOW
                ).apply {
                    description = getString(R.string.downloads_channel_desc)
                }
                nm.createNotificationChannel(channel)
            }
        }
    }

    override fun getDownloadManager(): DownloadManager {
        return Media3DownloadInfra.getDownloadManager(this)
    }

    override fun getScheduler(): Scheduler? = null

    override fun getForegroundNotification(
        downloads: MutableList<Download>,
        notMetRequirements: Int
    ): Notification {
        val message = when (downloads.size) {
            0 -> getString(R.string.downloads_title)
            1 -> getString(R.string.downloads_status_downloading)
            else -> "${downloads.size} video indiriliyor"
        }
        return Media3DownloadInfra.getNotificationHelper(this).buildProgressNotification(
            this,
            android.R.drawable.stat_sys_download,
            /* contentIntent = */ null,
            message,
            downloads,
            notMetRequirements
        )
    }
}
