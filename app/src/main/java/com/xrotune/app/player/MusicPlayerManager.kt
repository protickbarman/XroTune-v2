package com.xrotune.app.player

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import com.xrotune.app.data.local.SharedAudioStore
import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.xrotune.app.data.local.MusicDatabase
import com.xrotune.app.data.local.SongEntity
import com.xrotune.app.data.model.MusicItem
import com.xrotune.app.data.model.SearchResultItem
import com.xrotune.app.data.preferences.UserPreferencesRepository
import com.xrotune.app.data.repository.MusicRepository
import com.xrotune.app.util.AppLogger
import com.google.common.util.concurrent.ListenableFuture
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlin.coroutines.coroutineContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import com.xrotune.app.data.repository.ResolvedAudioStream
import java.util.concurrent.ConcurrentHashMap

enum class RepeatMode {
    OFF, ALL, ONE
}

object MusicPlaybackCoordinator {

    private var appContext: Context? = null
    private var repository: MusicRepository? = null
    private var prefsRepo: UserPreferencesRepository? = null

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private const val RESOLVE_TIMEOUT_MS = 20_000L
    private const val STREAM_CACHE_TTL_MS = 10 * 60 * 1000L
    private const val PREFETCH_TIMEOUT_MS = 12_000L
    private const val MAX_AUTO_SKIPS = 2
    private var resolveJob: Job? = null
    private val playRequestSequence = AtomicLong(0L)

    private var serviceRef: PlaybackService? = null
    private var exoPlayer: ExoPlayer? = null

    private var pendingStreamStart: PendingStream? = null

    private data class CachedStream(val stream: ResolvedAudioStream, val resolvedAt: Long)
    private val streamCache = ConcurrentHashMap<String, CachedStream>()
    private var prefetchJob: Job? = null
    private var extendJob: Job? = null
    // Bounded auto-skip: a track that will not resolve must not dead-end the session,
    // but it must not turn into an infinite skip loop either.
    private var autoSkipHops = 0
    // clearMediaItems()/setMediaItem() can emit STATE_ENDED mid-surgery; the ended
    // handler must ignore those synthetic events or it re-enters playNext() forever.
    private var suppressEnded = false
    private var ioRecoveryAttempts = 0
    // Autoplay context: the queue's anchor track defines the "vibe", not whatever played
    // last, and the artist history keeps the mix from drifting or repeating.
    private val recentArtists = ArrayDeque<String>()
    private var radioSeedId: String? = null
    private var radioContinuation: String? = null
    // Stream resolution hits the same upstream endpoint; concurrent user-resolve + prefetch
    // calls race and fail, so every resolve is serialized.
    private val resolveMutex = Mutex()

    private data class PendingStream(
        val song: SearchResultItem,
        val streamUrl: String,
        val isOffline: Boolean,
        val formatLabel: String?,
        val bitrate: Long?,
        val requestId: Long
    )

    var currentSong by mutableStateOf<SearchResultItem?>(null)
        private set

    var isPlaying by mutableStateOf(false)
        private set

    var isBuffering by mutableStateOf(false)
        private set

    var isOfflinePlayback by mutableStateOf(false)
        private set

    var currentStreamBitrate by mutableStateOf<Long?>(null)
        private set

    var currentStreamFormat by mutableStateOf<String?>(null)
        private set

    var playbackError by mutableStateOf<String?>(null)
        private set

    var currentPosition by mutableLongStateOf(0L)
        private set

    var duration by mutableLongStateOf(0L)
        private set

    var queue by mutableStateOf<List<SearchResultItem>>(emptyList())
        private set

    var currentIndex by mutableIntStateOf(-1)
        private set

    var isShuffleEnabled by mutableStateOf(false)
        private set

    var repeatMode by mutableStateOf(RepeatMode.OFF)
        private set

    private val handler = Handler(Looper.getMainLooper())
    private val progressRunnable = object : Runnable {
        override fun run() {
            val player = exoPlayer
            if (player != null) {
                currentPosition = maxOf(0L, player.currentPosition)
                if (player.duration > 0L) {
                    duration = player.duration
                }
                if (player.isPlaying) {
                    handler.postDelayed(this, 400)
                }
            }
        }
    }

