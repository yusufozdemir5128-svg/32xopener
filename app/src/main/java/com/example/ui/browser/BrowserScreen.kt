package com.example.ui.browser

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.pm.ActivityInfo
import android.graphics.Bitmap
import android.net.Uri
import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.widget.FrameLayout
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.BookmarkAdd
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Cookie
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.DesktopWindows
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.LightMode
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material.icons.rounded.VpnKey
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.TextButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.zIndex
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.data.BrowserTab
import com.example.data.SiteDataManager
import com.example.data.SitePermissionType
import com.example.data.SiteVpnMode
import com.example.downloads.DownloadStatus
import com.example.vpn.VpnConnectionState
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

@Composable
fun BrowserScreen(
    viewModel: BrowserViewModel,
    onOpenTxtPicker: () -> Unit,
    onOpenHtmlPicker: () -> Unit,
    onCreateTxtFile: () -> Unit,
    onSaveCopyRequest: (String) -> Unit,
    onOpenLocalFile: () -> Unit = {},
    onImportVpnConfig: () -> Unit = {},
    onRequestVpnPermission: () -> Unit = {},
    onRequestNotificationPermission: () -> Unit = {},
    onPickDefaultDownloadFolder: () -> Unit = {},
    onPickPerDownloadFolder: () -> Unit = {},
    onPickVideoDownloadFolder: () -> Unit = {},
    onPickVideoPlayerFolder: () -> Unit = {},
    onRequestAndroidPermissions: (List<String>) -> Unit = {},
    onExportSettingsBackup: () -> Unit = {},
    onImportSettingsBackup: () -> Unit = {}
) {
    val context = LocalContext.current
    val hostView = LocalView.current
    val activity = remember(context) { context.findActivity() }
    val focusManager = LocalFocusManager.current
    val keyboardController = LocalSoftwareKeyboardController.current
    val snackbarHostState = remember { SnackbarHostState() }
    val omniboxFocusRequester = remember { FocusRequester() }

    val tabs by viewModel.tabs.collectAsStateWithLifecycle()
    val activeTabId by viewModel.activeTabId.collectAsStateWithLifecycle()
    val tabFavicons by viewModel.tabFavicons.collectAsStateWithLifecycle()
    val tabTints by viewModel.tabTints.collectAsStateWithLifecycle()
    val document by viewModel.document.collectAsStateWithLifecycle()
    val syncInfo by viewModel.syncInfo.collectAsStateWithLifecycle()
    val htmlInfo by viewModel.htmlInfo.collectAsStateWithLifecycle()
    val bridgeMapping by viewModel.bridgeMapping.collectAsStateWithLifecycle()
    val history by viewModel.history.collectAsStateWithLifecycle()
    val darkMode by viewModel.darkMode.collectAsStateWithLifecycle()
    val webDarkMode by viewModel.webDarkMode.collectAsStateWithLifecycle()
    val alwaysHttps by viewModel.alwaysHttps.collectAsStateWithLifecycle()
    val bypassCopyRestrictions by viewModel.bypassCopyRestrictions.collectAsStateWithLifecycle()
    val rememberSession by viewModel.rememberSession.collectAsStateWithLifecycle()
    val pauseHistory by viewModel.pauseHistory.collectAsStateWithLifecycle()
    val autoUpdateProviders by viewModel.autoUpdateProviders.collectAsStateWithLifecycle()
    val blockAutoNewTabs by viewModel.blockAutoNewTabs.collectAsStateWithLifecycle()
    val dynamicTabWidth by viewModel.dynamicTabWidth.collectAsStateWithLifecycle()
    val accentColorHex by viewModel.accentColorHex.collectAsStateWithLifecycle()
    val siteVpnModes by viewModel.siteVpnModes.collectAsStateWithLifecycle()
    val canUndoClosedTab by viewModel.canUndoClosedTab.collectAsStateWithLifecycle()
    val adBlockSettings by viewModel.adBlockSettings.collectAsStateWithLifecycle()
    val adBlockProviders by viewModel.adBlockProviders.collectAsStateWithLifecycle()
    val providerLoading by viewModel.providerLoading.collectAsStateWithLifecycle()
    val adBlockStats by viewModel.adBlockStats.collectAsStateWithLifecycle()

    val bookmarkSheet by viewModel.bookmarkSheet.collectAsStateWithLifecycle()
    val contextMenuState by viewModel.contextMenuState.collectAsStateWithLifecycle()
    val showAdBlockSheet by viewModel.showAdBlockSheet.collectAsStateWithLifecycle()
    val showSyncSheet by viewModel.showSyncSheet.collectAsStateWithLifecycle()
    val showHtmlSheet by viewModel.showHtmlSheet.collectAsStateWithLifecycle()
    val showTabsSheet by viewModel.showTabsSheet.collectAsStateWithLifecycle()
    val showHistorySheet by viewModel.showHistorySheet.collectAsStateWithLifecycle()
    val showSiteDataSheet by viewModel.showSiteDataSheet.collectAsStateWithLifecycle()
    val showSettingsScreen by viewModel.showSettingsScreen.collectAsStateWithLifecycle()
    val downloads by viewModel.downloads.collectAsStateWithLifecycle()
    val vpnState by viewModel.vpnState.collectAsStateWithLifecycle()
    val detectedMediaByTab by viewModel.detectedMediaByTab.collectAsStateWithLifecycle()
    val showDownloadsScreen by viewModel.showDownloadsScreen.collectAsStateWithLifecycle()
    val showDetectedMediaSheet by viewModel.showDetectedMediaSheet.collectAsStateWithLifecycle()
    val showVpnSheet by viewModel.showVpnSheet.collectAsStateWithLifecycle()
    val localViewerTarget by viewModel.localViewerTarget.collectAsStateWithLifecycle()
    val hideAllMode by viewModel.hideAllMode.collectAsStateWithLifecycle()
    val showHiddenPrivacyScreen by viewModel.showHiddenPrivacyScreen.collectAsStateWithLifecycle()
    val hideVideoDetector by viewModel.hideVideoDetector.collectAsStateWithLifecycle()
    val hideVideoPlayer by viewModel.hideVideoPlayer.collectAsStateWithLifecycle()
    val askBeforeDownload by viewModel.askBeforeDownload.collectAsStateWithLifecycle()
    val defaultDownloadTreeUri by viewModel.defaultDownloadTreeUri.collectAsStateWithLifecycle()
    val defaultDownloadFolderName by viewModel.defaultDownloadFolderName.collectAsStateWithLifecycle()
    val videoDownloadTreeUri by viewModel.videoDownloadTreeUri.collectAsStateWithLifecycle()
    val videoDownloadFolderName by viewModel.videoDownloadFolderName.collectAsStateWithLifecycle()
    val videoDisplaySettings by viewModel.videoDisplaySettings.collectAsStateWithLifecycle()
    val shortsDisplaySettings by viewModel.shortsDisplaySettings.collectAsStateWithLifecycle()
    val showVideoDisplaySettings by viewModel.showVideoDisplaySettings.collectAsStateWithLifecycle()
    val pendingDownload by viewModel.pendingDownload.collectAsStateWithLifecycle()
    val pendingVpnImport by viewModel.pendingVpnImport.collectAsStateWithLifecycle()
    val videoPlayerActive by viewModel.videoPlayerActive.collectAsStateWithLifecycle()
    val videoPlayerFolderUri by viewModel.videoPlayerFolderUri.collectAsStateWithLifecycle()
    val videoPlayerFolderName by viewModel.videoPlayerFolderName.collectAsStateWithLifecycle()
    val videoPlayerItems by viewModel.videoPlayerItems.collectAsStateWithLifecycle()
    val videoPlayerWatchedKeys by viewModel.videoPlayerWatchedKeys.collectAsStateWithLifecycle()
    val videoPlayerLoading by viewModel.videoPlayerLoading.collectAsStateWithLifecycle()
    val videoShortsVersion by viewModel.videoShortsVersion.collectAsStateWithLifecycle()
    val showShortsPlayer by viewModel.showShortsPlayer.collectAsStateWithLifecycle()
    val allVideoShorts = remember(videoShortsVersion, videoPlayerItems) {
        viewModel.getAllVideoShorts()
    }
    val pendingWebPermissionPrompt by viewModel.pendingWebPermissionPrompt.collectAsStateWithLifecycle()
    val sitePermissionVersion by viewModel.sitePermissionVersion.collectAsStateWithLifecycle()
    val popupWebView by viewModel.popupWebView.collectAsStateWithLifecycle()

    val effectiveHideVideoDetector = hideVideoDetector
    val effectiveHideVideoPlayer = hideAllMode || hideVideoPlayer
    val effectiveDownloads = remember(downloads, hideAllMode) {
        if (hideAllMode) emptyList() else downloads
    }

    val activeTab = remember(tabs, activeTabId) {
        tabs.firstOrNull { it.id == activeTabId } ?: tabs.first()
    }
    val currentDetectedMedia = remember(detectedMediaByTab, activeTab.id) {
        detectedMediaByTab[activeTab.id].orEmpty()
    }
    val activeDownloadsCount = remember(downloads, hideAllMode) {
        if (hideAllMode) 0
        else downloads.count { it.status == DownloadStatus.QUEUED || it.status == DownloadStatus.DOWNLOADING }
    }
    val isVpnConnected = vpnState.connectionState == VpnConnectionState.CONNECTED
    val currentHost = remember(activeTab.url, activeTab.isHome, activeTab.isNewTab) {
        if (activeTab.isHome || activeTab.isNewTab) null
        else runCatching { Uri.parse(activeTab.url).host?.lowercase()?.removePrefix("www.") }.getOrNull()
    }
    val isCurrentBookmarked = remember(activeTab.url, document.links) {
        viewModel.isUrlBookmarked(activeTab.url)
    }
    val isSiteWhitelisted = currentHost != null && adBlockSettings.whitelistedHosts.contains(currentHost)
    val shieldActive = adBlockSettings.enabled && !isSiteWhitelisted

    var omniboxFocused by remember { mutableStateOf(false) }
    var omniboxText by remember { mutableStateOf("") }
    var showOverflowMenu by remember { mutableStateOf(false) }

    // Keep WebView instances alive per tab for instant zero-reload switching
    val webViews = remember { mutableStateMapOf<String, WebView>() }
    // Lightweight saved bundles for sleeping tabs (keeps scroll/history while releasing Chromium RAM)
    val savedWebViewStates = remember { mutableMapOf<String, Bundle>() }
    val tabLastActiveAt = remember { mutableMapOf<String, Long>() }
    var sleepCheckTick by remember { mutableIntStateOf(0) }

    // Fullscreen HTML5 video & JS orientation lock state
    var fullscreenView by remember { mutableStateOf<View?>(null) }
    var fullscreenCallback by remember { mutableStateOf<WebChromeClient.CustomViewCallback?>(null) }
    var fullscreenTabId by remember { mutableStateOf<String?>(null) }
    var fullscreenOrientationHint by remember { mutableStateOf("auto") }
    var jsLockActive by remember { mutableStateOf(false) }
    var jsLockTabId by remember { mutableStateOf<String?>(null) }
    var pseudoFullscreenActive by remember { mutableStateOf(false) }
    var pseudoFullscreenTabId by remember { mutableStateOf<String?>(null) }
    var previousOrientation by remember { mutableIntStateOf(ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED) }
    var wasInFullscreen by remember { mutableStateOf(false) }

    val exitFullscreen: () -> Unit = {
        val cb = fullscreenCallback
        val pfsTabId = pseudoFullscreenTabId
        fullscreenView = null
        fullscreenCallback = null
        fullscreenTabId = null
        fullscreenOrientationHint = "auto"
        jsLockActive = false
        jsLockTabId = null
        pseudoFullscreenActive = false
        pseudoFullscreenTabId = null
        if (pfsTabId != null) {
            webViews[pfsTabId]?.evaluateJavascript(
                "window.__xopExitPseudoFullscreen && window.__xopExitPseudoFullscreen();",
                null
            )
        }
        runCatching { cb?.onCustomViewHidden() }
    }

    val clearOmniboxFocus = {
        focusManager.clearFocus(force = true)
        keyboardController?.hide()
        omniboxFocused = false
    }

    val formatTabAddress: (BrowserTab) -> String = { tab ->
        when {
            tab.isHome -> "xopener.html"
            tab.isNewTab -> ""
            else -> runCatching {
                val uri = Uri.parse(tab.url)
                val host = uri.host?.removePrefix("www.") ?: tab.url
                val path = uri.encodedPath?.takeIf { it.length > 1 } ?: ""
                host + path
            }.getOrNull() ?: tab.url
        }
    }

    // Switching or closing tabs always closes omnibox focus & keyboard, refreshes address, and updates LRU timestamp
    LaunchedEffect(activeTab.id) {
        tabLastActiveAt[activeTab.id] = System.currentTimeMillis()
        if (jsLockTabId != null && jsLockTabId != activeTab.id) {
            jsLockActive = false
            jsLockTabId = null
            fullscreenOrientationHint = "auto"
        }
        if (pseudoFullscreenTabId != null && pseudoFullscreenTabId != activeTab.id) {
            pseudoFullscreenActive = false
            pseudoFullscreenTabId = null
            fullscreenOrientationHint = "auto"
        }
        clearOmniboxFocus()
        omniboxText = formatTabAddress(activeTab)
    }

    // Periodic idle-tab sleep check every 60s to keep RAM usage low on long browsing sessions
    LaunchedEffect(Unit) {
        while (isActive) {
            delay(60_000L)
            sleepCheckTick++
        }
    }

    // Update omnibox display when page URL updates and user is not editing
    LaunchedEffect(activeTab.url, activeTab.isHome, activeTab.isNewTab, omniboxFocused) {
        if (!omniboxFocused) {
            omniboxText = formatTabAddress(activeTab)
        }
    }

    // Keep SPA / history.replaceState / video-switch URLs synced in real time on the active tab
    LaunchedEffect(activeTab.id, activeTab.isHome, activeTab.isNewTab) {
        if (activeTab.isHome || activeTab.isNewTab) return@LaunchedEffect
        while (isActive) {
            delay(700L)
            val wv = webViews[activeTab.id] ?: continue
            val liveUrl = wv.url
            if (!liveUrl.isNullOrBlank() && liveUrl != "about:blank") {
                viewModel.onTabUrlChanged(
                    tabId = activeTab.id,
                    url = liveUrl,
                    canBack = wv.canGoBack(),
                    canForward = wv.canGoForward(),
                    title = wv.title
                )
            }
        }
    }

    // Apply independent website dark mode dynamically across all active WebViews
    LaunchedEffect(webDarkMode) {
        webViews.values.forEach { wv ->
            BrowserViewModel.applyDarkModeToWebView(wv, webDarkMode)
        }
    }

    // Pause all WebView HTML5 video/audio playback whenever the app goes into the background
    val appLifecycleOwner = LocalLifecycleOwner.current
    val latestActiveTabId by rememberUpdatedState(activeTab.id)
    val latestVideoPlayerActive by rememberUpdatedState(videoPlayerActive)
    DisposableEffect(appLifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_STOP -> {
                    webViews.values.forEach { wv ->
                        runCatching {
                            wv.evaluateJavascript(
                                "(function(){try{document.querySelectorAll('video,audio').forEach(function(m){try{m.pause();}catch(e){}});}catch(e){}})();",
                                null
                            )
                            wv.onPause()
                        }
                    }
                }
                Lifecycle.Event.ON_START -> {
                    if (!latestVideoPlayerActive) {
                        webViews[latestActiveTabId]?.let { wv ->
                            runCatching { wv.onResume() }
                        }
                    }
                }
                else -> {}
            }
        }
        appLifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            appLifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    // Handle one-shot ViewModel events
    LaunchedEffect(Unit) {
        viewModel.events.collect { event ->
            when (event) {
                is BrowserUiEvent.ShowMessage -> {
                    launch { snackbarHostState.showSnackbar(event.message) }
                }
                is BrowserUiEvent.ShowUndoCloseTab -> {
                    launch {
                        snackbarHostState.currentSnackbarData?.dismiss()
                        val result = snackbarHostState.showSnackbar(
                            message = event.message,
                            actionLabel = context.getString(R.string.undo_action),
                            duration = SnackbarDuration.Long
                        )
                        if (result == SnackbarResult.ActionPerformed) {
                            viewModel.undoCloseTab()
                        }
                    }
                }
                is BrowserUiEvent.RequestOpenTxtPicker -> onOpenTxtPicker()
                is BrowserUiEvent.RequestOpenHtmlPicker -> onOpenHtmlPicker()
                is BrowserUiEvent.RequestCreateTxtFile -> onCreateTxtFile()
                is BrowserUiEvent.RequestSaveCopy -> onSaveCopyRequest(event.suggestedName)
                is BrowserUiEvent.NavigateTab -> webViews[event.tabId]?.loadUrl(event.url)
                is BrowserUiEvent.ReloadTab -> {
                    webViews[event.tabId]?.let { wv ->
                        wv.stopLoading()
                        val currentUrl = wv.url
                        val fallback = event.fallbackUrl
                        if ((currentUrl.isNullOrBlank() || currentUrl == "about:blank") && !fallback.isNullOrBlank()) {
                            wv.loadUrl(fallback)
                        } else {
                            wv.reload()
                        }
                    }
                }
                is BrowserUiEvent.StopTab -> webViews[event.tabId]?.stopLoading()
                is BrowserUiEvent.GoBackTab -> webViews[event.tabId]?.goBack()
                is BrowserUiEvent.GoForwardTab -> webViews[event.tabId]?.goForward()
                is BrowserUiEvent.ToggleDesktopTab -> {
                    webViews[event.tabId]?.let { setWebViewDesktopMode(it, event.enabled) }
                }
                is BrowserUiEvent.PushDataToXopener -> {
                    webViews[BrowserViewModel.HOME_TAB_ID]?.evaluateJavascript(event.jsCall, null)
                }
                is BrowserUiEvent.ClearWebCache -> {
                    savedWebViewStates.clear()
                    webViews.values.forEach {
                        it.clearCache(true)
                        it.clearHistory()
                    }
                    snackbarHostState.showSnackbar(context.getString(R.string.cache_and_history_cleared))
                }
                is BrowserUiEvent.FocusOmnibox -> {
                    omniboxText = ""
                    runCatching { omniboxFocusRequester.requestFocus() }
                    keyboardController?.show()
                }
                is BrowserUiEvent.ShowDownloadStarted -> {
                    launch {
                        snackbarHostState.currentSnackbarData?.dismiss()
                        val result = snackbarHostState.showSnackbar(
                            message = context.getString(R.string.downloads_started_toast, event.title),
                            actionLabel = context.getString(R.string.downloads_open_action),
                            duration = SnackbarDuration.Short
                        )
                        if (result == SnackbarResult.ActionPerformed) {
                            viewModel.setShowDownloadsScreen(true)
                        }
                    }
                }
                is BrowserUiEvent.RequestOpenLocalFile -> onOpenLocalFile()
                is BrowserUiEvent.RequestImportVpnConfig -> onImportVpnConfig()
                is BrowserUiEvent.RequestNotificationPermission -> onRequestNotificationPermission()
                is BrowserUiEvent.RequestVpnConnectPermission -> onRequestVpnPermission()
                is BrowserUiEvent.RequestPickDefaultDownloadFolder -> onPickDefaultDownloadFolder()
                is BrowserUiEvent.RequestPickPerDownloadFolder -> onPickPerDownloadFolder()
                is BrowserUiEvent.RequestPickVideoDownloadFolder -> onPickVideoDownloadFolder()
                is BrowserUiEvent.RequestPickVideoPlayerFolder -> onPickVideoPlayerFolder()
                is BrowserUiEvent.RequestAndroidPermissions -> onRequestAndroidPermissions(event.permissions)
                is BrowserUiEvent.RequestExportSettingsBackup -> onExportSettingsBackup()
                is BrowserUiEvent.RequestImportSettingsBackup -> onImportSettingsBackup()
            }
        }
    }

    // Exit fullscreen / JS orientation lock / pseudo-fullscreen automatically if the tab is closed or switched away
    LaunchedEffect(fullscreenTabId, jsLockTabId, pseudoFullscreenTabId, tabs, activeTabId) {
        val fsId = fullscreenTabId
        if (fsId != null && (tabs.none { it.id == fsId } || activeTabId != fsId)) {
            exitFullscreen()
        }
        val lockId = jsLockTabId
        if (lockId != null && (tabs.none { it.id == lockId } || activeTabId != lockId)) {
            jsLockActive = false
            jsLockTabId = null
            if (fullscreenView == null && !pseudoFullscreenActive) {
                fullscreenOrientationHint = "auto"
            }
        }
        val pfsId = pseudoFullscreenTabId
        if (pfsId != null && (tabs.none { it.id == pfsId } || activeTabId != pfsId)) {
            pseudoFullscreenActive = false
            pseudoFullscreenTabId = null
            if (fullscreenView == null) {
                fullscreenOrientationHint = "auto"
            }
        }
    }

    // Hide system bars, apply video aspect-ratio / JS orientation lock, and keep screen awake during fullscreen
    val inFullscreen = fullscreenView != null || pseudoFullscreenActive
    val shouldManageOrientation = inFullscreen || jsLockActive
    LaunchedEffect(shouldManageOrientation, fullscreenOrientationHint) {
        val act = activity ?: return@LaunchedEffect
        val window = act.window
        val controller = WindowCompat.getInsetsController(window, hostView)
        if (shouldManageOrientation) {
            if (!wasInFullscreen) {
                previousOrientation = act.requestedOrientation
                wasInFullscreen = true
            }
            window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            controller.systemBarsBehavior =
                WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            controller.hide(WindowInsetsCompat.Type.systemBars())
            // Respect user's current orientation & system auto-rotate instead of forcing landscape
            act.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_FULL_USER
        } else if (wasInFullscreen) {
            wasInFullscreen = false
            window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            controller.show(WindowInsetsCompat.Type.systemBars())
            act.requestedOrientation = previousOrientation
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            if (wasInFullscreen) {
                activity?.let { act ->
                    act.window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                    WindowCompat.getInsetsController(act.window, hostView)
                        .show(WindowInsetsCompat.Type.systemBars())
                    act.requestedOrientation = previousOrientation
                }
            }
            runCatching { fullscreenCallback?.onCustomViewHidden() }
            savedWebViewStates.clear()
            webViews.values.forEach { it.destroy() }
            webViews.clear()
        }
    }

    BackHandler(enabled = fullscreenView != null || pseudoFullscreenActive || jsLockActive) {
        exitFullscreen()
    }

    BackHandler(
        enabled = fullscreenView == null && !pseudoFullscreenActive && !jsLockActive && !showSettingsScreen &&
            !showHiddenPrivacyScreen && !showDownloadsScreen && localViewerTarget == null && !videoPlayerActive &&
            (activeTab.canGoBack || !activeTab.isHome)
    ) {
        viewModel.triggerBack()
    }

    Box(modifier = Modifier.fillMaxSize()) {
    Scaffold(
        modifier = Modifier.fillMaxSize(),
        containerColor = MaterialTheme.colorScheme.background,
        snackbarHost = {
            SnackbarHost(snackbarHostState) { data ->
                key(data) {
                    val dismissState = rememberSwipeToDismissBoxState(
                        confirmValueChange = { value ->
                            if (value == SwipeToDismissBoxValue.StartToEnd ||
                                value == SwipeToDismissBoxValue.EndToStart
                            ) {
                                data.dismiss()
                                true
                            } else {
                                false
                            }
                        }
                    )
                    SwipeToDismissBox(
                        state = dismissState,
                        backgroundContent = {},
                        enableDismissFromStartToEnd = true,
                        enableDismissFromEndToStart = true
                    ) {
                        Snackbar(snackbarData = data)
                    }
                }
            }
        },
        bottomBar = {
            if (!pseudoFullscreenActive) {
            OperaBottomDock(
                tabs = tabs,
                activeTab = activeTab,
                tabFavicons = tabFavicons,
                tabTints = tabTints,
                omniboxText = omniboxText,
                omniboxFocused = omniboxFocused,
                omniboxFocusRequester = omniboxFocusRequester,
                isBookmarked = isCurrentBookmarked,
                shieldActive = shieldActive,
                blockedCount = activeTab.pageBlockedCount,
                activeDownloadsCount = activeDownloadsCount,
                isVpnConnected = isVpnConnected,
                showOverflowMenu = showOverflowMenu,
                hideAllMode = hideAllMode,
                hideVideoPlayer = effectiveHideVideoPlayer,
                videoPlayerActive = videoPlayerActive,
                dynamicTabWidth = dynamicTabWidth,
                onSelectTab = {
                    clearOmniboxFocus()
                    viewModel.closeVideoPlayerTab()
                    viewModel.selectTab(it)
                },
                onCloseTab = {
                    clearOmniboxFocus()
                    viewModel.closeVideoPlayerTab()
                    viewModel.closeTab(it)
                },
                onNewTab = {
                    clearOmniboxFocus()
                    viewModel.closeVideoPlayerTab()
                    viewModel.openBlankNewTab()
                },
                onOpenVideoPlayer = {
                    clearOmniboxFocus()
                    viewModel.openVideoPlayerTab()
                },
                onOmniboxTextChange = { omniboxText = it },
                onOmniboxFocusChange = { focused ->
                    omniboxFocused = focused
                    if (focused) {
                        omniboxText = when {
                            activeTab.isHome || activeTab.isNewTab -> ""
                            else -> activeTab.url
                        }
                    }
                },
                onOmniboxSubmit = {
                    val target = omniboxText
                    clearOmniboxFocus()
                    viewModel.navigateFromOmnibox(target)
                },
                onClearOmnibox = { omniboxText = "" },
                onShieldClick = {
                    clearOmniboxFocus()
                    viewModel.setShowAdBlockSheet(true)
                },
                onSiteDataClick = {
                    clearOmniboxFocus()
                    viewModel.setShowSiteDataSheet(true)
                },
                onBookmarkClick = {
                    clearOmniboxFocus()
                    val liveWv = webViews[activeTab.id]
                    viewModel.openBookmarkSheetForCurrentTab(
                        liveUrl = liveWv?.url,
                        liveTitle = liveWv?.title
                    )
                },
                onTabsSheetClick = {
                    clearOmniboxFocus()
                    viewModel.setShowTabsSheet(true)
                },
                onToggleMenu = { showOverflowMenu = it },
                onBack = {
                    showOverflowMenu = false
                    clearOmniboxFocus()
                    viewModel.triggerBack()
                },
                onForward = {
                    showOverflowMenu = false
                    clearOmniboxFocus()
                    viewModel.triggerForward()
                },
                onReloadOrStop = {
                    showOverflowMenu = false
                    clearOmniboxFocus()
                    viewModel.triggerReloadOrStop()
                },
                onHome = {
                    showOverflowMenu = false
                    clearOmniboxFocus()
                    viewModel.closeVideoPlayerTab()
                    viewModel.openHomeTab()
                },
                onOpenHistory = {
                    showOverflowMenu = false
                    clearOmniboxFocus()
                    viewModel.setShowHistorySheet(true)
                },
                onOpenDownloads = {
                    showOverflowMenu = false
                    clearOmniboxFocus()
                    viewModel.setShowDownloadsScreen(true)
                },
                onOpenLocalFile = {
                    showOverflowMenu = false
                    clearOmniboxFocus()
                    viewModel.requestOpenLocalFile()
                },
                onOpenVpn = {
                    showOverflowMenu = false
                    clearOmniboxFocus()
                    viewModel.setShowVpnSheet(true)
                },
                onOpenSettings = {
                    showOverflowMenu = false
                    clearOmniboxFocus()
                    viewModel.setShowSettingsScreen(true)
                },
                onOpenAdBlock = {
                    showOverflowMenu = false
                    clearOmniboxFocus()
                    viewModel.setShowAdBlockSheet(true)
                },
                onToggleDesktop = {
                    showOverflowMenu = false
                    viewModel.toggleDesktopMode()
                },
                onCopyUrl = {
                    showOverflowMenu = false
                    val cb = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                    cb.setPrimaryClip(ClipData.newPlainText("URL", activeTab.url))
                    viewModel.showMessage(context.getString(R.string.url_copied))
                },
                onShareUrl = {
                    showOverflowMenu = false
                    if (!activeTab.isHome && !activeTab.isNewTab) {
                        runCatching {
                            val send = Intent(Intent.ACTION_SEND).apply {
                                type = "text/plain"
                                putExtra(Intent.EXTRA_SUBJECT, activeTab.title)
                                putExtra(Intent.EXTRA_TEXT, activeTab.url)
                            }
                            val chooser = Intent.createChooser(send, context.getString(R.string.menu_share)).apply {
                                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                            }
                            context.startActivity(chooser)
                        }
                    }
                }
            )
        }
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .then(
                    if (pseudoFullscreenActive) {
                        Modifier.background(Color.Black)
                    } else {
                        Modifier
                            .padding(bottom = innerPadding.calculateBottomPadding())
                            .background(MaterialTheme.colorScheme.background)
                            .statusBarsPadding()
                    }
                )
        ) {
            // Live WebViews for non-blank tabs
            WebViewContainerHost(
                tabs = tabs.filterNot { it.isNewTab },
                activeTabId = if (activeTab.isNewTab) "" else activeTab.id,
                fullscreenTabId = fullscreenTabId ?: pseudoFullscreenTabId,
                sleepCheckTick = sleepCheckTick,
                webViews = webViews,
                savedWebViewStates = savedWebViewStates,
                tabLastActiveAt = tabLastActiveAt,
                darkMode = webDarkMode,
                viewModel = viewModel,
                onMessage = { msg -> viewModel.showMessage(msg) },
                onEnterFullscreen = { tabId, view, callback ->
                    clearOmniboxFocus()
                    // Hide any previous custom view cleanly before replacing
                    if (fullscreenCallback != null && fullscreenCallback !== callback) {
                        runCatching { fullscreenCallback?.onCustomViewHidden() }
                    }
                    fullscreenTabId = tabId
                    fullscreenCallback = callback
                    fullscreenView = view
                },
                onExitFullscreen = { tabId ->
                    if (fullscreenTabId == null || fullscreenTabId == tabId) {
                        fullscreenView = null
                        fullscreenCallback = null
                        fullscreenTabId = null
                        fullscreenOrientationHint = "auto"
                        jsLockActive = false
                        jsLockTabId = null
                    }
                },
                onOrientationHint = { tabId, mode, active ->
                    if (tabId == activeTabId || tabId == fullscreenTabId || tabId == pseudoFullscreenTabId) {
                        if (active) {
                            fullscreenOrientationHint = mode
                            if (fullscreenView == null && !pseudoFullscreenActive && mode != "auto") {
                                jsLockActive = true
                                jsLockTabId = tabId
                            }
                        } else if (fullscreenView == null && !pseudoFullscreenActive) {
                            jsLockActive = false
                            jsLockTabId = null
                            fullscreenOrientationHint = "auto"
                        }
                    }
                },
                onPseudoFullscreen = { tabId, active, mode ->
                    if (tabId == activeTabId || tabId == pseudoFullscreenTabId) {
                        if (active) {
                            clearOmniboxFocus()
                            pseudoFullscreenTabId = tabId
                            pseudoFullscreenActive = true
                            if (mode != "auto") {
                                fullscreenOrientationHint = mode
                            }
                        } else if (pseudoFullscreenTabId == null || pseudoFullscreenTabId == tabId) {
                            pseudoFullscreenActive = false
                            pseudoFullscreenTabId = null
                            if (fullscreenView == null) {
                                fullscreenOrientationHint = "auto"
                            }
                        }
                    }
                }
            )

            // Blank New Tab quick-start view
            if (activeTab.isNewTab) {
                NewTabView(
                    onOpenXopenerHome = { viewModel.openHomeTab() },
                    onFocusOmnibox = {
                        omniboxText = ""
                        runCatching { omniboxFocusRequester.requestFocus() }
                        keyboardController?.show()
                    },
                    showXopenerShortcut = !hideAllMode
                )
            }

            // Minimal 2dp loading indicator hugging top safe-area edge (top stays completely clean)
            AnimatedVisibility(
                visible = activeTab.isLoading && activeTab.progress < 100 && !activeTab.isNewTab,
                enter = fadeIn(),
                exit = fadeOut(),
                modifier = Modifier.align(Alignment.TopCenter)
            ) {
                LinearProgressIndicator(
                    progress = { (activeTab.progress.coerceIn(0, 100)) / 100f },
                    color = MaterialTheme.colorScheme.secondary,
                    trackColor = Color.Transparent,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(2.5.dp)
                )
            }

            // Floating detected-media download pill (MP4 / HLS / DASH, excludes YouTube & DRM)
            AnimatedVisibility(
                visible = !effectiveHideVideoDetector && !videoPlayerActive &&
                    currentDetectedMedia.isNotEmpty() && !activeTab.isHome && !activeTab.isNewTab,
                enter = fadeIn(),
                exit = fadeOut(),
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(end = 12.dp, bottom = 12.dp)
            ) {
                Surface(
                    onClick = { viewModel.setShowDetectedMediaSheet(true) },
                    shape = RoundedCornerShape(24.dp),
                    color = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary,
                    shadowElevation = 6.dp,
                    modifier = Modifier
                        .height(48.dp)
                        .testTag("detected_media_fab")
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Download,
                            contentDescription = stringResource(R.string.detected_video_pill, currentDetectedMedia.size),
                            modifier = Modifier.size(20.dp)
                        )
                        Text(
                            text = stringResource(R.string.detected_video_pill, currentDetectedMedia.size),
                            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold)
                        )
                    }
                }
            }

            // Permanent Video Player gallery tab overlay (keeps bottom dock visible & never spawns a WebView)
            if (videoPlayerActive && !effectiveHideVideoPlayer) {
                VideoPlayerScreen(
                    folderUri = videoPlayerFolderUri,
                    folderName = videoPlayerFolderName,
                    videos = videoPlayerItems,
                    watchedKeys = videoPlayerWatchedKeys,
                    isLoading = videoPlayerLoading,
                    onClose = { viewModel.closeVideoPlayerTab() },
                    onPickFolder = { viewModel.requestPickVideoPlayerFolder() },
                    onRefreshFolder = { viewModel.refreshVideoPlayerFolder() },
                    onOpenVideo = { item -> viewModel.openGalleryVideo(item) },
                    onRandomUnwatched = { viewModel.openRandomUnwatchedVideo() },
                    onResetWatched = { viewModel.resetVideoPlayerWatchedDots() },
                    shortsCount = allVideoShorts.size,
                    onOpenShorts = { viewModel.openShortsPlayer() },
                    onOpenDisplaySettings = { viewModel.setShowVideoDisplaySettings(true) },
                    modifier = Modifier
                        .fillMaxSize()
                        .zIndex(50f)
                )
            }
        }
    }

    // Bottom Sheets
    bookmarkSheet?.let { sheet ->
        BookmarkSheet(
            state = sheet,
            catalogs = document.catalogs,
            syncInfo = syncInfo,
            onDismiss = { viewModel.dismissBookmarkSheet() },
            onSave = { name, url, catId, site, prevUrl ->
                viewModel.saveBookmark(name, url, catId, site, prevUrl)
            },
            onDelete = { url -> viewModel.deleteBookmark(url) },
            onCreateCatalog = { id, name, onCreated ->
                viewModel.createCatalog(id, name, onCreated)
            }
        )
    }

    if (showAdBlockSheet) {
        val currentSiteVpnMode = remember(currentHost, siteVpnModes) {
            if (currentHost != null) siteVpnModes[currentHost] ?: SiteVpnMode.AUTO else SiteVpnMode.AUTO
        }
        AdBlockSheet(
            settings = adBlockSettings,
            stats = adBlockStats,
            currentHost = currentHost,
            siteVpnMode = currentSiteVpnMode,
            hideVpn = hideAllMode,
            onSetSiteVpnMode = { mode ->
                if (currentHost != null) {
                    viewModel.setSiteVpnMode(currentHost, mode)
                }
            },
            onDismiss = { viewModel.setShowAdBlockSheet(false) },
            onToggleEnabled = { viewModel.setAdBlockEnabled(it) },
            onToggleCosmetic = { viewModel.setCosmeticFilterEnabled(it) },
            onTogglePopup = { viewModel.setPopupBlockEnabled(it) },
            onToggleSiteWhitelist = { viewModel.toggleCurrentSiteWhitelist() },
            onResetStats = { viewModel.resetAdBlockStats() }
        )
    }

    if (showSyncSheet) {
        SyncSettingsSheet(
            syncInfo = syncInfo,
            onDismiss = { viewModel.setShowSyncSheet(false) },
            onPickExisting = { viewModel.requestOpenTxtPicker() },
            onCreateNew = { viewModel.requestCreateTxtFile() },
            onRefreshNow = { viewModel.refreshFromLinkedFile() },
            onToggleEncrypted = { viewModel.setTxtEncrypted(it) },
            onDisconnect = { viewModel.disconnectExternalFile() }
        )
    }

    if (showHtmlSheet) {
        HtmlSettingsSheet(
            htmlInfo = htmlInfo,
            bridgeMapping = bridgeMapping,
            onDismiss = { viewModel.setShowHtmlSheet(false) },
            onPickNewHtml = { viewModel.requestOpenHtmlPicker() },
            onResetToDefault = { viewModel.resetCustomHtmlToDefault() },
            onSaveBridgeMapping = { viewModel.saveBridgeMapping(it) },
            onResetBridgeMapping = { viewModel.resetBridgeMapping() },
            onPromptCopied = {
                viewModel.showMessage(context.getString(R.string.html_prompt_copied))
            }
        )
    }

    if (showTabsSheet) {
        TabsSheet(
            tabs = if (hideAllMode) tabs.filterNot { it.isHome } else tabs,
            activeTabId = activeTab.id,
            canUndoClosedTab = canUndoClosedTab,
            onDismiss = { viewModel.setShowTabsSheet(false) },
            onSelectTab = { viewModel.selectTab(it) },
            onCloseTab = { viewModel.closeTab(it) },
            onCloseOthers = { viewModel.closeOtherTabs() },
            onUndoCloseTab = { viewModel.undoCloseTab() },
            onNewTab = { viewModel.openBlankNewTab() }
        )
    }

    if (showHistorySheet) {
        HistorySheet(
            history = history,
            onDismiss = { viewModel.setShowHistorySheet(false) },
            onOpenUrl = { url -> viewModel.navigateFromOmnibox(url) },
            onDeleteItem = { id -> viewModel.deleteHistoryEntry(id) },
            onClearAll = { viewModel.clearHistoryOnly() }
        )
    }

    if (showSiteDataSheet) {
        val activeHost = remember(activeTab.url, activeTab.isHome, activeTab.isNewTab) {
            if (activeTab.isHome || activeTab.isNewTab) null else SiteDataManager.extractHost(activeTab.url)
        }
        val sitePerms = remember(activeHost, sitePermissionVersion) {
            if (activeHost != null) viewModel.getSitePermissions(activeHost) else emptyMap()
        }
        val osPerms = remember(sitePermissionVersion) {
            SitePermissionType.entries.associateWith { viewModel.isAndroidPermissionGranted(it) }
        }
        SiteDataSheet(
            activeUrl = if (activeTab.isHome || activeTab.isNewTab) null else activeTab.url,
            sitePermissions = sitePerms,
            androidPermissionsGranted = osPerms,
            onSetSitePermission = { host, type, decision ->
                viewModel.setSitePermission(host, type, decision)
            },
            onRequestOsPermission = { type ->
                viewModel.requestOsPermissionsForType(type)
            },
            onDismiss = { viewModel.setShowSiteDataSheet(false) },
            onSiteCleared = { host ->
                viewModel.reloadTabsMatchingHost(host)
                viewModel.showMessage(context.getString(R.string.site_data_cleared_toast, host))
            }
        )
    }

    pendingWebPermissionPrompt?.let { prompt ->
        val labels = prompt.types.map { type ->
            when (type) {
                SitePermissionType.CAMERA -> stringResource(R.string.site_perm_camera)
                SitePermissionType.MICROPHONE -> stringResource(R.string.site_perm_microphone)
                SitePermissionType.LOCATION -> stringResource(R.string.site_perm_location)
                SitePermissionType.PROTECTED_MEDIA -> stringResource(R.string.site_perm_protected_media)
            }
        }.joinToString(", ")
        AlertDialog(
            onDismissRequest = { viewModel.resolvePendingWebPermissionPrompt(allow = false) },
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            title = {
                Text(stringResource(R.string.site_perm_prompt_title, prompt.host))
            },
            text = {
                Text(stringResource(R.string.site_perm_prompt_desc, labels))
            },
            dismissButton = {
                TextButton(
                    onClick = { viewModel.resolvePendingWebPermissionPrompt(allow = false) },
                    modifier = Modifier.testTag("web_perm_block_button")
                ) {
                    Text(stringResource(R.string.site_perm_block))
                }
            },
            confirmButton = {
                Button(
                    onClick = { viewModel.resolvePendingWebPermissionPrompt(allow = true) },
                    modifier = Modifier.testTag("web_perm_allow_button")
                ) {
                    Text(stringResource(R.string.site_perm_allow))
                }
            }
        )
    }

    popupWebView?.let { popupWv ->
        Dialog(
            onDismissRequest = { viewModel.dismissPopupWebView(popupWv) },
            properties = DialogProperties(usePlatformDefaultWidth = false)
        ) {
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = MaterialTheme.colorScheme.surface,
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 12.dp, vertical = 28.dp)
            ) {
                Column(modifier = Modifier.fillMaxSize()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = popupWv.url?.let {
                                runCatching { Uri.parse(it).host }.getOrNull()
                            } ?: stringResource(R.string.oauth_popup_title),
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        IconButton(
                            onClick = { viewModel.dismissPopupWebView(popupWv) },
                            modifier = Modifier.testTag("oauth_popup_close_button")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Close,
                                contentDescription = stringResource(R.string.oauth_popup_close)
                            )
                        }
                    }
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    AndroidView(
                        factory = {
                            (popupWv.parent as? ViewGroup)?.removeView(popupWv)
                            popupWv
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f)
                    )
                }
            }
        }
    }

    contextMenuState?.let { ctxState ->
        WebContextMenuSheet(
            state = ctxState,
            onDismiss = { viewModel.dismissWebContextMenu() },
            onOpenLinkNewTab = { url ->
                viewModel.openNewTab(url, makeActive = false, parentTabId = activeTab.id)
                viewModel.showMessage(context.getString(R.string.link_opened_background_toast))
            },
            onCopyLinkUrl = { url ->
                val cb = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                cb.setPrimaryClip(ClipData.newPlainText("URL", url))
                viewModel.showMessage(context.getString(R.string.url_copied))
            },
            onCopyLinkText = { text ->
                val cb = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                cb.setPrimaryClip(ClipData.newPlainText("Link Text", text))
                viewModel.showMessage(context.getString(R.string.ctx_link_text_copied))
            },
            onSearchImageGoogle = { imgUrl ->
                viewModel.openGoogleImageSearch(imgUrl, parentTabId = activeTab.id)
            },
            onOpenImageNewTab = { imgUrl ->
                viewModel.openNewTab(imgUrl, makeActive = false, parentTabId = activeTab.id)
                viewModel.showMessage(context.getString(R.string.link_opened_background_toast))
            },
            onCopyImageUrl = { imgUrl ->
                val cb = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                cb.setPrimaryClip(ClipData.newPlainText("Image URL", imgUrl))
                viewModel.showMessage(context.getString(R.string.ctx_image_url_copied))
            },
            onDownloadImage = { imgUrl ->
                viewModel.requestDirectDownload(
                    url = imgUrl,
                    userAgent = webViews[activeTab.id]?.settings?.userAgentString,
                    referer = activeTab.url.takeIf { it.startsWith("http") }
                )
            },
            onDownloadVideo = { videoUrl ->
                viewModel.startVideoUrlDownload(
                    videoUrl = videoUrl,
                    pageTitle = activeTab.title,
                    pageUrl = activeTab.url,
                    userAgent = webViews[activeTab.id]?.settings?.userAgentString
                )
            },
            onOpenVideoNewTab = { videoUrl ->
                viewModel.openNewTab(videoUrl, makeActive = true, parentTabId = activeTab.id)
            },
            onCopyVideoUrl = { videoUrl ->
                val cb = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                cb.setPrimaryClip(ClipData.newPlainText("Video URL", videoUrl))
                viewModel.showMessage(context.getString(R.string.ctx_video_url_copied))
            }
        )
    }

    if (showDetectedMediaSheet && !effectiveHideVideoDetector) {
        DetectedMediaSheet(
            streams = currentDetectedMedia,
            onDismiss = { viewModel.setShowDetectedMediaSheet(false) },
            onRequestMetadata = {
                viewModel.fetchMetadataForTab(
                    tabId = activeTab.id,
                    userAgent = webViews[activeTab.id]?.settings?.userAgentString
                )
            },
            onPreview = { media ->
                viewModel.setShowDetectedMediaSheet(false)
                viewModel.previewDetectedMedia(
                    media = media,
                    userAgent = webViews[activeTab.id]?.settings?.userAgentString
                )
            },
            onDownload = { media ->
                viewModel.requestMediaStreamDownload(
                    media = media,
                    pageTitle = activeTab.title,
                    userAgent = webViews[activeTab.id]?.settings?.userAgentString
                )
                viewModel.setShowDetectedMediaSheet(false)
            },
            onOpenDownloads = {
                viewModel.setShowDetectedMediaSheet(false)
                viewModel.setShowDownloadsScreen(true)
            }
        )
    }

    pendingDownload?.let { request ->
        DownloadConfirmDialog(
            request = request,
            defaultFolderLabel = if (defaultDownloadTreeUri != null) {
                defaultDownloadFolderName
            } else {
                stringResource(R.string.download_folder_default)
            },
            hasDefaultCustomFolder = defaultDownloadTreeUri != null,
            onDismiss = { viewModel.dismissPendingDownload() },
            onPickFolder = { viewModel.requestPickPerDownloadFolder() },
            onResetToDownloads = { viewModel.resetPendingDownloadFolderToDefault() },
            onConfirm = { fileName -> viewModel.confirmPendingDownload(fileName) }
        )
    }

    if (showVpnSheet && !hideAllMode) {
        VpnSheet(
            state = vpnState,
            onDismiss = { viewModel.setShowVpnSheet(false) },
            onToggleVpn = { enable -> viewModel.toggleVpn(enable) },
            onSelectProfile = { id -> viewModel.selectVpnProfile(id) },
            onRenameProfile = { id, name -> viewModel.renameVpnProfile(id, name) },
            onRemoveProfile = { id -> viewModel.removeVpnProfile(id) },
            onImportConfig = { viewModel.requestImportVpnConfig() }
        )
    }

    pendingVpnImport?.let { pending ->
        VpnImportNicknameDialog(
            pending = pending,
            onDismiss = { viewModel.dismissPendingVpnImport() },
            onSave = { nickname -> viewModel.confirmImportVpnProfile(nickname) }
        )
    }

    if (showSettingsScreen) {
        val knownSiteHosts = remember(tabs, history) {
            (tabs.mapNotNull { SiteDataManager.extractHost(it.url) } +
                history.mapNotNull { SiteDataManager.extractHost(it.url) }).distinct()
        }
        SettingsScreen(
            darkMode = darkMode,
            webDarkMode = webDarkMode,
            accentColorHex = accentColorHex,
            alwaysHttps = alwaysHttps,
            bypassCopyRestrictions = bypassCopyRestrictions,
            rememberSession = rememberSession,
            pauseHistory = pauseHistory,
            autoUpdateProviders = autoUpdateProviders,
            blockAutoNewTabs = blockAutoNewTabs,
            dynamicTabWidth = dynamicTabWidth,
            hideAllMode = hideAllMode,
            hideVideoDetector = hideVideoDetector,
            askBeforeDownload = askBeforeDownload,
            defaultDownloadFolderName = if (defaultDownloadTreeUri != null) {
                defaultDownloadFolderName
            } else {
                stringResource(R.string.download_folder_default)
            },
            hasCustomDownloadFolder = defaultDownloadTreeUri != null,
            videoDownloadFolderName = videoDownloadFolderName,
            hasCustomVideoDownloadFolder = videoDownloadTreeUri != null,
            adBlockSettings = adBlockSettings,
            builtInDomainCount = viewModel.adBlocker.getBuiltInDomainCount(),
            providers = adBlockProviders,
            providerLoading = providerLoading,
            knownSiteHosts = knownSiteHosts,
            onClose = { viewModel.setShowSettingsScreen(false) },
            onToggleDarkMode = { viewModel.toggleDarkMode() },
            onToggleWebDarkMode = { viewModel.setWebDarkMode(it) },
            onSelectAccentColor = { viewModel.setAccentColorHex(it) },
            onToggleAlwaysHttps = { viewModel.setAlwaysHttps(it) },
            onToggleBypassCopy = { viewModel.setBypassCopyRestrictions(it) },
            onToggleRememberSession = { viewModel.setRememberSession(it) },
            onTogglePauseHistory = { viewModel.setPauseHistory(it) },
            onToggleAutoUpdateProviders = { viewModel.setAutoUpdateProviders(it) },
            onToggleBlockAutoNewTabs = { viewModel.setBlockAutoNewTabs(it) },
            onToggleDynamicTabWidth = { viewModel.setDynamicTabWidth(it) },
            onToggleHideVideoDetector = { viewModel.setHideVideoDetector(it) },
            onToggleAskBeforeDownload = { viewModel.setAskBeforeDownload(it) },
            onPickDefaultDownloadFolder = { viewModel.requestPickDefaultDownloadFolder() },
            onResetDefaultDownloadFolder = { viewModel.resetDefaultDownloadFolder() },
            onPickVideoDownloadFolder = { viewModel.requestPickVideoDownloadFolder() },
            onResetVideoDownloadFolder = { viewModel.resetVideoDownloadFolder() },
            onToggleAdBlock = { viewModel.setAdBlockEnabled(it) },
            onToggleCosmetic = { viewModel.setCosmeticFilterEnabled(it) },
            onTogglePopup = { viewModel.setPopupBlockEnabled(it) },
            onAddProvider = { url, name -> viewModel.addAdBlockProvider(url, name) },
            onToggleProvider = { id, enabled -> viewModel.toggleAdBlockProvider(id, enabled) },
            onRefreshProvider = { provider -> viewModel.refreshAdBlockProvider(provider) },
            onRefreshAllProviders = { viewModel.refreshAllAdBlockProviders() },
            onRemoveProvider = { id -> viewModel.removeAdBlockProvider(id) },
            onSiteDataCleared = { host ->
                viewModel.reloadTabsMatchingHost(host)
                viewModel.showMessage(context.getString(R.string.site_data_cleared_toast, host))
            },
            onAllSiteDataCleared = {
                viewModel.showMessage(context.getString(R.string.site_data_all_cleared_toast))
            },
            onOpenHiddenPrivacy = { viewModel.setShowHiddenPrivacyScreen(true) },
            onExportSettingsBackup = { viewModel.requestExportSettingsBackup() },
            onImportSettingsBackup = { viewModel.requestImportSettingsBackup() }
        )
    }

    if (showHiddenPrivacyScreen) {
        HiddenPrivacyScreen(
            hideAllMode = hideAllMode,
            htmlInfo = htmlInfo,
            txtFileName = syncInfo.fileName,
            onClose = { viewModel.setShowHiddenPrivacyScreen(false) },
            onToggleHideAllMode = { viewModel.setHideAllMode(it) },
            onOpenHtmlSettings = { viewModel.setShowHtmlSheet(true) },
            onOpenTxtSettings = { viewModel.setShowSyncSheet(true) }
        )
    }

    if (showDownloadsScreen) {
        DownloadsScreen(
            downloads = effectiveDownloads,
            onClose = { viewModel.setShowDownloadsScreen(false) },
            onOpenLocalFile = { viewModel.requestOpenLocalFile() },
            onOpenRecord = { record -> viewModel.openDownloadRecord(record) },
            onShareRecord = { record -> viewModel.shareDownloadRecord(record) },
            onPauseRecord = { record -> viewModel.downloadManager.pauseDownload(record) },
            onResumeRecord = { record -> viewModel.downloadManager.resumeDownload(record) },
            onRetryRecord = { record ->
                viewModel.downloadManager.retryDownload(
                    record = record,
                    userAgent = webViews[activeTab.id]?.settings?.userAgentString
                ) { res ->
                    res.onSuccess {
                        viewModel.showMessage(context.getString(R.string.downloads_started_toast, it.title))
                    }.onFailure { err ->
                        viewModel.showMessage(err.localizedMessage ?: context.getString(R.string.downloads_status_failed))
                    }
                }
            },
            onDeleteRecord = { record -> viewModel.downloadManager.removeDownload(record) },
            onClearCompleted = { viewModel.downloadManager.clearCompleted() },
            onVisitRecord = { url ->
                viewModel.setShowDownloadsScreen(false)
                viewModel.closeVideoPlayerTab()
                viewModel.openNewTab(url, makeActive = true)
            }
        )
    }

    localViewerTarget?.let { target ->
        LocalMediaViewerOverlay(
            target = target,
            onClose = { viewModel.dismissLocalViewer() },
            onOpenUrlInBrowser = { url ->
                viewModel.dismissLocalViewer()
                viewModel.closeVideoPlayerTab()
                viewModel.openNewTab(url, makeActive = true)
            },
            loadTimestamps = { key -> viewModel.getVideoTimestamps(key) },
            onSaveTimestamp = { key, posMs -> viewModel.addVideoTimestamp(key, posMs) },
            onDeleteTimestamp = { key, posMs -> viewModel.removeVideoTimestamp(key, posMs) },
            loadShorts = { key -> viewModel.getVideoShorts(key) },
            onSaveShort = { seg -> viewModel.upsertVideoShort(seg) },
            onDeleteShort = { key, segId -> viewModel.removeVideoShort(key, segId) },
            videoDisplaySettings = videoDisplaySettings
        )
    }

    if (showShortsPlayer) {
        ShortsPlayerOverlay(
            videos = videoPlayerItems,
            allSegments = allVideoShorts,
            displaySettings = shortsDisplaySettings,
            onClose = { viewModel.closeShortsPlayer() }
        )
    }

    if (showVideoDisplaySettings) {
        VideoDisplaySettingsDialog(
            videoSettings = videoDisplaySettings,
            shortsSettings = shortsDisplaySettings,
            initialTab = if (showShortsPlayer) 1 else 0,
            onUpdateVideoSettings = { viewModel.updateVideoDisplaySettings(it) },
            onUpdateShortsSettings = { viewModel.updateShortsDisplaySettings(it) },
            onDismiss = { viewModel.setShowVideoDisplaySettings(false) }
        )
    }

    // Fullscreen HTML5 video overlay (covers bottom dock, URL bar, and system bars)
    val currentFullscreenView = fullscreenView
    if (currentFullscreenView != null) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black)
                .zIndex(999f)
        ) {
            AndroidView(
                modifier = Modifier.fillMaxSize(),
                factory = { ctx ->
                    FrameLayout(ctx).apply {
                        setBackgroundColor(android.graphics.Color.BLACK)
                        keepScreenOn = true
                        isClickable = true
                        isFocusable = true
                        isFocusableInTouchMode = true
                        layoutParams = ViewGroup.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.MATCH_PARENT
                        )
                    }
                },
                update = { container ->
                    if (currentFullscreenView.parent !== container) {
                        (currentFullscreenView.parent as? ViewGroup)?.removeView(currentFullscreenView)
                        container.removeAllViews()
                        currentFullscreenView.isFocusable = true
                        currentFullscreenView.isFocusableInTouchMode = true
                        container.addView(
                            currentFullscreenView,
                            FrameLayout.LayoutParams(
                                FrameLayout.LayoutParams.MATCH_PARENT,
                                FrameLayout.LayoutParams.MATCH_PARENT
                            )
                        )
                        container.post {
                            currentFullscreenView.requestLayout()
                            currentFullscreenView.requestFocus()
                        }
                    }
                },
                onRelease = { container ->
                    container.removeAllViews()
                }
            )
        }
    }
    }
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

