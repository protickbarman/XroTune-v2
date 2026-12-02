package com.xrotune.app.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.animation.animateColorAsState
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.xrotune.app.R
import com.xrotune.app.data.model.SearchResultItem
import com.xrotune.app.player.RepeatMode
import com.xrotune.app.ui.components.AdaptiveFullArtworkFrame
import com.xrotune.app.ui.components.AddToPlaylistDialog
import com.xrotune.app.ui.components.IosIconButton
import com.xrotune.app.ui.components.IosPillButton
import com.xrotune.app.ui.components.IosSurfaceChip
import com.xrotune.app.ui.components.MiniEqualizerBars
import com.xrotune.app.ui.components.horizontalSwipeToSkip
import com.xrotune.app.ui.components.EncoreCard
import com.xrotune.app.ui.components.ProgressiveArtworkImage
import com.xrotune.app.ui.components.SoftPulseLoadingIndicator
import com.xrotune.app.ui.components.PlayerSheetState
import com.xrotune.app.ui.components.SwipeToMinimizeContainer
import com.xrotune.app.ui.components.iosClickable
import com.xrotune.app.ui.util.formatBitrate
import com.xrotune.app.ui.util.formatCompactCount
import com.xrotune.app.ui.util.formatDurationMs
import com.xrotune.app.ui.util.toSearchResultItem
import com.xrotune.app.ui.viewmodel.MusicViewModel
import com.xrotune.app.ui.theme.Encore
import com.xrotune.app.ui.components.ArtworkPalette
import com.xrotune.app.ui.components.XroIcons

