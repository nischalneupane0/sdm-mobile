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
import java.io.RandomAccessFile
import java.net.HttpURLConnection
import java.net.URL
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

                    val downloadedFile = if (task.isDirectFile && !task.hasClipRange) {
                        downloadDirectResumable(task, workDir)
                    } else {
                        downloadWithYtDlp(task, workDir)
                    }

                    val latestTask = DownloadRepository.get(task.id) ?: task
                    val saved = StoragePreferences.saveToDefaultStorage(
                        this@DownloadService,
                        downloadedFile,
                        latestTask.mimeType,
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
        val cachedInfoJson = workDir.listFiles()
            ?.firstOrNull { it.isFile && it.name.endsWith(".info.json") && System.currentTimeMillis() - it.lastModified() < 2L * 60L * 60L * 1000L }

        if (cachedInfoJson != null) {
            // Fast resume path: load cached info.json to skip webpage scraping & QuickJS completely (~0.5s resume)
            val fastResult = runCatching { executeYtDlpAttempt(task, workDir, loadInfoJson = cachedInfoJson) }
            if (fastResult.isSuccess) return fastResult.getOrThrow()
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
                if (attempt.isSuccess) return attempt.getOrThrow()
                lastError = attempt.exceptionOrNull()
                if (pausedByUser.contains(task.id)) throw CancellationException("Paused by user")
            }
            throw lastError ?: IllegalStateException("TikTok download failed")
        }

        return executeYtDlpAttempt(task, workDir, loadInfoJson = null)
    }

    private fun executeYtDlpAttempt(
        task: DownloadTask,
        workDir: File,
        loadInfoJson: File?,
        forceIpv4: Boolean = true,
        tikTokApiHost: String? = null
    ): File {
        val conns = StoragePreferences.connections.value.coerceIn(4, 32)
        val ariaPerServer = conns.coerceAtMost(16)
        val ariaArgs = "aria2c:-x $ariaPerServer -s $conns -k 1M --continue=true " +
            "--always-resume=true --allow-overwrite=true --auto-save-interval=1 " +
            "--file-allocation=none --disk-cache=32M --disable-ipv6=true " +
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
            addOption("--buffer-size", "256K")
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
                addOption("-f", task.formatSelector)
            }
            addOption("-o", File(workDir, "%(title).120B.%(ext)s").absolutePath)

            if (task.hasClipRange) {
                val startStr = formatYtDlpTimestamp(task.clipStartSec!!)
                val endStr = formatYtDlpTimestamp(task.clipEndSec!!)
                // Use yt-dlp's built-in ffmpeg section downloader (aria2c does not support time-range clipping)
                addOption("--download-sections", "*$startStr-$endStr")
            } else if (!VideoExtractor.isTikTokUrl(task.url)) {
                // TikTok CDNs often reject 16-32 parallel aria2c connections with 403; use yt-dlp's native downloader for TikTok
                addOption("--downloader", "aria2c")
                addOption("--downloader-args", ariaArgs)
            }

            if (task.isAudioOnly) {
                addOption("-x")
                addOption("--audio-format", "mp3")
                addOption("--audio-quality", "0")
            } else {
                // Always prioritize MAXIMUM resolution & fps first, then hardware-friendly codecs
                // (H.264/H.265/VP9 + AAC) and instant-seek MP4 muxing.
                addOption("-S", "res,fps,vcodec:h264,vcodec:h265,vcodec:vp9,acodec:aac,ext:mp4:m4a")
                addOption("--merge-output-format", "mp4")
                addOption("--remux-video", "mp4")
                addOption(
                    "--postprocessor-args",
                    "Merger+ffmpeg_i:-fflags +genpts"
                )
                addOption(
                    "--postprocessor-args",
                    "Merger+ffmpeg_o:-movflags +faststart -avoid_negative_ts make_zero -max_interleave_delta 0"
                )
                addOption(
                    "--postprocessor-args",
                    "VideoRemuxer+ffmpeg_o:-movflags +faststart -avoid_negative_ts make_zero -max_interleave_delta 0"
                )
            }
        }

        val clipDurationSec = if (task.hasClipRange) {
            (task.clipEndSec!! - task.clipStartSec!!).coerceAtLeast(1L).toFloat()
        } else {
            null
        }
        var lastKnownPct = (task.progress * 100f).coerceIn(0f, 100f)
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
            val pct = (rawPct ?: lastKnownPct).coerceIn(0f, 100f)
            if (rawPct != null) lastKnownPct = pct
            val isMerging = line.contains("[Merger]", ignoreCase = true) ||
                line.contains("[ExtractAudio]", ignoreCase = true) ||
                line.contains("[VideoRemuxer]", ignoreCase = true)
            val (speedText, speedBps) = extractSpeed(line)
            val eta = if (etaInSeconds > 0) "${etaInSeconds}s" else extractEta(line)

            DownloadRepository.update(task.id) {
                it.copy(
                    status = if (isMerging) DownloadStatus.MERGING else DownloadStatus.DOWNLOADING,
                    progress = pct / 100f,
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
                percent = pct.toInt(),
                speed = liveSpeed,
                eta = liveEta,
                isMerging = isMerging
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

    /**
     * Full-bandwidth resumable work-stealing HTTP range downloader (16-32 parallel workers).
     * Persists completed chunk indices in done_chunks.txt so Pause -> Resume continues
     * immediately without re-downloading finished chunks.
     */
    private suspend fun downloadDirectResumable(task: DownloadTask, workDir: File): File {
        val fileName = task.directFileName?.takeIf { it.isNotBlank() } ?: task.title
        val outFile = File(workDir, fileName)
        val chunkLog = File(workDir, "done_chunks.txt")
        val workers = StoragePreferences.connections.value.coerceIn(4, 32)

        val webCookie = runCatching { CookieManager.getInstance().getCookie(task.url) }.getOrNull()
        val probe = (URL(task.url).openConnection() as HttpURLConnection).apply {
            requestMethod = "HEAD"
            instanceFollowRedirects = true
            connectTimeout = 10_000
            readTimeout = 10_000
            setRequestProperty("User-Agent", BROWSER_USER_AGENT)
            if (!task.refererUrl.isNullOrBlank()) setRequestProperty("Referer", task.refererUrl)
            if (!webCookie.isNullOrBlank()) setRequestProperty("Cookie", webCookie)
        }
        val totalBytes = probe.contentLengthLong
        val acceptRanges = probe.getHeaderField("Accept-Ranges")?.contains("bytes", ignoreCase = true) == true
        val finalUrl = probe.url?.toString() ?: task.url
        probe.disconnect()

        val downloaded = AtomicLong(0L)
        val lastReportMs = AtomicLong(System.currentTimeMillis())
        val lastReportBytes = AtomicLong(0L)
        var smoothedBps = 0.0

        fun reportProgress() {
            val now = System.currentTimeMillis()
            val prevMs = lastReportMs.get()
            val dtMs = now - prevMs
            if (dtMs < 250) return
            if (!lastReportMs.compareAndSet(prevMs, now)) return

            val done = downloaded.get()
            val deltaBytes = (done - lastReportBytes.getAndSet(done)).coerceAtLeast(0L)
            val instantBps = (deltaBytes * 1000.0) / dtMs.coerceAtLeast(1L)
            smoothedBps = if (smoothedBps == 0.0) instantBps else (0.35 * instantBps + 0.65 * smoothedBps)

            val bps = smoothedBps.toLong()
            val speed = if (bps > 0) "${formatBytes(bps)}/s" else ""
            val progress = if (totalBytes > 0) (done.toFloat() / totalBytes).coerceIn(0f, 1f) else 0f
            val eta = if (totalBytes > 0 && bps > 0) "${((totalBytes - done) / bps).coerceAtLeast(0)}s" else ""
            DownloadRepository.update(task.id) {
                it.copy(
                    status = DownloadStatus.DOWNLOADING,
                    progress = progress,
                    speedBps = bps,
                    speedText = speed,
                    etaText = eta
                )
            }
            val liveTitle = DownloadRepository.get(task.id)?.title ?: task.title
            updateNotificationThrottled(
                taskId = task.id,
                title = liveTitle,
                percent = (progress * 100).toInt(),
                speed = speed,
                eta = eta,
                isMerging = false
            )
        }

        if (acceptRanges && totalBytes >= 512L * 1024L) {
            // Larger chunks (2 MB / 4 MB) reduce per-chunk HTTP overhead on fast Wi-Fi/5G while staying resumable
            val chunkSize = when {
                totalBytes >= 100L * 1024L * 1024L -> 4L * 1024L * 1024L
                totalBytes >= 16L * 1024L * 1024L -> 2L * 1024L * 1024L
                else -> 1024L * 1024L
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
            downloaded.set(restoredBytes)
            lastReportBytes.set(restoredBytes)

            val actualWorkers = workers.coerceAtMost(queue.size.coerceAtLeast(1))
            val logLock = Any()
            coroutineScope {
                (0 until actualWorkers).map {
                    async(Dispatchers.IO) {
                        val buf = ByteArray(512 * 1024)
                        while (isActive) {
                            val (chunkIdx, start, end) = queue.poll() ?: break
                            var attempt = 0
                            var offset = start
                            while (offset <= end && isActive) {
                                val conn = (URL(finalUrl).openConnection() as HttpURLConnection).apply {
                                    instanceFollowRedirects = true
                                    connectTimeout = 15_000
                                    readTimeout = 30_000
                                    setRequestProperty("User-Agent", BROWSER_USER_AGENT)
                                    setRequestProperty("Connection", "keep-alive")
                                    setRequestProperty("Range", "bytes=$offset-$end")
                                    if (!task.refererUrl.isNullOrBlank()) setRequestProperty("Referer", task.refererUrl)
                                    if (!webCookie.isNullOrBlank()) setRequestProperty("Cookie", webCookie)
                                }
                                try {
                                    conn.inputStream.use { input ->
                                        RandomAccessFile(outFile, "rw").use { raf ->
                                            raf.seek(offset)
                                            while (offset <= end && isActive) {
                                                val read = input.read(buf)
                                                if (read == -1) break
                                                raf.write(buf, 0, read)
                                                offset += read
                                                downloaded.addAndGet(read.toLong())
                                                reportProgress()
                                            }
                                        }
                                    }
                                } catch (e: CancellationException) {
                                    throw e
                                } catch (e: Exception) {
                                    attempt++
                                    if (attempt >= 4) throw e
                                } finally {
                                    conn.disconnect()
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
        } else {
            val existingLen = if (acceptRanges && outFile.exists()) outFile.length() else 0L
            val conn = (URL(finalUrl).openConnection() as HttpURLConnection).apply {
                instanceFollowRedirects = true
                connectTimeout = 15_000
                readTimeout = 30_000
                setRequestProperty("User-Agent", BROWSER_USER_AGENT)
                if (!task.refererUrl.isNullOrBlank()) setRequestProperty("Referer", task.refererUrl)
                if (!webCookie.isNullOrBlank()) setRequestProperty("Cookie", webCookie)
                if (existingLen > 0L) setRequestProperty("Range", "bytes=$existingLen-")
            }
            try {
                val append = existingLen > 0L && conn.responseCode == HttpURLConnection.HTTP_PARTIAL
                if (append) {
                    downloaded.set(existingLen)
                    lastReportBytes.set(existingLen)
                }
                conn.inputStream.use { input ->
                    java.io.FileOutputStream(outFile, append).use { output ->
                        val buf = ByteArray(256 * 1024)
                        while (true) {
                            val read = input.read(buf)
                            if (read == -1) break
                            output.write(buf, 0, read)
                            downloaded.addAndGet(read.toLong())
                            reportProgress()
                        }
                    }
                }
            } finally {
                conn.disconnect()
            }
        }
        return outFile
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
        isMerging: Boolean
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
            isMerging -> "Merging audio & video…"
            else -> listOf("$percent%", speed, if (eta.isNotBlank()) "ETA $eta" else "")
                .filter { it.isNotBlank() }
                .joinToString(" · ")
        }
        val subHeader = when {
            isMerging -> "Merging"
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
        isMerging: Boolean
    ) {
        val now = System.currentTimeMillis()
        val prevMs = lastNotifMs.get()
        val prevPct = lastNotifPct.get()
        if (!isMerging && percent == prevPct && now - prevMs < 400L) return
        if (!isMerging && now - prevMs < 350L && percent < 100) return
        lastNotifMs.set(now)
        lastNotifPct.set(percent)
        val nm = getSystemService(NotificationManager::class.java)
        nm.notify(FOREGROUND_ID, buildProgressNotification(taskId, title, percent, speed, eta, isMerging))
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
