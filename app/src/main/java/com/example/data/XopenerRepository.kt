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
        return AdBlockSettings(
            enabled = prefs.getBoolean(KEY_ADBLOCK_ENABLED, true),
            cosmeticEnabled = prefs.getBoolean(KEY_ADBLOCK_COSMETIC, true),
            popupBlockEnabled = prefs.getBoolean(KEY_ADBLOCK_POPUP, true),
            whitelistedHosts = whitelist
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
        val raw = prefs.getString(KEY_ADBLOCK_PROVIDERS, null) ?: return emptyList()
        return runCatching {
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
                            isBuiltIn = false
                        )
                    )
                }
            }
        }.getOrDefault(emptyList())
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
                }
            )
        }
        prefs.edit().putString(KEY_ADBLOCK_PROVIDERS, arr.toString()).apply()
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

            val conn = (URL(cleanUrl).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 10_000
                readTimeout = 15_000
                instanceFollowRedirects = true
                setRequestProperty("User-Agent", "Mozilla/5.0 XopenerBrowser")
            }
            val text = try {
                val code = conn.responseCode
                if (code !in 200..299) {
                    error("HTTP $code")
                }
                conn.inputStream.bufferedReader(StandardCharsets.UTF_8).use { reader ->
                    val sb = StringBuilder()
                    val buf = CharArray(8192)
                    val maxChars = 10 * 1024 * 1024
                    while (sb.length < maxChars) {
                        val read = reader.read(buf)
                        if (read <= 0) break
                        sb.append(buf, 0, read)
                    }
                    sb.toString()
                }
            } finally {
                conn.disconnect()
            }

            val domains = AdBlockerEngine.parseFilterList(text)
            if (domains.isEmpty()) {
                error("Listede geçerli alan adı bulunamadı")
            }

            val id = existingId ?: java.util.UUID.randomUUID().toString()
            val derivedName = customName?.trim()?.takeIf { it.isNotEmpty() }
                ?: uri.host?.removePrefix("www.") ?: "Özel Liste"
            val outFile = File(providersDir, "$id.txt")
            outFile.writeText(domains.joinToString("\n"), StandardCharsets.UTF_8)

            val updatedProvider = AdBlockProvider(
                id = id,
                name = derivedName,
                url = cleanUrl,
                enabled = true,
                domainCount = domains.size,
                lastUpdatedAt = System.currentTimeMillis(),
                isBuiltIn = false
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
            .apply()
        _adBlockSettings.value = settings
    }

    fun getTotalBlockedPersisted(): Long = prefs.getLong(KEY_TOTAL_BLOCKED, 0L)

    fun saveTotalBlockedPersisted(value: Long) {
        prefs.edit().putLong(KEY_TOTAL_BLOCKED, value).apply()
    }

    // ---------- BROWSING HISTORY ----------
    fun recordHistoryVisit(rawUrl: String, rawTitle: String?) {
        if (_pauseHistory.value) return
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
        val savedFileName = prefs.getString(KEY_FILE_NAME, INTERNAL_FILE_NAME) ?: INTERNAL_FILE_NAME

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

        // Fallback to internal file
        val fallbackRaw = if (internalFile.exists()) {
            runCatching { internalFile.readText(StandardCharsets.UTF_8) }.getOrDefault("")
        } else ""
        val decoded = XopenerCrypto.decodeIfNeeded(fallbackRaw)
        val plain = decoded?.plainText ?: ""
        applyLoadedPlainText(
            plainText = plain,
            linkedUri = savedUriStr,
            fileName = if (savedUriStr != null) savedFileName else INTERNAL_FILE_NAME,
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
            .putString(KEY_FILE_NAME, INTERNAL_FILE_NAME)
            .apply()
        val parsed = _document.value
        _syncInfo.value = _syncInfo.value.copy(
            linkedUri = null,
            fileName = INTERNAL_FILE_NAME,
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
            .putString(KEY_FILE_NAME, INTERNAL_FILE_NAME)
            .putBoolean(KEY_ENCRYPTED, false)
            .apply()
        lastRawPlainText = ""
        _document.value = XopenerDocument()
        runCatching {
            if (internalFile.exists()) internalFile.writeText("", StandardCharsets.UTF_8)
        }
        _syncInfo.value = SyncInfo(
            linkedUri = null,
            fileName = INTERNAL_FILE_NAME,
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
        private const val KEY_SAVED_SESSION_JSON = "saved_session_json"
        private const val KEY_ADBLOCK_ENABLED = "adblock_enabled"
        private const val KEY_ADBLOCK_COSMETIC = "adblock_cosmetic"
        private const val KEY_ADBLOCK_POPUP = "adblock_popup"
        private const val KEY_ADBLOCK_WHITELIST = "adblock_whitelist"
        private const val KEY_ADBLOCK_PROVIDERS = "adblock_providers_json"
        private const val KEY_TOTAL_BLOCKED = "adblock_total_blocked"
        private const val KEY_HISTORY_JSON = "browsing_history_json"
        private const val KEY_LAST_BOOKMARK_CATALOG_ID = "last_bookmark_catalog_id"
        private const val MAX_HISTORY_ITEMS = 200

        val PRESET_FILTER_LISTS = listOf(
            PresetFilterList(
                name = "AdGuard DNS",
                url = "https://adguardteam.github.io/AdGuardSDNSFilter/Filters/filter.txt",
                description = "Reklam, izleyici ve pop-up"
            ),
            PresetFilterList(
                name = "OISD Small",
                url = "https://small.oisd.nl/",
                description = "Hafif ve hızlı genel liste"
            ),
            PresetFilterList(
                name = "StevenBlack Hosts",
                url = "https://raw.githubusercontent.com/StevenBlack/hosts/master/hosts",
                description = "Kapsamlı hosts engelleme"
            ),
            PresetFilterList(
                name = "EasyList",
                url = "https://easylist.to/easylist/easylist.txt",
                description = "Standart web reklamları"
            ),
            PresetFilterList(
                name = "EasyPrivacy",
                url = "https://easylist.to/easylist/easyprivacy.txt",
                description = "Gizlilik ve izleyici engelleme"
            )
        )
    }
}
