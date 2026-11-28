package com.xrotune.app.data.update

import com.xrotune.app.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/**
 * Release channel: GitHub Releases on the project repo. The APK attached to the
 * `latest` release is the update payload, and its tag (v1.0.2) is the version.
 */
object UpdateChecker {

    private const val OWNER = "protickbarman"
    private const val REPO = "XroTune-v2"
    private const val LATEST_URL = "https://api.github.com/repos/$OWNER/$REPO/releases/latest"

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

    /** Returns the newest release when it is newer than the installed build. */
    suspend fun latest(): Release? = withContext(Dispatchers.IO) {
        runCatching {
            val request = Request.Builder()
                .url(LATEST_URL)
                .header("Accept", "application/vnd.github+json")
                .header("User-Agent", "XroTune-Android")
                .build()

            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return@use null
                val body = response.body?.string()?.takeIf { it.isNotBlank() } ?: return@use null
                val json = JSONObject(body)
                if (json.optBoolean("draft", false)) return@use null

                val tag = json.optString("tag_name").ifBlank { return@use null }
                val version = tag.removePrefix("v").trim()
                if (!isNewer(version, BuildConfig.VERSION_NAME)) return@use null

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
                val url = apkUrl ?: return@use null

                Release(
                    tag = tag,
                    version = version,
                    notes = json.optString("body").trim(),
                    apkUrl = url,
                    apkSize = apkSize
                )
            }
        }.getOrNull()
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
