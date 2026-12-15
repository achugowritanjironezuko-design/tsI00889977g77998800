package com.example.data.sync

import android.content.Context
import androidx.core.net.toUri
import com.example.R
import com.example.data.local.FavoriteTrackEntity
import com.example.data.local.MeldDao
import com.example.data.local.PlaylistEntity
import com.example.data.local.PlaylistTrackCrossRef
import com.example.data.local.SavedAlbumEntity
import com.example.data.local.SavedTrackEntity
import com.example.data.model.AudioTrackItem
import com.example.data.repository.MusicLibraryRepository
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.snapshots
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await

class MeldCloudSyncRepository(
    private val db: FirebaseFirestore,
    private val auth: FirebaseAuth = Firebase.auth
) {
    constructor(context: Context) : this(
        FirebaseFirestore.getInstance(
            context.applicationContext.getString(R.string.firestore_database_id)
        )
    )

    private fun requireUserId(): String {
        return auth.currentUser?.uid
            ?: throw IllegalStateException("User must be signed in with Google before accessing Firestore.")
    }

    fun observeLibraryTracks(userId: String): Flow<List<SyncedTrackDoc>> = flow {
        val uid = requireUserId()
        check(uid == userId) { "Authenticated user mismatch" }
        val path = "users/$uid/library_tracks"
        emitAll(
            db.collection("users").document(uid).collection("library_tracks")
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(
                        SyncedTrackDoc::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    )
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val exceptionToLog = firestoreError ?: (error as? Exception)
                    if (exceptionToLog != null && auth.currentUser?.uid == uid) {
                        handleFirestoreError(exceptionToLog, OperationType.LIST, path)
                    }
                    throw error
                }
        )
    }

    fun observeSavedAlbums(userId: String): Flow<List<SyncedAlbumDoc>> = flow {
        val uid = requireUserId()
        check(uid == userId) { "Authenticated user mismatch" }
        val path = "users/$uid/saved_albums"
        emitAll(
            db.collection("users").document(uid).collection("saved_albums")
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(
                        SyncedAlbumDoc::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    )
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val exceptionToLog = firestoreError ?: (error as? Exception)
                    if (exceptionToLog != null && auth.currentUser?.uid == uid) {
                        handleFirestoreError(exceptionToLog, OperationType.LIST, path)
                    }
                    throw error
                }
        )
    }

    fun observePlaylists(userId: String): Flow<List<SyncedPlaylistDoc>> = flow {
        val uid = requireUserId()
        check(uid == userId) { "Authenticated user mismatch" }
        val path = "users/$uid/playlists"
        emitAll(
            db.collection("users").document(uid).collection("playlists")
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(
                        SyncedPlaylistDoc::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    )
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val exceptionToLog = firestoreError ?: (error as? Exception)
                    if (exceptionToLog != null && auth.currentUser?.uid == uid) {
                        handleFirestoreError(exceptionToLog, OperationType.LIST, path)
                    }
                    throw error
                }
        )
    }

    suspend fun upsertSavedTrack(saved: SavedTrackEntity): Result<Unit> {
        val trackKey = firestoreSafeKey("trk", saved.uriString)
        var docPath = "users/${auth.currentUser?.uid ?: "unauthenticated"}/library_tracks/$trackKey"
        return try {
            val uid = requireUserId()
            val docRef = db.collection("users").document(uid).collection("library_tracks").document(trackKey)
            docPath = docRef.path

            val sourceType = when {
                saved.isDownloaded -> "DOWNLOADED"
                saved.isUploaded -> "UPLOADED"
                saved.isRemoteStream -> "STREAM"
                else -> "LOCAL"
            }

            val remoteArt = saved.albumArtUriString
                ?.takeIf { it.startsWith("http://") || it.startsWith("https://") }
                ?.take(1000)

            val title = saved.title.trim().ifBlank { "Untitled" }.take(300)
            val artist = saved.artist.trim().take(200)
            val album = saved.album.trim().take(200)
            val uriKey = saved.uriString.take(1000)
            val mimeType = saved.mimeType.take(100)
            val formatLabel = saved.formatLabel.take(40)
            val streamLabel = saved.streamSourceLabel?.take(80)?.takeIf { it.isNotBlank() }

            val mutableFields = mapOf<String, Any?>(
                "uriKey" to uriKey,
                "trackId" to saved.trackId,
                "title" to title,
                "artist" to artist,
                "album" to album,
                "albumArtUrl" to remoteArt,
                "mimeType" to mimeType,
                "formatLabel" to formatLabel,
                "sampleRateHz" to saved.sampleRateHz.coerceIn(0, 1_000_000).toLong(),
                "bitDepth" to saved.bitDepth.coerceIn(0, 64).toLong(),
                "bitrateKbps" to saved.bitrateKbps.coerceIn(0, 50_000).toLong(),
                "channels" to saved.channels.coerceIn(0, 32).toLong(),
                "durationMs" to saved.durationMs.coerceAtLeast(0L),
                "fileSizeBytes" to saved.fileSizeBytes.coerceAtLeast(0L),
                "sourceType" to sourceType,
                "streamSourceLabel" to streamLabel,
                "liked" to saved.isLiked,
                "downloaded" to saved.isDownloaded,
                "uploaded" to saved.isUploaded,
                "remoteStream" to saved.isRemoteStream,
                "updatedAt" to FieldValue.serverTimestamp()
            ).filterValues { it != null }.mapValues { it.value!! }

            val existingSnap = docRef.get().await()
            if (existingSnap.exists()) {
                docRef.update(mutableFields).await()
            } else {
                val createFields = HashMap<String, Any>(mutableFields).apply {
                    put("userId", uid)
                    put("createdAt", FieldValue.serverTimestamp())
                }
                docRef.set(createFields).await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, docPath)
            Result.failure(e)
        }
    }

    suspend fun upsertSavedAlbum(album: SavedAlbumEntity): Result<Unit> {
        val albumKey = firestoreSafeKey("alb", album.albumKey)
        var docPath = "users/${auth.currentUser?.uid ?: "unauthenticated"}/saved_albums/$albumKey"
        return try {
            val uid = requireUserId()
            val docRef = db.collection("users").document(uid).collection("saved_albums").document(albumKey)
            docPath = docRef.path

            val remoteArt = album.artUrlOrNull()
            val mutableFields = mapOf<String, Any?>(
                "title" to album.title.trim().ifBlank { "Untitled Album" }.take(300),
                "artist" to album.artist.trim().take(200),
                "artUrl" to remoteArt,
                "trackCount" to album.trackCount.coerceIn(0, 5000).toLong(),
                "totalDurationMs" to album.totalDurationMs.coerceAtLeast(0L),
                "hiRes" to album.hasHiRes,
                "saved" to true,
                "updatedAt" to FieldValue.serverTimestamp()
            ).filterValues { it != null }.mapValues { it.value!! }

            val existingSnap = docRef.get().await()
            if (existingSnap.exists()) {
                docRef.update(mutableFields).await()
            } else {
                val createFields = HashMap<String, Any>(mutableFields).apply {
                    put("userId", uid)
                    put("createdAt", FieldValue.serverTimestamp())
                }
                docRef.set(createFields).await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, docPath)
            Result.failure(e)
        }
    }

    suspend fun deleteSavedAlbumFromCloud(albumKeyRaw: String): Result<Unit> {
        val albumKey = firestoreSafeKey("alb", albumKeyRaw)
        var docPath = "users/${auth.currentUser?.uid ?: "unauthenticated"}/saved_albums/$albumKey"
        return try {
            val uid = requireUserId()
            val docRef = db.collection("users").document(uid).collection("saved_albums").document(albumKey)
            docPath = docRef.path
            docRef.delete().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, docPath)
            Result.failure(e)
        }
    }

    suspend fun upsertPlaylist(name: String, trackUriKeys: List<String>): Result<Unit> {
        val cleanName = name.trim().ifBlank { "Meld Playlist" }.take(200)
        val playlistKey = firestoreSafeKey("pl", cleanName.lowercase())
        var docPath = "users/${auth.currentUser?.uid ?: "unauthenticated"}/playlists/$playlistKey"
        return try {
            val uid = requireUserId()
            val docRef = db.collection("users").document(uid).collection("playlists").document(playlistKey)
            docPath = docRef.path

            val boundedKeys = trackUriKeys.take(500).map { it.take(1000) }
            val mutableFields = mapOf<String, Any>(
                "name" to cleanName,
                "trackKeys" to boundedKeys,
                "updatedAt" to FieldValue.serverTimestamp()
            )
            val existingSnap = docRef.get().await()
            if (existingSnap.exists()) {
                docRef.update(mutableFields).await()
            } else {
                val createFields = HashMap<String, Any>(mutableFields).apply {
                    put("userId", uid)
                    put("createdAt", FieldValue.serverTimestamp())
                }
                docRef.set(createFields).await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, docPath)
            Result.failure(e)
        }
    }

    suspend fun deletePlaylistFromCloud(name: String): Result<Unit> {
        val playlistKey = firestoreSafeKey("pl", name.trim().lowercase())
        var docPath = "users/${auth.currentUser?.uid ?: "unauthenticated"}/playlists/$playlistKey"
        return try {
            val uid = requireUserId()
            val docRef = db.collection("users").document(uid).collection("playlists").document(playlistKey)
            docPath = docRef.path
            docRef.delete().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, docPath)
            Result.failure(e)
        }
    }

    suspend fun pushLocalLibraryToCloud(
        dao: MeldDao,
        allVisibleTracks: List<AudioTrackItem>
    ): Result<Int> {
        return try {
            requireUserId()
            var pushedCount = 0
            val savedTracks = dao.getSavedTracksOnce()
            val downloadedByUri = dao.getDownloadedTracksOnce().associateBy { it.uriString }
            val byUri = HashMap<String, SavedTrackEntity>()
            savedTracks.forEach { byUri[it.uriString] = it }

            // Also ensure completed downloads & uploaded tracks are pushed
            downloadedByUri.values.filter { it.status == "COMPLETED" }.forEach { dl ->
                if (!byUri.containsKey(dl.uriString)) {
                    byUri[dl.uriString] = SavedTrackEntity(
                        uriString = dl.uriString,
                        trackId = dl.trackId,
                        title = dl.title,
                        artist = dl.artist,
                        album = dl.album,
                        albumArtUriString = dl.albumArtUriString,
                        folderPath = "Meld Downloads",
                        folderName = "Downloads",
                        durationMs = dl.durationMs,
                        mimeType = dl.mimeType,
                        formatLabel = dl.formatLabel,
                        sampleRateHz = dl.sampleRateHz,
                        bitDepth = dl.bitDepth,
                        bitrateKbps = dl.bitrateKbps,
                        channels = dl.channels,
                        fileSizeBytes = dl.fileSizeBytes,
                        isDownloaded = true,
                        isRemoteStream = true,
                        updatedAt = dl.downloadedAt
                    )
                }
            }

            byUri.values.forEach { entity ->
                if (upsertSavedTrack(entity).isSuccess) pushedCount++
            }

            dao.getSavedAlbumsOnce().forEach { album ->
                upsertSavedAlbum(album)
            }

            val tracksById = allVisibleTracks.associateBy { it.id } +
                byUri.values.associate {
                    it.trackId to AudioTrackItem(
                        id = it.trackId,
                        contentUri = it.uriString.toUri(),
                        title = it.title,
                        artist = it.artist,
                        album = it.album,
                        albumId = it.albumId,
                        albumArtUri = null,
                        folderPath = it.folderPath,
                        folderName = it.folderName,
                        durationMs = it.durationMs,
                        mimeType = it.mimeType,
                        formatLabel = it.formatLabel,
                        sampleRateHz = it.sampleRateHz,
                        bitDepth = it.bitDepth,
                        bitrateKbps = it.bitrateKbps,
                        channels = it.channels,
                        fileSizeBytes = it.fileSizeBytes,
                        dateAddedSec = it.dateAddedSec
                    )
                }

            dao.getAllPlaylistsOnce().forEach { pl ->
                val refs = dao.getPlaylistTrackCrossRefsOnce(pl.id)
                val uriKeys = refs.mapNotNull { ref ->
                    tracksById[ref.trackId]?.contentUri?.toString()
                        ?: dao.getSavedTrackById(ref.trackId)?.uriString
                }
                upsertPlaylist(pl.name, uriKeys)
            }

            Result.success(pushedCount)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun mergeCloudTracksIntoLocal(dao: MeldDao, docs: List<SyncedTrackDoc>) {
        docs.forEach { doc ->
            if (doc.uriKey.isBlank()) return@forEach
            val existing = dao.getSavedTrackByUri(doc.uriKey)
            val resolvedTrackId = existing?.trackId ?: doc.trackId.takeIf { it != 0L }
                ?: MusicLibraryRepository.stableTrackIdForUri(doc.uriKey)
            val localDl = dao.getDownloadedTrackByUri(doc.uriKey)
            val hasLocalFile = localDl?.status == "COMPLETED" &&
                java.io.File(localDl.localFilePath).let { it.exists() && it.length() > 0L }

            // Never re-insert dead app-private file:// URIs (e.g. meld_uploads/up_*.mp3 from old installs)
            if (!doc.remoteStream && MusicLibraryRepository.isLocalFileUriMissing(doc.uriKey) && !hasLocalFile) {
                if (existing != null) {
                    dao.deleteSavedTrack(doc.uriKey)
                }
                return@forEach
            }

            val mergedLiked = doc.liked || (existing?.isLiked == true)
            val mergedUploaded = doc.uploaded || (existing?.isUploaded == true)
            val mergedDownloaded = hasLocalFile || doc.downloaded || (existing?.isDownloaded == true)

            dao.upsertSavedTrack(
                SavedTrackEntity(
                    uriString = doc.uriKey,
                    trackId = resolvedTrackId,
                    title = doc.title.ifBlank { existing?.title ?: "Untitled" },
                    artist = doc.artist.ifBlank { existing?.artist ?: "Artist" },
                    album = doc.album.ifBlank { existing?.album ?: "Album" },
                    albumId = existing?.albumId ?: 0L,
                    albumArtUriString = doc.albumArtUrl ?: existing?.albumArtUriString,
                    folderPath = when {
                        hasLocalFile -> "Meld Downloads"
                        mergedUploaded -> "Uploaded Audio"
                        doc.remoteStream -> "Meld Cloud Sync"
                        else -> existing?.folderPath ?: "Meld Library"
                    },
                    folderName = when {
                        hasLocalFile -> "Downloads"
                        mergedUploaded -> "Uploaded Audio"
                        doc.remoteStream -> "Cloud Sync"
                        else -> existing?.folderName ?: "Meld Library"
                    },
                    durationMs = doc.durationMs.takeIf { it > 0L } ?: (existing?.durationMs ?: 0L),
                    mimeType = doc.mimeType,
                    formatLabel = doc.formatLabel,
                    sampleRateHz = doc.sampleRateHz.toInt(),
                    bitDepth = doc.bitDepth.toInt(),
                    bitrateKbps = doc.bitrateKbps.toInt(),
                    channels = doc.channels.toInt(),
                    fileSizeBytes = doc.fileSizeBytes,
                    dateAddedSec = existing?.dateAddedSec ?: (System.currentTimeMillis() / 1000L),
                    isLiked = mergedLiked,
                    isUploaded = mergedUploaded,
                    isDownloaded = mergedDownloaded,
                    isRemoteStream = doc.remoteStream,
                    streamSourceLabel = doc.streamSourceLabel ?: existing?.streamSourceLabel,
                    updatedAt = doc.updatedAt?.toDate()?.time ?: System.currentTimeMillis()
                )
            )
            if (mergedLiked) {
                dao.addFavorite(FavoriteTrackEntity(resolvedTrackId))
            }
        }
    }

    suspend fun mergeCloudAlbumsIntoLocal(dao: MeldDao, docs: List<SyncedAlbumDoc>) {
        docs.forEach { doc ->
            if (!doc.saved || doc.title.isBlank()) return@forEach
            val key = MusicLibraryRepository.albumKey(doc.title, doc.artist)
            dao.upsertSavedAlbum(
                SavedAlbumEntity(
                    albumKey = key,
                    title = doc.title,
                    artist = doc.artist,
                    artUriString = doc.artUrl,
                    trackCount = doc.trackCount.toInt(),
                    totalDurationMs = doc.totalDurationMs,
                    hasHiRes = doc.hiRes,
                    savedAt = doc.updatedAt?.toDate()?.time ?: System.currentTimeMillis()
                )
            )
        }
    }

    suspend fun mergeCloudPlaylistsIntoLocal(dao: MeldDao, docs: List<SyncedPlaylistDoc>) {
        docs.forEach { doc ->
            if (doc.name.isBlank()) return@forEach
            val existing = dao.getPlaylistByName(doc.name)
            val playlistId = existing?.id ?: dao.insertPlaylist(
                PlaylistEntity(
                    name = doc.name,
                    createdAt = doc.createdAt?.toDate()?.time ?: System.currentTimeMillis()
                )
            )
            val existingRefs = dao.getPlaylistTrackCrossRefsOnce(playlistId)
            var nextPos = (existingRefs.maxOfOrNull { it.position } ?: -1) + 1
            val existingIds = existingRefs.map { it.trackId }.toMutableSet()

            doc.trackKeys.forEach { uriKey ->
                val trackId = dao.getSavedTrackByUri(uriKey)?.trackId
                    ?: MusicLibraryRepository.stableTrackIdForUri(uriKey)
                if (!existingIds.contains(trackId)) {
                    dao.addTrackToPlaylist(
                        PlaylistTrackCrossRef(
                            playlistId = playlistId,
                            trackId = trackId,
                            position = nextPos++
                        )
                    )
                    existingIds.add(trackId)
                }
            }
        }
    }

    private fun SavedAlbumEntity.artUrlOrNull(): String? {
        return artUriString?.takeIf { it.startsWith("http://") || it.startsWith("https://") }?.take(1000)
    }
}
