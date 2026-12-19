package com.sdm.mobile.model

import java.util.UUID

enum class MediaKind {
    VIDEO,
    AUDIO,
    APP,
    ARCHIVE,
    DOCUMENT,
    IMAGE,
    FILE
}

data class VideoQuality(
    val id: String,
    val formatSelector: String,
    val label: String,
    val detail: String,
    val height: Int,
    val ext: String,
    val fileSizeBytes: Long?,
    val isAudioOnly: Boolean = false,
    val isDirectFile: Boolean = false,
    val directUrl: String? = null,
    val audioUrl: String? = null
)

data class PlaylistEntry(
    val id: String,
    val url: String,
    val title: String,
    val durationSec: Long,
    val thumbnailUrl: String?
)

data class VideoInfo(
    val url: String,
    val title: String,
    val extractor: String,
    val durationSec: Long,
    val thumbnailUrl: String?,
    val qualities: List<VideoQuality>,
    val isDirectFile: Boolean = false,
    val directFileName: String? = null,
    val directVideoUrl: String? = null,
    val directAudioUrl: String? = null,
    val customFileName: String? = null,
    val mimeType: String? = null,
    val mediaKind: MediaKind = MediaKind.VIDEO,
    val refererUrl: String? = null,
    val isPlaylist: Boolean = false,
    val hasPlaylistSwitch: Boolean = false,
    val playlistEntries: List<PlaylistEntry> = emptyList()
)

data class ClipRange(
    val startSec: Long,
    val endSec: Long
) {
    fun formatLabel(): String = "${formatTimestamp(startSec)}–${formatTimestamp(endSec)}"
}

enum class DownloadStatus {
    QUEUED,
    RESUMING,
    DOWNLOADING,
    MERGING,
    PAUSED,
    COMPLETED,
    FAILED,
    CANCELLED
}

data class DownloadTask(
    val id: String = UUID.randomUUID().toString(),
    val url: String,
    val title: String,
    val extractor: String,
    val thumbnailUrl: String?,
    val qualityLabel: String,
    val formatSelector: String,
    val isAudioOnly: Boolean,
    val isDirectFile: Boolean = false,
    val directFileName: String? = null,
    val directVideoUrl: String? = null,
    val directAudioUrl: String? = null,
    val customFileName: String? = null,
    val mimeType: String? = null,
    val refererUrl: String? = null,
    val mediaKind: MediaKind = MediaKind.VIDEO,
    val clipStartSec: Long? = null,
    val clipEndSec: Long? = null,
    val status: DownloadStatus = DownloadStatus.QUEUED,
    val progress: Float = 0f,
    val speedBps: Long = 0L,
    val speedText: String = "",
    val etaText: String = "",
    val outputPath: String? = null,
    val outputUri: String? = null,
    val error: String? = null,
    val createdAtMs: Long = System.currentTimeMillis()
) {
    val hasClipRange: Boolean
        get() = clipStartSec != null && clipEndSec != null && clipStartSec >= 0L && clipEndSec > clipStartSec
}

fun sanitizeFileName(raw: String): String {
    val cleaned = raw.trim().replace(Regex("[\\\\/:*?\"<>|\\r\\n]+"), "_")
    // Android/Linux filesystems allow up to 255 UTF-8 bytes per filename; reserve 15 bytes for extension/suffix.
    val maxBytes = 240
    if (cleaned.toByteArray(Charsets.UTF_8).size <= maxBytes) return cleaned
    val sb = StringBuilder(cleaned.length)
    var byteCount = 0
    for (ch in cleaned) {
        val chBytes = ch.toString().toByteArray(Charsets.UTF_8).size
        if (byteCount + chBytes > maxBytes) break
        sb.append(ch)
        byteCount += chBytes
    }
    return sb.toString().trimEnd()
}

fun formatBytes(bytes: Long?): String {
    if (bytes == null || bytes <= 0L) return ""
    val kb = 1024.0
    val mb = kb * 1024.0
    val gb = mb * 1024.0
    return when {
        bytes >= gb -> String.format("%.2f GB", bytes / gb)
        bytes >= mb -> String.format("%.1f MB", bytes / mb)
        bytes >= kb -> String.format("%.0f KB", bytes / kb)
        else -> "$bytes B"
    }
}

fun formatSpeed(bps: Long): String {
    if (bps <= 0L) return "0 B/s"
    return "${formatBytes(bps)}/s"
}

fun formatDuration(seconds: Long): String {
    if (seconds <= 0L) return ""
    val h = seconds / 3600
    val m = (seconds % 3600) / 60
    val s = seconds % 60
    return if (h > 0) String.format("%d:%02d:%02d", h, m, s)
    else String.format("%d:%02d", m, s)
}

fun formatTimestamp(seconds: Long): String {
    val clamped = seconds.coerceAtLeast(0L)
    val h = clamped / 3600
    val m = (clamped % 3600) / 60
    val s = clamped % 60
    return if (h > 0) String.format("%d:%02d:%02d", h, m, s)
    else String.format("%d:%02d", m, s)
}

fun formatYtDlpTimestamp(seconds: Long): String {
    val clamped = seconds.coerceAtLeast(0L)
    val h = clamped / 3600
    val m = (clamped % 3600) / 60
    val s = clamped % 60
    return String.format("%02d:%02d:%02d", h, m, s)
}

/**
 * Parses "SS", "MM:SS", or "HH:MM:SS" into total seconds, or returns null if invalid.
 */
fun parseTimestamp(raw: String): Long? {
    val trimmed = raw.trim()
    if (trimmed.isEmpty()) return null
    val parts = trimmed.split(":")
    if (parts.size > 3) return null
    val nums = parts.map { it.toLongOrNull() ?: return null }
    if (nums.any { it < 0L }) return null
    return when (nums.size) {
        1 -> nums[0]
        2 -> {
            val (m, s) = nums
            if (s >= 60L) return null
            m * 60L + s
        }
        3 -> {
            val (h, m, s) = nums
            if (m >= 60L || s >= 60L) return null
            h * 3600L + m * 60L + s
        }
        else -> null
    }
}
