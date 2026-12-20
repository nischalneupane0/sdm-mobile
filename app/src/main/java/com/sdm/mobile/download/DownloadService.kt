package com.sdm.mobile.download

import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.net.wifi.WifiManager
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.util.Log
import android.webkit.CookieManager
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.sdm.mobile.SdmApp
import com.sdm.mobile.extract.VideoExtractor
import com.sdm.mobile.extract.YouTubeFastExtractor
import com.sdm.mobile.model.DownloadStatus
import com.sdm.mobile.model.DownloadTask
import com.sdm.mobile.model.formatBytes
import com.sdm.mobile.model.formatYtDlpTimestamp
import com.sdm.mobile.storage.CookieStore
import com.sdm.mobile.storage.StoragePreferences
import com.sdm.mobile.ui.MainActivity
import com.yausername.youtubedl_android.YoutubeDL
import com.yausername.youtubedl_android.YoutubeDLRequest
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.cancel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import java.io.File
import java.io.FileOutputStream
import java.io.RandomAccessFile
import java.net.HttpURLConnection
import java.net.URL
import java.nio.ByteBuffer
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

/**
 * Full-bandwidth foreground download service with true Pause/Resume, Retry, and Redownload:
 * - Persists partial files in filesDir/sdm_partial/<task.id> across pauses and restarts.
 * - Uses yt-dlp (--continue) + aria2c (--continue=true, 16-32 splits, IPv4) + ffmpeg for web media.
 * - Uses a 16-to-32 worker work-stealing HTTP range pool with persisted chunk tracking for direct files.
 * - Holds Partial WakeLock + Low-Latency Wi-Fi Lock while downloading so OS never throttles speed.
 */
