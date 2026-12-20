package com.sdm.mobile.download

import android.content.Context
import android.net.Uri
import android.util.Log
import androidx.core.content.FileProvider
import com.sdm.mobile.model.DownloadTask
import java.io.File

/**
 * Builds a fast, lossless playable preview of an in-progress or paused video download
 * up to the percentage downloaded so far.
 *
 * Supports:
 * - Separate video + audio DASH streams (YouTube, Facebook, Instagram) via NativeMediaMuxer
 * - Progressive / single-file streams (direct MP4/WebM/MKV, TikTok, yt-dlp .part files)
 */
object PartialPreviewBuilder {

    private const val TAG = "PartialPreviewBuilder"

    fun buildPreviewUri(context: Context, task: DownloadTask): Result<Pair<Uri, String>> = runCatching {
        val workDir = File(context.filesDir, "sdm_partial/${task.id}")
        if (!workDir.exists()) {
            error("Download data is not ready yet — wait a moment and try again")
        }

        val previewDir = File(context.cacheDir, "sdm_preview").apply { mkdirs() }
        // Clean up stale previews older than 1 hour to keep cache tiny
        val cutoff = System.currentTimeMillis() - 60L * 60L * 1000L
        previewDir.listFiles()?.forEach { f ->
            if (f.isFile && f.lastModified() < cutoff) f.delete()
        }

        val files = workDir.listFiles()?.filter { it.isFile && it.length() > 16 * 1024L }.orEmpty()
        if (files.isEmpty()) {
            error("Not enough data downloaded yet to preview")
        }

        val dashVideo = files.firstOrNull { it.name == "stream_video.part" }
        val dashAudio = files.firstOrNull { it.name == "stream_audio.part" }
        val ytVideo = files.firstOrNull { it.name.endsWith(".mp4") || it.name.endsWith(".webm") || it.name.endsWith(".mkv") }
        val ytPart = files.filter {
            it.name.endsWith(".part") &&
                it.name != "stream_video.part" &&
                it.name != "stream_audio.part"
        }.maxByOrNull { it.length() }

        val previewFile: File
        val mimeType: String

        if (dashVideo != null && dashVideo.length() > 32 * 1024L) {
            val outMp4 = File(previewDir, "preview_${task.id}.mp4")
            val muxed = runCatching {
                NativeMediaMuxer.mux(
                    videoFile = dashVideo,
                    audioFile = dashAudio?.takeIf { it.length() > 16 * 1024L },
                    outputFile = outMp4,
                    allowPartial = true
                )
            }
            if (muxed.isSuccess) {
                previewFile = muxed.getOrThrow()
                mimeType = if (previewFile.extension.equals("webm", ignoreCase = true)) "video/webm" else "video/mp4"
            } else {
                // Fallback: copy video-only so the user can still watch what has downloaded so far
                Log.w(TAG, "Partial mux with audio failed (${muxed.exceptionOrNull()?.message}), trying video-only preview")
                val videoOnlyOut = File(previewDir, "preview_${task.id}_v.mp4")
                val videoOnly = runCatching {
                    NativeMediaMuxer.mux(
                        videoFile = dashVideo,
                        audioFile = null,
                        outputFile = videoOnlyOut,
                        allowPartial = true
                    )
                }
                if (videoOnly.isSuccess) {
                    previewFile = videoOnly.getOrThrow()
                    mimeType = if (previewFile.extension.equals("webm", ignoreCase = true)) "video/webm" else "video/mp4"
                } else {
                    // Last resort: expose raw partial video file for players like VLC/MX Player
                    previewFile = File(previewDir, "preview_${task.id}.mp4")
                    copyPrefix(dashVideo, previewFile, maxBytes = 256L * 1024L * 1024L)
                    mimeType = "video/mp4"
                }
            }
        } else {
            val source = files.firstOrNull { it.name.startsWith("stream_single.") }
                ?: ytVideo
                ?: ytPart
                ?: files.filter { !it.name.endsWith(".aria2") && !it.name.endsWith(".info.json") && !it.name.endsWith(".txt") }
                    .maxByOrNull { it.length() }
                ?: error("Not enough video data downloaded yet")

            val ext = when {
                source.name.endsWith(".webm", ignoreCase = true) -> "webm"
                source.name.endsWith(".mkv", ignoreCase = true) -> "mkv"
                task.isAudioOnly -> "m4a"
                else -> "mp4"
            }
            previewFile = File(previewDir, "preview_${task.id}.$ext")
            val remuxed = if (!task.isAudioOnly) {
                runCatching {
                    NativeMediaMuxer.mux(
                        videoFile = source,
                        audioFile = null,
                        outputFile = previewFile,
                        allowPartial = true
                    )
                }.getOrNull()
            } else null
            if (remuxed == null) {
                copyPrefix(source, previewFile, maxBytes = 256L * 1024L * 1024L)
            }
            mimeType = when (ext) {
                "webm" -> "video/webm"
                "mkv" -> "video/x-matroska"
                "m4a" -> "audio/mp4"
                else -> "video/mp4"
            }
        }

        if (!previewFile.exists() || previewFile.length() < 8 * 1024L) {
            error("Wait a moment for the start of the video to finish downloading")
        }

        val uri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            previewFile
        )
        uri to mimeType
    }

    private fun copyPrefix(source: File, dest: File, maxBytes: Long) {
        val toCopy = source.length().coerceAtMost(maxBytes)
        source.inputStream().use { input ->
            dest.outputStream().use { output ->
                val buf = ByteArray(256 * 1024)
                var copied = 0L
                while (copied < toCopy) {
                    val read = input.read(buf, 0, minOf(buf.size.toLong(), toCopy - copied).toInt())
                    if (read <= 0) break
                    output.write(buf, 0, read)
                    copied += read
                }
            }
        }
    }
}
