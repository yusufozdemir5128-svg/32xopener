package com.example.ui.browser

import android.annotation.SuppressLint
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color
import android.net.Uri
import android.os.Message
import android.webkit.CookieManager
import android.webkit.DownloadListener
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import com.example.adblock.AdBlockerEngine
import com.example.data.BrowserTab
import com.example.data.XOPENER_ASSET_HOST
import com.example.data.XOPENER_HOME_URL
import com.example.data.XOPENER_ORIGIN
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
}

@SuppressLint("SetJavaScriptEnabled")
fun createConfiguredWebView(
    context: Context,
    tab: BrowserTab,
    viewModel: BrowserViewModel,
    darkMode: Boolean,
    onMessage: (String) -> Unit
): WebView {
    val webView = WebView(context)
    webView.setBackgroundColor(Color.parseColor(if (darkMode) "#121212" else "#F4F5F8"))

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
    }

    webView.webViewClient = object : WebViewClient() {
        @Volatile
        private var currentPageHost: String? = null

        override fun shouldInterceptRequest(
            view: WebView?,
            request: WebResourceRequest?
        ): WebResourceResponse? {
            val req = request ?: return null
            val uri = req.url ?: return null
            val host = uri.host?.lowercase(Locale.ROOT)

            // Serve active Xopener HTML (custom user-updated HTML or bundled default) on a genuine HTTPS origin
            if (host == XOPENER_ASSET_HOST) {
                return if (uri.path == "/assets/xopener.html") {
                    try {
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
                } else {
                    // Prevent stray requests (like /favicon.ico) on the local virtual host
                    viewModel.adBlocker.createEmptyBlockedResponse()
                }
            }

            // Never run ad blocker inside the local Xopener home screen
            if (tab.isHome && req.isForMainFrame) return null

            val shouldBlock = viewModel.adBlocker.shouldBlockRequest(
                tabId = tab.id,
                requestUri = uri,
                pageHost = currentPageHost,
                isMainFrame = req.isForMainFrame
            )
            if (shouldBlock) {
                view?.post { viewModel.onRequestBlocked(tab.id) }
                return viewModel.adBlocker.createEmptyBlockedResponse()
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
                "http", "https" -> false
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
                            view?.loadUrl(fallback)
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
            injectCosmeticFilterIfNeeded(view, url, currentPageHost, viewModel, tab.isHome)
        }

        override fun onPageFinished(view: WebView?, url: String?) {
            super.onPageFinished(view, url)
            if (url != null && view != null) {
                currentPageHost = runCatching {
                    Uri.parse(url).host?.lowercase(Locale.ROOT)?.removePrefix("www.")
                }.getOrNull()
                injectCosmeticFilterIfNeeded(view, url, currentPageHost, viewModel, tab.isHome)
                viewModel.onTabPageFinished(
                    tabId = tab.id,
                    url = url,
                    title = view.title,
                    canBack = view.canGoBack(),
                    canForward = view.canGoForward()
                )
            }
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
            val targetUrl = hitResult?.extra
            val pageHost = view?.url?.let {
                runCatching { Uri.parse(it).host?.lowercase(Locale.ROOT)?.removePrefix("www.") }.getOrNull()
            }

            if (!isUserGesture && viewModel.adBlocker.settings.popupBlockEnabled) {
                return false
            }

            if (!targetUrl.isNullOrBlank()) {
                if (viewModel.adBlocker.shouldBlockPopup(targetUrl, pageHost)) {
                    viewModel.onRequestBlocked(tab.id)
                    return false
                }
                if (targetUrl.startsWith("http://") || targetUrl.startsWith("https://")) {
                    viewModel.openNewTab(targetUrl, makeActive = true)
                    return false
                }
            }

            // Handle JS-triggered window.open() via a temporary transport WebView
            val transport = resultMsg?.obj as? WebView.WebViewTransport ?: return false
            val tempWebView = WebView(context)
            tempWebView.settings.javaScriptEnabled = false
            tempWebView.webViewClient = object : WebViewClient() {
                override fun shouldOverrideUrlLoading(
                    temp: WebView?,
                    req: WebResourceRequest?
                ): Boolean {
                    val dest = req?.url?.toString().orEmpty()
                    if (dest.startsWith("http://") || dest.startsWith("https://")) {
                        if (viewModel.adBlocker.shouldBlockPopup(dest, pageHost)) {
                            viewModel.onRequestBlocked(tab.id)
                        } else {
                            viewModel.openNewTab(dest, makeActive = true)
                        }
                    }
                    temp?.destroy()
                    return true
                }
            }
            transport.webView = tempWebView
            resultMsg.sendToTarget()
            return true
        }
    }

    webView.setDownloadListener(DownloadListener { url, _, _, _, _ ->
        val lower = url.lowercase(Locale.ROOT)
        if (lower.startsWith("http://") || lower.startsWith("https://")) {
            launchExternalIntent(context, Intent(Intent.ACTION_VIEW, Uri.parse(url)), onMessage)
            onMessage("İndirme başlatıldı…")
        }
    })

    webView.loadUrl(if (tab.isHome) XOPENER_HOME_URL else tab.url)
    return webView
}

private fun injectCosmeticFilterIfNeeded(
    view: WebView?,
    url: String?,
    pageHost: String?,
    viewModel: BrowserViewModel,
    isHome: Boolean
) {
    if (view == null || url == null || isHome) return
    if (url.startsWith(XOPENER_ORIGIN)) return
    val settings = viewModel.adBlocker.settings
    if (!settings.enabled || !settings.cosmeticEnabled) return
    if (pageHost != null && settings.whitelistedHosts.contains(pageHost)) return
    view.evaluateJavascript(AdBlockerEngine.COSMETIC_FILTER_JS, null)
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
