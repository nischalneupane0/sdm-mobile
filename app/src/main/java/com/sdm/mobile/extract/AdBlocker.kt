package com.sdm.mobile.extract

import android.content.Context
import android.net.Uri
import android.webkit.WebResourceResponse
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.io.ByteArrayInputStream

/**
 * Brave-style built-in Ad, Popunder, Interstitial & Tracker Blocker (SDM Shields).
 *
 * Multi-layer blocking:
 * 1. Exact/suffix domain matching against 200+ ad, popunder, video-ad, and tracker networks.
 * 2. Third-party ad subdomain & URL path heuristics (catches rotating/random ad domains
 *    without touching first-party content or video streams).
 * 3. Top-level popunder redirect blocking in shouldOverrideUrlLoading.
 * 4. Dynamic cosmetic CSS + MutationObserver + YouTube ad-skipper injected into pages.
 */
object AdBlocker {

    private const val PREFS = "sdm_adblock_prefs"
    private const val KEY_ENABLED = "adblock_enabled"

    private val _enabled = MutableStateFlow(true)
    val enabled: StateFlow<Boolean> = _enabled

    private val _totalBlocked = MutableStateFlow(0)
    val totalBlocked: StateFlow<Int> = _totalBlocked

    fun init(context: Context) {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        _enabled.value = prefs.getBoolean(KEY_ENABLED, true)
    }