@Composable
fun NowPlayingScreen(
    viewModel: MusicViewModel,
    sheetState: PlayerSheetState,
    modifier: Modifier = Modifier,
    heroProgress: Float = 1f
) {
    BackHandler { viewModel.showNowPlayingSheet = false }
    val heroLayer = Modifier.graphicsLayer {
        val p = heroProgress.coerceIn(0f, 1f)
        if (p < 0.999f) {
            val s = 0.55f + 0.45f * p
            scaleX = s
            scaleY = s
            translationY = (1f - p) * 110.dp.toPx()
            alpha = 0.15f + 0.85f * p
            transformOrigin = TransformOrigin(0.5f, 1f)
        }
    }

    val currentSong = viewModel.playerManager.currentSong ?: return
    val isPlaying = viewModel.playerManager.isPlaying
    val isBuffering = viewModel.playerManager.isBuffering
    val currentPosition = viewModel.playerManager.currentPosition
    val duration = viewModel.playerManager.duration
    val queue = viewModel.playerManager.queue
    val currentIndex = viewModel.playerManager.currentIndex
    val isShuffle = viewModel.playerManager.isShuffleEnabled
    val repeatMode = viewModel.playerManager.repeatMode
    val playbackError = viewModel.playerManager.playbackError

    val favoriteSongs by viewModel.favoriteSongs.collectAsStateWithLifecycle()
    val downloadedSongs by viewModel.downloadedSongs.collectAsStateWithLifecycle()
    val playlists by viewModel.playlistSummaries.collectAsStateWithLifecycle()

    val videoId = currentSong.videoId ?: ""
    val isFavorite = remember(favoriteSongs, videoId) { favoriteSongs.any { it.videoId == videoId } }
    val isDownloaded = remember(downloadedSongs, videoId) { downloadedSongs.any { it.videoId == videoId } }
    val downloadProgress = viewModel.downloadProgress[videoId]

    var sliderPosition by remember { mutableStateOf<Float?>(null) }
    var activeTab by remember { mutableStateOf("player") } // player, lyrics, queue
    val tabOrder = remember { listOf("player", "lyrics", "queue") }
    var showAddToPlaylist by remember { mutableStateOf(false) }

    val context = LocalContext.current
    val baseColor = Encore.colors.base
    var ambientTint by remember(baseColor) { mutableStateOf(baseColor) }
    LaunchedEffect(currentSong.thumbnail, baseColor) {
        ambientTint = ArtworkPalette.dominant(context, currentSong.thumbnail, baseColor)
    }
    val tint by animateColorAsState(ambientTint, label = "playerAmbientTint")

    LaunchedEffect(videoId) {
        sliderPosition = null
        if (videoId.isNotBlank()) {
            viewModel.loadLyricsAndDetailsForCurrentSong(videoId)
        }
    }

    SwipeToMinimizeContainer(
        state = sheetState,
        onMinimize = { viewModel.showNowPlayingSheet = false },
        modifier = modifier
    ) { handleDragModifier ->
        Surface(
            modifier = Modifier
                .fillMaxSize()
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = {}
                ),
            shape = RectangleShape,
            color = Encore.colors.base,
            tonalElevation = 0.dp
        ) {
            Box(modifier = Modifier.fillMaxSize()) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            Brush.verticalGradient(
                                colors = listOf(
                                    tint.copy(alpha = 0.55f),
                                    tint.copy(alpha = 0.20f),
                                    Encore.colors.base
                                )
                            )
                        )
                )

                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .windowInsetsPadding(WindowInsets.navigationBars)
                        .padding(horizontal = 20.dp, vertical = 10.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    NowPlayingPopupTopBar(
                        isPlaying = isPlaying,
                        isOffline = viewModel.playerManager.isOfflinePlayback,
                        streamFormat = viewModel.playerManager.currentStreamFormat,
                        streamBitrate = viewModel.playerManager.currentStreamBitrate,
                        onMinimize = { viewModel.showNowPlayingSheet = false },
                        onInspectFormats = {
                            if (videoId.isNotBlank()) viewModel.openFormatInspector(videoId)
                        },
                        modifier = handleDragModifier
                    )

                    Spacer(modifier = Modifier.height(10.dp))

                    // Segmented Popup Mode Bar (Player / Lyrics / Queue & Radio)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally)
                    ) {
                        IosSurfaceChip(
                            selected = activeTab == "player",
                            onClick = { activeTab = "player" },
                            label = "Player"
                        )
                        IosSurfaceChip(
                            selected = activeTab == "lyrics",
                            onClick = {
                                activeTab = "lyrics"
                                if (videoId.isNotBlank()) {
                                    viewModel.loadLyricsAndDetailsForCurrentSong(videoId)
                                }
                            },
                            label = "Lyrics"
                        )
                        IosSurfaceChip(
                            selected = activeTab == "queue",
                            onClick = { activeTab = "queue" },
                            label = "Queue (${queue.size})"
                        )
                    }

                    Spacer(modifier = Modifier.height(12.dp))

                    BoxWithConstraints(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f)
                    ) {
                        AnimatedContent(
                            targetState = activeTab,
                            transitionSpec = {
                                val forward = tabOrder.indexOf(targetState) >= tabOrder.indexOf(initialState)
                                val dir = if (forward) 1 else -1
                                (fadeIn(tween(200)) + slideInHorizontally(tween(260)) { w -> dir * (w / 6) })
                                    .togetherWith(
                                        fadeOut(tween(140)) + slideOutHorizontally(tween(200)) { w -> -dir * (w / 6) }
                                    )
                            },
                            label = "nowPlayingTab"
                        ) { tab ->
                        when (tab) {
                            "lyrics" -> {
                                LyricsPopupTab(
                                    viewModel = viewModel,
                                    videoId = videoId,
                                    currentSong = currentSong
                                )
                            }
                            "queue" -> {
                                QueueAndRadioPopupTab(
                                    viewModel = viewModel,
                                    videoId = videoId,
                                    queue = queue,
                                    currentIndex = currentIndex,
                                    isPlaying = isPlaying
                                )
                            }
                            else -> {
                                val isWideLandscape = maxWidth >= 560.dp && maxWidth > maxHeight
                                val landscapeArtMaxHeight = (maxHeight * 0.85f).coerceAtLeast(180.dp)

                                if (isWideLandscape) {
                                    Row(
                                        modifier = Modifier.fillMaxSize(),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(22.dp)
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .weight(0.46f)
                                                .fillMaxHeight(),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            AdaptiveFullArtworkFrame(
                                                videoId = videoId,
                                                rawThumbnail = currentSong.thumbnail,
                                                isPlaying = isPlaying,
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .heightIn(min = 160.dp, max = landscapeArtMaxHeight)
                                                    .then(heroLayer)
                                            )
                                        }

                                        Column(
                                            modifier = Modifier
                                                .weight(0.54f)
                                                .fillMaxHeight()
                                                .verticalScroll(rememberScrollState()),
                                            verticalArrangement = Arrangement.Center,
                                            horizontalAlignment = Alignment.CenterHorizontally
                                        ) {
                                            NowPlayingControlsPanel(
                                                currentSong = currentSong,
                                                queue = queue,
                                                playbackError = playbackError,
                                                isFavorite = isFavorite,
                                                isDownloaded = isDownloaded,
                                                downloadProgress = downloadProgress,
                                                currentPosition = currentPosition,
                                                duration = duration,
                                                sliderPosition = sliderPosition,
                                                onSliderChange = { sliderPosition = it },
                                                onSliderFinish = {
                                                    sliderPosition?.let {
                                                        viewModel.playerManager.seekTo(it.toLong())
                                                        sliderPosition = null
                                                    }
                                                },
                                                isPlaying = isPlaying,
                                                isBuffering = isBuffering,
                                                isShuffle = isShuffle,
                                                repeatMode = repeatMode,
                                                onRetry = { viewModel.playerManager.retryCurrent() },
                                                onToggleFavorite = { viewModel.toggleFavorite(currentSong) },
                                                onToggleShuffle = { viewModel.playerManager.toggleShuffle() },
                                                onPrevious = { viewModel.playerManager.playPrevious() },
                                                onPlayPause = { viewModel.playerManager.togglePlayPause() },
                                                onNext = { viewModel.playerManager.playNext() },
                                                onCycleRepeat = { viewModel.playerManager.cycleRepeatMode() },
                                                onAddToPlaylist = { showAddToPlaylist = true },
                                                onDownloadToggle = {
                                                    if (isDownloaded) viewModel.removeOfflineDownload(videoId)
                                                    else viewModel.requestDownloadTrack(currentSong)
                                                },
                                                onOpenLyrics = { activeTab = "lyrics" },
                                                onOpenQueue = { activeTab = "queue" }
                                            )
                                        }
                                    }
                                } else {
                                    val maxArtHeight = (maxHeight * 0.38f).coerceIn(155.dp, 280.dp)
                                    Column(
                                        modifier = Modifier
                                            .fillMaxSize()
                                            .verticalScroll(rememberScrollState()),
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                        verticalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(top = 2.dp)
                                                .horizontalSwipeToSkip(
                                                    onPrevious = { viewModel.playerManager.playPrevious() },
                                                    onNext = { viewModel.playerManager.playNext() }
                                                ),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            AdaptiveFullArtworkFrame(
                                                videoId = videoId,
                                                rawThumbnail = currentSong.thumbnail,
                                                isPlaying = isPlaying,
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .heightIn(min = 150.dp, max = maxArtHeight)
                                                    .then(heroLayer)
                                            )
                                        }

                                        Spacer(modifier = Modifier.height(14.dp))

                                        NowPlayingControlsPanel(
                                            currentSong = currentSong,
                                            queue = queue,
                                            playbackError = playbackError,
                                            isFavorite = isFavorite,
                                            isDownloaded = isDownloaded,
                                            downloadProgress = downloadProgress,
                                            currentPosition = currentPosition,
                                            duration = duration,
                                            sliderPosition = sliderPosition,
                                            onSliderChange = { sliderPosition = it },
                                            onSliderFinish = {
                                                sliderPosition?.let {
                                                    viewModel.playerManager.seekTo(it.toLong())
                                                    sliderPosition = null
                                                }
                                            },
                                            isPlaying = isPlaying,
                                            isBuffering = isBuffering,
                                            isShuffle = isShuffle,
                                            repeatMode = repeatMode,
                                            onRetry = { viewModel.playerManager.retryCurrent() },
                                            onToggleFavorite = { viewModel.toggleFavorite(currentSong) },
                                            onToggleShuffle = { viewModel.playerManager.toggleShuffle() },
                                            onPrevious = { viewModel.playerManager.playPrevious() },
                                            onPlayPause = { viewModel.playerManager.togglePlayPause() },
                                            onNext = { viewModel.playerManager.playNext() },
                                            onCycleRepeat = { viewModel.playerManager.cycleRepeatMode() },
                                            onAddToPlaylist = { showAddToPlaylist = true },
                                            onDownloadToggle = {
                                                if (isDownloaded) viewModel.removeOfflineDownload(videoId)
                                                else viewModel.requestDownloadTrack(currentSong)
                                            },
                                            onOpenLyrics = { activeTab = "lyrics" },
                                            onOpenQueue = { activeTab = "queue" }
                                        )
                                        Spacer(modifier = Modifier.height(6.dp))
                                    }
                                }
                            }
                        }
                        }
                    }
                }
            }
        }
    }

    if (showAddToPlaylist) {
        AddToPlaylistDialog(
            playlists = playlists,
            onDismiss = { showAddToPlaylist = false },
            onSelectPlaylist = { plId ->
                viewModel.addSongToPlaylist(plId, currentSong)
                showAddToPlaylist = false
            },
            onCreateAndAdd = { newName ->
                viewModel.createPlaylistAndAddSong(newName, currentSong)
                showAddToPlaylist = false
            }
        )
    }
}

