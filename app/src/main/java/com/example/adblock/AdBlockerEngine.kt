package com.example.adblock

import android.net.Uri
import android.webkit.WebResourceResponse
import com.example.data.AdBlockSettings
import com.example.data.XOPENER_ASSET_HOST
import java.io.ByteArrayInputStream
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

/**
 * Fast O(labels) host-based ad, tracker, telemetry, and pop-under blocker.
 * Designed to intercept WebView resource requests with negligible latency.
 */
class AdBlockerEngine(initialTotalBlocked: Long = 0L) {
    private val totalBlocked = AtomicLong(initialTotalBlocked)
    private val tabPageCounts = ConcurrentHashMap<String, AtomicInteger>()
    private val recentBlockedLock = Any()
    private val recentBlocked = ArrayDeque<String>(MAX_RECENT_HOSTS)

    @Volatile
    var settings: AdBlockSettings = AdBlockSettings()

    private class CompiledFilterRules(
        val hostBlocked: HashSet<String> = HashSet(),
        val thirdPartyBlocked: HashSet<String> = HashSet(),
        val exceptionDomains: HashSet<String> = HashSet(),
        val pathBlocked: HashMap<String, MutableList<String>> = HashMap(),
        val thirdPartyPathBlocked: HashMap<String, MutableList<String>> = HashMap()
    )

    @Volatile
    private var compiledRules: CompiledFilterRules = CompiledFilterRules()

    var customBlockedDomains: Set<String> = emptySet()
        set(value) {
            field = value
            compiledRules = compileCustomRules(value)
        }

    private fun compileCustomRules(entries: Set<String>): CompiledFilterRules {
        val rules = CompiledFilterRules()
        for (raw in entries) {
            val entry = raw.trim().lowercase(Locale.ROOT)
            if (entry.isEmpty()) continue
            when {
                entry.startsWith("@@:") -> {
                    val d = entry.removePrefix("@@:").removePrefix("www.").trimEnd('.')
                    if (d.contains('.')) rules.exceptionDomains.add(d)
                }
                entry.startsWith("3p:") -> {
                    val d = entry.removePrefix("3p:").removePrefix("www.").trimEnd('.')
                    if (d.contains('.') && !PROTECTED_ROOT_DOMAINS.contains(d)) {
                        rules.thirdPartyBlocked.add(d)
                    }
                }
                entry.startsWith("p3:") -> {
                    val hp = entry.removePrefix("p3:")
                    val slash = hp.indexOf('/')
                    if (slash > 2) {
                        val h = hp.substring(0, slash).removePrefix("www.").trimEnd('.')
                        val p = hp.substring(slash)
                        if (h.contains('.') && p.length >= 4) {
                            rules.thirdPartyPathBlocked.getOrPut(h) { ArrayList(2) }.add(p)
                        }
                    }
                }
                entry.startsWith("p:") -> {
                    val hp = entry.removePrefix("p:")
                    val slash = hp.indexOf('/')
                    if (slash > 2) {
                        val h = hp.substring(0, slash).removePrefix("www.").trimEnd('.')
                        val p = hp.substring(slash)
                        if (h.contains('.') && p.length >= 4) {
                            rules.pathBlocked.getOrPut(h) { ArrayList(2) }.add(p)
                        }
                    }
                }
                else -> {
                    val d = entry.removePrefix("www.").trimEnd('.')
                    if (d.contains('.') && !PROTECTED_ROOT_DOMAINS.contains(d)) {
                        rules.hostBlocked.add(d)
                    }
                }
            }
        }
        return rules
    }

    fun getTotalBlocked(): Long = totalBlocked.get()

    fun setTotalBlocked(value: Long) {
        totalBlocked.set(value.coerceAtLeast(0L))
    }

    fun getPageBlocked(tabId: String): Int = tabPageCounts[tabId]?.get() ?: 0

    fun getRecentBlockedHosts(): List<String> = synchronized(recentBlockedLock) {
        recentBlocked.toList()
    }

    fun resetPageCount(tabId: String) {
        tabPageCounts[tabId]?.set(0) ?: run { tabPageCounts[tabId] = AtomicInteger(0) }
    }

    fun removeTab(tabId: String) {
        tabPageCounts.remove(tabId)
    }

    fun resetAllStats() {
        totalBlocked.set(0L)
        tabPageCounts.values.forEach { it.set(0) }
        synchronized(recentBlockedLock) { recentBlocked.clear() }
    }

    fun shouldBlockRequest(
        tabId: String,
        requestUri: Uri,
        pageHost: String?,
        isMainFrame: Boolean
    ): Boolean {
        if (isMainFrame) return false
        val current = settings
        if (!current.enabled) return false

        val host = requestUri.host?.lowercase(Locale.ROOT) ?: return false
        if (host == XOPENER_ASSET_HOST) return false

        // Check per-site whitelist
        val normalizedPageHost = pageHost?.lowercase(Locale.ROOT)?.removePrefix("www.")
        if (normalizedPageHost != null && current.whitelistedHosts.contains(normalizedPageHost)) {
            return false
        }

        // Check user-allowed individual resource hosts
        if (isHostAllowedNormalized(host, current.allowedResourceHosts)) {
            return false
        }

        // Check exact host and all parent domains (host is already lowercased)
        val normalizedHost = host.trimEnd('.').removePrefix("www.")
        val isThirdParty = normalizedPageHost != null &&
            normalizedHost != normalizedPageHost &&
            !normalizedHost.endsWith(".$normalizedPageHost")
        val isSameOrParentOfPage = normalizedPageHost != null &&
            (normalizedHost == normalizedPageHost || normalizedPageHost.endsWith(".$normalizedHost"))
        val pathLower = (requestUri.encodedPath ?: "").lowercase(Locale.ROOT)
        val rules = compiledRules

        // 1. Built-in verified ad/tracker networks
        if (matchesDomainSet(host, BLOCKED_DOMAINS) && !isSameOrParentOfPage) {
            recordBlock(tabId, host)
            return true
        }

        // 2. Respect filter-list exception rules (@@||domain^)
        if (!isHostAllowedNormalized(host, rules.exceptionDomains)) {
            // 3. Custom host rules (never self-block the current site or its parent root)
            if (!isSameOrParentOfPage && matchesDomainSet(host, rules.hostBlocked)) {
                recordBlock(tabId, host)
                return true
            }
            // 4. Third-party-only filter rules (||domain^$third-party)
            if (isThirdParty && matchesDomainSet(host, rules.thirdPartyBlocked)) {
                recordBlock(tabId, host)
                return true
            }
            // 5. Path-specific rules (||host/path^) — blocks ONLY matching path, never the whole site
            if (pathLower.isNotEmpty() && matchesPathMap(normalizedHost, pathLower, rules.pathBlocked)) {
                recordBlock(tabId, host)
                return true
            }
            if (isThirdParty && pathLower.isNotEmpty() && matchesPathMap(normalizedHost, pathLower, rules.thirdPartyPathBlocked)) {
                recordBlock(tabId, host)
                return true
            }
        }

        // 6. Fast third-party ad/tracker path heuristic
        if (isThirdParty && isBlockedPath(pathLower)) {
            recordBlock(tabId, host)
            return true
        }
        return false
    }

    fun shouldBlockPopup(
        targetUrl: String,
        pageHost: String?,
        isFromJsWindowOpen: Boolean = false
    ): Boolean {
        val current = settings
        if (!current.enabled || !current.popupBlockEnabled) return false
        val trimmed = targetUrl.trim()
        if (trimmed.isEmpty() || trimmed.equals("about:blank", ignoreCase = true)) {
            return true
        }
        val uri = runCatching { Uri.parse(trimmed) }.getOrNull() ?: return true
        val host = uri.host?.lowercase(Locale.ROOT)?.removePrefix("www.") ?: return true
        val normalizedPageHost = pageHost?.lowercase(Locale.ROOT)?.removePrefix("www.")
        if (normalizedPageHost != null && current.whitelistedHosts.contains(normalizedPageHost)) {
            return false
        }
        if (isHostAllowedNormalized(host, current.allowedResourceHosts)) {
            return false
        }
        if (isDomainBlocked(host)) return true
        // Allow trusted OAuth/sign-in popups (Google, Apple, Microsoft, GitHub, etc.)
        if (isOAuthHost(host) || looksLikeDownloadUrl(trimmed)) return false
        // Aggressive pop-up guard: block JS-triggered cross-origin pop-ups/pop-unders
        if (isFromJsWindowOpen && normalizedPageHost != null) {
            val isSameSite = host == normalizedPageHost || host.endsWith(".$normalizedPageHost")
            if (!isSameSite) return true
        }
        return false
    }

    fun isOAuthHost(rawHost: String): Boolean {
        val h = rawHost.lowercase(Locale.ROOT).removePrefix("www.")
        return OAUTH_ALLOWED_HOSTS.any { h == it || h.endsWith(".$it") }
    }

    fun looksLikeDownloadUrl(rawUrl: String): Boolean {
        val lower = rawUrl.lowercase(Locale.ROOT)
        return DOWNLOAD_PATH_HINT_REGEX.containsMatchIn(lower)
    }

    fun createEmptyBlockedResponse(requestUri: Uri? = null): WebResourceResponse {
        val path = requestUri?.path?.lowercase(Locale.ROOT).orEmpty()
        val mime = when {
            path.endsWith(".js") || path.endsWith(".mjs") -> "text/javascript"
            path.endsWith(".css") -> "text/css"
            path.endsWith(".json") -> "application/json"
            else -> "text/plain"
        }
        return WebResourceResponse(
            mime,
            "UTF-8",
            200,
            "OK",
            mapOf("Cache-Control" to "no-store"),
            ByteArrayInputStream(ByteArray(0))
        )
    }

    fun isDomainBlocked(rawHost: String): Boolean {
        return isDomainBlockedNormalized(rawHost.lowercase(Locale.ROOT))
    }

    private fun isHostAllowedNormalized(lowerHost: String, allowedHosts: Set<String>): Boolean {
        if (allowedHosts.isEmpty()) return false
        var host = lowerHost.trimEnd('.').removePrefix("www.")
        while (host.isNotEmpty()) {
            if (allowedHosts.contains(host)) return true
            val dot = host.indexOf('.')
            if (dot < 0 || dot == host.lastIndex) break
            host = host.substring(dot + 1)
        }
        return false
    }

    private fun matchesDomainSet(lowerHost: String, set: Set<String>): Boolean {
        if (set.isEmpty()) return false
        var host = lowerHost.trimEnd('.')
        while (host.isNotEmpty()) {
            if (set.contains(host)) return true
            val dot = host.indexOf('.')
            if (dot < 0 || dot == host.lastIndex) break
            host = host.substring(dot + 1)
        }
        return false
    }

    private fun matchesPathMap(
        lowerHost: String,
        lowerPath: String,
        map: Map<String, List<String>>
    ): Boolean {
        if (map.isEmpty()) return false
        var host = lowerHost.trimEnd('.')
        while (host.isNotEmpty()) {
            val prefixes = map[host]
            if (prefixes != null) {
                for (i in prefixes.indices) {
                    if (lowerPath.startsWith(prefixes[i])) return true
                }
            }
            val dot = host.indexOf('.')
            if (dot < 0 || dot == host.lastIndex) break
            host = host.substring(dot + 1)
        }
        return false
    }

    private fun isDomainBlockedNormalized(lowerHost: String): Boolean {
        if (matchesDomainSet(lowerHost, BLOCKED_DOMAINS)) return true
        val rules = compiledRules
        if (isHostAllowedNormalized(lowerHost, rules.exceptionDomains)) return false
        return matchesDomainSet(lowerHost, rules.hostBlocked)
    }

    fun getBuiltInDomainCount(): Int = BLOCKED_DOMAINS.size

    private fun isBlockedPath(lowerPath: String): Boolean {
        if (lowerPath.isEmpty()) return false
        return BLOCKED_PATH_TOKENS.any { lowerPath.contains(it) }
    }

    private fun recordBlock(tabId: String, host: String) {
        totalBlocked.incrementAndGet()
        tabPageCounts.getOrPut(tabId) { AtomicInteger(0) }.incrementAndGet()
        synchronized(recentBlockedLock) {
            recentBlocked.remove(host)
            recentBlocked.addFirst(host)
            while (recentBlocked.size > MAX_RECENT_HOSTS) {
                recentBlocked.removeLast()
            }
        }
    }

