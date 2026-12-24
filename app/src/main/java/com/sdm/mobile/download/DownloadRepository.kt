package com.sdm.mobile.download

import android.content.Context
import com.sdm.mobile.model.DownloadStatus
import com.sdm.mobile.model.DownloadTask
import com.sdm.mobile.model.MediaKind
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * Persistent reactive store for all downloads (saved to filesDir/sdm_history.json)
 * plus a rolling speed history for the live sparkline graph.
 */
object DownloadRepository {

    private const val HISTORY_FILE = "sdm_history.json"
    private const val MAX_SPARK_POINTS = 32

    private var appContext: Context? = null
    private val ioScope = CoroutineScope(SupervisorJob() + Dispatchers.IO.limitedParallelism(1))

    private val _tasks = MutableStateFlow<List<DownloadTask>>(emptyList())
    val tasks: StateFlow<List<DownloadTask>> = _tasks

    private val _speedHistory = MutableStateFlow<List<Long>>(List(MAX_SPARK_POINTS) { 0L })
    val speedHistory: StateFlow<List<Long>> = _speedHistory

    fun init(context: Context) {
        appContext = context.applicationContext
        ioScope.launch { loadFromDisk() }
    }

    fun add(task: DownloadTask) {
        _tasks.update { listOf(task) + it }
        persistAsync()
    }

    fun update(id: String, persist: Boolean = false, transform: (DownloadTask) -> DownloadTask) {
        _tasks.update { list ->
            list.map { if (it.id == id) transform(it) else it }
        }
        if (persist) persistAsync()
    }

    fun sampleTotalSpeed() {
        val total = _tasks.value
            .filter { it.status == DownloadStatus.DOWNLOADING }
            .sumOf { it.speedBps }
        _speedHistory.update { prev ->
            (prev.drop(1) + total).takeLast(MAX_SPARK_POINTS)
        }
    }

    fun remove(id: String) {
        _tasks.update { list -> list.filterNot { it.id == id } }
        appContext?.let { ctx ->
            File(ctx.filesDir, "sdm_partial/$id").deleteRecursively()
        }
        persistAsync()
    }

    fun clearCompleted() {
        _tasks.update { list -> list.filterNot { it.status == DownloadStatus.COMPLETED } }
        persistAsync()
    }

    fun clearPaused() {
        val removed = _tasks.value.filter {
            it.status == DownloadStatus.PAUSED ||
                it.status == DownloadStatus.FAILED ||
                it.status == DownloadStatus.CANCELLED
        }
        _tasks.update { list -> list.filterNot { it in removed } }
        appContext?.let { ctx ->
            removed.forEach { File(ctx.filesDir, "sdm_partial/${it.id}").deleteRecursively() }
        }
        persistAsync()
    }

    fun get(id: String): DownloadTask? = _tasks.value.firstOrNull { it.id == id }

    private fun loadFromDisk() {
        val ctx = appContext ?: return
        val file = File(ctx.filesDir, HISTORY_FILE)
        if (!file.exists()) return
        runCatching {
            val arr = JSONArray(file.readText())
            val loaded = mutableListOf<DownloadTask>()
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                val rawStatus = runCatching { DownloadStatus.valueOf(o.optString("status")) }
                    .getOrDefault(DownloadStatus.PAUSED)
                // Any task that was active when the app process died resumes as PAUSED
                val restoredStatus = when (rawStatus) {
                    DownloadStatus.QUEUED, DownloadStatus.RESUMING, DownloadStatus.DOWNLOADING, DownloadStatus.MERGING -> DownloadStatus.PAUSED
                    else -> rawStatus
                }
                loaded += DownloadTask(
                    id = o.getString("id"),
                    url = o.getString("url"),
                    title = o.getString("title"),
                    extractor = o.optString("extractor", "Web"),
                    thumbnailUrl = o.optString("thumbnailUrl").takeIf { it.isNotBlank() },
                    qualityLabel = o.optString("qualityLabel", "Best"),
                    formatSelector = o.optString("formatSelector", "best"),
                    isAudioOnly = o.optBoolean("isAudioOnly", false),
                    isDirectFile = o.optBoolean("isDirectFile", false),
                    directFileName = o.optString("directFileName").takeIf { it.isNotBlank() },
                    directVideoUrl = o.optString("directVideoUrl").takeIf { it.isNotBlank() },
                    directAudioUrl = o.optString("directAudioUrl").takeIf { it.isNotBlank() },
                    customFileName = o.optString("customFileName").takeIf { it.isNotBlank() },
                    mimeType = o.optString("mimeType").takeIf { it.isNotBlank() },
                    refererUrl = o.optString("refererUrl").takeIf { it.isNotBlank() },
                    mediaKind = runCatching { MediaKind.valueOf(o.optString("mediaKind")) }
                        .getOrDefault(MediaKind.VIDEO),
                    clipStartSec = o.optLong("clipStartSec", -1L).takeIf { it >= 0L },
                    clipEndSec = o.optLong("clipEndSec", -1L).takeIf { it > 0L },
                    status = restoredStatus,
                    progress = o.optDouble("progress", 0.0).toFloat(),
                    outputPath = o.optString("outputPath").takeIf { it.isNotBlank() },
                    outputUri = o.optString("outputUri").takeIf { it.isNotBlank() },
                    error = o.optString("error").takeIf { it.isNotBlank() },
                    createdAtMs = o.optLong("createdAtMs", System.currentTimeMillis())
                )
            }
            _tasks.update { current ->
                if (current.isEmpty()) {
                    loaded
                } else {
                    val existingIds = current.mapTo(HashSet()) { it.id }
                    current + loaded.filterNot { it.id in existingIds }
                }
            }
        }
    }

    private fun persistAsync() {
        val ctx = appContext ?: return
        val snapshot = _tasks.value
        ioScope.launch {
            runCatching {
                val arr = JSONArray()
                for (t in snapshot) {
                    arr.put(
                        JSONObject().apply {
                            put("id", t.id)
                            put("url", t.url)
                            put("title", t.title)
                            put("extractor", t.extractor)
                            put("thumbnailUrl", t.thumbnailUrl ?: "")
                            put("qualityLabel", t.qualityLabel)
                            put("formatSelector", t.formatSelector)
                            put("isAudioOnly", t.isAudioOnly)
                            put("isDirectFile", t.isDirectFile)
                            put("directFileName", t.directFileName ?: "")
                            put("directVideoUrl", t.directVideoUrl ?: "")
                            put("directAudioUrl", t.directAudioUrl ?: "")
                            put("customFileName", t.customFileName ?: "")
                            put("mimeType", t.mimeType ?: "")
                            put("refererUrl", t.refererUrl ?: "")
                            put("mediaKind", t.mediaKind.name)
                            put("clipStartSec", t.clipStartSec ?: -1L)
                            put("clipEndSec", t.clipEndSec ?: -1L)
                            put("status", t.status.name)
                            put("progress", t.progress.toDouble())
                            put("outputPath", t.outputPath ?: "")
                            put("outputUri", t.outputUri ?: "")
                            put("error", t.error ?: "")
                            put("createdAtMs", t.createdAtMs)
                        }
                    )
                }
                val tmp = File(ctx.filesDir, "$HISTORY_FILE.tmp")
                val target = File(ctx.filesDir, HISTORY_FILE)
                tmp.writeText(arr.toString())
                tmp.renameTo(target)
            }
        }
    }
}
