package com.example.data

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.io.File
import java.io.InputStream
import java.nio.charset.StandardCharsets

/**
 * Manages the active Xopener HTML home page (bundled default vs user-updated custom HTML),
 * stores configurable HTML<->Android bridge ID/function mappings, validates compatibility,
 * and safely injects the matching bridge script before </body>.
 */
class XopenerHtmlManager(context: Context) {
    private val appContext = context.applicationContext
    private val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val customHtmlFile = File(appContext.filesDir, CUSTOM_HTML_FILE)

    private val _bridgeMapping = MutableStateFlow(loadBridgeMapping())
    val bridgeMapping: StateFlow<HtmlBridgeMapping> = _bridgeMapping.asStateFlow()

    private val _htmlInfo = MutableStateFlow(loadInfo(_bridgeMapping.value))
    val htmlInfo: StateFlow<CustomHtmlInfo> = _htmlInfo.asStateFlow()

    private fun readActiveRawHtml(): Pair<String, Boolean> {
        val isCustom = prefs.getBoolean(KEY_IS_CUSTOM, false) && customHtmlFile.exists()
        if (isCustom) {
            val customRaw = runCatching { customHtmlFile.readText(StandardCharsets.UTF_8) }.getOrNull()
            if (!customRaw.isNullOrBlank()) {
                return customRaw to true
            }
        }
        val defaultRaw = runCatching {
            appContext.assets.open("xopener.html").bufferedReader(StandardCharsets.UTF_8).use { it.readText() }
        }.getOrDefault("")
        return defaultRaw to false
    }

    private fun loadInfo(mapping: HtmlBridgeMapping): CustomHtmlInfo {
        val isCustom = prefs.getBoolean(KEY_IS_CUSTOM, false) && customHtmlFile.exists()
        val (raw, usingCustom) = readActiveRawHtml()
        val missing = if (isCustom || !mapping.isDefault) findMissingHooks(raw, mapping) else emptyList()
        val hasBridge = raw.contains("XOPENER_ANDROID_BRIDGE") || raw.contains("window.__xopenerApplyFromNative")
        return CustomHtmlInfo(
            isCustom = usingCustom,
            fileName = if (usingCustom) {
                prefs.getString(KEY_FILE_NAME, "custom_xopener.html") ?: "custom_xopener.html"
            } else {
                "xopener.html (Varsayılan)"
            },
            updatedAt = if (usingCustom) prefs.getLong(KEY_UPDATED_AT, customHtmlFile.lastModified()) else 0L,
            missingHooks = missing,
            bridgeAutoInjected = usingCustom && !hasBridge,
            hasCustomBridgeMapping = !mapping.isDefault
        )
    }

    fun openActiveHtmlStream(): InputStream {
        val mapping = _bridgeMapping.value
        val (raw, usingCustom) = readActiveRawHtml()
        if (raw.isBlank()) {
            return appContext.assets.open("xopener.html")
        }
        val hasCompleteBridge = raw.contains("window.__xopenerApplyFromNative") &&
            raw.contains("window.XopenerAndroid")
        // Fast path: untouched default HTML with default bridge mapping
        if (!usingCustom && mapping.isDefault && hasCompleteBridge) {
            return ByteArrayInputStream(raw.toByteArray(StandardCharsets.UTF_8))
        }
        val finalHtml = injectManagedBridge(raw, mapping)
        return ByteArrayInputStream(finalHtml.toByteArray(StandardCharsets.UTF_8))
    }

    suspend fun importCustomHtml(uri: Uri): Result<CustomHtmlInfo> = withContext(Dispatchers.IO) {
        runCatching {
            val raw = appContext.contentResolver.openInputStream(uri)?.use { stream ->
                stream.bufferedReader(StandardCharsets.UTF_8).readText()
            } ?: error("HTML dosyası okunamadı")

            val trimmed = raw.trim()
            if (trimmed.isEmpty() ||
                (!trimmed.contains("<html", ignoreCase = true) &&
                    !trimmed.contains("<!doctype", ignoreCase = true) &&
                    !trimmed.contains("<body", ignoreCase = true) &&
                    !trimmed.contains("<script", ignoreCase = true))
            ) {
                error("Geçerli bir HTML dosyası seçilmedi")
            }

            customHtmlFile.writeText(raw, StandardCharsets.UTF_8)
            val displayName = resolveDisplayName(uri) ?: "xopener_custom.html"
            val now = System.currentTimeMillis()
            prefs.edit()
                .putBoolean(KEY_IS_CUSTOM, true)
                .putString(KEY_FILE_NAME, displayName)
                .putLong(KEY_UPDATED_AT, now)
                .apply()

            val info = loadInfo(_bridgeMapping.value)
            _htmlInfo.value = info
            info
        }
    }