@Composable
private fun NowPlayingPopupTopBar(
    isPlaying: Boolean,
    isOffline: Boolean,
    streamFormat: String?,
    streamBitrate: Long?,
    onMinimize: () -> Unit,
    onInspectFormats: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Box(
            modifier = Modifier
                .width(72.dp)
                .height(18.dp)
                .iosClickable(scaleDown = 0.92f, role = Role.Button, onClick = onMinimize)
                .semantics { contentDescription = "Swipe or tap to minimize player" }
                .testTag("now_playing_drag_handle"),
            contentAlignment = Alignment.Center
        ) {
            Box(
                modifier = Modifier
                    .width(42.dp)
                    .height(4.5.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.55f))
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            IosIconButton(
                onClick = onInspectFormats,
                containerColor = Encore.colors.tinted,
                size = 42.dp,
                modifier = Modifier.testTag("now_playing_inspect_formats")
            ) {
                Icon(
                    imageVector = XroIcons.Tune,
                    contentDescription = "Audio Formats",
                    tint = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.size(20.dp)
                )
            }

            Surface(
                shape = CircleShape,
                color = Encore.colors.tinted,
                tonalElevation = 0.dp,
                modifier = Modifier
                    .weight(1f, fill = false)
                    .padding(horizontal = 8.dp)
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    MiniEqualizerBars(
                        isPlaying = isPlaying,
                        color = if (isOffline) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.primary
                    )
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(
                            text = stringResource(R.string.now_playing).uppercase(),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1
                        )
                        val streamModeLabel = buildString {
                            append(if (isOffline) "OFFLINE" else "STREAM")
                            streamFormat?.let { append(" • $it") }
                            val br = formatBitrate(streamBitrate)
                            if (br.isNotBlank()) append(" • $br")
                        }
                        Text(
                            text = streamModeLabel,
                            style = MaterialTheme.typography.labelSmall,
                            color = if (isOffline) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.primary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }

            // Visible Cross ('X') button to minimize popup back to Mini Player
            IosIconButton(
                onClick = onMinimize,
                containerColor = Encore.colors.contrasting,
                size = 42.dp,
                modifier = Modifier.testTag("now_playing_close")
            ) {
                Icon(
                    imageVector = XroIcons.Close,
                    contentDescription = "Minimize Player",
                    tint = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.size(20.dp)
                )
            }
        }
    }
}

