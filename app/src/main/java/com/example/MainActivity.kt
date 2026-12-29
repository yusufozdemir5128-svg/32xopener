package com.example

import android.content.Intent
import android.hardware.display.DisplayManager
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

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED)
        requestHighRefreshRate()
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
        )

        handleViewIntent(intent)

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
        handleViewIntent(intent)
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

    private fun handleViewIntent(intent: Intent?) {
        val data = intent?.dataString ?: return
        if (intent.action == Intent.ACTION_VIEW &&
            (data.startsWith("http://") || data.startsWith("https://"))
        ) {
            viewModel.openNewTab(data, makeActive = true)
        }
    }
}
