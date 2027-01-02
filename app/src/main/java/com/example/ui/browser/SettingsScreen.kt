package com.example.ui.browser

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.Colorize
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Contrast
import androidx.compose.material.icons.rounded.Cookie
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.PauseCircle
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Restore
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Tab
import androidx.compose.material.icons.rounded.UploadFile
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.data.AdBlockProvider
import com.example.data.AdBlockSettings
import com.example.data.CustomHtmlInfo
import com.example.data.XopenerRepository
import com.example.ui.theme.XopenerAccentPalette
import com.example.ui.theme.colorToHsv
import com.example.ui.theme.hsvToColor
import com.example.ui.theme.parseHexColorOrDefault
import com.example.ui.theme.parseHexColorOrNull
import com.example.ui.theme.toHexRgb

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    darkMode: Boolean,
    webDarkMode: Boolean,
    accentColorHex: String = XopenerAccentPalette.DEFAULT_HEX,
    alwaysHttps: Boolean,
    bypassCopyRestrictions: Boolean,
    rememberSession: Boolean,
    pauseHistory: Boolean,
    autoUpdateProviders: Boolean,
    blockAutoNewTabs: Boolean = true,
    dynamicTabWidth: Boolean = true,
    hideAllMode: Boolean = false,
    hideVideoDetector: Boolean = false,
    askBeforeDownload: Boolean = true,
    defaultDownloadFolderName: String = "İndirilenler",
    hasCustomDownloadFolder: Boolean = false,
    videoDownloadFolderName: String = "",
    hasCustomVideoDownloadFolder: Boolean = false,
    adBlockSettings: AdBlockSettings,
    builtInDomainCount: Int,
    providers: List<AdBlockProvider>,
    providerLoading: Boolean,
    knownSiteHosts: List<String> = emptyList(),
    onClose: () -> Unit,
    onToggleDarkMode: () -> Unit,
    onToggleWebDarkMode: (Boolean) -> Unit,
    onSelectAccentColor: (String) -> Unit = {},
    onToggleAlwaysHttps: (Boolean) -> Unit,
    onToggleBypassCopy: (Boolean) -> Unit,
    onToggleRememberSession: (Boolean) -> Unit,
    onTogglePauseHistory: (Boolean) -> Unit,
    onToggleAutoUpdateProviders: (Boolean) -> Unit,
    onToggleBlockAutoNewTabs: (Boolean) -> Unit = {},
    onToggleDynamicTabWidth: (Boolean) -> Unit = {},
    onToggleHideVideoDetector: (Boolean) -> Unit = {},
    onToggleAskBeforeDownload: (Boolean) -> Unit = {},
    onPickDefaultDownloadFolder: () -> Unit = {},
    onResetDefaultDownloadFolder: () -> Unit = {},
    onPickVideoDownloadFolder: () -> Unit = {},
    onResetVideoDownloadFolder: () -> Unit = {},
    onToggleAdBlock: (Boolean) -> Unit,
    onToggleCosmetic: (Boolean) -> Unit,
    onTogglePopup: (Boolean) -> Unit,
    onAddProvider: (url: String, name: String) -> Unit,
    onToggleProvider: (id: String, enabled: Boolean) -> Unit,
    onRefreshProvider: (AdBlockProvider) -> Unit,
    onRefreshAllProviders: () -> Unit,
    onRemoveProvider: (id: String) -> Unit,
    onSiteDataCleared: (host: String) -> Unit = {},
    onAllSiteDataCleared: () -> Unit = {},
    onOpenHiddenPrivacy: () -> Unit = {},
    onExportSettingsBackup: () -> Unit = {},
    onImportSettingsBackup: () -> Unit = {}
) {
    BackHandler { onClose() }

    var newProviderUrl by remember { mutableStateOf("") }
    var newProviderName by remember { mutableStateOf("") }
    var showSiteDataManager by remember { mutableStateOf(false) }
    var showCustomColorDialog by remember { mutableStateOf(false) }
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
                .padding(horizontal = 14.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            // 1. PRIVACY & SECURITY (highest priority)
            SectionHeader(stringResource(R.string.settings_section_privacy))
            SettingsCard {
                SettingsToggleRow(
                    icon = Icons.Rounded.Lock,
                    title = stringResource(R.string.settings_always_https),
                    checked = alwaysHttps,
                    testTag = "settings_always_https_switch",
                    onCheckedChange = onToggleAlwaysHttps
                )
                ThinDivider()
                SettingsToggleRow(
                    icon = Icons.Rounded.Tab,
                    title = stringResource(R.string.settings_block_auto_tabs),
                    checked = blockAutoNewTabs,
                    testTag = "settings_block_auto_tabs_switch",
                    onCheckedChange = onToggleBlockAutoNewTabs
                )
                ThinDivider()
                SettingsToggleRow(
                    icon = Icons.Rounded.PauseCircle,
                    title = stringResource(R.string.settings_pause_history),
                    checked = hideAllMode || pauseHistory,
                    enabled = !hideAllMode,
                    testTag = "settings_pause_history_switch",
                    onCheckedChange = onTogglePauseHistory
                )
                ThinDivider()
                SettingsActionRow(
                    icon = Icons.Rounded.Cookie,
                    title = stringResource(R.string.settings_manage_site_data),
                    testTag = "settings_manage_site_data_row",
                    onClick = { showSiteDataManager = true }
                )
            }

            // 2. GENERAL & APPEARANCE
            SectionHeader(stringResource(R.string.settings_section_general))
            SettingsCard {
                SettingsToggleRow(
                    icon = Icons.Rounded.DarkMode,
                    title = stringResource(R.string.menu_dark_mode),
                    checked = darkMode,
                    testTag = "settings_dark_mode_switch",
                    onCheckedChange = { onToggleDarkMode() }
                )
                ThinDivider()
                SettingsToggleRow(
                    icon = Icons.Rounded.Contrast,
                    title = stringResource(R.string.settings_web_dark_mode),
                    checked = webDarkMode,
                    testTag = "settings_web_dark_mode_switch",
                    onCheckedChange = onToggleWebDarkMode
                )
                ThinDivider()
                ThemeAccentRow(
                    selectedHex = accentColorHex,
                    onSelectHex = onSelectAccentColor,
                    onOpenCustom = { showCustomColorDialog = true }
                )
                ThinDivider()
                SettingsToggleRow(
                    icon = Icons.Rounded.Tab,
                    title = stringResource(R.string.settings_dynamic_tabs),
                    checked = dynamicTabWidth,
                    testTag = "settings_dynamic_tabs_switch",
                    onCheckedChange = onToggleDynamicTabWidth
                )
                ThinDivider()
                SettingsToggleRow(
                    icon = Icons.Rounded.ContentCopy,
                    title = stringResource(R.string.settings_bypass_copy),
                    checked = bypassCopyRestrictions,
                    testTag = "settings_bypass_copy_switch",
                    onCheckedChange = onToggleBypassCopy
                )
                ThinDivider()
                SettingsToggleRow(
                    icon = Icons.Rounded.Restore,
                    title = stringResource(R.string.settings_remember_session),
                    checked = rememberSession,
                    testTag = "settings_remember_session_switch",
                    onCheckedChange = onToggleRememberSession
                )
            }

            // 3. AD BLOCKER & COMPACT FILTER PROVIDERS
            SectionHeader(stringResource(R.string.settings_section_adblock))
            SettingsCard {
                SettingsToggleRow(
                    icon = Icons.Rounded.Shield,
                    title = stringResource(R.string.ad_block_global_toggle),
                    checked = adBlockSettings.enabled,
                    testTag = "settings_adblock_switch",
                    onCheckedChange = onToggleAdBlock
                )
                ThinDivider()
                SettingsToggleRow(
                    title = stringResource(R.string.ad_block_cosmetic_toggle),
                    checked = adBlockSettings.cosmeticEnabled,
                    enabled = adBlockSettings.enabled,
                    testTag = "settings_cosmetic_switch",
                    onCheckedChange = onToggleCosmetic
                )
                ThinDivider()
                SettingsToggleRow(
                    title = stringResource(R.string.ad_block_popup_toggle),
                    checked = adBlockSettings.popupBlockEnabled,
                    enabled = adBlockSettings.enabled,
                    testTag = "settings_popup_switch",
                    onCheckedChange = onTogglePopup
                )
                ThinDivider()
                SettingsToggleRow(
                    title = stringResource(R.string.settings_auto_update_providers),
                    checked = autoUpdateProviders,
                    testTag = "settings_auto_update_providers_switch",
                    onCheckedChange = onToggleAutoUpdateProviders
                )
            }

            SectionHeader(stringResource(R.string.settings_section_providers))
            SettingsCard {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Shield,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.secondary,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(10.dp))
                    Text(
                        text = stringResource(R.string.settings_provider_builtin),
                        style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                        modifier = Modifier.weight(1f)
                    )
                    Text(
                        text = builtInDomainCount.toString(),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                providers.forEach { provider ->
                    ThinDivider()
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 12.dp, end = 4.dp, top = 2.dp, bottom = 2.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = provider.name,
                                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = stringResource(R.string.settings_provider_domains_format, provider.domainCount),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1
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
                                modifier = Modifier.size(17.dp)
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
                                modifier = Modifier.size(17.dp)
                            )
                        }
                        Switch(
                            checked = provider.enabled,
                            onCheckedChange = { onToggleProvider(provider.id, it) }
                        )
                    }
                }

                if (providers.isNotEmpty()) {
                    ThinDivider()
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 6.dp)
                    ) {
                        OutlinedButton(
                            onClick = onRefreshAllProviders,
                            enabled = !providerLoading,
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .testTag("providers_refresh_all_button")
                        ) {
                            Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = stringResource(R.string.settings_providers_refresh_all),
                                style = MaterialTheme.typography.labelLarge
                            )
                        }
                    }
                }

                ThinDivider()
                // Compact Presets List
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Text(
                        text = stringResource(R.string.settings_presets_title),
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(bottom = 2.dp)
                    )
                    XopenerRepository.PRESET_FILTER_LISTS.forEach { preset ->
                        val isAdded = providers.any {
                            it.url.trim().equals(preset.url.trim(), ignoreCase = true)
                        }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .clickable(enabled = !isAdded && !providerLoading) {
                                    onAddProvider(preset.url, preset.name)
                                }
                                .padding(horizontal = 6.dp)
                                .testTag("preset_filter_${preset.name.lowercase().replace(" ", "_")}"),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = preset.name,
                                style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Medium),
                                color = if (isAdded) MaterialTheme.colorScheme.secondary
                                else MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                            if (isAdded) {
                                Icon(
                                    imageVector = Icons.Rounded.CheckCircle,
                                    contentDescription = stringResource(R.string.settings_presets_added),
                                    tint = MaterialTheme.colorScheme.secondary,
                                    modifier = Modifier.size(16.dp)
                                )
                            } else {
                                Icon(
                                    imageVector = Icons.Rounded.Add,
                                    contentDescription = stringResource(R.string.settings_provider_add),
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    }
                }

                ThinDivider()
                // Compact Provider Add Form (slim fields, 48dp button target)
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    CompactTextInput(
                        value = newProviderName,
                        onValueChange = { newProviderName = it },
                        placeholder = stringResource(R.string.settings_provider_name_hint),
                        testTag = "provider_name_input"
                    )
                    CompactTextInput(
                        value = newProviderUrl,
                        onValueChange = { newProviderUrl = it },
                        placeholder = stringResource(R.string.settings_provider_url_hint),
                        testTag = "provider_url_input"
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
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("provider_add_button")
                    ) {
                        if (providerLoading) {
                            CircularProgressIndicator(
                                strokeWidth = 2.dp,
                                color = MaterialTheme.colorScheme.onPrimary,
                                modifier = Modifier.size(16.dp)
                            )
                        } else {
                            Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                        }
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = stringResource(R.string.settings_provider_add),
                            style = MaterialTheme.typography.labelLarge
                        )
                    }
                }
            }

            // 4. DOWNLOADS
            SectionHeader(stringResource(R.string.settings_section_downloads))
            SettingsCard {
                SettingsToggleRow(
                    icon = Icons.Rounded.Download,
                    title = stringResource(R.string.settings_ask_before_download),
                    checked = askBeforeDownload,
                    testTag = "settings_ask_before_download_switch",
                    onCheckedChange = onToggleAskBeforeDownload
                )
                ThinDivider()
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
                    ThinDivider()
                    SettingsActionRow(
                        icon = Icons.Rounded.Restore,
                        title = stringResource(R.string.settings_default_download_folder_reset),
                        testTag = "settings_reset_download_folder_row",
                        onClick = onResetDefaultDownloadFolder
                    )
                }
                ThinDivider()
                SettingsActionRow(
                    icon = Icons.Rounded.FolderOpen,
                    title = stringResource(R.string.settings_video_download_folder),
                    subtitle = if (hasCustomVideoDownloadFolder && videoDownloadFolderName.isNotBlank()) {
                        videoDownloadFolderName
                    } else {
                        stringResource(R.string.settings_video_download_folder_unset)
                    },
                    testTag = "settings_video_download_folder_row",
                    onClick = onPickVideoDownloadFolder
                )
                if (hasCustomVideoDownloadFolder) {
                    ThinDivider()
                    SettingsActionRow(
                        icon = Icons.Rounded.Restore,
                        title = stringResource(R.string.settings_video_download_folder_reset),
                        testTag = "settings_reset_video_download_folder_row",
                        onClick = onResetVideoDownloadFolder
                    )
                }
                ThinDivider()
                SettingsToggleRow(
                    icon = Icons.Rounded.VisibilityOff,
                    title = stringResource(R.string.settings_hide_video_detector),
                    checked = hideVideoDetector,
                    testTag = "settings_hide_video_detector_switch",
                    onCheckedChange = onToggleHideVideoDetector
                )
            }

            // 5. BACKUP & RESTORE
            SectionHeader(stringResource(R.string.settings_section_backup))
            SettingsCard {
                SettingsActionRow(
                    icon = Icons.Rounded.Save,
                    title = stringResource(R.string.settings_backup_export),
                    testTag = "settings_backup_export_row",
                    onClick = onExportSettingsBackup
                )
                ThinDivider()
                SettingsActionRow(
                    icon = Icons.Rounded.UploadFile,
                    title = stringResource(R.string.settings_backup_import),
                    testTag = "settings_backup_import_row",
                    onClick = onImportSettingsBackup
                )
            }

            // 6. ABOUT (12-tap Version Info unlocks Hidden Privacy Options)
            SectionHeader(stringResource(R.string.settings_section_about))
            SettingsCard {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .clickable {
                            val now = System.currentTimeMillis()
                            if (now - lastVersionTapMs > 2_000L) {
                                versionTapCount = 1
                            } else {
                                versionTapCount++
                            }
                            lastVersionTapMs = now
                            if (versionTapCount >= 12) {
                                versionTapCount = 0
                                onOpenHiddenPrivacy()
                            }
                        }
                        .padding(horizontal = 12.dp, vertical = 12.dp)
                        .testTag("settings_version_info_row"),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Info,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(19.dp)
                    )
                    Spacer(modifier = Modifier.width(10.dp))
                    Text(
                        text = stringResource(R.string.settings_version_title),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.weight(1f)
                    )
                    Text(
                        text = stringResource(R.string.settings_version_fake_value),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            Spacer(modifier = Modifier.height(14.dp))
        }
    }

    if (showSiteDataManager) {
        AllSiteDataManagerSheet(
            knownHosts = knownSiteHosts,
            onDismiss = { showSiteDataManager = false },
            onSiteCleared = onSiteDataCleared,
            onAllCleared = onAllSiteDataCleared
        )
    }

    if (showCustomColorDialog) {
        CustomThemeColorDialog(
            initialHex = accentColorHex,
            onDismiss = { showCustomColorDialog = false },
            onApply = { hex ->
                onSelectAccentColor(hex)
                showCustomColorDialog = false
            }
        )
    }
}

