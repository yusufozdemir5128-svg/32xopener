package com.example.ui.browser

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.VideoLibrary
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.downloads.DownloadBackend
import com.example.downloads.DownloadRecord
import com.example.downloads.DownloadStatus
import com.example.downloads.MediaStreamType
import java.util.Locale

private enum class DownloadFilter {
    ALL, ACTIVE, COMPLETED, STREAMS
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DownloadsScreen(
    downloads: List<DownloadRecord>,
    onClose: () -> Unit,
    onOpenLocalFile: () -> Unit,
    onOpenRecord: (DownloadRecord) -> Unit,
    onShareRecord: (DownloadRecord) -> Unit,
    onPauseRecord: (DownloadRecord) -> Unit,
    onResumeRecord: (DownloadRecord) -> Unit,
    onRetryRecord: (DownloadRecord) -> Unit,
    onDeleteRecord: (DownloadRecord) -> Unit,
    onClearCompleted: () -> Unit,
    onVisitRecord: (String) -> Unit = {}
) {
    BackHandler { onClose() }

    var selectedFilter by remember { mutableStateOf(DownloadFilter.ALL) }
    val activeCount = remember(downloads) {
        downloads.count { it.status == DownloadStatus.QUEUED || it.status == DownloadStatus.DOWNLOADING }
    }
    val hasCompletedOrFailed = remember(downloads) {
        downloads.any { it.status == DownloadStatus.COMPLETED || it.status == DownloadStatus.FAILED }
    }
    val filtered = remember(downloads, selectedFilter) {
        when (selectedFilter) {
            DownloadFilter.ALL -> downloads
            DownloadFilter.ACTIVE -> downloads.filter {
                it.status == DownloadStatus.QUEUED ||
                    it.status == DownloadStatus.DOWNLOADING ||
                    it.status == DownloadStatus.PAUSED
            }
            DownloadFilter.COMPLETED -> downloads.filter { it.status == DownloadStatus.COMPLETED }
            DownloadFilter.STREAMS -> downloads.filter {
                it.backend == DownloadBackend.MEDIA3 || it.streamType != null
            }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    colors = listOf(
                        MaterialTheme.colorScheme.background,
                        MaterialTheme.colorScheme.surfaceContainerLowest
                    )
                )
            )
            .statusBarsPadding()
            .navigationBarsPadding()
    ) {
        TopAppBar(
            title = {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = stringResource(R.string.downloads_title),
                        style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold)
                    )
                    if (activeCount > 0) {
                        Surface(
                            shape = CircleShape,
                            color = MaterialTheme.colorScheme.primary.copy(alpha = 0.2f)
                        ) {
                            Text(
                                text = activeCount.toString(),
                                color = MaterialTheme.colorScheme.primary,
                                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                            )
                        }
                    }
                }
            },
            navigationIcon = {
                IconButton(
                    onClick = onClose,
                    modifier = Modifier.testTag("downloads_back_button")
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                        contentDescription = stringResource(R.string.cd_back)
                    )
                }
            },
            actions = {
                IconButton(
                    onClick = onOpenLocalFile,
                    modifier = Modifier.testTag("downloads_open_file_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.FolderOpen,
                        contentDescription = stringResource(R.string.cd_open_file),
                        tint = MaterialTheme.colorScheme.primary
                    )
                }
                if (hasCompletedOrFailed) {
                    IconButton(
                        onClick = onClearCompleted,
                        modifier = Modifier.testTag("downloads_clear_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.DeleteSweep,
                            contentDescription = stringResource(R.string.downloads_clear_completed)
                        )
                    }
                }
            },
            colors = TopAppBarDefaults.topAppBarColors(
                containerColor = Color.Transparent,
                titleContentColor = MaterialTheme.colorScheme.onBackground,
                navigationIconContentColor = MaterialTheme.colorScheme.onBackground,
                actionIconContentColor = MaterialTheme.colorScheme.onBackground
            )
        )

        // Filter chip row
        LazyRow(
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            val chips = listOf(
                DownloadFilter.ALL to R.string.downloads_filter_all,
                DownloadFilter.ACTIVE to R.string.downloads_filter_active,
                DownloadFilter.COMPLETED to R.string.downloads_filter_completed,
                DownloadFilter.STREAMS to R.string.downloads_filter_streams
            )
            items(chips) { (filter, labelRes) ->
                val selected = selectedFilter == filter
                FilterChip(
                    selected = selected,
                    onClick = { selectedFilter = filter },
                    label = {
                        Text(
                            text = stringResource(labelRes),
                            maxLines = 1,
                            style = MaterialTheme.typography.labelLarge
                        )
                    },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                        selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer
                    ),
                    modifier = Modifier.testTag("downloads_filter_${filter.name.lowercase(Locale.ROOT)}")
                )
            }
        }

        Spacer(modifier = Modifier.height(6.dp))

        AnimatedVisibility(
            visible = filtered.isEmpty(),
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.weight(1f)
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 32.dp),
                contentAlignment = Alignment.Center
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Surface(
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        modifier = Modifier.size(72.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Rounded.Download,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(34.dp)
                            )
                        }
                    }
                    Text(
                        text = stringResource(R.string.downloads_empty_title),
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                        color = MaterialTheme.colorScheme.onBackground
                    )
                    Text(
                        text = stringResource(R.string.downloads_empty_desc),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center
                    )
                }
            }
        }

        if (filtered.isNotEmpty()) {
            LazyColumn(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                items(filtered, key = { it.id }) { record ->
                    DownloadItemCard(
                        record = record,
                        onOpen = { onOpenRecord(record) },
                        onVisit = onVisitRecord,
                        onShare = { onShareRecord(record) },
                        onPause = { onPauseRecord(record) },
                        onResume = { onResumeRecord(record) },
                        onRetry = { onRetryRecord(record) },
                        onDelete = { onDeleteRecord(record) }
                    )
                }
            }
        }
    }
}

