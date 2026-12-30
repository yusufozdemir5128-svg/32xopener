package com.example.ui.browser

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.ImageSearch
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.TextFields
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.WebContextMenuState

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WebContextMenuSheet(
    state: WebContextMenuState,
    onDismiss: () -> Unit,
    onOpenLinkNewTab: (String) -> Unit,
    onCopyLinkUrl: (String) -> Unit,
    onCopyLinkText: (String) -> Unit,
    onSearchImageGoogle: (String) -> Unit,
    onOpenImageNewTab: (String) -> Unit,
    onCopyImageUrl: (String) -> Unit,
    onDownloadImage: (String) -> Unit,
    onDownloadVideo: (String) -> Unit,
    onOpenVideoNewTab: (String) -> Unit,
    onCopyVideoUrl: (String) -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
        contentColor = MaterialTheme.colorScheme.onSurface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .padding(bottom = 18.dp)
                .navigationBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            val previewTitle = state.linkText?.takeIf { it.isNotBlank() }
                ?: state.videoUrl
                ?: state.linkUrl
                ?: state.imageUrl
                ?: ""
            val previewUrl = state.videoUrl ?: state.linkUrl ?: state.imageUrl.orEmpty()

            Surface(
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLowest,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 8.dp)
            ) {
                Row(
                    modifier = Modifier.padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(
                        imageVector = when {
                            state.videoUrl != null -> Icons.Rounded.Movie
                            state.imageUrl != null && state.linkUrl == null -> Icons.Rounded.Image
                            else -> Icons.Rounded.Link
                        },
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(20.dp)
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = previewTitle,
                            style = MaterialTheme.typography.titleSmall,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (previewUrl.isNotEmpty() && previewUrl != previewTitle) {
                            Text(
                                text = previewUrl,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }

            if (!state.linkUrl.isNullOrBlank()) {
                ContextActionRow(
                    icon = Icons.AutoMirrored.Rounded.OpenInNew,
                    label = stringResource(R.string.ctx_open_new_tab),
                    testTag = "ctx_open_new_tab",
                    onClick = {
                        onDismiss()
                        onOpenLinkNewTab(state.linkUrl)
                    }
                )
                ContextActionRow(
                    icon = Icons.Rounded.ContentCopy,
                    label = stringResource(R.string.ctx_copy_link),
                    testTag = "ctx_copy_link",
                    onClick = {
                        onDismiss()
                        onCopyLinkUrl(state.linkUrl)
                    }
                )
                ContextActionRow(
                    icon = Icons.Rounded.TextFields,
                    label = stringResource(R.string.ctx_copy_link_text),
                    testTag = "ctx_copy_link_text",
                    onClick = {
                        onDismiss()
                        onCopyLinkText(state.linkText?.takeIf { it.isNotBlank() } ?: state.linkUrl)
                    }
                )
            }

            if (!state.imageUrl.isNullOrBlank()) {
                if (!state.linkUrl.isNullOrBlank()) {
                    HorizontalDivider(
                        color = MaterialTheme.colorScheme.outlineVariant,
                        modifier = Modifier.padding(vertical = 4.dp)
                    )
                }
                ContextActionRow(
                    icon = Icons.Rounded.ImageSearch,
                    label = stringResource(R.string.ctx_search_image_google),
                    testTag = "ctx_search_image_google",
                    onClick = {
                        onDismiss()
                        onSearchImageGoogle(state.imageUrl)
                    }
                )
                ContextActionRow(
                    icon = Icons.Rounded.Image,
                    label = stringResource(R.string.ctx_open_image_new_tab),
                    testTag = "ctx_open_image_new_tab",
                    onClick = {
                        onDismiss()
                        onOpenImageNewTab(state.imageUrl)
                    }
                )
                ContextActionRow(
                    icon = Icons.Rounded.Download,
                    label = stringResource(R.string.ctx_download_image),
                    testTag = "ctx_download_image",
                    onClick = {
                        onDismiss()
                        onDownloadImage(state.imageUrl)
                    }
                )
                ContextActionRow(
                    icon = Icons.Rounded.ContentCopy,
                    label = stringResource(R.string.ctx_copy_image_url),
                    testTag = "ctx_copy_image_url",
                    onClick = {
                        onDismiss()
                        onCopyImageUrl(state.imageUrl)
                    }
                )
            }

            if (!state.videoUrl.isNullOrBlank()) {
                if (!state.linkUrl.isNullOrBlank() || !state.imageUrl.isNullOrBlank()) {
                    HorizontalDivider(
                        color = MaterialTheme.colorScheme.outlineVariant,
                        modifier = Modifier.padding(vertical = 4.dp)
                    )
                }
                ContextActionRow(
                    icon = Icons.Rounded.Download,
                    label = stringResource(R.string.ctx_download_video),
                    testTag = "ctx_download_video",
                    onClick = {
                        onDismiss()
                        onDownloadVideo(state.videoUrl)
                    }
                )
                ContextActionRow(
                    icon = Icons.AutoMirrored.Rounded.OpenInNew,
                    label = stringResource(R.string.ctx_open_video_new_tab),
                    testTag = "ctx_open_video_new_tab",
                    onClick = {
                        onDismiss()
                        onOpenVideoNewTab(state.videoUrl)
                    }
                )
                ContextActionRow(
                    icon = Icons.Rounded.ContentCopy,
                    label = stringResource(R.string.ctx_copy_video_url),
                    testTag = "ctx_copy_video_url",
                    onClick = {
                        onDismiss()
                        onCopyVideoUrl(state.videoUrl)
                    }
                )
            }
        }
    }
}

@Composable
private fun ContextActionRow(
    icon: ImageVector,
    label: String,
    testTag: String,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(50.dp)
            .clip(RoundedCornerShape(12.dp))
            .clickable { onClick() }
            .padding(horizontal = 14.dp)
            .testTag(testTag),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.size(20.dp)
        )
        Spacer(modifier = Modifier.width(14.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurface
        )
    }
}
