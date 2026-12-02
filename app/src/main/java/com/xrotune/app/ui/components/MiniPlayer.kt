package com.xrotune.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.xrotune.app.ui.viewmodel.MusicViewModel
import com.xrotune.app.ui.theme.Encore
import com.xrotune.app.ui.components.XroIcons

@Composable
fun MiniPlayer(
    viewModel: MusicViewModel,
    modifier: Modifier = Modifier
) {
    val currentSong = viewModel.playerManager.currentSong ?: return
    val isPlaying = viewModel.playerManager.isPlaying
    val isBuffering = viewModel.playerManager.isBuffering
    val position = viewModel.playerManager.currentPosition
    val duration = viewModel.playerManager.duration
    val progress = if (duration > 0L) (position.toFloat() / duration.toFloat()).coerceIn(0f, 1f) else 0f

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 6.dp)
            .iosClickable(scaleDown = 0.98f) { viewModel.showNowPlayingSheet = true }
            .testTag("mini_player"),
        shape = RoundedCornerShape(16.dp),
        color = Encore.colors.elevated.copy(alpha = 0.98f),
        shadowElevation = 14.dp,
        tonalElevation = 0.dp
    ) {
        Column {
            LinearProgressIndicator(
                progress = { progress },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(2.dp),
                color = Encore.colors.green,
                trackColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.08f)
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(64.dp)
                    .padding(start = 10.dp, end = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .width(60.dp)
                        .height(42.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(MaterialTheme.colorScheme.background),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = XroIcons.MusicNote,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.size(18.dp)
                    )
                    ProgressiveArtworkImage(
                        videoId = currentSong.videoId,
                        rawThumbnail = currentSong.thumbnail,
                        contentDescription = "Album Art",
                        contentScale = ContentScale.Fit,
                        modifier = Modifier.fillMaxSize()
                    )
                }
                Spacer(modifier = Modifier.width(10.dp))
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.Center
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        if (isPlaying) {
                            MiniEqualizerBars(isPlaying = true)
                        }
                        Text(
                            text = currentSong.title ?: "Unknown Track",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = buildString {
                            append(currentSong.channel ?: "Unknown Artist")
                            if (viewModel.playerManager.isOfflinePlayback) {
                                append(" • Offline")
                            }
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                Box(
                    modifier = Modifier.size(44.dp),
                    contentAlignment = Alignment.Center
                ) {
                    if (isBuffering) {
                        SoftPulseLoadingIndicator(
                            size = 20.dp,
                            color = MaterialTheme.colorScheme.primary
                        )
                    } else {
                        Box(
                            modifier = Modifier
                                .size(40.dp)
                                .clip(CircleShape)
                                .background(Encore.colors.green)
                                .iosClickable(scaleDown = 0.92f) {
                                    viewModel.playerManager.togglePlayPause()
                                }
                                .testTag("mini_player_play_pause"),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = if (isPlaying) XroIcons.Pause else XroIcons.PlayArrow,
                                contentDescription = if (isPlaying) "Pause" else "Play",
                                tint = MaterialTheme.colorScheme.onPrimary
                            )
                        }
                    }
                }

                IosIconButton(
                    onClick = { viewModel.playerManager.playNext() },
                    size = 40.dp,
                    modifier = Modifier.testTag("mini_player_next")
                ) {
                    Icon(
                        imageVector = XroIcons.SkipNext,
                        contentDescription = "Next Track",
                        tint = MaterialTheme.colorScheme.onSurface
                    )
                }

                IosIconButton(
                    onClick = { viewModel.stopAndDismissPlayer() },
                    size = 40.dp,
                    modifier = Modifier.testTag("mini_player_close")
                ) {
                    Icon(
                        imageVector = XroIcons.Close,
                        contentDescription = "Close Mini Player",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
        }
    }
}
