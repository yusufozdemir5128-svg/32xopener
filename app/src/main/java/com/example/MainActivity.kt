package com.example

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.hardware.display.DisplayManager
import android.net.VpnService
import android.os.Build
import android.os.Bundle
import android.view.Display
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.ui.browser.BrowserScreen
import com.example.ui.browser.BrowserViewModel
import com.example.ui.theme.XopenerTheme
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class MainActivity : ComponentActivity() {
    private val viewModel: BrowserViewModel by viewModels()

    private val openTxtLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            viewModel.onExternalTxtPicked(uri)
        }
    }

    private val openHtmlLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            viewModel.onCustomHtmlPicked(uri)
        }
    }

    private val createTxtLauncher = registerForActivityResult(
        ActivityResultContracts.CreateDocument("text/plain")
    ) { uri ->
        if (uri != null) {
            viewModel.onExternalTxtCreated(uri)
        }
    }

    private val saveCopyLauncher = registerForActivityResult(
        ActivityResultContracts.CreateDocument("text/plain")
    ) { uri ->
        if (uri != null) {
            viewModel.onSaveCopyUriSelected(uri)
        }
    }

    private val openLocalFileLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            viewModel.openLocalFileUri(uri, contentResolver.getType(uri))
        }
    }

    private val importVpnConfigLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            viewModel.importWireGuardConfig(uri)
        }
    }

    private val vpnConsentLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == RESULT_OK) {
            viewModel.connectVpnConfirmed()
        } else {
            viewModel.onVpnPermissionDenied()
        }
    }

    private val notificationPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { _ -> }

    private val pickDefaultDownloadFolderLauncher = registerForActivityResult(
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

    private val pickPerDownloadFolderLauncher = registerForActivityResult(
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

    private val pickVideoPlayerFolderLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocumentTree()
    ) { uri ->
        if (uri != null) {
            runCatching {
                contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                )
            }
            viewModel.onVideoPlayerFolderPicked(uri)
        }
    }

    private val sitePermissionsLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { results ->
        viewModel.onRuntimePermissionsResult(results)
    }

    private val exportSettingsBackupLauncher = registerForActivityResult(
        ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        if (uri != null) {
            viewModel.exportSettingsBackup(uri)
        }
    }

    private val importSettingsBackupLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            viewModel.importSettingsBackup(uri)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED)
        requestHighRefreshRate()
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
        )

        if (savedInstanceState == null) {
            handleIncomingIntent(intent)
        }

        setContent {
            val darkMode by viewModel.darkMode.collectAsStateWithLifecycle()

            LaunchedEffect(darkMode) {
                enableEdgeToEdge(
                    statusBarStyle = if (darkMode) {
                        SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
                    } else {
                        SystemBarStyle.light(
                            android.graphics.Color.TRANSPARENT,
                            android.graphics.Color.TRANSPARENT
                        )
                    },
                    navigationBarStyle = if (darkMode) {
                        SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
                    } else {
                        SystemBarStyle.light(
                            android.graphics.Color.TRANSPARENT,
                            android.graphics.Color.TRANSPARENT
                        )
                    }
                )
            }

            XopenerTheme(darkTheme = darkMode) {
                BrowserScreen(
                    viewModel = viewModel,
                    onOpenTxtPicker = {
                        openTxtLauncher.launch(arrayOf("text/plain", "text/*"))
                    },
                    onOpenHtmlPicker = {
                        openHtmlLauncher.launch(arrayOf("text/html", "application/xhtml+xml", "text/plain"))
                    },
                    onCreateTxtFile = {
                        val stamp = SimpleDateFormat("dd.MM.yyyy_HH.mm.ss", Locale.US).format(Date())
                        createTxtLauncher.launch("links-$stamp.txt")
                    },
                    onSaveCopyRequest = { suggestedName ->
                        saveCopyLauncher.launch(suggestedName)
                    },
                    onOpenLocalFile = {
                        openLocalFileLauncher.launch(
                            arrayOf("video/*", "image/*", "text/html", "application/xhtml+xml")
                        )
                    },
                    onImportVpnConfig = {
                        importVpnConfigLauncher.launch(arrayOf("*/*"))
                    },
                    onRequestVpnPermission = {
                        val prepareIntent = VpnService.prepare(this)
                        if (prepareIntent != null) {
                            vpnConsentLauncher.launch(prepareIntent)
                        } else {
                            viewModel.connectVpnConfirmed()
                        }
                    },
                    onRequestNotificationPermission = {
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                            ContextCompat.checkSelfPermission(
                                this,
                                Manifest.permission.POST_NOTIFICATIONS
                            ) != PackageManager.PERMISSION_GRANTED
                        ) {
                            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                        }
                    },
                    onPickDefaultDownloadFolder = {
                        pickDefaultDownloadFolderLauncher.launch(null)
                    },
                    onPickPerDownloadFolder = {
                        pickPerDownloadFolderLauncher.launch(null)
                    },
                    onPickVideoPlayerFolder = {
                        pickVideoPlayerFolderLauncher.launch(null)
                    },
                    onRequestAndroidPermissions = { perms ->
                        if (perms.isNotEmpty()) {
                            sitePermissionsLauncher.launch(perms.toTypedArray())
                        }
                    },
                    onExportSettingsBackup = {
                        val stamp = SimpleDateFormat("yyyyMMdd-HHmm", Locale.US).format(Date())
                        exportSettingsBackupLauncher.launch("xopener-yedek-$stamp.json")
                    },
                    onImportSettingsBackup = {
                        importSettingsBackupLauncher.launch(arrayOf("application/json", "text/plain", "*/*"))
                    }
                )
            }
        }
    }

    override fun onResume() {
        super.onResume()
        requestHighRefreshRate()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIncomingIntent(intent)
    }

    private fun requestHighRefreshRate() {
        runCatching {
            val displayManager = getSystemService(DisplayManager::class.java) ?: return
            val display = displayManager.getDisplay(Display.DEFAULT_DISPLAY) ?: return
            val currentMode = display.mode
            val bestMode = display.supportedModes
                .filter {
                    it.physicalWidth == currentMode.physicalWidth &&
                        it.physicalHeight == currentMode.physicalHeight
                }
                .maxByOrNull { it.refreshRate }
                ?: display.supportedModes.maxByOrNull { it.refreshRate }

            val params = window.attributes
            var changed = false
            if (bestMode != null && bestMode.refreshRate >= 60f && params.preferredDisplayModeId != bestMode.modeId) {
                params.preferredDisplayModeId = bestMode.modeId
                changed = true
            }
            val targetHz = (bestMode?.refreshRate ?: 60f).coerceAtLeast(60f)
            if (params.preferredRefreshRate != targetHz) {
                params.preferredRefreshRate = targetHz
                changed = true
            }
            if (changed) {
                window.attributes = params
            }
        }
    }

    private fun handleIncomingIntent(intent: Intent?) {
        val action = intent?.action ?: return
        when (action) {
            Intent.ACTION_VIEW -> {
                val uri = intent.data ?: return
                val data = uri.toString().trim()
                if (uri.scheme.equals("content", ignoreCase = true)) {
                    viewModel.openLocalFileUri(uri, intent.type ?: contentResolver.getType(uri))
                } else if (data.startsWith("http://", ignoreCase = true) ||
                    data.startsWith("https://", ignoreCase = true)
                ) {
                    viewModel.openNewTab(viewModel.upgradeToHttpsIfEnabled(data), makeActive = true)
                }
            }
            Intent.ACTION_SEND -> {
                val sharedText = intent.getStringExtra(Intent.EXTRA_TEXT)
                    ?: intent.clipData?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(this)?.toString()
                    ?: return
                val trimmed = sharedText.trim()
                if (trimmed.isEmpty()) return

                val urlMatch = SHARED_URL_REGEX.find(trimmed)?.value
                    ?.trimEnd('.', ',', ';', ':', '!', '?', ')', ']', '>')
                val targetUrl = when {
                    urlMatch != null -> viewModel.upgradeToHttpsIfEnabled(urlMatch)
                    trimmed.startsWith("www.", ignoreCase = true) && !trimmed.contains(' ') -> "https://$trimmed"
                    else -> "https://www.google.com/search?q=" +
                        java.net.URLEncoder.encode(trimmed, java.nio.charset.StandardCharsets.UTF_8.name())
                }
                viewModel.openNewTab(targetUrl, makeActive = true)
            }
        }
    }

    companion object {
        private val SHARED_URL_REGEX = Regex("https?://[^\\s<>\"'()]+", RegexOption.IGNORE_CASE)
    }
}
