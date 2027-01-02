package com.example.adblock

import android.net.Uri
import android.webkit.WebResourceResponse
import java.io.ByteArrayInputStream
import java.io.File
import java.nio.charset.StandardCharsets
import java.util.Locale

/**
 * High-performance ABP / uBlock Origin / AdGuard / hosts / dnsmasq rule engine.
 *
 * Key capabilities:
 * - Network rules: host blocks, `$3p`/`$1p`, `$domain=`/`$from=` include & exclude scopes,
 *   resource-type modifiers (`$script`, `$xhr`, `$subdocument`, `$image`, `$stylesheet`, `$media`, `$font`, `$ping`, `$object`),
 *   path & query matching with `*` wildcards and `^` boundary anchors, `$important`, `$badfilter`
 * - Generic domain-scoped & high-confidence URL/path rules (`G|` / `GE|`)
 * - Full `@@||` exception support (overrides built-in & custom blocks)
 * - Safe pure-CSS cosmetic filtering (`domain##selector` & `domain#@#selector` exceptions)
 * - Safe handling when Android WebView omits `Sec-Fetch-Dest` (never falsely blocks player APIs via negated rules)
 * - Non-breaking surrogate responses (enhanced `google.ima` stub, empty VAST XML, `{}`, `1x1.gif`) so videos start smoothly
 */
internal object AdBlockRuleEngine {
    const val FLAG_3P = 1
    const val FLAG_1P = 1 shl 1
    const val FLAG_IMPORTANT = 1 shl 2
    const val FLAG_TYPE_SCRIPT = 1 shl 3
    const val FLAG_TYPE_XHR = 1 shl 4
    const val FLAG_TYPE_SUBDOC = 1 shl 5
    const val FLAG_TYPE_IMAGE = 1 shl 6
    const val FLAG_TYPE_STYLESHEET = 1 shl 7
    const val FLAG_TYPE_MEDIA = 1 shl 8
    const val FLAG_TYPE_FONT = 1 shl 9
    const val FLAG_TYPE_PING = 1 shl 10
    const val FLAG_TYPE_OBJECT = 1 shl 11
    const val FLAG_TYPE_NEGATED = 1 shl 12

    const val ALL_TYPE_FLAGS =
        FLAG_TYPE_SCRIPT or FLAG_TYPE_XHR or FLAG_TYPE_SUBDOC or FLAG_TYPE_IMAGE or
            FLAG_TYPE_STYLESHEET or FLAG_TYPE_MEDIA or FLAG_TYPE_FONT or FLAG_TYPE_PING or FLAG_TYPE_OBJECT

    private const val OPT_SKIP = -1
    private const val OPT_OK = 0
    private const val OPT_BADFILTER = 1

    private const val MAX_COSMETIC_SELECTORS_PER_PAGE = 450
    private const val MAX_COSMETIC_SELECTOR_LENGTH = 220

    private val DOMAIN_TOKEN_REGEX = Regex("^[a-z0-9_.-]+\\.(?:[a-z]{2,}|xn--[a-z0-9-]{2,})$")
    private val WHITESPACE_REGEX = Regex("\\s+")

    // 43-byte 1x1 transparent GIF (prevents broken-image error loops in players & scripts)
    private val TRANSPARENT_GIF_BYTES = byteArrayOf(
        0x47, 0x49, 0x46, 0x38, 0x39, 0x61, 0x01, 0x00, 0x01, 0x00,
        0x80.toByte(), 0x00, 0x00, 0xFF.toByte(), 0xFF.toByte(), 0xFF.toByte(),
        0x00, 0x00, 0x00, 0x21, 0xF9.toByte(), 0x04, 0x01, 0x00, 0x00, 0x00, 0x00,
        0x2C, 0x00, 0x00, 0x00, 0x00, 0x01, 0x00, 0x01, 0x00, 0x00, 0x02, 0x02,
        0x44, 0x01, 0x00, 0x3B
    )
    private val EMPTY_BYTES = ByteArray(0)
    private val NOOP_JS_BYTES = "/*xop*/".toByteArray(StandardCharsets.UTF_8)
    private val EMPTY_JSON_BYTES = "{}".toByteArray(StandardCharsets.UTF_8)
    private val EMPTY_VAST_BYTES = "<?xml version=\"1.0\" encoding=\"UTF-8\"?><VAST version=\"3.0\"></VAST>".toByteArray(StandardCharsets.UTF_8)
    private val EMPTY_HTML_BYTES = "<!doctype html><html><body></body></html>".toByteArray(StandardCharsets.UTF_8)

    // Enhanced google.ima noop surrogate (mirrors uBlock Origin's google-ima.js)
    // Provides AdsManager/AdsLoader/AdError stubs so IMA-gated video players start content immediately.
    private val GOOGLE_IMA_STUB_BYTES = """
        (function(){
          if(window.google&&window.google.ima&&window.google.ima.AdsLoader)return;
          window.google=window.google||{};
          var noop=function(){};
          var AdEventType={AD_BREAK_READY:'adBreakReady',AD_BUFFERING:'adBuffering',AD_METADATA:'adMetadata',ALL_ADS_COMPLETED:'allAdsCompleted',CLICK:'click',COMPLETE:'complete',CONTENT_PAUSE_REQUESTED:'contentPauseRequested',CONTENT_RESUME_REQUESTED:'contentResumeRequested',DURATION_CHANGE:'durationChange',FIRST_QUARTILE:'firstQuartile',IMPRESSION:'impression',INTERACTION:'interaction',LINEAR_CHANGED:'linearChanged',LOADED:'loaded',LOG:'log',MIDPOINT:'midpoint',PAUSED:'pause',RESUMED:'resume',SKIPPABLE_STATE_CHANGED:'skippableStateChanged',SKIPPED:'skip',STARTED:'start',THIRD_QUARTILE:'thirdQuartile',USER_CLOSE:'userClose',VOLUME_CHANGED:'volumeChange',VOLUME_MUTED:'volumeMuted'};
          var AdErrorEventType={AD_ERROR:'adError'};
          var AdsManagerLoadedEventType={ADS_MANAGER_LOADED:'adsManagerLoaded'};
          function AdDisplayContainer(){this.initialize=noop;this.destroy=noop;}
          function AdsRequest(){this.adTagUrl='';this.linearAdSlotWidth=0;this.linearAdSlotHeight=0;this.nonLinearAdSlotWidth=0;this.nonLinearAdSlotHeight=0;this.setAdWillAutoPlay=noop;this.setAdWillPlayMuted=noop;this.setContinuousPlayback=noop;}
          function AdError(msg){this._m=msg||'blocked';}
          AdError.prototype={getErrorCode:function(){return 1009;},getMessage:function(){return this._m;},getType:function(){return 'adPlayError';},getInnerError:function(){return null;}};
          function AdErrorEvent(err){this._e=err||new AdError();}
          AdErrorEvent.prototype={getError:function(){return this._e;},getUserRequestContext:function(){return null;}};
          function AdsManager(){this._l={};}
          AdsManager.prototype={
            addEventListener:function(t,cb){if(!this._l[t])this._l[t]=[];this._l[t].push(cb);},
            removeEventListener:function(t,cb){var a=this._l[t];if(!a)return;var i=a.indexOf(cb);if(i>=0)a.splice(i,1);},
            init:noop,start:noop,stop:noop,pause:noop,resume:noop,skip:noop,resize:noop,destroy:noop,
            collapse:noop,expand:noop,setVolume:noop,getVolume:function(){return 0;},
            getRemainingTime:function(){return 0;},getCuePoints:function(){return [];},
            isCustomClickTrackingUsed:function(){return false;},isCustomPlaybackUsed:function(){return false;},
            updateAdsRenderingSettings:noop
          };
          function AdsManagerLoadedEvent(){this._m=new AdsManager();}
          AdsManagerLoadedEvent.prototype={getAdsManager:function(){return this._m;},getUserRequestContext:function(){return null;}};
          function AdsLoader(){this._l={};}
          AdsLoader.prototype={
            addEventListener:function(t,cb){if(!this._l[t])this._l[t]=[];this._l[t].push(cb);},
            removeEventListener:function(t,cb){var a=this._l[t];if(!a)return;var i=a.indexOf(cb);if(i>=0)a.splice(i,1);},
            contentComplete:noop,destroy:noop,getSettings:function(){return{setVpaidMode:noop,setLocale:noop,setNumRedirects:noop,setDisableCustomPlaybackForIOS10Plus:noop,setAutoPlayAdBreaks:noop,setSessionId:noop,setFeatureFlags:noop,getLocale:function(){return 'en';}};},
            requestAds:function(){
              var self=this;
              setTimeout(function(){
                var list=self._l[AdErrorEventType.AD_ERROR]||[];
                var ev=new AdErrorEvent(new AdError('Ad blocked'));
                for(var i=0;i<list.length;i++){try{list[i](ev);}catch(e){}}
              },0);
            }
          };
          function AdsRenderingSettings(){}
          window.google.ima={
            VERSION:'3.0.0',
            AdDisplayContainer:AdDisplayContainer,
            AdsLoader:AdsLoader,
            AdsManager:AdsManager,
            AdsRequest:AdsRequest,
            AdsRenderingSettings:AdsRenderingSettings,
            AdError:AdError,
            AdErrorEvent:{Type:AdErrorEventType},
            AdEvent:{Type:AdEventType},
            AdsManagerLoadedEvent:{Type:AdsManagerLoadedEventType},
            ViewMode:{NORMAL:'normal',FULLSCREEN:'fullscreen'},
            CompanionAdSelectionSettings:function(){},
            UiElements:{AD_ATTRIBUTION:'adAttribution',COUNTDOWN:'countdown'},
            ImaSdkSettings:{VpaidMode:{DISABLED:0,ENABLED:1,INSECURE:2}},
            settings:{setVpaidMode:noop,setLocale:noop,setNumRedirects:noop,setDisableCustomPlaybackForIOS10Plus:noop,setAutoPlayAdBreaks:noop,setPlayerType:noop,setPlayerVersion:noop,setSessionId:noop,setFeatureFlags:noop,getLocale:function(){return 'en';}}
          };
        })();
    """.trimIndent().toByteArray(StandardCharsets.UTF_8)

