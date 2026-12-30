package com.example.ui.browser

import android.annotation.SuppressLint
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.os.Message
import android.view.InputDevice
import android.view.MotionEvent
import android.webkit.CookieManager
import android.webkit.DownloadListener
import android.webkit.JavascriptInterface
import android.webkit.RenderProcessGoneDetail
import android.webkit.SslErrorHandler
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.net.http.SslError
import android.widget.ProgressBar
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import com.example.adblock.AdBlockerEngine
import com.example.data.BrowserTab
import com.example.data.XOPENER_ASSET_HOST
import com.example.data.XOPENER_HOME_URL
import com.example.data.XOPENER_ORIGIN
import com.example.downloads.MediaStreamDetector
import java.io.IOException
import java.util.Locale

class XopenerNativeBridge(
    private val webView: WebView,
    private val viewModel: BrowserViewModel
) {
    private fun isTrustedOrigin(): Boolean {
        var currentUrl: String? = null
        val latch = java.util.concurrent.CountDownLatch(1)
        webView.post {
            currentUrl = webView.url
            latch.countDown()
        }
        runCatching { latch.await(150, java.util.concurrent.TimeUnit.MILLISECONDS) }
        return currentUrl?.startsWith(XOPENER_ORIGIN) == true
    }

    @JavascriptInterface
    fun onXopenerReady() {
        webView.post {
            if (webView.url?.startsWith(XOPENER_ORIGIN) == true) {
                viewModel.onXopenerReady()
            }
        }
    }

    @JavascriptInterface
    fun onDataChanged(plainText: String, encrypted: Boolean) {
        webView.post {
            if (webView.url?.startsWith(XOPENER_ORIGIN) == true) {
                viewModel.onXopenerDataChanged(plainText, encrypted)
            }
        }
    }

    @JavascriptInterface
    fun syncNow(plainText: String, encrypted: Boolean): String {
        if (!isTrustedOrigin()) return "denied"
        return viewModel.onXopenerSyncNow(plainText, encrypted)
    }

    @JavascriptInterface
    fun openTxtPicker() {
        webView.post {
            if (webView.url?.startsWith(XOPENER_ORIGIN) == true) {
                viewModel.requestOpenTxtPicker()
            }
        }
    }

    @JavascriptInterface
    fun createTxtFile(plainText: String, encrypted: Boolean) {
        webView.post {
            if (webView.url?.startsWith(XOPENER_ORIGIN) == true) {
                viewModel.requestCreateTxtFile(plainText, encrypted)
            }
        }
    }

    @JavascriptInterface
    fun saveAsNewFile(plainText: String, encrypted: Boolean) {
        webView.post {
            if (webView.url?.startsWith(XOPENER_ORIGIN) == true) {
                viewModel.requestSaveCopy(plainText, encrypted)
            }
        }
    }

    @JavascriptInterface
    fun onEncryptionChanged(encrypted: Boolean) {
        webView.post {
            if (webView.url?.startsWith(XOPENER_ORIGIN) == true) {
                viewModel.onXopenerEncryptionChanged(encrypted)
            }
        }
    }

    @JavascriptInterface
    fun openLinkInNewTab(url: String) {
        webView.post {
            if (webView.url?.startsWith(XOPENER_ORIGIN) == true) {
                val lower = url.trim().lowercase(Locale.ROOT)
                if (lower.startsWith("http://") || lower.startsWith("https://")) {
                    viewModel.openNewTab(url.trim(), makeActive = true)
                }
            }
        }
    }

    @JavascriptInterface
    fun clearMemory(): String {
        if (!isTrustedOrigin()) return "denied"
        viewModel.onXopenerClearMemory()
        return "ok"
    }
}

class XopenerAudioBridge(
    private val webView: WebView,
    private val viewModel: BrowserViewModel,
    private val tabId: String
) {
    @JavascriptInterface
    fun setPlaying(playing: Boolean) {
        webView.post {
            viewModel.onTabFrameAudioStateChanged(tabId, "main", playing)
        }
    }

    @JavascriptInterface
    fun setFramePlaying(frameId: String, playing: Boolean) {
        val safeId = frameId.take(64).ifBlank { "main" }
        webView.post {
            viewModel.onTabFrameAudioStateChanged(tabId, safeId, playing)
        }
    }
}

