package com.example.data

import android.content.Context
import android.net.Uri
import com.example.vpn.WireGuardVpnManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.nio.charset.StandardCharsets

data class BackupRestoreSummary(
    val vpnProfileCount: Int,
    val providerCount: Int,
    val hasCustomHtml: Boolean
)

/**
 * Exports and restores all Xopener settings (general preferences, ad-blocker settings & filter
 * lists, site permissions, WireGuard VPN profiles, custom Xopener HTML + bridge mapping, and
 * internal bookmarks) as a single versioned JSON document via SAF.
 */
object XopenerBackupManager {
    private const val BACKUP_FORMAT = "xopener_backup"
    private const val BACKUP_VERSION = 1
    private const val MAX_BACKUP_BYTES = 25 * 1024 * 1024 // 25 MB safety cap

    suspend fun exportToUri(
        context: Context,
        uri: Uri,
        repository: XopenerRepository,
        vpnManager: WireGuardVpnManager,
        htmlManager: XopenerHtmlManager
    ): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val payload = JSONObject().apply {
                put("format", BACKUP_FORMAT)
                put("version", BACKUP_VERSION)
                put("exportedAt", System.currentTimeMillis())
                put("settings", repository.exportSettingsJson())
                put("vpn", vpnManager.exportProfilesJson())
                put("xopenerHtml", htmlManager.exportHtmlBackupJson())
            }.toString(2)

            val bytes = payload.toByteArray(StandardCharsets.UTF_8)
            val resolver = context.contentResolver
            val stream = runCatching { resolver.openOutputStream(uri, "wt") }.getOrNull()
                ?: resolver.openOutputStream(uri, "w")
                ?: error("Yedek dosyası açılamadı")
            stream.use { out ->
                out.write(bytes)
                out.flush()
            }
        }
    }

    suspend fun importFromUri(
        context: Context,
        uri: Uri,
        repository: XopenerRepository,
        vpnManager: WireGuardVpnManager,
        htmlManager: XopenerHtmlManager
    ): Result<BackupRestoreSummary> = withContext(Dispatchers.IO) {
        runCatching {
            val raw = context.contentResolver.openInputStream(uri)?.use { input ->
                val buf = ByteArray(8192)
                val out = java.io.ByteArrayOutputStream()
                var total = 0
                while (true) {
                    val read = input.read(buf)
                    if (read <= 0) break
                    total += read
                    if (total > MAX_BACKUP_BYTES) {
                        error("Yedek dosyası çok büyük")
                    }
                    out.write(buf, 0, read)
                }
                out.toString(StandardCharsets.UTF_8.name())
            } ?: error("Yedek dosyası okunamadı")

            val root = JSONObject(raw)
            val format = root.optString("format", "")
            if (format != BACKUP_FORMAT) {
                error("Geçerli bir Xopener yedek dosyası değil")
            }

            root.optJSONObject("settings")?.let { settingsObj ->
                repository.importSettingsJson(settingsObj)
            }
            val vpnCount = root.optJSONObject("vpn")?.let { vpnObj ->
                vpnManager.importProfilesJson(vpnObj)
            } ?: 0
            root.optJSONObject("xopenerHtml")?.let { htmlObj ->
                htmlManager.importHtmlBackupJson(htmlObj)
            }

            BackupRestoreSummary(
                vpnProfileCount = vpnCount,
                providerCount = repository.adBlockProviders.value.size,
                hasCustomHtml = htmlManager.htmlInfo.value.isCustom
            )
        }
    }
}