    private val BLOCKED_HEADERS = mapOf(
        "Cache-Control" to "no-store",
        "Access-Control-Allow-Origin" to "*"
    )

    private val MULTI_PART_TLDS = hashSetOf(
        "com.tr", "net.tr", "org.tr", "gov.tr", "edu.tr", "bel.tr", "gen.tr", "av.tr", "info.tr",
        "co.uk", "org.uk", "gov.uk", "ac.uk", "me.uk",
        "com.au", "net.au", "org.au", "com.br", "com.mx", "com.ar", "co.jp", "co.kr",
        "co.in", "co.za", "co.nz", "com.sg", "com.hk", "com.tw", "com.cn", "com.ru", "com.ua", "com.pl"
    )

    // Exact root domains that must NEVER be turned into blanket whole-domain blocks by generic lists
    val PROTECTED_ROOT_DOMAINS: HashSet<String> = hashSetOf(
        "google.com", "google.com.tr", "youtube.com", "youtu.be", "googlevideo.com", "ytimg.com",
        "gstatic.com", "googleapis.com", "ggpht.com", "googleusercontent.com",
        "cloudflare.com", "cdnjs.cloudflare.com", "challenges.cloudflare.com", "cloudflareinsights.com",
        "cloudflarestream.com", "videodelivery.net",
        "jsdelivr.net", "cdn.jsdelivr.net", "unpkg.com", "esm.sh",
        "github.com", "githubusercontent.com", "raw.githubusercontent.com", "githubassets.com", "gitlab.com",
        "facebook.com", "fbcdn.net", "instagram.com", "cdninstagram.com", "whatsapp.com", "whatsapp.net",
        "x.com", "twitter.com", "twimg.com", "t.co",
        "reddit.com", "redditstatic.com", "redditmedia.com", "redd.it",
        "wikipedia.org", "wikimedia.org", "wikimediafoundation.org",
        "twitch.tv", "ttvnw.net", "jtvnw.net", "twitchcdn.net", "spotify.com", "scdn.co", "spotifycdn.com",
        "apple.com", "icloud.com", "mzstatic.com",
        "microsoft.com", "live.com", "office.com", "office.net", "bing.com", "azureedge.net",
        "amazon.com", "amazonaws.com", "cloudfront.net", "akamaihd.net", "akamaized.net", "fastly.net",
        "hcaptcha.com", "recaptcha.net", "netflix.com", "nflxvideo.net",
        "discord.com", "discordapp.com", "discordapp.net", "telegram.org", "t.me",
        "tiktok.com", "tiktokcdn.com", "tiktokcdn-eu.com", "tiktokcdn-us.com", "tiktokv.com",
        "ttwstatic.com", "ibytedtos.com", "ibyteimg.com", "byteoversea.com", "muscdn.com",
        "vimeo.com", "vimeocdn.com", "dailymotion.com", "dmcdn.net",
        "jquery.com", "code.jquery.com", "bootstrapcdn.com", "fontawesome.com", "use.fontawesome.com",
        "stripe.com", "paypal.com", "paypalobjects.com", "shopify.com", "wordpress.com", "wp.com",
        // Common legitimate video player libraries & streaming CDNs
        "jwplayer.com", "jwplatform.com", "jwpcdn.com", "bitmovin.com",
        "brightcove.com", "brightcove.net", "bcovlive.com", "kaltura.com",
        "plyr.io", "zencdn.net", "videojs.com", "flowplayer.com",
        "b-cdn.net", "bunnycdn.com", "mux.com", "mux.video", "wistia.com", "wistia.net",
        "streamable.com", "vidyard.com", "loom.com", "rumble.com", "odysee.com", "kick.com",
        "vk.com", "vkuser.net", "ok.ru", "mycdn.me", "rutube.ru", "soundcloud.com", "sndcdn.com",
        "phncdn.com", "pornhub.com", "xvideos-cdn.com", "xnxx-cdn.com"
    )

    private val SAFE_REDIRECT_TOKENS = arrayOf(
        "noop", "empty", "blank", "1x1", "2x2", "32x32", "google-ima", "vast"
    )

    private val UNSAFE_COSMETIC_TOKENS = arrayOf(
        ":has-text(", ":xpath(", ":upward(", ":remove(", ":style(", ":matches-css(",
        ":matches-attr(", ":min-text-length(", ":watch-attr(", ":others(", ":has(",
        "+js(", "{", "}", "<", ">", "/*"
    )

    private val DANGEROUS_COSMETIC_SELECTORS = hashSetOf(
        "*", "html", "body", "head", "main", "video", "audio", "iframe", "div", "span", "a", "p", "img",
        "#player", ".player", ".video-player", ".mgp_videowrapper", "[id=\"player\"]", "[id=\"video\"]"
    )

    private val VIDEO_AD_HINT_TOKENS = arrayOf(
        "/vast", "/vmap", "/preroll", "/midroll", "/postroll", "/pre-roll", "/mid-roll", "/post-roll",
        "/pagead/", "/doubleclick", "/adserver", "/adservice", "/ima3", "/show_ad", "/_xa/",
        "/ad_banner", "/video_ad", "/video-ad", "/videoad", "/ad-slot", "/adunit", "/ads/", "/adv/",
        "/promo_video", "trafficjunky", "adtng", "magsrv", "pemsrv", "exoclick", "exosrv",
        "exdynsrv", "tsyndicate", "juicyads", "adxpansion", "popads", "popcash", "realsrv",
        "adsterra", "twinrdsrv", "twinrdsyn"
    )

    private val VIDEO_API_SAFE_TOKENS = arrayOf(
        "/get_media", "/getmedia", "/video/media", "/hls/", "/dash/",
        "/master.m3u8", "/playlist.m3u8", "/manifest.mpd", "/videoplayback"
    )

    data class ScopedRule(
        val flags: Int,
        val pathPattern: String, // empty = whole host, otherwise lowercase prefix/substring/wildcard pattern
        val isAnchoredPath: Boolean, // true = starts at beginning of path, false = substring match in path+query
        val includeDomains: Array<String>?,
        val excludeDomains: Array<String>?
    ) {
        fun matchesRequest(
            lowerPath: String,
            lowerPathAndQuery: String,
            isThirdParty: Boolean,
            requestTypeFlag: Int,
            contextHost: String?,
            refererHost: String?,
            isExceptionRule: Boolean
        ): Boolean {
            if ((flags and FLAG_3P) != 0 && !isThirdParty) return false
            if ((flags and FLAG_1P) != 0 && isThirdParty) return false

            val ruleTypes = flags and ALL_TYPE_FLAGS
            if (ruleTypes != 0) {
                val isNeg = (flags and FLAG_TYPE_NEGATED) != 0
                if (requestTypeFlag == 0) {
                    // Android WebView sometimes omits Sec-Fetch-Dest.
                    // - On negated blocking rules ($~image, $~stylesheet), NEVER block unknown types (breaks video players!).
                    // - On exception rules (@@||), match generously so unbreak rules stay active.
                    // - On positive blocking rules ($script, $xhr, $subdocument, $ping), allow only when specifically scoped.
                    if (!isExceptionRule) {
                        if (isNeg) return false
                        val hasStrongScope = (includeDomains != null && includeDomains.isNotEmpty()) ||
                            pathPattern.length >= 6
                        val isLikelyScriptOrXhr = (ruleTypes and (FLAG_TYPE_SCRIPT or FLAG_TYPE_XHR or FLAG_TYPE_SUBDOC or FLAG_TYPE_PING)) != 0
                        if (!hasStrongScope || !isLikelyScriptOrXhr) return false
                    }
                } else {
                    val typeMatches = (ruleTypes and requestTypeFlag) != 0
                    if (!isNeg && !typeMatches) return false
                    if (isNeg && typeMatches) return false
                }
            }

            if (pathPattern.isNotEmpty()) {
                val haystack = if (isAnchoredPath && !pathPattern.contains('?')) lowerPath else lowerPathAndQuery
                if (haystack.isEmpty() || !matchesPattern(haystack, pathPattern, isAnchoredPath)) return false
            }

            if (excludeDomains != null && excludeDomains.isNotEmpty()) {
                if (matchesAnyDomain(contextHost, excludeDomains) ||
                    (refererHost != null && matchesAnyDomain(refererHost, excludeDomains))
                ) {
                    return false
                }
            }
            if (includeDomains != null && includeDomains.isNotEmpty()) {
                val incMatch = matchesAnyDomain(contextHost, includeDomains) ||
                    (refererHost != null && matchesAnyDomain(refererHost, includeDomains))
                if (!incMatch) return false
            }
            return true
        }
    }

