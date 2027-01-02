package com.example

import android.Manifest
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.net.Uri
import android.net.VpnService
import android.os.Build
import android.os.Bundle
import android.webkit.WebView
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.ui.browser.BrowserScreen
import com.example.ui.browser.BrowserViewModel
import com.example.ui.theme.XopenerTheme
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class MainActivity : ComponentActivity() {
    private val viewModel: BrowserViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if ((applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0) {
            WebView.setWebContentsDebuggingEnabled(true)
        }
        enableEdgeToEdge()
        if (savedInstanceState == null) {
            handleIncomingIntent(intent)
        }
        setContent {
            val darkMode by viewModel.darkMode.collectAsStateWithLifecycle()
            val accentColorHex by viewModel.accentColorHex.collectAsStateWithLifecycle()
            var pendingSavePlainText by remember { mutableStateOf<String?>(null) }

            val openTxtLauncher = rememberLauncherForActivityResult(
                ActivityResultContracts.OpenDocument()
            ) { uri ->
                if (uri != null) {
                    runCatching {
                        contentResolver.takePersistableUriPermission(
                            uri,
                            Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                        )
                    }
                    viewModel.onExternalTxtPicked(uri)
                }
            }

            val createTxtLauncher = rememberLauncherForActivityResult(
                ActivityResultContracts.CreateDocument("text/plain")
            ) { uri ->
                if (uri != null) {
                    runCatching {
                        contentResolver.takePersistableUriPermission(
                            uri,
                            Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                        )
                    }
                    viewModel.onExternalTxtCreated(uri)
                }
            }

            val saveCopyLauncher = rememberLauncherForActivityResult(
                ActivityResultContracts.CreateDocument("text/plain")
            ) { uri ->
                if (uri != null) {
                    viewModel.onSaveCopyUriSelected(uri)
                }
                pendingSavePlainText = null
            }

            val openHtmlLauncher = rememberLauncherForActivityResult(
                ActivityResultContracts.OpenDocument()
            ) { uri ->
                if (uri != null) {
                    viewModel.onCustomHtmlPicked(uri)
                }
            }

            val openLocalFileLauncher = rememberLauncherForActivityResult(
                ActivityResultContracts.OpenDocument()
            ) { uri ->
                if (uri != null) {
                    viewModel.openLocalFileUri(uri)
                }
            }

            val importVpnLauncher = rememberLauncherForActivityResult(
                ActivityResultContracts.OpenDocument()
            ) { uri ->
                if (uri != null) {
                    viewModel.importWireGuardConfig(uri)
                }
            }

            val vpnPermissionLauncher = rememberLauncherForActivityResult(
                ActivityResultContracts.StartActivityForResult()
            ) { result ->
                if (result.resultCode == RESULT_OK) {
                    viewModel.connectVpnConfirmed()
                } else {
                    viewModel.onVpnPermissionDenied()
                }
            }

            val notificationPermLauncher = rememberLauncherForActivityResult(
                ActivityResultContracts.RequestPermission()
            ) { }

            val runtimePermsLauncher = rememberLauncherForActivityResult(
                ActivityResultContracts.RequestMultiplePermissions()
            ) { results ->
                viewModel.onRuntimePermissionsResult(results)
            }

            val pickDefaultFolderLauncher = rememberLauncherForActivityResult(
                ActivityResultContracts.OpenDocumentTree()
            ) { uri ->
                if (uri != null) {
                    runCatching {
                        contentResolver.takePersistableUriPermission(
                            uri,
                            Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                        )
                    }
                    viewModel.onDefaultDownloadFolderPicked(uri)
                }
            }

            val pickPerDownloadFolderLauncher = rememberLauncherForActivityResult(
                ActivityResultContracts.OpenDocumentTree()
            ) { uri ->
                if (uri != null) {
                    runCatching {
                        contentResolver.takePersistableUriPermission(
                            uri,
                            Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                        )
                    }
                    viewModel.onPerDownloadFolderPicked(uri)
                }
            }

            val pickVideoDownloadFolderLauncher = rememberLauncherForActivityResult(
                ActivityResultContracts.OpenDocumentTree()
            ) { uri ->
                if (uri != null) {
                    runCatching {
                        contentResolver.takePersistableUriPermission(
                            uri,
                            Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                        )
                    }
                    viewModel.onVideoDownloadFolderPicked(uri)
                }
            }

            val pickVideoPlayerFolderLauncher = rememberLauncherForActivityResult(
                ActivityResultContracts.OpenDocumentTree()
            ) { uri ->
                if (uri != null) {
                    runCatching {
                        contentResolver.takePersistableUriPermission(
                            uri,
                            Intent.FLAG_GRANT_READ_URI_PERMISSION
                        )
                    }
                    viewModel.onVideoPlayerFolderPicked(uri)
                }
            }

            val exportBackupLauncher = rememberLauncherForActivityResult(
                ActivityResultContracts.CreateDocument("application/json")
            ) { uri ->
                if (uri != null) {
                    viewModel.exportSettingsBackup(uri)
                }
            }

            val importBackupLauncher = rememberLauncherForActivityResult(
                ActivityResultContracts.OpenDocument()
            ) { uri ->
                if (uri != null) {
                    viewModel.importSettingsBackup(uri)
                }
            }

            LaunchedEffect(pendingSavePlainText) {
                val p = pendingSavePlainText
                if (p != null) {
                    saveCopyLauncher.launch(p)
                }
            }

            XopenerTheme(
                darkTheme = darkMode,
                accentColorHex = accentColorHex
            ) {
                BrowserScreen(
                    viewModel = viewModel,
                    onOpenTxtPicker = { openTxtLauncher.launch(arrayOf("text/plain", "*/*")) },
                    onOpenHtmlPicker = { openHtmlLauncher.launch(arrayOf("text/html", "*/*")) },
                    onCreateTxtFile = {
                        val ts = SimpleDateFormat("dd.MM.yyyy", Locale.US).format(Date())
                        createTxtLauncher.launch("xopener-links-$ts.txt")
                    },
                    onSaveCopyRequest = { suggestedName ->
                        pendingSavePlainText = suggestedName
                    },
                    onOpenLocalFile = {
                        openLocalFileLauncher.launch(arrayOf("*/*"))
                    },
                    onImportVpnConfig = {
                        importVpnLauncher.launch(arrayOf("*/*"))
                    },
                    onRequestVpnPermission = {
                        val intent = VpnService.prepare(this@MainActivity)
                        if (intent != null) {
                            vpnPermissionLauncher.launch(intent)
                        } else {
                            viewModel.connectVpnConfirmed()
                        }
                    },
                    onRequestNotificationPermission = {
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                            notificationPermLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                        }
                    },
                    onPickDefaultDownloadFolder = { pickDefaultFolderLauncher.launch(null) },
                    onPickPerDownloadFolder = { pickPerDownloadFolderLauncher.launch(null) },
                    onPickVideoDownloadFolder = { pickVideoDownloadFolderLauncher.launch(null) },
                    onPickVideoPlayerFolder = { pickVideoPlayerFolderLauncher.launch(null) },
                    onRequestAndroidPermissions = { perms ->
                        if (perms.isNotEmpty()) {
                            runtimePermsLauncher.launch(perms.toTypedArray())
                        }
                    },
                    onExportSettingsBackup = {
                        val ts = SimpleDateFormat("yyyyMMdd_HHmm", Locale.US).format(Date())
                        exportBackupLauncher.launch("xopener-backup-$ts.json")
                    },
                    onImportSettingsBackup = {
                        importBackupLauncher.launch(arrayOf("application/json", "*/*"))
                    }
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIncomingIntent(intent)
    }

    private fun handleIncomingIntent(incoming: Intent?) {
        if (incoming == null) return
        if (incoming.getBooleanExtra(com.example.vpn.XopenerVpnTileService.EXTRA_OPEN_VPN_SHEET, false)) {
            viewModel.setShowVpnSheet(true)
            return
        }
        if (incoming.getBooleanExtra(com.example.vpn.XopenerVpnTileService.EXTRA_REQUEST_VPN_CONNECT, false)) {
            viewModel.toggleVpn(true)
            return
        }
        when (incoming.action) {
            Intent.ACTION_VIEW -> {
                val uri: Uri = incoming.data ?: return
                val scheme = uri.scheme?.lowercase(Locale.ROOT) ?: return
                when (scheme) {
                    "http", "https" -> {
                        viewModel.openNewTab(uri.toString(), makeActive = true)
                    }
                    "content", "file" -> {
                        if (scheme == "file") {
                            val path = uri.path.orEmpty()
                            val privateDir = applicationInfo.dataDir
                            if (!privateDir.isNullOrBlank() && path.startsWith(privateDir)) return
                        }
                        if ((incoming.flags and Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION) != 0) {
                            runCatching {
                                contentResolver.takePersistableUriPermission(
                                    uri,
                                    Intent.FLAG_GRANT_READ_URI_PERMISSION
                                )
                            }
                        }
                        viewModel.openLocalFileUri(uri = uri, mimeHint = incoming.type)
                    }
                }
            }
            Intent.ACTION_SEND -> {
                val sharedText = incoming.getStringExtra(Intent.EXTRA_TEXT)?.trim()
                if (sharedText.isNullOrEmpty()) return
                val urlMatch = Regex("""https?://[^\s<>"']+""", RegexOption.IGNORE_CASE).find(sharedText)
                val targetUrl = when {
                    urlMatch != null -> urlMatch.value.trimEnd('.', ',', ';', ':', '!', '?', ')', ']', '"', '\'')
                    Regex("""^[a-zA-Z0-9-]+(\.[a-zA-Z0-9-]+)+(/\S*)?$""").matches(sharedText) -> "https://$sharedText"
                    else -> {
                        val encoded = java.net.URLEncoder.encode(sharedText, "UTF-8")
                        "https://www.google.com/search?q=$encoded"
                    }
                }
                viewModel.openNewTab(targetUrl, makeActive = true)
            }
        }
    }
}
