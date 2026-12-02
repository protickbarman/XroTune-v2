package com.xrotune.app.data.update

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import com.xrotune.app.BuildConfig
import com.xrotune.app.util.AppLogger
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * In-app updater: checks the repo's latest release, downloads its APK into the cache and
 * hands it to the system installer through a FileProvider.
 */
object UpdateController {

    sealed interface State {
        data object Idle : State
        data object Checking : State
        data class Available(val release: UpdateChecker.Release) : State
        data class Downloading(val release: UpdateChecker.Release, val percent: Int) : State
        data class Ready(val release: UpdateChecker.Release, val file: File) : State
        data class Failed(val release: UpdateChecker.Release?, val message: String) : State
    }

    private const val PREFS = "xrotune_updates"
    private const val KEY_LAST_CHECK = "last_check_at"
    private const val KEY_SKIPPED_TAG = "skipped_tag"
    private const val CHECK_INTERVAL_MS = 6 * 60 * 60 * 1000L

    private val _state = MutableStateFlow<State>(State.Idle)
    val state: StateFlow<State> = _state.asStateFlow()

    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .build()

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun dismiss() {
        _state.value = State.Idle
    }

    fun skipCurrent(context: Context) {
        val release = when (val s = _state.value) {
            is State.Available -> s.release
            is State.Downloading -> s.release
            is State.Ready -> s.release
            is State.Failed -> s.release
            else -> null
        }
        release?.let { prefs(context).edit().putString(KEY_SKIPPED_TAG, it.tag).apply() }
        _state.value = State.Idle
    }

    enum class CheckResult { UPDATE_AVAILABLE, UP_TO_DATE, FAILED, BUSY }

    /**
     * Checks the release channels.
     *
     * A forced (user initiated) check reports failures through [State.Failed] so the
     * caller can explain what happened; the silent launch check stays quiet instead of
     * throwing an error dialog at someone who is simply offline.
     */
    suspend fun check(context: Context, force: Boolean = false): CheckResult {
        if (_state.value is State.Checking || _state.value is State.Downloading) return CheckResult.BUSY

        val prefs = prefs(context)
        val now = System.currentTimeMillis()
        if (!force) {
            val last = prefs.getLong(KEY_LAST_CHECK, 0L)
            if (now - last < CHECK_INTERVAL_MS) return CheckResult.UP_TO_DATE
        }
        _state.value = State.Checking
        prefs.edit().putLong(KEY_LAST_CHECK, now).apply()

        val result = UpdateChecker.fetch()
        val failure = result.exceptionOrNull()
        if (failure != null) {
            val reason = failure.message?.takeIf { it.isNotBlank() } ?: "network error"
            _state.value = if (force) State.Failed(null, "Couldn't reach GitHub ($reason)") else State.Idle
            return CheckResult.FAILED
        }

        val newest = result.getOrNull()
        val release = newest?.takeIf { UpdateChecker.isNewer(it.version, BuildConfig.VERSION_NAME) }
        return when {
            release == null -> {
                _state.value = State.Idle
                CheckResult.UP_TO_DATE
            }
            !force && prefs.getString(KEY_SKIPPED_TAG, null) == release.tag -> {
                _state.value = State.Idle
                CheckResult.UP_TO_DATE
            }
            else -> {
                _state.value = State.Available(release)
                CheckResult.UPDATE_AVAILABLE
            }
        }
    }

    suspend fun download(context: Context) {
        val release = (state.value as? State.Available)?.release ?: return
        _state.value = State.Downloading(release, 0)

        val result = withContext(Dispatchers.IO) {
            runCatching {
                val dir = File(context.cacheDir, "updates").apply { mkdirs() }
                val target = File(dir, "xrotune-${release.version}.apk")
                if (target.exists() && release.apkSize > 0 && target.length() == release.apkSize) {
                    return@runCatching target
                }

                val response = client.newCall(
                    Request.Builder().url(release.apkUrl).header("User-Agent", "XroTune-Android").build()
                ).execute()
                if (!response.isSuccessful) error("HTTP ${response.code}")
                val body = response.body ?: error("Empty response")
                val total = body.contentLength().coerceAtLeast(release.apkSize)

                body.byteStream().use { input ->
                    target.outputStream().use { output ->
                        val buffer = ByteArray(64 * 1024)
                        var written = 0L
                        var lastPercent = -1
                        while (true) {
                            val read = input.read(buffer)
                            if (read <= 0) break
                            output.write(buffer, 0, read)
                            written += read
                            if (total > 0) {
                                val percent = ((written * 100) / total).toInt().coerceIn(0, 100)
                                if (percent != lastPercent && percent % 2 == 0) {
                                    lastPercent = percent
                                    _state.value = State.Downloading(release, percent)
                                }
                            }
                        }
                    }
                }
                if (target.length() < 1024 * 100) error("Downloaded file is too small")
                target
            }
        }

        _state.value = result.fold(
            onSuccess = { State.Ready(release, it) },
            onFailure = {
                AppLogger.error("Update", "download failed", it.message)
                State.Failed(release, it.message ?: "Download failed")
            }
        )
    }

    /** Returns false when the user must first allow installs from this app. */
    fun install(context: Context): Boolean {
        val ready = state.value as? State.Ready ?: return false
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
            !context.packageManager.canRequestPackageInstalls()
        ) {
            runCatching {
                context.startActivity(
                    Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES)
                        .setData(Uri.parse("package:${context.packageName}"))
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                )
            }
            return false
        }

        return runCatching {
            val uri = FileProvider.getUriForFile(
                context,
                "${context.packageName}.fileprovider",
                ready.file
            )
            context.startActivity(
                Intent(Intent.ACTION_VIEW)
                    .setDataAndType(uri, "application/vnd.android.package-archive")
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            )
            true
        }.getOrElse {
            AppLogger.error("Update", "install failed", it.message)
            _state.value = State.Failed(ready.release, it.message ?: "Installer not available")
            false
        }
    }
}