    class CompiledFilterRules(
        val hostBlocked: HashSet<String> = HashSet(),
        val thirdPartyBlocked: HashSet<String> = HashSet(),
        val exceptionDomains: HashSet<String> = HashSet(),
        val pathBlocked: HashMap<String, MutableList<String>> = HashMap(),
        val thirdPartyPathBlocked: HashMap<String, MutableList<String>> = HashMap(),
        val scopedBlockByHost: HashMap<String, MutableList<ScopedRule>> = HashMap(),
        val scopedExceptionByHost: HashMap<String, MutableList<ScopedRule>> = HashMap(),
        val importantByHost: HashMap<String, MutableList<ScopedRule>> = HashMap(),
        // Generic URL-pattern rules indexed by triggering page domain (super fast O(1) lookup per page!)
        val genericBlockByPageDomain: HashMap<String, MutableList<ScopedRule>> = HashMap(),
        val genericExceptionByPageDomain: HashMap<String, MutableList<ScopedRule>> = HashMap(),
        val globalGenericBlocks: MutableList<ScopedRule> = ArrayList(),
        // Pure CSS cosmetic hiding rules & exceptions indexed by target page domain
        val cosmeticByDomain: HashMap<String, MutableList<String>> = HashMap(),
        val cosmeticExceptionsByDomain: HashMap<String, HashSet<String>> = HashMap()
    )

    data class RequestContext(
        val normalizedHost: String,
        val lowerPath: String,
        val lowerQuery: String?,
        val lowerPathAndQuery: String,
        val requestTypeFlag: Int,
        val isThirdParty: Boolean,
        val isSameOrParentOfPage: Boolean,
        val isSameSiteToPage: Boolean,
        val isKnownVideoCdn: Boolean,
        val isVideoApiPath: Boolean,
        val isVideoContentAsset: Boolean,
        val isVideoAdHint: Boolean,
        val pageHost: String?,
        val refererHost: String?
    )

    fun extractHostFromUrl(rawUrl: String?): String? {
        if (rawUrl.isNullOrBlank()) return null
        val start = rawUrl.indexOf("://")
        val afterScheme = if (start >= 0) start + 3 else 0
        var end = rawUrl.length
        for (i in afterScheme until rawUrl.length) {
            val c = rawUrl[i]
            if (c == '/' || c == '?' || c == '#' || c == ':') {
                end = i
                break
            }
        }
        if (end <= afterScheme) return null
        val raw = rawUrl.substring(afterScheme, end).lowercase(Locale.ROOT).trimEnd('.')
        return if (raw.startsWith("www.")) raw.substring(4) else raw
    }

    private fun getHeaderIgnoreCase(headers: Map<String, String>?, key: String, lowerKey: String): String? {
        if (headers.isNullOrEmpty()) return null
        headers[key]?.let { return it }
        headers[lowerKey]?.let { return it }
        for ((k, v) in headers) {
            if (k.equals(key, ignoreCase = true)) return v
        }
        return null
    }

    private fun baseDomainOf(host: String): String {
        val lastDot = host.lastIndexOf('.')
        if (lastDot <= 0) return host
        val prevDot = host.lastIndexOf('.', lastDot - 1)
        if (prevDot < 0) return host
        val lastTwo = host.substring(prevDot + 1)
        if (MULTI_PART_TLDS.contains(lastTwo)) {
            val thirdDot = host.lastIndexOf('.', prevDot - 1)
            return if (thirdDot >= 0) host.substring(thirdDot + 1) else host
        }
        return lastTwo
    }

    private fun isSameSite(hostA: String, hostB: String): Boolean {
        if (hostA == hostB) return true
        if (hostA.endsWith(".$hostB") || hostB.endsWith(".$hostA")) return true
        return baseDomainOf(hostA) == baseDomainOf(hostB)
    }

    fun buildRequestContext(
        requestUri: Uri,
        rawHostLower: String,
        normalizedPageHost: String?,
        requestHeaders: Map<String, String>?
    ): RequestContext {
        val cleanHost = rawHostLower.trimEnd('.').let { if (it.startsWith("www.")) it.substring(4) else it }
        val encodedPath = requestUri.encodedPath
        val lowerPath = if (encodedPath.isNullOrEmpty()) "" else encodedPath.lowercase(Locale.ROOT)
        val encodedQuery = requestUri.encodedQuery
        val lowerQuery = if (encodedQuery.isNullOrEmpty()) null else encodedQuery.lowercase(Locale.ROOT)
        val lowerPathAndQuery = if (lowerQuery != null) "$lowerPath?$lowerQuery" else lowerPath

        val refererRaw = getHeaderIgnoreCase(requestHeaders, "Referer", "referer")
        val refererHost = extractHostFromUrl(refererRaw)

        val sameOrParentOfPage = normalizedPageHost != null &&
            (cleanHost == normalizedPageHost || normalizedPageHost.endsWith(".$cleanHost"))
        val sameSiteToPage = normalizedPageHost != null && isSameSite(cleanHost, normalizedPageHost)
        val sameSiteToReferer = refererHost != null && isSameSite(cleanHost, refererHost)
        val isThirdParty = if (normalizedPageHost == null && refererHost == null) {
            false
        } else {
            !sameSiteToPage && !sameSiteToReferer
        }

        val secFetchDest = getHeaderIgnoreCase(requestHeaders, "Sec-Fetch-Dest", "sec-fetch-dest")
            ?.lowercase(Locale.ROOT)
        val accept = getHeaderIgnoreCase(requestHeaders, "Accept", "accept")
            ?.lowercase(Locale.ROOT)

        val reqTypeFlag = classifyRequestType(secFetchDest, accept, lowerPath, lowerQuery)

        val isVideoExt = lowerPath.endsWith(".m3u8") || lowerPath.endsWith(".mpd") ||
            lowerPath.endsWith(".ts") || lowerPath.endsWith(".m4s") ||
            lowerPath.endsWith(".mp4") || lowerPath.endsWith(".m4v") ||
            lowerPath.endsWith(".webm") || lowerPath.endsWith(".mkv") ||
            lowerPath.endsWith(".mov") || lowerPath.endsWith(".vtt") ||
            lowerPath.endsWith(".srt") || lowerPath.endsWith(".key")
        val isVideoAccept = accept != null && (
            accept.contains("application/vnd.apple.mpegurl") ||
                accept.contains("application/x-mpegurl") ||
                accept.contains("application/dash+xml") ||
                accept.startsWith("video/")
            )
        val isVideoApiSafe = VIDEO_API_SAFE_TOKENS.any { lowerPath.contains(it) }
        val isVideoContentAsset = isVideoExt || isVideoAccept || isVideoApiSafe || secFetchDest == "video"
        val isKnownVideoCdn = matchesDomainSet(cleanHost, PROTECTED_ROOT_DOMAINS)

        val isVideoAdHint = VIDEO_AD_HINT_TOKENS.any { lowerPath.contains(it) || cleanHost.contains(it) } ||
            (lowerQuery != null && (
                lowerQuery.contains("vast=") || lowerQuery.contains("vmap=") ||
                    lowerQuery.contains("preroll") || lowerQuery.contains("ad_type=") ||
                    lowerQuery.contains("adunit=")
                ))

        return RequestContext(
            normalizedHost = cleanHost,
            lowerPath = lowerPath,
            lowerQuery = lowerQuery,
            lowerPathAndQuery = lowerPathAndQuery,
            requestTypeFlag = reqTypeFlag,
            isThirdParty = isThirdParty,
            isSameOrParentOfPage = sameOrParentOfPage,
            isSameSiteToPage = sameSiteToPage,
            isKnownVideoCdn = isKnownVideoCdn,
            isVideoApiPath = isVideoApiSafe,
            isVideoContentAsset = isVideoContentAsset,
            isVideoAdHint = isVideoAdHint,
            pageHost = normalizedPageHost,
            refererHost = refererHost
        )
    }

