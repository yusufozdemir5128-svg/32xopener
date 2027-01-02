package com.example.downloads

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.example.MainActivity
import com.example.R
import java.util.Locale

/**
 * Foreground service keeping direct HTTP & HLS downloads alive when the app is backgrounded,
 * showing live progress notifications with completion/failure summaries.
 */
class XopenerSafDownloadService : Service() {

    private var wakeLock: PowerManager.WakeLock? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        ensureChannel(this)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        ensureChannel(this)
        val action = intent?.action ?: ACTION_SYNC_FOREGROUND

        when (action) {
            ACTION_PAUSE_ALL -> {
                activePauseAllCallback?.invoke()
                stopForegroundSafely()
                return START_NOT_STICKY
            }
            ACTION_STOP_IF_IDLE -> {
                val active = currentSnapshotProvider?.invoke().orEmpty()
                if (active.isEmpty()) {
                    stopForegroundSafely()
                    return START_NOT_STICKY
                }
                promoteAndNotify(active)
                return START_STICKY
            }
            else -> {
                val active = currentSnapshotProvider?.invoke().orEmpty()
                if (active.isEmpty()) {
                    // Always call startForeground once if started with startForegroundService to avoid ANR/crash
                    promotePlaceholder()
                    stopForegroundSafely()
                    return START_NOT_STICKY
                }
                promoteAndNotify(active)
                return START_STICKY
            }
        }
    }

    private fun acquireWakeLockIfNeeded() {
        if (wakeLock?.isHeld == true) return
        runCatching {
            val pm = getSystemService(Context.POWER_SERVICE) as? PowerManager ?: return
            wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "xopener:downloads").apply {
                setReferenceCounted(false)
                acquire(30L * 60L * 1000L) // Safety cap: 30 minutes max
            }
        }
    }

    private fun releaseWakeLock() {
        runCatching {
            if (wakeLock?.isHeld == true) {
                wakeLock?.release()
            }
        }
        wakeLock = null
    }

    private fun promotePlaceholder() {
        val notification = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle(getString(R.string.downloads_title))
            .setContentText(getString(R.string.downloads_status_downloading))
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .build()
        startForegroundCompat(notification)
    }

    private fun promoteAndNotify(active: List<ActiveDownloadSnapshot>) {
        acquireWakeLockIfNeeded()
        val notification = buildProgressNotification(this, active)
        startForegroundCompat(notification)
    }

    private fun startForegroundCompat(notification: Notification) {
        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
        } else {
            0
        }
        runCatching {
            ServiceCompat.startForeground(this, FOREGROUND_NOTIFICATION_ID, notification, type)
        }.onFailure {
            runCatching { startForeground(FOREGROUND_NOTIFICATION_ID, notification) }
        }
    }

    private fun stopForegroundSafely() {
        releaseWakeLock()
        runCatching {
            ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        }
        stopSelf()
    }

    override fun onDestroy() {
        releaseWakeLock()
        super.onDestroy()
    }

    data class ActiveDownloadSnapshot(
        val id: String,
        val title: String,
        val progressPercent: Int,
        val bytesDownloaded: Long,
        val totalBytes: Long
    )

    companion object {
        const val CHANNEL_ID = Media3DownloadInfra.NOTIFICATION_CHANNEL_ID
        const val FOREGROUND_NOTIFICATION_ID = 4210
        const val ACTION_SYNC_FOREGROUND = "com.example.downloads.ACTION_SYNC_FOREGROUND"
        const val ACTION_STOP_IF_IDLE = "com.example.downloads.ACTION_STOP_IF_IDLE"
        const val ACTION_PAUSE_ALL = "com.example.downloads.ACTION_PAUSE_ALL"

        @Volatile
        var currentSnapshotProvider: (() -> List<ActiveDownloadSnapshot>)? = null

        @Volatile
        var activePauseAllCallback: (() -> Unit)? = null

        fun ensureChannel(context: Context) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
                if (nm.getNotificationChannel(CHANNEL_ID) == null) {
                    val channel = NotificationChannel(
                        CHANNEL_ID,
                        context.getString(R.string.downloads_channel_name),
                        NotificationManager.IMPORTANCE_LOW
                    ).apply {
                        description = context.getString(R.string.downloads_channel_desc)
                        setShowBadge(false)
                    }
                    nm.createNotificationChannel(channel)
                }
            }
        }

        fun sync(context: Context, active: List<ActiveDownloadSnapshot>) {
            ensureChannel(context)
            val appCtx = context.applicationContext
            val nm = appCtx.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
            if (active.isNotEmpty()) {
                val intent = Intent(appCtx, XopenerSafDownloadService::class.java).apply {
                    action = ACTION_SYNC_FOREGROUND
                }
                runCatching {
                    ContextCompat.startForegroundService(appCtx, intent)
                }.onFailure {
                    // Fallback: still display notification even if OS denies background FGS start
                    nm?.notify(FOREGROUND_NOTIFICATION_ID, buildProgressNotification(appCtx, active))
                }
                nm?.notify(FOREGROUND_NOTIFICATION_ID, buildProgressNotification(appCtx, active))
            } else {
                nm?.cancel(FOREGROUND_NOTIFICATION_ID)
                val intent = Intent(appCtx, XopenerSafDownloadService::class.java).apply {
                    action = ACTION_STOP_IF_IDLE
                }
                runCatching { appCtx.startService(intent) }
            }
        }

        fun notifyCompleted(context: Context, recordId: String, title: String, totalBytes: Long) {
            ensureChannel(context)
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
            val openIntent = buildOpenAppIntent(context)
            val text = if (totalBytes > 0L) {
                "${context.getString(R.string.downloads_notif_completed)} • ${formatBytes(totalBytes)}"
            } else {
                context.getString(R.string.downloads_notif_completed)
            }
            val n = NotificationCompat.Builder(context, CHANNEL_ID)
                .setSmallIcon(android.R.drawable.stat_sys_download_done)
                .setContentTitle(title)
                .setContentText(text)
                .setAutoCancel(true)
                .setContentIntent(openIntent)
                .setPriority(NotificationCompat.PRIORITY_LOW)
                .build()
            nm.notify(4300 + (recordId.hashCode() and 0x0FFF), n)
        }

        fun notifyFailed(context: Context, recordId: String, title: String, reason: String?) {
            ensureChannel(context)
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
            val openIntent = buildOpenAppIntent(context)
            val text = reason?.takeIf { it.isNotBlank() }
                ?: context.getString(R.string.downloads_notif_failed)
            val n = NotificationCompat.Builder(context, CHANNEL_ID)
                .setSmallIcon(android.R.drawable.stat_notify_error)
                .setContentTitle(title)
                .setContentText(text)
                .setAutoCancel(true)
                .setContentIntent(openIntent)
                .setPriority(NotificationCompat.PRIORITY_LOW)
                .build()
            nm.notify(4300 + (recordId.hashCode() and 0x0FFF), n)
        }

        private fun buildProgressNotification(
            context: Context,
            active: List<ActiveDownloadSnapshot>
        ): Notification {
            val openIntent = buildOpenAppIntent(context)
            val pauseIntent = PendingIntent.getService(
                context,
                991,
                Intent(context, XopenerSafDownloadService::class.java).apply { action = ACTION_PAUSE_ALL },
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )

            val title: String
            val contentText: String
            val progressPct: Int
            val indeterminate: Boolean

            if (active.size == 1) {
                val item = active.first()
                title = item.title
                val hasPct = item.progressPercent > 0 || item.totalBytes > 0L
                progressPct = item.progressPercent.coerceIn(0, 100)
                indeterminate = !hasPct
                contentText = buildString {
                    if (hasPct) append("$progressPct% • ")
                    append(formatBytes(item.bytesDownloaded))
                    if (item.totalBytes > 0L) {
                        append(" / ")
                        append(formatBytes(item.totalBytes))
                    }
                }
            } else {
                title = context.getString(R.string.downloads_notif_multi, active.size)
                val avgPct = active.map { it.progressPercent.coerceIn(0, 100) }.average().toInt()
                val sumBytes = active.sumOf { it.bytesDownloaded.coerceAtLeast(0L) }
                val anyPct = active.any { it.progressPercent > 0 || it.totalBytes > 0L }
                progressPct = avgPct
                indeterminate = !anyPct
                contentText = if (anyPct) "$avgPct% • ${formatBytes(sumBytes)}" else formatBytes(sumBytes)
            }

            return NotificationCompat.Builder(context, CHANNEL_ID)
                .setSmallIcon(android.R.drawable.stat_sys_download)
                .setContentTitle(title)
                .setContentText(contentText)
                .setProgress(100, progressPct, indeterminate)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setSilent(true)
                .setContentIntent(openIntent)
                .addAction(
                    android.R.drawable.ic_media_pause,
                    context.getString(R.string.downloads_notif_pause),
                    pauseIntent
                )
                .setPriority(NotificationCompat.PRIORITY_LOW)
                .setCategory(NotificationCompat.CATEGORY_PROGRESS)
                .build()
        }

        private fun buildOpenAppIntent(context: Context): PendingIntent {
            val intent = Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            }
            return PendingIntent.getActivity(
                context,
                990,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
        }

        private fun formatBytes(bytes: Long): String {
            val b = bytes.coerceAtLeast(0L)
            return when {
                b >= 1_073_741_824L -> String.format(Locale.US, "%.2f GB", b / 1_073_741_824.0)
                b >= 1_048_576L -> String.format(Locale.US, "%.1f MB", b / 1_048_576.0)
                b >= 1_024L -> String.format(Locale.US, "%.0f KB", b / 1_024.0)
                else -> "$b B"
            }
        }
    }
}
