package com.example.data

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import com.example.adblock.AdBlockerEngine
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.nio.charset.StandardCharsets

class XopenerRepository(context: Context) {
    private val appContext = context.applicationContext
    private val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val internalFile = File(appContext.filesDir, INTERNAL_FILE_NAME)

    private val _document = MutableStateFlow(XopenerDocument())
    val document: StateFlow<XopenerDocument> = _document.asStateFlow()

    private val _syncInfo = MutableStateFlow(SyncInfo())
    val syncInfo: StateFlow<SyncInfo> = _syncInfo.asStateFlow()

    private val _darkMode = MutableStateFlow(prefs.getBoolean(KEY_DARK_MODE, true))
    val darkMode: StateFlow<Boolean> = _darkMode.asStateFlow()

    private val _webDarkMode = MutableStateFlow(
        prefs.getBoolean(KEY_WEB_DARK_MODE, prefs.getBoolean(KEY_DARK_MODE, true))
    )
    val webDarkMode: StateFlow<Boolean> = _webDarkMode.asStateFlow()

    private val _alwaysHttps = MutableStateFlow(prefs.getBoolean(KEY_ALWAYS_HTTPS, true))
    val alwaysHttps: StateFlow<Boolean> = _alwaysHttps.asStateFlow()

    private val _bypassCopyRestrictions = MutableStateFlow(prefs.getBoolean(KEY_BYPASS_COPY, true))
    val bypassCopyRestrictions: StateFlow<Boolean> = _bypassCopyRestrictions.asStateFlow()

    private val _rememberSession = MutableStateFlow(prefs.getBoolean(KEY_REMEMBER_SESSION, true))
    val rememberSession: StateFlow<Boolean> = _rememberSession.asStateFlow()

    private val _pauseHistory = MutableStateFlow(prefs.getBoolean(KEY_PAUSE_HISTORY, false))
    val pauseHistory: StateFlow<Boolean> = _pauseHistory.asStateFlow()

    private val _autoUpdateProviders = MutableStateFlow(prefs.getBoolean(KEY_AUTO_UPDATE_PROVIDERS, true))
    val autoUpdateProviders: StateFlow<Boolean> = _autoUpdateProviders.asStateFlow()

    private val _hideVideoDetector = MutableStateFlow(prefs.getBoolean(KEY_HIDE_VIDEO_DETECTOR, false))
    val hideVideoDetector: StateFlow<Boolean> = _hideVideoDetector.asStateFlow()

    private val _hideVideoPlayer = MutableStateFlow(prefs.getBoolean(KEY_HIDE_VIDEO_PLAYER, false))
    val hideVideoPlayer: StateFlow<Boolean> = _hideVideoPlayer.asStateFlow()

    private val _hideAllMode = MutableStateFlow(prefs.getBoolean(KEY_HIDE_ALL_MODE, false))
    val hideAllMode: StateFlow<Boolean> = _hideAllMode.asStateFlow()

    private val _blockAutoNewTabs = MutableStateFlow(prefs.getBoolean(KEY_BLOCK_AUTO_NEW_TABS, true))
    val blockAutoNewTabs: StateFlow<Boolean> = _blockAutoNewTabs.asStateFlow()

    private val _dynamicTabWidth = MutableStateFlow(prefs.getBoolean(KEY_DYNAMIC_TAB_WIDTH, true))
    val dynamicTabWidth: StateFlow<Boolean> = _dynamicTabWidth.asStateFlow()

    private val _accentColorHex = MutableStateFlow(
        prefs.getString(KEY_ACCENT_COLOR_HEX, null)?.takeIf { it.isNotBlank() } ?: "#EF4444"
    )
    val accentColorHex: StateFlow<String> = _accentColorHex.asStateFlow()

    private val _siteVpnModes = MutableStateFlow(loadSiteVpnModes())
    val siteVpnModes: StateFlow<Map<String, SiteVpnMode>> = _siteVpnModes.asStateFlow()

    private val _askBeforeDownload = MutableStateFlow(prefs.getBoolean(KEY_ASK_BEFORE_DOWNLOAD, true))
    val askBeforeDownload: StateFlow<Boolean> = _askBeforeDownload.asStateFlow()

    private val _defaultDownloadTreeUri = MutableStateFlow(prefs.getString(KEY_DEFAULT_DOWNLOAD_TREE_URI, null)?.takeIf { it.isNotBlank() })
    val defaultDownloadTreeUri: StateFlow<String?> = _defaultDownloadTreeUri.asStateFlow()

    private val _defaultDownloadFolderName = MutableStateFlow(prefs.getString(KEY_DEFAULT_DOWNLOAD_FOLDER_NAME, null)?.takeIf { it.isNotBlank() } ?: "İndirilenler")
    val defaultDownloadFolderName: StateFlow<String> = _defaultDownloadFolderName.asStateFlow()

    private val _videoDownloadTreeUri = MutableStateFlow(prefs.getString(KEY_VIDEO_DOWNLOAD_TREE_URI, null)?.takeIf { it.isNotBlank() })
    val videoDownloadTreeUri: StateFlow<String?> = _videoDownloadTreeUri.asStateFlow()

    private val _videoDownloadFolderName = MutableStateFlow(prefs.getString(KEY_VIDEO_DOWNLOAD_FOLDER_NAME, null)?.takeIf { it.isNotBlank() } ?: "")
    val videoDownloadFolderName: StateFlow<String> = _videoDownloadFolderName.asStateFlow()

    private val _videoDisplaySettings = MutableStateFlow(loadDisplaySettings(KEY_VIDEO_DISPLAY_SETTINGS, VideoAspectMode.ORIGINAL))
    val videoDisplaySettings: StateFlow<VideoDisplaySettings> = _videoDisplaySettings.asStateFlow()

    private val _shortsDisplaySettings = MutableStateFlow(loadDisplaySettings(KEY_SHORTS_DISPLAY_SETTINGS, VideoAspectMode.RATIO_9_16))
    val shortsDisplaySettings: StateFlow<VideoDisplaySettings> = _shortsDisplaySettings.asStateFlow()

    private val _videoPlayerFolderUri = MutableStateFlow(prefs.getString(KEY_VIDEO_PLAYER_FOLDER_URI, null)?.takeIf { it.isNotBlank() })
    val videoPlayerFolderUri: StateFlow<String?> = _videoPlayerFolderUri.asStateFlow()

    private val _videoPlayerFolderName = MutableStateFlow(prefs.getString(KEY_VIDEO_PLAYER_FOLDER_NAME, null)?.takeIf { it.isNotBlank() } ?: "")
    val videoPlayerFolderName: StateFlow<String> = _videoPlayerFolderName.asStateFlow()

    private val _adBlockSettings = MutableStateFlow(loadAdBlockSettings())
    val adBlockSettings: StateFlow<AdBlockSettings> = _adBlockSettings.asStateFlow()

    private val providersDir = File(appContext.filesDir, "adblock_providers").apply { mkdirs() }

    private val _adBlockProviders = MutableStateFlow(loadProviders())
    val adBlockProviders: StateFlow<List<AdBlockProvider>> = _adBlockProviders.asStateFlow()

    private val _history = MutableStateFlow(loadHistory())
    val history: StateFlow<List<HistoryEntry>> = _history.asStateFlow()

    @Volatile
    private var lastRawPlainText: String = ""

    init {
        loadInitialFromDisk()
    }

    private fun loadAdBlockSettings(): AdBlockSettings {
        val whitelist = prefs.getStringSet(KEY_ADBLOCK_WHITELIST, emptySet())?.toSet() ?: emptySet()
        if (prefs.contains(KEY_ADBLOCK_ALLOWED_HOSTS)) {
            prefs.edit().remove(KEY_ADBLOCK_ALLOWED_HOSTS).apply()
        }
        return AdBlockSettings(
            enabled = prefs.getBoolean(KEY_ADBLOCK_ENABLED, true),
            cosmeticEnabled = prefs.getBoolean(KEY_ADBLOCK_COSMETIC, true),
            popupBlockEnabled = prefs.getBoolean(KEY_ADBLOCK_POPUP, true),
            whitelistedHosts = whitelist,
            allowedResourceHosts = emptySet()
        )
    }

