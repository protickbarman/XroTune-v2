package com.xrotune.app.data.update

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters

/**
 * Background release check. WorkManager owns the schedule and the network constraint,
 * so this runs even when the app was never opened since the last build.
 */
class UpdateCheckWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val release = UpdateChecker.fetch().getOrNull() ?: return Result.success()
        UpdateNotifier.notifyIfNew(applicationContext, release)
        return Result.success()
    }
}
