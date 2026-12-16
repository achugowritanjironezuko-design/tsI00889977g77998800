package com.example.ui.screens

import android.graphics.Matrix
import android.view.TextureView
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.example.data.model.AudioTrackItem
import com.example.data.model.DownloadStatus
import com.example.data.model.MediaVisualQuality
import com.example.data.model.RepeatModeState
import com.example.data.model.SignalPathState
import com.example.data.repository.DownloadProgressState
import com.example.ui.Lock120HzScrollEffect
import com.example.ui.LockDialogMaxRefreshRate
import com.example.ui.LockScrollableMaxRefreshRateEffect
import com.example.ui.theme.AmberGold
import com.example.ui.theme.AppIcons
import com.example.ui.theme.LocalUiCustomization
import com.example.ui.theme.OsEnvironmentBackdrop
import com.example.ui.theme.PrecisionCyan
import com.example.ui.theme.SignalGreen
import com.example.ui.theme.meldFilterChipColors
import com.example.ui.viewmodel.AudioTrackOption
import com.example.ui.viewmodel.PlaybackUiState
import java.util.Locale
import kotlin.math.roundToInt

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun NowPlayingModal(
    playback: PlaybackUiState,
    signalPath: SignalPathState,
    downloadStates: Map<String, DownloadProgressState>,
    visualQuality: MediaVisualQuality = MediaVisualQuality.FULL_HD_1080P,
    onDismiss: () -> Unit,
    onTogglePlayPause: () -> Unit,
    onNext: () -> Unit,
    onPrevious: () -> Unit,
    onSkipRelative: (Long) -> Unit,
    onSeekTo: (Long) -> Unit,
    onToggleShuffle: () -> Unit,
    onCycleRepeat: () -> Unit,
    onToggleFavorite: (AudioTrackItem) -> Unit,
    onDownloadTrack: (AudioTrackItem) -> Unit,
    onCancelDownload: (String) -> Unit,
    onDeleteDownload: (String) -> Unit,
    onSaveQueueAsPlaylist: (String) -> Unit,
    onSetSpeed: (Float) -> Unit,
    onSetSleepTimer: (Int?) -> Unit,
    onJumpToQueueIndex: (Int) -> Unit,
    onRemoveFromQueue: (Int) -> Unit,
    onAttachVideoTextureView: (TextureView?) -> Unit = {},
    onToggleVideoMode: () -> Unit = {},
    onToggleVideoZoomFill: () -> Unit = {},
    onToggleVisualQuality: () -> Unit = {},
    onSelectAudioTrack: (AudioTrackOption) -> Unit = {},
    onSetAbLoopA: () -> Unit = {},
    onSetAbLoopB: () -> Unit = {},
    onClearAbLoop: () -> Unit = {},
    onOpenEqExtension: () -> Unit = {}
) {
    val context = LocalContext.current
    val ui = LocalUiCustomization.current
    val track = playback.currentTrack ?: return
    val uriKey = track.contentUri.toString()
    val dlState = downloadStates[uriKey]
    val isDownloaded = track.isDownloaded || dlState?.status == DownloadStatus.COMPLETED

    var showSignalSheet by remember { mutableStateOf(false) }
    var showQueueSheet by remember { mutableStateOf(false) }
    var showSaveQueueDialog by remember { mutableStateOf(false) }
    var showInspectorSheet by remember { mutableStateOf(false) }
    var showSleepDialog by remember { mutableStateOf(false) }
    var showSpeedDialog by remember { mutableStateOf(false) }
    var showAudioTracksDialog by remember { mutableStateOf(false) }

    val showVideoViewport = playback.hasVideoTrack && playback.isVideoModeEnabled

    DisposableEffect(showVideoViewport) {
        onDispose {
            if (showVideoViewport) {
                onAttachVideoTextureView(null)
            }
        }
    }

    BackHandler {
        when {
            showSignalSheet -> showSignalSheet = false
            showInspectorSheet -> showInspectorSheet = false
            showSaveQueueDialog -> showSaveQueueDialog = false
            showQueueSheet -> showQueueSheet = false
            showAudioTracksDialog -> showAudioTracksDialog = false
            showSpeedDialog -> showSpeedDialog = false
            showSleepDialog -> showSleepDialog = false
            else -> onDismiss()
        }
    }

    CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.onBackground) {
    Box(modifier = Modifier.fillMaxSize()) {
        OsEnvironmentBackdrop(isThermalThrottled = false)
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        colors = listOf(
                            MaterialTheme.colorScheme.background.copy(alpha = 0.25f),
                            MaterialTheme.colorScheme.background.copy(alpha = 0.72f),
                            MaterialTheme.colorScheme.background.copy(alpha = 0.90f)
                        )
                    )
                )
                .statusBarsPadding()
                .navigationBarsPadding()
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .widthIn(max = 580.dp)
                    .align(Alignment.Center)
                    .padding(horizontal = 22.dp, vertical = 10.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
            // Top Bar
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("now_playing_close")
                ) {
                    Icon(
                        Icons.Rounded.KeyboardArrowDown,
                        contentDescription = "Minimize player",
                        tint = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.size(30.dp)
                    )
                }

                SpecBadgePill(
                    text = if (signalPath.isBitPerfectActive) {
                        "BIT-PERFECT • ${formatKhz(signalPath.negotiatedSampleRateHz)}"
                    } else {
                        "${signalPath.outputDeviceName.uppercase()} • ${formatKhz(signalPath.negotiatedSampleRateHz)}"
                    },
                    accentColor = if (signalPath.isBitPerfectActive) SignalGreen else PrecisionCyan,
                    modifier = Modifier.clickable { showSignalSheet = true }
                )

                IconButton(
                    onClick = { showQueueSheet = true },
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("now_playing_queue_button")
                ) {
                    Icon(
                        AppIcons.QueueMusic,
                        contentDescription = "Queue",
                        tint = MaterialTheme.colorScheme.onSurface
                    )
                }
            }

            Spacer(modifier = Modifier.weight(0.4f))

            if (showVideoViewport) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .aspectRatio(16f / 9f)
                        .clip(ui.cardShape)
                        .background(Color.Black)
                        .border(
                            1.dp,
                            if (ui.isLiquidGlass) Color.White.copy(alpha = 0.35f) else MaterialTheme.colorScheme.outlineVariant,
                            ui.cardShape
                        )
                        .testTag("now_playing_video_stage")
                ) {
                    AndroidView(
                        factory = { ctx ->
                            TextureView(ctx).also { tv ->
                                onAttachVideoTextureView(tv)
                            }
                        },
                        update = { tv ->
                            onAttachVideoTextureView(tv)
                            applyVideoAspectTransform(
                                textureView = tv,
                                videoWidth = playback.videoWidth,
                                videoHeight = playback.videoHeight,
                                fillCrop = playback.isVideoZoomFill
                            )
                        },
                        modifier = Modifier.fillMaxSize()
                    )

                    Row(
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(8.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Surface(
                            shape = RoundedCornerShape(999.dp),
                            color = Color.Black.copy(alpha = 0.65f),
                            contentColor = Color.White,
                            modifier = Modifier.clickable(onClick = onToggleVisualQuality)
                        ) {
                            Text(
                                text = visualQuality.badge,
                                style = MaterialTheme.typography.labelSmall,
                                color = PrecisionCyan,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                            )
                        }
                        Surface(
                            shape = RoundedCornerShape(999.dp),
                            color = Color.Black.copy(alpha = 0.65f),
                            contentColor = Color.White,
                            modifier = Modifier.clickable(onClick = onToggleVideoZoomFill)
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    AppIcons.AspectRatio,
                                    contentDescription = "Toggle Fit or Fill",
                                    tint = Color.White,
                                    modifier = Modifier.size(15.dp)
                                )
                                Spacer(modifier = Modifier.width(4.dp))
                                Text(
                                    if (playback.isVideoZoomFill) "Fill" else "Fit",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = Color.White
                                )
                            }
                        }
                        Surface(
                            shape = RoundedCornerShape(999.dp),
                            color = Color.Black.copy(alpha = 0.65f),
                            contentColor = Color.White,
                            modifier = Modifier.clickable(onClick = onToggleVideoMode)
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    AppIcons.Headphones,
                                    contentDescription = "Switch to Audio Only",
                                    tint = PrecisionCyan,
                                    modifier = Modifier.size(15.dp)
                                )
                                Spacer(modifier = Modifier.width(4.dp))
                                Text(
                                    "Audio Only",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = Color.White
                                )
                            }
                        }
                    }
                }
            } else {
                AlbumArtImage(
                    artUri = track.albumArtUri,
                    contentDescription = "${track.album} artwork",
                    modifier = Modifier
                        .fillMaxWidth(0.80f)
                        .aspectRatio(1f)
                        .border(
                            1.dp,
                            if (ui.isLiquidGlass) Color.White.copy(alpha = 0.36f) else MaterialTheme.colorScheme.outlineVariant,
                            RoundedCornerShape(ui.cardCornerRadius)
                        ),
                    cornerRadius = ui.cardCornerRadius,
                    maxImageSizePx = visualQuality.artSizePx
                )
            }

            Spacer(modifier = Modifier.weight(0.5f))

            // Title, Artist, Actions
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = track.title,
                        style = MaterialTheme.typography.headlineSmall,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = "${track.artist} — ${track.album}",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                TrackDownloadActionButton(
                    track = track,
                    downloadState = dlState,
                    onDownload = { onDownloadTrack(track) },
                    onCancel = { onCancelDownload(uriKey) },
                    onDeleteDownload = { onDeleteDownload(uriKey) },
                    modifier = Modifier.testTag("now_playing_download_btn")
                )
                IconButton(
                    onClick = { shareTrackIntent(context, track) },
                    modifier = Modifier.minimumInteractiveComponentSize()
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Share,
                        contentDescription = "Share track",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                IconButton(
                    onClick = { onToggleFavorite(track) },
                    modifier = Modifier.minimumInteractiveComponentSize()
                ) {
                    Icon(
                        imageVector = if (track.isFavorite) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                        contentDescription = "Favorite",
                        tint = if (track.isFavorite) AmberGold else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            Spacer(modifier = Modifier.height(8.dp))

            val specStripScrollState = rememberScrollState()
            LockScrollableMaxRefreshRateEffect(specStripScrollState)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(specStripScrollState),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                SpecBadgePill(
                    text = track.specSummary,
                    accentColor = if (track.isHiRes) PrecisionCyan else AmberGold
                )
                if (playback.hasVideoTrack && !playback.isVideoModeEnabled) {
                    SpecBadgePill(
                        text = "SHOW VIDEO",
                        accentColor = PrecisionCyan,
                        modifier = Modifier.clickable(onClick = onToggleVideoMode)
                    )
                }
                if (playback.resumedFromMs != null && playback.resumedFromMs > 0L) {
                    SpecBadgePill(
                        text = "RESUMED ${formatDurationMs(playback.resumedFromMs)}",
                        accentColor = SignalGreen
                    )
                }
                if (playback.abLoopStartMs != null) {
                    val loopLabel = if (playback.abLoopEndMs != null) {
                        "A-B ${formatDurationMs(playback.abLoopStartMs)}–${formatDurationMs(playback.abLoopEndMs)}"
                    } else {
                        "LOOP A: ${formatDurationMs(playback.abLoopStartMs)}"
                    }
                    SpecBadgePill(
                        text = loopLabel,
                        accentColor = AmberGold,
                        modifier = Modifier.clickable(onClick = onClearAbLoop)
                    )
                }
                if (isDownloaded) {
                    SpecBadgePill(
                        text = "OFFLINE",
                        accentColor = SignalGreen
                    )
                } else if (track.bitrateKbps > 0) {
                    SpecBadgePill(
                        text = "${track.bitrateKbps} KBPS",
                        accentColor = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                playback.sleepTimerRemainingSec?.let { sec ->
                    SpecBadgePill(
                        text = "SLEEP ${sec / 60}:${String.format(Locale.US, "%02d", sec % 60)}",
                        accentColor = AmberGold
                    )
                }
            }

            Spacer(modifier = Modifier.height(14.dp))

            // Waveform Scrubber
            WaveformScrubber(
                trackId = track.id,
                positionMs = playback.positionMs,
                durationMs = playback.durationMs,
                isBitPerfect = signalPath.isBitPerfectActive,
                onSeekTo = onSeekTo
            )

            Spacer(modifier = Modifier.height(14.dp))

            // Transport Controls (-10s, Prev, Play/Pause, Next, +10s)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(
                    onClick = onToggleShuffle,
                    modifier = Modifier.minimumInteractiveComponentSize()
                ) {
                    Icon(
                        imageVector = AppIcons.Shuffle,
                        contentDescription = "Shuffle",
                        tint = if (playback.shuffleEnabled) AmberGold else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                IconButton(
                    onClick = { onSkipRelative(-10_000L) },
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("now_playing_replay_10")
                ) {
                    Icon(
                        imageVector = AppIcons.Replay10,
                        contentDescription = "Rewind 10 seconds",
                        tint = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.size(28.dp)
                    )
                }

                IconButton(
                    onClick = onPrevious,
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("now_playing_prev")
                ) {
                    Icon(
                        imageVector = AppIcons.SkipPrevious,
                        contentDescription = "Previous",
                        tint = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.size(30.dp)
                    )
                }

                IconButton(
                    onClick = onTogglePlayPause,
                    modifier = Modifier
                        .size(68.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.primary)
                        .testTag("now_playing_play_pause")
                ) {
                    Icon(
                        imageVector = if (playback.isPlaying) AppIcons.Pause else Icons.Rounded.PlayArrow,
                        contentDescription = if (playback.isPlaying) "Pause" else "Play",
                        tint = MaterialTheme.colorScheme.onPrimary,
                        modifier = Modifier.size(36.dp)
                    )
                }

                IconButton(
                    onClick = onNext,
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("now_playing_next")
                ) {
                    Icon(
                        imageVector = AppIcons.SkipNext,
                        contentDescription = "Next",
                        tint = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.size(30.dp)
                    )
                }

                IconButton(
                    onClick = { onSkipRelative(10_000L) },
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("now_playing_forward_10")
                ) {
                    Icon(
                        imageVector = AppIcons.Forward10,
                        contentDescription = "Forward 10 seconds",
                        tint = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.size(28.dp)
                    )
                }

                IconButton(
                    onClick = onCycleRepeat,
                    modifier = Modifier.minimumInteractiveComponentSize()
                ) {
                    Icon(
                        imageVector = if (playback.repeatMode == RepeatModeState.ONE) AppIcons.RepeatOne else AppIcons.Repeat,
                        contentDescription = "Repeat mode",
                        tint = if (playback.repeatMode != RepeatModeState.OFF) AmberGold else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            // VLC Utility Strip (scrollable for ergonomic touch targets on all widths)
            val utilityStripScrollState = rememberScrollState()
            LockScrollableMaxRefreshRateEffect(utilityStripScrollState)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(utilityStripScrollState),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                TextButton(onClick = { showSignalSheet = true }) {
                    Icon(AppIcons.GraphicEq, contentDescription = null, modifier = Modifier.size(17.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Signal")
                }
                TextButton(
                    onClick = onOpenEqExtension,
                    modifier = Modifier.testTag("now_playing_eq_ext_button")
                ) {
                    Text("EQ Ext")
                }
                TextButton(
                    onClick = { showAudioTracksDialog = true },
                    modifier = Modifier.testTag("now_playing_audio_tracks_button")
                ) {
                    Icon(AppIcons.Audiotrack, contentDescription = null, modifier = Modifier.size(17.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                        if (playback.availableAudioTracks.size > 1) {
                            "Tracks (${playback.availableAudioTracks.size})"
                        } else {
                            "Tracks"
                        }
                    )
                }
                TextButton(
                    onClick = {
                        when {
                            playback.abLoopStartMs == null -> onSetAbLoopA()
                            playback.abLoopEndMs == null -> onSetAbLoopB()
                            else -> onClearAbLoop()
                        }
                    },
                    modifier = Modifier.testTag("now_playing_ab_loop_button")
                ) {
                    Icon(
                        AppIcons.Loop,
                        contentDescription = null,
                        modifier = Modifier.size(17.dp),
                        tint = if (playback.abLoopStartMs != null) AmberGold else MaterialTheme.colorScheme.primary
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                        when {
                            playback.abLoopStartMs == null -> "A-B"
                            playback.abLoopEndMs == null -> "Set B"
                            else -> "Clear A-B"
                        }
                    )
                }
                if (playback.hasVideoTrack) {
                    TextButton(onClick = onToggleVideoMode) {
                        Icon(
                            if (playback.isVideoModeEnabled) AppIcons.Headphones else AppIcons.Videocam,
                            contentDescription = null,
                            modifier = Modifier.size(17.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(if (playback.isVideoModeEnabled) "Audio Only" else "Video")
                    }
                }
                TextButton(
                    onClick = { showSpeedDialog = true },
                    enabled = !signalPath.isBitPerfectActive
                ) {
                    Icon(AppIcons.Speed, contentDescription = null, modifier = Modifier.size(17.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                        if (signalPath.isBitPerfectActive) "1.0x"
                        else String.format(Locale.US, "%.2gx", playback.playbackSpeed)
                    )
                }
                TextButton(onClick = { showSleepDialog = true }) {
                    Icon(AppIcons.Timer, contentDescription = null, modifier = Modifier.size(17.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Sleep")
                }
                TextButton(onClick = { showInspectorSheet = true }) {
                    Icon(Icons.Rounded.Info, contentDescription = null, modifier = Modifier.size(17.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Info")
                }
            }
        }
        }
    }

    if (showSignalSheet) {
        AlertDialog(
            onDismissRequest = { showSignalSheet = false },
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            titleContentColor = MaterialTheme.colorScheme.onSurface,
            textContentColor = MaterialTheme.colorScheme.onSurface,
            title = {
                LockDialogMaxRefreshRate()
                Text("Live Audio Signal Path")
            },
            text = { SignalPathCard(signalPath = signalPath) },
            confirmButton = {
                TextButton(onClick = { showSignalSheet = false }) {
                    Text("Close")
                }
            }
        )
    }

    if (showInspectorSheet) {
        TrackInspectorDialog(
            track = track,
            onDismiss = { showInspectorSheet = false },
            onShare = { shareTrackIntent(context, track) },
            onDownload = { onDownloadTrack(track) },
            onDeleteDownload = { onDeleteDownload(uriKey) }
        )
    }

    if (showAudioTracksDialog) {
        AlertDialog(
            onDismissRequest = { showAudioTracksDialog = false },
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            titleContentColor = MaterialTheme.colorScheme.onSurface,
            textContentColor = MaterialTheme.colorScheme.onSurface,
            title = {
                LockDialogMaxRefreshRate()
                Text("Audio Stream Selector")
            },
            text = {
                if (playback.availableAudioTracks.isEmpty()) {
                    Text(
                        "Single default audio stream active (${track.formatLabel}). Multi-language MKV/MP4 audio tracks appear here automatically.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        playback.availableAudioTracks.forEach { option ->
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = if (option.isSelected) {
                                    MaterialTheme.colorScheme.primaryContainer
                                } else {
                                    MaterialTheme.colorScheme.surfaceVariant
                                },
                                contentColor = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        onSelectAudioTrack(option)
                                        showAudioTracksDialog = false
                                    }
                            ) {
                                Row(
                                    modifier = Modifier.padding(12.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = option.label,
                                            style = MaterialTheme.typography.titleSmall,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                        Text(
                                            text = buildString {
                                                append("${option.sampleRateHz / 1000.0} kHz")
                                                if (option.bitrateBps > 0) {
                                                    append(" • ${option.bitrateBps / 1000} kbps")
                                                }
                                            },
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    if (option.isSelected) {
                                        Icon(
                                            Icons.Rounded.Check,
                                            contentDescription = "Selected audio track",
                                            tint = MaterialTheme.colorScheme.primary
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showAudioTracksDialog = false }) { Text("Close") }
            }
        )
    }

    if (showQueueSheet) {
        AlertDialog(
            onDismissRequest = { showQueueSheet = false },
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            titleContentColor = MaterialTheme.colorScheme.onSurface,
            textContentColor = MaterialTheme.colorScheme.onSurface,
            title = {
                LockDialogMaxRefreshRate()
                Text("Playback Queue (${playback.queue.size})")
            },
            text = {
                val queueListState = rememberLazyListState()
                Lock120HzScrollEffect(queueListState)
                LazyColumn(
                    state = queueListState,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(320.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    itemsIndexed(
                        items = playback.queue,
                        key = { idx, qTrack -> "${idx}_${qTrack.id}_${qTrack.contentUri}" },
                        contentType = { _, _ -> "queue_track" }
                    ) { idx, qTrack ->
                        val isCurrent = idx == playback.currentIndex
                        val jumpClick = remember(idx, onJumpToQueueIndex) {
                            {
                                onJumpToQueueIndex(idx)
                                showQueueSheet = false
                            }
                        }
                        val removeClick = remember(idx, onRemoveFromQueue) {
                            { onRemoveFromQueue(idx) }
                        }
                        Surface(
                            shape = ui.innerShape,
                            color = if (isCurrent) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant,
                            contentColor = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable(onClick = jumpClick)
                        ) {
                            Row(
                                modifier = Modifier.padding(10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        qTrack.title,
                                        style = MaterialTheme.typography.titleSmall,
                                        color = if (isCurrent) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        "${qTrack.artist} • ${qTrack.specSummary}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                if (!isCurrent && playback.queue.size > 1) {
                                    IconButton(onClick = removeClick) {
                                        Icon(Icons.Rounded.Close, contentDescription = "Remove from queue", modifier = Modifier.size(18.dp))
                                    }
                                }
                            }
                        }
                    }
                }
            },
            dismissButton = {
                if (playback.queue.isNotEmpty()) {
                    TextButton(onClick = { showSaveQueueDialog = true }) {
                        Icon(AppIcons.Save, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Save as Playlist")
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showQueueSheet = false }) {
                    Text("Done")
                }
            }
        )
    }

    if (showSaveQueueDialog) {
        var playlistName by remember { mutableStateOf("USB Extension Queue") }
        AlertDialog(
            onDismissRequest = { showSaveQueueDialog = false },
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            titleContentColor = MaterialTheme.colorScheme.onSurface,
            textContentColor = MaterialTheme.colorScheme.onSurface,
            title = {
                LockDialogMaxRefreshRate()
                Text("Save Queue as Playlist")
            },
            text = {
                OutlinedTextField(
                    value = playlistName,
                    onValueChange = { playlistName = it },
                    label = { Text("Playlist name") },
                    singleLine = true
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        onSaveQueueAsPlaylist(playlistName)
                        showSaveQueueDialog = false
                        showQueueSheet = false
                    },
                    enabled = playlistName.isNotBlank()
                ) {
                    Text("Save")
                }
            },
            dismissButton = {
                TextButton(onClick = { showSaveQueueDialog = false }) { Text("Cancel") }
            }
        )
    }

    if (showSleepDialog) {
        AlertDialog(
            onDismissRequest = { showSleepDialog = false },
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            titleContentColor = MaterialTheme.colorScheme.onSurface,
            textContentColor = MaterialTheme.colorScheme.onSurface,
            title = {
                LockDialogMaxRefreshRate()
                Text("Sleep Timer")
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(null to "Off", 15 to "15 Minutes", 30 to "30 Minutes", 45 to "45 Minutes", 60 to "60 Minutes").forEach { (mins, label) ->
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant,
                            contentColor = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    onSetSleepTimer(mins)
                                    showSleepDialog = false
                                }
                        ) {
                            Text(
                                label,
                                modifier = Modifier.padding(14.dp),
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showSleepDialog = false }) { Text("Cancel") }
            }
        )
    }

    if (showSpeedDialog) {
        val safeSpeed = if (playback.playbackSpeed.isFinite()) {
            playback.playbackSpeed.coerceIn(0.25f, 4.0f)
        } else {
            1.0f
        }
        AlertDialog(
            onDismissRequest = { showSpeedDialog = false },
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            titleContentColor = MaterialTheme.colorScheme.onSurface,
            textContentColor = MaterialTheme.colorScheme.onSurface,
            title = {
                LockDialogMaxRefreshRate()
                Text("Playback Speed (0.25x – 4.0x)")
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = String.format(Locale.US, "Current Speed: %.2fx", safeSpeed),
                        style = MaterialTheme.typography.titleMedium,
                        color = PrecisionCyan
                    )
                    Slider(
                        value = safeSpeed,
                        onValueChange = { raw ->
                            if (raw.isFinite()) {
                                val snapped = ((raw * 20f).roundToInt() / 20f).coerceIn(0.25f, 4.0f)
                                onSetSpeed(snapped)
                            }
                        },
                        valueRange = 0.25f..4.0f
                    )
                    val speedChipColors = meldFilterChipColors(PrecisionCyan)
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        listOf(0.25f, 0.5f, 0.75f, 1.0f, 1.25f, 1.5f, 2.0f, 3.0f, 4.0f).forEach { spd ->
                            FilterChip(
                                selected = kotlin.math.abs(safeSpeed - spd) < 0.03f,
                                onClick = { onSetSpeed(spd) },
                                label = { Text("${spd}x") },
                                colors = speedChipColors
                            )
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showSpeedDialog = false }) { Text("Done") }
            }
        )
    }
    }
}

private fun applyVideoAspectTransform(
    textureView: TextureView,
    videoWidth: Int,
    videoHeight: Int,
    fillCrop: Boolean
) {
    val viewW = textureView.width.toFloat()
    val viewH = textureView.height.toFloat()
    if (viewW <= 0f || viewH <= 0f || videoWidth <= 0 || videoHeight <= 0) {
        textureView.setTransform(null)
        return
    }
    val viewRatio = viewW / viewH
    val videoRatio = videoWidth.toFloat() / videoHeight.toFloat()
    val scaleX: Float
    val scaleY: Float
    if (fillCrop) {
        if (videoRatio > viewRatio) {
            scaleX = videoRatio / viewRatio
            scaleY = 1f
        } else {
            scaleX = 1f
            scaleY = viewRatio / videoRatio
        }
    } else {
        if (videoRatio > viewRatio) {
            scaleX = 1f
            scaleY = viewRatio / videoRatio
        } else {
            scaleX = videoRatio / viewRatio
            scaleY = 1f
        }
    }
    val matrix = Matrix()
    matrix.setScale(scaleX, scaleY, viewW / 2f, viewH / 2f)
    textureView.setTransform(matrix)
}