    fun resetToDefault() {
        runCatching {
            if (customHtmlFile.exists()) customHtmlFile.delete()
        }
        prefs.edit()
            .putBoolean(KEY_IS_CUSTOM, false)
            .remove(KEY_FILE_NAME)
            .remove(KEY_UPDATED_AT)
            .apply()
        _htmlInfo.value = loadInfo(_bridgeMapping.value)
    }

    /**
     * Sanitizes and saves user-customized HTML element IDs and JS function names,
     * immediately re-validating compatibility against the active HTML file.
     * Returns Pair(updatedInfo, hadSanitizedFields).
     */
    fun saveBridgeMapping(input: HtmlBridgeMapping): Pair<CustomHtmlInfo, Boolean> {
        val d = HtmlBridgeMapping()
        var sanitizedAny = false

        fun cleanId(raw: String, fallback: String): String {
            val trimmed = raw.trim().removePrefix("#")
            val cleaned = sanitizeDomId(trimmed, fallback)
            if (trimmed.isNotEmpty() && cleaned != trimmed) sanitizedAny = true
            return cleaned
        }

        fun cleanFn(raw: String, fallback: String): String {
            val trimmed = raw.trim().removeSuffix("()")
            val cleaned = sanitizeJsIdentifier(trimmed, fallback)
            if (trimmed.isNotEmpty() && cleaned != trimmed) sanitizedAny = true
            return cleaned
        }

        val safeMapping = HtmlBridgeMapping(
            editAreaId = cleanId(input.editAreaId, d.editAreaId),
            fileInputId = cleanId(input.fileInputId, d.fileInputId),
            syncBtnId = cleanId(input.syncBtnId, d.syncBtnId),
            downloadBtnId = cleanId(input.downloadBtnId, d.downloadBtnId),
            exitBtnId = cleanId(input.exitBtnId, d.exitBtnId),
            swEncId = cleanId(input.swEncId, d.swEncId),
            syncPickId = cleanId(input.syncPickId, d.syncPickId),
            syncPickBtnId = cleanId(input.syncPickBtnId, d.syncPickBtnId),
            nfNewBtnId = cleanId(input.nfNewBtnId, d.nfNewBtnId),
            nfTextId = cleanId(input.nfTextId, d.nfTextId),
            nfNoteId = cleanId(input.nfNoteId, d.nfNoteId),
            persistFn = cleanFn(input.persistFn, d.persistFn),
            startAppFn = cleanFn(input.startAppFn, d.startAppFn),
            processContentFn = cleanFn(input.processContentFn, d.processContentFn),
            updateEditAreaFn = cleanFn(input.updateEditAreaFn, d.updateEditAreaFn),
            setFileNameFn = cleanFn(input.setFileNameFn, d.setFileNameFn),
            markSyncedFn = cleanFn(input.markSyncedFn, d.markSyncedFn),
            refreshSyncDotFn = cleanFn(input.refreshSyncDotFn, d.refreshSyncDotFn),
            secSyncUiFn = cleanFn(input.secSyncUiFn, d.secSyncUiFn),
            updateHideBtnFn = cleanFn(input.updateHideBtnFn, d.updateHideBtnFn),
            showViewFn = cleanFn(input.showViewFn, d.showViewFn)
        )

        persistBridgeMapping(safeMapping)
        _bridgeMapping.value = safeMapping
        val info = loadInfo(safeMapping)
        _htmlInfo.value = info
        return info to sanitizedAny
    }

    fun resetBridgeMapping(): CustomHtmlInfo {
        val defaults = HtmlBridgeMapping()
        prefs.edit().remove(KEY_BRIDGE_MAPPING).apply()
        _bridgeMapping.value = defaults
        val info = loadInfo(defaults)
        _htmlInfo.value = info
        return info
    }