    private val playerListener = object : Player.Listener {
        override fun onIsPlayingChanged(playing: Boolean) {
            isPlaying = playing
            if (playing) {
                playbackError = null
                handler.removeCallbacks(progressRunnable)
                handler.post(progressRunnable)
            } else {
                handler.removeCallbacks(progressRunnable)
                appContext?.let { ctx ->
                    if (queue.isNotEmpty()) {
                        PlaybackStateStore.save(ctx, queue, currentIndex, currentPosition)
                    }
                }
            }
        }

        override fun onPlaybackStateChanged(playbackState: Int) {
            val player = exoPlayer ?: return
            isBuffering = playbackState == Player.STATE_BUFFERING
            if (playbackState == Player.STATE_READY) {
                if (player.duration > 0L) {
                    duration = player.duration
                }
                isBuffering = false
                AppLogger.playback(
                    "Player",
                    "STATE_READY: ${currentSong?.title ?: currentSong?.videoId}",
                    if (isOfflinePlayback) "Mode=OFFLINE" else "Mode=STREAM"
                )
            } else if (playbackState == Player.STATE_ENDED) {
                isBuffering = false
                if (!suppressEnded) handleTrackEnded()
            }
        }

        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            val expectedId = currentSong?.videoId?.trim()?.takeIf { it.isNotBlank() } ?: return
            val actualId = mediaItem?.mediaId?.trim()?.takeIf { it.isNotBlank() } ?: return
            if (actualId != expectedId) {
                exoPlayer?.pause()
                exoPlayer?.clearMediaItems()
                reportError("Playback halted: unexpected track ($actualId != $expectedId)")
            }
        }

