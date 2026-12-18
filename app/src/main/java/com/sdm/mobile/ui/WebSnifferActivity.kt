package com.sdm.mobile.ui

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.view.View
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebStorage
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Computer
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.PlayCircle
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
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
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.sdm.mobile.download.DownloadService
import com.sdm.mobile.extract.VideoExtractor
import com.sdm.mobile.model.DownloadTask
import com.sdm.mobile.model.MediaKind
import com.sdm.mobile.model.VideoInfo
import com.sdm.mobile.model.sanitizeFileName
import com.sdm.mobile.storage.CookieStore
import com.sdm.mobile.ui.theme.SdmAccent
import com.sdm.mobile.ui.theme.SdmBorder
import com.sdm.mobile.ui.theme.SdmDim
import com.sdm.mobile.ui.theme.SdmSurface
import com.sdm.mobile.ui.theme.SdmSurfaceAlt
import com.sdm.mobile.ui.theme.SdmText
import com.sdm.mobile.ui.theme.SdmTheme
import com.sdm.mobile.ui.theme.SdmWindow

private data class SniffedMedia(
    val url: String,
    val label: String,
    val ext: String,
    val isStream: Boolean,
    val isAudio: Boolean,
    val pageUrl: String,
    val pageTitle: String
)

private val IncognitoBarBg = Color(0xFF211831)
private val IncognitoAccent = Color(0xFFC084FC)

/**
 * Full built-in browser inside SDM:
 * - Browse YouTube, social sites, or any website with an address/search bar, history nav,
 *   Desktop Site mode, and Incognito mode.
 * - Tracks SPA URL changes (such as YouTube video/shorts navigation) so any opened video can be
 *   inspected directly with QualityPickerCard (all qualities, MP3, playlists, and Trim/Clip range).
 * - Passively sniffs raw .m3u8/.mpd/.mp4/.webm/.mkv/.mp3/.m4a streams on generic webpages.
 */
class WebSnifferActivity : ComponentActivity() {

    private var webViewRef: WebView? = null
    private var isIncognitoActive: Boolean = false

    @OptIn(ExperimentalMaterial3Api::class)
    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val startUrl = intent.getStringExtra(EXTRA_URL)?.takeIf { it.isNotBlank() }
            ?: "https://m.youtube.com"
        val startIncognito = intent.getBooleanExtra(EXTRA_INCOGNITO, false)
        isIncognitoActive = startIncognito