    private fun loadBridgeMapping(): HtmlBridgeMapping {
        val raw = prefs.getString(KEY_BRIDGE_MAPPING, null) ?: return HtmlBridgeMapping()
        val d = HtmlBridgeMapping()
        return runCatching {
            val o = JSONObject(raw)
            HtmlBridgeMapping(
                editAreaId = sanitizeDomId(o.optString("editAreaId", d.editAreaId), d.editAreaId),
                fileInputId = sanitizeDomId(o.optString("fileInputId", d.fileInputId), d.fileInputId),
                syncBtnId = sanitizeDomId(o.optString("syncBtnId", d.syncBtnId), d.syncBtnId),
                downloadBtnId = sanitizeDomId(o.optString("downloadBtnId", d.downloadBtnId), d.downloadBtnId),
                exitBtnId = sanitizeDomId(o.optString("exitBtnId", d.exitBtnId), d.exitBtnId),
                swEncId = sanitizeDomId(o.optString("swEncId", d.swEncId), d.swEncId),
                syncPickId = sanitizeDomId(o.optString("syncPickId", d.syncPickId), d.syncPickId),
                syncPickBtnId = sanitizeDomId(o.optString("syncPickBtnId", d.syncPickBtnId), d.syncPickBtnId),
                nfNewBtnId = sanitizeDomId(o.optString("nfNewBtnId", d.nfNewBtnId), d.nfNewBtnId),
                nfTextId = sanitizeDomId(o.optString("nfTextId", d.nfTextId), d.nfTextId),
                nfNoteId = sanitizeDomId(o.optString("nfNoteId", d.nfNoteId), d.nfNoteId),
                persistFn = sanitizeJsIdentifier(o.optString("persistFn", d.persistFn), d.persistFn),
                startAppFn = sanitizeJsIdentifier(o.optString("startAppFn", d.startAppFn), d.startAppFn),
                processContentFn = sanitizeJsIdentifier(o.optString("processContentFn", d.processContentFn), d.processContentFn),
                updateEditAreaFn = sanitizeJsIdentifier(o.optString("updateEditAreaFn", d.updateEditAreaFn), d.updateEditAreaFn),
                setFileNameFn = sanitizeJsIdentifier(o.optString("setFileNameFn", d.setFileNameFn), d.setFileNameFn),
                markSyncedFn = sanitizeJsIdentifier(o.optString("markSyncedFn", d.markSyncedFn), d.markSyncedFn),
                refreshSyncDotFn = sanitizeJsIdentifier(o.optString("refreshSyncDotFn", d.refreshSyncDotFn), d.refreshSyncDotFn),
                secSyncUiFn = sanitizeJsIdentifier(o.optString("secSyncUiFn", d.secSyncUiFn), d.secSyncUiFn),
                updateHideBtnFn = sanitizeJsIdentifier(o.optString("updateHideBtnFn", d.updateHideBtnFn), d.updateHideBtnFn),
                showViewFn = sanitizeJsIdentifier(o.optString("showViewFn", d.showViewFn), d.showViewFn)
            )
        }.getOrDefault(d)
    }

    private fun persistBridgeMapping(m: HtmlBridgeMapping) {
        val o = JSONObject().apply {
            put("editAreaId", m.editAreaId)
            put("fileInputId", m.fileInputId)
            put("syncBtnId", m.syncBtnId)
            put("downloadBtnId", m.downloadBtnId)
            put("exitBtnId", m.exitBtnId)
            put("swEncId", m.swEncId)
            put("syncPickId", m.syncPickId)
            put("syncPickBtnId", m.syncPickBtnId)
            put("nfNewBtnId", m.nfNewBtnId)
            put("nfTextId", m.nfTextId)
            put("nfNoteId", m.nfNoteId)
            put("persistFn", m.persistFn)
            put("startAppFn", m.startAppFn)
            put("processContentFn", m.processContentFn)
            put("updateEditAreaFn", m.updateEditAreaFn)
            put("setFileNameFn", m.setFileNameFn)
            put("markSyncedFn", m.markSyncedFn)
            put("refreshSyncDotFn", m.refreshSyncDotFn)
            put("secSyncUiFn", m.secSyncUiFn)
            put("updateHideBtnFn", m.updateHideBtnFn)
            put("showViewFn", m.showViewFn)
        }
        prefs.edit().putString(KEY_BRIDGE_MAPPING, o.toString()).apply()
    }