    private fun classifyRequestType(
        secFetchDest: String?,
        accept: String?,
        lowerPath: String,
        lowerQuery: String?
    ): Int {
        when (secFetchDest) {
            "script", "worker", "sharedworker" -> return FLAG_TYPE_SCRIPT
            "iframe", "frame" -> return FLAG_TYPE_SUBDOC
            "image" -> return FLAG_TYPE_IMAGE
            "style" -> return FLAG_TYPE_STYLESHEET
            "video", "audio", "track" -> return FLAG_TYPE_MEDIA
            "font" -> return FLAG_TYPE_FONT
            "object", "embed" -> return FLAG_TYPE_OBJECT
            "empty" -> return FLAG_TYPE_XHR
        }
        return when {
            lowerPath.endsWith(".js") || lowerPath.endsWith(".mjs") ||
                (lowerQuery != null && lowerQuery.contains("callback=")) -> FLAG_TYPE_SCRIPT
            lowerPath.endsWith(".css") -> FLAG_TYPE_STYLESHEET
            lowerPath.endsWith(".png") || lowerPath.endsWith(".jpg") || lowerPath.endsWith(".jpeg") ||
                lowerPath.endsWith(".gif") || lowerPath.endsWith(".webp") || lowerPath.endsWith(".svg") ||
                lowerPath.endsWith(".ico") -> FLAG_TYPE_IMAGE
            lowerPath.endsWith(".mp4") || lowerPath.endsWith(".m4v") || lowerPath.endsWith(".m3u8") ||
                lowerPath.endsWith(".mpd") || lowerPath.endsWith(".webm") || lowerPath.endsWith(".ts") ||
                lowerPath.endsWith(".m4s") || lowerPath.endsWith(".mp3") || lowerPath.endsWith(".aac") -> FLAG_TYPE_MEDIA
            lowerPath.endsWith(".woff") || lowerPath.endsWith(".woff2") ||
                lowerPath.endsWith(".ttf") || lowerPath.endsWith(".otf") -> FLAG_TYPE_FONT
            lowerPath.endsWith(".json") || lowerPath.endsWith(".xml") ||
                lowerPath.contains("/api/") || lowerPath.contains("/ajax/") ||
                lowerPath.contains("/collect") || lowerPath.contains("/telemetry") -> FLAG_TYPE_XHR
            accept != null && accept.startsWith("text/css") -> FLAG_TYPE_STYLESHEET
            accept != null && accept.startsWith("image/") -> FLAG_TYPE_IMAGE
            accept != null && (accept.startsWith("video/") || accept.startsWith("audio/")) -> FLAG_TYPE_MEDIA
            accept != null && accept.startsWith("text/html") -> FLAG_TYPE_SUBDOC
            else -> 0
        }
    }

    fun matchesDomainSet(lowerHost: String, set: Set<String>): Boolean {
        if (set.isEmpty()) return false
        var start = 0
        val len = lowerHost.length
        while (start < len) {
            val candidate = if (start == 0) lowerHost else lowerHost.substring(start)
            if (set.contains(candidate)) return true
            val dot = lowerHost.indexOf('.', start)
            if (dot < 0 || dot >= len - 1) break
            start = dot + 1
        }
        return false
    }

    private fun matchesAnyDomain(host: String?, domains: Array<String>): Boolean {
        if (host.isNullOrEmpty()) return false
        for (i in domains.indices) {
            val d = domains[i]
            if (host == d || host.endsWith(".$d")) return true
        }
        return false
    }

    fun matchesPathMap(
        lowerHost: String,
        lowerPath: String,
        map: Map<String, List<String>>
    ): Boolean {
        if (map.isEmpty() || lowerPath.isEmpty()) return false
        var start = 0
        val len = lowerHost.length
        while (start < len) {
            val candidate = if (start == 0) lowerHost else lowerHost.substring(start)
            val prefixes = map[candidate]
            if (prefixes != null) {
                for (i in prefixes.indices) {
                    if (lowerPath.startsWith(prefixes[i])) return true
                }
            }
            val dot = lowerHost.indexOf('.', start)
            if (dot < 0 || dot >= len - 1) break
            start = dot + 1
        }
        return false
    }

    fun matchesScopedMap(
        ctx: RequestContext,
        map: Map<String, List<ScopedRule>>,
        isException: Boolean = false
    ): Boolean {
        if (map.isEmpty()) return false
        val host = ctx.normalizedHost
        var start = 0
        val len = host.length
        while (start < len) {
            val candidate = if (start == 0) host else host.substring(start)
            val list = map[candidate]
            if (list != null) {
                for (i in list.indices) {
                    if (list[i].matchesRequest(
                            lowerPath = ctx.lowerPath,
                            lowerPathAndQuery = ctx.lowerPathAndQuery,
                            isThirdParty = ctx.isThirdParty,
                            requestTypeFlag = ctx.requestTypeFlag,
                            contextHost = ctx.pageHost,
                            refererHost = ctx.refererHost,
                            isExceptionRule = isException
                        )
                    ) {
                        return true
                    }
                }
            }
            val dot = host.indexOf('.', start)
            if (dot < 0 || dot >= len - 1) break
            start = dot + 1
        }
        return false
    }

    fun matchesGenericRules(
        ctx: RequestContext,
        rules: CompiledFilterRules
    ): Boolean {
        val pageHost = ctx.pageHost
        if (pageHost != null && rules.genericBlockByPageDomain.isNotEmpty()) {
            var start = 0
            val len = pageHost.length
            while (start < len) {
                val candidate = if (start == 0) pageHost else pageHost.substring(start)
                val list = rules.genericBlockByPageDomain[candidate]
                if (list != null) {
                    for (i in list.indices) {
                        if (list[i].matchesRequest(
                                lowerPath = ctx.lowerPath,
                                lowerPathAndQuery = ctx.lowerPathAndQuery,
                                isThirdParty = ctx.isThirdParty,
                                requestTypeFlag = ctx.requestTypeFlag,
                                contextHost = ctx.pageHost,
                                refererHost = ctx.refererHost,
                                isExceptionRule = false
                            )
                        ) {
                            return true
                        }
                    }
                }
                val dot = pageHost.indexOf('.', start)
                if (dot < 0 || dot >= len - 1) break
                start = dot + 1
            }
        }
        val globals = rules.globalGenericBlocks
        for (i in globals.indices) {
            if (globals[i].matchesRequest(
                    lowerPath = ctx.lowerPath,
                    lowerPathAndQuery = ctx.lowerPathAndQuery,
                    isThirdParty = ctx.isThirdParty,
                    requestTypeFlag = ctx.requestTypeFlag,
                    contextHost = ctx.pageHost,
                    refererHost = ctx.refererHost,
                    isExceptionRule = false
                )
            ) {
                return true
            }
        }
        return false
    }

    fun matchesGenericExceptions(
        ctx: RequestContext,
        rules: CompiledFilterRules
    ): Boolean {
        val pageHost = ctx.pageHost ?: return false
        if (rules.genericExceptionByPageDomain.isEmpty()) return false
        var start = 0
        val len = pageHost.length
        while (start < len) {
            val candidate = if (start == 0) pageHost else pageHost.substring(start)
            val list = rules.genericExceptionByPageDomain[candidate]
            if (list != null) {
                for (i in list.indices) {
                    if (list[i].matchesRequest(
                            lowerPath = ctx.lowerPath,
                            lowerPathAndQuery = ctx.lowerPathAndQuery,
                            isThirdParty = ctx.isThirdParty,
                            requestTypeFlag = ctx.requestTypeFlag,
                            contextHost = ctx.pageHost,
                            refererHost = ctx.refererHost,
                            isExceptionRule = true
                        )
                    ) {
                        return true
                    }
                }
            }
            val dot = pageHost.indexOf('.', start)
            if (dot < 0 || dot >= len - 1) break
            start = dot + 1
        }
        return false
    }

    private fun isSeparatorChar(c: Char): Boolean {
        return !c.isLetterOrDigit() && c != '_' && c != '-' && c != '.' && c != '%'
    }

