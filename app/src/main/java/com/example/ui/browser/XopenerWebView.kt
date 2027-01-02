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
import android.util.Log
import android.view.InputDevice
import android.view.MotionEvent
import android.webkit.CookieManager
import android.webkit.DownloadListener
import android.webkit.GeolocationPermissions
import android.webkit.JavascriptInterface
import android.webkit.PermissionRequest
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
    private val onOrientationHint: (mode: String, active: Boolean) -> Unit,
    private val onPseudoFullscreen: (active: Boolean, mode: String) -> Unit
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

    @JavascriptInterface
    fun setPseudoFullscreen(active: Boolean, mode: String) {
        val normalized = when (mode.lowercase(Locale.ROOT)) {
            "landscape" -> "landscape"
            "portrait" -> "portrait"
            else -> "auto"
        }
        webView.post {
            onPseudoFullscreen(active, normalized)
        }
    }
}

class XopenerDownloadBridge(
    private val webView: WebView,
    private val viewModel: BrowserViewModel
) {
    @JavascriptInterface
    fun saveBase64Download(dataUrl: String, fileName: String, mimeType: String) {
        if (dataUrl.isBlank()) return
        webView.post {
            viewModel.requestDataUrlDownload(
                dataUrl = dataUrl,
                fileName = fileName.takeIf { it.isNotBlank() },
                mimeType = mimeType.takeIf { it.isNotBlank() }
            )
        }
    }

    @JavascriptInterface
    fun requestHttpDownload(rawUrl: String, suggestedName: String) {
        val trimmed = rawUrl.trim()
        val lower = trimmed.lowercase(Locale.ROOT)
        if (!lower.startsWith("http://") && !lower.startsWith("https://")) return
        webView.post {
            val safeName = suggestedName.trim().takeIf { it.isNotBlank() }
            val ua = runCatching { webView.settings.userAgentString }.getOrNull()
            val referer = webView.url
            viewModel.requestDirectDownload(
                url = trimmed,
                userAgent = ua,
                suggestedTitle = safeName,
                referer = referer
            )
        }
    }

    @JavascriptInterface
    fun onDownloadError(message: String) {
        val clean = message.trim().take(160)
        if (clean.isEmpty()) return
        webView.post {
            viewModel.showMessage(clean)
        }
    }
}

