package com.sdm.mobile.ui

import android.annotation.SuppressLint
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Message
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.view.animation.DecelerateInterpolator
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebStorage
import android.webkit.WebView
import android.webkit.WebViewClient
import android.webkit.WebViewDatabase
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.ProgressBar
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items as gridItems
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Computer
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.ContentCut
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.PlayCircle
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.RangeSlider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.sdm.mobile.download.DownloadService
import com.sdm.mobile.extract.AdBlocker
import com.sdm.mobile.extract.VideoExtractor
import com.sdm.mobile.model.ClipRange
import com.sdm.mobile.model.DownloadTask
import com.sdm.mobile.model.MediaKind
import com.sdm.mobile.model.formatTimestamp
import com.sdm.mobile.model.parseTimestamp
import com.sdm.mobile.model.sanitizeFileName
import com.sdm.mobile.storage.CookieStore
import com.sdm.mobile.ui.theme.SdmAccent
import com.sdm.mobile.ui.theme.SdmBorder
import com.sdm.mobile.ui.theme.SdmDim
import com.sdm.mobile.ui.theme.SdmError
import com.sdm.mobile.ui.theme.SdmSurface
import com.sdm.mobile.ui.theme.SdmSurfaceAlt
import com.sdm.mobile.ui.theme.SdmText
import com.sdm.mobile.ui.theme.SdmWindow
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlin.math.roundToLong

private data class BrowserSniffedMedia(
    val url: String,
    val label: String,
    val ext: String,
    val isStream: Boolean,
    val isAudio: Boolean,
    val pageUrl: String,
    val pageTitle: String
)

private class BrowserTabState(
    val id: String = UUID.randomUUID().toString(),
    val isIncognito: Boolean = false
) {
    var currentUrl by mutableStateOf("")
    var title by mutableStateOf(if (isIncognito) "New Incognito tab" else "New tab")
    var progress by mutableIntStateOf(0)
    var hasFirstPaint by mutableStateOf(false)
    var loadError by mutableStateOf<String?>(null)
    var downloadBarDismissedForUrl by mutableStateOf("")
    var canGoBack by mutableStateOf(false)
    var canGoForward by mutableStateOf(false)
    var desktopMode by mutableStateOf(false)
    var blockedAdsCount by mutableIntStateOf(0)
    var playingDurationSec by mutableStateOf(0L)
    var previewBitmap by mutableStateOf<ImageBitmap?>(null)
    var webView: WebView? = null
    val detected = mutableStateListOf<BrowserSniffedMedia>()

    val hasPage: Boolean
        get() = currentUrl.startsWith("http://") || currentUrl.startsWith("https://")
}

private val BrowserIncognitoBarBg = Color(0xFF211831)
private val BrowserIncognitoAccent = Color(0xFFC084FC)
private const val BROWSER_MOBILE_UA =
    "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Mobile Safari/537.36"
private const val BROWSER_DESKTOP_UA =
    "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Safari/537.36"

/**
 * Chrome-style multi-tab in-app browser hosted inside MainActivity:
 * - Opens on a clean New Tab page (nothing auto-loaded).
 * - Full multi-tab switcher with Normal & Incognito tabs (Incognito is signed-out by default).
 * - Fullscreen HTML5/YouTube video playback support.
 * - Instant switching between Browser and Downloads without reloading or losing any tab state.
 */
