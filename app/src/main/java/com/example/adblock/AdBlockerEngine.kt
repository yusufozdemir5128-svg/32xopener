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
        // Aggressive pop-up guard: block JS-triggered cross-origin pop-ups/pop-unders
        if (isFromJsWindowOpen && normalizedPageHost != null) {
            val isSameSite = host == normalizedPageHost || host.endsWith(".$normalizedPageHost")
            if (!isSameSite) return true
        }
        return false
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
        val POPUP_GUARD_JS: String = """
            (function(){
              if(window.__xopPopupGuardDone) return;
              window.__xopPopupGuardDone = true;
              const origOpen = window.open;
              window.open = function(url, name, specs){
                try {
                  if (!url || String(url).trim() === '' || String(url).toLowerCase() === 'about:blank') {
                    return null;
                  }
                  const target = new URL(String(url), location.href);
                  const curHost = (location.hostname || '').replace(/^www\./, '').toLowerCase();
                  const tgtHost = (target.hostname || '').replace(/^www\./, '').toLowerCase();
                  const sameSite = tgtHost === curHost || tgtHost.endsWith('.' + curHost);
                  if (!sameSite) {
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

        // Bridges hardware mouse clicks to touch-only web UI handlers (elements listening to touchstart/touchend without click/mouse/pointer)
        val MOUSE_COMPAT_JS: String = """
            (function(){
              if (window.__xopMouseCompat) return;
              window.__xopMouseCompat = true;

              var touchEls = new WeakSet();
              var clickPointerEls = new WeakSet();
              var downX = 0, downY = 0, downTarget = null, sawRealTouch = false, isSynthesizing = false;
              var touchEvents = { touchstart: 1, touchend: 1, touchcancel: 1 };
              var clickMousePointerEvents = { click: 1, mousedown: 1, mouseup: 1, pointerdown: 1, pointerup: 1 };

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

              function isTouchOnlyNode(el) {
                if (!el || !(el instanceof Element)) return false;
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
                var cur = node;
                var depth = 0;
                while (cur && depth < 6 && cur !== document.body && cur !== document.documentElement) {
                  if (isTouchOnlyNode(cur)) return cur;
                  cur = cur.parentElement;
                  depth++;
                }
                return null;
              }

              function dispatchSyntheticTouch(target, type, mouseEvt) {
                try {
                  var touch;
                  if (typeof Touch === 'function' && typeof TouchEvent === 'function') {
                    touch = new Touch({
                      identifier: Date.now() & 0x7fffffff,
                      target: target,
                      clientX: mouseEvt.clientX,
                      clientY: mouseEvt.clientY,
                      pageX: mouseEvt.pageX,
                      pageY: mouseEvt.pageY,
                      screenX: mouseEvt.screenX,
                      screenY: mouseEvt.screenY,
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
                  } else {
                    var ev = document.createEvent('Event');
                    ev.initEvent(type, true, true);
                    var pt = {
                      identifier: 1,
                      target: target,
                      clientX: mouseEvt.clientX,
                      clientY: mouseEvt.clientY,
                      pageX: mouseEvt.pageX,
                      pageY: mouseEvt.pageY,
                      screenX: mouseEvt.screenX,
                      screenY: mouseEvt.screenY
                    };
                    ev.touches = type === 'touchend' ? [] : [pt];
                    ev.targetTouches = type === 'touchend' ? [] : [pt];
                    ev.changedTouches = [pt];
                    target.dispatchEvent(ev);
                  }
                } catch(e){}
              }

              document.addEventListener('touchstart', function() {
                if (!isSynthesizing) sawRealTouch = true;
              }, true);

              document.addEventListener('mousedown', function(e) {
                if (!e.isTrusted || e.button !== 0) return;
                sawRealTouch = false;
                downX = e.clientX;
                downY = e.clientY;
                downTarget = e.target;
              }, true);

              document.addEventListener('mouseup', function(e) {
                if (!e.isTrusted || e.button !== 0 || sawRealTouch) return;
                var dx = Math.abs(e.clientX - downX);
                var dy = Math.abs(e.clientY - downY);
                if (dx > 12 || dy > 12) return;
                var target = e.target || downTarget;
                var touchTarget = findTouchOnlyTarget(target);
                if (!touchTarget) return;

                var clickPrevented = false;
                var onClickCheck = function(ce) {
                  if (ce && ce.defaultPrevented) clickPrevented = true;
                };
                document.addEventListener('click', onClickCheck, true);
                var snapshot = {
                  clientX: e.clientX, clientY: e.clientY,
                  pageX: e.pageX, pageY: e.pageY,
                  screenX: e.screenX, screenY: e.screenY
                };
                setTimeout(function() {
                  document.removeEventListener('click', onClickCheck, true);
                  if (clickPrevented || sawRealTouch) return;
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

        private val DOMAIN_TOKEN_REGEX = Regex("^[a-z0-9.-]+\\.[a-z]{2,}$")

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