        override fun onPlayerError(error: PlaybackException) {
            isPlaying = false
            isBuffering = false
            val msg = error.localizedMessage ?: "Audio stream failed (${error.errorCodeName})"
            AppLogger.error("Player", "ExoPlayer error (${error.errorCodeName})", msg)

            // Expired scrape (HTTP 403/404) is the most common mid-session failure: the
            // cached URL died after the TTL. Drop both caches and resolve once more before
            // showing an error.
            val recoverable = error.errorCode in setOf(
                PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS,
                PlaybackException.ERROR_CODE_IO_FILE_NOT_FOUND,
                PlaybackException.ERROR_CODE_IO_UNSPECIFIED
            )
            if (recoverable && ioRecoveryAttempts < 1) {
                ioRecoveryAttempts++
                AppLogger.playback("Player", "recovering stale stream", error.errorCodeName)
                currentSong?.videoId?.trim()?.let { id ->
                    streamCache.remove(id)
                    appContext?.let { StreamUrlCache.remove(it, id) }
                }
                currentSong?.let { song -> playTrack(song, queue) }
                return
            }
            ioRecoveryAttempts = 0
            playbackError = msg
        }
    }

    fun init(context: Context) {
        if (appContext == null) {
            val app = context.applicationContext
            appContext = app
            val db = MusicDatabase.getDatabase(app)
            repository = MusicRepository(app, db.musicDao())
            prefsRepo = UserPreferencesRepository.getInstance(app)
            scope.launch {
                val settings = prefsRepo?.userSettings?.first()
                if (settings != null) {
                    isShuffleEnabled = settings.shuffleEnabled
                    repeatMode = RepeatMode.entries.getOrElse(settings.repeatMode) { RepeatMode.OFF }
                }
            }
            if (currentSong == null) {
                PlaybackStateStore.load(app)?.let { snapshot ->
                    val restored = snapshot.queue.getOrNull(snapshot.index) ?: return@let
                    queue = snapshot.queue
                    currentIndex = snapshot.index
                    currentSong = restored
                    currentPosition = snapshot.positionMs
                    duration = (restored.lengthSeconds ?: 0) * 1000L
                    AppLogger.playback(
                        "Coordinator",
                        "restored last session",
                        "queue=${snapshot.queue.size} index=${snapshot.index}"
                    )
                }
            }
        }
    }

    fun attachService(service: PlaybackService, player: ExoPlayer) {
        serviceRef = service
        exoPlayer?.removeListener(playerListener)
        exoPlayer = player
        player.addListener(playerListener)

        pendingStreamStart?.let { pending ->
            pendingStreamStart = null
            if (pending.requestId == playRequestSequence.get()) {
                applyStreamToPlayer(pending)
            }
        }
    }

    fun detachService(service: PlaybackService) {
        if (serviceRef === service) {
            exoPlayer?.removeListener(playerListener)
            handler.removeCallbacks(progressRunnable)
            exoPlayer = null
            serviceRef = null
        }
    }

    fun setPlaybackModes(shuffle: Boolean, repeat: RepeatMode) {
        isShuffleEnabled = shuffle
        repeatMode = repeat
    }

    fun toggleShuffle() {
        isShuffleEnabled = !isShuffleEnabled
        val s = isShuffleEnabled
        val r = repeatMode
        scope.launch {
            prefsRepo?.setShuffleEnabled(s)
            prefsRepo?.setRepeatMode(r.ordinal)
        }
    }

    fun cycleRepeatMode() {
        repeatMode = when (repeatMode) {
            RepeatMode.OFF -> RepeatMode.ALL
            RepeatMode.ALL -> RepeatMode.ONE
            RepeatMode.ONE -> RepeatMode.OFF
        }
        val s = isShuffleEnabled
        val r = repeatMode
        scope.launch {
            prefsRepo?.setShuffleEnabled(s)
            prefsRepo?.setRepeatMode(r.ordinal)
        }
    }

    /**
     * Skip is always possible while a session exists: at the end of the queue
     * [extendQueueFromRadio] pulls more tracks. Reporting `false` here hides the
     * notification / lockscreen next button.
     */
    fun canSkipNext(): Boolean = queue.isNotEmpty()

    fun canSkipPrevious(): Boolean = queue.isNotEmpty()

    fun playTrack(
        song: SearchResultItem,
        playlist: List<SearchResultItem>? = null,
        explicitItag: Int? = null
    ) {
        val ctx = appContext ?: return
        val repo = repository ?: return
        if (prefsRepo == null) {
            AppLogger.error("Coordinator", "playTrack before init", "id=${song.videoId}")
            return
        }
        val videoId = song.videoId?.trim()?.takeIf { it.isNotBlank() } ?: return
        val targetSong = if (song.videoId == videoId) song else song.copy(videoId = videoId)

        AppLogger.playback(
            "Coordinator",
            "playTrack: ${targetSong.title ?: videoId}",
            "id=$videoId explicitItag=$explicitItag"
        )

        ensureServiceStarted(ctx)

        val requestId = playRequestSequence.incrementAndGet()
        resolveJob?.cancel()
        prefetchJob?.cancel()
        pendingStreamStart = null
        prepareLoading(targetSong, playlist)

        // A stream URL resolved recently (same session or a past session) needs no network.
        if (explicitItag == null) {
            val cached = StreamUrlCache.get(ctx, videoId)
            if (cached != null && repo.verifyStreamMatchesVideoId(videoId, cached.streamUrl)) {
                AppLogger.playback("Coordinator", "disk cache hit: $videoId")
                startStream(targetSong, cached, requestId)
                prefetchNext(repo, "any")
                return
            }
        }

        resolveJob = scope.launch {
            resolveAndStart(requestId, targetSong, videoId, explicitItag)
        }
    }

    /**
     * Resolve + start, in one place, and never throwing: this runs in a
     * SupervisorJob scope, so an escaped exception here would take the app down.
     * Failures are handled by skipping to the next track instead of dead-ending.
     */
    private suspend fun resolveAndStart(
        requestId: Long,
        song: SearchResultItem,
        videoId: String,
        explicitItag: Int?
    ) {
        val repo = repository ?: return
        val ctx = appContext ?: return
        try {
            val container = prefsRepo?.userSettings?.first()?.preferredContainer ?: "any"
            val resolved = resolveWithCache(repo, videoId, container, explicitItag)
                ?: if (container != "any") resolveWithCache(repo, videoId, "any", explicitItag) else null
            coroutineContext.ensureActive()
            if (requestId != playRequestSequence.get()) return

            if (resolved == null || !repo.verifyStreamMatchesVideoId(videoId, resolved.streamUrl)) {
                onTrackUnavailable(requestId, song, "no stream resolved")
                return
            }

            runCatching {
                repo.saveSong(
                    SongEntity(
                        videoId = videoId,
                        title = song.title ?: "Unknown Track",
                        author = song.channel ?: "Unknown Artist",
                        thumbnail = song.thumbnail,
                        durationSeconds = song.lengthSeconds ?: 0,
                        preferredItag = resolved.itag,
                        container = resolved.container,
                        codec = resolved.codec,
                        bitrate = resolved.bitrate,
                        contentLength = resolved.contentLength,
                        audioUrl = resolved.streamUrl,
                        lastPlayedAt = System.currentTimeMillis()
                    )
                )
            }
            runCatching { prefsRepo?.incrementTracksPlayed() }

            StreamUrlCache.put(ctx, videoId, resolved)
            coroutineContext.ensureActive()
            if (requestId != playRequestSequence.get()) return

            startStream(song, resolved, requestId)
            prefetchNext(repo, container)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (t: Throwable) {
            AppLogger.error("Coordinator", "resolve failed for $videoId", t.message)
            onTrackUnavailable(requestId, song, t.message ?: "resolve error")
        }
    }

    /**
     * One dead track must not stop the session: try the following tracks (bounded), and
     * only surface an error once that budget is gone.
     */
    private fun onTrackUnavailable(requestId: Long, song: SearchResultItem, reason: String) {
        if (requestId != playRequestSequence.get()) return
        if (autoSkipHops < MAX_AUTO_SKIPS && queue.size > 1) {
            autoSkipHops++
            AppLogger.warn("Coordinator", "unplayable track, skipping", "${song.videoId}: $reason")
            playNext()
            return
        }
        autoSkipHops = 0
        isBuffering = false
        reportError("Couldn't load this track ($reason). Tap retry.")
    }

    /**
     * Stream URLs are scraped live, so playback must never wait on an unbounded network
     * call. Cached URLs are reused for a short window, a stalled resolve is cancelled
     * after [RESOLVE_TIMEOUT_MS], and a second attempt is made before giving up.
     */
    private suspend fun resolveWithCache(
        repo: MusicRepository,
        videoId: String,
        preferredContainer: String,
        explicitItag: Int?
    ): ResolvedAudioStream? {
        if (explicitItag == null) {
            val cached = streamCache[videoId]
            if (cached != null && System.currentTimeMillis() - cached.resolvedAt < STREAM_CACHE_TTL_MS) {
                AppLogger.playback("Coordinator", "resolve cache hit: $videoId")
                return cached.stream
            }
        }

        return resolveMutex.withLock {
            val first = withTimeoutOrNull(RESOLVE_TIMEOUT_MS) {
                runCatching { repo.resolveAudioStream(videoId, preferredContainer, explicitItag) }.getOrNull()
            }
            val stream = first ?: withTimeoutOrNull(RESOLVE_TIMEOUT_MS) {
                AppLogger.playback("Coordinator", "resolve retry: $videoId")
                runCatching { repo.resolveAudioStream(videoId, preferredContainer, explicitItag) }.getOrNull()
            }

            if (stream == null) {
                // Network is flaky or rate limited; an older scrape may still be valid.
                val onDisk = appContext?.let { StreamUrlCache.get(it, videoId) }
                if (onDisk != null) {
                    AppLogger.warn("Coordinator", "resolve fell back to disk cache: $videoId")
                    streamCache[videoId] = CachedStream(onDisk, System.currentTimeMillis())
                }
                return@withLock onDisk
            }

            streamCache[videoId] = CachedStream(stream, System.currentTimeMillis())
            appContext?.let { StreamUrlCache.put(it, videoId, stream) }
            stream
        }
    }

    /** Resolves the upcoming track while the current one plays so skips start instantly. */
    private fun prefetchNext(repo: MusicRepository, preferredContainer: String) {
        val next = queue.getOrNull(currentIndex + 1)?.videoId?.trim().orEmpty()
        if (next.isBlank() || next == currentSong?.videoId) return
        if (streamCache.containsKey(next)) return
        prefetchJob?.cancel()
        prefetchJob = scope.launch {
            // Never queue behind or in front of a user-initiated resolve: a prefetch that
            // holds the lock is exactly what made the next button feel dead.
            if (!resolveMutex.tryLock()) return@launch
            try {
                val stream = withTimeoutOrNull(PREFETCH_TIMEOUT_MS) {
                    runCatching { repo.resolveAudioStream(next, preferredContainer, null) }.getOrNull()
                } ?: return@launch
                streamCache[next] = CachedStream(stream, System.currentTimeMillis())
                appContext?.let { StreamUrlCache.put(it, next, stream) }
            } finally {
                resolveMutex.unlock()
            }
        }
    }

    private fun ensureServiceStarted(context: Context) {
        PlaybackKeeperService.start(context)
        if (serviceRef == null) {
            val intent = Intent(context, PlaybackService::class.java)
            runCatching {
                ContextCompat.startForegroundService(context, intent)
            }.onFailure {
                runCatching { context.startService(intent) }
            }
        }
    }

    private fun prepareLoading(song: SearchResultItem, newQueue: List<SearchResultItem>?) {
        val targetId = song.videoId?.trim()
        val previousAnchor = queue.firstOrNull()?.videoId?.trim()
        val sanitizedQueue = newQueue
            ?.mapNotNull { item ->
                val id = item.videoId?.trim()?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
                if (item.videoId == id) item else item.copy(videoId = id)
            }
            ?.distinctBy { it.videoId }

        if (!sanitizedQueue.isNullOrEmpty()) {
            val foundIdx = sanitizedQueue.indexOfFirst { it.videoId == targetId }
            if (foundIdx >= 0) {
                queue = sanitizedQueue
                currentIndex = foundIdx
            } else {
                queue = listOf(song) + sanitizedQueue
                currentIndex = 0
            }
        } else {
            val existingIdx = queue.indexOfFirst { it.videoId == targetId }
            if (existingIdx >= 0) {
                currentIndex = existingIdx
            } else {
                queue = listOf(song)
                currentIndex = 0
            }
        }
        queue.firstOrNull()?.videoId?.trim()?.let { anchor ->
            if (anchor != previousAnchor) {
                radioSeedId = null
                radioContinuation = null
            }
        }

        // No clearMediaItems() here: emptying the timeline blanks the notification and
        // makes ExoPlayer emit STATE_ENDED, which used to re-enter playNext() in a loop
        // and cancel every resolve before it could start. The old item stays until the
        // new stream is ready and replaces it.
        exoPlayer?.pause()
        handler.removeCallbacks(progressRunnable)

        currentSong = song
        isOfflinePlayback = false
        isPlaying = false
        isBuffering = true
        playbackError = null
        currentPosition = 0L
        duration = (song.lengthSeconds ?: 0) * 1000L
        appContext?.let { PlaybackStateStore.save(it, queue, currentIndex, 0L) }
    }

    fun verifyPlaybackTarget(
        expectedVideoId: String,
        streamUrl: String,
        isOffline: Boolean
    ): Boolean {
        val cleanExpected = expectedVideoId.trim()
        if (cleanExpected.isBlank()) return false
        if (currentSong?.videoId?.trim() != cleanExpected) return false

        val repoMatch = repository?.verifyStreamMatchesVideoId(cleanExpected, streamUrl)
        if (repoMatch == false) return false

        val parsed = runCatching { Uri.parse(streamUrl) }.getOrNull() ?: return false
        if (isOffline) {
            // A MediaStore URI ends in a numeric row id, not the file name, so the name has
            // to come from the provider. A null result means we could not ask; the
            // repository check above already matched the track, so let it through.
            val fileName = when (parsed.scheme?.lowercase()) {
                "file" -> parsed.lastPathSegment?.substringBeforeLast('.')
                "content" -> displayNameOf(parsed)?.substringBeforeLast('.')
                else -> null
            }
            if (fileName != null && fileName != cleanExpected) return false
        } else {
            val queryId = parsed.getQueryParameter("v")?.trim()?.takeIf { it.isNotBlank() }
            if (queryId != null && queryId != cleanExpected) return false
        }
        return true
    }

    /** Reads DISPLAY_NAME from MediaStore; null when the provider cannot be queried. */
    private fun displayNameOf(uri: Uri): String? = runCatching {
        appContext?.contentResolver?.query(
            uri,
            arrayOf(android.provider.MediaStore.MediaColumns.DISPLAY_NAME),
            null,
            null,
            null
        )?.use { cursor -> if (cursor.moveToFirst()) cursor.getString(0) else null }
    }.getOrNull()

    private fun startStream(
        song: SearchResultItem,
        stream: ResolvedAudioStream,
        requestId: Long
    ) {
        val expectedId = song.videoId?.trim() ?: return
        if (requestId != playRequestSequence.get()) return
        currentSong = song
        if (!verifyPlaybackTarget(expectedId, stream.streamUrl, stream.isOffline)) {
            AppLogger.warn("Coordinator", "stream verification rejected: $expectedId")
            onTrackUnavailable(requestId, song, "stream mismatch")
            return
        }

        val formatLabel = listOfNotNull(
            stream.codec?.uppercase() ?: stream.container?.uppercase(),
            stream.itag?.let { "#$it" }
        ).joinToString(" • ").ifBlank { null }

        currentSong = song
        isOfflinePlayback
        currentStreamFormat = formatLabel
        currentStreamBitrate = stream.bitrate
        playbackError = null
        isBuffering = !stream.isOffline

        val pending = PendingStream(
            song = song,
            streamUrl = stream.streamUrl,
            isOffline = stream.isOffline,
            formatLabel = formatLabel,
            bitrate = stream.bitrate,
            requestId = requestId
        )
        if (exoPlayer != null) {
            applyStreamToPlayer(pending)
        } else {
            pendingStreamStart = pending
        }
    }

    private fun applyStreamToPlayer(stream: PendingStream) {
        val player = exoPlayer ?: return
        val song = stream.song
        val expectedId = song.videoId?.trim()
        if (stream.requestId != playRequestSequence.get() ||
            expectedId.isNullOrBlank() ||
            !verifyPlaybackTarget(expectedId, stream.streamUrl, stream.isOffline)
        ) {
            onTrackUnavailable(stream.requestId, song, "verification mismatch")
            return
        }

        AppLogger.playback(
            "Verify",
            "Verified target $expectedId (${if (stream.isOffline) "LOCAL FILE" else "REMOTE STREAM"})",
            stream.formatLabel
        )

        val metadata = MediaMetadata.Builder()
            .setTitle(song.title ?: "Unknown Track")
            .setArtist(song.channel ?: "Unknown Artist")
            .setDisplayTitle(song.title ?: "Unknown Track")
            .setSubtitle(song.channel ?: "Unknown Artist")
            .apply {
                // Downloaded tracks keep a local cover; prefer it so artwork survives offline.
                val localArt = appContext?.let { ctx ->
                    SharedAudioStore.thumbnailFile(ctx, expectedId)?.let { Uri.fromFile(it) }
                }
                val remoteArt = song.thumbnail?.takeIf { it.isNotBlank() }?.let { Uri.parse(it) }
                (localArt ?: remoteArt)?.let { setArtworkUri(it) }
            }
            .build()

        val mediaItem = MediaItem.Builder()
            .setMediaId(expectedId)
            .setUri(stream.streamUrl)
            .setMediaMetadata(metadata)
            .build()

        suppressEnded = true
        player.setMediaItem(mediaItem)
        player.prepare()
        suppressEnded = false
        player.play()
        autoSkipHops = 0
        ioRecoveryAttempts = 0
        handler.post(progressRunnable)
        trackRecentArtist(song.channel)
        maybeTopUpQueue()
    }

    fun reportError(message: String) {
        isBuffering = false
        isPlaying = false
        playbackError = message
        AppLogger.error("Coordinator", message)
    }

    fun clearError() {
        playbackError = null
    }

    fun togglePlayPause() {
        val player = exoPlayer
        if (player == null) {
            currentSong?.let { playTrack(it, queue) }
            return
        }
        if (player.isPlaying) {
            player.pause()
        } else {
            if (playbackError != null) {
                retryCurrent()
                return
            }
            if (player.playbackState == Player.STATE_ENDED) {
                player.seekTo(0)
            }
            if (player.mediaItemCount == 0 && currentSong != null) {
                retryCurrent()
            } else {
                player.play()
            }
        }
    }

    /** Re-resolves and restarts the current track, bypassing the cached stream URL. */
    fun retryCurrent() {
        val song = currentSong ?: return
        song.videoId?.trim()?.let { id ->
            streamCache.remove(id)
            appContext?.let { StreamUrlCache.remove(it, id) }
        }
        autoSkipHops = 0
        clearError()
        playTrack(song, queue)
    }

    fun seekTo(positionMs: Long) {
        exoPlayer?.seekTo(positionMs)
        currentPosition = positionMs
    }

    fun jumpToQueueIndex(index: Int) {
        if (index in queue.indices) {
            currentIndex = index
            playTrack(queue[index], queue)
        }
    }

    fun playQueueItem(index: Int, expectedSong: SearchResultItem) {
        val expectedId = expectedSong.videoId?.trim()?.takeIf { it.isNotBlank() }
        if (expectedId == null) {
            jumpToQueueIndex(index)
            return
        }
        val atIndex = queue.getOrNull(index)
        if (atIndex?.videoId?.trim() == expectedId) {
            currentIndex = index
            playTrack(atIndex, queue)
        } else {
            val matchedIndex = queue.indexOfFirst { it.videoId?.trim() == expectedId }
            if (matchedIndex >= 0) {
                currentIndex = matchedIndex
                playTrack(queue[matchedIndex], queue)
            } else {
                playTrack(expectedSong, queue)
            }
        }
    }

    fun playNext() {
        if (queue.isEmpty()) return
        val nextIndex = if (isShuffleEnabled && queue.size > 1) {
            val candidates = queue.indices.filter { it != currentIndex }
            candidates.random()
        } else if (currentIndex < queue.size - 1) {
            currentIndex + 1
        } else if (repeatMode == RepeatMode.ALL) {
            0
        } else {
            extendQueueFromRadio()
            return
        }
        currentIndex = nextIndex
        playTrack(queue[nextIndex], queue)
    }

    /**
     * Keep the mix on the user's current context instead of dead-ending at the queue end:
     * the anchor is the queue's first track (album / playlist / artist / radio seed), the
     * radio pages via continuation, and the result is re-ranked by session affinity.
     */
    private fun extendQueueFromRadio(playAfter: Boolean = true) {
        val repo = repository ?: return
        val seed = radioSeedId?.takeIf { it.isNotBlank() }
            ?: queue.firstOrNull()?.videoId?.trim()?.takeIf { it.isNotBlank() }
            ?: currentSong?.videoId?.trim()?.takeIf { it.isNotBlank() }
            ?: return
        if (extendJob?.isActive == true) return
        if (playAfter) isBuffering = true

        extendJob = scope.launch {
            val known = queue.mapNotNull { it.videoId?.trim() }.toHashSet()
            val seedArtist = queue.firstOrNull()?.channel ?: currentSong?.channel
            val collected = mutableListOf<SearchResultItem>()
            var continuation = if (seed == radioSeedId) radioContinuation else null
            var guard = 0

            while (collected.size < 6 && guard < 3) {
                guard++
                val resp = runCatching { repo.getMusicRadio(seed, continuation).getOrNull() }
                    .getOrNull() ?: break
                continuation = resp.continuation
                collected += resp.items.orEmpty()
                    .filter { !it.videoId.isNullOrBlank() }
                    .map { it.toQueueItem() }
                    .filter { item ->
                        val id = item.videoId?.trim().orEmpty()
                        id.isNotEmpty() && known.add(id)
                    }
                if (continuation == null && resp.items.isNullOrEmpty()) break
            }

            radioSeedId = seed
            radioContinuation = continuation

            val extra = rankCandidates(collected, seedArtist).take(12)
            if (extra.isEmpty()) {
                if (playAfter) {
                    isBuffering = false
                    isPlaying = false
                    reportError("End of queue — no more tracks to auto-play.")
                }
                return@launch
            }

            AppLogger.playback("Coordinator", "queue extended", "+${extra.size} from seed $seed")
            queue = queue + extra
            if (playAfter) playNext()
        }
    }

    /** Same-artist / same-vibe first, already-exhausted artists and repeats last. */
    private fun rankCandidates(
        items: List<SearchResultItem>,
        seedArtist: String?
    ): List<SearchResultItem> {
        val seed = seedArtist?.trim()?.lowercase().orEmpty()
        val recent = recentArtists.map { it.lowercase() }
        return items.sortedByDescending { item ->
            val artist = item.channel?.trim()?.lowercase().orEmpty()
            var score = 0
            if (seed.isNotEmpty() && artist == seed) score += 3
            if (artist.isNotEmpty() && recent.contains(artist)) score += 1
            if (artist.isNotEmpty() && recent.count { it == artist } >= 2) score -= 4
            score
        }
    }

    /** Keeps 3 tracks ahead so a skip starts instantly instead of waiting on the network. */
    private fun maybeTopUpQueue() {
        if (extendJob?.isActive == true) return
        if (queue.size - (currentIndex + 1) >= 3) return
        AppLogger.playback("Coordinator", "topping up queue", "remaining=${queue.size - (currentIndex + 1)}")
        extendQueueFromRadio(playAfter = false)
    }

    private fun trackRecentArtist(artist: String?) {
        val clean = artist?.trim()?.takeIf { it.isNotBlank() } ?: return
        recentArtists.removeAll { it.equals(clean, ignoreCase = true) }
        recentArtists.addLast(clean)
        while (recentArtists.size > 12) recentArtists.removeFirst()
    }

    private fun MusicItem.toQueueItem() = SearchResultItem(
        kind = "video",
        videoId = videoId?.trim(),
        title = title,
        channel = subtitle,
        lengthSeconds = durationSeconds,
        lengthText = duration,
        thumbnail = thumbnail ?: videoId?.let { "https://i.ytimg.com/vi/$it/hqdefault.jpg" }
    )

    fun playPrevious() {
        if (queue.isEmpty()) return
        val currentPos = exoPlayer?.currentPosition ?: currentPosition
        if (currentPos > 4000L) {
            seekTo(0L)
            return
        }
        val prevIndex = if (currentIndex > 0) {
            currentIndex - 1
        } else if (repeatMode == RepeatMode.ALL) {
            queue.lastIndex
        } else {
            0
        }
        currentIndex = prevIndex
        playTrack(queue[prevIndex], queue)
    }

    /**
     * The session player can be empty after a process restart (queue restored from disk but
     * no stream resolved yet). Media buttons and the notification then call play() on an
     * empty player, which is a silent no-op, so re-resolve the restored track instead.
     */
    fun resumeQueue() {
        if (queue.isEmpty()) return
        val index = if (currentIndex in queue.indices) currentIndex else 0
        currentIndex = index
        playTrack(queue[index], queue)
    }

    fun stopAndClear() {
        resolveJob?.cancel()
        pendingStreamStart = null
        handler.removeCallbacks(progressRunnable)
        appContext?.let { PlaybackKeeperService.stop(it) }
        serviceRef?.dismissAndStop()
        currentSong = null
        isPlaying = false
        isBuffering = false
        playbackError = null
        currentPosition = 0L
        duration = 0L
        currentStreamFormat = null
        currentStreamBitrate = null
        isOfflinePlayback = false
        queue = emptyList()
        currentIndex = -1
        recentArtists.clear()
        radioSeedId = null
        radioContinuation = null
        appContext?.let { PlaybackStateStore.clear(it) }
        AppLogger.playback("Coordinator", "Playback stopped & cleared")
    }

    private fun handleTrackEnded() {
        when (repeatMode) {
            RepeatMode.ONE -> {
                exoPlayer?.seekTo(0)
                exoPlayer?.play()
            }
            RepeatMode.ALL -> {
                playNext()
            }
            RepeatMode.OFF -> playNext()
        }
    }
}

