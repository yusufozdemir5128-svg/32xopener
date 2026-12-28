package com.example.ui.browser

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.Restore
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.CustomHtmlInfo
import com.example.data.HtmlBridgeMapping
import com.example.data.XopenerHtmlManager
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HtmlSettingsSheet(
    htmlInfo: CustomHtmlInfo,
    bridgeMapping: HtmlBridgeMapping,
    onDismiss: () -> Unit,
    onPickNewHtml: () -> Unit,
    onResetToDefault: () -> Unit,
    onSaveBridgeMapping: (HtmlBridgeMapping) -> Unit,
    onResetBridgeMapping: () -> Unit,
    onPromptCopied: () -> Unit
) {
    val context = LocalContext.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val formattedDate = remember(htmlInfo.updatedAt) {
        if (htmlInfo.updatedAt <= 0L) null
        else SimpleDateFormat("dd.MM.yyyy HH:mm", Locale.getDefault()).format(Date(htmlInfo.updatedAt))
    }

    var bridgeExpanded by remember { mutableStateOf(false) }
    var draftMapping by remember(bridgeMapping) { mutableStateOf(bridgeMapping) }
    val activePrompt = remember(bridgeMapping) {
        XopenerHtmlManager.buildClaudePrompt(bridgeMapping)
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
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 20.dp)
                .navigationBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.primaryContainer,
                    modifier = Modifier.size(44.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Code,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(10.dp)
                    )
                }
                Spacer(modifier = Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.html_sheet_title),
                        style = MaterialTheme.typography.titleLarge
                    )
                    Text(
                        text = if (htmlInfo.isCustom) stringResource(R.string.html_custom_label)
                        else stringResource(R.string.html_default_label),
                        style = MaterialTheme.typography.bodySmall,
                        color = if (htmlInfo.isCustom) MaterialTheme.colorScheme.secondary
                        else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            // Current HTML status card
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLowest,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = htmlInfo.fileName,
                        style = MaterialTheme.typography.titleSmall
                    )
                    if (formattedDate != null) {
                        Text(
                            text = "Son güncelleme: $formattedDate",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    if (htmlInfo.isCustom || htmlInfo.hasCustomBridgeMapping) {
                        if (htmlInfo.missingHooks.isEmpty()) {
                            StatusRow(
                                icon = Icons.Rounded.CheckCircle,
                                text = stringResource(R.string.html_compat_ok),
                                color = MaterialTheme.colorScheme.secondary
                            )
                        } else {
                            StatusRow(
                                icon = Icons.Rounded.Warning,
                                text = stringResource(
                                    R.string.html_missing_warning,
                                    htmlInfo.missingHooks.joinToString(", ")
                                ),
                                color = MaterialTheme.colorScheme.tertiary
                            )
                        }
                    }
                    if (htmlInfo.bridgeAutoInjected) {
                        StatusRow(
                            icon = Icons.Rounded.AutoAwesome,
                            text = stringResource(R.string.html_bridge_auto),
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                    if (htmlInfo.hasCustomBridgeMapping) {
                        StatusRow(
                            icon = Icons.Rounded.Link,
                            text = stringResource(R.string.html_bridge_custom_badge),
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }
            }

            // Actions: Pick new HTML / Reset to default
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Button(
                    onClick = {
                        onDismiss()
                        onPickNewHtml()
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.primary,
                        contentColor = MaterialTheme.colorScheme.onPrimary
                    ),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .testTag("html_pick_new_button")
                ) {
                    Icon(Icons.Rounded.FolderOpen, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(stringResource(R.string.html_pick_new))
                }
                if (htmlInfo.isCustom) {
                    OutlinedButton(
                        onClick = onResetToDefault,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .height(48.dp)
                            .testTag("html_reset_default_button")
                    ) {
                        Icon(Icons.Rounded.Restore, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(stringResource(R.string.html_reset_default))
                    }
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

            // Configurable HTML <-> Android Bridge Mapping (Collapsible)
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLowest,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(16.dp))
                            .clickable { bridgeExpanded = !bridgeExpanded }
                            .padding(horizontal = 14.dp, vertical = 14.dp)
                            .testTag("html_bridge_expand_row"),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Link,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(20.dp)
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = stringResource(R.string.html_bridge_section_title),
                                style = MaterialTheme.typography.titleSmall
                            )
                            Text(
                                text = if (bridgeMapping.isDefault) {
                                    stringResource(R.string.html_bridge_expand_hint)
                                } else {
                                    stringResource(R.string.html_bridge_custom_badge)
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = if (bridgeMapping.isDefault) MaterialTheme.colorScheme.onSurfaceVariant
                                else MaterialTheme.colorScheme.secondary
                            )
                        }
                        Icon(
                            imageVector = if (bridgeExpanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    AnimatedVisibility(visible = bridgeExpanded) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(start = 14.dp, end = 14.dp, bottom = 14.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Text(
                                text = stringResource(R.string.html_bridge_section_desc),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )

                            Text(
                                text = stringResource(R.string.html_bridge_dom_group),
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.primary
                            )

                            BridgeField(
                                label = "Metin Alanı (TXT içerik) → editArea",
                                value = draftMapping.editAreaId,
                                testTag = "bridge_input_editArea",
                                onValueChange = { draftMapping = draftMapping.copy(editAreaId = it) }
                            )
                            BridgeField(
                                label = "Dosya Seç Butonu → openTxtPicker()",
                                value = draftMapping.fileInputId,
                                testTag = "bridge_input_fileInput",
                                onValueChange = { draftMapping = draftMapping.copy(fileInputId = it) }
                            )
                            BridgeField(
                                label = "Eşitle Butonu → syncNow()",
                                value = draftMapping.syncBtnId,
                                testTag = "bridge_input_syncBtn",
                                onValueChange = { draftMapping = draftMapping.copy(syncBtnId = it) }
                            )
                            BridgeField(
                                label = "Kopya Kaydet Butonu → saveAsNewFile()",
                                value = draftMapping.downloadBtnId,
                                testTag = "bridge_input_downloadBtn",
                                onValueChange = { draftMapping = draftMapping.copy(downloadBtnId = it) }
                            )
                            BridgeField(
                                label = "Çıkış / Yenile Butonu → exitBtn",
                                value = draftMapping.exitBtnId,
                                testTag = "bridge_input_exitBtn",
                                onValueChange = { draftMapping = draftMapping.copy(exitBtnId = it) }
                            )
                            BridgeField(
                                label = "Şifreleme Anahtarı → onEncryptionChanged()",
                                value = draftMapping.swEncId,
                                testTag = "bridge_input_swEnc",
                                onValueChange = { draftMapping = draftMapping.copy(swEncId = it) }
                            )
                            BridgeField(
                                label = "Dosya Yok Diyaloğu Kutusu → syncPick",
                                value = draftMapping.syncPickId,
                                testTag = "bridge_input_syncPick",
                                onValueChange = { draftMapping = draftMapping.copy(syncPickId = it) }
                            )
                            BridgeField(
                                label = "Diyalog Dosya Seç Butonu → openTxtPicker()",
                                value = draftMapping.syncPickBtnId,
                                testTag = "bridge_input_syncPickBtn",
                                onValueChange = { draftMapping = draftMapping.copy(syncPickBtnId = it) }
                            )
                            BridgeField(
                                label = "Diyalog Yeni Dosya Butonu → createTxtFile()",
                                value = draftMapping.nfNewBtnId,
                                testTag = "bridge_input_nfNewBtn",
                                onValueChange = { draftMapping = draftMapping.copy(nfNewBtnId = it) }
                            )
                            BridgeField(
                                label = "Diyalog Metni → nfText",
                                value = draftMapping.nfTextId,
                                testTag = "bridge_input_nfText",
                                onValueChange = { draftMapping = draftMapping.copy(nfTextId = it) }
                            )
                            BridgeField(
                                label = "Diyalog Notu → nfNote",
                                value = draftMapping.nfNoteId,
                                testTag = "bridge_input_nfNote",
                                onValueChange = { draftMapping = draftMapping.copy(nfNoteId = it) }
                            )

                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = stringResource(R.string.html_bridge_fn_group),
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.primary
                            )

                            BridgeField(
                                label = "Değişiklik Kayıt Fonksiyonu → onDataChanged()",
                                value = draftMapping.persistFn,
                                testTag = "bridge_input_persist",
                                onValueChange = { draftMapping = draftMapping.copy(persistFn = it) }
                            )
                            BridgeField(
                                label = "Açılış Fonksiyonu → onXopenerReady()",
                                value = draftMapping.startAppFn,
                                testTag = "bridge_input_startApp",
                                onValueChange = { draftMapping = draftMapping.copy(startAppFn = it) }
                            )
                            BridgeField(
                                label = "TXT Okuma Fonksiyonu → processContent()",
                                value = draftMapping.processContentFn,
                                testTag = "bridge_input_processContent",
                                onValueChange = { draftMapping = draftMapping.copy(processContentFn = it) }
                            )
                            BridgeField(
                                label = "Editör Güncelleme → updateEditArea()",
                                value = draftMapping.updateEditAreaFn,
                                testTag = "bridge_input_updateEditArea",
                                onValueChange = { draftMapping = draftMapping.copy(updateEditAreaFn = it) }
                            )
                            BridgeField(
                                label = "Dosya Adı Yazma → setFileName()",
                                value = draftMapping.setFileNameFn,
                                testTag = "bridge_input_setFileName",
                                onValueChange = { draftMapping = draftMapping.copy(setFileNameFn = it) }
                            )
                            BridgeField(
                                label = "Eşitlendi İşaretleme → markSynced()",
                                value = draftMapping.markSyncedFn,
                                testTag = "bridge_input_markSynced",
                                onValueChange = { draftMapping = draftMapping.copy(markSyncedFn = it) }
                            )
                            BridgeField(
                                label = "Durum Noktası Yenile → refreshSyncDot()",
                                value = draftMapping.refreshSyncDotFn,
                                testTag = "bridge_input_refreshSyncDot",
                                onValueChange = { draftMapping = draftMapping.copy(refreshSyncDotFn = it) }
                            )
                            BridgeField(
                                label = "Güvenlik UI Güncelle → secSyncUI()",
                                value = draftMapping.secSyncUiFn,
                                testTag = "bridge_input_secSyncUI",
                                onValueChange = { draftMapping = draftMapping.copy(secSyncUiFn = it) }
                            )
                            BridgeField(
                                label = "Gizleme Butonu Güncelle → updateHideBtn()",
                                value = draftMapping.updateHideBtnFn,
                                testTag = "bridge_input_updateHideBtn",
                                onValueChange = { draftMapping = draftMapping.copy(updateHideBtnFn = it) }
                            )
                            BridgeField(
                                label = "Ekran Değiştirme → showView()",
                                value = draftMapping.showViewFn,
                                testTag = "bridge_input_showView",
                                onValueChange = { draftMapping = draftMapping.copy(showViewFn = it) }
                            )

                            Spacer(modifier = Modifier.height(4.dp))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Button(
                                    onClick = { onSaveBridgeMapping(draftMapping) },
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(48.dp)
                                        .testTag("html_bridge_save_button")
                                ) {
                                    Icon(Icons.Rounded.Save, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(stringResource(R.string.html_bridge_save))
                                }
                            }
                            if (!bridgeMapping.isDefault || !draftMapping.isDefault) {
                                OutlinedButton(
                                    onClick = {
                                        draftMapping = HtmlBridgeMapping()
                                        onResetBridgeMapping()
                                    },
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(48.dp)
                                        .testTag("html_bridge_reset_button")
                                ) {
                                    Icon(Icons.Rounded.Restore, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(stringResource(R.string.html_bridge_reset))
                                }
                            }
                        }
                    }
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

            // Ready-to-copy Claude compatibility prompt (reflects active bridge mapping)
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLowest,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = stringResource(R.string.html_claude_guide_title),
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Text(
                        text = stringResource(R.string.html_claude_guide_desc),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = "Korunanlar: #${bridgeMapping.editAreaId}, #${bridgeMapping.fileInputId}, #${bridgeMapping.syncBtnId}, #${bridgeMapping.downloadBtnId}, #${bridgeMapping.exitBtnId}, #${bridgeMapping.swEncId}, ${bridgeMapping.processContentFn}(), ${bridgeMapping.updateEditAreaFn}(), ${bridgeMapping.persistFn}(), ${bridgeMapping.startAppFn}(), @katalog, @guvenlik ve LMENC2: formatı.",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.85f),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                            .padding(10.dp)
                    )
                    OutlinedButton(
                        onClick = {
                            val cb = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                            cb.setPrimaryClip(
                                ClipData.newPlainText(
                                    "Claude Xopener HTML Prompt",
                                    activePrompt
                                )
                            )
                            onPromptCopied()
                        },
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("html_copy_claude_prompt_button")
                    ) {
                        Icon(Icons.Rounded.ContentCopy, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(stringResource(R.string.html_copy_claude_prompt))
                    }
                }
            }
        }
    }
}

@Composable
private fun BridgeField(
    label: String,
    value: String,
    testTag: String,
    onValueChange: (String) -> Unit
) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        label = { Text(label, style = MaterialTheme.typography.labelSmall) },
        singleLine = true,
        textStyle = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
        shape = RoundedCornerShape(10.dp),
        modifier = Modifier
            .fillMaxWidth()
            .testTag(testTag)
    )
}

@Composable
private fun StatusRow(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    text: String,
    color: androidx.compose.ui.graphics.Color
) {
    Row(
        verticalAlignment = Alignment.Top,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = color,
            modifier = Modifier
                .padding(top = 1.dp)
                .size(16.dp)
        )
        Text(
            text = text,
            style = MaterialTheme.typography.bodySmall,
            color = color
        )
    }
}
