package com.xrotune.app.data.update

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import com.xrotune.app.BuildConfig
import com.xrotune.app.MainActivity
import com.xrotune.app.R

/**
 * Posts one notification per release tag, so a user who never opens the app still
 * hears about a new build.
 */
object UpdateNotifier {

    const val EXTRA_OPEN_UPDATES = "com.xrotune.app.OPEN_UPDATES"

    private const val CHANNEL_ID = "updates"
    private const val NOTIFICATION_ID = 4201
    private const val PREFS = "xrotune_updates"
    private const val KEY_NOTIFIED_TAG = "notified_tag"

    fun notifyIfNew(context: Context, release: UpdateChecker.Release) {
        if (!UpdateChecker.isNewer(release.version, BuildConfig.VERSION_NAME)) return

        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        if (prefs.getString(KEY_NOTIFIED_TAG, null) == release.tag) return

        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        ensureChannel(manager)

        val intent = Intent(context, MainActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            putExtra(EXTRA_OPEN_UPDATES, true)
        }
        val pending = PendingIntent.getActivity(
            context,
            0,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val summary = release.notes.lineSequence()
            .firstOrNull { it.isNotBlank() }
            ?.take(120)
            ?: "A newer version is ready to download."

        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_launcher_monochrome)
            .setContentTitle("XroTune ${release.version} is available")
            .setContentText(summary)
            .setStyle(NotificationCompat.BigTextStyle().bigText(release.notes.ifBlank { summary }))
            .setAutoCancel(true)
            .setContentIntent(pending)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .build()

        runCatching { manager.notify(NOTIFICATION_ID, notification) }
        prefs.edit().putString(KEY_NOTIFIED_TAG, release.tag).apply()
    }

    private fun ensureChannel(manager: NotificationManager) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        if (manager.getNotificationChannel(CHANNEL_ID) != null) return
        manager.createNotificationChannel(
            NotificationChannel(
                CHANNEL_ID,
                "App updates",
                NotificationManager.IMPORTANCE_DEFAULT
            ).apply {
                description = "Tells you when a new XroTune build is on GitHub"
            }
        )
    }
}