class MusicPlayerManager(context: Context) {

    private val appContext = context.applicationContext
    private var controllerFuture: ListenableFuture<MediaController>? = null

    init {
        MusicPlaybackCoordinator.init(appContext)
        connectController()
    }

    private fun connectController() {
        runCatching {
            val sessionToken = SessionToken(appContext, ComponentName(appContext, PlaybackService::class.java))
            controllerFuture = MediaController.Builder(appContext, sessionToken).buildAsync()
        }
    }

    val currentSong: SearchResultItem?
        get() = MusicPlaybackCoordinator.currentSong

    val isPlaying: Boolean
        get() = MusicPlaybackCoordinator.isPlaying

    val isBuffering: Boolean
        get() = MusicPlaybackCoordinator.isBuffering

    val isOfflinePlayback: Boolean
        get() = MusicPlaybackCoordinator.isOfflinePlayback

    val currentStreamBitrate: Long?
        get() = MusicPlaybackCoordinator.currentStreamBitrate

    val currentStreamFormat: String?
        get() = MusicPlaybackCoordinator.currentStreamFormat

    val playbackError: String?
        get() = MusicPlaybackCoordinator.playbackError

    val currentPosition: Long
        get() = MusicPlaybackCoordinator.currentPosition

    val duration: Long
        get() = MusicPlaybackCoordinator.duration