    private fun matchesPattern(haystack: String, rawPattern: String, anchoredStart: Boolean): Boolean {
        val needEndSep = rawPattern.endsWith('^')
        val pattern = if (needEndSep) rawPattern.substring(0, rawPattern.length - 1) else rawPattern
        val starIdx = pattern.indexOf('*')
        if (starIdx < 0) {
            val idx = if (anchoredStart) {
                if (haystack.startsWith(pattern)) 0 else -1
            } else {
                haystack.indexOf(pattern)
            }
            if (idx < 0) return false
            if (needEndSep) {
                val after = idx + pattern.length
                return after == haystack.length || isSeparatorChar(haystack[after])
            }
            return true
        }
        var pos = 0
        var pStart = 0
        var first = true
        while (pStart <= pattern.length) {
            val nextStar = pattern.indexOf('*', pStart)
            val segEnd = if (nextStar < 0) pattern.length else nextStar
            if (segEnd > pStart) {
                val seg = pattern.substring(pStart, segEnd)
                if (first && anchoredStart && pStart == 0) {
                    if (!haystack.startsWith(seg)) return false
                    pos = seg.length
                } else {
                    val found = haystack.indexOf(seg, pos)
                    if (found < 0) return false
                    pos = found + seg.length
                }
            }
            first = false
            if (nextStar < 0) break
            pStart = nextStar + 1
        }
        if (needEndSep && pos < haystack.length && !isSeparatorChar(haystack[pos])) {
            return false
        }
        return true
    }

    fun buildCosmeticCssForHost(pageHost: String?, rules: CompiledFilterRules): String? {
        if (pageHost.isNullOrBlank() || rules.cosmeticByDomain.isEmpty()) return null
        val host = pageHost.lowercase(Locale.ROOT).trimEnd('.').let {
            if (it.startsWith("www.")) it.substring(4) else it
        }
        val excluded = HashSet<String>()
        var start = 0
        while (start < host.length) {
            val candidate = if (start == 0) host else host.substring(start)
            rules.cosmeticExceptionsByDomain[candidate]?.let { excluded.addAll(it) }
            val dot = host.indexOf('.', start)
            if (dot < 0 || dot >= host.length - 1) break
            start = dot + 1
        }

        val collected = LinkedHashSet<String>()
        start = 0
        while (start < host.length && collected.size < MAX_COSMETIC_SELECTORS_PER_PAGE) {
            val candidate = if (start == 0) host else host.substring(start)
            val list = rules.cosmeticByDomain[candidate]
            if (list != null) {
                for (i in list.indices) {
                    val sel = list[i]
                    if (!excluded.contains(sel)) {
                        collected.add(sel)
                        if (collected.size >= MAX_COSMETIC_SELECTORS_PER_PAGE) break
                    }
                }
            }
            val dot = host.indexOf('.', start)
            if (dot < 0 || dot >= host.length - 1) break
            start = dot + 1
        }
        if (collected.isEmpty()) return null
        val sb = StringBuilder(collected.size * 28)
        // Standard uBlock-style pure CSS hiding (avoids breaking flex/grid video player wrappers)
        val iterator = collected.iterator()
        while (iterator.hasNext()) {
            val sel = iterator.next()
            sb.append(sel)
            sb.append("{display:none!important;}\n")
        }
        return sb.toString()
    }

    // ---------- RULE COMPILER (RUN ON BACKGROUND THREAD) ----------

    fun compileFromFiles(files: List<File>): CompiledFilterRules {
        val rules = CompiledFilterRules()
        val badFilters = HashSet<String>()
        val deferredScopedBlocks = ArrayList<Triple<String, String, ScopedRule>>()

        for (file in files) {
            if (!file.exists()) continue
            runCatching {
                file.bufferedReader(StandardCharsets.UTF_8).use { reader ->
                    while (true) {
                        val raw = reader.readLine() ?: break
                        processCompiledLine(raw.trim(), rules, badFilters, deferredScopedBlocks)
                    }
                }
            }
        }
        finalizeCompiledRules(rules, badFilters, deferredScopedBlocks)
        return rules
    }

    fun compileFromEntries(entries: Iterable<String>): CompiledFilterRules {
        val rules = CompiledFilterRules()
        val badFilters = HashSet<String>()
        val deferredScopedBlocks = ArrayList<Triple<String, String, ScopedRule>>()
        for (raw in entries) {
            processCompiledLine(raw.trim(), rules, badFilters, deferredScopedBlocks)
        }
        finalizeCompiledRules(rules, badFilters, deferredScopedBlocks)
        return rules
    }

    private fun processCompiledLine(
        entry: String,
        rules: CompiledFilterRules,
        badFilters: HashSet<String>,
        deferredScopedBlocks: ArrayList<Triple<String, String, ScopedRule>>
    ) {
        if (entry.isEmpty()) return
        when {
            entry.startsWith("C|") -> {
                val rest = entry.substring(2)
                val sep = rest.indexOf('|')
                if (sep > 0) {
                    val domainsPart = rest.substring(0, sep)
                    val selector = rest.substring(sep + 1)
                    if (isSafeCosmeticSelector(selector)) {
                        forEachDomainTokenWithNegation(
                            domainsPart,
                            onInclude = { d ->
                                val list = rules.cosmeticByDomain.getOrPut(d) { ArrayList(8) }
                                if (list.size < MAX_COSMETIC_SELECTORS_PER_PAGE) list.add(selector)
                            },
                            onExclude = { d ->
                                rules.cosmeticExceptionsByDomain.getOrPut(d) { HashSet(4) }.add(selector)
                            }
                        )
                    }
                }
            }
            entry.startsWith("CE|") -> {
                val rest = entry.substring(3)
                val sep = rest.indexOf('|')
                if (sep > 0) {
                    val domainsPart = rest.substring(0, sep)
                    val selector = rest.substring(sep + 1)
                    if (selector.isNotEmpty()) {
                        forEachDomainToken(domainsPart) { d ->
                            rules.cosmeticExceptionsByDomain.getOrPut(d) { HashSet(4) }.add(selector)
                        }
                    }
                }
            }
            entry.startsWith("G|") -> {
                parseGenericPayload(entry.substring(2))?.let { scoped ->
                    val inc = scoped.includeDomains
                    if (inc != null && inc.isNotEmpty()) {
                        for (i in inc.indices) {
                            rules.genericBlockByPageDomain.getOrPut(inc[i]) { ArrayList(2) }.add(scoped)
                        }
                    } else if (rules.globalGenericBlocks.size < 400) {
                        rules.globalGenericBlocks.add(scoped)
                    }
                }
            }
            entry.startsWith("GE|") -> {
                parseGenericPayload(entry.substring(3))?.let { scoped ->
                    val inc = scoped.includeDomains
                    if (inc != null && inc.isNotEmpty()) {
                        for (i in inc.indices) {
                            rules.genericExceptionByPageDomain.getOrPut(inc[i]) { ArrayList(2) }.add(scoped)
                        }
                    }
                }
            }
            entry.startsWith("X|") -> badFilters.add(entry.substring(2))
            entry.startsWith("B|") -> {
                val payload = entry.substring(2)
                parseScopedPayload(payload)?.let { (host, scoped) ->
                    if ((scoped.flags and FLAG_IMPORTANT) != 0) {
                        rules.importantByHost.getOrPut(host) { ArrayList(2) }.add(scoped)
                    } else {
                        deferredScopedBlocks.add(Triple(payload, host, scoped))
                    }
                }
            }
            entry.startsWith("E|") -> {
                parseScopedPayload(entry.substring(2))?.let { (host, scoped) ->
                    rules.scopedExceptionByHost.getOrPut(host) { ArrayList(2) }.add(scoped)
                }
            }
            entry.startsWith("@@:") -> {
                normalizeCleanHost(entry.substring(3))?.let { rules.exceptionDomains.add(it) }
            }
            entry.startsWith("3p:") -> {
                val d = normalizeCleanHost(entry.substring(3))
                if (d != null && !PROTECTED_ROOT_DOMAINS.contains(d)) rules.thirdPartyBlocked.add(d)
            }
            entry.startsWith("p3:") -> addPathRule(entry.substring(3), rules.thirdPartyPathBlocked)
            entry.startsWith("p:") -> addPathRule(entry.substring(2), rules.pathBlocked)
            else -> {
                val d = normalizeCleanHost(entry)
                if (d != null && !PROTECTED_ROOT_DOMAINS.contains(d)) rules.hostBlocked.add(d)
            }
        }
    }

    private fun finalizeCompiledRules(
        rules: CompiledFilterRules,
        badFilters: HashSet<String>,
        deferredScopedBlocks: ArrayList<Triple<String, String, ScopedRule>>
    ) {
        if (badFilters.isNotEmpty()) {
            for (bf in badFilters) {
                parseScopedPayload(bf)?.let { (host, scoped) ->
                    if (scoped.pathPattern.isEmpty() && scoped.includeDomains == null && scoped.excludeDomains == null) {
                        if (scoped.flags == 0) rules.hostBlocked.remove(host)
                        else if (scoped.flags == FLAG_3P) rules.thirdPartyBlocked.remove(host)
                    }
                }
            }
            for ((payload, host, scoped) in deferredScopedBlocks) {
                if (!badFilters.contains(payload)) {
                    rules.scopedBlockByHost.getOrPut(host) { ArrayList(2) }.add(scoped)
                }
            }
        } else {
            for ((_, host, scoped) in deferredScopedBlocks) {
                rules.scopedBlockByHost.getOrPut(host) { ArrayList(2) }.add(scoped)
            }
        }
    }

