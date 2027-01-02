package com.example.ui.browser

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Color
import android.net.Uri
import android.webkit.WebView
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.R
import com.example.adblock.AdBlockerEngine
import com.example.data.AdBlockProvider
import com.example.data.AdBlockSettings
import com.example.data.AdBlockStats
import com.example.data.BrowserTab
import com.example.data.CustomHtmlInfo
import com.example.data.HistoryEntry
import com.example.data.HtmlBridgeMapping
import com.example.data.PendingWebPermissionPrompt
import com.example.data.SitePermissionDecision
import com.example.data.SitePermissionType
import com.example.data.SiteVpnMode
import com.example.data.SyncInfo
import com.example.data.WebContextMenuState
import com.example.data.XOPENER_HOME_URL
import com.example.data.XOPENER_ORIGIN
import com.example.data.XopenerBackupManager
import com.example.data.XopenerDocument
import com.example.data.XopenerHtmlManager
import com.example.data.XopenerLink
import com.example.data.XopenerRepository
import com.example.data.XopenerTxtCodec
import com.example.downloads.DetectedMedia
import com.example.downloads.DownloadBackend
import com.example.downloads.DownloadRecord
import com.example.downloads.LocalViewerTarget
import com.example.downloads.MediaStreamDetector
import com.example.downloads.MediaStreamType
import com.example.downloads.PendingDownloadRequest
import com.example.downloads.XopenerDownloadManager
import com.example.vpn.PendingVpnImport
import com.example.vpn.VpnConnectionState
import com.example.vpn.WireGuardUiState
import com.example.vpn.WireGuardVpnManager
import android.content.Intent
import android.content.pm.PackageManager
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import android.util.Base64
import android.webkit.CookieManager
import android.webkit.GeolocationPermissions
import android.webkit.MimeTypeMap
import android.webkit.PermissionRequest
import androidx.core.content.ContextCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.io.InputStream
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.util.Locale
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.abs

sealed interface BrowserUiEvent {
    data class ShowMessage(val message: String) : BrowserUiEvent
    data class ShowUndoCloseTab(val message: String) : BrowserUiEvent
    data object RequestOpenTxtPicker : BrowserUiEvent
    data object RequestCreateTxtFile : BrowserUiEvent
    data object RequestOpenHtmlPicker : BrowserUiEvent
    data class RequestSaveCopy(val plainText: String, val encrypted: Boolean, val suggestedName: String) : BrowserUiEvent
    data class NavigateTab(val tabId: String, val url: String) : BrowserUiEvent
    data class ReloadTab(val tabId: String, val fallbackUrl: String? = null) : BrowserUiEvent
    data class StopTab(val tabId: String) : BrowserUiEvent
    data class GoBackTab(val tabId: String) : BrowserUiEvent
    data class GoForwardTab(val tabId: String) : BrowserUiEvent
    data class ToggleDesktopTab(val tabId: String, val enabled: Boolean) : BrowserUiEvent
    data class PushDataToXopener(val jsCall: String) : BrowserUiEvent
    data object ClearWebCache : BrowserUiEvent
    data object FocusOmnibox : BrowserUiEvent
    data class ShowDownloadStarted(val title: String) : BrowserUiEvent
    data object RequestOpenLocalFile : BrowserUiEvent
    data object RequestImportVpnConfig : BrowserUiEvent
    data object RequestNotificationPermission : BrowserUiEvent
    data object RequestVpnConnectPermission : BrowserUiEvent
    data object RequestPickDefaultDownloadFolder : BrowserUiEvent
    data object RequestPickPerDownloadFolder : BrowserUiEvent
    data object RequestPickVideoDownloadFolder : BrowserUiEvent
    data object RequestPickVideoPlayerFolder : BrowserUiEvent
    data class RequestAndroidPermissions(val permissions: List<String>) : BrowserUiEvent
    data object RequestExportSettingsBackup : BrowserUiEvent
    data object RequestImportSettingsBackup : BrowserUiEvent
}

private data class ClosedTabRecord(
    val tab: BrowserTab,
    val index: Int,
    val tintColor: Int?
)

data class BookmarkDialogState(
    val existingLink: XopenerLink?,
    val initialName: String,
    val initialUrl: String,
    val initialSite: String,
    val initialCatalogId: String?
)

class BrowserViewModel(application: Application) : AndroidViewModel(application) {
    val repository = XopenerRepository(application)
    val htmlManager = XopenerHtmlManager(application)
    val adBlocker = AdBlockerEngine(repository.getTotalBlockedPersisted())
    val downloadManager = XopenerDownloadManager(application)
    val vpnManager = WireGuardVpnManager.getInstance(application)
    private val localHtmlDir = File(application.cacheDir, "opened_html").apply { mkdirs() }
    private val localHtmlFiles = ConcurrentHashMap<String, File>()

    private val homeTab = BrowserTab(
        id = HOME_TAB_ID,
        url = XOPENER_HOME_URL,
        title = "Xopener",
        isHome = true
    )

    private val _tabs = MutableStateFlow(listOf(homeTab))
    val tabs: StateFlow<List<BrowserTab>> = _tabs.asStateFlow()

    private val _activeTabId = MutableStateFlow(HOME_TAB_ID)
    val activeTabId: StateFlow<String> = _activeTabId.asStateFlow()

    private val _tabFavicons = MutableStateFlow<Map<String, Bitmap>>(emptyMap())
    val tabFavicons: StateFlow<Map<String, Bitmap>> = _tabFavicons.asStateFlow()

    private val _tabTints = MutableStateFlow<Map<String, Int>>(emptyMap())
    val tabTints: StateFlow<Map<String, Int>> = _tabTints.asStateFlow()

    val document: StateFlow<XopenerDocument> = repository.document
    val syncInfo: StateFlow<SyncInfo> = repository.syncInfo
    val htmlInfo: StateFlow<CustomHtmlInfo> = htmlManager.htmlInfo
    val bridgeMapping: StateFlow<HtmlBridgeMapping> = htmlManager.bridgeMapping
    val history: StateFlow<List<HistoryEntry>> = repository.history
    val darkMode: StateFlow<Boolean> = repository.darkMode
    val webDarkMode: StateFlow<Boolean> = repository.webDarkMode
    val alwaysHttps: StateFlow<Boolean> = repository.alwaysHttps
    val bypassCopyRestrictions: StateFlow<Boolean> = repository.bypassCopyRestrictions
    val rememberSession: StateFlow<Boolean> = repository.rememberSession
    val pauseHistory: StateFlow<Boolean> = repository.pauseHistory
    val autoUpdateProviders: StateFlow<Boolean> = repository.autoUpdateProviders
    val blockAutoNewTabs: StateFlow<Boolean> = repository.blockAutoNewTabs
    val dynamicTabWidth: StateFlow<Boolean> = repository.dynamicTabWidth
    val accentColorHex: StateFlow<String> = repository.accentColorHex
    val siteVpnModes: StateFlow<Map<String, SiteVpnMode>> = repository.siteVpnModes
    val adBlockSettings: StateFlow<AdBlockSettings> = repository.adBlockSettings
    val adBlockProviders: StateFlow<List<AdBlockProvider>> = repository.adBlockProviders

    private val _providerLoading = MutableStateFlow(false)
    val providerLoading: StateFlow<Boolean> = _providerLoading.asStateFlow()

    private val _adBlockStats = MutableStateFlow(
        AdBlockStats(totalBlockedCount = adBlocker.getTotalBlocked())
    )
    val adBlockStats: StateFlow<AdBlockStats> = _adBlockStats.asStateFlow()

    private val _bookmarkSheet = MutableStateFlow<BookmarkDialogState?>(null)
    val bookmarkSheet: StateFlow<BookmarkDialogState?> = _bookmarkSheet.asStateFlow()

    private val _contextMenuState = MutableStateFlow<WebContextMenuState?>(null)
    val contextMenuState: StateFlow<WebContextMenuState?> = _contextMenuState.asStateFlow()

    private val _showAdBlockSheet = MutableStateFlow(false)
    val showAdBlockSheet: StateFlow<Boolean> = _showAdBlockSheet.asStateFlow()

    private val _showSyncSheet = MutableStateFlow(false)
    val showSyncSheet: StateFlow<Boolean> = _showSyncSheet.asStateFlow()

    private val _showHtmlSheet = MutableStateFlow(false)
    val showHtmlSheet: StateFlow<Boolean> = _showHtmlSheet.asStateFlow()

    private val _showTabsSheet = MutableStateFlow(false)
    val showTabsSheet: StateFlow<Boolean> = _showTabsSheet.asStateFlow()

    private val _showHistorySheet = MutableStateFlow(false)
    val showHistorySheet: StateFlow<Boolean> = _showHistorySheet.asStateFlow()

    private val _showSiteDataSheet = MutableStateFlow(false)
    val showSiteDataSheet: StateFlow<Boolean> = _showSiteDataSheet.asStateFlow()

    private val _showSettingsScreen = MutableStateFlow(false)
    val showSettingsScreen: StateFlow<Boolean> = _showSettingsScreen.asStateFlow()

    val downloads: StateFlow<List<DownloadRecord>> = downloadManager.downloads
    val vpnState: StateFlow<WireGuardUiState> = vpnManager.uiState

    private val _detectedMediaByTab = MutableStateFlow<Map<String, List<DetectedMedia>>>(emptyMap())
    val detectedMediaByTab: StateFlow<Map<String, List<DetectedMedia>>> = _detectedMediaByTab.asStateFlow()

    private val _showDownloadsScreen = MutableStateFlow(false)
    val showDownloadsScreen: StateFlow<Boolean> = _showDownloadsScreen.asStateFlow()

    private val _showDetectedMediaSheet = MutableStateFlow(false)
    val showDetectedMediaSheet: StateFlow<Boolean> = _showDetectedMediaSheet.asStateFlow()

    private val _showVpnSheet = MutableStateFlow(false)
    val showVpnSheet: StateFlow<Boolean> = _showVpnSheet.asStateFlow()

    private val _localViewerTarget = MutableStateFlow<LocalViewerTarget?>(null)
    val localViewerTarget: StateFlow<LocalViewerTarget?> = _localViewerTarget.asStateFlow()

    val hideVideoDetector: StateFlow<Boolean> = repository.hideVideoDetector
    val hideVideoPlayer: StateFlow<Boolean> = repository.hideVideoPlayer
    val hideAllMode: StateFlow<Boolean> = repository.hideAllMode
    val askBeforeDownload: StateFlow<Boolean> = repository.askBeforeDownload
    val defaultDownloadTreeUri: StateFlow<String?> = repository.defaultDownloadTreeUri
    val defaultDownloadFolderName: StateFlow<String> = repository.defaultDownloadFolderName
    val videoDownloadTreeUri: StateFlow<String?> = repository.videoDownloadTreeUri
    val videoDownloadFolderName: StateFlow<String> = repository.videoDownloadFolderName
    val videoDisplaySettings: StateFlow<com.example.data.VideoDisplaySettings> = repository.videoDisplaySettings
    val shortsDisplaySettings: StateFlow<com.example.data.VideoDisplaySettings> = repository.shortsDisplaySettings
    val videoPlayerFolderUri: StateFlow<String?> = repository.videoPlayerFolderUri
    val videoPlayerFolderName: StateFlow<String> = repository.videoPlayerFolderName

    private val _showHiddenPrivacyScreen = MutableStateFlow(false)
    val showHiddenPrivacyScreen: StateFlow<Boolean> = _showHiddenPrivacyScreen.asStateFlow()

    fun isVideoDetectorEffectivelyHidden(): Boolean =
        repository.hideVideoDetector.value

    fun isVideoPlayerEffectivelyHidden(): Boolean =
        repository.hideAllMode.value || repository.hideVideoPlayer.value

    private val _pendingDownload = MutableStateFlow<PendingDownloadRequest?>(null)
    val pendingDownload: StateFlow<PendingDownloadRequest?> = _pendingDownload.asStateFlow()

    private val _pendingVpnImport = MutableStateFlow<PendingVpnImport?>(null)
    val pendingVpnImport: StateFlow<PendingVpnImport?> = _pendingVpnImport.asStateFlow()

    private val _videoPlayerActive = MutableStateFlow(false)
    val videoPlayerActive: StateFlow<Boolean> = _videoPlayerActive.asStateFlow()

    private val _videoPlayerItems = MutableStateFlow<List<GalleryVideoItem>>(emptyList())
    val videoPlayerItems: StateFlow<List<GalleryVideoItem>> = _videoPlayerItems.asStateFlow()

    private val _videoPlayerWatchedKeys = MutableStateFlow<Set<String>>(emptySet())
    val videoPlayerWatchedKeys: StateFlow<Set<String>> = _videoPlayerWatchedKeys.asStateFlow()

    private val _videoPlayerLoading = MutableStateFlow(false)
    val videoPlayerLoading: StateFlow<Boolean> = _videoPlayerLoading.asStateFlow()

    private val _videoShortsVersion = MutableStateFlow(0)
    val videoShortsVersion: StateFlow<Int> = _videoShortsVersion.asStateFlow()

    private val _showShortsPlayer = MutableStateFlow(false)
    val showShortsPlayer: StateFlow<Boolean> = _showShortsPlayer.asStateFlow()

    private val _showVideoDisplaySettings = MutableStateFlow(false)
    val showVideoDisplaySettings: StateFlow<Boolean> = _showVideoDisplaySettings.asStateFlow()

    private val _pendingWebPermissionPrompt = MutableStateFlow<PendingWebPermissionPrompt?>(null)
    val pendingWebPermissionPrompt: StateFlow<PendingWebPermissionPrompt?> = _pendingWebPermissionPrompt.asStateFlow()

    private val _sitePermissionVersion = MutableStateFlow(0)
    val sitePermissionVersion: StateFlow<Int> = _sitePermissionVersion.asStateFlow()

    private val _popupWebView = MutableStateFlow<WebView?>(null)
    val popupWebView: StateFlow<WebView?> = _popupWebView.asStateFlow()