    val queue: List<SearchResultItem>
        get() = MusicPlaybackCoordinator.queue

    val currentIndex: Int
        get() = MusicPlaybackCoordinator.currentIndex

    val isShuffleEnabled: Boolean
        get() = MusicPlaybackCoordinator.isShuffleEnabled

    val repeatMode: RepeatMode
        get() = MusicPlaybackCoordinator.repeatMode

    fun setPlaybackModes(shuffle: Boolean, repeat: RepeatMode) {
        MusicPlaybackCoordinator.setPlaybackModes(shuffle, repeat)
    }

    fun toggleShuffle() = MusicPlaybackCoordinator.toggleShuffle()

    fun cycleRepeatMode() = MusicPlaybackCoordinator.cycleRepeatMode()

    fun playTrack(
        song: SearchResultItem,
        playlist: List<SearchResultItem>? = null,
        explicitItag: Int? = null
    ) = MusicPlaybackCoordinator.playTrack(song, playlist, explicitItag)

    fun togglePlayPause() = MusicPlaybackCoordinator.togglePlayPause()

    fun seekTo(positionMs: Long) = MusicPlaybackCoordinator.seekTo(positionMs)

    fun jumpToQueueIndex(index: Int) = MusicPlaybackCoordinator.jumpToQueueIndex(index)

    fun playQueueItem(index: Int, song: SearchResultItem) =
        MusicPlaybackCoordinator.playQueueItem(index, song)

    fun playNext() = MusicPlaybackCoordinator.playNext()

    fun playPrevious() = MusicPlaybackCoordinator.playPrevious()

    fun stopAndClear() = MusicPlaybackCoordinator.stopAndClear()

    fun retryCurrent() = MusicPlaybackCoordinator.retryCurrent()

    fun clearError() = MusicPlaybackCoordinator.clearError()

    fun release() {
        controllerFuture?.let { MediaController.releaseFuture(it) }
        controllerFuture = null
    }
}
