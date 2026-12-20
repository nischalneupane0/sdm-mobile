package com.sdm.mobile.extract

import android.media.MediaMetadataRetriever
import android.net.Uri
import com.sdm.mobile.SdmApp
import com.sdm.mobile.model.MediaKind
import com.sdm.mobile.model.PlaylistEntry
import com.sdm.mobile.model.VideoInfo
import com.sdm.mobile.model.VideoQuality
import com.sdm.mobile.model.formatBytes
import com.sdm.mobile.storage.CookieStore
import com.yausername.youtubedl_android.YoutubeDL
import com.yausername.youtubedl_android.YoutubeDLRequest
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLDecoder
import java.util.concurrent.ConcurrentHashMap
import java.util.regex.Pattern

object VideoExtractor {

    private data class CachedInfo(val info: VideoInfo, val timestampMs: Long)

    private const val CACHE_TTL_MS = 5L * 60L * 1000L // 5 minutes
    private const val MAX_CACHE_ENTRIES = 24
    private val cacheLock = Any()
    private val inspectCache = object : LinkedHashMap<String, CachedInfo>(32, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, CachedInfo>?): Boolean =
            size > MAX_CACHE_ENTRIES
    }
    private val inFlight = ConcurrentHashMap<String, Deferred<Result<VideoInfo>>>()
    private val prefetchScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private fun cacheKey(url: String, cookiesPath: String?, forcePlaylist: Boolean): String =
        "$url|${cookiesPath.orEmpty()}|$forcePlaylist"

    fun getCached(url: String, cookiesPath: String? = CookieStore.cookiesPathForUrl(url), forcePlaylist: Boolean = false): VideoInfo? {
        val key = cacheKey(url, cookiesPath, forcePlaylist)
        synchronized(cacheLock) {
            val entry = inspectCache[key] ?: return null
            if (System.currentTimeMillis() - entry.timestampMs > CACHE_TTL_MS) {
                inspectCache.remove(key)
                return null
            }
            return entry.info
        }
    }

    /**
     * Warms the inspect cache in the background (e.g. when the user opens a video page in the browser)
     * so tapping Download displays qualities instantaneously.
     */
    fun prefetch(url: String, cookiesPath: String? = CookieStore.cookiesPathForUrl(url)) {
        if (url.isBlank() || (!url.startsWith("http://") && !url.startsWith("https://"))) return
        if (getCached(url, cookiesPath, forcePlaylist = false) != null) return
        val key = cacheKey(url, cookiesPath, forcePlaylist = false)
        if (inFlight.containsKey(key)) return
        prefetchScope.launch {
            runCatching { inspect(url, cookiesPath = cookiesPath, forcePlaylist = false) }
        }
    }

    fun clearCache() {
        synchronized(cacheLock) { inspectCache.clear() }
    }

    private val URL_REGEX = Pattern.compile(
        "(https?://[\\w\\-._~:/?#\\[\\]@!$&'()*+,;=%]+)",
        Pattern.CASE_INSENSITIVE
    )

    private val DIRECT_EXTENSIONS = setOf(
        "apk", "apkm", "xapk", "aab",
        "mp3", "m4a", "flac", "wav", "ogg", "opus", "aac",
        "mp4", "mkv", "webm", "mov", "avi", "m4v",
        "zip", "rar", "7z", "tar", "gz", "xz", "iso",
        "pdf", "doc", "docx", "xls", "xlsx", "ppt", "pptx", "epub", "txt",
        "jpg", "jpeg", "png", "webp", "gif", "svg"
    )

    private val KNOWN_VIDEO_DOMAINS = listOf(
        "youtube.com", "youtu.be", "youtube-nocookie.com",
        "facebook.com", "fb.watch", "fb.com",
        "instagram.com", "tiktok.com",
        "x.com", "twitter.com", "reddit.com", "redd.it",
        "vimeo.com", "dailymotion.com", "twitch.tv", "soundcloud.com"
    )

    private fun isKnownVideoSite(url: String): Boolean {
        val host = runCatching { Uri.parse(url).host?.lowercase().orEmpty() }.getOrDefault("")
        return KNOWN_VIDEO_DOMAINS.any { host == it || host.endsWith(".$it") }
    }

    /**
     * Extracts the first HTTP/HTTPS URL from text shared by Facebook, Instagram,
     * WhatsApp, YouTube, TikTok, X, Chrome, or any app.
     */
    fun extractUrl(sharedText: String?): String? {
        if (sharedText.isNullOrBlank()) return null
        val matcher = URL_REGEX.matcher(sharedText)
        return if (matcher.find()) matcher.group(1)?.trimEnd('.', ',', ')', ']') else null
    }

    /**
     * Universal inspector:
     * 1. Probes with HTTP HEAD to see if the link is a direct downloadable file
     *    (APK, MP3, MP4, ZIP, PDF, image, etc.).
     * 2. Otherwise probes with yt-dlp to extract all available video/audio qualities
     *    from YouTube, Facebook, Instagram, TikTok, SoundCloud, X, and 1000+ websites.
     */
    suspend fun inspect(
        url: String,
        cookiesPath: String? = CookieStore.cookiesPathForUrl(url),
        forcePlaylist: Boolean = false,
        bypassCache: Boolean = false
    ): Result<VideoInfo> {
        val key = cacheKey(url, cookiesPath, forcePlaylist)
        if (!bypassCache) {
            getCached(url, cookiesPath, forcePlaylist)?.let { return Result.success(it) }
            inFlight[key]?.let { existing ->
                return existing.await()
            }
        }

        val deferred = prefetchScope.async {
            inspectUncached(url, cookiesPath, forcePlaylist).also { res ->
                res.getOrNull()?.let { info ->
                    synchronized(cacheLock) {
                        inspectCache[key] = CachedInfo(info, System.currentTimeMillis())
                    }
                }
            }
        }
        val prev = inFlight.putIfAbsent(key, deferred)
        if (prev != null && !bypassCache) {
            deferred.cancel()
            return prev.await()
        }
        return try {
            deferred.await()
        } finally {
            inFlight.remove(key, deferred)
        }
    }

    private suspend fun inspectUncached(
        url: String,
        cookiesPath: String?,
        forcePlaylist: Boolean
    ): Result<VideoInfo> =
        withContext(Dispatchers.IO) {
            runCatching {
                val targetUrl = when {
                    isTikTokUrl(url) -> resolveTikTokUrl(url)
                    isFacebookShareUrl(url) -> resolveRedirectUrl(url)
                    else -> url
                }
                val effectiveCookies = cookiesPath ?: CookieStore.cookiesPathForUrl(targetUrl)

                if (forcePlaylist || isDedicatedPlaylistUrl(targetUrl)) {
                    SdmApp.engineReady.first { it }
                    return@runCatching inspectPlaylist(targetUrl, effectiveCookies)
                }

                // Ultra-fast pure-Kotlin YouTube InnerTube path (~200-400ms, zero Python startup).
                // Automatically falls back to yt-dlp for age-restricted/private/live videos.
                if (isYouTubeUrl(targetUrl)) {
                    val fastYt = YouTubeFastExtractor.inspect(targetUrl)
                    if (fastYt != null) {
                        return@runCatching fastYt
                    }
                }

                // Skip HTTP HEAD direct-file probe on known social/video platforms to save 0.5-1.5s
                if (!isKnownVideoSite(targetUrl)) {
                    val direct = probeDirectFile(targetUrl)
                    if (direct != null) {
                        return@runCatching direct
                    }
                }

                // Wait until SdmApp finishes unpacking embedded yt-dlp/ffmpeg/aria2c.
                SdmApp.engineReady.first { it }

                val ytResult = runCatching { inspectWithYtDlp(targetUrl, effectiveCookies, refererUrl = null, forceIpv4 = true) }
                    .recoverCatching { err ->
                        val msg = err.message.orEmpty()
                        if (msg.contains("No address associated", ignoreCase = true) ||
                            msg.contains("Errno 7", ignoreCase = true) ||
                            msg.contains("TransportError", ignoreCase = true)
                        ) {
                            inspectWithYtDlp(targetUrl, effectiveCookies, refererUrl = null, forceIpv4 = false)
                        } else if (isTikTokUrl(targetUrl)) {
                            // Retry TikTok with alternate mobile API hostnames when default web/API extraction fails
                            runCatching {
                                inspectWithYtDlp(
                                    targetUrl,
                                    effectiveCookies,
                                    refererUrl = "https://www.tiktok.com/",
                                    forceIpv4 = false,
                                    tikTokApiHost = "api16-normal-c-useast1a.tiktokv.com"
                                )
                            }.recoverCatching {
                                inspectWithYtDlp(
                                    targetUrl,
                                    effectiveCookies,
                                    refererUrl = "https://www.tiktok.com/",
                                    forceIpv4 = false,
                                    tikTokApiHost = "api22-normal-c-useast2a.tiktokv.com"
                                )
                            }.getOrThrow()
                        } else {
                            throw err
                        }
                    }
                val ytInfo = ytResult.getOrNull()
                val isGenericFallback = ytInfo != null &&
                    ytInfo.extractor.equals("Generic", ignoreCase = true) &&
                    ytInfo.qualities.none { it.height > 0 }

                if (ytInfo != null && !isGenericFallback) {
                    return@runCatching ytInfo
                }

                // Fallback (or richer upgrade for generic HTML pages): sniff the webpage HTML for
                // <video>, <source>, og:video, .m3u8/.mpd streams, direct .mp4/.webm/.mp3 links, or embedded iframes.
                val sniffed = sniffPageMedia(targetUrl, effectiveCookies)
                if (sniffed != null) {
                    return@runCatching sniffed
                }

                if (ytInfo != null) {
                    return@runCatching ytInfo
                }

                // Re-throw the original yt-dlp error if nothing downloadable was found on the page.
                throw ytResult.exceptionOrNull() ?: IllegalStateException("No downloadable media found on this page")
            }
        }

    private suspend fun inspectWithYtDlp(
        url: String,
        cookiesPath: String?,
        refererUrl: String?,
        forceIpv4: Boolean = true,
        tikTokApiHost: String? = null
    ): VideoInfo {
        val request = YoutubeDLRequest(url).apply {
            addOption("--no-playlist")
            addOption("--no-warnings")
            addOption("--socket-timeout", "10")
            SdmApp.ytDlpCacheDir?.let { addOption("--cache-dir", it) }
            if (forceIpv4) {
                addOption("--force-ipv4")
            }
            val qjs = SdmApp.qjsBinaryPath
            if (!qjs.isNullOrBlank()) {
                addOption("--js-runtimes", "quickjs:$qjs")
                addOption("--remote-components", "ejs:github")
            } else if (isYouTubeUrl(url)) {
                val clients = if (!cookiesPath.isNullOrBlank()) {
                    "tv,web,mweb"
                } else {
                    "ios,android_vr,tv,web"
                }
                addOption("--extractor-args", "youtube:player_client=$clients")
            }
            if (isTikTokUrl(url) && !tikTokApiHost.isNullOrBlank()) {
                addOption("--extractor-args", "tiktok:api_hostname=$tikTokApiHost")
            }
            if (!refererUrl.isNullOrBlank()) {
                addOption("--referer", refererUrl)
            } else if (isTikTokUrl(url)) {
                addOption("--referer", "https://www.tiktok.com/")
            }
            if (!cookiesPath.isNullOrBlank()) {
                addOption("--cookies", cookiesPath)
            }
        }

        val info = YoutubeDL.getInstance().getInfo(request)
        val formats = info.formats.orEmpty()
        val durationSec = info.duration.toLong().coerceAtLeast(0L)

        val audioFormats = formats.filter { it.vcodec == "none" && it.acodec != "none" }
        val bestAacAudioFmt = audioFormats
            .filter {
                val ac = it.acodec?.lowercase().orEmpty()
                val ex = it.ext?.lowercase().orEmpty()
                ex == "m4a" || ac.startsWith("mp4a") || ac.contains("aac")
            }
            .maxByOrNull { it.abr }
        val bestOpusAudioFmt = audioFormats
            .filter {
                val ac = it.acodec?.lowercase().orEmpty()
                val ex = it.ext?.lowercase().orEmpty()
                ex == "webm" || ac.contains("opus") || ac.contains("vorbis")
            }
            .maxByOrNull { it.abr }
        val bestAudioFmt = bestAacAudioFmt ?: audioFormats.maxByOrNull { it.abr }
        val bestAudioDirectUrl = bestAudioFmt?.url?.takeIf { isDirectHttpStream(it) }
        val bestOpusDirectUrl = bestOpusAudioFmt?.url?.takeIf { isDirectHttpStream(it) }

        val chosenByRes = linkedMapOf<Int, com.yausername.youtubedl_android.mapper.VideoFormat>()
        val hasAnyOpusAudio = bestOpusAudioFmt != null
        val hasH264OrProgressive = formats.any { f ->
            val vc = f.vcodec?.lowercase().orEmpty()
            val hasAudio = f.acodec != null && f.acodec != "none"
            val isVp = vc.startsWith("vp9") || vc.startsWith("vp09") || vc.startsWith("vp8")
            val isAv1 = vc.startsWith("av01")
            f.vcodec != "none" && (!isAv1 && (!isVp || hasAudio)) && effectiveResolution(f) > 0
        }
        val hasNonAv1Video = formats.any { f ->
            val vc = f.vcodec?.lowercase().orEmpty()
            f.vcodec != "none" && !vc.startsWith("av01") && effectiveResolution(f) > 0
        }
        val videoFormats = formats
            .filter { f ->
                val isAudioOnly = f.vcodec == "none"
                val isStoryboard = f.ext == "mhtml" || f.formatNote?.contains("storyboard", ignoreCase = true) == true
                if (isAudioOnly || isStoryboard) return@filter false
                val hasValidDim = f.height > 0 || f.width > 0 ||
                    f.formatNote?.contains("hd", ignoreCase = true) == true ||
                    f.formatNote?.contains("sd", ignoreCase = true) == true ||
                    f.formatId.equals("hd", ignoreCase = true) ||
                    f.formatId.equals("sd", ignoreCase = true)
                if (!hasValidDim) return@filter false
                val vc = f.vcodec?.lowercase().orEmpty()
                val hasAudio = f.acodec != null && f.acodec != "none"
                // Android's MediaMuxer cannot mux video-only AV1 reliably (missing av1C / csd-0).
                // Skip video-only AV1 whenever H.264/H.265/VP9/progressive formats exist.
                if (vc.startsWith("av01") && !hasAudio && hasNonAv1Video) return@filter false
                // Only skip VP9+AAC-only if H.264/H.265/progressive formats exist; never drop all videos
                val isVp = vc.startsWith("vp9") || vc.startsWith("vp09") || vc.startsWith("vp8")
                if (isVp && !hasAudio && !hasAnyOpusAudio && hasH264OrProgressive) return@filter false
                true
            }
            .sortedWith(
                compareByDescending<com.yausername.youtubedl_android.mapper.VideoFormat> { effectiveResolution(it) }
                    .thenByDescending { if (isTikTokUrl(url) && !isWatermarkedFormat(it)) 1 else 0 }
                    .thenByDescending { it.fps }
                    .thenByDescending { videoCodecScore(it.vcodec) }
                    .thenByDescending { it.tbr }
            )

        for (f in videoFormats) {
            val res = effectiveResolution(f)
            if (res <= 0 || chosenByRes.containsKey(res)) continue
            chosenByRes[res] = f
        }

        // Fast size estimation: only probe HTTP Content-Length for formats with no size/bitrate metadata (max 800ms)
        val (probedAudioSize, probedVideoSizes) = coroutineScope {
            val audioEst = bestAudioFmt?.let { estimateFormatBytes(it, durationSec, fallbackKbps = null) }
            val audioDeferred = if (audioEst != null) null else async(Dispatchers.IO) {
                bestAudioFmt?.let { probeContentLength(it.url, refererUrl ?: url) }
            }
            val knownVideoSizes = mutableMapOf<Int, Long?>()
            val missingVideoDeferreds = mutableListOf<Deferred<Pair<Int, Long?>>>()
            for ((res, f) in chosenByRes) {
                val est = estimateFormatBytes(f, durationSec, fallbackKbps = null)
                if (est != null) {
                    knownVideoSizes[res] = est
                } else {
                    missingVideoDeferreds += async(Dispatchers.IO) {
                        res to probeContentLength(f.url, refererUrl ?: url)
                    }
                }
            }
            val finalAudio = audioEst ?: audioDeferred?.await()
            missingVideoDeferreds.awaitAll().forEach { (res, sz) -> knownVideoSizes[res] = sz }
            finalAudio to knownVideoSizes
        }
        val bestAudioSize = probedAudioSize
            ?: if (durationSec > 0L) ((128.0 * 1000.0 / 8.0) * durationSec).toLong() else null

        val byRes = linkedMapOf<Int, VideoQuality>()
        for ((res, f) in chosenByRes) {
            val hasAudio = f.acodec != null && f.acodec != "none"
            val rawSize = probedVideoSizes[res]
            val estSize = when {
                rawSize != null && !hasAudio && bestAudioSize != null -> rawSize + bestAudioSize
                else -> rawSize
            }
            // Prefer AAC (m4a) audio for universal HW+SW playback inside MP4, fallback to bestaudio
            val selector = if (hasAudio) {
                if (!f.formatId.isNullOrBlank()) {
                    "${f.formatId}/best[height<=$res]/best"
                } else {
                    "best[height<=$res]/best"
                }
            } else {
                "${f.formatId}+bestaudio[ext=m4a]/${f.formatId}+bestaudio/bv*+ba/b"
            }

            val vcLower = f.vcodec?.lowercase().orEmpty()
            val isWebmVideo = vcLower.startsWith("vp9") || vcLower.startsWith("vp09") || vcLower.startsWith("vp8")
            val directVidUrl = f.url?.takeIf { isDirectHttpStream(it) }
            val pairedAudioUrl = if (!hasAudio && directVidUrl != null) {
                if (isWebmVideo && bestOpusDirectUrl != null) bestOpusDirectUrl else bestAudioDirectUrl
            } else null
            val containerExt = if (isWebmVideo && !hasAudio) "webm" else "mp4"

            val tier = when {
                res >= 2160 -> "4K"
                res >= 1440 -> "2K"
                res >= 1080 -> "Full HD"
                res >= 720 -> "HD"
                else -> "SD"
            }
            val fpsPart = if (f.fps >= 48) " ${f.fps}fps" else ""
            val codecTag = videoCodecLabel(f.vcodec)
            val sizePart = formatBytes(estSize).takeIf { it.isNotEmpty() }?.let { "~$it" } ?: ""

            byRes[res] = VideoQuality(
                id = "${res}p",
                formatSelector = selector,
                label = "${res}p$fpsPart ($tier)",
                detail = listOf(containerExt.uppercase(), codecTag, sizePart)
                    .filter { it.isNotBlank() }
                    .joinToString(" · "),
                height = res,
                ext = containerExt,
                fileSizeBytes = estSize,
                directUrl = directVidUrl,
                audioUrl = pairedAudioUrl
            )
        }

        val hasAnyVideoTrack = formats.any { f ->
            f.vcodec != "none" && f.ext != "mhtml" && (f.height > 0 || f.width > 0)
        }
        val isAudioOnlySite = byRes.isEmpty() && !hasAnyVideoTrack && formats.any { it.acodec != "none" && it.vcodec == "none" }
        val qualities = mutableListOf<VideoQuality>()
        if (byRes.isNotEmpty()) {
            qualities += byRes.values.sortedByDescending { it.height }
        } else if (!isAudioOnlySite) {
            qualities += VideoQuality(
                id = "best",
                formatSelector = "bv*+ba/b",
                label = "Maximum Available Quality",
                detail = "MP4 · Best Video + Audio",
                height = 0,
                ext = "mp4",
                fileSizeBytes = null
            )
        }

        qualities += VideoQuality(
            id = "audio_m4a",
            formatSelector = "bestaudio[ext=m4a]/bestaudio/best",
            label = "Audio Only (M4A)",
            detail = bestAudioSize?.let { "M4A · ~${formatBytes(it)}" } ?: "M4A",
            height = 0,
            ext = "m4a",
            fileSizeBytes = bestAudioSize,
            isAudioOnly = true,
            directUrl = bestAudioDirectUrl
        )

        val rawTitle = info.title?.trim()
        val resolvedTitle = if (isGenericStreamTitle(rawTitle)) "Untitled" else rawTitle!!
        return VideoInfo(
            url = url,
            title = resolvedTitle,
            extractor = info.extractorKey?.takeIf { it.isNotBlank() } ?: "Web",
            durationSec = info.duration.toLong(),
            thumbnailUrl = info.thumbnail,
            qualities = qualities,
            mediaKind = if (isAudioOnlySite) MediaKind.AUDIO else MediaKind.VIDEO,
            refererUrl = refererUrl,
            hasPlaylistSwitch = hasPlaylistQuery(url)
        )
    }

    fun isDedicatedPlaylistUrl(url: String): Boolean {
        val uri = runCatching { Uri.parse(url) }.getOrNull() ?: return false
        val host = uri.host?.lowercase().orEmpty()
        val path = uri.path?.lowercase().orEmpty()
        val listParam = uri.getQueryParameter("list")
        if ((host.endsWith("youtube.com") || host == "youtu.be") && path.contains("/playlist") && !listParam.isNullOrBlank()) {
            return true
        }
        return path.contains("/sets/") || path.contains("/playlists/")
    }

    private fun hasPlaylistQuery(url: String): Boolean {
        val uri = runCatching { Uri.parse(url) }.getOrNull() ?: return false
        return !uri.getQueryParameter("list").isNullOrBlank()
    }

    private fun inspectPlaylist(url: String, cookiesPath: String?): VideoInfo {
        val request = YoutubeDLRequest(url).apply {
            addOption("--flat-playlist")
            addOption("--dump-single-json")
            addOption("--no-warnings")
            addOption("--playlist-end", "100")
            val qjs = SdmApp.qjsBinaryPath
            if (!qjs.isNullOrBlank()) {
                addOption("--js-runtimes", "quickjs:$qjs")
                addOption("--remote-components", "ejs:github")
            }
            if (!cookiesPath.isNullOrBlank()) {
                addOption("--cookies", cookiesPath)
            }
        }
        val response = YoutubeDL.getInstance().execute(request)
        val jsonLine = response.out.lineSequence().lastOrNull { it.trim().startsWith("{") }
            ?: error("Could not read playlist entries")
        val root = JSONObject(jsonLine)
        val playlistTitle = root.optString("title").takeIf { it.isNotBlank() } ?: "Playlist"
        val extractor = root.optString("extractor_key").takeIf { it.isNotBlank() }
            ?: root.optString("extractor").takeIf { it.isNotBlank() }
            ?: "Playlist"
        val arr = root.optJSONArray("entries")
        val entries = mutableListOf<PlaylistEntry>()
        if (arr != null) {
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val id = obj.optString("id").ifBlank { "item_$i" }
                val rawUrl = obj.optString("url").takeIf { it.isNotBlank() }
                    ?: obj.optString("webpage_url").takeIf { it.isNotBlank() }
                    ?: continue
                val itemUrl = when {
                    rawUrl.startsWith("http://") || rawUrl.startsWith("https://") -> rawUrl
                    isYouTubeUrl(url) -> "https://www.youtube.com/watch?v=$id"
                    else -> rawUrl
                }
                val itemTitle = obj.optString("title").takeIf { it.isNotBlank() && it != "[Deleted video]" && it != "[Private video]" }
                    ?: continue
                val dur = obj.optDouble("duration", 0.0).toLong().coerceAtLeast(0L)
                val thumb = obj.optString("thumbnail").takeIf { it.isNotBlank() }
                    ?: obj.optJSONArray("thumbnails")?.let { tArr ->
                        if (tArr.length() > 0) tArr.optJSONObject(tArr.length() - 1)?.optString("url")?.takeIf { it.isNotBlank() } else null
                    }
                    ?: if (isYouTubeUrl(itemUrl)) "https://i.ytimg.com/vi/$id/hqdefault.jpg" else null
                entries += PlaylistEntry(
                    id = id,
                    url = itemUrl,
                    title = itemTitle,
                    durationSec = dur,
                    thumbnailUrl = thumb
                )
            }
        }
        if (entries.isEmpty()) error("No downloadable videos found in this playlist")

        val playlistQualities = listOf(
            VideoQuality("pl_best", "bv*+ba/b", "Max Quality", "Best Available (MP4)", 2160, "mp4", null),
            VideoQuality("pl_1080", "bv*[height<=1080]+ba[ext=m4a]/bv*[height<=1080]+ba/b[height<=1080]/bv*+ba/b", "1080p (Full HD)", "MP4", 1080, "mp4", null),
            VideoQuality("pl_720", "bv*[height<=720]+ba[ext=m4a]/bv*[height<=720]+ba/b[height<=720]/bv*+ba/b", "720p (HD)", "MP4", 720, "mp4", null),
            VideoQuality("pl_480", "bv*[height<=480]+ba[ext=m4a]/bv*[height<=480]+ba/b[height<=480]/bv*+ba/b", "480p (SD)", "MP4", 480, "mp4", null),
            VideoQuality("pl_m4a", "bestaudio[ext=m4a]/bestaudio/best", "Audio Only (M4A)", "M4A", 0, "m4a", null, isAudioOnly = true)
        )

        return VideoInfo(
            url = url,
            title = playlistTitle,
            extractor = extractor,
            durationSec = 0L,
            thumbnailUrl = entries.firstOrNull()?.thumbnailUrl,
            qualities = playlistQualities,
            isPlaylist = true,
            playlistEntries = entries
        )
    }

    /**
     * Fetches a webpage's HTML and extracts downloadable embedded videos/streams:
     * - og:video / twitter:player:stream meta tags
     * - <video src> and <source src> elements
     * - Direct .m3u8, .mpd, .mp4, .webm, .mkv, .mp3 URLs in HTML/JS
     * - Embedded video <iframe> players (YouTube, Vimeo, Dailymotion, etc.)
     */
    private suspend fun sniffPageMedia(pageUrl: String, cookiesPath: String?): VideoInfo? {
        var conn: HttpURLConnection? = null
        val html = try {
            conn = (URL(pageUrl).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                instanceFollowRedirects = true
                connectTimeout = 8000
                readTimeout = 8000
                setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Mobile Safari/537.36")
                setRequestProperty("Accept", "text/html,application/xhtml+xml,*/*;q=0.8")
            }
            if (conn.responseCode !in 200..399) return null
            conn.inputStream.bufferedReader().use { reader ->
                val maxChars = 1024 * 512 // Read up to 512 KB of HTML
                val sb = StringBuilder(8192)
                val chunk = CharArray(8192)
                while (sb.length < maxChars) {
                    val n = reader.read(chunk, 0, minOf(chunk.size, maxChars - sb.length))
                    if (n <= 0) break
                    sb.append(chunk, 0, n)
                }
                if (sb.isEmpty()) return null
                sb.toString()
            }
        } catch (_: Exception) {
            return null
        } finally {
            conn?.disconnect()
        }

        // Strip HTML comments so commented-out <video> tags aren't falsely picked up
        val cleanHtml = Regex("<!--[\\s\\S]*?-->").replace(html, "")

        val ogTitle = Regex(
            "<meta[^>]+(?:property|name)=[\"']og:title[\"'][^>]+content=[\"']([^\"']+)[\"']",
            RegexOption.IGNORE_CASE
        ).find(cleanHtml)?.groupValues?.get(1)?.trim()
            ?.replace("&amp;", "&")?.replace("&#39;", "'")?.replace("&quot;", "\"")
            ?.takeIf { !isGenericStreamTitle(it) }

        val htmlTitle = Regex("<title[^>]*>([^<]+)</title>", RegexOption.IGNORE_CASE)
            .find(cleanHtml)?.groupValues?.get(1)?.trim()
            ?.replace("&amp;", "&")?.replace("&#39;", "'")?.replace("&quot;", "\"")
            ?.takeIf { !isGenericStreamTitle(it) }

        val pageTitle = ogTitle ?: htmlTitle ?: "Untitled"

        val ogImage = Regex(
            "<meta[^>]+(?:property|name)=[\"']og:image[\"'][^>]+content=[\"']([^\"']+)[\"']",
            RegexOption.IGNORE_CASE
        ).find(cleanHtml)?.groupValues?.get(1)?.let { resolveUrl(pageUrl, it) }

        val videoPoster = Regex(
            "<video[^>]+poster=[\"']([^\"']+)[\"']",
            RegexOption.IGNORE_CASE
        ).find(cleanHtml)?.groupValues?.get(1)?.let { resolveUrl(pageUrl, it) }

        val thumbnail = ogImage ?: videoPoster

        val discovered = linkedSetOf<String>()

        // 1. OpenGraph / Twitter video meta tags
        Regex(
            "<meta[^>]+(?:property|name)=[\"'](?:og:video(?::secure_url|:url)?|twitter:player:stream)[\"'][^>]+content=[\"']([^\"']+)[\"']",
            RegexOption.IGNORE_CASE
        ).findAll(cleanHtml).forEach { m ->
            resolveUrl(pageUrl, m.groupValues[1])?.let(discovered::add)
        }

        // 2. <video> / <source> tags (src, data-src, data-video, data-url)
        Regex(
            "<(?:video|source)[^>]+(?:src|data-src|data-video|data-url)=[\"']([^\"']+)[\"']",
            RegexOption.IGNORE_CASE
        ).findAll(cleanHtml).forEach { m ->
            resolveUrl(pageUrl, m.groupValues[1])?.let(discovered::add)
        }

        // 2b. Direct media links in <a href="...mp4/webm/mkv/mov/mp3/m3u8/mpd">
        Regex(
            "<a[^>]+href=[\"']([^\"']+\\.(?:mp4|webm|mkv|mov|m4v|mp3|m4a|m3u8|mpd)(?:\\?[^\"']*)?)[\"']",
            RegexOption.IGNORE_CASE
        ).findAll(cleanHtml).forEach { m ->
            resolveUrl(pageUrl, m.groupValues[1])?.let(discovered::add)
        }

        // 3. Direct media URLs in attributes or inline JS/JSON (.m3u8, .mpd, .mp4, .webm, .mkv, .mp3)
        val unescapedHtml = cleanHtml
            .replace("\\u002F", "/")
            .replace("\\u0026", "&")
            .replace("\\/", "/")
        if (isTikTokUrl(pageUrl)) {
            Regex("\"(?:playAddr|downloadAddr)\"\\s*:\\s*\"(https?://[^\"]+)\"")
                .findAll(unescapedHtml)
                .forEach { m ->
                    val clean = m.groupValues[1].replace("&amp;", "&")
                    if (clean.startsWith("http")) discovered.add(clean)
                }
        }
        Regex(
            "(https?://[^\"'\\s<>\\\\]+\\.(?:m3u8|mpd|mp4|webm|mkv|mov|m4v|mp3|m4a)(?:\\?[^\"'\\s<>\\\\]*)?)",
            RegexOption.IGNORE_CASE
        ).findAll(unescapedHtml).forEach { m ->
            val clean = m.groupValues[1].replace("&amp;", "&")
            discovered.add(clean)
        }

        // 4. If an HLS/DASH manifest was found, let yt-dlp inspect it with the page's Referer
        val streamUrl = discovered.firstOrNull {
            val lower = it.lowercase()
            lower.contains(".m3u8") || lower.contains(".mpd")
        }
        if (streamUrl != null) {
            runCatching { inspectWithYtDlp(streamUrl, cookiesPath, refererUrl = pageUrl) }
                .getOrNull()
                ?.let { info ->
                    val chosenTitle = if (isGenericStreamTitle(info.title)) pageTitle else info.title
                    return info.copy(
                        title = chosenTitle,
                        thumbnailUrl = info.thumbnailUrl ?: thumbnail,
                        extractor = Uri.parse(pageUrl).host?.removePrefix("www.") ?: "Web Page",
                        refererUrl = pageUrl
                    )
                }
        }

        // 5. Direct video/audio files found on the page (probe sizes in parallel)
        val directMedia = discovered.filter {
            val lower = it.lowercase()
            !lower.contains(".m3u8") && !lower.contains(".mpd")
        }.take(10)

        if (directMedia.isNotEmpty()) {
            val (sizes, firstDurationSec) = coroutineScope {
                val sizeDeferreds = directMedia.map { mediaUrl ->
                    async(Dispatchers.IO) { mediaUrl to probeContentLength(mediaUrl, pageUrl) }
                }
                val durDeferred = async(Dispatchers.IO) {
                    probeMediaDurationSec(directMedia.first(), pageUrl)
                }
                sizeDeferreds.awaitAll().toMap() to durDeferred.await()
            }

            val qualities = directMedia.mapIndexed { idx, mediaUrl ->
                val fileName = parseFileName("", mediaUrl, "")
                val ext = fileName.substringAfterLast('.', "mp4").lowercase()
                val isAudio = ext in setOf("mp3", "m4a", "ogg", "wav", "flac")
                val sizeBytes = sizes[mediaUrl]
                val sizePart = formatBytes(sizeBytes)
                val label = if (directMedia.size == 1) {
                    if (isAudio) "Page Audio (${ext.uppercase()})" else "Page Video (${ext.uppercase()})"
                } else {
                    if (isAudio) "Audio ${idx + 1} (${ext.uppercase()})" else "Video ${idx + 1} (${ext.uppercase()})"
                }
                val detail = listOf(fileName, sizePart, "Fast Multi-Connection")
                    .filter { it.isNotBlank() }
                    .joinToString(" · ")
                VideoQuality(
                    id = "page_$idx",
                    formatSelector = "direct",
                    label = label,
                    detail = detail,
                    height = 0,
                    ext = ext,
                    fileSizeBytes = sizeBytes,
                    isAudioOnly = isAudio,
                    isDirectFile = true,
                    directUrl = mediaUrl
                )
            }
            val firstExt = qualities.first().ext
            val isAudio = qualities.first().isAudioOnly
            return VideoInfo(
                url = directMedia.first(),
                title = pageTitle,
                extractor = Uri.parse(pageUrl).host?.removePrefix("www.") ?: "Web Page",
                durationSec = firstDurationSec,
                thumbnailUrl = thumbnail,
                qualities = qualities,
                isDirectFile = true,
                directFileName = sanitizeFileName("$pageTitle.$firstExt"),
                mimeType = if (isAudio) "audio/mpeg" else "video/mp4",
                mediaKind = if (isAudio) MediaKind.AUDIO else MediaKind.VIDEO,
                refererUrl = pageUrl
            )
        }

        // 6. Embedded video <iframe> (YouTube, Vimeo, Dailymotion, etc.)
        val iframeUrls = Regex(
            "<iframe[^>]+src=[\"']([^\"']+)[\"']",
            RegexOption.IGNORE_CASE
        ).findAll(html)
            .mapNotNull { resolveUrl(pageUrl, it.groupValues[1]) }
            .filter { u ->
                val l = u.lowercase()
                l.contains("youtube") || l.contains("youtu.be") || l.contains("vimeo") ||
                    l.contains("dailymotion") || l.contains("player") || l.contains("embed")
            }
            .take(3)
            .toList()

        for (iframeUrl in iframeUrls) {
            runCatching { inspectWithYtDlp(iframeUrl, cookiesPath, refererUrl = pageUrl) }
                .getOrNull()
                ?.let { return it }
        }

        return null
    }

    private fun resolveUrl(baseUrl: String, candidate: String): String? {
        val trimmed = candidate.trim().replace("&amp;", "&")
        if (trimmed.isBlank() || trimmed.startsWith("data:") || trimmed.startsWith("blob:") || trimmed.startsWith("javascript:")) {
            return null
        }
        return runCatching {
            URL(URL(baseUrl), trimmed).toString()
        }.getOrNull()
    }

    /**
     * Probes the exact duration (in seconds) of an HLS (.m3u8) playlist or direct video/audio URL.
     * For HLS playlists, sums #EXTINF segment durations (~150ms); for direct files, uses MediaMetadataRetriever.
     */
    fun probeStreamDurationSec(mediaUrl: String?, referer: String?): Long {
        if (mediaUrl.isNullOrBlank() || (!mediaUrl.startsWith("http://") && !mediaUrl.startsWith("https://"))) {
            return 0L
        }
        if (mediaUrl.lowercase().contains(".m3u8")) {
            val hlsDur = probeHlsDurationSec(mediaUrl, referer, depth = 0)
            if (hlsDur > 0L) return hlsDur
        }
        return probeMediaDurationSec(mediaUrl, referer)
    }

    private fun probeHlsDurationSec(m3u8Url: String, referer: String?, depth: Int): Long {
        if (depth > 2) return 0L
        var conn: HttpURLConnection? = null
        val body = try {
            conn = (URL(m3u8Url).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                instanceFollowRedirects = true
                connectTimeout = 5000
                readTimeout = 5000
                setRequestProperty(
                    "User-Agent",
                    "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Mobile Safari/537.36"
                )
                if (!referer.isNullOrBlank()) setRequestProperty("Referer", referer)
            }
            if (conn.responseCode !in 200..399) return 0L
            conn.inputStream.bufferedReader().use { it.readText() }
        } catch (_: Exception) {
            return 0L
        } finally {
            conn?.disconnect()
        }

        // Media playlist: sum all #EXTINF:<seconds>
        if (body.contains("#EXTINF:", ignoreCase = true)) {
            var total = 0.0
            Regex("#EXTINF:([0-9.]+)", RegexOption.IGNORE_CASE).findAll(body).forEach { m ->
                total += m.groupValues[1].toDoubleOrNull() ?: 0.0
            }
            return total.toLong().coerceAtLeast(0L)
        }

        // Master playlist: follow the first variant stream URL
        if (body.contains("#EXT-X-STREAM-INF", ignoreCase = true)) {
            val lines = body.lineSequence().map { it.trim() }.toList()
            for (i in lines.indices) {
                if (lines[i].startsWith("#EXT-X-STREAM-INF", ignoreCase = true)) {
                    val nextUrl = lines.drop(i + 1).firstOrNull { it.isNotBlank() && !it.startsWith("#") }
                    if (!nextUrl.isNullOrBlank()) {
                        val resolved = resolveUrl(m3u8Url, nextUrl) ?: continue
                        val dur = probeHlsDurationSec(resolved, referer, depth + 1)
                        if (dur > 0L) return dur
                    }
                }
            }
        }
        return 0L
    }

    private fun probeMediaDurationSec(mediaUrl: String?, referer: String?): Long {
        if (mediaUrl.isNullOrBlank() || (!mediaUrl.startsWith("http://") && !mediaUrl.startsWith("https://"))) {
            return 0L
        }
        val mmr = MediaMetadataRetriever()
        return try {
            val headers = mutableMapOf(
                "User-Agent" to "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Mobile Safari/537.36"
            )
            if (!referer.isNullOrBlank()) headers["Referer"] = referer
            mmr.setDataSource(mediaUrl, headers)
            val ms = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
            (ms / 1000L).coerceAtLeast(0L)
        } catch (_: Exception) {
            0L
        } finally {
            runCatching { mmr.release() }
        }
    }

    private fun probeContentLength(mediaUrl: String?, referer: String?): Long? {
        if (mediaUrl.isNullOrBlank() || (!mediaUrl.startsWith("http://") && !mediaUrl.startsWith("https://"))) {
            return null
        }
        val lower = mediaUrl.lowercase()
        if (lower.contains(".m3u8") || lower.contains(".mpd")) return null
        var conn: HttpURLConnection? = null
        return try {
            conn = (URL(mediaUrl).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                instanceFollowRedirects = true
                connectTimeout = 800
                readTimeout = 800
                setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36")
                setRequestProperty("Range", "bytes=0-0")
                if (!referer.isNullOrBlank()) setRequestProperty("Referer", referer)
            }
            val code = conn.responseCode
            if (code !in 200..299) return null
            val contentRange = conn.getHeaderField("Content-Range")
            if (!contentRange.isNullOrBlank() && contentRange.contains('/')) {
                val total = contentRange.substringAfter('/').trim().toLongOrNull()
                if (total != null && total > 0L) return total
            }
            conn.contentLengthLong.takeIf { it > 1024L }
        } catch (_: Exception) {
            null
        } finally {
            conn?.disconnect()
        }
    }

    private fun estimateFormatBytes(
        f: com.yausername.youtubedl_android.mapper.VideoFormat,
        durationSec: Long,
        fallbackKbps: Double?
    ): Long? {
        if (f.fileSize > 0L) return f.fileSize
        if (f.fileSizeApproximate > 0L) return f.fileSizeApproximate
        if (durationSec <= 0L) return null
        val kbps = when {
            f.tbr > 0 -> f.tbr.toDouble()
            f.abr > 0 -> f.abr.toDouble()
            fallbackKbps != null -> fallbackKbps
            else -> return null
        }
        return ((kbps * 1000.0 / 8.0) * durationSec).toLong().takeIf { it > 0L }
    }

    private fun effectiveResolution(f: com.yausername.youtubedl_android.mapper.VideoFormat): Int {
        if (f.width > 0 && f.height > 0) {
            // Vertical Reels/Shorts (e.g. 1080x1920) have 1080p resolution, not 1920p
            return minOf(f.width, f.height)
        }
        if (f.height > 0) return f.height
        val note = f.formatNote?.lowercase().orEmpty()
        val pMatch = Regex("(\\d{3,4})p").find(note)?.groupValues?.get(1)?.toIntOrNull()
        if (pMatch != null && pMatch > 0) return pMatch
        return when {
            note.contains("4k") || note.contains("uhd") -> 2160
            note.contains("fhd") -> 1080
            note.contains("hd") -> 720
            note.contains("sd") -> 480
            else -> 0
        }
    }

    private fun videoCodecScore(vcodec: String?): Int {
        val c = vcodec?.lowercase().orEmpty()
        return when {
            c.startsWith("avc") || c.contains("h264") -> 4 // Universal HW + SW
            c.startsWith("hvc") || c.startsWith("hev") || c.contains("h265") -> 3 // Modern HW
            c.startsWith("vp9") || c.startsWith("vp09") -> 2 // Android HW on most chips
            c.startsWith("av01") -> 1 // Fallback (often SW-only on older players)
            else -> 2
        }
    }

    private fun videoCodecLabel(vcodec: String?): String {
        val c = vcodec?.lowercase().orEmpty()
        return when {
            c.startsWith("avc") || c.contains("h264") -> "H.264"
            c.startsWith("hvc") || c.startsWith("hev") || c.contains("h265") -> "H.265"
            c.startsWith("vp9") || c.startsWith("vp09") -> "VP9"
            c.startsWith("av01") -> "AV1"
            else -> ""
        }
    }

    private val GENERIC_STREAM_TITLES = setOf(
        "hls", "dash", "master", "index", "playlist", "chunklist", "manifest",
        "stream", "video", "media", "audio", "playback", "player", "embed",
        "untitled", "untitled media", "web video", "new tab", "new incognito tab",
        "about:blank", "m3u8", "mpd", "mp4"
    )

    fun isGenericStreamTitle(raw: String?): Boolean {
        val cleaned = raw?.trim().orEmpty()
        if (cleaned.isBlank()) return true
        val lower = cleaned.lowercase()
        if (lower in GENERIC_STREAM_TITLES) return true
        if (lower.startsWith("http://") || lower.startsWith("https://")) return true
        if (lower.startsWith("hls ") || lower.startsWith("hls_") || lower.startsWith("hls-") ||
            lower.endsWith(".m3u8") || lower.endsWith(".mpd")
        ) return true
        return false
    }

    fun resolveCleanTitle(vararg candidates: String?): String =
        candidates.firstOrNull { !isGenericStreamTitle(it) }?.trim() ?: "Untitled"

    fun isYouTubeUrl(url: String): Boolean {
        val host = Uri.parse(url).host?.lowercase().orEmpty()
        return host == "youtu.be" || host.endsWith("youtube.com") || host.endsWith("youtube-nocookie.com")
    }

    fun isTikTokUrl(url: String): Boolean {
        val host = runCatching { Uri.parse(url).host?.lowercase().orEmpty() }.getOrDefault("")
        return host == "tiktok.com" || host.endsWith(".tiktok.com") || host.endsWith(".tiktokv.com")
    }

    fun isFacebookUrl(url: String): Boolean {
        val host = runCatching { Uri.parse(url).host?.lowercase().orEmpty() }.getOrDefault("")
        return host == "facebook.com" || host.endsWith(".facebook.com") || host == "fb.watch" || host == "fb.com" || host.endsWith(".fb.com")
    }

    fun isFacebookShareUrl(url: String): Boolean {
        val uri = runCatching { Uri.parse(url) }.getOrNull() ?: return false
        val host = uri.host?.lowercase().orEmpty()
        val path = uri.path?.lowercase().orEmpty()
        return host == "fb.watch" || ((host == "facebook.com" || host.endsWith(".facebook.com")) && path.startsWith("/share/"))
    }

    private fun resolveRedirectUrl(rawUrl: String): String {
        var current = rawUrl
        repeat(5) {
            var conn: HttpURLConnection? = null
            try {
                conn = (URL(current).openConnection() as HttpURLConnection).apply {
                    requestMethod = "HEAD"
                    instanceFollowRedirects = false
                    connectTimeout = 4000
                    readTimeout = 4000
                    setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36")
                }
                val code = conn.responseCode
                if (code in 300..399) {
                    val loc = conn.getHeaderField("Location") ?: return current
                    val next = resolveUrl(current, loc) ?: return current
                    if (next.contains("/login", ignoreCase = true)) return current
                    current = next
                } else {
                    return current
                }
            } catch (_: Exception) {
                return current
            } finally {
                conn?.disconnect()
            }
        }
        return current
    }

    private fun isWatermarkedFormat(f: com.yausername.youtubedl_android.mapper.VideoFormat): Boolean {
        val id = f.formatId?.lowercase().orEmpty()
        val note = f.formatNote?.lowercase().orEmpty()
        return id.contains("watermark") || note.contains("watermarked") ||
            id == "download" || id.startsWith("download_")
    }

    /**
     * Resolves TikTok mobile share short-links (vt.tiktok.com, vm.tiktok.com, tiktok.com/t/...)
     * to canonical https://www.tiktok.com/@user/video/ID URLs and strips noisy tracking params.
     */
    fun resolveTikTokUrl(rawUrl: String): String {
        val initialUri = runCatching { Uri.parse(rawUrl) }.getOrNull() ?: return rawUrl
        val host = initialUri.host?.lowercase().orEmpty()
        val path = initialUri.path.orEmpty()
        val isShortLink = host == "vt.tiktok.com" ||
            host == "vm.tiktok.com" ||
            path.startsWith("/t/") ||
            path.startsWith("/v/")

        var current = rawUrl
        if (isShortLink) {
            for (hop in 0 until 6) {
                var conn: HttpURLConnection? = null
                try {
                    conn = (URL(current).openConnection() as HttpURLConnection).apply {
                        requestMethod = "GET"
                        instanceFollowRedirects = false
                        connectTimeout = 7000
                        readTimeout = 7000
                        setRequestProperty(
                            "User-Agent",
                            "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Mobile Safari/537.36"
                        )
                    }
                    val code = conn.responseCode
                    if (code in 300..399) {
                        val location = conn.getHeaderField("Location") ?: break
                        current = resolveUrl(current, location) ?: break
                    } else {
                        break
                    }
                } catch (_: Exception) {
                    break
                } finally {
                    conn?.disconnect()
                }
            }
        }

        val resolvedUri = runCatching { Uri.parse(current) }.getOrNull() ?: return current
        val resolvedPath = resolvedUri.path.orEmpty()
        if ((resolvedPath.contains("/video/") || resolvedPath.contains("/photo/")) &&
            resolvedUri.host?.lowercase()?.endsWith("tiktok.com") == true
        ) {
            return "https://www.tiktok.com$resolvedPath"
        }
        return current
    }

    /**
     * Checks if `url` points directly to a downloadable file (APK, MP3, MP4, ZIP, PDF, etc.)
     * rather than an HTML webpage.
     */
    private fun isDirectHttpStream(url: String?): Boolean {
        if (url.isNullOrBlank()) return false
        val lower = url.lowercase()
        if (!lower.startsWith("http://") && !lower.startsWith("https://")) return false
        if (lower.contains(".m3u8") || lower.contains(".mpd") || lower.contains("manifest.googlevideo.com")) return false
        return true
    }

    private fun probeDirectFile(url: String): VideoInfo? {
        var conn: HttpURLConnection? = null
        return try {
            conn = (URL(url).openConnection() as HttpURLConnection).apply {
                requestMethod = "HEAD"
                instanceFollowRedirects = true
                connectTimeout = 3000
                readTimeout = 3000
                setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36")
            }
            val code = conn.responseCode
            if (code !in 200..399) return null

            val contentType = conn.contentType?.substringBefore(';')?.trim()?.lowercase().orEmpty()
            val disposition = conn.getHeaderField("Content-Disposition").orEmpty()
            val contentLength = conn.contentLengthLong.takeIf { it > 0 }
            val finalUrl = conn.url?.toString() ?: url

            val isHtml = contentType.contains("text/html") || contentType.contains("xhtml")
            val isAttachment = disposition.contains("attachment", ignoreCase = true)
            val fileName = parseFileName(disposition, finalUrl, contentType)
            val ext = fileName.substringAfterLast('.', "").lowercase()

            val looksLikeDirectFile = when {
                isAttachment -> true
                !isHtml && contentType.isNotEmpty() && !contentType.startsWith("text/") -> true
                !isHtml && ext in DIRECT_EXTENSIONS -> true
                else -> false
            }
            if (!looksLikeDirectFile) return null

            val kind = classifyKind(ext, contentType)
            val badge = when (kind) {
                MediaKind.APP -> "App (APK)"
                MediaKind.AUDIO -> "Music / Audio"
                MediaKind.VIDEO -> "Direct Video"
                MediaKind.ARCHIVE -> "Archive"
                MediaKind.DOCUMENT -> "Document"
                MediaKind.IMAGE -> "Image"
                MediaKind.FILE -> "Direct File"
            }
            val sizeText = formatBytes(contentLength)
            val extLabel = ext.uppercase().ifBlank { "FILE" }
            val detail = listOf(extLabel, sizeText, "Fast Multi-Connection")
                .filter { it.isNotBlank() }
                .joinToString(" · ")

            VideoInfo(
                url = finalUrl,
                title = fileName,
                extractor = badge,
                durationSec = 0L,
                thumbnailUrl = if (kind == MediaKind.IMAGE) finalUrl else null,
                qualities = listOf(
                    VideoQuality(
                        id = "direct",
                        formatSelector = "direct",
                        label = "Direct Download ($extLabel)",
                        detail = detail,
                        height = 0,
                        ext = ext.ifBlank { "bin" },
                        fileSizeBytes = contentLength,
                        isAudioOnly = kind == MediaKind.AUDIO,
                        isDirectFile = true
                    )
                ),
                isDirectFile = true,
                directFileName = fileName,
                mimeType = contentType.ifBlank { null },
                mediaKind = kind
            )
        } catch (_: Exception) {
            null
        } finally {
            conn?.disconnect()
        }
    }

    private fun parseFileName(disposition: String, url: String, mime: String): String {
        val dispMatch = Regex("filename\\*?=(?:UTF-8''|\"?)([^\";]+)\"?", RegexOption.IGNORE_CASE)
            .find(disposition)
        if (dispMatch != null) {
            val raw = runCatching { URLDecoder.decode(dispMatch.groupValues[1].trim(), "UTF-8") }
                .getOrDefault(dispMatch.groupValues[1].trim())
            if (raw.isNotBlank()) return sanitizeFileName(raw)
        }
        val pathSeg = Uri.parse(url).lastPathSegment
        if (!pathSeg.isNullOrBlank() && pathSeg.contains('.')) {
            return sanitizeFileName(pathSeg)
        }
        val fallbackExt = when {
            mime.contains("android.package-archive") -> "apk"
            mime.startsWith("audio/mpeg") -> "mp3"
            mime.startsWith("video/mp4") -> "mp4"
            mime.contains("pdf") -> "pdf"
            mime.contains("zip") -> "zip"
            mime.startsWith("image/png") -> "png"
            mime.startsWith("image/jpeg") -> "jpg"
            else -> "bin"
        }
        return "download_${System.currentTimeMillis()}.$fallbackExt"
    }

    private fun sanitizeFileName(name: String): String =
        com.sdm.mobile.model.sanitizeFileName(name)

    private fun classifyKind(ext: String, mime: String): MediaKind = when {
        ext in setOf("apk", "apkm", "xapk", "aab") || mime.contains("android.package-archive") -> MediaKind.APP
        ext in setOf("mp3", "m4a", "flac", "wav", "ogg", "opus", "aac") || mime.startsWith("audio/") -> MediaKind.AUDIO
        ext in setOf("mp4", "mkv", "webm", "mov", "avi", "m4v") || mime.startsWith("video/") -> MediaKind.VIDEO
        ext in setOf("zip", "rar", "7z", "tar", "gz", "xz", "iso") -> MediaKind.ARCHIVE
        ext in setOf("pdf", "doc", "docx", "xls", "xlsx", "ppt", "pptx", "epub", "txt") -> MediaKind.DOCUMENT
        ext in setOf("jpg", "jpeg", "png", "webp", "gif", "svg") || mime.startsWith("image/") -> MediaKind.IMAGE
        else -> MediaKind.FILE
    }
}
