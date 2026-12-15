package com.example.ui.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.data.local.MeldDao
import com.example.data.model.AudioTrackItem
import com.example.data.sync.MeldCloudSyncRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

sealed interface MeldSyncAction {
    data class PushTrack(val uriString: String) : MeldSyncAction
    data class UpsertAlbum(val albumKey: String) : MeldSyncAction
    data class DeleteAlbum(val albumKey: String) : MeldSyncAction
    data class UpsertPlaylist(val playlistId: Long) : MeldSyncAction
    data class DeletePlaylist(val playlistName: String) : MeldSyncAction
    data object FullSync : MeldSyncAction
}

sealed interface SyncUiState {
    data object Idle : SyncUiState
    data object Syncing : SyncUiState
    data class Synced(
        val trackCount: Int = 0,
        val albumCount: Int = 0,
        val playlistCount: Int = 0,
        val lastSyncedAtMs: Long = System.currentTimeMillis()
    ) : SyncUiState
    data class Error(val message: String) : SyncUiState
}

class CloudSyncViewModel(
    private val syncRepo: MeldCloudSyncRepository,
    private val dao: MeldDao,
    private val userId: String,
    private val allTracksProvider: () -> List<AudioTrackItem>,
    private val syncActions: SharedFlow<MeldSyncAction>
) : ViewModel() {

    private val _syncState = MutableStateFlow<SyncUiState>(SyncUiState.Syncing)
    val syncState: StateFlow<SyncUiState> = _syncState.asStateFlow()

    private var listenersJob: Job? = null
    private var actionsJob: Job? = null
    private var manualSyncJob: Job? = null

    init {
        startSyncIfNeeded()
    }

    fun startSyncIfNeeded() {
        if (listenersJob?.isActive != true) {
            startRealtimeListeners()
        }
        if (actionsJob?.isActive != true) {
            observeMutationActions()
        }
        if (_syncState.value !is SyncUiState.Synced) {
            syncNow()
        }
    }

    fun stopSync() {
        listenersJob?.cancel()
        listenersJob = null
        actionsJob?.cancel()
        actionsJob = null
        manualSyncJob?.cancel()
        manualSyncJob = null
        _syncState.value = SyncUiState.Idle
    }

    private fun startRealtimeListeners() {
        listenersJob?.cancel()
        listenersJob = viewModelScope.launch {
            try {
                combine(
                    syncRepo.observeLibraryTracks(userId),
                    syncRepo.observeSavedAlbums(userId),
                    syncRepo.observePlaylists(userId)
                ) { tracks, albums, playlists ->
                    SyncSnapshotBundle(tracks, albums, playlists)
                }.collect { bundle ->
                    syncRepo.mergeCloudTracksIntoLocal(dao, bundle.tracks)
                    syncRepo.mergeCloudAlbumsIntoLocal(dao, bundle.albums)
                    syncRepo.mergeCloudPlaylistsIntoLocal(dao, bundle.playlists)
                    _syncState.value = SyncUiState.Synced(
                        trackCount = bundle.tracks.size,
                        albumCount = bundle.albums.count { it.saved },
                        playlistCount = bundle.playlists.size,
                        lastSyncedAtMs = System.currentTimeMillis()
                    )
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: Exception) {
                _syncState.value = SyncUiState.Error(
                    e.localizedMessage ?: "Cloud sync connection error"
                )
            }
        }
    }

    private fun observeMutationActions() {
        actionsJob?.cancel()
        actionsJob = viewModelScope.launch {
            syncActions.collect { action ->
                try {
                    when (action) {
                        is MeldSyncAction.PushTrack -> {
                            dao.getSavedTrackByUri(action.uriString)?.let { saved ->
                                syncRepo.upsertSavedTrack(saved).onFailure { err ->
                                    _syncState.value = SyncUiState.Error(
                                        err.localizedMessage ?: "Track sync failed"
                                    )
                                }
                            }
                        }
                        is MeldSyncAction.UpsertAlbum -> {
                            val album = dao.getSavedAlbumsOnce().firstOrNull { it.albumKey == action.albumKey }
                            if (album != null) {
                                syncRepo.upsertSavedAlbum(album).onFailure { err ->
                                    _syncState.value = SyncUiState.Error(
                                        err.localizedMessage ?: "Album sync failed"
                                    )
                                }
                            }
                        }
                        is MeldSyncAction.DeleteAlbum -> {
                            syncRepo.deleteSavedAlbumFromCloud(action.albumKey)
                        }
                        is MeldSyncAction.UpsertPlaylist -> {
                            val pl = dao.getAllPlaylistsOnce().firstOrNull { it.id == action.playlistId }
                            if (pl != null) {
                                val refs = dao.getPlaylistTrackCrossRefsOnce(pl.id)
                                val byId = allTracksProvider().associateBy { it.id }
                                val uriKeys = refs.mapNotNull { ref ->
                                    byId[ref.trackId]?.contentUri?.toString()
                                        ?: dao.getSavedTrackById(ref.trackId)?.uriString
                                }
                                syncRepo.upsertPlaylist(pl.name, uriKeys)
                            }
                        }
                        is MeldSyncAction.DeletePlaylist -> {
                            syncRepo.deletePlaylistFromCloud(action.playlistName)
                        }
                        is MeldSyncAction.FullSync -> syncNow()
                    }
                } catch (ce: CancellationException) {
                    throw ce
                } catch (e: Exception) {
                    _syncState.value = SyncUiState.Error(e.localizedMessage ?: "Cloud sync failed")
                }
            }
        }
    }

    fun syncNow() {
        manualSyncJob?.cancel()
        manualSyncJob = viewModelScope.launch {
            val prev = _syncState.value
            _syncState.value = SyncUiState.Syncing
            val result = syncRepo.pushLocalLibraryToCloud(dao, allTracksProvider())
            result.fold(
                onSuccess = {
                    val savedTracks = dao.getSavedTracksOnce()
                    val savedAlbums = dao.getSavedAlbumsOnce()
                    val playlists = dao.getAllPlaylistsOnce()
                    _syncState.value = SyncUiState.Synced(
                        trackCount = savedTracks.size,
                        albumCount = savedAlbums.size,
                        playlistCount = playlists.size,
                        lastSyncedAtMs = System.currentTimeMillis()
                    )
                },
                onFailure = { err ->
                    _syncState.value = if (prev is SyncUiState.Synced) {
                        prev
                    } else {
                        SyncUiState.Error(err.localizedMessage ?: "Unable to push local library")
                    }
                }
            )
        }
    }

    private data class SyncSnapshotBundle(
        val tracks: List<com.example.data.sync.SyncedTrackDoc>,
        val albums: List<com.example.data.sync.SyncedAlbumDoc>,
        val playlists: List<com.example.data.sync.SyncedPlaylistDoc>
    )

    class Factory(
        private val syncRepo: MeldCloudSyncRepository,
        private val dao: MeldDao,
        private val userId: String,
        private val allTracksProvider: () -> List<AudioTrackItem>,
        private val syncActions: SharedFlow<MeldSyncAction>
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return CloudSyncViewModel(syncRepo, dao, userId, allTracksProvider, syncActions) as T
        }
    }
}
