package com.sdm.mobile.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.InsertDriveFile
import androidx.compose.material.icons.rounded.Android
import androidx.compose.material.icons.rounded.Audiotrack
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCut
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.FolderZip
import androidx.compose.material.icons.rounded.HighQuality
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.PlaylistPlay
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.RangeSlider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.sdm.mobile.model.ClipRange
import com.sdm.mobile.model.MediaKind
import com.sdm.mobile.model.PlaylistEntry
import com.sdm.mobile.model.VideoInfo
import com.sdm.mobile.model.VideoQuality
import com.sdm.mobile.model.formatDuration
import com.sdm.mobile.model.formatTimestamp
import com.sdm.mobile.model.parseTimestamp
import kotlin.math.roundToLong
import com.sdm.mobile.storage.CookieStore
import com.sdm.mobile.storage.StoragePreferences
import com.sdm.mobile.ui.theme.SdmAccent
import com.sdm.mobile.ui.theme.SdmBorder
import com.sdm.mobile.ui.theme.SdmDim
import com.sdm.mobile.ui.theme.SdmError
import com.sdm.mobile.ui.theme.SdmIsDark
import com.sdm.mobile.ui.theme.SdmSurface
import com.sdm.mobile.ui.theme.SdmSurfaceAlt
import com.sdm.mobile.ui.theme.SdmText

/**
 * Video Download Options sheet shown when sharing from Facebook/Instagram/WhatsApp/YouTube
 * or pasting a link inside SDM Mobile.
 */