    fun setDarkMode(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_DARK_MODE, enabled).apply()
        _darkMode.value = enabled
    }

    fun setWebDarkMode(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_WEB_DARK_MODE, enabled).apply()
        _webDarkMode.value = enabled
    }

    fun setAlwaysHttps(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_ALWAYS_HTTPS, enabled).apply()
        _alwaysHttps.value = enabled
    }

    fun setBypassCopyRestrictions(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_BYPASS_COPY, enabled).apply()
        _bypassCopyRestrictions.value = enabled
    }

    fun setRememberSession(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_REMEMBER_SESSION, enabled).apply()
        _rememberSession.value = enabled
        if (!enabled) {
            prefs.edit().remove(KEY_SAVED_SESSION_JSON).apply()
        }
    }

    fun setPauseHistory(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_PAUSE_HISTORY, enabled).apply()
        _pauseHistory.value = enabled
    }

    fun setAutoUpdateProviders(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_AUTO_UPDATE_PROVIDERS, enabled).apply()
        _autoUpdateProviders.value = enabled
    }

    fun setHideVideoDetector(hidden: Boolean) {
        prefs.edit().putBoolean(KEY_HIDE_VIDEO_DETECTOR, hidden).apply()
        _hideVideoDetector.value = hidden
    }

    fun setHideVideoPlayer(hidden: Boolean) {
        prefs.edit().putBoolean(KEY_HIDE_VIDEO_PLAYER, hidden).apply()
        _hideVideoPlayer.value = hidden
    }

    fun setHideAllMode(enabled: Boolean) {
        val wasEnabled = _hideAllMode.value
        if (enabled && !wasEnabled) {
            prefs.edit()
                .putBoolean(KEY_HIDE_ALL_MODE, true)
                .putBoolean(KEY_PREV_PAUSE_HISTORY, _pauseHistory.value)
                .apply()
            _hideAllMode.value = true
            clearHistory()
        } else if (!enabled && wasEnabled) {
            val restorePause = if (prefs.contains(KEY_PREV_PAUSE_HISTORY)) {
                prefs.getBoolean(KEY_PREV_PAUSE_HISTORY, false)
            } else {
                false
            }
            prefs.edit()
                .putBoolean(KEY_HIDE_ALL_MODE, false)
                .putBoolean(KEY_PAUSE_HISTORY, restorePause)
                .remove(KEY_PREV_PAUSE_HISTORY)
                .apply()
            _hideAllMode.value = false
            _pauseHistory.value = restorePause
        } else {
            prefs.edit().putBoolean(KEY_HIDE_ALL_MODE, enabled).apply()
            _hideAllMode.value = enabled
        }
    }

    fun setAskBeforeDownload(ask: Boolean) {
        prefs.edit().putBoolean(KEY_ASK_BEFORE_DOWNLOAD, ask).apply()
        _askBeforeDownload.value = ask
    }

    fun setBlockAutoNewTabs(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_BLOCK_AUTO_NEW_TABS, enabled).apply()
        _blockAutoNewTabs.value = enabled
    }

    fun setDynamicTabWidth(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_DYNAMIC_TAB_WIDTH, enabled).apply()
        _dynamicTabWidth.value = enabled
    }

    fun setAccentColorHex(hex: String) {
        val normalized = hex.trim().uppercase()
            .let { if (it.startsWith("#")) it else "#$it" }
            .takeIf { Regex("^#[0-9A-F]{6}$").matches(it) } ?: "#EF4444"
        prefs.edit().putString(KEY_ACCENT_COLOR_HEX, normalized).apply()
        _accentColorHex.value = normalized
    }

    // ---------- PER-SITE VPN MODE ----------
    private fun loadSiteVpnModes(): Map<String, SiteVpnMode> {
        val result = HashMap<String, SiteVpnMode>()
        prefs.all.forEach { (k, v) ->
            if (k.startsWith(KEY_SITE_VPN_PREFIX) && v is String) {
                val host = k.removePrefix(KEY_SITE_VPN_PREFIX)
                val mode = SiteVpnMode.fromStorage(v)
                if (host.isNotEmpty() && mode != SiteVpnMode.AUTO) {
                    result[host] = mode
                }
            }
        }
        return result
    }

    fun getSiteVpnMode(host: String?): SiteVpnMode {
        val clean = host?.let { normalizePermissionHost(it) }.orEmpty()
        if (clean.isEmpty()) return SiteVpnMode.AUTO
        return _siteVpnModes.value[clean] ?: SiteVpnMode.AUTO
    }

    fun setSiteVpnMode(host: String, mode: SiteVpnMode) {
        val clean = normalizePermissionHost(host)
        if (clean.isEmpty()) return
        val key = "$KEY_SITE_VPN_PREFIX$clean"
        prefs.edit().apply {
            if (mode == SiteVpnMode.AUTO) remove(key)
            else putString(key, mode.storageValue)
        }.apply()
        val updated = _siteVpnModes.value.toMutableMap()
        if (mode == SiteVpnMode.AUTO) updated.remove(clean) else updated[clean] = mode
        _siteVpnModes.value = updated
    }

    fun setDefaultDownloadFolder(treeUri: Uri?, displayName: String) {
        prefs.edit().apply {
            if (treeUri == null) {
                remove(KEY_DEFAULT_DOWNLOAD_TREE_URI)
                remove(KEY_DEFAULT_DOWNLOAD_FOLDER_NAME)
            } else {
                putString(KEY_DEFAULT_DOWNLOAD_TREE_URI, treeUri.toString())
                putString(KEY_DEFAULT_DOWNLOAD_FOLDER_NAME, displayName)
            }
        }.apply()
        _defaultDownloadTreeUri.value = treeUri?.toString()
        _defaultDownloadFolderName.value = displayName.ifBlank { "İndirilenler" }
    }

    fun setVideoDownloadFolder(treeUri: Uri?, displayName: String) {
        prefs.edit().apply {
            if (treeUri == null) {
                remove(KEY_VIDEO_DOWNLOAD_TREE_URI)
                remove(KEY_VIDEO_DOWNLOAD_FOLDER_NAME)
            } else {
                putString(KEY_VIDEO_DOWNLOAD_TREE_URI, treeUri.toString())
                putString(KEY_VIDEO_DOWNLOAD_FOLDER_NAME, displayName)
            }
        }.apply()
        _videoDownloadTreeUri.value = treeUri?.toString()
        _videoDownloadFolderName.value = displayName
    }

    private fun loadDisplaySettings(key: String, defaultAspect: VideoAspectMode): VideoDisplaySettings {
        val raw = prefs.getString(key, null) ?: return VideoDisplaySettings(aspectMode = defaultAspect)
        val obj = runCatching { JSONObject(raw) }.getOrNull()
        return VideoDisplaySettings.fromJson(obj, defaultAspect)
    }

    fun setVideoDisplaySettings(settings: VideoDisplaySettings) {
        prefs.edit().putString(KEY_VIDEO_DISPLAY_SETTINGS, settings.toJson().toString()).apply()
        _videoDisplaySettings.value = settings
    }

    fun setShortsDisplaySettings(settings: VideoDisplaySettings) {
        prefs.edit().putString(KEY_SHORTS_DISPLAY_SETTINGS, settings.toJson().toString()).apply()
        _shortsDisplaySettings.value = settings
    }

    fun setVideoPlayerFolder(treeUri: Uri?, displayName: String) {
        prefs.edit().apply {
            if (treeUri == null) {
                remove(KEY_VIDEO_PLAYER_FOLDER_URI)
                remove(KEY_VIDEO_PLAYER_FOLDER_NAME)
            } else {
                putString(KEY_VIDEO_PLAYER_FOLDER_URI, treeUri.toString())
                putString(KEY_VIDEO_PLAYER_FOLDER_NAME, displayName)
            }
        }.apply()
        _videoPlayerFolderUri.value = treeUri?.toString()
        _videoPlayerFolderName.value = displayName
    }

    fun getWatchedVideoKeys(folderUri: String): Set<String> {
        val key = KEY_WATCHED_VIDEOS_PREFIX + folderUri.hashCode()
        return prefs.getStringSet(key, emptySet())?.toSet() ?: emptySet()
    }

    fun markVideoWatched(folderUri: String, videoKey: String) {
        val key = KEY_WATCHED_VIDEOS_PREFIX + folderUri.hashCode()
        val updated = (prefs.getStringSet(key, emptySet())?.toMutableSet() ?: mutableSetOf()).apply {
            add(videoKey)
        }
        prefs.edit().putStringSet(key, updated).apply()
    }

    fun resetWatchedVideos(folderUri: String) {
        val key = KEY_WATCHED_VIDEOS_PREFIX + folderUri.hashCode()
        prefs.edit().remove(key).apply()
    }

    // ---------- VIDEO TIMESTAMP BOOKMARKS ----------
    private fun readVideoTimestampsMap(): JSONObject {
        val raw = prefs.getString(KEY_VIDEO_TIMESTAMPS_JSON, null)
        if (raw.isNullOrBlank()) return JSONObject()
        return runCatching { JSONObject(raw) }.getOrDefault(JSONObject())
    }

    fun getVideoTimestamps(videoKey: String): List<Long> {
        val cleanKey = videoKey.trim()
        if (cleanKey.isEmpty()) return emptyList()
        val arr = readVideoTimestampsMap().optJSONArray(cleanKey) ?: return emptyList()
        val result = ArrayList<Long>(arr.length())
        for (i in 0 until arr.length()) {
            val ms = arr.optLong(i, -1L)
            if (ms >= 0L) result.add(ms)
        }
        return result.sorted()
    }

    fun addVideoTimestamp(videoKey: String, positionMs: Long): List<Long> {
        val cleanKey = videoKey.trim()
        val clampedMs = positionMs.coerceAtLeast(0L)
        if (cleanKey.isEmpty()) return emptyList()
        val root = readVideoTimestampsMap()
        val existing = getVideoTimestamps(cleanKey).toMutableList()
        // Avoid near-duplicate entries within 1 second
        if (existing.none { kotlin.math.abs(it - clampedMs) < 1000L }) {
            existing.add(clampedMs)
            existing.sort()
        }
        val arr = JSONArray().apply { existing.forEach { put(it) } }
        root.put(cleanKey, arr)
        prefs.edit().putString(KEY_VIDEO_TIMESTAMPS_JSON, root.toString()).apply()
        return existing
    }

    fun removeVideoTimestamp(videoKey: String, positionMs: Long): List<Long> {
        val cleanKey = videoKey.trim()
        if (cleanKey.isEmpty()) return emptyList()
        val root = readVideoTimestampsMap()
        val updated = getVideoTimestamps(cleanKey).filterNot { it == positionMs }.sorted()
        if (updated.isEmpty()) {
            root.remove(cleanKey)
        } else {
            root.put(cleanKey, JSONArray().apply { updated.forEach { put(it) } })
        }
        prefs.edit().putString(KEY_VIDEO_TIMESTAMPS_JSON, root.toString()).apply()
        return updated
    }

    // ---------- VIDEO SHORTS SEGMENTS ----------
    private fun readVideoShortsMap(): JSONObject {
        val raw = prefs.getString(KEY_VIDEO_SHORTS_JSON, null)
        if (raw.isNullOrBlank()) return JSONObject()
        return runCatching { JSONObject(raw) }.getOrDefault(JSONObject())
    }

    fun getVideoShorts(videoKey: String): List<VideoShortSegment> {
        val cleanKey = videoKey.trim()
        if (cleanKey.isEmpty()) return emptyList()
        val arr = readVideoShortsMap().optJSONArray(cleanKey) ?: return emptyList()
        val result = ArrayList<VideoShortSegment>(arr.length())
        for (i in 0 until arr.length()) {
            val obj = arr.optJSONObject(i) ?: continue
            VideoShortSegment.fromJson(obj, cleanKey)?.let { result.add(it) }
        }
        return result.sortedBy { it.createdAt }
    }

    fun getAllVideoShorts(): List<VideoShortSegment> {
        val root = readVideoShortsMap()
        val all = ArrayList<VideoShortSegment>()
        val keys = root.keys()
        while (keys.hasNext()) {
            val videoKey = keys.next().trim()
            if (videoKey.isEmpty()) continue
            val arr = root.optJSONArray(videoKey) ?: continue
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                VideoShortSegment.fromJson(obj, videoKey)?.let { all.add(it) }
            }
        }
        return all
    }

    fun upsertVideoShort(segment: VideoShortSegment): List<VideoShortSegment> {
        val cleanKey = segment.videoKey.trim()
        val valid = segment.validParts
        if (cleanKey.isEmpty() || valid.isEmpty()) return getVideoShorts(cleanKey)
        val cleanSeg = segment.copy(videoKey = cleanKey, parts = valid)
        val root = readVideoShortsMap()
        val existing = getVideoShorts(cleanKey).toMutableList()
        val idx = existing.indexOfFirst { it.id == cleanSeg.id }
        if (idx >= 0) {
            existing[idx] = cleanSeg
        } else {
            existing.add(cleanSeg)
        }
        val arr = JSONArray().apply { existing.forEach { put(it.toJson()) } }
        root.put(cleanKey, arr)
        prefs.edit().putString(KEY_VIDEO_SHORTS_JSON, root.toString()).apply()
        return existing
    }

    fun removeVideoShort(videoKey: String, segmentId: String): List<VideoShortSegment> {
        val cleanKey = videoKey.trim()
        if (cleanKey.isEmpty()) return emptyList()
        val root = readVideoShortsMap()
        val updated = getVideoShorts(cleanKey).filterNot { it.id == segmentId }
        if (updated.isEmpty()) {
            root.remove(cleanKey)
        } else {
            root.put(cleanKey, JSONArray().apply { updated.forEach { put(it.toJson()) } })
        }
        prefs.edit().putString(KEY_VIDEO_SHORTS_JSON, root.toString()).apply()
        return updated
    }

    fun getLastBookmarkCatalogId(): String? {
        return prefs.getString(KEY_LAST_BOOKMARK_CATALOG_ID, null)?.takeIf { it.isNotBlank() }
    }

    fun setLastBookmarkCatalogId(catalogId: String?) {
        val clean = catalogId?.trim()
        prefs.edit().apply {
            if (clean.isNullOrEmpty()) remove(KEY_LAST_BOOKMARK_CATALOG_ID)
            else putString(KEY_LAST_BOOKMARK_CATALOG_ID, clean)
        }.apply()
    }

    // ---------- PER-SITE PERMISSIONS ----------
    private fun normalizePermissionHost(host: String): String {
        return host.trim().lowercase(java.util.Locale.ROOT).removePrefix("www.")
    }

    fun getSitePermission(host: String, type: SitePermissionType): SitePermissionDecision {
        val clean = normalizePermissionHost(host)
        if (clean.isEmpty()) return SitePermissionDecision.ASK
        val raw = prefs.getString("$KEY_SITE_PERM_PREFIX${clean}_${type.key}", null)
        return SitePermissionDecision.fromStorage(raw)
    }

    fun setSitePermission(host: String, type: SitePermissionType, decision: SitePermissionDecision) {
        val clean = normalizePermissionHost(host)
        if (clean.isEmpty()) return
        val key = "$KEY_SITE_PERM_PREFIX${clean}_${type.key}"
        prefs.edit().apply {
            if (decision == SitePermissionDecision.ASK) remove(key)
            else putString(key, decision.storageValue)
        }.apply()
    }

    fun getAllSitePermissions(host: String): Map<SitePermissionType, SitePermissionDecision> {
        return SitePermissionType.entries.associateWith { getSitePermission(host, it) }
    }

    fun clearSitePermissions(host: String) {
        val clean = normalizePermissionHost(host)
        if (clean.isEmpty()) return
        prefs.edit().apply {
            SitePermissionType.entries.forEach { type ->
                remove("$KEY_SITE_PERM_PREFIX${clean}_${type.key}")
            }
        }.apply()
    }

    // ---------- SESSION PERSISTENCE ----------
    fun saveSession(tabs: List<BrowserTab>, activeTabId: String, historyStack: List<String>) {
        if (!_rememberSession.value) return
        runCatching {
            val tabsArr = JSONArray()
            tabs.forEach { tab ->
                tabsArr.put(
                    JSONObject().apply {
                        put("id", tab.id)
                        put("url", tab.url)
                        put("title", tab.title)
                        put("isHome", tab.isHome)
                        put("isNewTab", tab.isNewTab)
                        put("isDesktopMode", tab.isDesktopMode)
                        if (!tab.parentTabId.isNullOrBlank()) put("parentTabId", tab.parentTabId)
                        put("openedByWebPage", tab.openedByWebPage)
                    }
                )
            }
            val stackArr = JSONArray()
            historyStack.takeLast(30).forEach { stackArr.put(it) }

            val root = JSONObject().apply {
                put("activeTabId", activeTabId)
                put("tabs", tabsArr)
                put("stack", stackArr)
            }
            prefs.edit().putString(KEY_SAVED_SESSION_JSON, root.toString()).apply()
        }
    }

    fun loadSession(): SavedSession? {
        if (!_rememberSession.value) return null
        val raw = prefs.getString(KEY_SAVED_SESSION_JSON, null) ?: return null
        return runCatching {
            val root = JSONObject(raw)
            val tabsArr = root.optJSONArray("tabs") ?: return null
            val restored = buildList {
                for (i in 0 until tabsArr.length()) {
                    val o = tabsArr.optJSONObject(i) ?: continue
                    val id = o.optString("id").takeIf { it.isNotBlank() } ?: continue
                    val isHome = o.optBoolean("isHome", false)
                    val isNewTab = o.optBoolean("isNewTab", false)
                    val url = o.optString("url", if (isHome) XOPENER_HOME_URL else "")
                    if (!isHome && !isNewTab && url.isBlank()) continue
                    add(
                        BrowserTab(
                            id = id,
                            url = if (isHome) XOPENER_HOME_URL else url,
                            title = if (isHome) "Xopener" else o.optString("title", url).ifBlank { url },
                            isHome = isHome,
                            isNewTab = isNewTab,
                            isDesktopMode = o.optBoolean("isDesktopMode", false),
                            parentTabId = o.optString("parentTabId").takeIf { it.isNotBlank() },
                            openedByWebPage = o.optBoolean("openedByWebPage", false)
                        )
                    )
                }
            }
            if (restored.isEmpty()) return null
            val stackArr = root.optJSONArray("stack")
            val stack = buildList {
                if (stackArr != null) {
                    for (i in 0 until stackArr.length()) {
                        val s = stackArr.optString(i)
                        if (s.isNotBlank()) add(s)
                    }
                }
            }
            val active = root.optString("activeTabId").takeIf { id -> restored.any { it.id == id } }
                ?: restored.first().id
            SavedSession(tabs = restored, activeTabId = active, tabHistoryStack = stack)
        }.getOrNull()
    }

    // ---------- AD BLOCK FILTER PROVIDERS ----------
    private fun loadProviders(): List<AdBlockProvider> {
        val raw = prefs.getString(KEY_ADBLOCK_PROVIDERS, null)
        val loaded = if (raw != null) {
            runCatching {
                val arr = JSONArray(raw)
                buildList {
                    for (i in 0 until arr.length()) {
                        val o = arr.optJSONObject(i) ?: continue
                        val id = o.optString("id").takeIf { it.isNotBlank() } ?: continue
                        val url = o.optString("url").takeIf { it.isNotBlank() } ?: continue
                        add(
                            AdBlockProvider(
                                id = id,
                                name = o.optString("name", url).ifBlank { url },
                                url = url,
                                enabled = o.optBoolean("enabled", true),
                                domainCount = o.optInt("domainCount", 0),
                                lastUpdatedAt = o.optLong("lastUpdatedAt", 0L),
                                isBuiltIn = o.optBoolean("isBuiltIn", id == BUILTIN_UBLOCK_ID)
                            )
                        )
                    }
                }
            }.getOrDefault(emptyList())
        } else {
            emptyList()
        }

        // Pre-seed uBlock Origin as default ready provider on first launch (unless user explicitly removed it)
        val seededFlag = prefs.getBoolean(KEY_UBLOCK_SEEDED, false)
        if (!seededFlag && loaded.none { it.id == BUILTIN_UBLOCK_ID || it.url.contains("ublockorigin", ignoreCase = true) }) {
            val uBlockProvider = AdBlockProvider(
                id = BUILTIN_UBLOCK_ID,
                name = "uBlock Origin",
                url = BUILTIN_UBLOCK_URL,
                enabled = true,
                domainCount = 0,
                lastUpdatedAt = 0L,
                isBuiltIn = true
            )
            val seededList = listOf(uBlockProvider) + loaded
            prefs.edit().putBoolean(KEY_UBLOCK_SEEDED, true).apply()
            saveProviders(seededList)
            return seededList
        }
        return loaded
    }

    private fun saveProviders(list: List<AdBlockProvider>) {
        val arr = JSONArray()
        list.forEach { p ->
            arr.put(
                JSONObject().apply {
                    put("id", p.id)
                    put("name", p.name)
                    put("url", p.url)
                    put("enabled", p.enabled)
                    put("domainCount", p.domainCount)
                    put("lastUpdatedAt", p.lastUpdatedAt)
                    put("isBuiltIn", p.isBuiltIn)
                }
            )
        }
        prefs.edit().putString(KEY_ADBLOCK_PROVIDERS, arr.toString()).apply()
    }

    fun migrateLegacyFilterCachesIfNeeded(): Boolean {
        if (prefs.getInt(KEY_ADBLOCK_FILTER_VERSION, 0) >= CURRENT_FILTER_PARSER_VERSION) {
            return false
        }
        // Keep existing cached files active so ad blocking stays live while fresh v5 rules download in background
        val resetList = _adBlockProviders.value.map { p ->
            p.copy(lastUpdatedAt = 0L)
        }
        _adBlockProviders.value = resetList
        saveProviders(resetList)
        prefs.edit().putInt(KEY_ADBLOCK_FILTER_VERSION, CURRENT_FILTER_PARSER_VERSION).apply()
        return true
    }

    fun getEnabledProviderFiles(): List<File> {
        return _adBlockProviders.value
            .filter { it.enabled }
            .map { File(providersDir, "${it.id}.txt") }
            .filter { it.exists() }
    }

    fun loadMergedCustomBlockedDomains(): Set<String> {
        val merged = HashSet<String>()
        _adBlockProviders.value.filter { it.enabled }.forEach { provider ->
            val file = File(providersDir, "${provider.id}.txt")
            if (file.exists()) {
                runCatching {
                    file.useLines(StandardCharsets.UTF_8) { lines ->
                        lines.forEach { line ->
                            val d = line.trim()
                            if (d.isNotEmpty()) merged.add(d)
                        }
                    }
                }
            }
        }
        return merged
    }

    private data class FetchedBody(val body: String, val contentType: String)

    private fun fetchUrlBody(
        urlStr: String,
        maxChars: Int = 10 * 1024 * 1024,
        acceptHeader: String? = null
    ): FetchedBody {
        var currentUrl = urlStr
        var redirects = 0
        while (true) {
            val conn = (URL(currentUrl).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 10_000
                readTimeout = 18_000
                instanceFollowRedirects = false
                setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 14) XopenerBrowser")
                if (acceptHeader != null) setRequestProperty("Accept", acceptHeader)
            }
            var redirectTarget: String? = null
            try {
                val code = conn.responseCode
                if (code in listOf(301, 302, 303, 307, 308)) {
                    val location = conn.getHeaderField("Location")?.trim()
                    if (!location.isNullOrEmpty() && redirects < 5) {
                        redirectTarget = URL(URL(currentUrl), location).toString()
                    } else {
                        error("HTTP $code")
                    }
                } else {
                    if (code !in 200..299) {
                        if (code == 403 && currentUrl.contains("api.github.com")) {
                            error("GitHub API sınırı (403). raw.githubusercontent.com bağlantısını kullanın.")
                        }
                        error("HTTP $code")
                    }
                    val cType = conn.contentType?.lowercase().orEmpty()
                    val isGz = currentUrl.substringBefore('?').lowercase().endsWith(".gz") ||
                        cType.contains("application/gzip") ||
                        cType.contains("application/x-gzip")
                    val rawStream = conn.inputStream
                    val stream = if (isGz) java.util.zip.GZIPInputStream(rawStream) else rawStream
                    val body = stream.bufferedReader(StandardCharsets.UTF_8).use { reader ->
                        val sb = StringBuilder()
                        val buf = CharArray(8192)
                        while (sb.length < maxChars) {
                            val read = reader.read(buf)
                            if (read <= 0) break
                            sb.append(buf, 0, read)
                        }
                        sb.toString()
                    }
                    return FetchedBody(body, cType)
                }
            } finally {
                conn.disconnect()
            }
            if (redirectTarget != null) {
                currentUrl = redirectTarget
                redirects++
            }
        }
    }

    private fun isCandidateFilterFileName(lowerName: String): Boolean {
        if (lowerName.isEmpty()) return false
        if (lowerName.startsWith("readme") ||
            lowerName.startsWith("license") ||
            lowerName.startsWith("licence") ||
            lowerName.startsWith("changelog") ||
            lowerName.startsWith("contributing") ||
            lowerName.startsWith("code_of_conduct") ||
            lowerName.startsWith("security") ||
            lowerName.startsWith(".")
        ) return false
        val skipExts = listOf(
            ".md", ".markdown", ".rst", ".json", ".yml", ".yaml", ".xml", ".toml",
            ".js", ".mjs", ".cjs", ".ts", ".py", ".sh", ".bat", ".ps1", ".go", ".rs",
            ".kt", ".java", ".c", ".cpp", ".h", ".php", ".rb", ".html", ".htm", ".css",
            ".scss", ".png", ".jpg", ".jpeg", ".gif", ".webp", ".svg", ".ico", ".pdf",
            ".zip", ".tar", ".7z", ".rar", ".woff", ".woff2", ".ttf", ".lock", ".sum"
        )
        if (skipExts.any { lowerName.endsWith(it) }) return false
        val filterExts = listOf(
            ".txt", ".txt.gz", ".list", ".hosts", ".filter", ".filters", ".abp",
            ".adblock", ".ubo", ".ublock", ".rules", ".blocklist", ".domains",
            ".domain", ".conf", ".tpl", ".dns", ".rpz"
        )
        if (filterExts.any { lowerName.endsWith(it) }) return true
        return !lowerName.contains('.') &&
            (lowerName.contains("host") ||
                lowerName.contains("filter") ||
                lowerName.contains("block") ||
                lowerName.contains("ad") ||
                lowerName.contains("list") ||
                lowerName.contains("easy") ||
                lowerName.contains("privacy"))
    }

    private fun isSkippedRepoDir(lowerName: String): Boolean {
        return lowerName in setOf(
            ".git", ".github", ".vscode", ".idea", "node_modules", "docs", "doc",
            "test", "tests", "__tests__", "scripts", "script", "tools", "tool",
            "images", "img", "assets", "icons", "icon", "patches", "templates",
            "src", "locales", "i18n", "meta", "licenses", "build", "ci", "bin"
        )
    }

    private fun filterDirPriority(lowerName: String): Int = when {
        lowerName in setOf("filters", "filter", "sections", "lists", "list", "rules", "blocklists", "blocklist", "hosts") -> 0
        lowerName.contains("filter") || lowerName.contains("host") || lowerName.contains("adblock") ||
            lowerName.contains("easylist") || lowerName.contains("ublock") || lowerName.contains("adguard") ||
            lowerName.contains("block") || lowerName.contains("dns") || lowerName.contains("domain") -> 1
        lowerName in setOf("data", "output", "public", "dist", "release", "releases", "export", "exports", "txt", "abp") -> 2
        else -> 3
    }

    private fun rewriteToRawCodeUrl(rawUrl: String): String {
        val ghBlob = Regex("^https?://github\\.com/([^/]+)/([^/]+)/(?:blob|raw)/([^/]+)/(.+)$", RegexOption.IGNORE_CASE)
            .find(rawUrl)
        if (ghBlob != null) {
            return "https://raw.githubusercontent.com/${ghBlob.groupValues[1]}/${ghBlob.groupValues[2]}/${ghBlob.groupValues[3]}/${ghBlob.groupValues[4]}"
        }
        val glBlob = Regex("^https?://gitlab\\.com/(.+)/-/blob/([^/]+)/(.+)$", RegexOption.IGNORE_CASE)
            .find(rawUrl)
        if (glBlob != null) {
            return "https://gitlab.com/${glBlob.groupValues[1]}/-/raw/${glBlob.groupValues[2]}/${glBlob.groupValues[3]}"
        }
        val cbBlob = Regex("^https?://codeberg\\.org/([^/]+)/([^/]+)/src/branch/([^/]+)/(.+)$", RegexOption.IGNORE_CASE)
            .find(rawUrl)
        if (cbBlob != null) {
            return "https://codeberg.org/${cbBlob.groupValues[1]}/${cbBlob.groupValues[2]}/raw/branch/${cbBlob.groupValues[3]}/${cbBlob.groupValues[4]}"
        }
        return rawUrl
    }

    private fun collectDomainsFromGitHubApi(
        startApiUrl: String,
        maxTotal: Int,
        domains: MutableSet<String>
    ): Boolean {
        val visited = HashSet<String>()
        val queue = ArrayDeque<String>()
        queue.add(startApiUrl)
        val fileUrls = LinkedHashSet<String>()
        var dirsScanned = 0
        val maxDirs = 10
        val maxFiles = 30
        var sawValidResponse = false

        while (queue.isNotEmpty() && dirsScanned < maxDirs && fileUrls.size < maxFiles) {
            val apiUrl = queue.removeFirst()
            if (!visited.add(apiUrl)) continue
            dirsScanned++
            val apiResp = fetchUrlBody(
                apiUrl,
                maxChars = 2 * 1024 * 1024,
                acceptHeader = "application/vnd.github+json"
            )
            val trimmed = apiResp.body.trim()
            if (trimmed.startsWith("{")) {
                val obj = runCatching { JSONObject(trimmed) }.getOrNull() ?: continue
                if (obj.optString("type") == "file") {
                    sawValidResponse = true
                    val dlUrl = obj.optString("download_url")
                    if (dlUrl.startsWith("http")) fileUrls.add(dlUrl)
                }
                continue
            }
            val jsonArr = runCatching { JSONArray(trimmed) }.getOrNull() ?: continue
            sawValidResponse = true
            val subDirs = mutableListOf<Pair<Int, String>>()
            val localFiles = mutableListOf<Pair<Int, String>>()
            for (i in 0 until jsonArr.length()) {
                val obj = jsonArr.optJSONObject(i) ?: continue
                val type = obj.optString("type")
                val name = obj.optString("name").lowercase()
                if (type == "file") {
                    val size = obj.optLong("size", 0L)
                    if (size > 15L * 1024L * 1024L) continue
                    val dlUrl = obj.optString("download_url")
                    if (dlUrl.startsWith("http") && isCandidateFilterFileName(name)) {
                        val prio = when {
                            name.endsWith(".txt") || name.endsWith(".hosts") || name.endsWith(".list") ||
                                name.endsWith(".abp") || name.endsWith(".filter") || name.endsWith(".filters") -> 0
                            else -> 1
                        }
                        localFiles.add(prio to dlUrl)
                    }
                } else if (type == "dir" && !isSkippedRepoDir(name)) {
                    val subApiUrl = obj.optString("url")
                    if (subApiUrl.startsWith("https://api.github.com/")) {
                        subDirs.add(filterDirPriority(name) to subApiUrl)
                    }
                }
            }
            localFiles.sortedBy { it.first }.forEach { (_, u) ->
                if (fileUrls.size < maxFiles) fileUrls.add(u)
            }
            subDirs.sortedBy { it.first }.forEach { (_, dirApi) ->
                if (!visited.contains(dirApi)) queue.add(dirApi)
            }
        }

        for (fUrl in fileUrls.take(maxFiles)) {
            if (domains.size >= maxTotal) break
            runCatching {
                val body = fetchUrlBody(fUrl).body
                domains.addAll(AdBlockerEngine.parseFilterList(body, maxTotal - domains.size))
            }
        }
        return sawValidResponse
    }

    private fun resolveFilterDomainsFlexible(cleanUrl: String): Set<String> {
        val domains = HashSet<String>()
        val maxTotal = 180_000
        val noFragOrQuery = cleanUrl.substringBefore('#').substringBefore('?').trimEnd('/')

        // 0. GitHub Gist URL: https://gist.github.com/{user}/{gistId} or /{gistId}
        val gistMatch = Regex("^https?://gist\\.github\\.com/(?:[^/]+/)?([0-9a-fA-F]{16,})$", RegexOption.IGNORE_CASE)
            .find(noFragOrQuery)
        if (gistMatch != null) {
            val gistId = gistMatch.groupValues[1]
            val apiResp = fetchUrlBody(
                "https://api.github.com/gists/$gistId",
                maxChars = 2 * 1024 * 1024,
                acceptHeader = "application/vnd.github+json"
            )
            val root = runCatching { JSONObject(apiResp.body) }.getOrNull()
                ?: error("Gist içeriği okunamadı")
            val filesObj = root.optJSONObject("files")
            if (filesObj != null) {
                val keys = filesObj.keys()
                while (keys.hasNext() && domains.size < maxTotal) {
                    val key = keys.next()
                    val fileObj = filesObj.optJSONObject(key) ?: continue
                    val rawUrl = fileObj.optString("raw_url")
                    if (rawUrl.startsWith("http") && !key.lowercase().endsWith(".md")) {
                        runCatching {
                            val body = fetchUrlBody(rawUrl).body
                            domains.addAll(AdBlockerEngine.parseFilterList(body, maxTotal - domains.size))
                        }
                    }
                }
            }
            if (domains.isNotEmpty()) return domains
        }

        // 1. Direct raw rewrite for GitHub blob/raw, GitLab blob, Codeberg src URLs
        val rewritten = rewriteToRawCodeUrl(noFragOrQuery)
        if (rewritten != noFragOrQuery) {
            val body = fetchUrlBody(rewritten).body
            domains.addAll(AdBlockerEngine.parseFilterList(body, maxTotal))
            if (domains.isNotEmpty()) return domains
        }

        // 2. GitHub directory tree URL: https://github.com/{owner}/{repo}/tree/{branch}/{path...}
        //    Handles nested subdirectories, single files pointed to via /tree/, and rate-limit fallback.
        val ghTreeMatch = Regex("^https?://github\\.com/([^/]+)/([^/]+)/tree/([^/]+)(?:/(.*))?$", RegexOption.IGNORE_CASE)
            .find(noFragOrQuery)
        if (ghTreeMatch != null) {
            val owner = ghTreeMatch.groupValues[1]
            val repo = ghTreeMatch.groupValues[2].removeSuffix(".git")
            val branch = ghTreeMatch.groupValues[3]
            val subPath = ghTreeMatch.groupValues[4].trim('/')
            val encodedPath = if (subPath.isEmpty()) "" else "/" + subPath.split('/').joinToString("/") { Uri.encode(it) }
            val apiUrl = "https://api.github.com/repos/$owner/$repo/contents$encodedPath?ref=${Uri.encode(branch)}"
            val apiResult = runCatching { collectDomainsFromGitHubApi(apiUrl, maxTotal, domains) }
            if (domains.isNotEmpty()) return domains
            if (apiResult.isFailure && apiResult.exceptionOrNull()?.message?.contains("403") == true) {
                throw apiResult.exceptionOrNull()!!
            }
        }

        // 3. Bare GitHub repository root URL: https://github.com/{owner}/{repo}
        val ghRepoMatch = Regex("^https?://github\\.com/([^/]+)/([^/]+)$", RegexOption.IGNORE_CASE)
            .find(noFragOrQuery)
        if (ghRepoMatch != null) {
            val owner = ghRepoMatch.groupValues[1]
            val repo = ghRepoMatch.groupValues[2].removeSuffix(".git")
            val reserved = setOf("features", "topics", "orgs", "marketplace", "explore", "settings", "notifications", "login", "signup", "sponsors")
            if (!reserved.contains(owner.lowercase())) {
                val apiUrl = "https://api.github.com/repos/$owner/$repo/contents"
                val apiResult = runCatching { collectDomainsFromGitHubApi(apiUrl, maxTotal, domains) }
                if (domains.isNotEmpty()) return domains
                if (apiResult.isFailure && apiResult.exceptionOrNull()?.message?.contains("403") == true) {
                    throw apiResult.exceptionOrNull()!!
                }
            }
        }

        // 4. Direct fetch — inspect whether response is raw list or HTML index page (e.g. easylist.to, GitHub HTML fallback)
        val fetched = fetchUrlBody(cleanUrl)
        val headSample = fetched.body.take(1024).lowercase()
        val looksLikeHtml = fetched.contentType.contains("text/html") ||
            headSample.contains("<!doctype html") ||
            headSample.contains("<html") ||
            headSample.contains("<head")

        if (!looksLikeHtml) {
            domains.addAll(AdBlockerEngine.parseFilterList(fetched.body, maxTotal))
            if (domains.isNotEmpty()) return domains
        } else {
            val baseUrl = URL(cleanUrl)
            val hrefRegex = Regex("""href\s*=\s*["']([^"'#]+)["']""", RegexOption.IGNORE_CASE)
            val candidates = LinkedHashSet<String>()
            val fallbackCandidates = LinkedHashSet<String>()
            hrefRegex.findAll(fetched.body).forEach { m ->
                val rawHref = m.groupValues[1].trim()
                if (rawHref.isEmpty() || rawHref.startsWith("mailto:") || rawHref.startsWith("javascript:")) return@forEach
                val absOriginal = runCatching { URL(baseUrl, rawHref).toString() }.getOrNull() ?: return@forEach
                val abs = rewriteToRawCodeUrl(absOriginal)
                val lower = abs.lowercase()
                val fileName = lower.substringBefore('?').substringAfterLast('/')
                when {
                    abs.contains("raw.githubusercontent.com") ||
                        lower.contains("/-/raw/") ||
                        lower.contains("/raw/branch/") ||
                        lower.contains(".txt?") || lower.contains("abp?") ||
                        isCandidateFilterFileName(fileName) && (lower.contains('.') && fileName.contains('.')) -> {
                        if (!lower.endsWith(".css") && !lower.endsWith(".js") && !lower.endsWith(".png") &&
                            !lower.endsWith(".svg") && !lower.endsWith(".ico") && !lower.endsWith(".html") &&
                            !lower.endsWith(".md") && !lower.endsWith(".json")
                        ) {
                            candidates.add(abs)
                        }
                    }
                    lower.contains("easylist") || lower.contains("easyprivacy") ||
                        lower.contains("fanboy") || lower.contains("filter") ||
                        lower.contains("ublock") || lower.contains("hosts") || lower.contains("adblock") -> {
                        if (lower.startsWith("http") && !lower.endsWith(".css") && !lower.endsWith(".js") &&
                            !lower.endsWith(".png") && !lower.endsWith(".svg") && !lower.endsWith(".ico")
                        ) {
                            fallbackCandidates.add(abs)
                        }
                    }
                }
            }
            val orderedLinks = (candidates + fallbackCandidates).take(16)
            for (link in orderedLinks) {
                if (domains.size >= maxTotal) break
                runCatching {
                    val sub = fetchUrlBody(link)
                    val subHead = sub.body.take(512).lowercase()
                    val subIsHtml = sub.contentType.contains("text/html") || subHead.contains("<!doctype html") || subHead.contains("<html")
                    if (!subIsHtml) {
                        domains.addAll(AdBlockerEngine.parseFilterList(sub.body, maxTotal - domains.size))
                    }
                }
            }
            if (domains.isNotEmpty()) return domains
        }
        if (noFragOrQuery.contains("github.com/", ignoreCase = true)) {
            error("Bu GitHub bağlantısında geçerli filtre dosyası bulunamadı")
        }
        return domains
    }

    suspend fun addOrRefreshAdBlockProvider(
        rawUrl: String,
        customName: String? = null,
        existingId: String? = null
    ): Result<AdBlockProvider> = withContext(Dispatchers.IO) {
        runCatching {
            val cleanUrl = rawUrl.trim().let {
                if (it.startsWith("http://", ignoreCase = true) || it.startsWith("https://", ignoreCase = true)) it
                else "https://$it"
            }
            val uri = Uri.parse(cleanUrl)
            val scheme = uri.scheme?.lowercase().orEmpty()
            if (scheme != "http" && scheme != "https") {
                error("Geçerli bir http/https liste adresi girin")
            }

            val domains = resolveFilterDomainsFlexible(cleanUrl)
            if (domains.isEmpty()) {
                error("Listede geçerli alan adı bulunamadı")
            }

            val id = existingId ?: java.util.UUID.randomUUID().toString()
            val derivedName = customName?.trim()?.takeIf { it.isNotEmpty() }
                ?: uri.host?.removePrefix("www.") ?: "Özel Liste"
            val outFile = File(providersDir, "$id.txt")
            outFile.bufferedWriter(StandardCharsets.UTF_8).use { writer ->
                for (entry in domains) {
                    writer.write(entry)
                    writer.newLine()
                }
            }

            val prev = _adBlockProviders.value.firstOrNull { it.id == id }
            val updatedProvider = AdBlockProvider(
                id = id,
                name = derivedName,
                url = cleanUrl,
                enabled = prev?.enabled ?: true,
                domainCount = domains.size,
                lastUpdatedAt = System.currentTimeMillis(),
                isBuiltIn = prev?.isBuiltIn ?: (id == BUILTIN_UBLOCK_ID)
            )
            val nextList = _adBlockProviders.value.toMutableList()
            val idx = nextList.indexOfFirst { it.id == id || it.url.equals(cleanUrl, ignoreCase = true) }
            if (idx >= 0) {
                nextList[idx] = updatedProvider
            } else {
                nextList.add(updatedProvider)
            }
            _adBlockProviders.value = nextList
            saveProviders(nextList)
            updatedProvider
        }
    }

    fun toggleAdBlockProvider(id: String, enabled: Boolean) {
        val next = _adBlockProviders.value.map {
            if (it.id == id) it.copy(enabled = enabled) else it
        }
        _adBlockProviders.value = next
        saveProviders(next)
    }

    fun removeAdBlockProvider(id: String) {
        runCatching { File(providersDir, "$id.txt").delete() }
        val next = _adBlockProviders.value.filterNot { it.id == id }
        _adBlockProviders.value = next
        saveProviders(next)
    }

    fun updateAdBlockSettings(settings: AdBlockSettings) {
        prefs.edit()
            .putBoolean(KEY_ADBLOCK_ENABLED, settings.enabled)
            .putBoolean(KEY_ADBLOCK_COSMETIC, settings.cosmeticEnabled)
            .putBoolean(KEY_ADBLOCK_POPUP, settings.popupBlockEnabled)
            .putStringSet(KEY_ADBLOCK_WHITELIST, settings.whitelistedHosts)
            .remove(KEY_ADBLOCK_ALLOWED_HOSTS)
            .apply()
        _adBlockSettings.value = settings.copy(allowedResourceHosts = emptySet())
    }

    fun getTotalBlockedPersisted(): Long = prefs.getLong(KEY_TOTAL_BLOCKED, 0L)

    fun saveTotalBlockedPersisted(value: Long) {
        prefs.edit().putLong(KEY_TOTAL_BLOCKED, value).apply()
    }

    // ---------- BROWSING HISTORY ----------
    fun recordHistoryVisit(rawUrl: String, rawTitle: String?) {
        if (_pauseHistory.value || _hideAllMode.value) return
        val url = rawUrl.trim()
        if (url.isEmpty()) return
        val lower = url.lowercase()
        if (!lower.startsWith("http://") && !lower.startsWith("https://")) return
        if (url.startsWith(XOPENER_ORIGIN)) return

        val fallbackTitle = runCatching { Uri.parse(url).host?.removePrefix("www.") }.getOrNull() ?: url
        val title = rawTitle?.trim()?.ifBlank { fallbackTitle } ?: fallbackTitle
        val now = System.currentTimeMillis()
        val current = _history.value.toMutableList()
        current.removeAll { it.url == url }
        current.add(0, HistoryEntry(title = title, url = url, visitedAt = now))
        val trimmed = if (current.size > MAX_HISTORY_ITEMS) current.take(MAX_HISTORY_ITEMS) else current
        _history.value = trimmed
        saveHistory(trimmed)
    }

    fun deleteHistoryEntry(id: String) {
        val updated = _history.value.filterNot { it.id == id }
        _history.value = updated
        saveHistory(updated)
    }

    fun clearHistory() {
        _history.value = emptyList()
        prefs.edit().remove(KEY_HISTORY_JSON).apply()
    }

    private fun loadHistory(): List<HistoryEntry> {
        val raw = prefs.getString(KEY_HISTORY_JSON, null) ?: return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    val url = o.optString("url").takeIf { it.isNotBlank() } ?: continue
                    add(
                        HistoryEntry(
                            id = o.optString("id").ifBlank { java.util.UUID.randomUUID().toString() },
                            title = o.optString("title", url).ifBlank { url },
                            url = url,
                            visitedAt = o.optLong("visitedAt", 0L)
                        )
                    )
                }
            }
        }.getOrDefault(emptyList())
    }

    private fun saveHistory(entries: List<HistoryEntry>) {
        val arr = JSONArray()
        entries.forEach { e ->
            arr.put(
                JSONObject().apply {
                    put("id", e.id)
                    put("title", e.title)
                    put("url", e.url)
                    put("visitedAt", e.visitedAt)
                }
            )
        }
        prefs.edit().putString(KEY_HISTORY_JSON, arr.toString()).apply()
    }

    fun getCurrentPlainText(): String {
        return lastRawPlainText.ifEmpty { XopenerTxtCodec.serialize(_document.value) }
    }

    private fun loadInitialFromDisk() {
        val savedUriStr = prefs.getString(KEY_LINKED_URI, null)
        val savedEnc = prefs.getBoolean(KEY_ENCRYPTED, false)
        val savedFileName = prefs.getString(KEY_FILE_NAME, "").orEmpty()

        if (!savedUriStr.isNullOrBlank()) {
            val uri = Uri.parse(savedUriStr)
            val content = readTextFromUri(uri)
            if (content != null) {
                val decoded = XopenerCrypto.decodeIfNeeded(content)
                if (decoded != null) {
                    val encFlag = decoded.wasEncrypted || savedEnc
                    if (decoded.wasEncrypted && !savedEnc) {
                        prefs.edit().putBoolean(KEY_ENCRYPTED, true).apply()
                    }
                    applyLoadedPlainText(
                        plainText = decoded.plainText,
                        linkedUri = savedUriStr,
                        fileName = resolveDisplayName(uri) ?: savedFileName,
                        isExternal = true,
                        isEncrypted = encFlag,
                        syncOk = true
                    )
                    writeInternalBackup(decoded.plainText)
                    return
                }
            }
        }

        // Fallback to internal app memory (no external file attached unless user selects one)
        val fallbackRaw = if (internalFile.exists()) {
            runCatching { internalFile.readText(StandardCharsets.UTF_8) }.getOrDefault("")
        } else ""
        val decoded = XopenerCrypto.decodeIfNeeded(fallbackRaw)
        val plain = decoded?.plainText ?: ""
        applyLoadedPlainText(
            plainText = plain,
            linkedUri = savedUriStr,
            fileName = if (savedUriStr != null) savedFileName else "",
            isExternal = savedUriStr != null,
            isEncrypted = savedEnc || (decoded?.wasEncrypted == true),
            syncOk = savedUriStr == null
        )
    }

    private fun applyLoadedPlainText(
        plainText: String,
        linkedUri: String?,
        fileName: String,
        isExternal: Boolean,
        isEncrypted: Boolean,
        syncOk: Boolean
    ) {
        lastRawPlainText = plainText
        val parsed = XopenerTxtCodec.parse(plainText)
        _document.value = parsed
        _syncInfo.value = SyncInfo(
            linkedUri = linkedUri,
            fileName = fileName,
            isExternalLinked = isExternal,
            isEncrypted = isEncrypted,
            lastSyncedAt = if (syncOk) System.currentTimeMillis() else _syncInfo.value.lastSyncedAt,
            linkCount = parsed.links.size,
            catalogCount = parsed.catalogs.size,
            syncOk = syncOk
        )
    }

    suspend fun linkAndLoadExternalFile(uri: Uri): Result<SyncInfo> = withContext(Dispatchers.IO) {
        runCatching {
            takePersistablePermission(uri)
            val raw = readTextFromUri(uri) ?: error("Dosya okunamadı")
            val decoded = XopenerCrypto.decodeIfNeeded(raw)
                ?: error("Şifreli dosya çözülemedi")
            val name = resolveDisplayName(uri) ?: "links.txt"
            prefs.edit()
                .putString(KEY_LINKED_URI, uri.toString())
                .putString(KEY_FILE_NAME, name)
                .putBoolean(KEY_ENCRYPTED, decoded.wasEncrypted || _syncInfo.value.isEncrypted)
                .apply()

            writeInternalBackup(decoded.plainText)
            applyLoadedPlainText(
                plainText = decoded.plainText,
                linkedUri = uri.toString(),
                fileName = name,
                isExternal = true,
                isEncrypted = decoded.wasEncrypted,
                syncOk = true
            )
            _syncInfo.value
        }
    }

    suspend fun createAndLinkExternalFile(
        uri: Uri,
        initialPlainText: String? = null,
        encrypted: Boolean = _syncInfo.value.isEncrypted
    ): Result<SyncInfo> = withContext(Dispatchers.IO) {
        runCatching {
            takePersistablePermission(uri)
            val plain = initialPlainText ?: getCurrentPlainText()
            val payload = if (encrypted) XopenerCrypto.encrypt(plain) else plain
            writeTextToUri(uri, payload)
            val name = resolveDisplayName(uri) ?: "links.txt"
            prefs.edit()
                .putString(KEY_LINKED_URI, uri.toString())
                .putString(KEY_FILE_NAME, name)
                .putBoolean(KEY_ENCRYPTED, encrypted)
                .apply()
            writeInternalBackup(plain)
            applyLoadedPlainText(
                plainText = plain,
                linkedUri = uri.toString(),
                fileName = name,
                isExternal = true,
                isEncrypted = encrypted,
                syncOk = true
            )
            _syncInfo.value
        }
    }

    suspend fun saveCopyToUri(uri: Uri, plainText: String, encrypted: Boolean): Result<Unit> =
        withContext(Dispatchers.IO) {
            runCatching {
                val payload = if (encrypted) XopenerCrypto.encrypt(plainText) else plainText
                writeTextToUri(uri, payload)
            }
        }

    fun disconnectExternalFile() {
        val prev = prefs.getString(KEY_LINKED_URI, null)
        if (!prev.isNullOrBlank()) {
            runCatching {
                val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                appContext.contentResolver.releasePersistableUriPermission(Uri.parse(prev), flags)
            }
        }
        prefs.edit()
            .remove(KEY_LINKED_URI)
            .remove(KEY_FILE_NAME)
            .apply()
        val parsed = _document.value
        _syncInfo.value = _syncInfo.value.copy(
            linkedUri = null,
            fileName = "",
            isExternalLinked = false,
            linkCount = parsed.links.size,
            catalogCount = parsed.catalogs.size,
            syncOk = true
        )
    }

    /**
     * Clears in-memory & internal Xopener data and unlinks any external TXT file
     * (without deleting the user's external TXT backup file on disk).
     */
    fun clearXopenerMemory() {
        val prev = prefs.getString(KEY_LINKED_URI, null)
        if (!prev.isNullOrBlank()) {
            runCatching {
                val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                appContext.contentResolver.releasePersistableUriPermission(Uri.parse(prev), flags)
            }
        }
        prefs.edit()
            .remove(KEY_LINKED_URI)
            .remove(KEY_FILE_NAME)
            .putBoolean(KEY_ENCRYPTED, false)
            .apply()
        lastRawPlainText = ""
        _document.value = XopenerDocument()
        runCatching {
            if (internalFile.exists()) internalFile.delete()
        }
        _syncInfo.value = SyncInfo(
            linkedUri = null,
            fileName = "",
            isExternalLinked = false,
            isEncrypted = false,
            lastSyncedAt = System.currentTimeMillis(),
            linkCount = 0,
            catalogCount = 0,
            syncOk = true
        )
    }

    suspend fun refreshFromExternalFile(): Result<SyncInfo> = withContext(Dispatchers.IO) {
        val uriStr = prefs.getString(KEY_LINKED_URI, null)
            ?: return@withContext Result.success(_syncInfo.value)
        runCatching {
            val uri = Uri.parse(uriStr)
            val raw = readTextFromUri(uri) ?: error("Dosya okunamadı")
            val decoded = XopenerCrypto.decodeIfNeeded(raw)
                ?: error("Şifreli dosya çözülemedi")
            writeInternalBackup(decoded.plainText)
            applyLoadedPlainText(
                plainText = decoded.plainText,
                linkedUri = uriStr,
                fileName = resolveDisplayName(uri) ?: _syncInfo.value.fileName,
                isExternal = true,
                isEncrypted = decoded.wasEncrypted,
                syncOk = true
            )
            _syncInfo.value
        }
    }

    suspend fun setEncryptionEnabled(enabled: Boolean): Result<SyncInfo> = withContext(Dispatchers.IO) {
        prefs.edit().putBoolean(KEY_ENCRYPTED, enabled).apply()
        persistPlainText(getCurrentPlainText(), forceEncrypted = enabled)
    }

    suspend fun syncFromXopenerHtml(plainText: String, encrypted: Boolean): Result<SyncInfo> =
        withContext(Dispatchers.IO) {
            prefs.edit().putBoolean(KEY_ENCRYPTED, encrypted).apply()
            persistPlainText(plainText, forceEncrypted = encrypted)
        }

    fun updateInMemoryFromXopenerHtml(plainText: String, encrypted: Boolean) {
        lastRawPlainText = plainText
        val parsed = XopenerTxtCodec.parse(plainText)
        _document.value = parsed
        writeInternalBackup(plainText)
        prefs.edit().putBoolean(KEY_ENCRYPTED, encrypted).apply()
        val uriStr = prefs.getString(KEY_LINKED_URI, null)
        var ok = true
        if (!uriStr.isNullOrBlank()) {
            ok = runCatching {
                val payload = if (encrypted) XopenerCrypto.encrypt(plainText) else plainText
                writeTextToUri(Uri.parse(uriStr), payload)
            }.isSuccess
        }
        _syncInfo.value = _syncInfo.value.copy(
            isEncrypted = encrypted,
            lastSyncedAt = if (ok) System.currentTimeMillis() else _syncInfo.value.lastSyncedAt,
            linkCount = parsed.links.size,
            catalogCount = parsed.catalogs.size,
            syncOk = ok
        )
    }

    suspend fun addOrUpdateBookmark(
        name: String,
        url: String,
        catalogId: String?,
        site: String?,
        previousUrl: String? = null
    ): Result<SyncInfo> = withContext(Dispatchers.IO) {
        val current = _document.value
        val normalizedUrl = XopenerTxtCodec.ensureScheme(url)
        val compareNew = XopenerTxtCodec.normalizeUrlForCompare(normalizedUrl)
        val comparePrev = previousUrl?.let { XopenerTxtCodec.normalizeUrlForCompare(it) }

        val updatedCatalogs = current.catalogs.toMutableList()
        if (!catalogId.isNullOrBlank() && updatedCatalogs.none { it.id == catalogId }) {
            updatedCatalogs.add(XopenerCatalog(catalogId, "Katalog $catalogId"))
        }

        val updatedLinks = current.links.toMutableList()
        val newEntry = XopenerLink(
            name = name.trim().ifEmpty { normalizedUrl },
            url = normalizedUrl,
            catalogId = catalogId?.trim()?.ifEmpty { null },
            site = site?.trim()?.ifEmpty { null }
        )

        val matchIndex = updatedLinks.indexOfFirst {
            val norm = XopenerTxtCodec.normalizeUrlForCompare(it.url)
            norm == compareNew || (comparePrev != null && norm == comparePrev)
        }
        if (matchIndex >= 0) {
            updatedLinks[matchIndex] = newEntry
        } else {
            // Prepend to match xopener.html's quick-add unshift() behavior
            updatedLinks.add(0, newEntry)
        }

        val updatedDoc = current.copy(catalogs = updatedCatalogs, links = updatedLinks)
        persistPlainText(XopenerTxtCodec.serialize(updatedDoc), _syncInfo.value.isEncrypted)
    }

    suspend fun deleteBookmark(url: String): Result<SyncInfo> = withContext(Dispatchers.IO) {
        val current = _document.value
        val target = XopenerTxtCodec.normalizeUrlForCompare(url)
        val updatedLinks = current.links.filterNot {
            XopenerTxtCodec.normalizeUrlForCompare(it.url) == target
        }
        val updatedDoc = current.copy(links = updatedLinks)
        persistPlainText(XopenerTxtCodec.serialize(updatedDoc), _syncInfo.value.isEncrypted)
    }

    suspend fun createCatalog(id: String, name: String): Result<XopenerCatalog> =
        withContext(Dispatchers.IO) {
            val cleanId = id.trim()
            val cleanName = name.trim()
            if (cleanId.isEmpty() || cleanName.isEmpty()) {
                return@withContext Result.failure(IllegalArgumentException("Kimlik ve katalog adı gerekli"))
            }
            val current = _document.value
            if (current.catalogs.any { it.id == cleanId }) {
                return@withContext Result.failure(IllegalArgumentException("Bu kimlikte bir katalog zaten var"))
            }
            val catalog = XopenerCatalog(cleanId, cleanName)
            val updatedDoc = current.copy(catalogs = current.catalogs + catalog)
            persistPlainText(XopenerTxtCodec.serialize(updatedDoc), _syncInfo.value.isEncrypted)
                .map { catalog }
        }

    fun findBookmark(url: String): XopenerLink? {
        val target = XopenerTxtCodec.normalizeUrlForCompare(url)
        return _document.value.links.firstOrNull {
            XopenerTxtCodec.normalizeUrlForCompare(it.url) == target
        }
    }

    private fun persistPlainText(plainText: String, forceEncrypted: Boolean): Result<SyncInfo> {
        lastRawPlainText = plainText
        val parsed = XopenerTxtCodec.parse(plainText)
        _document.value = parsed
        writeInternalBackup(plainText)

        val uriStr = prefs.getString(KEY_LINKED_URI, null)
        return if (!uriStr.isNullOrBlank()) {
            runCatching {
                val payload = if (forceEncrypted) XopenerCrypto.encrypt(plainText) else plainText
                writeTextToUri(Uri.parse(uriStr), payload)
                val info = _syncInfo.value.copy(
                    isEncrypted = forceEncrypted,
                    lastSyncedAt = System.currentTimeMillis(),
                    linkCount = parsed.links.size,
                    catalogCount = parsed.catalogs.size,
                    syncOk = true
                )
                _syncInfo.value = info
                info
            }.onFailure {
                _syncInfo.value = _syncInfo.value.copy(
                    isEncrypted = forceEncrypted,
                    linkCount = parsed.links.size,
                    catalogCount = parsed.catalogs.size,
                    syncOk = false
                )
            }
        } else {
            val info = _syncInfo.value.copy(
                isEncrypted = forceEncrypted,
                lastSyncedAt = System.currentTimeMillis(),
                linkCount = parsed.links.size,
                catalogCount = parsed.catalogs.size,
                syncOk = true
            )
            _syncInfo.value = info
            Result.success(info)
        }
    }

    private fun writeInternalBackup(plainText: String) {
        runCatching {
            internalFile.writeText(plainText, StandardCharsets.UTF_8)
        }
    }

    private fun readTextFromUri(uri: Uri): String? {
        return runCatching {
            appContext.contentResolver.openInputStream(uri)?.use { stream ->
                stream.bufferedReader(StandardCharsets.UTF_8).readText()
            }
        }.getOrNull()
    }

    private fun writeTextToUri(uri: Uri, content: String) {
        val resolver = appContext.contentResolver
        val bytes = content.toByteArray(StandardCharsets.UTF_8)
        val stream = runCatching { resolver.openOutputStream(uri, "wt") }.getOrNull()
            ?: resolver.openOutputStream(uri, "w")
            ?: error("Dosya akışı açılamadı")
        stream.use { out ->
            out.write(bytes)
            out.flush()
        }
    }

    private fun takePersistablePermission(uri: Uri) {
        runCatching {
            val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
            appContext.contentResolver.takePersistableUriPermission(uri, flags)
        }
    }

    private fun resolveDisplayName(uri: Uri): String? {
        return runCatching {
            appContext.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                ?.use { cursor ->
                    if (cursor.moveToFirst()) cursor.getString(0) else null
                }
        }.getOrNull()
    }

    // ---------- FULL SETTINGS BACKUP & RESTORE ----------
    fun exportSettingsJson(): JSONObject {
        val general = JSONObject().apply {
            put("darkMode", _darkMode.value)
            put("webDarkMode", _webDarkMode.value)
            put("alwaysHttps", _alwaysHttps.value)
            put("bypassCopyRestrictions", _bypassCopyRestrictions.value)
            put("rememberSession", _rememberSession.value)
            put("pauseHistory", _pauseHistory.value)
            put("autoUpdateProviders", _autoUpdateProviders.value)
            put("hideVideoDetector", _hideVideoDetector.value)
            put("hideVideoPlayer", _hideVideoPlayer.value)
            put("hideAllMode", _hideAllMode.value)
            put("blockAutoNewTabs", _blockAutoNewTabs.value)
            put("dynamicTabWidth", _dynamicTabWidth.value)
            put("accentColorHex", _accentColorHex.value)
            if (prefs.contains(KEY_PREV_PAUSE_HISTORY)) {
                put("prevPauseHistory", prefs.getBoolean(KEY_PREV_PAUSE_HISTORY, false))
            }
            put("askBeforeDownload", _askBeforeDownload.value)
            put("defaultDownloadFolderName", _defaultDownloadFolderName.value)
            _defaultDownloadTreeUri.value?.let { put("defaultDownloadTreeUri", it) }
            put("videoDownloadFolderName", _videoDownloadFolderName.value)
            _videoDownloadTreeUri.value?.let { put("videoDownloadTreeUri", it) }
            put("videoDisplaySettings", _videoDisplaySettings.value.toJson())
            put("shortsDisplaySettings", _shortsDisplaySettings.value.toJson())
            put("videoPlayerFolderName", _videoPlayerFolderName.value)
            _videoPlayerFolderUri.value?.let { put("videoPlayerFolderUri", it) }
            put("uBlockSeeded", prefs.getBoolean(KEY_UBLOCK_SEEDED, false))
            getLastBookmarkCatalogId()?.let { put("lastBookmarkCatalogId", it) }
            put("totalBlocked", getTotalBlockedPersisted())
        }

        val adSettings = _adBlockSettings.value
        val whitelistArr = JSONArray().apply {
            adSettings.whitelistedHosts.forEach { put(it) }
        }
        val providersArr = JSONArray()
        _adBlockProviders.value.forEach { provider ->
            val domainFile = File(providersDir, "${provider.id}.txt")
            val domainsText = if (domainFile.exists()) {
                runCatching { domainFile.readText(StandardCharsets.UTF_8) }.getOrDefault("")
            } else ""
            providersArr.put(
                JSONObject().apply {
                    put("id", provider.id)
                    put("name", provider.name)
                    put("url", provider.url)
                    put("enabled", provider.enabled)
                    put("domainCount", provider.domainCount)
                    put("lastUpdatedAt", provider.lastUpdatedAt)
                    put("isBuiltIn", provider.isBuiltIn)
                    put("domainsText", domainsText)
                }
            )
        }
        val adBlockObj = JSONObject().apply {
            put("enabled", adSettings.enabled)
            put("cosmeticEnabled", adSettings.cosmeticEnabled)
            put("popupBlockEnabled", adSettings.popupBlockEnabled)
            put("whitelistedHosts", whitelistArr)
            put("providers", providersArr)
        }

        val sitePermsObj = JSONObject()
        prefs.all.forEach { (key, value) ->
            if (key.startsWith(KEY_SITE_PERM_PREFIX) && value is String) {
                sitePermsObj.put(key.removePrefix(KEY_SITE_PERM_PREFIX), value)
            }
        }

        val siteVpnObj = JSONObject()
        _siteVpnModes.value.forEach { (host, mode) ->
            if (mode != SiteVpnMode.AUTO) siteVpnObj.put(host, mode.storageValue)
        }

        val watchedVideosObj = JSONObject()
        prefs.all.forEach { (key, value) ->
            if (key.startsWith(KEY_WATCHED_VIDEOS_PREFIX) && value is Set<*>) {
                val arr = JSONArray()
                value.filterIsInstance<String>().forEach { arr.put(it) }
                if (arr.length() > 0) {
                    watchedVideosObj.put(key.removePrefix(KEY_WATCHED_VIDEOS_PREFIX), arr)
                }
            }
        }

        val bookmarksObj = JSONObject().apply {
            put("encrypted", _syncInfo.value.isEncrypted)
            put("plainText", getCurrentPlainText())
        }

        val videoTimestampsObj = readVideoTimestampsMap()
        val videoShortsObj = readVideoShortsMap()

        return JSONObject().apply {
            put("general", general)
            put("adBlock", adBlockObj)
            put("sitePermissions", sitePermsObj)
            put("siteVpnModes", siteVpnObj)
            put("watchedVideos", watchedVideosObj)
            if (videoTimestampsObj.length() > 0) {
                put("videoTimestamps", videoTimestampsObj)
            }
            if (videoShortsObj.length() > 0) {
                put("videoShorts", videoShortsObj)
            }
            if (_rememberSession.value && !_hideAllMode.value) {
                prefs.getString(KEY_SAVED_SESSION_JSON, null)?.takeIf { it.isNotBlank() }?.let {
                    put("savedSessionJson", it)
                }
            }
            put("bookmarks", bookmarksObj)
        }
    }

    fun importSettingsJson(root: JSONObject) {
        val editor = prefs.edit()

        root.optJSONObject("general")?.let { g ->
            if (g.has("darkMode")) {
                val v = g.optBoolean("darkMode", true)
                editor.putBoolean(KEY_DARK_MODE, v)
                _darkMode.value = v
            }
            if (g.has("webDarkMode")) {
                val v = g.optBoolean("webDarkMode", true)
                editor.putBoolean(KEY_WEB_DARK_MODE, v)
                _webDarkMode.value = v
            }
            if (g.has("alwaysHttps")) {
                val v = g.optBoolean("alwaysHttps", true)
                editor.putBoolean(KEY_ALWAYS_HTTPS, v)
                _alwaysHttps.value = v
            }
            if (g.has("bypassCopyRestrictions")) {
                val v = g.optBoolean("bypassCopyRestrictions", true)
                editor.putBoolean(KEY_BYPASS_COPY, v)
                _bypassCopyRestrictions.value = v
            }
            if (g.has("rememberSession")) {
                val v = g.optBoolean("rememberSession", true)
                editor.putBoolean(KEY_REMEMBER_SESSION, v)
                _rememberSession.value = v
                if (!v) editor.remove(KEY_SAVED_SESSION_JSON)
            }
            if (g.has("pauseHistory")) {
                val v = g.optBoolean("pauseHistory", false)
                editor.putBoolean(KEY_PAUSE_HISTORY, v)
                _pauseHistory.value = v
            }
            if (g.has("autoUpdateProviders")) {
                val v = g.optBoolean("autoUpdateProviders", true)
                editor.putBoolean(KEY_AUTO_UPDATE_PROVIDERS, v)
                _autoUpdateProviders.value = v
            }
            if (g.has("hideVideoDetector")) {
                val v = g.optBoolean("hideVideoDetector", false)
                editor.putBoolean(KEY_HIDE_VIDEO_DETECTOR, v)
                _hideVideoDetector.value = v
            }
            if (g.has("hideVideoPlayer")) {
                val v = g.optBoolean("hideVideoPlayer", false)
                editor.putBoolean(KEY_HIDE_VIDEO_PLAYER, v)
                _hideVideoPlayer.value = v
            }
            if (g.has("prevPauseHistory")) {
                editor.putBoolean(KEY_PREV_PAUSE_HISTORY, g.optBoolean("prevPauseHistory", false))
            } else {
                editor.remove(KEY_PREV_PAUSE_HISTORY)
            }
            if (g.has("hideAllMode")) {
                val v = g.optBoolean("hideAllMode", false)
                editor.putBoolean(KEY_HIDE_ALL_MODE, v)
                _hideAllMode.value = v
            }
            if (g.has("blockAutoNewTabs")) {
                val v = g.optBoolean("blockAutoNewTabs", true)
                editor.putBoolean(KEY_BLOCK_AUTO_NEW_TABS, v)
                _blockAutoNewTabs.value = v
            }
            if (g.has("dynamicTabWidth")) {
                val v = g.optBoolean("dynamicTabWidth", true)
                editor.putBoolean(KEY_DYNAMIC_TAB_WIDTH, v)
                _dynamicTabWidth.value = v
            }
            if (g.has("accentColorHex")) {
                val raw = g.optString("accentColorHex", "#EF4444").trim().uppercase()
                val normalized = if (raw.startsWith("#")) raw else "#$raw"
                if (Regex("^#[0-9A-F]{6}$").matches(normalized)) {
                    editor.putString(KEY_ACCENT_COLOR_HEX, normalized)
                    _accentColorHex.value = normalized
                }
            }
            if (g.has("askBeforeDownload")) {
                val v = g.optBoolean("askBeforeDownload", true)
                editor.putBoolean(KEY_ASK_BEFORE_DOWNLOAD, v)
                _askBeforeDownload.value = v
            }
            if (g.has("lastBookmarkCatalogId")) {
                val cat = g.optString("lastBookmarkCatalogId").trim()
                if (cat.isNotEmpty()) editor.putString(KEY_LAST_BOOKMARK_CATALOG_ID, cat)
            }
            if (g.has("totalBlocked")) {
                editor.putLong(KEY_TOTAL_BLOCKED, g.optLong("totalBlocked", 0L).coerceAtLeast(0L))
            }
            if (g.has("uBlockSeeded")) {
                editor.putBoolean(KEY_UBLOCK_SEEDED, g.optBoolean("uBlockSeeded", true))
            }
            // Only keep a restored custom SAF download folder URI if the OS still grants persisted access
            val treeUriStr = g.optString("defaultDownloadTreeUri").trim()
            if (treeUriStr.isNotEmpty()) {
                val hasPerm = runCatching {
                    val target = Uri.parse(treeUriStr)
                    appContext.contentResolver.persistedUriPermissions.any {
                        it.uri == target && it.isWritePermission
                    }
                }.getOrDefault(false)
                if (hasPerm) {
                    val folderName = g.optString("defaultDownloadFolderName", "İndirilenler").ifBlank { "İndirilenler" }
                    editor.putString(KEY_DEFAULT_DOWNLOAD_TREE_URI, treeUriStr)
                    editor.putString(KEY_DEFAULT_DOWNLOAD_FOLDER_NAME, folderName)
                    _defaultDownloadTreeUri.value = treeUriStr
                    _defaultDownloadFolderName.value = folderName
                }
            }
            val videoDlTreeUriStr = g.optString("videoDownloadTreeUri").trim()
            if (videoDlTreeUriStr.isNotEmpty()) {
                val hasWritePerm = runCatching {
                    val target = Uri.parse(videoDlTreeUriStr)
                    appContext.contentResolver.persistedUriPermissions.any {
                        it.uri == target && it.isWritePermission
                    }
                }.getOrDefault(false)
                if (hasWritePerm) {
                    val folderName = g.optString("videoDownloadFolderName", "")
                    editor.putString(KEY_VIDEO_DOWNLOAD_TREE_URI, videoDlTreeUriStr)
                    editor.putString(KEY_VIDEO_DOWNLOAD_FOLDER_NAME, folderName)
                    _videoDownloadTreeUri.value = videoDlTreeUriStr
                    _videoDownloadFolderName.value = folderName
                }
            }
            g.optJSONObject("videoDisplaySettings")?.let { obj ->
                val parsed = VideoDisplaySettings.fromJson(obj, VideoAspectMode.ORIGINAL)
                editor.putString(KEY_VIDEO_DISPLAY_SETTINGS, parsed.toJson().toString())
                _videoDisplaySettings.value = parsed
            }
            g.optJSONObject("shortsDisplaySettings")?.let { obj ->
                val parsed = VideoDisplaySettings.fromJson(obj, VideoAspectMode.RATIO_9_16)
                editor.putString(KEY_SHORTS_DISPLAY_SETTINGS, parsed.toJson().toString())
                _shortsDisplaySettings.value = parsed
            }
            val videoTreeUriStr = g.optString("videoPlayerFolderUri").trim()
            if (videoTreeUriStr.isNotEmpty()) {
                val hasReadPerm = runCatching {
                    val target = Uri.parse(videoTreeUriStr)
                    appContext.contentResolver.persistedUriPermissions.any {
                        it.uri == target && it.isReadPermission
                    }
                }.getOrDefault(false)
                if (hasReadPerm) {
                    val folderName = g.optString("videoPlayerFolderName", "")
                    editor.putString(KEY_VIDEO_PLAYER_FOLDER_URI, videoTreeUriStr)
                    editor.putString(KEY_VIDEO_PLAYER_FOLDER_NAME, folderName)
                    _videoPlayerFolderUri.value = videoTreeUriStr
                    _videoPlayerFolderName.value = folderName
                }
            }
        }

        root.optJSONObject("adBlock")?.let { ab ->
            val whitelist = HashSet<String>()
            ab.optJSONArray("whitelistedHosts")?.let { arr ->
                for (i in 0 until arr.length()) {
                    val host = arr.optString(i).trim()
                    if (host.isNotEmpty()) whitelist.add(host)
                }
            }
            val settings = AdBlockSettings(
                enabled = ab.optBoolean("enabled", true),
                cosmeticEnabled = ab.optBoolean("cosmeticEnabled", true),
                popupBlockEnabled = ab.optBoolean("popupBlockEnabled", true),
                whitelistedHosts = whitelist,
                allowedResourceHosts = emptySet()
            )
            editor.putBoolean(KEY_ADBLOCK_ENABLED, settings.enabled)
                .putBoolean(KEY_ADBLOCK_COSMETIC, settings.cosmeticEnabled)
                .putBoolean(KEY_ADBLOCK_POPUP, settings.popupBlockEnabled)
                .putStringSet(KEY_ADBLOCK_WHITELIST, settings.whitelistedHosts)
                .remove(KEY_ADBLOCK_ALLOWED_HOSTS)
            _adBlockSettings.value = settings

            ab.optJSONArray("providers")?.let { arr ->
                // Delete old provider files not in the restored set
                val restoredList = mutableListOf<AdBlockProvider>()
                val keptIds = HashSet<String>()
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    val rawId = o.optString("id").trim()
                    val safeId = rawId.replace(Regex("[^A-Za-z0-9_-]"), "").take(64)
                    val url = o.optString("url").trim()
                    if (safeId.isEmpty() || url.isEmpty()) continue
                    if (!url.startsWith("http://", ignoreCase = true) && !url.startsWith("https://", ignoreCase = true)) {
                        continue
                    }
                    val domainsText = o.optString("domainsText", "")
                    val count = if (domainsText.isNotEmpty()) {
                        runCatching {
                            File(providersDir, "$safeId.txt").writeText(domainsText, StandardCharsets.UTF_8)
                        }
                        domainsText.lineSequence().count { it.isNotBlank() }
                    } else {
                        o.optInt("domainCount", 0)
                    }
                    keptIds.add(safeId)
                    restoredList.add(
                        AdBlockProvider(
                            id = safeId,
                            name = o.optString("name", url).ifBlank { url },
                            url = url,
                            enabled = o.optBoolean("enabled", true),
                            domainCount = count,
                            lastUpdatedAt = o.optLong("lastUpdatedAt", 0L),
                            isBuiltIn = o.optBoolean("isBuiltIn", safeId == BUILTIN_UBLOCK_ID)
                        )
                    )
                }
                providersDir.listFiles()?.forEach { f ->
                    val fid = f.name.removeSuffix(".txt")
                    if (fid !in keptIds) runCatching { f.delete() }
                }
                _adBlockProviders.value = restoredList
                val pArr = JSONArray()
                restoredList.forEach { p ->
                    pArr.put(
                        JSONObject().apply {
                            put("id", p.id)
                            put("name", p.name)
                            put("url", p.url)
                            put("enabled", p.enabled)
                            put("domainCount", p.domainCount)
                            put("lastUpdatedAt", p.lastUpdatedAt)
                            put("isBuiltIn", p.isBuiltIn)
                        }
                    )
                }
                editor.putString(KEY_ADBLOCK_PROVIDERS, pArr.toString())
                editor.putBoolean(KEY_UBLOCK_SEEDED, true)
            }
        }

        root.optJSONObject("sitePermissions")?.let { sp ->
            // Clear existing site permissions before restoring backup state
            prefs.all.keys.filter { it.startsWith(KEY_SITE_PERM_PREFIX) }.forEach { k ->
                editor.remove(k)
            }
            val keys = sp.keys()
            while (keys.hasNext()) {
                val suffix = keys.next()
                val value = sp.optString(suffix)
                if (value == SitePermissionDecision.ALLOW.storageValue ||
                    value == SitePermissionDecision.BLOCK.storageValue
                ) {
                    editor.putString("$KEY_SITE_PERM_PREFIX$suffix", value)
                }
            }
        }

        root.optJSONObject("siteVpnModes")?.let { sv ->
            prefs.all.keys.filter { it.startsWith(KEY_SITE_VPN_PREFIX) }.forEach { k -> editor.remove(k) }
            val restored = HashMap<String, SiteVpnMode>()
            val keys = sv.keys()
            while (keys.hasNext()) {
                val host = keys.next()
                val mode = SiteVpnMode.fromStorage(sv.optString(host))
                if (host.isNotBlank() && mode != SiteVpnMode.AUTO) {
                    editor.putString("$KEY_SITE_VPN_PREFIX$host", mode.storageValue)
                    restored[host] = mode
                }
            }
            _siteVpnModes.value = restored
        }

        root.optJSONObject("watchedVideos")?.let { wv ->
            prefs.all.keys.filter { it.startsWith(KEY_WATCHED_VIDEOS_PREFIX) }.forEach { k -> editor.remove(k) }
            val keys = wv.keys()
            while (keys.hasNext()) {
                val suffix = keys.next()
                val arr = wv.optJSONArray(suffix) ?: continue
                val set = HashSet<String>()
                for (i in 0 until arr.length()) {
                    val item = arr.optString(i).trim()
                    if (item.isNotEmpty()) set.add(item)
                }
                if (set.isNotEmpty()) {
                    editor.putStringSet("$KEY_WATCHED_VIDEOS_PREFIX$suffix", set)
                }
            }
        }

        root.optJSONObject("videoTimestamps")?.let { vt ->
            val cleaned = JSONObject()
            val keys = vt.keys()
            while (keys.hasNext()) {
                val videoKey = keys.next().trim()
                if (videoKey.isEmpty()) continue
                val arr = vt.optJSONArray(videoKey) ?: continue
                val values = mutableSetOf<Long>()
                for (i in 0 until arr.length()) {
                    val ms = arr.optLong(i, -1L)
                    if (ms >= 0L) values.add(ms)
                }
                if (values.isNotEmpty()) {
                    cleaned.put(videoKey, JSONArray().apply { values.sorted().forEach { put(it) } })
                }
            }
            editor.putString(KEY_VIDEO_TIMESTAMPS_JSON, cleaned.toString())
        }

        root.optJSONObject("videoShorts")?.let { vs ->
            val cleaned = JSONObject()
            val keys = vs.keys()
            while (keys.hasNext()) {
                val videoKey = keys.next().trim()
                if (videoKey.isEmpty()) continue
                val arr = vs.optJSONArray(videoKey) ?: continue
                val validArr = JSONArray()
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    VideoShortSegment.fromJson(obj, videoKey)?.let { validArr.put(it.toJson()) }
                }
                if (validArr.length() > 0) {
                    cleaned.put(videoKey, validArr)
                }
            }
            editor.putString(KEY_VIDEO_SHORTS_JSON, cleaned.toString())
        }

        val restoredSessionJson = root.optString("savedSessionJson", "").trim()
        if (restoredSessionJson.isNotEmpty() && _rememberSession.value && !_hideAllMode.value) {
            editor.putString(KEY_SAVED_SESSION_JSON, restoredSessionJson)
        }

        editor.apply()

        root.optJSONObject("bookmarks")?.let { bm ->
            val plainText = bm.optString("plainText", "")
            val enc = bm.optBoolean("encrypted", _syncInfo.value.isEncrypted)
            if (plainText.isNotEmpty()) {
                prefs.edit().putBoolean(KEY_ENCRYPTED, enc).apply()
                lastRawPlainText = plainText
                val parsed = XopenerTxtCodec.parse(plainText)
                _document.value = parsed
                writeInternalBackup(plainText)
                val isExt = !prefs.getString(KEY_LINKED_URI, null).isNullOrBlank()
                _syncInfo.value = _syncInfo.value.copy(
                    isEncrypted = enc,
                    linkCount = parsed.links.size,
                    catalogCount = parsed.catalogs.size,
                    fileName = if (isExt) _syncInfo.value.fileName else "",
                    isExternalLinked = isExt,
                    lastSyncedAt = System.currentTimeMillis(),
                    syncOk = true
                )
            }
        }

        if (_hideAllMode.value) {
            clearHistory()
        }
    }

    companion object {
        private const val PREFS_NAME = "xopener_browser_prefs"
        private const val INTERNAL_FILE_NAME = "xopener_links.txt"
        private const val KEY_LINKED_URI = "linked_txt_uri"
        private const val KEY_FILE_NAME = "linked_txt_name"
        private const val KEY_ENCRYPTED = "txt_encrypted"
        private const val KEY_DARK_MODE = "dark_mode_enabled"
        private const val KEY_WEB_DARK_MODE = "web_dark_mode_enabled"
        private const val KEY_ALWAYS_HTTPS = "always_https_enabled"
        private const val KEY_BYPASS_COPY = "bypass_copy_restrictions"
        private const val KEY_REMEMBER_SESSION = "remember_session_enabled"
        private const val KEY_PAUSE_HISTORY = "pause_history_enabled"
        private const val KEY_AUTO_UPDATE_PROVIDERS = "auto_update_providers"
        private const val KEY_HIDE_VIDEO_DETECTOR = "hide_video_detector"
        private const val KEY_HIDE_VIDEO_PLAYER = "hide_video_player"
        private const val KEY_HIDE_ALL_MODE = "hide_all_mode"
        private const val KEY_PREV_PAUSE_HISTORY = "prev_pause_history_before_hide_all"
        private const val KEY_ASK_BEFORE_DOWNLOAD = "ask_before_download"
        private const val KEY_DEFAULT_DOWNLOAD_TREE_URI = "default_download_tree_uri"
        private const val KEY_DEFAULT_DOWNLOAD_FOLDER_NAME = "default_download_folder_name"
        private const val KEY_VIDEO_DOWNLOAD_TREE_URI = "video_download_tree_uri"
        private const val KEY_VIDEO_DOWNLOAD_FOLDER_NAME = "video_download_folder_name"
        private const val KEY_VIDEO_DISPLAY_SETTINGS = "video_display_settings_json"
        private const val KEY_SHORTS_DISPLAY_SETTINGS = "shorts_display_settings_json"
        private const val KEY_VIDEO_PLAYER_FOLDER_URI = "video_player_folder_uri"
        private const val KEY_VIDEO_PLAYER_FOLDER_NAME = "video_player_folder_name"
        private const val KEY_WATCHED_VIDEOS_PREFIX = "watched_videos_"
        private const val KEY_VIDEO_TIMESTAMPS_JSON = "video_timestamps_json"
        private const val KEY_VIDEO_SHORTS_JSON = "video_shorts_json"
        private const val KEY_SAVED_SESSION_JSON = "saved_session_json"
        private const val KEY_ADBLOCK_ENABLED = "adblock_enabled"
        private const val KEY_ADBLOCK_COSMETIC = "adblock_cosmetic"
        private const val KEY_ADBLOCK_POPUP = "adblock_popup"
        private const val KEY_ADBLOCK_WHITELIST = "adblock_whitelist"
        private const val KEY_ADBLOCK_ALLOWED_HOSTS = "adblock_allowed_hosts"
        private const val KEY_ADBLOCK_PROVIDERS = "adblock_providers_json"
        private const val KEY_ADBLOCK_FILTER_VERSION = "adblock_filter_parser_version"
        private const val CURRENT_FILTER_PARSER_VERSION = 5
        private const val KEY_TOTAL_BLOCKED = "adblock_total_blocked"
        private const val KEY_HISTORY_JSON = "browsing_history_json"
        private const val KEY_LAST_BOOKMARK_CATALOG_ID = "last_bookmark_catalog_id"
        private const val KEY_SITE_PERM_PREFIX = "site_perm_"
        private const val KEY_SITE_VPN_PREFIX = "site_vpn_mode_"
        private const val KEY_BLOCK_AUTO_NEW_TABS = "block_auto_new_tabs"
        private const val KEY_DYNAMIC_TAB_WIDTH = "dynamic_tab_width"
        private const val KEY_ACCENT_COLOR_HEX = "theme_accent_color_hex"
        private const val KEY_UBLOCK_SEEDED = "builtin_ublock_seeded"
        const val BUILTIN_UBLOCK_ID = "builtin_ublock"
        const val BUILTIN_UBLOCK_URL = "https://ublockorigin.github.io/uAssets/filters/filters.txt"
        private const val MAX_HISTORY_ITEMS = 200

        val PRESET_FILTER_LISTS = listOf(
            PresetFilterList(
                name = "uBlock Origin",
                url = BUILTIN_UBLOCK_URL,
                description = "uBlock ana reklam listesi"
            ),
            PresetFilterList(
                name = "uBlock Quick Fixes",
                url = "https://ublockorigin.github.io/uAssets/filters/quick-fixes.txt",
                description = "Hızlı reklam & video düzeltmeleri"
            ),
            PresetFilterList(
                name = "EasyList",
                url = "https://easylist.to/easylist/easylist.txt",
                description = "Standart web reklamları"
            ),
            PresetFilterList(
                name = "EasyPrivacy",
                url = "https://easylist.to/easylist/easyprivacy.txt",
                description = "İzleyici engelleme"
            ),
            PresetFilterList(
                name = "AdGuard Türkçe",
                url = "https://github.com/AdguardTeam/AdguardFilters/tree/master/TurkishFilter/sections",
                description = "Türkçe site filtreleri"
            ),
            PresetFilterList(
                name = "AdGuard DNS",
                url = "https://adguardteam.github.io/AdGuardSDNSFilter/Filters/filter.txt",
                description = "Reklam, izleyici ve pop-up"
            ),
            PresetFilterList(
                name = "Peter Lowe's AdList",
                url = "https://pgl.yoyo.org/adservers/serverlist.php?hostformat=hosts&showintro=0&mimetype=plaintext",
                description = "Hafif ve hızlı reklam sunucuları"
            ),
            PresetFilterList(
                name = "OISD Small",
                url = "https://small.oisd.nl/",
                description = "Hafif genel liste"
            ),
            PresetFilterList(
                name = "StevenBlack Hosts",
                url = "https://raw.githubusercontent.com/StevenBlack/hosts/master/hosts",
                description = "Kapsamlı hosts listesi"
            )
        )
    }
}
