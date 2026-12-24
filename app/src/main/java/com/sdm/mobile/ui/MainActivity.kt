package com.sdm.mobile.ui

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.InsertDriveFile
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Android
import androidx.compose.material.icons.rounded.Audiotrack
import androidx.compose.material.icons.rounded.ClearAll
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.FolderZip
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Inbox
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Replay
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.core.graphics.drawable.toBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.sdm.mobile.SdmApp
import com.sdm.mobile.download.DownloadRepository
import com.sdm.mobile.download.DownloadService
import com.sdm.mobile.download.PartialPreviewBuilder
import com.sdm.mobile.extract.VideoExtractor
import com.sdm.mobile.model.DownloadStatus
import com.sdm.mobile.model.DownloadTask
import com.sdm.mobile.model.MediaKind
import com.sdm.mobile.model.VideoInfo
import com.sdm.mobile.model.formatSpeed
import com.sdm.mobile.model.sanitizeFileName
import com.sdm.mobile.storage.CookieStore
import com.sdm.mobile.storage.StoragePreferences
import com.sdm.mobile.ui.theme.SdmAccent
import com.sdm.mobile.ui.theme.SdmBorder
import com.sdm.mobile.ui.theme.SdmDim
import com.sdm.mobile.ui.theme.SdmError
import com.sdm.mobile.ui.theme.SdmIsDark
import com.sdm.mobile.ui.theme.SdmSuccess
import com.sdm.mobile.ui.theme.SdmSurface
import com.sdm.mobile.ui.theme.SdmSurfaceAlt
import com.sdm.mobile.ui.theme.SdmText
import com.sdm.mobile.ui.theme.SdmTheme
import com.sdm.mobile.ui.theme.SdmWarn
import com.sdm.mobile.ui.theme.SdmWindow
import com.yausername.youtubedl_android.YoutubeDL
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MainActivity : ComponentActivity() {
    private var externalBrowserUrl by mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        externalBrowserUrl = intent?.getStringExtra(EXTRA_OPEN_BROWSER_URL)
        setContent {
            SdmTheme {
                SdmMainScreen(
                    externalBrowserUrl = externalBrowserUrl,
                    onExternalBrowserUrlConsumed = { externalBrowserUrl = null }
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        intent.getStringExtra(EXTRA_OPEN_BROWSER_URL)?.let { url ->
            externalBrowserUrl = url
        }
    }

    companion object {
        const val EXTRA_OPEN_BROWSER_URL = "extra_open_browser_url"

        fun createOpenBrowserIntent(context: Context, url: String): Intent =
            Intent(context, MainActivity::class.java).apply {
                putExtra(EXTRA_OPEN_BROWSER_URL, url)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SdmMainScreen(
    externalBrowserUrl: String? = null,
    onExternalBrowserUrlConsumed: () -> Unit = {}
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val tasks by DownloadRepository.tasks.collectAsState()
    val speedHistory by DownloadRepository.speedHistory.collectAsState()
    val engineReady by SdmApp.engineReady.collectAsState()
    val storageFolder by StoragePreferences.folderLabel.collectAsState()
    val hasCustomFolder by StoragePreferences.hasCustomFolder.collectAsState()
    val connections by StoragePreferences.connections.collectAsState()
    val savedCookieSites by CookieStore.savedSites.collectAsState()
    val defaultPlayerPkg by StoragePreferences.defaultPlayerPackage.collectAsState()
    val defaultPlayerLabel by StoragePreferences.defaultPlayerLabel.collectAsState()
    val themeMode by StoragePreferences.themeMode.collectAsState()

    var urlInput by remember { mutableStateOf("") }
    // Bottom nav tab: 0 = Downloads, 1 = Browser (persistent WebView kept alive across switches)
    var mainTab by remember { mutableIntStateOf(0) }
    var browserInitialized by remember { mutableStateOf(false) }
    var browserIncognito by remember { mutableStateOf(false) }
    var browserPendingUrl by remember { mutableStateOf<String?>(null) }

    fun openInBrowserTab(url: String? = null, incognito: Boolean? = null) {
        if (incognito != null) browserIncognito = incognito
        if (!url.isNullOrBlank()) browserPendingUrl = url
        browserInitialized = true
        mainTab = 1
    }

    LaunchedEffect(externalBrowserUrl) {
        val target = externalBrowserUrl ?: return@LaunchedEffect
        openInBrowserTab(url = target)
        onExternalBrowserUrlConsumed()
    }

    var showStorageSettings by remember { mutableStateOf(false) }
    var showPlayerPicker by remember { mutableStateOf(false) }
    var showClearLoginsConfirm by remember { mutableStateOf(false) }
    var showMoreMenu by remember { mutableStateOf(false) }
    var renameTarget by remember { mutableStateOf<DownloadTask?>(null) }
    var renameText by remember { mutableStateOf("") }
    var deleteTarget by remember { mutableStateOf<DownloadTask?>(null) }
    var deleteSourceFile by remember { mutableStateOf(false) }

    // 0 = All, 1 = Active, 2 = Completed, 3 = Paused / Stopped
    var filterTab by remember { mutableIntStateOf(0) }

    // Video / File quality picker modal state
    var inspectUrl by remember { mutableStateOf<String?>(null) }
    var inspectIncognito by remember { mutableStateOf(false) }
    var inspectLoading by remember { mutableStateOf(false) }
    var inspectError by remember { mutableStateOf<String?>(null) }
    var inspectInfo by remember { mutableStateOf<VideoInfo?>(null) }
    var retryNonce by remember { mutableIntStateOf(0) }
    var inspectForcePlaylist by remember { mutableStateOf(false) }

    // Exiting from the Downloads tab should always go to the Home launcher / app drawer
    // rather than returning to a previous app task (e.g., Mi Browser).
    BackHandler(
        enabled = mainTab == 0 &&
            inspectUrl == null &&
            !showStorageSettings &&
            !showPlayerPicker &&
            !showClearLoginsConfirm &&
            !showMoreMenu &&
            renameTarget == null &&
            deleteTarget == null
    ) {
        val homeIntent = Intent(Intent.ACTION_MAIN).apply {
            addCategory(Intent.CATEGORY_HOME)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        runCatching { context.startActivity(homeIntent) }
    }

    // Sample aggregate download speed only while downloads are active (zero CPU when idle)
    val hasActiveDownloads = remember(tasks) {
        tasks.any {
            it.status == DownloadStatus.DOWNLOADING ||
                it.status == DownloadStatus.RESUMING ||
                it.status == DownloadStatus.QUEUED ||
                it.status == DownloadStatus.MERGING
        }
    }
    LaunchedEffect(hasActiveDownloads) {
        if (!hasActiveDownloads) {
            DownloadRepository.sampleTotalSpeed()
            return@LaunchedEffect
        }
        while (true) {
            DownloadRepository.sampleTotalSpeed()
            delay(1000L)
        }
    }

    val folderPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocumentTree()
    ) { uri ->
        if (uri != null) {
            StoragePreferences.setCustomFolder(context, uri)
            Toast.makeText(
                context,
                "Default storage set to ${StoragePreferences.folderLabel.value}",
                Toast.LENGTH_SHORT
            ).show()
        }
    }

    val loginLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) {
        if (inspectUrl != null) retryNonce++
    }

    val notifLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) {}
    LaunchedEffect(Unit) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    LaunchedEffect(inspectUrl, retryNonce, inspectForcePlaylist, inspectIncognito) {
        val target = inspectUrl ?: return@LaunchedEffect
        val cookiesPath = if (inspectIncognito) null else CookieStore.cookiesPathForUrl(target)
        val cached = if (retryNonce == 0) {
            VideoExtractor.getCached(target, cookiesPath = cookiesPath, forcePlaylist = inspectForcePlaylist)
        } else null
        if (cached != null) {
            inspectInfo = cached
            inspectError = null
            inspectLoading = false
            return@LaunchedEffect
        }
        inspectLoading = true
        inspectError = null
        inspectInfo = null
        VideoExtractor.inspect(
            target,
            cookiesPath = cookiesPath,
            forcePlaylist = inspectForcePlaylist,
            bypassCache = retryNonce > 0
        )
            .onSuccess {
                inspectInfo = it
                inspectLoading = false
            }
            .onFailure {
                inspectError = it.message ?: "Failed to inspect link"
                inspectLoading = false
            }
    }

    val activeTasks = remember(tasks) {
        tasks.filter {
            it.status == DownloadStatus.QUEUED ||
                it.status == DownloadStatus.RESUMING ||
                it.status == DownloadStatus.DOWNLOADING ||
                it.status == DownloadStatus.MERGING
        }
    }
    val completedTasks = remember(tasks) {
        tasks.filter { it.status == DownloadStatus.COMPLETED }
    }
    val pausedTasks = remember(tasks) {
        tasks.filter {
            it.status == DownloadStatus.PAUSED ||
                it.status == DownloadStatus.FAILED ||
                it.status == DownloadStatus.CANCELLED
        }
    }
    val filtered = remember(tasks, filterTab) {
        when (filterTab) {
            1 -> activeTasks
            2 -> completedTasks
            3 -> pausedTasks
            else -> tasks
        }
    }
    val totalSpeedBps = remember(activeTasks) {
        activeTasks.sumOf { it.speedBps }
    }

    Scaffold(
        containerColor = SdmWindow,
        topBar = {
            if (mainTab == 0) {
                TopAppBar(
                    title = {
                        Column {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    text = "SDM",
                                    fontWeight = FontWeight.ExtraBold,
                                    fontSize = 19.sp,
                                    color = SdmText
                                )
                                Spacer(Modifier.width(7.dp))
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(5.dp))
                                        .background(SdmAccent.copy(alpha = 0.18f))
                                        .padding(horizontal = 6.dp, vertical = 2.dp)
                                ) {
                                    Text(
                                        text = "${connections}x",
                                        color = SdmAccent,
                                        fontSize = 10.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                            }
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Box(
                                    modifier = Modifier
                                        .size(6.dp)
                                        .clip(CircleShape)
                                        .background(if (engineReady) SdmSuccess else SdmWarn)
                                )
                                Spacer(Modifier.width(5.dp))
                                Text(
                                    text = if (engineReady) storageFolder else "Initializing engine…",
                                    color = SdmDim,
                                    fontSize = 11.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    },
                    actions = {
                        IconButton(onClick = {
                            val target = VideoExtractor.extractUrl(urlInput)
                            openInBrowserTab(url = target)
                        }) {
                            Icon(Icons.Rounded.Public, contentDescription = "Built-in Browser", tint = SdmDim)
                        }
                        IconButton(onClick = { showStorageSettings = true }) {
                            Icon(Icons.Rounded.Settings, contentDescription = "Settings", tint = SdmDim)
                        }
                        Box {
                            IconButton(onClick = { showMoreMenu = true }) {
                                Icon(Icons.Rounded.MoreVert, contentDescription = "More Actions", tint = SdmDim)
                            }
                            DropdownMenu(
                                expanded = showMoreMenu,
                                onDismissRequest = { showMoreMenu = false },
                                containerColor = SdmSurface
                            ) {
                                DropdownMenuItem(
                                    text = { Text("Incognito browser", color = SdmText) },
                                    leadingIcon = { Icon(Icons.Rounded.VisibilityOff, null, tint = Color(0xFFC084FC)) },
                                    onClick = {
                                        showMoreMenu = false
                                        val target = VideoExtractor.extractUrl(urlInput)
                                        openInBrowserTab(url = target, incognito = true)
                                    }
                                )
                                HorizontalDivider(color = SdmBorder)
                                DropdownMenuItem(
                                    text = { Text("Pause all", color = SdmText) },
                                    leadingIcon = { Icon(Icons.Rounded.Pause, null, tint = SdmDim) },
                                    onClick = {
                                        showMoreMenu = false
                                        DownloadService.pauseAll(context)
                                    }
                                )
                                DropdownMenuItem(
                                    text = { Text("Resume all", color = SdmText) },
                                    leadingIcon = { Icon(Icons.Rounded.PlayArrow, null, tint = SdmDim) },
                                    onClick = {
                                        showMoreMenu = false
                                        DownloadService.resumeAll(context)
                                    }
                                )
                                HorizontalDivider(color = SdmBorder)
                                DropdownMenuItem(
                                    text = { Text("Clear completed", color = SdmText) },
                                    leadingIcon = { Icon(Icons.Rounded.ClearAll, null, tint = SdmDim) },
                                    onClick = {
                                        showMoreMenu = false
                                        DownloadRepository.clearCompleted()
                                    }
                                )
                                DropdownMenuItem(
                                    text = { Text("Clear paused", color = SdmText) },
                                    leadingIcon = { Icon(Icons.Rounded.Delete, null, tint = SdmDim) },
                                    onClick = {
                                        showMoreMenu = false
                                        DownloadRepository.clearPaused()
                                    }
                                )
                                HorizontalDivider(color = SdmBorder)
                                DropdownMenuItem(
                                    text = { Text("Update yt-dlp engine", color = SdmText) },
                                    leadingIcon = { Icon(Icons.Rounded.Refresh, null, tint = SdmAccent) },
                                    onClick = {
                                        showMoreMenu = false
                                        scope.launch {
                                            Toast.makeText(context, "Updating yt-dlp…", Toast.LENGTH_SHORT).show()
                                            val status = withContext(Dispatchers.IO) {
                                                runCatching { YoutubeDL.getInstance().updateYoutubeDL(context) }
                                            }
                                            val msg = status.fold(
                                                onSuccess = { "yt-dlp update: $it" },
                                                onFailure = { "Update failed: ${it.message}" }
                                            )
                                            Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                                        }
                                    }
                                )
                            }
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(containerColor = SdmSurface)
                )
            }
        },
        bottomBar = {
            NavigationBar(
                containerColor = SdmSurface,
                tonalElevation = 0.dp
            ) {
                NavigationBarItem(
                    selected = mainTab == 0,
                    onClick = { mainTab = 0 },
                    icon = {
                        BadgedBox(
                            badge = {
                                if (activeTasks.isNotEmpty()) {
                                    Badge(containerColor = SdmAccent, contentColor = Color.White) {
                                        Text("${activeTasks.size}", fontSize = 10.sp)
                                    }
                                }
                            }
                        ) {
                            Icon(Icons.Rounded.Download, contentDescription = "Downloads")
                        }
                    },
                    label = { Text("Downloads", fontSize = 12.sp) },
                    colors = NavigationBarItemDefaults.colors(
                        selectedIconColor = SdmAccent,
                        selectedTextColor = SdmAccent,
                        indicatorColor = SdmAccent.copy(alpha = 0.16f),
                        unselectedIconColor = SdmDim,
                        unselectedTextColor = SdmDim
                    )
                )
                val browserAccent = if (browserIncognito) Color(0xFFC084FC) else SdmAccent
                NavigationBarItem(
                    selected = mainTab == 1,
                    onClick = { openInBrowserTab() },
                    icon = {
                        Icon(
                            imageVector = if (browserIncognito) Icons.Rounded.VisibilityOff else Icons.Rounded.Public,
                            contentDescription = "Browser"
                        )
                    },
                    label = { Text(if (browserIncognito) "Incognito" else "Browser", fontSize = 12.sp) },
                    colors = NavigationBarItemDefaults.colors(
                        selectedIconColor = browserAccent,
                        selectedTextColor = browserAccent,
                        indicatorColor = browserAccent.copy(alpha = 0.16f),
                        unselectedIconColor = SdmDim,
                        unselectedTextColor = SdmDim
                    )
                )
            }
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            if (browserInitialized) {
                SdmBrowserPane(
                    visible = mainTab == 1,
                    incognito = browserIncognito,
                    pendingUrl = browserPendingUrl,
                    onPendingUrlConsumed = { browserPendingUrl = null },
                    onIncognitoChange = { browserIncognito = it },
                    onInspectUrl = { url, isIncog ->
                        inspectIncognito = isIncog
                        inspectForcePlaylist = false
                        inspectUrl = url
                    },
                    onSwitchToDownloads = { mainTab = 0 },
                    modifier = Modifier.fillMaxSize()
                )
            }

            if (mainTab == 0) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(SdmWindow)
                        .padding(horizontal = 16.dp, vertical = 14.dp)
                ) {
            // Live Speed Dashboard Card (matching SDM desktop sidebar speed card)
            SpeedDashboardCard(
                totalSpeedText = formatSpeed(totalSpeedBps),
                activeCount = activeTasks.size,
                completedCount = completedTasks.size,
                samples = speedHistory
            )

            Spacer(Modifier.height(14.dp))

            // Link Input Bar
            val submitUrlInput = {
                val cleaned = VideoExtractor.extractUrl(urlInput)
                if (cleaned != null) {
                    inspectIncognito = false
                    inspectForcePlaylist = false
                    retryNonce = 0
                    inspectUrl = cleaned
                } else {
                    Toast.makeText(context, "Enter a valid http(s) link", Toast.LENGTH_SHORT).show()
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedTextField(
                    value = urlInput,
                    onValueChange = { urlInput = it },
                    placeholder = { Text("Paste any link to download…", maxLines = 1, fontSize = 13.sp) },
                    leadingIcon = { Icon(Icons.Rounded.Link, contentDescription = null, tint = SdmDim) },
                    trailingIcon = {
                        if (urlInput.isNotBlank()) {
                            IconButton(onClick = { urlInput = "" }) {
                                Icon(Icons.Rounded.Close, contentDescription = "Clear", tint = SdmDim)
                            }
                        } else {
                            IconButton(onClick = {
                                val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                val clip = cm.primaryClip?.getItemAt(0)?.text?.toString()
                                val extracted = VideoExtractor.extractUrl(clip)
                                if (extracted != null) {
                                    urlInput = extracted
                                } else {
                                    Toast.makeText(context, "No link in clipboard", Toast.LENGTH_SHORT).show()
                                }
                            }) {
                                Icon(Icons.Rounded.ContentPaste, contentDescription = "Paste", tint = SdmDim)
                            }
                        }
                    },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Uri,
                        imeAction = ImeAction.Go
                    ),
                    keyboardActions = KeyboardActions(onGo = { submitUrlInput() }),
                    shape = RoundedCornerShape(12.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = SdmAccent,
                        unfocusedBorderColor = SdmBorder,
                        focusedContainerColor = SdmSurface,
                        unfocusedContainerColor = SdmSurface
                    ),
                    modifier = Modifier.weight(1f)
                )
                Spacer(Modifier.width(8.dp))
                Button(
                    onClick = submitUrlInput,
                    colors = ButtonDefaults.buttonColors(containerColor = SdmAccent),
                    shape = RoundedCornerShape(12.dp),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 15.dp)
                ) {
                    Icon(Icons.Rounded.Download, contentDescription = "Download")
                }
            }

            Spacer(Modifier.height(12.dp))

            // 4 Filter Tabs (All, Active, Completed, Paused) matching SDM desktop
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                val tabs = listOf(
                    "All (${tasks.size})",
                    "Active (${activeTasks.size})",
                    "Completed (${completedTasks.size})",
                    "Paused (${pausedTasks.size})"
                )
                tabs.forEachIndexed { idx, label ->
                    FilterChip(
                        selected = filterTab == idx,
                        onClick = { filterTab = idx },
                        label = { Text(label, fontSize = 12.sp) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = SdmAccent.copy(alpha = 0.22f),
                            selectedLabelColor = SdmAccent,
                            containerColor = SdmSurface,
                            labelColor = SdmDim
                        ),
                        border = FilterChipDefaults.filterChipBorder(
                            enabled = true,
                            selected = filterTab == idx,
                            borderColor = SdmBorder,
                            selectedBorderColor = SdmAccent
                        )
                    )
                }
            }

            Spacer(Modifier.height(14.dp))

            if (filtered.isEmpty()) {
                val emptyTitle = when (filterTab) {
                    1 -> "Nothing Active"
                    2 -> "Nothing Completed"
                    3 -> "Nothing Paused"
                    else -> "No Downloads Yet"
                }
                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier.padding(horizontal = 28.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(76.dp)
                                .clip(CircleShape)
                                .background(
                                    Brush.linearGradient(
                                        colors = listOf(SdmAccent.copy(alpha = 0.22f), SdmAccent.copy(alpha = 0.06f))
                                    )
                                ),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Download,
                                contentDescription = null,
                                tint = SdmAccent,
                                modifier = Modifier.size(36.dp)
                            )
                        }
                        Spacer(Modifier.height(14.dp))
                        Text(emptyTitle, color = SdmText, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = "Paste any video, music, APK, or file link above,\nor tap Share → Download with SDM from any app.",
                            color = SdmDim,
                            fontSize = 13.sp,
                            textAlign = TextAlign.Center
                        )
                    }
                }
            } else {
                LazyColumn(
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    contentPadding = PaddingValues(bottom = 20.dp),
                    modifier = Modifier.fillMaxSize()
                ) {
                    items(filtered, key = { it.id }) { task ->
                        DownloadTaskCard(
                            task = task,
                            onPause = { DownloadService.pause(context, task.id) },
                            onResume = { DownloadService.resume(context, task.id) },
                            onRedownload = { DownloadService.redownload(context, task.id) },
                            onRename = {
                                renameTarget = task
                                renameText = task.customFileName ?: task.title
                            },
                            onOpen = { openDownloadedFile(context, task, forceChooser = false) },
                            onOpenWith = { openDownloadedFile(context, task, forceChooser = true) },
                            onPreview = {
                                val pct = (task.progress * 100).toInt()
                                Toast.makeText(context, "Preparing preview ($pct%)…", Toast.LENGTH_SHORT).show()
                                scope.launch {
                                    val result = withContext(Dispatchers.IO) {
                                        PartialPreviewBuilder.buildPreviewUri(context, task)
                                    }
                                    result.onSuccess { (uri, mime) ->
                                        openUriWithPlayer(context, uri, mime, task.mediaKind, forceChooser = false)
                                    }.onFailure { err ->
                                        Toast.makeText(
                                            context,
                                            err.message ?: "Preview not ready yet",
                                            Toast.LENGTH_SHORT
                                        ).show()
                                    }
                                }
                            },
                            onCopyLink = {
                                val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                cm.setPrimaryClip(ClipData.newPlainText("SDM Link", task.url))
                                Toast.makeText(context, "Link copied", Toast.LENGTH_SHORT).show()
                            },
                            onRemove = {
                                if (task.status == DownloadStatus.COMPLETED &&
                                    (!task.outputUri.isNullOrBlank() || !task.outputPath.isNullOrBlank())
                                ) {
                                    deleteSourceFile = false
                                    deleteTarget = task
                                } else {
                                    if (task.status == DownloadStatus.DOWNLOADING ||
                                        task.status == DownloadStatus.RESUMING ||
                                        task.status == DownloadStatus.QUEUED
                                    ) {
                                        DownloadService.cancel(context, task.id)
                                    }
                                    DownloadRepository.remove(task.id)
                                }
                            }
                        )
                    }
                }
            }
                }
            }
        }
    }

    if (inspectUrl != null) {
        ModalBottomSheet(
            onDismissRequest = { inspectUrl = null },
            containerColor = SdmSurface,
            dragHandle = null
        ) {
            QualityPickerCard(
                url = inspectUrl.orEmpty(),
                loading = inspectLoading,
                error = inspectError,
                videoInfo = inspectInfo,
                onRetry = { retryNonce++ },
                onSignIn = {
                    if (inspectIncognito) {
                        Toast.makeText(context, "Exit Incognito mode to save login cookies", Toast.LENGTH_SHORT).show()
                    } else {
                        loginLauncher.launch(CookieLoginActivity.createIntent(context, inspectUrl.orEmpty()))
                    }
                },
                onOpenBrowser = {
                    val target = inspectUrl.orEmpty()
                    inspectUrl = null
                    openInBrowserTab(url = target)
                },
                onLoadPlaylist = { inspectForcePlaylist = true },
                onDismiss = {
                    inspectUrl = null
                    inspectForcePlaylist = false
                },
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
                    DownloadService.enqueueBatch(context, batch)
                    Toast.makeText(context, "Queued ${batch.size} playlist videos…", Toast.LENGTH_SHORT).show()
                    inspectUrl = null
                    inspectForcePlaylist = false
                    urlInput = ""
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
                    DownloadService.enqueue(context, task)
                    val toastMsg = if (clipRange != null) {
                        "Downloading clip (${clipRange.formatLabel()})…"
                    } else {
                        "Downloading ${quality.label}…"
                    }
                    Toast.makeText(context, toastMsg, Toast.LENGTH_SHORT).show()
                    inspectUrl = null
                    urlInput = ""
                }
            )
        }
    }

    val targetToDelete = deleteTarget
    if (targetToDelete != null) {
        AlertDialog(
            onDismissRequest = { deleteTarget = null },
            containerColor = SdmSurface,
            title = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.Delete, contentDescription = null, tint = SdmError)
                    Spacer(Modifier.width(8.dp))
                    Text("Delete Download", color = SdmText, fontWeight = FontWeight.Bold)
                }
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "Remove \"${targetToDelete.title}\" from SDM downloads?",
                        color = SdmText,
                        fontSize = 13.sp,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(SdmSurfaceAlt)
                            .clickable { deleteSourceFile = !deleteSourceFile }
                            .padding(horizontal = 8.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Checkbox(
                            checked = deleteSourceFile,
                            onCheckedChange = { deleteSourceFile = it },
                            colors = CheckboxDefaults.colors(
                                checkedColor = SdmError,
                                uncheckedColor = SdmDim
                            )
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Delete source file from device too",
                                color = SdmText,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Medium
                            )
                            val pathHint = targetToDelete.outputPath.orEmpty()
                            if (pathHint.isNotBlank()) {
                                Text(
                                    text = pathHint,
                                    color = SdmDim,
                                    fontSize = 11.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        if (deleteSourceFile) {
                            val deleted = StoragePreferences.deleteSavedFile(
                                context,
                                targetToDelete.outputUri,
                                targetToDelete.outputPath
                            )
                            Toast.makeText(
                                context,
                                if (deleted) "Deleted from SDM & device" else "Removed from SDM (file not found on device)",
                                Toast.LENGTH_SHORT
                            ).show()
                        } else {
                            Toast.makeText(context, "Removed from SDM history", Toast.LENGTH_SHORT).show()
                        }
                        DownloadRepository.remove(targetToDelete.id)
                        deleteTarget = null
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = SdmError)
                ) {
                    Text(if (deleteSourceFile) "Delete File" else "Remove")
                }
            },
            dismissButton = {
                TextButton(onClick = { deleteTarget = null }) {
                    Text("Cancel", color = SdmDim)
                }
            }
        )
    }

    val targetToRename = renameTarget
    if (targetToRename != null) {
        AlertDialog(
            onDismissRequest = { renameTarget = null },
            containerColor = SdmSurface,
            title = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.Edit, contentDescription = null, tint = SdmAccent)
                    Spacer(Modifier.width(8.dp))
                    Text("Rename File", color = SdmText, fontWeight = FontWeight.Bold)
                }
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "The file will be saved with this name as soon as the download finishes.",
                        color = SdmDim,
                        fontSize = 12.sp
                    )
                    OutlinedTextField(
                        value = renameText,
                        onValueChange = { renameText = it },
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
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        val cleaned = renameText.trim()
                        if (cleaned.isNotBlank()) {
                            DownloadRepository.update(targetToRename.id, persist = true) {
                                it.copy(title = cleaned, customFileName = cleaned)
                            }
                            Toast.makeText(context, "Renamed to $cleaned", Toast.LENGTH_SHORT).show()
                        }
                        renameTarget = null
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = SdmAccent)
                ) {
                    Text("Save")
                }
            },
            dismissButton = {
                TextButton(onClick = { renameTarget = null }) {
                    Text("Cancel", color = SdmDim)
                }
            }
        )
    }

    if (showStorageSettings) {
        AlertDialog(
            onDismissRequest = { showStorageSettings = false },
            containerColor = SdmSurface,
            title = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.Folder, contentDescription = null, tint = SdmAccent)
                    Spacer(Modifier.width(8.dp))
                    Text("SDM Settings", color = SdmText, fontWeight = FontWeight.Bold)
                }
            },
            text = {
                Column(
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.verticalScroll(rememberScrollState())
                ) {
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = SdmSurfaceAlt,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(12.dp)) {
                            Text("Default storage folder", color = SdmDim, fontSize = 11.sp)
                            Spacer(Modifier.height(2.dp))
                            Text(storageFolder, color = SdmText, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                        }
                    }
                    Button(
                        onClick = { folderPicker.launch(null) },
                        colors = ButtonDefaults.buttonColors(containerColor = SdmAccent),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Rounded.FolderOpen, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Text("Choose Storage Folder")
                    }
                    if (hasCustomFolder) {
                        OutlinedButton(
                            onClick = {
                                StoragePreferences.resetToDefault(context)
                                Toast.makeText(context, "Reset to Downloads/SDM", Toast.LENGTH_SHORT).show()
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("Reset to Default (Downloads/SDM)", color = SdmText)
                        }
                    }
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = SdmSurfaceAlt,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { showPlayerPicker = true }
                    ) {
                        Row(
                            modifier = Modifier.padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("Default video opener", color = SdmDim, fontSize = 11.sp)
                                Spacer(Modifier.height(2.dp))
                                Text(defaultPlayerLabel, color = SdmText, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                            }
                            Text("Change", color = SdmAccent, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                        }
                    }
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = SdmSurfaceAlt,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(12.dp)) {
                            Text("App theme", color = SdmDim, fontSize = 11.sp)
                            Spacer(Modifier.height(6.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                listOf(
                                    StoragePreferences.THEME_SYSTEM to "System",
                                    StoragePreferences.THEME_LIGHT to "Light",
                                    StoragePreferences.THEME_DARK to "Dark"
                                ).forEach { (modeValue, modeLabel) ->
                                    FilterChip(
                                        selected = themeMode == modeValue,
                                        onClick = { StoragePreferences.setThemeMode(context, modeValue) },
                                        label = { Text(modeLabel, fontSize = 12.sp) }
                                    )
                                }
                            }
                        }
                    }
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = SdmSurfaceAlt,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(12.dp)) {
                            Text("Parallel connections (Max Speed)", color = SdmDim, fontSize = 11.sp)
                            Spacer(Modifier.height(6.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                listOf(8, 16, 32).forEach { count ->
                                    FilterChip(
                                        selected = connections == count,
                                        onClick = { StoragePreferences.setConnections(context, count) },
                                        label = { Text("${count}x") }
                                    )
                                }
                            }
                        }
                    }
                    val pm = context.getSystemService(Context.POWER_SERVICE) as PowerManager
                    val bgAllowed = pm.isIgnoringBatteryOptimizations(context.packageName)
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = SdmSurfaceAlt,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                if (!bgAllowed) {
                                    runCatching {
                                        val i = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).apply {
                                            data = Uri.parse("package:${context.packageName}")
                                        }
                                        context.startActivity(i)
                                    }.onFailure {
                                        context.startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
                                    }
                                } else {
                                    Toast.makeText(context, "Unrestricted background downloads enabled", Toast.LENGTH_SHORT).show()
                                }
                            }
                    ) {
                        Row(
                            modifier = Modifier.padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("Background downloads", color = SdmDim, fontSize = 11.sp)
                                Spacer(Modifier.height(2.dp))
                                Text(
                                    text = if (bgAllowed) "Unrestricted (Active)" else "Battery saver may pause in background",
                                    color = if (bgAllowed) SdmSuccess else SdmWarn,
                                    fontWeight = FontWeight.SemiBold,
                                    fontSize = 13.sp
                                )
                            }
                            if (!bgAllowed) {
                                Text("Allow", color = SdmAccent, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                            }
                        }
                    }
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = SdmSurfaceAlt,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text("Private Site Logins (Local Only)", color = SdmDim, fontSize = 11.sp)
                            Text(
                                text = if (savedCookieSites.isEmpty()) {
                                    "No site logins saved. Cookies are isolated per site and never leave your device."
                                } else {
                                    "Saved: ${savedCookieSites.joinToString(", ")} (isolated per site, never shared)"
                                },
                                color = SdmText,
                                fontSize = 12.sp
                            )
                            if (savedCookieSites.isNotEmpty()) {
                                OutlinedButton(
                                    onClick = { showClearLoginsConfirm = true },
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text("Clear Saved Logins", color = SdmError)
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showStorageSettings = false }) {
                    Text("Done", color = SdmAccent)
                }
            }
        )
    }

    if (showPlayerPicker) {
        val installedPlayers = remember(showPlayerPicker) { queryInstalledVideoPlayers(context) }
        AlertDialog(
            onDismissRequest = { showPlayerPicker = false },
            containerColor = SdmSurface,
            title = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.Movie, contentDescription = null, tint = SdmAccent)
                    Spacer(Modifier.width(8.dp))
                    Text("Default Video Opener", color = SdmText, fontWeight = FontWeight.Bold)
                }
            },
            text = {
                Column(
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.verticalScroll(rememberScrollState())
                ) {
                    val specialOptions = listOf(
                        Triple(StoragePreferences.PLAYER_SYSTEM_DEFAULT, "System Default", Icons.Rounded.Movie),
                        Triple(StoragePreferences.PLAYER_ALWAYS_ASK, "Always Ask (Open With)", Icons.AutoMirrored.Rounded.OpenInNew)
                    )
                    specialOptions.forEach { (pkg, label, vecIcon) ->
                        val selected = defaultPlayerPkg == pkg
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = if (selected) SdmAccent.copy(alpha = 0.2f) else SdmSurfaceAlt,
                            border = if (selected) BorderStroke(1.dp, SdmAccent) else null,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    StoragePreferences.setDefaultPlayer(context, pkg, label)
                                    showPlayerPicker = false
                                    Toast.makeText(context, "Default opener: $label", Toast.LENGTH_SHORT).show()
                                }
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(34.dp)
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(SdmAccent.copy(alpha = 0.16f)),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(vecIcon, contentDescription = null, tint = SdmAccent, modifier = Modifier.size(20.dp))
                                }
                                Spacer(Modifier.width(12.dp))
                                Text(
                                    text = label,
                                    color = if (selected) SdmAccent else SdmText,
                                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                    fontSize = 14.sp
                                )
                            }
                        }
                    }

                    installedPlayers.forEach { player ->
                        val selected = defaultPlayerPkg == player.packageName
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = if (selected) SdmAccent.copy(alpha = 0.2f) else SdmSurfaceAlt,
                            border = if (selected) BorderStroke(1.dp, SdmAccent) else null,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    StoragePreferences.setDefaultPlayer(context, player.packageName, player.label)
                                    showPlayerPicker = false
                                    Toast.makeText(context, "Default opener: ${player.label}", Toast.LENGTH_SHORT).show()
                                }
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                if (player.icon != null) {
                                    Image(
                                        bitmap = player.icon,
                                        contentDescription = player.label,
                                        modifier = Modifier
                                            .size(34.dp)
                                            .clip(RoundedCornerShape(8.dp))
                                    )
                                } else {
                                    Box(
                                        modifier = Modifier
                                            .size(34.dp)
                                            .clip(RoundedCornerShape(8.dp))
                                            .background(SdmAccent.copy(alpha = 0.16f)),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(Icons.Rounded.Movie, contentDescription = null, tint = SdmAccent, modifier = Modifier.size(20.dp))
                                    }
                                }
                                Spacer(Modifier.width(12.dp))
                                Text(
                                    text = player.label,
                                    color = if (selected) SdmAccent else SdmText,
                                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                    fontSize = 14.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showPlayerPicker = false }) {
                    Text("Close", color = SdmDim)
                }
            }
        )
    }

    if (showClearLoginsConfirm) {
        AlertDialog(
            onDismissRequest = { showClearLoginsConfirm = false },
            containerColor = SdmSurface,
            title = {
                Text("Clear Saved Logins?", color = SdmText, fontWeight = FontWeight.Bold)
            },
            text = {
                Text(
                    text = "This will remove all locally saved site cookies (${savedCookieSites.joinToString(", ")}). You will need to sign in again if a site asks for cookies.",
                    color = SdmDim,
                    fontSize = 13.sp
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        CookieStore.clearAll(context)
                        showClearLoginsConfirm = false
                        Toast.makeText(context, "All saved logins cleared", Toast.LENGTH_SHORT).show()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = SdmError)
                ) {
                    Text("Clear")
                }
            },
            dismissButton = {
                TextButton(onClick = { showClearLoginsConfirm = false }) {
                    Text("Cancel", color = SdmDim)
                }
            }
        )
    }
}

