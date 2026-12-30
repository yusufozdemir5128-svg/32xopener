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

    @Volatile
    var customBlockedDomains: Set<String> = emptySet()

    fun getTotalBlocked(): Long = totalBlocked.get()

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

        // Check exact host and all parent domains (host is already lowercased)
        if (isDomainBlockedNormalized(host)) {
            recordBlock(tabId, host)
            return true
        }

        // Fast third-party ad/tracker path heuristic
        val isThirdParty = normalizedPageHost != null &&
            host != normalizedPageHost &&
            !host.endsWith(".$normalizedPageHost")
        if (isThirdParty) {
            val pathAndQuery = (requestUri.encodedPath ?: "").lowercase(Locale.ROOT)
            if (isBlockedPath(pathAndQuery)) {
                recordBlock(tabId, host)
                return true
            }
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

    private fun isDomainBlockedNormalized(lowerHost: String): Boolean {
        var host = lowerHost.trimEnd('.')
        val custom = customBlockedDomains
        while (host.isNotEmpty()) {
            if (BLOCKED_DOMAINS.contains(host) || custom.contains(host)) return true
            val dot = host.indexOf('.')
            if (dot < 0 || dot == host.lastIndex) break
            host = host.substring(dot + 1)
        }
        return false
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
              const dlRe = /(\.(zip|rar|7z|pdf|apk|mp4|m4v|mkv|webm|mov|mp3|wav|flac|png|jpe?g|webp|gif|doc|docx|xls|xlsx|ppt|pptx|csv|txt|exe|dmg|iso)(\?|$|#)|[/?&](download|dl=1|dl=|attachment|export|getfile|file=|force_download)=?|\/(dl|download|downloads|get|file|export|media|cdn)\/)/i;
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
                  const recentClick = (Date.now() - lastTrustedClickAt) < 1500;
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

        // Bridges ONLY real hardware mouse clicks (pointerType === 'mouse') to touch-only web UI handlers.
        // Strictly ignores touchscreen/pen taps so video players never get double-fired (pause then immediate resume).
        val MOUSE_COMPAT_JS: String = """
            (function(){
              if (window.__xopMouseCompat) return;
              window.__xopMouseCompat = true;

              var touchEls = new WeakSet();
              var clickPointerEls = new WeakSet();
              var downX = 0, downY = 0, downTarget = null;
              var lastRealTouchAt = 0;
              var isMousePointer = false;
              var isSynthesizing = false;
              var isButtonDown = false;
              var lastButtonActionAt = 0;
              var touchEvents = { touchstart: 1, touchend: 1, touchcancel: 1 };
              var clickMousePointerEvents = { click: 1, mousedown: 1, mouseup: 1, pointerdown: 1, pointerup: 1 };
              var nativeInteractiveTags = { VIDEO: 1, AUDIO: 1, INPUT: 1, TEXTAREA: 1, SELECT: 1, BUTTON: 1, A: 1, OPTION: 1, LABEL: 1 };
              var PLAYER_CONTAINER_SELECTOR =
                '.video-js, .jwplayer, .plyr, .flowplayer, .fp-player, .fluid_video_wrapper, .clappr-player, [class*="player"], [id*="player"], [class*="video-wrap"], [class*="video-container"]';
              var INTERACTIVE_CONTROL_SELECTOR =
                'button, a, input, select, textarea, option, label, ' +
                '[role="button"], [role="menuitem"], [role="menuitemradio"], [role="menuitemcheckbox"], ' +
                '[role="option"], [role="slider"], [role="tab"], [role="checkbox"], [role="switch"], ' +
                '[tabindex], [data-action], [data-quality], [data-level], [data-resolution], ' +
                '.vjs-control, .vjs-menu, .vjs-menu-item, .plyr__control, .plyr__menu, ' +
                '.jw-icon, .jw-settings-menu, .jw-option, .jw-reset-text, ' +
                '[class*="control"], [class*="menu"], [class*="quality"], [class*="option"], ' +
                '[class*="setting"], [class*="volume"], [class*="mute"], [class*="seek"], ' +
                '[class*="skip"], [class*="forward"], [class*="rewind"], [class*="btn"], [class*="button"]';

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
                  return !!node.closest(PLAYER_CONTAINER_SELECTOR) || node.tagName === 'VIDEO';
                } catch(e) {
                  return false;
                }
              }

              function isInteractiveControl(node) {
                if (!node || !(node instanceof Element)) return false;
                if (nativeInteractiveTags[node.tagName] && node.tagName !== 'VIDEO') return true;
                try {
                  if (node.closest && node.closest(INTERACTIVE_CONTROL_SELECTOR)) {
                    // Exclude the player container itself if it just happens to match a broad class name
                    var matched = node.closest(INTERACTIVE_CONTROL_SELECTOR);
                    if (matched && matched.querySelector && matched.querySelector('video') &&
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

              function isTouchOnlyNode(el) {
                if (!el || !(el instanceof Element)) return false;
                if (nativeInteractiveTags[el.tagName]) return false;
                if (isInteractiveControl(el)) return false;
                var hasTouch = touchEls.has(el) ||
                  typeof el.ontouchstart === 'function' ||
                  typeof el.ontouchend === 'function';
                if (!hasTouch) return false;
                var hasClickOrPointer = clickPointerEls.has(el) ||
                  typeof el.onclick === 'function' ||
                  typeof el.onmousedown === 'function' ||
                  typeof el.onmouseup === 'function' ||
                  typeof el.onpointerdown === 'function' ||
                  typeof el.onpointerup === 'function';
                return !hasClickOrPointer;
              }

              function findTouchOnlyTarget(node) {
                if (!node || isInsideVideoPlayer(node) || isInteractiveControl(node)) return null;
                var cur = node;
                var depth = 0;
                while (cur && depth < 5 && cur !== document.body && cur !== document.documentElement) {
                  if (nativeInteractiveTags[cur.tagName]) return null;
                  if (isInsideVideoPlayer(cur) || isInteractiveControl(cur)) return null;
                  if (isTouchOnlyNode(cur)) return cur;
                  cur = cur.parentElement;
                  depth++;
                }
                return null;
              }

              function dispatchSyntheticTouch(target, type, evt) {
                try {
                  if (typeof Touch === 'function' && typeof TouchEvent === 'function') {
                    var touch = new Touch({
                      identifier: Date.now() & 0x7fffffff,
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

              document.addEventListener('touchstart', function() {
                if (!isSynthesizing) lastRealTouchAt = Date.now();
              }, true);
              document.addEventListener('touchend', function() {
                if (!isSynthesizing) lastRealTouchAt = Date.now();
              }, true);

              document.addEventListener('mousedown', function(e) {
                if (!e.isTrusted) return;
                isButtonDown = true;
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
                  lastRealTouchAt = Date.now();
                  return;
                }
                if (e.button !== 0) return;
                // Extra guard: if a real touch happened recently, ignore compat pointer/mouse events
                if (Date.now() - lastRealTouchAt < 1000) {
                  isMousePointer = false;
                  return;
                }
                isMousePointer = true;
                downX = e.clientX;
                downY = e.clientY;
                downTarget = e.target;
              }, true);

              // Hardware mouse cursor visibility, matchMedia(hover/pointer), and gentle video-control wake
              var cursorStyleAdded = false;
              var lastHoverWakeAt = 0;
              var lastHoverX = -1;
              var lastHoverY = -1;
              var lastHoveredPlayer = null;
              var mouseActive = !!window.__xopHasMouse;
              var mqWatchers = [];
              var hoverRe = /\(\s*(any-)?hover\s*:\s*hover\s*\)|\(\s*(any-)?pointer\s*:\s*fine\s*\)/i;
              var noHoverRe = /\(\s*(any-)?hover\s*:\s*none\s*\)|\(\s*(any-)?pointer\s*:\s*coarse\s*\)/i;

              function notifyMouseMediaQueries() {
                for (var i = 0; i < mqWatchers.length; i++) {
                  try {
                    var item = mqWatchers[i];
                    var nextVal = item.wantTrue ? true : false;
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
                    var entry = { query: q, wantTrue: isHoverQuery, last: mql.matches, listeners: [] };
                    mqWatchers.push(entry);
                    var proxy = {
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
                    return proxy;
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
                    'html.__xop_mouse_active [class*="video-js"],' +
                    'html.__xop_mouse_active .plyr,' +
                    'html.__xop_mouse_active .jwplayer' +
                    '{ cursor: auto !important; }' +
                    'html.__xop_mouse_active video:hover::-webkit-media-controls { opacity: 1; }';
                  (document.head || document.documentElement).appendChild(st);
                } catch(e){}
              }

              function clearCursorNoneUpwards(el) {
                var cur = el;
                var d = 0;
                while (cur && d < 6 && cur !== document.documentElement) {
                  try {
                    if (cur.style && cur.style.cursor === 'none') {
                      cur.style.cursor = 'auto';
                    }
                  } catch(e){}
                  cur = cur.parentElement;
                  d++;
                }
              }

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
                  if (container.classList.contains('plyr--hide-controls')) {
                    container.classList.remove('plyr--hide-controls');
                  }
                  if (container.classList.contains('controls-hidden')) {
                    container.classList.remove('controls-hidden');
                  }
                  if (container.classList.contains('user-inactive')) {
                    container.classList.remove('user-inactive');
                    container.classList.add('user-active');
                  }
                  if (container.classList.contains('is-inactive')) {
                    container.classList.remove('is-inactive');
                    container.classList.add('is-active');
                  }
                } catch(e){}
              }

              function dispatchGentleMouseMove(target, win, cx, cy, dx, dy) {
                if (!target || typeof target.dispatchEvent !== 'function') return;
                try {
                  target.dispatchEvent(new MouseEvent('mousemove', {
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
                    buttons: 0
                  }));
                } catch(e){}
              }

              function findPlayerAndVideo(doc, el, cx, cy) {
                var playerContainer = (el && el.closest) ? el.closest(PLAYER_CONTAINER_SELECTOR) : null;
                var videoEl = (el && el.tagName === 'VIDEO') ? el :
                  (el && el.closest && el.closest('video')) ||
                  (playerContainer && playerContainer.querySelector ? playerContainer.querySelector('video') : null);

                if (!videoEl && !playerContainer && doc && doc.querySelectorAll) {
                  var allVids = doc.querySelectorAll('video');
                  for (var i = 0; i < allVids.length; i++) {
                    var vr = allVids[i].getBoundingClientRect();
                    if (vr.width >= 80 && vr.height >= 60 &&
                        cx >= vr.left && cx <= vr.right && cy >= vr.top && cy <= vr.bottom) {
                      videoEl = allVids[i];
                      playerContainer = videoEl.parentElement;
                      break;
                    }
                  }
                }
                return { playerContainer: playerContainer, videoEl: videoEl };
              }

              function wakeAtNormalizedPoint(nx, ny) {
                if (isSynthesizing || isButtonDown) return;
                var now = Date.now();
                if (now - lastButtonActionAt < 250) return;
                if (now - lastHoverWakeAt < 120) return;
                lastHoverWakeAt = now;
                ensureMouseCursorVisible();

                var doc = document;
                var win = window;
                var vv = win.visualViewport;
                var w = (vv && vv.width) ? vv.width : (win.innerWidth || doc.documentElement.clientWidth || 1);
                var h = (vv && vv.height) ? vv.height : (win.innerHeight || doc.documentElement.clientHeight || 1);
                var cx = Math.max(0, Math.min(w - 1, nx * w));
                var cy = Math.max(0, Math.min(h - 1, ny * h));
                var dx = (lastHoverX >= 0) ? (cx - lastHoverX) : 2;
                var dy = (lastHoverY >= 0) ? (cy - lastHoverY) : 0;
                if (dx === 0 && dy === 0) dx = 1;
                lastHoverX = cx;
                lastHoverY = cy;

                isSynthesizing = true;
                try {
                  var el = doc.elementFromPoint(cx, cy);
                  var hops = 0;
                  while (el && hops < 8) {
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

                  if (!el) return;
                  clearCursorNoneUpwards(el);

                  var found = findPlayerAndVideo(doc, el, cx, cy);
                  var playerContainer = found.playerContainer;
                  var videoEl = found.videoEl;

                  if (playerContainer || videoEl) {
                    if (playerContainer) {
                      clearCursorNoneUpwards(playerContainer);
                      wakePlayerClasses(playerContainer);
                      lastHoveredPlayer = playerContainer;
                    }
                    if (videoEl) {
                      clearCursorNoneUpwards(videoEl);
                      if (videoEl.parentElement) wakePlayerClasses(videoEl.parentElement);
                    }
                    // Never synthesize move events directly over buttons/menus/options so active clicks & popups stay intact
                    if (!isInteractiveControl(el)) {
                      var moveTarget = playerContainer || videoEl;
                      if (moveTarget) {
                        dispatchGentleMouseMove(moveTarget, win, cx, cy, dx, dy);
                      }
                    }
                  } else if (lastHoveredPlayer) {
                    lastHoveredPlayer = null;
                  }
                } catch(e){} finally {
                  isSynthesizing = false;
                }
              }

              window.__xopNativeHover = wakeAtNormalizedPoint;
              window.__xopSetMousePresent = function(present) {
                if (present) ensureMouseCursorVisible();
              };

              window.addEventListener('message', function(ev) {
                try {
                  var d = ev && ev.data;
                  if (d && d.__xopHover === true && typeof d.nx === 'number' && typeof d.ny === 'number') {
                    wakeAtNormalizedPoint(d.nx, d.ny);
                  }
                } catch(e){}
              }, false);

              function wakeHoveredVideoControls(e) {
                if (!e || !e.isTrusted || isSynthesizing || isButtonDown) return;
                if (e.buttons && e.buttons !== 0) return;
                if (e.pointerType === 'touch' || e.pointerType === 'pen') return;
                if (e.sourceCapabilities && e.sourceCapabilities.firesTouchEvents) return;
                var w = window.innerWidth || 1;
                var h = window.innerHeight || 1;
                wakeAtNormalizedPoint(e.clientX / w, e.clientY / h);
              }

              document.addEventListener('mousemove', wakeHoveredVideoControls, true);

              document.addEventListener('pointerup', function(e) {
                if (!e.isTrusted) return;
                isButtonDown = false;
                lastButtonActionAt = Date.now();
                if (e.button !== 0 || e.pointerType !== 'mouse' || !isMousePointer) return;
                isMousePointer = false;
                if (Date.now() - lastRealTouchAt < 1000) return;
                if (e.sourceCapabilities && e.sourceCapabilities.firesTouchEvents) return;
                var dx = Math.abs(e.clientX - downX);
                var dy = Math.abs(e.clientY - downY);
                if (dx > 8 || dy > 8) return;
                var target = e.target || downTarget;
                if (!target) return;

                // Clicking directly on a <video> or bare player backdrop gently wakes hidden controls without double-clicking buttons
                if (isInsideVideoPlayer(target)) {
                  if (!isInteractiveControl(target)) {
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
                          dispatchGentleMouseMove(pc, window, cx, cy, 2, 0);
                        }
                        if (vid) {
                          clearCursorNoneUpwards(vid);
                          if (vid.parentElement) wakePlayerClasses(vid.parentElement);
                          if (vid !== pc) dispatchGentleMouseMove(vid, window, cx, cy, 2, 0);
                        }
                      } finally {
                        isSynthesizing = false;
                      }
                    }, 0);
                  }
                  return;
                }

                var touchTarget = findTouchOnlyTarget(target);
                if (!touchTarget) return;

                var clickHandled = false;
                var onClickCheck = function(ce) {
                  if (ce && ce.defaultPrevented) clickHandled = true;
                };
                document.addEventListener('click', onClickCheck, true);
                var snapshot = {
                  clientX: e.clientX, clientY: e.clientY,
                  pageX: e.pageX, pageY: e.pageY,
                  screenX: e.screenX, screenY: e.screenY
                };
                setTimeout(function() {
                  document.removeEventListener('click', onClickCheck, true);
                  if (clickHandled || (Date.now() - lastRealTouchAt < 1000)) return;
                  isSynthesizing = true;
                  try {
                    dispatchSyntheticTouch(touchTarget, 'touchstart', snapshot);
                    dispatchSyntheticTouch(touchTarget, 'touchend', snapshot);
                  } finally {
                    isSynthesizing = false;
                  }
                }, 0);
              }, true);
            })();
        """.trimIndent()

        // Cross-frame fullscreen & landscape orientation bridge (supports cross-origin video iframes,
        // screen.orientation.lock(), webkitEnterFullscreen(), and automatic video aspect-ratio detection)
        val FULLSCREEN_ORIENTATION_JS: String = """
            (function(){
              if (window.__xopFullscreenBridge) return;
              window.__xopFullscreenBridge = true;

              var watchedVideo = null;

              function sendHint(mode, active) {
                try {
                  if (window.XopenerFullscreen && typeof window.XopenerFullscreen.setOrientation === 'function') {
                    window.XopenerFullscreen.setOrientation(String(mode || 'auto'), !!active);
                  }
                } catch(e){}
              }

              function normalizeLockMode(raw) {
                var s = String(raw || '').toLowerCase();
                if (s.indexOf('landscape') !== -1) return 'landscape';
                if (s.indexOf('portrait') !== -1) return 'portrait';
                return 'auto';
              }

              function pickBestVideo(root) {
                var scope = root || document;
                if (scope.tagName === 'VIDEO') return scope;
                var videos = [];
                try {
                  if (scope.querySelectorAll) {
                    videos = scope.querySelectorAll('video');
                  }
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

              function onVideoMetrics() {
                var fsEl = document.fullscreenElement || document.webkitFullscreenElement;
                if (!fsEl || !watchedVideo) return;
                var mode = videoOrientation(watchedVideo);
                if (mode !== 'auto') sendHint(mode, true);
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

              function probeVideoOrientation(fromFullscreen) {
                var fsEl = document.fullscreenElement || document.webkitFullscreenElement;
                var v = pickBestVideo(fsEl || document);
                if (v && v !== watchedVideo) {
                  clearWatchedVideo();
                  watchedVideo = v;
                  try {
                    v.addEventListener('loadedmetadata', onVideoMetrics);
                    v.addEventListener('resize', onVideoMetrics);
                  } catch(e){}
                }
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
                var fsEl = document.fullscreenElement || document.webkitFullscreenElement;
                if (fsEl) {
                  probeVideoOrientation(true);
                } else {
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

        // Ensures programmatic <a download> clicks on blob:/data: links reach XopenerDownloadBridge reliably
        val DOWNLOAD_COMPAT_JS: String = """
            (function(){
              if (window.__xopDownloadCompatDone) return;
              window.__xopDownloadCompatDone = true;
              function forwardBlobOrData(href, suggestedName) {
                if (!href || !window.XopenerDownload || typeof window.XopenerDownload.saveBase64Download !== 'function') return false;
                var lower = String(href).toLowerCase();
                if (lower.indexOf('data:') === 0) {
                  window.XopenerDownload.saveBase64Download(String(href), suggestedName || 'download', '');
                  return true;
                }
                if (lower.indexOf('blob:') === 0) {
                  fetch(href).then(function(r){ return r.blob(); }).then(function(b){
                    var fr = new FileReader();
                    fr.onloadend = function(){
                      if (fr.result && window.XopenerDownload) {
                        window.XopenerDownload.saveBase64Download(String(fr.result), suggestedName || 'download', b.type || 'application/octet-stream');
                      }
                    };
                    fr.readAsDataURL(b);
                  }).catch(function(){});
                  return true;
                }
                return false;
              }
              try {
                var origClick = HTMLAnchorElement.prototype.click;
                if (origClick && !origClick.__xopWrapped) {
                  var wrapped = function() {
                    try {
                      var hasDl = this.hasAttribute && this.hasAttribute('download');
                      var href = this.href || this.getAttribute('href') || '';
                      if (hasDl && (href.indexOf('blob:') === 0 || href.indexOf('data:') === 0)) {
                        var name = this.getAttribute('download') || '';
                        if (forwardBlobOrData(href, name)) return;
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
                  var href = a.href || a.getAttribute('href') || '';
                  if (href.indexOf('blob:') === 0 || href.indexOf('data:') === 0) {
                    if (forwardBlobOrData(href, a.getAttribute('download') || '')) {
                      e.preventDefault();
                    }
                  }
                } catch(err){}
              }, true);
            })();
        """.trimIndent()

        private val DOMAIN_TOKEN_REGEX = Regex("^[a-z0-9.-]+\\.[a-z]{2,}$")
        private val DOWNLOAD_PATH_HINT_REGEX = Regex(
            "(\\.(zip|rar|7z|pdf|apk|mp4|m4v|mkv|webm|mov|mp3|wav|flac|png|jpe?g|webp|gif|doc|docx|xls|xlsx|ppt|pptx|csv|txt|exe|dmg|iso)(\\?|\$|#)|[/?&](download|dl=1|dl=|attachment|export|getfile|file=|force_download)=?|/(dl|download|downloads|get|file|export|media)/)",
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

        fun parseFilterList(rawText: String, maxDomains: Int = 85_000): Set<String> {
            val result = HashSet<String>()
            val lines = rawText.lineSequence()
            for (rawLine in lines) {
                if (result.size >= maxDomains) break
                val line = rawLine.trim()
                if (line.isEmpty() || line.startsWith("#") || line.startsWith("!") || line.startsWith("[")) continue
                if (line.startsWith("@@") || line.contains("##") || line.contains("#@#")) continue

                val candidate: String? = when {
                    line.startsWith("||") -> {
                        val cleaned = line.removePrefix("||")
                            .substringBefore('^')
                            .substringBefore('$')
                            .substringBefore('/')
                            .trim()
                        cleaned
                    }
                    line.startsWith("0.0.0.0 ") || line.startsWith("127.0.0.1 ") || line.startsWith("0.0.0.0\t") || line.startsWith("127.0.0.1\t") -> {
                        line.split(Regex("\\s+")).getOrNull(1)?.substringBefore('#')?.trim()
                    }
                    else -> {
                        if (!line.contains('/') && !line.contains('*') && !line.contains(' ')) line else null
                    }
                }
                val normalized = candidate?.lowercase(Locale.ROOT)?.removePrefix("www.")?.trimEnd('.') ?: continue
                if (normalized.length > 3 &&
                    normalized != "localhost" &&
                    DOMAIN_TOKEN_REGEX.matches(normalized)
                ) {
                    result.add(normalized)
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