@Composable
private fun LyricsPopupTab(
    viewModel: MusicViewModel,
    videoId: String,
    currentSong: SearchResultItem
) {
    val songDetail = viewModel.currentSongDetail

    Column(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        EncoreCard(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(16.dp),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = currentSong.title ?: "Unknown Track",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    val metaLine = buildString {
                        append(songDetail?.song?.artist ?: currentSong.channel ?: "Unknown Artist")
                        val views = formatCompactCount(songDetail?.song?.viewCount)
                        if (views.isNotBlank()) append(" • $views plays")
                        songDetail?.formatCount?.let { append(" • $it formats") }
                    }
                    Text(
                        text = metaLine,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                IosIconButton(
                    onClick = { viewModel.loadLyricsAndDetailsForCurrentSong(videoId, forceRefresh = true) },
                    containerColor = Encore.colors.contrasting,
                    size = 38.dp
                ) {
                    Icon(XroIcons.Refresh, contentDescription = "Refresh Lyrics", modifier = Modifier.size(18.dp))
                }
            }
        }

        EncoreCard(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f),
            shape = RoundedCornerShape(16.dp),
        ) {
            when {
                viewModel.isLoadingLyrics -> {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            SoftPulseLoadingIndicator(size = 32.dp)
                            Text(
                                text = "Fetching lyrics…",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
                !viewModel.lyricsText.isNullOrBlank() -> {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .verticalScroll(rememberScrollState())
                            .padding(20.dp)
                    ) {
                        Text(
                            text = viewModel.lyricsText!!,
                            style = MaterialTheme.typography.bodyLarge.copy(lineHeight = 26.sp),
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                }
                else -> {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(24.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Icon(
                                imageVector = XroIcons.Lyrics,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(36.dp)
                            )
                            Text(
                                text = viewModel.lyricsError ?: "Lyrics unavailable for this track",
                                style = MaterialTheme.typography.titleSmall,
                                textAlign = TextAlign.Center
                            )
                            IosPillButton(
                                onClick = {
                                    viewModel.loadLyricsAndDetailsForCurrentSong(videoId, forceRefresh = true)
                                },
                                containerColor = Encore.colors.contrasting,
                                contentColor = MaterialTheme.colorScheme.primary
                            ) {
                                Text("Try Again")
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun QueueAndRadioPopupTab(
    viewModel: MusicViewModel,
    videoId: String,
    queue: List<SearchResultItem>,
    currentIndex: Int,
    isPlaying: Boolean
) {
    Column(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        IosPillButton(
            onClick = { viewModel.loadRadioForTrack(videoId) },
            containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.72f),
            contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
            modifier = Modifier.fillMaxWidth()
        ) {
            if (viewModel.isLoadingRadio) {
                SoftPulseLoadingIndicator(size = 18.dp, color = MaterialTheme.colorScheme.onPrimaryContainer)
                Spacer(modifier = Modifier.width(8.dp))
                Text("Loading Track Radio…")
            } else {
                Icon(XroIcons.Radio, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(8.dp))
                Text("Load YouTube Music Radio Mix (/api/music/radio)", fontWeight = FontWeight.SemiBold)
            }
        }

        if (viewModel.radioError != null) {
            Text(
                text = viewModel.radioError!!,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error
            )
        }

        val radioQueueItems = remember(viewModel.radioTracks) {
            viewModel.radioTracks
                .filter { !it.videoId.isNullOrBlank() }
                .map { it.toSearchResultItem() }
        }

        LazyColumn(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            if (radioQueueItems.isNotEmpty()) {
                item {
                    Text(
                        text = "Radio Mix (${radioQueueItems.size} tracks)",
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(vertical = 4.dp)
                    )
                }
                itemsIndexed(
                    items = radioQueueItems,
                    key = { idx, item -> "radio_${item.videoId}_$idx" }
                ) { _, song ->
                    QueueTrackCard(
                        song = song,
                        isSelected = song.videoId == viewModel.playerManager.currentSong?.videoId,
                        isPlaying = isPlaying,
                        onClick = { viewModel.playTrack(song, radioQueueItems) }
                    )
                }
            }

            item {
                Text(
                    text = "Up Next Queue (${queue.size})",
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 4.dp)
                )
            }
            if (queue.isEmpty()) {
                item {
                    Text(
                        text = "Queue is empty.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(vertical = 12.dp)
                    )
                }
            } else {
                itemsIndexed(
                    items = queue,
                    key = { idx, item -> "${item.videoId ?: "q"}_$idx" }
                ) { index, song ->
                    QueueTrackCard(
                        song = song,
                        isSelected = index == currentIndex,
                        isPlaying = isPlaying,
                        onClick = { viewModel.playerManager.playQueueItem(index, song) }
                    )
                }
            }
        }
    }
}

@Composable
private fun QueueTrackCard(
    song: SearchResultItem,
    isSelected: Boolean,
    isPlaying: Boolean,
    onClick: () -> Unit
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .iosClickable(scaleDown = 0.975f, onClick = onClick),
        shape = RoundedCornerShape(16.dp),
        color = if (isSelected) {
            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f)
        } else {
            Encore.colors.contrasting
        },
        tonalElevation = 0.dp
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .width(56.dp)
                    .height(38.dp)
                    .clip(RoundedCornerShape(6.dp))
                    .background(MaterialTheme.colorScheme.background),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = XroIcons.MusicNote,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(16.dp)
                )
                ProgressiveArtworkImage(
                    videoId = song.videoId,
                    rawThumbnail = song.thumbnail,
                    contentDescription = song.title,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxSize()
                )
                if (isSelected) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(Color.Black.copy(alpha = 0.5f)),
                        contentAlignment = Alignment.Center
                    ) {
                        MiniEqualizerBars(isPlaying = isPlaying)
                    }
                }
            }
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = song.title ?: "Unknown Track",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                    color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = song.channel ?: "Unknown Artist",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun NowPlayingControlsPanel(
    currentSong: SearchResultItem,
    queue: List<SearchResultItem>,
    playbackError: String?,
    isFavorite: Boolean,
    isDownloaded: Boolean,
    downloadProgress: Float?,
    currentPosition: Long,
    duration: Long,
    sliderPosition: Float?,
    onSliderChange: (Float) -> Unit,
    onSliderFinish: () -> Unit,
    isPlaying: Boolean,
    isBuffering: Boolean,
    isShuffle: Boolean,
    repeatMode: RepeatMode,
    onRetry: () -> Unit,
    onToggleFavorite: () -> Unit,
    onToggleShuffle: () -> Unit,
    onPrevious: () -> Unit,
    onPlayPause: () -> Unit,
    onNext: () -> Unit,
    onCycleRepeat: () -> Unit,
    onAddToPlaylist: () -> Unit,
    onDownloadToggle: () -> Unit,
    onOpenLyrics: () -> Unit,
    onOpenQueue: () -> Unit
) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        if (playbackError != null) {
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.45f),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = playbackError,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.weight(1f),
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    IosPillButton(
                        onClick = onRetry,
                        containerColor = MaterialTheme.colorScheme.error.copy(alpha = 0.16f),
                        contentColor = MaterialTheme.colorScheme.error,
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                    ) {
                        Text("Retry", style = MaterialTheme.typography.labelMedium)
                    }
                }
            }
        }

        EncoreCard(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(16.dp),
        ) {
            Column(
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = currentSong.title ?: "Unknown Track",
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(
                            text = currentSong.channel ?: "Unknown Artist",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                    IosIconButton(
                        onClick = onToggleFavorite,
                        containerColor = if (isFavorite) {
                            MaterialTheme.colorScheme.secondary.copy(alpha = 0.22f)
                        } else {
                            Encore.colors.contrasting
                        },
                        size = 42.dp,
                        modifier = Modifier.testTag("now_playing_favorite")
                    ) {
                        Icon(
                            imageVector = if (isFavorite) XroIcons.Favorite else XroIcons.FavoriteBorder,
                            contentDescription = if (isFavorite) "Unlike" else "Like",
                            tint = if (isFavorite) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }

                Column(modifier = Modifier.fillMaxWidth()) {
                    val safeMax = maxOf(1f, duration.toFloat())
                    Slider(
                        value = (sliderPosition ?: currentPosition.toFloat()).coerceIn(0f, safeMax),
                        onValueChange = { if (duration > 0L) onSliderChange(it) },
                        onValueChangeFinished = { if (duration > 0L) onSliderFinish() },
                        enabled = duration > 0L,
                        valueRange = 0f..safeMax,
                        colors = SliderDefaults.colors(
                            thumbColor = MaterialTheme.colorScheme.onPrimary,
                            activeTrackColor = MaterialTheme.colorScheme.primary,
                            inactiveTrackColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.14f)
                        )
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = formatDurationMs(sliderPosition?.toLong() ?: currentPosition),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            text = if (duration > 0L) formatDurationMs(duration) else "--:--",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            IosIconButton(onClick = onToggleShuffle, size = 46.dp) {
                Icon(
                    imageVector = XroIcons.Shuffle,
                    contentDescription = "Shuffle",
                    tint = if (isShuffle) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            IosIconButton(onClick = onPrevious, size = 48.dp) {
                Icon(
                    imageVector = XroIcons.SkipPrevious,
                    contentDescription = "Previous",
                    modifier = Modifier.size(32.dp)
                )
            }

            Surface(
                shape = CircleShape,
                color = Color.Transparent,
                modifier = Modifier
                    .size(68.dp)
                    .iosClickable(scaleDown = 0.92f, onClick = onPlayPause)
                    .testTag("now_playing_play_pause")
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .clip(CircleShape)
                        .background(Encore.colors.green),
                    contentAlignment = Alignment.Center
                ) {
                    if (isBuffering) {
                        SoftPulseLoadingIndicator(
                            size = 26.dp,
                            color = MaterialTheme.colorScheme.onPrimary
                        )
                    } else {
                        Icon(
                            imageVector = if (isPlaying) XroIcons.Pause else XroIcons.PlayArrow,
                            contentDescription = if (isPlaying) "Pause" else "Play",
                            tint = MaterialTheme.colorScheme.onPrimary,
                            modifier = Modifier.size(34.dp)
                        )
                    }
                }
            }

            IosIconButton(onClick = onNext, size = 48.dp) {
                Icon(
                    imageVector = XroIcons.SkipNext,
                    contentDescription = "Next",
                    modifier = Modifier.size(32.dp)
                )
            }

            IosIconButton(onClick = onCycleRepeat, size = 46.dp) {
                Icon(
                    imageVector = if (repeatMode == RepeatMode.ONE) XroIcons.RepeatOne else XroIcons.Repeat,
                    contentDescription = "Repeat Mode",
                    tint = if (repeatMode != RepeatMode.OFF) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        EncoreCard(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(16.dp),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 6.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically
            ) {
                IosPillButton(
                    onClick = onAddToPlaylist,
                    containerColor = Color.Transparent,
                    contentColor = MaterialTheme.colorScheme.onSurface,
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp)
                ) {
                    Icon(XroIcons.PlaylistAdd, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Save", style = MaterialTheme.typography.labelMedium)
                }

                IosPillButton(
                    onClick = onDownloadToggle,
                    containerColor = Color.Transparent,
                    contentColor = MaterialTheme.colorScheme.onSurface,
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp)
                ) {
                    if (downloadProgress != null) {
                        CircularProgressIndicator(
                            progress = { downloadProgress },
                            modifier = Modifier.size(16.dp),
                            strokeWidth = 2.dp
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("${(downloadProgress * 100).toInt()}%", style = MaterialTheme.typography.labelMedium)
                    } else {
                        Icon(
                            imageVector = if (isDownloaded) XroIcons.CheckCircle else XroIcons.Download,
                            contentDescription = null,
                            tint = if (isDownloaded) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(if (isDownloaded) "Offline" else "Get", style = MaterialTheme.typography.labelMedium)
                    }
                }

                IosPillButton(
                    onClick = onOpenLyrics,
                    containerColor = Color.Transparent,
                    contentColor = MaterialTheme.colorScheme.onSurface,
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp)
                ) {
                    Icon(XroIcons.Lyrics, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Lyrics", style = MaterialTheme.typography.labelMedium)
                }

                IosPillButton(
                    onClick = onOpenQueue,
                    containerColor = Color.Transparent,
                    contentColor = MaterialTheme.colorScheme.onSurface,
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp),
                    modifier = Modifier.testTag("now_playing_queue_button")
                ) {
                    Icon(XroIcons.QueueMusic, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("${queue.size}", style = MaterialTheme.typography.labelMedium)
                }
            }
        }
    }
}
