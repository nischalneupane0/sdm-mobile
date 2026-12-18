package com.sdm.mobile.ui

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.view.View
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.sdm.mobile.download.DownloadService
import com.sdm.mobile.model.DownloadTask
import com.sdm.mobile.model.MediaKind
import com.sdm.mobile.model.sanitizeFileName
import com.sdm.mobile.storage.CookieStore
import com.sdm.mobile.ui.theme.SdmAccent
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

/**
 * Built-in browser that lets the user browse any webpage normally (including JS-rendered
 * video players or user-completed verification) while passively sniffing real media requests
 * (.m3u8, .mpd, .mp4, .webm, .mkv, .mp3, .m4a) for 1-tap downloading.
 */
class WebSnifferActivity : ComponentActivity() {

    private var webViewRef: WebView? = null

    @OptIn(ExperimentalMaterial3Api::class)
    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val startUrl = intent.getStringExtra(EXTRA_URL)?.takeIf { it.isNotBlank() }
            ?: "https://www.google.com"

        setContent {
            SdmTheme {
                var currentUrl by remember { mutableStateOf(startUrl) }
                var currentTitle by remember { mutableStateOf(Uri.parse(startUrl).host ?: "Browser") }
                val detected = remember { mutableStateListOf<SniffedMedia>() }
                var showDetectedSheet by remember { mutableStateOf(false) }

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
                            // Put streams (.m3u8/.mpd) and .mp4 at the top
                            detected.add(0, item)
                        }
                    }
                }

                Scaffold(
                    containerColor = SdmWindow,
                    topBar = {
                        TopAppBar(
                            navigationIcon = {
                                IconButton(onClick = {
                                    val wv = webViewRef
                                    if (wv != null && wv.canGoBack()) wv.goBack() else finish()
                                }) {
                                    Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back", tint = SdmDim)
                                }
                            },
                            title = {
                                Column {
                                    Text(
                                        text = currentTitle,
                                        color = SdmText,
                                        fontWeight = FontWeight.SemiBold,
                                        fontSize = 14.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = "Play the video on the page to detect it",
                                        color = SdmDim,
                                        fontSize = 11.sp,
                                        maxLines = 1
                                    )
                                }
                            },
                            actions = {
                                IconButton(onClick = { webViewRef?.reload() }) {
                                    Icon(Icons.Rounded.Refresh, contentDescription = "Reload", tint = SdmDim)
                                }
                                IconButton(onClick = { finish() }) {
                                    Icon(Icons.Rounded.Close, contentDescription = "Close", tint = SdmDim)
                                }
                            },
                            colors = TopAppBarDefaults.topAppBarColors(containerColor = SdmSurface)
                        )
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
                                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                                        importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_YES
                                    }
                                    val cm = CookieManager.getInstance()
                                    cm.setAcceptCookie(true)
                                    cm.setAcceptThirdPartyCookies(this, true)
                                    settings.javaScriptEnabled = true
                                    settings.domStorageEnabled = true
                                    settings.allowFileAccess = false
                                    settings.allowContentAccess = false
                                    settings.mediaPlaybackRequiresUserGesture = false
                                    settings.userAgentString =
                                        "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Mobile Safari/537.36"

                                    webChromeClient = object : WebChromeClient() {
                                        override fun onReceivedTitle(view: WebView?, title: String?) {
                                            if (!title.isNullOrBlank()) currentTitle = title
                                        }
                                    }
                                    webViewClient = object : WebViewClient() {
                                        override fun onPageFinished(view: WebView?, url: String?) {
                                            if (!url.isNullOrBlank()) currentUrl = url
                                            // Also inspect rendered DOM <video>/<source> tags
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

                        if (detected.isNotEmpty()) {
                            Button(
                                onClick = { showDetectedSheet = true },
                                colors = ButtonDefaults.buttonColors(containerColor = SdmAccent),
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
                    }
                }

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
                                text = "Tap any detected stream to start downloading at full speed.",
                                color = SdmDim,
                                fontSize = 12.sp
                            )
                            Spacer(Modifier.height(12.dp))

                            LazyColumn(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(max = 320.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                items(detected) { media ->
                                    Surface(
                                        shape = RoundedCornerShape(12.dp),
                                        color = SdmSurfaceAlt,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clickable {
                                                // Save isolated page cookies so protected video CDNs succeed
                                                CookieStore.saveFromWebView(this@WebSnifferActivity, media.pageUrl)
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
                                                finish()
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
                                                    .background(SdmAccent.copy(alpha = 0.18f)),
                                                contentAlignment = Alignment.Center
                                            ) {
                                                Icon(Icons.Rounded.Movie, contentDescription = null, tint = SdmAccent)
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
                                            Icon(Icons.Rounded.Download, contentDescription = "Download", tint = SdmAccent)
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
        webViewRef?.destroy()
        webViewRef = null
        super.onDestroy()
    }

    companion object {
        private const val EXTRA_URL = "start_url"

        fun createIntent(context: Context, url: String): Intent =
            Intent(context, WebSnifferActivity::class.java).putExtra(EXTRA_URL, url)
    }
}