@Composable
fun QualityPickerCard(
    url: String,
    loading: Boolean,
    error: String?,
    videoInfo: VideoInfo?,
    onRetry: () -> Unit,
    onSignIn: () -> Unit,
    onOpenBrowser: () -> Unit,
    onLoadPlaylist: () -> Unit = {},
    onDismiss: () -> Unit,
    onDownload: (VideoInfo, VideoQuality, String, ClipRange?) -> Unit,
    onDownloadPlaylist: (VideoInfo, List<PlaylistEntry>, VideoQuality) -> Unit = { _, _, _ -> }
) {
    var selectedIdx by remember(videoInfo) { mutableIntStateOf(0) }
    var fileName by remember(videoInfo) { mutableStateOf(videoInfo?.title.orEmpty()) }
    var trimEnabled by remember(videoInfo) { mutableStateOf(false) }
    var startText by remember(videoInfo) { mutableStateOf("0:00") }
    var endText by remember(videoInfo) {
        mutableStateOf(formatTimestamp(videoInfo?.durationSec ?: 0L))
    }
    var sliderRange by remember(videoInfo) {
        val maxF = (videoInfo?.durationSec ?: 0L).coerceAtLeast(1L).toFloat()
        mutableStateOf(0f..maxF)
    }
    val selectedEntries = remember(videoInfo) {
        mutableStateMapOf<String, Boolean>().apply {
            videoInfo?.playlistEntries?.forEach { put(it.id, true) }
        }
    }
    val saveFolder by StoragePreferences.folderLabel.collectAsState()

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp),
        color = SdmSurface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp, vertical = 16.dp)
        ) {
            // Header row
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (videoInfo != null) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .background(SdmAccent.copy(alpha = 0.18f))
                            .padding(horizontal = 8.dp, vertical = 4.dp)
                    ) {
                        Text(
                            text = videoInfo.extractor,
                            color = SdmAccent,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                    Spacer(Modifier.width(10.dp))
                }
                Text(
                    text = when {
                        videoInfo?.isPlaylist == true -> "Playlist Download Options"
                        videoInfo?.isDirectFile == true -> "File Download"
                        else -> "Download Options"
                    },
                    color = SdmText,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f)
                )
                IconButton(onClick = onDismiss) {
                    Icon(Icons.Rounded.Close, contentDescription = "Close", tint = SdmDim)
                }
            }

            Spacer(Modifier.height(12.dp))

            when {
                loading -> {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 32.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        CircularProgressIndicator(color = SdmAccent, strokeWidth = 3.dp)
                        Spacer(Modifier.height(14.dp))
                        Text("Fetching download links & qualities…", color = SdmText, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = url,
                            color = SdmDim,
                            fontSize = 12.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                error != null -> {
                    val isBotGate = error.contains("cloudflare", ignoreCase = true) ||
                        error.contains("anti-bot", ignoreCase = true) ||
                        error.contains("impersonat", ignoreCase = true) ||
                        error.contains("captcha", ignoreCase = true)
                    val needsAuth = !isBotGate && CookieStore.isAuthError(error)
                    val siteName = CookieStore.siteLabelFor(url)
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 20.dp)
                    ) {
                        Text(
                            text = when {
                                isBotGate -> "Browser verification required"
                                needsAuth -> "$siteName login required"
                                else -> "Could not load video options"
                            },
                            color = if (isBotGate) SdmAccent else SdmError,
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 15.sp
                        )
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = when {
                                isBotGate -> "This website requires a browser check before loading its video. Open it in SDM's Built-in Browser, complete the check, and tap Play — SDM will detect the video automatically."
                                needsAuth -> "$siteName requires browser cookies to access this video. Sign in once below and SDM will retry automatically."
                                else -> error
                            },
                            color = SdmDim,
                            fontSize = 13.sp
                        )
                        Spacer(Modifier.height(16.dp))
                        if (needsAuth) {
                            Button(
                                onClick = onSignIn,
                                colors = ButtonDefaults.buttonColors(containerColor = SdmAccent),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text("Sign in to $siteName (Save Cookies)")
                            }
                            Spacer(Modifier.height(8.dp))
                            OutlinedButton(
                                onClick = onRetry,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text("Retry", color = SdmText)
                            }
                        } else {
                            Button(
                                onClick = onOpenBrowser,
                                colors = ButtonDefaults.buttonColors(containerColor = SdmAccent),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text("Open in Built-in Browser (Detect Video)")
                            }
                            Spacer(Modifier.height(8.dp))
                            OutlinedButton(
                                onClick = onRetry,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text("Retry", color = SdmText)
                            }
                        }
                    }
                }

                videoInfo != null && videoInfo.isPlaylist -> {
                    val chosenQuality = videoInfo.qualities.getOrNull(selectedIdx) ?: videoInfo.qualities.first()
                    val pickedEntries = videoInfo.playlistEntries.filter { selectedEntries[it.id] != false }
                    val allSelected = pickedEntries.size == videoInfo.playlistEntries.size

                    Text(
                        text = videoInfo.title,
                        color = SdmText,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(Modifier.height(8.dp))

                    // Quality preset chips
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        videoInfo.qualities.forEachIndexed { idx, q ->
                            FilterChip(
                                selected = selectedIdx == idx,
                                onClick = { selectedIdx = idx },
                                label = { Text(q.label, fontSize = 12.sp) },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = SdmAccent.copy(alpha = 0.22f),
                                    selectedLabelColor = SdmAccent,
                                    containerColor = SdmSurfaceAlt,
                                    labelColor = SdmDim
                                )
                            )
                        }
                    }

                    Spacer(Modifier.height(8.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "${pickedEntries.size} / ${videoInfo.playlistEntries.size} videos selected",
                            color = SdmDim,
                            fontSize = 12.sp,
                            modifier = Modifier.weight(1f)
                        )
                        TextButton(onClick = {
                            val next = !allSelected
                            videoInfo.playlistEntries.forEach { selectedEntries[it.id] = next }
                        }) {
                            Text(if (allSelected) "Deselect All" else "Select All", color = SdmAccent, fontSize = 12.sp)
                        }
                    }

                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f, fill = false)
                            .heightIn(max = 260.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        itemsIndexed(videoInfo.playlistEntries) { _, entry ->
                            val checked = selectedEntries[entry.id] != false
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(if (checked) SdmAccent.copy(alpha = 0.12f) else SdmSurfaceAlt)
                                    .clickable { selectedEntries[entry.id] = !checked }
                                    .padding(horizontal = 10.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Checkbox(
                                    checked = checked,
                                    onCheckedChange = { selectedEntries[entry.id] = it },
                                    colors = CheckboxDefaults.colors(checkedColor = SdmAccent)
                                )
                                if (!entry.thumbnailUrl.isNullOrBlank()) {
                                    AsyncImage(
                                        model = entry.thumbnailUrl,
                                        contentDescription = entry.title,
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier
                                            .size(width = 64.dp, height = 38.dp)
                                            .clip(RoundedCornerShape(6.dp))
                                            .background(Color.Black)
                                    )
                                    Spacer(Modifier.width(10.dp))
                                }
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = entry.title,
                                        color = SdmText,
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.Medium,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    val dur = formatDuration(entry.durationSec)
                                    if (dur.isNotEmpty()) {
                                        Text(dur, color = SdmDim, fontSize = 11.sp)
                                    }
                                }
                            }
                        }
                    }

                    Spacer(Modifier.height(14.dp))
                    Button(
                        onClick = { onDownloadPlaylist(videoInfo, pickedEntries, chosenQuality) },
                        enabled = pickedEntries.isNotEmpty(),
                        colors = ButtonDefaults.buttonColors(containerColor = SdmAccent),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                    ) {
                        Icon(Icons.Rounded.Download, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = "Download ${pickedEntries.size} Videos (${chosenQuality.label})",
                            fontWeight = FontWeight.SemiBold,
                            style = MaterialTheme.typography.labelLarge
                        )
                    }
                }

                videoInfo != null -> {
                    if (videoInfo.hasPlaylistSwitch) {
                        OutlinedButton(
                            onClick = onLoadPlaylist,
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Icon(Icons.Rounded.PlaylistPlay, contentDescription = null, tint = SdmAccent)
                            Spacer(Modifier.width(6.dp))
                            Text("Load Full Playlist", color = SdmAccent, fontWeight = FontWeight.SemiBold)
                        }
                        Spacer(Modifier.height(10.dp))
                    }
                    // Thumbnail + title card
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(SdmSurfaceAlt)
                            .padding(10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (!videoInfo.thumbnailUrl.isNullOrBlank()) {
                            AsyncImage(
                                model = videoInfo.thumbnailUrl,
                                contentDescription = videoInfo.title,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier
                                    .size(width = 104.dp, height = 62.dp)
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(Color.Black)
                            )
                            Spacer(Modifier.width(12.dp))
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = videoInfo.title,
                                color = SdmText,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                            val dur = formatDuration(videoInfo.durationSec)
                            if (dur.isNotEmpty()) {
                                Spacer(Modifier.height(4.dp))
                                Text(text = dur, color = SdmDim, fontSize = 12.sp)
                            }
                        }
                    }

                    Spacer(Modifier.height(10.dp))
                    OutlinedTextField(
                        value = fileName,
                        onValueChange = { fileName = it },
                        label = { Text("Save as (file name)", fontSize = 11.sp) },
                        leadingIcon = { Icon(Icons.Rounded.Edit, contentDescription = null, tint = SdmDim, modifier = Modifier.size(18.dp)) },
                        singleLine = true,
                        shape = RoundedCornerShape(10.dp),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = SdmAccent,
                            unfocusedBorderColor = SdmBorder,
                            focusedContainerColor = SdmSurfaceAlt,
                            unfocusedContainerColor = SdmSurfaceAlt
                        ),
                        modifier = Modifier.fillMaxWidth()
                    )

                    val supportsClip = !videoInfo.isPlaylist &&
                        (videoInfo.mediaKind == MediaKind.VIDEO || videoInfo.mediaKind == MediaKind.AUDIO) &&
                        videoInfo.durationSec > 0L
                    val maxDuration = videoInfo.durationSec
                    val parsedStart = parseTimestamp(startText)
                    val parsedEnd = parseTimestamp(endText)
                    val clipError: String? = if (!supportsClip || !trimEnabled) {
                        null
                    } else when {
                        parsedStart == null -> "Invalid start time (use MM:SS or HH:MM:SS)"
                        parsedEnd == null -> "Invalid end time (use MM:SS or HH:MM:SS)"
                        parsedStart < 0L -> "Start time cannot be negative"
                        parsedStart >= maxDuration -> "Start time must be less than ${formatTimestamp(maxDuration)}"
                        parsedEnd > maxDuration -> "End time cannot exceed video length (${formatTimestamp(maxDuration)})"
                        parsedEnd <= parsedStart -> "End time must be after start time"
                        else -> null
                    }
                    val validClipRange: ClipRange? =
                        if (supportsClip && trimEnabled && clipError == null && parsedStart != null && parsedEnd != null) {
                            if (parsedStart == 0L && parsedEnd == maxDuration) null
                            else ClipRange(parsedStart, parsedEnd)
                        } else null

                    if (supportsClip) {
                        Spacer(Modifier.height(10.dp))
                        val isDark = SdmIsDark
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(
                                    when {
                                        trimEnabled -> SdmAccent.copy(alpha = if (isDark) 0.20f else 0.12f)
                                        isDark -> Color(0xFF1F2733)
                                        else -> SdmSurfaceAlt
                                    }
                                )
                                .border(
                                    width = 1.5.dp,
                                    color = when {
                                        clipError != null -> SdmError
                                        trimEnabled -> SdmAccent
                                        else -> SdmAccent.copy(alpha = 0.45f)
                                    },
                                    shape = RoundedCornerShape(12.dp)
                                )
                                .padding(horizontal = 12.dp, vertical = 8.dp)
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { trimEnabled = !trimEnabled },
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.ContentCut,
                                    contentDescription = null,
                                    tint = if (trimEnabled && isDark) Color.White else SdmAccent,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(Modifier.width(8.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = "Download Portion (Trim)",
                                        color = SdmText,
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                    val sub = if (trimEnabled && clipError == null && parsedStart != null && parsedEnd != null) {
                                        "Clip: ${formatTimestamp(parsedEnd - parsedStart)} · Max: ${formatTimestamp(maxDuration)}"
                                    } else {
                                        "Select start & end time · Max: ${formatTimestamp(maxDuration)}"
                                    }
                                    Text(
                                        text = sub,
                                        color = SdmDim,
                                        fontSize = 11.sp
                                    )
                                }
                                Switch(
                                    checked = trimEnabled,
                                    onCheckedChange = { trimEnabled = it },
                                    colors = SwitchDefaults.colors(
                                        checkedThumbColor = Color.White,
                                        checkedTrackColor = SdmAccent,
                                        uncheckedThumbColor = SdmDim,
                                        uncheckedTrackColor = SdmSurface
                                    )
                                )
                            }

                            if (trimEnabled) {
                                Spacer(Modifier.height(4.dp))
                                RangeSlider(
                                    value = sliderRange,
                                    onValueChange = { range ->
                                        val s = range.start.roundToLong()
                                            .coerceIn(0L, (maxDuration - 1L).coerceAtLeast(0L))
                                        val e = range.endInclusive.roundToLong()
                                            .coerceIn((s + 1L).coerceAtMost(maxDuration), maxDuration)
                                        sliderRange = s.toFloat()..e.toFloat()
                                        startText = formatTimestamp(s)
                                        endText = formatTimestamp(e)
                                    },
                                    valueRange = 0f..maxDuration.toFloat(),
                                    colors = SliderDefaults.colors(
                                        thumbColor = SdmAccent,
                                        activeTrackColor = SdmAccent,
                                        inactiveTrackColor = SdmBorder
                                    ),
                                    modifier = Modifier.fillMaxWidth()
                                )

                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    OutlinedTextField(
                                        value = startText,
                                        onValueChange = { input ->
                                            val filtered = input.filter { it.isDigit() || it == ':' }.take(8)
                                            startText = filtered
                                            val s = parseTimestamp(filtered)
                                            val e = parseTimestamp(endText)
                                            if (s != null && s in 0L until maxDuration) {
                                                val clampedEnd = (e ?: maxDuration)
                                                    .coerceIn((s + 1L).coerceAtMost(maxDuration), maxDuration)
                                                sliderRange = s.toFloat()..clampedEnd.toFloat()
                                            }
                                        },
                                        label = { Text("From", fontSize = 11.sp) },
                                        placeholder = { Text("0:00", fontSize = 12.sp) },
                                        isError = parsedStart == null || parsedStart < 0L || parsedStart >= maxDuration,
                                        singleLine = true,
                                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Ascii),
                                        shape = RoundedCornerShape(10.dp),
                                        colors = OutlinedTextFieldDefaults.colors(
                                            focusedBorderColor = SdmAccent,
                                            unfocusedBorderColor = SdmBorder,
                                            errorBorderColor = SdmError,
                                            focusedContainerColor = SdmSurface,
                                            unfocusedContainerColor = SdmSurface
                                        ),
                                        modifier = Modifier.weight(1f)
                                    )
                                    OutlinedTextField(
                                        value = endText,
                                        onValueChange = { input ->
                                            val filtered = input.filter { it.isDigit() || it == ':' }.take(8)
                                            endText = filtered
                                            val e = parseTimestamp(filtered)
                                            val s = parseTimestamp(startText)
                                            if (e != null && e in 1L..maxDuration) {
                                                val clampedStart = (s ?: 0L)
                                                    .coerceIn(0L, (e - 1L).coerceAtLeast(0L))
                                                sliderRange = clampedStart.toFloat()..e.toFloat()
                                            }
                                        },
                                        label = { Text("To (max ${formatTimestamp(maxDuration)})", fontSize = 11.sp) },
                                        placeholder = { Text(formatTimestamp(maxDuration), fontSize = 12.sp) },
                                        isError = parsedEnd == null || parsedEnd > maxDuration || (parsedStart != null && parsedEnd <= parsedStart),
                                        singleLine = true,
                                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Ascii),
                                        shape = RoundedCornerShape(10.dp),
                                        colors = OutlinedTextFieldDefaults.colors(
                                            focusedBorderColor = SdmAccent,
                                            unfocusedBorderColor = SdmBorder,
                                            errorBorderColor = SdmError,
                                            focusedContainerColor = SdmSurface,
                                            unfocusedContainerColor = SdmSurface
                                        ),
                                        modifier = Modifier.weight(1f)
                                    )
                                }

                                if (clipError != null) {
                                    Spacer(Modifier.height(6.dp))
                                    Text(
                                        text = clipError,
                                        color = SdmError,
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.Medium
                                    )
                                }
                            }
                        }
                    }

                    Spacer(Modifier.height(12.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = when {
                                videoInfo.qualities.any { it.directUrl != null } -> "Videos Found on Page"
                                videoInfo.isDirectFile -> "Download Method"
                                else -> "Available Qualities"
                            },
                            color = SdmDim,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.weight(1f)
                        )
                        Icon(
                            imageVector = Icons.Rounded.Folder,
                            contentDescription = null,
                            tint = SdmDim,
                            modifier = Modifier.size(14.dp)
                        )
                        Spacer(Modifier.width(4.dp))
                        Text(
                            text = saveFolder,
                            color = SdmDim,
                            fontSize = 11.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Spacer(Modifier.height(8.dp))

                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f, fill = false)
                            .heightIn(max = if (trimEnabled) 180.dp else 280.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        itemsIndexed(videoInfo.qualities) { index, q ->
                            val selected = index == selectedIdx
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(if (selected) SdmAccent.copy(alpha = 0.16f) else SdmSurfaceAlt)
                                    .border(
                                        width = if (selected) 1.5.dp else 0.dp,
                                        color = if (selected) SdmAccent else Color.Transparent,
                                        shape = RoundedCornerShape(10.dp)
                                    )
                                    .clickable { selectedIdx = index }
                                    .padding(horizontal = 14.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                val icon = when {
                                    q.isDirectFile -> when (videoInfo.mediaKind) {
                                        MediaKind.APP -> Icons.Rounded.Android
                                        MediaKind.AUDIO -> Icons.Rounded.Audiotrack
                                        MediaKind.ARCHIVE -> Icons.Rounded.FolderZip
                                        MediaKind.DOCUMENT -> Icons.Rounded.Description
                                        MediaKind.IMAGE -> Icons.Rounded.Image
                                        MediaKind.VIDEO -> Icons.Rounded.HighQuality
                                        MediaKind.FILE -> Icons.AutoMirrored.Rounded.InsertDriveFile
                                    }
                                    q.isAudioOnly -> Icons.Rounded.Audiotrack
                                    else -> Icons.Rounded.HighQuality
                                }
                                Icon(
                                    imageVector = icon,
                                    contentDescription = null,
                                    tint = if (selected) SdmAccent else SdmDim,
                                    modifier = Modifier.size(20.dp)
                                )
                                Spacer(Modifier.width(12.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = q.label,
                                        color = SdmText,
                                        fontSize = 14.sp,
                                        fontWeight = FontWeight.Medium
                                    )
                                    Text(
                                        text = q.detail,
                                        color = SdmDim,
                                        fontSize = 12.sp
                                    )
                                }
                                if (selected) {
                                    Icon(
                                        imageVector = Icons.Rounded.CheckCircle,
                                        contentDescription = "Selected",
                                        tint = SdmAccent,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                            }
                        }
                    }

                    Spacer(Modifier.height(16.dp))
                    val chosen = videoInfo.qualities.getOrNull(selectedIdx)
                    val isDarkBtn = SdmIsDark
                    val primaryBtnBg = if (isDarkBtn) Color(0xFFF8FAFC) else Color(0xFF0F172A)
                    val primaryBtnFg = if (isDarkBtn) Color(0xFF0F172A) else Color(0xFFF8FAFC)
                    Button(
                        onClick = {
                            if (chosen != null && clipError == null) {
                                val finalName = fileName.trim().ifBlank { videoInfo.title }
                                onDownload(videoInfo, chosen, finalName, validClipRange)
                            }
                        },
                        enabled = chosen != null && clipError == null,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = primaryBtnBg,
                            contentColor = primaryBtnFg
                        ),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(50.dp)
                    ) {
                        Icon(
                            Icons.Rounded.Download,
                            contentDescription = null,
                            tint = if (isDarkBtn) Color(0xFF2563EB) else Color(0xFF60A5FA)
                        )
                        Spacer(Modifier.width(8.dp))
                        val btnLabel = when {
                            chosen == null -> "Download"
                            validClipRange != null -> "Download Clip (${validClipRange.formatLabel()})"
                            else -> "Download ${chosen.label}"
                        }
                        Text(
                            text = btnLabel,
                            color = primaryBtnFg,
                            fontWeight = FontWeight.ExtraBold,
                            style = MaterialTheme.typography.labelLarge
                        )
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
        }
    }
}