@OptIn(ExperimentalMaterial3Api::class)
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun SdmBrowserPane(
    visible: Boolean,
    incognito: Boolean,
    pendingUrl: String?,
    onPendingUrlConsumed: () -> Unit,
    onIncognitoChange: (Boolean) -> Unit,
    onInspectUrl: (url: String, isIncognito: Boolean) -> Unit,
    onSwitchToDownloads: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val focusManager = LocalFocusManager.current
    val lifecycleOwner = LocalLifecycleOwner.current

    val tabs = remember { mutableStateListOf(BrowserTabState(isIncognito = incognito)) }
    var activeTabId by remember { mutableStateOf(tabs.first().id) }
    val activeTab = tabs.firstOrNull { it.id == activeTabId } ?: tabs.first()

    var addressInput by remember(activeTab.id) { mutableStateOf(activeTab.currentUrl) }
    var isAddressFocused by remember { mutableStateOf(false) }
    LaunchedEffect(activeTab.id, activeTab.currentUrl, isAddressFocused) {
        if (!isAddressFocused) {
            addressInput = activeTab.currentUrl
        }
    }
    var showBrowserMenu by remember { mutableStateOf(false) }
    var showShieldsMenu by remember { mutableStateOf(false) }
    var showTabSwitcher by remember { mutableStateOf(false) }
    var showDetectedSheet by remember { mutableStateOf(false) }
    var detectedDurationSec by remember { mutableStateOf(0L) }
    val adBlockEnabled by AdBlocker.enabled.collectAsState()
    val totalAdsBlocked by AdBlocker.totalBlocked.collectAsState()

    // Fullscreen video state (for YouTube / HTML5 video players)
    var fullscreenView by remember { mutableStateOf<View?>(null) }
    var fullscreenCallback by remember { mutableStateOf<WebChromeClient.CustomViewCallback?>(null) }

    fun applyPrivacyAndUa(wv: WebView, isIncog: Boolean, desktop: Boolean) {
        val cm = CookieManager.getInstance()
        cm.setAcceptCookie(!isIncog)
        cm.setAcceptThirdPartyCookies(wv, !isIncog)
        if (isIncog) {
            wv.clearCache(true)
            wv.clearFormData()
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            wv.importantForAutofill = if (isIncog) {
                View.IMPORTANT_FOR_AUTOFILL_NO
            } else {
                View.IMPORTANT_FOR_AUTOFILL_YES
            }
        }
        wv.settings.apply {
            cacheMode = if (isIncog) WebSettings.LOAD_NO_CACHE else WebSettings.LOAD_DEFAULT
            @Suppress("DEPRECATION")
            saveFormData = false
            userAgentString = if (desktop) BROWSER_DESKTOP_UA else BROWSER_MOBILE_UA
            useWideViewPort = true
            loadWithOverviewMode = desktop
        }
        wv.clearFormData()
    }

    fun destroyTabWebView(tab: BrowserTabState) {
        val wv = tab.webView ?: return
        tab.webView = null
        runCatching {
            wv.stopLoading()
            wv.onPause()
            wv.clearHistory()
            wv.clearFormData()
            wv.loadUrl("about:blank")
            (wv.parent as? ViewGroup)?.removeView(wv)
            wv.destroy()
        }
    }

    fun resetTabToHome(tab: BrowserTabState) {
        if (fullscreenView != null) {
            fullscreenCallback?.onCustomViewHidden()
            fullscreenView = null
            fullscreenCallback = null
        }
        destroyTabWebView(tab)
        tab.currentUrl = ""
        tab.hasFirstPaint = false
        tab.loadError = null
        tab.progress = 0
        tab.canGoBack = false
        tab.canGoForward = false
        tab.playingDurationSec = 0L
        tab.blockedAdsCount = 0
        tab.previewBitmap = null
        tab.title = if (tab.isIncognito) "New Incognito tab" else "New tab"
        tab.detected.clear()
        if (tab.id == activeTab.id) {
            addressInput = ""
        }
    }

    fun wipeTabIncognitoData(tab: BrowserTabState) {
        runCatching {
            tab.webView?.clearCache(true)
            tab.webView?.clearHistory()
            tab.webView?.clearFormData()
            // Only wipe global WebStorage if no normal tabs are open (otherwise normal tabs lose localStorage)
            if (tabs.none { !it.isIncognito && it.id != tab.id }) {
                WebStorage.getInstance().deleteAllData()
            }
            val cm = CookieManager.getInstance()
            cm.removeSessionCookies(null)
            cm.flush()
        }
    }

    fun captureTabPreview(tab: BrowserTabState) {
        val wv = tab.webView ?: return
        if (!tab.hasPage || wv.width <= 0 || wv.height <= 0) return
        runCatching {
            val targetW = 360
            val scale = targetW.toFloat() / wv.width.toFloat()
            val targetH = (wv.height * scale).toInt().coerceIn(200, 520)
            val bmp = Bitmap.createBitmap(targetW, targetH, Bitmap.Config.RGB_565)
            val canvas = android.graphics.Canvas(bmp)
            canvas.scale(scale, scale)
            canvas.translate(-wv.scrollX.toFloat(), -wv.scrollY.toFloat())
            wv.draw(canvas)
            tab.previewBitmap = bmp.asImageBitmap()
        }
    }

    fun openNewTab(isIncog: Boolean, initialUrl: String? = null) {
        captureTabPreview(activeTab)
        val tab = BrowserTabState(isIncognito = isIncog)
        if (!initialUrl.isNullOrBlank()) {
            tab.currentUrl = normalizeBrowserInput(initialUrl)
        }
        tabs.add(tab)
        activeTabId = tab.id
        onIncognitoChange(isIncog)
    }

    fun closeTab(tab: BrowserTabState) {
        if (fullscreenView != null && tab.id == activeTabId) {
            fullscreenCallback?.onCustomViewHidden()
            fullscreenView = null
            fullscreenCallback = null
        }
        if (tab.isIncognito) wipeTabIncognitoData(tab)
        destroyTabWebView(tab)
        val idx = tabs.indexOfFirst { it.id == tab.id }
        if (idx >= 0) tabs.removeAt(idx)
        if (tabs.isEmpty()) {
            val fresh = BrowserTabState(isIncognito = false)
            tabs.add(fresh)
            activeTabId = fresh.id
            onIncognitoChange(false)
        } else if (activeTabId == tab.id) {
            val next = tabs[idx.coerceAtMost(tabs.lastIndex)]
            activeTabId = next.id
            onIncognitoChange(next.isIncognito)
        }
    }

    fun navigateTab(tab: BrowserTabState, raw: String) {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return
        val normalized = normalizeBrowserInput(trimmed)
        val url = if (AdBlocker.enabled.value) AdBlocker.stripTrackingParams(normalized) else normalized
        focusManager.clearFocus()
        tab.loadError = null
        tab.downloadBarDismissedForUrl = ""
        val hadPage = tab.hasPage
        tab.currentUrl = url
        tab.progress = 15
        tab.detected.clear()
        tab.playingDurationSec = 0L
        if (tab.id == activeTab.id) {
            addressInput = url
        }
        // Only call loadUrl directly if the WebView is already mounted; otherwise AndroidView factory loads it once.
        if (hadPage) {
            tab.webView?.let { wv ->
                applyPrivacyAndUa(wv, tab.isIncognito, tab.desktopMode)
                wv.loadUrl(url)
            }
        }
    }

    fun openPageInspector(tab: BrowserTabState, targetUrl: String) {
        if (!tab.isIncognito) {
            runCatching { CookieStore.saveFromWebView(context, targetUrl) }
        }
        onInspectUrl(targetUrl, tab.isIncognito)
    }

    fun recordPlayingVideo(tab: BrowserTabState, videoUrl: String, durationSec: Long) {
        val lower = videoUrl.lowercase()
        if (!lower.startsWith("http://") && !lower.startsWith("https://")) {
            if (durationSec > 0L) {
                tab.webView?.post { tab.playingDurationSec = durationSec }
            }
            return
        }
        val pathOnly = lower.substringBefore('?')
        val ext = when {
            pathOnly.endsWith(".m3u8") || lower.contains(".m3u8") -> "m3u8"
            pathOnly.endsWith(".mpd") || lower.contains(".mpd?") -> "mpd"
            pathOnly.endsWith(".webm") -> "webm"
            pathOnly.endsWith(".mkv") -> "mkv"
            pathOnly.endsWith(".mov") -> "mov"
            else -> "mp4"
        }
        val isStream = ext == "m3u8" || ext == "mpd"
        val item = BrowserSniffedMedia(
            url = videoUrl,
            label = if (isStream) "Playing Video Stream (${ext.uppercase()})" else "Playing Video (${ext.uppercase()})",
            ext = ext,
            isStream = isStream,
            isAudio = false,
            pageUrl = tab.currentUrl,
            pageTitle = tab.title
        )
        tab.webView?.post {
            if (durationSec > 0L) tab.playingDurationSec = durationSec
            // Prepend actively playing video without wiping previously captured HLS/DASH master streams
            tab.detected.removeAll { it.url == videoUrl }
            tab.detected.add(0, item)
            if (tab.detected.size > 4) {
                tab.detected.removeAt(tab.detected.lastIndex)
            }
        }
    }

    fun recordIfMedia(tab: BrowserTabState, reqUrl: String, headers: Map<String, String>?) {
        val lower = reqUrl.lowercase()
        if (lower.startsWith("data:") || lower.startsWith("blob:") || !lower.startsWith("http")) return
        // Skip HLS/DASH segment chunks, non-video files, and decorative preview/background loops
        if (lower.contains(".ts?") || lower.endsWith(".ts") ||
            lower.contains(".m4s?") || lower.endsWith(".m4s") ||
            lower.contains("seg-") || lower.contains("chunk-") || lower.contains("/segment") ||
            lower.contains("preview") || lower.contains("thumbnail") || lower.contains("thumb_") ||
            lower.contains("sprite") || lower.contains("poster") || lower.contains("background") ||
            lower.contains("avatar") || lower.contains("emoji") || lower.contains("sticker")
        ) return

        val pathOnly = lower.substringBefore('?')
        // Strictly ignore non-video web assets
        if (pathOnly.endsWith(".js") || pathOnly.endsWith(".css") ||
            pathOnly.endsWith(".png") || pathOnly.endsWith(".jpg") || pathOnly.endsWith(".jpeg") ||
            pathOnly.endsWith(".webp") || pathOnly.endsWith(".gif") || pathOnly.endsWith(".svg") ||
            pathOnly.endsWith(".ico") || pathOnly.endsWith(".woff") || pathOnly.endsWith(".woff2") ||
            pathOnly.endsWith(".ttf") || pathOnly.endsWith(".json") || pathOnly.endsWith(".vtt") ||
            pathOnly.endsWith(".xml") || pathOnly.endsWith(".html") || pathOnly.endsWith(".php") ||
            pathOnly.endsWith(".txt") || pathOnly.endsWith(".pdf") || pathOnly.endsWith(".zip")
        ) return

        val secFetchDest = headers?.entries?.firstOrNull { it.key.equals("Sec-Fetch-Dest", ignoreCase = true) }?.value?.lowercase()
        val acceptHeader = headers?.entries?.firstOrNull { it.key.equals("Accept", ignoreCase = true) }?.value?.lowercase()

        val ext = when {
            pathOnly.endsWith(".m3u8") || lower.contains(".m3u8") ||
                acceptHeader?.contains("mpegurl") == true -> "m3u8"
            pathOnly.endsWith(".mpd") || lower.contains(".mpd?") ||
                acceptHeader?.contains("dash+xml") == true -> "mpd"
            pathOnly.endsWith(".mp4") -> "mp4"
            pathOnly.endsWith(".webm") -> "webm"
            pathOnly.endsWith(".mkv") -> "mkv"
            pathOnly.endsWith(".mov") -> "mov"
            pathOnly.endsWith(".m4v") -> "m4v"
            pathOnly.endsWith(".mp3") -> "mp3"
            pathOnly.endsWith(".m4a") -> "m4a"
            secFetchDest == "video" -> "mp4"
            acceptHeader?.contains("video/") == true -> "mp4"
            else -> return
        }

        val isStream = ext == "m3u8" || ext == "mpd"
        val isAudio = ext == "mp3" || ext == "m4a"
        val item = BrowserSniffedMedia(
            url = reqUrl,
            label = when {
                isStream -> "Video (${ext.uppercase()})"
                isAudio -> "Audio (${ext.uppercase()})"
                else -> "Video (${ext.uppercase()})"
            },
            ext = ext,
            isStream = isStream,
            isAudio = isAudio,
            pageUrl = tab.currentUrl,
            pageTitle = tab.title
        )

        tab.webView?.post {
            // If we already detected a master.m3u8 for this same video path, ignore its sub-variant playlists
            val existingMaster = tab.detected.firstOrNull { it.url.contains("master.m3u8", ignoreCase = true) }
            if (existingMaster != null && ext == "m3u8" && !lower.contains("master.m3u8")) {
                val masterDir = existingMaster.url.substringBeforeLast('/')
                if (reqUrl.startsWith(masterDir)) return@post
            }
            if (tab.detected.none { it.url == reqUrl }) {
                if (isStream && lower.contains("master.m3u8")) {
                    // Replace sub-variants with the master playlist for the actively playing video
                    tab.detected.removeAll { it.isStream }
                    tab.detected.add(0, item)
                } else {
                    tab.detected.add(0, item)
                    if (tab.detected.size > 3) {
                        tab.detected.removeAt(tab.detected.lastIndex)
                    }
                }
            }
        }
    }

    // Keep CookieManager synced with active tab's Incognito state whenever switching tabs
    LaunchedEffect(activeTab.id, activeTab.isIncognito) {
        onIncognitoChange(activeTab.isIncognito)
        val cm = CookieManager.getInstance()
        cm.setAcceptCookie(!activeTab.isIncognito)
        activeTab.webView?.let { wv ->
            applyPrivacyAndUa(wv, activeTab.isIncognito, activeTab.desktopMode)
        }
    }

    // Handle external "Incognito browser" trigger from MainActivity menu
    LaunchedEffect(incognito) {
        if (incognito && !activeTab.isIncognito) {
            val existingIncog = tabs.lastOrNull { it.isIncognito }
            if (existingIncog != null) {
                activeTabId = existingIncog.id
            } else {
                openNewTab(isIncog = true)
            }
        }
    }

    // Handle externally requested URL (e.g. "Open in Built-in Browser")
    LaunchedEffect(pendingUrl) {
        val target = pendingUrl ?: return@LaunchedEffect
        if (activeTab.hasPage) {
            openNewTab(isIncog = incognito, initialUrl = target)
        } else {
            navigateTab(activeTab, target)
        }
        onPendingUrlConsumed()
    }

    // Never persist browsing history; auto-close and wipe all Incognito tabs whenever exiting/backgrounding the app
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) {
                val incogTabs = tabs.filter { it.isIncognito }
                if (incogTabs.isNotEmpty()) {
                    if (fullscreenView != null && tabs.firstOrNull { it.id == activeTabId }?.isIncognito == true) {
                        fullscreenCallback?.onCustomViewHidden()
                        fullscreenView = null
                        fullscreenCallback = null
                    }
                    incogTabs.forEach { tab ->
                        wipeTabIncognitoData(tab)
                        destroyTabWebView(tab)
                        tabs.remove(tab)
                    }
                    if (tabs.isEmpty()) {
                        val fresh = BrowserTabState(isIncognito = false)
                        tabs.add(fresh)
                        activeTabId = fresh.id
                        addressInput = ""
                    } else if (tabs.none { it.id == activeTabId }) {
                        val fallback = tabs.last()
                        activeTabId = fallback.id
                        addressInput = fallback.currentUrl
                    }
                    onIncognitoChange(false)
                    showTabSwitcher = false
                    showDetectedSheet = false
                    showBrowserMenu = false
                    showShieldsMenu = false
                }
                // Clear all browser history & form data across remaining tabs so zero history is saved
                tabs.forEach { tab ->
                    tab.webView?.clearHistory()
                    tab.webView?.clearFormData()
                    tab.canGoBack = false
                    tab.canGoForward = false
                }
                runCatching {
                    WebViewDatabase.getInstance(context).clearFormData()
                }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            tabs.forEach { tab ->
                if (tab.isIncognito) wipeTabIncognitoData(tab)
                destroyTabWebView(tab)
            }
            runCatching {
                WebViewDatabase.getInstance(context).clearFormData()
                CookieManager.getInstance().setAcceptCookie(true)
                CookieManager.getInstance().flush()
            }
        }
    }

    BackHandler(enabled = visible) {
        when {
            fullscreenView != null -> {
                fullscreenCallback?.onCustomViewHidden()
                fullscreenView = null
                fullscreenCallback = null
            }
            activeTab.webView?.canGoBack() == true -> {
                activeTab.loadError = null
                activeTab.webView?.goBack()
            }
            activeTab.hasPage -> resetTabToHome(activeTab)
            else -> onSwitchToDownloads()
        }
    }

    val isIncog = activeTab.isIncognito
    val barBg = if (isIncog) BrowserIncognitoBarBg else SdmSurface
    val activeAccent = if (isIncog) BrowserIncognitoAccent else SdmAccent
    val isVideoPage = remember(activeTab.currentUrl) { isKnownVideoPage(activeTab.currentUrl) }

    // Background-warm VideoExtractor cache on known video pages so tapping Download opens qualities instantly
    LaunchedEffect(activeTab.currentUrl, isVideoPage, activeTab.isIncognito) {
        val url = activeTab.currentUrl
        if (visible && isVideoPage && url.startsWith("http")) {
            delay(450L)
            val cookies = if (activeTab.isIncognito) null else CookieStore.cookiesPathForUrl(url)
            VideoExtractor.prefetch(url, cookiesPath = cookies)
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(SdmWindow)
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            // Chrome-style Top Bar (hidden during fullscreen video)
            if (visible && fullscreenView == null) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(barBg)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 6.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        // Show Home button only when a page is loaded
                        if (activeTab.hasPage) {
                            IconButton(
                                onClick = {
                                    focusManager.clearFocus()
                                    resetTabToHome(activeTab)
                                },
                                modifier = Modifier.size(38.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Home,
                                    contentDescription = "Home",
                                    tint = SdmText,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        } else {
                            Spacer(Modifier.width(8.dp))
                        }

                        // Chrome-style Omnibox
                        Row(
                            modifier = Modifier
                                .weight(1f)
                                .height(40.dp)
                                .clip(RoundedCornerShape(20.dp))
                                .background(if (isIncog) Color(0xFF322549) else SdmSurfaceAlt)
                                .padding(start = 12.dp, end = 4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = when {
                                    isIncog -> Icons.Rounded.VisibilityOff
                                    activeTab.currentUrl.startsWith("https://") -> Icons.Rounded.Lock
                                    else -> Icons.Rounded.Search
                                },
                                contentDescription = null,
                                tint = if (isIncog) BrowserIncognitoAccent else SdmDim,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(Modifier.width(8.dp))
                            Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                                if (addressInput.isEmpty()) {
                                    Text(
                                        text = if (isIncog) "Search or type URL (Incognito)" else "Search or type web address",
                                        color = SdmDim,
                                        fontSize = 13.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                BasicTextField(
                                    value = addressInput,
                                    onValueChange = { addressInput = it },
                                    singleLine = true,
                                    textStyle = TextStyle(color = SdmText, fontSize = 13.sp),
                                    cursorBrush = SolidColor(activeAccent),
                                    keyboardOptions = KeyboardOptions(
                                        keyboardType = KeyboardType.Uri,
                                        imeAction = ImeAction.Go
                                    ),
                                    keyboardActions = KeyboardActions(
                                        onGo = { navigateTab(activeTab, addressInput) }
                                    ),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .onFocusChanged { isAddressFocused = it.isFocused }
                                )
                            }
                            Spacer(Modifier.width(4.dp))
                            if (isAddressFocused && addressInput.isNotEmpty()) {
                                IconButton(
                                    onClick = { addressInput = "" },
                                    modifier = Modifier.size(32.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Close,
                                        contentDescription = "Clear",
                                        tint = SdmDim,
                                        modifier = Modifier.size(17.dp)
                                    )
                                }
                            }
                            if (activeTab.hasPage) {
                                val isLoadingPage = activeTab.progress in 1..99
                                IconButton(
                                    onClick = {
                                        focusManager.clearFocus()
                                        if (isLoadingPage) {
                                            activeTab.webView?.stopLoading()
                                            activeTab.progress = 0
                                        } else {
                                            activeTab.loadError = null
                                            activeTab.progress = 15
                                            activeTab.webView?.reload()
                                        }
                                    },
                                    modifier = Modifier.size(32.dp)
                                ) {
                                    Icon(
                                        imageVector = if (isLoadingPage) Icons.Rounded.Close else Icons.Rounded.Refresh,
                                        contentDescription = if (isLoadingPage) "Stop loading" else "Reload",
                                        tint = if (isLoadingPage) activeAccent else SdmText.copy(alpha = 0.85f),
                                        modifier = Modifier.size(19.dp)
                                    )
                                }
                            } else if (!isAddressFocused) {
                                Spacer(Modifier.width(8.dp))
                            }
                        }

                        Spacer(Modifier.width(2.dp))

                        // Brave-style SDM Shields (Ad & Tracker Blocker) button
                        Box {
                            IconButton(
                                onClick = { showShieldsMenu = true },
                                modifier = Modifier.size(38.dp)
                            ) {
                                BadgedBox(
                                    badge = {
                                        if (adBlockEnabled && activeTab.blockedAdsCount > 0) {
                                            Badge(
                                                containerColor = Color(0xFFFB542B),
                                                contentColor = Color.White
                                            ) {
                                                Text(
                                                    text = if (activeTab.blockedAdsCount > 99) "99+" else "${activeTab.blockedAdsCount}",
                                                    fontSize = 9.sp
                                                )
                                            }
                                        }
                                    }
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Shield,
                                        contentDescription = "Ad Blocker (SDM Shields)",
                                        tint = if (adBlockEnabled) Color(0xFFFB542B) else SdmDim,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                            }
                            DropdownMenu(
                                expanded = showShieldsMenu,
                                onDismissRequest = { showShieldsMenu = false },
                                containerColor = SdmSurface
                            ) {
                                Column(
                                    modifier = Modifier
                                        .width(240.dp)
                                        .padding(horizontal = 14.dp, vertical = 10.dp)
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Icon(
                                            Icons.Rounded.Shield,
                                            contentDescription = null,
                                            tint = if (adBlockEnabled) Color(0xFFFB542B) else SdmDim,
                                            modifier = Modifier.size(20.dp)
                                        )
                                        Spacer(Modifier.width(8.dp))
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = "SDM Shields",
                                                color = SdmText,
                                                fontSize = 14.sp,
                                                fontWeight = FontWeight.Bold
                                            )
                                            Text(
                                                text = if (adBlockEnabled) "Ads & trackers blocked" else "Shields are down",
                                                color = SdmDim,
                                                fontSize = 11.sp
                                            )
                                        }
                                        Switch(
                                            checked = adBlockEnabled,
                                            onCheckedChange = { next ->
                                                AdBlocker.setEnabled(context, next)
                                                if (activeTab.hasPage) {
                                                    activeTab.blockedAdsCount = 0
                                                    activeTab.webView?.reload()
                                                }
                                            },
                                            colors = SwitchDefaults.colors(
                                                checkedThumbColor = Color.White,
                                                checkedTrackColor = Color(0xFFFB542B),
                                                uncheckedThumbColor = SdmDim,
                                                uncheckedTrackColor = SdmSurfaceAlt
                                            )
                                        )
                                    }
                                    Spacer(Modifier.height(10.dp))
                                    HorizontalDivider(color = SdmBorder)
                                    Spacer(Modifier.height(8.dp))
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Column {
                                            Text("${activeTab.blockedAdsCount}", color = Color(0xFFFB542B), fontSize = 18.sp, fontWeight = FontWeight.Bold)
                                            Text("Blocked on page", color = SdmDim, fontSize = 11.sp)
                                        }
                                        Column(horizontalAlignment = Alignment.End) {
                                            Text("$totalAdsBlocked", color = SdmText, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                                            Text("Total blocked", color = SdmDim, fontSize = 11.sp)
                                        }
                                    }
                                }
                            }
                        }

                        // Chrome-style Tab Counter button [ 1 ]
                        Box(
                            modifier = Modifier
                                .size(38.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .clickable {
                                    captureTabPreview(activeTab)
                                    showTabSwitcher = true
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(22.dp)
                                    .border(
                                        width = 1.8.dp,
                                        color = if (isIncog) BrowserIncognitoAccent else SdmText,
                                        shape = RoundedCornerShape(5.dp)
                                    ),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = if (tabs.size > 99) ":D" else "${tabs.size}",
                                    color = if (isIncog) BrowserIncognitoAccent else SdmText,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }

                        // Chrome-style Overflow Menu
                        Box {
                            IconButton(
                                onClick = { showBrowserMenu = true },
                                modifier = Modifier.size(38.dp)
                            ) {
                                Icon(
                                    Icons.Rounded.MoreVert,
                                    contentDescription = "Menu",
                                    tint = if (isIncog) BrowserIncognitoAccent else SdmDim,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                            DropdownMenu(
                                expanded = showBrowserMenu,
                                onDismissRequest = { showBrowserMenu = false },
                                containerColor = SdmSurface
                            ) {
                                // Chrome top action strip: Back, Forward, Reload, Copy Link
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 8.dp, vertical = 4.dp),
                                    horizontalArrangement = Arrangement.SpaceEvenly
                                ) {
                                    IconButton(
                                        enabled = activeTab.canGoBack,
                                        onClick = {
                                            showBrowserMenu = false
                                            activeTab.webView?.goBack()
                                        },
                                        modifier = Modifier.size(36.dp)
                                    ) {
                                        Icon(
                                            Icons.AutoMirrored.Rounded.ArrowBack,
                                            contentDescription = "Back",
                                            tint = if (activeTab.canGoBack) SdmText else SdmDim.copy(alpha = 0.4f),
                                            modifier = Modifier.size(20.dp)
                                        )
                                    }
                                    IconButton(
                                        enabled = activeTab.canGoForward,
                                        onClick = {
                                            showBrowserMenu = false
                                            activeTab.webView?.goForward()
                                        },
                                        modifier = Modifier.size(36.dp)
                                    ) {
                                        Icon(
                                            Icons.AutoMirrored.Rounded.ArrowForward,
                                            contentDescription = "Forward",
                                            tint = if (activeTab.canGoForward) SdmText else SdmDim.copy(alpha = 0.4f),
                                            modifier = Modifier.size(20.dp)
                                        )
                                    }
                                    IconButton(
                                        enabled = activeTab.hasPage,
                                        onClick = {
                                            showBrowserMenu = false
                                            if (activeTab.progress in 1..99) {
                                                activeTab.webView?.stopLoading()
                                            } else {
                                                activeTab.webView?.reload()
                                            }
                                        },
                                        modifier = Modifier.size(36.dp)
                                    ) {
                                        Icon(
                                            if (activeTab.progress in 1..99) Icons.Rounded.Close else Icons.Rounded.Refresh,
                                            contentDescription = "Reload",
                                            tint = if (activeTab.hasPage) SdmText else SdmDim.copy(alpha = 0.4f),
                                            modifier = Modifier.size(20.dp)
                                        )
                                    }
                                    IconButton(
                                        enabled = activeTab.hasPage,
                                        onClick = {
                                            showBrowserMenu = false
                                            val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                            cm.setPrimaryClip(ClipData.newPlainText("URL", activeTab.currentUrl))
                                            Toast.makeText(context, "Link copied", Toast.LENGTH_SHORT).show()
                                        },
                                        modifier = Modifier.size(36.dp)
                                    ) {
                                        Icon(
                                            Icons.Rounded.ContentCopy,
                                            contentDescription = "Copy link",
                                            tint = if (activeTab.hasPage) SdmText else SdmDim.copy(alpha = 0.4f),
                                            modifier = Modifier.size(18.dp)
                                        )
                                    }
                                }
                                HorizontalDivider(color = SdmBorder)
                                DropdownMenuItem(
                                    text = { Text("New tab", color = SdmText) },
                                    leadingIcon = { Icon(Icons.Rounded.Add, null, tint = SdmDim) },
                                    onClick = {
                                        showBrowserMenu = false
                                        openNewTab(isIncog = false)
                                    }
                                )
                                DropdownMenuItem(
                                    text = { Text("New Incognito tab", color = BrowserIncognitoAccent) },
                                    leadingIcon = { Icon(Icons.Rounded.VisibilityOff, null, tint = BrowserIncognitoAccent) },
                                    onClick = {
                                        showBrowserMenu = false
                                        openNewTab(isIncog = true)
                                    }
                                )
                                DropdownMenuItem(
                                    text = {
                                        Text(
                                            text = "Desktop site",
                                            color = if (activeTab.desktopMode) SdmAccent else SdmText
                                        )
                                    },
                                    leadingIcon = {
                                        Icon(
                                            Icons.Rounded.Computer,
                                            null,
                                            tint = if (activeTab.desktopMode) SdmAccent else SdmDim
                                        )
                                    },
                                    trailingIcon = if (activeTab.desktopMode) {
                                        { Icon(Icons.Rounded.Check, null, tint = SdmAccent, modifier = Modifier.size(16.dp)) }
                                    } else null,
                                    onClick = {
                                        showBrowserMenu = false
                                        activeTab.desktopMode = !activeTab.desktopMode
                                        activeTab.webView?.let { wv ->
                                            applyPrivacyAndUa(wv, activeTab.isIncognito, activeTab.desktopMode)
                                            if (activeTab.hasPage) wv.reload()
                                        }
                                    }
                                )
                                HorizontalDivider(color = SdmBorder)
                                DropdownMenuItem(
                                    text = { Text("Clear browsing data", color = SdmText) },
                                    leadingIcon = { Icon(Icons.Rounded.DeleteSweep, null, tint = SdmDim) },
                                    onClick = {
                                        showBrowserMenu = false
                                        tabs.forEach { t ->
                                            t.webView?.clearCache(true)
                                            t.webView?.clearHistory()
                                            t.webView?.clearFormData()
                                            t.detected.clear()
                                        }
                                        runCatching {
                                            WebStorage.getInstance().deleteAllData()
                                            CookieManager.getInstance().removeAllCookies(null)
                                            CookieManager.getInstance().flush()
                                        }
                                        Toast.makeText(context, "Browsing data cleared", Toast.LENGTH_SHORT).show()
                                    }
                                )
                            }
                        }
                    }

                    if (activeTab.progress in 1..99) {
                        LinearProgressIndicator(
                            progress = { activeTab.progress / 100f },
                            color = activeAccent,
                            trackColor = Color.Transparent,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(2.5.dp)
                        )
                    }
                }
            }

            // Tab Viewport: each tab with a loaded page keeps its own live WebView!
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
            ) {
                tabs.forEach { tab ->
                    if (tab.hasPage) {
                        key(tab.id) {
                            AndroidView(
                                modifier = Modifier.fillMaxSize(),
                                factory = { ctx ->
                                    val wv = WebView(ctx).apply {
                                        tab.webView = this
                                        setBackgroundColor(android.graphics.Color.parseColor("#0E1117"))
                                        settings.javaScriptEnabled = true
                                        settings.domStorageEnabled = true
                                        settings.javaScriptCanOpenWindowsAutomatically = false
                                        settings.setSupportMultipleWindows(true)
                                        settings.mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
                                        settings.allowFileAccess = false
                                        settings.allowContentAccess = false
                                        settings.mediaPlaybackRequiresUserGesture = false
                                        settings.setSupportZoom(true)
                                        settings.builtInZoomControls = true
                                        settings.displayZoomControls = false
                                        applyPrivacyAndUa(this, tab.isIncognito, tab.desktopMode)

                                        addJavascriptInterface(
                                            object {
                                                @JavascriptInterface
                                                fun onVideoPlaying(src: String?, durationSec: Double) {
                                                    val dur = if (durationSec.isFinite() && durationSec > 0) durationSec.toLong() else 0L
                                                    recordPlayingVideo(tab, src.orEmpty(), dur)
                                                }
                                            },
                                            "SdmMediaBridge"
                                        )

                                        setDownloadListener { dlUrl, _, _, _, _ ->
                                            if (!dlUrl.isNullOrBlank() && dlUrl.startsWith("http")) {
                                                post { openPageInspector(tab, dlUrl) }
                                            }
                                        }

                                        webChromeClient = object : WebChromeClient() {
                                            override fun onReceivedTitle(view: WebView?, title: String?) {
                                                if (!title.isNullOrBlank()) tab.title = title
                                            }

                                            override fun onProgressChanged(view: WebView?, newProgress: Int) {
                                                tab.progress = newProgress
                                            }

                                            override fun onCreateWindow(
                                                view: WebView?,
                                                isDialog: Boolean,
                                                isUserGesture: Boolean,
                                                resultMsg: Message?
                                            ): Boolean {
                                                // Block all non-user-initiated JS popups/popunders
                                                if (!isUserGesture || resultMsg == null) return false
                                                val transport = resultMsg.obj as? WebView.WebViewTransport ?: return false
                                                val tempWv = WebView(ctx).apply {
                                                    webViewClient = object : WebViewClient() {
                                                        override fun shouldOverrideUrlLoading(
                                                            v: WebView?,
                                                            req: WebResourceRequest?
                                                        ): Boolean {
                                                            val targetUrl = req?.url?.toString().orEmpty()
                                                            if (targetUrl.startsWith("http://") || targetUrl.startsWith("https://")) {
                                                                if (AdBlocker.shouldBlock(targetUrl, pageUrl = tab.currentUrl, isMainFrame = true)) {
                                                                    AdBlocker.recordBlocked()
                                                                    tab.blockedAdsCount += 1
                                                                } else {
                                                                    openNewTab(isIncog = tab.isIncognito, initialUrl = targetUrl)
                                                                }
                                                            }
                                                            v?.destroy()
                                                            return true
                                                        }
                                                    }
                                                }
                                                transport.webView = tempWv
                                                resultMsg.sendToTarget()
                                                return true
                                            }

                                            override fun onShowCustomView(view: View?, callback: CustomViewCallback?) {
                                                fullscreenView = view
                                                fullscreenCallback = callback
                                            }

                                            override fun onHideCustomView() {
                                                fullscreenCallback?.onCustomViewHidden()
                                                fullscreenView = null
                                                fullscreenCallback = null
                                            }
                                        }
                                        webViewClient = object : WebViewClient() {
                                            override fun shouldOverrideUrlLoading(
                                                view: WebView?,
                                                request: WebResourceRequest?
                                            ): Boolean {
                                                val uri = request?.url ?: return false
                                                val reqUrl = uri.toString()
                                                val scheme = uri.scheme?.lowercase().orEmpty()

                                                if (scheme == "http" || scheme == "https") {
                                                    if (AdBlocker.shouldBlock(reqUrl, pageUrl = tab.currentUrl, isMainFrame = true)) {
                                                        AdBlocker.recordBlocked()
                                                        view?.post { tab.blockedAdsCount += 1 }
                                                        return true
                                                    }
                                                    return false
                                                }

                                                // Handle intent:// links (extract browser_fallback_url if available, otherwise block native-app hijack)
                                                if (scheme == "intent") {
                                                    runCatching {
                                                        val parsed = Intent.parseUri(reqUrl, Intent.URI_INTENT_SCHEME)
                                                        val fallback = parsed.getStringExtra("browser_fallback_url")
                                                        if (!fallback.isNullOrBlank() &&
                                                            (fallback.startsWith("http://") || fallback.startsWith("https://"))
                                                        ) {
                                                            view?.loadUrl(fallback)
                                                        }
                                                    }
                                                    return true
                                                }

                                                // Allow mailto: and tel: to open external dialer/email app cleanly
                                                if (scheme == "mailto" || scheme == "tel") {
                                                    runCatching {
                                                        context.startActivity(
                                                            Intent(Intent.ACTION_VIEW, uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                                        )
                                                    }
                                                    return true
                                                }

                                                // Silently block unknown custom schemes (vnd.youtube://, fb://, snssdk://, market://)
                                                // so WebView never crashes into ERR_UNKNOWN_URL_SCHEME.
                                                return true
                                            }

                                            override fun onReceivedError(
                                                view: WebView?,
                                                request: WebResourceRequest?,
                                                error: WebResourceError?
                                            ) {
                                                super.onReceivedError(view, request, error)
                                                if (request?.isForMainFrame == true) {
                                                    val desc = error?.description?.toString()?.takeIf { it.isNotBlank() }
                                                        ?: "Could not load this page"
                                                    view?.post {
                                                        tab.loadError = desc
                                                        tab.hasFirstPaint = true
                                                        tab.progress = 0
                                                    }
                                                }
                                            }

                                            override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                                                tab.loadError = null
                                                if (!url.isNullOrBlank() && url != tab.currentUrl) {
                                                    tab.currentUrl = url
                                                    tab.detected.clear()
                                                    tab.playingDurationSec = 0L
                                                    tab.blockedAdsCount = 0
                                                    if (tab.id == activeTabId && !isAddressFocused) addressInput = url
                                                }
                                                tab.canGoBack = view?.canGoBack() == true
                                                tab.canGoForward = view?.canGoForward() == true
                                                if (AdBlocker.enabled.value) {
                                                    view?.evaluateJavascript(AdBlocker.COSMETIC_JS, null)
                                                }
                                            }

                                            override fun doUpdateVisitedHistory(
                                                view: WebView?,
                                                url: String?,
                                                isReload: Boolean
                                            ) {
                                                super.doUpdateVisitedHistory(view, url, isReload)
                                                if (!url.isNullOrBlank() && url != tab.currentUrl) {
                                                    tab.currentUrl = url
                                                    if (!isReload) {
                                                        tab.detected.clear()
                                                        tab.blockedAdsCount = 0
                                                    }
                                                    if (tab.id == activeTabId && !isAddressFocused) addressInput = url
                                                }
                                                tab.canGoBack = view?.canGoBack() == true
                                                tab.canGoForward = view?.canGoForward() == true
                                                if (AdBlocker.enabled.value) {
                                                    view?.evaluateJavascript(AdBlocker.COSMETIC_JS, null)
                                                }
                                            }

                                            override fun onPageCommitVisible(view: WebView?, url: String?) {
                                                super.onPageCommitVisible(view, url)
                                                tab.hasFirstPaint = true
                                                if (AdBlocker.enabled.value) {
                                                    view?.evaluateJavascript(AdBlocker.COSMETIC_JS, null)
                                                }
                                                view?.evaluateJavascript(VIDEO_DETECT_JS, null)
                                            }

                                            override fun onPageFinished(view: WebView?, url: String?) {
                                                tab.hasFirstPaint = true
                                                if (!url.isNullOrBlank()) {
                                                    tab.currentUrl = url
                                                    if (tab.id == activeTabId && !isAddressFocused) addressInput = url
                                                }
                                                tab.canGoBack = view?.canGoBack() == true
                                                tab.canGoForward = view?.canGoForward() == true
                                                if (AdBlocker.enabled.value) {
                                                    view?.evaluateJavascript(AdBlocker.COSMETIC_JS, null)
                                                }
                                                view?.postDelayed({ captureTabPreview(tab) }, 250L)
                                                view?.evaluateJavascript(VIDEO_DETECT_JS, null)
                                            }

                                            override fun shouldInterceptRequest(
                                                view: WebView?,
                                                request: WebResourceRequest?
                                            ): WebResourceResponse? {
                                                val reqUrl = request?.url?.toString()
                                                if (!reqUrl.isNullOrBlank()) {
                                                    if (AdBlocker.shouldBlock(
                                                            url = reqUrl,
                                                            pageUrl = tab.currentUrl,
                                                            isMainFrame = request.isForMainFrame
                                                        )
                                                    ) {
                                                        AdBlocker.recordBlocked()
                                                        view?.post { tab.blockedAdsCount += 1 }
                                                        return AdBlocker.blockedResponseFor(reqUrl)
                                                    }
                                                    recordIfMedia(tab, reqUrl, request.requestHeaders)
                                                }
                                                return super.shouldInterceptRequest(view, request)
                                            }
                                        }
                                        loadUrl(tab.currentUrl)
                                    }
                                    PullToRefreshWebContainer(
                                        context = ctx,
                                        webView = wv,
                                        onRefresh = {
                                            tab.loadError = null
                                            tab.progress = 15
                                            wv.reload()
                                        }
                                    )
                                },
                                update = { container ->
                                    val wv = container.webView
                                    val isShown = visible && tab.id == activeTab.id && tab.hasFirstPaint &&
                                        tab.loadError == null && fullscreenView == null
                                    container.visibility = if (isShown) View.VISIBLE else View.GONE
                                    container.setAccentColor(if (tab.isIncognito) 0xFFC084FC.toInt() else 0xFF3584E4.toInt())
                                    container.setRefreshing(tab.progress in 1..99 && tab.loadError == null)
                                    if (visible && tab.id == activeTab.id) {
                                        wv.onResume()
                                    } else if (fullscreenView == null) {
                                        wv.onPause()
                                    }
                                }
                            )
                        }
                    }
                }

                // Clean SDM Error Page when a site fails to load (never stuck on infinite spinner)
                val errMsg = activeTab.loadError
                if (visible && activeTab.hasPage && errMsg != null) {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(SdmWindow)
                            .padding(horizontal = 28.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center
                    ) {
                        Box(
                            modifier = Modifier
                                .size(60.dp)
                                .clip(CircleShape)
                                .background(SdmError.copy(alpha = 0.15f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Public,
                                contentDescription = null,
                                tint = SdmError,
                                modifier = Modifier.size(30.dp)
                            )
                        }
                        Spacer(Modifier.height(14.dp))
                        Text(
                            text = "This page couldn't be loaded",
                            color = SdmText,
                            fontSize = 17.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = errMsg,
                            color = SdmDim,
                            fontSize = 12.sp,
                            textAlign = TextAlign.Center
                        )
                        Spacer(Modifier.height(18.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Button(
                                onClick = {
                                    activeTab.loadError = null
                                    activeTab.hasFirstPaint = false
                                    activeTab.progress = 15
                                    activeTab.webView?.reload()
                                },
                                colors = ButtonDefaults.buttonColors(containerColor = activeAccent),
                                shape = RoundedCornerShape(10.dp)
                            ) {
                                Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Try Again", fontWeight = FontWeight.SemiBold)
                            }
                            OutlinedButton(
                                onClick = { resetTabToHome(activeTab) },
                                border = BorderStroke(1.dp, SdmBorder),
                                shape = RoundedCornerShape(10.dp)
                            ) {
                                Text("Home", color = SdmText)
                            }
                        }
                    }
                }

                // Smooth themed loading screen on first page load so no black WebView flash ever appears
                if (visible && activeTab.hasPage && !activeTab.hasFirstPaint) {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(SdmWindow),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center
                    ) {
                        CircularProgressIndicator(
                            color = activeAccent,
                            strokeWidth = 2.5.dp,
                            modifier = Modifier.size(30.dp)
                        )
                        Spacer(Modifier.height(12.dp))
                        val hostLabel = runCatching { Uri.parse(activeTab.currentUrl).host?.removePrefix("www.") }
                            .getOrNull()
                            .orEmpty()
                        Text(
                            text = if (hostLabel.isNotBlank()) "Loading $hostLabel…" else "Loading…",
                            color = SdmDim,
                            fontSize = 13.sp
                        )
                    }
                }

                // Clean Chrome-style New Tab start screen (nothing auto-loaded)
                if (visible && !activeTab.hasPage) {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(SdmWindow)
                            .padding(horizontal = 24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center
                    ) {
                        Box(
                            modifier = Modifier
                                .size(64.dp)
                                .clip(CircleShape)
                                .background(activeAccent.copy(alpha = 0.16f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = if (isIncog) Icons.Rounded.VisibilityOff else Icons.Rounded.Public,
                                contentDescription = null,
                                tint = activeAccent,
                                modifier = Modifier.size(32.dp)
                            )
                        }
                        Spacer(Modifier.height(14.dp))
                        Text(
                            text = if (isIncog) "You've gone Incognito" else "SDM Browser",
                            color = SdmText,
                            fontSize = 20.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = if (isIncog) {
                                "Signed out by default. Browsing history, cache, and cookies are not saved."
                            } else {
                                "Search or enter any web address to browse and download videos."
                            },
                            color = SdmDim,
                            fontSize = 12.sp,
                            textAlign = TextAlign.Center
                        )

                        Spacer(Modifier.height(24.dp))

                        // Optional quick-access speed dials (nothing loads until tapped)
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceEvenly
                        ) {
                            SpeedDialTile("YouTube", Color(0xFFFF4E45), Icons.Rounded.PlayCircle) {
                                navigateTab(activeTab, "https://m.youtube.com")
                            }
                            SpeedDialTile("TikTok", Color(0xFF25F4EE), Icons.Rounded.Movie) {
                                navigateTab(activeTab, "https://www.tiktok.com")
                            }
                            SpeedDialTile("Instagram", Color(0xFFE1306C), Icons.Rounded.Public) {
                                navigateTab(activeTab, "https://www.instagram.com")
                            }
                            SpeedDialTile("Incognito", BrowserIncognitoAccent, Icons.Rounded.VisibilityOff) {
                                openNewTab(isIncog = true)
                            }
                        }
                    }
                }

                // Bottom Download Trigger (high-contrast against both dark & light/busy pages, dismissible)
                if (visible && activeTab.hasPage && activeTab.loadError == null && fullscreenView == null) {
                    val downloadAccent = if (isIncog) Color(0xFF7C3AED) else Color(0xFF2563EB)
                    val highContrastBg = Color(0xFFF8FAFC)
                    val highContrastText = Color(0xFF0F172A)
                    val highContrastRim = Color(0xFF0B0F19)
                    val hasDownloadable = isVideoPage || activeTab.detected.isNotEmpty()
                    val isDismissed = activeTab.downloadBarDismissedForUrl == activeTab.currentUrl

                    if (hasDownloadable && isDismissed) {
                        FloatingActionButton(
                            onClick = { activeTab.downloadBarDismissedForUrl = "" },
                            containerColor = highContrastBg,
                            contentColor = downloadAccent,
                            shape = CircleShape,
                            modifier = Modifier
                                .align(Alignment.BottomEnd)
                                .padding(16.dp)
                                .size(52.dp)
                                .border(2.dp, highContrastRim, CircleShape)
                        ) {
                            Icon(Icons.Rounded.Download, contentDescription = "Show download bar")
                        }
                    } else if (hasDownloadable) {
                        val onTriggerDownload = {
                            if (isVideoPage) {
                                openPageInspector(activeTab, activeTab.currentUrl)
                            } else {
                                detectedDurationSec = activeTab.playingDurationSec
                                activeTab.webView?.evaluateJavascript(
                                    "(function(){var d=0;document.querySelectorAll('video').forEach(function(v){if(!v.paused&&isFinite(v.duration)&&v.duration>d)d=Math.floor(v.duration);});return d;})();"
                                ) { raw ->
                                    val parsed = raw?.trim()?.toLongOrNull() ?: 0L
                                    if (parsed > 0L) detectedDurationSec = parsed
                                }
                                showDetectedSheet = true
                            }
                        }
                        val barLabel = when {
                            isVideoPage -> "Download Video (Quality & Trim)"
                            activeTab.detected.size == 1 -> "1 Video Detected — Download"
                            else -> "${activeTab.detected.size} Videos Detected — Download"
                        }
                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = highContrastBg,
                            border = BorderStroke(2.dp, highContrastRim),
                            shadowElevation = 14.dp,
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .padding(horizontal = 14.dp, vertical = 12.dp)
                                .fillMaxWidth()
                                .height(52.dp)
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .clickable(onClick = onTriggerDownload)
                                    .padding(start = 10.dp, end = 6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(34.dp)
                                        .clip(CircleShape)
                                        .background(downloadAccent),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        Icons.Rounded.Download,
                                        contentDescription = null,
                                        tint = Color.White,
                                        modifier = Modifier.size(19.dp)
                                    )
                                }
                                Spacer(Modifier.width(10.dp))
                                Text(
                                    text = barLabel,
                                    color = highContrastText,
                                    fontSize = 13.5.sp,
                                    fontWeight = FontWeight.ExtraBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f)
                                )
                                IconButton(
                                    onClick = { activeTab.downloadBarDismissedForUrl = activeTab.currentUrl },
                                    modifier = Modifier.size(34.dp)
                                ) {
                                    Icon(
                                        Icons.Rounded.Close,
                                        contentDescription = "Minimize",
                                        tint = highContrastText.copy(alpha = 0.65f),
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        // Fullscreen video overlay (YouTube / HTML5 players)
        val fsView = fullscreenView
        if (visible && fsView != null) {
            key(fsView) {
                AndroidView(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Color.Black),
                    factory = { ctx ->
                        FrameLayout(ctx).apply {
                            (fsView.parent as? ViewGroup)?.removeView(fsView)
                            addView(
                                fsView,
                                FrameLayout.LayoutParams(
                                    FrameLayout.LayoutParams.MATCH_PARENT,
                                    FrameLayout.LayoutParams.MATCH_PARENT
                                )
                            )
                        }
                    }
                )
            }
        }
    }

    // Chrome-style Tab Switcher Sheet
    if (visible && showTabSwitcher) {
        ModalBottomSheet(
            onDismissRequest = { showTabSwitcher = false },
            containerColor = SdmSurface
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 18.dp, vertical = 8.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Open Tabs (${tabs.size})",
                        color = SdmText,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.weight(1f)
                    )
                    TextButton(onClick = {
                        tabs.toList().forEach { t ->
                            if (t.isIncognito) wipeTabIncognitoData(t)
                            destroyTabWebView(t)
                        }
                        tabs.clear()
                        val fresh = BrowserTabState(isIncognito = false)
                        tabs.add(fresh)
                        activeTabId = fresh.id
                        onIncognitoChange(false)
                        showTabSwitcher = false
                    }) {
                        Text("Close all", color = SdmDim, fontSize = 12.sp)
                    }
                }

                Spacer(Modifier.height(8.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Button(
                        onClick = {
                            openNewTab(isIncog = false)
                            showTabSwitcher = false
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = SdmAccent),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Rounded.Add, null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("New Tab", fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                    }
                    OutlinedButton(
                        onClick = {
                            openNewTab(isIncog = true)
                            showTabSwitcher = false
                        },
                        border = BorderStroke(1.dp, BrowserIncognitoAccent),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Rounded.VisibilityOff, null, tint = BrowserIncognitoAccent, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Incognito", color = BrowserIncognitoAccent, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                    }
                }

                Spacer(Modifier.height(12.dp))

                LazyVerticalGrid(
                    columns = GridCells.Fixed(2),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 420.dp)
                ) {
                    gridItems(tabs, key = { it.id }) { tab ->
                        val isSelected = tab.id == activeTab.id
                        val accent = if (tab.isIncognito) BrowserIncognitoAccent else SdmAccent
                        val cardBg = if (tab.isIncognito) Color(0xFF211831) else SdmSurfaceAlt
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = cardBg,
                            border = BorderStroke(
                                width = if (isSelected) 2.dp else 1.dp,
                                color = if (isSelected) accent else SdmBorder
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    activeTabId = tab.id
                                    showTabSwitcher = false
                                }
                        ) {
                            Column(modifier = Modifier.fillMaxWidth()) {
                                // Chrome-style tab card header
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .background(if (tab.isIncognito) Color(0xFF2C2042) else SdmSurface)
                                        .padding(start = 10.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(
                                        imageVector = if (tab.isIncognito) Icons.Rounded.VisibilityOff else Icons.Rounded.Public,
                                        contentDescription = null,
                                        tint = accent,
                                        modifier = Modifier.size(14.dp)
                                    )
                                    Spacer(Modifier.width(6.dp))
                                    Text(
                                        text = tab.title,
                                        color = SdmText,
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f)
                                    )
                                    IconButton(
                                        onClick = { closeTab(tab) },
                                        modifier = Modifier.size(26.dp)
                                    ) {
                                        Icon(
                                            Icons.Rounded.Close,
                                            contentDescription = "Close tab",
                                            tint = SdmDim,
                                            modifier = Modifier.size(15.dp)
                                        )
                                    }
                                }

                                // Visual page thumbnail preview
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(155.dp)
                                        .background(if (tab.isIncognito) Color(0xFF181225) else SdmWindow),
                                    contentAlignment = Alignment.Center
                                ) {
                                    val bmp = tab.previewBitmap
                                    if (tab.hasPage && bmp != null) {
                                        Image(
                                            bitmap = bmp,
                                            contentDescription = tab.title,
                                            contentScale = ContentScale.Crop,
                                            alignment = Alignment.TopCenter,
                                            modifier = Modifier.fillMaxSize()
                                        )
                                    } else {
                                        Column(
                                            horizontalAlignment = Alignment.CenterHorizontally,
                                            modifier = Modifier.padding(12.dp)
                                        ) {
                                            Box(
                                                modifier = Modifier
                                                    .size(40.dp)
                                                    .clip(CircleShape)
                                                    .background(accent.copy(alpha = 0.16f)),
                                                contentAlignment = Alignment.Center
                                            ) {
                                                Icon(
                                                    imageVector = if (tab.isIncognito) Icons.Rounded.VisibilityOff else Icons.Rounded.Public,
                                                    contentDescription = null,
                                                    tint = accent,
                                                    modifier = Modifier.size(20.dp)
                                                )
                                            }
                                            Spacer(Modifier.height(8.dp))
                                            val hostText = if (tab.hasPage) {
                                                runCatching { Uri.parse(tab.currentUrl).host?.removePrefix("www.") }.getOrNull().orEmpty()
                                            } else {
                                                if (tab.isIncognito) "Incognito tab" else "New tab"
                                            }
                                            Text(
                                                text = hostText,
                                                color = SdmDim,
                                                fontSize = 11.sp,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
                Spacer(Modifier.height(16.dp))
            }
        }
    }

    // Sniffed raw streams sheet (with built-in Trim / Download Portion support)
    if (visible && showDetectedSheet) {
        val firstDetected = activeTab.detected.firstOrNull()
        LaunchedEffect(showDetectedSheet, firstDetected?.url) {
            if (detectedDurationSec <= 0L && firstDetected != null) {
                val probed = withContext(Dispatchers.IO) {
                    VideoExtractor.probeStreamDurationSec(firstDetected.url, firstDetected.pageUrl)
                }
                if (probed > 0L) {
                    detectedDurationSec = probed
                }
            }
        }

        var trimEnabled by remember(activeTab.currentUrl) { mutableStateOf(false) }
        var startText by remember(activeTab.currentUrl) { mutableStateOf("0:00") }
        var endText by remember(activeTab.currentUrl, detectedDurationSec) {
            mutableStateOf(if (detectedDurationSec > 0L) formatTimestamp(detectedDurationSec) else "")
        }
        var sliderRange by remember(activeTab.currentUrl, detectedDurationSec) {
            val maxF = detectedDurationSec.coerceAtLeast(1L).toFloat()
            mutableStateOf(0f..maxF)
        }
        val parsedStart = parseTimestamp(startText)
        val parsedEnd = parseTimestamp(endText)
        val clipError: String? = if (!trimEnabled) {
            null
        } else when {
            parsedStart == null -> "Invalid start time (use MM:SS or HH:MM:SS)"
            parsedEnd == null -> "Invalid end time (use MM:SS or HH:MM:SS)"
            parsedStart < 0L -> "Start time cannot be negative"
            detectedDurationSec > 0L && parsedStart >= detectedDurationSec ->
                "Start time must be less than ${formatTimestamp(detectedDurationSec)}"
            detectedDurationSec > 0L && parsedEnd > detectedDurationSec ->
                "End time cannot exceed video length (${formatTimestamp(detectedDurationSec)})"
            parsedEnd <= parsedStart -> "End time must be after start time"
            else -> null
        }
        val validClipRange: ClipRange? =
            if (trimEnabled && clipError == null && parsedStart != null && parsedEnd != null) {
                if (detectedDurationSec > 0L && parsedStart == 0L && parsedEnd == detectedDurationSec) null
                else ClipRange(parsedStart, parsedEnd)
            } else null

        ModalBottomSheet(
            onDismissRequest = { showDetectedSheet = false },
            containerColor = SdmSurface
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 20.dp, vertical = 8.dp)
            ) {
                Text(
                    text = "Detected Videos on Page",
                    color = SdmText,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Bold
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = "Pick a detected stream below, or enable Trim to download only a portion.",
                    color = SdmDim,
                    fontSize = 12.sp
                )
                Spacer(Modifier.height(10.dp))

                // Trim / Download Portion controls for sniffed streams
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(SdmSurfaceAlt)
                        .border(
                            width = 1.dp,
                            color = when {
                                clipError != null -> SdmError.copy(alpha = 0.7f)
                                trimEnabled -> activeAccent.copy(alpha = 0.5f)
                                else -> SdmBorder
                            },
                            shape = RoundedCornerShape(12.dp)
                        )
                        .padding(horizontal = 12.dp, vertical = 8.dp)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { trimEnabled = !trimEnabled },
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.ContentCut,
                            contentDescription = null,
                            tint = if (trimEnabled) activeAccent else SdmDim,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(8.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Download Portion (Trim)",
                                color = SdmText,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                            val sub = when {
                                trimEnabled && clipError == null && parsedStart != null && parsedEnd != null ->
                                    if (detectedDurationSec > 0L)
                                        "Clip: ${formatTimestamp(parsedEnd - parsedStart)} · Max: ${formatTimestamp(detectedDurationSec)}"
                                    else "Clip: ${formatTimestamp(parsedEnd - parsedStart)}"
                                detectedDurationSec > 0L ->
                                    "Select start & end time · Max: ${formatTimestamp(detectedDurationSec)}"
                                else -> "Enter start & end time (e.g. 0:15 to 1:30)"
                            }
                            Text(text = sub, color = SdmDim, fontSize = 11.sp)
                        }
                        Switch(
                            checked = trimEnabled,
                            onCheckedChange = { trimEnabled = it },
                            colors = SwitchDefaults.colors(
                                checkedThumbColor = Color.White,
                                checkedTrackColor = activeAccent,
                                uncheckedThumbColor = SdmDim,
                                uncheckedTrackColor = SdmSurface
                            )
                        )
                    }

                    if (trimEnabled) {
                        if (detectedDurationSec > 0L) {
                            Spacer(Modifier.height(4.dp))
                            RangeSlider(
                                value = sliderRange,
                                onValueChange = { range ->
                                    val s = range.start.roundToLong()
                                        .coerceIn(0L, (detectedDurationSec - 1L).coerceAtLeast(0L))
                                    val e = range.endInclusive.roundToLong()
                                        .coerceIn((s + 1L).coerceAtMost(detectedDurationSec), detectedDurationSec)
                                    sliderRange = s.toFloat()..e.toFloat()
                                    startText = formatTimestamp(s)
                                    endText = formatTimestamp(e)
                                },
                                valueRange = 0f..detectedDurationSec.toFloat(),
                                colors = SliderDefaults.colors(
                                    thumbColor = activeAccent,
                                    activeTrackColor = activeAccent,
                                    inactiveTrackColor = SdmBorder
                                ),
                                modifier = Modifier.fillMaxWidth()
                            )
                        } else {
                            Spacer(Modifier.height(8.dp))
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            OutlinedTextField(
                                value = startText,
                                onValueChange = { input ->
                                    val filtered = input.filter { it.isDigit() || it == ':' }.take(8)
                                    startText = filtered
                                    if (detectedDurationSec > 0L) {
                                        val s = parseTimestamp(filtered)
                                        val e = parseTimestamp(endText)
                                        if (s != null && s in 0L until detectedDurationSec) {
                                            val clampedEnd = (e ?: detectedDurationSec)
                                                .coerceIn((s + 1L).coerceAtMost(detectedDurationSec), detectedDurationSec)
                                            sliderRange = s.toFloat()..clampedEnd.toFloat()
                                        }
                                    }
                                },
                                label = { Text("From", fontSize = 11.sp) },
                                placeholder = { Text("0:00", fontSize = 12.sp) },
                                isError = parsedStart == null || parsedStart < 0L ||
                                    (detectedDurationSec > 0L && parsedStart >= detectedDurationSec),
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Ascii),
                                shape = RoundedCornerShape(10.dp),
                                colors = OutlinedTextFieldDefaults.colors(
                                    focusedBorderColor = activeAccent,
                                    unfocusedBorderColor = SdmBorder,
                                    errorBorderColor = SdmError,
                                    focusedContainerColor = SdmSurface,
                                    unfocusedContainerColor = SdmSurface
                                ),
                                modifier = Modifier.weight(1f)
                            )
                            OutlinedTextField(
                                value = endText,
                                onValueChange = { input ->
                                    val filtered = input.filter { it.isDigit() || it == ':' }.take(8)
                                    endText = filtered
                                    if (detectedDurationSec > 0L) {
                                        val e = parseTimestamp(filtered)
                                        val s = parseTimestamp(startText)
                                        if (e != null && e in 1L..detectedDurationSec) {
                                            val clampedStart = (s ?: 0L)
                                                .coerceIn(0L, (e - 1L).coerceAtLeast(0L))
                                            sliderRange = clampedStart.toFloat()..e.toFloat()
                                        }
                                    }
                                },
                                label = {
                                    Text(
                                        text = if (detectedDurationSec > 0L) "To (max ${formatTimestamp(detectedDurationSec)})" else "To",
                                        fontSize = 11.sp
                                    )
                                },
                                placeholder = {
                                    Text(
                                        text = if (detectedDurationSec > 0L) formatTimestamp(detectedDurationSec) else "1:30",
                                        fontSize = 12.sp
                                    )
                                },
                                isError = parsedEnd == null ||
                                    (detectedDurationSec > 0L && parsedEnd > detectedDurationSec) ||
                                    (parsedStart != null && parsedEnd <= parsedStart),
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Ascii),
                                shape = RoundedCornerShape(10.dp),
                                colors = OutlinedTextFieldDefaults.colors(
                                    focusedBorderColor = activeAccent,
                                    unfocusedBorderColor = SdmBorder,
                                    errorBorderColor = SdmError,
                                    focusedContainerColor = SdmSurface,
                                    unfocusedContainerColor = SdmSurface
                                ),
                                modifier = Modifier.weight(1f)
                            )
                        }

                        if (clipError != null) {
                            Spacer(Modifier.height(6.dp))
                            Text(
                                text = clipError,
                                color = SdmError,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Medium
                            )
                        }
                    }
                }

                Spacer(Modifier.height(10.dp))

                OutlinedButton(
                    onClick = {
                        showDetectedSheet = false
                        openPageInspector(activeTab, activeTab.currentUrl)
                    },
                    border = BorderStroke(1.dp, activeAccent),
                    shape = RoundedCornerShape(10.dp),
                    contentPadding = PaddingValues(vertical = 10.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.Rounded.Download, contentDescription = null, tint = activeAccent, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Inspect Page (Qualities & Trim)", color = activeAccent, fontWeight = FontWeight.SemiBold)
                }

                Spacer(Modifier.height(12.dp))

                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 260.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(activeTab.detected) { media ->
                        val resolvedTitle = VideoExtractor.resolveCleanTitle(activeTab.title, media.pageTitle)
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = SdmSurfaceAlt,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable(enabled = clipError == null) {
                                    if (!activeTab.isIncognito) {
                                        CookieStore.saveFromWebView(context, media.pageUrl)
                                    }
                                    val safeTitle = sanitizeFileName(resolvedTitle).ifBlank { "Untitled" }
                                    val label = if (validClipRange != null) {
                                        "${media.label} · ${validClipRange.formatLabel()}"
                                    } else {
                                        media.label
                                    }
                                    val task = DownloadTask(
                                        url = media.url,
                                        title = safeTitle,
                                        extractor = Uri.parse(media.pageUrl).host?.removePrefix("www.") ?: "Web",
                                        thumbnailUrl = null,
                                        qualityLabel = label,
                                        formatSelector = if (media.isStream) "bestvideo+bestaudio/best" else "direct",
                                        isAudioOnly = media.isAudio,
                                        isDirectFile = !media.isStream,
                                        directFileName = "$safeTitle.${if (media.isStream) "mp4" else media.ext}",
                                        customFileName = safeTitle,
                                        mimeType = if (media.isAudio) "audio/mp4" else "video/mp4",
                                        refererUrl = media.pageUrl,
                                        mediaKind = if (media.isAudio) MediaKind.AUDIO else MediaKind.VIDEO,
                                        clipStartSec = validClipRange?.startSec,
                                        clipEndSec = validClipRange?.endSec
                                    )
                                    DownloadService.enqueue(context, task)
                                    val toastMsg = if (validClipRange != null) {
                                        "Downloading clip (${validClipRange.formatLabel()})…"
                                    } else {
                                        "Downloading $safeTitle…"
                                    }
                                    Toast.makeText(context, toastMsg, Toast.LENGTH_SHORT).show()
                                    showDetectedSheet = false
                                }
                        ) {
                            Row(
                                modifier = Modifier.padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(40.dp)
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(activeAccent.copy(alpha = 0.18f)),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(Icons.Rounded.Movie, contentDescription = null, tint = activeAccent)
                                }
                                Spacer(Modifier.width(12.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = resolvedTitle,
                                        color = SdmText,
                                        fontSize = 14.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = "${media.label} · ${Uri.parse(media.pageUrl).host?.removePrefix("www.") ?: "Web"}",
                                        color = SdmDim,
                                        fontSize = 11.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                Icon(Icons.Rounded.Download, contentDescription = "Download", tint = activeAccent)
                            }
                        }
                    }
                }
                Spacer(Modifier.height(16.dp))
            }
        }
    }
}

@Composable
private fun SpeedDialTile(
    label: String,
    tint: Color,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    onClick: () -> Unit
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 6.dp)
    ) {
        Box(
            modifier = Modifier
                .size(46.dp)
                .clip(CircleShape)
                .background(tint.copy(alpha = 0.16f)),
            contentAlignment = Alignment.Center
        ) {
            Icon(icon, contentDescription = label, tint = tint, modifier = Modifier.size(22.dp))
        }
        Spacer(Modifier.height(6.dp))
        Text(label, color = SdmDim, fontSize = 11.sp, fontWeight = FontWeight.Medium)
    }
}