class DownloadService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val concurrencyGate = Semaphore(permits = 3)
    private val activeCount = AtomicInteger(0)
    private val jobs = ConcurrentHashMap<String, Job>()
    private val pausedByUser = ConcurrentHashMap.newKeySet<String>()
    private val lastNotifMs = AtomicLong(0L)
    private val lastNotifPct = AtomicInteger(-1)

    private var wakeLock: PowerManager.WakeLock? = null
    private var wifiLock: WifiManager.WifiLock? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_START -> {
                val taskId = intent.getStringExtra(EXTRA_TASK_ID) ?: return START_NOT_STICKY
                if (jobs.containsKey(taskId)) return START_NOT_STICKY
                val task = DownloadRepository.get(taskId) ?: return START_NOT_STICKY
                pausedByUser.remove(taskId)
                lastNotifPct.set(-1)
                startForeground(
                    FOREGROUND_ID,
                    buildProgressNotification(task.id, task.title, (task.progress * 100).toInt(), "", "", false)
                )
                runDownload(task, isResume = false)
            }
            ACTION_RESUME -> {
                val taskId = intent.getStringExtra(EXTRA_TASK_ID) ?: return START_NOT_STICKY
                if (jobs.containsKey(taskId)) return START_NOT_STICKY
                val task = DownloadRepository.get(taskId) ?: return START_NOT_STICKY
                pausedByUser.remove(taskId)
                lastNotifPct.set(-1)
                DownloadRepository.update(taskId) {
                    it.copy(status = DownloadStatus.RESUMING, error = null)
                }
                startForeground(
                    FOREGROUND_ID,
                    buildProgressNotification(task.id, task.title, (task.progress * 100).toInt(), "Resuming…", "", false)
                )
                runDownload(task, isResume = true)
            }
            ACTION_REDOWNLOAD -> {
                val taskId = intent.getStringExtra(EXTRA_TASK_ID) ?: return START_NOT_STICKY
                jobs.remove(taskId)?.cancel()
                runCatching { YoutubeDL.getInstance().destroyProcessById(taskId) }
                pausedByUser.remove(taskId)
                partialDir(taskId).deleteRecursively()
                DownloadRepository.update(taskId, persist = true) {
                    it.copy(
                        status = DownloadStatus.QUEUED,
                        progress = 0f,
                        speedBps = 0L,
                        speedText = "",
                        etaText = "",
                        error = null
                    )
                }
                val task = DownloadRepository.get(taskId) ?: return START_NOT_STICKY
                lastNotifPct.set(-1)
                startForeground(FOREGROUND_ID, buildProgressNotification(task.id, task.title, 0, "", "", false))
                runDownload(task, isResume = false)
            }
            ACTION_PAUSE -> {
                val taskId = intent.getStringExtra(EXTRA_TASK_ID) ?: return START_NOT_STICKY
                pauseTaskInternal(taskId)
            }
            ACTION_PAUSE_ALL -> {
                DownloadRepository.tasks.value
                    .filter {
                        it.status == DownloadStatus.DOWNLOADING ||
                            it.status == DownloadStatus.RESUMING ||
                            it.status == DownloadStatus.QUEUED ||
                            it.status == DownloadStatus.MERGING
                    }
                    .forEach { pauseTaskInternal(it.id) }
            }
            ACTION_RESUME_ALL -> {
                DownloadRepository.tasks.value
                    .filter { it.status == DownloadStatus.PAUSED || it.status == DownloadStatus.FAILED }
                    .forEach { task ->
                        if (!jobs.containsKey(task.id)) {
                            pausedByUser.remove(task.id)
                            DownloadRepository.update(task.id) {
                                it.copy(status = DownloadStatus.RESUMING, error = null)
                            }
                            startForeground(
                                FOREGROUND_ID,
                                buildProgressNotification(task.id, task.title, (task.progress * 100).toInt(), "Resuming…", "", false)
                            )
                            runDownload(task, isResume = true)
                        }
                    }
            }
            ACTION_CANCEL -> {
                val taskId = intent.getStringExtra(EXTRA_TASK_ID) ?: return START_NOT_STICKY
                pausedByUser.remove(taskId)
                jobs.remove(taskId)?.cancel()
                runCatching { YoutubeDL.getInstance().destroyProcessById(taskId) }
                partialDir(taskId).deleteRecursively()
                DownloadRepository.update(taskId, persist = true) {
                    it.copy(status = DownloadStatus.CANCELLED, speedBps = 0L, speedText = "", etaText = "")
                }
            }
        }
        return if (activeCount.get() > 0) START_REDELIVER_INTENT else START_NOT_STICKY
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        // Keep active downloads running in the background even if the user swipes SDM from Recents.
        if (activeCount.get() <= 0) {
            stopSelf()
        }
    }

    private fun pauseTaskInternal(taskId: String) {
        pausedByUser.add(taskId)
        jobs.remove(taskId)?.cancel()
        runCatching { YoutubeDL.getInstance().destroyProcessById(taskId) }
        DownloadRepository.update(taskId, persist = true) {
            it.copy(
                status = DownloadStatus.PAUSED,
                speedBps = 0L,
                speedText = "",
                etaText = ""
            )
        }
    }

    private fun partialDir(taskId: String): File =
        File(filesDir, "sdm_partial/$taskId").apply { mkdirs() }

    @Synchronized
    private fun acquirePerformanceLocks() {
        if (wakeLock?.isHeld != true) {
            val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
            wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "SDM::DownloadWakeLock").apply {
                setReferenceCounted(false)
                acquire(4 * 60 * 60 * 1000L) // 4 hour cap for large playlists with screen off
            }
        }
        if (wifiLock?.isHeld != true) {
            val wm = applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
            if (wm != null) {
                val mode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    WifiManager.WIFI_MODE_FULL_LOW_LATENCY
                } else {
                    @Suppress("DEPRECATION")
                    WifiManager.WIFI_MODE_FULL_HIGH_PERF
                }
                wifiLock = wm.createWifiLock(mode, "SDM::DownloadWifiLock").apply {
                    setReferenceCounted(false)
                    acquire()
                }
            }
        }
    }

    @Synchronized
    private fun releasePerformanceLocks() {
        runCatching { if (wakeLock?.isHeld == true) wakeLock?.release() }
        runCatching { if (wifiLock?.isHeld == true) wifiLock?.release() }
        wakeLock = null
        wifiLock = null
    }

    private fun runDownload(task: DownloadTask, isResume: Boolean = false) {
        if (activeCount.incrementAndGet() == 1) {
            acquirePerformanceLocks()
        }
        val job = serviceScope.launch {
            val workDir = partialDir(task.id)
            var finishedCleanly = false
            try {
                concurrencyGate.withPermit {
                    DownloadRepository.update(task.id, persist = true) {
                        it.copy(
                            status = if (isResume) DownloadStatus.RESUMING else DownloadStatus.DOWNLOADING,
                            error = null
                        )
                    }

                    val downloadedFile = when {
                        task.isDirectFile && !task.hasClipRange -> {
                            downloadDirectResumable(task, workDir)
                        }
                        task.isDirectFile && task.hasClipRange -> {
                            val raw = downloadDirectResumable(task, workDir)
                            trimOrRemuxIfNeeded(task, raw, workDir)
                        }
                        !task.directVideoUrl.isNullOrBlank() -> {
                            val fastAttempt = runCatching {
                                downloadDirectStreamPair(task, task.directVideoUrl, task.directAudioUrl, workDir)
                            }
                            if (fastAttempt.isSuccess) {
                                fastAttempt.getOrThrow()
                            } else {
                                if (pausedByUser.contains(task.id)) throw CancellationException("Paused by user")
                                Log.w(TAG, "Fast direct stream path failed (${fastAttempt.exceptionOrNull()?.message}), falling back to yt-dlp")
                                downloadWithYtDlp(task, workDir)
                            }
                        }
                        else -> {
                            downloadWithYtDlp(task, workDir)
                        }
                    }

                    val latestTask = DownloadRepository.get(task.id) ?: task
                    DownloadRepository.update(task.id) {
                        it.copy(status = DownloadStatus.MERGING, progress = 0.99f, speedBps = 0L, speedText = "", etaText = "")
                    }
                    updateNotificationThrottled(task.id, latestTask.title, 99, "", "", isMerging = true, stageLabel = "Saving to device…")
                    val resolvedMime = when (downloadedFile.extension.lowercase()) {
                        "webm" -> "video/webm"
                        "m4a" -> "audio/mp4"
                        "mp4" -> if (latestTask.isAudioOnly) "audio/mp4" else "video/mp4"
                        else -> latestTask.mimeType
                    }
                    val saved = StoragePreferences.saveToDefaultStorage(
                        this@DownloadService,
                        downloadedFile,
                        resolvedMime,
                        latestTask.customFileName ?: latestTask.title
                    )
                    finishedCleanly = true
                    DownloadRepository.update(task.id, persist = true) {
                        it.copy(
                            status = DownloadStatus.COMPLETED,
                            progress = 1f,
                            speedBps = 0L,
                            speedText = "",
                            etaText = "",
                            mimeType = resolvedMime ?: it.mimeType,
                            outputPath = saved.displayPath,
                            outputUri = saved.contentUri,
                            error = null
                        )
                    }
                    showCompletedNotification(latestTask.title, saved.displayPath, saved.contentUri, latestTask.mimeType)
                }
            } catch (e: CancellationException) {
                if (pausedByUser.contains(task.id)) {
                    DownloadRepository.update(task.id, persist = true) {
                        it.copy(status = DownloadStatus.PAUSED, speedBps = 0L, speedText = "", etaText = "")
                    }
                }
            } catch (e: Exception) {
                val isPaused = pausedByUser.contains(task.id) ||
                    DownloadRepository.get(task.id)?.status == DownloadStatus.PAUSED
                val isCancelled = DownloadRepository.get(task.id)?.status == DownloadStatus.CANCELLED
                if (!isPaused && !isCancelled) {
                    Log.e(TAG, "Download failed for ${task.url}", e)
                    DownloadRepository.update(task.id, persist = true) {
                        it.copy(
                            status = DownloadStatus.FAILED,
                            speedBps = 0L,
                            speedText = "",
                            etaText = "",
                            error = cleanErrorMessage(e.message)
                        )
                    }
                }
            } finally {
                jobs.remove(task.id)
                if (finishedCleanly) {
                    workDir.deleteRecursively()
                }
                if (activeCount.decrementAndGet() <= 0) {
                    releasePerformanceLocks()
                    stopForeground(STOP_FOREGROUND_REMOVE)
                    stopSelf()
                }
            }
        }
        jobs[task.id] = job
    }

    private suspend fun downloadWithYtDlp(task: DownloadTask, workDir: File): File {
        SdmApp.engineReady.first { it }

        // If this task requests a merged video+audio stream (e.g. playlist item or expired fast URL),
        // resolve fresh CDN URLs once via VideoExtractor and download + mux natively at full 32x speed.
        if (!task.isAudioOnly && !VideoExtractor.isTikTokUrl(task.url) && task.formatSelector.contains("+")) {
            val fresh = runCatching {
                VideoExtractor.inspect(task.url, bypassCache = true).getOrNull()
            }.getOrNull()
            val matched = fresh?.qualities?.firstOrNull { q ->
                !q.isAudioOnly && !q.directUrl.isNullOrBlank() &&
                    (q.formatSelector == task.formatSelector || q.label == task.qualityLabel)
            } ?: fresh?.qualities?.firstOrNull { !it.isAudioOnly && !it.directUrl.isNullOrBlank() }

            if (matched?.directUrl != null) {
                val fastAttempt = runCatching {
                    downloadDirectStreamPair(task, matched.directUrl, matched.audioUrl, workDir)
                }
                if (fastAttempt.isSuccess) return fastAttempt.getOrThrow()
                if (pausedByUser.contains(task.id)) throw CancellationException("Paused by user")
                Log.w(TAG, "Resolved stream pair failed (${fastAttempt.exceptionOrNull()?.message}), falling back to yt-dlp")
            }
        }

        val cachedInfoJson = workDir.listFiles()
            ?.firstOrNull { it.isFile && it.name.endsWith(".info.json") && System.currentTimeMillis() - it.lastModified() < 2L * 60L * 60L * 1000L }

        if (cachedInfoJson != null) {
            // Fast resume path: load cached info.json to skip webpage scraping & QuickJS completely (~0.5s resume)
            val fastResult = runCatching { executeYtDlpAttempt(task, workDir, loadInfoJson = cachedInfoJson) }
            if (fastResult.isSuccess) return trimOrRemuxIfNeeded(task, fastResult.getOrThrow(), workDir)
            if (pausedByUser.contains(task.id)) throw CancellationException("Paused by user")
            // Cached CDN URL likely expired — delete stale info.json and fall back to fresh extraction
            cachedInfoJson.delete()
        }
        if (VideoExtractor.isTikTokUrl(task.url)) {
            val apiHosts = listOf(
                "api16-normal-c-useast1a.tiktokv.com",
                "api22-normal-c-useast2a.tiktokv.com",
                null
            )
            var lastError: Throwable? = null
            for (host in apiHosts) {
                if (pausedByUser.contains(task.id)) throw CancellationException("Paused by user")
                val attempt = runCatching {
                    executeYtDlpAttempt(
                        task = task,
                        workDir = workDir,
                        loadInfoJson = null,
                        forceIpv4 = host == null,
                        tikTokApiHost = host
                    )
                }
                if (attempt.isSuccess) return trimOrRemuxIfNeeded(task, attempt.getOrThrow(), workDir)
                lastError = attempt.exceptionOrNull()
                if (pausedByUser.contains(task.id)) throw CancellationException("Paused by user")
            }
            throw lastError ?: IllegalStateException("TikTok download failed")
        }

        // If a separate video+audio format fell back to yt-dlp, NEVER silently downgrade to 360p/480p muxed!
        // Download the exact requested video stream and matching container audio stream separately, then mux natively.
        if (!task.isAudioOnly && !VideoExtractor.isTikTokUrl(task.url) && task.formatSelector.contains("+")) {
            val videoDir = File(workDir, "ytdlp_v").apply { mkdirs() }
            val audioDir = File(workDir, "ytdlp_a").apply { mkdirs() }
            val videoSelector = task.formatSelector.substringBefore("+").ifBlank { "bv*" }
            val videoFile = executeYtDlpAttempt(
                task = task.copy(formatSelector = videoSelector),
                workDir = videoDir,
                loadInfoJson = null,
                useExactFormatSelector = true,
                progressStart = 0f,
                progressEnd = 0.90f,
                stageLabel = "Downloading video"
            )
            if (pausedByUser.contains(task.id)) throw CancellationException("Paused by user")
            // Inspect actual video track MIME (Facebook sometimes puts VP9 inside .mp4!)
            val isWebmVideo = NativeMediaMuxer.isWebmTrackFile(videoFile)
            val audioSelector = if (isWebmVideo) {
                "bestaudio[ext=webm]/bestaudio[acodec*=opus]/bestaudio"
            } else {
                "bestaudio[ext=m4a]/bestaudio[acodec*=mp4a]/bestaudio"
            }
            val audioFile = executeYtDlpAttempt(
                task = task.copy(formatSelector = audioSelector, isAudioOnly = true),
                workDir = audioDir,
                loadInfoJson = null,
                useExactFormatSelector = true,
                progressStart = 0.90f,
                progressEnd = 0.98f,
                stageLabel = "Downloading audio"
            )
            if (pausedByUser.contains(task.id)) throw CancellationException("Paused by user")

            DownloadRepository.update(task.id) {
                it.copy(status = DownloadStatus.MERGING, progress = 0.99f, speedBps = 0L, speedText = "", etaText = "")
            }
            updateNotificationThrottled(task.id, task.title, 99, "", "", isMerging = true)

            val outFile = File(workDir, if (isWebmVideo) "merged_ytdlp.webm" else "merged_ytdlp.mp4")
            val muxAttempt = runCatching {
                NativeMediaMuxer.mux(
                    videoFile = videoFile,
                    audioFile = audioFile,
                    outputFile = outFile,
                    clipStartSec = task.clipStartSec,
                    clipEndSec = task.clipEndSec
                )
            }
            videoDir.deleteRecursively()
            audioDir.deleteRecursively()
            if (muxAttempt.isSuccess) return muxAttempt.getOrThrow()
            Log.w(TAG, "Separate stream mux failed (${muxAttempt.exceptionOrNull()?.message}); falling back to best muxed stream")
            outFile.delete()
        }

        val rawFile = executeYtDlpAttempt(task, workDir, loadInfoJson = null)
        return trimOrRemuxIfNeeded(task, rawFile, workDir)
    }

    private fun trimOrRemuxIfNeeded(task: DownloadTask, inputFile: File, workDir: File): File {
        val needsRemux = inputFile.extension.equals("ts", ignoreCase = true)
        if (!task.hasClipRange && !needsRemux) return inputFile

        DownloadRepository.update(task.id) {
            it.copy(status = DownloadStatus.MERGING, speedBps = 0L, speedText = "", etaText = "")
        }
        updateNotificationThrottled(task.id, task.title, 99, "", "", isMerging = true)

        val outExt = if (task.isAudioOnly) "m4a" else "mp4"
        val outFile = File(workDir, "${inputFile.nameWithoutExtension}_muxed.$outExt")
        return runCatching {
            val muxed = NativeMediaMuxer.mux(
                videoFile = inputFile,
                audioFile = null,
                outputFile = outFile,
                clipStartSec = task.clipStartSec,
                clipEndSec = task.clipEndSec
            )
            if (muxed != inputFile) inputFile.delete()
            muxed
        }.getOrElse { err ->
            Log.w(TAG, "Native trim/remux skipped (${err.message}); returning original file")
            outFile.delete()
            inputFile
        }
    }

    private fun isGoogleVideoUrl(url: String): Boolean =
        url.contains("googlevideo.com", ignoreCase = true)

    private fun isFacebookCdnUrl(url: String): Boolean =
        url.contains("fbcdn.net", ignoreCase = true) || url.contains("cdninstagram.com", ignoreCase = true)

    private fun userAgentForUrl(url: String): String = when {
        url.contains("c=IOS", ignoreCase = true) -> YouTubeFastExtractor.UA_IOS
        url.contains("c=ANDROID_VR", ignoreCase = true) -> YouTubeFastExtractor.UA_ANDROID_VR
        else -> BROWSER_USER_AGENT
    }

    private fun effectiveRefererForUrl(url: String, refererUrl: String?): String? = when {
        isGoogleVideoUrl(url) -> null
        url.contains("fbcdn.net", ignoreCase = true) -> "https://www.facebook.com/"
        else -> refererUrl
    }

    /**
     * Downloads direct video (+ optional separate audio) CDN streams in parallel using
     * persistent Keep-Alive multi-connection HTTP range workers, then muxes instantaneously
     * with Android's native MediaMuxer (zero FFmpeg overhead).
     */
    private suspend fun downloadDirectStreamPair(
        task: DownloadTask,
        videoUrl: String,
        audioUrl: String?,
        workDir: File
    ): File {
        val configuredWorkers = StoragePreferences.connections.value.coerceIn(4, 32)
        // YouTube googlevideo.com CDNs rate-limit with HTTP 403 if >10 parallel Range connections hit one URL.
        val isYtCdn = isGoogleVideoUrl(videoUrl)
        val isMetaCdn = isFacebookCdnUrl(videoUrl)
        val totalWorkers = when {
            isYtCdn -> configuredWorkers.coerceAtMost(10)
            isMetaCdn -> configuredWorkers.coerceAtMost(8)
            else -> configuredWorkers
        }
        val hasSeparateAudio = !audioUrl.isNullOrBlank() && !task.isAudioOnly

        if (!hasSeparateAudio) {
            val ext = if (task.isAudioOnly) "m4a" else "mp4"
            val rawOut = File(workDir, "stream_single.$ext")
            val downloaded = AtomicLong(0L)
            val totalKnown = AtomicLong(0L)
            val tracker = ProgressTracker(task.id, task.title, downloaded, totalKnown)
            downloadHttpFileResumable(
                url = videoUrl,
                outFile = rawOut,
                chunkLog = File(workDir, "done_chunks_v.txt"),
                workers = totalWorkers,
                refererUrl = task.refererUrl ?: task.url,
                downloadedCounter = downloaded,
                totalCounter = totalKnown,
                onProgress = { tracker.report() }
            )
            return trimOrRemuxIfNeeded(task, rawOut, workDir)
        }

        val videoFile = File(workDir, "stream_video.part")
        val audioFile = File(workDir, "stream_audio.part")
        val downloaded = AtomicLong(0L)
        val totalKnown = AtomicLong(0L)
        val tracker = ProgressTracker(task.id, task.title, downloaded, totalKnown)

        val videoWorkers = when {
            isYtCdn -> (totalWorkers - 2).coerceAtLeast(4)
            isMetaCdn -> (totalWorkers - 2).coerceAtLeast(4)
            else -> (totalWorkers - 4).coerceAtLeast(4)
        }
        val audioWorkers = if (isYtCdn || isMetaCdn) 2 else 4
        val referer = task.refererUrl ?: task.url

        // Probe BOTH video & audio lengths up-front in parallel so totalKnown is accurate from byte 0
        // (prevents progress jumping up while only audio is counted and then dropping when video size arrives).
        val (videoProbe, audioProbe) = coroutineScope {
            val vp = async(Dispatchers.IO) {
                val wc = runCatching { CookieManager.getInstance().getCookie(videoUrl) }.getOrNull()
                probeHttpResource(videoUrl, referer, wc)
            }
            val ap = async(Dispatchers.IO) {
                val wc = runCatching { CookieManager.getInstance().getCookie(audioUrl!!) }.getOrNull()
                probeHttpResource(audioUrl!!, referer, wc)
            }
            vp.await() to ap.await()
        }
        val combinedBytes = (videoProbe.totalBytes.coerceAtLeast(0L) + audioProbe.totalBytes.coerceAtLeast(0L))
        if (combinedBytes > 0L) {
            totalKnown.set(combinedBytes)
        }

        coroutineScope {
            val vJob = async(Dispatchers.IO) {
                downloadHttpFileResumable(
                    url = videoUrl,
                    outFile = videoFile,
                    chunkLog = File(workDir, "done_chunks_v.txt"),
                    workers = videoWorkers,
                    refererUrl = referer,
                    downloadedCounter = downloaded,
                    totalCounter = totalKnown,
                    precomputedProbe = videoProbe,
                    onProgress = { tracker.report() }
                )
            }
            val aJob = async(Dispatchers.IO) {
                downloadHttpFileResumable(
                    url = audioUrl!!,
                    outFile = audioFile,
                    chunkLog = File(workDir, "done_chunks_a.txt"),
                    workers = audioWorkers,
                    refererUrl = referer,
                    downloadedCounter = downloaded,
                    totalCounter = totalKnown,
                    precomputedProbe = audioProbe,
                    onProgress = { tracker.report() }
                )
            }
            vJob.await()
            aJob.await()
        }

        if (pausedByUser.contains(task.id)) throw CancellationException("Paused by user")

        DownloadRepository.update(task.id) {
            it.copy(status = DownloadStatus.MERGING, progress = 0.99f, speedBps = 0L, speedText = "", etaText = "")
        }
        updateNotificationThrottled(task.id, task.title, 99, "", "", isMerging = true)

        val outFile = File(workDir, "merged_output.mp4")
        val muxed = NativeMediaMuxer.mux(
            videoFile = videoFile,
            audioFile = audioFile,
            outputFile = outFile,
            clipStartSec = task.clipStartSec,
            clipEndSec = task.clipEndSec
        )
        videoFile.delete()
        audioFile.delete()
        return muxed
    }

    private fun executeYtDlpAttempt(
        task: DownloadTask,
        workDir: File,
        loadInfoJson: File?,
        forceIpv4: Boolean = true,
        tikTokApiHost: String? = null,
        useExactFormatSelector: Boolean = false,
        progressStart: Float = 0f,
        progressEnd: Float = 0.99f,
        stageLabel: String? = null
    ): File {
        val conns = StoragePreferences.connections.value.coerceIn(4, 32)
        val ariaPerServer = conns.coerceAtMost(16)
        val ariaArgs = "aria2c:-x $ariaPerServer -s $conns -k 1M --min-split-size=1M --continue=true " +
            "--always-resume=true --allow-overwrite=true --auto-save-interval=1 " +
            "--file-allocation=none --disk-cache=64M --disable-ipv6=true " +
            "--enable-http-pipelining=true --stream-piece-selector=geom " +
            "--optimize-concurrent-downloads=true --http-accept-gzip=true " +
            "--max-download-limit=0 --max-overall-download-limit=0 " +
            "--max-tries=5 --retry-wait=1 --timeout=15 --lowest-speed-limit=0"

        val request = if (loadInfoJson != null) {
            YoutubeDLRequest(emptyList()).apply {
                addOption("--load-info-json", loadInfoJson.absolutePath)
            }
        } else {
            YoutubeDLRequest(task.url).apply {
                addOption("--write-info-json")
            }
        }.apply {
            addOption("--no-playlist")
            addOption("--no-warnings")
            addOption("--no-mtime")
            addOption("--continue")
            if (forceIpv4) {
                addOption("--force-ipv4")
            }
            addOption("--retries", "5")
            addOption("--fragment-retries", "5")
            addOption("--buffer-size", "512K")
            addOption("--http-chunk-size", "10M")
            addOption("--concurrent-fragments", conns.toString())
            SdmApp.ytDlpCacheDir?.let { addOption("--cache-dir", it) }
            val cookies = CookieStore.cookiesPathForUrl(task.url)
            val qjs = SdmApp.qjsBinaryPath
            if (!qjs.isNullOrBlank()) {
                addOption("--js-runtimes", "quickjs:$qjs")
                addOption("--remote-components", "ejs:github")
            } else if (VideoExtractor.isYouTubeUrl(task.url)) {
                val clients = if (!cookies.isNullOrBlank()) {
                    "tv,web,mweb"
                } else {
                    "ios,android_vr,tv,web"
                }
                addOption("--extractor-args", "youtube:player_client=$clients")
            }
            if (VideoExtractor.isTikTokUrl(task.url) && !tikTokApiHost.isNullOrBlank()) {
                addOption("--extractor-args", "tiktok:api_hostname=$tikTokApiHost")
            }
            if (!task.refererUrl.isNullOrBlank()) {
                addOption("--referer", task.refererUrl)
                addOption("--user-agent", BROWSER_USER_AGENT)
            } else if (VideoExtractor.isTikTokUrl(task.url)) {
                addOption("--referer", "https://www.tiktok.com/")
            }
            if (!cookies.isNullOrBlank()) {
                addOption("--cookies", cookies)
            }
            if (task.formatSelector.isNotBlank() && task.formatSelector != "direct") {
                val safeSelector = when {
                    useExactFormatSelector -> task.formatSelector
                    task.isAudioOnly -> "bestaudio[ext=m4a]/bestaudio/best"
                    task.formatSelector.contains("+") -> "best[ext=mp4]/best"
                    else -> task.formatSelector
                }
                addOption("-f", safeSelector)
            }
            addOption("-o", File(workDir, "%(title).240B.%(ext)s").absolutePath)

            if (!VideoExtractor.isTikTokUrl(task.url) && !VideoExtractor.isFacebookUrl(task.url)) {
                // TikTok & Facebook CDNs can reject 16-32 parallel aria2c connections with 403;
                // use yt-dlp's native downloader on fallback for maximum reliability.
                addOption("--downloader", "aria2c")
                addOption("--downloader-args", ariaArgs)
            }

            if (!task.isAudioOnly) {
                addOption("-S", "res,fps,vcodec:h264,vcodec:h265,vcodec:vp9,acodec:aac,ext:mp4:m4a")
            }
        }

        val clipDurationSec = if (task.hasClipRange) {
            (task.clipEndSec!! - task.clipStartSec!!).coerceAtLeast(1L).toFloat()
        } else {
            null
        }
        var maxMappedProgress = maxOf(progressStart, task.progress.coerceIn(0f, progressEnd))
        YoutubeDL.getInstance().execute(request, task.id) { progress, etaInSeconds, line ->
            if (pausedByUser.contains(task.id)) return@execute
            val ffmpegPct = if (clipDurationSec != null) {
                extractFfmpegTimeSec(line)?.let { sec -> (sec / clipDurationSec * 100f).coerceIn(0f, 99f) }
            } else {
                null
            }
            val rawPct = when {
                progress >= 0f -> progress
                else -> extractPercent(line) ?: ffmpegPct
            }
            if (rawPct != null) {
                val frac = (rawPct / 100f).coerceIn(0f, 1f)
                val mapped = (progressStart + frac * (progressEnd - progressStart)).coerceIn(0f, 0.99f)
                if (mapped > maxMappedProgress) {
                    maxMappedProgress = mapped
                }
            }
            val displayPct = (maxMappedProgress * 100f).toInt().coerceIn(0, 99)
            val isMerging = line.contains("[Merger]", ignoreCase = true) ||
                line.contains("[ExtractAudio]", ignoreCase = true) ||
                line.contains("[VideoRemuxer]", ignoreCase = true)
            val (speedText, speedBps) = extractSpeed(line)
            val eta = if (etaInSeconds > 0) "${etaInSeconds}s" else extractEta(line)

            DownloadRepository.update(task.id) {
                it.copy(
                    status = if (isMerging) DownloadStatus.MERGING else DownloadStatus.DOWNLOADING,
                    progress = maxMappedProgress,
                    speedBps = if (isMerging) 0L else speedBps,
                    speedText = if (isMerging) "" else speedText.ifBlank { it.speedText },
                    etaText = if (isMerging) "" else eta.ifBlank { it.etaText }
                )
            }
            val liveTask = DownloadRepository.get(task.id)
            val liveTitle = liveTask?.title ?: task.title
            val liveSpeed = if (isMerging) "" else speedText.ifBlank { liveTask?.speedText.orEmpty() }
            val liveEta = if (isMerging) "" else eta.ifBlank { liveTask?.etaText.orEmpty() }
            updateNotificationThrottled(
                taskId = task.id,
                title = liveTitle,
                percent = displayPct,
                speed = liveSpeed,
                eta = liveEta,
                isMerging = isMerging,
                stageLabel = stageLabel
            )
        }

        if (pausedByUser.contains(task.id)) {
            throw CancellationException("Paused by user")
        }

        return workDir.listFiles()
            ?.filter {
                it.isFile &&
                    !it.name.endsWith(".part") &&
                    !it.name.endsWith(".aria2") &&
                    !it.name.endsWith(".info.json") &&
                    it.name != "done_chunks.txt"
            }
            ?.maxByOrNull { it.length() }
            ?: error("Output file not found after download")
    }

    private inner class ProgressTracker(
        private val taskId: String,
        private val fallbackTitle: String,
        private val downloaded: AtomicLong,
        private val totalBytes: AtomicLong
    ) {
        private val lastReportMs = AtomicLong(System.currentTimeMillis())
        private val lastReportBytes = AtomicLong(0L)
        @Volatile
        private var smoothedBps = 0.0
        @Volatile
        private var maxReportedProgress = 0f

        fun report() {
            val now = System.currentTimeMillis()
            val prevMs = lastReportMs.get()
            val dtMs = now - prevMs
            if (dtMs < 250L) return
            if (!lastReportMs.compareAndSet(prevMs, now)) return

            val done = downloaded.get()
            val deltaBytes = (done - lastReportBytes.getAndSet(done)).coerceAtLeast(0L)
            val instantBps = (deltaBytes * 1000.0) / dtMs.coerceAtLeast(1L)
            smoothedBps = if (smoothedBps == 0.0) instantBps else (0.35 * instantBps + 0.65 * smoothedBps)

            val bps = smoothedBps.toLong()
            val speed = if (bps > 0) "${formatBytes(bps)}/s" else ""
            val total = totalBytes.get()
            val rawProgress = if (total > 0L) (done.toFloat() / total.toFloat()).coerceIn(0f, 0.99f) else 0f
            val progress = maxOf(maxReportedProgress, rawProgress)
            maxReportedProgress = progress
            val eta = if (total > 0L && bps > 0L) "${((total - done) / bps).coerceAtLeast(0L)}s" else ""
            DownloadRepository.update(taskId) {
                it.copy(
                    status = DownloadStatus.DOWNLOADING,
                    progress = progress,
                    speedBps = bps,
                    speedText = speed,
                    etaText = eta
                )
            }
            val liveTitle = DownloadRepository.get(taskId)?.title ?: fallbackTitle
            updateNotificationThrottled(
                taskId = taskId,
                title = liveTitle,
                percent = (progress * 100).toInt(),
                speed = speed,
                eta = eta,
                isMerging = false
            )
        }
    }

    private data class HttpProbeResult(
        val finalUrl: String,
        val totalBytes: Long,
        val acceptRanges: Boolean
    )

    private fun probeHttpResource(url: String, refererUrl: String?, webCookie: String?): HttpProbeResult {
        var finalUrl = url
        var totalBytes = -1L
        var acceptRanges = false

        // Single-RTT GET Range: bytes=0-0 simultaneously probes exact total length, Range support,
        // final redirect URL, AND warms the persistent Keep-Alive TLS socket for worker #1.
        val ua = userAgentForUrl(url)
        val effReferer = effectiveRefererForUrl(url, refererUrl)
        runCatching {
            val conn = (URL(url).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                instanceFollowRedirects = true
                connectTimeout = 6_000
                readTimeout = 6_000
                setRequestProperty("User-Agent", ua)
                setRequestProperty("Accept-Encoding", "identity")
                setRequestProperty("Connection", "keep-alive")
                setRequestProperty("Range", "bytes=0-0")
                if (!effReferer.isNullOrBlank()) setRequestProperty("Referer", effReferer)
                if (!webCookie.isNullOrBlank() && !isGoogleVideoUrl(url)) setRequestProperty("Cookie", webCookie)
            }
            val code = conn.responseCode
            finalUrl = conn.url?.toString() ?: url
            if (code == HttpURLConnection.HTTP_PARTIAL) {
                acceptRanges = true
                val cr = conn.getHeaderField("Content-Range")
                if (!cr.isNullOrBlank() && cr.contains('/')) {
                    cr.substringAfter('/').trim().toLongOrNull()?.takeIf { it > 0L }?.let { totalBytes = it }
                }
            } else if (code in 200..299) {
                totalBytes = conn.contentLengthLong
                acceptRanges = conn.getHeaderField("Accept-Ranges")?.contains("bytes", ignoreCase = true) == true
            }
            // Drain the 1 byte and close cleanly to return the warm TLS socket to Keep-Alive pool
            runCatching {
                conn.inputStream?.use { it.read() }
            }
        }

        return HttpProbeResult(finalUrl, totalBytes, acceptRanges)
    }

    /**
     * Full-bandwidth resumable work-stealing HTTP range downloader (4-32 parallel workers).
     * - Reuses persistent HTTP/TLS Keep-Alive sockets (never disconnects healthy sockets).
     * - Uses lock-free positional FileChannel.write() to avoid per-chunk open/close overhead.
     * - Persists completed chunk indices in chunkLog so Pause -> Resume is instant.
     */
    private suspend fun downloadHttpFileResumable(
        url: String,
        outFile: File,
        chunkLog: File,
        workers: Int,
        refererUrl: String?,
        downloadedCounter: AtomicLong,
        totalCounter: AtomicLong,
        precomputedProbe: HttpProbeResult? = null,
        onProgress: () -> Unit
    ): File {
        val webCookie = runCatching { CookieManager.getInstance().getCookie(url) }.getOrNull()
        val probe = precomputedProbe ?: probeHttpResource(url, refererUrl, webCookie)
        val totalBytes = probe.totalBytes
        val acceptRanges = probe.acceptRanges
        val finalUrl = probe.finalUrl

        if (precomputedProbe == null && totalBytes > 0L) {
            totalCounter.addAndGet(totalBytes)
        }

        if (acceptRanges && totalBytes >= 512L * 1024L) {
            val isYtCdn = isGoogleVideoUrl(finalUrl)
            val chunkUa = userAgentForUrl(finalUrl)
            val chunkReferer = effectiveRefererForUrl(finalUrl, refererUrl)
            // Dynamic work-stealing chunk sizing: larger 8MB chunks on YouTube CDN prevent rate-limit 403s
            val chunkSize = if (isYtCdn) {
                (totalBytes / (workers.toLong() * 2L)).coerceIn(2L * 1024L * 1024L, 8L * 1024L * 1024L)
            } else {
                (totalBytes / (workers.toLong() * 2L)).coerceIn(512L * 1024L, 4L * 1024L * 1024L)
            }
            val alreadyDone = if (outFile.exists() && outFile.length() == totalBytes && chunkLog.exists()) {
                chunkLog.readLines().mapNotNull { it.toIntOrNull() }.toMutableSet()
            } else {
                chunkLog.delete()
                RandomAccessFile(outFile, "rw").use { it.setLength(totalBytes) }
                mutableSetOf()
            }

            val queue = ConcurrentLinkedQueue<Triple<Int, Long, Long>>()
            var pos = 0L
            var idx = 0
            var restoredBytes = 0L
            while (pos < totalBytes) {
                val end = (pos + chunkSize - 1).coerceAtMost(totalBytes - 1)
                if (idx in alreadyDone) {
                    restoredBytes += (end - pos + 1)
                } else {
                    queue.add(Triple(idx, pos, end))
                }
                pos = end + 1
                idx++
            }
            if (restoredBytes > 0L) {
                downloadedCounter.addAndGet(restoredBytes)
                onProgress()
            }

            if (queue.isEmpty()) return outFile

            val actualWorkers = workers.coerceAtMost(queue.size.coerceAtLeast(1))
            val logLock = Any()
            RandomAccessFile(outFile, "rw").use { sharedRaf ->
                val channel = sharedRaf.channel
                coroutineScope {
                    (0 until actualWorkers).map {
                        async(Dispatchers.IO) {
                            val buf = ByteArray(256 * 1024)
                            while (isActive) {
                                val (chunkIdx, start, end) = queue.poll() ?: break
                                var attempt = 0
                                var offset = start
                                while (offset <= end && isActive) {
                                    val conn = (URL(finalUrl).openConnection() as HttpURLConnection).apply {
                                        instanceFollowRedirects = true
                                        connectTimeout = 10_000
                                        readTimeout = 12_000
                                        setRequestProperty("User-Agent", chunkUa)
                                        setRequestProperty("Accept-Encoding", "identity")
                                        setRequestProperty("Connection", "keep-alive")
                                        setRequestProperty("Range", "bytes=$offset-$end")
                                        if (!chunkReferer.isNullOrBlank()) setRequestProperty("Referer", chunkReferer)
                                        if (!webCookie.isNullOrBlank() && !isYtCdn) setRequestProperty("Cookie", webCookie)
                                    }
                                    var cleanClose = false
                                    var bytesThisAttempt = 0L
                                    try {
                                        val code = conn.responseCode
                                        // If the very last chunk hits 416 Range Not Satisfiable, file already reached EOF cleanly
                                        if (code == 416 && end >= totalBytes - 1) {
                                            offset = end + 1
                                            cleanClose = true
                                            break
                                        }
                                        val validCode = code == HttpURLConnection.HTTP_PARTIAL ||
                                            (offset == 0L && code == HttpURLConnection.HTTP_OK)
                                        if (!validCode) {
                                            error("HTTP $code for range $offset-$end")
                                        }
                                        conn.inputStream.use { input ->
                                            while (offset <= end && isActive) {
                                                val maxRead = minOf(buf.size.toLong(), end - offset + 1).toInt()
                                                val read = input.read(buf, 0, maxRead)
                                                if (read == -1) break
                                                val bb = ByteBuffer.wrap(buf, 0, read)
                                                var writePos = offset
                                                while (bb.hasRemaining()) {
                                                    writePos += channel.write(bb, writePos)
                                                }
                                                offset += read
                                                bytesThisAttempt += read
                                                downloadedCounter.addAndGet(read.toLong())
                                                onProgress()
                                            }
                                            cleanClose = offset > end
                                        }
                                        // Guard against infinite loop at 99% if server closes early at EOF
                                        if (offset <= end) {
                                            if (bytesThisAttempt == 0L) {
                                                attempt++
                                                if (attempt >= 3) {
                                                    if (end >= totalBytes - 1 && (end - offset) < 64L * 1024L) {
                                                        // Server's actual stream was slightly shorter than Content-Length
                                                        offset = end + 1
                                                        break
                                                    }
                                                    error("Early EOF at $offset/$end")
                                                }
                                                kotlinx.coroutines.delay(250L * attempt)
                                            }
                                        }
                                    } catch (e: CancellationException) {
                                        conn.disconnect()
                                        throw e
                                    } catch (e: Exception) {
                                        conn.disconnect()
                                        attempt++
                                        if (attempt >= 4) throw e
                                        kotlinx.coroutines.delay(250L * attempt)
                                    } finally {
                                        // Only disconnect on incomplete/error; closing inputStream cleanly
                                        // returns the warm TCP/TLS socket to Android's Keep-Alive pool.
                                        if (!cleanClose) {
                                            runCatching { conn.disconnect() }
                                        }
                                    }
                                }
                                if (offset > end) {
                                    synchronized(logLock) {
                                        chunkLog.appendText("$chunkIdx\n")
                                    }
                                }
                            }
                        }
                    }.awaitAll()
                }
            }
        } else {
            val existingLen = if (acceptRanges && outFile.exists()) outFile.length() else 0L
            val singleUa = userAgentForUrl(finalUrl)
            val singleReferer = effectiveRefererForUrl(finalUrl, refererUrl)
            val conn = (URL(finalUrl).openConnection() as HttpURLConnection).apply {
                instanceFollowRedirects = true
                connectTimeout = 15_000
                readTimeout = 30_000
                setRequestProperty("User-Agent", singleUa)
                setRequestProperty("Accept-Encoding", "identity")
                if (!singleReferer.isNullOrBlank()) setRequestProperty("Referer", singleReferer)
                if (!webCookie.isNullOrBlank() && !isGoogleVideoUrl(finalUrl)) setRequestProperty("Cookie", webCookie)
                if (existingLen > 0L) setRequestProperty("Range", "bytes=$existingLen-")
            }
            try {
                val code = conn.responseCode
                if (code !in 200..299) error("HTTP $code")
                val append = existingLen > 0L && code == HttpURLConnection.HTTP_PARTIAL
                if (append) {
                    downloadedCounter.addAndGet(existingLen)
                    onProgress()
                }
                conn.inputStream.use { input ->
                    FileOutputStream(outFile, append).use { output ->
                        val buf = ByteArray(256 * 1024)
                        while (true) {
                            val read = input.read(buf)
                            if (read == -1) break
                            output.write(buf, 0, read)
                            downloadedCounter.addAndGet(read.toLong())
                            onProgress()
                        }
                    }
                }
            } finally {
                conn.disconnect()
            }
        }
        return outFile
    }

    private suspend fun downloadDirectResumable(task: DownloadTask, workDir: File): File {
        val fileName = task.directFileName?.takeIf { it.isNotBlank() } ?: task.title
        val outFile = File(workDir, fileName)
        val chunkLog = File(workDir, "done_chunks.txt")
        val workers = StoragePreferences.connections.value.coerceIn(4, 32)
        val downloaded = AtomicLong(0L)
        val totalKnown = AtomicLong(0L)
        val tracker = ProgressTracker(task.id, task.title, downloaded, totalKnown)
        return downloadHttpFileResumable(
            url = task.url,
            outFile = outFile,
            chunkLog = chunkLog,
            workers = workers,
            refererUrl = task.refererUrl,
            downloadedCounter = downloaded,
            totalCounter = totalKnown,
            onProgress = { tracker.report() }
        )
    }

    private fun cleanErrorMessage(raw: String?): String {
        if (raw.isNullOrBlank()) return "Download failed"
        val errorLine = raw.lineSequence()
            .map { it.trim() }
            .firstOrNull { it.startsWith("ERROR:", ignoreCase = true) }
        return (errorLine ?: raw.lineSequence().lastOrNull { it.isNotBlank() } ?: "Download failed")
            .removePrefix("ERROR:")
            .trim()
    }

    private fun extractPercent(line: String): Float? {
        val m = PERCENT_REGEX.find(line) ?: return null
        return (m.groupValues[1].ifBlank { m.groupValues[2] }).toFloatOrNull()
    }

    private fun extractFfmpegTimeSec(line: String): Float? {
        val m = FFMPEG_TIME_REGEX.find(line) ?: return null
        val h = m.groupValues[1].toIntOrNull() ?: return null
        val min = m.groupValues[2].toIntOrNull() ?: return null
        val sec = m.groupValues[3].toIntOrNull() ?: return null
        val frac = m.groupValues[4].takeIf { it.isNotEmpty() }?.let { "0.$it".toFloatOrNull() } ?: 0f
        return h * 3600f + min * 60f + sec + frac
    }

    private fun extractEta(line: String): String {
        val m = ETA_REGEX.find(line) ?: return ""
        return m.groupValues[1]
    }

    private fun extractSpeed(line: String): Pair<String, Long> {
        // Matches both aria2c ("DL:14.2MiB", "DL:850KiB") and yt-dlp ("14.2MiB/s", "850KB/s")
        val match = ARIA_SPEED_REGEX.find(line) ?: STD_SPEED_REGEX.find(line) ?: return "" to 0L
        val num = match.groupValues[1].toDoubleOrNull() ?: return "" to 0L
        val unit = match.groupValues[2].uppercase()
        val mult = when (unit) {
            "G" -> 1024.0 * 1024.0 * 1024.0
            "M" -> 1024.0 * 1024.0
            "K" -> 1024.0
            else -> 1.0
        }
        val bps = (num * mult).toLong()
        val formatted = if (bps > 0L) "${formatBytes(bps)}/s" else ""
        return formatted to bps
    }

    private fun buildProgressNotification(
        taskId: String,
        title: String,
        percent: Int,
        speed: String,
        eta: String,
        isMerging: Boolean,
        stageLabel: String? = null
    ): Notification {
        val openIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val pauseIntent = PendingIntent.getService(
            this,
            taskId.hashCode(),
            Intent(this, DownloadService::class.java).apply {
                action = ACTION_PAUSE
                putExtra(EXTRA_TASK_ID, taskId)
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val statusLine = when {
            isMerging -> stageLabel ?: "Merging audio & video…"
            percent <= 0 && speed.isBlank() -> stageLabel ?: "Preparing download…"
            else -> listOf(stageLabel.orEmpty(), "$percent%", speed, if (eta.isNotBlank()) "ETA $eta" else "")
                .filter { it.isNotBlank() }
                .joinToString(" · ")
        }
        val subHeader = when {
            isMerging -> if (stageLabel?.contains("Saving", ignoreCase = true) == true) "Saving" else "Merging"
            percent <= 0 -> "Starting"
            speed.isNotBlank() -> "$percent% · $speed"
            else -> "$percent%"
        }
        return NotificationCompat.Builder(this, SdmApp.CHANNEL_DOWNLOADS)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle(title)
            .setContentText(statusLine)
            .setSubText(subHeader)
            .setProgress(100, percent.coerceIn(0, 100), isMerging || percent <= 0)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setCategory(NotificationCompat.CATEGORY_PROGRESS)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .setContentIntent(openIntent)
            .addAction(android.R.drawable.ic_media_pause, "Pause", pauseIntent)
            .build()
    }

    private fun updateNotificationThrottled(
        taskId: String,
        title: String,
        percent: Int,
        speed: String,
        eta: String,
        isMerging: Boolean,
        stageLabel: String? = null
    ) {
        val now = System.currentTimeMillis()
        val prevMs = lastNotifMs.get()
        val prevPct = lastNotifPct.get()
        if (!isMerging && percent == prevPct && now - prevMs < 400L) return
        if (!isMerging && now - prevMs < 350L && percent < 100) return
        lastNotifMs.set(now)
        lastNotifPct.set(percent)
        val nm = getSystemService(NotificationManager::class.java)
        nm.notify(FOREGROUND_ID, buildProgressNotification(taskId, title, percent, speed, eta, isMerging, stageLabel))
    }

    private fun showCompletedNotification(
        title: String,
        savedPath: String,
        contentUri: String?,
        mimeHint: String?
    ) {
        val nm = getSystemService(NotificationManager::class.java)
        val targetIntent = if (!contentUri.isNullOrBlank()) {
            Intent(Intent.ACTION_VIEW).apply {
                val mime = mimeHint ?: StoragePreferences.guessMimeType(savedPath)
                setDataAndType(Uri.parse(contentUri), mime)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        } else {
            Intent(this, MainActivity::class.java)
        }
        val openIntent = PendingIntent.getActivity(
            this,
            title.hashCode(),
            targetIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notif = NotificationCompat.Builder(this, SdmApp.CHANNEL_COMPLETED)
            .setSmallIcon(android.R.drawable.stat_sys_download_done)
            .setContentTitle("Downloaded: $title")
            .setContentText("Tap to open · $savedPath")
            .setAutoCancel(true)
            .setContentIntent(openIntent)
            .build()
        nm.notify(title.hashCode(), notif)
    }

    override fun onDestroy() {
        releasePerformanceLocks()
        serviceScope.cancel()
        super.onDestroy()
    }

    companion object {
        private const val TAG = "DownloadService"
        private const val USER_AGENT = "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36"
        private const val BROWSER_USER_AGENT =
            "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Mobile Safari/537.36"
        private const val FOREGROUND_ID = 1001
        private val PERCENT_REGEX = Regex("\\((\\d{1,3})%\\)|(\\d{1,3}(?:\\.\\d+)?)%")
        private val FFMPEG_TIME_REGEX = Regex("time=(\\d{2}):(\\d{2}):(\\d{2})(?:\\.(\\d+))?")
        private val ETA_REGEX = Regex("ETA(?:\\s|:)+([0-9][0-9hms\\:]*)", RegexOption.IGNORE_CASE)
        private val ARIA_SPEED_REGEX = Regex("DL:([0-9.]+)\\s*([KMG])?i?B(?:/s)?", RegexOption.IGNORE_CASE)
        private val STD_SPEED_REGEX = Regex("([0-9.]+)\\s*([KMG])?i?B/s", RegexOption.IGNORE_CASE)
        private const val ACTION_START = "com.sdm.mobile.action.START"
        private const val ACTION_PAUSE = "com.sdm.mobile.action.PAUSE"
        private const val ACTION_RESUME = "com.sdm.mobile.action.RESUME"
        private const val ACTION_REDOWNLOAD = "com.sdm.mobile.action.REDOWNLOAD"
        private const val ACTION_PAUSE_ALL = "com.sdm.mobile.action.PAUSE_ALL"
        private const val ACTION_RESUME_ALL = "com.sdm.mobile.action.RESUME_ALL"
        private const val ACTION_CANCEL = "com.sdm.mobile.action.CANCEL"
        private const val EXTRA_TASK_ID = "task_id"

        fun enqueue(context: Context, task: DownloadTask) {
            DownloadRepository.add(task)
            val intent = Intent(context, DownloadService::class.java).apply {
                action = ACTION_START
                putExtra(EXTRA_TASK_ID, task.id)
            }
            ContextCompat.startForegroundService(context, intent)
        }

        fun enqueueBatch(context: Context, tasks: List<DownloadTask>) {
            // Enqueue in reverse so the first playlist item appears at the top
            tasks.asReversed().forEach { enqueue(context, it) }
        }

        fun pause(context: Context, taskId: String) {
            val intent = Intent(context, DownloadService::class.java).apply {
                action = ACTION_PAUSE
                putExtra(EXTRA_TASK_ID, taskId)
            }
            context.startService(intent)
        }

        fun resume(context: Context, taskId: String) {
            val intent = Intent(context, DownloadService::class.java).apply {
                action = ACTION_RESUME
                putExtra(EXTRA_TASK_ID, taskId)
            }
            ContextCompat.startForegroundService(context, intent)
        }

        fun redownload(context: Context, taskId: String) {
            val intent = Intent(context, DownloadService::class.java).apply {
                action = ACTION_REDOWNLOAD
                putExtra(EXTRA_TASK_ID, taskId)
            }
            ContextCompat.startForegroundService(context, intent)
        }

        fun pauseAll(context: Context) {
            val intent = Intent(context, DownloadService::class.java).apply {
                action = ACTION_PAUSE_ALL
            }
            context.startService(intent)
        }

        fun resumeAll(context: Context) {
            val intent = Intent(context, DownloadService::class.java).apply {
                action = ACTION_RESUME_ALL
            }
            ContextCompat.startForegroundService(context, intent)
        }

        fun cancel(context: Context, taskId: String) {
            val intent = Intent(context, DownloadService::class.java).apply {
                action = ACTION_CANCEL
                putExtra(EXTRA_TASK_ID, taskId)
            }
            context.startService(intent)
        }
    }
}