    private fun findMissingHooks(html: String, m: HtmlBridgeMapping): List<String> {
        val missing = mutableListOf<String>()

        fun hasDomId(id: String): Boolean {
            return html.contains("id=\"$id\"") || html.contains("id='$id'")
        }

        fun hasFn(name: String): Boolean {
            return html.contains("function $name") ||
                html.contains("window.$name") ||
                html.contains("const $name") ||
                html.contains("let $name")
        }

        val domChecks = listOf(
            m.editAreaId,
            m.fileInputId,
            m.syncBtnId,
            m.downloadBtnId,
            m.exitBtnId,
            m.swEncId
        )
        domChecks.forEach { id ->
            if (!hasDomId(id)) missing.add("#$id")
        }

        val fnChecks = listOf(
            m.processContentFn,
            m.updateEditAreaFn,
            m.persistFn,
            m.startAppFn
        )
        fnChecks.forEach { fn ->
            if (!hasFn(fn)) missing.add("$fn()")
        }

        if (!html.contains("LMENC2:")) {
            missing.add("LMENC2:")
        }
        return missing
    }

    private fun injectManagedBridge(rawHtml: String, m: HtmlBridgeMapping): String {
        val stripped = stripExistingBridgeBlock(rawHtml)
        val bridgeScript = buildBridgeScript(m)
        val bodyCloseRegex = Regex("</body>", RegexOption.IGNORE_CASE)
        val match = bodyCloseRegex.findAll(stripped).lastOrNull()
        return if (match != null) {
            stripped.substring(0, match.range.first) +
                bridgeScript +
                "\n" +
                stripped.substring(match.range.first)
        } else {
            stripped + "\n" + bridgeScript
        }
    }

    private fun stripExistingBridgeBlock(rawHtml: String): String {
        // Remove marker-based managed bridge script if present
        val managedRegex = Regex(
            "<script[^>]*>\\s*//\\s*XOPENER_ANDROID_BRIDGE_START[\\s\\S]*?//\\s*XOPENER_ANDROID_BRIDGE_END\\s*</script>",
            RegexOption.IGNORE_CASE
        )
        var cleaned = managedRegex.replace(rawHtml, "")
        // Also remove the original bundled default bridge script block if present
        val bundledRegex = Regex(
            "<script[^>]*>\\s*//\\s*-+\\s*XOPENER ANDROID NATIVE BRIDGE\\s*-+[\\s\\S]*?</script>",
            RegexOption.IGNORE_CASE
        )
        cleaned = bundledRegex.replace(cleaned, "")
        return cleaned
    }

