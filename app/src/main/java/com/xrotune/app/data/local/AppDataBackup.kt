package com.xrotune.app.data.local

import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.annotation.RequiresApi
import org.json.JSONObject
import java.io.File

/**
 * Mirrors settings and the song database into Documents/XroTune. The app sandbox is wiped
 * on uninstall; shared storage is not, so a reinstall can pick everything back up.
 */
object AppDataBackup {

    private const val FOLDER = "XroTune"
    private const val SETTINGS_NAME = "xrotune-settings.json"
    private const val DB_NAME = "xrotune_music.db"
    private const val STORAGE_NAME = "xrotune-storage.json"

    fun writeSettings(context: Context, json: String): Boolean =
        writeFile(context, SETTINGS_NAME, "application/json", json.toByteArray())

    fun readSettings(context: Context): String? =
        readFile(context, SETTINGS_NAME)?.toString(Charsets.UTF_8)

    /**
     * Writes a consistent snapshot of the song database. `VACUUM INTO` produces one file
     * without a WAL; on API < 30 it is unavailable, so the database file is copied raw
     * (with its -wal) instead.
     */
    fun backupDatabase(context: Context): Boolean {
        val live = context.getDatabasePath(DB_NAME)
        if (!live.exists() || live.length() == 0L) return false

        val snapshot = File(context.cacheDir, "db-snapshot.db")
        if (snapshot.exists()) snapshot.delete()

        val ok = try {
            MusicDatabase.getDatabase(context).openHelper.writableDatabase
                .execSQL("VACUUM INTO '${snapshot.absolutePath}'")
            true
        } catch (t: Throwable) {
            // VACUUM INTO needs SQLite 3.27 (API 30); older devices get a raw copy.
            try {
                live.copyTo(snapshot, overwrite = true)
                File("${live.path}-wal").takeIf { it.exists() }
                    ?.copyTo(File("${snapshot.path}-wal"), overwrite = true)
                true
            } catch (t2: Throwable) {
                false
            }
        }
        if (!ok || !snapshot.exists()) return false

        val bytes = try { snapshot.readBytes() } catch (t: Throwable) { null } ?: return false
        snapshot.delete()
        return writeFile(context, DB_NAME, "application/octet-stream", bytes)
    }

    /**
     * Restores the database only when this install has none yet, i.e. right after a
     * reinstall. Must run before Room opens the file.
     */
    fun restoreDatabaseIfMissing(context: Context): Boolean {
        val live = context.getDatabasePath(DB_NAME)
        if (live.exists() && live.length() > 0L) return false
        val bytes = readFile(context, DB_NAME) ?: return false
        return try {
            live.parentFile?.mkdirs()
            live.writeBytes(bytes)
            File("${live.path}-wal").delete()
            File("${live.path}-shm").delete()
            true
        } catch (t: Throwable) {
            false
        }
    }

    /**
     * Remembers which folder the user picked. The SAF grant itself does not survive an
     * uninstall, but the URI does, so the app can point the picker straight back at the
     * folder and restore the library with one tap.
     */
    fun writeStorageTree(context: Context, treeUri: String?) {
        val json = JSONObject().put("tree", treeUri ?: "").toString()
        writeFile(context, STORAGE_NAME, "application/json", json.toByteArray())
    }

    fun readStorageTree(context: Context): String? {
        val raw = readFile(context, STORAGE_NAME)?.toString(Charsets.UTF_8) ?: return null
        return runCatching {
            JSONObject(raw).optString("tree").takeIf { it.isNotBlank() }
        }.getOrNull()
    }

    private fun writeFile(context: Context, name: String, mime: String, bytes: ByteArray): Boolean {
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                writeFileQ(context, name, mime, bytes)
            } else {
                val dir = File(
                    Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOCUMENTS),
                    FOLDER
                )
                if (!dir.exists()) dir.mkdirs()
                File(dir, name).writeBytes(bytes)
            }
            true
        } catch (t: Throwable) {
            false
        }
    }

    private fun readFile(context: Context, name: String): ByteArray? {
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                readFileQ(context, name)
            } else {
                val dir = File(
                    Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOCUMENTS),
                    FOLDER
                )
                File(dir, name).takeIf { it.exists() }?.readBytes()
            }
        } catch (t: Throwable) {
            null
        }
    }

    @RequiresApi(Build.VERSION_CODES.Q)
    private fun writeFileQ(context: Context, name: String, mime: String, bytes: ByteArray) {
        val resolver = context.contentResolver
        val collection = MediaStore.Files.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        val selection = "${MediaStore.MediaColumns.RELATIVE_PATH}=? AND ${MediaStore.MediaColumns.DISPLAY_NAME}=?"
        val args = arrayOf("${Environment.DIRECTORY_DOCUMENTS}/$FOLDER/", name)

        val existingId = resolver.query(
            collection, arrayOf(MediaStore.MediaColumns._ID), selection, args, null
        )?.use { if (it.moveToFirst()) it.getLong(0) else null }

        if (existingId != null) {
            val uri = ContentUris.withAppendedId(collection, existingId)
            resolver.openOutputStream(uri, "wt")?.use { it.write(bytes) }
        } else {
            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, name)
                put(MediaStore.MediaColumns.MIME_TYPE, mime)
                put(MediaStore.MediaColumns.RELATIVE_PATH, "${Environment.DIRECTORY_DOCUMENTS}/$FOLDER")
            }
            val uri = resolver.insert(collection, values)
            if (uri != null) resolver.openOutputStream(uri)?.use { it.write(bytes) }
        }
    }

    @RequiresApi(Build.VERSION_CODES.Q)
    private fun readFileQ(context: Context, name: String): ByteArray? {
        val resolver = context.contentResolver
        val collection = MediaStore.Files.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        val selection = "${MediaStore.MediaColumns.RELATIVE_PATH}=? AND ${MediaStore.MediaColumns.DISPLAY_NAME}=?"
        val args = arrayOf("${Environment.DIRECTORY_DOCUMENTS}/$FOLDER/", name)
        return resolver.query(
            collection, arrayOf(MediaStore.MediaColumns._ID), selection, args, null
        )?.use { cursor ->
            if (!cursor.moveToFirst()) null
            else {
                val uri = ContentUris.withAppendedId(collection, cursor.getLong(0))
                resolver.openInputStream(uri)?.use { it.readBytes() }
            }
        }
    }
}
