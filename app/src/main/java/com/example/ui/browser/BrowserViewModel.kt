package com.example.ui.browser

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Color
import android.net.Uri
import android.webkit.WebView
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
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
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.util.Locale
import kotlin.math.abs

sealed interface BrowserUiEvent {
    data class ShowMessage(val message: String) : BrowserUiEvent
    data object RequestOpenTxtPicker : BrowserUiEvent
    data object RequestCreateTxtFile : BrowserUiEvent
    data object RequestOpenHtmlPicker : BrowserUiEvent
    data class RequestSaveCopy(val plainText: String, val encrypted: Boolean, val suggestedName: String) : BrowserUiEvent
    data class NavigateTab(val tabId: String, val url: String) : BrowserUiEvent
    data class ReloadTab(val tabId: String) : BrowserUiEvent
    data class StopTab(val tabId: String) : BrowserUiEvent
    data class GoBackTab(val tabId: String) : BrowserUiEvent
    data class GoForwardTab(val tabId: String) : BrowserUiEvent
    data class ToggleDesktopTab(val tabId: String, val enabled: Boolean) : BrowserUiEvent
    data class PushDataToXopener(val jsCall: String) : BrowserUiEvent
    data object ClearWebCache : BrowserUiEvent
    data object FocusOmnibox : BrowserUiEvent
}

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
    val alwaysHttps: StateFlow<Boolean> = repository.alwaysHttps
    val bypassCopyRestrictions: StateFlow<Boolean> = repository.bypassCopyRestrictions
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

    private val _showSettingsScreen = MutableStateFlow(false)
    val showSettingsScreen: StateFlow<Boolean> = _showSettingsScreen.asStateFlow()

    // Tracks previously active tabs so pressing Back returns to the prior site without closing the current tab
    private val tabHistoryStack = ArrayDeque<String>()

    private val _events = MutableSharedFlow<BrowserUiEvent>(extraBufferCapacity = 32)
    val events: SharedFlow<BrowserUiEvent> = _events.asSharedFlow()

    private var pendingCreatePlainText: String? = null
    private var pendingCreateEncrypted: Boolean? = null
    private var pendingSaveCopyPlainText: String? = null
    private var pendingSaveCopyEncrypted: Boolean = false

    private var lastPersistedBlockedCount = adBlocker.getTotalBlocked()

    init {
        adBlocker.settings = repository.adBlockSettings.value
        adBlocker.customBlockedDomains = repository.loadMergedCustomBlockedDomains()
        viewModelScope.launch {
            repository.adBlockSettings.collect { settings ->
                adBlocker.settings = settings
            }
        }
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

    fun openNewTab(rawUrl: String, makeActive: Boolean = true) {
        val cleanUrl = upgradeToHttpsIfEnabled(rawUrl)
        if (cleanUrl.isEmpty()) return
        val lower = cleanUrl.lowercase(Locale.ROOT)
        if (!lower.startsWith("http://") && !lower.startsWith("https://")) return

        if (isHomeUrl(cleanUrl)) {
            switchActiveTab(HOME_TAB_ID)
            return
        }

        val tab = BrowserTab(
            url = cleanUrl,
            title = runCatching { Uri.parse(cleanUrl).host?.removePrefix("www.") }.getOrNull() ?: cleanUrl,
            isHome = false,
            isNewTab = false,
            isLoading = true,
            progress = 10
        )
        _tabs.update { it + tab }
        assignFallbackTint(tab.id, cleanUrl)
        if (makeActive) {
            switchActiveTab(tab.id)
        }
    }

    fun openGoogleImageSearch(imageUrl: String) {
        val encoded = URLEncoder.encode(imageUrl.trim(), StandardCharsets.UTF_8.name())
        openNewTab("https://lens.google.com/uploadbyurl?url=$encoded", makeActive = true)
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
        adBlocker.removeTab(tabId)
        tabHistoryStack.remove(tabId)
        _tabFavicons.update { it - tabId }
        _tabTints.update { it - tabId }
        val remaining = _tabs.value.filterNot { it.id == tabId }
        _tabs.value = remaining
        if (_activeTabId.value == tabId) {
            var nextId: String? = null
            while (tabHistoryStack.isNotEmpty() && nextId == null) {
                val candidate = tabHistoryStack.removeLast()
                if (remaining.any { it.id == candidate }) {
                    nextId = candidate
                }
            }
            _activeTabId.value = nextId ?: remaining.lastOrNull()?.id ?: HOME_TAB_ID
        }
    }

    fun closeOtherTabs() {
        val current = _activeTabId.value
        val toRemove = _tabs.value.filter { !it.isHome && it.id != current }
        toRemove.forEach {
            adBlocker.removeTab(it.id)
            tabHistoryStack.remove(it.id)
        }
        val keepIds = _tabs.value.filter { it.isHome || it.id == current }.map { it.id }.toSet()
        _tabFavicons.update { map -> map.filterKeys { it in keepIds } }
        _tabTints.update { map -> map.filterKeys { it in keepIds } }
        _tabs.value = _tabs.value.filter { it.isHome || it.id == current }
    }

    fun onTabPageStarted(tabId: String, url: String) {
        adBlocker.resetPageCount(tabId)
        _tabs.update { list ->
            list.map {
                if (it.id == tabId) {
                    it.copy(
                        url = url,
                        isNewTab = false,
                        isLoading = true,
                        progress = 15,
                        pageBlockedCount = 0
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
        val pageBlocked = adBlocker.getPageBlocked(tabId)
        _tabs.update { list ->
            list.map {
                if (it.id == tabId) {
                    it.copy(
                        progress = progress,
                        isLoading = progress < 100,
                        pageBlockedCount = pageBlocked
                    )
                } else it
            }
        }
        refreshAdBlockStats()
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
        refreshAdBlockStats()
    }

    fun onTabTitleChanged(tabId: String, title: String?) {
        if (title.isNullOrBlank()) return
        _tabs.update { list ->
            list.map {
                if (it.id == tabId && !it.isHome && !it.isNewTab) it.copy(title = title) else it
            }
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
        val pageCount = adBlocker.getPageBlocked(tabId)
        val total = adBlocker.getTotalBlocked()
        if (total - lastPersistedBlockedCount >= 5L) {
            lastPersistedBlockedCount = total
            repository.saveTotalBlockedPersisted(total)
        }
        _tabs.update { list ->
            list.map { if (it.id == tabId) it.copy(pageBlockedCount = pageCount) else it }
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
        // NEVER close the current tab on Back — switch back to the previously active tab instead!
        val currentTabs = _tabs.value
        var previousId: String? = null
        while (tabHistoryStack.isNotEmpty() && previousId == null) {
            val candidate = tabHistoryStack.removeLast()
            if (candidate != active.id && currentTabs.any { it.id == candidate }) {
                previousId = candidate
            }
        }
        when {
            previousId != null -> _activeTabId.value = previousId
            !active.isHome -> _activeTabId.value = HOME_TAB_ID
        }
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
            _events.tryEmit(BrowserUiEvent.StopTab(active.id))
        } else {
            _events.tryEmit(BrowserUiEvent.ReloadTab(active.id))
        }
    }

    fun toggleDesktopMode() {
        val active = getActiveTab()
        if (active.isHome || active.isNewTab) return
        val next = !active.isDesktopMode
        _tabs.update { list ->
            list.map { if (it.id == active.id) it.copy(isDesktopMode = next) else it }
        }
        _events.tryEmit(BrowserUiEvent.ToggleDesktopTab(active.id, next))
    }

    fun toggleDarkMode() {
        repository.setDarkMode(!repository.darkMode.value)
    }

    fun setAlwaysHttps(enabled: Boolean) {
        repository.setAlwaysHttps(enabled)
    }

    fun setBypassCopyRestrictions(enabled: Boolean) {
        repository.setBypassCopyRestrictions(enabled)
        reloadActiveIfWeb()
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
    fun openBookmarkSheetForCurrentTab() {
        val active = getActiveTab()
        if (active.isHome || active.isNewTab || isHomeUrl(active.url)) {
            _events.tryEmit(BrowserUiEvent.ShowMessage("Ana sayfa (Xopener) yer imine eklenemez"))
            return
        }
        val existing = repository.findBookmark(active.url)
        val suggestedSite = existing?.site ?: XopenerTxtCodec.extractSuggestedSite(active.url).orEmpty()
        _bookmarkSheet.value = BookmarkDialogState(
            existingLink = existing,
            initialName = existing?.name ?: active.title.ifBlank { active.url },
            initialUrl = existing?.url ?: active.url,
            initialSite = suggestedSite,
            initialCatalogId = existing?.catalogId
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
                pushCurrentDataToXopener()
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
                pushCurrentDataToXopener()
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
                pushCurrentDataToXopener()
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

    fun setShowSettingsScreen(show: Boolean) {
        _showSettingsScreen.value = show
    }

    fun showWebContextMenu(linkUrl: String?, linkText: String?, imageUrl: String?) {
        if (linkUrl.isNullOrBlank() && imageUrl.isNullOrBlank()) return
        _contextMenuState.value = WebContextMenuState(
            linkUrl = linkUrl?.takeIf { it.isNotBlank() },
            linkText = linkText?.trim()?.takeIf { it.isNotBlank() },
            imageUrl = imageUrl?.takeIf { it.isNotBlank() }
        )
    }

    fun dismissWebContextMenu() {
        _contextMenuState.value = null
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

    fun pushCurrentDataToXopener() {
        val plain = repository.getCurrentPlainText()
        val info = repository.syncInfo.value
        if (plain.isEmpty() && !info.isExternalLinked && info.linkCount == 0 && info.catalogCount == 0) {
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
