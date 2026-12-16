package com.example.ui.viewmodel

import android.app.Application
import android.content.ComponentName
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.TextureView
import androidx.annotation.OptIn
import androidx.core.net.toUri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.common.VideoSize
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.example.MeldAudioApp
import com.example.audio.MeldPlaybackService
import com.example.data.model.ActiveAudioSessionInfo
import com.example.data.model.ActiveOutputRoute
import com.example.data.model.AlbumGroup
import com.example.data.model.ArtistGroup
import com.example.data.model.AudioOutputEndpoint
import com.example.data.model.AudioTrackItem
import com.example.data.model.DacSettings
import com.example.data.model.DownloadStatus
import com.example.data.model.FolderGroup
import com.example.data.model.GlobalAudioEnhancerState
import com.example.data.model.GlobalDspPreset
import com.example.data.model.HalSystemDiagnostics
import com.example.data.model.LibraryTab
import com.example.data.model.MusicExtensionAppInfo
import com.example.data.model.OutputEndpointCategory
import com.example.data.model.PlaylistWithCount
import com.example.data.model.RepeatModeState
import com.example.data.model.RootlessJamesDspState
import com.example.data.model.SignalLabState
import com.example.data.model.SignalPathState
import androidx.compose.runtime.Immutable
import com.example.data.model.AnimationProfile
import com.example.data.model.MediaVisualQuality
import com.example.data.model.TargetBitDepth
import com.example.data.model.TargetSampleRate
import com.example.data.model.TestToneType
import com.example.data.model.UiAccentColor
import com.example.data.model.UiDesignStyle
import com.example.data.model.UiIconStyle
import com.example.data.model.UsbBufferPreset
import com.example.data.model.UsbDacHardwareInfo
import com.example.data.model.UsbHardwareVolumeState
import com.example.data.repository.DownloadProgressState
import com.example.data.repository.MusicLibraryRepository
import com.google.common.util.concurrent.ListenableFuture
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.Locale
import java.util.concurrent.atomic.AtomicInteger

@Immutable
data class AudioTrackOption(
    val groupIndex: Int,
    val trackIndex: Int,
    val label: String,
    val language: String,
    val codecs: String,
    val channelCount: Int,
    val sampleRateHz: Int,
    val bitrateBps: Int,
    val isSelected: Boolean
)

@Immutable
data class PlaybackUiState(
    val currentTrack: AudioTrackItem? = null,
    val queue: List<AudioTrackItem> = emptyList(),
    val currentIndex: Int = -1,
    val isPlaying: Boolean = false,
    val isBuffering: Boolean = false,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val shuffleEnabled: Boolean = false,
    val repeatMode: RepeatModeState = RepeatModeState.OFF,
    val playbackSpeed: Float = 1.0f,
    val sleepTimerRemainingSec: Int? = null,
    val availableAudioTracks: List<AudioTrackOption> = emptyList(),
    val hasVideoTrack: Boolean = false,
    val videoWidth: Int = 0,
    val videoHeight: Int = 0,
    val isVideoModeEnabled: Boolean = true,
    val isVideoZoomFill: Boolean = false,
    val abLoopStartMs: Long? = null,
    val abLoopEndMs: Long? = null,
    val resumedFromMs: Long? = null
)

@Immutable
data class ThemeSettingsState(
    val darkTheme: Boolean = true,
    val dynamicColor: Boolean = false,
    val uiDesignStyle: UiDesignStyle = UiDesignStyle.ONE_UI_9,
    val uiAccentColor: UiAccentColor = UiAccentColor.SAPPHIRE_BLUE,
    val uiIconStyle: UiIconStyle = UiIconStyle.ONE_UI_SQUIRCLE,
    val animationProfile: AnimationProfile = AnimationProfile.FLUID_120HZ,
    val dynamicPillEnabled: Boolean = true,
    val liquidGlassEffectsEnabled: Boolean = true,
    val oneUiViewingHeaderEnabled: Boolean = true,
    val performanceTurboEnabled: Boolean = true
)

private data class SignalAudioSettings(
    val bitPerfectMode: Boolean,
    val bypassDspInBitPerfect: Boolean,
    val targetSampleRate: TargetSampleRate,
    val targetBitDepth: TargetBitDepth,
    val allAppsUsbBridgeEnabled: Boolean,
    val auxHighQualityMode: Boolean
)

private fun DacSettings.toThemeSettings(): ThemeSettingsState = ThemeSettingsState(
    darkTheme = darkTheme,
    dynamicColor = dynamicColor,
    uiDesignStyle = uiDesignStyle,
    uiAccentColor = uiAccentColor,
    uiIconStyle = uiIconStyle,
    animationProfile = animationProfile,
    dynamicPillEnabled = dynamicPillEnabled,
    liquidGlassEffectsEnabled = liquidGlassEffectsEnabled,
    oneUiViewingHeaderEnabled = oneUiViewingHeaderEnabled,
    performanceTurboEnabled = performanceTurboEnabled
)

object VlcPlayerHelpers {
    const val MIN_SPEED = 0.25f
    const val MAX_SPEED = 4.0f

    fun clampPlaybackSpeed(speed: Float): Float =
        if (speed.isFinite()) speed.coerceIn(MIN_SPEED, MAX_SPEED) else 1.0f

    fun shouldLoopBackToStart(positionMs: Long, startMs: Long?, endMs: Long?): Boolean {
        if (startMs == null || endMs == null) return false
        if (endMs <= startMs + 400L) return false
        return positionMs >= endMs
    }
}

class MeldViewModel(application: Application) : AndroidViewModel(application) {

    companion object {
        const val MAX_CONTROLLER_QUEUE_ITEMS = 120
    }

    private val app = application as MeldAudioApp
    private val repo = app.libraryRepository
    private val downloadManager = app.downloadManager
    private val prefs = app.preferencesRepository
    private val usbDacManager = app.usbDacManager
    private val extensionBridgeManager = app.extensionBridgeManager
    private val toneGenerator = app.referenceToneGenerator

    private var controllerFuture: ListenableFuture<MediaController>? = null
    private var mediaController: MediaController? = null
    private val pendingActionsLock = Any()
    private val pendingControllerActions = ArrayDeque<(MediaController) -> Unit>()
    private var positionTickerJob: Job? = null
    private var sleepTimerJob: Job? = null
    private var libraryScanJob: Job? = null
    private var boundVideoTextureViewRef: java.lang.ref.WeakReference<TextureView>? = null
    private var lastSavedResumeAtMs: Long = 0L
    private val resumePositionsCache = java.util.concurrent.ConcurrentHashMap<String, Long>()

    private val _mediaStoreTracks = MutableStateFlow<List<AudioTrackItem>>(emptyList())
    private val _isScanning = MutableStateFlow(false)
    val isScanning: StateFlow<Boolean> = _isScanning.asStateFlow()

    val savedFolderTrees: StateFlow<List<String>> = prefs.savedFolderTreeUris
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private val _hasAudioPermission = MutableStateFlow(false)
    val hasAudioPermission: StateFlow<Boolean> = _hasAudioPermission.asStateFlow()

    private val _searchQuery = MutableStateFlow("")
    val searchQuery: StateFlow<String> = _searchQuery.asStateFlow()

    private val _selectedTab = MutableStateFlow(LibraryTab.TRACKS)
    val selectedTab: StateFlow<LibraryTab> = _selectedTab.asStateFlow()