    private fun buildBridgeScript(m: HtmlBridgeMapping): String {
        val editArea = JSONObject.quote(m.editAreaId)
        val fileInput = JSONObject.quote(m.fileInputId)
        val syncBtn = JSONObject.quote(m.syncBtnId)
        val downloadBtn = JSONObject.quote(m.downloadBtnId)
        val exitBtn = JSONObject.quote(m.exitBtnId)
        val swEnc = JSONObject.quote(m.swEncId)
        val syncPick = JSONObject.quote(m.syncPickId)
        val syncPickBtn = JSONObject.quote(m.syncPickBtnId)
        val nfNewBtn = JSONObject.quote(m.nfNewBtnId)
        val nfText = JSONObject.quote(m.nfTextId)
        val nfNote = JSONObject.quote(m.nfNoteId)

        val persistFn = JSONObject.quote(m.persistFn)
        val startAppFn = JSONObject.quote(m.startAppFn)
        val processContentFn = JSONObject.quote(m.processContentFn)
        val updateEditAreaFn = JSONObject.quote(m.updateEditAreaFn)
        val setFileNameFn = JSONObject.quote(m.setFileNameFn)
        val markSyncedFn = JSONObject.quote(m.markSyncedFn)
        val refreshSyncDotFn = JSONObject.quote(m.refreshSyncDotFn)
        val secSyncUiFn = JSONObject.quote(m.secSyncUiFn)
        val updateHideBtnFn = JSONObject.quote(m.updateHideBtnFn)
        val showViewFn = JSONObject.quote(m.showViewFn)

        return """
<script>
// XOPENER_ANDROID_BRIDGE_START
(function () {
  if (!window.XopenerAndroid) return;
  let applyingNative = false;
  let syncTimer = null;

  const IDS = {
    editArea: $editArea,
    fileInput: $fileInput,
    syncBtn: $syncBtn,
    downloadBtn: $downloadBtn,
    exitBtn: $exitBtn,
    swEnc: $swEnc,
    syncPick: $syncPick,
    syncPickBtn: $syncPickBtn,
    nfNewBtn: $nfNewBtn,
    nfText: $nfText,
    nfNote: $nfNote
  };

  const FNS = {
    persist: $persistFn,
    startApp: $startAppFn,
    processContent: $processContentFn,
    updateEditArea: $updateEditAreaFn,
    setFileName: $setFileNameFn,
    markSynced: $markSyncedFn,
    refreshSyncDot: $refreshSyncDotFn,
    secSyncUI: $secSyncUiFn,
    updateHideBtn: $updateHideBtnFn,
    showView: $showViewFn
  };

  document.documentElement.style.colorScheme = 'dark';

  const getEl = id => (typeof ${'$'} === 'function' ? ${'$'}(id) : null) || document.getElementById(id);
  const callFn = (name, ...args) => {
    const fn = window[name];
    if (typeof fn === 'function') {
      return fn.apply(window, args);
    }
    return undefined;
  };

  if (typeof window[FNS.persist] === 'function') {
    const origPersist = window[FNS.persist];
    window[FNS.persist] = function () {
      origPersist.apply(this, arguments);
      if (!applyingNative && window.XopenerAndroid) {
        const ea = getEl(IDS.editArea);
        if (ea) {
          const content = ea.value;
          clearTimeout(syncTimer);
          syncTimer = setTimeout(() => {
            try { window.XopenerAndroid.onDataChanged(content, typeof encFile !== 'undefined' ? !!encFile : false); } catch (e) {}
          }, 200);
        }
      }
    };
  }

  window.__xopenerApplyFromNative = function (plainText, name, wasEnc, isExternal) {
    applyingNative = true;
    try {
      if (typeof plainText === 'string') {
        if (wasEnc && typeof encFile !== 'undefined') {
          encFile = true;
          localStorage.setItem('linkMasterEncFile', '1');
        }
        callFn(FNS.processContent, plainText, true);
        callFn(FNS.setFileName, isExternal ? (name || 'links.txt') : '');
        callFn(FNS.markSynced, !!wasEnc);
        callFn(FNS.secSyncUI);
        callFn(FNS.refreshSyncDot);
        callFn(FNS.updateHideBtn);
      }
    } finally {
      applyingNative = false;
    }
  };

  window.__xopenerGetCurrentText = function () {
    try {
      callFn(FNS.updateEditArea);
      const ea = getEl(IDS.editArea);
      return ea ? ea.value : '';
    } catch (e) {
      return '';
    }
  };

  const fileInput = getEl(IDS.fileInput);
  if (fileInput) {
    fileInput.addEventListener('click', function (e) {
      e.preventDefault();
      e.stopImmediatePropagation();
      try { window.XopenerAndroid.openTxtPicker(); } catch (err) {}
    }, true);
  }

  const syncBtn = getEl(IDS.syncBtn);
  if (syncBtn) {
    syncBtn.onclick = function () {
      const ea = getEl(IDS.editArea);
      if (ea) callFn(FNS.processContent, ea.value, true);
      callFn(FNS.updateEditArea);
      const content = ea ? ea.value : '';
      try {
        const result = window.XopenerAndroid.syncNow(content, typeof encFile !== 'undefined' ? !!encFile : false);
        if (result === 'ok') {
          callFn(FNS.markSynced, typeof encFile !== 'undefined' ? !!encFile : false);
          if (getEl(IDS.syncPick)) getEl(IDS.syncPick).style.display = 'none';
          callFn(FNS.showView, 'mainView');
        } else if (result === 'no_file' && typeof showNoFileDialog === 'function') {
          showNoFileDialog();
        }
      } catch (e) {
        alert('Senkronizasyon hatası: ' + (e.message || e));
      }
    };
  }

  const downloadBtn = getEl(IDS.downloadBtn);
  if (downloadBtn) {
    downloadBtn.onclick = async function () {
      const ea = getEl(IDS.editArea);
      if (ea) callFn(FNS.processContent, ea.value, true);
      callFn(FNS.updateEditArea);
      try {
        window.XopenerAndroid.saveAsNewFile(ea ? ea.value : '', typeof encFile !== 'undefined' ? !!encFile : false);
        callFn(FNS.showView, 'mainView');
      } catch (e) {
        alert('Kaydetme hatası: ' + (e.message || e));
      }
    };
  }

  window.showNoFileDialog = function () {
    if (getEl(IDS.nfText)) getEl(IDS.nfText).textContent = 'Şu an harici bir .txt dosyası bağlı değil. Yeni bir dosya oluşturabilir veya mevcut Xopener .txt dosyanı seçip doğrudan eşitleyebilirsin.';
    if (getEl(IDS.nfNote)) getEl(IDS.nfNote).textContent = 'Seçtiğin dosya hem bu ekran hem de tarayıcı yer imleriyle ortak kullanılır.';
    if (getEl(IDS.syncPickBtn)) getEl(IDS.syncPickBtn).style.display = 'block';
    if (getEl(IDS.syncPick)) getEl(IDS.syncPick).style.display = 'flex';
  };

  if (getEl(IDS.nfNewBtn)) {
    getEl(IDS.nfNewBtn).onclick = function () {
      callFn(FNS.updateEditArea);
      if (getEl(IDS.syncPick)) getEl(IDS.syncPick).style.display = 'none';
      const ea = getEl(IDS.editArea);
      try { window.XopenerAndroid.createTxtFile(ea ? ea.value : '', typeof encFile !== 'undefined' ? !!encFile : false); } catch (e) {}
    };
  }

  if (getEl(IDS.syncPickBtn)) {
    getEl(IDS.syncPickBtn).onclick = function () {
      if (getEl(IDS.syncPick)) getEl(IDS.syncPick).style.display = 'none';
      try { window.XopenerAndroid.openTxtPicker(); } catch (e) {}
    };
  }

  if (getEl(IDS.exitBtn)) {
    getEl(IDS.exitBtn).onclick = function () {
      try {
        callFn(FNS.updateEditArea);
        const ea = getEl(IDS.editArea);
        window.XopenerAndroid.syncNow(ea ? ea.value : '', typeof encFile !== 'undefined' ? !!encFile : false);
      } catch (e) {}
      location.reload();
    };
  }

  if (getEl(IDS.swEnc)) {
    getEl(IDS.swEnc).addEventListener('change', function (e) {
      try { window.XopenerAndroid.onEncryptionChanged(!!e.target.checked); } catch (err) {}
    });
  }

  if (typeof window[FNS.startApp] === 'function') {
    const origStartApp = window[FNS.startApp];
    window[FNS.startApp] = function () {
      origStartApp.apply(this, arguments);
      try { window.XopenerAndroid.onXopenerReady(); } catch (e) {}
    };
  }

  if (typeof window.clearMemory === 'function') {
    const origClearMemory = window.clearMemory;
    window.clearMemory = async function (force) {
      const prevData = localStorage.getItem('linkMasterData');
      const prevCats = localStorage.getItem('linkMasterCatalogs');
      await origClearMemory.apply(this, arguments);
      // Only notify native if localStorage was actually wiped (user confirmed the prompt)
      if (localStorage.getItem('linkMasterData') === null && (prevData !== null || prevCats !== null || force)) {
        try {
          if (window.XopenerAndroid && typeof window.XopenerAndroid.clearMemory === 'function') {
            window.XopenerAndroid.clearMemory();
          }
        } catch (e) {}
      }
    };
  }

  const origOpen = window.open;
  window.open = function (url) {
    if (url && window.XopenerAndroid && typeof window.XopenerAndroid.openLinkInNewTab === 'function') {
      try {
        window.XopenerAndroid.openLinkInNewTab(String(url));
        return null;
      } catch (e) {}
    }
    return origOpen.apply(this, arguments);
  };
})();
// XOPENER_ANDROID_BRIDGE_END
</script>
""".trimIndent()
    }

