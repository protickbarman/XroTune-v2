package com.xrotune.app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import kotlinx.coroutines.delay
import com.xrotune.app.data.local.SharedAudioStore
import com.xrotune.app.data.local.SongEntity
import com.xrotune.app.ui.theme.Encore
import com.xrotune.app.ui.util.formatByteSize
import com.xrotune.app.ui.util.formatDurationSeconds
import com.xrotune.app.ui.util.toSearchResultItem
import com.xrotune.app.ui.viewmodel.MusicViewModel
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import com.xrotune.app.XroTuneApp
import com.xrotune.app.player.PlaybackDiagnostics
import com.xrotune.app.ui.components.XroIcons

/**
 * Offline library: what is downloading right now and what is already on disk.
 * Replaces the old Settings tab; Settings itself moved to the overflow menu.
 */
@Composable
fun DownloadsScreen(
    viewModel: MusicViewModel,
    modifier: Modifier = Modifier
) {
    var crashReportVersion by remember { mutableIntStateOf(0) }
    val downloaded by viewModel.downloadedSongs.collectAsStateWithLifecycle()
    val inFlight = viewModel.downloadProgress.entries.toList()
    val queue = remember(downloaded) { downloaded.map { it.toSearchResultItem() } }
    val context = LocalContext.current
    val lastCrash = remember(crashReportVersion) { XroTuneApp.lastCrash(context) }

    // After a reinstall the folder grant is gone but the URI is remembered, so one tap
    // brings the whole library back.
    var restoreAttempt by remember { mutableIntStateOf(0) }
    val savedTree = remember(restoreAttempt) { SharedAudioStore.lastKnownTree(context) }
    val hasFolderGrant = remember(restoreAttempt) { SharedAudioStore.downloadTree(context) != null }
    val restoreLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree()
    ) { uri ->
        if (uri != null) {
            runCatching {
                context.contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                )
            }
            SharedAudioStore.setDownloadTree(context, uri)
            viewModel.refreshOfflineLibrary()
            restoreAttempt++
        }
    }

    // After a reinstall, open the picker by itself instead of waiting for the banner to be
    // tapped. Android still needs the confirmation tap, but nothing has to be found first.
    var autoPrompted by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(savedTree, hasFolderGrant, downloaded.size) {
        if (!hasFolderGrant && savedTree != null && !autoPrompted && downloaded.isEmpty()) {
            autoPrompted = true
            delay(500)
            restoreLauncher.launch(savedTree)
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(Encore.colors.base)
    ) {
        Column(modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 20.dp, bottom = 8.dp)) {
            Text(
                text = "Downloads",
                style = MaterialTheme.typography.headlineLarge,
                color = Encore.colors.textPrimary
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = if (downloaded.isEmpty()) {
                    "Nothing saved for offline yet"
                } else {
                    "${downloaded.size} ${if (downloaded.size == 1) "song" else "songs"} available offline"
                },
                style = MaterialTheme.typography.bodySmall,
                color = Encore.colors.textSubdued
            )
        }

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(bottom = 24.dp)
        ) {
            if (!hasFolderGrant && savedTree != null) {
                item {
                    RestoreFolderBanner(
                        folderName = savedTree.lastPathSegment?.substringAfterLast(':')
                            ?: "your music folder",
                        onRestore = { restoreLauncher.launch(savedTree) }
                    )
                }
            }

            if (inFlight.isNotEmpty()) {
                item { SectionHeader("Downloading") }
                items(inFlight, key = { it.key }) { entry ->
                    DownloadingRow(videoId = entry.key, progress = entry.value)
                }
            }

            if (downloaded.isNotEmpty()) {
                item { SectionHeader("Downloaded") }
                items(downloaded, key = { it.videoId }) { song ->
                    DownloadedRow(
                        song = song,
                        onPlay = {
                            viewModel.playTrack(
                                song = song.toSearchResultItem(),
                                playlist = queue,
                                openPlayerSheet = true
                            )
                        },
                        onDelete = { viewModel.removeOfflineDownload(song.videoId) }
                    )
                }
            }

            lastCrash?.let { crash ->
                item {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 16.dp)
                    ) {
                        Text(
                            text = "Last crash (send this):",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.error
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = crash.lineSequence().take(24).joinToString("\n"),
                            style = MaterialTheme.typography.labelSmall,
                            color = Encore.colors.textSubdued,
                            fontFamily = FontFamily.Monospace
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            text = "Clear",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.clickable {
                                XroTuneApp.clearLastCrash(context)
                                crashReportVersion = crashReportVersion + 1
                            }
                        )
                    }
                }
            }

            PlaybackDiagnostics.last(context)?.let { lastSession ->
                item {
                    Text(
                        text = "Last session: $lastSession",
                        style = MaterialTheme.typography.labelSmall,
                        color = Encore.colors.textSubdued,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 20.dp)
                    )
                }
            }

            if (downloaded.isEmpty() && inFlight.isEmpty()) {
                item {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 32.dp, vertical = 64.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Icon(
                            imageVector = XroIcons.Download,
                            contentDescription = null,
                            tint = Encore.colors.textSubdued,
                            modifier = Modifier.size(48.dp)
                        )
                        Text(
                            text = "Downloads live here",
                            style = MaterialTheme.typography.titleMedium,
                            color = Encore.colors.textPrimary
                        )
                        Text(
                            text = "Tap the download icon on any track to keep it on this device.",
                            style = MaterialTheme.typography.bodySmall,
                            color = Encore.colors.textSubdued
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SectionHeader(title: String) {
    Text(
        text = title,
        style = MaterialTheme.typography.titleSmall,
        fontWeight = FontWeight.Bold,
        color = Encore.colors.textPrimary,
        modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 8.dp)
    )
}

@Composable
private fun DownloadingRow(videoId: String, progress: Float) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(48.dp)
                .clip(RoundedCornerShape(4.dp))
                .background(Encore.colors.contrasting),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = XroIcons.Download,
                contentDescription = null,
                tint = Encore.colors.green,
                modifier = Modifier.size(20.dp)
            )
        }
        Spacer(modifier = Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = videoId,
                style = MaterialTheme.typography.bodyMedium,
                color = Encore.colors.textPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(modifier = Modifier.height(6.dp))
            LinearProgressIndicator(
                progress = { progress.coerceIn(0f, 1f) },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(3.dp)
                    .clip(RoundedCornerShape(2.dp)),
                color = Encore.colors.green,
                trackColor = Encore.colors.contrasting
            )
        }
        Spacer(modifier = Modifier.width(12.dp))
        Text(
            text = "${(progress * 100).toInt()}%",
            style = MaterialTheme.typography.labelSmall,
            color = Encore.colors.textSubdued
        )
    }
}