@Composable
private fun SpeedDashboardCard(
    totalSpeedText: String,
    activeCount: Int,
    completedCount: Int,
    samples: List<Long>
) {
    val isDark = SdmIsDark
    val cardGradient = if (isDark) {
        if (activeCount > 0) listOf(Color(0xFF212D40), Color(0xFF1D222C))
        else listOf(Color(0xFF262A33), Color(0xFF1E2128))
    } else {
        if (activeCount > 0) listOf(Color(0xFFEFF6FF), Color(0xFFFFFFFF))
        else listOf(Color(0xFFFFFFFF), Color(0xFFF6F9FD))
    }
    val activeSpeedColor = if (isDark) Color(0xFF60A5FA) else SdmAccent
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = Color.Transparent,
        border = BorderStroke(
            width = 1.dp,
            color = if (activeCount > 0) SdmAccent.copy(alpha = 0.55f) else SdmBorder
        ),
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(Brush.linearGradient(colors = cardGradient))
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Download speed", color = SdmDim, fontSize = 11.sp, fontWeight = FontWeight.Medium)
                    if (activeCount > 0) {
                        Spacer(Modifier.width(7.dp))
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(5.dp))
                                .background(SdmSuccess.copy(alpha = 0.20f))
                                .padding(horizontal = 6.dp, vertical = 2.dp)
                        ) {
                            Text("LIVE", color = SdmSuccess, fontSize = 9.sp, fontWeight = FontWeight.ExtraBold)
                        }
                    }
                }
                Spacer(Modifier.height(2.dp))
                Text(
                    text = totalSpeedText,
                    color = if (activeCount > 0) activeSpeedColor else SdmText,
                    fontSize = 24.sp,
                    fontWeight = FontWeight.ExtraBold
                )
                Spacer(Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    StatMiniPill(
                        label = "$activeCount Active",
                        dotColor = if (activeCount > 0) SdmAccent else SdmDim
                    )
                    StatMiniPill(
                        label = "$completedCount Done",
                        dotColor = SdmSuccess
                    )
                }
            }
            val sparkAccent = SdmAccent
            val sparkLineColor = if (activeCount > 0) activeSpeedColor else sparkAccent
            Canvas(
                modifier = Modifier
                    .width(126.dp)
                    .height(52.dp)
            ) {
                val maxVal = (samples.maxOrNull() ?: 0L).coerceAtLeast(1024L * 100L)
                val stepX = if (samples.size > 1) size.width / (samples.size - 1) else size.width
                val linePath = Path()
                val fillPath = Path()
                var lastX = 0f
                var lastY = size.height - 2f

                samples.forEachIndexed { i, v ->
                    val x = i * stepX
                    val y = size.height - ((v.toFloat() / maxVal.toFloat()).coerceIn(0f, 1f) * (size.height - 8f)) - 4f
                    if (i == 0) {
                        linePath.moveTo(x, y)
                        fillPath.moveTo(x, size.height)
                        fillPath.lineTo(x, y)
                    } else {
                        val midX = (lastX + x) / 2f
                        linePath.cubicTo(midX, lastY, midX, y, x, y)
                        fillPath.cubicTo(midX, lastY, midX, y, x, y)
                    }
                    lastX = x
                    lastY = y
                }
                fillPath.lineTo(size.width, size.height)
                fillPath.close()

                drawPath(
                    path = fillPath,
                    brush = Brush.verticalGradient(
                        colors = listOf(sparkAccent.copy(alpha = 0.38f), Color.Transparent)
                    )
                )
                drawPath(
                    path = linePath,
                    color = sparkLineColor,
                    style = Stroke(width = 2.4.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
                )
                if (activeCount > 0) {
                    drawCircle(
                        color = sparkLineColor.copy(alpha = 0.32f),
                        radius = 6.dp.toPx(),
                        center = Offset(lastX, lastY)
                    )
                    drawCircle(
                        color = Color.White,
                        radius = 2.6.dp.toPx(),
                        center = Offset(lastX, lastY)
                    )
                }
            }
        }
    }
}