    private inline fun forEachDomainTokenWithNegation(
        raw: String,
        onInclude: (String) -> Unit,
        onExclude: (String) -> Unit
    ) {
        var start = 0
        while (start < raw.length) {
            val comma = raw.indexOf(',', start)
            val end = if (comma < 0) raw.length else comma
            val tok = raw.substring(start, end).trim()
            if (tok.isNotEmpty()) {
                if (tok.startsWith("~")) {
                    normalizeCleanHost(tok.substring(1))?.let(onExclude)
                } else {
                    normalizeCleanHost(tok)?.let(onInclude)
                }
            }
            if (comma < 0) break
            start = comma + 1
        }
    }

    private inline fun forEachDomainToken(raw: String, action: (String) -> Unit) {
        var start = 0
        while (start < raw.length) {
            val comma = raw.indexOf(',', start)
            val end = if (comma < 0) raw.length else comma
            val tok = raw.substring(start, end).trim()
            if (tok.isNotEmpty() && !tok.startsWith("~")) {
                normalizeCleanHost(tok)?.let(action)
            }
            if (comma < 0) break
            start = comma + 1
        }
    }

    private fun parseGenericPayload(payload: String): ScopedRule? {
        val p1 = payload.indexOf('|')
        if (p1 <= 0) return null
        val p2 = payload.indexOf('|', p1 + 1)
        if (p2 < 0) return null
        val flags = payload.substring(0, p1).toIntOrNull() ?: return null
        val pattern = payload.substring(p1 + 1, p2)
        if (pattern.length < 5) return null
        val domainsStr = payload.substring(p2 + 1)
        val (inc, exc) = splitDomainList(domainsStr)
        return ScopedRule(
            flags = flags,
            pathPattern = pattern,
            isAnchoredPath = false,
            includeDomains = inc,
            excludeDomains = exc
        )
    }

    private fun parseScopedPayload(payload: String): Pair<String, ScopedRule>? {
        val p1 = payload.indexOf('|')
        if (p1 <= 0) return null
        val p2 = payload.indexOf('|', p1 + 1)
        if (p2 < 0) return null
        val p3 = payload.indexOf('|', p2 + 1)
        if (p3 < 0) return null

        val flags = payload.substring(0, p1).toIntOrNull() ?: return null
        val host = normalizeCleanHost(payload.substring(p1 + 1, p2)) ?: return null
        val path = payload.substring(p2 + 1, p3)
        val domainsStr = payload.substring(p3 + 1)
        val (inc, exc) = splitDomainList(domainsStr)

        return host to ScopedRule(
            flags = flags,
            pathPattern = path,
            isAnchoredPath = true,
            includeDomains = inc,
            excludeDomains = exc
        )
    }

    private fun splitDomainList(domainsStr: String): Pair<Array<String>?, Array<String>?> {
        if (domainsStr.isEmpty()) return null to null
        var inc: ArrayList<String>? = null
        var exc: ArrayList<String>? = null
        var start = 0
        while (start < domainsStr.length) {
            val sep = domainsStr.indexOf('|', start)
            val end = if (sep < 0) domainsStr.length else sep
            val tok = domainsStr.substring(start, end)
            if (tok.startsWith("~")) {
                val d = normalizeCleanHost(tok.substring(1))
                if (d != null) {
                    if (exc == null) exc = ArrayList(2)
                    exc.add(d)
                }
            } else {
                val d = normalizeCleanHost(tok)
                if (d != null) {
                    if (inc == null) inc = ArrayList(2)
                    inc.add(d)
                }
            }
            if (sep < 0) break
            start = sep + 1
        }
        return inc?.toTypedArray() to exc?.toTypedArray()
    }

    private fun addPathRule(hp: String, targetMap: HashMap<String, MutableList<String>>) {
        val slash = hp.indexOf('/')
        if (slash <= 2) return
        val h = normalizeCleanHost(hp.substring(0, slash)) ?: return
        val p = hp.substring(slash)
        if (p.length >= 4) {
            targetMap.getOrPut(h) { ArrayList(2) }.add(p)
        }
    }

    private fun normalizeCleanHost(raw: String): String? {
        val lower = raw.lowercase(Locale.ROOT).trimEnd('.')
        val stripped = if (lower.startsWith("www.")) lower.substring(4) else lower
        return if (stripped.length > 3 && stripped.contains('.')) stripped else null
    }

    private fun normalizeValidDomain(raw: String?): String? {
        var d = raw?.lowercase(Locale.ROOT) ?: return null
        if (d.startsWith("*.")) d = d.substring(2)
        if (d.startsWith(".")) d = d.substring(1)
        if (d.startsWith("www.")) d = d.substring(4)
        d = d.trimEnd('.')
        if (d.length <= 3 || !d.contains('.') || d == "localhost") return null
        return if (DOMAIN_TOKEN_REGEX.matches(d)) d else null
    }

    private fun isSafeCosmeticSelector(selector: String): Boolean {
        if (selector.length < 3 || selector.length > MAX_COSMETIC_SELECTOR_LENGTH) return false
        val lower = selector.lowercase(Locale.ROOT)
        if (DANGEROUS_COSMETIC_SELECTORS.contains(lower)) return false
        for (i in UNSAFE_COSMETIC_TOKENS.indices) {
            if (lower.contains(UNSAFE_COSMETIC_TOKENS[i])) return false
        }
        // Avoid overly broad selectors that could accidentally hide the HTML5 video element itself
        if (lower.startsWith("video") && (lower.length == 5 || !lower[5].isLetterOrDigit())) return false
        return true
    }

    private class ParsedOptions(
        var status: Int = OPT_OK,
        var flags: Int = 0,
        var domainsRaw: String = ""
    )

    private fun parseOptions(rawOptions: String?, isException: Boolean): ParsedOptions {
        val out = ParsedOptions()
        if (rawOptions.isNullOrBlank()) return out
        val lower = rawOptions.lowercase(Locale.ROOT)
        var start = 0
        var hasPosType = false
        var hasNegType = false
        var posTypeMask = 0
        var negTypeMask = 0

        while (start < lower.length) {
            val comma = lower.indexOf(',', start)
            val end = if (comma < 0) lower.length else comma
            val tok = lower.substring(start, end).trim()
            if (tok.isNotEmpty()) {
                when {
                    tok == "third-party" || tok == "3p" -> out.flags = out.flags or FLAG_3P
                    tok == "~third-party" || tok == "~3p" || tok == "first-party" || tok == "1p" -> out.flags = out.flags or FLAG_1P
                    tok == "important" -> out.flags = out.flags or FLAG_IMPORTANT
                    tok == "badfilter" -> out.status = OPT_BADFILTER
                    tok == "all" || tok == "match-case" -> { /* safe */ }
                    tok.startsWith("domain=") || tok.startsWith("from=") -> {
                        val valPart = tok.substringAfter('=')
                        if (valPart.isNotEmpty() && !valPart.contains('*') && !valPart.startsWith('/')) {
                            out.domainsRaw = valPart
                        } else {
                            out.status = OPT_SKIP
                            return out
                        }
                    }
                    tok.startsWith("redirect=") || tok.startsWith("redirect-rule=") -> {
                        if (isException) {
                            out.status = OPT_SKIP
                            return out
                        }
                        val target = tok.substringAfter('=').substringBefore(':')
                        val safe = SAFE_REDIRECT_TOKENS.any { target.contains(it) }
                        if (!safe) {
                            out.status = OPT_SKIP
                            return out
                        }
                    }
                    tok == "script" -> { hasPosType = true; posTypeMask = posTypeMask or FLAG_TYPE_SCRIPT }
                    tok == "xmlhttprequest" || tok == "xhr" || tok == "fetch" -> { hasPosType = true; posTypeMask = posTypeMask or FLAG_TYPE_XHR }
                    tok == "websocket" || tok == "ws" -> { hasPosType = true; posTypeMask = posTypeMask or FLAG_TYPE_XHR }
                    tok == "subdocument" || tok == "frame" -> { hasPosType = true; posTypeMask = posTypeMask or FLAG_TYPE_SUBDOC }
                    tok == "image" || tok == "img" -> { hasPosType = true; posTypeMask = posTypeMask or FLAG_TYPE_IMAGE }
                    tok == "stylesheet" || tok == "css" -> { hasPosType = true; posTypeMask = posTypeMask or FLAG_TYPE_STYLESHEET }
                    tok == "media" -> { hasPosType = true; posTypeMask = posTypeMask or FLAG_TYPE_MEDIA }
                    tok == "font" -> { hasPosType = true; posTypeMask = posTypeMask or FLAG_TYPE_FONT }
                    tok == "ping" || tok == "beacon" -> { hasPosType = true; posTypeMask = posTypeMask or FLAG_TYPE_PING }
                    tok == "object" -> { hasPosType = true; posTypeMask = posTypeMask or FLAG_TYPE_OBJECT }
                    tok == "other" -> { /* harmless modifier alongside explicit types */ }
                    tok == "~script" -> { hasNegType = true; negTypeMask = negTypeMask or FLAG_TYPE_SCRIPT }
                    tok == "~xmlhttprequest" || tok == "~xhr" || tok == "~fetch" -> { hasNegType = true; negTypeMask = negTypeMask or FLAG_TYPE_XHR }
                    tok == "~subdocument" || tok == "~frame" -> { hasNegType = true; negTypeMask = negTypeMask or FLAG_TYPE_SUBDOC }
                    tok == "~image" || tok == "~img" -> { hasNegType = true; negTypeMask = negTypeMask or FLAG_TYPE_IMAGE }
                    tok == "~stylesheet" || tok == "~css" -> { hasNegType = true; negTypeMask = negTypeMask or FLAG_TYPE_STYLESHEET }
                    tok == "~media" -> { hasNegType = true; negTypeMask = negTypeMask or FLAG_TYPE_MEDIA }
                    tok == "~font" -> { hasNegType = true; negTypeMask = negTypeMask or FLAG_TYPE_FONT }
                    tok == "~ping" || tok == "~beacon" -> { hasNegType = true; negTypeMask = negTypeMask or FLAG_TYPE_PING }
                    tok == "~object" -> { hasNegType = true; negTypeMask = negTypeMask or FLAG_TYPE_OBJECT }
                    tok == "~other" || tok == "~websocket" || tok == "~ws" -> { /* safe */ }
                    else -> {
                        out.status = OPT_SKIP
                        return out
                    }
                }
            }
            if (comma < 0) break
            start = comma + 1
        }

        if (hasPosType && hasNegType) {
            out.status = OPT_SKIP
            return out
        }
        if (hasPosType) {
            out.flags = out.flags or posTypeMask
        } else if (hasNegType) {
            out.flags = out.flags or negTypeMask or FLAG_TYPE_NEGATED
        }
        return out
    }