    private fun resolveDisplayName(uri: Uri): String? {
        return runCatching {
            appContext.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                ?.use { cursor ->
                    if (cursor.moveToFirst()) cursor.getString(0) else null
                }
        }.getOrNull()
    }

    // ---------- BACKUP & RESTORE ----------
    fun exportHtmlBackupJson(): JSONObject {
        val m = _bridgeMapping.value
        val mappingJson = JSONObject().apply {
            put("editAreaId", m.editAreaId)
            put("fileInputId", m.fileInputId)
            put("syncBtnId", m.syncBtnId)
            put("downloadBtnId", m.downloadBtnId)
            put("exitBtnId", m.exitBtnId)
            put("swEncId", m.swEncId)
            put("syncPickId", m.syncPickId)
            put("syncPickBtnId", m.syncPickBtnId)
            put("nfNewBtnId", m.nfNewBtnId)
            put("nfTextId", m.nfTextId)
            put("nfNoteId", m.nfNoteId)
            put("persistFn", m.persistFn)
            put("startAppFn", m.startAppFn)
            put("processContentFn", m.processContentFn)
            put("updateEditAreaFn", m.updateEditAreaFn)
            put("setFileNameFn", m.setFileNameFn)
            put("markSyncedFn", m.markSyncedFn)
            put("refreshSyncDotFn", m.refreshSyncDotFn)
            put("secSyncUiFn", m.secSyncUiFn)
            put("updateHideBtnFn", m.updateHideBtnFn)
            put("showViewFn", m.showViewFn)
        }
        val isCustom = prefs.getBoolean(KEY_IS_CUSTOM, false) && customHtmlFile.exists()
        return JSONObject().apply {
            put("bridgeMapping", mappingJson)
            put("isCustom", isCustom)
            if (isCustom) {
                val htmlContent = runCatching { customHtmlFile.readText(StandardCharsets.UTF_8) }.getOrDefault("")
                if (htmlContent.isNotEmpty()) {
                    put("customHtmlContent", htmlContent)
                    put("customHtmlFileName", prefs.getString(KEY_FILE_NAME, "custom_xopener.html") ?: "custom_xopener.html")
                    put("updatedAt", prefs.getLong(KEY_UPDATED_AT, System.currentTimeMillis()))
                }
            }
        }
    }