private const val MAX_LIVE_WEB_TABS = 3
private const val TAB_IDLE_SLEEP_MS = 10 * 60 * 1000L

@Composable
private fun WebViewContainerHost(
    tabs: List<BrowserTab>,
    activeTabId: String,
    fullscreenTabId: String?,
    sleepCheckTick: Int,
    webViews: MutableMap<String, WebView>,
    savedWebViewStates: MutableMap<String, Bundle>,
    tabLastActiveAt: MutableMap<String, Long>,
    darkMode: Boolean,
    viewModel: BrowserViewModel,
    onMessage: (String) -> Unit,
    onEnterFullscreen: (tabId: String, view: View, callback: WebChromeClient.CustomViewCallback) -> Unit,
    onExitFullscreen: (tabId: String) -> Unit,
    onOrientationHint: (tabId: String, mode: String, active: Boolean) -> Unit,
    onPseudoFullscreen: (tabId: String, active: Boolean, mode: String) -> Unit
) {
    AndroidView(
        modifier = Modifier.fillMaxSize(),
        factory = { ctx ->
            FrameLayout(ctx).apply {
                layoutParams = ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT
                )
            }
        },
        update = { container ->
            // Read tick so Compose re-runs update periodically for idle-tab sleeping
            val now = System.currentTimeMillis() + (sleepCheckTick * 0L)
            val tabsById = tabs.associateBy { it.id }
            val currentTabIds = tabsById.keys

            // 1. Permanently destroy closed tabs and free their saved states
            val closedIds = webViews.keys.filterNot { it in currentTabIds }
            closedIds.forEach { id ->
                webViews.remove(id)?.let { wv ->
                    container.removeView(wv)
                    wv.stopLoading()
                    wv.destroy()
                }
                savedWebViewStates.remove(id)
                tabLastActiveAt.remove(id)
            }
            savedWebViewStates.keys.filterNot { it in currentTabIds }.forEach {
                savedWebViewStates.remove(it)
            }
            tabLastActiveAt.keys.filterNot { it in currentTabIds }.forEach {
                tabLastActiveAt.remove(it)
            }

            // 2. Refresh LRU timestamps for active & audio-playing tabs
            if (activeTabId.isNotEmpty()) {
                tabLastActiveAt[activeTabId] = now
            }
            tabs.forEach { tab ->
                if (tab.isAudioPlaying || tab.id == fullscreenTabId) {
                    tabLastActiveAt[tab.id] = now
                }
            }

            // 3. Lazily mount WebView only for the permanent Xopener home tab, the active tab,
            //    or tabs that are already alive (prevents spawning all tabs on app restore)
            tabs.forEach { tab ->
                val needsMount = tab.isHome || tab.id == activeTabId || webViews.containsKey(tab.id)
                if (!needsMount) return@forEach

                if (!webViews.containsKey(tab.id)) {
                    val restoredBundle = savedWebViewStates.remove(tab.id)
                    tabLastActiveAt[tab.id] = now
                    val created = createConfiguredWebView(
                        context = container.context,
                        tab = tab,
                        viewModel = viewModel,
                        darkMode = darkMode,
                        onMessage = onMessage,
                        onEnterFullscreen = { view, callback ->
                            onEnterFullscreen(tab.id, view, callback)
                        },
                        onExitFullscreen = {
                            onExitFullscreen(tab.id)
                        },
                        onOrientationHint = { mode, active ->
                            onOrientationHint(tab.id, mode, active)
                        },
                        onPseudoFullscreen = { active, mode ->
                            onPseudoFullscreen(tab.id, active, mode)
                        },
                        savedState = restoredBundle
                    )
                    container.addView(
                        created,
                        FrameLayout.LayoutParams(
                            FrameLayout.LayoutParams.MATCH_PARENT,
                            FrameLayout.LayoutParams.MATCH_PARENT
                        )
                    )
                    webViews[tab.id] = created
                    if (tab.isSleeping) {
                        container.post { viewModel.setTabSleeping(tab.id, false) }
                    }
                }
            }

            // 4. Put idle or excess (> MAX_LIVE_WEB_TABS) unprotected web tabs to sleep to save RAM
            val liveNonHomeIds = webViews.keys.filter { id ->
                tabsById[id]?.isHome != true
            }
            val evictSet = LinkedHashSet<String>()

            // 4a. Idle timeout sleep (10 minutes inactive)
            liveNonHomeIds.forEach { id ->
                val tab = tabsById[id] ?: return@forEach
                val isProtected = tab.id == activeTabId || tab.isAudioPlaying || tab.id == fullscreenTabId
                if (!isProtected) {
                    val lastUsed = tabLastActiveAt[id] ?: now
                    if (now - lastUsed >= TAB_IDLE_SLEEP_MS) {
                        evictSet.add(id)
                    }
                }
            }

            // 4b. LRU cap: keep at most MAX_LIVE_WEB_TABS non-home WebViews live at once
            val remainingLive = liveNonHomeIds.filterNot { it in evictSet }
            if (remainingLive.size > MAX_LIVE_WEB_TABS) {
                val candidates = remainingLive
                    .filter { id ->
                        val tab = tabsById[id] ?: return@filter false
                        tab.id != activeTabId && !tab.isAudioPlaying && tab.id != fullscreenTabId
                    }
                    .sortedBy { id -> tabLastActiveAt[id] ?: 0L }
                val excessCount = remainingLive.size - MAX_LIVE_WEB_TABS
                candidates.take(excessCount).forEach { evictSet.add(it) }
            }

            if (evictSet.isNotEmpty()) {
                evictSet.forEach { id ->
                    webViews.remove(id)?.let { wv ->
                        val bundle = Bundle()
                        val saved = runCatching { wv.saveState(bundle) }.getOrNull()
                        if (saved != null) {
                            savedWebViewStates[id] = bundle
                        }
                        container.removeView(wv)
                        wv.stopLoading()
                        wv.loadUrl("about:blank")
                        wv.destroy()
                    }
                }
                val sleptIds = evictSet.toList()
                container.post {
                    sleptIds.forEach { viewModel.setTabSleeping(it, true) }
                }
            }

            // 5. Update visibility, Z-order, focusability, and renderer priority for remaining live WebViews
            webViews.forEach { (id, wv) ->
                val tab = tabsById[id] ?: return@forEach
                val shouldBeVisible = tab.id == activeTabId
                val keepAliveForAudio = !shouldBeVisible && tab.isAudioPlaying
                val nextVisibility = if (shouldBeVisible || keepAliveForAudio) View.VISIBLE else View.GONE
                val nextZ = if (shouldBeVisible) 10f else 0f

                if (wv.visibility != nextVisibility) {
                    wv.visibility = nextVisibility
                }
                if (wv.translationZ != nextZ) {
                    wv.translationZ = nextZ
                }
                val nextA11y = if (shouldBeVisible) {
                    View.IMPORTANT_FOR_ACCESSIBILITY_AUTO
                } else {
                    View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
                }
                if (wv.isFocusable != shouldBeVisible) {
                    wv.isFocusable = shouldBeVisible
                }
                if (wv.isFocusableInTouchMode != shouldBeVisible) {
                    wv.isFocusableInTouchMode = shouldBeVisible
                }
                if (wv.importantForAccessibility != nextA11y) {
                    wv.importantForAccessibility = nextA11y
                }

                // Never call wv.onPause() on background tabs: Chromium WebView pauses HTML5
                // audio/video decoding and JS playback immediately on onPause().
                val isHighPriority = shouldBeVisible || keepAliveForAudio
                val prevHighPriority = wv.getTag(com.example.R.id.tag_webview_high_priority) as? Boolean
                if (prevHighPriority != isHighPriority) {
                    wv.setTag(com.example.R.id.tag_webview_high_priority, isHighPriority)
                    if (isHighPriority) {
                        wv.onResume()
                        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
                            wv.setRendererPriorityPolicy(WebView.RENDERER_PRIORITY_IMPORTANT, false)
                        }
                    } else if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
                        wv.setRendererPriorityPolicy(WebView.RENDERER_PRIORITY_BOUND, false)
                    }
                }
            }
        }
    )
}

