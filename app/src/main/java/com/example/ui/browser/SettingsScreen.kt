package com.example.ui.browser

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Contrast
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.PauseCircle
import androidx.compose.material.icons.rounded.PlayCircle
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Restore
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.UploadFile
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.AdBlockProvider
import com.example.data.AdBlockSettings
import com.example.data.CustomHtmlInfo
import com.example.data.XopenerRepository

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    darkMode: Boolean,
    webDarkMode: Boolean,
    alwaysHttps: Boolean,
    bypassCopyRestrictions: Boolean,
    rememberSession: Boolean,
    pauseHistory: Boolean,
    autoUpdateProviders: Boolean,
    hideAllMode: Boolean = false,
    hideVideoDetector: Boolean = false,
    hideVideoPlayer: Boolean = false,
    askBeforeDownload: Boolean = true,
    defaultDownloadFolderName: String = "İndirilenler",
    hasCustomDownloadFolder: Boolean = false,
    adBlockSettings: AdBlockSettings,
    builtInDomainCount: Int,
    providers: List<AdBlockProvider>,
    providerLoading: Boolean,
    htmlInfo: CustomHtmlInfo,
    txtFileName: String,
    onClose: () -> Unit,
    onToggleDarkMode: () -> Unit,
    onToggleWebDarkMode: (Boolean) -> Unit,
    onToggleAlwaysHttps: (Boolean) -> Unit,
    onToggleBypassCopy: (Boolean) -> Unit,
    onToggleRememberSession: (Boolean) -> Unit,
    onTogglePauseHistory: (Boolean) -> Unit,
    onToggleAutoUpdateProviders: (Boolean) -> Unit,
    onToggleHideVideoDetector: (Boolean) -> Unit = {},
    onToggleHideVideoPlayer: (Boolean) -> Unit = {},
    onToggleAskBeforeDownload: (Boolean) -> Unit = {},
    onPickDefaultDownloadFolder: () -> Unit = {},
    onResetDefaultDownloadFolder: () -> Unit = {},
    onToggleAdBlock: (Boolean) -> Unit,
    onToggleCosmetic: (Boolean) -> Unit,
    onTogglePopup: (Boolean) -> Unit,
    onAddProvider: (url: String, name: String) -> Unit,
    onToggleProvider: (id: String, enabled: Boolean) -> Unit,
    onRefreshProvider: (AdBlockProvider) -> Unit,
    onRefreshAllProviders: () -> Unit,
    onRemoveProvider: (id: String) -> Unit,
    onOpenHtmlSettings: () -> Unit,
    onOpenTxtSettings: () -> Unit,
    onClearHistoryAndCache: () -> Unit,
    onOpenHiddenPrivacy: () -> Unit = {},
    onExportSettingsBackup: () -> Unit = {},
    onImportSettingsBackup: () -> Unit = {}
) {
    BackHandler { onClose() }

    var newProviderUrl by remember { mutableStateOf("") }
    var newProviderName by remember { mutableStateOf("") }
    var versionTapCount by remember { mutableIntStateOf(0) }
    var lastVersionTapMs by remember { mutableLongStateOf(0L) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .statusBarsPadding()
            .navigationBarsPadding()
    ) {
        TopAppBar(
            title = { Text(stringResource(R.string.settings_title)) },
            navigationIcon = {
                IconButton(
                    onClick = onClose,
                    modifier = Modifier.testTag("settings_back_button")
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                        contentDescription = stringResource(R.string.cd_back)
                    )
                }
            },
            colors = TopAppBarDefaults.topAppBarColors(
                containerColor = MaterialTheme.colorScheme.background,
                titleContentColor = MaterialTheme.colorScheme.onBackground,
                navigationIconContentColor = MaterialTheme.colorScheme.onBackground
            )
        )

        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // GENERAL & APPEARANCE
            SectionHeader(stringResource(R.string.settings_section_general))
            SettingsCard {
                SettingsToggleRow(
                    icon = Icons.Rounded.DarkMode,
                    title = stringResource(R.string.menu_dark_mode),
                    checked = darkMode,
                    testTag = "settings_dark_mode_switch",
                    onCheckedChange = { onToggleDarkMode() }
                )
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                SettingsToggleRow(
                    icon = Icons.Rounded.Contrast,
                    title = stringResource(R.string.settings_web_dark_mode),
                    subtitle = stringResource(R.string.settings_web_dark_mode_desc),
                    checked = webDarkMode,
                    testTag = "settings_web_dark_mode_switch",
                    onCheckedChange = onToggleWebDarkMode
                )
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                SettingsToggleRow(
                    icon = Icons.Rounded.Lock,
                    title = stringResource(R.string.settings_always_https),
                    subtitle = stringResource(R.string.settings_always_https_desc),
                    checked = alwaysHttps,
                    testTag = "settings_always_https_switch",
                    onCheckedChange = onToggleAlwaysHttps
                )
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                SettingsToggleRow(
                    icon = Icons.Rounded.ContentCopy,
                    title = stringResource(R.string.settings_bypass_copy),
                    subtitle = stringResource(R.string.settings_bypass_copy_desc),
                    checked = bypassCopyRestrictions,
                    testTag = "settings_bypass_copy_switch",
                    onCheckedChange = onToggleBypassCopy
                )
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                SettingsToggleRow(
                    icon = Icons.Rounded.Restore,
                    title = stringResource(R.string.settings_remember_session),
                    subtitle = stringResource(R.string.settings_remember_session_desc),
                    checked = rememberSession,
                    testTag = "settings_remember_session_switch",
                    onCheckedChange = onToggleRememberSession
                )
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                SettingsToggleRow(
                    icon = Icons.Rounded.PauseCircle,
                    title = stringResource(R.string.settings_pause_history),
                    subtitle = stringResource(R.string.settings_pause_history_desc),
                    checked = hideAllMode || pauseHistory,
                    enabled = !hideAllMode,
                    testTag = "settings_pause_history_switch",
                    onCheckedChange = onTogglePauseHistory
                )
            }

            // DOWNLOADS
            SectionHeader(stringResource(R.string.settings_section_downloads))
            SettingsCard {
                SettingsToggleRow(
                    icon = Icons.Rounded.Download,
                    title = stringResource(R.string.settings_ask_before_download),
                    subtitle = stringResource(R.string.settings_ask_before_download_desc),
                    checked = askBeforeDownload,
                    testTag = "settings_ask_before_download_switch",
                    onCheckedChange = onToggleAskBeforeDownload
                )
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                SettingsActionRow(
                    icon = Icons.Rounded.FolderOpen,
                    title = stringResource(R.string.settings_default_download_folder),
                    subtitle = if (hasCustomDownloadFolder) {
                        defaultDownloadFolderName
                    } else {
                        stringResource(R.string.download_folder_default)
                    },
                    testTag = "settings_default_download_folder_row",
                    onClick = onPickDefaultDownloadFolder
                )
                if (hasCustomDownloadFolder) {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    SettingsActionRow(
                        icon = Icons.Rounded.Restore,
                        title = stringResource(R.string.settings_default_download_folder_reset),
                        subtitle = stringResource(R.string.download_folder_default),
                        testTag = "settings_reset_download_folder_row",
                        onClick = onResetDefaultDownloadFolder
                    )
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                SettingsToggleRow(
                    icon = Icons.Rounded.VisibilityOff,
                    title = stringResource(R.string.settings_hide_video_detector),
                    subtitle = stringResource(R.string.settings_hide_video_detector_desc),
                    checked = hideVideoDetector,
                    testTag = "settings_hide_video_detector_switch",
                    onCheckedChange = onToggleHideVideoDetector
                )
            }

            // AD & POP-UP BLOCKING
            SectionHeader(stringResource(R.string.settings_section_adblock))
            SettingsCard {
                SettingsToggleRow(
                    icon = Icons.Rounded.Shield,
                    title = stringResource(R.string.ad_block_global_toggle),
                    checked = adBlockSettings.enabled,
                    testTag = "settings_adblock_switch",
                    onCheckedChange = onToggleAdBlock
                )
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                SettingsToggleRow(
                    title = stringResource(R.string.ad_block_cosmetic_toggle),
                    checked = adBlockSettings.cosmeticEnabled,
                    enabled = adBlockSettings.enabled,
                    testTag = "settings_cosmetic_switch",
                    onCheckedChange = onToggleCosmetic
                )
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                SettingsToggleRow(
                    title = stringResource(R.string.ad_block_popup_toggle),
                    subtitle = stringResource(R.string.settings_popup_desc),
                    checked = adBlockSettings.popupBlockEnabled,
                    enabled = adBlockSettings.enabled,
                    testTag = "settings_popup_switch",
                    onCheckedChange = onTogglePopup
                )
            }

            // AD BLOCKER PROVIDERS (FILTER LISTS)
            SectionHeader(stringResource(R.string.settings_section_providers))
            SettingsCard {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Shield,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.secondary,
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(modifier = Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = stringResource(R.string.settings_provider_builtin),
                            style = MaterialTheme.typography.titleSmall
                        )
                        Text(
                            text = stringResource(R.string.settings_provider_domains_format, builtInDomainCount),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                providers.forEach { provider ->
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 14.dp, end = 6.dp, top = 8.dp, bottom = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = provider.name,
                                style = MaterialTheme.typography.titleSmall,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = stringResource(R.string.settings_provider_domains_format, provider.domainCount) +
                                    " · " + provider.url,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        IconButton(
                            onClick = { onRefreshProvider(provider) },
                            enabled = !providerLoading,
                            modifier = Modifier.testTag("provider_refresh_${provider.id}")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Refresh,
                                contentDescription = stringResource(R.string.settings_provider_refresh),
                                modifier = Modifier.size(18.dp)
                            )
                        }
                        IconButton(
                            onClick = { onRemoveProvider(provider.id) },
                            modifier = Modifier.testTag("provider_delete_${provider.id}")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Delete,
                                contentDescription = stringResource(R.string.cd_delete_history_item),
                                tint = MaterialTheme.colorScheme.error,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                        Switch(
                            checked = provider.enabled,
                            onCheckedChange = { onToggleProvider(provider.id, it) }
                        )
                    }
                }

                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                SettingsToggleRow(
                    title = stringResource(R.string.settings_auto_update_providers),
                    subtitle = stringResource(R.string.settings_auto_update_providers_desc),
                    checked = autoUpdateProviders,
                    testTag = "settings_auto_update_providers_switch",
                    onCheckedChange = onToggleAutoUpdateProviders
                )

                if (providers.isNotEmpty()) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp)
                            .padding(bottom = 12.dp)
                    ) {
                        OutlinedButton(
                            onClick = onRefreshAllProviders,
                            enabled = !providerLoading,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .testTag("providers_refresh_all_button")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Refresh,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(stringResource(R.string.settings_providers_refresh_all))
                        }
                    }
                }

                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = stringResource(R.string.settings_presets_title),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary
                    )
                    XopenerRepository.PRESET_FILTER_LISTS.forEach { preset ->
                        val isAdded = providers.any {
                            it.url.trim().equals(preset.url.trim(), ignoreCase = true)
                        }
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = if (isAdded) {
                                MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.45f)
                            } else {
                                MaterialTheme.colorScheme.surfaceContainerLowest
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .clickable(enabled = !isAdded && !providerLoading) {
                                    onAddProvider(preset.url, preset.name)
                                }
                                .testTag("preset_filter_${preset.name.lowercase().replace(" ", "_")}")
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = preset.name,
                                        style = MaterialTheme.typography.titleSmall
                                    )
                                    Text(
                                        text = preset.description,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                Spacer(modifier = Modifier.width(8.dp))
                                if (isAdded) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.CheckCircle,
                                            contentDescription = stringResource(R.string.settings_presets_added),
                                            tint = MaterialTheme.colorScheme.secondary,
                                            modifier = Modifier.size(18.dp)
                                        )
                                        Text(
                                            text = stringResource(R.string.settings_presets_added),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.secondary
                                        )
                                    }
                                } else {
                                    Icon(
                                        imageVector = Icons.Rounded.Add,
                                        contentDescription = stringResource(R.string.settings_provider_add),
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                            }
                        }
                    }
                }

                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedTextField(
                        value = newProviderName,
                        onValueChange = { newProviderName = it },
                        label = { Text(stringResource(R.string.settings_provider_name_hint)) },
                        singleLine = true,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("provider_name_input")
                    )
                    OutlinedTextField(
                        value = newProviderUrl,
                        onValueChange = { newProviderUrl = it },
                        label = { Text(stringResource(R.string.settings_provider_url_hint)) },
                        singleLine = true,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("provider_url_input")
                    )
                    Button(
                        onClick = {
                            val url = newProviderUrl.trim()
                            if (url.isNotEmpty()) {
                                onAddProvider(url, newProviderName.trim())
                                newProviderUrl = ""
                                newProviderName = ""
                            }
                        },
                        enabled = !providerLoading && newProviderUrl.isNotBlank(),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("provider_add_button")
                    ) {
                        if (providerLoading) {
                            CircularProgressIndicator(
                                strokeWidth = 2.dp,
                                color = MaterialTheme.colorScheme.onPrimary,
                                modifier = Modifier.size(18.dp)
                            )
                        } else {
                            Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                        }
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(stringResource(R.string.settings_provider_add))
                    }
                }
            }

            // XOPENER HOME (HTML & TXT) — hidden while Hide All master mode is active
            if (!hideAllMode) {
                SectionHeader(stringResource(R.string.settings_section_xopener))
                SettingsCard {
                    SettingsActionRow(
                        icon = Icons.Rounded.Code,
                        title = stringResource(R.string.settings_xopener_html_row),
                        subtitle = htmlInfo.fileName,
                        testTag = "settings_html_row",
                        onClick = onOpenHtmlSettings
                    )
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    SettingsActionRow(
                        icon = Icons.Rounded.Description,
                        title = stringResource(R.string.settings_xopener_txt_row),
                        subtitle = txtFileName.ifBlank { stringResource(R.string.sync_status_no_file) },
                        testTag = "settings_txt_row",
                        onClick = onOpenTxtSettings
                    )
                }
            }

            // PRIVACY
            SectionHeader(stringResource(R.string.settings_section_privacy))
            SettingsCard {
                SettingsActionRow(
                    icon = Icons.Rounded.DeleteSweep,
                    title = stringResource(R.string.menu_clear_cache_and_history),
                    tint = MaterialTheme.colorScheme.error,
                    testTag = "settings_clear_history_row",
                    onClick = onClearHistoryAndCache
                )
            }

            // BACKUP & RESTORE
            SectionHeader(stringResource(R.string.settings_section_backup))
            SettingsCard {
                SettingsActionRow(
                    icon = Icons.Rounded.Save,
                    title = stringResource(R.string.settings_backup_export),
                    subtitle = stringResource(R.string.settings_backup_export_desc),
                    testTag = "settings_backup_export_row",
                    onClick = onExportSettingsBackup
                )
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                SettingsActionRow(
                    icon = Icons.Rounded.UploadFile,
                    title = stringResource(R.string.settings_backup_import),
                    subtitle = stringResource(R.string.settings_backup_import_desc),
                    testTag = "settings_backup_import_row",
                    onClick = onImportSettingsBackup
                )
            }

            // ABOUT (5-tap Version Info unlocks Hidden Privacy Options)
            SectionHeader(stringResource(R.string.settings_section_about))
            SettingsCard {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .clickable {
                            val now = System.currentTimeMillis()
                            if (now - lastVersionTapMs > 2_000L) {
                                versionTapCount = 1
                            } else {
                                versionTapCount++
                            }
                            lastVersionTapMs = now
                            if (versionTapCount >= 5) {
                                versionTapCount = 0
                                onOpenHiddenPrivacy()
                            }
                        }
                        .padding(horizontal = 14.dp, vertical = 14.dp)
                        .testTag("settings_version_info_row"),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Info,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(modifier = Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = stringResource(R.string.settings_version_title),
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = stringResource(R.string.settings_version_fake_value),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(16.dp))
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HiddenPrivacyScreen(
    hideAllMode: Boolean,
    onClose: () -> Unit,
    onToggleHideAllMode: (Boolean) -> Unit
) {
    BackHandler { onClose() }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .statusBarsPadding()
            .navigationBarsPadding()
    ) {
        TopAppBar(
            title = { Text(stringResource(R.string.hidden_privacy_title)) },
            navigationIcon = {
                IconButton(
                    onClick = onClose,
                    modifier = Modifier.testTag("hidden_privacy_back_button")
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                        contentDescription = stringResource(R.string.cd_back)
                    )
                }
            },
            colors = TopAppBarDefaults.topAppBarColors(
                containerColor = MaterialTheme.colorScheme.background,
                titleContentColor = MaterialTheme.colorScheme.onBackground,
                navigationIconContentColor = MaterialTheme.colorScheme.onBackground
            )
        )

        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            SettingsCard {
                SettingsToggleRow(
                    icon = Icons.Rounded.VisibilityOff,
                    title = stringResource(R.string.hidden_privacy_hide_all),
                    subtitle = stringResource(R.string.hidden_privacy_hide_all_desc),
                    checked = hideAllMode,
                    testTag = "hidden_privacy_hide_all_switch",
                    onCheckedChange = onToggleHideAllMode
                )
            }
        }
    }
}