    private var pendingPermissionRequest: PermissionRequest? = null
    private var pendingPermissionHost: String? = null
    private var pendingPermissionTypes: List<SitePermissionType> = emptyList()
    private var pendingGeoOrigin: String? = null
    private var pendingGeoHost: String? = null
    private var pendingGeoCallback: GeolocationPermissions.Callback? = null
    private var pendingOsPermissionCallback: ((Map<String, Boolean>) -> Unit)? = null

    // Tracks previously active tabs so pressing Back returns to the prior site without closing the current tab
    private val tabHistoryStack = ArrayDeque<String>()

    // Tracks recently closed tabs so the user can undo closing a tab or closing other tabs
    private val closedTabsStack = ArrayDeque<List<ClosedTabRecord>>()

    private val _canUndoClosedTab = MutableStateFlow(false)
    val canUndoClosedTab: StateFlow<Boolean> = _canUndoClosedTab.asStateFlow()

    private val _events = MutableSharedFlow<BrowserUiEvent>(extraBufferCapacity = 32)
    val events: SharedFlow<BrowserUiEvent> = _events.asSharedFlow()

    private var pendingCreatePlainText: String? = null
    private var pendingCreateEncrypted: Boolean? = null
    private var pendingSaveCopyPlainText: String? = null
    private var pendingSaveCopyEncrypted: Boolean = false

    private var lastPersistedBlockedCount = adBlocker.getTotalBlocked()
    private var lastBlockedUiUpdateMs = 0L
    private var pendingXopenerPush = false
    private var pendingForcePushEmpty = false

    private val tabPlayingFrames = HashMap<String, HashSet<String>>()
    private var vpnStateBeforeSiteOverride: Boolean? = null
    private var vpnPermissionPromptedForHost: String? = null

    private var adBlockReloadJob: kotlinx.coroutines.Job? = null