        setContent {
            SdmTheme {
                val focusManager = LocalFocusManager.current
                var currentUrl by remember { mutableStateOf(startUrl) }
                var addressInput by remember { mutableStateOf(startUrl) }
                var currentTitle by remember { mutableStateOf(Uri.parse(startUrl).host ?: "Browser") }
                var pageProgress by remember { mutableIntStateOf(0) }
                var canGoBack by remember { mutableStateOf(false) }
                var canGoForward by remember { mutableStateOf(false) }
                var incognito by remember { mutableStateOf(startIncognito) }
                var desktopMode by remember { mutableStateOf(false) }
                var showBrowserMenu by remember { mutableStateOf(false) }

                val detected = remember { mutableStateListOf<SniffedMedia>() }
                var showDetectedSheet by remember { mutableStateOf(false) }

                // Quality / Trim picker modal state for inspecting any page or video URL
                var inspectUrl by remember { mutableStateOf<String?>(null) }
                var inspectLoading by remember { mutableStateOf(false) }
                var inspectError by remember { mutableStateOf<String?>(null) }
                var inspectInfo by remember { mutableStateOf<VideoInfo?>(null) }
                var retryNonce by remember { mutableIntStateOf(0) }
                var inspectForcePlaylist by remember { mutableStateOf(false) }

                val loginLauncher = rememberLauncherForActivityResult(
                    ActivityResultContracts.StartActivityForResult()
                ) {
                    if (inspectUrl != null) retryNonce++
                }

                LaunchedEffect(inspectUrl, retryNonce, inspectForcePlaylist) {
                    val target = inspectUrl ?: return@LaunchedEffect
                    inspectLoading = true
                    inspectError = null
                    inspectInfo = null
                    val cookiesPath = if (incognito) null else CookieStore.cookiesPathForUrl(target)
                    VideoExtractor.inspect(
                        url = target,
                        cookiesPath = cookiesPath,
                        forcePlaylist = inspectForcePlaylist
                    )
                        .onSuccess {
                            inspectInfo = it
                            inspectLoading = false
                        }
                        .onFailure {
                            inspectError = it.message ?: "Failed to inspect link"
                            inspectLoading = false
                        }
                }

                fun applyWebViewPrivacyAndUa(wv: WebView, incog: Boolean, desktop: Boolean) {
                    isIncognitoActive = incog
                    val cm = CookieManager.getInstance()
                    // Disable cookies in Incognito so NO existing signed-in accounts are sent or stored,
                    // while preserving normal-mode cookies once Incognito is exited.
                    cm.setAcceptCookie(!incog)
                    cm.setAcceptThirdPartyCookies(wv, !incog)
                    if (incog) {
                        wv.clearCache(true)
                        wv.clearFormData()
                    }
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                        wv.importantForAutofill = if (incog) {
                            View.IMPORTANT_FOR_AUTOFILL_NO
                        } else {
                            View.IMPORTANT_FOR_AUTOFILL_YES
                        }
                    }
                    wv.settings.apply {
                        cacheMode = if (incog) WebSettings.LOAD_NO_CACHE else WebSettings.LOAD_DEFAULT
                        @Suppress("DEPRECATION")
                        saveFormData = !incog
                        userAgentString = if (desktop) DESKTOP_UA else MOBILE_UA
                        useWideViewPort = true
                        loadWithOverviewMode = desktop
                    }
                }

                fun wipeIncognitoData(wv: WebView?) {
                    runCatching {
                        wv?.clearCache(true)
                        wv?.clearHistory()
                        wv?.clearFormData()
                        WebStorage.getInstance().deleteAllData()
                        val cm = CookieManager.getInstance()
                        cm.removeSessionCookies(null)
                        cm.flush()
                    }
                }

                fun clearAllBrowsingData(wv: WebView?) {
                    runCatching {
                        wv?.clearCache(true)
                        wv?.clearHistory()
                        wv?.clearFormData()
                        WebStorage.getInstance().deleteAllData()
                        val cm = CookieManager.getInstance()
                        cm.removeAllCookies(null)
                        cm.flush()
                    }
                    detected.clear()
                    Toast.makeText(this@WebSnifferActivity, "Browsing data cleared", Toast.LENGTH_SHORT).show()
                }

                fun navigateTo(raw: String) {
                    val url = normalizeBrowserInput(raw)
                    focusManager.clearFocus()
                    currentUrl = url
                    addressInput = url
                    detected.clear()
                    webViewRef?.loadUrl(url)
                }

                fun openPageInspector(targetUrl: String) {
                    if (!incognito) {
                        runCatching { CookieStore.saveFromWebView(this@WebSnifferActivity, targetUrl) }
                    }
                    inspectForcePlaylist = false
                    inspectUrl = targetUrl
                }

                fun recordIfMedia(reqUrl: String, acceptHeader: String?) {
                    val lower = reqUrl.lowercase()
                    if (lower.startsWith("data:") || lower.startsWith("blob:")) return
                    // Skip tiny analytics/ad segments (.ts chunks are part of .m3u8, we want the .m3u8 master)
                    if (lower.contains(".ts?") || lower.endsWith(".ts") || lower.contains(".m4s")) return

                    val pathOnly = reqUrl.substringBefore('?').lowercase()
                    val ext = when {
                        pathOnly.endsWith(".m3u8") || lower.contains(".m3u8?") -> "m3u8"
                        pathOnly.endsWith(".mpd") || lower.contains(".mpd?") -> "mpd"
                        pathOnly.endsWith(".mp4") || lower.contains(".mp4?") -> "mp4"
                        pathOnly.endsWith(".webm") || lower.contains(".webm?") -> "webm"
                        pathOnly.endsWith(".mkv") || lower.contains(".mkv?") -> "mkv"
                        pathOnly.endsWith(".mp3") || lower.contains(".mp3?") -> "mp3"
                        pathOnly.endsWith(".m4a") || lower.contains(".m4a?") -> "m4a"
                        acceptHeader?.contains("video/", ignoreCase = true) == true && lower.contains("video") -> "mp4"
                        else -> return
                    }

                    val isStream = ext == "m3u8" || ext == "mpd"
                    val isAudio = ext == "mp3" || ext == "m4a"
                    val item = SniffedMedia(
                        url = reqUrl,
                        label = when {
                            isStream -> "HLS / DASH Video Stream (${ext.uppercase()})"
                            isAudio -> "Audio (${ext.uppercase()})"
                            else -> "Video (${ext.uppercase()})"
                        },
                        ext = ext,
                        isStream = isStream,
                        isAudio = isAudio,
                        pageUrl = currentUrl,
                        pageTitle = currentTitle
                    )

                    runOnUiThread {
                        if (detected.none { it.url == reqUrl }) {
                            detected.add(0, item)
                        }
                    }
                }

                BackHandler(enabled = canGoBack) {
                    webViewRef?.goBack()
                }

                val barBg = if (incognito) IncognitoBarBg else SdmSurface
                val activeAccent = if (incognito) IncognitoAccent else SdmAccent
                val isVideoPage = remember(currentUrl) { isKnownVideoPage(currentUrl) }

                Scaffold(
                    containerColor = SdmWindow,
                    topBar = {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(barBg)
                                .statusBarsPadding()
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 6.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                IconButton(
                                    onClick = {
                                        val wv = webViewRef
                                        if (wv != null && wv.canGoBack()) wv.goBack() else finish()
                                    },
                                    modifier = Modifier.size(38.dp)
                                ) {
                                    Icon(
                                        Icons.AutoMirrored.Rounded.ArrowBack,
                                        contentDescription = "Back",
                                        tint = SdmText,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }

                                // Address / search bar
                                Row(
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(40.dp)
                                        .clip(RoundedCornerShape(20.dp))
                                        .background(if (incognito) Color(0xFF322549) else SdmSurfaceAlt)
                                        .padding(horizontal = 12.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(
                                        imageVector = if (incognito) Icons.Rounded.VisibilityOff else Icons.Rounded.Search,
                                        contentDescription = null,
                                        tint = if (incognito) IncognitoAccent else SdmDim,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Spacer(Modifier.width(8.dp))
                                    Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                                        if (addressInput.isEmpty()) {
                                            Text(
                                                text = if (incognito) "Search or enter URL (Incognito)" else "Search or enter URL…",
                                                color = SdmDim,
                                                fontSize = 13.sp,
                                                maxLines = 1
                                            )
                                        }
                                        BasicTextField(
                                            value = addressInput,
                                            onValueChange = { addressInput = it },
                                            singleLine = true,
                                            textStyle = TextStyle(
                                                color = SdmText,
                                                fontSize = 13.sp
                                            ),
                                            cursorBrush = SolidColor(activeAccent),
                                            keyboardOptions = KeyboardOptions(
                                                keyboardType = KeyboardType.Uri,
                                                imeAction = ImeAction.Go
                                            ),
                                            keyboardActions = KeyboardActions(
                                                onGo = { navigateTo(addressInput) }
                                            ),
                                            modifier = Modifier.fillMaxWidth()
                                        )
                                    }
                                    if (addressInput.isNotEmpty()) {
                                        Icon(
                                            imageVector = Icons.Rounded.Close,
                                            contentDescription = "Clear",
                                            tint = SdmDim,
                                            modifier = Modifier
                                                .size(16.dp)
                                                .clickable { addressInput = "" }
                                        )
                                    }
                                }

                                IconButton(
                                    onClick = {
                                        if (pageProgress in 1..99) {
                                            webViewRef?.stopLoading()
                                        } else {
                                            webViewRef?.reload()
                                        }
                                    },
                                    modifier = Modifier.size(38.dp)
                                ) {
                                    Icon(
                                        imageVector = if (pageProgress in 1..99) Icons.Rounded.Close else Icons.Rounded.Refresh,
                                        contentDescription = "Reload",
                                        tint = SdmDim,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }

                                Box {
                                    IconButton(
                                        onClick = { showBrowserMenu = true },
                                        modifier = Modifier.size(38.dp)
                                    ) {
                                        Icon(
                                            Icons.Rounded.MoreVert,
                                            contentDescription = "Browser options",
                                            tint = if (incognito) IncognitoAccent else SdmDim,
                                            modifier = Modifier.size(20.dp)
                                        )
                                    }
                                    DropdownMenu(
                                        expanded = showBrowserMenu,
                                        onDismissRequest = { showBrowserMenu = false },
                                        containerColor = SdmSurface
                                    ) {
                                        DropdownMenuItem(
                                            text = {
                                                Text(
                                                    text = if (incognito) "Exit Incognito mode" else "Incognito mode",
                                                    color = if (incognito) IncognitoAccent else SdmText,
                                                    fontWeight = if (incognito) FontWeight.SemiBold else FontWeight.Normal
                                                )
                                            },
                                            leadingIcon = {
                                                Icon(
                                                    Icons.Rounded.VisibilityOff,
                                                    contentDescription = null,
                                                    tint = if (incognito) IncognitoAccent else SdmDim
                                                )
                                            },
                                            onClick = {
                                                showBrowserMenu = false
                                                val next = !incognito
                                                incognito = next
                                                val wv = webViewRef
                                                wipeIncognitoData(wv)
                                                if (wv != null) {
                                                    applyWebViewPrivacyAndUa(wv, next, desktopMode)
                                                    wv.loadUrl(currentUrl)
                                                }
                                                Toast.makeText(
                                                    this@WebSnifferActivity,
                                                    if (next) "Incognito mode ON — signed out, no history or cookies"
                                                    else "Incognito mode OFF — normal session restored",
                                                    Toast.LENGTH_SHORT
                                                ).show()
                                            }
                                        )
                                        DropdownMenuItem(
                                            text = {
                                                Text(
                                                    text = if (desktopMode) "Mobile site" else "Desktop site",
                                                    color = if (desktopMode) SdmAccent else SdmText
                                                )
                                            },
                                            leadingIcon = {
                                                Icon(
                                                    Icons.Rounded.Computer,
                                                    contentDescription = null,
                                                    tint = if (desktopMode) SdmAccent else SdmDim
                                                )
                                            },
                                            onClick = {
                                                showBrowserMenu = false
                                                val next = !desktopMode
                                                desktopMode = next
                                                webViewRef?.let { wv ->
                                                    applyWebViewPrivacyAndUa(wv, incognito, next)
                                                    wv.reload()
                                                }
                                            }
                                        )
                                        if (canGoForward) {
                                            DropdownMenuItem(
                                                text = { Text("Forward", color = SdmText) },
                                                leadingIcon = {
                                                    Icon(Icons.AutoMirrored.Rounded.ArrowForward, null, tint = SdmDim)
                                                },
                                                onClick = {
                                                    showBrowserMenu = false
                                                    webViewRef?.goForward()
                                                }
                                            )
                                        }
                                        HorizontalDivider(color = SdmBorder)
                                        DropdownMenuItem(
                                            text = { Text("Open YouTube", color = SdmText) },
                                            leadingIcon = {
                                                Icon(Icons.Rounded.PlayCircle, null, tint = Color(0xFFFF4E45))
                                            },
                                            onClick = {
                                                showBrowserMenu = false
                                                navigateTo("https://m.youtube.com")
                                            }
                                        )
                                        DropdownMenuItem(
                                            text = { Text("Open TikTok", color = SdmText) },
                                            leadingIcon = {
                                                Icon(Icons.Rounded.Movie, null, tint = Color(0xFF25F4EE))
                                            },
                                            onClick = {
                                                showBrowserMenu = false
                                                navigateTo("https://www.tiktok.com")
                                            }
                                        )
                                        DropdownMenuItem(
                                            text = { Text("Clear browsing data", color = SdmText) },
                                            leadingIcon = {
                                                Icon(Icons.Rounded.DeleteSweep, null, tint = SdmDim)
                                            },
                                            onClick = {
                                                showBrowserMenu = false
                                                clearAllBrowsingData(webViewRef)
                                            }
                                        )
                                        HorizontalDivider(color = SdmBorder)
                                        DropdownMenuItem(
                                            text = { Text("Close browser", color = SdmText) },
                                            leadingIcon = {
                                                Icon(Icons.Rounded.Close, null, tint = SdmDim)
                                            },
                                            onClick = {
                                                showBrowserMenu = false
                                                finish()
                                            }
                                        )
                                    }
                                }
                            }

                            if (incognito) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .background(IncognitoAccent.copy(alpha = 0.14f))
                                        .padding(horizontal = 14.dp, vertical = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(
                                        Icons.Rounded.VisibilityOff,
                                        contentDescription = null,
                                        tint = IncognitoAccent,
                                        modifier = Modifier.size(14.dp)
                                    )
                                    Spacer(Modifier.width(6.dp))
                                    Text(
                                        text = "Incognito — history, cache & cookies are not saved",
                                        color = IncognitoAccent,
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.Medium,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }

                            if (pageProgress in 1..99) {
                                LinearProgressIndicator(
                                    progress = { pageProgress / 100f },
                                    color = activeAccent,
                                    trackColor = Color.Transparent,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(2.5.dp)
                                )
                            }
                        }
                    }
                ) { innerPadding ->
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(innerPadding)
                    ) {
                        AndroidView(
                            modifier = Modifier.fillMaxSize(),
                            factory = { ctx ->
                                WebView(ctx).apply {
                                    webViewRef = this
                                    settings.javaScriptEnabled = true
                                    settings.domStorageEnabled = true
                                    settings.allowFileAccess = false
                                    settings.allowContentAccess = false
                                    settings.mediaPlaybackRequiresUserGesture = false
                                    applyWebViewPrivacyAndUa(this, incognito, desktopMode)

                                    setDownloadListener { dlUrl, _, _, _, _ ->
                                        if (!dlUrl.isNullOrBlank() && dlUrl.startsWith("http")) {
                                            runOnUiThread {
                                                openPageInspector(dlUrl)
                                            }
                                        }
                                    }

                                    webChromeClient = object : WebChromeClient() {
                                        override fun onReceivedTitle(view: WebView?, title: String?) {
                                            if (!title.isNullOrBlank()) currentTitle = title
                                        }

                                        override fun onProgressChanged(view: WebView?, newProgress: Int) {
                                            pageProgress = newProgress
                                        }
                                    }
                                    webViewClient = object : WebViewClient() {
                                        override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                                            if (!url.isNullOrBlank() && url != currentUrl) {
                                                currentUrl = url
                                                addressInput = url
                                                detected.clear()
                                            }
                                            canGoBack = view?.canGoBack() == true
                                            canGoForward = view?.canGoForward() == true
                                        }

                                        override fun doUpdateVisitedHistory(
                                            view: WebView?,
                                            url: String?,
                                            isReload: Boolean
                                        ) {
                                            super.doUpdateVisitedHistory(view, url, isReload)
                                            // Essential for SPAs like YouTube where clicking a video updates URL via history.pushState
                                            if (!url.isNullOrBlank() && url != currentUrl) {
                                                currentUrl = url
                                                addressInput = url
                                                if (!isReload) detected.clear()
                                            }
                                            canGoBack = view?.canGoBack() == true
                                            canGoForward = view?.canGoForward() == true
                                        }

                                        override fun onPageFinished(view: WebView?, url: String?) {
                                            if (!url.isNullOrBlank()) {
                                                currentUrl = url
                                                addressInput = url
                                            }
                                            canGoBack = view?.canGoBack() == true
                                            canGoForward = view?.canGoForward() == true
                                            // Inspect rendered DOM <video>/<source> tags
                                            view?.evaluateJavascript(
                                                "(function(){var out=[];document.querySelectorAll('video,source').forEach(function(e){if(e.src)out.push(e.src);if(e.currentSrc)out.push(e.currentSrc);});return JSON.stringify(out);})();"
                                            ) { raw ->
                                                if (!raw.isNullOrBlank() && raw != "null") {
                                                    Regex("https?://[^\"\\\\]+").findAll(raw.replace("\\/", "/")).forEach { m ->
                                                        recordIfMedia(m.value, null)
                                                    }
                                                }
                                            }
                                        }

                                        override fun shouldInterceptRequest(
                                            view: WebView?,
                                            request: WebResourceRequest?
                                        ): WebResourceResponse? {
                                            val reqUrl = request?.url?.toString()
                                            if (!reqUrl.isNullOrBlank()) {
                                                recordIfMedia(reqUrl, request.requestHeaders?.get("Accept"))
                                            }
                                            return super.shouldInterceptRequest(view, request)
                                        }
                                    }
                                    loadUrl(startUrl)
                                }
                            }
                        )

                        // Bottom Download Trigger:
                        // 1. On YouTube / known video pages -> prominent "Download Video" bar (opens full Quality + Trim picker)
                        // 2. On generic pages with sniffed streams -> prominent "X Video(s) Detected" bar
                        // 3. On any other page -> unobtrusive floating Download FAB to inspect current URL on demand
                        when {
                            isVideoPage -> {
                                Button(
                                    onClick = { openPageInspector(currentUrl) },
                                    colors = ButtonDefaults.buttonColors(containerColor = activeAccent),
                                    shape = RoundedCornerShape(14.dp),
                                    modifier = Modifier
                                        .align(Alignment.BottomCenter)
                                        .navigationBarsPadding()
                                        .padding(horizontal = 16.dp, vertical = 14.dp)
                                        .fillMaxWidth()
                                        .height(50.dp)
                                ) {
                                    Icon(Icons.Rounded.Download, contentDescription = null)
                                    Spacer(Modifier.width(8.dp))
                                    Text(
                                        text = "Download Video (Quality & Trim)",
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                            }

                            detected.isNotEmpty() -> {
                                Button(
                                    onClick = { showDetectedSheet = true },
                                    colors = ButtonDefaults.buttonColors(containerColor = activeAccent),
                                    shape = RoundedCornerShape(14.dp),
                                    modifier = Modifier
                                        .align(Alignment.BottomCenter)
                                        .navigationBarsPadding()
                                        .padding(horizontal = 16.dp, vertical = 14.dp)
                                        .fillMaxWidth()
                                        .height(50.dp)
                                ) {
                                    Icon(Icons.Rounded.Download, contentDescription = null)
                                    Spacer(Modifier.width(8.dp))
                                    Text(
                                        text = if (detected.size == 1) "1 Video Detected — Download"
                                        else "${detected.size} Videos Detected — Choose & Download",
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                            }

                            currentUrl.startsWith("http://") || currentUrl.startsWith("https://") -> {
                                FloatingActionButton(
                                    onClick = { openPageInspector(currentUrl) },
                                    containerColor = activeAccent,
                                    contentColor = Color.White,
                                    shape = CircleShape,
                                    modifier = Modifier
                                        .align(Alignment.BottomEnd)
                                        .navigationBarsPadding()
                                        .padding(16.dp)
                                ) {
                                    Icon(Icons.Rounded.Download, contentDescription = "Download from this page")
                                }
                            }
                        }
                    }
                }

                // Full Quality + Trim + Playlist Picker for any page opened in the browser
                if (inspectUrl != null) {
                    ModalBottomSheet(
                        onDismissRequest = {
                            inspectUrl = null
                            inspectForcePlaylist = false
                        },
                        containerColor = SdmSurface,
                        dragHandle = null
                    ) {
                        QualityPickerCard(
                            url = inspectUrl.orEmpty(),
                            loading = inspectLoading,
                            error = inspectError,
                            videoInfo = inspectInfo,
                            onRetry = { retryNonce++ },
                            onSignIn = {
                                if (incognito) {
                                    Toast.makeText(
                                        this@WebSnifferActivity,
                                        "Exit Incognito mode to save login cookies",
                                        Toast.LENGTH_SHORT
                                    ).show()
                                } else {
                                    loginLauncher.launch(
                                        CookieLoginActivity.createIntent(this@WebSnifferActivity, inspectUrl.orEmpty())
                                    )
                                }
                            },
                            onOpenBrowser = {
                                inspectUrl = null
                                inspectForcePlaylist = false
                            },
                            onLoadPlaylist = { inspectForcePlaylist = true },
                            onDismiss = {
                                inspectUrl = null
                                inspectForcePlaylist = false
                            },
                            onDownloadPlaylist = { video, entries, quality ->
                                val batch = entries.map { entry ->
                                    DownloadTask(
                                        url = entry.url,
                                        title = entry.title,
                                        extractor = video.extractor,
                                        thumbnailUrl = entry.thumbnailUrl,
                                        qualityLabel = quality.label,
                                        formatSelector = quality.formatSelector,
                                        isAudioOnly = quality.isAudioOnly,
                                        customFileName = entry.title,
                                        mimeType = if (quality.isAudioOnly) "audio/mpeg" else "video/mp4"
                                    )
                                }
                                DownloadService.enqueueBatch(this@WebSnifferActivity, batch)
                                Toast.makeText(
                                    this@WebSnifferActivity,
                                    "Queued ${batch.size} playlist videos…",
                                    Toast.LENGTH_SHORT
                                ).show()
                                inspectUrl = null
                                inspectForcePlaylist = false
                            },
                            onDownload = { video, quality, chosenName, clipRange ->
                                val label = if (clipRange != null) {
                                    "${quality.label} · ${clipRange.formatLabel()}"
                                } else {
                                    quality.label
                                }
                                val resolvedDirectName = if (quality.directUrl != null) {
                                    "${sanitizeFileName(chosenName)}.${quality.ext}"
                                } else {
                                    video.directFileName
                                }
                                val task = DownloadTask(
                                    url = quality.directUrl ?: video.url,
                                    title = chosenName,
                                    extractor = video.extractor,
                                    thumbnailUrl = video.thumbnailUrl,
                                    qualityLabel = label,
                                    formatSelector = quality.formatSelector,
                                    isAudioOnly = quality.isAudioOnly,
                                    isDirectFile = quality.isDirectFile,
                                    directFileName = resolvedDirectName,
                                    customFileName = chosenName,
                                    mimeType = video.mimeType,
                                    refererUrl = video.refererUrl ?: currentUrl,
                                    mediaKind = video.mediaKind,
                                    clipStartSec = clipRange?.startSec,
                                    clipEndSec = clipRange?.endSec
                                )
                                DownloadService.enqueue(this@WebSnifferActivity, task)
                                val toastMsg = if (clipRange != null) {
                                    "Downloading clip (${clipRange.formatLabel()})…"
                                } else {
                                    "Downloading ${quality.label}…"
                                }
                                Toast.makeText(this@WebSnifferActivity, toastMsg, Toast.LENGTH_SHORT).show()
                                inspectUrl = null
                                inspectForcePlaylist = false
                            }
                        )
                    }
                }

                // Sniffed raw streams sheet (for non-YouTube pages with direct .m3u8/.mp4/etc.)
                if (showDetectedSheet) {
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
                                text = "Pick a detected stream below, or inspect the page for all qualities & trim options.",
                                color = SdmDim,
                                fontSize = 12.sp
                            )
                            Spacer(Modifier.height(10.dp))

                            OutlinedButton(
                                onClick = {
                                    showDetectedSheet = false
                                    openPageInspector(currentUrl)
                                },
                                border = BorderStroke(1.dp, activeAccent),
                                shape = RoundedCornerShape(10.dp),
                                contentPadding = PaddingValues(vertical = 10.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Icon(Icons.Rounded.Download, contentDescription = null, tint = activeAccent, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    text = "Inspect Page (Qualities & Trim)",
                                    color = activeAccent,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }

                            Spacer(Modifier.height(12.dp))

                            LazyColumn(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(max = 300.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                items(detected) { media ->
                                    Surface(
                                        shape = RoundedCornerShape(12.dp),
                                        color = SdmSurfaceAlt,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clickable {
                                                if (!incognito) {
                                                    CookieStore.saveFromWebView(this@WebSnifferActivity, media.pageUrl)
                                                }
                                                val safeTitle = sanitizeFileName(media.pageTitle).ifBlank { "Web Video" }
                                                val task = DownloadTask(
                                                    url = media.url,
                                                    title = safeTitle,
                                                    extractor = Uri.parse(media.pageUrl).host?.removePrefix("www.") ?: "Web",
                                                    thumbnailUrl = null,
                                                    qualityLabel = media.label,
                                                    formatSelector = if (media.isStream) "bestvideo+bestaudio/best" else "direct",
                                                    isAudioOnly = media.isAudio,
                                                    isDirectFile = !media.isStream,
                                                    directFileName = "$safeTitle.${if (media.isStream) "mp4" else media.ext}",
                                                    customFileName = safeTitle,
                                                    mimeType = if (media.isAudio) "audio/mpeg" else "video/mp4",
                                                    refererUrl = media.pageUrl,
                                                    mediaKind = if (media.isAudio) MediaKind.AUDIO else MediaKind.VIDEO
                                                )
                                                DownloadService.enqueue(this@WebSnifferActivity, task)
                                                Toast.makeText(
                                                    this@WebSnifferActivity,
                                                    "Downloading $safeTitle…",
                                                    Toast.LENGTH_SHORT
                                                ).show()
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
                                                Text(media.label, color = SdmText, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                                                Text(
                                                    text = media.url,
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
        }
    }

    override fun onDestroy() {
        val wv = webViewRef
        if (isIncognitoActive) {
            runCatching {
                wv?.clearCache(true)
                wv?.clearHistory()
                wv?.clearFormData()
                WebStorage.getInstance().deleteAllData()
                val cm = CookieManager.getInstance()
                cm.removeSessionCookies(null)
                // Re-enable cookies for normal browser / CookieLoginActivity after closing Incognito
                cm.setAcceptCookie(true)
                cm.flush()
            }
        }
        wv?.destroy()
        webViewRef = null
        super.onDestroy()
    }

    private fun normalizeBrowserInput(raw: String): String {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return "https://www.google.com"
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

    companion object {
        private const val EXTRA_URL = "start_url"
        private const val EXTRA_INCOGNITO = "incognito"
        private const val MOBILE_UA =
            "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Mobile Safari/537.36"
        private const val DESKTOP_UA =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Safari/537.36"

        fun createIntent(context: Context, url: String, incognito: Boolean = false): Intent =
            Intent(context, WebSnifferActivity::class.java)
                .putExtra(EXTRA_URL, url)
                .putExtra(EXTRA_INCOGNITO, incognito)
    }
}
