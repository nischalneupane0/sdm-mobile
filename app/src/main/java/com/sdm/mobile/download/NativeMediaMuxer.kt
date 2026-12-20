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
        clipEndSec: Long? = null,
        allowPartial: Boolean = false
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
            val audioFmt = when {
                audioTrackIdx >= 0 -> audioExtractor!!.getTrackFormat(audioTrackIdx)
                embeddedAudioIdx >= 0 -> videoExtractor.getTrackFormat(embeddedAudioIdx)
                else -> null
            }
            val audioMime = audioFmt?.getString(MediaFormat.KEY_MIME).orEmpty().lowercase()
            if (audioFmt != null) {
                val csd0 = audioFmt.getByteBuffer("csd-0")
                Log.i(TAG, "Audio track: mime=$audioMime file=${audioFile?.length() ?: 0}B csd0=${csd0?.remaining() ?: -1}B")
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
                    if (videoMime.contains("av01") && fmt.getByteBuffer("csd-0") == null) {
                        error("AV1 track missing csd-0 config for MediaMuxer")
                    }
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
                val isTrimming = startUs != null || endUs != null
                val maxSampleBuf = maxOf(
                    BUFFER_SIZE,
                    if (videoTrackIdx >= 0) videoExtractor.getTrackFormat(videoTrackIdx).run {
                        if (containsKey(MediaFormat.KEY_MAX_INPUT_SIZE)) getInteger(MediaFormat.KEY_MAX_INPUT_SIZE) else 0
                    } else 0
                )
                val buffer = ByteBuffer.allocateDirect(maxSampleBuf)
                val info = MediaCodec.BufferInfo()

                if (videoTrackIdx >= 0 && outVideoTrack >= 0 && audioTrackIdx >= 0 && outAudioTrack >= 0 && audioExtractor != null) {
                    // Interleave video & audio by timestamp so Android's MPEG4Writer never stalls on track drift
                    videoExtractor.selectTrack(videoTrackIdx)
                    audioExtractor.selectTrack(audioTrackIdx)
                    if (startUs != null && startUs > 0L) {
                        videoExtractor.seekTo(startUs, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
                        val vStart = videoExtractor.sampleTime.coerceAtLeast(0L)
                        audioExtractor.seekTo(vStart, MediaExtractor.SEEK_TO_CLOSEST_SYNC)
                    }
                    val basePtsUs = if (isTrimming) videoExtractor.sampleTime.coerceAtLeast(0L) else 0L
                    interleaveTracks(
                        videoExtractor = videoExtractor,
                        audioExtractor = audioExtractor,
                        muxer = muxer,
                        outVideoTrack = outVideoTrack,
                        outAudioTrack = outAudioTrack,
                        buffer = buffer,
                        info = info,
                        basePtsUs = basePtsUs,
                        endUs = endUs,
                        allowPartial = allowPartial
                    )
                    videoExtractor.unselectTrack(videoTrackIdx)
                    audioExtractor.unselectTrack(audioTrackIdx)
                } else {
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
                            overrideBasePtsUs = if (isTrimming) null else 0L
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
                            overrideBasePtsUs = if (isTrimming && videoTrackIdx >= 0) basePtsUs else if (isTrimming) null else 0L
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
                            overrideBasePtsUs = if (isTrimming && videoTrackIdx >= 0) basePtsUs else if (isTrimming) null else 0L
                        )
                        videoExtractor.unselectTrack(embeddedAudioIdx)
                    }
                }

                muxer.stop()
                if (!finalOutput.exists() || finalOutput.length() < 1024L) {
                    error("Muxed output file is empty or unreadable")
                }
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

    private fun interleaveTracks(
        videoExtractor: MediaExtractor,
        audioExtractor: MediaExtractor,
        muxer: MediaMuxer,
        outVideoTrack: Int,
        outAudioTrack: Int,
        buffer: ByteBuffer,
        info: MediaCodec.BufferInfo,
        basePtsUs: Long,
        endUs: Long?,
        allowPartial: Boolean = false
    ) {
        var videoDone = false
        var audioDone = false
        var videoSamples = 0
        var audioSamples = 0
        var lastAudioPts = -1L

        while (!videoDone || !audioDone) {
            val vPts = if (!videoDone) videoExtractor.sampleTime else Long.MAX_VALUE
            val aPts = if (!audioDone) audioExtractor.sampleTime else Long.MAX_VALUE

            val vValid = !videoDone && vPts >= 0L && (endUs == null || vPts <= endUs)
            val aValid = !audioDone && aPts >= 0L && (endUs == null || aPts <= endUs)

            if (!videoDone && !vValid) {
                videoDone = true
                continue
            }
            if (!audioDone && !aValid) {
                // On some fragmented MP4 audio streams (e.g. Facebook HE-AAC), sampleTime can briefly
                // report < 0 before the first valid sample; check readSampleData once before giving up.
                buffer.clear()
                val probeSize = audioExtractor.readSampleData(buffer, 0)
                if (probeSize < 0) {
                    audioDone = true
                    continue
                }
                if (endUs != null && aPts > endUs) {
                    audioDone = true
                    continue
                }
                if (!audioExtractor.advance()) {
                    audioDone = true
                }
                continue
            }
            if (videoDone && audioDone) break

            val writeVideo = !videoDone && (audioDone || vPts <= aPts)
            val ext = if (writeVideo) videoExtractor else audioExtractor
            val trackIdx = if (writeVideo) outVideoTrack else outAudioTrack
            val pts = if (writeVideo) vPts else aPts

            buffer.clear()
            val sampleSize = runCatching { ext.readSampleData(buffer, 0) }.getOrDefault(-1)
            if (sampleSize < 0) {
                if (writeVideo) videoDone = true else audioDone = true
                continue
            }
            if (sampleSize > 0 && pts >= basePtsUs) {
                info.offset = 0
                info.size = sampleSize
                info.presentationTimeUs = (pts - basePtsUs).coerceAtLeast(0L)
                info.flags = mapSampleFlags(ext.sampleFlags)
                buffer.position(0)
                buffer.limit(sampleSize)
                try {
                    muxer.writeSampleData(trackIdx, buffer, info)
                    if (writeVideo) {
                        videoSamples++
                    } else {
                        audioSamples++
                        lastAudioPts = info.presentationTimeUs
                    }
                } catch (e: Exception) {
                    if (allowPartial) {
                        if (writeVideo) videoDone = true else audioDone = true
                        continue
                    } else {
                        throw e
                    }
                }
            }
            if (!ext.advance()) {
                if (writeVideo) videoDone = true else audioDone = true
            }
        }
        Log.i(TAG, "interleaveTracks done: videoSamples=$videoSamples audioSamples=$audioSamples lastAudioPtsUs=$lastAudioPts allowPartial=$allowPartial")
        if (!allowPartial && outAudioTrack >= 0 && audioSamples == 0) {
            error("Audio track produced 0 samples during muxing")
        }
        if (allowPartial && videoSamples == 0 && audioSamples == 0) {
            error("No playable frames downloaded yet")
        }
    }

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

            // Preserve exact B-frame presentation timestamps (do NOT clamp non-monotonic PTS,
            // as H.264/H.265/VP9 B-frames intentionally have out-of-order PTS in decode order).
            val adjustedPts = (sampleTimeUs - firstPtsUs).coerceAtLeast(0L)

            info.offset = 0
            info.size = sampleSize
            info.presentationTimeUs = adjustedPts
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

    /**
     * Checks the actual video track MIME inside a media file (since sites like Facebook can wrap VP9 in .mp4).
     */
    fun isWebmTrackFile(file: File): Boolean {
        if (file.extension.equals("webm", ignoreCase = true)) return true
        val ex = MediaExtractor()
        return try {
            ex.setDataSource(file.absolutePath)
            val vIdx = findTrack(ex, "video/")
            if (vIdx >= 0) {
                val mime = ex.getTrackFormat(vIdx).getString(MediaFormat.KEY_MIME).orEmpty().lowercase()
                mime.contains("vp9") || mime.contains("vp8")
            } else false
        } catch (_: Exception) {
            false
        } finally {
            runCatching { ex.release() }
        }
    }

    private fun isWebmOnly(videoMime: String, audioMime: String): Boolean {
        val isWebmVideo = videoMime.contains("vp9") || videoMime.contains("vp8")
        val isWebmAudio = audioMime.contains("opus") || audioMime.contains("vorbis")
        val isAacAudio = audioMime.contains("mp4a") || audioMime.contains("aac")
        // WebM container does NOT support AAC audio; Android 10+ MediaMuxer supports VP9 + AAC in MP4.
        if (isWebmAudio || (isWebmVideo && !isAacAudio)) {
            Log.d(TAG, "Muxing video=$videoMime audio=$audioMime into WebM")
            return true
        }
        Log.d(TAG, "Muxing video=$videoMime audio=$audioMime into MP4")
        return false
    }
}
