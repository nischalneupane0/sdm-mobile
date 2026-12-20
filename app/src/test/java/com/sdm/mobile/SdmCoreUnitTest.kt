package com.sdm.mobile

import com.sdm.mobile.extract.VideoExtractor
import com.sdm.mobile.extract.YouTubeFastExtractor
import com.sdm.mobile.model.ClipRange
import com.sdm.mobile.model.DownloadTask
import com.sdm.mobile.model.formatBytes
import com.sdm.mobile.model.formatDuration
import com.sdm.mobile.model.formatTimestamp
import com.sdm.mobile.model.formatYtDlpTimestamp
import com.sdm.mobile.model.parseTimestamp
import com.sdm.mobile.model.sanitizeFileName
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SdmCoreUnitTest {

    @Test
    fun extractUrl_findsCleanUrlFromSharedText() {
        assertEquals(
            "https://youtu.be/dQw4w9WgXcQ",
            VideoExtractor.extractUrl("Check this out! https://youtu.be/dQw4w9WgXcQ.")
        )
        assertEquals(
            "https://www.instagram.com/reel/abc123/",
            VideoExtractor.extractUrl("Watch (https://www.instagram.com/reel/abc123/)")
        )
        assertNull(VideoExtractor.extractUrl("no links here"))
        assertNull(VideoExtractor.extractUrl(null))
    }

    @Test
    fun parseAndFormatTimestamps_roundTripProperly() {
        assertEquals(0L, parseTimestamp("0:00"))
        assertEquals(75L, parseTimestamp("1:15"))
        assertEquals(3661L, parseTimestamp("1:01:01"))
        assertNull(parseTimestamp("1:75"))
        assertNull(parseTimestamp("bad"))

        assertEquals("1:15", formatTimestamp(75L))
        assertEquals("1:01:01", formatTimestamp(3661L))
        assertEquals("00:01:15", formatYtDlpTimestamp(75L))
        assertEquals("0:15–1:30", ClipRange(15L, 90L).formatLabel())
    }

    @Test
    fun formatBytesAndDuration_areAccurate() {
        assertEquals("512 B", formatBytes(512L))
        assertEquals("2 KB", formatBytes(2048L))
        assertEquals("1.5 MB", formatBytes((1.5 * 1024 * 1024).toLong()))
        assertEquals("", formatBytes(null))
        assertEquals("2:05", formatDuration(125L))
        assertEquals("", formatDuration(0L))
    }

    @Test
    fun sanitizeFileName_stripsIllegalCharactersAndPreservesFullLongNames() {
        assertEquals("My_Video_2026_1080p", sanitizeFileName("  My:Video/2026*1080p  "))
        val longTitle = "A".repeat(200)
        assertEquals(longTitle, sanitizeFileName(longTitle))
    }

    @Test
    fun downloadTask_clipRangeValidation() {
        val valid = DownloadTask(
            url = "https://example.com/v.mp4",
            title = "Test",
            extractor = "Web",
            thumbnailUrl = null,
            qualityLabel = "1080p",
            formatSelector = "best",
            isAudioOnly = false,
            clipStartSec = 10L,
            clipEndSec = 45L
        )
        assertTrue(valid.hasClipRange)

        val invalid = valid.copy(clipStartSec = 50L, clipEndSec = 45L)
        assertFalse(invalid.hasClipRange)
    }

    @Test
    fun resolveCleanTitle_replacesHlsAndBlankWithUntitledAndPreservesRealNames() {
        assertEquals("Untitled", VideoExtractor.resolveCleanTitle("hls", "master", ""))
        assertEquals("Untitled", VideoExtractor.resolveCleanTitle("HLS / DASH", "index.m3u8", "New tab"))
        assertEquals("My Awesome Video", VideoExtractor.resolveCleanTitle("hls", "My Awesome Video"))
        assertEquals("Documentary Ep 1", VideoExtractor.resolveCleanTitle("Documentary Ep 1", "playlist"))
    }

    @Test
    fun youTubeFastExtractor_extractsVideoIdFromAllFormats() {
        assertEquals("dQw4w9WgXcQ", YouTubeFastExtractor.extractVideoId("https://www.youtube.com/watch?v=dQw4w9WgXcQ&t=12s"))
        assertEquals("dQw4w9WgXcQ", YouTubeFastExtractor.extractVideoId("https://m.youtube.com/watch?v=dQw4w9WgXcQ"))
        assertEquals("dQw4w9WgXcQ", YouTubeFastExtractor.extractVideoId("https://youtu.be/dQw4w9WgXcQ?si=abc"))
        assertEquals("jNQXAC9IVRw", YouTubeFastExtractor.extractVideoId("https://www.youtube.com/shorts/jNQXAC9IVRw"))
        assertEquals("jNQXAC9IVRw", YouTubeFastExtractor.extractVideoId("https://music.youtube.com/watch?v=jNQXAC9IVRw"))
        assertNull(YouTubeFastExtractor.extractVideoId("https://www.youtube.com/playlist?list=PL123"))
        assertNull(YouTubeFastExtractor.extractVideoId("https://www.instagram.com/reel/abc123/"))
    }
}
