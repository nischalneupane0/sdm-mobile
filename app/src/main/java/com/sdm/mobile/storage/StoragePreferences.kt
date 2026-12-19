package com.sdm.mobile.storage

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.webkit.MimeTypeMap
import androidx.documentfile.provider.DocumentFile
import com.sdm.mobile.model.sanitizeFileName
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.io.File

data class SavedFileResult(
    val displayPath: String,
    val contentUri: String?
)

/**
 * Manages the user's default download storage folder (persisted in SharedPreferences).
 * Defaults to public Downloads/SDM, or any folder chosen via Android's folder picker (SAF).
 */
object StoragePreferences {
    private const val PREFS = "sdm_storage_prefs"
    private const val KEY_TREE_URI = "download_tree_uri"
    private const val KEY_LABEL = "download_folder_label"
    private const val KEY_CONNECTIONS = "download_connections"
    private const val KEY_PLAYER_PKG = "default_player_pkg"
    private const val KEY_PLAYER_LABEL = "default_player_label"
    private const val KEY_THEME_MODE = "app_theme_mode"
    const val DEFAULT_LABEL = "Downloads/SDM"
    const val DEFAULT_CONNECTIONS = 32
    const val PLAYER_SYSTEM_DEFAULT = ""
    const val PLAYER_ALWAYS_ASK = "__ASK__"
    const val THEME_SYSTEM = "system"
    const val THEME_LIGHT = "light"
    const val THEME_DARK = "dark"

    private val _folderLabel = MutableStateFlow(DEFAULT_LABEL)
    val folderLabel: StateFlow<String> = _folderLabel

    private val _hasCustomFolder = MutableStateFlow(false)
    val hasCustomFolder: StateFlow<Boolean> = _hasCustomFolder

    private val _connections = MutableStateFlow(DEFAULT_CONNECTIONS)
    val connections: StateFlow<Int> = _connections

    private val _defaultPlayerPackage = MutableStateFlow(PLAYER_SYSTEM_DEFAULT)
    val defaultPlayerPackage: StateFlow<String> = _defaultPlayerPackage

    private val _defaultPlayerLabel = MutableStateFlow("System Default")
    val defaultPlayerLabel: StateFlow<String> = _defaultPlayerLabel

    private val _themeMode = MutableStateFlow(THEME_SYSTEM)
    val themeMode: StateFlow<String> = _themeMode

    fun init(context: Context) {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val savedUri = prefs.getString(KEY_TREE_URI, null)
        val savedLabel = prefs.getString(KEY_LABEL, null)
        _connections.value = prefs.getInt(KEY_CONNECTIONS, DEFAULT_CONNECTIONS).coerceIn(4, 32)
        _defaultPlayerPackage.value = prefs.getString(KEY_PLAYER_PKG, PLAYER_SYSTEM_DEFAULT) ?: PLAYER_SYSTEM_DEFAULT
        _defaultPlayerLabel.value = prefs.getString(KEY_PLAYER_LABEL, "System Default") ?: "System Default"
        _themeMode.value = prefs.getString(KEY_THEME_MODE, THEME_SYSTEM) ?: THEME_SYSTEM
        if (!savedUri.isNullOrBlank()) {
            _folderLabel.value = savedLabel ?: formatTreeUriLabel(Uri.parse(savedUri))
            _hasCustomFolder.value = true
        } else {
            _folderLabel.value = DEFAULT_LABEL
            _hasCustomFolder.value = false
        }
    }

