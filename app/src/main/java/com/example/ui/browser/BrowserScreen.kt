package com.example.ui.browser

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.view.View
import android.view.ViewGroup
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
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.LightMode
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.data.BrowserTab
import com.example.data.SiteDataManager
import kotlinx.coroutines.launch

@Composable
fun BrowserScreen(
    viewModel: BrowserViewModel,
    onOpenTxtPicker: () -> Unit,
    onOpenHtmlPicker: () -> Unit,
    onCreateTxtFile: () -> Unit,
    onSaveCopyRequest: (String) -> Unit
) {
    val context = LocalContext.current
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
    val autoUpdateProviders by viewModel.autoUpdateProviders.collectAsStateWithLifecycle()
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

    val activeTab = remember(tabs, activeTabId) {
        tabs.firstOrNull { it.id == activeTabId } ?: tabs.first()
    }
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

    // Switching or closing tabs always closes omnibox focus & keyboard and refreshes address immediately
    LaunchedEffect(activeTab.id) {
        clearOmniboxFocus()
        omniboxText = formatTabAddress(activeTab)
    }

    // Update omnibox display when page URL updates and user is not editing
    LaunchedEffect(activeTab.url, activeTab.isHome, activeTab.isNewTab, omniboxFocused) {
        if (!omniboxFocused) {
            omniboxText = formatTabAddress(activeTab)
        }
    }

    // Apply independent website dark mode dynamically across all active WebViews
    LaunchedEffect(webDarkMode) {
        webViews.values.forEach { wv ->
            BrowserViewModel.applyDarkModeToWebView(wv, webDarkMode)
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
                is BrowserUiEvent.ReloadTab -> webViews[event.tabId]?.reload()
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
            }
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            webViews.values.forEach { it.destroy() }
            webViews.clear()
        }
    }

    BackHandler(enabled = !showSettingsScreen && (activeTab.canGoBack || !activeTab.isHome)) {
        viewModel.triggerBack()
    }

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        containerColor = MaterialTheme.colorScheme.background,
        snackbarHost = { SnackbarHost(snackbarHostState) },
        bottomBar = {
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
                showOverflowMenu = showOverflowMenu,
                onSelectTab = {
                    clearOmniboxFocus()
                    viewModel.selectTab(it)
                },
                onCloseTab = {
                    clearOmniboxFocus()
                    viewModel.closeTab(it)
                },
                onNewTab = {
                    clearOmniboxFocus()
                    viewModel.openBlankNewTab()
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
                    viewModel.openBookmarkSheetForCurrentTab()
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
                    viewModel.openHomeTab()
                },
                onOpenHistory = {
                    showOverflowMenu = false
                    clearOmniboxFocus()
                    viewModel.setShowHistorySheet(true)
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
                        val send = Intent(Intent.ACTION_SEND).apply {
                            type = "text/plain"
                            putExtra(Intent.EXTRA_SUBJECT, activeTab.title)
                            putExtra(Intent.EXTRA_TEXT, activeTab.url)
                        }
                        context.startActivity(Intent.createChooser(send, activeTab.title))
                    }
                },
                onOpenExternal = {
                    showOverflowMenu = false
                    if (!activeTab.isHome && !activeTab.isNewTab) {
                        runCatching {
                            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(activeTab.url)))
                        }
                    }
                },
                onClearCache = {
                    showOverflowMenu = false
                    viewModel.clearCache()
                }
            )
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(bottom = innerPadding.calculateBottomPadding())
                .background(MaterialTheme.colorScheme.background)
                .statusBarsPadding()
        ) {
            // Live WebViews for non-blank tabs
            WebViewContainerHost(
                tabs = tabs.filterNot { it.isNewTab },
                activeTabId = if (activeTab.isNewTab) "" else activeTab.id,
                webViews = webViews,
                darkMode = webDarkMode,
                viewModel = viewModel,
                onMessage = { msg -> viewModel.showMessage(msg) }
            )

            // Blank New Tab quick-start view
            if (activeTab.isNewTab) {
                NewTabView(
                    onOpenXopenerHome = { viewModel.openHomeTab() },
                    onFocusOmnibox = {
                        omniboxText = ""
                        runCatching { omniboxFocusRequester.requestFocus() }
                        keyboardController?.show()
                    }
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
        AdBlockSheet(
            settings = adBlockSettings,
            stats = adBlockStats,
            currentHost = currentHost,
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
            tabs = tabs,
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
        val knownHosts = remember(tabs, history) {
            (tabs.mapNotNull { SiteDataManager.extractHost(it.url) } +
                history.mapNotNull { SiteDataManager.extractHost(it.url) }).distinct()
        }
        SiteDataSheet(
            activeUrl = if (activeTab.isHome || activeTab.isNewTab) null else activeTab.url,
            knownHosts = knownHosts,
            onDismiss = { viewModel.setShowSiteDataSheet(false) },
            onSiteCleared = { host ->
                viewModel.reloadTabsMatchingHost(host)
                viewModel.showMessage(context.getString(R.string.site_data_cleared_toast, host))
            },
            onAllCleared = {
                viewModel.showMessage(context.getString(R.string.site_data_all_cleared_toast))
            }
        )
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
            }
        )
    }

    if (showSettingsScreen) {
        SettingsScreen(
            darkMode = darkMode,
            webDarkMode = webDarkMode,
            alwaysHttps = alwaysHttps,
            bypassCopyRestrictions = bypassCopyRestrictions,
            rememberSession = rememberSession,
            autoUpdateProviders = autoUpdateProviders,
            adBlockSettings = adBlockSettings,
            builtInDomainCount = viewModel.adBlocker.getBuiltInDomainCount(),
            providers = adBlockProviders,
            providerLoading = providerLoading,
            htmlInfo = htmlInfo,
            txtFileName = syncInfo.fileName,
            onClose = { viewModel.setShowSettingsScreen(false) },
            onToggleDarkMode = { viewModel.toggleDarkMode() },
            onToggleWebDarkMode = { viewModel.setWebDarkMode(it) },
            onToggleAlwaysHttps = { viewModel.setAlwaysHttps(it) },
            onToggleBypassCopy = { viewModel.setBypassCopyRestrictions(it) },
            onToggleRememberSession = { viewModel.setRememberSession(it) },
            onToggleAutoUpdateProviders = { viewModel.setAutoUpdateProviders(it) },
            onToggleAdBlock = { viewModel.setAdBlockEnabled(it) },
            onToggleCosmetic = { viewModel.setCosmeticFilterEnabled(it) },
            onTogglePopup = { viewModel.setPopupBlockEnabled(it) },
            onAddProvider = { url, name -> viewModel.addAdBlockProvider(url, name) },
            onToggleProvider = { id, enabled -> viewModel.toggleAdBlockProvider(id, enabled) },
            onRefreshProvider = { provider -> viewModel.refreshAdBlockProvider(provider) },
            onRefreshAllProviders = { viewModel.refreshAllAdBlockProviders() },
            onRemoveProvider = { id -> viewModel.removeAdBlockProvider(id) },
            onOpenHtmlSettings = { viewModel.setShowHtmlSheet(true) },
            onOpenTxtSettings = { viewModel.setShowSyncSheet(true) },
            onClearHistoryAndCache = { viewModel.clearCache() }
        )
    }
}

