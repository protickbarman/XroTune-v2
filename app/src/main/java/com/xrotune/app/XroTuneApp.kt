package com.xrotune.app

import android.app.Application
import android.content.Context
import android.os.Build
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import com.xrotune.app.data.local.AppDataBackup
import com.xrotune.app.data.local.MusicDatabase
import com.xrotune.app.data.local.OfflineLibraryRestore
import com.xrotune.app.data.update.UpdateCheckWorker
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.util.concurrent.TimeUnit

/**
 * Records the last uncaught exception to disk so a crash can be reported without adb:
 * the next launch surfaces it in the Downloads diagnostics footer.
 */
class XroTuneApp : Application() {

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onCreate() {
        super.onCreate()
        // Before Room opens: a fresh install picks the database back up from Documents/XroTune.
        runCatching { AppDataBackup.restoreDatabaseIfMissing(this) }
        // Then re-index the download folder: a reinstall has an empty table but the files
        // may still be on disk.
        appScope.launch {
            runCatching {
                OfflineLibraryRestore.run(this@XroTuneApp, MusicDatabase.getDatabase(this@XroTuneApp).musicDao())
            }
        }
        scheduleUpdateChecks()
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            runCatching {
                val report = buildString {
                    appendLine("${Build.MANUFACTURER} ${Build.MODEL} / API ${Build.VERSION.SDK_INT}")
                    appendLine("thread=${thread.name}")
                    appendLine(throwable.stackTraceToString())
                }
                File(filesDir, CRASH_FILE).writeText(report)
            }
            previous?.uncaughtException(thread, throwable) ?: Runtime.getRuntime().halt(2)
        }
    }

    /**
     * WorkManager keeps the release check alive while the app is closed. Two hours is the
     * practical floor for "you hear about it soon" without waking the radio constantly;
     * Android may defer it further in Doze.
     */
    private fun scheduleUpdateChecks() {
        val request = PeriodicWorkRequestBuilder<UpdateCheckWorker>(
            UPDATE_INTERVAL_HOURS, TimeUnit.HOURS
        )
            .setConstraints(
                Constraints.Builder()
                    .setRequiredNetworkType(NetworkType.CONNECTED)
                    .build()
            )
            .setInitialDelay(30, TimeUnit.MINUTES)
            .build()

        runCatching {
            WorkManager.getInstance(this).enqueueUniquePeriodicWork(
                UPDATE_WORK_NAME,
                ExistingPeriodicWorkPolicy.KEEP,
                request
            )
        }
    }

    companion object {
        private const val CRASH_FILE = "last_crash.txt"
        private const val UPDATE_WORK_NAME = "xrotune-update-check"
        private const val UPDATE_INTERVAL_HOURS = 2L

        fun lastCrash(context: Context): String? = runCatching {
            File(context.applicationContext.filesDir, CRASH_FILE)
                .takeIf { it.exists() }
                ?.readText()
                ?.takeIf { it.isNotBlank() }
        }.getOrNull()

        fun clearLastCrash(context: Context) {
            runCatching { File(context.applicationContext.filesDir, CRASH_FILE).delete() }
        }
    }
}