class XopenerFullscreenBridge(
    private val webView: WebView,
    private val onOrientationHint: (mode: String, active: Boolean) -> Unit
) {
    @JavascriptInterface
    fun setOrientation(mode: String, active: Boolean) {
        val normalized = when (mode.lowercase(Locale.ROOT)) {
            "landscape" -> "landscape"
            "portrait" -> "portrait"
            else -> "auto"
        }
        webView.post {
            onOrientationHint(normalized, active)
        }
    }
}

@SuppressLint("SetJavaScriptEnabled")
fun createConfiguredWebView(
    context: Context,
    tab: BrowserTab,
    viewModel: BrowserViewModel,
    darkMode: Boolean,
    onMessage: (String) -> Unit,
    onEnterFullscreen: (android.view.View, WebChromeClient.CustomViewCallback) -> Unit = { _, _ -> },
    onExitFullscreen: () -> Unit = {},
    onOrientationHint: (mode: String, active: Boolean) -> Unit = { _, _ -> },
    savedState: android.os.Bundle? = null
): WebView {
    val webView = WebView(context)
    // Keep LAYER_TYPE_NONE so Chromium renders directly on its GPU compositor without an extra offscreen FBO
    webView.overScrollMode = android.view.View.OVER_SCROLL_IF_CONTENT_SCROLLS
    webView.setBackgroundColor(Color.parseColor(if (darkMode) "#121212" else "#F4F5F8"))
    if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
        webView.setRendererPriorityPolicy(WebView.RENDERER_PRIORITY_IMPORTANT, false)
    }

    val settings = webView.settings
    settings.javaScriptEnabled = true
    settings.domStorageEnabled = true
    settings.databaseEnabled = true
    settings.cacheMode = WebSettings.LOAD_DEFAULT
    settings.loadsImagesAutomatically = true
    settings.useWideViewPort = true
    settings.loadWithOverviewMode = true
    settings.setSupportZoom(true)
    settings.builtInZoomControls = true
    settings.displayZoomControls = false
    settings.javaScriptCanOpenWindowsAutomatically = true
    settings.setSupportMultipleWindows(true)
    settings.mediaPlaybackRequiresUserGesture = true
    settings.setNeedInitialFocus(false)
    settings.allowFileAccess = false
    settings.allowContentAccess = false
    settings.mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE

    BrowserViewModel.applyDarkModeToWebView(webView, darkMode)

    // Clean "; wv" token so modern sites render their full mobile layout instead of degraded embedded fallbacks
    val defaultUserAgent = settings.userAgentString.replace("; wv", "")
    settings.userAgentString = defaultUserAgent
    webView.tag = defaultUserAgent
    if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
        settings.safeBrowsingEnabled = true
    }

    runCatching {
        CookieManager.getInstance().setAcceptCookie(true)
        CookieManager.getInstance().setAcceptThirdPartyCookies(webView, false)
    }

    // SECURITY: Attach the Xopener native JS bridge ONLY on the dedicated local Home tab!
    if (tab.isHome) {
        webView.addJavascriptInterface(XopenerNativeBridge(webView, viewModel), "XopenerAndroid")
    } else {
        // Minimal non-privileged boolean callback for the tab audio-playing indicator
        webView.addJavascriptInterface(XopenerAudioBridge(webView, viewModel, tab.id), "XopenerAudio")
        // Minimal non-privileged callback for video fullscreen / landscape orientation hints (including cross-origin iframes)
        webView.addJavascriptInterface(XopenerFullscreenBridge(webView, onOrientationHint), "XopenerFullscreen")
        // Inject audio observer, background visibility guard, mouse click compat & fullscreen orientation bridge in ALL frames
        if (WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) {
            runCatching {
                WebViewCompat.addDocumentStartJavaScript(
                    webView,
                    AdBlockerEngine.AUDIO_MONITOR_JS,
                    setOf("*")
                )
            }
            runCatching {
                WebViewCompat.addDocumentStartJavaScript(
                    webView,
                    AdBlockerEngine.MOUSE_COMPAT_JS,
                    setOf("*")
                )
            }
            runCatching {
                WebViewCompat.addDocumentStartJavaScript(
                    webView,
                    AdBlockerEngine.FULLSCREEN_ORIENTATION_JS,
                    setOf("*")
                )
            }
        }
    }

    webView.webViewClient = object : WebViewClient() {
        @Volatile
        private var currentPageHost: String? = null
        private val attemptedHttpsHosts = HashSet<String>()
        private val lastBlockedPostMs = java.util.concurrent.atomic.AtomicLong(0L)

        override fun shouldInterceptRequest(
            view: WebView?,
            request: WebResourceRequest?
        ): WebResourceResponse? {
            val req = request ?: return null
            val uri = req.url ?: return null
            val host = uri.host?.lowercase(Locale.ROOT)

            // Serve active Xopener HTML or user-opened local HTML files on a genuine HTTPS origin
            if (host == XOPENER_ASSET_HOST) {
                val path = uri.path.orEmpty()
                if (path == "/assets/xopener.html") {
                    return try {
                        val stream = viewModel.htmlManager.openActiveHtmlStream()
                        WebResourceResponse(
                            "text/html",
                            "UTF-8",
                            200,
                            "OK",
                            mapOf("Cache-Control" to "no-cache"),
                            stream
                        )
                    } catch (_: IOException) {
                        viewModel.adBlocker.createEmptyBlockedResponse()
                    }
                }
                if (path.startsWith("/local/")) {
                    val localStream = viewModel.openLocalHtmlStream(path)
                    return if (localStream != null) {
                        WebResourceResponse(
                            "text/html",
                            "UTF-8",
                            200,
                            "OK",
                            mapOf("Cache-Control" to "no-store"),
                            localStream
                        )
                    } else {
                        viewModel.adBlocker.createEmptyBlockedResponse()
                    }
                }
                // Prevent stray requests (like /favicon.ico) on the local virtual host
                return viewModel.adBlocker.createEmptyBlockedResponse()
            }

            // Never run ad blocker or stream detection inside the local Xopener home screen
            if (tab.isHome) return null

            val shouldBlock = viewModel.adBlocker.shouldBlockRequest(
                tabId = tab.id,
                requestUri = uri,
                pageHost = currentPageHost,
                isMainFrame = req.isForMainFrame
            )
            if (shouldBlock) {
                val now = android.os.SystemClock.elapsedRealtime()
                val prev = lastBlockedPostMs.get()
                if (now - prev >= 250L && lastBlockedPostMs.compareAndSet(prev, now)) {
                    view?.post { viewModel.onRequestBlocked(tab.id) }
                }
                return viewModel.adBlocker.createEmptyBlockedResponse(uri)
            }

            // Detect downloadable MP4 / HLS (.m3u8) / DASH (.mpd) streams (excludes YouTube & DRM)
            if (!req.isForMainFrame || MediaStreamDetector.isDirectVideoPath(uri)) {
                val pageUrl = viewModel.getTabUrl(tab.id)
                MediaStreamDetector.detectStream(
                    requestUri = uri,
                    pageUrl = pageUrl,
                    pageHost = currentPageHost
                )?.let { detected ->
                    view?.post { viewModel.onMediaStreamDetected(tab.id, detected) }
                }
            }
            return null
        }

        override fun shouldOverrideUrlLoading(
            view: WebView?,
            request: WebResourceRequest?
        ): Boolean {
            val uri = request?.url ?: return false
            val scheme = uri.scheme?.lowercase(Locale.ROOT).orEmpty()
            val urlStr = uri.toString()

            // Block navigating the dedicated home WebView away from Xopener — open in a new tab instead!
            if (tab.isHome && !urlStr.startsWith(XOPENER_ORIGIN)) {
                if (scheme == "http" || scheme == "https") {
                    viewModel.openNewTab(urlStr, makeActive = true)
                    return true
                }
            }

            return when (scheme) {
                "http" -> {
                    if (request?.isForMainFrame == true && viewModel.alwaysHttps.value) {
                        val host = uri.host?.lowercase(Locale.ROOT)
                        if (host != null && attemptedHttpsHosts.add(host)) {
                            view?.loadUrl("https://" + urlStr.substring(7))
                            return true
                        }
                    }
                    false
                }
                "https" -> false
                "mailto", "tel", "sms" -> {
                    launchExternalIntent(context, Intent(Intent.ACTION_VIEW, uri), onMessage)
                    true
                }
                "intent" -> {
                    runCatching {
                        val intent = Intent.parseUri(urlStr, Intent.URI_INTENT_SCHEME)
                        val fallback = intent.getStringExtra("browser_fallback_url")
                        if (intent.resolveActivity(context.packageManager) != null) {
                            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                            context.startActivity(intent)
                        } else if (!fallback.isNullOrBlank() &&
                            (fallback.startsWith("http://") || fallback.startsWith("https://"))
                        ) {
                            view?.loadUrl(viewModel.upgradeToHttpsIfEnabled(fallback))
                        }
                    }
                    true
                }
                else -> {
                    // Block file://, content://, javascript: navigations from untrusted pages
                    true
                }
            }
        }

        override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
            super.onPageStarted(view, url, favicon)
            if (url != null) {
                currentPageHost = runCatching {
                    Uri.parse(url).host?.lowercase(Locale.ROOT)?.removePrefix("www.")
                }.getOrNull()
                viewModel.onTabPageStarted(tab.id, url)
            }
            if (favicon != null && !tab.isHome) {
                viewModel.onTabIconReceived(tab.id, favicon)
            }
        }

        override fun onPageCommitVisible(view: WebView?, url: String?) {
            super.onPageCommitVisible(view, url)
            injectPageEnhancements(view, url, currentPageHost, viewModel, tab.isHome)
        }

        override fun onPageFinished(view: WebView?, url: String?) {
            super.onPageFinished(view, url)
            if (url != null && view != null) {
                currentPageHost = runCatching {
                    Uri.parse(url).host?.lowercase(Locale.ROOT)?.removePrefix("www.")
                }.getOrNull()
                injectPageEnhancements(view, url, currentPageHost, viewModel, tab.isHome)
                viewModel.onTabPageFinished(
                    tabId = tab.id,
                    url = url,
                    title = view.title,
                    canBack = view.canGoBack(),
                    canForward = view.canGoForward()
                )
            }
        }

        override fun doUpdateVisitedHistory(view: WebView?, url: String?, isReload: Boolean) {
            super.doUpdateVisitedHistory(view, url, isReload)
            if (!tab.isHome && !url.isNullOrBlank() && view != null) {
                currentPageHost = runCatching {
                    Uri.parse(url).host?.lowercase(Locale.ROOT)?.removePrefix("www.")
                }.getOrNull()
                viewModel.onTabUrlChanged(
                    tabId = tab.id,
                    url = url,
                    canBack = view.canGoBack(),
                    canForward = view.canGoForward(),
                    title = view.title
                )
            }
        }

        override fun onReceivedError(
            view: WebView?,
            request: WebResourceRequest?,
            error: WebResourceError?
        ) {
            super.onReceivedError(view, request, error)
            if (request?.isForMainFrame == true) {
                request.url?.host?.lowercase(Locale.ROOT)?.let { failedHost ->
                    attemptedHttpsHosts.remove(failedHost)
                }
                viewModel.onTabMainFrameError(tab.id)
            }
        }

        override fun onReceivedSslError(
            view: WebView?,
            handler: SslErrorHandler?,
            error: SslError?
        ) {
            handler?.cancel()
            viewModel.onTabMainFrameError(tab.id)
        }

        override fun onRenderProcessGone(
            view: WebView?,
            detail: RenderProcessGoneDetail?
        ): Boolean {
            viewModel.onTabMainFrameError(tab.id)
            return true
        }
    }

    webView.webChromeClient = object : WebChromeClient() {
        override fun onProgressChanged(view: WebView?, newProgress: Int) {
            viewModel.onTabProgressChanged(tab.id, newProgress)
        }

        override fun onReceivedTitle(view: WebView?, title: String?) {
            viewModel.onTabTitleChanged(tab.id, title)
        }

        override fun onReceivedIcon(view: WebView?, icon: Bitmap?) {
            if (!tab.isHome && icon != null) {
                viewModel.onTabIconReceived(tab.id, icon)
            }
        }

        override fun onCreateWindow(
            view: WebView?,
            isDialog: Boolean,
            isUserGesture: Boolean,
            resultMsg: Message?
        ): Boolean {
            val hitResult = view?.hitTestResult
            val hitType = hitResult?.type ?: WebView.HitTestResult.UNKNOWN_TYPE
            val targetUrl = hitResult?.extra
            val isRealAnchorTap = hitType == WebView.HitTestResult.SRC_ANCHOR_TYPE ||
                hitType == WebView.HitTestResult.SRC_IMAGE_ANCHOR_TYPE
            val pageHost = view?.url?.let {
                runCatching { Uri.parse(it).host?.lowercase(Locale.ROOT)?.removePrefix("www.") }.getOrNull()
            }

            if (!isUserGesture && viewModel.adBlocker.settings.popupBlockEnabled) {
                if (!targetUrl.isNullOrBlank()) {
                    viewModel.onPopupBlocked(tab.id, targetUrl)
                }
                return false
            }

            if (!targetUrl.isNullOrBlank() && isRealAnchorTap) {
                if (viewModel.adBlocker.shouldBlockPopup(targetUrl, pageHost, isFromJsWindowOpen = false)) {
                    viewModel.onPopupBlocked(tab.id, targetUrl)
                    return false
                }
                val upgraded = viewModel.upgradeToHttpsIfEnabled(targetUrl)
                if (upgraded.startsWith("http://") || upgraded.startsWith("https://")) {
                    viewModel.openNewTab(
                        rawUrl = upgraded,
                        makeActive = true,
                        parentTabId = if (tab.isHome) null else tab.id,
                        openedByWebPage = !tab.isHome
                    )
                    return false
                }
            }

            // JS window.open() or clickjacked overlay: inspect destination aggressively
            val transport = resultMsg?.obj as? WebView.WebViewTransport ?: return false
            val tempWebView = WebView(context)
            tempWebView.settings.javaScriptEnabled = false
            tempWebView.webViewClient = object : WebViewClient() {
                override fun shouldOverrideUrlLoading(
                    temp: WebView?,
                    req: WebResourceRequest?
                ): Boolean {
                    val dest = req?.url?.toString().orEmpty()
                    if (viewModel.adBlocker.shouldBlockPopup(dest, pageHost, isFromJsWindowOpen = !isRealAnchorTap)) {
                        viewModel.onPopupBlocked(tab.id, dest)
                    } else if (dest.startsWith("http://") || dest.startsWith("https://")) {
                        viewModel.openNewTab(
                            rawUrl = viewModel.upgradeToHttpsIfEnabled(dest),
                            makeActive = true,
                            parentTabId = if (tab.isHome) null else tab.id,
                            openedByWebPage = !tab.isHome
                        )
                    }
                    temp?.destroy()
                    return true
                }
            }
            transport.webView = tempWebView
            resultMsg.sendToTarget()
            return true
        }

        override fun onShowCustomView(view: android.view.View?, callback: CustomViewCallback?) {
            if (view == null || callback == null) {
                super.onShowCustomView(view, callback)
                return
            }
            view.isFocusable = true
            view.isFocusableInTouchMode = true
            onEnterFullscreen(view, callback)
            view.post { view.requestFocus() }
            // Also probe main frame's video aspect ratio immediately in case fullscreenchange didn't fire before this
            webView.evaluateJavascript("window.__xopProbeVideoOrientation && window.__xopProbeVideoOrientation()", null)
        }

        override fun onHideCustomView() {
            onExitFullscreen()
            super.onHideCustomView()
        }

        override fun getVideoLoadingProgressView(): android.view.View {
            return android.widget.FrameLayout(context).apply {
                setBackgroundColor(Color.BLACK)
                addView(
                    ProgressBar(context).apply { isIndeterminate = true },
                    android.widget.FrameLayout.LayoutParams(
                        android.widget.FrameLayout.LayoutParams.WRAP_CONTENT,
                        android.widget.FrameLayout.LayoutParams.WRAP_CONTENT,
                        android.view.Gravity.CENTER
                    )
                )
            }
        }
    }

    // Long-press & right-click context menu for links, images, and videos
    if (!tab.isHome) {
        var lastMouseX = -1f
        var lastMouseY = -1f
        var lastTouchX = -1f
        var lastTouchY = -1f
        var lastRightClickMs = 0L
        var consumingRightClick = false

        val probeElementAtPoint: (WebView, Float, Float, Boolean) -> Unit = { wv, rawX, rawY, allowFallback ->
            val vw = wv.width.coerceAtLeast(1)
            val vh = wv.height.coerceAtLeast(1)
            val rx = (rawX / vw.toFloat()).coerceIn(0f, 1f)
            val ry = (rawY / vh.toFloat()).coerceIn(0f, 1f)
            val js = """
                (function(){
                  try {
                    var rx = $rx;
                    var ry = $ry;
                    function resolveAt(doc, nrx, nry) {
                      var vv = doc.defaultView && doc.defaultView.visualViewport;
                      var w = vv ? vv.width : (doc.defaultView ? doc.defaultView.innerWidth : window.innerWidth);
                      var h = vv ? vv.height : (doc.defaultView ? doc.defaultView.innerHeight : window.innerHeight);
                      var cx = nrx * w;
                      var cy = nry * h;
                      var el = doc.elementFromPoint(cx, cy);
                      var hops = 0;
                      while (el && hops < 8) {
                        hops++;
                        if (el.shadowRoot && typeof el.shadowRoot.elementFromPoint === 'function') {
                          var inner = el.shadowRoot.elementFromPoint(cx, cy);
                          if (inner && inner !== el) { el = inner; continue; }
                        }
                        if (el.tagName === 'IFRAME' && el.contentDocument) {
                          try {
                            var rect = el.getBoundingClientRect();
                            var subDoc = el.contentDocument;
                            var subEl = subDoc.elementFromPoint(cx - rect.left, cy - rect.top);
                            if (subEl) {
                              doc = subDoc;
                              cx = cx - rect.left;
                              cy = cy - rect.top;
                              el = subEl;
                              continue;
                            }
                          } catch(err){}
                        }
                        break;
                      }
                      if (!el) return null;
                      var a = el.closest ? el.closest('a[href]') : null;
                      var img = (el.tagName === 'IMG') ? el : (el.closest ? el.closest('img') : null);
                      if (!img && a && a.querySelector) {
                        img = a.querySelector('img');
                      }
                      var video = (el.tagName === 'VIDEO') ? el : (el.closest ? el.closest('video') : null);
                      if (!video && el.parentElement && el.parentElement.querySelector) {
                        var pv = el.parentElement.querySelector('video');
                        if (pv) {
                          var vr = pv.getBoundingClientRect();
                          if (cx >= vr.left && cx <= vr.right && cy >= vr.top && cy <= vr.bottom) {
                            video = pv;
                          }
                        }
                      }
                      var videoUrl = '';
                      if (video) {
                        videoUrl = String(video.currentSrc || video.src || '');
                        if (!videoUrl && video.querySelector) {
                          var srcEl = video.querySelector('source[src]');
                          if (srcEl) videoUrl = String(srcEl.src || '');
                        }
                      }
                      var linkUrl = a && a.href ? String(a.href) : '';
                      var linkText = a ? String(a.innerText || a.textContent || a.title || a.getAttribute('aria-label') || '').trim().slice(0, 200) : '';
                      var imgUrl = img ? String(img.currentSrc || img.src || '') : '';
                      if (!linkUrl && !imgUrl && !videoUrl) return null;
                      return JSON.stringify({ linkUrl: linkUrl, linkText: linkText, imageUrl: imgUrl, videoUrl: videoUrl });
                    }
                    return resolveAt(document, rx, ry) || '';
                  } catch(e) {
                    return '';
                  }
                })();
            """.trimIndent()

            wv.evaluateJavascript(js) { rawJson ->
                val parsedJson = runCatching {
                    val unwrapped = org.json.JSONTokener(rawJson).nextValue()?.toString()?.trim()
                    if (!unwrapped.isNullOrEmpty() && unwrapped != "null") {
                        org.json.JSONObject(unwrapped)
                    } else null
                }.getOrNull()

                val jsLink = parsedJson?.optString("linkUrl")?.takeIf {
                    it.startsWith("http://") || it.startsWith("https://")
                }
                val jsText = parsedJson?.optString("linkText")?.takeIf { it.isNotBlank() }
                val jsImg = parsedJson?.optString("imageUrl")?.takeIf {
                    it.startsWith("http://") || it.startsWith("https://")
                }
                val jsVideo = parsedJson?.optString("videoUrl")?.takeIf {
                    it.startsWith("http://") || it.startsWith("https://")
                }

                if (!jsLink.isNullOrBlank() || !jsImg.isNullOrBlank() || !jsVideo.isNullOrBlank()) {
                    viewModel.showWebContextMenu(
                        linkUrl = jsLink?.let { viewModel.upgradeToHttpsIfEnabled(it) },
                        linkText = jsText,
                        imageUrl = jsImg,
                        videoUrl = jsVideo
                    )
                } else if (allowFallback) {
                    // Fallback to WebView hitTestResult (e.g. cross-origin iframes)
                    val hit = wv.hitTestResult
                    val extra = hit?.extra?.takeIf {
                        it.startsWith("http://") || it.startsWith("https://")
                    }
                    when (hit?.type) {
                        WebView.HitTestResult.IMAGE_TYPE -> if (!extra.isNullOrBlank()) {
                            viewModel.showWebContextMenu(linkUrl = null, linkText = null, imageUrl = extra)
                        }
                        WebView.HitTestResult.SRC_ANCHOR_TYPE,
                        WebView.HitTestResult.SRC_IMAGE_ANCHOR_TYPE -> if (!extra.isNullOrBlank()) {
                            viewModel.showWebContextMenu(
                                linkUrl = viewModel.upgradeToHttpsIfEnabled(extra),
                                linkText = null,
                                imageUrl = null
                            )
                        }
                    }
                }
            }
        }

        val triggerMouseRightClick: (WebView, Float, Float) -> Unit = { wv, rawX, rawY ->
            val now = android.os.SystemClock.elapsedRealtime()
            if (now - lastRightClickMs >= 250L) {
                lastRightClickMs = now
                probeElementAtPoint(wv, rawX, rawY, true)
            }
        }

        webView.setOnLongClickListener { view ->
            val wv = view as? WebView ?: return@setOnLongClickListener false
            val hit = wv.hitTestResult ?: return@setOnLongClickListener false
            when (hit.type) {
                WebView.HitTestResult.IMAGE_TYPE -> {
                    val imgUrl = hit.extra?.takeIf { it.startsWith("http://") || it.startsWith("https://") }
                        ?: return@setOnLongClickListener false
                    viewModel.showWebContextMenu(linkUrl = null, linkText = null, imageUrl = imgUrl)
                    true
                }
                WebView.HitTestResult.SRC_ANCHOR_TYPE,
                WebView.HitTestResult.SRC_IMAGE_ANCHOR_TYPE -> {
                    val handler = Handler(Looper.getMainLooper()) { msg ->
                        val linkUrl = msg.data.getString("url")?.takeIf { it.isNotBlank() } ?: hit.extra
                        val imgUrl = msg.data.getString("src")?.takeIf {
                            it.startsWith("http://") || it.startsWith("https://")
                        }
                        val titleFallback = msg.data.getString("title")?.takeIf { it.isNotBlank() }
                        if (!linkUrl.isNullOrBlank()) {
                            val js = """
                                (function(){
                                  try {
                                    var target = ${org.json.JSONObject.quote(linkUrl)};
                                    var els = document.querySelectorAll('a[href]');
                                    for (var i = 0; i < els.length; i++) {
                                      if (els[i].href === target) {
                                        var txt = (els[i].innerText || els[i].textContent || '').trim();
                                        if (txt) return txt;
                                      }
                                    }
                                    var ae = document.activeElement;
                                    if (ae && ae.innerText) return ae.innerText.trim();
                                  } catch(e){}
                                  return '';
                                })();
                            """.trimIndent()
                            wv.evaluateJavascript(js) { rawJson ->
                                val parsedText = runCatching {
                                    org.json.JSONTokener(rawJson).nextValue()?.toString()?.trim()
                                }.getOrNull()?.takeIf { it.isNotEmpty() && it != "null" }
                                viewModel.showWebContextMenu(
                                    linkUrl = viewModel.upgradeToHttpsIfEnabled(linkUrl),
                                    linkText = parsedText ?: titleFallback,
                                    imageUrl = imgUrl
                                )
                            }
                        } else if (!imgUrl.isNullOrBlank()) {
                            viewModel.showWebContextMenu(linkUrl = null, linkText = titleFallback, imageUrl = imgUrl)
                        }
                        true
                    }
                    wv.requestFocusNodeHref(handler.obtainMessage())
                    true
                }
                WebView.HitTestResult.UNKNOWN_TYPE -> {
                    if (lastTouchX >= 0f && lastTouchY >= 0f) {
                        probeElementAtPoint(wv, lastTouchX, lastTouchY, false)
                    }
                    false
                }
                else -> false
            }
        }

        webView.setOnGenericMotionListener { view, event ->
            val wv = view as? WebView ?: return@setOnGenericMotionListener false
            val isMouse = event.isFromSource(InputDevice.SOURCE_MOUSE) ||
                event.isFromSource(InputDevice.SOURCE_TOUCHPAD) ||
                (event.pointerCount > 0 && event.getToolType(0) == MotionEvent.TOOL_TYPE_MOUSE)
            if (!isMouse) return@setOnGenericMotionListener false

            when (event.actionMasked) {
                MotionEvent.ACTION_HOVER_MOVE,
                MotionEvent.ACTION_HOVER_ENTER -> {
                    lastMouseX = event.x
                    lastMouseY = event.y
                    false
                }
                MotionEvent.ACTION_BUTTON_PRESS -> {
                    lastMouseX = event.x
                    lastMouseY = event.y
                    if (event.actionButton == MotionEvent.BUTTON_SECONDARY) {
                        triggerMouseRightClick(wv, event.x, event.y)
                        true
                    } else {
                        if (!wv.hasFocus()) wv.requestFocus()
                        false
                    }
                }
                MotionEvent.ACTION_BUTTON_RELEASE -> {
                    event.actionButton == MotionEvent.BUTTON_SECONDARY
                }
                else -> false
            }
        }

        webView.setOnContextClickListener { view ->
            val wv = view as? WebView ?: return@setOnContextClickListener false
            val x = if (lastMouseX >= 0f) lastMouseX else wv.width / 2f
            val y = if (lastMouseY >= 0f) lastMouseY else wv.height / 2f
            triggerMouseRightClick(wv, x, y)
            true
        }

        @Suppress("ClickableViewAccessibility")
        webView.setOnTouchListener { view, event ->
            if (event.actionMasked == MotionEvent.ACTION_DOWN) {
                lastTouchX = event.x
                lastTouchY = event.y
            }
            val wv = view as? WebView ?: return@setOnTouchListener false
            val isMouse = event.isFromSource(InputDevice.SOURCE_MOUSE) ||
                event.isFromSource(InputDevice.SOURCE_TOUCHPAD) ||
                (event.pointerCount > 0 && event.getToolType(0) == MotionEvent.TOOL_TYPE_MOUSE)
            if (!isMouse) return@setOnTouchListener false

            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    lastMouseX = event.x
                    lastMouseY = event.y
                    if ((event.buttonState and MotionEvent.BUTTON_SECONDARY) != 0) {
                        consumingRightClick = true
                        triggerMouseRightClick(wv, event.x, event.y)
                        true
                    } else {
                        consumingRightClick = false
                        if (!wv.hasFocus()) wv.requestFocus()
                        false
                    }
                }
                MotionEvent.ACTION_MOVE -> {
                    lastMouseX = event.x
                    lastMouseY = event.y
                    consumingRightClick
                }
                MotionEvent.ACTION_UP,
                MotionEvent.ACTION_CANCEL -> {
                    val wasRight = consumingRightClick ||
                        event.actionButton == MotionEvent.BUTTON_SECONDARY
                    consumingRightClick = false
                    wasRight
                }
                else -> false
            }
        }
    }

    webView.setDownloadListener(DownloadListener { url, userAgent, contentDisposition, mimetype, _ ->
        val lower = url.lowercase(Locale.ROOT)
        if (lower.startsWith("http://") || lower.startsWith("https://")) {
            viewModel.startDirectDownload(
                url = url,
                userAgent = userAgent,
                contentDisposition = contentDisposition,
                mimeType = mimetype,
                referer = webView.url
            )
        }
    })

    val restored = if (savedState != null) {
        runCatching { webView.restoreState(savedState) }.getOrNull() != null
    } else {
        false
    }
    if (!restored) {
        webView.loadUrl(if (tab.isHome) XOPENER_HOME_URL else viewModel.upgradeToHttpsIfEnabled(tab.url))
    }
    return webView
}