@Composable
private fun StatMiniPill(label: String, dotColor: Color) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .clip(RoundedCornerShape(6.dp))
            .background(SdmWindow.copy(alpha = 0.65f))
            .padding(horizontal = 7.dp, vertical = 3.dp)
    ) {
        Box(
            modifier = Modifier
                .size(6.dp)
                .clip(CircleShape)
                .background(dotColor)
        )
        Spacer(Modifier.width(5.dp))
        Text(label, color = SdmDim, fontSize = 10.5.sp, fontWeight = FontWeight.Medium)
    }
}

private fun sourceAccentColor(extractor: String): Color {
    val low = extractor.lowercase()
    return when {
        low.contains("youtube") -> Color(0xFFFF4E45)
        low.contains("instagram") -> Color(0xFFE1306C)
        low.contains("facebook") || low.contains("fb") -> Color(0xFF3B82F6)
        low.contains("tiktok") -> Color(0xFF25F4EE)
        low.contains("twitter") || low == "x" -> Color(0xFF38BDF8)
        low.contains("reddit") -> Color(0xFFFF6314)
        low.contains("audio") || low.contains("music") -> Color(0xFFF472B6)
        low.contains("apk") || low.contains("app") -> Color(0xFF34D399)
        else -> Color(0xFF3584E4)
    }
}