@Composable
private fun ThemeAccentRow(
    selectedHex: String,
    onSelectHex: (String) -> Unit,
    onOpenCustom: () -> Unit
) {
    val normalizedSelected = remember(selectedHex) { selectedHex.trim().uppercase() }
    val isCustomSelected = remember(normalizedSelected) {
        XopenerAccentPalette.presets.none { it.hex.equals(normalizedSelected, ignoreCase = true) }
    }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 12.dp, end = 12.dp, top = 8.dp, bottom = 6.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth()
        ) {
            Icon(
                imageVector = Icons.Rounded.Palette,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(18.dp)
            )
            Spacer(modifier = Modifier.width(10.dp))
            Text(
                text = stringResource(R.string.settings_theme_color),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f)
            )
            Text(
                text = if (isCustomSelected) normalizedSelected
                else XopenerAccentPalette.presets.firstOrNull {
                    it.hex.equals(normalizedSelected, ignoreCase = true)
                }?.label.orEmpty(),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            verticalAlignment = Alignment.CenterVertically
        ) {
            XopenerAccentPalette.presets.forEach { preset ->
                val isSelected = preset.hex.equals(normalizedSelected, ignoreCase = true)
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(48.dp)
                        .clip(CircleShape)
                        .clickable { onSelectHex(preset.hex) }
                        .testTag("theme_preset_${preset.id}")
                ) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .size(30.dp)
                            .clip(CircleShape)
                            .background(preset.color)
                            .border(
                                width = if (isSelected) 2.dp else 1.dp,
                                color = if (isSelected) MaterialTheme.colorScheme.onSurface
                                else MaterialTheme.colorScheme.outlineVariant,
                                shape = CircleShape
                            )
                    ) {
                        if (isSelected) {
                            Icon(
                                imageVector = Icons.Rounded.Check,
                                contentDescription = preset.label,
                                tint = if (preset.color.luminance() > 0.45f) Color(0xFF111114) else Color.White,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    }
                }
            }
            // Custom color button
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(48.dp)
                    .clip(CircleShape)
                    .clickable { onOpenCustom() }
                    .testTag("theme_preset_custom")
            ) {
                val customPreview = parseHexColorOrDefault(normalizedSelected)
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(30.dp)
                        .clip(CircleShape)
                        .background(
                            if (isCustomSelected) SolidColor(customPreview)
                            else Brush.sweepGradient(
                                listOf(
                                    Color(0xFFEF4444),
                                    Color(0xFFF59E0B),
                                    Color(0xFF22C55E),
                                    Color(0xFF3B82F6),
                                    Color(0xFFA855F7),
                                    Color(0xFFEC4899),
                                    Color(0xFFEF4444)
                                )
                            )
                        )
                        .border(
                            width = if (isCustomSelected) 2.dp else 1.dp,
                            color = if (isCustomSelected) MaterialTheme.colorScheme.onSurface
                            else MaterialTheme.colorScheme.outlineVariant,
                            shape = CircleShape
                        )
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Colorize,
                        contentDescription = stringResource(R.string.settings_theme_custom),
                        tint = if (isCustomSelected && customPreview.luminance() > 0.45f) {
                            Color(0xFF111114)
                        } else {
                            Color.White
                        },
                        modifier = Modifier.size(15.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun CustomThemeColorDialog(
    initialHex: String,
    onDismiss: () -> Unit,
    onApply: (String) -> Unit
) {
    val startColor = remember(initialHex) { parseHexColorOrDefault(initialHex) }
    val startHsv = remember(startColor) { colorToHsv(startColor) }
    var hue by remember { mutableFloatStateOf(startHsv[0]) }
    var saturation by remember { mutableFloatStateOf(startHsv[1].coerceAtLeast(0.2f)) }
    var value by remember { mutableFloatStateOf(startHsv[2].coerceAtLeast(0.3f)) }
    val previewColor = remember(hue, saturation, value) { hsvToColor(hue, saturation, value) }
    var hexInput by remember { mutableStateOf(previewColor.toHexRgb()) }

    val hueGradient = remember {
        Brush.horizontalGradient(
            listOf(
                Color(0xFFFF0000),
                Color(0xFFFFFF00),
                Color(0xFF00FF00),
                Color(0xFF00FFFF),
                Color(0xFF0000FF),
                Color(0xFFFF00FF),
                Color(0xFFFF0000)
            )
        )
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
        title = {
            Text(
                text = stringResource(R.string.settings_theme_custom_title),
                style = MaterialTheme.typography.titleMedium
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Box(
                        modifier = Modifier
                            .size(44.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(previewColor)
                            .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(12.dp))
                    )
                    CompactTextInput(
                        value = hexInput,
                        onValueChange = { raw ->
                            val filtered = raw.uppercase().take(7)
                            hexInput = filtered
                            parseHexColorOrNull(filtered)?.let { parsed ->
                                val hsv = colorToHsv(parsed)
                                hue = hsv[0]
                                saturation = hsv[1]
                                value = hsv[2]
                            }
                        },
                        placeholder = stringResource(R.string.settings_theme_hex_hint),
                        testTag = "custom_theme_hex_input"
                    )
                }
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(10.dp)
                        .clip(RoundedCornerShape(5.dp))
                        .background(hueGradient)
                )
                Slider(
                    value = hue,
                    onValueChange = {
                        hue = it
                        hexInput = hsvToColor(it, saturation, value).toHexRgb()
                    },
                    valueRange = 0f..360f,
                    colors = SliderDefaults.colors(
                        thumbColor = previewColor,
                        activeTrackColor = Color.Transparent,
                        inactiveTrackColor = Color.Transparent
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("custom_theme_hue_slider")
                )
                Text(
                    text = "Doygunluk",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Slider(
                    value = saturation,
                    onValueChange = {
                        saturation = it
                        hexInput = hsvToColor(hue, it, value).toHexRgb()
                    },
                    valueRange = 0f..1f,
                    colors = SliderDefaults.colors(
                        thumbColor = previewColor,
                        activeTrackColor = previewColor
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("custom_theme_sat_slider")
                )
                Text(
                    text = "Parlaklık",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Slider(
                    value = value,
                    onValueChange = {
                        value = it
                        hexInput = hsvToColor(hue, saturation, it).toHexRgb()
                    },
                    valueRange = 0.15f..1f,
                    colors = SliderDefaults.colors(
                        thumbColor = previewColor,
                        activeTrackColor = previewColor
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("custom_theme_val_slider")
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { onApply(previewColor.toHexRgb()) },
                modifier = Modifier.testTag("custom_theme_apply_button")
            ) {
                Text(stringResource(R.string.settings_theme_apply))
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.testTag("custom_theme_cancel_button")
            ) {
                Text(stringResource(R.string.cancel_button))
            }
        }
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HiddenPrivacyScreen(
    hideAllMode: Boolean,
    htmlInfo: CustomHtmlInfo,
    txtFileName: String,
    onClose: () -> Unit,
    onToggleHideAllMode: (Boolean) -> Unit,
    onOpenHtmlSettings: () -> Unit,
    onOpenTxtSettings: () -> Unit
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
                .padding(horizontal = 14.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            SettingsCard {
                SettingsToggleRow(
                    icon = Icons.Rounded.VisibilityOff,
                    title = stringResource(R.string.hidden_privacy_hide_all),
                    checked = hideAllMode,
                    testTag = "hidden_privacy_hide_all_switch",
                    onCheckedChange = onToggleHideAllMode
                )
            }

            SectionHeader(stringResource(R.string.settings_section_xopener))
            SettingsCard {
                SettingsActionRow(
                    icon = Icons.Rounded.Code,
                    title = stringResource(R.string.settings_xopener_html_row),
                    subtitle = htmlInfo.fileName,
                    testTag = "settings_html_row",
                    onClick = onOpenHtmlSettings
                )
                ThinDivider()
                SettingsActionRow(
                    icon = Icons.Rounded.Description,
                    title = stringResource(R.string.settings_xopener_txt_row),
                    subtitle = txtFileName.ifBlank { stringResource(R.string.sync_status_no_file) },
                    testTag = "settings_txt_row",
                    onClick = onOpenTxtSettings
                )
            }
        }
    }
}

@Composable
private fun SectionHeader(title: String) {
    Text(
        text = title,
        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(start = 4.dp, top = 2.dp)
    )
}

@Composable
private fun ThinDivider() {
    HorizontalDivider(
        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f),
        thickness = 0.5.dp
    )
}

@Composable
private fun SettingsCard(content: @Composable () -> Unit) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            content()
        }
    }
}

@Composable
private fun CompactTextInput(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    testTag: String
) {
    Surface(
        shape = RoundedCornerShape(9.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLowest,
        border = BorderStroke(0.75.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier
            .fillMaxWidth()
            .height(38.dp)
    ) {
        Box(
            contentAlignment = Alignment.CenterStart,
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 10.dp)
        ) {
            if (value.isEmpty()) {
                Text(
                    text = placeholder,
                    style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.sp),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            BasicTextField(
                value = value,
                onValueChange = onValueChange,
                singleLine = true,
                textStyle = MaterialTheme.typography.bodySmall.copy(
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurface
                ),
                cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag(testTag)
            )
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
            .padding(horizontal = 12.dp, vertical = 6.dp)
            .testTag(testTag),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (icon != null) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(18.dp)
            )
            Spacer(modifier = Modifier.width(10.dp))
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface
            )
            if (!subtitle.isNullOrBlank()) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        Spacer(modifier = Modifier.width(8.dp))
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
            .clip(RoundedCornerShape(10.dp))
            .clickable { onClick() }
            .padding(horizontal = 12.dp, vertical = 11.dp)
            .testTag(testTag),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = effectiveTint,
            modifier = Modifier.size(18.dp)
        )
        Spacer(modifier = Modifier.width(10.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyMedium,
                color = tint ?: MaterialTheme.colorScheme.onSurface
            )
            if (!subtitle.isNullOrBlank()) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        Icon(
            imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(18.dp)
        )
    }
}
