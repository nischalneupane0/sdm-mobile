package com.sdm.mobile.ui

import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.core.content.pm.ShortcutManagerCompat
import com.sdm.mobile.SdmApp
import com.sdm.mobile.download.DownloadService
import com.sdm.mobile.extract.VideoExtractor
import com.sdm.mobile.model.DownloadTask
import com.sdm.mobile.model.VideoInfo
import com.sdm.mobile.model.sanitizeFileName
import com.sdm.mobile.ui.theme.SdmTheme

/**
 * Transparent floating sheet triggered when the user taps "Share -> Download with SDM"
 * in Facebook, Instagram, WhatsApp, YouTube, TikTok, Chrome, etc.
 */
class ShareActivity : ComponentActivity() {

    private var currentUrlState by mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val initialUrl = extractFromIntent(intent)
        if (initialUrl == null) {
            Toast.makeText(this, "No downloadable video link found", Toast.LENGTH_SHORT).show()
            finish()
            return
        }
        currentUrlState = initialUrl

        // Boost SDM's ranking in Android's Share Sheet every time the user shares to it
        runCatching { ShortcutManagerCompat.reportShortcutUsed(this, SdmApp.SHARE_SHORTCUT_ID) }

        setContent {
            SdmTheme {
                val url = currentUrlState ?: return@SdmTheme
                var loading by remember { mutableStateOf(true) }
                var error by remember { mutableStateOf<String?>(null) }
                var info by remember { mutableStateOf<VideoInfo?>(null) }
                var retryNonce by remember { mutableIntStateOf(0) }
                var forcePlaylist by remember(url) { mutableStateOf(false) }

                val loginLauncher = rememberLauncherForActivityResult(
                    ActivityResultContracts.StartActivityForResult()
                ) {
                    retryNonce++
                }

                LaunchedEffect(url, retryNonce, forcePlaylist) {
                    val cached = if (retryNonce == 0) {
                        VideoExtractor.getCached(url, forcePlaylist = forcePlaylist)
                    } else null
                    if (cached != null) {
                        info = cached
                        error = null
                        loading = false
                        return@LaunchedEffect
                    }
                    loading = true
                    error = null
                    VideoExtractor.inspect(url, forcePlaylist = forcePlaylist, bypassCache = retryNonce > 0)
                        .onSuccess {
                            info = it
                            loading = false
                        }
                        .onFailure {
                            error = it.message ?: "Failed to inspect video"
                            loading = false
                        }
                }

                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClick = { finish() }
                        ),
                    contentAlignment = Alignment.BottomCenter
                ) {
                    Box(
                        modifier = Modifier.clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClick = {}
                        )
                    ) {
                        QualityPickerCard(
                            url = url,
                            loading = loading,
                            error = error,
                            videoInfo = info,
                            onRetry = { retryNonce++ },
                            onSignIn = {
                                loginLauncher.launch(CookieLoginActivity.createIntent(this@ShareActivity, url))
                            },
                            onOpenBrowser = {
                                startActivity(MainActivity.createOpenBrowserIntent(this@ShareActivity, url))
                                finish()
                            },
                            onLoadPlaylist = { forcePlaylist = true },
                            onDismiss = { finish() },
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
                                DownloadService.enqueueBatch(this@ShareActivity, batch)
                                Toast.makeText(
                                    this@ShareActivity,
                                    "Queued ${batch.size} playlist videos…",
                                    Toast.LENGTH_SHORT
                                ).show()
                                finish()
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
                                    url = if (quality.isDirectFile) (quality.directUrl ?: video.url) else video.url,
                                    title = chosenName,
                                    extractor = video.extractor,
                                    thumbnailUrl = video.thumbnailUrl,
                                    qualityLabel = label,
                                    formatSelector = quality.formatSelector,
                                    isAudioOnly = quality.isAudioOnly,
                                    isDirectFile = quality.isDirectFile,
                                    directFileName = resolvedDirectName,
                                    directVideoUrl = if (!quality.isDirectFile) quality.directUrl else null,
                                    directAudioUrl = if (!quality.isDirectFile) quality.audioUrl else null,
                                    customFileName = chosenName,
                                    mimeType = if (quality.isAudioOnly) "audio/mp4" else video.mimeType,
                                    refererUrl = video.refererUrl,
                                    mediaKind = video.mediaKind,
                                    clipStartSec = clipRange?.startSec,
                                    clipEndSec = clipRange?.endSec
                                )
                                DownloadService.enqueue(this@ShareActivity, task)
                                val toastMsg = if (clipRange != null) {
                                    "Downloading clip (${clipRange.formatLabel()})…"
                                } else {
                                    "Downloading ${quality.label}…"
                                }
                                Toast.makeText(
                                    this@ShareActivity,
                                    toastMsg,
                                    Toast.LENGTH_SHORT
                                ).show()
                                finish()
                            }
                        )
                    }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        extractFromIntent(intent)?.let { newUrl ->
            currentUrlState = newUrl
        }
    }

    private fun extractFromIntent(intent: Intent?): String? {
        if (intent == null) return null
        val candidates = buildList {
            if (intent.action == Intent.ACTION_SEND) {
                intent.getStringExtra(Intent.EXTRA_TEXT)?.let(::add)
                intent.getStringExtra(Intent.EXTRA_SUBJECT)?.let(::add)
                intent.clipData?.let { clip ->
                    for (i in 0 until clip.itemCount) {
                        clip.getItemAt(i)?.text?.toString()?.let(::add)
                    }
                }
            }
            if (intent.action == Intent.ACTION_PROCESS_TEXT) {
                intent.getCharSequenceExtra(Intent.EXTRA_PROCESS_TEXT)?.toString()?.let(::add)
            }
            intent.dataString?.let(::add)
        }
        return candidates.firstNotNullOfOrNull { VideoExtractor.extractUrl(it) }
    }
}