    companion object {
        private const val MAX_RECENT_HOSTS = 25

        // Lightweight cosmetic hiding script to collapse empty ad containers
        val COSMETIC_FILTER_JS: String = """
            (function(){
              if(window.__xopCosmeticDone) return;
              window.__xopCosmeticDone = true;
              var style = document.createElement('style');
              style.id = '__xop_adblock_css';
              style.textContent = [
                'ins.adsbygoogle',
                '.adsbygoogle',
                '[id^="google_ads_"]',
                '[id^="div-gpt-ad"]',
                '.ad-banner',
                '.ad_banner',
                '.ad-container',
                '.ad_container',
                '.adsbox',
                '.advert-container',
                '[class^="ad-banner"]',
                '[class*=" ad-banner"]',
                '[class^="ad-container"]',
                '[class*=" ad-container"]',
                '[class^="ad_banner"]',
                '[class*=" ad_banner"]',
                '[class^="ad_container"]',
                '[class*=" ad_container"]',
                '[data-ad-slot]',
                '[data-google-query-id]',
                '.taboola',
                '#taboola-below-article-thumbnails',
                '.outbrain',
                '.OUTBRAIN',
                'iframe[src*="doubleclick.net"]',
                'iframe[src*="googlesyndication.com"]',
                'iframe[src*="adnxs.com"]'
              ].join(',') + '{display:none!important;visibility:hidden!important;height:0!important;min-height:0!important;max-height:0!important;overflow:hidden!important;}';
              (document.head || document.documentElement).appendChild(style);
            })();
        """.trimIndent()

        // Aggressive JS pop-up & clickjacked pop-under guard for untrusted web pages
        // Preserves OAuth sign-in popups (Google, Apple, Microsoft, GitHub, etc.) and direct download links.
        val POPUP_GUARD_JS: String = """
            (function(){
              if(window.__xopPopupGuardDone) return;
              window.__xopPopupGuardDone = true;
              const oauthHosts = [
                'accounts.google.com','oauth2.googleapis.com','apis.google.com','accounts.youtube.com',
                'appleid.apple.com','login.microsoftonline.com','login.live.com','login.yahoo.com',
                'github.com','discord.com','auth0.com','okta.com','facebook.com','m.facebook.com',
                'api.twitter.com','x.com','twitter.com','steamcommunity.com','twitch.tv','id.twitch.tv',
                'accounts.spotify.com','oauth.telegram.org','login.salesforce.com'
              ];
              const adHosts = [
                'doubleclick.net','googlesyndication.com','googleadservices.com','popads.net','popcash.net',
                'propellerads.com','exoclick.com','exosrv.com','juicyads.com','trafficjunky.net',
                'adsterra.com','clickadu.com','hilltopads.net','monetag.com','admaven.com','realsrv.com',
                'tsyndicate.com','exdynsrv.com','onclkds.com','onclickads.net','linkvertise.com','ouo.io'
              ];
              const dlRe = /(\.(zip|rar|7z|pdf|apk|xapk|apks|ipa|mp4|m4v|mkv|webm|mov|mp3|m4a|aac|ogg|wav|flac|png|jpe?g|webp|gif|svg|doc|docx|xls|xlsx|ppt|pptx|csv|txt|json|xml|exe|msi|dmg|iso|tar|gz|bz2|xz|epub|mobi)(\?|$|#)|[/?&](download|dl=1|dl=|attachment|export|getfile|file=|force_download|download_file|rscd=|response-content-disposition|x-amz-signature|x-goog-signature|sig=)|\/(dl|d|download|downloads|get|file|files|export|media|cdn|attachments?)\/)/i;
              function matchHost(h, list){
                for(var i=0;i<list.length;i++){
                  var d = list[i];
                  if(h === d || h.endsWith('.' + d)) return true;
                }
                return false;
              }
              var lastTrustedClickAt = 0;
              ['click','pointerup','touchend'].forEach(function(evt){
                window.addEventListener(evt, function(e){
                  if (e && e.isTrusted) lastTrustedClickAt = Date.now();
                }, true);
              });
              const origOpen = window.open;
              window.open = function(url, name, specs){
                try {
                  if (!url || String(url).trim() === '' || String(url).toLowerCase() === 'about:blank') {
                    return origOpen ? origOpen.apply(window, arguments) : null;
                  }
                  const raw = String(url);
                  if (raw.startsWith('blob:') || raw.startsWith('data:')) {
                    return origOpen ? origOpen.apply(window, arguments) : null;
                  }
                  const target = new URL(raw, location.href);
                  const curHost = (location.hostname || '').replace(/^www\./, '').toLowerCase();
                  const tgtHost = (target.hostname || '').replace(/^www\./, '').toLowerCase();
                  if (matchHost(tgtHost, adHosts)) {
                    return null;
                  }
                  const sameSite = tgtHost === curHost || tgtHost.endsWith('.' + curHost);
                  const recentClick = (Date.now() - lastTrustedClickAt) < 2500;
                  const allowed = sameSite || matchHost(tgtHost, oauthHosts) || dlRe.test(raw) || recentClick;
                  if (!allowed) {
                    return null;
                  }
                } catch(e) {
                  return null;
                }
                return origOpen ? origOpen.apply(window, arguments) : null;
              };
            })();
        """.trimIndent()

        // Dedicated auto-new-tab / unsolicited popup guard (independent of ad blocker, never injected on Xopener home)
        val AUTO_NEW_TAB_GUARD_JS: String = """
            (function(){
              if(window.__xopAutoTabGuardDone) return;
              window.__xopAutoTabGuardDone = true;
              var lastTrustedAt = 0;
              var openedForGestureAt = 0;
              var gestureEvents = ['click','pointerup','touchend','keydown'];
              gestureEvents.forEach(function(evt){
                window.addEventListener(evt, function(e){
                  if (e && e.isTrusted) lastTrustedAt = Date.now();
                }, true);
              });
              var oauthHosts = [
                'accounts.google.com','oauth2.googleapis.com','apis.google.com','accounts.youtube.com',
                'appleid.apple.com','login.microsoftonline.com','login.live.com','login.yahoo.com',
                'github.com','discord.com','auth0.com','okta.com','facebook.com','m.facebook.com',
                'api.twitter.com','x.com','twitter.com','steamcommunity.com','twitch.tv','id.twitch.tv'
              ];
              var dlRe = /(\.(zip|rar|7z|pdf|apk|xapk|apks|ipa|mp4|m4v|mkv|webm|mov|mp3|m4a|aac|ogg|wav|flac|png|jpe?g|webp|gif|svg|doc|docx|xls|xlsx|ppt|pptx|csv|txt|json|xml|exe|msi|dmg|iso|tar|gz|bz2|xz|epub|mobi)(\?|$|#)|[/?&](download|dl=1|dl=|attachment|export|getfile|file=|force_download|download_file|rscd=|response-content-disposition|x-amz-signature|x-goog-signature)=?|\/(dl|d|download|downloads|get|file|files|export|attachments?)\/)/i;
              function isOAuth(host){
                for(var i=0;i<oauthHosts.length;i++){
                  var d = oauthHosts[i];
                  if(host === d || host.endsWith('.' + d)) return true;
                }
                return false;
              }
              function isAllowedOpen(url, hasDownloadAttr){
                var now = Date.now();
                var raw = String(url || '').trim();
                if (hasDownloadAttr) return true;
                if (raw.startsWith('blob:') || raw.startsWith('data:')) return true;
                if (now - lastTrustedAt > 2500) return false;
                if (!raw || raw.toLowerCase() === 'about:blank') return false;
                try {
                  var target = new URL(raw, location.href);
                  var curHost = (location.hostname || '').replace(/^www\./, '').toLowerCase();
                  var tgtHost = (target.hostname || '').replace(/^www\./, '').toLowerCase();
                  if (isOAuth(tgtHost) || dlRe.test(raw)) return true;
                  if (openedForGestureAt === lastTrustedAt) return false;
                  if (tgtHost === curHost || tgtHost.endsWith('.' + curHost)) {
                    openedForGestureAt = lastTrustedAt;
                    return true;
                  }
                  return false;
                } catch(e){
                  return false;
                }
              }
              var origOpen = window.open;
              window.open = function(url, name, specs){
                if (!isAllowedOpen(url, false)) return null;
                return origOpen ? origOpen.apply(window, arguments) : null;
              };
              try {
                var origClick = HTMLAnchorElement.prototype.click;
                if (origClick && !origClick.__xopAutoGuardWrapped) {
                  var wrappedAutoClick = function(){
                    var hasDl = !!(this.hasAttribute && this.hasAttribute('download'));
                    var tgt = (this.getAttribute && this.getAttribute('target')) || '';
                    if (!hasDl && tgt && tgt.toLowerCase() === '_blank') {
                      if (!isAllowedOpen(this.href || '', false)) return;
                    }
                    return origClick.apply(this, arguments);
                  };
                  wrappedAutoClick.__xopAutoGuardWrapped = true;
                  HTMLAnchorElement.prototype.click = wrappedAutoClick;
                }
              } catch(e){}
            })();
        """.trimIndent()

        // Override site-level text selection, copy, cut, and context-menu blockers
        val BYPASS_COPY_RESTRICTIONS_JS: String = """
            (function(){
              if(window.__xopUnlockCopyDone) return;
              window.__xopUnlockCopyDone = true;
              try {
                const style = document.createElement('style');
                style.id = '__xop_unlock_select_css';
                style.textContent = '*, *::before, *::after { -webkit-user-select: text !important; user-select: text !important; -webkit-touch-callout: default !important; }';
                (document.head || document.documentElement).appendChild(style);
              } catch(e) {}
              const clearHandlers = (obj) => {
                if(!obj) return;
                try {
                  obj.oncopy = null;
                  obj.oncut = null;
                  obj.onselectstart = null;
                  obj.oncontextmenu = null;
                  obj.ondragstart = null;
                } catch(e) {}
              };
              clearHandlers(document);
              clearHandlers(document.documentElement);
              clearHandlers(document.body);
              ['copy', 'cut', 'selectstart', 'contextmenu', 'dragstart'].forEach(function(evtName){
                window.addEventListener(evtName, function(e){
                  e.stopPropagation();
                }, true);
              });
            })();
        """.trimIndent()

        // Lightweight per-frame media observer + background-playback Page Visibility guard.
        // Safe for injection via DOCUMENT_START_SCRIPT into main frames AND cross-origin iframes.
        val AUDIO_MONITOR_JS: String = """
            (function(){
              if(window.__xopAudioMonitorDone){
                if(typeof window.__xopCheckAudio === 'function') window.__xopCheckAudio();
                return;
              }
              if(!window.XopenerAudio) return;
              window.__xopAudioMonitorDone = true;
              var frameId = Math.random().toString(36).slice(2) + '_' + Date.now();
              var lastState = null;
              var lastPlayingAt = 0;
              var trackedMedia = new Set();
              var trackedShadows = new Set();
              var trackedAudioCtx = new Set();

              function isElPlaying(el){
                return el && !el.paused && !el.ended && !el.muted && el.volume > 0 && el.readyState >= 1;
              }

              function scanRoot(root, depth){
                if (!root || depth > 3) return false;
                try {
                  var nodes = root.querySelectorAll('audio,video');
                  for (var i = 0; i < nodes.length; i++) {
                    var el = nodes[i];
                    if (isElPlaying(el)) {
                      trackedMedia.add(el);
                      return true;
                    }
                  }
                  if (depth < 2) {
                    var frames = root.querySelectorAll('iframe');
                    for (var j = 0; j < frames.length; j++) {
                      try {
                        var fdoc = frames[j].contentDocument;
                        if (fdoc && scanRoot(fdoc, depth + 1)) return true;
                      } catch(e){}
                    }
                  }
                } catch(e){}
                return false;
              }

              function hasActiveMedia(){
                try {
                  var found = false;
                  trackedMedia.forEach(function(el){
                    if (isElPlaying(el)) {
                      found = true;
                    } else if (el.ended || el.paused) {
                      trackedMedia.delete(el);
                    }
                  });
                  if (found) return true;
                  if (scanRoot(document, 0)) return true;
                  trackedShadows.forEach(function(sr){
                    if (!found && scanRoot(sr, 1)) found = true;
                  });
                  if (found) return true;
                  trackedAudioCtx.forEach(function(ctx){
                    try {
                      if (ctx && ctx.state === 'running') found = true;
                    } catch(e){}
                  });
                  return found;
                } catch(e){}
                return false;
              }

              function shouldKeepVisible(){
                return hasActiveMedia() || (Date.now() - lastPlayingAt < 4000);
              }

              try {
                var origPlay = HTMLMediaElement.prototype.play;
                if (origPlay) {
                  HTMLMediaElement.prototype.play = function(){
                    try { trackedMedia.add(this); } catch(e){}
                    var res = origPlay.apply(this, arguments);
                    if (res && typeof res.then === 'function') {
                      res.then(function(){ checkAudio(); }).catch(function(){});
                    } else {
                      setTimeout(checkAudio, 80);
                    }
                    return res;
                  };
                }
              } catch(e){}

              try {
                var origAttachShadow = Element.prototype.attachShadow;
                if (origAttachShadow) {
                  Element.prototype.attachShadow = function(){
                    var sr = origAttachShadow.apply(this, arguments);
                    try { if (sr) trackedShadows.add(sr); } catch(e){}
                    return sr;
                  };
                }
              } catch(e){}

              try {
                var OrigAC = window.AudioContext || window.webkitAudioContext;
                if (OrigAC && !OrigAC.__xopWrapped) {
                  var WrappedAC = function(options){
                    var inst = arguments.length ? new OrigAC(options) : new OrigAC();
                    try { trackedAudioCtx.add(inst); } catch(e){}
                    return inst;
                  };
                  WrappedAC.prototype = OrigAC.prototype;
                  WrappedAC.__xopWrapped = true;
                  if (window.AudioContext) window.AudioContext = WrappedAC;
                  if (window.webkitAudioContext) window.webkitAudioContext = WrappedAC;
                }
              } catch(e){}

              try {
                var origHiddenDesc = Object.getOwnPropertyDescriptor(Document.prototype, 'hidden') ||
                  Object.getOwnPropertyDescriptor(document, 'hidden');
                var origStateDesc = Object.getOwnPropertyDescriptor(Document.prototype, 'visibilityState') ||
                  Object.getOwnPropertyDescriptor(document, 'visibilityState');
                if (origHiddenDesc && origHiddenDesc.configurable !== false) {
                  Object.defineProperty(document, 'hidden', {
                    configurable: true,
                    get: function(){
                      if (shouldKeepVisible()) return false;
                      return origHiddenDesc.get ? origHiddenDesc.get.call(document) : false;
                    }
                  });
                }
                if (origStateDesc && origStateDesc.configurable !== false) {
                  Object.defineProperty(document, 'visibilityState', {
                    configurable: true,
                    get: function(){
                      if (shouldKeepVisible()) return 'visible';
                      return origStateDesc.get ? origStateDesc.get.call(document) : 'visible';
                    }
                  });
                }
                ['visibilitychange', 'webkitvisibilitychange'].forEach(function(evt){
                  document.addEventListener(evt, function(e){
                    if (shouldKeepVisible()) {
                      e.stopImmediatePropagation();
                    }
                  }, true);
                  window.addEventListener(evt, function(e){
                    if (shouldKeepVisible()) {
                      e.stopImmediatePropagation();
                    }
                  }, true);
                });
              } catch(e){}

              function checkAudio(){
                try {
                  var playing = hasActiveMedia();
                  if (playing) {
                    lastPlayingAt = Date.now();
                  }
                  if (playing !== lastState) {
                    lastState = playing;
                    if (typeof window.XopenerAudio.setFramePlaying === 'function') {
                      window.XopenerAudio.setFramePlaying(frameId, playing);
                    } else {
                      window.XopenerAudio.setPlaying(playing);
                    }
                  }
                } catch(e){}
              }

              window.__xopCheckAudio = checkAudio;
              ['play','playing','pause','ended','emptied','volumechange','loadeddata','canplay','abort'].forEach(function(evt){
                document.addEventListener(evt, checkAudio, true);
              });
              setInterval(function(){
                if (trackedMedia.size > 0 || trackedAudioCtx.size > 0 || !document.hidden) {
                  checkAudio();
                }
              }, 2000);
              checkAudio();
            })();
        """.trimIndent()

        // Comprehensive hardware mouse hover & click compatibility across all sites and iframes.
        // Preserves native touchscreen taps so video players never double-fire.
        val MOUSE_COMPAT_JS: String = """
            (function(){
              if (window.__xopMouseCompat) return;
              window.__xopMouseCompat = true;

              var touchEls = new WeakSet();
              var clickPointerEls = new WeakSet();
              var downX = 0, downY = 0, downTarget = null, downTime = 0;
              var lastRealTouchAt = 0;
              var isMousePointer = false;
              var isSynthesizing = false;
              var isButtonDown = false;
              var lastButtonActionAt = 0;
              var lastNativeClickAt = 0;
              var touchEvents = { touchstart: 1, touchend: 1, touchcancel: 1 };
              var clickMousePointerEvents = { click: 1, mousedown: 1, mouseup: 1, pointerdown: 1, pointerup: 1 };
              var nativeInteractiveTags = { VIDEO: 1, AUDIO: 1, INPUT: 1, TEXTAREA: 1, SELECT: 1, BUTTON: 1, A: 1, OPTION: 1, LABEL: 1 };
              var PLAYER_CONTAINER_SELECTOR =
                '.video-js, .jwplayer, .plyr, .flowplayer, .fp-player, .fluid_video_wrapper, .clappr-player, .dplayer, .art-video-player, .artplayer-app, .shaka-video-container, .xgplayer, [class*="player"], [id*="player"], [class*="video-wrap"], [class*="video-container"], [class*="video-box"]';
              var INTERACTIVE_CONTROL_SELECTOR =
                'button, a, input, select, textarea, option, label, ' +
                '[role="button"], [role="link"], [role="menuitem"], [role="menuitemradio"], [role="menuitemcheckbox"], ' +
                '[role="option"], [role="slider"], [role="tab"], [role="checkbox"], [role="switch"], ' +
                '[data-action], [data-quality], [data-level], [data-resolution], ' +
                '.vjs-control, .vjs-menu, .vjs-menu-item, .plyr__control, .plyr__menu, ' +
                '.jw-icon, .jw-settings-menu, .jw-option, .jw-reset-text, ' +
                '[class*="control"], [class*="menu"], [class*="quality"], [class*="option"], ' +
                '[class*="setting"], [class*="volume"], [class*="mute"], [class*="seek"], ' +
                '[class*="skip"], [class*="forward"], [class*="rewind"], [class*="btn"], [class*="button"], [class*="fullscreen"], [class*="play-pause"]';

              try {
                var origAdd = EventTarget.prototype.addEventListener;
                if (origAdd) {
                  EventTarget.prototype.addEventListener = function(type, listener, options) {
                    try {
                      if (listener && typeof type === 'string' && this instanceof Element) {
                        var lower = type.toLowerCase();
                        if (touchEvents[lower]) {
                          touchEls.add(this);
                        } else if (clickMousePointerEvents[lower]) {
                          clickPointerEls.add(this);
                        }
                      }
                    } catch(e){}
                    return origAdd.apply(this, arguments);
                  };
                }
              } catch(e){}

              function isInsideVideoPlayer(node) {
                if (!node || !node.closest) return false;
                try {
                  return node.tagName === 'VIDEO' || !!node.closest(PLAYER_CONTAINER_SELECTOR);
                } catch(e) {
                  return false;
                }
              }

              function isNativeClickable(node) {
                if (!node || !(node instanceof Element)) return false;
                var cur = node;
                var d = 0;
                while (cur && d < 4 && cur !== document.body) {
                  if (nativeInteractiveTags[cur.tagName] && cur.tagName !== 'VIDEO') return true;
                  cur = cur.parentElement;
                  d++;
                }
                return false;
              }

              function isInteractiveControl(node) {
                if (!node || !(node instanceof Element)) return false;
                if (nativeInteractiveTags[node.tagName] && node.tagName !== 'VIDEO') return true;
                try {
                  var matched = node.closest ? node.closest(INTERACTIVE_CONTROL_SELECTOR) : null;
                  if (matched) {
                    if (matched.querySelector && matched.querySelector('video') &&
                        (matched.tagName === 'DIV' || matched.tagName === 'SECTION') &&
                        !(matched.getAttribute && matched.getAttribute('role'))) {
                      return false;
                    }
                    return true;
                  }
                } catch(e){}
                try {
                  if (typeof window.getComputedStyle === 'function') {
                    var cs = window.getComputedStyle(node);
                    if (cs && cs.cursor === 'pointer' && node.tagName !== 'VIDEO') return true;
                  }
                } catch(e){}
                return false;
              }

              function hasDirectMouseHandler(el) {
                return clickPointerEls.has(el) ||
                  typeof el.onclick === 'function' ||
                  typeof el.onmousedown === 'function' ||
                  typeof el.onmouseup === 'function' ||
                  typeof el.onpointerdown === 'function' ||
                  typeof el.onpointerup === 'function';
              }

              function findTouchOnlyTarget(node) {
                if (!node) return null;
                var cur = node;
                var depth = 0;
                while (cur && depth < 10 && cur !== document.body && cur !== document.documentElement) {
                  if (cur instanceof Element) {
                    if (nativeInteractiveTags[cur.tagName] && cur.tagName !== 'VIDEO') return null;
                    var hasTouch = touchEls.has(cur) ||
                      typeof cur.ontouchstart === 'function' ||
                      typeof cur.ontouchend === 'function';
                    if (hasTouch && !hasDirectMouseHandler(cur)) return cur;
                  }
                  cur = cur.parentElement;
                  depth++;
                }
                return null;
              }

              function dispatchSyntheticTouch(target, type, evt) {
                try {
                  if (typeof Touch === 'function' && typeof TouchEvent === 'function') {
                    var touch = new Touch({
                      identifier: (Date.now() & 0x7fffffff),
                      target: target,
                      clientX: evt.clientX,
                      clientY: evt.clientY,
                      pageX: evt.pageX,
                      pageY: evt.pageY,
                      screenX: evt.screenX,
                      screenY: evt.screenY,
                      radiusX: 1,
                      radiusY: 1,
                      rotationAngle: 0,
                      force: type === 'touchstart' ? 1 : 0
                    });
                    var list = type === 'touchend' ? [] : [touch];
                    var te = new TouchEvent(type, {
                      bubbles: true,
                      cancelable: true,
                      composed: true,
                      touches: list,
                      targetTouches: list,
                      changedTouches: [touch]
                    });
                    target.dispatchEvent(te);
                  }
                } catch(e){}
              }

              document.addEventListener('touchstart', function(e) {
                if (e && e.isTrusted && !isSynthesizing) lastRealTouchAt = Date.now();
              }, true);
              document.addEventListener('touchend', function(e) {
                if (e && e.isTrusted && !isSynthesizing) lastRealTouchAt = Date.now();
              }, true);
              document.addEventListener('click', function(e) {
                if (e && e.isTrusted && !isSynthesizing) lastNativeClickAt = Date.now();
              }, true);

              window.addEventListener('blur', function() {
                isButtonDown = false;
                isMousePointer = false;
              }, true);

              document.addEventListener('mousedown', function(e) {
                if (!e.isTrusted) return;
                if (e.button === 0) {
                  isButtonDown = true;
                  if (!isMousePointer) {
                    downX = e.clientX;
                    downY = e.clientY;
                    downTarget = e.target;
                    downTime = Date.now();
                  }
                }
                lastButtonActionAt = Date.now();
              }, true);

              document.addEventListener('mouseup', function(e) {
                if (!e.isTrusted) return;
                isButtonDown = false;
                lastButtonActionAt = Date.now();
              }, true);

              document.addEventListener('pointercancel', function(e) {
                if (!e.isTrusted) return;
                isButtonDown = false;
                isMousePointer = false;
              }, true);

              document.addEventListener('pointerdown', function(e) {
                if (!e.isTrusted) return;
                lastButtonActionAt = Date.now();
                if (e.button === 0) isButtonDown = true;
                if (e.pointerType !== 'mouse') {
                  isMousePointer = false;
                  if (e.pointerType === 'touch' || e.pointerType === 'pen') {
                    lastRealTouchAt = Date.now();
                  }
                  return;
                }
                if (e.button !== 0) return;
                ensureMouseCursorVisible();
                isMousePointer = true;
                downX = e.clientX;
                downY = e.clientY;
                downTarget = e.target;
                downTime = Date.now();
              }, true);

              var cursorStyleAdded = false;
              var lastHoverWakeAt = 0;
              var lastHoverX = -1;
              var lastHoverY = -1;
              var lastHoveredTarget = null;
              var lastHoveredPlayer = null;
              var mouseActive = !!window.__xopHasMouse;
              var mqWatchers = [];
              var hoverRe = /\(\s*(any-)?hover\s*:\s*hover\s*\)|\(\s*(any-)?pointer\s*:\s*fine\s*\)/i;
              var noHoverRe = /\(\s*(any-)?hover\s*:\s*none\s*\)|\(\s*(any-)?pointer\s*:\s*coarse\s*\)/i;

              function notifyMouseMediaQueries() {
                for (var i = 0; i < mqWatchers.length; i++) {
                  try {
                    var item = mqWatchers[i];
                    var nextVal = item.wantTrue;
                    if (item.last !== nextVal) {
                      item.last = nextVal;
                      var ev = { matches: nextVal, media: item.query };
                      for (var j = 0; j < item.listeners.length; j++) {
                        try { item.listeners[j](ev); } catch(e){}
                      }
                    }
                  } catch(e){}
                }
              }

              try {
                var origMM = window.matchMedia;
                if (typeof origMM === 'function' && !origMM.__xopWrapped) {
                  var wrappedMM = function(query) {
                    var q = String(query || '');
                    var isHoverQuery = hoverRe.test(q);
                    var isNoHoverQuery = noHoverRe.test(q);
                    var mql = origMM.call(window, q);
                    if (!isHoverQuery && !isNoHoverQuery) return mql;
                    var entry = { query: q, wantTrue: isHoverQuery, last: mouseActive ? isHoverQuery : mql.matches, listeners: [] };
                    mqWatchers.push(entry);
                    return {
                      media: q,
                      get matches() { return mouseActive ? entry.wantTrue : mql.matches; },
                      get onchange() { return mql.onchange; },
                      set onchange(fn) {
                        if (typeof fn === 'function') entry.listeners.push(fn);
                        mql.onchange = fn;
                      },
                      addListener: function(fn) {
                        if (typeof fn === 'function') entry.listeners.push(fn);
                        if (mql.addListener) mql.addListener(fn);
                      },
                      removeListener: function(fn) {
                        entry.listeners = entry.listeners.filter(function(f){ return f !== fn; });
                        if (mql.removeListener) mql.removeListener(fn);
                      },
                      addEventListener: function(type, fn, opts) {
                        if (type === 'change' && typeof fn === 'function') entry.listeners.push(fn);
                        if (mql.addEventListener) mql.addEventListener(type, fn, opts);
                      },
                      removeEventListener: function(type, fn, opts) {
                        if (type === 'change') entry.listeners = entry.listeners.filter(function(f){ return f !== fn; });
                        if (mql.removeEventListener) mql.removeEventListener(type, fn, opts);
                      },
                      dispatchEvent: function(ev) { return mql.dispatchEvent ? mql.dispatchEvent(ev) : false; }
                    };
                  };
                  wrappedMM.__xopWrapped = true;
                  window.matchMedia = wrappedMM;
                }
              } catch(e){}

              function ensureMouseCursorVisible() {
                if (!mouseActive) {
                  mouseActive = true;
                  window.__xopHasMouse = true;
                  notifyMouseMediaQueries();
                }
                if (document.documentElement && !document.documentElement.classList.contains('__xop_mouse_active')) {
                  try { document.documentElement.classList.add('__xop_mouse_active'); } catch(e){}
                }
                if (cursorStyleAdded) return;
                cursorStyleAdded = true;
                try {
                  var st = document.createElement('style');
                  st.id = '__xop_mouse_cursor_css';
                  st.textContent =
                    'html.__xop_mouse_active video,' +
                    'html.__xop_mouse_active [class*="player"],' +
                    'html.__xop_mouse_active [id*="player"],' +
                    'html.__xop_mouse_active .video-js,' +
                    'html.__xop_mouse_active .plyr,' +
                    'html.__xop_mouse_active .jwplayer' +
                    '{ cursor: auto !important; }' +
                    'html.__xop_mouse_active a, html.__xop_mouse_active button, html.__xop_mouse_active [role="button"] { cursor: pointer !important; }' +
                    'html.__xop_mouse_active input[type="text"], html.__xop_mouse_active input[type="search"], html.__xop_mouse_active textarea { cursor: text !important; }' +
                    'html.__xop_mouse_active video:hover::-webkit-media-controls,' +
                    'html.__xop_mouse_active video.__xop_controls_awake::-webkit-media-controls { opacity: 1 !important; }' +
                    'html.__xop_mouse_active .__xop_controls_awake .vjs-control-bar,' +
                    'html.__xop_mouse_active .__xop_controls_awake .jw-controls,' +
                    'html.__xop_mouse_active .__xop_controls_awake .plyr__controls,' +
                    'html.__xop_mouse_active .__xop_controls_awake .fp-controls,' +
                    'html.__xop_mouse_active .__xop_controls_awake [class*="control-bar"],' +
                    'html.__xop_mouse_active .__xop_controls_awake [class*="controls"]' +
                    '{ opacity: 1 !important; visibility: visible !important; }';
                  (document.head || document.documentElement).appendChild(st);
                } catch(e){}
              }

              function clearCursorNoneUpwards(el) {
                var cur = el;
                var d = 0;
                while (cur && d < 8 && cur !== document.documentElement) {
                  try {
                    if (cur.style && cur.style.cursor === 'none') cur.style.cursor = 'auto';
                  } catch(e){}
                  cur = cur.parentElement;
                  d++;
                }
              }

              var awakeTimer = null;
              var awakeContainer = null;
              function wakePlayerClasses(container) {
                if (!container || !container.classList) return;
                try {
                  if (container.classList.contains('vjs-user-inactive')) {
                    container.classList.remove('vjs-user-inactive');
                    container.classList.add('vjs-user-active');
                  }
                  if (container.classList.contains('jw-flag-user-inactive')) {
                    container.classList.remove('jw-flag-user-inactive');
                    container.classList.add('jw-flag-user-active');
                  }
                  container.classList.remove('plyr--hide-controls', 'controls-hidden', 'hide-controls');
                  if (container.classList.contains('user-inactive')) {
                    container.classList.remove('user-inactive');
                    container.classList.add('user-active');
                  }
                  if (container.classList.contains('is-inactive')) {
                    container.classList.remove('is-inactive');
                    container.classList.add('is-active');
                  }
                  if (awakeContainer && awakeContainer !== container) {
                    awakeContainer.classList.remove('__xop_controls_awake');
                  }
                  awakeContainer = container;
                  container.classList.add('__xop_controls_awake');
                  if (awakeTimer) clearTimeout(awakeTimer);
                  awakeTimer = setTimeout(function() {
                    if (awakeContainer) {
                      awakeContainer.classList.remove('__xop_controls_awake');
                      awakeContainer = null;
                    }
                  }, 3200);
                } catch(e){}
              }

              function makeMouseInit(win, cx, cy, dx, dy, buttons) {
                return {
                  bubbles: true,
                  cancelable: false,
                  composed: true,
                  view: win,
                  clientX: cx,
                  clientY: cy,
                  pageX: cx + (win.scrollX || 0),
                  pageY: cy + (win.scrollY || 0),
                  screenX: cx,
                  screenY: cy,
                  movementX: dx,
                  movementY: dy,
                  buttons: buttons || 0
                };
              }

              function dispatchLeaveEvents(target, win, cx, cy, dx, dy) {
                if (!target || typeof target.dispatchEvent !== 'function') return;
                var baseInit = makeMouseInit(win, cx, cy, dx, dy, 0);
                try {
                  if (typeof PointerEvent === 'function') {
                    var pInit = Object.assign({ pointerId: 1, pointerType: 'mouse', isPrimary: true }, baseInit);
                    target.dispatchEvent(new PointerEvent('pointerout', pInit));
                    target.dispatchEvent(new PointerEvent('pointerleave', Object.assign({}, pInit, { bubbles: false })));
                  }
                } catch(e){}
                try {
                  target.dispatchEvent(new MouseEvent('mouseout', baseInit));
                  target.dispatchEvent(new MouseEvent('mouseleave', Object.assign({}, baseInit, { bubbles: false })));
                } catch(e){}
              }

              function dispatchPointerAndMouse(target, win, cx, cy, dx, dy, includeEnter) {
                if (!target || typeof target.dispatchEvent !== 'function') return;
                var baseInit = makeMouseInit(win, cx, cy, dx, dy, 0);
                try {
                  if (typeof PointerEvent === 'function') {
                    var pInit = Object.assign({ pointerId: 1, pointerType: 'mouse', isPrimary: true }, baseInit);
                    if (includeEnter) {
                      target.dispatchEvent(new PointerEvent('pointerover', pInit));
                      target.dispatchEvent(new PointerEvent('pointerenter', Object.assign({}, pInit, { bubbles: false })));
                    }
                    target.dispatchEvent(new PointerEvent('pointermove', pInit));
                  }
                } catch(e){}
                try {
                  if (includeEnter) {
                    target.dispatchEvent(new MouseEvent('mouseover', baseInit));
                    target.dispatchEvent(new MouseEvent('mouseenter', Object.assign({}, baseInit, { bubbles: false })));
                  }
                  target.dispatchEvent(new MouseEvent('mousemove', baseInit));
                } catch(e){}
              }

              function findPlayerAndVideo(doc, el, cx, cy) {
                var playerContainer = (el && el.closest) ? el.closest(PLAYER_CONTAINER_SELECTOR) : null;
                var videoEl = (el && el.tagName === 'VIDEO') ? el :
                  (el && el.closest && el.closest('video')) ||
                  (playerContainer && playerContainer.querySelector ? playerContainer.querySelector('video') : null);

                if (!videoEl && doc && doc.querySelectorAll) {
                  var allVids = doc.querySelectorAll('video');
                  for (var i = 0; i < allVids.length; i++) {
                    var vr = allVids[i].getBoundingClientRect();
                    if (vr.width >= 60 && vr.height >= 40 &&
                        cx >= vr.left && cx <= vr.right && cy >= vr.top && cy <= vr.bottom) {
                      videoEl = allVids[i];
                      if (!playerContainer) {
                        playerContainer = videoEl.closest ? (videoEl.closest(PLAYER_CONTAINER_SELECTOR) || videoEl.parentElement) : videoEl.parentElement;
                      }
                      break;
                    }
                  }
                }
                return { playerContainer: playerContainer, videoEl: videoEl };
              }

              function deepElementAt(doc, win, cx, cy) {
                var el = doc.elementFromPoint(cx, cy);
                var hops = 0;
                while (el && hops < 10) {
                  hops++;
                  if (el.shadowRoot && typeof el.shadowRoot.elementFromPoint === 'function') {
                    var inner = el.shadowRoot.elementFromPoint(cx, cy);
                    if (inner && inner !== el) { el = inner; continue; }
                  }
                  if (el.tagName === 'IFRAME') {
                    var rect = el.getBoundingClientRect();
                    var localX = cx - rect.left;
                    var localY = cy - rect.top;
                    var rw = rect.width > 0 ? rect.width : 1;
                    var rh = rect.height > 0 ? rect.height : 1;
                    var canReadSameOrigin = false;
                    try {
                      var subDoc = el.contentDocument;
                      if (subDoc && el.contentWindow) {
                        canReadSameOrigin = true;
                        var subEl = subDoc.elementFromPoint(localX, localY);
                        if (subEl) {
                          doc = subDoc;
                          win = el.contentWindow;
                          cx = localX;
                          cy = localY;
                          el = subEl;
                          continue;
                        }
                      }
                    } catch(err){}
                    if (!canReadSameOrigin && el.contentWindow) {
                      try {
                        el.contentWindow.postMessage({
                          __xopHover: true,
                          nx: Math.max(0, Math.min(1, localX / rw)),
                          ny: Math.max(0, Math.min(1, localY / rh))
                        }, '*');
                      } catch(err){}
                    }
                  }
                  break;
                }
                return { el: el, doc: doc, win: win, cx: cx, cy: cy };
              }

              function wakeAtClientPoint(rawCx, rawCy, force) {
                if (isSynthesizing) return;
                var now = Date.now();
                if (isButtonDown && (now - lastButtonActionAt > 1200)) isButtonDown = false;
                if (!force && isButtonDown) return;
                if (!force && (now - lastHoverWakeAt < 32)) return;
                lastHoverWakeAt = now;
                ensureMouseCursorVisible();

                var vv = window.visualViewport;
                var vw = (vv && vv.width) ? vv.width : (window.innerWidth || document.documentElement.clientWidth || 1);
                var vh = (vv && vv.height) ? vv.height : (window.innerHeight || document.documentElement.clientHeight || 1);
                var cx = Math.max(0, Math.min(vw - 1, rawCx));
                var cy = Math.max(0, Math.min(vh - 1, rawCy));
                var dx = (lastHoverX >= 0) ? (cx - lastHoverX) : 1;
                var dy = (lastHoverY >= 0) ? (cy - lastHoverY) : 0;
                if (dx === 0 && dy === 0) dx = 1;
                lastHoverX = cx;
                lastHoverY = cy;

                isSynthesizing = true;
                try {
                  var hit = deepElementAt(document, window, cx, cy);
                  var el = hit.el;
                  if (!el) return;
                  clearCursorNoneUpwards(el);

                  // Leave previous hovered element cleanly so dropdowns/tooltips/CSS-JS menus update
                  if (lastHoveredTarget && lastHoveredTarget !== el) {
                    dispatchLeaveEvents(lastHoveredTarget, hit.win, hit.cx, hit.cy, dx, dy);
                  }
                  var enteredEl = (lastHoveredTarget !== el);
                  lastHoveredTarget = el;
                  dispatchPointerAndMouse(el, hit.win, hit.cx, hit.cy, dx, dy, enteredEl);

                  // Extra video-player wake handling
                  var found = findPlayerAndVideo(hit.doc, el, hit.cx, hit.cy);
                  var playerContainer = found.playerContainer;
                  var videoEl = found.videoEl;
                  if (playerContainer || videoEl) {
                    var target = playerContainer || videoEl;
                    var enteredPlayer = (lastHoveredPlayer !== target);
                    lastHoveredPlayer = target;
                    if (playerContainer) {
                      clearCursorNoneUpwards(playerContainer);
                      wakePlayerClasses(playerContainer);
                    }
                    if (videoEl) {
                      clearCursorNoneUpwards(videoEl);
                      if (videoEl.parentElement) wakePlayerClasses(videoEl.parentElement);
                      if (!playerContainer) wakePlayerClasses(videoEl);
                    }
                    if (target !== el) {
                      dispatchPointerAndMouse(target, hit.win, hit.cx, hit.cy, dx, dy, enteredPlayer);
                    }
                    if (videoEl && videoEl !== target && videoEl !== el) {
                      dispatchPointerAndMouse(videoEl, hit.win, hit.cx, hit.cy, dx, dy, enteredPlayer);
                    }
                  } else {
                    lastHoveredPlayer = null;
                  }
                } catch(e){} finally {
                  isSynthesizing = false;
                }
              }

              function wakeAtNormalizedPoint(nx, ny, force) {
                var vv = window.visualViewport;
                var vw = (vv && vv.width) ? vv.width : (window.innerWidth || document.documentElement.clientWidth || 1);
                var vh = (vv && vv.height) ? vv.height : (window.innerHeight || document.documentElement.clientHeight || 1);
                wakeAtClientPoint(nx * vw, ny * vh, force);
              }

              window.__xopNativeHover = function(nx, ny, force) {
                wakeAtNormalizedPoint(nx, ny, !!force);
              };
              window.__xopSetMousePresent = function(present) {
                if (present) ensureMouseCursorVisible();
              };

              window.addEventListener('message', function(ev) {
                try {
                  var d = ev && ev.data;
                  if (d && d.__xopHover === true && typeof d.nx === 'number' && typeof d.ny === 'number') {
                    wakeAtNormalizedPoint(d.nx, d.ny, false);
                  }
                } catch(e){}
              }, false);

              function wakeHoveredFromTrustedEvent(e) {
                if (!e || !e.isTrusted || isSynthesizing) return;
                if (e.buttons === 0) isButtonDown = false;
                if (e.buttons && e.buttons !== 0) return;
                if (e.pointerType === 'touch' || e.pointerType === 'pen') return;
                if (e.sourceCapabilities && e.sourceCapabilities.firesTouchEvents && e.pointerType !== 'mouse') return;
                wakeAtClientPoint(e.clientX, e.clientY, false);
              }

              document.addEventListener('mousemove', wakeHoveredFromTrustedEvent, true);
              document.addEventListener('pointermove', wakeHoveredFromTrustedEvent, true);

              document.addEventListener('pointerup', function(e) {
                if (!e.isTrusted) return;
                isButtonDown = false;
                lastButtonActionAt = Date.now();
                if (e.button !== 0 || e.pointerType !== 'mouse' || !isMousePointer) return;
                isMousePointer = false;
                var dx = Math.abs(e.clientX - downX);
                var dy = Math.abs(e.clientY - downY);
                if (dx > 18 || dy > 18) return;
                var target = e.target || downTarget;
                if (!target) return;
                var upStartAt = Date.now();

                if (isInsideVideoPlayer(target)) {
                  ensureMouseCursorVisible();
                  var found = findPlayerAndVideo(document, target, e.clientX, e.clientY);
                  var pc = found.playerContainer;
                  var vid = found.videoEl;
                  var cx = e.clientX, cy = e.clientY;
                  setTimeout(function() {
                    isSynthesizing = true;
                    try {
                      if (pc) {
                        clearCursorNoneUpwards(pc);
                        wakePlayerClasses(pc);
                        dispatchPointerAndMouse(pc, window, cx, cy, 2, 0, true);
                      }
                      if (vid) {
                        clearCursorNoneUpwards(vid);
                        if (vid.parentElement) wakePlayerClasses(vid.parentElement);
                        dispatchPointerAndMouse(vid, window, cx, cy, 2, 0, true);
                      }
                    } finally {
                      isSynthesizing = false;
                    }
                  }, 10);
                }

                // Bridge touch-only elements AND elements where mouseup never produced a click
                var touchTarget = findTouchOnlyTarget(target);
                var clickObserved = false;
                var onClickCheck = function(ce) {
                  if (ce && (ce.defaultPrevented || ce.target === target || ce.target === touchTarget ||
                      (target.contains && target.contains(ce.target)) ||
                      (ce.target && ce.target.contains && ce.target.contains(target)))) {
                    clickObserved = true;
                  }
                };
                document.addEventListener('click', onClickCheck, true);
                var snapshot = {
                  clientX: e.clientX, clientY: e.clientY,
                  pageX: e.pageX, pageY: e.pageY,
                  screenX: e.screenX, screenY: e.screenY
                };
                setTimeout(function() {
                  document.removeEventListener('click', onClickCheck, true);
                  if (clickObserved || lastNativeClickAt >= upStartAt - 5) return;
                  if (touchTarget) {
                    isSynthesizing = true;
                    try {
                      dispatchSyntheticTouch(touchTarget, 'touchstart', snapshot);
                      dispatchSyntheticTouch(touchTarget, 'touchend', snapshot);
                    } finally {
                      isSynthesizing = false;
                    }
                    return;
                  }
                  // Fallback click ONLY if a non-native interactive element received zero click events
                  if (!isNativeClickable(target) && isInteractiveControl(target)) {
                    isSynthesizing = true;
                    try {
                      target.dispatchEvent(new MouseEvent('click', {
                        bubbles: true, cancelable: true, composed: true, view: window,
                        clientX: snapshot.clientX, clientY: snapshot.clientY,
                        screenX: snapshot.screenX, screenY: snapshot.screenY,
                        button: 0, buttons: 0, detail: 1
                      }));
                    } catch(err){} finally {
                      isSynthesizing = false;
                    }
                  }
                }, 48);
              }, true);

              var XOP_CONTROL_RE = /vjs-|jw-|plyr|fp-|control|seek|progress|fullscreen|play|pause|mute|volume|setting|menu|caption|subtitle|bar|toolbar|timeline|scrubber|btn|button|slider|skip|forward|rewind|quality|speed|pip|cast|airplay|chromecast|share|close|modal|dialog/i;
              var lastOverlaySweepAt = 0;
              var lastDebugLogAt = 0;

              function xopDebugLog() {
                var now = Date.now();
                if (now - lastDebugLogAt < 250) return;
                lastDebugLogAt = now;
                try {
                  var args = ['[XopenerMouse]'];
                  for (var i = 0; i < arguments.length; i++) args.push(arguments[i]);
                  console.debug.apply(console, args);
                } catch(e){}
              }

              function isTransparentColor(c) {
                if (!c) return true;
                var s = String(c).toLowerCase().replace(/\s+/g, '');
                if (s === 'transparent' || s === 'rgba(0,0,0,0)') return true;
                var m = s.match(/^rgba?\([^,]+,[^,]+,[^,]+,([^)]+)\)$/);
                if (m && parseFloat(m[1]) <= 0.05) return true;
                return false;
              }

              function looksLikeRealControl(el) {
                if (!el || el.nodeType !== 1) return true;
                var tag = (el.tagName || '').toLowerCase();
                if (tag === 'video' || tag === 'button' || tag === 'input' || tag === 'select' ||
                    tag === 'textarea' || tag === 'svg' || tag === 'path' || tag === 'canvas' ||
                    tag === 'label' || tag === 'summary' || tag === 'audio') return true;
                var role = (el.getAttribute && el.getAttribute('role') || '').toLowerCase();
                if (role === 'button' || role === 'slider' || role === 'menuitem' || role === 'tab' ||
                    role === 'switch' || role === 'checkbox' || role === 'dialog') return true;
                var meta = (typeof el.className === 'string' ? el.className : '') + ' ' +
                           (el.id || '') + ' ' +
                           (el.getAttribute && (el.getAttribute('aria-label') || '') || '');
                if (XOP_CONTROL_RE.test(meta)) return true;
                var txt = (el.textContent || '').trim();
                if (txt.length > 0) return true;
                if (el.querySelector && el.querySelector('svg, img, video, button, input, [role="button"]')) return true;
                return false;
              }

              function isInvisibleBlockingOverlay(el, vidRect) {
                if (!el || el.nodeType !== 1 || el.dataset && el.dataset.xopOverlayCleared === '1') return false;
                if (looksLikeRealControl(el)) return false;
                var tag = (el.tagName || '').toLowerCase();
                if (tag !== 'div' && tag !== 'a' && tag !== 'span' && tag !== 'section' && tag !== 'ins' && tag !== 'aside') {
                  return false;
                }
                var cs;
                try { cs = window.getComputedStyle(el); } catch(e) { return false; }
                if (!cs || cs.pointerEvents === 'none' || cs.display === 'none' || cs.visibility === 'hidden') return false;
                var op = parseFloat(cs.opacity);
                var isOpHidden = !isNaN(op) && op <= 0.05;
                var isBgTransparent = isTransparentColor(cs.backgroundColor) &&
                                      (!cs.backgroundImage || cs.backgroundImage === 'none');
                if (!isOpHidden && !isBgTransparent) return false;
                var r = el.getBoundingClientRect();
                var coversWidth = r.width >= vidRect.width * 0.45;
                var coversHeight = r.height >= vidRect.height * 0.45;
                var isOverlayPos = cs.position === 'absolute' || cs.position === 'fixed' || cs.position === 'sticky';
                return (isOverlayPos && r.width >= 40 && r.height >= 40) || (coversWidth && coversHeight);
              }

              function sweepInvisibleVideoOverlays(force) {
                var now = Date.now();
                if (!force && (now - lastOverlaySweepAt < 600)) return 0;
                lastOverlaySweepAt = now;
                var videos;
                try { videos = document.querySelectorAll('video'); } catch(e) { return 0; }
                var cleared = 0;
                for (var i = 0; i < videos.length; i++) {
                  var vid = videos[i];
                  var vr;
                  try { vr = vid.getBoundingClientRect(); } catch(e) { continue; }
                  if (!vr || vr.width < 80 || vr.height < 50) continue;
                  var points = [
                    [vr.left + vr.width * 0.5, vr.top + vr.height * 0.5],
                    [vr.left + vr.width * 0.5, vr.top + vr.height * 0.85],
                    [vr.left + vr.width * 0.25, vr.top + vr.height * 0.5],
                    [vr.left + vr.width * 0.75, vr.top + vr.height * 0.5],
                    [vr.left + vr.width * 0.88, vr.top + vr.height * 0.85]
                  ];
                  for (var p = 0; p < points.length; p++) {
                    var px = points[p][0], py = points[p][1];
                    if (px < 0 || py < 0 || px >= window.innerWidth || py >= window.innerHeight) continue;
                    var guard = 0;
                    while (guard++ < 4) {
                      var hit = null;
                      try { hit = document.elementFromPoint(px, py); } catch(e) { break; }
                      if (!hit || hit === vid || hit === document.body || hit === document.documentElement) break;
                      if (hit.contains && hit.contains(vid)) break;
                      if (!isInvisibleBlockingOverlay(hit, vr)) break;
                      try {
                        if (hit.dataset) hit.dataset.xopOverlayCleared = '1';
                        hit.style.setProperty('pointer-events', 'none', 'important');
                        cleared++;
                        console.debug('[XopenerMouse] cleared overlay', hit.tagName, typeof hit.className === 'string' ? hit.className : '');
                      } catch(e) { break; }
                    }
                  }
                }
                return cleared;
              }

              window.__xopSweepVideoOverlays = sweepInvisibleVideoOverlays;
              document.addEventListener('pointermove', function(e) {
                if (e && e.isTrusted && (e.pointerType === 'mouse' || !e.pointerType)) {
                  xopDebugLog('hover', Math.round(e.clientX), Math.round(e.clientY), e.target && e.target.tagName);
                }
              }, true);
              document.addEventListener('pointerdown', function(e) {
                if (e && e.isTrusted && (e.pointerType === 'mouse' || !e.pointerType)) {
                  xopDebugLog('down', e.button, Math.round(e.clientX), Math.round(e.clientY), e.target && e.target.tagName);
                  sweepInvisibleVideoOverlays(false);
                }
              }, true);

              setTimeout(function() { sweepInvisibleVideoOverlays(true); }, 800);
              setTimeout(function() { sweepInvisibleVideoOverlays(true); }, 2500);
              try {
                var sweepTimer = null;
                var obs = new MutationObserver(function() {
                  if (sweepTimer) return;
                  sweepTimer = setTimeout(function() {
                    sweepTimer = null;
                    sweepInvisibleVideoOverlays(false);
                  }, 500);
                });
                var root = document.documentElement || document.body;
                if (root) obs.observe(root, { childList: true, subtree: true });
              } catch(e){}
            })();
        """.trimIndent()

        // Cross-frame fullscreen & landscape orientation bridge (supports cross-origin video iframes,
        // allowfullscreen patching, requestFullscreen retries, screen.orientation.lock(),
        // webkitEnterFullscreen(), automatic video aspect-ratio detection, and CSS pseudo-fullscreen fallback)
        val FULLSCREEN_ORIENTATION_JS: String = """
            (function(){
              if (window.__xopFullscreenBridge) return;
              window.__xopFullscreenBridge = true;

              var watchedVideo = null;
              var pseudoFsEl = null;
              var pseudoFsAncestors = [];
              var pseudoFsStyleAdded = false;
              var pendingFsTimer = null;

              function sendHint(mode, active) {
                try {
                  if (window.XopenerFullscreen && typeof window.XopenerFullscreen.setOrientation === 'function') {
                    window.XopenerFullscreen.setOrientation(String(mode || 'auto'), !!active);
                  }
                } catch(e){}
              }

              function sendPseudoFs(active, mode) {
                try {
                  if (window.XopenerFullscreen && typeof window.XopenerFullscreen.setPseudoFullscreen === 'function') {
                    window.XopenerFullscreen.setPseudoFullscreen(!!active, String(mode || 'auto'));
                  } else {
                    sendHint(mode || 'auto', !!active);
                  }
                } catch(e){}
              }

              function normalizeLockMode(raw) {
                var s = String(raw || '').toLowerCase();
                if (s.indexOf('landscape') !== -1) return 'landscape';
                if (s.indexOf('portrait') !== -1) return 'portrait';
                return 'auto';
              }

              function ensureIframeAllowFullscreen(iframe) {
                if (!iframe || iframe.tagName !== 'IFRAME') return;
                try {
                  if (!iframe.hasAttribute('allowfullscreen')) {
                    iframe.setAttribute('allowfullscreen', '');
                  }
                  if (!iframe.hasAttribute('webkitallowfullscreen')) {
                    iframe.setAttribute('webkitallowfullscreen', '');
                  }
                  var allowVal = String(iframe.getAttribute('allow') || '');
                  var parts = allowVal ? allowVal.split(';').map(function(s){ return s.trim(); }).filter(Boolean) : [];
                  var hasFs = parts.some(function(p){ return /^fullscreen(\s|$)/i.test(p); });
                  if (!hasFs) {
                    parts.push('fullscreen *');
                    iframe.setAttribute('allow', parts.join('; '));
                  }
                } catch(e){}
              }

              function patchAllIframes(root) {
                try {
                  if (!root) return;
                  if (root.tagName === 'IFRAME') ensureIframeAllowFullscreen(root);
                  if (root.querySelectorAll) {
                    var list = root.querySelectorAll('iframe');
                    for (var i = 0; i < list.length; i++) ensureIframeAllowFullscreen(list[i]);
                  }
                } catch(e){}
              }

              patchAllIframes(document);
              try {
                var iframeObs = new MutationObserver(function(mutations) {
                  for (var i = 0; i < mutations.length; i++) {
                    var added = mutations[i].addedNodes;
                    if (!added) continue;
                    for (var j = 0; j < added.length; j++) {
                      var n = added[j];
                      if (n && n.nodeType === 1) patchAllIframes(n);
                    }
                  }
                });
                iframeObs.observe(document, { childList: true, subtree: true });
              } catch(e){}

              // Ensure players do not hide or disable fullscreen buttons due to false fullscreenEnabled
              try {
                if (typeof Document !== 'undefined' && Document.prototype) {
                  var fsEnabledDesc = Object.getOwnPropertyDescriptor(Document.prototype, 'fullscreenEnabled');
                  if (!fsEnabledDesc || fsEnabledDesc.configurable) {
                    Object.defineProperty(Document.prototype, 'fullscreenEnabled', {
                      configurable: true,
                      get: function() { return true; }
                    });
                  }
                  var wfsEnabledDesc = Object.getOwnPropertyDescriptor(Document.prototype, 'webkitFullscreenEnabled');
                  if (!wfsEnabledDesc || wfsEnabledDesc.configurable) {
                    Object.defineProperty(Document.prototype, 'webkitFullscreenEnabled', {
                      configurable: true,
                      get: function() { return true; }
                    });
                  }
                }
              } catch(e){}

              function ensurePseudoFsStyles() {
                if (pseudoFsStyleAdded) return;
                pseudoFsStyleAdded = true;
                try {
                  var st = document.createElement('style');
                  st.id = '__xop_pseudo_fs_css';
                  st.textContent =
                    'html.__xop_pseudo_fs_lock, body.__xop_pseudo_fs_lock {' +
                    '  overflow: hidden !important;' +
                    '  background: #000 !important;' +
                    '}' +
                    '.__xop_pseudo_fs {' +
                    '  position: fixed !important;' +
                    '  top: 0 !important; left: 0 !important; right: 0 !important; bottom: 0 !important;' +
                    '  inset: 0 !important;' +
                    '  width: 100vw !important; height: 100vh !important;' +
                    '  max-width: 100vw !important; max-height: 100vh !important;' +
                    '  min-width: 100vw !important; min-height: 100vh !important;' +
                    '  margin: 0 !important; padding: 0 !important;' +
                    '  border: 0 !important; border-radius: 0 !important;' +
                    '  transform: none !important;' +
                    '  z-index: 2147483647 !important;' +
                    '  background: #000 !important;' +
                    '  visibility: visible !important;' +
                    '  opacity: 1 !important;' +
                    '  box-sizing: border-box !important;' +
                    '}' +
                    'video.__xop_pseudo_fs {' +
                    '  object-fit: contain !important;' +
                    '}' +
                    '.__xop_pseudo_fs_ancestor {' +
                    '  position: static !important;' +
                    '  transform: none !important;' +
                    '  filter: none !important;' +
                    '  backdrop-filter: none !important;' +
                    '  perspective: none !important;' +
                    '  clip-path: none !important;' +
                    '  contain: none !important;' +
                    '  overflow: visible !important;' +
                    '  z-index: auto !important;' +
                    '}';
                  (document.head || document.documentElement).appendChild(st);
                } catch(e){}
              }

              function getNativeFsEl() {
                return document.fullscreenElement || document.webkitFullscreenElement || null;
              }

              function pickBestVideo(root) {
                var scope = root || document;
                if (scope.tagName === 'VIDEO') return scope;
                var videos = [];
                try {
                  if (scope.querySelectorAll) videos = scope.querySelectorAll('video');
                } catch(e){}
                if (!videos || videos.length === 0) {
                  try { videos = document.querySelectorAll('video'); } catch(e){}
                }
                if (!videos || videos.length === 0) return null;
                var best = null;
                var bestScore = -1;
                for (var i = 0; i < videos.length; i++) {
                  var v = videos[i];
                  var w = v.videoWidth || 0;
                  var h = v.videoHeight || 0;
                  var score = (v.paused ? 0 : 10000000) + (w * h);
                  if (score > bestScore) {
                    bestScore = score;
                    best = v;
                  }
                }
                return best;
              }

              function videoOrientation(v) {
                if (!v) return 'auto';
                var w = v.videoWidth || 0;
                var h = v.videoHeight || 0;
                if (w <= 0 || h <= 0) return 'auto';
                if (w >= h * 1.05) return 'landscape';
                if (h > w * 1.05) return 'portrait';
                return 'auto';
              }

              function notifyParentPseudoFs(active, mode) {
                try {
                  if (window.parent && window.parent !== window) {
                    window.parent.postMessage({
                      __xopPseudoFs: true,
                      active: !!active,
                      mode: String(mode || 'auto')
                    }, '*');
                  }
                } catch(e){}
              }

              function enterPseudoFullscreen(el, explicitMode) {
                if (!el || !(el instanceof Element)) return false;
                if (getNativeFsEl()) return false;
                var target = el;
                if (target === document.body || target === document.documentElement) {
                  var bestV = pickBestVideo(document);
                  if (bestV) {
                    target = bestV.parentElement || bestV;
                  }
                }
                if (pseudoFsEl && pseudoFsEl !== target) {
                  exitPseudoFullscreen(true);
                }
                ensurePseudoFsStyles();
                pseudoFsEl = target;
                pseudoFsAncestors = [];
                try {
                  document.documentElement.classList.add('__xop_pseudo_fs_lock');
                  if (document.body) document.body.classList.add('__xop_pseudo_fs_lock');
                  target.classList.add('__xop_pseudo_fs');
                  var cur = target.parentElement;
                  while (cur && cur !== document.body && cur !== document.documentElement) {
                    cur.classList.add('__xop_pseudo_fs_ancestor');
                    pseudoFsAncestors.push(cur);
                    cur = cur.parentElement;
                  }
                } catch(e){}

                var vid = pickBestVideo(target);
                var mode = explicitMode && explicitMode !== 'auto' ? explicitMode : videoOrientation(vid);
                watchVideo(vid);
                sendPseudoFs(true, mode);
                notifyParentPseudoFs(true, mode);
                try {
                  document.dispatchEvent(new Event('fullscreenchange'));
                  document.dispatchEvent(new Event('webkitfullscreenchange'));
                } catch(e){}
                return true;
              }

              function exitPseudoFullscreen(silent) {
                if (pendingFsTimer) {
                  clearTimeout(pendingFsTimer);
                  pendingFsTimer = null;
                }
                var hadPseudo = !!pseudoFsEl;
                if (pseudoFsEl) {
                  try { pseudoFsEl.classList.remove('__xop_pseudo_fs'); } catch(e){}
                  pseudoFsEl = null;
                }
                for (var i = 0; i < pseudoFsAncestors.length; i++) {
                  try { pseudoFsAncestors[i].classList.remove('__xop_pseudo_fs_ancestor'); } catch(e){}
                }
                pseudoFsAncestors = [];
                try {
                  document.documentElement.classList.remove('__xop_pseudo_fs_lock');
                  if (document.body) document.body.classList.remove('__xop_pseudo_fs_lock');
                } catch(e){}
                if (hadPseudo && !silent) {
                  clearWatchedVideo();
                  sendPseudoFs(false, 'auto');
                  notifyParentPseudoFs(false, 'auto');
                  try {
                    var iframes = document.querySelectorAll('iframe');
                    for (var j = 0; j < iframes.length; j++) {
                      try {
                        if (iframes[j].contentWindow) {
                          iframes[j].contentWindow.postMessage({ __xopExitPseudoFs: true }, '*');
                        }
                      } catch(err){}
                    }
                  } catch(e){}
                  try {
                    document.dispatchEvent(new Event('fullscreenchange'));
                    document.dispatchEvent(new Event('webkitfullscreenchange'));
                  } catch(e){}
                }
                return hadPseudo;
              }

              window.__xopExitPseudoFullscreen = function() {
                exitPseudoFullscreen(false);
              };

              window.addEventListener('message', function(ev) {
                try {
                  var d = ev && ev.data;
                  if (!d) return;
                  if (d.__xopExitPseudoFs === true) {
                    exitPseudoFullscreen(false);
                    return;
                  }
                  if (d.__xopPseudoFs === true) {
                    if (d.active) {
                      var iframes = document.querySelectorAll('iframe');
                      for (var i = 0; i < iframes.length; i++) {
                        if (iframes[i].contentWindow === ev.source) {
                          enterPseudoFullscreen(iframes[i], d.mode || 'auto');
                          break;
                        }
                      }
                    } else if (pseudoFsEl) {
                      exitPseudoFullscreen(false);
                    }
                  }
                } catch(e){}
              }, false);

              function onVideoMetrics() {
                var fsActive = !!(getNativeFsEl() || pseudoFsEl);
                if (!fsActive || !watchedVideo) return;
                var mode = videoOrientation(watchedVideo);
                if (mode !== 'auto') {
                  if (pseudoFsEl) sendPseudoFs(true, mode);
                  else sendHint(mode, true);
                }
              }

              function clearWatchedVideo() {
                if (watchedVideo) {
                  try {
                    watchedVideo.removeEventListener('loadedmetadata', onVideoMetrics);
                    watchedVideo.removeEventListener('resize', onVideoMetrics);
                  } catch(e){}
                  watchedVideo = null;
                }
              }

              function watchVideo(v) {
                if (v && v !== watchedVideo) {
                  clearWatchedVideo();
                  watchedVideo = v;
                  try {
                    v.addEventListener('loadedmetadata', onVideoMetrics);
                    v.addEventListener('resize', onVideoMetrics);
                  } catch(e){}
                }
              }

              function probeVideoOrientation(fromFullscreen) {
                var fsEl = getNativeFsEl() || pseudoFsEl;
                var v = pickBestVideo(fsEl || document);
                watchVideo(v);
                var mode = videoOrientation(v);
                if (fromFullscreen || fsEl) {
                  sendHint(mode, true);
                } else if (mode !== 'auto') {
                  sendHint(mode, false);
                }
                return mode;
              }

              window.__xopProbeVideoOrientation = function() {
                return probeVideoOrientation(true);
              };

              function onFullscreenChange() {
                var nativeFs = getNativeFsEl();
                if (nativeFs) {
                  if (pendingFsTimer) { clearTimeout(pendingFsTimer); pendingFsTimer = null; }
                  if (pseudoFsEl) exitPseudoFullscreen(true);
                  probeVideoOrientation(true);
                } else if (!pseudoFsEl) {
                  clearWatchedVideo();
                  sendHint('auto', false);
                }
              }

              document.addEventListener('fullscreenchange', onFullscreenChange, true);
              document.addEventListener('webkitfullscreenchange', onFullscreenChange, true);

              // Support screen.orientation.lock() / unlock() instead of rejecting with NotSupportedError
              try {
                if (window.screen && window.screen.orientation) {
                  var ori = window.screen.orientation;
                  ori.lock = function(mode) {
                    var norm = normalizeLockMode(mode);
                    sendHint(norm, norm !== 'auto');
                    return Promise.resolve();
                  };
                  ori.unlock = function() {
                    sendHint('auto', false);
                  };
                }
              } catch(e){}

              function requestFullscreenWithFallback(el, origFn, origWebkitFn, args) {
                if (!el) return Promise.resolve();
                if (pendingFsTimer) { clearTimeout(pendingFsTimer); pendingFsTimer = null; }

                var vid = pickBestVideo(el);
                var mode = videoOrientation(vid);
                watchVideo(vid);

                var fallbackToVideoOrPseudo = function() {
                  if (getNativeFsEl()) return Promise.resolve();
                  if (vid && vid !== el) {
                    try {
                      if (typeof origFn === 'function') {
                        var vp = origFn.call(vid);
                        if (vp && typeof vp.then === 'function') {
                          return vp.then(function(){}, function() {
                            enterPseudoFullscreen(el, mode);
                          });
                        }
                        return Promise.resolve();
                      }
                    } catch(e){}
                    try {
                      if (typeof origWebkitFn === 'function') {
                        origWebkitFn.call(vid);
                      }
                    } catch(e){}
                  }
                  if (!getNativeFsEl()) {
                    enterPseudoFullscreen(el, mode);
                  }
                  return Promise.resolve();
                };

                var p = null;
                try {
                  if (typeof origFn === 'function') {
                    p = origFn.apply(el, args || []);
                  } else if (typeof origWebkitFn === 'function') {
                    p = origWebkitFn.apply(el, args || []);
                  }
                } catch(err) {
                  // Retry without options object (some players pass unsupported navigationUI options)
                  try {
                    if (typeof origFn === 'function' && args && args.length > 0) {
                      p = origFn.call(el);
                    }
                  } catch(err2) {
                    return fallbackToVideoOrPseudo();
                  }
                }

                // Schedule check in case native requestFullscreen silently does nothing inside a restricted iframe
                pendingFsTimer = setTimeout(function() {
                  pendingFsTimer = null;
                  if (!getNativeFsEl() && !pseudoFsEl) {
                    enterPseudoFullscreen(el, mode);
                  }
                }, 260);

                if (p && typeof p.then === 'function') {
                  return p.then(function() {
                    if (pendingFsTimer) { clearTimeout(pendingFsTimer); pendingFsTimer = null; }
                    if (!getNativeFsEl()) enterPseudoFullscreen(el, mode);
                  }, function() {
                    if (pendingFsTimer) { clearTimeout(pendingFsTimer); pendingFsTimer = null; }
                    return fallbackToVideoOrPseudo();
                  });
                }
                return Promise.resolve();
              }

              // Wrap Element.prototype.requestFullscreen & webkitRequestFullscreen
              try {
                var ep = window.Element && window.Element.prototype;
                if (ep && !ep.__xopFsPatched) {
                  ep.__xopFsPatched = true;
                  var origReqFs = ep.requestFullscreen;
                  var origWebkitReqFs = ep.webkitRequestFullscreen;
                  if (typeof origReqFs === 'function') {
                    ep.requestFullscreen = function() {
                      return requestFullscreenWithFallback(this, origReqFs, origWebkitReqFs, arguments);
                    };
                  }
                  if (typeof origWebkitReqFs === 'function') {
                    ep.webkitRequestFullscreen = function() {
                      return requestFullscreenWithFallback(this, origReqFs, origWebkitReqFs, arguments);
                    };
                  }
                }
              } catch(e){}

              // Wrap document.exitFullscreen & webkitExitFullscreen so players cleanly leave pseudo-fullscreen too
              try {
                var dp = window.Document && window.Document.prototype;
                if (dp && !dp.__xopExitFsPatched) {
                  dp.__xopExitFsPatched = true;
                  var origExitFs = dp.exitFullscreen;
                  var origWebkitExitFs = dp.webkitExitFullscreen;
                  if (typeof origExitFs === 'function') {
                    dp.exitFullscreen = function() {
                      if (pseudoFsEl) {
                        exitPseudoFullscreen(false);
                        return Promise.resolve();
                      }
                      return origExitFs.apply(this, arguments);
                    };
                  }
                  if (typeof origWebkitExitFs === 'function') {
                    dp.webkitExitFullscreen = function() {
                      if (pseudoFsEl) {
                        exitPseudoFullscreen(false);
                        return;
                      }
                      return origWebkitExitFs.apply(this, arguments);
                    };
                  }
                }
              } catch(e){}

              // Support legacy iOS/mobile players calling video.webkitEnterFullscreen()
              try {
                var vp = window.HTMLVideoElement && window.HTMLVideoElement.prototype;
                if (vp && !vp.__xopFsWrapped) {
                  vp.__xopFsWrapped = true;
                  var origEnter = vp.webkitEnterFullscreen;
                  vp.webkitEnterFullscreen = function() {
                    try {
                      var mode = videoOrientation(this);
                      sendHint(mode, true);
                      if (typeof this.requestFullscreen === 'function') {
                        var p = this.requestFullscreen();
                        if (p && typeof p.catch === 'function') p.catch(function(){});
                        return;
                      }
                      if (typeof this.webkitRequestFullscreen === 'function') {
                        this.webkitRequestFullscreen();
                        return;
                      }
                    } catch(e){}
                    if (typeof origEnter === 'function') {
                      return origEnter.apply(this, arguments);
                    }
                    enterPseudoFullscreen(this.parentElement || this, videoOrientation(this));
                  };
                }
              } catch(e){}
            })();
        """.trimIndent()

        // IDM-style cross-frame video sniffer: observes <video>, <source>, src assignments, and PerformanceResourceTiming.
        // Strictly skips YouTube/DRM and reports dimensions/duration/title to XopenerMediaBridge.
        val VIDEO_SNIFFER_JS: String = """
            (function(){
              if (window.__xopVideoSnifferDone) {
                if (typeof window.__xopScanVideos === 'function') window.__xopScanVideos();
                return;
              }
              if (!window.XopenerMedia) return;
              window.__xopVideoSnifferDone = true;

              var reported = new Set();
              var ytRe = /(^|\.)(youtube\.com|youtu\.be|youtube-nocookie\.com|googlevideo\.com|ytimg\.com)$/i;
              var drmRe = /(widevine|playready|fairplay|clearkey|\/drm\/|laurl|cenc|encrypted)/i;
              var mediaUrlRe = /\.(mp4|m4v|webm|mov|mkv|flv|m3u8|mpd)(\?|$|#)|[?&](mime=video|format=(mp4|hls|dash)|type=(mp4|m3u8|mpd))/i;
              var skipExtRe = /\.(ts|m4s|aac|vtt|srt|jpg|jpeg|png|webp|gif|svg|css|js|json)(\?|$|#)/i;

              function isBlockedHost() {
                try {
                  return ytRe.test((location.hostname || '').toLowerCase());
                } catch(e) { return false; }
              }

              function resolveUrl(raw) {
                try {
                  if (!raw) return '';
                  var s = String(raw).trim();
                  if (!s || s.startsWith('blob:') || s.startsWith('data:') || s.startsWith('javascript:')) return '';
                  return new URL(s, location.href).href;
                } catch(e) { return ''; }
              }

              function send(rawUrl, titleHint, w, h, dur, mime) {
                try {
                  if (isBlockedHost()) return;
                  var abs = resolveUrl(rawUrl);
                  if (!abs || reported.has(abs)) return;
                  if (abs.indexOf('http://') !== 0 && abs.indexOf('https://') !== 0) return;
                  if (drmRe.test(abs) || skipExtRe.test(abs)) return;
                  var u = new URL(abs);
                  if (ytRe.test((u.hostname || '').toLowerCase())) return;
                  reported.add(abs);
                  var safeTitle = String(titleHint || document.title || '').trim().slice(0, 90);
                  window.XopenerMedia.onVideoDetected(
                    abs,
                    safeTitle,
                    Number(w) || 0,
                    Number(h) || 0,
                    isFinite(dur) && dur > 0 ? Number(dur) : 0,
                    String(mime || '')
                  );
                } catch(e){}
              }

              function inspectVideoEl(v) {
                if (!v || v.tagName !== 'VIDEO') return;
                try {
                  var title = v.getAttribute('title') || v.getAttribute('aria-label') || v.getAttribute('data-title') || document.title || '';
                  var w = v.videoWidth || 0;
                  var h = v.videoHeight || 0;
                  var dur = v.duration || 0;
                  if (v.currentSrc) send(v.currentSrc, title, w, h, dur, '');
                  if (v.src) send(v.src, title, w, h, dur, '');
                  var sources = v.querySelectorAll('source');
                  for (var i = 0; i < sources.length; i++) {
                    var s = sources[i];
                    var sSrc = s.src || s.getAttribute('src');
                    var sLabel = s.getAttribute('label') || s.getAttribute('res') || title;
                    if (sSrc) send(sSrc, sLabel, w, h, dur, s.type || '');
                  }
                } catch(e){}
              }

              function scanResources() {
                try {
                  if (typeof performance === 'undefined' || !performance.getEntriesByType) return;
                  var entries = performance.getEntriesByType('resource');
                  var limit = Math.min(entries.length, 300);
                  for (var i = Math.max(0, entries.length - limit); i < entries.length; i++) {
                    var name = entries[i] && entries[i].name;
                    if (name && mediaUrlRe.test(name) && !skipExtRe.test(name)) {
                      send(name, document.title || '', 0, 0, 0, '');
                    }
                  }
                } catch(e){}
              }

              function scanAll() {
                if (isBlockedHost()) return;
                try {
                  var vids = document.querySelectorAll('video');
                  for (var i = 0; i < vids.length; i++) {
                    inspectVideoEl(vids[i]);
                  }
                  var sources = document.querySelectorAll('source[src]');
                  for (var j = 0; j < sources.length; j++) {
                    var s = sources[j];
                    var t = (s.type || '').toLowerCase();
                    if (t.indexOf('video/') === 0 || t.indexOf('mpegurl') !== -1 || t.indexOf('dash+xml') !== -1 || mediaUrlRe.test(s.src || '')) {
                      send(s.src, s.getAttribute('label') || document.title || '', 0, 0, 0, t);
                    }
                  }
                } catch(e){}
                scanResources();
              }

              // Hook play/loadedmetadata & direct .src assignments on <video>
              ['loadedmetadata', 'canplay', 'play', 'playing'].forEach(function(evt){
                document.addEventListener(evt, function(e){
                  if (e && e.target && e.target.tagName === 'VIDEO') {
                    inspectVideoEl(e.target);
                  }
                }, true);
              });

              try {
                var srcDesc = Object.getOwnPropertyDescriptor(HTMLMediaElement.prototype, 'src');
                if (srcDesc && srcDesc.set && srcDesc.configurable !== false) {
                  Object.defineProperty(HTMLMediaElement.prototype, 'src', {
                    configurable: true,
                    get: srcDesc.get,
                    set: function(val) {
                      try {
                        if (this && this.tagName === 'VIDEO' && val) {
                          send(val, document.title || '', this.videoWidth || 0, this.videoHeight || 0, this.duration || 0, '');
                        }
                      } catch(e){}
                      return srcDesc.set.call(this, val);
                    }
                  });
                }
              } catch(e){}

              window.__xopScanVideos = scanAll;
              try {
                var mo = new MutationObserver(function(){
                  if (window.__xopSniffTimer) return;
                  window.__xopSniffTimer = setTimeout(function(){
                    window.__xopSniffTimer = null;
                    scanAll();
                  }, 600);
                });
                mo.observe(document.documentElement || document, { childList: true, subtree: true });
              } catch(e){}
              setInterval(scanAll, 3000);
              setTimeout(scanAll, 800);
            })();
        """.trimIndent()

        // Ensures blob:, data:, and <a download> links (including cross-origin or immediately revoked blobs)
        // reliably open the native download confirmation dialog.
        val DOWNLOAD_COMPAT_JS: String = """
            (function(){
              if (window.__xopDownloadCompatDone) return;
              window.__xopDownloadCompatDone = true;
              var blobCache = new Map();
              var lastTrustedUserAt = 0;
              ['click','pointerup','touchend','keydown'].forEach(function(evt){
                window.addEventListener(evt, function(e){
                  if (e && e.isTrusted) lastTrustedUserAt = Date.now();
                }, true);
              });

              try {
                if (window.URL && typeof URL.createObjectURL === 'function' && !URL.createObjectURL.__xopWrapped) {
                  var origCreate = URL.createObjectURL.bind(URL);
                  var wrappedCreate = function(obj) {
                    var url = origCreate(obj);
                    try {
                      if (obj instanceof Blob && url && url.indexOf('blob:') === 0) {
                        blobCache.set(url, obj);
                        setTimeout(function(){ blobCache.delete(url); }, 30000);
                      }
                    } catch(e){}
                    return url;
                  };
                  wrappedCreate.__xopWrapped = true;
                  URL.createObjectURL = wrappedCreate;
                }
                if (window.URL && typeof URL.revokeObjectURL === 'function' && !URL.revokeObjectURL.__xopWrapped) {
                  var origRevoke = URL.revokeObjectURL.bind(URL);
                  var wrappedRevoke = function(url) {
                    setTimeout(function(){
                      try { origRevoke(url); } catch(e){}
                      blobCache.delete(url);
                    }, 15000);
                  };
                  wrappedRevoke.__xopWrapped = true;
                  URL.revokeObjectURL = wrappedRevoke;
                }
              } catch(e){}

              function readBlobAndSend(blob, suggestedName, fallbackMime) {
                try {
                  var fr = new FileReader();
                  fr.onloadend = function(){
                    if (fr.result && window.XopenerDownload && typeof window.XopenerDownload.saveBase64Download === 'function') {
                      window.XopenerDownload.saveBase64Download(String(fr.result), suggestedName || 'download', (blob && blob.type) || fallbackMime || 'application/octet-stream');
                    }
                  };
                  fr.onerror = function(){
                    if (window.XopenerDownload && typeof window.XopenerDownload.onDownloadError === 'function') {
                      window.XopenerDownload.onDownloadError('Dosya verisi okunamadı');
                    }
                  };
                  fr.readAsDataURL(blob);
                } catch(e){}
              }

              function forwardAnchorDownload(rawHref, suggestedName, isProgrammatic) {
                if (!rawHref || !window.XopenerDownload) return false;
                var href = String(rawHref).trim();
                var lower = href.toLowerCase();
                if (lower.indexOf('data:') === 0) {
                  if (typeof window.XopenerDownload.saveBase64Download === 'function') {
                    window.XopenerDownload.saveBase64Download(href, suggestedName || 'download', '');
                    return true;
                  }
                  return false;
                }
                if (lower.indexOf('blob:') === 0) {
                  if (typeof window.XopenerDownload.saveBase64Download !== 'function') return false;
                  var cached = blobCache.get(href);
                  if (cached) {
                    readBlobAndSend(cached, suggestedName || 'download', cached.type || '');
                    return true;
                  }
                  fetch(href).then(function(r){ return r.blob(); }).then(function(b){
                    readBlobAndSend(b, suggestedName || 'download', b.type || 'application/octet-stream');
                  }).catch(function(){
                    if (typeof window.XopenerDownload.onDownloadError === 'function') {
                      window.XopenerDownload.onDownloadError('İndirme bağlantısı süresi dolmuş veya erişilemiyor');
                    }
                  });
                  return true;
                }
                if (lower.indexOf('http://') === 0 || lower.indexOf('https://') === 0) {
                  if (isProgrammatic && (Date.now() - lastTrustedUserAt > 3500)) return false;
                  if (typeof window.XopenerDownload.requestHttpDownload === 'function') {
                    window.XopenerDownload.requestHttpDownload(href, suggestedName || '');
                    return true;
                  }
                }
                return false;
              }

              try {
                var origClick = HTMLAnchorElement.prototype.click;
                if (origClick && !origClick.__xopWrapped) {
                  var wrapped = function() {
                    try {
                      var hasDl = this.hasAttribute && this.hasAttribute('download');
                      var rawHref = this.href || this.getAttribute('href') || '';
                      if (hasDl && rawHref) {
                        var absHref = rawHref;
                        try {
                          if (!/^(blob|data|http|https):/i.test(rawHref)) absHref = new URL(rawHref, location.href).href;
                        } catch(e){}
                        var name = this.getAttribute('download') || '';
                        if (forwardAnchorDownload(absHref, name, true)) return;
                      }
                    } catch(e){}
                    return origClick.apply(this, arguments);
                  };
                  wrapped.__xopWrapped = true;
                  HTMLAnchorElement.prototype.click = wrapped;
                }
              } catch(e){}

              document.addEventListener('click', function(e){
                try {
                  var a = e.target && e.target.closest ? e.target.closest('a[download]') : null;
                  if (!a) return;
                  var rawHref = a.href || a.getAttribute('href') || '';
                  if (!rawHref) return;
                  var absHref = rawHref;
                  try {
                    if (!/^(blob|data|http|https):/i.test(rawHref)) absHref = new URL(rawHref, location.href).href;
                  } catch(err){}
                  if (forwardAnchorDownload(absHref, a.getAttribute('download') || '', false)) {
                    e.preventDefault();
                  }
                } catch(err){}
              }, true);
            })();
        """.trimIndent()

        private val DOMAIN_TOKEN_REGEX = Regex("^[a-z0-9_.-]+\\.(?:[a-z]{2,}|xn--[a-z0-9-]{2,})$")
        private val DOWNLOAD_PATH_HINT_REGEX = Regex(
            "(\\.(zip|rar|7z|pdf|apk|xapk|apks|ipa|mp4|m4v|mkv|webm|mov|mp3|m4a|aac|ogg|wav|flac|png|jpe?g|webp|gif|svg|doc|docx|xls|xlsx|ppt|pptx|csv|txt|json|xml|exe|msi|dmg|iso|tar|gz|bz2|xz|epub|mobi)(\\?|\$|#)|[/?&](download|dl=1|dl=|attachment|export|getfile|file=|force_download|download_file|rscd=|response-content-disposition|x-amz-signature|x-goog-signature)=?|/(dl|d|download|downloads|get|file|files|export|media|attachments?)/)",
            RegexOption.IGNORE_CASE
        )
        private val OAUTH_ALLOWED_HOSTS = listOf(
            "accounts.google.com",
            "oauth2.googleapis.com",
            "apis.google.com",
            "accounts.youtube.com",
            "appleid.apple.com",
            "login.microsoftonline.com",
            "login.live.com",
            "login.yahoo.com",
            "github.com",
            "discord.com",
            "auth0.com",
            "okta.com",
            "facebook.com",
            "m.facebook.com",
            "api.twitter.com",
            "x.com",
            "twitter.com",
            "steamcommunity.com",
            "twitch.tv",
            "id.twitch.tv",
            "accounts.spotify.com",
            "oauth.telegram.org",
            "login.salesforce.com"
        )

        // Exact root domains that must NEVER be turned into blanket whole-domain blocks by generic filter lists
        private val PROTECTED_ROOT_DOMAINS: HashSet<String> = hashSetOf(
            "google.com", "google.com.tr", "youtube.com", "youtu.be", "googlevideo.com", "ytimg.com",
            "gstatic.com", "googleapis.com", "ggpht.com", "googleusercontent.com",
            "cloudflare.com", "cdnjs.cloudflare.com", "challenges.cloudflare.com", "cloudflareinsights.com",
            "jsdelivr.net", "cdn.jsdelivr.net", "unpkg.com", "esm.sh",
            "github.com", "githubusercontent.com", "raw.githubusercontent.com", "githubassets.com", "gitlab.com",
            "facebook.com", "fbcdn.net", "instagram.com", "cdninstagram.com", "whatsapp.com", "whatsapp.net",
            "x.com", "twitter.com", "twimg.com", "t.co",
            "reddit.com", "redditstatic.com", "redditmedia.com", "redd.it",
            "wikipedia.org", "wikimedia.org", "wikimediafoundation.org",
            "twitch.tv", "ttvnw.net", "jtvnw.net", "spotify.com", "scdn.co",
            "apple.com", "icloud.com", "mzstatic.com",
            "microsoft.com", "live.com", "office.com", "office.net", "bing.com", "azureedge.net",
            "amazon.com", "amazonaws.com", "cloudfront.net", "akamaihd.net", "akamaized.net", "fastly.net",
            "hcaptcha.com", "recaptcha.net", "netflix.com", "nflxvideo.net",
            "discord.com", "discordapp.com", "discordapp.net", "telegram.org", "t.me",
            "tiktok.com", "tiktokcdn.com", "vimeo.com", "vimeocdn.com", "dailymotion.com",
            "jquery.com", "code.jquery.com", "bootstrapcdn.com", "fontawesome.com", "use.fontawesome.com",
            "stripe.com", "paypal.com", "paypalobjects.com", "shopify.com", "wordpress.com", "wp.com"
        )

        private val UNSUPPORTED_FILTER_MODIFIERS = arrayOf(
            "removeparam", "redirect", "redirect-rule", "csp", "permissions", "header",
            "replace", "jsonprune", "uritransform", "badfilter", "generichide", "elemhide",
            "specifichide", "genericblock", "inline-script", "inline-font", "document", "doc",
            "popup", "popunder", "method", "denyallow", "domain=", "from=", "to=",
            "~third-party", "~3p", "first-party", "1p", "strict1p", "strict3p", "webrtc",
            "empty", "mp4", "noop", "ehide", "ghide", "shide", "stylesheet", "css",
            "image", "img", "font", "media", "ping", "beacon", "object"
        )

        private fun normalizeValidDomain(raw: String?): String? {
            val d = raw?.lowercase(Locale.ROOT)?.removePrefix("*.")?.removePrefix(".")?.removePrefix("www.")?.trimEnd('.') ?: return null
            if (d.length <= 3 || !d.contains('.') || d == "localhost") return null
            return if (DOMAIN_TOKEN_REGEX.matches(d)) d else null
        }

        private fun analyzeFilterOptions(rawOptions: String?): Int {
            // Returns: 0 = safe unconditional, 1 = safe third-party only, -1 = skip (would overblock / unsupported modifier)
            if (rawOptions.isNullOrBlank()) return 0
            val lower = rawOptions.lowercase(Locale.ROOT)
            val tokens = lower.split(',').map { it.trim() }.filter { it.isNotEmpty() }
            if (tokens.isEmpty()) return 0
            var thirdPartyOnly = false
            for (tok in tokens) {
                if (tok == "third-party" || tok == "3p") {
                    thirdPartyOnly = true
                    continue
                }
                if (tok == "important" || tok == "all") continue
                if (tok == "script" || tok == "subdocument" || tok == "xmlhttprequest" || tok == "xhr") {
                    // Only safe when combined with third-party; handled after loop
                    continue
                }
                if (UNSUPPORTED_FILTER_MODIFIERS.any { tok == it || tok.startsWith(it) }) {
                    return -1
                }
                // Any unknown/negated modifier -> conservatively skip instead of breaking websites
                return -1
            }
            val hasTypeRestriction = tokens.any {
                it == "script" || it == "subdocument" || it == "xmlhttprequest" || it == "xhr"
            }
            if (hasTypeRestriction && !thirdPartyOnly) return -1
            return if (thirdPartyOnly) 1 else 0
        }

        fun parseFilterList(rawText: String, maxDomains: Int = 120_000): Set<String> {
            val result = HashSet<String>()
            val lines = rawText.lineSequence()
            for (rawLine in lines) {
                if (result.size >= maxDomains) break
                val line = rawLine.trim()
                if (line.isEmpty() || line.startsWith("#") || line.startsWith("!") || line.startsWith("[")) continue
                // Skip cosmetic, procedural, scriptlet, and HTML filter rules
                if (line.contains("##") || line.contains("#@#") || line.contains("#?#") ||
                    line.contains("#$#") || line.contains("$$") || line.contains("$@$")
                ) continue

                // Exception rules (@@||domain^) -> preserve allowlist fixes from filter authors
                if (line.startsWith("@@||")) {
                    val rest = line.removePrefix("@@||")
                    if (rest.contains('$')) continue
                    val target = rest.substringBefore('^').trimEnd('/')
                    if (target.contains('/') || target.contains('*') || target.contains(':')) continue
                    val norm = normalizeValidDomain(target) ?: continue
                    result.add("@@:$norm")
                    continue
                }
                if (line.startsWith("@@")) continue

                when {
                    // ABP / uBlock / AdGuard domain-anchored rules: ||host^, ||host^$third-party, ||host/path^
                    line.startsWith("||") -> {
                        val afterAnchor = line.removePrefix("||")
                        val dollarIdx = afterAnchor.indexOf('$')
                        val patternPart = if (dollarIdx >= 0) afterAnchor.substring(0, dollarIdx) else afterAnchor
                        val optionsPart = if (dollarIdx >= 0) afterAnchor.substring(dollarIdx + 1) else null
                        val optMode = analyzeFilterOptions(optionsPart)
                        if (optMode < 0) continue

                        // Skip wildcard or regex patterns
                        val cleanedPattern = patternPart.trimEnd('^')
                        if (cleanedPattern.contains('*') || cleanedPattern.contains('?') || cleanedPattern.startsWith('/')) continue

                        val slashIdx = cleanedPattern.indexOf('/')
                        if (slashIdx >= 0) {
                            val hostPart = cleanedPattern.substring(0, slashIdx).substringBefore('^').substringBefore(':')
                            val pathPart = cleanedPattern.substring(slashIdx).substringBefore('^').lowercase(Locale.ROOT)
                            // Only store genuine path rules (length >= 4) so we NEVER turn ||site.com/ads into blocking site.com
                            if (pathPart.length >= 4 && !pathPart.contains('^')) {
                                val norm = normalizeValidDomain(hostPart) ?: continue
                                val prefix = if (optMode == 1) "p3:" else "p:"
                                result.add("$prefix$norm$pathPart")
                            }
                            continue
                        }

                        val hostCandidate = cleanedPattern.substringBefore('^').substringBefore(':')
                        val norm = normalizeValidDomain(hostCandidate) ?: continue
                        if (PROTECTED_ROOT_DOMAINS.contains(norm)) continue
                        if (optMode == 1) {
                            result.add("3p:$norm")
                        } else {
                            result.add(norm)
                        }
                    }
                    // dnsmasq rules: address=/domain/, local=/domain/, server=/domain/
                    line.startsWith("address=/", ignoreCase = true) -> {
                        val norm = normalizeValidDomain(line.removePrefix("address=/").substringBefore('/')) ?: continue
                        if (!PROTECTED_ROOT_DOMAINS.contains(norm)) result.add(norm)
                    }
                    line.startsWith("local=/", ignoreCase = true) -> {
                        val norm = normalizeValidDomain(line.removePrefix("local=/").substringBefore('/')) ?: continue
                        if (!PROTECTED_ROOT_DOMAINS.contains(norm)) result.add(norm)
                    }
                    line.startsWith("server=/", ignoreCase = true) -> {
                        val norm = normalizeValidDomain(line.removePrefix("server=/").substringBefore('/')) ?: continue
                        if (!PROTECTED_ROOT_DOMAINS.contains(norm)) result.add(norm)
                    }
                    // Hosts file entries: 0.0.0.0 ads.example.com / 127.0.0.1 ads.example.com
                    line.startsWith("0.0.0.0 ") || line.startsWith("127.0.0.1 ") ||
                        line.startsWith("0.0.0.0\t") || line.startsWith("127.0.0.1\t") ||
                        line.startsWith("::1 ") || line.startsWith("::1\t") -> {
                        val hostToken = line.split(Regex("\\s+")).getOrNull(1)?.substringBefore('#')?.trim()
                        val norm = normalizeValidDomain(hostToken) ?: continue
                        if (!PROTECTED_ROOT_DOMAINS.contains(norm)) result.add(norm)
                    }
                    // Skip URL-prefix rules (|http://..., http://...) so we never kill the entire domain of a specific URL
                    line.startsWith("|") || line.startsWith("http://", ignoreCase = true) || line.startsWith("https://", ignoreCase = true) -> {
                        continue
                    }
                    // Wildcard domain entry (*.ads.example.com or .ads.example.com) with no path or unsafe options
                    (line.startsWith("*.") || line.startsWith(".")) && !line.contains('/') -> {
                        val dollarIdx = line.indexOf('$')
                        val patternPart = if (dollarIdx >= 0) line.substring(0, dollarIdx) else line
                        val optionsPart = if (dollarIdx >= 0) line.substring(dollarIdx + 1) else null
                        val optMode = analyzeFilterOptions(optionsPart)
                        if (optMode < 0) continue
                        val norm = normalizeValidDomain(patternPart.substringBefore('^')) ?: continue
                        if (PROTECTED_ROOT_DOMAINS.contains(norm)) continue
                        if (optMode == 1) result.add("3p:$norm") else result.add(norm)
                    }
                    // Plain bare domain lists (e.g. OISD, Hagezi plain domains)
                    else -> {
                        if (line.contains('$') || line.contains('/') || line.contains('*') || line.contains('^')) continue
                        val noComment = line.substringBefore(" #").substringBefore(" !").trim()
                        if (noComment.contains(' ')) continue
                        val norm = normalizeValidDomain(noComment) ?: continue
                        if (!PROTECTED_ROOT_DOMAINS.contains(norm)) result.add(norm)
                    }
                }
            }
            return result
        }

        private val BLOCKED_PATH_TOKENS = arrayOf(
            "/pagead/",
            "/adsbygoogle",
            "/adsid/",
            "/adserver",
            "/adservice",
            "/banner_ad",
            "/popunder",
            "/prebid",
            "/gpt/pubads",
            "/doubleclick",
            "/pixel.gif",
            "/tracking.js",
            "/analytics.js",
            "/fbevents.js"
        )

        private val BLOCKED_DOMAINS: HashSet<String> = hashSetOf(
            // Google Ads & Analytics
            "doubleclick.net",
            "googleadservices.com",
            "googlesyndication.com",
            "googletagservices.com",
            "googletagmanager.com",
            "google-analytics.com",
            "adservice.google.com",
            "pagead2.googlesyndication.com",
            "tpc.googlesyndication.com",
            "stats.g.doubleclick.net",
            "cm.g.doubleclick.net",
            "securepubads.g.doubleclick.net",
            "pubads.g.doubleclick.net",
            "admob.com",
            "2mdn.net",
            "invitemedia.com",
            "imasdk.googleapis.com",
            "fundingchoicesmessages.google.com",

            // Major Global Ad Networks & Exchanges
            "adnxs.com",
            "adsrvr.org",
            "advertising.com",
            "adform.net",
            "adroll.com",
            "adcolony.com",
            "adtech.de",
            "adtechus.com",
            "adblade.com",
            "adbutler.com",
            "adgear.com",
            "adition.com",
            "adjug.com",
            "adkernel.com",
            "admantx.com",
            "admob.co",
            "adotmob.com",
            "adriver.ru",
            "adscale.de",
            "adsensecustomsearchads.com",
            "adshuffle.com",
            "adspirit.de",
            "adsymptotic.com",
            "adtrue.com",
            "advertserve.com",
            "adzerk.net",
            "amazon-adsystem.com",
            "aax-us-east.amazon-adsystem.com",
            "aax.amazon-adsystem.com",
            "media.net",
            "contextual.media.net",
            "criteo.com",
            "criteo.net",
            "pubmatic.com",
            "rubiconproject.com",
            "openx.net",
            "casalemedia.com",
            "indexexchange.com",
            "indexww.com",
            "appnexus.com",
            "bidswitch.net",
            "bidvertiser.com",
            "smartadserver.com",
            "sovrn.com",
            "lijit.com",
            "tribalfusion.com",
            "exponential.com",
            "yieldmo.com",
            "sharethrough.com",
            "triplelift.com",
            "33across.com",
            "sonobi.com",
            "teads.tv",
            "spotxchange.com",
            "spotx.tv",
            "magnite.com",
            "turn.com",
            "rlcdn.com",
            "demdex.net",
            "everesttech.net",
            "serving-sys.com",
            "sizmek.com",
            "flashtalking.com",
            "innovid.com",
            "celtra.com",
            "zedo.com",
            "yllix.com",
            "infolinks.com",
            "buysellads.com",
            "carbonads.com",
            "carbonads.net",
            "revcontent.com",
            "mgid.com",
            "taboola.com",
            "outbrain.com",
            "zergnet.com",
            "content.ad",
            "nativo.com",
            "zemanta.com",
            "plista.com",
            "ligatus.com",
            "vidoomy.com",
            "anyclip.com",
            "gumgum.com",
            "kargo.com",
            "undertone.com",
            "yieldlab.net",
            "improvedigital.com",
            "loopme.me",
            "smaato.net",
            "mopub.com",
            "unityads.unity3d.com",
            "applovin.com",
            "chartboost.com",
            "ironsrc.com",
            "vungle.com",
            "inmobi.com",
            "tapjoy.com",
            "fyber.com",

            // Pop-under / Adult / Aggressive Ad Networks
            "popads.net",
            "popcash.net",
            "propellerads.com",
            "propellerclick.com",
            "exoclick.com",
            "exosrv.com",
            "juicyads.com",
            "trafficjunky.net",
            "trafficjunky.com",
            "trafficstars.com",
            "trafficfactory.biz",
            "trafficholder.com",
            "ero-advertising.com",
            "plugrush.com",
            "adsterra.com",
            "adsterratools.com",
            "highperformanceformat.com",
            "highcpmgate.com",
            "effectivegatecpm.com",
            "profitableratecpm.com",
            "clickadu.com",
            "clickaine.com",
            "hilltopads.net",
            "hilltopads.com",
            "monetag.com",
            "onclkds.com",
            "onclickads.net",
            "onclickmax.com",
            "richads.com",
            "richpush.co",
            "galaksion.com",
            "rollerads.com",
            "evadav.com",
            "admaven.com",
            "ad-maven.com",
            "popmyads.com",
            "pops.one",
            "adxpansion.com",
            "realsrv.com",
            "tsyndicate.com",
            "syndication.realsrv.com",
            "syndication.exdynsrv.com",
            "syndication.exosrv.com",
            "exdynsrv.com",
            "a.exdynsrv.com",
            "bidgear.com",
            "acscdn.com",
            "a-ads.com",
            "mellowads.com",
            "coinzilla.com",
            "bmcdn.com",
            "pemsrv.com",
            "magsrv.com",
            "w55c.net",
            "redirectvoluum.com",
            "voluumtrk.com",
            "bemobtrcks.com",
            "alexametrics.com",
            "shorte.st",
            "adf.ly",
            "linkvertise.com",
            "ouo.io",
            "bc.vc",
            "shrinkme.io",

            // Social & Cross-Site Trackers / Telemetry
            "connect.facebook.net",
            "an.facebook.com",
            "pixel.facebook.com",
            "analytics.tiktok.com",
            "ads.tiktok.com",
            "ads-api.twitter.com",
            "static.ads-twitter.com",
            "analytics.twitter.com",
            "ads.linkedin.com",
            "snap.licdn.com",
            "ct.pinterest.com",
            "ads.pinterest.com",
            "tr.snapchat.com",
            "sc-static.net",
            "ads.reddit.com",
            "events.redditmedia.com",
            "bat.bing.com",
            "ads.yahoo.com",
            "analytics.yahoo.com",
            "scorecardresearch.com",
            "quantserve.com",
            "quantcount.com",
            "hotjar.com",
            "static.hotjar.com",
            "fullstory.com",
            "mixpanel.com",
            "amplitude.com",
            "segment.io",
            "segment.com",
            "cdn.segment.com",
            "heapanalytics.com",
            "crazyegg.com",
            "mouseflow.com",
            "luckyorange.com",
            "clarity.ms",
            "browser.sentry-cdn.com",
            "mc.yandex.ru",
            "an.yandex.ru",
            "ad.mail.ru",
            "top-fwz1.mail.ru",
            "branch.io",
            "appsflyer.com",
            "adjust.com",
            "chartbeat.com",
            "chartbeat.net",
            "newrelic.com",
            "nr-data.net",
            "omtrdc.net",
            "2o7.net",
            "bluekai.com",
            "krxd.net",
            "lotame.com",
            "crwdcntrl.net",
            "exelator.com",
            "tapad.com",
            "mathtag.com",
            "mediamath.com",
            "agkn.com",
            "eyeota.net",
            "addthis.com",
            "sharethis.com",
            "outbrainimg.com",
            "onesignal.com",
            "pushengage.com",
            "pushcrew.com",
            "izooto.com",
            "intercom.io",
            "doubleverify.com",
            "moatads.com",
            "adsafeprotected.com",
            "iasds01.com",
            "permutive.com",
            "liveintent.com",
            "liadm.com",
            "id5-sync.com",
            "prebid.org",

            // Regional & Turkish Ad Networks
            "reklamstore.com",
            "admatic.com.tr",
            "adhood.com",
            "virgul.com",
            "medyanet.com",
            "gemius.pl",
            "hit.gemius.pl",
            "tr.hit.gemius.pl",
            "adserver.medyanet.com.tr",
            "s.turkmedia.com",
            "reklam.hurriyet.com.tr",
            "ad.donanimhaber.com",
            "rek.mynet.com",
            "ad.mynet.com",
            "ad.sozcu.com.tr",
            "banner.webtekno.com",
            "t.visilabs.net",
            "om.visilabs.net",
            "euromsg.net",
            "useinsider.com",
            "api.useinsider.com",
            "ad.haberler.com",
            "r.haberler.com",
            "reklamup.com",
            "adspack.net",
            "adx.com.tr",
            "adhouse.com.tr",

            // Crypto Miners & Malvertising
            "coinhive.com",
            "coin-hive.com",
            "jsecoin.com",
            "cryptoloot.pro",
            "minero.cc",
            "webmine.pro",
            "authedmine.com"
        )
    }
}