    fun importHtmlBackupJson(root: JSONObject) {
        root.optJSONObject("bridgeMapping")?.let { o ->
            val d = HtmlBridgeMapping()
            val mapped = HtmlBridgeMapping(
                editAreaId = o.optString("editAreaId", d.editAreaId),
                fileInputId = o.optString("fileInputId", d.fileInputId),
                syncBtnId = o.optString("syncBtnId", d.syncBtnId),
                downloadBtnId = o.optString("downloadBtnId", d.downloadBtnId),
                exitBtnId = o.optString("exitBtnId", d.exitBtnId),
                swEncId = o.optString("swEncId", d.swEncId),
                syncPickId = o.optString("syncPickId", d.syncPickId),
                syncPickBtnId = o.optString("syncPickBtnId", d.syncPickBtnId),
                nfNewBtnId = o.optString("nfNewBtnId", d.nfNewBtnId),
                nfTextId = o.optString("nfTextId", d.nfTextId),
                nfNoteId = o.optString("nfNoteId", d.nfNoteId),
                persistFn = o.optString("persistFn", d.persistFn),
                startAppFn = o.optString("startAppFn", d.startAppFn),
                processContentFn = o.optString("processContentFn", d.processContentFn),
                updateEditAreaFn = o.optString("updateEditAreaFn", d.updateEditAreaFn),
                setFileNameFn = o.optString("setFileNameFn", d.setFileNameFn),
                markSyncedFn = o.optString("markSyncedFn", d.markSyncedFn),
                refreshSyncDotFn = o.optString("refreshSyncDotFn", d.refreshSyncDotFn),
                secSyncUiFn = o.optString("secSyncUiFn", d.secSyncUiFn),
                updateHideBtnFn = o.optString("updateHideBtnFn", d.updateHideBtnFn),
                showViewFn = o.optString("showViewFn", d.showViewFn)
            )
            saveBridgeMapping(mapped)
        }

        val isCustom = root.optBoolean("isCustom", false)
        val htmlContent = root.optString("customHtmlContent", "")
        if (isCustom && htmlContent.isNotBlank()) {
            val fileName = root.optString("customHtmlFileName", "custom_xopener.html")
                .ifBlank { "custom_xopener.html" }
            val updatedAt = root.optLong("updatedAt", System.currentTimeMillis())
            customHtmlFile.writeText(htmlContent, StandardCharsets.UTF_8)
            prefs.edit()
                .putBoolean(KEY_IS_CUSTOM, true)
                .putString(KEY_FILE_NAME, fileName)
                .putLong(KEY_UPDATED_AT, updatedAt)
                .apply()
            _htmlInfo.value = loadInfo(_bridgeMapping.value)
        } else if (root.has("isCustom") && !isCustom) {
            resetToDefault()
        }
    }