private fun injectPageEnhancements(
    view: WebView?,
    url: String?,
    pageHost: String?,
    viewModel: BrowserViewModel,
    isHome: Boolean
) {
    if (view == null || url == null || isHome) return
    if (url.startsWith(XOPENER_ORIGIN)) return
    val settings = viewModel.adBlocker.settings
    val isWhitelisted = pageHost != null && settings.whitelistedHosts.contains(pageHost)

    if (settings.enabled && settings.cosmeticEnabled && !isWhitelisted) {
        view.evaluateJavascript(AdBlockerEngine.COSMETIC_FILTER_JS, null)
    }
    if (settings.enabled && settings.popupBlockEnabled && !isWhitelisted) {
        view.evaluateJavascript(AdBlockerEngine.POPUP_GUARD_JS, null)
    }
    if (viewModel.bypassCopyRestrictions.value) {
        view.evaluateJavascript(AdBlockerEngine.BYPASS_COPY_RESTRICTIONS_JS, null)
    }
    view.evaluateJavascript(AdBlockerEngine.AUDIO_MONITOR_JS, null)
    view.evaluateJavascript(AdBlockerEngine.MOUSE_COMPAT_JS, null)
    view.evaluateJavascript(AdBlockerEngine.FULLSCREEN_ORIENTATION_JS, null)
}

fun setWebViewDesktopMode(webView: WebView, enabled: Boolean) {
    val defaultUa = webView.tag as? String ?: webView.settings.userAgentString
    webView.settings.userAgentString = if (enabled) {
        "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Safari/537.36"
    } else {
        defaultUa
    }
    webView.settings.useWideViewPort = true
    webView.settings.loadWithOverviewMode = true
    webView.reload()
}

private fun launchExternalIntent(context: Context, intent: Intent, onMessage: (String) -> Unit) {
    try {
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(intent)
    } catch (_: ActivityNotFoundException) {
        onMessage("Bağlantıyı açacak uygulama bulunamadı")
    }
}
