package com.xrotune.app.data.local

import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.annotation.RequiresApi
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.io.OutputStream

/**
 * Offline audio lives in shared storage (Music/XroTune) instead of the app sandbox, so
 * uninstalling XroTune no longer deletes the user's music. API 29+ writes through
 * MediaStore; older devices write the folder directly.
 */
object SharedAudioStore {

    const val FOLDER = "XroTune"

    /**
     * Streams one track into Music/XroTune and returns the reference to store in the
     * database: a `content://` URI on API 29+, an absolute path below that.
     * [total] may be -1 when the server does not send a length; progress is then skipped.
     */
    fun save(
        context: Context,
        videoId: String,
        ext: String,
        mime: String,
        input: InputStream,
        total: Long,
        onProgress: (Float) -> Unit
    ): String = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
        saveToMediaStore(context, videoId, ext, mime, input, total, onProgress)
    } else {
        saveToFolder(videoId, ext, input, total, onProgress)
    }

    @RequiresApi(Build.VERSION_CODES.Q)
    private fun saveToMediaStore(
        context: Context,
        videoId: String,
        ext: String,
        mime: String,
        input: InputStream,
        total: Long,
        onProgress: (Float) -> Unit
    ): String {
        val resolver = context.contentResolver
        val collection = MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        val values = ContentValues().apply {
            put(MediaStore.Audio.Media.DISPLAY_NAME, "$videoId.$ext")
            put(MediaStore.Audio.Media.MIME_TYPE, mime)
            put(MediaStore.Audio.Media.RELATIVE_PATH, "${Environment.DIRECTORY_MUSIC}/$FOLDER")
            put(MediaStore.Audio.Media.IS_PENDING, 1)
        }
        val uri = resolver.insert(collection, values) ?: error("MediaStore insert failed")
        try {
            resolver.openOutputStream(uri)?.use { copy(input, it, total, onProgress) }
                ?: error("Cannot open $uri")
            resolver.update(uri, ContentValues().apply {
                put(MediaStore.Audio.Media.IS_PENDING, 0)
            }, null, null)
            return uri.toString()
        } catch (t: Throwable) {
            runCatching { resolver.delete(uri, null, null) }
            throw t
        }
    }

    private fun saveToFolder(
        videoId: String,
        ext: String,
        input: InputStream,
        total: Long,
        onProgress: (Float) -> Unit
    ): String {
        val dir = File(
            Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MUSIC),
            FOLDER
        )
        if (!dir.exists()) dir.mkdirs()
        val temp = File(dir, "$videoId.$ext.tmp")
        FileOutputStream(temp).use { copy(input, it, total, onProgress) }
        val target = File(dir, "$videoId.$ext")
        if (target.exists()) target.delete()
        if (!temp.renameTo(target)) {
            temp.copyTo(target, overwrite = true)
            temp.delete()
        }
        return target.absolutePath
    }

    private fun copy(input: InputStream, output: OutputStream, total: Long, onProgress: (Float) -> Unit) {
        val buffer = ByteArray(16 * 1024)
        var copied = 0L
        while (true) {
            val read = input.read(buffer)
            if (read == -1) break
            output.write(buffer, 0, read)
            copied += read
            if (total > 0L) onProgress((copied.toFloat() / total.toFloat()).coerceIn(0f, 1f))
        }
        output.flush()
    }

    /** True when [ref] still resolves - the file may have been deleted outside the app. */
    fun exists(context: Context, ref: String?): Boolean {
        if (ref.isNullOrBlank()) return false
        return runCatching {
            if (ref.startsWith("content://")) {
                context.contentResolver.openAssetFileDescriptor(Uri.parse(ref), "r")?.use { it.length > 0 } ?: false
            } else {
                File(ref).let { it.exists() && it.length() > 0L }
            }
        }.getOrDefault(false)
    }

    /** The URI handed to ExoPlayer; content:// is passed through, files become file://. */
    fun playable(ref: String): Uri =
        if (ref.startsWith("content://")) Uri.parse(ref) else Uri.fromFile(File(ref))

    fun sizeOf(context: Context, ref: String?): Long {
        if (ref.isNullOrBlank()) return 0L
        return runCatching {
            if (ref.startsWith("content://")) {
                context.contentResolver.openAssetFileDescriptor(Uri.parse(ref), "r")?.use { it.length } ?: 0L
            } else {
                File(ref).length()
            }
        }.getOrDefault(0L)
    }

    /** Removes the file, or the MediaStore row (which deletes the file with it). */
    fun delete(context: Context, ref: String?) {
        if (ref.isNullOrBlank()) return
        runCatching {
            if (ref.startsWith("content://")) context.contentResolver.delete(Uri.parse(ref), null, null)
            else File(ref).delete()
        }
    }

    /** Re-acquires a reference after a reinstall, when stored MediaStore URIs go stale. */
    fun findByVideoId(context: Context, videoId: String): String? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            val dir = File(
                Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MUSIC),
                FOLDER
            )
            return dir.listFiles()
                ?.firstOrNull { it.isFile && it.nameWithoutExtension == videoId && it.length() > 0L }
                ?.absolutePath
        }
        return findByVideoIdQ(context, videoId)
    }

    @RequiresApi(Build.VERSION_CODES.Q)
    private fun findByVideoIdQ(context: Context, videoId: String): String? {
        val collection = MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        return runCatching {
            context.contentResolver.query(
                collection,
                arrayOf(MediaStore.Audio.Media._ID),
                "${MediaStore.Audio.Media.RELATIVE_PATH} LIKE ? AND ${MediaStore.Audio.Media.DISPLAY_NAME} LIKE ?",
                arrayOf("${Environment.DIRECTORY_MUSIC}/$FOLDER%", "$videoId.%"),
                null
            )?.use { cursor ->
                if (cursor.moveToFirst()) ContentUris.withAppendedId(collection, cursor.getLong(0)).toString()
                else null
            }
        }.getOrNull()
    }

    /** Moves sandbox downloads (pre-1.0.11) into shared storage. Returns videoId -> new ref. */
    fun migrateLegacy(context: Context, legacyDir: File): Map<String, String> {
        val files = legacyDir.listFiles()?.filter { it.isFile && it.length() > 0L } ?: return emptyMap()
        val moved = mutableMapOf<String, String>()
        for (file in files) {
            val videoId = file.nameWithoutExtension
            val ext = file.extension.ifBlank { "m4a" }
            val mime = when (ext.lowercase()) {
                "mp3" -> "audio/mpeg"
                "webm" -> "audio/webm"
                "opus" -> "audio/opus"
                "ogg" -> "audio/ogg"
                else -> "audio/mp4"
            }
            val ref = runCatching {
                file.inputStream().use { input ->
                    save(context, videoId, ext, mime, input, file.length()) { }
                }
            }.getOrNull()
            if (ref != null) {
                moved[videoId] = ref
                file.delete()
            }
        }
        return moved
    }
}
