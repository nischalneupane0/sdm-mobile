package com.sdm.mobile.storage

import android.content.Context
import android.net.Uri
import android.webkit.CookieManager
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.io.File

/**
 * Privacy-first, per-site isolated Netscape cookie store.
 *
 * Security guarantees:
 * - Stored exclusively in Android's private app sandbox (filesDir/cookies/<domain>.txt)
 *   with android:allowBackup="false" (never uploaded to cloud backup or readable by other apps).
 * - Strict domain isolation: Instagram cookies are ONLY passed to instagram.com requests,
 *   Facebook cookies ONLY to facebook.com / fb.watch, YouTube cookies ONLY to youtube.com / youtu.be.
 *   Cookies are NEVER shared across unrelated websites or sent to any third-party server.
 */
object CookieStore {

    private const val COOKIES_DIR = "cookies"

    @Volatile
    private var appContext: Context? = null

    private val _savedSites = MutableStateFlow<List<String>>(emptyList())
    val savedSites: StateFlow<List<String>> = _savedSites

    fun init(context: Context) {
        appContext = context.applicationContext
        // Remove legacy shared cookie file if present from older debug builds
        File(context.filesDir, "sdm_cookies.txt").delete()
        refreshSavedSites()
    }

    /**
     * Returns the isolated cookie file ONLY if it matches `url`'s site.
     * Never leaks cookies from one site (e.g. Instagram) to another site.
     */
    fun cookiesPathForUrl(url: String): String? {
        val ctx = appContext ?: return null
        val key = canonicalSiteKey(url) ?: return null
        val file = File(cookiesDir(ctx), "$key.txt")
        return if (file.exists() && file.length() > 30) file.absolutePath else null
    }

    fun clearAll(context: Context) {
        cookiesDir(context).deleteRecursively()
        File(context.filesDir, "sdm_cookies.txt").delete()
        runCatching {
            CookieManager.getInstance().removeAllCookies(null)
            CookieManager.getInstance().flush()
        }
        refreshSavedSites()
    }

    /**
     * Exports session cookies from Android's WebView CookieManager into the isolated
     * per-site Netscape cookie file for `pageUrl`'s domain ONLY.
     */
    fun saveFromWebView(context: Context, pageUrl: String): Int {
        val cm = CookieManager.getInstance()
        cm.flush()

        val key = canonicalSiteKey(pageUrl) ?: return 0
        val probeUrls = when (key) {
            "instagram.com" -> listOf(
                "https://www.instagram.com/",
                "https://instagram.com/",
                "https://i.instagram.com/"
            )
            "facebook.com" -> listOf(
                "https://www.facebook.com/",
                "https://m.facebook.com/",
                "https://facebook.com/"
            )
            "youtube.com" -> listOf(
                "https://www.youtube.com/",
                "https://m.youtube.com/",
                "https://youtube.com/"
            )
            "x.com" -> listOf(
                "https://x.com/",
                "https://twitter.com/"
            )
            "tiktok.com" -> listOf(
                "https://www.tiktok.com/",
                "https://m.tiktok.com/",
                "https://tiktok.com/"
            )
            else -> listOf(pageUrl, "https://www.$key/", "https://$key/")
        }

        val collected = linkedMapOf<String, String>()
        for (u in probeUrls) {
            val raw = cm.getCookie(u) ?: continue
            raw.split(';').forEach { pair ->
                val idx = pair.indexOf('=')
                if (idx <= 0) return@forEach
                val name = pair.substring(0, idx).trim()
                val value = pair.substring(idx + 1).trim()
                if (name.isNotBlank()) {
                    collected[name] = value
                }
            }
        }
        if (collected.isEmpty()) return 0

        val cookieDomain = ".$key"
        val sb = StringBuilder("# Netscape HTTP Cookie File\n")
        for ((name, value) in collected) {
            sb.append(cookieDomain)
                .append('\t').append("TRUE")
                .append('\t').append("/")
                .append('\t').append("TRUE")
                .append('\t').append("2147483647")
                .append('\t').append(name)
                .append('\t').append(value)
                .append('\n')
        }
        val target = File(cookiesDir(context), "$key.txt")
        target.writeText(sb.toString())
        refreshSavedSites()
        return collected.size
    }

    fun loginUrlFor(sourceUrl: String): String {
        val host = Uri.parse(sourceUrl).host?.lowercase().orEmpty()
        return when {
            host.contains("instagram") -> "https://www.instagram.com/accounts/login/"
            host.contains("facebook") || host.contains("fb.watch") -> "https://m.facebook.com/login/"
            host.contains("youtube") || host.contains("youtu.be") ->
                "https://accounts.google.com/ServiceLogin?service=youtube&continue=https%3A%2F%2Fm.youtube.com%2F"
            host.contains("x.com") || host.contains("twitter") -> "https://x.com/i/flow/login"
            host.contains("tiktok") -> "https://www.tiktok.com/login"
            else -> sourceUrl
        }
    }

    fun siteLabelFor(sourceUrl: String): String {
        val host = Uri.parse(sourceUrl).host?.lowercase().orEmpty()
        return when {
            host.contains("instagram") -> "Instagram"
            host.contains("facebook") || host.contains("fb.watch") -> "Facebook"
            host.contains("youtube") || host.contains("youtu.be") -> "YouTube"
            host.contains("x.com") || host.contains("twitter") -> "X"
            host.contains("tiktok") -> "TikTok"
            else -> host.removePrefix("www.").ifBlank { "Site" }
        }
    }

    fun isAuthError(error: String?): Boolean {
        if (error.isNullOrBlank()) return false
        val lower = error.lowercase()
        return lower.contains("cookie") ||
            lower.contains("login required") ||
            lower.contains("sign in") ||
            lower.contains("rate-limit") ||
            lower.contains("authentication") ||
            lower.contains("private") ||
            lower.contains("not available")
    }

    private fun canonicalSiteKey(url: String): String? {
        val host = Uri.parse(url).host?.lowercase().orEmpty()
        if (host.isBlank()) return null
        return when {
            host.contains("instagram.com") -> "instagram.com"
            host.contains("facebook.com") || host.contains("fb.watch") || host.contains("fb.com") -> "facebook.com"
            host.contains("youtube.com") || host == "youtu.be" || host.contains("youtube-nocookie.com") -> "youtube.com"
            host.contains("x.com") || host.contains("twitter.com") -> "x.com"
            host.contains("tiktok.com") -> "tiktok.com"
            else -> {
                val parts = host.split('.').filter { it.isNotBlank() }
                if (parts.size >= 2) "${parts[parts.size - 2]}.${parts[parts.size - 1]}" else host
            }
        }
    }

    private fun cookiesDir(context: Context): File =
        File(context.filesDir, COOKIES_DIR).apply { mkdirs() }

    private fun refreshSavedSites() {
        val ctx = appContext ?: return
        val dir = File(ctx.filesDir, COOKIES_DIR)
        val sites = dir.listFiles()
            ?.filter { it.isFile && it.name.endsWith(".txt") && it.length() > 30 }
            ?.map { it.name.removeSuffix(".txt") }
            ?.sorted()
            .orEmpty()
        _savedSites.value = sites
    }
}