class XopenerMediaBridge(
    private val webView: WebView,
    private val viewModel: BrowserViewModel,
    private val tabId: String
) {
    @JavascriptInterface
    fun onVideoDetected(
        url: String,
        titleHint: String,
        width: Int,
        height: Int,
        durationSec: Double,
        mimeHint: String
    ) {
        if (url.isBlank() || viewModel.isVideoDetectorEffectivelyHidden()) return
        webView.post {
            if (viewModel.isVideoDetectorEffectivelyHidden()) return@post
            val pageUrl = viewModel.getTabUrl(tabId) ?: webView.url
            MediaStreamDetector.detectFromDom(
                rawUrl = url,
                pageUrl = pageUrl,
                titleHint = titleHint,
                width = width,
                height = height,
                durationSec = durationSec,
                mimeHint = mimeHint
            )?.let { detected ->
                viewModel.onMediaStreamDetected(tabId, detected)
            }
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
    onPseudoFullscreen: (active: Boolean, mode: String) -> Unit = { _, _ -> },
    savedState: android.os.Bundle? = null
): WebView {
    val webView = WebView(context)
    // Keep LAYER_TYPE_NONE so Chromium renders directly on its GPU compositor without an extra offscreen FBO
    webView.overScrollMode = android.view.View.OVER_SCROLL_IF_CONTENT_SCROLLS
    webView.setBackgroundColor(Color.parseColor(if (darkMode) "#121212" else "#F4F5F8"))
    webView.isFocusable = true
    webView.isFocusableInTouchMode = true
    if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
        webView.defaultFocusHighlightEnabled = false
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
    settings.mediaPlaybackRequiresUserGesture = false
    settings.setNeedInitialFocus(false)
    settings.allowFileAccess = false
    settings.allowContentAccess = false
    settings.mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE

    BrowserViewModel.applyDarkModeToWebView(webView, darkMode)

    // Clean "; wv" and "Version/X.Y" tokens so Google & modern sites serve their latest Chrome mobile layout
    val defaultUserAgent = settings.userAgentString
        .replace("; wv", "")
        .replace(Regex("\\s*Version/\\d+\\.\\d+\\s*"), " ")
        .replace(Regex("\\s{2,}"), " ")
        .trim()
    settings.userAgentString = defaultUserAgent
    webView.tag = defaultUserAgent
    if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
        settings.safeBrowsingEnabled = true
    }

    runCatching {
        CookieManager.getInstance().setAcceptCookie(true)
        // Required for Google Sign-In, OAuth callbacks, One Tap, and reCAPTCHA
        CookieManager.getInstance().setAcceptThirdPartyCookies(webView, true)
    }

    // SECURITY: Attach the Xopener native JS bridge ONLY on the dedicated local Home tab!
    if (tab.isHome) {
        webView.addJavascriptInterface(XopenerNativeBridge(webView, viewModel), "XopenerAndroid")
    } else {
        // Minimal non-privileged boolean callback for the tab audio-playing indicator
        webView.addJavascriptInterface(XopenerAudioBridge(webView, viewModel, tab.id), "XopenerAudio")
        // Minimal non-privileged callback for video fullscreen / landscape orientation hints (including cross-origin iframes)
        webView.addJavascriptInterface(
            XopenerFullscreenBridge(webView, onOrientationHint, onPseudoFullscreen),
            "XopenerFullscreen"
        )
        // Minimal non-privileged bridge so blob: / data: downloads work reliably on modern web apps
        webView.addJavascriptInterface(XopenerDownloadBridge(webView, viewModel), "XopenerDownload")
        // Minimal non-privileged bridge for IDM-style video element / resource sniffing
        webView.addJavascriptInterface(XopenerMediaBridge(webView, viewModel, tab.id), "XopenerMedia")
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
                val mouseBoot = if (hasHardwareMouseAttached()) "window.__xopHasMouse = true;\n" else ""
                WebViewCompat.addDocumentStartJavaScript(
                    webView,
                    mouseBoot + AdBlockerEngine.MOUSE_COMPAT_JS,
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
            runCatching {
                WebViewCompat.addDocumentStartJavaScript(
                    webView,
                    AdBlockerEngine.DOWNLOAD_COMPAT_JS,
                    setOf("*")
                )
            }
            runCatching {
                WebViewCompat.addDocumentStartJavaScript(
                    webView,
                    AdBlockerEngine.VIDEO_SNIFFER_JS,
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
                    val mimeType = if (path.lowercase(Locale.ROOT).endsWith(".svg")) {
                        "image/svg+xml"
                    } else {
                        "text/html"
                    }
                    return if (localStream != null) {
                        WebResourceResponse(
                            mimeType,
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

            // Keep currentPageHost synced immediately on main-frame navigations/redirects (avoids stale host race)
            if (req.isForMainFrame && !host.isNullOrBlank()) {
                currentPageHost = host.removePrefix("www.")
            }

            val shouldBlock = viewModel.adBlocker.shouldBlockRequest(
                tabId = tab.id,
                requestUri = uri,
                pageHost = currentPageHost,
                isMainFrame = req.isForMainFrame,
                requestHeaders = req.requestHeaders
            )
            if (shouldBlock) {
                val now = android.os.SystemClock.elapsedRealtime()
                val prev = lastBlockedPostMs.get()
                if (now - prev >= 250L && lastBlockedPostMs.compareAndSet(prev, now)) {
                    view?.post { viewModel.onRequestBlocked(tab.id) }
                }
                return viewModel.adBlocker.createBlockedResponse(uri, req.requestHeaders)
            }

            // Detect downloadable MP4 / HLS (.m3u8) / DASH (.mpd) / WebM / MOV / MKV streams (excludes YouTube & DRM)
            if (!viewModel.isVideoDetectorEffectivelyHidden() &&
                (!req.isForMainFrame || MediaStreamDetector.isDirectVideoPath(uri))
            ) {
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
                "data" -> {
                    if (!tab.isHome) {
                        viewModel.requestDataUrlDownload(dataUrl = urlStr)
                    }
                    true
                }
                "blob" -> {
                    if (!tab.isHome && view != null) {
                        val safeUrl = org.json.JSONObject.quote(urlStr)
                        val fetchJs = """
                            (function(){
                              try {
                                fetch($safeUrl).then(function(r){ return r.blob(); }).then(function(b){
                                  var fr = new FileReader();
                                  fr.onloadend = function(){
                                    if (fr.result && window.XopenerDownload && typeof window.XopenerDownload.saveBase64Download === 'function') {
                                      window.XopenerDownload.saveBase64Download(String(fr.result), 'download', b.type || 'application/octet-stream');
                                    }
                                  };
                                  fr.readAsDataURL(b);
                                }).catch(function(){});
                              } catch(e){}
                            })();
                        """.trimIndent()
                        view.evaluateJavascript(fetchJs, null)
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
                val host = currentPageHost
                if (host != null && viewModel.adBlocker.isOAuthHost(host)) {
                    runCatching { CookieManager.getInstance().flush() }
                }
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
                injectPageEnhancements(view, url, currentPageHost, viewModel, tab.isHome)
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

            val isXopenerPage = tab.isHome || view?.url?.startsWith(XOPENER_ORIGIN) == true
            val blockAutoNewTabs = viewModel.blockAutoNewTabs.value && !isXopenerPage
            val popupTargetHostPreview = targetUrl?.let {
                runCatching { Uri.parse(it).host?.lowercase(Locale.ROOT)?.removePrefix("www.") }.getOrNull()
            }
            val isOAuthPreview = popupTargetHostPreview != null && viewModel.adBlocker.isOAuthHost(popupTargetHostPreview)
            val isDownloadPreview = !targetUrl.isNullOrBlank() && viewModel.adBlocker.looksLikeDownloadUrl(targetUrl)

            if (!isUserGesture && !isOAuthPreview && !isDownloadPreview &&
                (blockAutoNewTabs || viewModel.adBlocker.settings.popupBlockEnabled)
            ) {
                if (!targetUrl.isNullOrBlank()) {
                    viewModel.onPopupBlocked(tab.id, targetUrl)
                }
                return false
            }

            if (!targetUrl.isNullOrBlank() && isRealAnchorTap) {
                if (!isDownloadPreview && viewModel.adBlocker.shouldBlockPopup(targetUrl, pageHost, isFromJsWindowOpen = false)) {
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

            // Preserve window.opener / window.close() for Google Sign-In & OAuth dialogs using a real modal WebView popup
            val transport = resultMsg?.obj as? WebView.WebViewTransport ?: return false
            val popupTargetHost = targetUrl?.let {
                runCatching { Uri.parse(it).host?.lowercase(Locale.ROOT)?.removePrefix("www.") }.getOrNull()
            }
            val shouldOpenAsAuthDialog = isDialog ||
                (popupTargetHost != null && viewModel.adBlocker.isOAuthHost(popupTargetHost))

            if (shouldOpenAsAuthDialog && isUserGesture && !tab.isHome) {
                val popupWv = createOAuthPopupWebView(
                    context = context,
                    defaultUserAgent = defaultUserAgent,
                    darkMode = viewModel.webDarkMode.value,
                    viewModel = viewModel,
                    parentTabId = tab.id,
                    pageHost = pageHost
                )
                viewModel.showPopupWebView(popupWv)
                transport.webView = popupWv
                resultMsg.sendToTarget()
                return true
            }

            // JS window.open() inspector: preserves OAuth popups (navigated via real popup),
            // forwards http/blob/data downloads, promotes download landing pages, and blocks ad pop-unders.
            val tempWebView = WebView(context)
            var tempReleased = false
            var tempDownloadTriggered = false
            val cleanupHandler = Handler(Looper.getMainLooper())
            val releaseTemp: () -> Unit = {
                if (!tempReleased) {
                    tempReleased = true
                    cleanupHandler.removeCallbacksAndMessages(null)
                    viewModel.dismissPopupWebView(tempWebView)
                    runCatching { tempWebView.destroy() }
                }
            }
            cleanupHandler.postDelayed({ releaseTemp() }, 25_000L)

            tempWebView.settings.javaScriptEnabled = true
            tempWebView.settings.domStorageEnabled = true
            tempWebView.settings.databaseEnabled = true
            tempWebView.settings.mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
            tempWebView.settings.allowFileAccess = false
            tempWebView.settings.allowContentAccess = false
            tempWebView.settings.userAgentString = defaultUserAgent
            tempWebView.addJavascriptInterface(XopenerDownloadBridge(tempWebView, viewModel), "XopenerDownload")
            runCatching {
                CookieManager.getInstance().setAcceptCookie(true)
                CookieManager.getInstance().setAcceptThirdPartyCookies(tempWebView, true)
            }
            tempWebView.setDownloadListener { dlUrl, ua, cd, mime, _ ->
                tempDownloadTriggered = true
                handleWebViewDownload(
                    webView = tempWebView,
                    viewModel = viewModel,
                    url = dlUrl,
                    userAgent = ua,
                    contentDisposition = cd,
                    mimetype = mime,
                    referer = view?.url
                )
                releaseTemp()
            }
            tempWebView.webChromeClient = object : WebChromeClient() {
                override fun onCloseWindow(window: WebView?) {
                    releaseTemp()
                }
            }
            tempWebView.webViewClient = object : WebViewClient() {
                override fun shouldOverrideUrlLoading(
                    temp: WebView?,
                    req: WebResourceRequest?
                ): Boolean {
                    val reqUri = req?.url ?: return false
                    val dest = reqUri.toString()
                    val destScheme = reqUri.scheme?.lowercase(Locale.ROOT).orEmpty()
                    if (destScheme == "data") {
                        tempDownloadTriggered = true
                        viewModel.requestDataUrlDownload(dataUrl = dest)
                        releaseTemp()
                        return true
                    }
                    if (destScheme == "blob") {
                        tempDownloadTriggered = true
                        forwardBlobUrlToBridge(temp ?: tempWebView, dest, "", "download")
                        cleanupHandler.postDelayed({ releaseTemp() }, 3_000L)
                        return true
                    }
                    val destHost = reqUri.host?.lowercase(Locale.ROOT)?.removePrefix("www.")
                    if (destHost != null && viewModel.adBlocker.isOAuthHost(destHost)) {
                        // Promote to a visible modal popup so window.opener.postMessage() completes!
                        temp?.let { viewModel.showPopupWebView(it) }
                        return false
                    }
                    val destLooksLikeDl = viewModel.adBlocker.looksLikeDownloadUrl(dest)
                    val isCrossSiteAutoPopup = !isRealAnchorTap &&
                        !isUserGesture &&
                        pageHost != null &&
                        destHost != null &&
                        destHost != pageHost &&
                        !destHost.endsWith(".$pageHost") &&
                        !pageHost.endsWith(".$destHost")
                    if (!destLooksLikeDl &&
                        (viewModel.adBlocker.shouldBlockPopup(
                            targetUrl = dest,
                            pageHost = pageHost,
                            isFromJsWindowOpen = !isRealAnchorTap && !isUserGesture
                        ) || (blockAutoNewTabs && isCrossSiteAutoPopup))
                    ) {
                        viewModel.onPopupBlocked(tab.id, dest)
                        releaseTemp()
                        return true
                    }
                    if (destScheme == "http" || destScheme == "https") {
                        if (destLooksLikeDl) {
                            // Let tempWebView load so DownloadListener receives real headers/filename
                            return false
                        }
                        viewModel.openNewTab(
                            rawUrl = viewModel.upgradeToHttpsIfEnabled(dest),
                            makeActive = true,
                            parentTabId = if (tab.isHome) null else tab.id,
                            openedByWebPage = !tab.isHome
                        )
                    }
                    releaseTemp()
                    return true
                }

                override fun onPageFinished(temp: WebView?, url: String?) {
                    super.onPageFinished(temp, url)
                    temp?.evaluateJavascript(AdBlockerEngine.DOWNLOAD_COMPAT_JS, null)
                    val h = url?.let { runCatching { Uri.parse(it).host?.lowercase(Locale.ROOT) }.getOrNull() }
                    if (h != null && viewModel.adBlocker.isOAuthHost(h)) {
                        runCatching { CookieManager.getInstance().flush() }
                        return
                    }
                    // If a download URL actually rendered an HTML countdown/button page instead of a file,
                    // open it in a real tab so the user can interact with the site's download button.
                    if (!tempDownloadTriggered && !url.isNullOrBlank() &&
                        (url.startsWith("http://") || url.startsWith("https://"))
                    ) {
                        cleanupHandler.postDelayed({
                            if (!tempReleased && !tempDownloadTriggered) {
                                viewModel.openNewTab(
                                    rawUrl = url,
                                    makeActive = true,
                                    parentTabId = if (tab.isHome) null else tab.id,
                                    openedByWebPage = !tab.isHome
                                )
                                releaseTemp()
                            }
                        }, 1_200L)
                    }
                }
            }
            transport.webView = tempWebView
            resultMsg.sendToTarget()
            return true
        }

        override fun onPermissionRequest(request: PermissionRequest?) {
            val req = request ?: return
            val originHost = req.origin?.host?.lowercase(Locale.ROOT)?.removePrefix("www.")
                ?: currentHostFromWebView(webView)
            if (originHost.isNullOrBlank()) {
                req.deny()
                return
            }
            viewModel.handleWebPermissionRequest(originHost, req)
        }

        override fun onGeolocationPermissionsShowPrompt(
            origin: String?,
            callback: GeolocationPermissions.Callback?
        ) {
            val cb = callback ?: return
            val orig = origin ?: ""
            val originHost = runCatching { Uri.parse(orig).host?.lowercase(Locale.ROOT)?.removePrefix("www.") }.getOrNull()
                ?: currentHostFromWebView(webView)
            if (originHost.isNullOrBlank()) {
                cb.invoke(orig, false, false)
                return
            }
            viewModel.handleGeolocationRequest(originHost, orig, cb)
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

    // Long-press & right-click context menu for links and images
    if (!tab.isHome) {
        var lastMouseX = -1f
        var lastMouseY = -1f
        var lastRightClickMs = 0L
        var consumingRightClick = false

        val probeElementAtPoint: (WebView, Float, Float) -> Unit = { wv, rawX, rawY ->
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
                      var linkUrl = a && a.href ? String(a.href) : '';
                      var linkText = a ? String(a.innerText || a.textContent || a.title || a.getAttribute('aria-label') || '').trim().slice(0, 200) : '';
                      var imgUrl = img ? String(img.currentSrc || img.src || '') : '';
                      if (!linkUrl && !imgUrl) return null;
                      return JSON.stringify({ linkUrl: linkUrl, linkText: linkText, imageUrl: imgUrl });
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

                if (!jsLink.isNullOrBlank() || !jsImg.isNullOrBlank()) {
                    viewModel.showWebContextMenu(
                        linkUrl = jsLink?.let { viewModel.upgradeToHttpsIfEnabled(it) },
                        linkText = jsText,
                        imageUrl = jsImg
                    )
                } else {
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
                probeElementAtPoint(wv, rawX, rawY)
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
                else -> false
            }
        }

        var lastHoverJsMs = 0L
        var lastHoverLogMs = 0L
        var lastDragLogMs = 0L
        var pendingHoverNx = -1f
        var pendingHoverNy = -1f
        val hoverHandler = Handler(Looper.getMainLooper())
        val trailingHoverRunnable = Runnable {
            if (pendingHoverNx >= 0f && pendingHoverNy >= 0f && webView.width > 0 && webView.height > 0) {
                lastHoverJsMs = android.os.SystemClock.elapsedRealtime()
                webView.evaluateJavascript(
                    "window.__xopNativeHover && window.__xopNativeHover($pendingHoverNx, $pendingHoverNy, true);",
                    null
                )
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
                    val nowLog = android.os.SystemClock.elapsedRealtime()
                    if (event.actionMasked == MotionEvent.ACTION_HOVER_ENTER || nowLog - lastHoverLogMs >= 250L) {
                        lastHoverLogMs = nowLog
                        Log.d(
                            "XopenerMouse",
                            "hover action=${MotionEvent.actionToString(event.actionMasked)} x=${event.x.toInt()} y=${event.y.toInt()} btn=${event.buttonState}"
                        )
                    }
                    if (wv.width > 0 && wv.height > 0) {
                        val nx = (event.x / wv.width.toFloat()).coerceIn(0f, 1f)
                        val ny = (event.y / wv.height.toFloat()).coerceIn(0f, 1f)
                        pendingHoverNx = nx
                        pendingHoverNy = ny
                        val now = android.os.SystemClock.elapsedRealtime()
                        if (event.buttonState == 0) {
                            if (now - lastHoverJsMs >= 35L) {
                                lastHoverJsMs = now
                                hoverHandler.removeCallbacks(trailingHoverRunnable)
                                wv.evaluateJavascript(
                                    "window.__xopNativeHover && window.__xopNativeHover($nx, $ny, false);",
                                    null
                                )
                            } else {
                                // Ensure the final resting mouse position is always delivered to JS
                                hoverHandler.removeCallbacks(trailingHoverRunnable)
                                hoverHandler.postDelayed(trailingHoverRunnable, 40L)
                            }
                        }
                    }
                    false
                }
                MotionEvent.ACTION_SCROLL -> {
                    Log.d(
                        "XopenerMouse",
                        "scroll x=${event.x.toInt()} y=${event.y.toInt()} v=${event.getAxisValue(MotionEvent.AXIS_VSCROLL)}"
                    )
                    false
                }
                MotionEvent.ACTION_BUTTON_PRESS -> {
                    lastMouseX = event.x
                    lastMouseY = event.y
                    Log.d(
                        "XopenerMouse",
                        "button action=ACTION_BUTTON_PRESS btn=${event.actionButton} x=${event.x.toInt()} y=${event.y.toInt()}"
                    )
                    if (event.actionButton == MotionEvent.BUTTON_SECONDARY) {
                        triggerMouseRightClick(wv, event.x, event.y)
                        true
                    } else {
                        if (!wv.hasFocus()) wv.requestFocus()
                        wv.evaluateJavascript(
                            "window.__xopSetMousePresent && window.__xopSetMousePresent(true);",
                            null
                        )
                        false
                    }
                }
                MotionEvent.ACTION_BUTTON_RELEASE -> {
                    Log.d(
                        "XopenerMouse",
                        "button action=ACTION_BUTTON_RELEASE btn=${event.actionButton} x=${event.x.toInt()} y=${event.y.toInt()}"
                    )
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
            val wv = view as? WebView ?: return@setOnTouchListener false
            val isMouse = event.isFromSource(InputDevice.SOURCE_MOUSE) ||
                event.isFromSource(InputDevice.SOURCE_TOUCHPAD) ||
                (event.pointerCount > 0 && event.getToolType(0) == MotionEvent.TOOL_TYPE_MOUSE)
            if (!isMouse) return@setOnTouchListener false

            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    lastMouseX = event.x
                    lastMouseY = event.y
                    Log.d(
                        "XopenerMouse",
                        "touch ACTION_DOWN x=${event.x.toInt()} y=${event.y.toInt()} btn=${event.buttonState}"
                    )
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
                    val now = android.os.SystemClock.elapsedRealtime()
                    if (now - lastDragLogMs >= 180L) {
                        lastDragLogMs = now
                        Log.d(
                            "XopenerMouse",
                            "drag ACTION_MOVE x=${event.x.toInt()} y=${event.y.toInt()} btn=${event.buttonState}"
                        )
                    }
                    consumingRightClick
                }
                MotionEvent.ACTION_UP,
                MotionEvent.ACTION_CANCEL -> {
                    Log.d(
                        "XopenerMouse",
                        "touch ${MotionEvent.actionToString(event.actionMasked)} x=${event.x.toInt()} y=${event.y.toInt()} btn=${event.buttonState}"
                    )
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
        handleWebViewDownload(
            webView = webView,
            viewModel = viewModel,
            url = url,
            userAgent = userAgent,
            contentDisposition = contentDisposition,
            mimetype = mimetype,
            referer = webView.url
        )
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
        val siteCss = viewModel.adBlocker.buildCosmeticCssForHost(pageHost)
        if (!siteCss.isNullOrEmpty()) {
            val quotedCss = org.json.JSONObject.quote(siteCss)
            val injectSiteCssJs = """
                (function(){
                  try {
                    var css = $quotedCss;
                    var el = document.getElementById('__xop_site_cosmetic');
                    if (!el) {
                      el = document.createElement('style');
                      el.id = '__xop_site_cosmetic';
                      (document.head || document.documentElement).appendChild(el);
                    }
                    if (el.textContent !== css) el.textContent = css;
                  } catch(e){}
                })();
            """.trimIndent()
            view.evaluateJavascript(injectSiteCssJs, null)
        }
    }
    if (settings.enabled && settings.popupBlockEnabled && !isWhitelisted) {
        view.evaluateJavascript(AdBlockerEngine.POPUP_GUARD_JS, null)
    }
    if (viewModel.blockAutoNewTabs.value) {
        view.evaluateJavascript(AdBlockerEngine.AUTO_NEW_TAB_GUARD_JS, null)
    }
    if (viewModel.bypassCopyRestrictions.value) {
        view.evaluateJavascript(AdBlockerEngine.BYPASS_COPY_RESTRICTIONS_JS, null)
    }
    view.evaluateJavascript(AdBlockerEngine.AUDIO_MONITOR_JS, null)
    view.evaluateJavascript(AdBlockerEngine.MOUSE_COMPAT_JS, null)
    if (hasHardwareMouseAttached()) {
        view.evaluateJavascript("window.__xopSetMousePresent && window.__xopSetMousePresent(true);", null)
    }
    view.evaluateJavascript(AdBlockerEngine.FULLSCREEN_ORIENTATION_JS, null)
    view.evaluateJavascript(AdBlockerEngine.DOWNLOAD_COMPAT_JS, null)
    if (!viewModel.isVideoDetectorEffectivelyHidden()) {
        view.evaluateJavascript(AdBlockerEngine.VIDEO_SNIFFER_JS, null)
    }
}

private fun hasHardwareMouseAttached(): Boolean {
    return runCatching {
        InputDevice.getDeviceIds().any { id ->
            val dev = InputDevice.getDevice(id) ?: return@any false
            val sources = dev.sources
            (sources and InputDevice.SOURCE_MOUSE) == InputDevice.SOURCE_MOUSE ||
                (sources and InputDevice.SOURCE_TOUCHPAD) == InputDevice.SOURCE_TOUCHPAD
        }
    }.getOrDefault(false)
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

private fun currentHostFromWebView(webView: WebView): String? {
    val u = webView.url ?: return null
    return runCatching { Uri.parse(u).host?.lowercase(Locale.ROOT)?.removePrefix("www.") }.getOrNull()
}

@SuppressLint("SetJavaScriptEnabled")
private fun createOAuthPopupWebView(
    context: Context,
    defaultUserAgent: String,
    darkMode: Boolean,
    viewModel: BrowserViewModel,
    parentTabId: String,
    pageHost: String?
): WebView {
    val popup = WebView(context)
    popup.setBackgroundColor(Color.parseColor(if (darkMode) "#121212" else "#FFFFFF"))
    popup.settings.apply {
        javaScriptEnabled = true
        domStorageEnabled = true
        databaseEnabled = true
        javaScriptCanOpenWindowsAutomatically = true
        setSupportMultipleWindows(false)
        useWideViewPort = true
        loadWithOverviewMode = true
        userAgentString = defaultUserAgent
        allowFileAccess = false
        allowContentAccess = false
        mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
    }
    BrowserViewModel.applyDarkModeToWebView(popup, darkMode)
    runCatching {
        CookieManager.getInstance().setAcceptCookie(true)
        CookieManager.getInstance().setAcceptThirdPartyCookies(popup, true)
    }
    popup.webChromeClient = object : WebChromeClient() {
        override fun onCloseWindow(window: WebView?) {
            viewModel.dismissPopupWebView(window ?: popup)
            runCatching { popup.destroy() }
        }
    }
    popup.webViewClient = object : WebViewClient() {
        override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
            val uri = request?.url ?: return false
            val scheme = uri.scheme?.lowercase(Locale.ROOT).orEmpty()
            return if (scheme == "http" || scheme == "https") false else true
        }

        override fun onPageFinished(view: WebView?, url: String?) {
            super.onPageFinished(view, url)
            val h = url?.let { runCatching { Uri.parse(it).host?.lowercase(Locale.ROOT) }.getOrNull() }
            if (h != null && (viewModel.adBlocker.isOAuthHost(h) || (pageHost != null && h.endsWith(pageHost)))) {
                runCatching { CookieManager.getInstance().flush() }
            }
        }
    }
    popup.addJavascriptInterface(XopenerDownloadBridge(popup, viewModel), "XopenerDownload")
    popup.setDownloadListener { dlUrl, ua, cd, mime, _ ->
        handleWebViewDownload(
            webView = popup,
            viewModel = viewModel,
            url = dlUrl,
            userAgent = ua,
            contentDisposition = cd,
            mimetype = mime,
            referer = popup.url ?: parentTabId
        )
        viewModel.dismissPopupWebView(popup)
        runCatching { popup.destroy() }
    }
    return popup
}

private fun handleWebViewDownload(
    webView: WebView,
    viewModel: BrowserViewModel,
    url: String,
    userAgent: String?,
    contentDisposition: String?,
    mimetype: String?,
    referer: String?
) {
    val lower = url.trim().lowercase(Locale.ROOT)
    when {
        lower.startsWith("http://") || lower.startsWith("https://") -> {
            viewModel.requestDirectDownload(
                url = url.trim(),
                userAgent = userAgent,
                contentDisposition = contentDisposition,
                mimeType = mimetype,
                referer = referer
            )
        }
        lower.startsWith("data:") -> {
            viewModel.requestDataUrlDownload(
                dataUrl = url,
                fileName = contentDisposition?.let {
                    android.webkit.URLUtil.guessFileName(url, it, mimetype)
                },
                mimeType = mimetype
            )
        }
        lower.startsWith("blob:") -> {
            val guessedName = android.webkit.URLUtil.guessFileName(url, contentDisposition, mimetype)
            forwardBlobUrlToBridge(webView, url, mimetype.orEmpty(), guessedName)
        }
    }
}

private fun forwardBlobUrlToBridge(
    webView: WebView,
    blobUrl: String,
    mimeHint: String,
    guessedName: String
) {
    val safeUrl = org.json.JSONObject.quote(blobUrl)
    val safeMime = org.json.JSONObject.quote(mimeHint)
    val safeName = org.json.JSONObject.quote(guessedName)
    val fetchJs = """
        (function(){
          try {
            var u = $safeUrl;
            var m = $safeMime;
            var n = $safeName;
            fetch(u).then(function(r){ return r.blob(); }).then(function(b){
              var fr = new FileReader();
              fr.onloadend = function(){
                if (fr.result && window.XopenerDownload && typeof window.XopenerDownload.saveBase64Download === 'function') {
                  window.XopenerDownload.saveBase64Download(String(fr.result), n, b.type || m || 'application/octet-stream');
                }
              };
              fr.readAsDataURL(b);
            }).catch(function(){
              if (window.XopenerDownload && typeof window.XopenerDownload.onDownloadError === 'function') {
                window.XopenerDownload.onDownloadError('İndirme verisi alınamadı');
              }
            });
          } catch(e){}
        })();
    """.trimIndent()
    webView.evaluateJavascript(fetchJs, null)
}