    init {
        adBlocker.settings = repository.adBlockSettings.value
        restoreSessionIfEnabled()
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                repository.migrateLegacyFilterCachesIfNeeded()
                adBlocker.reloadFromFiles(repository.getEnabledProviderFiles())
            }
            autoUpdateStaleProvidersIfEnabled()
        }
        viewModelScope.launch {
            repository.adBlockSettings.collect { settings ->
                adBlocker.settings = settings
            }
        }
        viewModelScope.launch {
            var first = true
            vpnManager.manualToggleEpoch.collect {
                if (first) {
                    first = false
                } else {
                    // Explicit toggle from Android Quick Settings tile clears any pending site baseline
                    vpnStateBeforeSiteOverride = null
                    vpnPermissionPromptedForHost = null
                    lastAutoVpnKey = null
                }
            }
        }
        viewModelScope.launch {
            var prevConn = vpnManager.uiState.value.connectionState
            vpnManager.uiState.collect { st ->
                val settled = st.connectionState == VpnConnectionState.CONNECTED ||
                    st.connectionState == VpnConnectionState.DISCONNECTED
                if (settled && st.connectionState != prevConn) {
                    // Reconcile if the tunnel finished a transition while the user moved to a tab with a different rule
                    applyPerSiteVpnForActiveTab()
                }
                prevConn = st.connectionState
            }
        }
    }

    private suspend fun reloadAdBlockRulesSuspend() {
        withContext(Dispatchers.IO) {
            adBlocker.reloadFromFiles(repository.getEnabledProviderFiles())
        }
    }

    private fun reloadAdBlockRulesAsync() {
        adBlockReloadJob?.cancel()
        adBlockReloadJob = viewModelScope.launch(Dispatchers.IO) {
            adBlocker.reloadFromFiles(repository.getEnabledProviderFiles())
        }
    }

    private fun restoreSessionIfEnabled() {
        if (!repository.rememberSession.value) return
        val saved = repository.loadSession() ?: return
        if (saved.tabs.isEmpty()) return
        val restoredNonHome = saved.tabs
            .filterNot { it.id == HOME_TAB_ID || it.isHome }
            .map { it.copy(isLoading = false, progress = 100, pageBlockedCount = 0, isAudioPlaying = false) }
        val restoredTabs = listOf(homeTab) + restoredNonHome
        _tabs.value = restoredTabs
        restoredNonHome.forEach { tab ->
            assignFallbackTint(tab.id, tab.url.ifBlank { tab.id })
        }
        val targetActive = if (restoredTabs.any { it.id == saved.activeTabId }) {
            saved.activeTabId
        } else {
            HOME_TAB_ID
        }
        if (repository.hideAllMode.value && targetActive == HOME_TAB_ID) {
            val firstWeb = restoredNonHome.firstOrNull()
            if (firstWeb != null) {
                _activeTabId.value = firstWeb.id
            } else {
                val googleTab = BrowserTab(
                    url = GOOGLE_HOME_URL,
                    title = "Google",
                    isHome = false,
                    isNewTab = false,
                    isLoading = true,
                    progress = 10
                )
                _tabs.value = restoredTabs + googleTab
                assignFallbackTint(googleTab.id, GOOGLE_HOME_URL)
                _activeTabId.value = googleTab.id
            }
        } else {
            _activeTabId.value = targetActive
        }
        tabHistoryStack.clear()
        saved.tabHistoryStack.forEach { id ->
            if (id != _activeTabId.value && restoredTabs.any { it.id == id }) {
                tabHistoryStack.addLast(id)
            }
        }
    }

    private fun persistSession() {
        if (repository.rememberSession.value) {
            repository.saveSession(_tabs.value, _activeTabId.value, tabHistoryStack.toList())
        }
    }

    private fun autoUpdateStaleProvidersIfEnabled() {
        viewModelScope.launch {
            val now = System.currentTimeMillis()
            val staleThresholdMs = 24L * 60 * 60 * 1000
            val autoEnabled = repository.autoUpdateProviders.value
            val stale = repository.adBlockProviders.value.filter {
                if (!it.enabled) return@filter false
                val needsInitialFetch = it.lastUpdatedAt == 0L
                needsInitialFetch || (autoEnabled && now - it.lastUpdatedAt > staleThresholdMs)
            }
            if (stale.isEmpty()) return@launch
            var updatedCount = 0
            stale.forEach { provider ->
                val result = repository.addOrRefreshAdBlockProvider(
                    provider.url,
                    provider.name,
                    existingId = provider.id
                )
                if (result.isSuccess) updatedCount++
            }
            if (updatedCount > 0) {
                reloadAdBlockRulesSuspend()
            }
        }
    }

    override fun onCleared() {
        persistSession()
        super.onCleared()
    }

    private fun switchActiveTab(targetId: String) {
        val current = _activeTabId.value
        if (current == targetId) return
        tabHistoryStack.remove(current)
        tabHistoryStack.remove(targetId)
        tabHistoryStack.addLast(current)
        while (tabHistoryStack.size > 30) {
            tabHistoryStack.removeFirst()
        }
        _activeTabId.value = targetId
        persistSession()
        flushPendingXopenerPushIfHome(targetId)
        applyPerSiteVpnForActiveTab()
    }

    private fun flushPendingXopenerPushIfHome(targetId: String) {
        if (targetId == HOME_TAB_ID && pendingXopenerPush) {
            val force = pendingForcePushEmpty
            pendingXopenerPush = false
            pendingForcePushEmpty = false
            pushCurrentDataToXopener(forcePushEmpty = force)
        }
    }

    fun upgradeToHttpsIfEnabled(rawUrl: String): String {
        val trimmed = rawUrl.trim()
        if (repository.alwaysHttps.value && trimmed.startsWith("http://", ignoreCase = true)) {
            return "https://" + trimmed.substring(7)
        }
        return trimmed
    }

    fun showMessage(message: String) {
        _events.tryEmit(BrowserUiEvent.ShowMessage(message))
    }

    fun getActiveTab(): BrowserTab {
        val id = _activeTabId.value
        return _tabs.value.firstOrNull { it.id == id } ?: _tabs.value.first()
    }

    fun isUrlBookmarked(url: String): Boolean {
        if (isHomeUrl(url) || url.isBlank()) return false
        return repository.findBookmark(url) != null
    }

    fun isHomeUrl(url: String): Boolean {
        return url.startsWith(XOPENER_ORIGIN)
    }

    fun getCurrentPageHost(): String? {
        val active = getActiveTab()
        if (active.isHome || active.isNewTab) return null
        return runCatching {
            Uri.parse(active.url).host?.lowercase(Locale.ROOT)?.removePrefix("www.")
        }.getOrNull()
    }

    fun navigateFromOmnibox(input: String) {
        val resolved = resolveOmniboxInput(input)
        val active = getActiveTab()
        when {
            isHomeUrl(resolved) -> openHomeTab()
            active.isHome -> openNewTab(resolved, makeActive = true)
            active.isNewTab -> {
                val hostLabel = runCatching { Uri.parse(resolved).host?.removePrefix("www.") }.getOrNull() ?: resolved
                _tabs.update { list ->
                    list.map {
                        if (it.id == active.id) {
                            it.copy(
                                url = resolved,
                                title = hostLabel,
                                isNewTab = false,
                                isLoading = true,
                                progress = 10
                            )
                        } else it
                    }
                }
                assignFallbackTint(active.id, resolved)
                persistSession()
            }
            else -> _events.tryEmit(BrowserUiEvent.NavigateTab(active.id, resolved))
        }
    }

    fun openBlankNewTab() {
        if (repository.hideAllMode.value) {
            openNewTab(GOOGLE_HOME_URL, makeActive = true)
            _showTabsSheet.value = false
            return
        }
        val tab = BrowserTab(
            url = "",
            title = "Yeni Sekme",
            isHome = false,
            isNewTab = true
        )
        _tabs.update { it + tab }
        assignFallbackTint(tab.id, tab.id)
        switchActiveTab(tab.id)
        _showTabsSheet.value = false
    }

    fun openNewTab(
        rawUrl: String,
        makeActive: Boolean = true,
        parentTabId: String? = null,
        openedByWebPage: Boolean = false
    ) {
        val cleanUrl = upgradeToHttpsIfEnabled(rawUrl)
        if (cleanUrl.isEmpty()) return
        val lower = cleanUrl.lowercase(Locale.ROOT)
        if (!lower.startsWith("http://") && !lower.startsWith("https://")) return

        if (isHomeUrl(cleanUrl)) {
            if (makeActive) openHomeTab()
            return
        }

        val tab = BrowserTab(
            url = cleanUrl,
            title = runCatching { Uri.parse(cleanUrl).host?.removePrefix("www.") }.getOrNull() ?: cleanUrl,
            isHome = false,
            isNewTab = false,
            isLoading = true,
            progress = 10,
            parentTabId = parentTabId,
            openedByWebPage = openedByWebPage
        )
        _tabs.update { it + tab }
        assignFallbackTint(tab.id, cleanUrl)
        if (makeActive) {
            switchActiveTab(tab.id)
        } else {
            persistSession()
        }
    }

    fun openGoogleImageSearch(imageUrl: String, parentTabId: String? = null) {
        val encoded = URLEncoder.encode(imageUrl.trim(), StandardCharsets.UTF_8.name())
        openNewTab(
            rawUrl = "https://lens.google.com/uploadbyurl?url=$encoded",
            makeActive = true,
            parentTabId = parentTabId,
            openedByWebPage = false
        )
    }

    fun openHomeTab() {
        if (repository.hideAllMode.value) {
            val active = getActiveTab()
            if (!active.isHome && !active.isNewTab) {
                _events.tryEmit(BrowserUiEvent.NavigateTab(active.id, GOOGLE_HOME_URL))
            } else {
                openNewTab(GOOGLE_HOME_URL, makeActive = true)
            }
        } else {
            switchActiveTab(HOME_TAB_ID)
        }
        _showTabsSheet.value = false
    }

    fun selectTab(tabId: String) {
        if (_tabs.value.any { it.id == tabId }) {
            switchActiveTab(tabId)
        }
        _showTabsSheet.value = false
    }

    fun closeTab(tabId: String) {
        if (tabId == HOME_TAB_ID) return
        val currentList = _tabs.value
        val idx = currentList.indexOfFirst { it.id == tabId }
        if (idx < 0) return
        val tab = currentList[idx]
        val tint = _tabTints.value[tabId]
        if (!tab.isNewTab && tab.url.isNotBlank() && tab.url != "about:blank") {
            pushClosedBatch(listOf(ClosedTabRecord(tab = tab.copy(isAudioPlaying = false), index = idx, tintColor = tint)))
        }

        adBlocker.removeTab(tabId)
        tabPlayingFrames.remove(tabId)
        _detectedMediaByTab.update { it - tabId }
        tabHistoryStack.remove(tabId)
        _tabFavicons.update { it - tabId }
        _tabTints.update { it - tabId }
        val remaining = currentList.filterNot { it.id == tabId }
        _tabs.value = remaining
        if (_activeTabId.value == tabId) {
            val nextActive = pickNextTabAfterClose(currentList, tab, idx, remaining)
            if (repository.hideAllMode.value && nextActive == HOME_TAB_ID) {
                val googleTab = BrowserTab(
                    url = GOOGLE_HOME_URL,
                    title = "Google",
                    isHome = false,
                    isNewTab = false,
                    isLoading = true,
                    progress = 10
                )
                _tabs.value = remaining + googleTab
                assignFallbackTint(googleTab.id, GOOGLE_HOME_URL)
                _activeTabId.value = googleTab.id
            } else {
                _activeTabId.value = nextActive
                flushPendingXopenerPushIfHome(nextActive)
            }
        }
        persistSession()
    }

    private fun pickNextTabAfterClose(
        originalList: List<BrowserTab>,
        closedTab: BrowserTab,
        closedIndex: Int,
        remaining: List<BrowserTab>
    ): String {
        // 1. If this tab was opened from a non-home parent tab that is still open, go back to it
        val parentId = closedTab.parentTabId
        if (!parentId.isNullOrBlank() && parentId != HOME_TAB_ID) {
            val parent = remaining.firstOrNull { it.id == parentId && !it.isHome }
            if (parent != null) return parent.id
        }
        // 2. Otherwise prefer immediate LEFT non-home tab (ignoring Xopener home tab)
        for (i in closedIndex - 1 downTo 0) {
            val candidate = originalList[i]
            if (!candidate.isHome && remaining.any { it.id == candidate.id }) {
                return candidate.id
            }
        }
        // 3. Otherwise prefer immediate RIGHT non-home tab
        for (i in closedIndex + 1 until originalList.size) {
            val candidate = originalList[i]
            if (!candidate.isHome && remaining.any { it.id == candidate.id }) {
                return candidate.id
            }
        }
        // 4. Only if no non-home tabs remain, fall back to Xopener Home tab
        return HOME_TAB_ID
    }

    fun closeOtherTabs() {
        val current = _activeTabId.value
        val currentList = _tabs.value
        val records = currentList.mapIndexedNotNull { idx, tab ->
            if (!tab.isHome && tab.id != current) {
                ClosedTabRecord(tab = tab, index = idx, tintColor = _tabTints.value[tab.id])
            } else null
        }
        if (records.isEmpty()) return
        val undoableRecords = records.filter { rec ->
            !rec.tab.isNewTab && rec.tab.url.isNotBlank() && rec.tab.url != "about:blank"
        }
        if (undoableRecords.isNotEmpty()) {
            pushClosedBatch(undoableRecords)
        }

        records.forEach { rec ->
            adBlocker.removeTab(rec.tab.id)
            tabHistoryStack.remove(rec.tab.id)
        }
        val keepIds = currentList.filter { it.isHome || it.id == current }.map { it.id }.toSet()
        _tabFavicons.update { map -> map.filterKeys { it in keepIds } }
        _tabTints.update { map -> map.filterKeys { it in keepIds } }
        _tabs.value = currentList.filter { it.isHome || it.id == current }
        persistSession()
    }

    private fun pushClosedBatch(batch: List<ClosedTabRecord>) {
        if (batch.isEmpty()) return
        closedTabsStack.addLast(batch)
        while (closedTabsStack.size > MAX_UNDO_CLOSED_STACK) {
            closedTabsStack.removeFirst()
        }
        _canUndoClosedTab.value = true
    }

    fun undoCloseTab() {
        val batch = closedTabsStack.removeLastOrNull() ?: return
        _canUndoClosedTab.value = closedTabsStack.isNotEmpty()
        val mutable = _tabs.value.toMutableList()
        val newTints = _tabTints.value.toMutableMap()
        var lastRestoredId: String? = null
        batch.sortedBy { it.index }.forEach { rec ->
            if (mutable.none { it.id == rec.tab.id }) {
                val insertAt = rec.index.coerceIn(1, mutable.size)
                mutable.add(insertAt, rec.tab.copy(isLoading = false, progress = 100))
                if (rec.tintColor != null) {
                    newTints[rec.tab.id] = rec.tintColor
                } else {
                    assignFallbackTint(rec.tab.id, rec.tab.url.ifBlank { rec.tab.id })
                }
                lastRestoredId = rec.tab.id
            }
        }
        _tabTints.value = newTints
        _tabs.value = mutable
        lastRestoredId?.let { switchActiveTab(it) }
        persistSession()
    }

    fun onTabPageStarted(tabId: String, url: String) {
        adBlocker.resetPageCount(tabId)
        tabPlayingFrames.remove(tabId)
        _detectedMediaByTab.update { it - tabId }
        _tabs.update { list ->
            list.map {
                if (it.id == tabId) {
                    it.copy(
                        url = url,
                        isNewTab = false,
                        isLoading = true,
                        progress = 15,
                        pageBlockedCount = 0,
                        isAudioPlaying = false
                    )
                } else it
            }
        }
        if (tabId != HOME_TAB_ID) {
            assignFallbackTint(tabId, url)
        }
        if (tabId == _activeTabId.value) {
            applyPerSiteVpnForActiveTab()
        }
        refreshAdBlockStats()
    }

    fun onTabProgressChanged(tabId: String, progress: Int) {
        val currentTab = _tabs.value.firstOrNull { it.id == tabId } ?: return
        val nextLoading = progress < 100
        if (currentTab.isLoading == nextLoading &&
            progress < 100 &&
            progress > 15 &&
            abs(currentTab.progress - progress) < 5
        ) {
            return
        }
        val pageBlocked = adBlocker.getPageBlocked(tabId)
        _tabs.update { list ->
            list.map {
                if (it.id == tabId) {
                    it.copy(
                        progress = progress,
                        isLoading = nextLoading,
                        pageBlockedCount = pageBlocked
                    )
                } else it
            }
        }
        if (progress >= 100) {
            refreshAdBlockStats()
        }
    }

    fun onTabPageFinished(tabId: String, url: String, title: String?, canBack: Boolean, canForward: Boolean) {
        val pageBlocked = adBlocker.getPageBlocked(tabId)
        _tabs.update { list ->
            list.map {
                if (it.id == tabId) {
                    val safeTitle = if (it.isHome) "Xopener" else title?.ifBlank { it.title } ?: it.title
                    it.copy(
                        url = url,
                        title = safeTitle,
                        isNewTab = false,
                        isLoading = false,
                        progress = 100,
                        canGoBack = canBack,
                        canGoForward = canForward,
                        pageBlockedCount = pageBlocked
                    )
                } else it
            }
        }
        val tabIsHome = _tabs.value.firstOrNull { it.id == tabId }?.isHome == true
        if (!tabIsHome && !isHomeUrl(url)) {
            repository.recordHistoryVisit(url, title)
        }
        persistSession()
        if (tabId == _activeTabId.value) {
            applyPerSiteVpnForActiveTab()
        }
        refreshAdBlockStats()
    }

    fun onTabUrlChanged(
        tabId: String,
        url: String?,
        canBack: Boolean,
        canForward: Boolean,
        title: String? = null
    ) {
        if (url.isNullOrBlank() || url == "about:blank" || isHomeUrl(url)) return
        var urlChanged = false
        var anyChanged = false
        _tabs.update { list ->
            list.map { tab ->
                if (tab.id != tabId || tab.isHome) return@map tab
                val nextTitle = if (!title.isNullOrBlank() && title != tab.title) title else tab.title
                val nextUrl = if (url != tab.url) {
                    urlChanged = true
                    url
                } else tab.url
                if (nextUrl != tab.url ||
                    nextTitle != tab.title ||
                    tab.canGoBack != canBack ||
                    tab.canGoForward != canForward ||
                    tab.isNewTab
                ) {
                    anyChanged = true
                    tab.copy(
                        url = nextUrl,
                        title = nextTitle,
                        isNewTab = false,
                        canGoBack = canBack,
                        canGoForward = canForward
                    )
                } else tab
            }
        }
        if (urlChanged) {
            persistSession()
            if (tabId == _activeTabId.value) {
                applyPerSiteVpnForActiveTab()
            }
        } else if (anyChanged) {
            // No need to spam SharedPreferences when only title/history buttons changed
        }
    }

    fun onTabTitleChanged(tabId: String, title: String?) {
        if (title.isNullOrBlank()) return
        var changed = false
        _tabs.update { list ->
            list.map {
                if (it.id == tabId && !it.isHome && !it.isNewTab && it.title != title) {
                    changed = true
                    it.copy(title = title)
                } else it
            }
        }
        if (changed) {
            persistSession()
        }
    }

    fun onTabIconReceived(tabId: String, icon: Bitmap?) {
        if (icon == null) return
        val copy = runCatching { icon.copy(Bitmap.Config.ARGB_8888, false) }.getOrNull() ?: return
        _tabFavicons.update { it + (tabId to copy) }
        if (tabId != HOME_TAB_ID) {
            extractDominantColor(copy)?.let { color ->
                _tabTints.update { it + (tabId to color) }
            }
        }
    }

    private fun assignFallbackTint(tabId: String, seed: String) {
        _tabTints.update { map ->
            if (map.containsKey(tabId)) map
            else map + (tabId to fallbackTintFor(seed))
        }
    }

    private fun extractDominantColor(bitmap: Bitmap): Int? {
        return runCatching {
            val scaled = Bitmap.createScaledBitmap(bitmap, 12, 12, true)
            var rSum = 0L
            var gSum = 0L
            var bSum = 0L
            var count = 0L
            for (x in 0 until scaled.width) {
                for (y in 0 until scaled.height) {
                    val px = scaled.getPixel(x, y)
                    val a = Color.alpha(px)
                    if (a < 140) continue
                    val r = Color.red(px)
                    val g = Color.green(px)
                    val b = Color.blue(px)
                    // Skip near-white and near-black neutral pixels so brand color wins
                    val max = maxOf(r, g, b)
                    val min = minOf(r, g, b)
                    if (max - min < 22) continue
                    rSum += r
                    gSum += g
                    bSum += b
                    count++
                }
            }
            if (scaled != bitmap) scaled.recycle()
            if (count == 0L) null
            else Color.rgb((rSum / count).toInt(), (gSum / count).toInt(), (bSum / count).toInt())
        }.getOrNull()
    }

    fun onRequestBlocked(tabId: String) {
        val total = adBlocker.getTotalBlocked()
        if (total - lastPersistedBlockedCount >= 25L) {
            lastPersistedBlockedCount = total
            repository.saveTotalBlockedPersisted(total)
        }
        val now = android.os.SystemClock.elapsedRealtime()
        if (now - lastBlockedUiUpdateMs < 300L && !_showAdBlockSheet.value) {
            return
        }
        lastBlockedUiUpdateMs = now
        val pageCount = adBlocker.getPageBlocked(tabId)
        _tabs.update { list ->
            list.map {
                if (it.id == tabId && it.pageBlockedCount != pageCount) {
                    it.copy(pageBlockedCount = pageCount)
                } else it
            }
        }
        if (tabId == _activeTabId.value || _showAdBlockSheet.value) {
            _adBlockStats.value = AdBlockStats(
                pageBlockedCount = adBlocker.getPageBlocked(_activeTabId.value),
                totalBlockedCount = total,
                recentBlockedHosts = adBlocker.getRecentBlockedHosts()
            )
        }
    }

    fun refreshAdBlockStats() {
        val activeId = _activeTabId.value
        val total = adBlocker.getTotalBlocked()
        if (total != lastPersistedBlockedCount) {
            lastPersistedBlockedCount = total
            repository.saveTotalBlockedPersisted(total)
        }
        _adBlockStats.value = AdBlockStats(
            pageBlockedCount = adBlocker.getPageBlocked(activeId),
            totalBlockedCount = total,
            recentBlockedHosts = adBlocker.getRecentBlockedHosts()
        )
    }

    fun onPopupBlocked(tabId: String, blockedUrl: String) {
        onRequestBlocked(tabId)
        val host = runCatching { Uri.parse(blockedUrl).host?.removePrefix("www.") }.getOrNull() ?: "pop-up"
        _events.tryEmit(BrowserUiEvent.ShowMessage("Pop-up engellendi: $host"))
    }

    fun triggerBack() {
        val active = getActiveTab()
        if (active.canGoBack) {
            _events.tryEmit(BrowserUiEvent.GoBackTab(active.id))
            return
        }
        val currentTabs = _tabs.value
        // If this tab was automatically opened by a web page and has no history,
        // pressing Back treats it as accidental, closes it, and returns to its parent tab!
        val parentId = active.parentTabId
        if (active.openedByWebPage &&
            !active.isHome &&
            !parentId.isNullOrBlank() &&
            currentTabs.any { it.id == parentId }
        ) {
            closeTab(active.id)
            return
        }
        // Otherwise NEVER close user-opened tabs on Back — switch to prior active tab
        var previousId: String? = null
        while (tabHistoryStack.isNotEmpty() && previousId == null) {
            val candidate = tabHistoryStack.removeLast()
            if (candidate != active.id && currentTabs.any { it.id == candidate }) {
                previousId = candidate
            }
        }
        when {
            previousId != null && !(repository.hideAllMode.value && previousId == HOME_TAB_ID) -> {
                _activeTabId.value = previousId
                persistSession()
                flushPendingXopenerPushIfHome(previousId)
            }
            !active.isHome -> {
                if (repository.hideAllMode.value) {
                    val fallbackWeb = currentTabs.firstOrNull { !it.isHome && it.id != active.id }
                    if (fallbackWeb != null) {
                        _activeTabId.value = fallbackWeb.id
                        persistSession()
                    }
                } else {
                    _activeTabId.value = HOME_TAB_ID
                    persistSession()
                    flushPendingXopenerPushIfHome(HOME_TAB_ID)
                }
            }
        }
    }

    fun onTabMainFrameError(tabId: String) {
        _tabs.update { list ->
            list.map {
                if (it.id == tabId && (it.isLoading || it.progress < 100)) {
                    it.copy(isLoading = false, progress = 100)
                } else it
            }
        }
    }

    fun onTabAudioStateChanged(tabId: String, playing: Boolean) {
        onTabFrameAudioStateChanged(tabId, "main", playing)
    }

    fun onTabFrameAudioStateChanged(tabId: String, frameId: String, playing: Boolean) {
        val frames = tabPlayingFrames.getOrPut(tabId) { HashSet() }
        if (playing) {
            frames.add(frameId)
        } else {
            frames.remove(frameId)
            if (frames.isEmpty()) {
                tabPlayingFrames.remove(tabId)
            }
        }
        val tabHasAudio = !tabPlayingFrames[tabId].isNullOrEmpty()
        val current = _tabs.value.firstOrNull { it.id == tabId } ?: return
        if (current.isAudioPlaying == tabHasAudio) return
        _tabs.update { list ->
            list.map { if (it.id == tabId) it.copy(isAudioPlaying = tabHasAudio) else it }
        }
    }

    fun setTabSleeping(tabId: String, sleeping: Boolean) {
        val current = _tabs.value.firstOrNull { it.id == tabId } ?: return
        if (current.isHome || current.isNewTab) return
        if (current.isSleeping == sleeping && (!sleeping || (!current.isLoading && !current.isAudioPlaying))) return
        _tabs.update { list ->
            list.map {
                if (it.id == tabId) {
                    if (sleeping) {
                        it.copy(isSleeping = true, isLoading = false, progress = 100, isAudioPlaying = false)
                    } else {
                        it.copy(isSleeping = false)
                    }
                } else it
            }
        }
    }

    fun onXopenerClearMemory() {
        pendingXopenerPush = false
        pendingForcePushEmpty = false
        repository.clearXopenerMemory()
    }

    fun triggerForward() {
        val active = getActiveTab()
        if (active.canGoForward) {
            _events.tryEmit(BrowserUiEvent.GoForwardTab(active.id))
        }
    }

    fun triggerReloadOrStop() {
        val active = getActiveTab()
        if (active.isNewTab) return
        if (active.isLoading) {
            _tabs.update { list ->
                list.map {
                    if (it.id == active.id) it.copy(isLoading = false, progress = 100) else it
                }
            }
            _events.tryEmit(BrowserUiEvent.StopTab(active.id))
        } else {
            _tabs.update { list ->
                list.map {
                    if (it.id == active.id) it.copy(isLoading = true, progress = 10) else it
                }
            }
            _events.tryEmit(BrowserUiEvent.ReloadTab(active.id, active.url))
        }
    }

    fun toggleDesktopMode() {
        val active = getActiveTab()
        if (active.isHome || active.isNewTab) return
        val next = !active.isDesktopMode
        _tabs.update { list ->
            list.map { if (it.id == active.id) it.copy(isDesktopMode = next) else it }
        }
        persistSession()
        _events.tryEmit(BrowserUiEvent.ToggleDesktopTab(active.id, next))
    }

    fun toggleDarkMode() {
        repository.setDarkMode(!repository.darkMode.value)
    }

    fun setWebDarkMode(enabled: Boolean) {
        repository.setWebDarkMode(enabled)
    }

    fun setAccentColorHex(hex: String) {
        repository.setAccentColorHex(hex)
    }

    fun setAlwaysHttps(enabled: Boolean) {
        repository.setAlwaysHttps(enabled)
    }

    fun setBypassCopyRestrictions(enabled: Boolean) {
        repository.setBypassCopyRestrictions(enabled)
        reloadActiveIfWeb()
    }

    fun setRememberSession(enabled: Boolean) {
        repository.setRememberSession(enabled)
        if (enabled) {
            persistSession()
        }
    }

    fun setPauseHistory(enabled: Boolean) {
        if (!enabled && repository.hideAllMode.value) return
        repository.setPauseHistory(enabled)
    }

    fun setAutoUpdateProviders(enabled: Boolean) {
        repository.setAutoUpdateProviders(enabled)
    }

    fun setBlockAutoNewTabs(enabled: Boolean) {
        repository.setBlockAutoNewTabs(enabled)
    }

    fun setDynamicTabWidth(enabled: Boolean) {
        repository.setDynamicTabWidth(enabled)
    }

    fun getSiteVpnMode(host: String?): SiteVpnMode = repository.getSiteVpnMode(host)

    fun setSiteVpnMode(host: String, mode: SiteVpnMode) {
        repository.setSiteVpnMode(host, mode)
        lastAutoVpnKey = null
        vpnPermissionPromptedForHost = null
        applyPerSiteVpnForActiveTab()
    }

    private var lastAutoVpnKey: String? = null

    private fun applyPerSiteVpnForActiveTab() {
        if (repository.hideAllMode.value) return
        val active = getActiveTab()
        val host = if (active.isHome || active.isNewTab) {
            null
        } else {
            runCatching {
                Uri.parse(active.url).host?.lowercase(Locale.ROOT)?.removePrefix("www.")
            }.getOrNull()
        }
        val mode = if (host != null) repository.getSiteVpnMode(host) else SiteVpnMode.AUTO
        val vpnUi = vpnManager.uiState.value
        val isActualOrConnecting = vpnUi.connectionState == VpnConnectionState.CONNECTED ||
            vpnUi.connectionState == VpnConnectionState.CONNECTING
        val isDesiredOn = vpnUi.desiredConnected

        if (mode == SiteVpnMode.AUTO) {
            lastAutoVpnKey = null
            vpnPermissionPromptedForHost = null
            val restoreState = vpnStateBeforeSiteOverride
            if (restoreState != null) {
                // Only clear the baseline once we actually dispatch or confirm the desired state
                if (restoreState) {
                    if (vpnUi.activeProfile == null) {
                        vpnStateBeforeSiteOverride = null
                        return
                    }
                    if (!isDesiredOn || vpnUi.connectionState == VpnConnectionState.DISCONNECTED) {
                        val needsPerm = vpnManager.prepareVpnIntent() != null
                        if (!needsPerm) {
                            vpnStateBeforeSiteOverride = null
                            setVpnEnabledInternal(true)
                        } else if (vpnPermissionPromptedForHost != "__auto__") {
                            vpnPermissionPromptedForHost = "__auto__"
                            setVpnEnabledInternal(true)
                        }
                    } else {
                        vpnStateBeforeSiteOverride = null
                    }
                } else {
                    vpnStateBeforeSiteOverride = null
                    if (isDesiredOn || isActualOrConnecting) {
                        setVpnEnabledInternal(false)
                    }
                }
            }
            return
        }

        // Snapshot the user's pre-override VPN state ONCE so switching directly between override sites
        // (OFF -> ON or ON -> OFF) still restores the original baseline when returning to AUTO.
        if (vpnStateBeforeSiteOverride == null) {
            vpnStateBeforeSiteOverride = isDesiredOn || isActualOrConnecting
        }

        when (mode) {
            SiteVpnMode.ON -> {
                if (vpnUi.activeProfile == null) return
                val targetKey = "$host:ON"
                if (!isDesiredOn || vpnUi.connectionState == VpnConnectionState.DISCONNECTED) {
                    val needsPerm = vpnManager.prepareVpnIntent() != null
                    if (!needsPerm || vpnPermissionPromptedForHost != targetKey) {
                        if (needsPerm) vpnPermissionPromptedForHost = targetKey
                        lastAutoVpnKey = targetKey
                        setVpnEnabledInternal(true)
                    }
                } else {
                    lastAutoVpnKey = targetKey
                }
            }
            SiteVpnMode.OFF -> {
                val targetKey = "$host:OFF"
                vpnPermissionPromptedForHost = null
                if (isDesiredOn || isActualOrConnecting) {
                    lastAutoVpnKey = targetKey
                    setVpnEnabledInternal(false)
                } else {
                    lastAutoVpnKey = targetKey
                }
            }
            SiteVpnMode.AUTO -> Unit
        }
    }

    fun clearCache() {
        repository.clearHistory()
        _events.tryEmit(BrowserUiEvent.ClearWebCache)
    }

    fun deleteHistoryEntry(id: String) {
        repository.deleteHistoryEntry(id)
    }

    fun clearHistoryOnly() {
        repository.clearHistory()
        _events.tryEmit(BrowserUiEvent.ShowMessage("Geçmiş temizlendi"))
    }

    // ---------- BOOKMARK SHEET ----------
    fun openBookmarkSheetForCurrentTab(liveUrl: String? = null, liveTitle: String? = null) {
        val active = getActiveTab()
        val effectiveUrl = liveUrl
            ?.takeIf { it.isNotBlank() && it != "about:blank" }
            ?: active.url
        val effectiveTitle = liveTitle
            ?.takeIf { it.isNotBlank() }
            ?: active.title
        if (active.isHome || active.isNewTab || isHomeUrl(effectiveUrl)) {
            _events.tryEmit(BrowserUiEvent.ShowMessage("Ana sayfa (Xopener) yer imine eklenemez"))
            return
        }
        if (effectiveUrl != active.url) {
            onTabUrlChanged(active.id, effectiveUrl, active.canGoBack, active.canGoForward, effectiveTitle)
        }
        val existing = repository.findBookmark(effectiveUrl)
        val suggestedSite = existing?.site ?: XopenerTxtCodec.extractSuggestedSite(effectiveUrl).orEmpty()
        val rememberedCatalogId = repository.getLastBookmarkCatalogId()?.takeIf { savedId ->
            document.value.catalogs.any { it.id == savedId }
        }
        _bookmarkSheet.value = BookmarkDialogState(
            existingLink = existing,
            initialName = existing?.name ?: effectiveTitle.ifBlank { effectiveUrl },
            initialUrl = existing?.url ?: effectiveUrl,
            initialSite = suggestedSite,
            initialCatalogId = existing?.catalogId ?: rememberedCatalogId
        )
    }

    fun dismissBookmarkSheet() {
        _bookmarkSheet.value = null
    }

    fun saveBookmark(
        name: String,
        url: String,
        catalogId: String?,
        site: String?,
        previousUrl: String?
    ) {
        viewModelScope.launch {
            val result = repository.addOrUpdateBookmark(name, url, catalogId, site, previousUrl)
            result.onSuccess { info ->
                repository.setLastBookmarkCatalogId(catalogId)
                pushCurrentDataToXopener(forcePushEmpty = false)
                if (_activeTabId.value != HOME_TAB_ID) {
                    pendingXopenerPush = true
                }
                _bookmarkSheet.value = null
                val msg = when {
                    previousUrl != null && info.isExternalLinked -> "Yer imi güncellendi (${info.fileName})"
                    previousUrl != null -> "Yer imi güncellendi"
                    info.isExternalLinked -> "Ortak TXT dosyasına eklendi (${info.fileName})"
                    else -> "Yer imi uygulama hafızasına eklendi"
                }
                _events.tryEmit(BrowserUiEvent.ShowMessage(msg))
            }.onFailure { err ->
                _events.tryEmit(BrowserUiEvent.ShowMessage("Kaydedilemedi: ${err.localizedMessage ?: "hata"}"))
            }
        }
    }

    fun deleteBookmark(url: String) {
        viewModelScope.launch {
            repository.deleteBookmark(url).onSuccess {
                pushCurrentDataToXopener(forcePushEmpty = true)
                if (_activeTabId.value != HOME_TAB_ID) {
                    pendingXopenerPush = true
                    pendingForcePushEmpty = true
                }
                _bookmarkSheet.value = null
                _events.tryEmit(BrowserUiEvent.ShowMessage("Yer imi silindi"))
            }.onFailure { err ->
                _events.tryEmit(BrowserUiEvent.ShowMessage("Silinemedi: ${err.localizedMessage ?: "hata"}"))
            }
        }
    }

    fun createCatalog(id: String, name: String, onCreated: (String) -> Unit) {
        viewModelScope.launch {
            repository.createCatalog(id, name).onSuccess { cat ->
                repository.setLastBookmarkCatalogId(cat.id)
                pushCurrentDataToXopener(forcePushEmpty = false)
                if (_activeTabId.value != HOME_TAB_ID) {
                    pendingXopenerPush = true
                }
                onCreated(cat.id)
                _events.tryEmit(BrowserUiEvent.ShowMessage("Katalog eklendi: ${cat.name}"))
            }.onFailure { err ->
                _events.tryEmit(BrowserUiEvent.ShowMessage(err.localizedMessage ?: "Katalog oluşturulamadı"))
            }
        }
    }

    // ---------- SHEETS ----------
    fun setShowAdBlockSheet(show: Boolean) {
        if (show) refreshAdBlockStats()
        _showAdBlockSheet.value = show
    }

    fun setShowSyncSheet(show: Boolean) {
        _showSyncSheet.value = show
    }

    fun setShowHtmlSheet(show: Boolean) {
        _showHtmlSheet.value = show
    }

    fun setShowTabsSheet(show: Boolean) {
        _showTabsSheet.value = show
    }

    fun setShowHistorySheet(show: Boolean) {
        _showHistorySheet.value = show
    }

    fun setShowSiteDataSheet(show: Boolean) {
        _showSiteDataSheet.value = show
    }

    fun setShowSettingsScreen(show: Boolean) {
        _showSettingsScreen.value = show
        if (!show) {
            _showHiddenPrivacyScreen.value = false
        }
    }

    fun setShowHiddenPrivacyScreen(show: Boolean) {
        _showHiddenPrivacyScreen.value = show
    }

    fun reloadTabsMatchingHost(host: String) {
        val cleanHost = host.lowercase(Locale.ROOT).removePrefix("www.")
        _tabs.value.forEach { tab ->
            if (!tab.isHome && !tab.isNewTab) {
                val tabHost = runCatching { Uri.parse(tab.url).host?.lowercase(Locale.ROOT)?.removePrefix("www.") }.getOrNull()
                if (tabHost == cleanHost || tabHost?.endsWith(".$cleanHost") == true) {
                    _events.tryEmit(BrowserUiEvent.ReloadTab(tab.id))
                }
            }
        }
    }

    fun showWebContextMenu(
        linkUrl: String?,
        linkText: String?,
        imageUrl: String?,
        videoUrl: String? = null
    ) {
        if (linkUrl.isNullOrBlank() && imageUrl.isNullOrBlank() && videoUrl.isNullOrBlank()) return
        _contextMenuState.value = WebContextMenuState(
            linkUrl = linkUrl?.takeIf { it.isNotBlank() },
            linkText = linkText?.trim()?.takeIf { it.isNotBlank() },
            imageUrl = imageUrl?.takeIf { it.isNotBlank() },
            videoUrl = videoUrl?.takeIf { it.isNotBlank() }
        )
    }

    fun dismissWebContextMenu() {
        _contextMenuState.value = null
    }

    // ---------- DOWNLOADS, STREAM DETECTION & LOCAL FILES ----------
    fun setShowDownloadsScreen(show: Boolean) {
        _showDownloadsScreen.value = show
    }

    fun setShowDetectedMediaSheet(show: Boolean) {
        _showDetectedMediaSheet.value = show
    }

    fun setShowVpnSheet(show: Boolean) {
        _showVpnSheet.value = show
    }

    fun requestOpenLocalFile() {
        _events.tryEmit(BrowserUiEvent.RequestOpenLocalFile)
    }

    fun requestImportVpnConfig() {
        _events.tryEmit(BrowserUiEvent.RequestImportVpnConfig)
    }

    fun dismissLocalViewer() {
        _localViewerTarget.value = null
    }

    fun getTabUrl(tabId: String): String? = _tabs.value.firstOrNull { it.id == tabId }?.url

    fun onMediaStreamDetected(tabId: String, media: DetectedMedia) {
        if (tabId == HOME_TAB_ID || isVideoDetectorEffectivelyHidden()) return
        _detectedMediaByTab.update { map ->
            val current = map[tabId].orEmpty()
            val existingIdx = current.indexOfFirst { it.url == media.url }
            val merged = if (existingIdx >= 0) {
                val old = current[existingIdx]
                val nextQuality = media.qualityLabel ?: old.qualityLabel
                val nextDur = media.durationMs ?: old.durationMs
                val nextSize = media.sizeBytes ?: old.sizeBytes
                val updated = old.copy(
                    qualityLabel = nextQuality,
                    durationMs = nextDur,
                    sizeBytes = nextSize,
                    isLikelyAd = old.isLikelyAd && media.isLikelyAd
                )
                if (updated == old) return@update map
                current.toMutableList().apply { set(existingIdx, updated) }
            } else {
                listOf(media) + current
            }
            map + (tabId to sortDetectedMedia(merged).take(30))
        }
    }

    private fun sortDetectedMedia(list: List<DetectedMedia>): List<DetectedMedia> {
        return list.sortedWith(
            compareBy<DetectedMedia> { it.isLikelyAd }
                .thenByDescending { it.durationMs ?: 0L }
                .thenByDescending { MediaStreamDetector.qualityRank(it.qualityLabel) }
                .thenByDescending { it.sizeBytes ?: 0L }
                .thenByDescending { it.detectedAt }
        )
    }

    fun fetchMetadataForTab(tabId: String, userAgent: String?) {
        val current = _detectedMediaByTab.value[tabId].orEmpty()
        val pending = current.filter { !it.metadataLoaded }
        if (pending.isEmpty()) return
        pending.forEach { item ->
            viewModelScope.launch(Dispatchers.IO) {
                val cookies = runCatching { CookieManager.getInstance().getCookie(item.url) }.getOrNull()
                val meta = MediaStreamDetector.fetchStreamMetadata(
                    media = item,
                    userAgent = userAgent,
                    cookies = cookies
                )
                _detectedMediaByTab.update { map ->
                    val list = map[tabId] ?: return@update map
                    val updated = list.map { m ->
                        if (m.url == item.url) {
                            m.copy(
                                sizeBytes = meta.sizeBytes ?: m.sizeBytes,
                                durationMs = meta.durationMs ?: m.durationMs,
                                qualityLabel = meta.qualityLabel ?: m.qualityLabel,
                                metadataLoaded = true
                            )
                        } else m
                    }
                    map + (tabId to sortDetectedMedia(updated))
                }
            }
        }
    }

    fun previewDetectedMedia(media: DetectedMedia, userAgent: String?) {
        _localViewerTarget.value = LocalViewerTarget.RemoteVideo(
            url = media.url,
            title = media.title,
            mimeType = media.mimeType,
            pageUrl = media.pageUrl,
            userAgent = userAgent
        )
    }

    fun setHideVideoDetector(hidden: Boolean) {
        repository.setHideVideoDetector(hidden)
        if (hidden) {
            _showDetectedMediaSheet.value = false
        }
    }

    fun setHideVideoPlayer(hidden: Boolean) {
        if (!hidden && repository.hideAllMode.value) return
        repository.setHideVideoPlayer(hidden)
        if (hidden) {
            _videoPlayerActive.value = false
        }
    }

    fun setHideAllMode(enabled: Boolean) {
        repository.setHideAllMode(enabled)
        if (enabled) {
            _videoPlayerActive.value = false
            _showVpnSheet.value = false
            _bookmarkSheet.value = null
            if (_activeTabId.value == HOME_TAB_ID) {
                val existingWeb = _tabs.value.firstOrNull { !it.isHome && !it.isNewTab }
                if (existingWeb != null) {
                    _activeTabId.value = existingWeb.id
                } else {
                    val googleTab = BrowserTab(
                        url = GOOGLE_HOME_URL,
                        title = "Google",
                        isHome = false,
                        isNewTab = false,
                        isLoading = true,
                        progress = 10
                    )
                    _tabs.update { it + googleTab }
                    assignFallbackTint(googleTab.id, GOOGLE_HOME_URL)
                    _activeTabId.value = googleTab.id
                }
                persistSession()
            } else if (getActiveTab().isNewTab) {
                openNewTab(GOOGLE_HOME_URL, makeActive = true)
            }
        }
    }

    fun setAskBeforeDownload(ask: Boolean) {
        repository.setAskBeforeDownload(ask)
    }

    fun requestPickDefaultDownloadFolder() {
        _events.tryEmit(BrowserUiEvent.RequestPickDefaultDownloadFolder)
    }

    fun requestPickPerDownloadFolder() {
        _events.tryEmit(BrowserUiEvent.RequestPickPerDownloadFolder)
    }

    fun onDefaultDownloadFolderPicked(treeUri: Uri) {
        val name = extractTreeFolderName(treeUri)
        repository.setDefaultDownloadFolder(treeUri, name)
        _events.tryEmit(
            BrowserUiEvent.ShowMessage(
                getApplication<Application>().getString(R.string.download_folder_updated_toast, name)
            )
        )
    }

    fun resetDefaultDownloadFolder() {
        repository.setDefaultDownloadFolder(null, "İndirilenler")
        _events.tryEmit(
            BrowserUiEvent.ShowMessage(
                getApplication<Application>().getString(R.string.download_folder_reset_toast)
            )
        )
    }

    fun requestPickVideoDownloadFolder() {
        _events.tryEmit(BrowserUiEvent.RequestPickVideoDownloadFolder)
    }

    fun onVideoDownloadFolderPicked(treeUri: Uri) {
        val name = extractTreeFolderName(treeUri)
        repository.setVideoDownloadFolder(treeUri, name)
        _events.tryEmit(
            BrowserUiEvent.ShowMessage(
                getApplication<Application>().getString(R.string.video_download_folder_updated_toast, name)
            )
        )
    }

    fun resetVideoDownloadFolder() {
        repository.setVideoDownloadFolder(null, "")
        _events.tryEmit(
            BrowserUiEvent.ShowMessage(
                getApplication<Application>().getString(R.string.video_download_folder_reset_toast)
            )
        )
    }

    fun onPerDownloadFolderPicked(treeUri: Uri) {
        val name = extractTreeFolderName(treeUri)
        _pendingDownload.update { current ->
            current?.copy(targetTreeUri = treeUri.toString(), targetFolderLabel = name)
        }
    }

    fun resetPendingDownloadFolderToDefault() {
        _pendingDownload.update { current ->
            current?.copy(
                targetTreeUri = null,
                targetFolderLabel = getApplication<Application>().getString(R.string.download_folder_default)
            )
        }
    }

    fun requestDirectDownload(
        url: String,
        userAgent: String? = null,
        contentDisposition: String? = null,
        mimeType: String? = null,
        suggestedTitle: String? = null,
        referer: String? = null
    ) {
        if (repository.askBeforeDownload.value) {
            val suggested = suggestedTitle?.trim()?.takeIf { it.isNotBlank() }
                ?: downloadManager.suggestFileName(url, contentDisposition, mimeType)
            val defTree = repository.defaultDownloadTreeUri.value
            val defLabel = if (defTree != null) {
                repository.defaultDownloadFolderName.value
            } else {
                getApplication<Application>().getString(R.string.download_folder_default)
            }
            _pendingDownload.value = PendingDownloadRequest(
                url = url,
                suggestedFileName = suggested,
                mimeType = mimeType ?: "application/octet-stream",
                userAgent = userAgent,
                contentDisposition = contentDisposition,
                referer = referer,
                targetTreeUri = defTree,
                targetFolderLabel = defLabel
            )
        } else {
            startDirectDownload(
                url = url,
                userAgent = userAgent,
                contentDisposition = contentDisposition,
                mimeType = mimeType,
                suggestedTitle = suggestedTitle,
                referer = referer,
                targetTreeUri = repository.defaultDownloadTreeUri.value
            )
        }
    }

    fun requestMediaStreamDownload(media: DetectedMedia, pageTitle: String? = null, userAgent: String? = null) {
        if (MediaStreamDetector.isYouTubeUrl(media.url) || MediaStreamDetector.isYouTubeUrl(media.pageUrl)) {
            _events.tryEmit(BrowserUiEvent.ShowMessage(getApplication<Application>().getString(R.string.downloads_youtube_blocked)))
            return
        }
        if (MediaStreamDetector.hasDrmTokenInUrl(media.url)) {
            _events.tryEmit(BrowserUiEvent.ShowMessage(getApplication<Application>().getString(R.string.downloads_drm_blocked)))
            return
        }
        val chosenVideoTree = repository.videoDownloadTreeUri.value ?: repository.defaultDownloadTreeUri.value
        val chosenVideoLabel = when {
            repository.videoDownloadTreeUri.value != null -> repository.videoDownloadFolderName.value
            repository.defaultDownloadTreeUri.value != null -> repository.defaultDownloadFolderName.value
            else -> getApplication<Application>().getString(R.string.download_folder_default)
        }
        if (repository.askBeforeDownload.value) {
            val baseName = (pageTitle?.trim()?.takeIf { it.isNotBlank() && it.length <= 80 }
                ?: media.title.ifBlank { "video" })
                .let { downloadManager.sanitizeFileName(it) }
                .removeSuffix(media.type.defaultExt)
                .ifBlank { "video" }
            val suggested = if (media.type == MediaStreamType.MP4) "$baseName.mp4" else baseName
            _pendingDownload.value = PendingDownloadRequest(
                url = media.url,
                suggestedFileName = suggested,
                mimeType = media.mimeType,
                userAgent = userAgent,
                referer = media.pageUrl.takeIf { it.isNotBlank() },
                streamMedia = media,
                targetTreeUri = chosenVideoTree,
                targetFolderLabel = chosenVideoLabel
            )
        } else {
            startMediaStreamDownload(
                media = media,
                pageTitle = pageTitle,
                userAgent = userAgent,
                targetTreeUri = chosenVideoTree
            )
        }
    }

    fun confirmPendingDownload(finalFileName: String) {
        val req = _pendingDownload.value ?: return
        _pendingDownload.value = null
        val safeName = finalFileName.trim().ifBlank { req.suggestedFileName }
        val stagedPath = req.inlineTempFilePath
        if (stagedPath != null) {
            _events.tryEmit(BrowserUiEvent.RequestNotificationPermission)
            viewModelScope.launch {
                val res = withContext(Dispatchers.IO) {
                    downloadManager.enqueueStagedFileDownload(
                        tempFilePath = stagedPath,
                        fileName = safeName,
                        mimeType = req.mimeType,
                        targetTreeUri = req.targetTreeUri
                    )
                }
                res.onSuccess { rec ->
                    _events.tryEmit(BrowserUiEvent.ShowDownloadStarted(rec.title))
                }.onFailure { err ->
                    _events.tryEmit(BrowserUiEvent.ShowMessage(err.message ?: "İndirme başlatılamadı"))
                }
            }
            return
        }
        val stream = req.streamMedia
        if (stream != null) {
            startMediaStreamDownload(
                media = stream,
                pageTitle = safeName,
                userAgent = req.userAgent,
                customFileName = safeName,
                targetTreeUri = req.targetTreeUri
            )
        } else {
            startDirectDownload(
                url = req.url,
                userAgent = req.userAgent,
                contentDisposition = req.contentDisposition,
                mimeType = req.mimeType,
                suggestedTitle = safeName,
                referer = req.referer,
                customFileName = safeName,
                targetTreeUri = req.targetTreeUri
            )
        }
    }

    fun dismissPendingDownload() {
        val staged = _pendingDownload.value?.inlineTempFilePath
        if (staged != null) {
            runCatching { File(staged).delete() }
        }
        _pendingDownload.value = null
    }

    fun requestDataUrlDownload(
        dataUrl: String,
        fileName: String? = null,
        mimeType: String? = null
    ) {
        viewModelScope.launch {
            val app = getApplication<Application>()
            val staged = withContext(Dispatchers.IO) {
                runCatching {
                    val commaIdx = dataUrl.indexOf(',')
                    if (commaIdx <= 0) error("Geçersiz veri bağlantısı")
                    val header = dataUrl.substring(5, commaIdx)
                    val payload = dataUrl.substring(commaIdx + 1)
                    val isBase64 = header.contains(";base64", ignoreCase = true)
                    val parsedMime = header.substringBefore(';').trim()
                        .ifBlank { mimeType?.trim().orEmpty() }
                        .ifBlank { "application/octet-stream" }
                    val bytes = if (isBase64) {
                        Base64.decode(payload, Base64.DEFAULT)
                    } else {
                        Uri.decode(payload).toByteArray(StandardCharsets.UTF_8)
                    }
                    val ext = MimeTypeMap.getSingleton().getExtensionFromMimeType(parsedMime) ?: "bin"
                    val baseName = fileName?.trim()?.takeIf { it.isNotBlank() && it != "downloadfile.bin" }
                        ?: "xopener_${System.currentTimeMillis()}.$ext"
                    val finalName = downloadManager.sanitizeFileName(baseName).ifBlank { "xopener_${System.currentTimeMillis()}.$ext" }
                    val dir = File(app.cacheDir, "staged_downloads").apply { mkdirs() }
                    val tempFile = File(dir, "dl_${System.currentTimeMillis()}_${UUID.randomUUID().toString().take(6)}.tmp")
                    tempFile.writeBytes(bytes)
                    Triple(tempFile.absolutePath, finalName, parsedMime)
                }
            }
            staged.onSuccess { (path, suggestedName, resolvedMime) ->
                if (repository.askBeforeDownload.value) {
                    val defTree = repository.defaultDownloadTreeUri.value
                    val defLabel = if (defTree != null) {
                        repository.defaultDownloadFolderName.value
                    } else {
                        app.getString(R.string.download_folder_default)
                    }
                    _pendingDownload.value = PendingDownloadRequest(
                        url = "blob://$suggestedName",
                        suggestedFileName = suggestedName,
                        mimeType = resolvedMime,
                        targetTreeUri = defTree,
                        targetFolderLabel = defLabel,
                        inlineTempFilePath = path
                    )
                } else {
                    _events.tryEmit(BrowserUiEvent.RequestNotificationPermission)
                    val res = withContext(Dispatchers.IO) {
                        downloadManager.enqueueStagedFileDownload(
                            tempFilePath = path,
                            fileName = suggestedName,
                            mimeType = resolvedMime,
                            targetTreeUri = repository.defaultDownloadTreeUri.value
                        )
                    }
                    res.onSuccess { rec ->
                        _events.tryEmit(BrowserUiEvent.ShowDownloadStarted(rec.title))
                    }.onFailure { err ->
                        _events.tryEmit(BrowserUiEvent.ShowMessage(err.message ?: "İndirme başlatılamadı"))
                    }
                }
            }.onFailure {
                _events.tryEmit(BrowserUiEvent.ShowMessage(app.getString(R.string.downloads_open_failed)))
            }
        }
    }

    // ---------- OAUTH POPUP WEBVIEW ----------
    fun showPopupWebView(popup: WebView) {
        _popupWebView.value = popup
    }

    fun dismissPopupWebView(popup: WebView? = null) {
        val current = _popupWebView.value ?: return
        if (popup == null || popup === current) {
            _popupWebView.value = null
            runCatching {
                CookieManager.getInstance().flush()
                current.destroy()
            }
        }
    }

    // ---------- PER-SITE WEB PERMISSIONS (CAMERA / MIC / LOCATION / PROTECTED MEDIA) ----------
    fun getSitePermissions(host: String): Map<SitePermissionType, SitePermissionDecision> {
        return repository.getAllSitePermissions(host)
    }

    fun isAndroidPermissionGranted(type: SitePermissionType): Boolean {
        val perms = type.androidPermissions
        if (perms.isEmpty()) return true
        val app = getApplication<Application>()
        return if (type == SitePermissionType.LOCATION) {
            perms.any { ContextCompat.checkSelfPermission(app, it) == PackageManager.PERMISSION_GRANTED }
        } else {
            perms.all { ContextCompat.checkSelfPermission(app, it) == PackageManager.PERMISSION_GRANTED }
        }
    }

    fun requestOsPermissionsForType(type: SitePermissionType) {
        val missing = missingAndroidPermissions(listOf(type))
        if (missing.isEmpty()) {
            _sitePermissionVersion.update { it + 1 }
            return
        }
        pendingOsPermissionCallback = { _ ->
            _sitePermissionVersion.update { it + 1 }
        }
        _events.tryEmit(BrowserUiEvent.RequestAndroidPermissions(missing))
    }

    fun setSitePermission(host: String, type: SitePermissionType, decision: SitePermissionDecision) {
        repository.setSitePermission(host, type, decision)
        _sitePermissionVersion.update { it + 1 }
        if (decision == SitePermissionDecision.ALLOW && !isAndroidPermissionGranted(type)) {
            requestOsPermissionsForType(type)
        }
    }

    private fun missingAndroidPermissions(types: List<SitePermissionType>): List<String> {
        val app = getApplication<Application>()
        val needed = LinkedHashSet<String>()
        types.forEach { t ->
            if (!isAndroidPermissionGranted(t)) {
                needed.addAll(t.androidPermissions)
            }
        }
        return needed.filter {
            ContextCompat.checkSelfPermission(app, it) != PackageManager.PERMISSION_GRANTED
        }
    }

    fun onRuntimePermissionsResult(results: Map<String, Boolean>) {
        val cb = pendingOsPermissionCallback
        pendingOsPermissionCallback = null
        cb?.invoke(results)
        _sitePermissionVersion.update { it + 1 }
    }

    fun handleWebPermissionRequest(host: String, request: PermissionRequest) {
        val types = SitePermissionType.fromWebResources(request.resources)
        if (types.isEmpty()) {
            request.deny()
            return
        }
        val decisions = types.map { repository.getSitePermission(host, it) }
        if (decisions.any { it == SitePermissionDecision.BLOCK }) {
            request.deny()
            return
        }
        if (decisions.all { it == SitePermissionDecision.ALLOW }) {
            grantWebPermissionWithOsCheck(request, types)
            return
        }
        // Cancel any stale pending request cleanly
        runCatching { pendingPermissionRequest?.deny() }
        pendingPermissionRequest = request
        pendingPermissionHost = host
        pendingPermissionTypes = types
        _pendingWebPermissionPrompt.value = PendingWebPermissionPrompt(
            host = host,
            types = types,
            isGeolocation = false
        )
    }

    fun handleGeolocationRequest(host: String, origin: String, callback: GeolocationPermissions.Callback) {
        val decision = repository.getSitePermission(host, SitePermissionType.LOCATION)
        when (decision) {
            SitePermissionDecision.BLOCK -> callback.invoke(origin, false, false)
            SitePermissionDecision.ALLOW -> grantGeolocationWithOsCheck(origin, callback)
            SitePermissionDecision.ASK -> {
                runCatching { pendingGeoCallback?.invoke(pendingGeoOrigin ?: "", false, false) }
                pendingGeoOrigin = origin
                pendingGeoHost = host
                pendingGeoCallback = callback
                _pendingWebPermissionPrompt.value = PendingWebPermissionPrompt(
                    host = host,
                    types = listOf(SitePermissionType.LOCATION),
                    isGeolocation = true
                )
            }
        }
    }

    fun resolvePendingWebPermissionPrompt(allow: Boolean) {
        val prompt = _pendingWebPermissionPrompt.value ?: return
        _pendingWebPermissionPrompt.value = null
        val decision = if (allow) SitePermissionDecision.ALLOW else SitePermissionDecision.BLOCK
        prompt.types.forEach { repository.setSitePermission(prompt.host, it, decision) }
        _sitePermissionVersion.update { it + 1 }

        if (prompt.isGeolocation) {
            val origin = pendingGeoOrigin ?: ""
            val cb = pendingGeoCallback
            pendingGeoOrigin = null
            pendingGeoHost = null
            pendingGeoCallback = null
            if (cb != null) {
                if (allow) grantGeolocationWithOsCheck(origin, cb) else cb.invoke(origin, false, false)
            }
        } else {
            val req = pendingPermissionRequest
            val types = pendingPermissionTypes
            pendingPermissionRequest = null
            pendingPermissionHost = null
            pendingPermissionTypes = emptyList()
            if (req != null) {
                if (allow) grantWebPermissionWithOsCheck(req, types) else req.deny()
            }
        }
    }

    private fun grantWebPermissionWithOsCheck(request: PermissionRequest, types: List<SitePermissionType>) {
        val missing = missingAndroidPermissions(types)
        if (missing.isEmpty()) {
            val allowedResources = types.mapNotNull { it.webResource }.toTypedArray()
            runCatching { request.grant(allowedResources) }.onFailure { request.deny() }
            return
        }
        pendingOsPermissionCallback = { _ ->
            val grantedResources = types.filter { isAndroidPermissionGranted(it) }
                .mapNotNull { it.webResource }
                .toTypedArray()
            if (grantedResources.isNotEmpty()) {
                runCatching { request.grant(grantedResources) }.onFailure { request.deny() }
            } else {
                request.deny()
            }
        }
        _events.tryEmit(BrowserUiEvent.RequestAndroidPermissions(missing))
    }

    private fun grantGeolocationWithOsCheck(origin: String, callback: GeolocationPermissions.Callback) {
        val missing = missingAndroidPermissions(listOf(SitePermissionType.LOCATION))
        if (missing.isEmpty()) {
            callback.invoke(origin, true, false)
            return
        }
        pendingOsPermissionCallback = { _ ->
            val granted = isAndroidPermissionGranted(SitePermissionType.LOCATION)
            callback.invoke(origin, granted, false)
        }
        _events.tryEmit(BrowserUiEvent.RequestAndroidPermissions(missing))
    }

    fun startDirectDownload(
        url: String,
        userAgent: String? = null,
        contentDisposition: String? = null,
        mimeType: String? = null,
        suggestedTitle: String? = null,
        referer: String? = null,
        customFileName: String? = null,
        targetTreeUri: String? = null
    ) {
        _events.tryEmit(BrowserUiEvent.RequestNotificationPermission)
        downloadManager.enqueueDirectDownload(
            url = url,
            userAgent = userAgent,
            contentDisposition = contentDisposition,
            mimeType = mimeType,
            suggestedTitle = suggestedTitle,
            referer = referer,
            customFileName = customFileName,
            targetTreeUri = targetTreeUri
        ).onSuccess { rec ->
            _events.tryEmit(BrowserUiEvent.ShowDownloadStarted(rec.title))
        }.onFailure { err ->
            _events.tryEmit(BrowserUiEvent.ShowMessage(err.message ?: "İndirme başlatılamadı"))
        }
    }

    fun startMediaStreamDownload(
        media: DetectedMedia,
        pageTitle: String? = null,
        userAgent: String? = null,
        customFileName: String? = null,
        targetTreeUri: String? = null
    ) {
        val app = getApplication<Application>()
        val resolvedTree = targetTreeUri ?: repository.videoDownloadTreeUri.value ?: repository.defaultDownloadTreeUri.value
        if (resolvedTree != null) {
            if (!downloadManager.verifySafFolderWritable(resolvedTree)) {
                _events.tryEmit(
                    BrowserUiEvent.ShowMessage(app.getString(R.string.video_download_folder_missing_toast))
                )
                return
            }
        } else {
            _events.tryEmit(
                BrowserUiEvent.ShowMessage(app.getString(R.string.video_download_folder_not_selected_toast))
            )
        }
        _events.tryEmit(BrowserUiEvent.RequestNotificationPermission)
        downloadManager.enqueueMediaStream(
            media = media,
            pageTitle = pageTitle,
            userAgent = userAgent,
            customFileName = customFileName,
            targetTreeUri = resolvedTree
        ) { result ->
            result.onSuccess { rec ->
                _events.tryEmit(BrowserUiEvent.ShowDownloadStarted(rec.title))
            }.onFailure { err ->
                _events.tryEmit(BrowserUiEvent.ShowMessage(err.message ?: "İndirme başlatılamadı"))
            }
        }
    }

    // ---------- PERMANENT VIDEO PLAYER GALLERY TAB ----------
    fun openVideoPlayerTab() {
        if (isVideoPlayerEffectivelyHidden()) return
        _videoPlayerActive.value = true
        val folderUri = repository.videoPlayerFolderUri.value
        if (folderUri != null && _videoPlayerItems.value.isEmpty()) {
            refreshVideoPlayerFolder()
        } else if (folderUri != null) {
            _videoPlayerWatchedKeys.value = repository.getWatchedVideoKeys(folderUri)
        }
    }

    fun closeVideoPlayerTab() {
        _videoPlayerActive.value = false
    }

    fun requestPickVideoPlayerFolder() {
        _events.tryEmit(BrowserUiEvent.RequestPickVideoPlayerFolder)
    }

    fun onVideoPlayerFolderPicked(treeUri: Uri) {
        val name = extractTreeFolderName(treeUri)
        repository.setVideoPlayerFolder(treeUri, name)
        _events.tryEmit(
            BrowserUiEvent.ShowMessage(
                getApplication<Application>().getString(R.string.video_player_folder_selected_toast, name)
            )
        )
        refreshVideoPlayerFolder()
    }

    fun refreshVideoPlayerFolder() {
        val folderUri = repository.videoPlayerFolderUri.value ?: run {
            _videoPlayerItems.value = emptyList()
            _videoPlayerWatchedKeys.value = emptySet()
            return
        }
        viewModelScope.launch {
            _videoPlayerLoading.value = true
            _videoPlayerWatchedKeys.value = repository.getWatchedVideoKeys(folderUri)
            val list = scanVideosInTree(getApplication(), folderUri)
            _videoPlayerItems.value = list
            _videoPlayerLoading.value = false
        }
    }

    fun openGalleryVideo(item: GalleryVideoItem) {
        val folderUri = repository.videoPlayerFolderUri.value
        if (folderUri != null) {
            repository.markVideoWatched(folderUri, item.key)
            _videoPlayerWatchedKeys.value = repository.getWatchedVideoKeys(folderUri)
        }
        _localViewerTarget.value = LocalViewerTarget.VideoUri(uri = item.uri, title = item.name)
    }

    fun openRandomUnwatchedVideo() {
        val allVideos = _videoPlayerItems.value
        if (allVideos.isEmpty()) return
        val watched = _videoPlayerWatchedKeys.value
        val unwatched = allVideos.filter { it.key !in watched }
        val pool = if (unwatched.isEmpty()) {
            val folderUri = repository.videoPlayerFolderUri.value
            if (folderUri != null) {
                repository.resetWatchedVideos(folderUri)
            }
            _videoPlayerWatchedKeys.value = emptySet()
            allVideos
        } else {
            unwatched
        }
        openGalleryVideo(pool.random())
    }

    fun resetVideoPlayerWatchedDots() {
        val folderUri = repository.videoPlayerFolderUri.value ?: return
        repository.resetWatchedVideos(folderUri)
        _videoPlayerWatchedKeys.value = emptySet()
        _events.tryEmit(
            BrowserUiEvent.ShowMessage(
                getApplication<Application>().getString(R.string.video_player_reset_dots_toast)
            )
        )
    }

    fun getVideoTimestamps(videoKey: String): List<Long> =
        repository.getVideoTimestamps(videoKey)

    fun addVideoTimestamp(videoKey: String, positionMs: Long): List<Long> =
        repository.addVideoTimestamp(videoKey, positionMs)

    fun removeVideoTimestamp(videoKey: String, positionMs: Long): List<Long> =
        repository.removeVideoTimestamp(videoKey, positionMs)

    fun getVideoShorts(videoKey: String): List<com.example.data.VideoShortSegment> =
        repository.getVideoShorts(videoKey)

    fun getAllVideoShorts(): List<com.example.data.VideoShortSegment> =
        repository.getAllVideoShorts()

    fun upsertVideoShort(segment: com.example.data.VideoShortSegment): List<com.example.data.VideoShortSegment> {
        val updated = repository.upsertVideoShort(segment)
        _videoShortsVersion.update { it + 1 }
        return updated
    }

    fun removeVideoShort(videoKey: String, segmentId: String): List<com.example.data.VideoShortSegment> {
        val updated = repository.removeVideoShort(videoKey, segmentId)
        _videoShortsVersion.update { it + 1 }
        return updated
    }

    fun openShortsPlayer() {
        _showShortsPlayer.value = true
    }

    fun closeShortsPlayer() {
        _showShortsPlayer.value = false
    }

    fun setShowVideoDisplaySettings(show: Boolean) {
        _showVideoDisplaySettings.value = show
    }

    fun updateVideoDisplaySettings(settings: com.example.data.VideoDisplaySettings) {
        repository.setVideoDisplaySettings(settings)
    }

    fun updateShortsDisplaySettings(settings: com.example.data.VideoDisplaySettings) {
        repository.setShortsDisplaySettings(settings)
    }

    private fun extractTreeFolderName(treeUri: Uri): String {
        val raw = runCatching { DocumentsContract.getTreeDocumentId(treeUri) }.getOrNull().orEmpty()
        val afterColon = raw.substringAfter(':', raw)
        val last = afterColon.trimEnd('/').substringAfterLast('/').ifBlank { "Klasör" }
        return last
    }

    fun startVideoUrlDownload(videoUrl: String, pageTitle: String? = null, pageUrl: String? = null, userAgent: String? = null) {
        if (MediaStreamDetector.isYouTubeUrl(videoUrl) || MediaStreamDetector.isYouTubeUrl(pageUrl.orEmpty())) {
            _events.tryEmit(BrowserUiEvent.ShowMessage(getApplication<Application>().getString(R.string.downloads_youtube_blocked)))
            return
        }
        val lower = videoUrl.lowercase(Locale.ROOT)
        val type = when {
            lower.contains(".m3u8") -> MediaStreamType.HLS
            lower.contains(".mpd") -> MediaStreamType.DASH
            else -> MediaStreamType.MP4
        }
        startMediaStreamDownload(
            media = DetectedMedia(
                url = videoUrl,
                type = type,
                title = pageTitle?.takeIf { it.isNotBlank() } ?: "video",
                mimeType = type.mimeType,
                pageUrl = pageUrl.orEmpty()
            ),
            pageTitle = pageTitle,
            userAgent = userAgent
        )
    }

    fun openDownloadRecord(record: DownloadRecord) {
        if (record.backend == DownloadBackend.MEDIA3 && record.media3RequestId != null) {
            _localViewerTarget.value = LocalViewerTarget.Media3Offline(
                requestId = record.media3RequestId,
                title = record.title
            )
            return
        }
        val uri = downloadManager.getDownloadedContentUri(record)
        if (uri == null) {
            _events.tryEmit(BrowserUiEvent.ShowMessage(getApplication<Application>().getString(R.string.downloads_open_failed)))
            return
        }
        openLocalFileUri(uri, record.mimeType, record.title)
    }

    fun shareDownloadRecord(record: DownloadRecord) {
        val intent = downloadManager.buildShareIntent(record) ?: run {
            _events.tryEmit(BrowserUiEvent.ShowMessage(getApplication<Application>().getString(R.string.downloads_open_failed)))
            return
        }
        runCatching {
            val chooser = Intent.createChooser(intent, record.title).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            getApplication<Application>().startActivity(chooser)
        }.onFailure {
            _events.tryEmit(BrowserUiEvent.ShowMessage(getApplication<Application>().getString(R.string.downloads_open_failed)))
        }
    }

    fun openLocalFileUri(uri: Uri, mimeHint: String? = null, titleHint: String? = null) {
        val app = getApplication<Application>()
        val mime = (mimeHint?.takeIf { it.isNotBlank() && it != "*/*" }
            ?: runCatching { app.contentResolver.getType(uri) }.getOrNull()
            ?: "").lowercase(Locale.ROOT)
        val displayName = titleHint?.takeIf { it.isNotBlank() }
            ?: queryUriDisplayName(uri)
            ?: uri.lastPathSegment
            ?: "Dosya"
        val lowerName = displayName.lowercase(Locale.ROOT)

        when {
            mime.startsWith("video/") || mime.startsWith("audio/") ||
                lowerName.endsWith(".mp4") || lowerName.endsWith(".mkv") ||
                lowerName.endsWith(".webm") || lowerName.endsWith(".mov") ||
                lowerName.endsWith(".avi") || lowerName.endsWith(".3gp") ||
                lowerName.endsWith(".m4v") || lowerName.endsWith(".ts") ||
                lowerName.endsWith(".mp3") ||
                lowerName.endsWith(".wav") || lowerName.endsWith(".m4a") ||
                lowerName.endsWith(".aac") || lowerName.endsWith(".ogg") ||
                lowerName.endsWith(".flac") || lowerName.endsWith(".opus") -> {
                _localViewerTarget.value = LocalViewerTarget.VideoUri(uri = uri, title = displayName)
            }
            mime.contains("svg") || lowerName.endsWith(".svg") ||
                mime.contains("html") || lowerName.endsWith(".html") ||
                lowerName.endsWith(".htm") || lowerName.endsWith(".xhtml") -> {
                val ext = if (mime.contains("svg") || lowerName.endsWith(".svg")) "svg" else "html"
                viewModelScope.launch {
                    val token = UUID.randomUUID().toString().replace("-", "").take(16)
                    val destFile = File(localHtmlDir, "$token.$ext")
                    val copied = withContext(Dispatchers.IO) {
                        runCatching {
                            app.contentResolver.openInputStream(uri)?.use { input ->
                                destFile.outputStream().use { out -> input.copyTo(out) }
                            } ?: error("Dosya okunamadı")
                        }.isSuccess
                    }
                    if (copied) {
                        localHtmlFiles[token] = destFile
                        val virtualUrl = "$XOPENER_ORIGIN/local/$token.$ext"
                        _showDownloadsScreen.value = false
                        openNewTab(virtualUrl, makeActive = true)
                    } else {
                        _events.tryEmit(BrowserUiEvent.ShowMessage(app.getString(R.string.downloads_open_failed)))
                    }
                }
            }
            mime.startsWith("image/") || lowerName.endsWith(".jpg") || lowerName.endsWith(".jpeg") ||
                lowerName.endsWith(".png") || lowerName.endsWith(".webp") ||
                lowerName.endsWith(".gif") || lowerName.endsWith(".bmp") -> {
                _localViewerTarget.value = LocalViewerTarget.ImageUri(uri = uri, title = displayName)
            }
            mime == "application/pdf" || lowerName.endsWith(".pdf") -> {
                _localViewerTarget.value = LocalViewerTarget.PdfUri(uri = uri, title = displayName)
            }
            mime.startsWith("text/") || mime == "application/json" || mime == "application/xml" ||
                mime == "application/javascript" ||
                lowerName.endsWith(".txt") || lowerName.endsWith(".log") ||
                lowerName.endsWith(".md") || lowerName.endsWith(".csv") ||
                lowerName.endsWith(".json") || lowerName.endsWith(".xml") ||
                lowerName.endsWith(".js") || lowerName.endsWith(".css") ||
                lowerName.endsWith(".kt") || lowerName.endsWith(".java") ||
                lowerName.endsWith(".py") || lowerName.endsWith(".ini") ||
                lowerName.endsWith(".conf") || lowerName.endsWith(".yaml") ||
                lowerName.endsWith(".yml") -> {
                _localViewerTarget.value = LocalViewerTarget.TextUri(uri = uri, title = displayName)
            }
            else -> {
                // Fallback to another app (excluding self so we never loop back into Xopener)
                runCatching {
                    val baseIntent = Intent(Intent.ACTION_VIEW).apply {
                        setDataAndType(uri, mime.ifBlank { "*/*" })
                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    }
                    val candidates = app.packageManager.queryIntentActivities(baseIntent, 0)
                        .filter { it.activityInfo.packageName != app.packageName }
                    val targetInfo = candidates.firstOrNull()
                        ?: error("Uygun uygulama yok")
                    val targetIntent = Intent(baseIntent).apply {
                        setClassName(targetInfo.activityInfo.packageName, targetInfo.activityInfo.name)
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                    app.startActivity(targetIntent)
                }.onFailure {
                    _events.tryEmit(BrowserUiEvent.ShowMessage(app.getString(R.string.viewer_unsupported_file)))
                }
            }
        }
    }

    fun openLocalHtmlStream(path: String): InputStream? {
        if (!path.startsWith("/local/")) return null
        val ext = when {
            path.endsWith(".html") -> ".html"
            path.endsWith(".svg") -> ".svg"
            else -> return null
        }
        val token = path.removePrefix("/local/").removeSuffix(ext)
        if (!token.matches(Regex("^[a-f0-9]{8,32}$"))) return null
        val file = localHtmlFiles[token] ?: File(localHtmlDir, "$token$ext").takeIf { it.exists() } ?: return null
        return runCatching { file.inputStream() }.getOrNull()
    }

    private fun queryUriDisplayName(uri: Uri): String? {
        return runCatching {
            getApplication<Application>().contentResolver
                .query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                ?.use { c -> if (c.moveToFirst()) c.getString(0) else null }
        }.getOrNull()
    }

    // ---------- WIREGUARD VPN ----------
    fun toggleVpn(enable: Boolean) {
        // Explicit user action clears any pending per-site restore baseline
        vpnStateBeforeSiteOverride = null
        vpnPermissionPromptedForHost = null
        lastAutoVpnKey = null
        setVpnEnabledInternal(enable)
    }

    private fun setVpnEnabledInternal(enable: Boolean) {
        if (enable) {
            val prepareIntent = vpnManager.prepareVpnIntent()
            if (prepareIntent != null) {
                _events.tryEmit(BrowserUiEvent.RequestVpnConnectPermission)
            } else {
                connectVpnConfirmed()
            }
        } else {
            vpnManager.disconnect()
        }
    }

    fun connectVpnConfirmed() {
        vpnPermissionPromptedForHost = null
        vpnManager.connect { err ->
            _events.tryEmit(BrowserUiEvent.ShowMessage(err))
        }
    }

    fun onVpnPermissionDenied() {
        _events.tryEmit(BrowserUiEvent.ShowMessage(getApplication<Application>().getString(R.string.vpn_permission_denied)))
    }

    fun importWireGuardConfig(uri: Uri) {
        viewModelScope.launch {
            val app = getApplication<Application>()
            vpnManager.parseConfigForImport(uri)
                .onSuccess { pending ->
                    _pendingVpnImport.value = pending
                }
                .onFailure { err ->
                    _events.tryEmit(
                        BrowserUiEvent.ShowMessage(
                            app.getString(R.string.vpn_invalid_conf_toast, err.message ?: "Bilinmeyen hata")
                        )
                    )
                }
        }
    }

    fun confirmImportVpnProfile(nickname: String) {
        val pending = _pendingVpnImport.value ?: return
        _pendingVpnImport.value = null
        val saved = vpnManager.saveImportedProfile(pending, nickname)
        _events.tryEmit(
            BrowserUiEvent.ShowMessage(
                getApplication<Application>().getString(R.string.vpn_imported_toast, saved.name)
            )
        )
    }

    fun dismissPendingVpnImport() {
        _pendingVpnImport.value = null
    }

    fun selectVpnProfile(profileId: String) {
        vpnManager.selectProfile(profileId)
    }

    fun renameVpnProfile(profileId: String, nickname: String) {
        vpnManager.renameProfile(profileId, nickname)
        _events.tryEmit(
            BrowserUiEvent.ShowMessage(
                getApplication<Application>().getString(R.string.vpn_profile_renamed_toast)
            )
        )
    }

    fun removeVpnProfile(profileId: String) {
        vpnManager.removeProfile(profileId)
        _events.tryEmit(BrowserUiEvent.ShowMessage(getApplication<Application>().getString(R.string.vpn_removed_toast)))
    }

    // ---------- AD BLOCK PROVIDERS ----------
    fun addAdBlockProvider(url: String, customName: String) {
        viewModelScope.launch {
            _providerLoading.value = true
            repository.addOrRefreshAdBlockProvider(url, customName)
                .onSuccess { p ->
                    reloadAdBlockRulesSuspend()
                    _events.tryEmit(BrowserUiEvent.ShowMessage("Sağlayıcı eklendi: ${p.name} (${p.domainCount} kural)"))
                }
                .onFailure { err ->
                    _events.tryEmit(BrowserUiEvent.ShowMessage("Liste indirilemedi: ${err.localizedMessage ?: "hata"}"))
                }
            _providerLoading.value = false
        }
    }

    fun refreshAdBlockProvider(provider: AdBlockProvider) {
        viewModelScope.launch {
            _providerLoading.value = true
            repository.addOrRefreshAdBlockProvider(provider.url, provider.name, existingId = provider.id)
                .onSuccess { p ->
                    reloadAdBlockRulesSuspend()
                    _events.tryEmit(BrowserUiEvent.ShowMessage("Güncellendi: ${p.name} (${p.domainCount} kural)"))
                }
                .onFailure { err ->
                    _events.tryEmit(BrowserUiEvent.ShowMessage("Güncellenemedi: ${err.localizedMessage ?: "hata"}"))
                }
            _providerLoading.value = false
        }
    }

    fun refreshAllAdBlockProviders() {
        val current = repository.adBlockProviders.value
        if (current.isEmpty()) return
        viewModelScope.launch {
            _providerLoading.value = true
            var okCount = 0
            var failCount = 0
            current.forEach { provider ->
                repository.addOrRefreshAdBlockProvider(provider.url, provider.name, existingId = provider.id)
                    .onSuccess { okCount++ }
                    .onFailure { failCount++ }
            }
            reloadAdBlockRulesSuspend()
            _providerLoading.value = false
            val msg = if (failCount == 0) {
                "Tüm listeler güncellendi ($okCount)"
            } else {
                "$okCount liste güncellendi, $failCount başarısız oldu"
            }
            _events.tryEmit(BrowserUiEvent.ShowMessage(msg))
        }
    }

    fun toggleAdBlockProvider(id: String, enabled: Boolean) {
        repository.toggleAdBlockProvider(id, enabled)
        reloadAdBlockRulesAsync()
    }

    fun removeAdBlockProvider(id: String) {
        repository.removeAdBlockProvider(id)
        reloadAdBlockRulesAsync()
        _events.tryEmit(BrowserUiEvent.ShowMessage("Sağlayıcı kaldırıldı"))
    }

    // ---------- CUSTOM HTML UPDATES ----------
    fun requestOpenHtmlPicker() {
        _events.tryEmit(BrowserUiEvent.RequestOpenHtmlPicker)
    }

    fun onCustomHtmlPicked(uri: Uri) {
        viewModelScope.launch {
            htmlManager.importCustomHtml(uri).onSuccess { info ->
                _events.tryEmit(BrowserUiEvent.ReloadTab(HOME_TAB_ID))
                val msg = if (info.missingHooks.isNotEmpty()) {
                    "HTML güncellendi (${info.fileName}) · ${info.missingHooks.size} kritik öğe eksik"
                } else {
                    "Xopener HTML güncellendi: ${info.fileName}"
                }
                _events.tryEmit(BrowserUiEvent.ShowMessage(msg))
            }.onFailure { err ->
                _events.tryEmit(
                    BrowserUiEvent.ShowMessage(err.localizedMessage ?: "HTML yüklenemedi")
                )
            }
        }
    }

    fun resetCustomHtmlToDefault() {
        htmlManager.resetToDefault()
        _events.tryEmit(BrowserUiEvent.ReloadTab(HOME_TAB_ID))
        _events.tryEmit(BrowserUiEvent.ShowMessage("Varsayılan Xopener HTML geri yüklendi"))
    }

    fun saveBridgeMapping(mapping: HtmlBridgeMapping) {
        val (info, hadSanitized) = htmlManager.saveBridgeMapping(mapping)
        _events.tryEmit(BrowserUiEvent.ReloadTab(HOME_TAB_ID))
        val msg = buildString {
            append("Köprü eşleştirmesi güncellendi")
            if (info.missingHooks.isNotEmpty()) {
                append(" · ${info.missingHooks.size} öğe bulunamadı")
            }
            if (hadSanitized) {
                append(" (geçersiz karakterler temizlendi)")
            }
        }
        _events.tryEmit(BrowserUiEvent.ShowMessage(msg))
    }

    fun resetBridgeMapping() {
        htmlManager.resetBridgeMapping()
        _events.tryEmit(BrowserUiEvent.ReloadTab(HOME_TAB_ID))
        _events.tryEmit(BrowserUiEvent.ShowMessage("Köprü eşleştirmesi varsayılana döndü"))
    }

    // ---------- AD BLOCKER CONTROLS ----------
    fun setAdBlockEnabled(enabled: Boolean) {
        repository.updateAdBlockSettings(repository.adBlockSettings.value.copy(enabled = enabled))
        reloadActiveIfWeb()
    }

    fun setCosmeticFilterEnabled(enabled: Boolean) {
        repository.updateAdBlockSettings(repository.adBlockSettings.value.copy(cosmeticEnabled = enabled))
        reloadActiveIfWeb()
    }

    fun setPopupBlockEnabled(enabled: Boolean) {
        repository.updateAdBlockSettings(repository.adBlockSettings.value.copy(popupBlockEnabled = enabled))
    }

    fun toggleCurrentSiteWhitelist() {
        val host = getCurrentPageHost() ?: return
        val current = repository.adBlockSettings.value
        val updatedSet = current.whitelistedHosts.toMutableSet()
        if (!updatedSet.add(host)) {
            updatedSet.remove(host)
        }
        repository.updateAdBlockSettings(current.copy(whitelistedHosts = updatedSet))
        reloadActiveIfWeb()
    }

    fun resetAdBlockStats() {
        adBlocker.resetAllStats()
        lastPersistedBlockedCount = 0L
        repository.saveTotalBlockedPersisted(0L)
        refreshAdBlockStats()
    }

    private fun reloadActiveIfWeb() {
        val active = getActiveTab()
        if (!active.isHome && !active.isNewTab) {
            _events.tryEmit(BrowserUiEvent.ReloadTab(active.id))
        }
    }

    // ---------- SHARED TXT / SAF SYNC ----------
    fun requestOpenTxtPicker() {
        _events.tryEmit(BrowserUiEvent.RequestOpenTxtPicker)
    }

    fun requestCreateTxtFile(plainText: String? = null, encrypted: Boolean? = null) {
        pendingCreatePlainText = plainText
        pendingCreateEncrypted = encrypted
        _events.tryEmit(BrowserUiEvent.RequestCreateTxtFile)
    }

    fun requestSaveCopy(plainText: String, encrypted: Boolean) {
        pendingSaveCopyPlainText = plainText
        pendingSaveCopyEncrypted = encrypted
        val ts = java.text.SimpleDateFormat("dd.MM.yyyy_HH.mm.ss", Locale.US)
            .format(java.util.Date())
        _events.tryEmit(
            BrowserUiEvent.RequestSaveCopy(plainText, encrypted, "links-$ts.txt")
        )
    }

    fun onExternalTxtPicked(uri: Uri) {
        viewModelScope.launch {
            repository.linkAndLoadExternalFile(uri).onSuccess { info ->
                pushCurrentDataToXopener()
                _events.tryEmit(BrowserUiEvent.ShowMessage("Bağlandı: ${info.fileName}"))
            }.onFailure { err ->
                _events.tryEmit(
                    BrowserUiEvent.ShowMessage(err.localizedMessage ?: "TXT dosyası okunamadı")
                )
            }
        }
    }

    fun onExternalTxtCreated(uri: Uri) {
        val initial = pendingCreatePlainText
        val enc = pendingCreateEncrypted ?: repository.syncInfo.value.isEncrypted
        pendingCreatePlainText = null
        pendingCreateEncrypted = null
        viewModelScope.launch {
            repository.createAndLinkExternalFile(uri, initial, enc).onSuccess { info ->
                pushCurrentDataToXopener()
                _events.tryEmit(BrowserUiEvent.ShowMessage("Oluşturuldu ve bağlandı: ${info.fileName}"))
            }.onFailure { err ->
                _events.tryEmit(
                    BrowserUiEvent.ShowMessage(err.localizedMessage ?: "Dosya oluşturulamadı")
                )
            }
        }
    }

    fun onSaveCopyUriSelected(uri: Uri) {
        val plain = pendingSaveCopyPlainText ?: return
        val enc = pendingSaveCopyEncrypted
        pendingSaveCopyPlainText = null
        viewModelScope.launch {
            repository.saveCopyToUri(uri, plain, enc).onSuccess {
                _events.tryEmit(BrowserUiEvent.ShowMessage("Yedek dosya kaydedildi"))
            }.onFailure { err ->
                _events.tryEmit(
                    BrowserUiEvent.ShowMessage("Kaydedilemedi: ${err.localizedMessage ?: "hata"}")
                )
            }
        }
    }

    fun refreshFromLinkedFile() {
        viewModelScope.launch {
            repository.refreshFromExternalFile().onSuccess { info ->
                pushCurrentDataToXopener()
                _events.tryEmit(BrowserUiEvent.ShowMessage("Xopener ile eşitlendi (${info.linkCount} link)"))
            }.onFailure { err ->
                _events.tryEmit(
                    BrowserUiEvent.ShowMessage(err.localizedMessage ?: "Eşitleme hatası")
                )
            }
        }
    }

    fun disconnectExternalFile() {
        repository.disconnectExternalFile()
        pushCurrentDataToXopener()
        _events.tryEmit(BrowserUiEvent.ShowMessage("Harici dosya bağlantısı kaldırıldı"))
    }

    fun setTxtEncrypted(enabled: Boolean) {
        viewModelScope.launch {
            repository.setEncryptionEnabled(enabled).onSuccess {
                pushCurrentDataToXopener()
            }.onFailure { err ->
                _events.tryEmit(BrowserUiEvent.ShowMessage("Şifreleme ayarı kaydedilemedi: ${err.localizedMessage}"))
            }
        }
    }

    // ---------- XOPENER JS BRIDGE CALLBACKS ----------
    fun onXopenerReady() {
        pushCurrentDataToXopener()
    }

    fun onXopenerDataChanged(plainText: String, encrypted: Boolean) {
        viewModelScope.launch {
            repository.updateInMemoryFromXopenerHtml(plainText, encrypted)
        }
    }

    fun onXopenerSyncNow(plainText: String, encrypted: Boolean): String {
        val info = repository.syncInfo.value
        repository.updateInMemoryFromXopenerHtml(plainText, encrypted)
        return if (info.isExternalLinked) {
            val latestOk = repository.syncInfo.value.syncOk
            if (latestOk) {
                _events.tryEmit(BrowserUiEvent.ShowMessage("Kaydedildi: ${info.fileName}"))
                "ok"
            } else {
                _events.tryEmit(BrowserUiEvent.ShowMessage("TXT dosyasına yazılamadı"))
                "no_file"
            }
        } else {
            "no_file"
        }
    }

    fun onXopenerEncryptionChanged(encrypted: Boolean) {
        viewModelScope.launch {
            repository.setEncryptionEnabled(encrypted)
        }
    }

    fun pushCurrentDataToXopener(forcePushEmpty: Boolean = false) {
        val plain = repository.getCurrentPlainText()
        val info = repository.syncInfo.value
        if (!forcePushEmpty && plain.isEmpty() && !info.isExternalLinked && info.linkCount == 0 && info.catalogCount == 0) {
            return
        }
        val exposedFileName = if (info.isExternalLinked) info.fileName else ""
        val js = "window.__xopenerApplyFromNative && window.__xopenerApplyFromNative(" +
            "${JSONObject.quote(plain)}, " +
            "${JSONObject.quote(exposedFileName)}, " +
            "${info.isEncrypted}, " +
            "${info.isExternalLinked});"
        _events.tryEmit(BrowserUiEvent.PushDataToXopener(js))
    }

    // ---------- FULL SETTINGS BACKUP & RESTORE ----------
    fun requestExportSettingsBackup() {
        _events.tryEmit(BrowserUiEvent.RequestExportSettingsBackup)
    }

    fun requestImportSettingsBackup() {
        _events.tryEmit(BrowserUiEvent.RequestImportSettingsBackup)
    }

    fun exportSettingsBackup(uri: Uri) {
        viewModelScope.launch {
            val result = XopenerBackupManager.exportToUri(
                context = getApplication(),
                uri = uri,
                repository = repository,
                vpnManager = vpnManager,
                htmlManager = htmlManager
            )
            result.onSuccess {
                _events.tryEmit(
                    BrowserUiEvent.ShowMessage(
                        getApplication<Application>().getString(R.string.backup_export_success)
                    )
                )
            }.onFailure { err ->
                _events.tryEmit(
                    BrowserUiEvent.ShowMessage(
                        getApplication<Application>().getString(
                            R.string.backup_export_error,
                            err.message ?: "Bilinmeyen hata"
                        )
                    )
                )
            }
        }
    }

    fun importSettingsBackup(uri: Uri) {
        viewModelScope.launch {
            val result = XopenerBackupManager.importFromUri(
                context = getApplication(),
                uri = uri,
                repository = repository,
                vpnManager = vpnManager,
                htmlManager = htmlManager
            )
            result.onSuccess { summary ->
                adBlocker.settings = repository.adBlockSettings.value
                reloadAdBlockRulesSuspend()
                adBlocker.setTotalBlocked(repository.getTotalBlockedPersisted())
                lastPersistedBlockedCount = repository.getTotalBlockedPersisted()
                refreshAdBlockStats()
                applyPerSiteVpnForActiveTab()
                _sitePermissionVersion.update { it + 1 }
                _videoShortsVersion.update { it + 1 }
                pushCurrentDataToXopener(forcePushEmpty = true)
                _events.tryEmit(
                    BrowserUiEvent.ShowMessage(
                        getApplication<Application>().getString(
                            R.string.backup_import_success,
                            summary.vpnProfileCount,
                            summary.providerCount
                        )
                    )
                )
            }.onFailure { err ->
                _events.tryEmit(
                    BrowserUiEvent.ShowMessage(
                        getApplication<Application>().getString(
                            R.string.backup_import_error,
                            err.message ?: "Bilinmeyen hata"
                        )
                    )
                )
            }
        }
    }

    private fun resolveOmniboxInput(raw: String): String {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return if (repository.hideAllMode.value) GOOGLE_HOME_URL else XOPENER_HOME_URL
        if (trimmed.equals("xopener", ignoreCase = true) || trimmed.startsWith(XOPENER_ORIGIN)) {
            return if (repository.hideAllMode.value) GOOGLE_HOME_URL else XOPENER_HOME_URL
        }
        if (trimmed.startsWith("http://", ignoreCase = true)) {
            return upgradeToHttpsIfEnabled(trimmed)
        }
        if (trimmed.startsWith("https://", ignoreCase = true)) {
            return trimmed
        }
        val looksLikeHost = !trimmed.contains(' ') &&
            trimmed.contains('.') &&
            !trimmed.startsWith('.') &&
            !trimmed.endsWith('.')
        return if (looksLikeHost) {
            "https://$trimmed"
        } else {
            val encoded = URLEncoder.encode(trimmed, StandardCharsets.UTF_8.name())
            "https://www.google.com/search?q=$encoded"
        }
    }

    companion object {
        const val HOME_TAB_ID = "xopener_home_tab"
        const val GOOGLE_HOME_URL = "https://www.google.com"
        private const val MAX_UNDO_CLOSED_STACK = 20

        // Muted, tasteful dark-mode-friendly tint seeds (no purple/indigo defaults)
        private val SUBTLE_DARK_TINT_PALETTE = intArrayOf(
            Color.rgb(66, 133, 244),  // soft blue
            Color.rgb(3, 180, 165),   // teal
            Color.rgb(235, 132, 65),  // warm amber
            Color.rgb(219, 84, 114),  // muted rose
            Color.rgb(88, 168, 108),  // sage green
            Color.rgb(198, 148, 52),  // bronze gold
            Color.rgb(74, 164, 200)   // slate cyan
        )

        fun fallbackTintFor(seed: String): Int {
            val host = runCatching { Uri.parse(seed).host?.lowercase(Locale.ROOT)?.removePrefix("www.") }.getOrNull() ?: seed
            val rawHash = host.hashCode()
            val safeHash = if (rawHash == Int.MIN_VALUE) 0 else abs(rawHash)
            return SUBTLE_DARK_TINT_PALETTE[safeHash % SUBTLE_DARK_TINT_PALETTE.size]
        }

        fun applyDarkModeToWebView(webView: WebView, darkMode: Boolean) {
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU) {
                webView.settings.isAlgorithmicDarkeningAllowed = darkMode
            }
        }
    }
}