    private fun countLiteralChars(pattern: String): Int {
        var count = 0
        for (i in 0 until pattern.length) {
            if (pattern[i] != '*' && pattern[i] != '^') count++
        }
        return count
    }

    private fun isSafePathPattern(pathPart: String): Boolean {
        if (pathPart.length < 4) return false
        var stars = 0
        for (i in 0 until pathPart.length) {
            if (pathPart[i] == '*') stars++
        }
        if (stars > 3) return false
        return if (stars > 0) countLiteralChars(pathPart) >= 5 else pathPart.length >= 4
    }

    // ---------- FAST FILTER LIST PARSER ----------

    fun parseFilterList(rawText: String, maxRules: Int = 180_000): Set<String> {
        val result = HashSet<String>(minOf(rawText.length / 26, maxRules).coerceAtLeast(64))
        for (rawLine in rawText.lineSequence()) {
            if (result.size >= maxRules) break
            val line = rawLine.trim()
            if (line.isEmpty() || line[0] == '#' || line[0] == '!' || line[0] == '[') continue

            // Parse site-specific pure-CSS cosmetic hiding rules (domain##selector & domain#@#selector)
            val hideIdx = line.indexOf("##")
            if (hideIdx > 0) {
                // Skip scriptlets, procedural filters, and extended CSS
                if (!line.contains("##+js") && !line.contains("#?#") && !line.contains("#$#") && !line.contains("$$")) {
                    val domainsPart = line.substring(0, hideIdx).trim()
                    val selector = line.substring(hideIdx + 2).trim()
                    if (isSafeCosmeticSelector(selector) && !domainsPart.contains('*')) {
                        result.add("C|${domainsPart.lowercase(Locale.ROOT)}|$selector")
                    }
                }
                continue
            }
            val unhideIdx = line.indexOf("#@#")
            if (unhideIdx > 0) {
                val domainsPart = line.substring(0, unhideIdx).trim()
                val selector = line.substring(unhideIdx + 3).trim()
                if (selector.isNotEmpty() && selector.length <= MAX_COSMETIC_SELECTOR_LENGTH && !domainsPart.contains('*')) {
                    result.add("CE|${domainsPart.lowercase(Locale.ROOT)}|$selector")
                }
                continue
            }
            if (line.startsWith("##") || line.contains("#?#") || line.contains("#$#") ||
                line.contains("$$") || line.contains("$@$")
            ) continue

            when {
                // Exception rules (@@||...)
                line.startsWith("@@||") -> {
                    parseAnchoredRule(line.substring(4), isException = true)?.let { result.add(it) }
                }
                line.startsWith("@@/") -> {
                    parseGenericPathRule(line.substring(2), isException = true)?.let { result.add(it) }
                }
                line.startsWith("@@") -> continue
                // Domain-anchored ABP / uBlock / AdGuard rules
                line.startsWith("||") -> {
                    parseAnchoredRule(line.substring(2), isException = false)?.let { result.add(it) }
                }
                // URL-prefix rules (|http://host/specific-path)
                line.startsWith("|http://", ignoreCase = true) || line.startsWith("|https://", ignoreCase = true) -> {
                    val afterPipe = line.substring(1).substringAfter("://")
                    val slashIdx = afterPipe.indexOf('/')
                    if (slashIdx > 2) {
                        parseAnchoredRule(afterPipe, isException = false)?.let { result.add(it) }
                    }
                }
                line.startsWith("|") || line.startsWith("http://", ignoreCase = true) || line.startsWith("https://", ignoreCase = true) -> {
                    continue
                }
                // Domain-scoped or high-confidence generic path rules (e.g. /_xa/*$domain=pornhub.com, /preroll/$media,domain=...)
                line.startsWith("/") -> {
                    parseGenericPathRule(line, isException = false)?.let { result.add(it) }
                }
                // dnsmasq rules
                line.startsWith("address=/", ignoreCase = true) -> {
                    val norm = normalizeValidDomain(line.substring(9).substringBefore('/')) ?: continue
                    if (!PROTECTED_ROOT_DOMAINS.contains(norm)) result.add(norm)
                }
                line.startsWith("local=/", ignoreCase = true) -> {
                    val norm = normalizeValidDomain(line.substring(7).substringBefore('/')) ?: continue
                    if (!PROTECTED_ROOT_DOMAINS.contains(norm)) result.add(norm)
                }
                line.startsWith("server=/", ignoreCase = true) -> {
                    val norm = normalizeValidDomain(line.substring(8).substringBefore('/')) ?: continue
                    if (!PROTECTED_ROOT_DOMAINS.contains(norm)) result.add(norm)
                }
                // Hosts file entries
                line.startsWith("0.0.0.0 ") || line.startsWith("127.0.0.1 ") ||
                    line.startsWith("0.0.0.0\t") || line.startsWith("127.0.0.1\t") ||
                    line.startsWith("::1 ") || line.startsWith("::1\t") -> {
                    val parts = line.split(WHITESPACE_REGEX, limit = 3)
                    val hostToken = parts.getOrNull(1)?.substringBefore('#')?.trim()
                    val norm = normalizeValidDomain(hostToken) ?: continue
                    if (!PROTECTED_ROOT_DOMAINS.contains(norm)) result.add(norm)
                }
                // Wildcard domain entry (*.ads.example.com)
                (line.startsWith("*.") || line.startsWith(".")) && !line.contains('/') -> {
                    val dollarIdx = line.indexOf('$')
                    val patternPart = if (dollarIdx >= 0) line.substring(0, dollarIdx) else line
                    val optionsPart = if (dollarIdx >= 0) line.substring(dollarIdx + 1) else null
                    val opts = parseOptions(optionsPart, isException = false)
                    if (opts.status == OPT_SKIP) continue
                    val norm = normalizeValidDomain(patternPart.substringBefore('^')) ?: continue
                    if (PROTECTED_ROOT_DOMAINS.contains(norm)) continue
                    if (opts.status == OPT_BADFILTER) {
                        result.add("X|${opts.flags}|$norm||${opts.domainsRaw}")
                    } else if (opts.flags == 0 && opts.domainsRaw.isEmpty()) {
                        result.add(norm)
                    } else if (opts.flags == FLAG_3P && opts.domainsRaw.isEmpty()) {
                        result.add("3p:$norm")
                    } else {
                        result.add("B|${opts.flags}|$norm||${opts.domainsRaw}")
                    }
                }
                // Plain bare domain lists (OISD, Hagezi)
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

    private fun parseGenericPathRule(rawRule: String, isException: Boolean): String? {
        val dollarIdx = rawRule.indexOf('$')
        val patternPart = (if (dollarIdx >= 0) rawRule.substring(0, dollarIdx) else rawRule)
            .lowercase(Locale.ROOT)
        // Skip regex rules wrapped in /.../
        if (patternPart.length >= 2 && patternPart.endsWith("/") && dollarIdx < 0 &&
            (patternPart.contains('(') || patternPart.contains('[') || patternPart.contains('\\') || patternPart.contains('|'))
        ) {
            return null
        }
        val optionsPart = if (dollarIdx >= 0) rawRule.substring(dollarIdx + 1) else null
        val opts = parseOptions(optionsPart, isException)
        if (opts.status == OPT_SKIP || opts.status == OPT_BADFILTER) return null
        if (!isSafePathPattern(patternPart)) return null

        val hasDomainScope = opts.domainsRaw.isNotEmpty()
        // Only allow unscoped generic path rules when they are very specific ad signatures (>= 9 literal chars)
        if (!isException && !hasDomainScope) {
            val lits = countLiteralChars(patternPart)
            if (lits < 9) return null
            val looksAdLike = patternPart.contains("ad") || patternPart.contains("vast") ||
                patternPart.contains("vmap") || patternPart.contains("pop") ||
                patternPart.contains("banner") || patternPart.contains("preroll") ||
                patternPart.contains("sponsor") || patternPart.contains("tracker")
            if (!looksAdLike) return null
        }
        if (isException && !hasDomainScope) return null
        return (if (isException) "GE|" else "G|") + "${opts.flags}|$patternPart|${opts.domainsRaw}"
    }

    private fun parseAnchoredRule(afterAnchor: String, isException: Boolean): String? {
        val dollarIdx = afterAnchor.indexOf('$')
        val patternPart = if (dollarIdx >= 0) afterAnchor.substring(0, dollarIdx) else afterAnchor
        val optionsPart = if (dollarIdx >= 0) afterAnchor.substring(dollarIdx + 1) else null

        val opts = parseOptions(optionsPart, isException)
        if (opts.status == OPT_SKIP) return null

        val cleanedPattern = patternPart.trimEnd('^')
        if (cleanedPattern.isEmpty() || cleanedPattern.startsWith('/')) return null

        val slashIdx = cleanedPattern.indexOf('/')
        if (slashIdx >= 0) {
            val hostPart = cleanedPattern.substring(0, slashIdx).substringBefore('^').substringBefore(':')
            val rawPath = cleanedPattern.substring(slashIdx).lowercase(Locale.ROOT)
            if (hostPart.contains('*') || hostPart.contains('?')) return null
            if (!isSafePathPattern(rawPath)) return null
            val norm = normalizeValidDomain(hostPart) ?: return null
            if (opts.status == OPT_BADFILTER) {
                return "X|${opts.flags}|$norm|$rawPath|${opts.domainsRaw}"
            }
            if (isException) {
                return "E|${opts.flags}|$norm|$rawPath|${opts.domainsRaw}"
            }
            if (opts.flags == 0 && opts.domainsRaw.isEmpty() && !rawPath.contains('*') && !rawPath.contains('^') && !rawPath.contains('?')) {
                return "p:$norm$rawPath"
            }
            if (opts.flags == FLAG_3P && opts.domainsRaw.isEmpty() && !rawPath.contains('*') && !rawPath.contains('^') && !rawPath.contains('?')) {
                return "p3:$norm$rawPath"
            }
            return "B|${opts.flags}|$norm|$rawPath|${opts.domainsRaw}"
        }

        if (cleanedPattern.contains('*') || cleanedPattern.contains('?')) return null
        val hostCandidate = cleanedPattern.substringBefore('^').substringBefore(':')
        val norm = normalizeValidDomain(hostCandidate) ?: return null

        if (opts.status == OPT_BADFILTER) {
            return "X|${opts.flags}|$norm||${opts.domainsRaw}"
        }
        if (isException) {
            return if (opts.flags == 0 && opts.domainsRaw.isEmpty()) {
                "@@:$norm"
            } else {
                "E|${opts.flags}|$norm||${opts.domainsRaw}"
            }
        }
        if (PROTECTED_ROOT_DOMAINS.contains(norm)) return null
        if (opts.flags == 0 && opts.domainsRaw.isEmpty()) {
            return norm
        }
        if (opts.flags == FLAG_3P && opts.domainsRaw.isEmpty()) {
            return "3p:$norm"
        }
        return "B|${opts.flags}|$norm||${opts.domainsRaw}"
    }

    // ---------- NON-BREAKING SURROGATE / NOOP RESPONSE BUILDER ----------

    fun createBlockedResponse(
        requestUri: Uri?,
        requestHeaders: Map<String, String>? = null
    ): WebResourceResponse {
        val host = requestUri?.host?.lowercase(Locale.ROOT).orEmpty()
        val path = requestUri?.encodedPath?.lowercase(Locale.ROOT).orEmpty()
        val query = requestUri?.encodedQuery?.lowercase(Locale.ROOT).orEmpty()
        val secFetchDest = getHeaderIgnoreCase(requestHeaders, "Sec-Fetch-Dest", "sec-fetch-dest")
            ?.lowercase(Locale.ROOT)
        val accept = getHeaderIgnoreCase(requestHeaders, "Accept", "accept")
            ?.lowercase(Locale.ROOT)
        val originHeader = getHeaderIgnoreCase(requestHeaders, "Origin", "origin")
            ?.takeIf { it.isNotBlank() && it != "null" }
        val responseHeaders = if (originHeader != null) {
            HashMap(BLOCKED_HEADERS).apply {
                put("Access-Control-Allow-Origin", originHeader)
                put("Access-Control-Allow-Credentials", "true")
                put("Vary", "Origin")
            }
        } else {
            BLOCKED_HEADERS
        }

        // 1. Safe google.ima surrogate so IMA-gated video players resume content instantly
        if (host.endsWith("imasdk.googleapis.com") && path.contains("ima")) {
            return WebResourceResponse(
                "text/javascript",
                "UTF-8",
                200,
                "OK",
                responseHeaders,
                ByteArrayInputStream(GOOGLE_IMA_STUB_BYTES)
            )
        }

        // 2. Safe noop JS BEFORE VAST XML so JS scripts mentioning "vast" never trigger XML SyntaxError
        if (path.endsWith(".js") || path.endsWith(".mjs") || secFetchDest == "script") {
            return WebResourceResponse(
                "text/javascript",
                "UTF-8",
                200,
                "OK",
                responseHeaders,
                ByteArrayInputStream(NOOP_JS_BYTES)
            )
        }

        // 3. Valid empty JSON prevents JSON.parse("") crashes inside video player scripts
        if (path.endsWith(".json") || (accept != null && accept.contains("application/json"))) {
            return WebResourceResponse(
                "application/json",
                "UTF-8",
                200,
                "OK",
                responseHeaders,
                ByteArrayInputStream(EMPTY_JSON_BYTES)
            )
        }

        // 4. Empty valid VAST XML for blocked video ad tags so pre-roll players skip straight to the video
        if (path.endsWith(".xml") ||
            path.contains("vast") || path.contains("vmap") ||
            query.contains("vast") || query.contains("vmap")
        ) {
            return WebResourceResponse(
                "application/xml",
                "UTF-8",
                200,
                "OK",
                responseHeaders,
                ByteArrayInputStream(EMPTY_VAST_BYTES)
            )
        }

        // 5. 1x1 transparent GIF for blocked tracking pixels/banner images
        if (path.endsWith(".png") || path.endsWith(".gif") || path.endsWith(".jpg") ||
            path.endsWith(".jpeg") || path.endsWith(".webp") || path.endsWith(".ico") ||
            secFetchDest == "image" || (accept != null && accept.startsWith("image/"))
        ) {
            return WebResourceResponse(
                "image/gif",
                null,
                200,
                "OK",
                responseHeaders,
                ByteArrayInputStream(TRANSPARENT_GIF_BYTES)
            )
        }

        if (path.endsWith(".css") || secFetchDest == "style") {
            return WebResourceResponse(
                "text/css",
                "UTF-8",
                200,
                "OK",
                responseHeaders,
                ByteArrayInputStream(EMPTY_BYTES)
            )
        }

        if (secFetchDest == "iframe" || secFetchDest == "frame" || path.endsWith(".html")) {
            return WebResourceResponse(
                "text/html",
                "UTF-8",
                200,
                "OK",
                responseHeaders,
                ByteArrayInputStream(EMPTY_HTML_BYTES)
            )
        }

        return WebResourceResponse(
            "text/plain",
            "UTF-8",
            200,
            "OK",
            responseHeaders,
            ByteArrayInputStream(EMPTY_BYTES)
        )
    }
}