@Composable
private fun DownloadItemCard(
    record: DownloadRecord,
    onOpen: () -> Unit,
    onVisit: (String) -> Unit,
    onShare: () -> Unit,
    onPause: () -> Unit,
    onResume: () -> Unit,
    onRetry: () -> Unit,
    onDelete: () -> Unit
) {
    val (icon, accentColor) = remember(record.mimeType, record.streamType, record.fileName) {
        when {
            record.streamType == MediaStreamType.HLS -> Icons.Rounded.VideoLibrary to Color(0xFF38BDF8)
            record.streamType == MediaStreamType.DASH -> Icons.Rounded.VideoLibrary to Color(0xFFA78BFA)
            record.streamType == MediaStreamType.MP4 || record.mimeType.startsWith("video/") ->
                Icons.Rounded.Movie to Color(0xFF4ADE80)
            record.mimeType.startsWith("image/") -> Icons.Rounded.Image to Color(0xFFFBBF24)
            record.mimeType.contains("html") -> Icons.Rounded.Description to Color(0xFFFB7185)
            else -> Icons.Rounded.Description to Color(0xFF94A3B8)
        }
    }

    val statusText = when (record.status) {
        DownloadStatus.QUEUED -> stringResource(R.string.downloads_status_queued)
        DownloadStatus.DOWNLOADING -> stringResource(R.string.downloads_status_downloading)
        DownloadStatus.PAUSED -> stringResource(R.string.downloads_status_paused)
        DownloadStatus.COMPLETED -> stringResource(R.string.downloads_status_completed)
        DownloadStatus.FAILED -> stringResource(R.string.downloads_status_failed)
    }

    val sizeSummary = remember(record.bytesDownloaded, record.totalBytes, record.status) {
        val dl = formatBytes(record.bytesDownloaded)
        when {
            record.status == DownloadStatus.COMPLETED && record.bytesDownloaded > 0L -> dl
            record.totalBytes > 0L -> "$dl / ${formatBytes(record.totalBytes)}"
            record.bytesDownloaded > 0L -> dl
            else -> ""
        }
    }

    val isActive = record.status == DownloadStatus.DOWNLOADING || record.status == DownloadStatus.QUEUED
    val isCompleted = record.status == DownloadStatus.COMPLETED
    val isPaused = record.status == DownloadStatus.PAUSED
    val isFailed = record.status == DownloadStatus.FAILED
    val isPlayable = isCompleted && (record.backend == DownloadBackend.MEDIA3 || record.mimeType.startsWith("video/"))
    val visitUrl = remember(record.referer, record.url) {
        val ref = record.referer?.trim().orEmpty()
        val direct = record.url.trim()
        when {
            ref.startsWith("http://", ignoreCase = true) || ref.startsWith("https://", ignoreCase = true) -> ref
            direct.startsWith("http://", ignoreCase = true) || direct.startsWith("https://", ignoreCase = true) -> direct
            else -> null
        }
    }
    val primaryColor = MaterialTheme.colorScheme.primary

    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f)),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("download_card_${record.id}")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = accentColor.copy(alpha = 0.16f),
                    border = BorderStroke(1.dp, accentColor.copy(alpha = 0.35f)),
                    modifier = Modifier.size(44.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = if (isFailed) Icons.Rounded.ErrorOutline else icon,
                            contentDescription = null,
                            tint = if (isFailed) MaterialTheme.colorScheme.error else accentColor,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                }

                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = record.title,
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = if (sizeSummary.isNotEmpty()) "$statusText · $sizeSummary" else statusText,
                        style = MaterialTheme.typography.labelSmall,
                        color = if (isFailed) MaterialTheme.colorScheme.error
                        else MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            if (isActive || isPaused) {
                LinearProgressIndicator(
                    progress = {
                        if (record.totalBytes > 0L || record.progressPercent > 0) {
                            (record.progressPercent.coerceIn(0, 100)) / 100f
                        } else {
                            0f
                        }
                    },
                    color = if (isPaused) MaterialTheme.colorScheme.onSurfaceVariant else accentColor,
                    trackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(5.dp)
                        .clip(RoundedCornerShape(3.dp))
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.Start,
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (visitUrl != null) {
                    Surface(
                        onClick = { onVisit(visitUrl) },
                        shape = RoundedCornerShape(999.dp),
                        color = primaryColor.copy(alpha = 0.16f),
                        border = BorderStroke(1.dp, primaryColor.copy(alpha = 0.45f)),
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("download_visit_${record.id}")
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Public,
                                contentDescription = null,
                                tint = primaryColor,
                                modifier = Modifier.size(14.dp)
                            )
                            Text(
                                text = stringResource(R.string.downloads_action_visit),
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontWeight = FontWeight.SemiBold,
                                    letterSpacing = 0.2.sp
                                ),
                                color = primaryColor,
                                maxLines = 1
                            )
                        }
                    }
                }
                Spacer(modifier = Modifier.weight(1f))
                if (isCompleted) {
                    TextButton(
                        onClick = onOpen,
                        modifier = Modifier.testTag("download_open_${record.id}")
                    ) {
                        Icon(
                            imageVector = if (isPlayable) Icons.Rounded.PlayArrow else Icons.AutoMirrored.Rounded.OpenInNew,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = stringResource(
                                if (isPlayable) R.string.downloads_action_play else R.string.downloads_action_open
                            )
                        )
                    }
                    if (record.backend != DownloadBackend.MEDIA3) {
                        IconButton(onClick = onShare) {
                            Icon(
                                imageVector = Icons.Rounded.Share,
                                contentDescription = stringResource(R.string.downloads_action_share),
                                modifier = Modifier.size(19.dp)
                            )
                        }
                    }
                }
                if (isActive) {
                    IconButton(
                        onClick = onPause,
                        modifier = Modifier.testTag("download_pause_${record.id}")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Pause,
                            contentDescription = stringResource(R.string.downloads_action_pause),
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
                if (isPaused) {
                    IconButton(
                        onClick = onResume,
                        modifier = Modifier.testTag("download_resume_${record.id}")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.PlayArrow,
                            contentDescription = stringResource(R.string.downloads_action_resume),
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
                if (isFailed) {
                    TextButton(onClick = onRetry) {
                        Icon(
                            imageVector = Icons.Rounded.Refresh,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(stringResource(R.string.downloads_action_retry))
                    }
                }
                IconButton(
                    onClick = onDelete,
                    modifier = Modifier.testTag("download_delete_${record.id}")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Delete,
                        contentDescription = stringResource(R.string.downloads_action_delete),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(19.dp)
                    )
                }
            }
        }
    }
}

fun formatBytes(bytes: Long): String {
    if (bytes < 1024L) return "$bytes B"
    val kb = bytes / 1024.0
    if (kb < 1024.0) return String.format(Locale.US, "%.1f KB", kb)
    val mb = kb / 1024.0
    if (mb < 1024.0) return String.format(Locale.US, "%.1f MB", mb)
    val gb = mb / 1024.0
    return String.format(Locale.US, "%.2f GB", gb)
}