@Composable
private fun SectionHeader(title: String) {
    Text(
        text = title,
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(start = 6.dp, top = 4.dp)
    )
}

@Composable
private fun SettingsCard(content: @Composable () -> Unit) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            content()
        }
    }
}

@Composable
private fun SettingsToggleRow(
    title: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    testTag: String,
    subtitle: String? = null,
    icon: ImageVector? = null,
    enabled: Boolean = true
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .alpha(if (enabled) 1f else 0.45f)
            .clickable(enabled = enabled) { onCheckedChange(!checked) }
            .padding(horizontal = 14.dp, vertical = 12.dp)
            .testTag(testTag),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (icon != null) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(20.dp)
            )
            Spacer(modifier = Modifier.width(12.dp))
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurface
            )
            if (!subtitle.isNullOrBlank()) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        Spacer(modifier = Modifier.width(10.dp))
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            enabled = enabled
        )
    }
}

@Composable
private fun SettingsActionRow(
    icon: ImageVector,
    title: String,
    testTag: String,
    subtitle: String? = null,
    tint: androidx.compose.ui.graphics.Color? = null,
    onClick: () -> Unit
) {
    val effectiveTint = tint ?: MaterialTheme.colorScheme.primary
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .clickable { onClick() }
            .padding(horizontal = 14.dp, vertical = 14.dp)
            .testTag(testTag),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = effectiveTint,
            modifier = Modifier.size(20.dp)
        )
        Spacer(modifier = Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge,
                color = tint ?: MaterialTheme.colorScheme.onSurface
            )
            if (!subtitle.isNullOrBlank()) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        Icon(
            imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}
