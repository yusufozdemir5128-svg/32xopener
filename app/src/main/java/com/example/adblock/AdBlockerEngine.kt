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

        // Check exact host and all parent domains
        if (isDomainBlocked(host)) {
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

    fun createEmptyBlockedResponse(): WebResourceResponse {
        return WebResourceResponse(
            "text/plain",
            "UTF-8",
            204,
            "No Content",
            mapOf("Cache-Control" to "no-store"),
            ByteArrayInputStream(ByteArray(0))
        )
    }

    fun isDomainBlocked(rawHost: String): Boolean {
        var host = rawHost.lowercase(Locale.ROOT).trimEnd('.')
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

        // Lightweight media observer + background-playback Page Visibility guard
        val AUDIO_MONITOR_JS: String = """
            (function(){
              if(window.__xopAudioMonitorDone || !window.XopenerAudio) return;
              window.__xopAudioMonitorDone = true;
              var lastState = null;
              var lastPlayingAt = 0;
              function hasActiveMedia(){
                try {
                  var nodes = document.querySelectorAll('audio,video');
                  for (var i = 0; i < nodes.length; i++) {
                    var el = nodes[i];
                    if (!el.paused && !el.ended && !el.muted && el.volume > 0 && el.readyState >= 1) {
                      return true;
                    }
                  }
                } catch(e){}
                return false;
              }
              function shouldKeepVisible(){
                return hasActiveMedia() || (Date.now() - lastPlayingAt < 4000);
              }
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
                    window.XopenerAudio.setPlaying(playing);
                  }
                } catch(e){}
              }
              ['play','playing','pause','ended','emptied','volumechange','abort'].forEach(function(evt){
                document.addEventListener(evt, checkAudio, true);
              });
              setInterval(checkAudio, 1200);
              checkAudio();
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
