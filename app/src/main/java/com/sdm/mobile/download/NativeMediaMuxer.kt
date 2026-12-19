package com.sdm.mobile.download

import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import android.os.Build
import android.util.Log
import java.io.File
import java.nio.ByteBuffer

/**
 * Zero-overhead native Android MediaExtractor + MediaMuxer engine.
 * Replaces the 34 MB bundled FFmpeg library for:
 *  - Merging separate video + audio streams (e.g. YouTube 1080p/4K H.264/H.265 + AAC/M4A, or VP9 + Opus)
 *  - Remuxing single streams (e.g. HLS .ts / .mp4) into fast-seek MP4
 *  - Trimming clips to [clipStartSec, clipEndSec] without re-encoding
 */
object NativeMediaMuxer {

    private const val TAG = "NativeMediaMuxer"
    private const val BUFFER_SIZE = 2 * 1024 * 1024 // 2 MB sample buffer (handles 4K keyframes easily)

    /**
     * Merges [videoFile] and optional [audioFile] into [outputFile], optionally trimming
     * to [clipStartSec]..[clipEndSec]. Returns the actual output file (extension may be
     * adjusted to .webm if the streams require WebM container).
     */
    fun mux(
        videoFile: File,
        audioFile: File?,
        outputFile: File,
        clipStartSec: Long? = null,
        clipEndSec: Long? = null
    ): File {
        val videoExtractor = MediaExtractor()
        val audioExtractor = if (audioFile != null && audioFile.exists() && audioFile.length() > 0L) {
            MediaExtractor()
        } else {
            null
        }

        try {
            videoExtractor.setDataSource(videoFile.absolutePath)
            val videoTrackIdx = findTrack(videoExtractor, "video/")
            val embeddedAudioIdx = if (audioExtractor == null) findTrack(videoExtractor, "audio/") else -1

            var audioTrackIdx = -1
            if (audioExtractor != null && audioFile != null) {
                audioExtractor.setDataSource(audioFile.absolutePath)
                audioTrackIdx = findTrack(audioExtractor, "audio/")
            }

            if (videoTrackIdx < 0 && embeddedAudioIdx < 0 && audioTrackIdx < 0) {
                error("No valid audio or video tracks found to mux")
            }

            val videoMime = if (videoTrackIdx >= 0) {
                videoExtractor.getTrackFormat(videoTrackIdx).getString(MediaFormat.KEY_MIME).orEmpty().lowercase()
            } else ""
            val audioMime = when {
                audioTrackIdx >= 0 -> audioExtractor!!.getTrackFormat(audioTrackIdx).getString(MediaFormat.KEY_MIME).orEmpty().lowercase()
                embeddedAudioIdx >= 0 -> videoExtractor.getTrackFormat(embeddedAudioIdx).getString(MediaFormat.KEY_MIME).orEmpty().lowercase()
                else -> ""
            }

            val needsWebm = isWebmOnly(videoMime, audioMime)
            val containerFormat = if (needsWebm) {
                MediaMuxer.OutputFormat.MUXER_OUTPUT_WEBM
            } else {
                MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4
            }
            val finalOutput = if (needsWebm && !outputFile.name.endsWith(".webm", ignoreCase = true)) {
                File(outputFile.parentFile, outputFile.nameWithoutExtension + ".webm")
            } else {
                outputFile
            }
            if (finalOutput.exists()) finalOutput.delete()

            val muxer = MediaMuxer(finalOutput.absolutePath, containerFormat)
            var muxerStarted = false
            try {
                val outVideoTrack = if (videoTrackIdx >= 0) {
                    val fmt = videoExtractor.getTrackFormat(videoTrackIdx)
                    if (fmt.containsKey(MediaFormat.KEY_ROTATION)) {
                        runCatching { muxer.setOrientationHint(fmt.getInteger(MediaFormat.KEY_ROTATION)) }
                    }
                    muxer.addTrack(fmt)
                } else -1

                val outAudioTrack = when {
                    audioTrackIdx >= 0 -> muxer.addTrack(audioExtractor!!.getTrackFormat(audioTrackIdx))
                    embeddedAudioIdx >= 0 -> muxer.addTrack(videoExtractor.getTrackFormat(embeddedAudioIdx))
                    else -> -1
                }

                muxer.start()
                muxerStarted = true

                val startUs = clipStartSec?.let { it * 1_000_000L }
                val endUs = clipEndSec?.let { it * 1_000_000L }
                val buffer = ByteBuffer.allocateDirect(BUFFER_SIZE)
                val info = MediaCodec.BufferInfo()

                var basePtsUs = 0L

                if (videoTrackIdx >= 0 && outVideoTrack >= 0) {
                    videoExtractor.selectTrack(videoTrackIdx)
                    if (startUs != null && startUs > 0L) {
                        videoExtractor.seekTo(startUs, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
                    }
                    basePtsUs = copyTrack(
                        extractor = videoExtractor,
                        muxer = muxer,
                        muxerTrackIndex = outVideoTrack,
                        buffer = buffer,
                        info = info,
                        startUs = startUs,
                        endUs = endUs,
                        overrideBasePtsUs = null
                    )
                    videoExtractor.unselectTrack(videoTrackIdx)
                }

                if (audioTrackIdx >= 0 && outAudioTrack >= 0 && audioExtractor != null) {
                    audioExtractor.selectTrack(audioTrackIdx)
                    val audioSeekUs = if (startUs != null && startUs > 0L) basePtsUs else null
                    if (audioSeekUs != null && audioSeekUs > 0L) {
                        audioExtractor.seekTo(audioSeekUs, MediaExtractor.SEEK_TO_CLOSEST_SYNC)
                    }
                    copyTrack(
                        extractor = audioExtractor,
                        muxer = muxer,
                        muxerTrackIndex = outAudioTrack,
                        buffer = buffer,
                        info = info,
                        startUs = audioSeekUs,
                        endUs = endUs,
                        overrideBasePtsUs = if (videoTrackIdx >= 0) basePtsUs else null
                    )
                    audioExtractor.unselectTrack(audioTrackIdx)
                } else if (embeddedAudioIdx >= 0 && outAudioTrack >= 0) {
                    videoExtractor.selectTrack(embeddedAudioIdx)
                    val audioSeekUs = if (startUs != null && startUs > 0L) basePtsUs else null
                    if (audioSeekUs != null && audioSeekUs > 0L) {
                        videoExtractor.seekTo(audioSeekUs, MediaExtractor.SEEK_TO_CLOSEST_SYNC)
                    }
                    copyTrack(
                        extractor = videoExtractor,
                        muxer = muxer,
                        muxerTrackIndex = outAudioTrack,
                        buffer = buffer,
                        info = info,
                        startUs = audioSeekUs,
                        endUs = endUs,
                        overrideBasePtsUs = if (videoTrackIdx >= 0) basePtsUs else null
                    )
                    videoExtractor.unselectTrack(embeddedAudioIdx)
                }

                muxer.stop()
                return finalOutput
            } finally {
                runCatching {
                    if (!muxerStarted) {
                        finalOutput.delete()
                    }
                    muxer.release()
                }
            }
        } finally {
            runCatching { videoExtractor.release() }
            runCatching { audioExtractor?.release() }
        }
    }

    /**
     * Trims a single audio-only file (e.g. M4A/AAC) to [clipStartSec]..[clipEndSec].
     */
    fun trimAudio(
        audioFile: File,
        outputFile: File,
        clipStartSec: Long,
        clipEndSec: Long
    ): File = mux(
        videoFile = audioFile,
        audioFile = null,
        outputFile = outputFile,
        clipStartSec = clipStartSec,
        clipEndSec = clipEndSec
    )

    private fun copyTrack(
        extractor: MediaExtractor,
        muxer: MediaMuxer,
        muxerTrackIndex: Int,
        buffer: ByteBuffer,
        info: MediaCodec.BufferInfo,
        startUs: Long?,
        endUs: Long?,
        overrideBasePtsUs: Long?
    ): Long {
        var firstPtsUs: Long? = overrideBasePtsUs
        var lastWrittenPtsUs = -1L

        while (true) {
            buffer.clear()
            val sampleSize = extractor.readSampleData(buffer, 0)
            if (sampleSize < 0) break

            val sampleTimeUs = extractor.sampleTime
            if (sampleTimeUs < 0L) {
                if (!extractor.advance()) break
                continue
            }
            if (endUs != null && sampleTimeUs > endUs) {
                break
            }
            if (startUs != null && overrideBasePtsUs != null && sampleTimeUs < overrideBasePtsUs) {
                if (!extractor.advance()) break
                continue
            }

            if (firstPtsUs == null) {
                firstPtsUs = sampleTimeUs
            }

            val adjustedPts = (sampleTimeUs - firstPtsUs).coerceAtLeast(0L)
            // Guard against non-monotonic DTS/PTS in malformed streams
            val safePts = if (lastWrittenPtsUs >= 0L && adjustedPts < lastWrittenPtsUs) {
                lastWrittenPtsUs
            } else {
                adjustedPts
            }
            lastWrittenPtsUs = safePts

            info.offset = 0
            info.size = sampleSize
            info.presentationTimeUs = safePts
            info.flags = mapSampleFlags(extractor.sampleFlags)

            buffer.position(0)
            buffer.limit(sampleSize)
            muxer.writeSampleData(muxerTrackIndex, buffer, info)

            if (!extractor.advance()) break
        }
        return firstPtsUs ?: 0L
    }

    private fun mapSampleFlags(extractorFlags: Int): Int {
        var flags = 0
        if ((extractorFlags and MediaExtractor.SAMPLE_FLAG_SYNC) != 0) {
            flags = flags or MediaCodec.BUFFER_FLAG_KEY_FRAME
        }
        if ((extractorFlags and MediaExtractor.SAMPLE_FLAG_PARTIAL_FRAME) != 0) {
            flags = flags or MediaCodec.BUFFER_FLAG_PARTIAL_FRAME
        }
        return flags
    }

    private fun findTrack(extractor: MediaExtractor, mimePrefix: String): Int {
        for (i in 0 until extractor.trackCount) {
            val fmt = extractor.getTrackFormat(i)
            val mime = fmt.getString(MediaFormat.KEY_MIME) ?: continue
            if (mime.startsWith(mimePrefix, ignoreCase = true)) {
                return i
            }
        }
        return -1
    }

    private fun isWebmOnly(videoMime: String, audioMime: String): Boolean {
        val isOpusOrVorbis = audioMime.contains("opus") || audioMime.contains("vorbis")
        val isVp8 = videoMime.contains("vp8")
        val isVp9OnOldApi = videoMime.contains("vp9") && Build.VERSION.SDK_INT < Build.VERSION_CODES.Q
        if (isOpusOrVorbis && (videoMime.isBlank() || videoMime.contains("vp8") || videoMime.contains("vp9"))) {
            return true
        }
        if (isVp8 || isVp9OnOldApi) {
            return true
        }
        Log.d(TAG, "Muxing video=$videoMime audio=$audioMime into MP4")
        return false
    }
}
