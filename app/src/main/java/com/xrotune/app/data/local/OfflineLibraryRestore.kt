package com.xrotune.app.data.local

import android.content.Context

/**
 * Re-indexes the download folder into the database.
 *
 * The downloads list is a Room table, and Room lives in app data, so an uninstall wipes it
 * (the Documents/XroTune mirror restores what it can). The audio files themselves are a
 * different story: files the user picked a folder for survive, MediaStore-owned files do
 * not. Whatever is actually on disk is reconciled here, so a reinstall shows the tracks
 * that are really there and stops listing ones that were deleted.
 */
object OfflineLibraryRestore {

    suspend fun run(context: Context, dao: MusicDao) {
        val local = runCatching { SharedAudioStore.listLocal(context) }.getOrDefault(emptyList())
        val byId = local.associateBy { it.videoId }

        // An empty scan cannot be told apart from "no permission to look", so only trust it
        // once something was found. Clearing on a denied permission would hide every
        // download the user still has.
        if (local.isEmpty()) return

        // Drop rows whose file is gone, or point them at the file's new URI.
        for (row in dao.getAllSongsOnce()) {
            val ref = row.localFilePath ?: continue
            if (SharedAudioStore.exists(context, ref)) continue
            val found = byId[row.videoId]?.ref ?: SharedAudioStore.findByVideoId(context, row.videoId)
            if (found != ref) dao.updateLocalFilePath(row.videoId, found)
        }

        // Add files the database does not know about yet (reinstall, or a hand-copied file).
        val known = dao.getAllSongsOnce().map { it.videoId }.toSet()
        for (track in local) {
            if (track.videoId in known) continue
            dao.insertSong(
                SongEntity(
                    videoId = track.videoId,
                    title = track.title,
                    author = track.artist ?: "Unknown Artist",
                    localFilePath = track.ref,
                    contentLength = track.size,
                    addedAt = System.currentTimeMillis(),
                    lastPlayedAt = System.currentTimeMillis()
                )
            )
        }
    }
}