@Composable
private fun DownloadTaskCard(
    task: DownloadTask,
    onPause: () -> Unit,
    onResume: () -> Unit,
    onRedownload: () -> Unit,
    onRename: () -> Unit,
    onOpen: () -> Unit,
    onOpenWith: () -> Unit,
    onPreview: () -> Unit,
    onCopyLink: () -> Unit,
    onRemove: () -> Unit
) {
    val isActive = task.status == DownloadStatus.DOWNLOADING ||
        task.status == DownloadStatus.RESUMING ||
        task.status == DownloadStatus.QUEUED ||
        task.status == DownloadStatus.MERGING
    val isPaused = task.status == DownloadStatus.PAUSED
    val isFailed = task.status == DownloadStatus.FAILED || task.status == DownloadStatus.CANCELLED
    val isDone = task.status == DownloadStatus.COMPLETED
    var menuExpanded by remember { mutableStateOf(false) }
    val pct = (task.progress * 100).toInt()
    val srcTint = remember(task.extractor) { sourceAccentColor(task.extractor) }

    Surface(
        shape = RoundedCornerShape(18.dp),
        color = SdmSurface,
        border = BorderStroke(
            width = 1.dp,
            color = when {
                isActive -> SdmAccent.copy(alpha = 0.55f)
                isFailed -> SdmError.copy(alpha = 0.45f)
                else -> SdmBorder
            }
        ),
        modifier = Modifier
            .fillMaxWidth()
            .then(
                if (isDone) Modifier.clickable(onClick = onOpen) else Modifier
            )
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(verticalAlignment = Alignment.Top) {
                Box(
                    modifier = Modifier
                        .size(width = 96.dp, height = 60.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(SdmSurfaceAlt),
                    contentAlignment = Alignment.Center
                ) {
                    if (!task.thumbnailUrl.isNullOrBlank()) {
                        AsyncImage(
                            model = task.thumbnailUrl,
                            contentDescription = task.title,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize()
                        )
                        if (isDone) {
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .background(Color.Black.copy(alpha = 0.22f)),
                                contentAlignment = Alignment.Center
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(28.dp)
                                        .clip(CircleShape)
                                        .background(Color.Black.copy(alpha = 0.65f)),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        Icons.Rounded.PlayArrow,
                                        contentDescription = null,
                                        tint = Color.White,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                        } else if (isActive) {
                            Box(
                                modifier = Modifier
                                    .align(Alignment.BottomEnd)
                                    .padding(4.dp)
                                    .clip(RoundedCornerShape(5.dp))
                                    .background(Color.Black.copy(alpha = 0.78f))
                                    .padding(horizontal = 5.dp, vertical = 1.dp)
                            ) {
                                Text("$pct%", color = Color.White, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                    } else {
                        val (icon, tint) = when (task.mediaKind) {
                            MediaKind.APP -> Icons.Rounded.Android to Color(0xFF34D399)
                            MediaKind.AUDIO -> Icons.Rounded.Audiotrack to Color(0xFFF472B6)
                            MediaKind.VIDEO -> Icons.Rounded.Movie to Color(0xFFA78BFA)
                            MediaKind.ARCHIVE -> Icons.Rounded.FolderZip to Color(0xFFFBBF24)
                            MediaKind.DOCUMENT -> Icons.Rounded.Description to Color(0xFF38BDF8)
                            MediaKind.IMAGE -> Icons.Rounded.Image to Color(0xFFFB7185)
                            MediaKind.FILE -> Icons.AutoMirrored.Rounded.InsertDriveFile to SdmAccent
                        }
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(tint.copy(alpha = 0.16f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(28.dp))
                        }
                    }
                }
                Spacer(Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = task.title,
                        color = SdmText,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                        lineHeight = 18.sp,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(Modifier.height(5.dp))
                    val isDarkCard = SdmIsDark
                    val activeBlue = if (isDarkCard) Color(0xFF60A5FA) else SdmAccent
                    val statusColor = when (task.status) {
                        DownloadStatus.FAILED -> SdmError
                        DownloadStatus.COMPLETED -> SdmSuccess
                        DownloadStatus.PAUSED -> SdmWarn
                        DownloadStatus.RESUMING, DownloadStatus.DOWNLOADING, DownloadStatus.MERGING -> activeBlue
                        else -> SdmDim
                    }
                    val subtitle = when (task.status) {
                        DownloadStatus.QUEUED -> "${task.qualityLabel} · Queued"
                        DownloadStatus.RESUMING -> "${task.qualityLabel} · Resuming… ($pct%)"
                        DownloadStatus.DOWNLOADING -> listOf(task.qualityLabel, task.speedText, task.etaText)
                            .filter { it.isNotBlank() }
                            .joinToString(" · ")
                        DownloadStatus.MERGING -> "${task.qualityLabel} · Merging…"
                        DownloadStatus.PAUSED -> "${task.qualityLabel} · Paused ($pct%)"
                        DownloadStatus.COMPLETED -> "${task.qualityLabel} · Ready to play"
                        DownloadStatus.FAILED -> task.error ?: "Download failed"
                        DownloadStatus.CANCELLED -> "${task.qualityLabel} · Cancelled"
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .size(6.dp)
                                .clip(CircleShape)
                                .background(statusColor)
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = subtitle,
                            color = statusColor,
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.Medium,
                            lineHeight = 15.sp,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }

            if (isActive || isPaused) {
                Spacer(Modifier.height(10.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    LinearProgressIndicator(
                        progress = { task.progress.coerceIn(0f, 1f) },
                        color = if (isPaused) SdmWarn else SdmAccent,
                        trackColor = SdmSurfaceAlt,
                        modifier = Modifier
                            .weight(1f)
                            .height(6.dp)
                            .clip(RoundedCornerShape(4.dp))
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = "$pct%",
                        color = if (isPaused) SdmWarn else SdmText,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }

            Spacer(Modifier.height(11.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(modifier = Modifier.weight(1f)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(srcTint.copy(alpha = 0.14f))
                            .padding(horizontal = 9.dp, vertical = 4.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(6.dp)
                                .clip(CircleShape)
                                .background(srcTint)
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = task.extractor,
                            color = SdmText.copy(alpha = 0.9f),
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                val canPreview = (isActive || isPaused) &&
                    task.mediaKind == MediaKind.VIDEO &&
                    !task.isAudioOnly &&
                    task.progress >= 0.02f
                val pillBlue = if (SdmIsDark) Color(0xFF60A5FA) else SdmAccent
                when {
                    isActive -> {
                        if (canPreview) {
                            CompactActionButton(
                                icon = Icons.Rounded.PlayArrow,
                                contentDesc = "Play downloaded part",
                                tint = pillBlue,
                                onClick = onPreview
                            )
                        }
                        CompactActionButton(
                            icon = Icons.Rounded.Edit,
                            contentDesc = "Rename",
                            tint = SdmDim,
                            onClick = onRename
                        )
                        ActionPillButton(
                            label = "Pause",
                            icon = Icons.Rounded.Pause,
                            containerColor = SdmAccent.copy(alpha = 0.16f),
                            contentColor = pillBlue,
                            onClick = onPause
                        )
                    }
                    isPaused -> {
                        if (canPreview) {
                            CompactActionButton(
                                icon = Icons.Rounded.PlayArrow,
                                contentDesc = "Play downloaded part",
                                tint = pillBlue,
                                onClick = onPreview
                            )
                        }
                        ActionPillButton(
                            label = "Resume",
                            icon = Icons.Rounded.PlayArrow,
                            containerColor = SdmSuccess.copy(alpha = 0.16f),
                            contentColor = SdmSuccess,
                            onClick = onResume
                        )
                    }
                    isFailed -> {
                        ActionPillButton(
                            label = "Retry",
                            icon = Icons.Rounded.Refresh,
                            containerColor = SdmAccent.copy(alpha = 0.16f),
                            contentColor = pillBlue,
                            onClick = onResume
                        )
                    }
                    isDone -> {
                        if (!task.outputUri.isNullOrBlank()) {
                            ActionPillButton(
                                label = "Play",
                                icon = Icons.Rounded.PlayArrow,
                                containerColor = SdmAccent.copy(alpha = 0.16f),
                                contentColor = pillBlue,
                                onClick = onOpen
                            )
                        }
                    }
                }

                Box {
                    CompactActionButton(
                        icon = Icons.Rounded.MoreVert,
                        contentDesc = "More options",
                        tint = SdmDim,
                        onClick = { menuExpanded = true }
                    )
                    DropdownMenu(
                        expanded = menuExpanded,
                        onDismissRequest = { menuExpanded = false },
                        containerColor = SdmSurfaceAlt
                    ) {
                        if (isDone && !task.outputUri.isNullOrBlank()) {
                            DropdownMenuItem(
                                text = { Text("Open with…", color = SdmText) },
                                leadingIcon = { Icon(Icons.AutoMirrored.Rounded.OpenInNew, null, tint = SdmAccent) },
                                onClick = {
                                    menuExpanded = false
                                    onOpenWith()
                                }
                            )
                        }
                        if (canPreview) {
                            DropdownMenuItem(
                                text = { Text("Play downloaded ($pct%)", color = SdmText) },
                                leadingIcon = { Icon(Icons.Rounded.PlayArrow, null, tint = SdmAccent) },
                                onClick = {
                                    menuExpanded = false
                                    onPreview()
                                }
                            )
                        }
                        if (isActive || isPaused) {
                            DropdownMenuItem(
                                text = { Text("Rename file", color = SdmText) },
                                leadingIcon = { Icon(Icons.Rounded.Edit, null, tint = SdmDim) },
                                onClick = {
                                    menuExpanded = false
                                    onRename()
                                }
                            )
                        }
                        if (!isActive) {
                            DropdownMenuItem(
                                text = { Text("Redownload", color = SdmText) },
                                leadingIcon = { Icon(Icons.Rounded.Replay, null, tint = SdmDim) },
                                onClick = {
                                    menuExpanded = false
                                    onRedownload()
                                }
                            )
                        }
                        DropdownMenuItem(
                            text = { Text("Copy link", color = SdmText) },
                            leadingIcon = { Icon(Icons.Rounded.ContentCopy, null, tint = SdmDim) },
                            onClick = {
                                menuExpanded = false
                                onCopyLink()
                            }
                        )
                        HorizontalDivider(color = SdmBorder)
                        DropdownMenuItem(
                            text = { Text("Delete", color = SdmError) },
                            leadingIcon = { Icon(Icons.Rounded.Delete, null, tint = SdmError) },
                            onClick = {
                                menuExpanded = false
                                onRemove()
                            }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ActionPillButton(
    label: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    containerColor: Color,
    contentColor: Color,
    onClick: () -> Unit
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .clip(RoundedCornerShape(18.dp))
            .background(containerColor)
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 6.dp)
    ) {
        Icon(icon, contentDescription = label, tint = contentColor, modifier = Modifier.size(16.dp))
        Spacer(Modifier.width(4.dp))
        Text(label, color = contentColor, fontSize = 12.sp, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun CompactActionButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    contentDesc: String,
    tint: Color,
    onClick: () -> Unit
) {
    IconButton(
        onClick = onClick,
        modifier = Modifier
            .size(36.dp)
            .clip(CircleShape)
            .background(SdmSurfaceAlt)
    ) {
        Icon(icon, contentDescription = contentDesc, tint = tint, modifier = Modifier.size(18.dp))
    }
}

private data class VideoPlayerApp(
    val packageName: String,
    val label: String,
    val icon: ImageBitmap?
)

private fun queryInstalledVideoPlayers(context: Context): List<VideoPlayerApp> {
    val pm = context.packageManager
    val probe = Intent(Intent.ACTION_VIEW).apply {
        setDataAndType(Uri.parse("content://sdm/probe.mp4"), "video/*")
    }
    val resolved = pm.queryIntentActivities(probe, 0)
    val seen = linkedMapOf<String, VideoPlayerApp>()
    for (info in resolved) {
        val pkg = info.activityInfo?.packageName ?: continue
        if (pkg == context.packageName || seen.containsKey(pkg)) continue
        val label = info.loadLabel(pm)?.toString()?.takeIf { it.isNotBlank() } ?: pkg
        val iconBitmap = runCatching {
            info.loadIcon(pm)?.toBitmap(96, 96)?.asImageBitmap()
        }.getOrNull()
        seen[pkg] = VideoPlayerApp(pkg, label, iconBitmap)
    }
    return seen.values.sortedBy { it.label.lowercase() }
}

private fun openDownloadedFile(context: Context, task: DownloadTask, forceChooser: Boolean) {
    val rawUri = task.outputUri
    if (rawUri.isNullOrBlank()) {
        Toast.makeText(context, "Saved at ${task.outputPath ?: "Downloads/SDM"}", Toast.LENGTH_SHORT).show()
        return
    }
    val uri = Uri.parse(rawUri)
    val mime = when {
        !task.mimeType.isNullOrBlank() -> task.mimeType
        task.mediaKind == MediaKind.VIDEO -> "video/*"
        task.mediaKind == MediaKind.AUDIO -> "audio/*"
        else -> StoragePreferences.guessMimeType(task.outputPath ?: task.title)
    }
    openUriWithPlayer(context, uri, mime, task.mediaKind, forceChooser)
}

private fun openUriWithPlayer(
    context: Context,
    uri: Uri,
    mime: String,
    mediaKind: MediaKind,
    forceChooser: Boolean
) {
    val baseIntent = Intent(Intent.ACTION_VIEW).apply {
        setDataAndType(uri, mime)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
    }

    val preferredPkg = StoragePreferences.defaultPlayerPackage.value
    if (forceChooser || (mediaKind == MediaKind.VIDEO && preferredPkg == StoragePreferences.PLAYER_ALWAYS_ASK)) {
        runCatching {
            context.startActivity(Intent.createChooser(baseIntent, "Open with"))
        }.onFailure { err ->
            Toast.makeText(context, "No app found to open this file: ${err.message}", Toast.LENGTH_SHORT).show()
        }
        return
    }

    if (mediaKind == MediaKind.VIDEO && preferredPkg.isNotBlank()) {
        val targeted = Intent(baseIntent).apply { setPackage(preferredPkg) }
        if (runCatching { context.startActivity(targeted) }.isSuccess) return
    }

    runCatching {
        context.startActivity(baseIntent)
    }.onFailure {
        runCatching {
            val fallback = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, "*/*")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(Intent.createChooser(fallback, "Open with"))
        }.onFailure { err ->
            Toast.makeText(context, "No app found to open this file: ${err.message}", Toast.LENGTH_SHORT).show()
        }
    }
}