    fun setEnabled(context: Context, value: Boolean) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_ENABLED, value)
            .apply()
        _enabled.value = value
    }

    fun recordBlocked() {
        _totalBlocked.value = _totalBlocked.value + 1
    }

    fun emptyResponse(): WebResourceResponse =
        WebResourceResponse("text/plain", "utf-8", ByteArrayInputStream(ByteArray(0)))

    /**
     * Returns true if the request URL should be blocked as an ad, popunder, or tracker.
     */
    fun shouldBlock(
        url: String,
        pageUrl: String? = null,
        isMainFrame: Boolean = false
    ): Boolean {
        if (!_enabled.value) return false
        val uri = runCatching { Uri.parse(url) }.getOrNull() ?: return false
        val host = uri.host?.lowercase()?.removePrefix("www.").orEmpty()
        if (host.isBlank()) return false

        // Never break core video/media CDNs
        if (isWhitelistedMediaHost(host)) return false

        // Layer 1: Known ad/popunder/tracker domain blocklist (applies to both subresources & popunder redirects)
        if (isBlockedDomain(host)) return true

        val lower = url.lowercase()

        // For top-level navigations, also block obvious popunder/ad-redirect URLs
        if (isMainFrame) {
            return MAIN_FRAME_AD_PATTERNS.any { lower.contains(it) }
        }

        // Layer 2: Known ad URL patterns (first-party or third-party)
        if (BLOCKED_URL_PATTERNS.any { lower.contains(it) }) return true

        // Layer 3: Smart third-party ad subdomain & script heuristics (catches rotating ad networks)
        val pageHost = pageUrl?.let { runCatching { Uri.parse(it).host?.lowercase()?.removePrefix("www.") }.getOrNull() }
        val isThirdParty = !pageHost.isNullOrBlank() && !isSameSite(host, pageHost)
        if (isThirdParty) {
            // Skip direct video/audio streams so we never block embedded players
            val pathOnly = lower.substringBefore('?')
            val isMediaAsset = pathOnly.endsWith(".mp4") || pathOnly.endsWith(".m3u8") ||
                pathOnly.endsWith(".mpd") || pathOnly.endsWith(".webm") ||
                pathOnly.endsWith(".ts") || pathOnly.endsWith(".m4s") ||
                pathOnly.endsWith(".mp3") || pathOnly.endsWith(".m4a")
            if (!isMediaAsset) {
                if (THIRD_PARTY_AD_PREFIXES.any { host.startsWith(it) }) return true
                if (THIRD_PARTY_AD_PATH_PATTERNS.any { lower.contains(it) }) return true
            }
        }

        return false
    }

    private fun isWhitelistedMediaHost(host: String): Boolean =
        host.endsWith("googlevideo.com") ||
            host.endsWith("ytimg.com") ||
            host.endsWith("ggpht.com") ||
            host.endsWith("tiktokcdn.com") ||
            host.endsWith("tiktokcdn-us.com") ||
            host.endsWith("fbcdn.net") ||
            host.endsWith("cdninstagram.com") ||
            host.endsWith("twimg.com") ||
            host.endsWith("vimeocdn.com") ||
            host.endsWith("jwpcdn.com")

    private fun isSameSite(hostA: String, hostB: String): Boolean {
        if (hostA == hostB) return true
        val rootA = rootDomain(hostA)
        val rootB = rootDomain(hostB)
        return rootA.isNotBlank() && rootA == rootB
    }

    private fun rootDomain(host: String): String {
        val parts = host.split('.').filter { it.isNotBlank() }
        return if (parts.size >= 2) "${parts[parts.size - 2]}.${parts[parts.size - 1]}" else host
    }

    private fun isBlockedDomain(host: String): Boolean {
        if (host in BLOCKED_DOMAINS) return true
        var idx = host.indexOf('.')
        while (idx > 0 && idx < host.length - 1) {
            val parent = host.substring(idx + 1)
            if (parent in BLOCKED_DOMAINS) return true
            idx = host.indexOf('.', idx + 1)
        }
        return false
    }

    /**
     * Strong cosmetic CSS + MutationObserver + click-jacking overlay cleaner + YouTube ad-skipper.
     */
    const val COSMETIC_JS: String = """
        (function() {
            try {
                if (!document.getElementById('sdm-shields-style')) {
                    var style = document.createElement('style');
                    style.id = 'sdm-shields-style';
                    style.textContent = [
                        'ins.adsbygoogle',
                        '.adsbygoogle',
                        'iframe[src*="doubleclick"]',
                        'iframe[src*="googlesyndication"]',
                        'iframe[src*="adnxs"]',
                        'iframe[src*="exoclick"]',
                        'iframe[src*="juicyads"]',
                        'iframe[src*="popads"]',
                        'iframe[src*="adsterra"]',
                        'iframe[src*="/ads/"]',
                        'iframe[src*="/ad/"]',
                        'iframe[id^="google_ads_"]',
                        'iframe[name^="google_ads_"]',
                        'div[id^="google_ads_"]',
                        'div[id^="div-gpt-ad"]',
                        'div[data-google-query-id]',
                        'div[class*="ad-banner"]',
                        'div[class*="ad-container"]',
                        'div[class*="ad-wrapper"]',
                        'div[class*="ad-slot"]',
                        'div[class*="ad-unit"]',
                        'div[class*="ad_banner"]',
                        'div[class*="ad_container"]',
                        'div[class*="sticky-ad"]',
                        'div[class*="floating-ad"]',
                        'div[class*="bottom-ad"]',
                        'div[class*="top-ad"]',
                        'div[id*="ad-banner"]',
                        'div[id*="ad-container"]',
                        'div[id*="ad_banner"]',
                        'div[id*="ad_container"]',
                        'div[id*="sticky-ad"]',
                        'aside[class*="ad-"]',
                        'section[class*="ad-"]',
                        '.adsbox',
                        '.sponsored-ad',
                        '.sponsored-content',
                        '.taboola-widget',
                        '[id^="taboola-"]',
                        '[class*="taboola"]',
                        '.OUTBRAIN',
                        '[class*="outbrain"]',
                        '.mgbox',
                        '[id^="mgid"]',
                        '[class*="mgid"]',
                        'ytd-ad-slot-renderer',
                        'ytd-banner-promo-renderer',
                        'ytd-promoted-sparkles-web-renderer',
                        'ytd-display-ad-renderer',
                        'ytd-in-feed-ad-layout-renderer',
                        'ytd-action-companion-ad-renderer',
                        'ytm-promoted-sparkles-web-renderer',
                        'ytm-promoted-video-renderer',
                        'ytm-companion-ad-renderer',
                        'ytm-statement-banner-renderer',
                        'ytm-reel-shelf-renderer[is-ad]',
                        'ad-slot-renderer',
                        '.ytp-ad-overlay-container',
                        '.ytp-ad-message-container',
                        '.ytp-ad-module',
                        '.video-ads'
                    ].join(',') + '{ display: none !important; visibility: hidden !important; height: 0 !important; min-height: 0 !important; max-height: 0 !important; opacity: 0 !important; pointer-events: none !important; }';
                    (document.head || document.documentElement).appendChild(style);
                }

                // Clean dynamically injected ad iframes & invisible click-jacking overlays
                if (!window.__sdmShieldObserver) {
                    var cleanAds = function() {
                        try {
                            document.querySelectorAll('iframe').forEach(function(f) {
                                var src = (f.src || '').toLowerCase();
                                var id = (f.id || '').toLowerCase();
                                if (src.indexOf('doubleclick') !== -1 || src.indexOf('googlesyndication') !== -1 ||
                                    src.indexOf('exoclick') !== -1 || src.indexOf('adsterra') !== -1 ||
                                    src.indexOf('popads') !== -1 || src.indexOf('juicyads') !== -1 ||
                                    src.indexOf('propeller') !== -1 || src.indexOf('adnxs') !== -1 ||
                                    src.indexOf('/ads/') !== -1 || id.indexOf('google_ads') !== -1) {
                                    f.remove();
                                }
                            });
                            // Remove transparent full-screen click-hijack overlays (common on streaming sites)
                            document.querySelectorAll('div, a').forEach(function(el) {
                                var st = window.getComputedStyle(el);
                                if ((st.position === 'fixed' || st.position === 'absolute') &&
                                    parseInt(st.zIndex, 10) >= 99999 &&
                                    el.offsetWidth > window.innerWidth * 0.7 &&
                                    el.offsetHeight > window.innerHeight * 0.5 &&
                                    (parseFloat(st.opacity) < 0.08 || st.backgroundColor === 'rgba(0, 0, 0, 0)') &&
                                    !el.querySelector('video, input, form, button')) {
                                    el.remove();
                                }
                            });
                        } catch (e) {}
                    };
                    cleanAds();
                    var timer = null;
                    window.__sdmShieldObserver = new MutationObserver(function() {
                        if (timer) return;
                        timer = setTimeout(function() {
                            timer = null;
                            cleanAds();
                        }, 350);
                    });
                    if (document.body) {
                        window.__sdmShieldObserver.observe(document.body, { childList: true, subtree: true });
                    }
                }

                // YouTube ad auto-skip & fast-forward helper
                var h = location.hostname || '';
                if (h.indexOf('youtube.com') !== -1 && !window.__sdmYtShieldInstalled) {
                    window.__sdmYtShieldInstalled = true;
                    setInterval(function() {
                        try {
                            var skip = document.querySelector(
                                '.ytp-ad-skip-button, .ytp-ad-skip-button-modern, .ytp-skip-ad-button, .ytp-ad-skip-button-slot button'
                            );
                            if (skip) skip.click();
                            var adPlayer = document.querySelector('.ad-showing video, .ad-interrupting video');
                            if (adPlayer && isFinite(adPlayer.duration) && adPlayer.duration > 0) {
                                adPlayer.muted = true;
                                adPlayer.currentTime = adPlayer.duration;
                            }
                        } catch (e) {}
                    }, 350);
                }
            } catch (e) {}
        })();
    """

    private val MAIN_FRAME_AD_PATTERNS = listOf(
        "/popunder",
        "popads.net",
        "propellerads",
        "adsterra",
        "highcpmgate",
        "profitablegatecpm",
        "effectivegatecpm",
        "clickadu",
        "hilltopads",
        "exoclick",
        "juicyads",
        "trafficjunky"
    )

    private val BLOCKED_URL_PATTERNS = listOf(
        "/pagead/",
        "/api/stats/ads",
        "/get_midroll_info",
        "/ptracking?",
        "/ad_break",
        "/adserver/",
        "/popunder",
        "/vast.xml",
        "/vpaid",
        "doubleclick.net/",
        "googlesyndication.com/",
        "googleadservices.com/",
        "adsbygoogle.js",
        "gpt.js",
        "ima3.js",
        "pubads_impl"
    )

    private val THIRD_PARTY_AD_PREFIXES = listOf(
        "ad.",
        "ads.",
        "ad1.",
        "ad2.",
        "ads1.",
        "ads2.",
        "adserver.",
        "adservice.",
        "adsystem.",
        "adtech.",
        "adtrack.",
        "adclick.",
        "adx.",
        "banner.",
        "banners.",
        "pop.",
        "popups.",
        "popunder.",
        "syndication.",
        "prebid.",
        "bidder.",
        "rtb.",
        "ssp.",
        "dsp.",
        "tracker.",
        "tracking.",
        "pixel.",
        "telemetry.",
        "pagead.",
        "metrics."
    )

    private val THIRD_PARTY_AD_PATH_PATTERNS = listOf(
        "/ads/",
        "/ad/js",
        "/ads.js",
        "/ad.js",
        "/prebid",
        "/pop.js",
        "/popunder",
        "/adtag",
        "/adframe",
        "/adunit",
        "/banner",
        "/vast",
        "/vpaid",
        "ad_type=",
        "adformat=",
        "ad_slot="
    )

    private val BLOCKED_DOMAINS = hashSetOf(
        // Google Ads & Analytics
        "doubleclick.net",
        "googlesyndication.com",
        "googleadservices.com",
        "adservice.google.com",
        "google-analytics.com",
        "googletagmanager.com",
        "googletagservices.com",
        "imasdk.googleapis.com",
        "2mdn.net",
        "admob.com",
        "app-measurement.com",

        // Popunder / Streaming / Aggressive Ad Networks
        "popads.net",
        "popcash.net",
        "propellerads.com",
        "propellerclick.com",
        "adsterra.com",
        "highcpmgate.com",
        "highperformanceformat.com",
        "profitablegatecpm.com",
        "effectivegatecpm.com",
        "topcreativeformat.com",
        "exoclick.com",
        "exosrv.com",
        "realsrv.com",
        "juicyads.com",
        "trafficjunky.com",
        "trafficjunky.net",
        "trafficfactory.biz",
        "trafficstars.com",
        "plugrush.com",
        "ero-advertising.com",
        "admaven.com",
        "hilltopads.net",
        "clickadu.com",
        "monetag.com",
        "galaksion.com",
        "evadav.com",
        "adcash.com",
        "acscdn.com",
        "bidvertiser.com",
        "a-ads.com",
        "coinzilla.com",
        "bitmedia.io",
        "pushground.com",
        "richpush.co",
        "richads.com",
        "rollerads.com",
        "push.house",
        "izooto.com",
        "webpushr.com",
        "gravitec.net",
        "onclickads.net",
        "onclickalgo.com",
        "onclickmax.com",
        "onclkds.com",
        "betterbannerscloud.com",
        "tsyndicate.com",
        "stripchat.com",
        "bongacams.com",
        "chaturbate.com",

        // Native / Content Recommendation / Publisher Ad Wrappers
        "taboola.com",
        "outbrain.com",
        "mgid.com",
        "revcontent.com",
        "adskeeper.com",
        "adblade.com",
        "zemanta.com",
        "zergnet.com",
        "dianomi.com",
        "nativo.com",
        "bidtellect.com",
        "mediavine.com",
        "adthrive.com",
        "raptive.com",
        "cafemedia.com",
        "ezoic.net",
        "freestar.com",
        "playwire.com",
        "nitropay.com",
        "snigelweb.com",
        "setupad.com",
        "adpushup.com",
        "pubfuture.com",
        "infolinks.com",
        "vdo.ai",
        "connatix.com",
        "primis.tech",
        "anyclip.com",
        "ex.co",
        "aniview.com",
        "brid.tv",
        "jwpltx.com",

        // Major Ad Exchanges & Programmatic DSP/SSP
        "adnxs.com",
        "rubiconproject.com",
        "magnite.com",
        "pubmatic.com",
        "openx.net",
        "criteo.com",
        "criteo.net",
        "casalemedia.com",
        "indexww.com",
        "smartadserver.com",
        "amazon-adsystem.com",
        "advertising.com",
        "ads.yahoo.com",
        "gemini.yahoo.com",
        "media.net",
        "sharethrough.com",
        "triplelift.com",
        "33across.com",
        "yieldmo.com",
        "teads.tv",
        "seedtag.com",
        "justpremium.com",
        "ogury.com",
        "spotxchange.com",
        "springserve.com",
        "lkqd.net",
        "beachfront.com",
        "telaria.com",
        "tremorhub.com",
        "stickyadstv.com",
        "fwmrm.net",
        "innovid.com",
        "flashtalking.com",
        "sizmek.com",
        "serving-sys.com",
        "lijit.com",
        "sovrn.com",
        "gumgum.com",
        "undertone.com",
        "kargo.com",
        "sonobi.com",
        "conversantmedia.com",
        "adroll.com",
        "adsrvr.org",
        "bidswitch.net",
        "rlcdn.com",
        "tapad.com",
        "bluekai.com",
        "demdex.net",
        "krxd.net",
        "moatads.com",
        "doubleverify.com",
        "adsafeprotected.com",
        "chartbeat.com",
        "chartbeat.net",
        "omtrdc.net",
        "everesttech.net",
        "adform.net",
        "adition.com",
        "smaato.net",
        "adcolony.com",
        "unityads.unity3d.com",
        "applovin.com",
        "vungle.com",
        "ironsrc.com",
        "inmobi.com",
        "flurry.com",
        "fyber.com",
        "chartboost.com",
        "tapjoy.com",
        "startappservice.com",

        // Trackers & Telemetry
        "quantserve.com",
        "scorecardresearch.com",
        "hotjar.com",
        "clarity.ms",
        "segment.io",
        "segment.com",
        "mixpanel.com",
        "amplitude.com",
        "appsflyer.com",
        "adjust.com",
        "branch.io",
        "kochava.com",
        "singular.net",
        "onesignal.com",
        "newrelic.com",
        "nr-data.net",
        "bugsnag.com",
        "fullstory.com",
        "crazyegg.com",
        "mouseflow.com",
        "luckyorange.com",
        "bat.bing.com",
        "ads-twitter.com",
        "ads.tiktok.com",
        "analytics.tiktok.com",
        "ads.linkedin.com",
        "px.ads.linkedin.com",
        "ads.pinterest.com",
        "ct.pinterest.com",
        "ads.reddit.com",
        "alb.reddit.com",
        "events.redditmedia.com"
    )
}
