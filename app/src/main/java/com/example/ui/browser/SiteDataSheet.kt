package com.example.ui.browser

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Cookie
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.LocationOn
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Videocam
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.data.SiteDataEntry
import com.example.data.SiteDataManager
import com.example.data.SitePermissionDecision
import com.example.data.SitePermissionType

/**
 * Address-bar site data sheet: strictly shows ONLY the currently open site's cookies,
 * storage usage, and compact per-site permissions. All other sites are managed from Settings.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SiteDataSheet(
    activeUrl: String?,
    sitePermissions: Map<SitePermissionType, SitePermissionDecision> = emptyMap(),
    androidPermissionsGranted: Map<SitePermissionType, Boolean> = emptyMap(),
    onSetSitePermission: (host: String, type: SitePermissionType, decision: SitePermissionDecision) -> Unit = { _, _, _ -> },
    onRequestOsPermission: (SitePermissionType) -> Unit = {},
    onDismiss: () -> Unit,
    onSiteCleared: (host: String) -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var refreshTick by remember { mutableIntStateOf(0) }
    var isLoading by remember { mutableStateOf(true) }
    var currentSite by remember { mutableStateOf<SiteDataEntry?>(null) }

    LaunchedEffect(activeUrl, refreshTick) {
        if (activeUrl.isNullOrBlank()) {
            currentSite = null
            isLoading = false
        } else {
            isLoading = true
            val hostOnly = SiteDataManager.extractHost(activeUrl)
            SiteDataManager.loadSiteData(activeUrl, listOfNotNull(hostOnly)) { cur, _ ->
                currentSite = cur
                isLoading = false
            }
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
        contentColor = MaterialTheme.colorScheme.onSurface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 18.dp)
                .padding(bottom = 16.dp)
                .navigationBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.Cookie,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(22.dp)
                )
                Text(
                    text = stringResource(R.string.site_data_title),
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold)
                )
            }

            if (isLoading) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 20.dp),
                    horizontalArrangement = Arrangement.Center
                ) {
                    CircularProgressIndicator(modifier = Modifier.size(26.dp), strokeWidth = 2.5.dp)
                }
            } else {
                val site = currentSite
                if (site == null) {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerLowest,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = stringResource(R.string.site_data_empty),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(14.dp)
                        )
                    }
                } else {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerLowest,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Language,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.secondary,
                                    modifier = Modifier.size(18.dp)
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = site.host,
                                        style = MaterialTheme.typography.titleSmall,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    val cookieLabel = if (site.cookieCount > 0) {
                                        stringResource(R.string.site_data_cookies_count, site.cookieCount)
                                    } else {
                                        stringResource(R.string.site_data_cookies_none)
                                    }
                                    val storageLabel = stringResource(
                                        R.string.site_data_storage_label,
                                        SiteDataManager.formatBytes(site.usageBytes)
                                    )
                                    Text(
                                        text = "$cookieLabel · $storageLabel",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                IconButton(
                                    onClick = {
                                        SiteDataManager.clearSiteData(site.host, site.origin) {
                                            onSiteCleared(site.host)
                                            refreshTick++
                                        }
                                    },
                                    modifier = Modifier.testTag("site_data_clear_current_button")
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Delete,
                                        contentDescription = stringResource(R.string.site_data_clear_current),
                                        tint = MaterialTheme.colorScheme.error,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                            }
                            if (site.cookieNames.isNotEmpty()) {
                                Text(
                                    text = site.cookieNames.take(6).joinToString(", ") +
                                        if (site.cookieNames.size > 6) " +${site.cookieNames.size - 6}" else "",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }

                    // Compact Per-site Permissions section
                    Text(
                        text = stringResource(R.string.site_permissions_title),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerLowest,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 10.dp, vertical = 2.dp)
                        ) {
                            SitePermissionType.entries.forEachIndexed { idx, permType ->
                                val decision = sitePermissions[permType] ?: SitePermissionDecision.ASK
                                val osGranted = androidPermissionsGranted[permType] ?: true
                                CompactSitePermissionRow(
                                    type = permType,
                                    decision = decision,
                                    osGranted = osGranted,
                                    onDecisionChange = { next ->
                                        onSetSitePermission(site.host, permType, next)
                                    },
                                    onRequestOsPermission = { onRequestOsPermission(permType) }
                                )
                                if (idx < SitePermissionType.entries.lastIndex) {
                                    HorizontalDivider(
                                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f),
                                        thickness = 0.5.dp
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * Settings-hosted delete-only manager for all stored site cookies and storage data.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AllSiteDataManagerSheet(
    knownHosts: List<String>,
    onDismiss: () -> Unit,
    onSiteCleared: (host: String) -> Unit,
    onAllCleared: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var refreshTick by remember { mutableIntStateOf(0) }
    var isLoading by remember { mutableStateOf(true) }
    var allSites by remember { mutableStateOf<List<SiteDataEntry>>(emptyList()) }

    LaunchedEffect(refreshTick) {
        isLoading = true
        SiteDataManager.loadSiteData(null, knownHosts) { _, all ->
            allSites = all
            isLoading = false
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
        contentColor = MaterialTheme.colorScheme.onSurface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 18.dp)
                .padding(bottom = 16.dp)
                .navigationBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.Cookie,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(22.dp)
                )
                Text(
                    text = stringResource(R.string.site_data_all_sites) +
                        if (!isLoading) " (${allSites.size})" else "",
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold)
                )
            }

            if (isLoading) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 24.dp),
                    horizontalArrangement = Arrangement.Center
                ) {
                    CircularProgressIndicator(modifier = Modifier.size(26.dp), strokeWidth = 2.5.dp)
                }
            } else if (allSites.isEmpty()) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLowest,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = stringResource(R.string.site_data_empty),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(14.dp)
                    )
                }
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 360.dp),
                    verticalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    items(allSites, key = { it.host }) { entry ->
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerLowest,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("site_data_item_${entry.host}")
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(start = 10.dp, end = 2.dp, top = 2.dp, bottom = 2.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Language,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = entry.host,
                                        style = MaterialTheme.typography.bodyMedium,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    val details = buildList {
                                        if (entry.usageBytes > 0L) add(SiteDataManager.formatBytes(entry.usageBytes))
                                        if (entry.cookieCount > 0) {
                                            add(stringResource(R.string.site_data_cookies_count, entry.cookieCount))
                                        }
                                    }.joinToString(" · ")
                                    if (details.isNotEmpty()) {
                                        Text(
                                            text = details,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                                IconButton(
                                    onClick = {
                                        SiteDataManager.clearSiteData(entry.host, entry.origin) {
                                            onSiteCleared(entry.host)
                                            refreshTick++
                                        }
                                    },
                                    modifier = Modifier.testTag("site_data_delete_${entry.host}")
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Delete,
                                        contentDescription = stringResource(R.string.cd_delete_history_item),
                                        tint = MaterialTheme.colorScheme.error,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                        }
                    }
                }

                OutlinedButton(
                    onClick = {
                        SiteDataManager.clearAllSiteData {
                            onAllCleared()
                            refreshTick++
                        }
                    },
                    shape = RoundedCornerShape(10.dp),
                    colors = ButtonDefaults.outlinedButtonColors(
                        contentColor = MaterialTheme.colorScheme.error
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag("site_data_clear_all_button")
                ) {
                    Icon(Icons.Rounded.DeleteSweep, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(stringResource(R.string.site_data_clear_all))
                }
            }
        }
    }
}

@Composable
private fun CompactSitePermissionRow(
    type: SitePermissionType,
    decision: SitePermissionDecision,
    osGranted: Boolean,
    onDecisionChange: (SitePermissionDecision) -> Unit,
    onRequestOsPermission: () -> Unit
) {
    val icon = when (type) {
        SitePermissionType.CAMERA -> Icons.Rounded.Videocam
        SitePermissionType.MICROPHONE -> Icons.Rounded.Mic
        SitePermissionType.LOCATION -> Icons.Rounded.LocationOn
        SitePermissionType.PROTECTED_MEDIA -> Icons.Rounded.Shield
    }
    val label = when (type) {
        SitePermissionType.CAMERA -> stringResource(R.string.site_perm_camera)
        SitePermissionType.MICROPHONE -> stringResource(R.string.site_perm_microphone)
        SitePermissionType.LOCATION -> stringResource(R.string.site_perm_location)
        SitePermissionType.PROTECTED_MEDIA -> stringResource(R.string.site_perm_protected_media)
    }
    val showOsWarning = !osGranted && type.androidPermissions.isNotEmpty()

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 1.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = label,
            tint = when (decision) {
                SitePermissionDecision.ALLOW -> Color(0xFF4ADE80)
                SitePermissionDecision.BLOCK -> MaterialTheme.colorScheme.error
                SitePermissionDecision.ASK -> MaterialTheme.colorScheme.onSurfaceVariant
            },
            modifier = Modifier.size(16.dp)
        )
        Column(modifier = Modifier.weight(1.1f)) {
            Text(
                text = label,
                style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Medium),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (showOsWarning) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(3.dp),
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .clip(RoundedCornerShape(4.dp))
                        .clickable { onRequestOsPermission() }
                        .testTag("site_perm_os_grant_${type.key}")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Warning,
                        contentDescription = null,
                        tint = Color(0xFFFBBF24),
                        modifier = Modifier.size(11.dp)
                    )
                    Text(
                        text = stringResource(R.string.site_perm_grant_android),
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                        color = Color(0xFFFBBF24),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) {
            CompactPermissionChip(
                text = stringResource(R.string.site_perm_allow),
                selected = decision == SitePermissionDecision.ALLOW,
                activeColor = Color(0xFF22C55E),
                onClick = { onDecisionChange(SitePermissionDecision.ALLOW) },
                testTag = "site_perm_${type.key}_allow"
            )
            CompactPermissionChip(
                text = stringResource(R.string.site_perm_ask),
                selected = decision == SitePermissionDecision.ASK,
                activeColor = MaterialTheme.colorScheme.primary,
                onClick = { onDecisionChange(SitePermissionDecision.ASK) },
                testTag = "site_perm_${type.key}_ask"
            )
            CompactPermissionChip(
                text = stringResource(R.string.site_perm_block),
                selected = decision == SitePermissionDecision.BLOCK,
                activeColor = MaterialTheme.colorScheme.error,
                onClick = { onDecisionChange(SitePermissionDecision.BLOCK) },
                testTag = "site_perm_${type.key}_block"
            )
        }
    }
}

@Composable
private fun CompactPermissionChip(
    text: String,
    selected: Boolean,
    activeColor: Color,
    onClick: () -> Unit,
    testTag: String
) {
    Box(
        modifier = Modifier
            .minimumInteractiveComponentSize()
            .height(48.dp)
            .clip(RoundedCornerShape(7.dp))
            .clickable { onClick() }
            .testTag(testTag),
        contentAlignment = Alignment.Center
    ) {
        Surface(
            shape = RoundedCornerShape(7.dp),
            color = if (selected) activeColor.copy(alpha = 0.2f) else MaterialTheme.colorScheme.surfaceContainer,
            border = BorderStroke(
                width = if (selected) 1.dp else 0.7.dp,
                color = if (selected) activeColor.copy(alpha = 0.85f) else MaterialTheme.colorScheme.outlineVariant
            ),
            modifier = Modifier.height(26.dp)
        ) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier.padding(horizontal = 7.dp)
            ) {
                Text(
                    text = text,
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontSize = 10.sp,
                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium
                    ),
                    color = if (selected) activeColor else MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1
                )
            }
        }
    }
}