private val VIDEO_DETECT_JS = """
(function(){
    if (window.__sdmPlayHooked) return;
    window.__sdmPlayHooked = true;
    var report = function(v) {
        try {
            if (!v || v.tagName !== 'VIDEO') return;
            var src = v.currentSrc || v.src || '';
            var dur = isFinite(v.duration) ? v.duration : 0;
            if (window.SdmMediaBridge) window.SdmMediaBridge.onVideoPlaying(src, dur);
        } catch (e) {}
    };
    document.addEventListener('play', function(e) { report(e.target); }, true);
    document.addEventListener('playing', function(e) { report(e.target); }, true);
    document.addEventListener('loadedmetadata', function(e) {
        if (e.target && e.target.tagName === 'VIDEO' && (e.target.currentSrc || e.target.src)) {
            report(e.target);
        }
    }, true);
    document.querySelectorAll('video').forEach(function(v) {
        if (!v.paused || v.currentSrc || v.src) report(v);
    });
})();
""".trimIndent()

private fun normalizeBrowserInput(raw: String): String {
    val trimmed = raw.trim()
    if (trimmed.isEmpty()) return ""
    if (trimmed.startsWith("http://", ignoreCase = true) ||
        trimmed.startsWith("https://", ignoreCase = true)
    ) {
        return trimmed
    }
    val looksLikeDomain = !trimmed.contains(' ') && trimmed.contains('.')
    return if (looksLikeDomain) {
        "https://$trimmed"
    } else {
        "https://www.google.com/search?q=${Uri.encode(trimmed)}"
    }
}

