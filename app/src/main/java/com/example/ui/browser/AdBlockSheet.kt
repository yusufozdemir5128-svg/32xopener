package com.example.ui.browser

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.example.R
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.material.icons.rounded.VpnKey
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import com.example.data.AdBlockSettings
import com.example.data.AdBlockStats
import com.example.data.SiteVpnMode

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun AdBlockSheet(
    settings: AdBlockSettings,
    stats: AdBlockStats,
    currentHost: String?,
    siteVpnMode: SiteVpnMode = SiteVpnMode.AUTO,
    hideVpn: Boolean = false,
    onSetSiteVpnMode: (SiteVpnMode) -> Unit = {},
    onDismiss: () -> Unit,
    onToggleEnabled: (Boolean) -> Unit,
    onToggleCosmetic: (Boolean) -> Unit,
    onTogglePopup: (Boolean) -> Unit,
    onToggleSiteWhitelist: () -> Unit,
    onToggleAllowedResourceHost: (String) -> Unit = {},
    onResetStats: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val isSiteWhitelisted = currentHost != null && settings.whitelistedHosts.contains(currentHost)
    val shieldActive = settings.enabled && !isSiteWhitelisted

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
        contentColor = MaterialTheme.colorScheme.onSurface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 20.dp)
                .navigationBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // Header
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth()
            ) {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = if (shieldActive) MaterialTheme.colorScheme.secondaryContainer
                    else MaterialTheme.colorScheme.errorContainer,
                    modifier = Modifier.size(44.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Shield,
                        contentDescription = null,
                        tint = if (shieldActive) MaterialTheme.colorScheme.secondary
                        else MaterialTheme.colorScheme.error,
                        modifier = Modifier.padding(10.dp)
                    )
                }
                Spacer(modifier = Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.ad_block_title),
                        style = MaterialTheme.typography.titleLarge
                    )
                    Text(
                        text = if (isSiteWhitelisted) stringResource(R.string.ad_block_site_allowed)
                        else if (settings.enabled) "Aktif · Hızlı Host & CSS Koruması"
                        else "Kapalı",
                        style = MaterialTheme.typography.bodySmall,
                        color = if (shieldActive) MaterialTheme.colorScheme.secondary
                        else MaterialTheme.colorScheme.error
                    )
                }
                Switch(
                    checked = settings.enabled,
                    onCheckedChange = onToggleEnabled,
                    colors = SwitchDefaults.colors(
                        checkedTrackColor = MaterialTheme.colorScheme.secondary,
                        checkedThumbColor = MaterialTheme.colorScheme.onSecondary
                    ),
                    modifier = Modifier.testTag("adblock_master_switch")
                )
            }

            // Stats Row
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                StatCard(
                    label = stringResource(R.string.ad_block_blocked_page),
                    value = stats.pageBlockedCount.toString(),
                    accentColor = MaterialTheme.colorScheme.secondary,
                    modifier = Modifier.weight(1f)
                )
                StatCard(
                    label = stringResource(R.string.ad_block_blocked_total),
                    value = stats.totalBlockedCount.toString(),
                    accentColor = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.weight(1f)
                )
            }

            // Per-site whitelist toggle
            if (currentHost != null) {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLowest,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = currentHost,
                                style = MaterialTheme.typography.titleSmall
                            )
                            Text(
                                text = stringResource(R.string.ad_block_site_whitelist),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = isSiteWhitelisted,
                            onCheckedChange = { onToggleSiteWhitelist() },
                            colors = SwitchDefaults.colors(
                                checkedTrackColor = MaterialTheme.colorScheme.tertiary,
                                checkedThumbColor = MaterialTheme.colorScheme.onTertiary
                            ),
                            modifier = Modifier.testTag("adblock_whitelist_switch")
                        )
                    }
                }

                if (!hideVpn) {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerLowest,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 10.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.VpnKey,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(18.dp)
                                )
                                Text(
                                    text = stringResource(R.string.site_vpn_label),
                                    style = MaterialTheme.typography.titleSmall
                                )
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                SiteVpnOptionPill(
                                    label = stringResource(R.string.site_vpn_auto),
                                    selected = siteVpnMode == SiteVpnMode.AUTO,
                                    activeColor = MaterialTheme.colorScheme.primary,
                                    onClick = { onSetSiteVpnMode(SiteVpnMode.AUTO) },
                                    testTag = "site_vpn_auto_button",
                                    modifier = Modifier.weight(1f)
                                )
                                SiteVpnOptionPill(
                                    label = stringResource(R.string.site_vpn_on),
                                    selected = siteVpnMode == SiteVpnMode.ON,
                                    activeColor = Color(0xFF22C55E),
                                    onClick = { onSetSiteVpnMode(SiteVpnMode.ON) },
                                    testTag = "site_vpn_on_button",
                                    modifier = Modifier.weight(1f)
                                )
                                SiteVpnOptionPill(
                                    label = stringResource(R.string.site_vpn_off),
                                    selected = siteVpnMode == SiteVpnMode.OFF,
                                    activeColor = MaterialTheme.colorScheme.error,
                                    onClick = { onSetSiteVpnMode(SiteVpnMode.OFF) },
                                    testTag = "site_vpn_off_button",
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }
                    }
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

            // Granular Toggles
            ToggleRow(
                icon = Icons.Rounded.VisibilityOff,
                title = stringResource(R.string.ad_block_cosmetic_toggle),
                checked = settings.cosmeticEnabled,
                enabled = settings.enabled,
                onCheckedChange = onToggleCosmetic,
                testTag = "adblock_cosmetic_switch"
            )
            ToggleRow(
                icon = Icons.Rounded.Block,
                title = stringResource(R.string.ad_block_popup_toggle),
                checked = settings.popupBlockEnabled,
                enabled = settings.enabled,
                onCheckedChange = onTogglePopup,
                testTag = "adblock_popup_switch"
            )

            // Recent Blocked Domains
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = stringResource(R.string.ad_block_recent_domains),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    OutlinedButton(
                        onClick = onResetStats,
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier
                            .height(48.dp)
                            .testTag("adblock_reset_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Refresh,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(stringResource(R.string.ad_block_reset_stats))
                    }
                }

                val displayedHosts = (stats.recentBlockedHosts + settings.allowedResourceHosts.sorted())
                    .distinctBy { it.lowercase().removePrefix("www.").trimEnd('.') }
                    .take(24)

                if (displayedHosts.isEmpty()) {
                    Text(
                        text = stringResource(R.string.ad_block_no_blocked),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    val allowDesc = stringResource(R.string.ad_block_allow_host_desc)
                    val reblockDesc = stringResource(R.string.ad_block_reblock_host_desc)
                    val allowedGreen = Color(0xFF22C55E)
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        displayedHosts.forEach { host ->
                            val normHost = host.lowercase().removePrefix("www.").trimEnd('.')
                            val isAllowed = settings.allowedResourceHosts.any { allowed ->
                                normHost == allowed || normHost.endsWith(".$allowed")
                            }
                            val bgColor = if (isAllowed) {
                                allowedGreen.copy(alpha = 0.16f)
                            } else {
                                MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.7f)
                            }
                            val fgColor = if (isAllowed) allowedGreen else MaterialTheme.colorScheme.error
                            val borderColor = if (isAllowed) {
                                allowedGreen.copy(alpha = 0.55f)
                            } else {
                                MaterialTheme.colorScheme.error.copy(alpha = 0.35f)
                            }
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(bgColor)
                                    .border(0.75.dp, borderColor, RoundedCornerShape(8.dp))
                                    .clickable { onToggleAllowedResourceHost(normHost) }
                                    .semantics {
                                        contentDescription = if (isAllowed) "$host - $reblockDesc" else "$host - $allowDesc"
                                    }
                                    .testTag("adblock_recent_host_$normHost")
                                    .padding(horizontal = 8.dp, vertical = 6.dp)
                            ) {
                                Icon(
                                    imageVector = if (isAllowed) Icons.Rounded.CheckCircle else Icons.Rounded.Block,
                                    contentDescription = null,
                                    tint = fgColor,
                                    modifier = Modifier.size(13.dp)
                                )
                                Text(
                                    text = host,
                                    style = MaterialTheme.typography.labelSmall.copy(
                                        fontWeight = if (isAllowed) FontWeight.SemiBold else FontWeight.Medium
                                    ),
                                    color = fgColor,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun StatCard(
    label: String,
    value: String,
    accentColor: androidx.compose.ui.graphics.Color,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLowest,
        modifier = modifier
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Text(
                text = value,
                style = MaterialTheme.typography.headlineSmall,
                color = accentColor
            )
            Text(
                text = label,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun ToggleRow(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    checked: Boolean,
    enabled: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    testTag: String
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = if (enabled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(20.dp)
        )
        Spacer(modifier = Modifier.width(12.dp))
        Text(
            text = title,
            style = MaterialTheme.typography.bodyMedium,
            color = if (enabled) MaterialTheme.colorScheme.onSurface
            else MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f)
        )
        Switch(
            checked = checked,
            enabled = enabled,
            onCheckedChange = onCheckedChange,
            modifier = Modifier.testTag(testTag)
        )
    }
}

@Composable
private fun SiteVpnOptionPill(
    label: String,
    selected: Boolean,
    activeColor: Color,
    onClick: () -> Unit,
    testTag: String,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .height(48.dp)
            .clip(RoundedCornerShape(10.dp))
            .clickable { onClick() }
            .testTag(testTag),
        contentAlignment = Alignment.Center
    ) {
        Surface(
            shape = RoundedCornerShape(10.dp),
            color = if (selected) activeColor.copy(alpha = 0.2f) else MaterialTheme.colorScheme.surfaceContainer,
            border = BorderStroke(
                width = if (selected) 1.2.dp else 0.75.dp,
                color = if (selected) activeColor.copy(alpha = 0.9f) else MaterialTheme.colorScheme.outlineVariant
            ),
            modifier = Modifier
                .fillMaxWidth()
                .height(36.dp)
        ) {
            Box(contentAlignment = Alignment.Center) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelMedium.copy(
                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium
                    ),
                    color = if (selected) activeColor else MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}