@Composable
private fun DownloadedRow(
    song: SongEntity,
    onPlay: () -> Unit,
    onDelete: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onPlay)
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        AsyncImage(
            model = song.thumbnail,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier
                .size(48.dp)
                .clip(RoundedCornerShape(4.dp))
                .background(Encore.colors.contrasting)
        )
        Spacer(modifier = Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = song.title,
                style = MaterialTheme.typography.bodyMedium,
                color = Encore.colors.textPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = listOfNotNull(
                    song.author.takeIf { it.isNotBlank() },
                    formatDurationSeconds(song.durationSeconds).takeIf { song.durationSeconds > 0 },
                    formatByteSize(song.contentLength)
                ).joinToString(" · "),
                style = MaterialTheme.typography.bodySmall,
                color = Encore.colors.textSubdued,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        IconButton(onClick = onPlay) {
            Icon(
                imageVector = XroIcons.PlayArrow,
                contentDescription = "Play ${song.title}",
                tint = Encore.colors.textPrimary
            )
        }
        IconButton(onClick = onDelete) {
            Icon(
                imageVector = XroIcons.DeleteOutline,
                contentDescription = "Delete download",
                tint = Encore.colors.textSubdued
            )
        }
    }
}

/**
 * Shown when a previous install saved music to a folder this install cannot read yet.
 * Android drops the grant on uninstall, so the user has to confirm once; the picker opens
 * on the remembered folder and everything is re-indexed immediately after.
 */
@Composable
private fun RestoreFolderBanner(
    folderName: String,
    onRestore: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(Encore.colors.green.copy(alpha = 0.12f))
            .clickable(onClick = onRestore)
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            XroIcons.FileDownload,
            contentDescription = null,
            tint = Encore.colors.green,
            modifier = Modifier.size(20.dp)
        )
        Spacer(modifier = Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = "Restore your downloads",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                color = Encore.colors.textPrimary
            )
            Text(
                text = "Your music is still in $folderName. Tap to reconnect the folder.",
                style = MaterialTheme.typography.bodySmall,
                color = Encore.colors.textSubdued
            )
        }
    }
}
