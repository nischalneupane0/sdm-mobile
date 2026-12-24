package com.sdm.mobile

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Intent
import android.os.Build
import android.os.Process
import android.util.Log
import androidx.core.app.Person
import androidx.core.content.LocusIdCompat
import androidx.core.content.pm.ShortcutInfoCompat
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.core.graphics.drawable.IconCompat
import com.sdm.mobile.download.DownloadRepository
import com.sdm.mobile.extract.AdBlocker
import com.sdm.mobile.storage.CookieStore
import com.sdm.mobile.storage.StoragePreferences
import com.sdm.mobile.ui.MainActivity
import com.yausername.aria2c.Aria2c
import com.yausername.youtubedl_android.YoutubeDL
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import java.io.File

class SdmApp : Application() {

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onCreate() {
        super.onCreate()
        // Allow parallel workers to reuse persistent HTTP/TLS Keep-Alive sockets
        System.setProperty("http.keepAlive", "true")
        System.setProperty("http.maxConnections", "48")

        // Keep only theme/folder prefs synchronous so frame 1 renders with the exact palette.
        // Everything involving disk I/O, JSON parsing, Binder IPC, or icon decoding runs off-thread
        // so MainActivity appears immediately when the app icon is tapped.
        StoragePreferences.init(this)
        DownloadRepository.init(this)

        appScope.launch {
            runCatching { Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND) }
            AdBlocker.init(this@SdmApp)
            CookieStore.init(this@SdmApp)
            val qjs = File(applicationInfo.nativeLibraryDir, "libqjs.so")
            if (qjs.exists()) {
                qjsBinaryPath = qjs.absolutePath
                Log.i(TAG, "Bundled QuickJS runtime ready at $qjsBinaryPath")
            }
            ytDlpCacheDir = File(filesDir, "ytdlp_cache").apply { mkdirs() }.absolutePath
            createNotificationChannels()
            publishDirectShareShortcut()
            // Brief yield so the UI thread paints frame 1 before heavy native binary init begins.
            delay(250L)
            initEngineSync()
        }
    }

    private fun publishDirectShareShortcut() {
        runCatching {
            val icon = IconCompat.createWithResource(this, R.mipmap.ic_launcher)
            val person = Person.Builder()
                .setName("Download with SDM")
                .setKey(SHARE_SHORTCUT_ID)
                .setIcon(icon)
                .setImportant(true)
                .build()
            val shortcut = ShortcutInfoCompat.Builder(this, SHARE_SHORTCUT_ID)
                .setShortLabel("SDM Download")
                .setLongLabel("Download with SDM")
                .setIcon(icon)
                .setPerson(person)
                .setLocusId(LocusIdCompat(SHARE_SHORTCUT_ID))
                .setIntent(Intent(this, MainActivity::class.java).setAction(Intent.ACTION_VIEW))
                .setCategories(setOf("com.sdm.mobile.category.SHARE_TARGET"))
                .setLongLived(true)
                .setRank(0)
                .build()
            ShortcutManagerCompat.pushDynamicShortcut(this, shortcut)
            ShortcutManagerCompat.reportShortcutUsed(this, SHARE_SHORTCUT_ID)
        }.onFailure { e ->
            Log.w(TAG, "Could not publish Direct Share shortcut: ${e.message}")
        }
    }

    private fun initEngineSync() {
        try {
            YoutubeDL.getInstance().init(this@SdmApp)
            Aria2c.getInstance().init(this@SdmApp)
            _engineReady.value = true
            Log.i(TAG, "SDM engine initialized (yt-dlp + aria2c + native MediaMuxer)")
            autoUpdateYtDlpIfNeeded()
        } catch (e: Exception) {
            Log.e(TAG, "Failed to initialize SDM engine", e)
            _engineError.value = e.message ?: "Engine initialization failed"
        }
    }

    private fun autoUpdateYtDlpIfNeeded() {
        val prefs = getSharedPreferences("sdm_engine_prefs", MODE_PRIVATE)
        val lastUpdate = prefs.getLong("ytdlp_last_update_ms", 0L)
        val now = System.currentTimeMillis()
        // Auto-update on first launch and at most once every 24 hours
        if (now - lastUpdate < 24L * 60L * 60L * 1000L) return
        runCatching {
            val status = YoutubeDL.getInstance().updateYoutubeDL(this@SdmApp)
            Log.i(TAG, "yt-dlp auto-update result: $status")
            prefs.edit().putLong("ytdlp_last_update_ms", now).apply()
        }.onFailure { e ->
            Log.w(TAG, "yt-dlp auto-update skipped: ${e.message}")
        }
    }

    private fun createNotificationChannels() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(NotificationManager::class.java)
            val progressChannel = NotificationChannel(
                CHANNEL_DOWNLOADS,
                "Active Downloads",
                NotificationManager.IMPORTANCE_DEFAULT
            ).apply {
                description = "Live download progress percentage in the notification bar"
                setSound(null, null)
                enableVibration(false)
                setShowBadge(false)
            }
            val doneChannel = NotificationChannel(
                CHANNEL_COMPLETED,
                "Completed Downloads",
                NotificationManager.IMPORTANCE_DEFAULT
            ).apply {
                description = "Notifications when video downloads finish"
            }
            nm.createNotificationChannel(progressChannel)
            nm.createNotificationChannel(doneChannel)
        }
    }

    companion object {
        private const val TAG = "SdmApp"
        const val CHANNEL_DOWNLOADS = "sdm_downloads_v2"
        const val CHANNEL_COMPLETED = "sdm_completed"
        const val SHARE_SHORTCUT_ID = "sdm_direct_download"

        @Volatile
        var qjsBinaryPath: String? = null
            private set

        @Volatile
        var ytDlpCacheDir: String? = null
            private set

        private val _engineReady = MutableStateFlow(false)
        val engineReady: StateFlow<Boolean> = _engineReady

        private val _engineError = MutableStateFlow<String?>(null)
        val engineError: StateFlow<String?> = _engineError
    }
}