private fun isKnownVideoPage(url: String): Boolean {
    val uri = runCatching { Uri.parse(url) }.getOrNull() ?: return false
    val host = uri.host?.lowercase().orEmpty()
    val path = uri.path?.lowercase().orEmpty()
    return when {
        host == "youtu.be" && path.length > 1 -> true
        (host.endsWith("youtube.com") || host.endsWith("youtube-nocookie.com")) &&
            (path.startsWith("/watch") || path.startsWith("/shorts/") || path.startsWith("/live/") || path.startsWith("/playlist")) -> true
        host.endsWith("instagram.com") &&
            (path.startsWith("/reel/") || path.startsWith("/p/") || path.startsWith("/tv/")) -> true
        host == "fb.watch" -> true
        (host.endsWith("facebook.com") || host.endsWith("fb.com")) &&
            (path.contains("/watch") || path.contains("/reel") || path.contains("/videos/") || path.contains("/share/v")) -> true
        host == "vt.tiktok.com" || host == "vm.tiktok.com" -> true
        host.endsWith("tiktok.com") &&
            (path.contains("/video/") || path.contains("/photo/") || path.startsWith("/t/") || path.startsWith("/v/")) -> true
        (host.endsWith("x.com") || host.endsWith("twitter.com")) && path.contains("/status/") -> true
        host.endsWith("vimeo.com") && Regex("^/\\d+").containsMatchIn(path) -> true
        host.endsWith("dailymotion.com") && path.startsWith("/video/") -> true
        host.endsWith("twitch.tv") && (path.contains("/videos/") || path.contains("/clip/")) -> true
        host.endsWith("soundcloud.com") && path.count { it == '/' } >= 2 -> true
        host.endsWith("reddit.com") && path.contains("/comments/") -> true
        else -> false
    }
}

