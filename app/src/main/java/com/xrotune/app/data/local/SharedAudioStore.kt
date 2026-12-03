package com.xrotune.app.data.local

import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.documentfile.provider.DocumentFile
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
    private const val THUMBS = "thumbnails"
    private const val PREFS = "xrotune_storage"
    private const val KEY_TREE = "download_tree_uri"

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
        onProgress: (Float) -> Unit,
        title: String? = null,
        artist: String? = null
    ): String {
        val name = displayNameFor(title, artist, videoId, ext)
        val tree = downloadTree(context)
        return when {
            tree != null -> saveToTree(context, tree, name, mime, input, total, onProgress)
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q ->
                saveToMediaStore(context, name, mime, input, total, onProgress)
            else -> saveToFolder(name, input, total, onProgress)
        }
    }

    /**
     * "Artist - Title [videoId].m4a": readable in a file manager, while the bracketed id
     * keeps the file findable after a reinstall, when the stored MediaStore URI is stale.
     */
    fun displayNameFor(title: String?, artist: String?, videoId: String, ext: String): String {
        val cleanTitle = title?.let(::sanitize)?.take(70)?.trim().orEmpty()
        if (cleanTitle.isEmpty()) return "$videoId.$ext"
        val cleanArtist = artist?.let(::sanitize)?.take(40)?.trim().orEmpty()
        val base = if (cleanArtist.isEmpty() || cleanArtist.equals("unknown artist", true)) {
            cleanTitle
        } else {
            "$cleanArtist - $cleanTitle"
        }
        return "$base [$videoId].$ext"
    }

    private fun sanitize(value: String): String =
        value.replace(Regex("[\\\\/:*?\"<>|\\p{Cntrl}]"), "_")
            .replace(Regex("\\s+"), " ")
            .trim()

    /**
     * A folder the user picked with the system picker. Files written there belong to the
     * user rather than to the app, which is the only way downloads survive an uninstall:
     * the system deletes media this app contributed to MediaStore when it is removed.
     */
    fun downloadTree(context: Context): Uri? = runCatching {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY_TREE, null)
            ?.takeIf { it.isNotBlank() }
            ?.let(Uri::parse)
    }.getOrNull()

    fun setDownloadTree(context: Context, uri: Uri?) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .apply { if (uri == null) remove(KEY_TREE) else putString(KEY_TREE, uri.toString()) }
            .apply()
        // Mirrored outside app data so a reinstall knows where the files are.
        AppDataBackup.writeStorageTree(context, uri?.toString())
    }

    /** The folder from a previous install, when the current one has no grant yet. */
    fun lastKnownTree(context: Context): Uri? =
        downloadTree(context) ?: runCatching {
            AppDataBackup.readStorageTree(context)?.let(Uri::parse)
        }.getOrNull()

    private fun saveToTree(
        context: Context,
        tree: Uri,
        displayName: String,
        mime: String,
        input: InputStream,
        total: Long,
        onProgress: (Float) -> Unit
    ): String {
        val dir = DocumentFile.fromTreeUri(context, tree) ?: error("Download folder is unavailable")
        dir.findFile(displayName)?.delete()
        val doc = dir.createFile(mime, displayName) ?: error("Cannot create $displayName")
        context.contentResolver.openOutputStream(doc.uri)?.use { copy(input, it, total, onProgress) }
            ?: error("Cannot open ${doc.uri}")
        return doc.uri.toString()
    }

    @RequiresApi(Build.VERSION_CODES.Q)
    private fun saveToMediaStore(
        context: Context,
        displayName: String,
        mime: String,
        input: InputStream,
        total: Long,
        onProgress: (Float) -> Unit
    ): String {
        val resolver = context.contentResolver
        val collection = MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        val values = ContentValues().apply {
            put(MediaStore.Audio.Media.DISPLAY_NAME, displayName)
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
        displayName: String,
        input: InputStream,
        total: Long,
        onProgress: (Float) -> Unit
    ): String {
        val dir = File(
            Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MUSIC),
            FOLDER
        )
        if (!dir.exists()) dir.mkdirs()
        val temp = File(dir, "$displayName.tmp")
        FileOutputStream(temp).use { copy(input, it, total, onProgress) }
        val target = File(dir, displayName)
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
        downloadTree(context)?.let { tree ->
            val dir = DocumentFile.fromTreeUri(context, tree) ?: return null
            return dir.listFiles().firstOrNull { doc ->
                val name = doc.name ?: return@firstOrNull false
                name.contains("[$videoId]") || name.substringBeforeLast('.') == videoId
            }?.uri?.toString()
        }
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            val dir = File(
                Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MUSIC),
                FOLDER
            )
            return dir.listFiles()
                ?.firstOrNull {
                    it.isFile && it.length() > 0L && (
                        it.nameWithoutExtension == videoId ||
                            it.nameWithoutExtension.endsWith("[$videoId]")
                        )
                }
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
                "${MediaStore.Audio.Media.RELATIVE_PATH} LIKE ? AND " +
                    "(${MediaStore.Audio.Media.DISPLAY_NAME} LIKE ? OR ${MediaStore.Audio.Media.DISPLAY_NAME} LIKE ?)",
                // New shape "Artist - Title [id].m4a" plus the pre-1.0.16 "<id>.m4a".
                arrayOf("${Environment.DIRECTORY_MUSIC}/$FOLDER%", "%[$videoId].%", "$videoId.%"),
                null
            )?.use { cursor ->
                if (cursor.moveToFirst()) ContentUris.withAppendedId(collection, cursor.getLong(0)).toString()
                else null
            }
        }.getOrNull()
    }

    data class LocalTrack(
        val videoId: String,
        val ref: String,
        val title: String,
        val artist: String?,
        val size: Long
    )

    /** Everything currently in the download folder, wherever this install writes. */
    fun listLocal(context: Context): List<LocalTrack> {
        downloadTree(context)?.let { tree ->
            val dir = DocumentFile.fromTreeUri(context, tree) ?: return emptyList()
            return dir.listFiles().mapNotNull { doc ->
                val parsed = parseName(doc.name ?: return@mapNotNull null) ?: return@mapNotNull null
                LocalTrack(parsed.videoId, doc.uri.toString(), parsed.title, parsed.artist, doc.length())
            }
        }
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            listLocalQ(context)
        } else {
            listLocalFolder()
        }
    }

    private fun listLocalFolder(): List<LocalTrack> {
        val dir = File(
            Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MUSIC),
            FOLDER
        )
        return dir.listFiles()?.mapNotNull { file ->
            val parsed = parseName(file.name) ?: return@mapNotNull null
            LocalTrack(parsed.videoId, file.absolutePath, parsed.title, parsed.artist, file.length())
        }.orEmpty()
    }

    @RequiresApi(Build.VERSION_CODES.Q)
    private fun listLocalQ(context: Context): List<LocalTrack> {
        val collection = MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        val projection = arrayOf(
            MediaStore.Audio.Media._ID,
            MediaStore.Audio.Media.DISPLAY_NAME,
            MediaStore.Audio.Media.SIZE
        )
        return runCatching {
            context.contentResolver.query(
                collection,
                projection,
                "${MediaStore.Audio.Media.RELATIVE_PATH} LIKE ?",
                arrayOf("${Environment.DIRECTORY_MUSIC}/$FOLDER%"),
                null
            )?.use { cursor ->
                buildList {
                    while (cursor.moveToNext()) {
                        val parsed = parseName(cursor.getString(1) ?: continue) ?: continue
                        add(
                            LocalTrack(
                                videoId = parsed.videoId,
                                ref = ContentUris.withAppendedId(collection, cursor.getLong(0)).toString(),
                                title = parsed.title,
                                artist = parsed.artist,
                                size = cursor.getLong(2)
                            )
                        )
                    }
                }
            }.orEmpty()
        }.getOrDefault(emptyList())
    }

    private data class ParsedName(val videoId: String, val title: String, val artist: String?)

    private val idSuffix = Regex("""\[([A-Za-z0-9_-]{5,20})]\s*$""")
    private val bareId = Regex("""[A-Za-z0-9_-]{6,20}""")
    private val audioExt = setOf("m4a", "mp3", "webm", "opus", "ogg", "aac")

    /** Reads "Artist - Title [videoId].m4a" and the pre-1.0.16 "<videoId>.m4a". */
    private fun parseName(fileName: String): ParsedName? {
        val ext = fileName.substringAfterLast('.', "").lowercase()
        if (ext !in audioExt) return null
        val base = fileName.removeSuffix("." + fileName.substringAfterLast('.'))
        val match = idSuffix.find(base)
        val videoId = when {
            match != null -> match.groupValues[1]
            bareId.matches(base) -> base
            else -> return null
        }
        val text = if (match != null) base.substring(0, match.range.first).trim() else ""
        val artist = text.substringBefore(" - ", "").trim().takeIf { it.isNotEmpty() }
        val title = text.substringAfter(" - ", text).trim().ifEmpty { videoId }
        return ParsedName(videoId, title, artist)
    }

    /**
     * Cached cover art for a downloaded track. Kept in the app directory because it is
     * only decoration: if it disappears the player simply falls back to the remote URL.
     */
    fun thumbnailFile(context: Context, videoId: String): File? {
        val file = File(File(context.filesDir, THUMBS), "$videoId.jpg")
        return file.takeIf { it.isFile && it.length() > 0L }
    }

    fun saveThumbnail(context: Context, videoId: String, bytes: ByteArray): File? = runCatching {
        val dir = File(context.filesDir, THUMBS).apply { mkdirs() }
        File(dir, "$videoId.jpg").apply { writeBytes(bytes) }
    }.getOrNull()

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
                    save(context, videoId, ext, mime, input, file.length(), onProgress = { })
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
