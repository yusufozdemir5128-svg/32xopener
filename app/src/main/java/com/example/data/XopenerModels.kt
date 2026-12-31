package com.example.data

import java.util.UUID

data class XopenerCatalog(
    val id: String,
    val name: String
)

data class XopenerLink(
    val name: String,
    val url: String,
    val catalogId: String? = null,
    val site: String? = null
)

data class XopenerDocument(
    val lockHeader: String? = null,
    val catalogs: List<XopenerCatalog> = emptyList(),
    val links: List<XopenerLink> = emptyList()
)

data class SyncInfo(
    val linkedUri: String? = null,
    val fileName: String = "",
    val isExternalLinked: Boolean = false,
    val isEncrypted: Boolean = false,
    val lastSyncedAt: Long = 0L,
    val linkCount: Int = 0,
    val catalogCount: Int = 0,
    val syncOk: Boolean = true
)

data class AdBlockSettings(
    val enabled: Boolean = true,
    val cosmeticEnabled: Boolean = true,
    val popupBlockEnabled: Boolean = true,
    val whitelistedHosts: Set<String> = emptySet(),
    val allowedResourceHosts: Set<String> = emptySet()
)

enum class SiteVpnMode(val storageValue: String) {
    AUTO("auto"),
    ON("on"),
    OFF("off");

    companion object {
        fun fromStorage(raw: String?): SiteVpnMode {
            return entries.firstOrNull { it.storageValue == raw } ?: AUTO
        }
    }
}

data class AdBlockStats(
    val pageBlockedCount: Int = 0,
    val totalBlockedCount: Long = 0L,
    val recentBlockedHosts: List<String> = emptyList()
)

data class HtmlBridgeMapping(
    val editAreaId: String = "editArea",
    val fileInputId: String = "fileInput",
    val syncBtnId: String = "syncBtn",
    val downloadBtnId: String = "downloadBtn",
    val exitBtnId: String = "exitBtn",
    val swEncId: String = "swEnc",
    val syncPickId: String = "syncPick",
    val syncPickBtnId: String = "syncPickBtn",
    val nfNewBtnId: String = "nfNewBtn",
    val nfTextId: String = "nfText",
    val nfNoteId: String = "nfNote",
    val persistFn: String = "persist",
    val startAppFn: String = "startApp",
    val processContentFn: String = "processContent",
    val updateEditAreaFn: String = "updateEditArea",
    val setFileNameFn: String = "setFileName",
    val markSyncedFn: String = "markSynced",
    val refreshSyncDotFn: String = "refreshSyncDot",
    val secSyncUiFn: String = "secSyncUI",
    val updateHideBtnFn: String = "updateHideBtn",
    val showViewFn: String = "showView"
) {
    val isDefault: Boolean get() = this == HtmlBridgeMapping()
}

data class CustomHtmlInfo(
    val isCustom: Boolean = false,
    val fileName: String = "xopener.html (Varsayılan)",
    val updatedAt: Long = 0L,
    val missingHooks: List<String> = emptyList(),
    val bridgeAutoInjected: Boolean = false,
    val hasCustomBridgeMapping: Boolean = false
)

data class BrowserTab(
    val id: String = UUID.randomUUID().toString(),
    val url: String = XOPENER_HOME_URL,
    val title: String = "Xopener",
    val isHome: Boolean = true,
    val isNewTab: Boolean = false,
    val isLoading: Boolean = false,
    val progress: Int = 0,
    val canGoBack: Boolean = false,
    val canGoForward: Boolean = false,
    val isDesktopMode: Boolean = false,
    val pageBlockedCount: Int = 0,
    val parentTabId: String? = null,
    val openedByWebPage: Boolean = false,
    val isAudioPlaying: Boolean = false,
    val isSleeping: Boolean = false
)

data class HistoryEntry(
    val id: String = UUID.randomUUID().toString(),
    val title: String,
    val url: String,
    val visitedAt: Long = System.currentTimeMillis()
)

data class AdBlockProvider(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val url: String,
    val enabled: Boolean = true,
    val domainCount: Int = 0,
    val lastUpdatedAt: Long = 0L,
    val isBuiltIn: Boolean = false
)

data class BrowserPreferences(
    val darkMode: Boolean = true,
    val alwaysHttps: Boolean = true,
    val bypassCopyRestrictions: Boolean = true
)

data class WebContextMenuState(
    val linkUrl: String? = null,
    val linkText: String? = null,
    val imageUrl: String? = null,
    val videoUrl: String? = null
)

data class PresetFilterList(
    val name: String,
    val url: String,
    val description: String
)

data class SavedSession(
    val tabs: List<BrowserTab>,
    val activeTabId: String,
    val tabHistoryStack: List<String> = emptyList()
)

const val XOPENER_ASSET_HOST = "appassets.androidplatform.net"
const val XOPENER_ORIGIN = "https://$XOPENER_ASSET_HOST"
const val XOPENER_HOME_URL = "$XOPENER_ORIGIN/assets/xopener.html"