    fun setThemeMode(context: Context, mode: String) {
        val normalized = when (mode) {
            THEME_LIGHT -> THEME_LIGHT
            THEME_DARK -> THEME_DARK
            else -> THEME_SYSTEM
        }
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_THEME_MODE, normalized)
            .apply()
        _themeMode.value = normalized
    }

    fun setDefaultPlayer(context: Context, packageName: String, label: String) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_PLAYER_PKG, packageName)
            .putString(KEY_PLAYER_LABEL, label)
            .apply()
        _defaultPlayerPackage.value = packageName
        _defaultPlayerLabel.value = label
    }

    fun setConnections(context: Context, count: Int) {
        val clamped = count.coerceIn(4, 32)
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putInt(KEY_CONNECTIONS, clamped)
            .apply()
        _connections.value = clamped
    }

    fun setCustomFolder(context: Context, treeUri: Uri) {
        val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
        runCatching {
            context.contentResolver.takePersistableUriPermission(treeUri, flags)
        }
        val label = formatTreeUriLabel(treeUri)
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_TREE_URI, treeUri.toString())
            .putString(KEY_LABEL, label)
            .apply()
        _folderLabel.value = label
        _hasCustomFolder.value = true
    }

    fun resetToDefault(context: Context) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .remove(KEY_TREE_URI)
            .remove(KEY_LABEL)
            .apply()
        _folderLabel.value = DEFAULT_LABEL
        _hasCustomFolder.value = false
    }

    fun getCustomTreeUri(context: Context): Uri? {
        val raw = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY_TREE_URI, null)
        return raw?.takeIf { it.isNotBlank() }?.let(Uri::parse)
    }

    /**
     * Exports a downloaded file into the user's configured default storage folder
     * (either their custom SAF folder or public Downloads/SDM via MediaStore).
     * If `customName` is provided, uses that name while preserving the source file extension.
     */
    fun saveToDefaultStorage(
        context: Context,
        source: File,
        mimeHint: String? = null,
        customName: String? = null
    ): SavedFileResult {
        val exportName = resolveExportFileName(source.name, customName)
        val mime = mimeHint ?: guessMimeType(exportName)
        val customUri = getCustomTreeUri(context)
        if (customUri != null) {
            val dir = DocumentFile.fromTreeUri(context, customUri)
            if (dir != null && dir.canWrite()) {
                val targetName = uniqueDocumentName(dir, exportName)
                val doc = dir.createFile(mime, targetName)
                    ?: error("Could not create file in selected storage folder")
                context.contentResolver.openOutputStream(doc.uri)?.use { out ->
                    source.inputStream().use { it.copyTo(out, bufferSize = 1024 * 1024) }
                } ?: error("Could not open output stream for selected storage folder")
                return SavedFileResult("${_folderLabel.value}/$targetName", doc.uri.toString())
            }
        }
        return saveToPublicDownloads(context, source, exportName, mime)
    }

    /**
     * Deletes a previously exported file from the device (supports MediaStore, SAF DocumentFile, and File paths).
     */
    fun deleteSavedFile(context: Context, outputUri: String?, outputPath: String?): Boolean {
        if (!outputUri.isNullOrBlank()) {
            val uri = runCatching { Uri.parse(outputUri) }.getOrNull()
            if (uri != null) {
                when (uri.scheme?.lowercase()) {
                    "content" -> {
                        val deletedViaDoc = runCatching {
                            DocumentFile.fromSingleUri(context, uri)?.let { doc ->
                                doc.exists() && doc.delete()
                            } == true
                        }.getOrDefault(false)
                        if (deletedViaDoc) return true

                        val deletedViaResolver = runCatching {
                            context.contentResolver.delete(uri, null, null) > 0
                        }.getOrDefault(false)
                        if (deletedViaResolver) return true
                    }
                    "file" -> {
                        val path = uri.path
                        if (!path.isNullOrBlank()) {
                            val deleted = runCatching { File(path).delete() }.getOrDefault(false)
                            if (deleted) return true
                        }
                    }
                }
            }
        }
        if (!outputPath.isNullOrBlank()) {
            val f = File(outputPath)
            if (f.exists()) {
                return runCatching { f.delete() }.getOrDefault(false)
            }
        }
        return false
    }

    private fun resolveExportFileName(sourceName: String, customName: String?): String {
        val cleaned = customName?.let(::sanitizeFileName)?.takeIf { it.isNotBlank() } ?: return sourceName
        val srcExt = sourceName.substringAfterLast('.', "")
        if (srcExt.isBlank()) return cleaned
        return if (cleaned.endsWith(".$srcExt", ignoreCase = true)) cleaned else "$cleaned.$srcExt"
    }

    private fun saveToPublicDownloads(
        context: Context,
        source: File,
        exportName: String,
        mime: String
    ): SavedFileResult {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val values = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, exportName)
                put(MediaStore.Downloads.MIME_TYPE, mime)
                put(MediaStore.Downloads.RELATIVE_PATH, "${Environment.DIRECTORY_DOWNLOADS}/SDM")
                put(MediaStore.Downloads.IS_PENDING, 1)
            }
            val resolver = context.contentResolver
            val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                ?: error("Could not create MediaStore entry")
            resolver.openOutputStream(uri)?.use { out ->
                source.inputStream().use { it.copyTo(out, bufferSize = 1024 * 1024) }
            }
            values.clear()
            values.put(MediaStore.Downloads.IS_PENDING, 0)
            resolver.update(uri, values, null, null)
            return SavedFileResult("$DEFAULT_LABEL/$exportName", uri.toString())
        } else {
            @Suppress("DEPRECATION")
            val dir = File(
                Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
                "SDM"
            ).apply { mkdirs() }
            val dest = File(dir, exportName)
            source.copyTo(dest, overwrite = true)
            return SavedFileResult(dest.absolutePath, Uri.fromFile(dest).toString())
        }
    }

    private fun uniqueDocumentName(dir: DocumentFile, name: String): String {
        if (dir.findFile(name) == null) return name
        val dot = name.lastIndexOf('.')
        val stem = if (dot > 0) name.substring(0, dot) else name
        val ext = if (dot > 0) name.substring(dot) else ""
        var i = 1
        while (dir.findFile("$stem ($i)$ext") != null) i++
        return "$stem ($i)$ext"
    }

    private fun formatTreeUriLabel(uri: Uri): String {
        val last = uri.lastPathSegment ?: return "Custom Folder"
        val cleaned = last.substringAfter(':', last)
        return cleaned.ifBlank { "Internal Storage" }
    }

    fun guessMimeType(fileName: String): String {
        val ext = fileName.substringAfterLast('.', "").lowercase()
        return when (ext) {
            "apk" -> "application/vnd.android.package-archive"
            "mp4", "mkv", "webm", "mov" -> "video/$ext"
            "mp3" -> "audio/mpeg"
            "m4a" -> "audio/mp4"
            "flac" -> "audio/flac"
            "wav" -> "audio/wav"
            "ogg", "opus" -> "audio/ogg"
            "pdf" -> "application/pdf"
            "zip" -> "application/zip"
            "rar" -> "application/vnd.rar"
            "7z" -> "application/x-7z-compressed"
            else -> MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext)
                ?: "application/octet-stream"
        }
    }
}
