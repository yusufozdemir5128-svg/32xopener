package com.example.ui.browser

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.PowerSettingsNew
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import androidx.compose.material.icons.rounded.VpnKey
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.vpn.PendingVpnImport
import com.example.vpn.VpnConnectionState
import com.example.vpn.WireGuardProfileInfo
import com.example.vpn.WireGuardUiState

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun VpnSheet(
    state: WireGuardUiState,
    onDismiss: () -> Unit,
    onToggleVpn: (Boolean) -> Unit,
    onSelectProfile: (String) -> Unit,
    onRenameProfile: (String, String) -> Unit,
    onRemoveProfile: (String) -> Unit,
    onImportConfig: () -> Unit
) {
    val isConnected = state.connectionState == VpnConnectionState.CONNECTED
    val isConnecting = state.connectionState == VpnConnectionState.CONNECTING
    val isError = state.connectionState == VpnConnectionState.ERROR

    val statusColor = when (state.connectionState) {
        VpnConnectionState.CONNECTED -> Color(0xFF4ADE80)
        VpnConnectionState.CONNECTING -> Color(0xFFFBBF24)
        VpnConnectionState.ERROR -> MaterialTheme.colorScheme.error
        VpnConnectionState.DISCONNECTED -> MaterialTheme.colorScheme.onSurfaceVariant
    }

    val activeProfile = state.activeProfile
    val statusLabel = when (state.connectionState) {
        VpnConnectionState.CONNECTED -> activeProfile?.name ?: stringResource(R.string.vpn_status_connected)
        VpnConnectionState.CONNECTING -> stringResource(R.string.vpn_status_connecting)
        VpnConnectionState.ERROR -> state.errorMessage?.takeIf { it.isNotBlank() } ?: stringResource(R.string.vpn_status_error)
        VpnConnectionState.DISCONNECTED -> stringResource(R.string.vpn_status_disconnected)
    }

    var expandedDetailsId by remember { mutableStateOf<String?>(null) }
    var renameTarget by remember { mutableStateOf<WireGuardProfileInfo?>(null) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 22.dp)
                .navigationBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // Modern glowing status header + master switch
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = MaterialTheme.colorScheme.surfaceContainer,
                border = BorderStroke(
                    width = 1.dp,
                    color = if (isConnected) statusColor.copy(alpha = 0.55f)
                    else MaterialTheme.colorScheme.outlineVariant
                ),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(
                            Brush.horizontalGradient(
                                colors = listOf(
                                    statusColor.copy(alpha = if (isConnected) 0.16f else 0.06f),
                                    Color.Transparent
                                )
                            )
                        )
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(48.dp)
                                .clip(CircleShape)
                                .background(statusColor.copy(alpha = 0.18f)),
                            contentAlignment = Alignment.Center
                        ) {
                            if (isConnecting) {
                                CircularProgressIndicator(
                                    color = statusColor,
                                    strokeWidth = 2.5.dp,
                                    modifier = Modifier.size(22.dp)
                                )
                            } else {
                                Icon(
                                    imageVector = Icons.Rounded.PowerSettingsNew,
                                    contentDescription = null,
                                    tint = statusColor,
                                    modifier = Modifier.size(24.dp)
                                )
                            }
                        }

                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = stringResource(R.string.vpn_title),
                                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold)
                            )
                            Text(
                                text = statusLabel,
                                style = MaterialTheme.typography.bodySmall,
                                color = if (isError) MaterialTheme.colorScheme.error else statusColor,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }

                        Switch(
                            checked = isConnected || isConnecting,
                            enabled = activeProfile != null && !isConnecting,
                            onCheckedChange = onToggleVpn,
                            modifier = Modifier.testTag("vpn_toggle_switch")
                        )
                    }

                    if (isConnected) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = statusColor.copy(alpha = 0.12f),
                                modifier = Modifier.weight(1f)
                            ) {
                                Text(
                                    text = "↓ ${formatBytes(state.rxBytes)}",
                                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                                    color = statusColor,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                                )
                            }
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = statusColor.copy(alpha = 0.12f),
                                modifier = Modifier.weight(1f)
                            ) {
                                Text(
                                    text = "↑ ${formatBytes(state.txBytes)}",
                                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                                    color = statusColor,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                                )
                            }
                        }
                    }
                }
            }

            // Profiles list (nickname-only clean cards + 3-dot details/rename/delete menu)
            if (state.profiles.isEmpty()) {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(18.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.VpnKey,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(30.dp)
                        )
                        Text(
                            text = stringResource(R.string.vpn_no_config_title),
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold)
                        )
                        Text(
                            text = stringResource(R.string.vpn_no_config_desc),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            } else {
                Text(
                    text = stringResource(R.string.vpn_profiles_header, state.profiles.size),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary
                )

                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 300.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(state.profiles, key = { it.id }) { profile ->
                        val isSelected = profile.id == activeProfile?.id
                        val isThisConnected = isConnected && profile.id == state.connectedProfileId
                        val detailsVisible = expandedDetailsId == profile.id
                        var menuOpen by remember(profile.id) { mutableStateOf(false) }

                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = if (isSelected) {
                                MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.28f)
                            } else {
                                MaterialTheme.colorScheme.surfaceContainer
                            },
                            border = BorderStroke(
                                width = if (isSelected) 1.4.dp else 1.dp,
                                color = when {
                                    isThisConnected -> Color(0xFF4ADE80).copy(alpha = 0.7f)
                                    isSelected -> MaterialTheme.colorScheme.primary.copy(alpha = 0.65f)
                                    else -> MaterialTheme.colorScheme.outlineVariant
                                }
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(14.dp))
                                .clickable { onSelectProfile(profile.id) }
                                .testTag("vpn_profile_${profile.id}")
                        ) {
                            Column(modifier = Modifier.fillMaxWidth()) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(start = 12.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Icon(
                                        imageVector = if (isSelected) Icons.Rounded.CheckCircle
                                        else Icons.Rounded.RadioButtonUnchecked,
                                        contentDescription = null,
                                        tint = when {
                                            isThisConnected -> Color(0xFF4ADE80)
                                            isSelected -> MaterialTheme.colorScheme.primary
                                            else -> MaterialTheme.colorScheme.onSurfaceVariant
                                        },
                                        modifier = Modifier.size(20.dp)
                                    )

                                    Text(
                                        text = profile.name,
                                        style = MaterialTheme.typography.titleSmall.copy(
                                            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium
                                        ),
                                        color = MaterialTheme.colorScheme.onSurface,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f)
                                    )

                                    if (isThisConnected) {
                                        Box(
                                            modifier = Modifier
                                                .size(8.dp)
                                                .clip(CircleShape)
                                                .background(Color(0xFF4ADE80))
                                        )
                                    }

                                    Box {
                                        IconButton(
                                            onClick = { menuOpen = true },
                                            modifier = Modifier.testTag("vpn_profile_more_${profile.id}")
                                        ) {
                                            Icon(
                                                imageVector = Icons.Rounded.MoreVert,
                                                contentDescription = stringResource(R.string.cd_more_menu),
                                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                                modifier = Modifier.size(20.dp)
                                            )
                                        }
                                        DropdownMenu(
                                            expanded = menuOpen,
                                            onDismissRequest = { menuOpen = false },
                                            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh
                                        ) {
                                            DropdownMenuItem(
                                                text = {
                                                    Text(
                                                        stringResource(
                                                            if (detailsVisible) R.string.vpn_hide_details
                                                            else R.string.vpn_show_details
                                                        )
                                                    )
                                                },
                                                leadingIcon = {
                                                    Icon(Icons.Rounded.Info, contentDescription = null)
                                                },
                                                onClick = {
                                                    menuOpen = false
                                                    expandedDetailsId = if (detailsVisible) null else profile.id
                                                }
                                            )
                                            DropdownMenuItem(
                                                text = { Text(stringResource(R.string.vpn_rename_action)) },
                                                leadingIcon = {
                                                    Icon(Icons.Rounded.Edit, contentDescription = null)
                                                },
                                                onClick = {
                                                    menuOpen = false
                                                    renameTarget = profile
                                                }
                                            )
                                            DropdownMenuItem(
                                                text = {
                                                    Text(
                                                        text = stringResource(R.string.vpn_remove_conf),
                                                        color = MaterialTheme.colorScheme.error
                                                    )
                                                },
                                                leadingIcon = {
                                                    Icon(
                                                        Icons.Rounded.Delete,
                                                        contentDescription = null,
                                                        tint = MaterialTheme.colorScheme.error
                                                    )
                                                },
                                                onClick = {
                                                    menuOpen = false
                                                    if (expandedDetailsId == profile.id) expandedDetailsId = null
                                                    onRemoveProfile(profile.id)
                                                }
                                            )
                                        }
                                    }
                                }

                                AnimatedVisibility(visible = detailsVisible) {
                                    Column(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(start = 14.dp, end = 14.dp, bottom = 12.dp),
                                        verticalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                                        VpnInfoRow(stringResource(R.string.vpn_label_endpoint), profile.endpoint)
                                        VpnInfoRow(stringResource(R.string.vpn_label_address), profile.addresses)
                                        VpnInfoRow(stringResource(R.string.vpn_label_dns), profile.dnsServers)
                                        VpnInfoRow(stringResource(R.string.vpn_label_allowed_ips), profile.allowedIps)
                                        VpnInfoRow(stringResource(R.string.vpn_label_mtu), profile.mtu)
                                        Text(
                                            text = stringResource(R.string.vpn_key_hidden),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            Button(
                onClick = onImportConfig,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("vpn_import_button")
            ) {
                Icon(
                    imageVector = Icons.Rounded.Add,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(stringResource(R.string.vpn_add_profile_button))
            }
        }
    }

    renameTarget?.let { target ->
        VpnNicknameDialog(
            title = stringResource(R.string.vpn_rename_dialog_title),
            initialName = target.name,
            confirmLabel = stringResource(R.string.save_button),
            onDismiss = { renameTarget = null },
            onConfirm = { newName ->
                onRenameProfile(target.id, newName)
                renameTarget = null
            }
        )
    }
}

@Composable
fun VpnImportNicknameDialog(
    pending: PendingVpnImport,
    onDismiss: () -> Unit,
    onSave: (String) -> Unit
) {
    VpnNicknameDialog(
        title = stringResource(R.string.vpn_import_nickname_title),
        initialName = pending.suggestedName,
        confirmLabel = stringResource(R.string.save_button),
        subtitle = pending.parsedInfo.endpoint.takeIf { it != "—" },
        onDismiss = onDismiss,
        onConfirm = onSave
    )
}

@Composable
private fun VpnNicknameDialog(
    title: String,
    initialName: String,
    confirmLabel: String,
    subtitle: String? = null,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit
) {
    var text by remember(initialName) { mutableStateOf(initialName) }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (!subtitle.isNullOrBlank()) {
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it },
                    label = { Text(stringResource(R.string.vpn_nickname_hint)) },
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("vpn_nickname_input")
                )
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.cancel_button))
            }
        },
        confirmButton = {
            Button(
                onClick = { onConfirm(text.trim().ifBlank { initialName }) },
                modifier = Modifier.testTag("vpn_nickname_save_button")
            ) {
                Text(confirmLabel)
            }
        }
    )
}

@Composable
private fun VpnInfoRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Medium),
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(start = 12.dp)
        )
    }
}