    private val _rawPlaybackState = MutableStateFlow(PlaybackUiState())
    val playbackState: StateFlow<PlaybackUiState> = combine(
        _rawPlaybackState,
        repo.favoriteIdsFlow,
        repo.downloadedTracksFlow,
        downloadManager.downloadStates
    ) { raw, favIds, dlRows, dlStates ->
        if (raw.currentTrack == null && raw.queue.isEmpty()) return@combine raw
        val dlByUri = if (dlRows.isEmpty()) emptyMap() else dlRows.associateBy { it.uriString }
        fun enrich(track: AudioTrackItem): AudioTrackItem {
            val key = track.contentUri.toString()
            val dlRow = dlByUri[key]
            val dl = dlStates[key]
            val localPath = dlRow?.takeIf { it.status == "COMPLETED" && it.localFilePath.isNotBlank() }?.localFilePath
            val localFileReady = localPath != null
            val resolvedStatus = when {
                dl != null -> dl.status
                localFileReady -> DownloadStatus.COMPLETED
                else -> DownloadStatus.NONE
            }
            val newFav = favIds.contains(track.id)
            val newDl = localFileReady || resolvedStatus == DownloadStatus.COMPLETED
            val newPath = localPath ?: track.localFilePath
            val newProg = dl?.progress ?: if (localFileReady) 1f else 0f
            if (track.isFavorite == newFav &&
                track.isDownloaded == newDl &&
                track.localFilePath == newPath &&
                track.downloadStatus == resolvedStatus &&
                track.downloadProgress == newProg
            ) {
                return track
            }
            return track.copy(
                isFavorite = newFav,
                isDownloaded = newDl,
                localFilePath = newPath,
                downloadStatus = resolvedStatus,
                downloadProgress = newProg
            )
        }
        raw.copy(
            currentTrack = raw.currentTrack?.let(::enrich),
            queue = raw.queue.map(::enrich)
        )
    }.flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), PlaybackUiState())

    // Lightweight root-UI flows: do NOT emit on 180ms positionMs ticks
    val currentTrackSummary: StateFlow<AudioTrackItem?> = _rawPlaybackState
        .map { it.currentTrack }
        .distinctUntilChanged()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    val isActivelyPlaying: StateFlow<Boolean> = _rawPlaybackState
        .map { it.isPlaying }
        .distinctUntilChanged()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), false)

    val playbackError: StateFlow<String?> = app.playbackError.asStateFlow()
    val isThermalThrottled: StateFlow<Boolean> = app.isThermalThrottled.asStateFlow()

    val downloadStates: StateFlow<Map<String, DownloadProgressState>> = downloadManager.downloadStates
    val downloadEvent: SharedFlow<String> = downloadManager.events
    val totalDownloadedBytes: StateFlow<Long> = repo.totalDownloadedBytesFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 0L)

    private val _syncActions = MutableSharedFlow<MeldSyncAction>(extraBufferCapacity = 32)
    val syncActions: SharedFlow<MeldSyncAction> = _syncActions.asSharedFlow()

    private val dacWriteLock = Any()
    private val _persistedDacSettings = MutableStateFlow(DacSettings())
    private val _optimisticDacSettings = MutableStateFlow<DacSettings?>(null)
    private val dacWriteQueue = Channel<(DacSettings) -> DacSettings>(Channel.UNLIMITED)
    private val pendingDacWriteCount = AtomicInteger(0)

    val dacSettings: StateFlow<DacSettings> = combine(
        _persistedDacSettings,
        _optimisticDacSettings
    ) { persisted, optimistic ->
        optimistic ?: persisted
    }.stateIn(viewModelScope, SharingStarted.Eagerly, DacSettings())

    val themeSettings: StateFlow<ThemeSettingsState> = dacSettings
        .map { it.toThemeSettings() }
        .distinctUntilChanged()
        .stateIn(viewModelScope, SharingStarted.Eagerly, ThemeSettingsState())

    val backgroundServiceEnabled: StateFlow<Boolean> = dacSettings
        .map { it.backgroundServiceEnabled }
        .distinctUntilChanged()
        .stateIn(viewModelScope, SharingStarted.Eagerly, true)

    val mediaVisualQuality: StateFlow<MediaVisualQuality> = dacSettings
        .map { it.mediaVisualQuality }
        .distinctUntilChanged()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), MediaVisualQuality.FULL_HD_1080P)

    val outputEndpoints: StateFlow<List<AudioOutputEndpoint>> = usbDacManager.outputEndpoints
    val usbHardwareDevices: StateFlow<List<UsbDacHardwareInfo>> = usbDacManager.usbHardwareDevices
    val activeBitPerfectStatus: StateFlow<String> = usbDacManager.activeBitPerfectStatus
    val usbEventLog: StateFlow<String> = usbDacManager.lastEventLog
    val usbDetectionStatus = usbDacManager.detectionServiceStatus
    val activeOutputRoute: StateFlow<ActiveOutputRoute> = usbDacManager.activeOutputRoute
    val signalLabState: StateFlow<SignalLabState> = toneGenerator.state

    val rootlessDspState: StateFlow<RootlessJamesDspState> = extensionBridgeManager.rootlessState
    val discoveredMusicApps: StateFlow<List<MusicExtensionAppInfo>> = extensionBridgeManager.discoveredMusicApps
    val activeAudioSessions: StateFlow<List<ActiveAudioSessionInfo>> = extensionBridgeManager.activeAudioSessions
    val globalEnhancerState: StateFlow<GlobalAudioEnhancerState> = app.globalAudioEnhancerManager.state
    val usbHardwareVolume: StateFlow<UsbHardwareVolumeState> = usbDacManager.usbHardwareVolume
    val halDiagnostics: StateFlow<HalSystemDiagnostics> = usbDacManager.halDiagnostics

    val canOpenSystemEffects: Boolean by lazy { extensionBridgeManager.canOpenSystemAudioEffectsPanel() }
    val canOpenSystemSoundSettings: Boolean by lazy { extensionBridgeManager.canOpenSystemSoundSettings() }
    val canOpenDeveloperUsbSettings: Boolean by lazy { extensionBridgeManager.canOpenDeveloperUsbSettings() }

    val playlists: StateFlow<List<PlaylistWithCount>> = repo.playlistsFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private val localDeviceTracksFlow = combine(
        _mediaStoreTracks,
        repo.cachedLocalMusicFilesFlow
    ) { scanned, cached ->
        scanned.ifEmpty { cached }
    }

    val allTracks: StateFlow<List<AudioTrackItem>> = combine(
        combine(localDeviceTracksFlow, repo.savedTracksFlow, repo.importedTracksFlow) { scanned, saved, imported ->
            Triple(scanned, saved, imported)
        },
        combine(repo.downloadedTracksFlow, downloadManager.downloadStates, repo.favoriteIdsFlow) { dlRows, dlStates, favIds ->
            Triple(dlRows, dlStates, favIds)
        }
    ) { (scanned, saved, imported), (dlRows, dlStates, favIds) ->
        val dlByUri = dlRows.associateBy { it.uriString }
        val byUri = LinkedHashMap<String, AudioTrackItem>()

        fun putOrMerge(item: AudioTrackItem) {
            val key = item.contentUri.toString()
            val prev = byUri[key]
            if (prev == null) {
                byUri[key] = item
            } else {
                byUri[key] = prev.copy(
                    title = prev.title.ifBlank { item.title },
                    artist = prev.artist.ifBlank { item.artist },
                    album = prev.album.ifBlank { item.album },
                    albumArtUri = prev.albumArtUri ?: item.albumArtUri,
                    durationMs = prev.durationMs.takeIf { it > 0L } ?: item.durationMs,
                    sampleRateHz = prev.sampleRateHz.takeIf { it > 0 } ?: item.sampleRateHz,
                    bitDepth = prev.bitDepth.takeIf { it > 0 } ?: item.bitDepth,
                    bitrateKbps = prev.bitrateKbps.takeIf { it > 0 } ?: item.bitrateKbps,
                    fileSizeBytes = prev.fileSizeBytes.takeIf { it > 0L } ?: item.fileSizeBytes,
                    isFavorite = prev.isFavorite || item.isFavorite,
                    isDownloaded = prev.isDownloaded || item.isDownloaded,
                    isUploaded = prev.isUploaded || item.isUploaded,
                    localFilePath = prev.localFilePath ?: item.localFilePath,
                    streamSourceLabel = prev.streamSourceLabel ?: item.streamSourceLabel
                )
            }
        }

        // Order: Imported uploads -> Saved library -> Downloaded -> Scanned MediaStore
        imported.forEach { putOrMerge(it) }
        saved.forEach { putOrMerge(it) }
        dlRows.forEach { dl ->
            val isReady = dl.status == "COMPLETED" && dl.localFilePath.isNotBlank()
            putOrMerge(
                AudioTrackItem(
                    id = dl.trackId,
                    contentUri = dl.uriString.toUri(),
                    title = dl.title,
                    artist = dl.artist,
                    album = dl.album,
                    albumId = 0L,
                    albumArtUri = dl.albumArtUriString?.takeIf { it.isNotBlank() }?.toUri(),
                    folderPath = "USB Extension Downloads",
                    folderName = "Downloads",
                    durationMs = dl.durationMs,
                    mimeType = dl.mimeType,
                    formatLabel = dl.formatLabel,
                    sampleRateHz = dl.sampleRateHz,
                    bitDepth = dl.bitDepth,
                    bitrateKbps = dl.bitrateKbps,
                    channels = dl.channels,
                    fileSizeBytes = dl.fileSizeBytes,
                    dateAddedSec = dl.downloadedAt / 1000L,
                    isFavorite = favIds.contains(dl.trackId),
                    isRemoteStream = true,
                    streamSourceLabel = "OFFLINE",
                    isDownloaded = isReady,
                    localFilePath = if (isReady) dl.localFilePath else null,
                    downloadStatus = if (isReady) DownloadStatus.COMPLETED else DownloadStatus.NONE,
                    downloadProgress = if (isReady) 1f else 0f
                )
            )
        }
        scanned.forEach { putOrMerge(it) }

        byUri.values.map { item ->
            val key = item.contentUri.toString()
            val dlRow = dlByUri[key]
            val dlProgress = dlStates[key]
            val localPath = dlRow?.takeIf { it.status == "COMPLETED" && it.localFilePath.isNotBlank() }?.localFilePath
            val localFileReady = localPath != null
            val resolvedStatus = when {
                dlProgress != null -> dlProgress.status
                localFileReady -> DownloadStatus.COMPLETED
                else -> DownloadStatus.NONE
            }
            item.copy(
                isFavorite = item.isFavorite || favIds.contains(item.id),
                isDownloaded = localFileReady || resolvedStatus == DownloadStatus.COMPLETED,
                localFilePath = localPath ?: item.localFilePath,
                downloadStatus = resolvedStatus,
                downloadProgress = dlProgress?.progress ?: if (localFileReady) 1f else 0f
            )
        }
    }.flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val filteredTracks: StateFlow<List<AudioTrackItem>> = combine(
        combine(allTracks, repo.savedTracksFlow) { tracks, savedTracks ->
            tracks to savedTracks.filter { it.isDownloaded }.map { it.contentUri.toString() }.toSet()
        },
        _searchQuery,
        _selectedTab
    ) { (tracks, savedDownloadedUris), query, tab ->
        val q = query.trim().lowercase()
        val base = when (tab) {
            LibraryTab.LIKED -> tracks.filter { it.isFavorite }
            LibraryTab.DOWNLOADS -> tracks.filter {
                it.isDownloaded ||
                    savedDownloadedUris.contains(it.contentUri.toString()) ||
                    it.downloadStatus == DownloadStatus.QUEUED ||
                    it.downloadStatus == DownloadStatus.DOWNLOADING ||
                    it.downloadStatus == DownloadStatus.FAILED ||
                    it.downloadStatus == DownloadStatus.COMPLETED ||
                    it.folderName.equals("Download", ignoreCase = true) ||
                    it.folderName.equals("Downloads", ignoreCase = true) ||
                    it.folderPath.contains("/Download", ignoreCase = true) ||
                    it.folderPath.startsWith("Download", ignoreCase = true) ||
                    (it.localFilePath?.contains("/Download", ignoreCase = true) == true) ||
                    it.artist.equals("Downloaded Storage", ignoreCase = true)
            }
            LibraryTab.UPLOADED -> tracks.filter { it.isUploaded }
            else -> tracks
        }
        if (q.isBlank()) base else base.filter {
            it.title.lowercase().contains(q) ||
                it.artist.lowercase().contains(q) ||
                it.album.lowercase().contains(q) ||
                it.formatLabel.lowercase().contains(q)
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val albums: StateFlow<List<AlbumGroup>> = combine(
        allTracks,
        repo.savedAlbumsFlow,
        _searchQuery
    ) { tracks, savedAlbums, query ->
        val q = query.trim().lowercase()
        val savedKeys = savedAlbums.map { it.albumKey }.toSet()
        val grouped = tracks.groupBy { MusicLibraryRepository.albumKey(it.album, it.artist) }
        val result = grouped.map { (key, group) ->
            val first = group.first()
            AlbumGroup(
                id = first.albumId,
                title = first.album,
                artist = first.artist,
                artUri = group.firstNotNullOfOrNull { it.albumArtUri },
                trackCount = group.size,
                totalDurationMs = group.sumOf { it.durationMs },
                hasHiRes = group.any { it.isHiRes },
                isSaved = savedKeys.contains(key)
            )
        }.toMutableList()

        savedAlbums.forEach { saved ->
            if (!grouped.containsKey(saved.albumKey)) {
                result.add(
                    AlbumGroup(
                        id = MusicLibraryRepository.stableTrackIdForUri(saved.albumKey),
                        title = saved.title,
                        artist = saved.artist,
                        artUri = saved.artUriString?.takeIf { it.isNotBlank() }?.toUri(),
                        trackCount = saved.trackCount,
                        totalDurationMs = saved.totalDurationMs,
                        hasHiRes = saved.hasHiRes,
                        isSaved = true
                    )
                )
            }
        }

        result
            .filter { q.isBlank() || it.title.lowercase().contains(q) || it.artist.lowercase().contains(q) }
            .sortedWith(compareByDescending<AlbumGroup> { it.isSaved }.thenBy { it.title.lowercase() })
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val artists: StateFlow<List<ArtistGroup>> = allTracks.combine(_searchQuery) { tracks, query ->
        val q = query.trim().lowercase()
        tracks.groupBy { it.artist }
            .map { (name, group) ->
                ArtistGroup(
                    name = name,
                    trackCount = group.size,
                    albumCount = group.map { it.album }.distinct().size
                )
            }
            .filter { q.isBlank() || it.name.lowercase().contains(q) }
            .sortedBy { it.name.lowercase() }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val folders: StateFlow<List<FolderGroup>> = allTracks.combine(_searchQuery) { tracks, query ->
        val q = query.trim().lowercase()
        tracks.groupBy { it.folderPath }
            .map { (path, group) ->
                FolderGroup(
                    path = path,
                    name = group.first().folderName,
                    trackCount = group.size,
                    hasHiRes = group.any { it.isHiRes }
                )
            }
            .filter { q.isBlank() || it.name.lowercase().contains(q) || it.path.lowercase().contains(q) }
            .sortedBy { it.name.lowercase() }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val playlistTrackMap: StateFlow<Map<Long, List<AudioTrackItem>>> = combine(
        repo.allPlaylistRefsFlow,
        allTracks
    ) { refs, localTracks ->
        val byId = localTracks.associateBy { it.id }
        refs.groupBy { it.playlistId }
            .mapValues { (_, list) ->
                list.sortedBy { it.position }.mapNotNull { byId[it.trackId] }
            }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyMap())

    val signalPathState: StateFlow<SignalPathState> = combine(
        playbackState.map { it.currentTrack }.distinctUntilChanged(),
        dacSettings.map {
            SignalAudioSettings(
                bitPerfectMode = it.bitPerfectMode,
                bypassDspInBitPerfect = it.bypassDspInBitPerfect,
                targetSampleRate = it.targetSampleRate,
                targetBitDepth = it.targetBitDepth,
                allAppsUsbBridgeEnabled = it.allAppsUsbBridgeEnabled,
                auxHighQualityMode = it.auxHighQualityMode
            )
        }.distinctUntilChanged(),
        rootlessDspState,
        outputEndpoints,
        combine(
            usbHardwareDevices,
            app.liveDecodedFormat,
            app.liveHiResOutput
        ) { u, d, h -> Triple(u, d, h) }
    ) { track, dac, rootless, endpoints, (usbDevices, decoded, hiResOut) ->
        val activeEndpoint = endpoints.firstOrNull { it.isSelected } ?: endpoints.firstOrNull()
        val anyClaimed = usbDevices.any { it.isExclusiveClaimed }
        val bypassDsp = dac.bitPerfectMode && dac.bypassDspInBitPerfect
        val sourceRate = decoded.sampleRateHz.takeIf { it > 0 }
            ?: track?.sampleRateHz?.takeIf { it > 0 }
            ?: 44100
        val sourceBits = decoded.bitDepth.takeIf { it > 0 }
            ?: track?.bitDepth?.takeIf { it > 0 }
            ?: 16
        val negotiatedRate = when {
            hiResOut.isActive && hiResOut.outputSampleRateHz > 0 -> hiResOut.outputSampleRateHz
            dac.bitPerfectMode && activeEndpoint != null && activeEndpoint.bitPerfectMixerRates.isNotEmpty() -> {
                if (dac.targetSampleRate.hz > 0 && activeEndpoint.bitPerfectMixerRates.contains(dac.targetSampleRate.hz)) {
                    dac.targetSampleRate.hz
                } else if (activeEndpoint.bitPerfectMixerRates.contains(sourceRate)) {
                    sourceRate
                } else {
                    activeEndpoint.bitPerfectMixerRates.maxOrNull() ?: sourceRate
                }
            }
            dac.targetSampleRate.hz > 0 -> {
                val hwCap = if (dac.bitPerfectMode && activeEndpoint != null && activeEndpoint.maxSupportedSampleRateHz > 0) {
                    activeEndpoint.maxSupportedSampleRateHz
                } else {
                    384000
                }
                dac.targetSampleRate.hz.coerceIn(48000, hwCap.coerceAtLeast(48000))
            }
            else -> sourceRate
        }
        val bitDepthLabel = when {
            hiResOut.isActive && hiResOut.outputBitDepthBits > 0 -> when (hiResOut.outputBitDepthBits) {
                33 -> "32-bit Float"
                else -> "${hiResOut.outputBitDepthBits}-bit PCM"
            }
            dac.bitPerfectMode && dac.targetBitDepth.bits == 0 -> "$sourceBits-bit Native"
            else -> dac.targetBitDepth.label
        }

        val rateKhzLabel = if (negotiatedRate % 1000 == 0) {
            "${negotiatedRate / 1000} kHz"
        } else {
            String.format(Locale.US, "%.1f kHz", negotiatedRate / 1000.0)
        }

        val dspLabel = when {
            bypassDsp && (!hiResOut.isActive || hiResOut.isBypassed) -> "BYPASSED (Bit-Perfect USB Direct)"
            hiResOut.isActive && hiResOut.isResampling ->
                "64-bit Windowed-Sinc FIR -> $rateKhzLabel ($bitDepthLabel)"
            rootless.isInstalled && rootless.activeAudioSessionId > 0 ->
                "RootlessJamesDSP External Bridge (Session #${rootless.activeAudioSessionId})"
            rootless.isInstalled -> "RootlessJamesDSP External Bridge Ready"
            else -> "64-bit Hi-Res DSP + Shared Audio HAL"
        }

        SignalPathState(
            sourceFormat = track?.formatLabel ?: "STANDBY",
            sourceSampleRateHz = if (track != null) sourceRate else 0,
            sourceBitDepth = if (track != null) sourceBits else 0,
            decoderName = when {
                track == null -> "Media3 Lossless"
                track.isDownloaded -> "Media3 Offline File (${track.formatLabel})"
                else -> "Media3 ExoPlayer (${track.formatLabel})"
            },
            dspStageLabel = dspLabel,
            isDspBypassed = bypassDsp && (!hiResOut.isActive || hiResOut.isBypassed),
            activeTransport = when {
                anyClaimed && dac.allAppsUsbBridgeEnabled -> "USB DAC Claimed + Shared System HAL"
                anyClaimed -> "USB Host Exclusive Driver Lock"
                dac.bitPerfectMode && activeEndpoint?.supportsBitPerfectMixer == true -> "Android 14+ Bit-Perfect USB HAL"
                activeEndpoint?.category == OutputEndpointCategory.AUX_WIRED && dac.auxHighQualityMode -> "Hi-Res Aux Direct Path"
                else -> "Android Audio HAL"
            },
            isBitPerfectActive = dac.bitPerfectMode,
            isExclusiveUsbClaimed = anyClaimed,
            outputDeviceName = activeEndpoint?.productName ?: "System Output",
            outputCategory = activeEndpoint?.category ?: OutputEndpointCategory.SPEAKER,
            negotiatedSampleRateHz = negotiatedRate,
            negotiatedBitDepthLabel = bitDepthLabel
        )
    }.flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), SignalPathState())

    init {
        connectToService()
        extensionBridgeManager.refreshExtensionEcosystemAsync()
        viewModelScope.launch(Dispatchers.IO) {
            prefs.dacSettings.collect { persisted ->
                synchronized(dacWriteLock) {
                    if (_persistedDacSettings.value != persisted) {
                        _persistedDacSettings.value = persisted
                    }
                }
            }
        }
        viewModelScope.launch(Dispatchers.IO) {
            for (first in dacWriteQueue) {
                // Coalesce rapid setting taps into a single DataStore disk write while UI updates synchronously
                delay(35L)
                val batch = ArrayList<(DacSettings) -> DacSettings>(4).apply { add(first) }
                while (true) {
                    val next = dacWriteQueue.tryReceive().getOrNull() ?: break
                    batch.add(next)
                }
                val committed = runCatching {
                    prefs.updateDacSettings { cur ->
                        batch.fold(cur) { acc, fn -> fn(acc) }
                    }
                }.getOrNull()
                synchronized(dacWriteLock) {
                    if (committed != null) {
                        _persistedDacSettings.value = committed
                    }
                    if (pendingDacWriteCount.addAndGet(-batch.size) <= 0) {
                        pendingDacWriteCount.set(0)
                        _optimisticDacSettings.value = null
                    }
                }
            }
        }
        viewModelScope.launch {
            runCatching {
                val snapshot = prefs.getAllPlaybackPositionsSnapshot()
                resumePositionsCache.putAll(snapshot)
            }
        }
        viewModelScope.launch {
            var previouslyCompleted = emptySet<String>()
            downloadManager.downloadStates.collect { map ->
                val newlyCompleted = map.filterValues { it.status == DownloadStatus.COMPLETED }.keys - previouslyCompleted
                newlyCompleted.forEach { uriKey ->
                    _syncActions.tryEmit(MeldSyncAction.PushTrack(uriKey))
                }
                previouslyCompleted = map.filterValues { it.status == DownloadStatus.COMPLETED }.keys
            }
        }
    }

    fun clearPlaybackError() {
        app.playbackError.value = null
    }

    fun downloadTrack(track: AudioTrackItem) {
        downloadManager.enqueueDownload(track)
    }

    fun downloadTracks(tracks: List<AudioTrackItem>) {
        downloadManager.enqueueBatch(tracks)
    }

    fun cancelDownload(uriString: String) {
        downloadManager.cancelDownload(uriString)
    }

    fun deleteDownload(uriString: String) {
        viewModelScope.launch {
            downloadManager.deleteDownload(uriString)
            _syncActions.tryEmit(MeldSyncAction.PushTrack(uriString))
        }
    }

    fun clearFailedDownloads() {
        viewModelScope.launch {
            downloadManager.clearFailed()
        }
    }

    fun setAudioPermissionGranted(granted: Boolean) {
        val wasGranted = _hasAudioPermission.value
        _hasAudioPermission.value = granted
        if (granted) {
            if (!wasGranted || _mediaStoreTracks.value.isEmpty()) {
                scanDeviceLibrary()
            }
        } else {
            viewModelScope.launch {
                runCatching { repo.cleanupMissingFileTrackRecords() }
            }
        }
    }

    fun scanDeviceLibrary() {
        libraryScanJob?.cancel()
        libraryScanJob = viewModelScope.launch {
            _isScanning.value = true
            try {
                val treeUris = prefs.savedFolderTreeUris.first()
                val scanned = repo.scanDeviceMediaStore(treeUris)
                _mediaStoreTracks.value = scanned
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Throwable) {
                app.playbackError.value = t.localizedMessage ?: "Library scan failed"
            } finally {
                _isScanning.value = false
            }
        }
    }

    fun addScannedFolderTree(treeUri: Uri) {
        viewModelScope.launch {
            runCatching {
                getApplication<Application>().contentResolver.takePersistableUriPermission(
                    treeUri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            }
            prefs.addSavedFolderTreeUri(treeUri.toString())
            scanDeviceLibrary()
        }
    }

    fun importAudioFiles(uris: List<Uri>) {
        if (uris.isEmpty()) return
        viewModelScope.launch {
            _isScanning.value = true
            try {
                val uploaded = repo.importAudioUris(uris)
                if (uploaded.isEmpty()) {
                    app.playbackError.value = "Could not import selected file(s) from storage."
                } else {
                    uploaded.forEach { item ->
                        _syncActions.tryEmit(MeldSyncAction.PushTrack(item.contentUri.toString()))
                    }
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Throwable) {
                app.playbackError.value = t.localizedMessage ?: "Failed to import audio files"
            } finally {
                _isScanning.value = false
            }
        }
    }

    fun handleIncomingAudioUri(uri: Uri) {
        viewModelScope.launch {
            val existing = allTracks.value.firstOrNull { it.contentUri == uri }
            if (existing != null) {
                playTrack(existing, listOf(existing))
                return@launch
            }
            val direct = runCatching { repo.buildDirectTrackForUri(uri) }.getOrNull()
            if (direct != null) {
                playTrack(direct, listOf(direct))
                return@launch
            }
            val imported = runCatching { repo.importAudioUris(listOf(uri)) }.getOrDefault(emptyList())
            val first = imported.firstOrNull()
            if (first != null) {
                _syncActions.tryEmit(MeldSyncAction.PushTrack(first.contentUri.toString()))
                playTrack(first, listOf(first))
            } else {
                app.playbackError.value = "Unable to open audio URI from external app."
            }
        }
    }

    fun playExternalFiles(uris: List<Uri>) {
        if (uris.isEmpty()) return
        viewModelScope.launch {
            val tracks = uris.mapNotNull { uri ->
                runCatching { repo.buildDirectTrackForUri(uri) }.getOrNull()
            }
            if (tracks.isNotEmpty()) {
                playTrack(tracks.first(), tracks)
            } else {
                app.playbackError.value = "Unable to open selected media file(s)."
            }
        }
    }

    fun removeUploadedTrack(track: AudioTrackItem) {
        viewModelScope.launch {
            runCatching {
                repo.removeUploadedTrack(track.contentUri.toString())
                _syncActions.tryEmit(MeldSyncAction.FullSync)
            }
        }
    }

    fun updateSearchQuery(q: String) {
        _searchQuery.value = q
    }

    fun selectTab(tab: LibraryTab) {
        _selectedTab.value = tab
    }

    fun toggleFavorite(track: AudioTrackItem) {
        viewModelScope.launch {
            try {
                repo.toggleFavorite(track)
                _syncActions.tryEmit(MeldSyncAction.PushTrack(track.contentUri.toString()))
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Throwable) {
                app.playbackError.value = t.localizedMessage ?: "Failed to update favorites"
            }
        }
    }

    fun toggleSaveAlbum(album: AlbumGroup) {
        viewModelScope.launch {
            try {
                val matchingTracks = allTracks.value.filter {
                    it.album == album.title && it.artist == album.artist
                }
                val nowSaved = repo.toggleSaveAlbum(album, matchingTracks)
                val key = MusicLibraryRepository.albumKey(album.title, album.artist)
                if (nowSaved) {
                    _syncActions.tryEmit(MeldSyncAction.UpsertAlbum(key))
                    matchingTracks.forEach { _syncActions.tryEmit(MeldSyncAction.PushTrack(it.contentUri.toString())) }
                } else {
                    _syncActions.tryEmit(MeldSyncAction.DeleteAlbum(key))
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Throwable) {
                app.playbackError.value = t.localizedMessage ?: "Failed to update saved album"
            }
        }
    }

    fun playAlbum(album: AlbumGroup, shuffle: Boolean = false) {
        val tracks = allTracks.value.filter {
            it.album == album.title && it.artist == album.artist
        }
        if (tracks.isEmpty()) return
        val queue = if (shuffle) tracks.shuffled() else tracks
        playTrack(queue.first(), queue)
    }

    fun downloadAlbum(album: AlbumGroup) {
        val tracks = allTracks.value.filter {
            it.album == album.title && it.artist == album.artist
        }
        downloadTracks(tracks)
    }

    fun downloadPlaylist(playlistId: Long) {
        val tracks = playlistTrackMap.value[playlistId].orEmpty()
        downloadTracks(tracks)
    }

    fun createPlaylist(name: String) {
        if (name.isBlank()) return
        viewModelScope.launch {
            try {
                val id = repo.createPlaylist(name)
                _syncActions.tryEmit(MeldSyncAction.UpsertPlaylist(id))
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Throwable) {
                app.playbackError.value = t.localizedMessage ?: "Failed to create playlist"
            }
        }
    }

    fun deletePlaylist(playlistId: Long) {
        viewModelScope.launch {
            try {
                val name = playlists.value.firstOrNull { it.id == playlistId }?.name
                repo.deletePlaylist(playlistId)
                if (!name.isNullOrBlank()) {
                    _syncActions.tryEmit(MeldSyncAction.DeletePlaylist(name))
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Throwable) {
                app.playbackError.value = t.localizedMessage ?: "Failed to delete playlist"
            }
        }
    }

    fun addTrackToPlaylist(playlistId: Long, track: AudioTrackItem) {
        viewModelScope.launch {
            try {
                repo.addTrackToPlaylist(playlistId, track)
                _syncActions.tryEmit(MeldSyncAction.PushTrack(track.contentUri.toString()))
                _syncActions.tryEmit(MeldSyncAction.UpsertPlaylist(playlistId))
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Throwable) {
                app.playbackError.value = t.localizedMessage ?: "Failed to add track to playlist"
            }
        }
    }

    fun removeTrackFromPlaylist(playlistId: Long, trackId: Long) {
        viewModelScope.launch {
            try {
                repo.removeTrackFromPlaylist(playlistId, trackId)
                _syncActions.tryEmit(MeldSyncAction.UpsertPlaylist(playlistId))
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Throwable) {
                app.playbackError.value = t.localizedMessage ?: "Failed to remove track from playlist"
            }
        }
    }

    fun saveQueueAsPlaylist(name: String) {
        val queue = _rawPlaybackState.value.queue
        if (queue.isEmpty() || name.isBlank()) return
        viewModelScope.launch {
            try {
                val playlistId = repo.saveQueueAsPlaylist(name, queue)
                queue.forEach { _syncActions.tryEmit(MeldSyncAction.PushTrack(it.contentUri.toString())) }
                _syncActions.tryEmit(MeldSyncAction.UpsertPlaylist(playlistId))
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Throwable) {
                app.playbackError.value = t.localizedMessage ?: "Failed to save queue as playlist"
            }
        }
    }

    private fun withController(action: (MediaController) -> Unit) {
        val controller = mediaController
        if (controller != null) {
            runCatching { action(controller) }
        } else {
            synchronized(pendingActionsLock) {
                val c2 = mediaController
                if (c2 != null) {
                    runCatching { action(c2) }
                } else {
                    pendingControllerActions.addLast(action)
                }
            }
        }
    }

    fun playTrack(track: AudioTrackItem, contextQueue: List<AudioTrackItem>) {
        persistCurrentTrackPosition()
        val fullQueue = contextQueue.ifEmpty { listOf(track) }
        val rawIndex = fullQueue.indexOfFirst { it.contentUri == track.contentUri }.coerceAtLeast(0)

        val (queue, startIndex) = if (fullQueue.size > MAX_CONTROLLER_QUEUE_ITEMS) {
            val windowStart = (rawIndex - 40).coerceIn(0, fullQueue.size - MAX_CONTROLLER_QUEUE_ITEMS)
            val windowEnd = (windowStart + MAX_CONTROLLER_QUEUE_ITEMS).coerceAtMost(fullQueue.size)
            val sliced = fullQueue.subList(windowStart, windowEnd).toList()
            sliced to (rawIndex - windowStart).coerceIn(0, sliced.lastIndex)
        } else {
            fullQueue to rawIndex
        }

        app.playbackError.value = null

        val targetUriKey = queue[startIndex].contentUri.toString()
        val savedResume = resumePositionsCache[targetUriKey] ?: 0L
        val validResume = if (
            savedResume >= 4_000L &&
            (queue[startIndex].durationMs <= 0L || savedResume < queue[startIndex].durationMs - 4_000L)
        ) {
            savedResume
        } else {
            0L
        }

        _rawPlaybackState.value = _rawPlaybackState.value.copy(
            queue = queue,
            currentIndex = startIndex,
            currentTrack = queue[startIndex],
            isPlaying = true,
            isBuffering = track.isRemoteStream && !track.isDownloaded,
            durationMs = queue[startIndex].durationMs,
            positionMs = validResume,
            availableAudioTracks = emptyList(),
            hasVideoTrack = false,
            videoWidth = 0,
            videoHeight = 0,
            abLoopStartMs = null,
            abLoopEndMs = null,
            resumedFromMs = validResume.takeIf { it > 0L }
        )

        withController { controller ->
            val mediaItems = queue.map { toMediaItem(it) }
            try {
                controller.setMediaItems(mediaItems, startIndex, validResume)
                controller.prepare()
                controller.play()
            } catch (_: Throwable) {
                runCatching {
                    _rawPlaybackState.value = _rawPlaybackState.value.copy(
                        queue = listOf(track),
                        currentIndex = 0,
                        currentTrack = track
                    )
                    controller.setMediaItem(toMediaItem(track), validResume)
                    controller.prepare()
                    controller.play()
                }
            }
        }
    }

    fun playNext(track: AudioTrackItem) {
        val currentQueue = _rawPlaybackState.value.queue.toMutableList()
        if (currentQueue.isEmpty()) {
            playTrack(track, listOf(track))
            return
        }
        val insertIdx = (_rawPlaybackState.value.currentIndex + 1).coerceIn(0, currentQueue.size)
        currentQueue.add(insertIdx, track)
        _rawPlaybackState.value = _rawPlaybackState.value.copy(queue = currentQueue)
        withController { controller ->
            val safeIdx = insertIdx.coerceIn(0, controller.mediaItemCount)
            controller.addMediaItem(safeIdx, toMediaItem(track))
        }
    }

    fun addToQueue(track: AudioTrackItem) {
        val currentQueue = _rawPlaybackState.value.queue.toMutableList()
        if (currentQueue.isEmpty()) {
            playTrack(track, listOf(track))
            return
        }
        currentQueue.add(track)
        _rawPlaybackState.value = _rawPlaybackState.value.copy(queue = currentQueue)
        withController { controller ->
            controller.addMediaItem(toMediaItem(track))
        }
    }

    fun jumpToQueueIndex(index: Int) {
        if (index in _rawPlaybackState.value.queue.indices) {
            withController { controller ->
                if (index in 0 until controller.mediaItemCount) {
                    controller.seekToDefaultPosition(index)
                    controller.play()
                }
            }
        }
    }

    fun removeFromQueue(index: Int) {
        val currentQueue = _rawPlaybackState.value.queue.toMutableList()
        if (index in currentQueue.indices && currentQueue.size > 1) {
            currentQueue.removeAt(index)
            withController { controller ->
                if (index in 0 until controller.mediaItemCount && controller.mediaItemCount > 1) {
                    controller.removeMediaItem(index)
                }
                val newIdx = controller.currentMediaItemIndex.coerceIn(0, currentQueue.lastIndex)
                _rawPlaybackState.value = _rawPlaybackState.value.copy(
                    queue = currentQueue,
                    currentIndex = newIdx,
                    currentTrack = currentQueue.getOrNull(newIdx)
                )
            }
        }
    }

    fun togglePlayPause() {
        withController { controller ->
            if (controller.isPlaying) {
                controller.pause()
            } else {
                if (controller.playbackState == Player.STATE_IDLE && controller.mediaItemCount > 0) {
                    controller.prepare()
                }
                if (controller.mediaItemCount > 0) {
                    controller.play()
                }
            }
        }
    }

    fun skipNext() {
        withController { controller ->
            if (controller.hasNextMediaItem()) {
                controller.seekToNextMediaItem()
            }
        }
    }

    fun skipPrevious() {
        withController { controller ->
            if (controller.currentPosition > 3500L) {
                controller.seekTo(0L)
            } else if (controller.hasPreviousMediaItem()) {
                controller.seekToPreviousMediaItem()
            } else if (controller.mediaItemCount > 0) {
                controller.seekTo(0L)
            }
        }
    }

    fun seekTo(positionMs: Long) {
        val duration = _rawPlaybackState.value.durationMs
        val target = if (duration > 0L) positionMs.coerceIn(0L, duration) else positionMs.coerceAtLeast(0L)
        withController { it.seekTo(target) }
        _rawPlaybackState.value = _rawPlaybackState.value.copy(positionMs = target)
    }

    fun skipRelative(deltaMs: Long) {
        val current = mediaController?.currentPosition?.coerceAtLeast(0L) ?: _rawPlaybackState.value.positionMs
        seekTo(current + deltaMs)
    }

    fun attachVideoTextureView(textureView: TextureView?) {
        boundVideoTextureViewRef = textureView?.let { java.lang.ref.WeakReference(it) }
        withController { controller ->
            runCatching {
                controller.setVideoTextureView(
                    if (_rawPlaybackState.value.isVideoModeEnabled) textureView else null
                )
            }
        }
    }

    fun toggleVideoModeEnabled() {
        val next = !_rawPlaybackState.value.isVideoModeEnabled
        _rawPlaybackState.value = _rawPlaybackState.value.copy(isVideoModeEnabled = next)
        withController { controller ->
            runCatching {
                controller.setVideoTextureView(if (next) boundVideoTextureViewRef?.get() else null)
            }
        }
    }

    fun toggleVideoZoomFill() {
        _rawPlaybackState.value = _rawPlaybackState.value.copy(
            isVideoZoomFill = !_rawPlaybackState.value.isVideoZoomFill
        )
    }

    fun selectAudioTrackOption(option: AudioTrackOption) {
        withController { controller ->
            val audioGroups = controller.currentTracks.groups.filter { it.type == C.TRACK_TYPE_AUDIO }
            val targetGroup = audioGroups.getOrNull(option.groupIndex) ?: return@withController
            if (option.trackIndex !in 0 until targetGroup.length) return@withController
            val params = controller.trackSelectionParameters
                .buildUpon()
                .setOverrideForType(TrackSelectionOverride(targetGroup.mediaTrackGroup, option.trackIndex))
                .build()
            controller.trackSelectionParameters = params
        }
    }

    fun setAbLoopPointA() {
        val pos = mediaController?.currentPosition?.coerceAtLeast(0L) ?: _rawPlaybackState.value.positionMs
        val currentB = _rawPlaybackState.value.abLoopEndMs
        _rawPlaybackState.value = _rawPlaybackState.value.copy(
            abLoopStartMs = pos,
            abLoopEndMs = if (currentB != null && currentB > pos + 500L) currentB else null
        )
    }

    fun setAbLoopPointB() {
        val start = _rawPlaybackState.value.abLoopStartMs ?: return
        val pos = mediaController?.currentPosition?.coerceAtLeast(0L) ?: _rawPlaybackState.value.positionMs
        if (pos > start + 500L) {
            _rawPlaybackState.value = _rawPlaybackState.value.copy(abLoopEndMs = pos)
        }
    }

    fun clearAbLoop() {
        _rawPlaybackState.value = _rawPlaybackState.value.copy(
            abLoopStartMs = null,
            abLoopEndMs = null
        )
    }

    fun toggleShuffle() {
        withController { controller ->
            val next = !controller.shuffleModeEnabled
            controller.shuffleModeEnabled = next
            _rawPlaybackState.value = _rawPlaybackState.value.copy(shuffleEnabled = next)
        }
    }

    fun cycleRepeatMode() {
        withController { controller ->
            val next = when (_rawPlaybackState.value.repeatMode) {
                RepeatModeState.OFF -> {
                    controller.repeatMode = Player.REPEAT_MODE_ALL
                    RepeatModeState.ALL
                }
                RepeatModeState.ALL -> {
                    controller.repeatMode = Player.REPEAT_MODE_ONE
                    RepeatModeState.ONE
                }
                RepeatModeState.ONE -> {
                    controller.repeatMode = Player.REPEAT_MODE_OFF
                    RepeatModeState.OFF
                }
            }
            _rawPlaybackState.value = _rawPlaybackState.value.copy(repeatMode = next)
        }
    }

    fun setPlaybackSpeed(speed: Float) {
        val safeSpeed = VlcPlayerHelpers.clampPlaybackSpeed(speed)
        withController { it.setPlaybackSpeed(safeSpeed) }
        _rawPlaybackState.value = _rawPlaybackState.value.copy(playbackSpeed = safeSpeed)
    }

    fun setSleepTimerMinutes(minutes: Int?) {
        sleepTimerJob?.cancel()
        if (minutes == null || minutes <= 0) {
            _rawPlaybackState.value = _rawPlaybackState.value.copy(sleepTimerRemainingSec = null)
            return
        }
        sleepTimerJob = viewModelScope.launch {
            var remaining = minutes * 60
            while (remaining > 0 && isActive) {
                _rawPlaybackState.value = _rawPlaybackState.value.copy(sleepTimerRemainingSec = remaining)
                delay(1000L)
                remaining--
            }
            _rawPlaybackState.value = _rawPlaybackState.value.copy(sleepTimerRemainingSec = null)
            mediaController?.pause()
        }
    }

    // --- USB DAC, All-Apps Shared Bridge & RootlessJamesDSP Extension ---
    fun refreshHardware() {
        usbDacManager.refreshAll()
        app.triggerUsbAudioScan()
        extensionBridgeManager.refreshExtensionEcosystemAsync(force = true)
    }

    fun refreshExtensions() {
        usbDacManager.refreshAll()
        extensionBridgeManager.refreshExtensionEcosystemAsync(force = true)
    }

    private fun updateDacSettingFast(transform: (DacSettings) -> DacSettings): DacSettings {
        val next = synchronized(dacWriteLock) {
            val base = _optimisticDacSettings.value ?: _persistedDacSettings.value
            val updated = transform(base)
            if (updated != base) {
                _optimisticDacSettings.value = updated
            }
            pendingDacWriteCount.incrementAndGet()
            val sendResult = dacWriteQueue.trySend(transform)
            if (!sendResult.isSuccess) {
                pendingDacWriteCount.decrementAndGet()
            }
            updated
        }
        return next
    }

    fun setAllAppsUsbBridgeEnabled(enabled: Boolean) {
        updateDacSettingFast {
            it.copy(
                allAppsUsbBridgeEnabled = enabled,
                bitPerfectMode = if (enabled) false else it.bitPerfectMode
            )
        }
    }

    fun setBackgroundServiceEnabled(enabled: Boolean) {
        updateDacSettingFast { it.copy(backgroundServiceEnabled = enabled) }
        if (enabled) {
            app.ensureUsbBackgroundServiceRunning()
        } else {
            app.stopUsbBackgroundService()
        }
    }

    fun openRootlessJamesDsp() {
        if (!extensionBridgeManager.openRootlessJamesDsp()) {
            app.playbackError.value = "Could not open RootlessJamesDSP or releases page."
        }
    }

    fun openRootlessJamesDspDownload() {
        if (!extensionBridgeManager.openRootlessJamesDspDownloadPage()) {
            app.playbackError.value = "Unable to open browser for RootlessJamesDSP."
        }
    }

    fun openSystemEffects() {
        if (!extensionBridgeManager.openSystemAudioEffectsPanel()) {
            app.playbackError.value = "No system audio effects panel found on this device."
        }
    }

    fun openSystemSoundSettings() {
        if (!extensionBridgeManager.openSystemSoundSettings()) {
            app.playbackError.value = "Unable to open Android Sound & Vibration settings."
        }
    }

    fun openDeveloperUsbSettings() {
        if (!extensionBridgeManager.openDeveloperUsbSettings()) {
            app.playbackError.value = "Developer Options are not enabled or accessible on this device."
        }
    }

    fun launchMusicApp(packageName: String) {
        if (!extensionBridgeManager.launchMusicApp(packageName)) {
            app.playbackError.value = "App ($packageName) is not installed on this device."
        }
    }

    fun selectOutputEndpoint(deviceId: Int) {
        usbDacManager.selectPreferredDevice(deviceId)
        updateDacSettingFast { it.copy(preferredOutputDeviceId = deviceId) }
    }

    fun requestUsbPermission(deviceKey: String) {
        usbDacManager.requestUsbPermission(deviceKey)
    }

    fun toggleExclusiveUsbClaim(device: UsbDacHardwareInfo) {
        viewModelScope.launch(Dispatchers.IO) {
            if (device.isExclusiveClaimed) {
                usbDacManager.releaseExclusiveUsbAccess(device.deviceKey)
                updateDacSettingFast { it.copy(exclusiveUsbMode = false) }
            } else {
                val current = dacSettings.value
                val liveFmt = app.liveDecodedFormat.value
                val targetHz = if (current.targetSampleRate.hz > 0) {
                    current.targetSampleRate.hz
                } else {
                    liveFmt.sampleRateHz
                }
                val targetBits = if (current.targetBitDepth.bits > 0) {
                    current.targetBitDepth.bits
                } else {
                    liveFmt.bitDepth
                }
                val allowBitPerfect = !current.allAppsUsbBridgeEnabled || current.bitPerfectMode
                val claimed = usbDacManager.claimExclusiveUsbAccess(
                    deviceKey = device.deviceKey,
                    targetSampleRateHz = targetHz,
                    targetBitDepthBits = targetBits,
                    enableBitPerfectMixer = allowBitPerfect
                )
                if (claimed) {
                    val usbEndpointId = usbDacManager.getSelectedAudioDeviceInfo()?.id
                    updateDacSettingFast {
                        it.copy(
                            exclusiveUsbMode = true,
                            bitPerfectMode = !it.allAppsUsbBridgeEnabled,
                            preferredOutputDeviceId = usbEndpointId ?: it.preferredOutputDeviceId
                        )
                    }
                }
            }
        }
    }

    fun setBitPerfectMode(enabled: Boolean) {
        updateDacSettingFast {
            it.copy(
                bitPerfectMode = enabled,
                allAppsUsbBridgeEnabled = if (enabled) false else it.allAppsUsbBridgeEnabled
            )
        }
    }

    fun setAuxHighQualityMode(enabled: Boolean) {
        updateDacSettingFast { it.copy(auxHighQualityMode = enabled) }
    }

    fun setTargetSampleRate(rate: TargetSampleRate) {
        updateDacSettingFast { it.copy(targetSampleRate = rate) }
    }

    fun setTargetBitDepth(depth: TargetBitDepth) {
        updateDacSettingFast { it.copy(targetBitDepth = depth) }
    }

    fun setUsbBufferPreset(preset: UsbBufferPreset) {
        updateDacSettingFast { it.copy(usbBufferPreset = preset) }
    }

    fun setDsdOverPcm(enabled: Boolean) {
        updateDacSettingFast { it.copy(dsdOverPcmEnabled = enabled) }
    }

    fun setBypassDspInBitPerfect(enabled: Boolean) {
        updateDacSettingFast { it.copy(bypassDspInBitPerfect = enabled) }
    }

    fun setGaplessPlayback(enabled: Boolean) {
        updateDacSettingFast { it.copy(gaplessPlayback = enabled) }
    }

    fun setGlobalAllAppsHifiEnabled(enabled: Boolean) {
        updateDacSettingFast { it.copy(globalAllAppsHifiEnabled = enabled) }
    }

    fun setGlobalDspPreset(preset: GlobalDspPreset) {
        updateDacSettingFast { it.copy(globalDspPreset = preset) }
    }

    fun setGlobalPreampGainDb(gainDb: Float) {
        val clamped = gainDb.coerceIn(-6.0f, 6.0f)
        updateDacSettingFast { it.copy(globalPreampGainDb = clamped) }
    }

    fun setAutoRequestUsbPermission(enabled: Boolean) {
        updateDacSettingFast { it.copy(autoRequestUsbPermission = enabled) }
    }

    fun setSyncSystemVolumeWithDac(enabled: Boolean) {
        updateDacSettingFast { it.copy(syncSystemVolumeWithDac = enabled) }
        viewModelScope.launch(Dispatchers.IO) {
            usbDacManager.refreshHalAndVolumeDiagnosticsSync()
        }
    }

    fun setPauseOnUsbDetach(enabled: Boolean) {
        updateDacSettingFast { it.copy(pauseOnUsbDetach = enabled) }
    }

    fun setDuckOnAudioFocus(enabled: Boolean) {
        updateDacSettingFast { it.copy(duckOnAudioFocus = enabled) }
    }

    fun setUsbHardwareVolumePercent(percent: Int) {
        val clamped = percent.coerceIn(0, 100)
        updateDacSettingFast { it.copy(usbHardwareVolumePercent = clamped) }
        usbDacManager.applyUsbHardwareVolumePercent(clamped, dacSettings.value.syncSystemVolumeWithDac)
    }

    fun setUsbHardwareMuted(muted: Boolean) {
        updateDacSettingFast { it.copy(usbHardwareMuted = muted) }
        usbDacManager.applyUsbHardwareMute(muted, dacSettings.value.syncSystemVolumeWithDac)
    }

    fun setMediaVisualQuality(quality: com.example.data.model.MediaVisualQuality) {
        updateDacSettingFast { it.copy(mediaVisualQuality = quality) }
    }

    fun toggleMediaVisualQuality() {
        val current = dacSettings.value.mediaVisualQuality
        val next = if (current == com.example.data.model.MediaVisualQuality.FULL_HD_1080P) {
            com.example.data.model.MediaVisualQuality.HD_720P
        } else {
            com.example.data.model.MediaVisualQuality.FULL_HD_1080P
        }
        setMediaVisualQuality(next)
    }

    fun setDarkTheme(dark: Boolean) {
        updateDacSettingFast { it.copy(darkTheme = dark) }
    }

    fun setDynamicColor(dynamic: Boolean) {
        updateDacSettingFast { it.copy(dynamicColor = dynamic) }
    }

    fun setUiDesignStyle(style: UiDesignStyle) {
        val syncedIconStyle = when (style) {
            UiDesignStyle.ONE_UI_9 -> UiIconStyle.ONE_UI_SQUIRCLE
            UiDesignStyle.IOS_27 -> UiIconStyle.IOS_LIQUID_CAPSULE
            UiDesignStyle.COLOR_OS -> UiIconStyle.AQUAMORPHIC_PEBBLE
            UiDesignStyle.OXYGEN_OS_17 -> UiIconStyle.ADAPTIVE
            UiDesignStyle.STUDIO_OBSIDIAN -> UiIconStyle.ADAPTIVE
        }
        val presetAccent = when (style) {
            UiDesignStyle.ONE_UI_9 -> UiAccentColor.SAPPHIRE_BLUE
            UiDesignStyle.IOS_27 -> UiAccentColor.LIQUID_CYAN
            UiDesignStyle.COLOR_OS -> UiAccentColor.AQUAMORPHIC_TEAL
            UiDesignStyle.OXYGEN_OS_17 -> UiAccentColor.NEVER_SETTLE_RED
            UiDesignStyle.STUDIO_OBSIDIAN -> UiAccentColor.AMBER_STUDIO
        }
        val presetAnim = when (style) {
            UiDesignStyle.ONE_UI_9 -> AnimationProfile.FLUID_120HZ
            UiDesignStyle.IOS_27 -> AnimationProfile.SPRING_BOUNCE
            UiDesignStyle.COLOR_OS -> AnimationProfile.OXYGEN_HYPER_SNAP
            UiDesignStyle.OXYGEN_OS_17 -> AnimationProfile.OXYGEN_HYPER_SNAP
            UiDesignStyle.STUDIO_OBSIDIAN -> AnimationProfile.FLUID_120HZ
        }
        updateDacSettingFast { current ->
            val isUsingDefaultOsAccent = current.uiAccentColor in setOf(
                UiAccentColor.SAPPHIRE_BLUE,
                UiAccentColor.LIQUID_CYAN,
                UiAccentColor.AQUAMORPHIC_TEAL,
                UiAccentColor.NEVER_SETTLE_RED,
                UiAccentColor.AMBER_STUDIO
            )
            current.copy(
                uiDesignStyle = style,
                uiIconStyle = syncedIconStyle,
                uiAccentColor = if (isUsingDefaultOsAccent) presetAccent else current.uiAccentColor,
                animationProfile = if (current.animationProfile == AnimationProfile.TURBO_ZERO) {
                    AnimationProfile.TURBO_ZERO
                } else {
                    presetAnim
                }
            )
        }
    }

    fun setUiAccentColor(accent: UiAccentColor) {
        updateDacSettingFast { it.copy(uiAccentColor = accent) }
    }

    fun setUiIconStyle(iconStyle: UiIconStyle) {
        updateDacSettingFast { it.copy(uiIconStyle = iconStyle) }
    }

    fun setAnimationProfile(profile: AnimationProfile) {
        updateDacSettingFast { it.copy(animationProfile = profile) }
    }

    fun setDynamicPillEnabled(enabled: Boolean) {
        updateDacSettingFast { it.copy(dynamicPillEnabled = enabled) }
    }

    fun setLiquidGlassEffectsEnabled(enabled: Boolean) {
        updateDacSettingFast { it.copy(liquidGlassEffectsEnabled = enabled) }
    }

    fun setOneUiViewingHeaderEnabled(enabled: Boolean) {
        updateDacSettingFast { it.copy(oneUiViewingHeaderEnabled = enabled) }
    }

    fun setPerformanceTurboEnabled(enabled: Boolean) {
        updateDacSettingFast { it.copy(performanceTurboEnabled = enabled) }
    }

    // --- Reference Signal Lab ---
    fun selectLabTone(tone: TestToneType) = toneGenerator.selectTone(tone)
    fun selectLabSampleRate(rateHz: Int) = toneGenerator.selectSampleRate(rateHz)
    fun selectLabBitDepth(bits: Int) = toneGenerator.selectBitDepth(bits)
    fun toggleLabPlayback() {
        val dev = usbDacManager.getSelectedAudioDeviceInfo()
        val bitPerfect = dacSettings.value.bitPerfectMode
        if (!toneGenerator.state.value.isPlaying && mediaController?.isPlaying == true) {
            mediaController?.pause()
        }
        toneGenerator.togglePlayback(dev, bitPerfect)
    }

    private fun connectToService() {
        try {
            val token = SessionToken(app, ComponentName(app, MeldPlaybackService::class.java))
            val future = MediaController.Builder(app, token).buildAsync()
            controllerFuture = future
            future.addListener({
                try {
                    val controller = future.get()
                    val queued = synchronized(pendingActionsLock) {
                        mediaController = controller
                        val drained = pendingControllerActions.toList()
                        pendingControllerActions.clear()
                        drained
                    }
                    attachControllerListeners(controller)
                    syncPlaybackFromController(controller)
                    queued.forEach { pending ->
                        runCatching { pending(controller) }
                    }
                } catch (t: Throwable) {
                    app.playbackError.value = t.localizedMessage ?: "Audio service connection failed"
                }
            }, androidx.core.content.ContextCompat.getMainExecutor(app))
        } catch (t: Throwable) {
            app.playbackError.value = t.localizedMessage ?: "Unable to start audio service"
        }
    }

    private fun attachControllerListeners(controller: MediaController) {
        boundVideoTextureViewRef?.get()?.let { tv ->
            runCatching {
                controller.setVideoTextureView(if (_rawPlaybackState.value.isVideoModeEnabled) tv else null)
            }
        }
        controller.addListener(object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                syncPlaybackFromController(controller)
                if (isPlaying) {
                    startPositionTicker()
                } else {
                    stopPositionTicker()
                    persistCurrentTrackPosition()
                }
            }

            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                _rawPlaybackState.value = _rawPlaybackState.value.copy(
                    abLoopStartMs = null,
                    abLoopEndMs = null
                )
                syncPlaybackFromController(controller)
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                syncPlaybackFromController(controller)
                if (playbackState == Player.STATE_ENDED) {
                    val uri = _rawPlaybackState.value.currentTrack?.contentUri?.toString()
                    if (!uri.isNullOrBlank()) {
                        val dur = _rawPlaybackState.value.durationMs
                        updateResumeCache(uri, 0L, dur)
                        viewModelScope.launch(Dispatchers.IO) {
                            runCatching { prefs.savePlaybackPositionMs(uri, 0L, dur) }
                        }
                    }
                }
            }

            override fun onTracksChanged(tracks: Tracks) {
                updateTrackOptionsFromTracks(tracks)
            }

            override fun onVideoSizeChanged(videoSize: VideoSize) {
                _rawPlaybackState.value = _rawPlaybackState.value.copy(
                    videoWidth = videoSize.width,
                    videoHeight = videoSize.height,
                    hasVideoTrack = _rawPlaybackState.value.hasVideoTrack ||
                        (videoSize.width > 0 && videoSize.height > 0)
                )
            }

            override fun onPlayerError(error: PlaybackException) {
                if (app.isAutoRetryingStream.get()) {
                    return
                }
                stopPositionTicker()
                _rawPlaybackState.value = _rawPlaybackState.value.copy(
                    isPlaying = false,
                    isBuffering = false
                )
                val causeMsg = error.cause?.localizedMessage?.takeIf { it.isNotBlank() }
                app.playbackError.value = causeMsg
                    ?: error.localizedMessage
                    ?: "Playback error (${error.errorCodeName})"
            }
        })
    }

    @OptIn(UnstableApi::class)
    private fun updateTrackOptionsFromTracks(tracks: Tracks) {
        val audioGroups = tracks.groups.filter { it.type == C.TRACK_TYPE_AUDIO }
        val options = buildList {
            var trackNum = 1
            audioGroups.forEachIndexed { gIdx, group ->
                for (tIdx in 0 until group.length) {
                    val fmt = group.getTrackFormat(tIdx)
                    val lang = fmt.language?.takeIf { it.isNotBlank() && it != "und" }
                        ?.uppercase(Locale.US)
                        ?: "Track $trackNum"
                    val codecs = fmt.codecs
                        ?: fmt.sampleMimeType?.substringAfter('/')?.uppercase(Locale.US)
                        ?: "AUDIO"
                    val ch = fmt.channelCount.takeIf { it > 0 } ?: 2
                    val hz = fmt.sampleRate.takeIf { it > 0 } ?: 44100
                    val customLabel = fmt.label?.takeIf { it.isNotBlank() }
                    val label = buildString {
                        append(customLabel ?: lang)
                        append(" • ")
                        append(codecs)
                        append(" • ")
                        append(if (ch >= 6) "${ch}ch Surround" else if (ch == 1) "Mono" else "Stereo")
                    }
                    add(
                        AudioTrackOption(
                            groupIndex = gIdx,
                            trackIndex = tIdx,
                            label = label,
                            language = lang,
                            codecs = codecs,
                            channelCount = ch,
                            sampleRateHz = hz,
                            bitrateBps = fmt.bitrate.coerceAtLeast(0),
                            isSelected = group.isTrackSelected(tIdx)
                        )
                    )
                    trackNum++
                }
            }
        }
        val hasVideo = tracks.groups.any { it.type == C.TRACK_TYPE_VIDEO && it.length > 0 }
        _rawPlaybackState.value = _rawPlaybackState.value.copy(
            availableAudioTracks = options,
            hasVideoTrack = hasVideo || (_rawPlaybackState.value.videoWidth > 0 && _rawPlaybackState.value.videoHeight > 0)
        )
    }

    private fun syncPlaybackFromController(controller: MediaController) {
        runCatching {
            val idx = controller.currentMediaItemIndex
            val queue = _rawPlaybackState.value.queue
            val matchedTrack = queue.getOrNull(idx) ?: run {
                val mediaId = controller.currentMediaItem?.mediaId
                if (mediaId.isNullOrBlank()) {
                    null
                } else {
                    val id = mediaId.toLongOrNull()
                    allTracks.value.firstOrNull {
                        (id != null && it.id == id) || it.contentUri.toString() == mediaId
                    }
                }
            }
            val duration = controller.duration.takeIf { it > 0 } ?: matchedTrack?.durationMs ?: 0L
            val repeatModeState = when (controller.repeatMode) {
                Player.REPEAT_MODE_ALL -> RepeatModeState.ALL
                Player.REPEAT_MODE_ONE -> RepeatModeState.ONE
                else -> RepeatModeState.OFF
            }
            _rawPlaybackState.value = _rawPlaybackState.value.copy(
                currentIndex = idx,
                currentTrack = matchedTrack ?: _rawPlaybackState.value.currentTrack,
                isPlaying = controller.isPlaying,
                isBuffering = controller.playbackState == Player.STATE_BUFFERING,
                positionMs = controller.currentPosition.coerceAtLeast(0L),
                durationMs = duration,
                shuffleEnabled = controller.shuffleModeEnabled,
                repeatMode = repeatModeState
            )
            updateTrackOptionsFromTracks(controller.currentTracks)
        }
    }

    private fun startPositionTicker() {
        positionTickerJob?.cancel()
        positionTickerJob = viewModelScope.launch {
            while (isActive) {
                mediaController?.let { c ->
                    runCatching {
                        val pos = c.currentPosition.coerceAtLeast(0L)
                        val dur = c.duration.takeIf { it > 0 } ?: _rawPlaybackState.value.durationMs
                        val state = _rawPlaybackState.value
                        if (VlcPlayerHelpers.shouldLoopBackToStart(pos, state.abLoopStartMs, state.abLoopEndMs)) {
                            val loopA = state.abLoopStartMs ?: 0L
                            c.seekTo(loopA)
                        }
                        val isBuf = c.playbackState == Player.STATE_BUFFERING
                        if (pos != state.positionMs || dur != state.durationMs || isBuf != state.isBuffering) {
                            _rawPlaybackState.value = state.copy(
                                positionMs = pos,
                                durationMs = dur,
                                isBuffering = isBuf
                            )
                        }
                        val now = System.currentTimeMillis()
                        if (now - lastSavedResumeAtMs >= 5_000L && state.isPlaying) {
                            lastSavedResumeAtMs = now
                            state.currentTrack?.contentUri?.toString()?.let { uriStr ->
                                updateResumeCache(uriStr, pos, dur)
                                viewModelScope.launch(Dispatchers.IO) {
                                    prefs.savePlaybackPositionMs(uriStr, pos, dur)
                                }
                            }
                        }
                    }
                }
                val intervalMs = when {
                    app.isThermalThrottled.value -> 480L
                    dacSettings.value.performanceTurboEnabled -> 260L
                    else -> 220L
                }
                delay(intervalMs)
            }
        }
    }

    private fun stopPositionTicker() {
        positionTickerJob?.cancel()
        positionTickerJob = null
    }

    private fun updateResumeCache(uriStr: String, pos: Long, dur: Long) {
        val finishedOrNearStart = pos < 4_000L ||
            (dur > 0L && pos >= (dur - 4_000L).coerceAtLeast(0L))
        if (finishedOrNearStart || (dur in 1L..59_999L)) {
            resumePositionsCache.remove(uriStr)
        } else {
            resumePositionsCache[uriStr] = pos
        }
    }

    private fun persistCurrentTrackPosition(detachedScope: Boolean = false) {
        val state = _rawPlaybackState.value
        val uriStr = state.currentTrack?.contentUri?.toString() ?: return
        val pos = mediaController?.currentPosition?.coerceAtLeast(0L) ?: state.positionMs
        val dur = mediaController?.duration?.takeIf { it > 0L } ?: state.durationMs
        updateResumeCache(uriStr, pos, dur)
        val scopeToUse = if (detachedScope) {
            CoroutineScope(SupervisorJob() + Dispatchers.IO)
        } else {
            viewModelScope
        }
        scopeToUse.launch(Dispatchers.IO) {
            runCatching { prefs.savePlaybackPositionMs(uriStr, pos, dur) }
        }
    }

    private fun toMediaItem(track: AudioTrackItem): MediaItem {
        val localFile = downloadManager.getCompletedLocalFile(track.contentUri.toString())
        val effectiveUri = if (localFile != null) Uri.fromFile(localFile) else track.contentUri
        val isHls = localFile == null && (
            track.mimeType == MimeTypes.APPLICATION_M3U8 ||
                track.contentUri.toString().contains(".m3u8", ignoreCase = true)
            )
        val extras = Bundle().apply {
            putInt("sampleRateHz", track.sampleRateHz)
            putInt("bitDepth", track.bitDepth)
            putString("formatLabel", track.formatLabel)
            putString("streamUri", effectiveUri.toString())
            putString("trackTitle", track.title)
            putString("trackArtist", track.artist)
            if (isHls) putString("streamMimeType", MimeTypes.APPLICATION_M3U8)
        }
        val metadata = MediaMetadata.Builder()
            .setTitle(track.title)
            .setArtist(track.artist)
            .setAlbumTitle(track.album)
            .setArtworkUri(track.albumArtUri)
            .setExtras(extras)
            .build()
        val requestMetadata = MediaItem.RequestMetadata.Builder()
            .setMediaUri(effectiveUri)
            .setExtras(extras)
            .build()
        return MediaItem.Builder()
            .setMediaId(track.id.toString())
            .setUri(effectiveUri)
            .apply {
                if (isHls) setMimeType(MimeTypes.APPLICATION_M3U8)
            }
            .setRequestMetadata(requestMetadata)
            .setMediaMetadata(metadata)
            .build()
    }

    override fun onCleared() {
        persistCurrentTrackPosition(detachedScope = true)
        mediaController?.let { c ->
            runCatching { c.setVideoTextureView(null) }
        }
        boundVideoTextureViewRef = null
        positionTickerJob?.cancel()
        sleepTimerJob?.cancel()
        libraryScanJob?.cancel()
        toneGenerator.stop()
        controllerFuture?.let { MediaController.releaseFuture(it) }
        super.onCleared()
    }
}
