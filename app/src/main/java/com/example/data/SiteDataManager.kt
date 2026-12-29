package com.example.data

import android.net.Uri
import android.webkit.CookieManager
import android.webkit.WebStorage
import java.util.Locale

data class SiteDataEntry(
    val host: String,
    val origin: String? = null,
    val usageBytes: Long = 0L,
    val cookieCount: Int = 0,
    val cookieNames: List<String> = emptyList()
)

object SiteDataManager {
    private val KNOWN_EXPIRED_SUFFIX = "; Max-Age=0; Expires=Thu, 01 Jan 1970 00:00:00 GMT; path=/"

    fun extractHost(rawUrl: String?): String? {
        if (rawUrl.isNullOrBlank()) return null
        return runCatching {
            Uri.parse(rawUrl).host?.lowercase(Locale.ROOT)?.removePrefix("www.")
        }.getOrNull()?.takeIf { it.isNotBlank() && it != XOPENER_ASSET_HOST }
    }

    fun formatBytes(bytes: Long): String {
        if (bytes <= 0L) return "0 KB"
        val kb = bytes / 1024.0
        if (kb < 1024.0) {
            return String.format(Locale.ROOT, "%.1f KB", kb.coerceAtLeast(0.1))
        }
        val mb = kb / 1024.0
        return String.format(Locale.ROOT, "%.2f MB", mb)
    }

    private fun parseCookieNames(url: String): List<String> {
        val raw = runCatching { CookieManager.getInstance().getCookie(url) }.getOrNull().orEmpty()
        if (raw.isBlank()) return emptyList()
        return raw.split(';')
            .mapNotNull { pair ->
                val name = pair.substringBefore('=').trim()
                name.takeIf { it.isNotEmpty() }
            }
            .distinct()
            .sorted()
    }

    /**
     * Loads real per-origin storage data from WebStorage and cookie keys from CookieManager.
     * Excludes the internal Xopener home origin so user data isn't accidentally wiped here.
     */
    fun loadSiteData(
        activeUrl: String?,
        knownHosts: Collection<String>,
        onResult: (currentSite: SiteDataEntry?, allSites: List<SiteDataEntry>) -> Unit
    ) {
        val activeHost = extractHost(activeUrl)
        runCatching {
            WebStorage.getInstance().getOrigins { rawOrigins ->
                val byHost = LinkedHashMap<String, SiteDataEntry>()
                if (rawOrigins != null) {
                    rawOrigins.forEach { (originObj, valueObj) ->
                        val originStr = originObj?.toString().orEmpty()
                        val host = extractHost(originStr) ?: return@forEach
                        val usage = (valueObj as? WebStorage.Origin)?.usage ?: 0L
                        val existing = byHost[host]
                        val cookies = parseCookieNames(originStr)
                        val mergedCookies = ((existing?.cookieNames ?: emptyList()) + cookies).distinct().sorted()
                        byHost[host] = SiteDataEntry(
                            host = host,
                            origin = existing?.origin ?: originStr,
                            usageBytes = (existing?.usageBytes ?: 0L) + usage,
                            cookieCount = mergedCookies.size,
                            cookieNames = mergedCookies
                        )
                    }
                }

                // Also inspect recently visited / open-tab hosts that may hold cookies without WebStorage
                val candidateHosts = (knownHosts + listOfNotNull(activeHost))
                    .mapNotNull { it.lowercase(Locale.ROOT).removePrefix("www.").takeIf(String::isNotBlank) }
                    .filterNot { it == XOPENER_ASSET_HOST }
                    .distinct()

                candidateHosts.forEach { host ->
                    if (!byHost.containsKey(host)) {
                        val cookies = parseCookieNames("https://$host")
                        if (cookies.isNotEmpty() || host == activeHost) {
                            byHost[host] = SiteDataEntry(
                                host = host,
                                origin = "https://$host",
                                usageBytes = 0L,
                                cookieCount = cookies.size,
                                cookieNames = cookies
                            )
                        }
                    } else if (host == activeHost) {
                        val existing = byHost[host]!!
                        val extraCookies = activeUrl?.let { parseCookieNames(it) }.orEmpty()
                        val merged = (existing.cookieNames + extraCookies).distinct().sorted()
                        byHost[host] = existing.copy(cookieCount = merged.size, cookieNames = merged)
                    }
                }

                val currentEntry = activeHost?.let { byHost[it] }
                val sortedAll = byHost.values
                    .filter { it.usageBytes > 0L || it.cookieCount > 0 }
                    .sortedWith(
                        compareByDescending<SiteDataEntry> { it.usageBytes }
                            .thenByDescending { it.cookieCount }
                            .thenBy { it.host }
                    )
                onResult(currentEntry, sortedAll)
            }
        }.onFailure {
            val currentEntry = activeHost?.let { host ->
                val cookies = activeUrl?.let { parseCookieNames(it) }.orEmpty()
                SiteDataEntry(host = host, origin = "https://$host", cookieCount = cookies.size, cookieNames = cookies)
            }
            onResult(currentEntry, emptyList())
        }
    }

    /**
     * Deletes WebStorage (localStorage, IndexedDB, WebSQL) and expires cookies for a single host.
     */
    fun clearSiteData(host: String, origin: String? = null, onDone: () -> Unit = {}) {
        val cleanHost = host.lowercase(Locale.ROOT).removePrefix("www.").trim()
        if (cleanHost.isEmpty() || cleanHost == XOPENER_ASSET_HOST) {
            onDone()
            return
        }

        val storage = runCatching { WebStorage.getInstance() }.getOrNull()
        val originsToDelete = linkedSetOf(
            "https://$cleanHost",
            "https://$cleanHost/",
            "http://$cleanHost",
            "http://$cleanHost/",
            "https://www.$cleanHost",
            "https://www.$cleanHost/",
            "http://www.$cleanHost",
            "http://www.$cleanHost/"
        )
        if (!origin.isNullOrBlank()) {
            originsToDelete.add(origin)
        }
        originsToDelete.forEach { o ->
            runCatching { storage?.deleteOrigin(o) }
        }

        runCatching {
            val cm = CookieManager.getInstance()
            val urls = listOf("https://$cleanHost", "http://$cleanHost", "https://www.$cleanHost", "http://www.$cleanHost")
            val names = linkedSetOf<String>()
            urls.forEach { u -> names.addAll(parseCookieNames(u)) }
            names.forEach { name ->
                urls.forEach { u ->
                    cm.setCookie(u, "$name=$KNOWN_EXPIRED_SUFFIX")
                    cm.setCookie(u, "$name=; domain=$cleanHost$KNOWN_EXPIRED_SUFFIX")
                    cm.setCookie(u, "$name=; domain=.$cleanHost$KNOWN_EXPIRED_SUFFIX")
                    cm.setCookie(u, "$name=; domain=www.$cleanHost$KNOWN_EXPIRED_SUFFIX")
                }
            }
            cm.flush()
        }
        onDone()
    }

    fun clearAllSiteData(onDone: () -> Unit = {}) {
        runCatching { WebStorage.getInstance().deleteAllData() }
        runCatching {
            val cm = CookieManager.getInstance()
            cm.removeAllCookies {
                runCatching { cm.flush() }
                onDone()
            }
        }.onFailure {
            onDone()
        }
    }
}
