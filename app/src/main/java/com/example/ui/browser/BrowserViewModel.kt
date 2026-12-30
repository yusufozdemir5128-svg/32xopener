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
import com.example.data.SyncInfo
import com.example.data.WebContextMenuState
import com.example.data.XOPENER_HOME_URL
import com.example.data.XOPENER_ORIGIN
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
import com.example.downloads.XopenerDownloadManager
import com.example.vpn.WireGuardUiState
import com.example.vpn.WireGuardVpnManager
import android.content.Intent
import android.provider.OpenableColumns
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
    val vpnManager = WireGuardVpnManager(application)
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

    private val _tabTints = MutableStateFlow<Map<String, Int>>(
        mapOf(HOME_TAB_ID to Color.rgb(122, 82, 186))
    )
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

    init {
        adBlocker.settings = repository.adBlockSettings.value
        adBlocker.customBlockedDomains = repository.loadMergedCustomBlockedDomains()
        restoreSessionIfEnabled()
        viewModelScope.launch {
            repository.adBlockSettings.collect { settings ->
                adBlocker.settings = settings
            }
        }
        autoUpdateStaleProvidersIfEnabled()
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
        _activeTabId.value = targetActive
        tabHistoryStack.clear()
        saved.tabHistoryStack.forEach { id ->
            if (id != targetActive && restoredTabs.any { it.id == id }) {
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
        if (!repository.autoUpdateProviders.value) return
        viewModelScope.launch {
            val now = System.currentTimeMillis()
            val staleThresholdMs = 24L * 60 * 60 * 1000
            val stale = repository.adBlockProviders.value.filter {
                it.enabled && (now - it.lastUpdatedAt > staleThresholdMs)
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
                adBlocker.customBlockedDomains = repository.loadMergedCustomBlockedDomains()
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
            if (makeActive) switchActiveTab(HOME_TAB_ID)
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
        switchActiveTab(HOME_TAB_ID)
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
        pushClosedBatch(listOf(ClosedTabRecord(tab = tab.copy(isAudioPlaying = false), index = idx, tintColor = tint)))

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
            _activeTabId.value = nextActive
            flushPendingXopenerPushIfHome(nextActive)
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
        pushClosedBatch(records)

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
        val host = runCatching { Uri.parse(seed).host?.lowercase(Locale.ROOT)?.removePrefix("www.") }.getOrNull() ?: seed
        val index = abs(host.hashCode()) % SUBTLE_DARK_TINT_PALETTE.size
        _tabTints.update { map ->
            if (map.containsKey(tabId) && _tabFavicons.value.containsKey(tabId)) map
            else map + (tabId to SUBTLE_DARK_TINT_PALETTE[index])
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
            previousId != null -> {
                _activeTabId.value = previousId
                persistSession()
                flushPendingXopenerPushIfHome(previousId)
            }
            !active.isHome -> {
                _activeTabId.value = HOME_TAB_ID
                persistSession()
                flushPendingXopenerPushIfHome(HOME_TAB_ID)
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
        repository.setPauseHistory(enabled)
    }

    fun setAutoUpdateProviders(enabled: Boolean) {
        repository.setAutoUpdateProviders(enabled)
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
                val msg = if (previousUrl != null) {
                    "Yer imi güncellendi (${info.fileName})"
                } else {
                    "Ortak TXT dosyasına eklendi (${info.fileName})"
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
        if (tabId == HOME_TAB_ID) return
        _detectedMediaByTab.update { map ->
            val current = map[tabId].orEmpty()
            if (current.any { it.url == media.url }) return@update map
            // Prioritize HLS/DASH/MP4 and cap at 20 per tab
            val next = (listOf(media) + current).take(20)
            map + (tabId to next)
        }
    }

    fun startDirectDownload(
        url: String,
        userAgent: String? = null,
        contentDisposition: String? = null,
        mimeType: String? = null,
        suggestedTitle: String? = null,
        referer: String? = null
    ) {
        _events.tryEmit(BrowserUiEvent.RequestNotificationPermission)
        downloadManager.enqueueDirectDownload(
            url = url,
            userAgent = userAgent,
            contentDisposition = contentDisposition,
            mimeType = mimeType,
            suggestedTitle = suggestedTitle,
            referer = referer
        ).onSuccess { rec ->
            _events.tryEmit(BrowserUiEvent.ShowDownloadStarted(rec.title))
        }.onFailure { err ->
            _events.tryEmit(BrowserUiEvent.ShowMessage(err.message ?: "İndirme başlatılamadı"))
        }
    }

    fun startMediaStreamDownload(media: DetectedMedia, pageTitle: String? = null, userAgent: String? = null) {
        _events.tryEmit(BrowserUiEvent.RequestNotificationPermission)
        downloadManager.enqueueMediaStream(
            media = media,
            pageTitle = pageTitle,
            userAgent = userAgent
        ) { result ->
            result.onSuccess { rec ->
                _events.tryEmit(BrowserUiEvent.ShowDownloadStarted(rec.title))
            }.onFailure { err ->
                _events.tryEmit(BrowserUiEvent.ShowMessage(err.message ?: "İndirme başlatılamadı"))
            }
        }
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
            mime.startsWith("video/") || lowerName.endsWith(".mp4") || lowerName.endsWith(".mkv") ||
                lowerName.endsWith(".webm") || lowerName.endsWith(".mov") -> {
                _localViewerTarget.value = LocalViewerTarget.VideoUri(uri = uri, title = displayName)
            }
            mime.startsWith("image/") || lowerName.endsWith(".jpg") || lowerName.endsWith(".jpeg") ||
                lowerName.endsWith(".png") || lowerName.endsWith(".webp") || lowerName.endsWith(".gif") -> {
                _localViewerTarget.value = LocalViewerTarget.ImageUri(uri = uri, title = displayName)
            }
            mime.contains("html") || lowerName.endsWith(".html") || lowerName.endsWith(".htm") -> {
                viewModelScope.launch {
                    val token = UUID.randomUUID().toString().replace("-", "").take(16)
                    val destFile = File(localHtmlDir, "$token.html")
                    val copied = withContext(Dispatchers.IO) {
                        runCatching {
                            app.contentResolver.openInputStream(uri)?.use { input ->
                                destFile.outputStream().use { out -> input.copyTo(out) }
                            } ?: error("Dosya okunamadı")
                        }.isSuccess
                    }
                    if (copied) {
                        localHtmlFiles[token] = destFile
                        val virtualUrl = "$XOPENER_ORIGIN/local/$token.html"
                        _showDownloadsScreen.value = false
                        openNewTab(virtualUrl, makeActive = true)
                    } else {
                        _events.tryEmit(BrowserUiEvent.ShowMessage(app.getString(R.string.downloads_open_failed)))
                    }
                }
            }
            else -> {
                // Fallback to system viewer for PDFs, ZIPs, APKs, etc.
                runCatching {
                    val viewIntent = Intent(Intent.ACTION_VIEW).apply {
                        setDataAndType(uri, mime.ifBlank { "*/*" })
                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                    app.startActivity(viewIntent)
                }.onFailure {
                    _events.tryEmit(BrowserUiEvent.ShowMessage(app.getString(R.string.viewer_unsupported_file)))
                }
            }
        }
    }

    fun openLocalHtmlStream(path: String): InputStream? {
        if (!path.startsWith("/local/") || !path.endsWith(".html")) return null
        val token = path.removePrefix("/local/").removeSuffix(".html")
        if (!token.matches(Regex("^[a-f0-9]{8,32}$"))) return null
        val file = localHtmlFiles[token] ?: File(localHtmlDir, "$token.html").takeIf { it.exists() } ?: return null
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
            vpnManager.importConfigFromUri(uri)
                .onSuccess { info ->
                    _events.tryEmit(BrowserUiEvent.ShowMessage(app.getString(R.string.vpn_imported_toast, info.name)))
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

    fun removeVpnProfile() {
        vpnManager.removeProfile()
        _events.tryEmit(BrowserUiEvent.ShowMessage(getApplication<Application>().getString(R.string.vpn_removed_toast)))
    }

    // ---------- AD BLOCK PROVIDERS ----------
    fun addAdBlockProvider(url: String, customName: String) {
        viewModelScope.launch {
            _providerLoading.value = true
            repository.addOrRefreshAdBlockProvider(url, customName)
                .onSuccess { p ->
                    adBlocker.customBlockedDomains = repository.loadMergedCustomBlockedDomains()
                    _events.tryEmit(BrowserUiEvent.ShowMessage("Sağlayıcı eklendi: ${p.name} (${p.domainCount} alan adı)"))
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
                    adBlocker.customBlockedDomains = repository.loadMergedCustomBlockedDomains()
                    _events.tryEmit(BrowserUiEvent.ShowMessage("Güncellendi: ${p.name} (${p.domainCount} alan adı)"))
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
            adBlocker.customBlockedDomains = repository.loadMergedCustomBlockedDomains()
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
        adBlocker.customBlockedDomains = repository.loadMergedCustomBlockedDomains()
    }

    fun removeAdBlockProvider(id: String) {
        repository.removeAdBlockProvider(id)
        adBlocker.customBlockedDomains = repository.loadMergedCustomBlockedDomains()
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
        val js = "window.__xopenerApplyFromNative && window.__xopenerApplyFromNative(" +
            "${JSONObject.quote(plain)}, " +
            "${JSONObject.quote(info.fileName)}, " +
            "${info.isEncrypted}, " +
            "${info.isExternalLinked});"
        _events.tryEmit(BrowserUiEvent.PushDataToXopener(js))
    }

    private fun resolveOmniboxInput(raw: String): String {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return XOPENER_HOME_URL
        if (trimmed.equals("xopener", ignoreCase = true) || trimmed.startsWith(XOPENER_ORIGIN)) {
            return XOPENER_HOME_URL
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
        private const val MAX_UNDO_CLOSED_STACK = 20

        // Muted, tasteful dark-mode-friendly tint seeds so adjacent tabs always stay clearly distinct
        private val SUBTLE_DARK_TINT_PALETTE = intArrayOf(
            Color.rgb(66, 133, 244),  // soft blue
            Color.rgb(3, 180, 165),   // teal
            Color.rgb(187, 134, 252), // violet
            Color.rgb(235, 132, 65),  // warm amber
            Color.rgb(219, 84, 114),  // muted rose
            Color.rgb(88, 168, 108),  // sage green
            Color.rgb(98, 114, 224),  // indigo
            Color.rgb(198, 148, 52),  // bronze gold
            Color.rgb(74, 164, 200),  // slate cyan
            Color.rgb(168, 92, 168)   // plum
        )

        fun applyDarkModeToWebView(webView: WebView, darkMode: Boolean) {
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU) {
                webView.settings.isAlgorithmicDarkeningAllowed = darkMode
            }
        }
    }
}