@Composable
private fun WebViewContainerHost(
    tabs: List<BrowserTab>,
    activeTabId: String,
    webViews: MutableMap<String, WebView>,
    darkMode: Boolean,
    viewModel: BrowserViewModel,
    onMessage: (String) -> Unit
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
            val currentTabIds = tabs.map { it.id }.toSet()

            val closedIds = webViews.keys.filterNot { it in currentTabIds }
            closedIds.forEach { id ->
                webViews.remove(id)?.let { wv ->
                    container.removeView(wv)
                    wv.destroy()
                }
            }

            tabs.forEach { tab ->
                val wv = webViews.getOrPut(tab.id) {
                    val created = createConfiguredWebView(
                        context = container.context,
                        tab = tab,
                        viewModel = viewModel,
                        darkMode = darkMode,
                        onMessage = onMessage
                    )
                    container.addView(
                        created,
                        FrameLayout.LayoutParams(
                            FrameLayout.LayoutParams.MATCH_PARENT,
                            FrameLayout.LayoutParams.MATCH_PARENT
                        )
                    )
                    created
                }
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
                wv.isFocusable = shouldBeVisible
                wv.isFocusableInTouchMode = shouldBeVisible
                wv.importantForAccessibility = if (shouldBeVisible) {
                    View.IMPORTANT_FOR_ACCESSIBILITY_AUTO
                } else {
                    View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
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
    showOverflowMenu: Boolean,
    onSelectTab: (String) -> Unit,
    onCloseTab: (String) -> Unit,
    onNewTab: () -> Unit,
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
    onOpenSettings: () -> Unit,
    onOpenAdBlock: () -> Unit,
    onToggleDesktop: () -> Unit,
    onCopyUrl: () -> Unit,
    onShareUrl: () -> Unit,
    onOpenExternal: () -> Unit,
    onClearCache: () -> Unit
) {
    val listState = rememberLazyListState()
    LaunchedEffect(activeTab.id, tabs.size) {
        val idx = tabs.indexOfFirst { it.id == activeTab.id }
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
                LazyRow(
                    state = listState,
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                    contentPadding = PaddingValues(end = 5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.weight(1f)
                ) {
                    items(tabs, key = { it.id }) { tab ->
                        val isActive = tab.id == activeTab.id
                        val tintInt = tabTints[tab.id] ?: android.graphics.Color.rgb(98, 114, 224)
                        MiniTabPill(
                            tab = tab,
                            isActive = isActive,
                            favicon = tabFavicons[tab.id],
                            tintColor = Color(tintInt),
                            onSelect = { onSelectTab(tab.id) },
                            onClose = { onCloseTab(tab.id) }
                        )
                    }
                }

                // Compact "+" New Tab button pinned at far right of tab strip
                Box(
                    modifier = Modifier
                        .size(32.dp)
                        .clip(CircleShape)
                        .clickable { onNewTab() }
                        .testTag("bottom_new_tab_button"),
                    contentAlignment = Alignment.Center
                ) {
                    Surface(
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                        modifier = Modifier.size(28.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Rounded.Add,
                                contentDescription = stringResource(R.string.cd_new_tab),
                                tint = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.size(17.dp)
                            )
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
                            if (!activeTab.isHome && !activeTab.isNewTab) {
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

                // Tab count badge [N]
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
                            text = if (tabs.size > 99) "∞" else tabs.size.toString(),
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
                    }

                    DropdownMenu(
                        expanded = showOverflowMenu,
                        onDismissRequest = { onToggleMenu(false) },
                        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh
                    ) {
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
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.menu_open_external)) },
                                leadingIcon = {
                                    Icon(Icons.AutoMirrored.Rounded.OpenInNew, contentDescription = null)
                                },
                                onClick = onOpenExternal
                            )
                        }
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.menu_clear_cache_and_history)) },
                            leadingIcon = {
                                Icon(Icons.Rounded.DeleteSweep, contentDescription = null)
                            },
                            onClick = onClearCache
                        )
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
    onSelect: () -> Unit,
    onClose: () -> Unit
) {
    val baseDark = MaterialTheme.colorScheme.surfaceContainerLowest
    // Subtle, dark, translucent-style per-tab tint so adjacent tabs stay visually distinct
    val cardBg = tintColor.copy(alpha = if (isActive) 0.34f else 0.17f).compositeOver(baseDark)
    val borderColor = if (isActive) {
        tintColor.copy(alpha = 0.85f)
    } else {
        tintColor.copy(alpha = 0.34f)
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

    // Fixed uniform sleek rectangle size (72dp = 2/3 of previous 108dp) for ALL tabs
    Box(
        modifier = Modifier
            .width(72.dp)
            .height(32.dp),
        contentAlignment = Alignment.Center
    ) {
        Surface(
            shape = RoundedCornerShape(8.dp),
            color = cardBg,
            border = BorderStroke(if (isActive) 1.4.dp else 1.dp, borderColor),
            modifier = Modifier
                .width(72.dp)
                .height(29.dp)
                .clip(RoundedCornerShape(8.dp))
                .clickable { onSelect() }
                .testTag("bottom_tab_${tab.id}")
        ) {
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(
                        start = 6.dp,
                        end = if (isActive && !tab.isHome) 20.dp else 6.dp
                    ),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                when {
                    tab.isHome -> {
                        Icon(
                            imageVector = Icons.Rounded.Home,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(13.dp)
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

                if (tab.isAudioPlaying) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.VolumeUp,
                        contentDescription = stringResource(R.string.cd_audio_playing),
                        tint = Color(0xFF4ADE80),
                        modifier = Modifier.size(11.dp)
                    )
                }

                Text(
                    text = label,
                    style = MaterialTheme.typography.labelLarge.copy(
                        fontSize = 10.5.sp,
                        fontWeight = if (isActive) FontWeight.SemiBold else FontWeight.Medium
                    ),
                    color = if (isActive) MaterialTheme.colorScheme.onSurface
                    else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.80f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
            }
        }

        // Show close "×" ONLY on the currently active non-home tab
        if (isActive && !tab.isHome) {
            Box(
                modifier = Modifier
                    .align(Alignment.CenterEnd)
                    .width(22.dp)
                    .height(32.dp)
                    .clip(RoundedCornerShape(topEnd = 8.dp, bottomEnd = 8.dp))
                    .clickable { onClose() }
                    .testTag("bottom_tab_close_${tab.id}"),
                contentAlignment = Alignment.CenterEnd
            ) {
                Icon(
                    imageVector = Icons.Rounded.Close,
                    contentDescription = stringResource(R.string.cd_close_tab),
                    tint = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.85f),
                    modifier = Modifier
                        .padding(end = 6.dp)
                        .size(12.dp)
                )
            }
        }
    }
}