@Composable
private fun OperaBottomDock(
    tabs: List<BrowserTab>,
    activeTab: BrowserTab,
    tabFavicons: Map<String, Bitmap>,
    tabTints: Map<String, Int>,
    omniboxText: String,
    omniboxFocused: Boolean,
    omniboxFocusRequester: FocusRequester,
    isBookmarked: Boolean,
    shieldActive: Boolean,
    blockedCount: Int,
    activeDownloadsCount: Int,
    isVpnConnected: Boolean,
    showOverflowMenu: Boolean,
    hideAllMode: Boolean = false,
    hideVideoPlayer: Boolean,
    videoPlayerActive: Boolean,
    dynamicTabWidth: Boolean = true,
    onSelectTab: (String) -> Unit,
    onCloseTab: (String) -> Unit,
    onNewTab: () -> Unit,
    onOpenVideoPlayer: () -> Unit,
    onOmniboxTextChange: (String) -> Unit,
    onOmniboxFocusChange: (Boolean) -> Unit,
    onOmniboxSubmit: () -> Unit,
    onClearOmnibox: () -> Unit,
    onShieldClick: () -> Unit,
    onSiteDataClick: () -> Unit,
    onBookmarkClick: () -> Unit,
    onTabsSheetClick: () -> Unit,
    onToggleMenu: (Boolean) -> Unit,
    onBack: () -> Unit,
    onForward: () -> Unit,
    onReloadOrStop: () -> Unit,
    onHome: () -> Unit,
    onOpenHistory: () -> Unit,
    onOpenDownloads: () -> Unit,
    onOpenLocalFile: () -> Unit,
    onOpenVpn: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenAdBlock: () -> Unit,
    onToggleDesktop: () -> Unit,
    onCopyUrl: () -> Unit,
    onShareUrl: () -> Unit
) {
    val visibleTabs = remember(tabs, hideAllMode) {
        if (hideAllMode) tabs.filterNot { it.isHome } else tabs
    }
    val listState = rememberLazyListState()
    LaunchedEffect(activeTab.id, visibleTabs.size) {
        val idx = visibleTabs.indexOfFirst { it.id == activeTab.id }
        if (idx >= 0) {
            runCatching { listState.animateScrollToItem(idx) }
        }
    }

    Surface(
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 6.dp,
        modifier = Modifier
            .fillMaxWidth()
            .imePadding()
    ) {
        Column(modifier = Modifier.navigationBarsPadding()) {
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant, thickness = 0.75.dp)

            // ROW 1: Slim Opera-like mini rounded-rectangle tab strip + pinned "+" new tab button
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 3.dp, bottom = 2.dp, start = 6.dp, end = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                BoxWithConstraints(modifier = Modifier.weight(1f)) {
                    val hasHomeTab = visibleTabs.any { it.isHome }
                    val regularCount = visibleTabs.count { !it.isHome }
                    val gap = 5.dp
                    val regularTabWidth: Dp = if (!dynamicTabWidth || regularCount <= 0) {
                        82.dp
                    } else {
                        val homeBlock = if (hasHomeTab) 41.dp + gap else 0.dp
                        val available = (maxWidth - homeBlock - gap - 0.5.dp).coerceAtLeast(41.dp)
                        val fittedWidth = (available - (gap * (regularCount - 1))) / regularCount
                        fittedWidth.coerceAtLeast(41.dp)
                    }

                    LazyRow(
                        state = listState,
                        horizontalArrangement = Arrangement.spacedBy(gap),
                        contentPadding = PaddingValues(end = gap),
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        items(visibleTabs, key = { it.id }) { tab ->
                            val isActive = !videoPlayerActive && tab.id == activeTab.id
                            val tintInt = tabTints[tab.id] ?: remember(tab.id) {
                                BrowserViewModel.fallbackTintFor(tab.id)
                            }
                            MiniTabPill(
                                tab = tab,
                                isActive = isActive,
                                favicon = tabFavicons[tab.id],
                                tintColor = Color(tintInt),
                                regularWidth = regularTabWidth,
                                onSelect = { onSelectTab(tab.id) },
                                onClose = { onCloseTab(tab.id) }
                            )
                        }
                    }
                }

                // Compact "+" New Tab button pinned at far right of tab strip
                Box(
                    modifier = Modifier
                        .size(36.dp)
                        .clip(CircleShape)
                        .clickable { onNewTab() }
                        .testTag("bottom_new_tab_button"),
                    contentAlignment = Alignment.Center
                ) {
                    Surface(
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                        modifier = Modifier.size(30.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Rounded.Add,
                                contentDescription = stringResource(R.string.cd_new_tab),
                                tint = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }

                // Permanent Video Player pill to the RIGHT of "+" — matches Xopener home tab dimensions (41x33dp)
                // and dark translucent interior with crisp red outer border and white play arrow.
                if (!hideVideoPlayer) {
                    val baseDark = MaterialTheme.colorScheme.surfaceContainerLowest
                    val redTint = MaterialTheme.colorScheme.primary
                    val cardBg = redTint.copy(alpha = if (videoPlayerActive) 0.34f else 0.17f).compositeOver(baseDark)
                    val borderColor = if (videoPlayerActive) {
                        redTint.copy(alpha = 0.85f)
                    } else {
                        redTint.copy(alpha = 0.55f)
                    }
                    Spacer(modifier = Modifier.width(4.dp))
                    Box(
                        modifier = Modifier
                            .width(41.dp)
                            .height(36.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Surface(
                            shape = RoundedCornerShape(9.dp),
                            color = cardBg,
                            border = BorderStroke(if (videoPlayerActive) 1.5.dp else 1.dp, borderColor),
                            modifier = Modifier
                                .width(41.dp)
                                .height(33.dp)
                                .clip(RoundedCornerShape(9.dp))
                                .clickable { onOpenVideoPlayer() }
                                .testTag("bottom_video_player_tab")
                        ) {
                            Box(
                                modifier = Modifier.fillMaxSize(),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.PlayArrow,
                                    contentDescription = stringResource(R.string.cd_video_player_tab),
                                    tint = Color.White,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    }
                }
            }

            // ROW 2: Slim Opera-style URL pill (Shield | URL | SiteData | Bookmark+) + Tabs + Home + More
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 6.dp, end = 2.dp, top = 1.dp, bottom = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Surface(
                    shape = RoundedCornerShape(19.dp),
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    border = BorderStroke(
                        width = if (omniboxFocused) 1.5.dp else 1.dp,
                        color = if (omniboxFocused) MaterialTheme.colorScheme.primary
                        else MaterialTheme.colorScheme.outlineVariant
                    ),
                    modifier = Modifier
                        .weight(1f)
                        .height(38.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxSize(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        // Shield button on left inside pill
                        Box(
                            modifier = Modifier
                                .width(34.dp)
                                .height(38.dp)
                                .clip(CircleShape)
                                .clickable { onShieldClick() }
                                .testTag("ad_shield_button"),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = if (shieldActive) Icons.Rounded.VerifiedUser
                                else Icons.Rounded.Shield,
                                contentDescription = stringResource(R.string.cd_ad_shield),
                                tint = if (shieldActive) Color(0xFF4ADE80)
                                else MaterialTheme.colorScheme.error,
                                modifier = Modifier.size(19.dp)
                            )
                            if (shieldActive && blockedCount > 0) {
                                Box(
                                    modifier = Modifier
                                        .align(Alignment.TopEnd)
                                        .padding(top = 4.dp, end = 2.dp)
                                        .clip(CircleShape)
                                        .background(MaterialTheme.colorScheme.primary)
                                        .padding(horizontal = 3.dp)
                                ) {
                                    Text(
                                        text = if (blockedCount > 99) "99+" else blockedCount.toString(),
                                        color = MaterialTheme.colorScheme.onPrimary,
                                        fontSize = 7.sp,
                                        fontWeight = FontWeight.Bold,
                                        lineHeight = 9.sp
                                    )
                                }
                            }
                        }

                        // Editable URL / Search field
                        Box(
                            modifier = Modifier.weight(1f),
                            contentAlignment = Alignment.CenterStart
                        ) {
                            if (omniboxText.isEmpty()) {
                                Text(
                                    text = stringResource(R.string.address_bar_placeholder),
                                    style = MaterialTheme.typography.bodyMedium.copy(fontSize = 13.sp),
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            BasicTextField(
                                value = omniboxText,
                                onValueChange = onOmniboxTextChange,
                                singleLine = true,
                                textStyle = MaterialTheme.typography.bodyMedium.copy(
                                    fontSize = 13.sp,
                                    color = MaterialTheme.colorScheme.onSurface
                                ),
                                cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                                keyboardOptions = KeyboardOptions(
                                    keyboardType = KeyboardType.Uri,
                                    imeAction = ImeAction.Go
                                ),
                                keyboardActions = KeyboardActions(
                                    onGo = { onOmniboxSubmit() }
                                ),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .focusRequester(omniboxFocusRequester)
                                    .onFocusChanged { onOmniboxFocusChange(it.isFocused) }
                                    .testTag("omnibox_input")
                            )
                        }

                        // Right inside pill: Clear when typing, otherwise Site Data (and Bookmark+ on web tabs)
                        if (omniboxFocused && omniboxText.isNotEmpty()) {
                            Box(
                                modifier = Modifier
                                    .width(34.dp)
                                    .height(38.dp)
                                    .clip(CircleShape)
                                    .clickable { onClearOmnibox() }
                                    .testTag("omnibox_clear_button"),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Close,
                                    contentDescription = stringResource(R.string.cd_clear_url),
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(17.dp)
                                )
                            }
                        } else {
                            Box(
                                modifier = Modifier
                                    .width(34.dp)
                                    .height(38.dp)
                                    .clip(CircleShape)
                                    .clickable { onSiteDataClick() }
                                    .testTag("site_data_button"),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Cookie,
                                    contentDescription = stringResource(R.string.cd_site_data),
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                            if (!hideAllMode && !activeTab.isHome && !activeTab.isNewTab) {
                                Box(
                                    modifier = Modifier
                                        .width(34.dp)
                                        .height(38.dp)
                                        .clip(CircleShape)
                                        .clickable { onBookmarkClick() }
                                        .testTag("bookmark_button"),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = if (isBookmarked) Icons.Rounded.Bookmark
                                        else Icons.Rounded.BookmarkAdd,
                                        contentDescription = stringResource(R.string.cd_bookmark),
                                        tint = if (isBookmarked) MaterialTheme.colorScheme.tertiary
                                        else MaterialTheme.colorScheme.onSurface,
                                        modifier = Modifier.size(19.dp)
                                    )
                                }
                            }
                        }
                    }
                }

                // Tab count badge [N] (excludes the permanent Xopener home tab)
                val regularTabCount = remember(tabs) { tabs.count { !it.isHome } }
                Box(
                    modifier = Modifier
                        .width(36.dp)
                        .height(38.dp)
                        .clip(CircleShape)
                        .clickable { onTabsSheetClick() }
                        .testTag("nav_tabs_button"),
                    contentAlignment = Alignment.Center
                ) {
                    Box(
                        modifier = Modifier
                            .size(21.dp)
                            .border(
                                width = 1.6.dp,
                                color = MaterialTheme.colorScheme.onSurface,
                                shape = RoundedCornerShape(5.dp)
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = if (regularTabCount > 99) "∞" else regularTabCount.toString(),
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontWeight = FontWeight.Bold,
                                fontSize = 10.sp
                            ),
                            color = MaterialTheme.colorScheme.onSurface,
                            textAlign = TextAlign.Center
                        )
                    }
                }

                // Dedicated Home (Xopener) button directly next to tab count badge
                Box(
                    modifier = Modifier
                        .width(36.dp)
                        .height(38.dp)
                        .clip(CircleShape)
                        .clickable { onHome() }
                        .testTag("nav_home_button"),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Home,
                        contentDescription = stringResource(R.string.cd_home),
                        tint = if (activeTab.isHome) MaterialTheme.colorScheme.primary
                        else MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.size(21.dp)
                    )
                }

                // More / Settings Menu
                Box {
                    Box(
                        modifier = Modifier
                            .width(34.dp)
                            .height(38.dp)
                            .clip(CircleShape)
                            .clickable { onToggleMenu(true) }
                            .testTag("nav_more_button"),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.MoreVert,
                            contentDescription = stringResource(R.string.cd_more_menu),
                            tint = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.size(21.dp)
                        )
                        if (isVpnConnected && !hideAllMode) {
                            Box(
                                modifier = Modifier
                                    .align(Alignment.TopEnd)
                                    .padding(top = 6.dp, end = 6.dp)
                                    .size(7.dp)
                                    .clip(CircleShape)
                                    .background(Color(0xFF4ADE80))
                            )
                        }
                    }

                    DropdownMenu(
                        expanded = showOverflowMenu,
                        onDismissRequest = { onToggleMenu(false) },
                        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh
                    ) {
                        // Exact requested order: VPN, Reklam Engelleyici, Geçmiş, Dosya Aç, İndirilenler, Ayarlar
                        if (!hideAllMode) {
                            DropdownMenuItem(
                                text = {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Text(stringResource(R.string.menu_vpn))
                                        if (isVpnConnected) {
                                            Box(
                                                modifier = Modifier
                                                    .size(8.dp)
                                                    .clip(CircleShape)
                                                    .background(Color(0xFF4ADE80))
                                            )
                                        }
                                    }
                                },
                                leadingIcon = {
                                    Icon(
                                        Icons.Rounded.VpnKey,
                                        contentDescription = null,
                                        tint = if (isVpnConnected) Color(0xFF4ADE80)
                                        else MaterialTheme.colorScheme.secondary
                                    )
                                },
                                onClick = onOpenVpn
                            )
                        }
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.menu_ad_block)) },
                            leadingIcon = {
                                Icon(
                                    Icons.Rounded.Shield,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.secondary
                                )
                            },
                            onClick = onOpenAdBlock
                        )
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.menu_history)) },
                            leadingIcon = {
                                Icon(
                                    Icons.Rounded.History,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary
                                )
                            },
                            onClick = onOpenHistory
                        )
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.menu_open_local_file)) },
                            leadingIcon = {
                                Icon(
                                    Icons.Rounded.FolderOpen,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.tertiary
                                )
                            },
                            onClick = onOpenLocalFile
                        )
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.menu_downloads)) },
                            leadingIcon = {
                                Icon(
                                    Icons.Rounded.Download,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary
                                )
                            },
                            onClick = onOpenDownloads
                        )
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.menu_settings)) },
                            leadingIcon = {
                                Icon(
                                    Icons.Rounded.Settings,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary
                                )
                            },
                            onClick = onOpenSettings
                        )
                        if (!activeTab.isHome && !activeTab.isNewTab) {
                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        stringResource(R.string.menu_desktop_site) +
                                            if (activeTab.isDesktopMode) " ✓" else ""
                                    )
                                },
                                leadingIcon = {
                                    Icon(Icons.Rounded.DesktopWindows, contentDescription = null)
                                },
                                onClick = onToggleDesktop
                            )
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.menu_copy_url)) },
                                leadingIcon = {
                                    Icon(Icons.Rounded.ContentCopy, contentDescription = null)
                                },
                                onClick = onCopyUrl
                            )
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.menu_share)) },
                                leadingIcon = {
                                    Icon(Icons.Rounded.Share, contentDescription = null)
                                },
                                onClick = onShareUrl
                            )
                        }
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                        // Bottom row: Back | Forward | Reload side-by-side left-to-right
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 8.dp, vertical = 2.dp),
                            horizontalArrangement = Arrangement.SpaceEvenly,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            val canBack = activeTab.canGoBack || !activeTab.isHome
                            val canForward = activeTab.canGoForward
                            val canReload = !activeTab.isNewTab
                            IconButton(
                                onClick = onBack,
                                enabled = canBack,
                                modifier = Modifier.testTag("menu_back_button")
                            ) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                                    contentDescription = stringResource(R.string.cd_back),
                                    tint = if (canBack) MaterialTheme.colorScheme.onSurface
                                    else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.35f)
                                )
                            }
                            IconButton(
                                onClick = onForward,
                                enabled = canForward,
                                modifier = Modifier.testTag("menu_forward_button")
                            ) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Rounded.ArrowForward,
                                    contentDescription = stringResource(R.string.cd_forward),
                                    tint = if (canForward) MaterialTheme.colorScheme.onSurface
                                    else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.35f)
                                )
                            }
                            IconButton(
                                onClick = onReloadOrStop,
                                enabled = canReload,
                                modifier = Modifier.testTag("menu_reload_button")
                            ) {
                                Icon(
                                    imageVector = if (activeTab.isLoading) Icons.Rounded.Close else Icons.Rounded.Refresh,
                                    contentDescription = stringResource(
                                        if (activeTab.isLoading) R.string.cd_stop else R.string.cd_reload
                                    ),
                                    tint = if (canReload) MaterialTheme.colorScheme.onSurface
                                    else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.35f)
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
private fun MiniTabPill(
    tab: BrowserTab,
    isActive: Boolean,
    favicon: Bitmap?,
    tintColor: Color,
    regularWidth: Dp = 82.dp,
    onSelect: () -> Unit,
    onClose: () -> Unit
) {
    val baseDark = MaterialTheme.colorScheme.surfaceContainerLowest
    val effectiveTint = if (tab.isHome) MaterialTheme.colorScheme.primary else tintColor
    // Subtle, dark, translucent-style per-tab tint; home tab follows active theme like Video Player pill
    val cardBg = effectiveTint.copy(alpha = if (isActive) 0.34f else 0.17f).compositeOver(baseDark)
    val borderColor = if (isActive) {
        effectiveTint.copy(alpha = 0.85f)
    } else if (tab.isHome) {
        effectiveTint.copy(alpha = 0.55f)
    } else {
        effectiveTint.copy(alpha = 0.34f)
    }

    val label = remember(tab.title, tab.url, tab.isHome, tab.isNewTab) {
        when {
            tab.isHome -> "Xopener"
            tab.isNewTab -> "Yeni"
            else -> tab.title.ifBlank {
                runCatching { Uri.parse(tab.url).host?.removePrefix("www.") }.getOrNull() ?: "Sekme"
            }
        }
    }

    // Permanent Xopener home tab: exact same 33dp height, 41dp width, icon-only
    val pillWidth = if (tab.isHome) 41.dp else regularWidth
    val isUltraCompact = !tab.isHome && pillWidth <= 50.dp
    val pillHeight = 33.dp
    val wrapperHeight = 36.dp

    Box(
        modifier = Modifier
            .width(pillWidth)
            .height(wrapperHeight),
        contentAlignment = Alignment.Center
    ) {
        Surface(
            shape = RoundedCornerShape(9.dp),
            color = cardBg,
            border = BorderStroke(if (isActive) 1.5.dp else 1.dp, borderColor),
            modifier = Modifier
                .width(pillWidth)
                .height(pillHeight)
                .clip(RoundedCornerShape(9.dp))
                .clickable { onSelect() }
                .testTag("bottom_tab_${tab.id}")
        ) {
            if (tab.isHome) {
                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Home,
                        contentDescription = stringResource(R.string.cd_home),
                        tint = if (isActive) MaterialTheme.colorScheme.primary
                        else MaterialTheme.colorScheme.primary.copy(alpha = 0.85f),
                        modifier = Modifier.size(18.dp)
                    )
                }
            } else {
                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(
                            start = if (isUltraCompact) 4.dp else 6.dp,
                            end = if (isActive && !isUltraCompact) 20.dp else if (isActive) 15.dp else 4.dp
                        ),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = if (isUltraCompact && !isActive) Arrangement.Center else Arrangement.spacedBy(3.dp)
                ) {
                    when {
                        tab.isAudioPlaying -> {
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.VolumeUp,
                                contentDescription = stringResource(R.string.cd_audio_playing),
                                tint = Color(0xFF4ADE80),
                                modifier = Modifier.size(14.dp)
                            )
                        }
                        favicon != null -> {
                            val imageBitmap = remember(favicon) { favicon.asImageBitmap() }
                            Image(
                                bitmap = imageBitmap,
                                contentDescription = null,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier
                                    .size(13.dp)
                                    .clip(RoundedCornerShape(3.dp))
                            )
                        }
                        else -> {
                            Icon(
                                imageVector = Icons.Rounded.Language,
                                contentDescription = null,
                                tint = tintColor.copy(alpha = 0.9f),
                                modifier = Modifier.size(13.dp)
                            )
                        }
                    }

                    if (!isUltraCompact) {
                        Text(
                            text = label,
                            style = MaterialTheme.typography.labelLarge.copy(
                                fontSize = 11.sp,
                                fontWeight = if (isActive) FontWeight.SemiBold else FontWeight.Medium
                            ),
                            color = when {
                                isActive -> MaterialTheme.colorScheme.onSurface
                                tab.isSleeping -> MaterialTheme.colorScheme.onSurface.copy(alpha = 0.55f)
                                else -> MaterialTheme.colorScheme.onSurface.copy(alpha = 0.82f)
                            },
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }
        }

        // Show close "×" ONLY on the currently active non-home tab
        if (isActive && !tab.isHome) {
            Box(
                modifier = Modifier
                    .align(Alignment.CenterEnd)
                    .width(22.dp)
                    .height(wrapperHeight)
                    .clip(RoundedCornerShape(topEnd = 9.dp, bottomEnd = 9.dp))
                    .clickable { onClose() }
                    .testTag("bottom_tab_close_${tab.id}"),
                contentAlignment = Alignment.CenterEnd
            ) {
                Icon(
                    imageVector = Icons.Rounded.Close,
                    contentDescription = stringResource(R.string.cd_close_tab),
                    tint = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.88f),
                    modifier = Modifier
                        .padding(end = 6.dp)
                        .size(12.dp)
                )
            }
        }
    }
}
