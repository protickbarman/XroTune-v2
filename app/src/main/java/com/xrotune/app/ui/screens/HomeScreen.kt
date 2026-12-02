package com.xrotune.app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.rememberCoroutineScope
import com.xrotune.app.data.update.UpdateController
import com.xrotune.app.BuildConfig
import kotlinx.coroutines.launch
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.core.tween
import androidx.compose.animation.scaleIn
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import com.xrotune.app.R
import com.xrotune.app.data.model.SearchResultItem
import com.xrotune.app.ui.components.AddToPlaylistDialog
import com.xrotune.app.ui.components.IosIconButton
import com.xrotune.app.ui.components.IosPillButton
import com.xrotune.app.ui.components.IosSurfaceChip
import com.xrotune.app.ui.components.IosTextField
import com.xrotune.app.ui.components.MusicShelfItemCard
import com.xrotune.app.ui.components.EncoreCard
import com.xrotune.app.ui.components.ProgressiveArtworkImage
import com.xrotune.app.ui.components.SoftTrackLoadingSkeleton
import com.xrotune.app.ui.components.SongRowCard
import com.xrotune.app.ui.components.StaggeredEnterItem
import com.xrotune.app.ui.components.TrackOptionsSheet
import com.xrotune.app.ui.components.iosClickable
import com.xrotune.app.ui.util.toSearchResultItem
import com.xrotune.app.ui.viewmodel.MusicViewModel
import com.xrotune.app.ui.theme.Encore
import android.content.Intent
import android.widget.Toast
import android.net.Uri
import android.provider.Settings
import androidx.compose.ui.platform.LocalContext
import com.xrotune.app.ui.components.XroIcons

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    viewModel: MusicViewModel,
    onNavigateToSearch: () -> Unit,
    onNavigateToPlaylists: () -> Unit,
    onOpenSettings: () -> Unit = {}
) {
    val homeResults = viewModel.homeResults
    val savedSongs by viewModel.savedSongs.collectAsStateWithLifecycle()
    val favoriteSongs by viewModel.favoriteSongs.collectAsStateWithLifecycle()
    val downloadedSongs by viewModel.downloadedSongs.collectAsStateWithLifecycle()
    val playlists by viewModel.playlistSummaries.collectAsStateWithLifecycle()

    val favoriteIds = remember(favoriteSongs) { favoriteSongs.map { it.videoId }.toSet() }
    val downloadedIds = remember(downloadedSongs) { downloadedSongs.map { it.videoId }.toSet() }

    var optionsTrack by remember { mutableStateOf<SearchResultItem?>(null) }
    var addToPlaylistTrack by remember { mutableStateOf<SearchResultItem?>(null) }
    var showLinkDialog by remember { mutableStateOf(false) }
    var showOverflowMenu by remember { mutableStateOf(false) }
    val context = LocalContext.current
    val updateScope = rememberCoroutineScope()
    var linkInput by remember { mutableStateOf("") }

    val moodGenres = remember {
        listOf(
            "trending music" to "Trending",
            "bangla song" to "Bangla Hits",
            "lofi chill beats" to "Lofi Chill",
            "acoustic hits" to "Acoustic",
            "synthwave music" to "Synthwave"
        )
    }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
        contentAlignment = Alignment.TopCenter
    ) {
        val gridColumns = when {
            maxWidth >= 900.dp -> 3
            maxWidth >= 600.dp -> 2
            else -> 1
        }
        val videoItems = remember(homeResults) {
            homeResults
                .filter { (it.kind == null || it.kind == "video") && !it.videoId.isNullOrBlank() }
                .distinctBy { it.videoId!!.trim() }
                .take(12)
        }
        val chunkedVideos = remember(videoItems, gridColumns) { videoItems.chunked(gridColumns) }
        val activeShelves = remember(viewModel.homeFeedMode, viewModel.musicHomeShelves, viewModel.musicTrendingShelves) {
            if (viewModel.homeFeedMode == "trending") viewModel.musicTrendingShelves else viewModel.musicHomeShelves
        }

        val listState = rememberLazyListState()
        val isCollapsed by remember {
            derivedStateOf {
                listState.firstVisibleItemIndex > 0 || listState.firstVisibleItemScrollOffset > 96
            }
        }

        var pullRefreshing by remember { mutableStateOf(false) }
        LaunchedEffect(viewModel.isLoadingHome) {
            if (!viewModel.isLoadingHome) pullRefreshing = false
        }

        PullToRefreshBox(
            isRefreshing = pullRefreshing,
            onRefresh = {
                pullRefreshing = true
                viewModel.refreshHomeFeed()
            },
            modifier = Modifier
                .widthIn(max = 1160.dp)
                .fillMaxSize()
        ) {
            Box(modifier = Modifier.fillMaxSize()) {
            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 16.dp),
                verticalArrangement = Arrangement.spacedBy(20.dp)
            ) {
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = Color.Transparent,
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(44.dp)
                                    .clip(RoundedCornerShape(16.dp))
                                    .background(Encore.colors.green),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = XroIcons.GraphicEq,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onPrimary
                                )
                            }
                        }
                        Spacer(modifier = Modifier.width(12.dp))
                        Column {
                            Text(
                                text = stringResource(R.string.app_name),
                                style = MaterialTheme.typography.headlineSmall,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onBackground
                            )
                            Text(
                                text = "Music, your way",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box {
                            IosIconButton(
                                onClick = { showOverflowMenu = true },
                                containerColor = Color.Transparent,
                                size = 40.dp,
                                modifier = Modifier.testTag("home_overflow_button")
                            ) {
                                Icon(
                                    imageVector = XroIcons.MoreVert,
                                    contentDescription = "More options",
                                    tint = Encore.colors.textPrimary
                                )
                            }
}
                    }
                }
            }

            // Music Home vs Trending Shelves (/api/music/home & /api/music/trending)
            item {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "YouTube Music",
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.SemiBold
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            IosSurfaceChip(
                                selected = viewModel.homeFeedMode == "home",
                                onClick = { viewModel.setHomeMode("home") },
                                label = "Home"
                            )
                            IosSurfaceChip(
                                selected = viewModel.homeFeedMode == "trending",
                                onClick = { viewModel.setHomeMode("trending") },
                                label = "Trending"
                            )
                        }
                    }

                    if (viewModel.isLoadingMusicShelves && activeShelves.isEmpty()) {
                        SoftTrackLoadingSkeleton(count = 2)
                    } else if (activeShelves.isNotEmpty()) {
                        Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                            activeShelves.take(6).forEach { shelf ->
                                val shelfItems = shelf.items.orEmpty()
                                if (shelfItems.isNotEmpty()) {
                                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                        Text(
                                            text = shelf.title ?: "Featured",
                                            style = MaterialTheme.typography.titleMedium,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                        LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                            items(
                                                items = shelfItems,
                                                key = { item ->
                                                    item.videoId ?: item.browseId ?: item.playlistId ?: "${item.title}_${item.subtitle}"
                                                }
                                            ) { item ->
                                                MusicShelfItemCard(
                                                    item = item,
                                                    onClick = { viewModel.openMusicItem(item, shelfItems) }
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Local Playlists Quick Shelf
            item {
                StaggeredEnterItem(index = 1) {
                    Column {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "Local Playlists",
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.SemiBold
                            )
                            IosPillButton(
                                onClick = onNavigateToPlaylists,
                                containerColor = Color.Transparent,
                                contentColor = MaterialTheme.colorScheme.primary,
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp)
                            ) {
                                Text("Manage", style = MaterialTheme.typography.labelLarge)
                            }
                        }
                        Spacer(modifier = Modifier.height(8.dp))
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            items(playlists, key = { it.id }) { pl ->
                                EncoreCard(
                                    modifier = Modifier
                                        .width(164.dp)
                                        .iosClickable(scaleDown = 0.965f) {
                                            viewModel.requestOpenPlaylist(pl.id, pl.name)
                                            onNavigateToPlaylists()
                                        },
                                    shape = RoundedCornerShape(16.dp),
                                ) {
                                    Column(modifier = Modifier.padding(10.dp)) {
                                        Box(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .height(92.dp)
                                                .clip(RoundedCornerShape(16.dp))
                                                .background(MaterialTheme.colorScheme.background),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Icon(
                                                imageVector = XroIcons.LibraryMusic,
                                                contentDescription = null,
                                                tint = MaterialTheme.colorScheme.primary,
                                                modifier = Modifier.size(30.dp)
                                            )
                                            if (!pl.coverThumbnail.isNullOrBlank()) {
                                                AsyncImage(
                                                    model = pl.coverThumbnail,
                                                    contentDescription = pl.name,
                                                    modifier = Modifier.fillMaxSize(),
                                                    contentScale = ContentScale.Fit
                                                )
                                            }
                                        }
                                        Spacer(modifier = Modifier.height(8.dp))
                                        Text(
                                            text = pl.name,
                                            style = MaterialTheme.typography.titleSmall,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = "${pl.songCount} tracks",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                            }

                            item {
                                EncoreCard(
                                    modifier = Modifier
                                        .width(148.dp)
                                        .height(152.dp)
                                        .iosClickable(scaleDown = 0.965f) { onNavigateToPlaylists() },
                                    shape = RoundedCornerShape(16.dp),
                                ) {
                                    Column(
                                        modifier = Modifier.fillMaxSize(),
                                        verticalArrangement = Arrangement.Center,
                                        horizontalAlignment = Alignment.CenterHorizontally
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .size(44.dp)
                                                .clip(CircleShape)
                                                .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.16f)),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Icon(
                                                imageVector = XroIcons.Add,
                                                contentDescription = "Create Playlist",
                                                tint = MaterialTheme.colorScheme.primary
                                            )
                                        }
                                        Spacer(modifier = Modifier.height(8.dp))
                                        Text(
                                            text = "New Playlist",
                                            style = MaterialTheme.typography.labelMedium,
                                            color = MaterialTheme.colorScheme.primary
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            if (savedSongs.isNotEmpty()) {
                item {
                    StaggeredEnterItem(index = 2) {
                        Column {
                            Text(
                                text = "Recently Played",
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.SemiBold
                            )
                            Spacer(modifier = Modifier.height(10.dp))
                            val recentItems = remember(savedSongs) {
                                savedSongs.distinctBy { it.videoId }.take(10).map { it.toSearchResultItem() }
                            }
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                items(recentItems, key = { it.videoId ?: it.hashCode() }) { song ->
                                    EncoreCard(
                                        modifier = Modifier
                                            .width(166.dp)
                                            .iosClickable(scaleDown = 0.965f) {
                                                viewModel.playTrack(song, recentItems, openPlayerSheet = true)
                                            },
                                        shape = RoundedCornerShape(16.dp),
                                    ) {
                                        Column(modifier = Modifier.padding(10.dp)) {
                                            Box(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .height(94.dp)
                                                    .clip(RoundedCornerShape(16.dp))
                                                    .background(MaterialTheme.colorScheme.background)
                                            ) {
                                                ProgressiveArtworkImage(
                                                    videoId = song.videoId,
                                                    rawThumbnail = song.thumbnail,
                                                    contentDescription = song.title,
                                                    contentScale = ContentScale.Fit,
                                                    modifier = Modifier.fillMaxSize()
                                                )
                                                Box(
                                                    modifier = Modifier
                                                        .align(Alignment.BottomEnd)
                                                        .padding(6.dp)
                                                        .size(30.dp)
                                                        .clip(CircleShape)
                                                        .background(
                                                            Encore.colors.green
                                                        ),
                                                    contentAlignment = Alignment.Center
                                                ) {
                                                    Icon(
                                                        imageVector = XroIcons.PlayArrow,
                                                        contentDescription = "Play",
                                                        tint = MaterialTheme.colorScheme.onPrimary,
                                                        modifier = Modifier.size(16.dp)
                                                    )
                                                }
                                            }
                                            Spacer(modifier = Modifier.height(8.dp))
                                            Text(
                                                text = song.title ?: "Unknown",
                                                style = MaterialTheme.typography.titleSmall,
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
                        }
                    }
                }
            }

            item {
                Column {
                    Text(
                        text = "Discover Mixes",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.SemiBold
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(moodGenres) { (query, label) ->
                            IosSurfaceChip(
                                selected = viewModel.homeFeedQuery == query,
                                onClick = { viewModel.refreshHomeFeed(query) },
                                label = label
                            )
                        }
                    }
                }
            }

            when {
                viewModel.isLoadingHome && videoItems.isEmpty() -> {
                    item {
                        SoftTrackLoadingSkeleton(count = 5)
                    }
                }
                viewModel.homeError != null && videoItems.isEmpty() -> {
                    item {
                        EncoreCard(
                            shape = RoundedCornerShape(16.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(22.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Text(
                                    text = "Unable to load music feed",
                                    style = MaterialTheme.typography.titleMedium
                                )
                                Text(
                                    text = viewModel.homeError ?: "Check your internet connection and try again.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                IosPillButton(
                                    onClick = { viewModel.refreshHomeFeed() },
                                    containerColor = MaterialTheme.colorScheme.primary,
                                    contentColor = MaterialTheme.colorScheme.onPrimary
                                ) {
                                    Text("Retry", fontWeight = FontWeight.SemiBold)
                                }
                            }
                        }
                    }
                }
                else -> {
                    itemsIndexed(
                        items = chunkedVideos,
                        key = { rowIdx, row -> "${rowIdx}_" + row.joinToString("_") { it.videoId ?: it.hashCode().toString() } }
                    ) { rowIdx, rowSongs ->
                        StaggeredEnterItem(index = rowIdx) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                rowSongs.forEach { song ->
                                    val vid = song.videoId ?: ""
                                    key(vid) {
                                        SongRowCard(
                                            song = song,
                                            isPlayingNow = viewModel.playerManager.currentSong?.videoId == vid,
                                            isFavorite = vid in favoriteIds,
                                            isDownloaded = vid in downloadedIds,
                                            downloadProgress = viewModel.downloadProgress[vid],
                                            onPlayClick = { viewModel.playTrack(song, videoItems, openPlayerSheet = true) },
                                            onMoreClick = { optionsTrack = song },
                                            modifier = Modifier.weight(1f)
                                        )
                                    }
                                }
                                repeat(gridColumns - rowSongs.size) {
                                    Spacer(modifier = Modifier.weight(1f))
                                }
                            }
                        }
                    }
                }
            }
            }

            HomeCollapsedBar(
                visible = isCollapsed,
                onOverflow = { showOverflowMenu = true }
            )
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(top = 6.dp, end = 6.dp)
            ) {
                HomeOverflowMenu(
                    expanded = showOverflowMenu,
                    onDismiss = { showOverflowMenu = false },
                    onSettings = onOpenSettings,
                    onBatteryOptimisation = {
                        runCatching {
                            context.startActivity(
                                Intent(
                                    Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                                    Uri.parse("package:${context.packageName}")
                                )
                            )
                        }
                    },
                    onOpenLink = { showLinkDialog = true },
                    onCheckUpdates = {
                        updateScope.launch {
                            val message = when (UpdateController.check(context, force = true)) {
                                UpdateController.CheckResult.UPDATE_AVAILABLE -> null
                                UpdateController.CheckResult.UP_TO_DATE ->
                                    "You're on the latest version (${BuildConfig.VERSION_NAME})"
                                UpdateController.CheckResult.FAILED ->
                                    "Couldn't check for updates. Check your connection."
                                UpdateController.CheckResult.BUSY -> "Already checking…"
                            }
                            message?.let { Toast.makeText(context, it, Toast.LENGTH_SHORT).show() }
                        }
                    },
                    onRefresh = { viewModel.refreshHomeFeed() }
                )
            }
            }
        }
    }

    if (showLinkDialog) {
        AlertDialog(
            onDismissRequest = { showLinkDialog = false },
            containerColor = Encore.colors.tinted,
            title = { Text("Load Video Link or ID") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "Enter a bare ID or full media URL (watch?v=, youtu.be/, shorts/).",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    IosTextField(
                        value = linkInput,
                        onValueChange = { linkInput = it },
                        label = "Media URL or ID",
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("open_link_input")
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        if (linkInput.isNotBlank()) {
                            val target = linkInput.trim()
                            showLinkDialog = false
                            linkInput = ""
                            viewModel.openFormatInspector(target)
                        }
                    },
                    enabled = linkInput.isNotBlank(),
                    shape = RoundedCornerShape(16.dp)
                ) {
                    Text("Inspect & Play")
                }
            },
            dismissButton = {
                IosPillButton(
                    onClick = { showLinkDialog = false },
                    containerColor = Color.Transparent,
                    contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                ) {
                    Text("Cancel")
                }
            }
        )
    }

    optionsTrack?.let { song ->
        val vid = song.videoId ?: ""
        TrackOptionsSheet(
            song = song,
            isFavorite = vid in favoriteIds,
            isDownloaded = vid in downloadedIds,
            onDismiss = { optionsTrack = null },
            onPlayNow = { viewModel.playTrack(song, openPlayerSheet = true) },
            onToggleFavorite = { viewModel.toggleFavorite(song) },
            onAddToPlaylist = { addToPlaylistTrack = song },
            onInspectFormats = { if (vid.isNotBlank()) viewModel.openFormatInspector(vid) },
            onDownloadToggle = {
                if (vid in downloadedIds) viewModel.removeOfflineDownload(vid)
                else viewModel.requestDownloadTrack(song)
            }
        )
    }

    addToPlaylistTrack?.let { song ->
        AddToPlaylistDialog(
            playlists = playlists,
            onDismiss = { addToPlaylistTrack = null },
            onSelectPlaylist = { plId ->
                viewModel.addSongToPlaylist(plId, song)
                addToPlaylistTrack = null
            },
            onCreateAndAdd = { newName ->
                viewModel.createPlaylistAndAddSong(newName, song)
                addToPlaylistTrack = null
            }
        )
    }
}

@Composable
private fun HomeOverflowMenu(
    expanded: Boolean,
    onDismiss: () -> Unit,
    onSettings: () -> Unit,
    onBatteryOptimisation: () -> Unit,
    onOpenLink: () -> Unit,
    onCheckUpdates: () -> Unit,
    onRefresh: () -> Unit
) {
    DropdownMenu(
        expanded = expanded,
        onDismissRequest = onDismiss,
        containerColor = Encore.colors.elevated
    ) {
        DropdownMenuItem(
            text = { Text("Settings") },
            leadingIcon = { Icon(XroIcons.Settings, null, tint = Encore.colors.textSubdued) },
            onClick = { onDismiss(); onSettings() }
        )
        DropdownMenuItem(
            text = { Text("Battery optimisation") },
            leadingIcon = { Icon(XroIcons.BatterySaver, null, tint = Encore.colors.textSubdued) },
            onClick = { onDismiss(); onBatteryOptimisation() }
        )
        DropdownMenuItem(
            text = { Text("Open link or ID") },
            leadingIcon = { Icon(XroIcons.Link, null, tint = Encore.colors.textSubdued) },
            onClick = { onDismiss(); onOpenLink() }
        )
        DropdownMenuItem(
            text = { Text("Check for updates") },
            onClick = { onDismiss(); onCheckUpdates() }
        )
        DropdownMenuItem(
            text = { Text("Refresh") },
            leadingIcon = { Icon(XroIcons.Refresh, null, tint = Encore.colors.textSubdued) },
            onClick = { onDismiss(); onRefresh() }
        )
    }
}

/** Brand pill that takes over once the full header scrolls away. */
@Composable
private fun HomeCollapsedBar(visible: Boolean, onOverflow: () -> Unit) {
    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(tween(180)) +
            slideInVertically(tween(220)) { -it / 3 } +
            scaleIn(tween(220), initialScale = 0.94f, transformOrigin = TransformOrigin(0f, 0f)),
        exit = fadeOut(tween(140)) + slideOutVertically(tween(160)) { -it / 3 },
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Surface(
                shape = RoundedCornerShape(50),
                color = Encore.colors.elevated.copy(alpha = 0.94f),
                shadowElevation = 10.dp
            ) {
                Row(
                    modifier = Modifier.padding(start = 6.dp, end = 14.dp, top = 6.dp, bottom = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(26.dp)
                            .clip(RoundedCornerShape(7.dp))
                            .background(Encore.colors.green),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = XroIcons.GraphicEq,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onPrimary,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                    Text(
                        text = stringResource(R.string.app_name),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onBackground
                    )
                }
            }
            Spacer(modifier = Modifier.weight(1f))
            IosIconButton(
                onClick = onOverflow,
                containerColor = Encore.colors.elevated.copy(alpha = 0.94f),
                size = 40.dp
            ) {
                Icon(
                    imageVector = XroIcons.MoreVert,
                    contentDescription = "More options",
                    tint = Encore.colors.textPrimary
                )
            }
        }
    }
}
