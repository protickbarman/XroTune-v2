package com.xrotune.app.data.update

import com.xrotune.app.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.TimeUnit

/**
 * Release channel: GitHub Releases on the project repo. The APK attached to the
 * `latest` release is the update payload, and its tag (v1.0.2) is the version.
 */
object UpdateChecker {

    // Release channels. The newest non-draft release across all of them wins, so an update
    // published to either repo reaches every install. protickbarman is the historical
    // channel; xpro-004 is the repo this project is maintained in now.
    private val CHANNELS = listOf(
        "protickbarman" to "XroTune-v2",
        "xpro-004" to "XroTune-v2"
    )

    private val client = OkHttpClient.Builder()
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .build()

    data class Release(
        val tag: String,
        val version: String,
        val notes: String,
        val apkUrl: String,
        val apkSize: Long
    )

    /**
     * Newest release across all channels, regardless of what is installed.
     * A [Result.failure] means every channel was unreachable, which is what lets the
     * manual "check for updates" action tell "you are current" from "no connection".
     */
    suspend fun fetch(): Result<Release?> = withContext(Dispatchers.IO) {
        var newest: Release? = null
        var reachedAny = false
        var lastError: Throwable? = null

        for ((owner, repo) in CHANNELS) {
            runCatching { fetchChannel(owner, repo) }
                .onSuccess { candidate ->
                    reachedAny = true
                    val current = newest
                    if (candidate != null && (current == null || isNewer(candidate.version, current.version))) {
                        newest = candidate
                    }
                }
                .onFailure { lastError = it }
        }

        if (reachedAny) Result.success(newest)
        else Result.failure(lastError ?: IOException("No release channel reachable"))
    }

    /** Returns the newest release when it is newer than the installed build. */
    suspend fun latest(): Release? = fetch().getOrNull()
        ?.takeIf { isNewer(it.version, BuildConfig.VERSION_NAME) }

    /**
     * The unauthenticated API allows 60 requests an hour per IP; a carrier NAT can burn
     * that in minutes and every install then sees "update failed". When the API refuses,
     * fall back to the public release redirect, which has no limit.
     */
    private fun fetchChannel(owner: String, repo: String): Release? {
        val viaApi = runCatching { fetchLatest(owner, repo) }
        viaApi.getOrNull()?.let { return it }
        return fetchLatestViaRedirect(owner, repo)
    }

    private fun fetchLatestViaRedirect(owner: String, repo: String): Release? {
        val request = Request.Builder()
            .url("https://github.com/$owner/$repo/releases/latest")
            .header("User-Agent", "XroTune-Android")
            .build()

        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) throw IOException("HTTP ${response.code}")
            val tag = response.request.url.toString().substringAfterLast("/releases/tag/", "")
            if (tag.isBlank()) return null

            val version = tag.removePrefix("v").trim()
            val apkUrl = "https://github.com/$owner/$repo/releases/download/$tag/XroTune-$tag-release.apk"
            val head = client.newCall(
                Request.Builder().url(apkUrl).head().header("User-Agent", "XroTune-Android").build()
            ).execute()
            head.use {
                if (!it.isSuccessful) return null
                return Release(
                    tag = tag,
                    version = version,
                    notes = "",
                    apkUrl = apkUrl,
                    apkSize = it.header("Content-Length")?.toLongOrNull() ?: 0L
                )
            }
        }
    }

    private fun fetchLatest(owner: String, repo: String): Release? {
        val request = Request.Builder()
            .url("https://api.github.com/repos/$owner/$repo/releases/latest")
            .header("Accept", "application/vnd.github+json")
            .header("User-Agent", "XroTune-Android")
            .build()

        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) throw IOException("HTTP ${response.code}")
            val body = response.body?.string()?.takeIf { it.isNotBlank() } ?: return null
            val json = JSONObject(body)
            if (json.optBoolean("draft", false)) return null

            val tag = json.optString("tag_name").ifBlank { return null }
            val version = tag.removePrefix("v").trim()

            val assets = json.optJSONArray("assets")
            var apkUrl: String? = null
            var apkSize = 0L
            if (assets != null) {
                for (i in 0 until assets.length()) {
                    val asset = assets.optJSONObject(i) ?: continue
                    val name = asset.optString("name").lowercase()
                    if (!name.endsWith(".apk")) continue
                    if (apkUrl == null || name.contains("release")) {
                        apkUrl = asset.optString("browser_download_url")
                        apkSize = asset.optLong("size")
                    }
                }
            }
            val url = apkUrl ?: return null

            return Release(
                tag = tag,
                version = version,
                notes = json.optString("body").trim(),
                apkUrl = url,
                apkSize = apkSize
            )
        }
    }

    /** Semver-ish comparison: "1.0.10" > "1.0.9", non-numeric parts are ignored. */
    fun isNewer(candidate: String, installed: String): Boolean {
        val a = candidate.split('.', '-', '+').mapNotNull { it.toIntOrNull() }
        val b = installed.split('.', '-', '+').mapNotNull { it.toIntOrNull() }
        if (a.isEmpty()) return false
        for (i in 0 until maxOf(a.size, b.size)) {
            val left = a.getOrElse(i) { 0 }
            val right = b.getOrElse(i) { 0 }
            if (left != right) return left > right
        }
        return false
    }
}