    companion object {
        private const val PREFS_NAME = "xopener_html_prefs"
        private const val CUSTOM_HTML_FILE = "custom_xopener.html"
        private const val KEY_IS_CUSTOM = "is_custom_html"
        private const val KEY_FILE_NAME = "custom_html_name"
        private const val KEY_UPDATED_AT = "custom_html_updated_at"
        private const val KEY_BRIDGE_MAPPING = "bridge_mapping_json"

        private val DOM_ID_INVALID_CHARS = Regex("[^A-Za-z0-9_-]")
        private val JS_ID_INVALID_CHARS = Regex("[^A-Za-z0-9_$]")

        private fun sanitizeDomId(raw: String, fallback: String): String {
            val cleaned = DOM_ID_INVALID_CHARS.replace(raw, "").take(64)
            return cleaned.ifBlank { fallback }
        }

        private fun sanitizeJsIdentifier(raw: String, fallback: String): String {
            val cleaned = JS_ID_INVALID_CHARS.replace(raw, "").take(64)
            return if (cleaned.isBlank() || cleaned.first().isDigit()) fallback else cleaned
        }

        fun buildClaudePrompt(m: HtmlBridgeMapping): String = """Bu HTML dosyası (xopener.html) özel bir Android tarayıcının varsayılan ana sayfası olarak çalışıyor ve tarayıcıyla çift yönlü .txt yer imi senkronizasyonu yapıyor. Güncelleme yaparken aşağıdaki kritik uyumluluk kurallarını KESİNLİKLE BOZMA:

1. Köprü nesnesi ve origin:
- Sayfa `https://appassets.androidplatform.net/assets/xopener.html` adresinde çalışır (crypto.subtle, localStorage, IndexedDB için HTTPS origin).
- Tarayıcı sayfaya `window.XopenerAndroid` köprüsünü enjekte eder (metotlar: `onXopenerReady()`, `onDataChanged(plainText, encFile)`, `syncNow(plainText, encFile)`, `openTxtPicker()`, `createTxtFile(plainText, encFile)`, `saveAsNewFile(plainText, encFile)`, `onEncryptionChanged(encFile)`, `openLinkInNewTab(url)`).
- Eğer dosya sonunda `XOPENER_ANDROID_BRIDGE` script bloğu varsa koru; yoksa tarayıcı otomatik ekler.

2. Korunması zorunlu DOM ID'leri (uygulamadaki Köprü Eşleştirme ayarına göre):
- `#${m.editAreaId}`, `#${m.fileInputId}`, `#${m.syncBtnId}`, `#${m.downloadBtnId}`, `#${m.exitBtnId}`, `#${m.syncPickId}`, `#${m.syncPickBtnId}`, `#${m.nfNewBtnId}`, `#${m.nfTextId}`, `#${m.nfNoteId}`, `#${m.swEncId}`.

3. Korunması zorunlu global JS fonksiyonları ve değişkenler:
- Fonksiyonlar: `${'$'}`, `${m.persistFn}()`, `${m.startAppFn}()`, `${m.processContentFn}(content, shouldSave)`, `${m.updateEditAreaFn}()`, `${m.setFileNameFn}(n)`, `${m.markSyncedFn}(onDisk)`, `${m.refreshSyncDotFn}()`, `${m.secSyncUiFn}()`, `${m.updateHideBtnFn}()`, `${m.showViewFn}(name)`, `showNoFileDialog()`, `window.open(url, '_blank')`.
- Değişkenler: `encFile`, `lockCfg`, `allLinksData`, `allCatalogs`.

4. Ortak .txt dosya formatı (değiştirme):
- Kilit başlığı: `@guvenlik <salt_b64>:<hash_b64>`
- Katalog satırı: `@katalog (<id>):(<name>)`
- Link satırları: `(<catalogId>):(<name>):<url>|site=<siteName>` veya `(<name>):<url>|site=<siteName>` veya `<url>|site=<siteName>`
- Şifreleme formatı (`LMENC2:`): `LMENC2:` + Base64(salt[16] || iv[12] || AES-256-GCM ciphertext+tag), PBKDF2-HMAC-SHA256, 20000 iterasyon, anahtar `LinkMasterPro/dosya-anahtari/v2`.

5. Yeni sekme açma:
- Link açarken `window.open(url, '_blank')` kullan; Android tarayıcı bunu reklam engelleyicili yeni sekme olarak yakalar."""

        val CLAUDE_COMPAT_PROMPT: String get() = buildClaudePrompt(HtmlBridgeMapping())
    }
}