/**
 * Lightweight, zero-dependency Chrome-style pull-to-refresh container wrapping a WebView.
 * Activates only when the page is scrolled to the very top and the user drags downward
 * with a single finger, keeping all normal scrolling, zooming, and video gestures untouched.
 */
private class PullToRefreshWebContainer(
    context: Context,
    val webView: WebView,
    private val onRefresh: () -> Unit
) : FrameLayout(context) {

    private val density = context.resources.displayMetrics.density
    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop.toFloat()
    private val triggerDistancePx = 56f * density
    private val maxPullPx = 92f * density
    private val badgeSizePx = (40f * density).toInt()
    private val restingTopPx = -badgeSizePx - (12f * density)

    private var accentColor = 0xFF3584E4.toInt()
    private var startX = 0f
    private var startY = 0f
    private var isDragging = false
    private var currentPullPx = 0f
    private var isRefreshing = false

    private val arrowIcon = ImageView(context).apply {
        setImageResource(android.R.drawable.ic_popup_sync)
        setColorFilter(accentColor)
        val pad = (9f * density).toInt()
        setPadding(pad, pad, pad, pad)
    }

    private val spinner = ProgressBar(context).apply {
        isIndeterminate = true
        visibility = View.GONE
        val pad = (9f * density).toInt()
        setPadding(pad, pad, pad, pad)
    }

    private val badge = FrameLayout(context).apply {
        background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(0xFF24262B.toInt())
            setStroke((1f * density).toInt(), 0xFF363A43.toInt())
        }
        elevation = 8f * density
        addView(arrowIcon, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        addView(spinner, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        translationY = restingTopPx
        visibility = View.INVISIBLE
    }

    init {
        addView(webView, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        val badgeLp = LayoutParams(badgeSizePx, badgeSizePx).apply {
            gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
            topMargin = (8f * density).toInt()
        }
        addView(badge, badgeLp)
    }

    fun setAccentColor(color: Int) {
        accentColor = color
        arrowIcon.setColorFilter(color)
        spinner.indeterminateTintList = android.content.res.ColorStateList.valueOf(color)
    }

    fun setRefreshing(refreshing: Boolean) {
        if (!refreshing && isRefreshing) {
            isRefreshing = false
            hideBadge()
        }
    }

    private fun canPullDown(): Boolean =
        !isRefreshing && webView.scrollY == 0 && !webView.canScrollVertically(-1)

    override fun onInterceptTouchEvent(ev: MotionEvent): Boolean {
        if (ev.pointerCount > 1) {
            isDragging = false
            if (currentPullPx > 0f) hideBadge()
            return false
        }
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                startX = ev.x
                startY = ev.y
                isDragging = false
            }
            MotionEvent.ACTION_MOVE -> {
                if (!canPullDown()) {
                    isDragging = false
                    return false
                }
                val dx = ev.x - startX
                val dy = ev.y - startY
                if (dy > touchSlop && dy > kotlin.math.abs(dx) * 1.3f) {
                    isDragging = true
                    return true
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                isDragging = false
            }
        }
        return false
    }

    override fun onTouchEvent(ev: MotionEvent): Boolean {
        if (!isDragging) return super.onTouchEvent(ev)
        when (ev.actionMasked) {
            MotionEvent.ACTION_MOVE -> {
                val dy = (ev.y - startY).coerceAtLeast(0f)
                currentPullPx = (dy * 0.48f).coerceAtMost(maxPullPx)
                val progress = (currentPullPx / triggerDistancePx).coerceIn(0f, 1f)
                badge.animate().cancel()
                badge.visibility = View.VISIBLE
                badge.translationY = restingTopPx + currentPullPx
                arrowIcon.visibility = View.VISIBLE
                spinner.visibility = View.GONE
                arrowIcon.rotation = progress * 360f
                arrowIcon.alpha = 0.4f + (0.6f * progress)
                return true
            }
            MotionEvent.ACTION_UP -> {
                isDragging = false
                if (currentPullPx >= triggerDistancePx) {
                    triggerRefresh()
                } else {
                    hideBadge()
                }
                return true
            }
            MotionEvent.ACTION_CANCEL -> {
                isDragging = false
                hideBadge()
                return true
            }
        }
        return super.onTouchEvent(ev)
    }

    private fun triggerRefresh() {
        isRefreshing = true
        currentPullPx = 0f
        arrowIcon.visibility = View.GONE
        spinner.visibility = View.VISIBLE
        badge.visibility = View.VISIBLE
        badge.animate()
            .translationY(16f * density)
            .setDuration(180L)
            .setInterpolator(DecelerateInterpolator())
            .start()
        onRefresh()
        // Safety fallback so indicator never gets stuck on slow or interrupted requests
        postDelayed({
            if (isRefreshing) {
                isRefreshing = false
                hideBadge()
            }
        }, 5000L)
    }

    private fun hideBadge() {
        currentPullPx = 0f
        badge.animate()
            .translationY(restingTopPx)
            .setDuration(200L)
            .setInterpolator(DecelerateInterpolator())
            .withEndAction {
                if (!isRefreshing) {
                    badge.visibility = View.INVISIBLE
                    arrowIcon.visibility = View.VISIBLE
                    spinner.visibility = View.GONE
                }
            }
            .start()
    }
}
