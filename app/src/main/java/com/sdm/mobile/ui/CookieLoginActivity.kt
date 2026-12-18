package com.sdm.mobile.ui

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.view.View
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.sdm.mobile.storage.CookieStore
import com.sdm.mobile.ui.theme.SdmAccent
import com.sdm.mobile.ui.theme.SdmDim
import com.sdm.mobile.ui.theme.SdmSurface
import com.sdm.mobile.ui.theme.SdmText
import com.sdm.mobile.ui.theme.SdmTheme
import com.sdm.mobile.ui.theme.SdmWindow

/**
 * In-app WebView login screen that lets the user sign in to Instagram, Facebook, YouTube, etc.
 * and exports session cookies to Netscape cookies.txt for yt-dlp.
 */
class CookieLoginActivity : ComponentActivity() {

    @OptIn(ExperimentalMaterial3Api::class)
    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val sourceUrl = intent.getStringExtra(EXTRA_URL) ?: "https://www.instagram.com/accounts/login/"
        val loginUrl = CookieStore.loginUrlFor(sourceUrl)
        val siteLabel = CookieStore.siteLabelFor(sourceUrl)

        setContent {
            SdmTheme {
                var currentUrl by remember { mutableStateOf(loginUrl) }
                var loadProgress by remember { mutableIntStateOf(0) }

                Scaffold(
                    containerColor = SdmWindow,
                    topBar = {
                        TopAppBar(
                            navigationIcon = {
                                IconButton(onClick = { finish() }) {
                                    Icon(Icons.Rounded.Close, contentDescription = "Close", tint = SdmDim)
                                }
                            },
                            title = {
                                Column {
                                    Text("Sign in to $siteLabel", color = SdmText, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                                    Text("Stored locally only · Autofill enabled · Tap Save", color = SdmDim, fontSize = 11.sp)
                                }
                            },
                            actions = {
                                Button(
                                    onClick = {
                                        val count = CookieStore.saveFromWebView(this@CookieLoginActivity, sourceUrl)
                                        Toast.makeText(
                                            this@CookieLoginActivity,
                                            if (count > 0) "Saved $siteLabel cookies" else "No cookies found yet — make sure you signed in",
                                            Toast.LENGTH_SHORT
                                        ).show()
                                        setResult(RESULT_OK)
                                        finish()
                                    },
                                    colors = ButtonDefaults.buttonColors(containerColor = SdmAccent),
                                    modifier = Modifier.padding(end = 8.dp)
                                ) {
                                    Icon(Icons.Rounded.Check, contentDescription = null)
                                    Text("Save")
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
                                    // Enable Android's native Autofill / Google Password Manager for 1-tap login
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
                                    val realModel = Build.MODEL.ifBlank { "Android" }
                                    val realAndroid = Build.VERSION.RELEASE.ifBlank { "14" }
                                    settings.userAgentString =
                                        "Mozilla/5.0 (Linux; Android $realAndroid; $realModel) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"
                                    webChromeClient = object : WebChromeClient() {
                                        override fun onProgressChanged(view: WebView?, newProgress: Int) {
                                            loadProgress = newProgress
                                        }
                                    }
                                    webViewClient = object : WebViewClient() {
                                        override fun shouldOverrideUrlLoading(
                                            view: WebView?,
                                            request: WebResourceRequest?
                                        ): Boolean {
                                            val scheme = request?.url?.scheme?.lowercase()
                                            // Keep all http/https login redirects inside WebView; block external app-link jumps
                                            return scheme != "http" && scheme != "https"
                                        }

                                        override fun onPageFinished(view: WebView?, url: String?) {
                                            if (!url.isNullOrBlank()) currentUrl = url
                                        }
                                    }
                                    loadUrl(loginUrl)
                                }
                            }
                        )
                        if (loadProgress in 1..99) {
                            LinearProgressIndicator(
                                progress = { loadProgress / 100f },
                                color = SdmAccent,
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                    }
                }
            }
        }
    }

    companion object {
        private const val EXTRA_URL = "source_url"

        fun createIntent(context: Context, sourceUrl: String): Intent =
            Intent(context, CookieLoginActivity::class.java).putExtra(EXTRA_URL, sourceUrl)
    }
}
