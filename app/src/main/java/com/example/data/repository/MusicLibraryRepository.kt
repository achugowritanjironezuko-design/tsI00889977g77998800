package com.example.data.repository

import android.content.ContentUris
import android.content.Context
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.DocumentsContract
import android.provider.MediaStore
import android.provider.OpenableColumns
import androidx.core.net.toUri
import com.example.data.local.DownloadedTrackEntity
import com.example.data.local.FavoriteTrackEntity
import com.example.data.local.ImportedUriEntity
import com.example.data.local.LocalMusicFileDao
import com.example.data.local.LocalMusicFileEntity
import com.example.data.local.MeldDao
import com.example.data.local.PlaylistEntity
import com.example.data.local.PlaylistTrackCrossRef
import com.example.data.local.SavedAlbumEntity
import com.example.data.local.SavedTrackEntity
import com.example.data.model.AlbumGroup
import com.example.data.model.AudioTrackItem
import com.example.data.model.DownloadStatus
import com.example.data.model.PlaylistWithCount
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.net.URI
import java.security.MessageDigest
import kotlin.math.abs

class MusicLibraryRepository(
    private val context: Context,
    private val dao: MeldDao,
    private val localMusicFileDao: LocalMusicFileDao? = null
) {
    private val localFilesFlowInternal: Flow<List<LocalMusicFileEntity>> =
        localMusicFileDao?.getAllLocalMusicFiles() ?: flowOf(emptyList())

    val favoriteIdsFlow: Flow<Set<Long>> = dao.getFavoriteTrackIds().map { it.toSet() }

    val cachedLocalMusicFilesFlow: Flow<List<AudioTrackItem>> = combine(
        localFilesFlowInternal,
        favoriteIdsFlow
    ) { files, favorites ->
        files.mapNotNull { f ->
            val uriStr = f.contentUriString.ifBlank { f.path }
            if (isLocalFileUriMissing(uriStr)) null else f.toAudioTrackItem(isFavorite = favorites.contains(f.trackId))
        }
    }

    val playlistsFlow: Flow<List<PlaylistWithCount>> = combine(
        dao.getAllPlaylists(),
        dao.getAllPlaylistTrackCrossRefs()
    ) { playlists, refs ->
        val countsByPlaylist = refs.groupingBy { it.playlistId }.eachCount()
        playlists.map { pl ->
            PlaylistWithCount(
                id = pl.id,
                name = pl.name,
                trackCount = countsByPlaylist[pl.id] ?: 0,
                createdAt = pl.createdAt
            )
        }
    }

    val allPlaylistRefsFlow: Flow<List<PlaylistTrackCrossRef>> = dao.getAllPlaylistTrackCrossRefs()

    val savedAlbumsFlow: Flow<List<SavedAlbumEntity>> = dao.getSavedAlbumsFlow()

    val downloadedTracksFlow: Flow<List<DownloadedTrackEntity>> = dao.getDownloadedTracksFlow()

    val totalDownloadedBytesFlow: Flow<Long> = dao.getTotalDownloadedBytesFlow()

    val importedTracksFlow: Flow<List<AudioTrackItem>> = combine(
        dao.getImportedUris(),
        favoriteIdsFlow,
        localFilesFlowInternal
    ) { imported, favorites, localFiles ->
        imported.mapNotNull { item ->
            val stableId = stableTrackIdForUri(item.uriString)
            if (isLocalFileUriMissing(item.uriString)) {
                val matched = matchLocalTrackByMetadata(
                    title = item.title,
                    artist = item.artist,
                    candidates = localFiles,
                    uriKeyHint = item.uriString
                ) ?: return@mapNotNull null
                return@mapNotNull matched.toAudioTrackItem(
                    isFavorite = favorites.contains(stableId) || favorites.contains(matched.trackId)
                )
            }
            val parsedUri = item.uriString.toUri()
            val artFile = artworkCacheFile(item.uriString)
            val artUri = if (artFile.exists() && artFile.length() > 0L) Uri.fromFile(artFile) else null
            AudioTrackItem(
                id = stableId,
                contentUri = parsedUri,
                title = item.title,
                artist = item.artist,
                album = item.album,
                albumId = 0L,
                albumArtUri = artUri,
                folderPath = "Uploaded Audio",
                folderName = "Uploaded Audio",
                durationMs = item.durationMs,
                mimeType = item.mimeType,
                formatLabel = formatLabelFromMime(item.mimeType, item.title),
                sampleRateHz = item.sampleRateHz,
                bitDepth = item.bitDepth,
                bitrateKbps = item.bitrateKbps,
                channels = item.channels,
                fileSizeBytes = item.fileSizeBytes,
                dateAddedSec = item.addedAt / 1000L,
                isFavorite = favorites.contains(stableId),
                isRemoteStream = false,
                streamSourceLabel = "UPLOADED",
                isUploaded = true,
                localFilePath = parsedUri.takeIf { it.scheme == "file" }?.path
            )
        }
    }

    val savedTracksFlow: Flow<List<AudioTrackItem>> = combine(
        dao.getSavedTracksFlow(),
        favoriteIdsFlow,
        localFilesFlowInternal
    ) { savedList, favorites, localFiles ->
        savedList.mapNotNull { s ->
            if (isLocalFileUriMissing(s.uriString)) {
                val matched = matchLocalTrackByMetadata(
                    title = s.title,
                    artist = s.artist,
                    candidates = localFiles,
                    uriKeyHint = s.uriString
                ) ?: return@mapNotNull null
                return@mapNotNull matched.toAudioTrackItem(
                    isFavorite = s.isLiked || favorites.contains(s.trackId) || favorites.contains(matched.trackId)
                )
            }
            val uri = s.uriString.toUri()
            val localFileExists = uri.scheme == "file" &&
                uri.path?.let { File(it).let { f -> f.exists() && f.length() > 0L } } == true
            AudioTrackItem(
                id = s.trackId,
                contentUri = uri,
                title = s.title,
                artist = s.artist,
                album = s.album,
                albumId = s.albumId,
                albumArtUri = s.albumArtUriString?.takeIf { it.isNotBlank() }?.toUri(),
                folderPath = s.folderPath,
                folderName = s.folderName,
                durationMs = s.durationMs,
                mimeType = s.mimeType,
                formatLabel = s.formatLabel,
                sampleRateHz = s.sampleRateHz,
                bitDepth = s.bitDepth,
                bitrateKbps = s.bitrateKbps,
                channels = s.channels,
                fileSizeBytes = s.fileSizeBytes,
                dateAddedSec = s.dateAddedSec,
                isFavorite = s.isLiked || favorites.contains(s.trackId),
                isRemoteStream = s.isRemoteStream,
                streamSourceLabel = s.streamSourceLabel,
                isDownloaded = s.isDownloaded && (!uri.scheme.equals("file", true) || localFileExists),
                isUploaded = s.isUploaded,
                localFilePath = uri.takeIf { localFileExists }?.path,
                downloadStatus = if (s.isDownloaded) DownloadStatus.COMPLETED else DownloadStatus.NONE,
                downloadProgress = if (s.isDownloaded) 1f else 0f
            )
        }
    }

    suspend fun scanDeviceMediaStore(safTreeUris: List<String> = emptyList()): List<AudioTrackItem> = withContext(Dispatchers.IO) {
        val tracks = mutableListOf<AudioTrackItem>()
        val localEntities = mutableListOf<LocalMusicFileEntity>()
        val seenPaths = HashSet<String>()
        val seenUris = HashSet<String>()
        val cachedByUri = localMusicFileDao?.getAllLocalMusicFilesOnce().orEmpty()
            .associateBy { it.contentUriString }

        val audioCollection = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL)
        } else {
            MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
        }

        val audioProjection = buildList {
            add(MediaStore.Audio.Media._ID)
            add(MediaStore.Audio.Media.TITLE)
            add(MediaStore.Audio.Media.DISPLAY_NAME)
            add(MediaStore.Audio.Media.ARTIST)
            add(MediaStore.Audio.Media.ALBUM)
            add(MediaStore.Audio.Media.ALBUM_ID)
            add(MediaStore.Audio.Media.DURATION)
            add(MediaStore.Audio.Media.MIME_TYPE)
            add(MediaStore.Audio.Media.SIZE)
            add(MediaStore.Audio.Media.DATE_ADDED)
            add(MediaStore.Audio.Media.DATA)
            add(MediaStore.Audio.Media.IS_MUSIC)
            add(MediaStore.Audio.Media.IS_RINGTONE)
            add(MediaStore.Audio.Media.IS_ALARM)
            add(MediaStore.Audio.Media.IS_NOTIFICATION)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                add(MediaStore.Audio.Media.RELATIVE_PATH)
                add(MediaStore.Audio.Media.IS_AUDIOBOOK)
                add(MediaStore.Audio.Media.IS_PODCAST)
            }
        }.toTypedArray()

        val sortOrder = "${MediaStore.Audio.Media.TITLE} ASC"
        var audioQuerySucceeded = false

        try {
            // Query all MediaStore.Audio entries (songs, audiobooks, stories, podcasts, recordings)
            // so stories & audiobooks with IS_MUSIC=0 or unindexed DURATION=0 are never dropped.
            context.contentResolver.query(audioCollection, audioProjection, null, null, sortOrder)?.use { cursor ->
                audioQuerySucceeded = true
                val idCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media._ID)
                val titleCol = cursor.getColumnIndex(MediaStore.Audio.Media.TITLE)
                val displayNameCol = cursor.getColumnIndex(MediaStore.Audio.Media.DISPLAY_NAME)
                val artistCol = cursor.getColumnIndex(MediaStore.Audio.Media.ARTIST)
                val albumCol = cursor.getColumnIndex(MediaStore.Audio.Media.ALBUM)
                val albumIdCol = cursor.getColumnIndex(MediaStore.Audio.Media.ALBUM_ID)
                val durationCol = cursor.getColumnIndex(MediaStore.Audio.Media.DURATION)
                val mimeCol = cursor.getColumnIndex(MediaStore.Audio.Media.MIME_TYPE)
                val sizeCol = cursor.getColumnIndex(MediaStore.Audio.Media.SIZE)
                val dateCol = cursor.getColumnIndex(MediaStore.Audio.Media.DATE_ADDED)
                val dataCol = cursor.getColumnIndex(MediaStore.Audio.Media.DATA)
                val isMusicCol = cursor.getColumnIndex(MediaStore.Audio.Media.IS_MUSIC)
                val isRingtoneCol = cursor.getColumnIndex(MediaStore.Audio.Media.IS_RINGTONE)
                val isAlarmCol = cursor.getColumnIndex(MediaStore.Audio.Media.IS_ALARM)
                val isNotifCol = cursor.getColumnIndex(MediaStore.Audio.Media.IS_NOTIFICATION)
                val relCol = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    cursor.getColumnIndex(MediaStore.Audio.Media.RELATIVE_PATH)
                } else -1
                val isAudiobookCol = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    cursor.getColumnIndex(MediaStore.Audio.Media.IS_AUDIOBOOK)
                } else -1
                val isPodcastCol = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    cursor.getColumnIndex(MediaStore.Audio.Media.IS_PODCAST)
                } else -1

                while (cursor.moveToNext()) {
                    val id = cursor.getLong(idCol)
                    val size = if (sizeCol >= 0) cursor.getLong(sizeCol) else 0L
                    val rawDuration = if (durationCol >= 0) cursor.getLong(durationCol) else 0L
                    val rawPath = if (dataCol >= 0) cursor.getString(dataCol) else null
                    val relPath = if (relCol >= 0) cursor.getString(relCol) else null
                    val displayName = if (displayNameCol >= 0) cursor.getString(displayNameCol) else null
                    val mime = (if (mimeCol >= 0) cursor.getString(mimeCol) else null) ?: "audio/*"

                    val isMusic = isMusicCol >= 0 && cursor.getInt(isMusicCol) != 0
                    val isAudiobook = isAudiobookCol >= 0 && cursor.getInt(isAudiobookCol) != 0
                    val isPodcast = isPodcastCol >= 0 && cursor.getInt(isPodcastCol) != 0
                    val isSystemTone = ((isRingtoneCol >= 0 && cursor.getInt(isRingtoneCol) != 0) ||
                        (isAlarmCol >= 0 && cursor.getInt(isAlarmCol) != 0) ||
                        (isNotifCol >= 0 && cursor.getInt(isNotifCol) != 0)) && !isMusic && !isAudiobook && !isPodcast

                    if (isSystemTone && (size < 250_000L || isSystemUiSoundPath(rawPath ?: relPath))) {
                        continue
                    }
                    if (size <= 0L && rawPath.isNullOrBlank()) continue
                    if (rawDuration in 1L..999L && size < 32_768L) continue

                    val contentUri = ContentUris.withAppendedId(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, id)
                    val uriStr = contentUri.toString()
                    val normPath = rawPath?.trim()?.lowercase()?.takeIf { it.isNotBlank() }

                    val rawTitle = if (titleCol >= 0) cursor.getString(titleCol) else null
                    val title = cleanTrackTitle(rawTitle, displayName, rawPath)
                    val rawArtist = if (artistCol >= 0) cursor.getString(artistCol) else null
                    val artist = rawArtist?.takeIf { it.isNotBlank() && it != "<unknown>" }
                        ?: when {
                            isAudiobook -> "Audiobook / Story"
                            isPodcast -> "Podcast"
                            else -> "Unknown Artist"
                        }
                    val rawAlbum = if (albumCol >= 0) cursor.getString(albumCol) else null
                    val album = rawAlbum?.takeIf { it.isNotBlank() && it != "<unknown>" }
                        ?: folderNameFromPaths(relPath, rawPath)
                    val albumId = if (albumIdCol >= 0) cursor.getLong(albumIdCol) else 0L
                    val dateAdded = if (dateCol >= 0) cursor.getLong(dateCol) else 0L

                    val folderPath = when {
                        !relPath.isNullOrBlank() -> relPath.trimEnd('/')
                        !rawPath.isNullOrBlank() -> File(rawPath).parent ?: "Music"
                        else -> "Music"
                    }
                    val folderName = folderNameFromPaths(relPath, rawPath)
                    val artUri = if (albumId > 0L) {
                        ContentUris.withAppendedId("content://media/external/audio/albumart".toUri(), albumId)
                    } else null

                    val cached = cachedByUri[uriStr]
                    val probed = if (cached != null && cached.fileSizeBytes == size && cached.durationMs >= 1000L && cached.sampleRateHz > 0) {
                        ProbedFormat(
                            sampleRateHz = cached.sampleRateHz,
                            bitDepth = cached.bitDepth,
                            bitrateKbps = cached.bitrateKbps,
                            channels = cached.channels,
                            durationMs = cached.durationMs,
                            hasAudioTrack = true
                        )
                    } else if (rawDuration < 1000L || shouldProbeFormatDeeply(mime, displayName ?: rawPath)) {
                        probeAudioFormat(contentUri, mime, size, rawDuration)
                    } else {
                        fastEstimateFormat(mime, size, rawDuration)
                    }

                    val effectiveDuration = rawDuration.takeIf { it >= 1000L } ?: probed.durationMs
                    if (effectiveDuration in 1L..999L && !probed.hasAudioTrack) continue
                    if (effectiveDuration == 0L && size < 4096L && !probed.hasAudioTrack) continue

                    val formatLabel = formatLabelFromMime(mime, displayName ?: rawPath ?: title)
                    seenUris.add(uriStr)
                    if (normPath != null) seenPaths.add(normPath)

                    val trackItem = AudioTrackItem(
                        id = id,
                        contentUri = contentUri,
                        title = title,
                        artist = artist,
                        album = album,
                        albumId = albumId,
                        albumArtUri = artUri,
                        folderPath = folderPath,
                        folderName = folderName,
                        durationMs = effectiveDuration,
                        mimeType = mime,
                        formatLabel = formatLabel,
                        sampleRateHz = probed.sampleRateHz,
                        bitDepth = probed.bitDepth,
                        bitrateKbps = probed.bitrateKbps,
                        channels = probed.channels,
                        fileSizeBytes = size,
                        dateAddedSec = dateAdded,
                        localFilePath = rawPath?.takeIf { it.isNotBlank() }
                    )
                    tracks.add(trackItem)
                    localEntities.add(
                        LocalMusicFileEntity(
                            path = rawPath?.takeIf { it.isNotBlank() } ?: uriStr,
                            trackId = id,
                            contentUriString = uriStr,
                            title = title,
                            artist = artist,
                            album = album,
                            albumId = albumId,
                            albumArtUriString = artUri?.toString(),
                            folderPath = folderPath,
                            folderName = folderName,
                            durationMs = effectiveDuration,
                            mimeType = mime,
                            formatLabel = formatLabel,
                            sampleRateHz = probed.sampleRateHz,
                            bitDepth = probed.bitDepth,
                            bitrateKbps = probed.bitrateKbps,
                            channels = probed.channels,
                            fileSizeBytes = size,
                            dateAddedSec = dateAdded
                        )
                    )
                }
            }
        } catch (_: SecurityException) {
            // Do not wipe cached entries on transient permission deny
        } catch (_: Exception) {
        }

        val filesQuerySucceeded = scanMediaStoreFilesFallback(
            tracks = tracks,
            localEntities = localEntities,
            seenPaths = seenPaths,
            seenUris = seenUris,
            cachedByUri = cachedByUri
        )

        val videoQuerySucceeded = scanMediaStoreVideoFallback(
            tracks = tracks,
            localEntities = localEntities,
            seenPaths = seenPaths,
            seenUris = seenUris,
            cachedByUri = cachedByUri
        )

        // Scan any persisted Storage Access Framework folders (Downloads, Stories, MP4, SD card)
        if (safTreeUris.isNotEmpty()) {
            scanPersistedSafTrees(
                treeUris = safTreeUris,
                tracks = tracks,
                localEntities = localEntities,
                seenUris = seenUris,
                cachedByUri = cachedByUri
            )
        }

        // Fast direct scan of readable internal storage folders (Download, Music, Podcasts, Audiobooks, Movies)
        // so freshly downloaded MP3/MP4/FLAC/MKV files appear immediately even before MediaStore indexes them.
        scanDirectInternalStorageFolders(
            tracks = tracks,
            localEntities = localEntities,
            seenPaths = seenPaths,
            seenUris = seenUris,
            cachedByUri = cachedByUri
        )

        if (audioQuerySucceeded || filesQuerySucceeded || videoQuerySucceeded || tracks.isNotEmpty()) {
            runCatching {
                localMusicFileDao?.replaceAll(localEntities)
            }
        }
        runCatching {
            cleanupMissingFileTrackRecords()
        }
        tracks.sortedBy { it.title.lowercase() }
    }

    suspend fun cleanupMissingFileTrackRecords() = withContext(Dispatchers.IO) {
        val staleSaved = dao.getSavedTracksOnce().filter { isLocalFileUriMissing(it.uriString) }
        staleSaved.forEach { s ->
            if (!s.isRemoteStream) {
                dao.deleteSavedTrack(s.uriString)
            }
        }
    }

    private fun scanMediaStoreFilesFallback(
        tracks: MutableList<AudioTrackItem>,
        localEntities: MutableList<LocalMusicFileEntity>,
        seenPaths: MutableSet<String>,
        seenUris: MutableSet<String>,
        cachedByUri: Map<String, LocalMusicFileEntity>
    ): Boolean {
        val filesUri = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            MediaStore.Files.getContentUri(MediaStore.VOLUME_EXTERNAL)
        } else {
            MediaStore.Files.getContentUri("external")
        }
        val projection = buildList {
            add(MediaStore.Files.FileColumns._ID)
            add(MediaStore.Files.FileColumns.TITLE)
            add(MediaStore.Files.FileColumns.DISPLAY_NAME)
            add(MediaStore.Files.FileColumns.MIME_TYPE)
            add(MediaStore.Files.FileColumns.SIZE)
            add(MediaStore.Files.FileColumns.DATE_ADDED)
            add(MediaStore.Files.FileColumns.DATA)
            add(MediaStore.Files.FileColumns.MEDIA_TYPE)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                add(MediaStore.Files.FileColumns.RELATIVE_PATH)
                add(MediaStore.Audio.AudioColumns.DURATION)
                add(MediaStore.Audio.AudioColumns.ARTIST)
                add(MediaStore.Audio.AudioColumns.ALBUM)
            }
        }.toTypedArray()

        val extLikes = SUPPORTED_MEDIA_EXTENSIONS.toList()
        val selection = buildString {
            append("(${MediaStore.Files.FileColumns.MIME_TYPE} LIKE 'audio/%'")
            append(" OR ${MediaStore.Files.FileColumns.MIME_TYPE} LIKE 'video/%'")
            append(" OR ${MediaStore.Files.FileColumns.MIME_TYPE} = 'application/ogg'")
            append(" OR ${MediaStore.Files.FileColumns.MIME_TYPE} = 'application/mp4'")
            append(" OR ${MediaStore.Files.FileColumns.MIME_TYPE} = 'application/x-matroska'")
            extLikes.forEach { ext ->
                append(" OR LOWER(${MediaStore.Files.FileColumns.DISPLAY_NAME}) LIKE '%.$ext'")
            }
            append(")")
        }

        var succeeded = false
        try {
            context.contentResolver.query(filesUri, projection, selection, null, null)?.use { cursor ->
                succeeded = true
                val idCol = cursor.getColumnIndexOrThrow(MediaStore.Files.FileColumns._ID)
                val titleCol = cursor.getColumnIndex(MediaStore.Files.FileColumns.TITLE)
                val nameCol = cursor.getColumnIndex(MediaStore.Files.FileColumns.DISPLAY_NAME)
                val mimeCol = cursor.getColumnIndex(MediaStore.Files.FileColumns.MIME_TYPE)
                val sizeCol = cursor.getColumnIndex(MediaStore.Files.FileColumns.SIZE)
                val dateCol = cursor.getColumnIndex(MediaStore.Files.FileColumns.DATE_ADDED)
                val dataCol = cursor.getColumnIndex(MediaStore.Files.FileColumns.DATA)
                val mediaTypeCol = cursor.getColumnIndex(MediaStore.Files.FileColumns.MEDIA_TYPE)
                val relCol = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    cursor.getColumnIndex(MediaStore.Files.FileColumns.RELATIVE_PATH)
                } else -1
                val durationCol = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    cursor.getColumnIndex(MediaStore.Audio.AudioColumns.DURATION)
                } else -1
                val artistCol = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    cursor.getColumnIndex(MediaStore.Audio.AudioColumns.ARTIST)
                } else -1
                val albumCol = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    cursor.getColumnIndex(MediaStore.Audio.AudioColumns.ALBUM)
                } else -1

                while (cursor.moveToNext()) {
                    val id = cursor.getLong(idCol)
                    val displayName = if (nameCol >= 0) cursor.getString(nameCol) else null
                    val rawPath = if (dataCol >= 0) cursor.getString(dataCol) else null
                    val relPath = if (relCol >= 0) cursor.getString(relCol) else null
                    val mime = (if (mimeCol >= 0) cursor.getString(mimeCol) else null) ?: "audio/*"
                    val size = if (sizeCol >= 0) cursor.getLong(sizeCol) else 0L
                    if (size <= 4096L) continue
                    if (!isPlayableAudioOrStoryExtension(displayName ?: rawPath, mime)) continue
                    if (isSystemUiSoundPath(rawPath ?: relPath)) continue

                    val normPath = rawPath?.trim()?.lowercase()?.takeIf { it.isNotBlank() }
                    if (normPath != null && seenPaths.contains(normPath)) continue

                    val mediaType = if (mediaTypeCol >= 0) cursor.getInt(mediaTypeCol) else MediaStore.Files.FileColumns.MEDIA_TYPE_NONE
                    val audioEquivalentUri = ContentUris.withAppendedId(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, id).toString()
                    val videoEquivalentUri = ContentUris.withAppendedId(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, id).toString()
                    val fileEquivalentUri = ContentUris.withAppendedId(filesUri, id).toString()
                    if (seenUris.contains(audioEquivalentUri) || seenUris.contains(videoEquivalentUri) || seenUris.contains(fileEquivalentUri)) {
                        continue
                    }

                    val candidateUris = when (mediaType) {
                        MediaStore.Files.FileColumns.MEDIA_TYPE_AUDIO -> listOf(
                            ContentUris.withAppendedId(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, id),
                            ContentUris.withAppendedId(filesUri, id)
                        )
                        MediaStore.Files.FileColumns.MEDIA_TYPE_VIDEO -> listOf(
                            ContentUris.withAppendedId(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, id),
                            ContentUris.withAppendedId(filesUri, id)
                        )
                        else -> listOf(
                            ContentUris.withAppendedId(filesUri, id),
                            ContentUris.withAppendedId(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, id),
                            ContentUris.withAppendedId(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, id)
                        )
                    }

                    val playableUri = candidateUris.firstOrNull { canOpenUri(it) }
                        ?: rawPath?.takeIf { it.isNotBlank() }?.let { File(it) }
                            ?.takeIf { it.exists() && it.canRead() && it.length() > 0L }
                            ?.let { Uri.fromFile(it) }
                        ?: continue

                    val uriStr = playableUri.toString()
                    if (seenUris.contains(uriStr)) continue

                    val rawDuration = if (durationCol >= 0) cursor.getLong(durationCol) else 0L
                    val cached = cachedByUri[uriStr]
                    val probed = if (cached != null && cached.fileSizeBytes == size && cached.sampleRateHz > 0) {
                        ProbedFormat(
                            sampleRateHz = cached.sampleRateHz,
                            bitDepth = cached.bitDepth,
                            bitrateKbps = cached.bitrateKbps,
                            channels = cached.channels,
                            durationMs = cached.durationMs,
                            hasAudioTrack = true,
                            sawAnyTrack = true
                        )
                    } else if (rawDuration >= 1000L) {
                        fastEstimateFormat(mime, size, rawDuration)
                    } else {
                        probeAudioFormat(playableUri, mime, size, rawDuration)
                    }

                    if (probed.sawAnyTrack && !probed.hasAudioTrack && mime.startsWith("video/", ignoreCase = true)) continue

                    val rawTitle = if (titleCol >= 0) cursor.getString(titleCol) else null
                    val title = cleanTrackTitle(rawTitle, displayName, rawPath)
                    val folderName = folderNameFromPaths(relPath, rawPath)
                    val folderPath = when {
                        !relPath.isNullOrBlank() -> relPath.trimEnd('/')
                        !rawPath.isNullOrBlank() -> File(rawPath).parent ?: "Storage"
                        else -> folderName
                    }
                    val rawArtist = if (artistCol >= 0) cursor.getString(artistCol) else null
                    val artist = rawArtist?.takeIf { it.isNotBlank() && it != "<unknown>" }
                        ?: if (folderName.contains("story", true) || folderName.contains("audiobook", true)) {
                            "Story / Audiobook"
                        } else {
                            "Local Storage"
                        }
                    val rawAlbum = if (albumCol >= 0) cursor.getString(albumCol) else null
                    val album = rawAlbum?.takeIf { it.isNotBlank() && it != "<unknown>" } ?: folderName
                    val dateAdded = if (dateCol >= 0) cursor.getLong(dateCol) else (System.currentTimeMillis() / 1000L)
                    val effectiveDuration = rawDuration.takeIf { it >= 1000L } ?: probed.durationMs
                    val formatLabel = formatLabelFromMime(mime, displayName ?: rawPath ?: title)
                    val stableId = stableTrackIdForUri(uriStr)

                    seenUris.add(uriStr)
                    if (normPath != null) seenPaths.add(normPath)

                    tracks.add(
                        AudioTrackItem(
                            id = stableId,
                            contentUri = playableUri,
                            title = title,
                            artist = artist,
                            album = album,
                            albumId = 0L,
                            albumArtUri = null,
                            folderPath = folderPath,
                            folderName = folderName,
                            durationMs = effectiveDuration,
                            mimeType = mime,
                            formatLabel = formatLabel,
                            sampleRateHz = probed.sampleRateHz,
                            bitDepth = probed.bitDepth,
                            bitrateKbps = probed.bitrateKbps,
                            channels = probed.channels,
                            fileSizeBytes = size,
                            dateAddedSec = dateAdded,
                            localFilePath = rawPath?.takeIf { it.isNotBlank() }
                        )
                    )
                    localEntities.add(
                        LocalMusicFileEntity(
                            path = rawPath?.takeIf { it.isNotBlank() } ?: uriStr,
                            trackId = stableId,
                            contentUriString = uriStr,
                            title = title,
                            artist = artist,
                            album = album,
                            albumId = 0L,
                            albumArtUriString = null,
                            folderPath = folderPath,
                            folderName = folderName,
                            durationMs = effectiveDuration,
                            mimeType = mime,
                            formatLabel = formatLabel,
                            sampleRateHz = probed.sampleRateHz,
                            bitDepth = probed.bitDepth,
                            bitrateKbps = probed.bitrateKbps,
                            channels = probed.channels,
                            fileSizeBytes = size,
                            dateAddedSec = dateAdded
                        )
                    )
                }
            }
        } catch (_: Throwable) {
        }
        return succeeded
    }

    private fun scanMediaStoreVideoFallback(
        tracks: MutableList<AudioTrackItem>,
        localEntities: MutableList<LocalMusicFileEntity>,
        seenPaths: MutableSet<String>,
        seenUris: MutableSet<String>,
        cachedByUri: Map<String, LocalMusicFileEntity>
    ): Boolean {
        val videoCollection = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL)
        } else {
            MediaStore.Video.Media.EXTERNAL_CONTENT_URI
        }
        val projection = buildList {
            add(MediaStore.Video.Media._ID)
            add(MediaStore.Video.Media.TITLE)
            add(MediaStore.Video.Media.DISPLAY_NAME)
            add(MediaStore.Video.Media.MIME_TYPE)
            add(MediaStore.Video.Media.SIZE)
            add(MediaStore.Video.Media.DATE_ADDED)
            add(MediaStore.Video.Media.DATA)
            add(MediaStore.Video.Media.DURATION)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                add(MediaStore.Video.Media.RELATIVE_PATH)
                add(MediaStore.Video.Media.ARTIST)
                add(MediaStore.Video.Media.ALBUM)
            }
        }.toTypedArray()

        var succeeded = false
        try {
            // Query all video/media containers (MP4, MKV, WebM, MOV, AVI, M4V, TS, 3GP) that carry an audio stream.
            context.contentResolver.query(videoCollection, projection, null, null, null)?.use { cursor ->
                succeeded = true
                val idCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media._ID)
                val titleCol = cursor.getColumnIndex(MediaStore.Video.Media.TITLE)
                val nameCol = cursor.getColumnIndex(MediaStore.Video.Media.DISPLAY_NAME)
                val mimeCol = cursor.getColumnIndex(MediaStore.Video.Media.MIME_TYPE)
                val sizeCol = cursor.getColumnIndex(MediaStore.Video.Media.SIZE)
                val dateCol = cursor.getColumnIndex(MediaStore.Video.Media.DATE_ADDED)
                val dataCol = cursor.getColumnIndex(MediaStore.Video.Media.DATA)
                val durationCol = cursor.getColumnIndex(MediaStore.Video.Media.DURATION)
                val relCol = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    cursor.getColumnIndex(MediaStore.Video.Media.RELATIVE_PATH)
                } else -1
                val artistCol = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    cursor.getColumnIndex(MediaStore.Video.Media.ARTIST)
                } else -1
                val albumCol = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    cursor.getColumnIndex(MediaStore.Video.Media.ALBUM)
                } else -1

                while (cursor.moveToNext()) {
                    val id = cursor.getLong(idCol)
                    val displayName = if (nameCol >= 0) cursor.getString(nameCol) else null
                    val rawPath = if (dataCol >= 0) cursor.getString(dataCol) else null
                    val relPath = if (relCol >= 0) cursor.getString(relCol) else null
                    val mime = (if (mimeCol >= 0) cursor.getString(mimeCol) else null) ?: "video/mp4"
                    val size = if (sizeCol >= 0) cursor.getLong(sizeCol) else 0L
                    if (size <= 4096L) continue
                    if (isSystemUiSoundPath(rawPath ?: relPath)) continue

                    val normPath = rawPath?.trim()?.lowercase()?.takeIf { it.isNotBlank() }
                    if (normPath != null && seenPaths.contains(normPath)) continue

                    val contentUri = ContentUris.withAppendedId(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, id)
                    val uriStr = contentUri.toString()
                    if (seenUris.contains(uriStr)) continue
                    if (!canOpenUri(contentUri)) continue

                    val rawDuration = if (durationCol >= 0) cursor.getLong(durationCol) else 0L
                    val cached = cachedByUri[uriStr]
                    val probed = if (cached != null && cached.fileSizeBytes == size && cached.sampleRateHz > 0) {
                        ProbedFormat(
                            sampleRateHz = cached.sampleRateHz,
                            bitDepth = cached.bitDepth,
                            bitrateKbps = cached.bitrateKbps,
                            channels = cached.channels,
                            durationMs = cached.durationMs,
                            hasAudioTrack = true,
                            sawAnyTrack = true
                        )
                    } else if (rawDuration >= 1000L) {
                        fastEstimateFormat(mime, size, rawDuration)
                    } else {
                        probeAudioFormat(contentUri, mime, size, rawDuration)
                    }
                    if (probed.sawAnyTrack && !probed.hasAudioTrack) continue

                    val rawTitle = if (titleCol >= 0) cursor.getString(titleCol) else null
                    val title = cleanTrackTitle(rawTitle, displayName, rawPath)
                    val folderName = folderNameFromPaths(relPath, rawPath)
                    val folderPath = when {
                        !relPath.isNullOrBlank() -> relPath.trimEnd('/')
                        !rawPath.isNullOrBlank() -> File(rawPath).parent ?: "MP4 Audio"
                        else -> folderName
                    }
                    val rawArtist = if (artistCol >= 0) cursor.getString(artistCol) else null
                    val artist = rawArtist?.takeIf { it.isNotBlank() && it != "<unknown>" } ?: "Media Container / Story"
                    val rawAlbum = if (albumCol >= 0) cursor.getString(albumCol) else null
                    val album = rawAlbum?.takeIf { it.isNotBlank() && it != "<unknown>" } ?: folderName
                    val dateAdded = if (dateCol >= 0) cursor.getLong(dateCol) else (System.currentTimeMillis() / 1000L)
                    val effectiveDuration = rawDuration.takeIf { it >= 1000L } ?: probed.durationMs
                    val formatLabel = formatLabelFromMime(mime, displayName ?: rawPath ?: title)
                    val stableId = stableTrackIdForUri(uriStr)

                    seenUris.add(uriStr)
                    if (normPath != null) seenPaths.add(normPath)

                    tracks.add(
                        AudioTrackItem(
                            id = stableId,
                            contentUri = contentUri,
                            title = title,
                            artist = artist,
                            album = album,
                            albumId = 0L,
                            albumArtUri = null,
                            folderPath = folderPath,
                            folderName = folderName,
                            durationMs = effectiveDuration,
                            mimeType = mime,
                            formatLabel = formatLabel,
                            sampleRateHz = probed.sampleRateHz,
                            bitDepth = probed.bitDepth,
                            bitrateKbps = probed.bitrateKbps,
                            channels = probed.channels,
                            fileSizeBytes = size,
                            dateAddedSec = dateAdded,
                            localFilePath = rawPath?.takeIf { it.isNotBlank() }
                        )
                    )
                    localEntities.add(
                        LocalMusicFileEntity(
                            path = rawPath?.takeIf { it.isNotBlank() } ?: uriStr,
                            trackId = stableId,
                            contentUriString = uriStr,
                            title = title,
                            artist = artist,
                            album = album,
                            albumId = 0L,
                            albumArtUriString = null,
                            folderPath = folderPath,
                            folderName = folderName,
                            durationMs = effectiveDuration,
                            mimeType = mime,
                            formatLabel = formatLabel,
                            sampleRateHz = probed.sampleRateHz,
                            bitDepth = probed.bitDepth,
                            bitrateKbps = probed.bitrateKbps,
                            channels = probed.channels,
                            fileSizeBytes = size,
                            dateAddedSec = dateAdded
                        )
                    )
                }
            }
        } catch (_: Throwable) {
        }
        return succeeded
    }

    private fun scanPersistedSafTrees(
        treeUris: List<String>,
        tracks: MutableList<AudioTrackItem>,
        localEntities: MutableList<LocalMusicFileEntity>,
        seenUris: MutableSet<String>,
        cachedByUri: Map<String, LocalMusicFileEntity>
    ) {
        val docColumns = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_MIME_TYPE,
            DocumentsContract.Document.COLUMN_SIZE
        )

        fun walkTree(treeUri: Uri, parentDocId: String, folderName: String, depth: Int) {
            if (depth > 5) return
            val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, parentDocId)
            runCatching {
                context.contentResolver.query(childrenUri, docColumns, null, null, null)?.use { c ->
                    val idIdx = c.getColumnIndex(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
                    val nameIdx = c.getColumnIndex(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
                    val mimeIdx = c.getColumnIndex(DocumentsContract.Document.COLUMN_MIME_TYPE)
                    val sizeIdx = c.getColumnIndex(DocumentsContract.Document.COLUMN_SIZE)
                    while (c.moveToNext()) {
                        val docId = if (idIdx >= 0) c.getString(idIdx) else continue
                        val name = (if (nameIdx >= 0) c.getString(nameIdx) else null) ?: continue
                        val mime = (if (mimeIdx >= 0) c.getString(mimeIdx) else null) ?: "application/octet-stream"
                        val size = if (sizeIdx >= 0) c.getLong(sizeIdx) else 0L

                        if (mime == DocumentsContract.Document.MIME_TYPE_DIR) {
                            walkTree(treeUri, docId, name, depth + 1)
                            continue
                        }
                        if (size in 1L..2048L) continue
                        if (!isPlayableAudioOrStoryExtension(name, mime)) continue

                        val docUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, docId)
                        val uriStr = docUri.toString()
                        if (seenUris.contains(uriStr)) continue

                        val cached = cachedByUri[uriStr]
                        var title = name.substringBeforeLast('.').ifBlank { name }
                        var artist = if (folderName.contains("story", true) || folderName.contains("audiobook", true)) {
                            "Story / Audiobook"
                        } else {
                            "Folder Audio"
                        }
                        var album = folderName.ifBlank { "Device Folder" }
                        var duration = cached?.durationMs ?: 0L

                        if (cached == null || cached.fileSizeBytes != size) {
                            val retriever = MediaMetadataRetriever()
                            try {
                                retriever.setDataSource(context, docUri)
                                retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE)
                                    ?.takeIf { it.isNotBlank() }?.let { title = it }
                                retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST)
                                    ?.takeIf { it.isNotBlank() }?.let { artist = it }
                                retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUM)
                                    ?.takeIf { it.isNotBlank() }?.let { album = it }
                                retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                                    ?.toLongOrNull()?.let { duration = it }
                            } catch (_: Exception) {
                            } finally {
                                runCatching { retriever.release() }
                            }
                        } else {
                            title = cached.title
                            artist = cached.artist
                            album = cached.album
                        }

                        val probed = if (cached != null && cached.fileSizeBytes == size && cached.sampleRateHz > 0) {
                            ProbedFormat(
                                sampleRateHz = cached.sampleRateHz,
                                bitDepth = cached.bitDepth,
                                bitrateKbps = cached.bitrateKbps,
                                channels = cached.channels,
                                durationMs = duration,
                                hasAudioTrack = true
                            )
                        } else {
                            probeAudioFormat(docUri, mime, size, duration)
                        }
                        if (!probed.hasAudioTrack && mime.startsWith("video/", true)) continue

                        val effectiveDuration = duration.takeIf { it >= 1000L } ?: probed.durationMs
                        val formatLabel = formatLabelFromMime(mime, name)
                        val stableId = stableTrackIdForUri(uriStr)
                        seenUris.add(uriStr)

                        tracks.add(
                            AudioTrackItem(
                                id = stableId,
                                contentUri = docUri,
                                title = title,
                                artist = artist,
                                album = album,
                                albumId = 0L,
                                albumArtUri = null,
                                folderPath = "Folder/$folderName",
                                folderName = folderName,
                                durationMs = effectiveDuration,
                                mimeType = mime,
                                formatLabel = formatLabel,
                                sampleRateHz = probed.sampleRateHz,
                                bitDepth = probed.bitDepth,
                                bitrateKbps = probed.bitrateKbps,
                                channels = probed.channels,
                                fileSizeBytes = size,
                                dateAddedSec = System.currentTimeMillis() / 1000L
                            )
                        )
                        localEntities.add(
                            LocalMusicFileEntity(
                                path = uriStr,
                                trackId = stableId,
                                contentUriString = uriStr,
                                title = title,
                                artist = artist,
                                album = album,
                                albumId = 0L,
                                albumArtUriString = null,
                                folderPath = "Folder/$folderName",
                                folderName = folderName,
                                durationMs = effectiveDuration,
                                mimeType = mime,
                                formatLabel = formatLabel,
                                sampleRateHz = probed.sampleRateHz,
                                bitDepth = probed.bitDepth,
                                bitrateKbps = probed.bitrateKbps,
                                channels = probed.channels,
                                fileSizeBytes = size
                            )
                        )
                    }
                }
            }
        }

        treeUris.forEach { rawTree ->
            val treeUri = runCatching { rawTree.toUri() }.getOrNull() ?: return@forEach
            val rootDocId = runCatching { DocumentsContract.getTreeDocumentId(treeUri) }.getOrNull()
                ?: return@forEach
            val rootName = rootDocId.substringAfterLast(':').substringAfterLast('/').ifBlank { "Scanned Folder" }
            walkTree(treeUri, rootDocId, rootName, 0)
        }
    }

    suspend fun findMatchingLocalTrackUri(
        title: String,
        artist: String,
        durationMs: Long = 0L,
        fileSizeBytes: Long = 0L
    ): Uri? = withContext(Dispatchers.IO) {
        val normTitle = normalizeSearchKey(title)
        if (normTitle.isBlank()) return@withContext null
        val normArtist = normalizeSearchKey(artist)
        val cached = localMusicFileDao?.getAllLocalMusicFilesOnce().orEmpty()
        val match = cached.firstOrNull { item ->
            val t = normalizeSearchKey(item.title)
            val a = normalizeSearchKey(item.artist)
            val titleMatch = t == normTitle || (normTitle.length >= 5 && (t.contains(normTitle) || normTitle.contains(t)))
            if (!titleMatch) return@firstOrNull false
            val artistMatch = normArtist.isBlank() ||
                normArtist == "unknown artist" ||
                normArtist == "uploaded artist" ||
                a == normArtist ||
                a.contains(normArtist) ||
                normArtist.contains(a)
            val sizeOrDurMatch = (fileSizeBytes > 0L && item.fileSizeBytes == fileSizeBytes) ||
                (durationMs > 0L && item.durationMs > 0L && abs(item.durationMs - durationMs) <= 4500L)
            (artistMatch || sizeOrDurMatch) && isReadableLocalUri(item.contentUriString)
        }
        if (match != null) return@withContext match.contentUriString.toUri()

        val dlMatch = dao.getDownloadedTracksOnce().firstOrNull { dl ->
            dl.status == "COMPLETED" &&
                File(dl.localFilePath).let { it.exists() && it.length() > 0L } &&
                normalizeSearchKey(dl.title) == normTitle
        }
        if (dlMatch != null) return@withContext Uri.fromFile(File(dlMatch.localFilePath))

        null
    }

    private fun canOpenUri(uri: Uri): Boolean {
        if (uri.scheme == "file") {
            return uri.path?.let { File(it).let { f -> f.exists() && f.canRead() && f.length() > 0L } } == true
        }
        return runCatching {
            context.contentResolver.openFileDescriptor(uri, "r")?.use { true } ?: false
        }.getOrDefault(false)
    }

    private fun isReadableLocalUri(uriString: String): Boolean {
        val uri = uriString.toUri()
        return if (uri.scheme == "file") {
            uri.path?.let { File(it).let { f -> f.exists() && f.length() > 0L } } == true
        } else if (uri.scheme == "content") {
            canOpenUri(uri)
        } else {
            false
        }
    }

    fun getLocalMusicFilesByArtist(artist: String): Flow<List<LocalMusicFileEntity>> =
        localMusicFileDao?.getLocalMusicFilesByArtist(artist) ?: flowOf(emptyList())

    fun getLocalMusicFilesByAlbum(album: String): Flow<List<LocalMusicFileEntity>> =
        localMusicFileDao?.getLocalMusicFilesByAlbum(album) ?: flowOf(emptyList())

    fun searchLocalMusicFiles(query: String): Flow<List<LocalMusicFileEntity>> =
        localMusicFileDao?.searchLocalMusicFiles(query) ?: flowOf(emptyList())

    suspend fun saveLocalMusicFile(entity: LocalMusicFileEntity) {
        localMusicFileDao?.upsertLocalMusicFile(entity)
    }

    suspend fun deleteLocalMusicFileByPath(path: String) {
        localMusicFileDao?.deleteByPath(path)
    }

    private fun LocalMusicFileEntity.toAudioTrackItem(isFavorite: Boolean): AudioTrackItem {
        val uri = contentUriString.ifBlank { path }.toUri()
        return AudioTrackItem(
            id = trackId.takeIf { it != 0L } ?: stableTrackIdForUri(uri.toString()),
            contentUri = uri,
            title = title,
            artist = artist,
            album = album,
            albumId = albumId,
            albumArtUri = albumArtUriString?.takeIf { it.isNotBlank() }?.toUri(),
            folderPath = folderPath,
            folderName = folderName,
            durationMs = durationMs,
            mimeType = mimeType,
            formatLabel = formatLabel,
            sampleRateHz = sampleRateHz,
            bitDepth = bitDepth,
            bitrateKbps = bitrateKbps,
            channels = channels,
            fileSizeBytes = fileSizeBytes,
            dateAddedSec = dateAddedSec,
            isFavorite = isFavorite,
            localFilePath = path.takeIf { it.startsWith("/") }
        )
    }

    suspend fun importAudioUris(uris: List<Uri>): List<AudioTrackItem> = withContext(Dispatchers.IO) {
        val uploaded = mutableListOf<AudioTrackItem>()
        val uploadsDir = File(context.filesDir, "meld_uploads").apply { mkdirs() }
        uris.forEach { uri ->
            try {
                try {
                    context.contentResolver.takePersistableUriPermission(
                        uri,
                        android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION
                    )
                } catch (_: SecurityException) {
                }
                val mime = context.contentResolver.getType(uri) ?: "audio/*"
                var displayName = uri.lastPathSegment?.substringAfterLast('/') ?: "Audio File"
                var fileSize = 0L
                context.contentResolver.query(uri, null, null, null, null)?.use { c ->
                    val nameIdx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    val sizeIdx = c.getColumnIndex(OpenableColumns.SIZE)
                    if (c.moveToFirst()) {
                        if (nameIdx >= 0) displayName = c.getString(nameIdx) ?: displayName
                        if (sizeIdx >= 0) fileSize = c.getLong(sizeIdx)
                    }
                }

                // Copy uploaded audio into app-private storage so playback & offline persistence always work
                val ext = extensionFromNameOrMime(displayName, mime)
                val destFile = File(uploadsDir, "up_${sha256Short(uri.toString())}.$ext")
                val localUri = if (copyUriToFile(uri, destFile) && destFile.length() > 0L) {
                    fileSize = destFile.length()
                    Uri.fromFile(destFile)
                } else if (canOpenUri(uri)) {
                    uri
                } else {
                    return@forEach
                }

                val retriever = MediaMetadataRetriever()
                var title = displayName.substringBeforeLast('.').ifBlank { "Uploaded Track" }
                var artist = if (ext == "mp4" || ext == "m4b") "Local Story / Audio" else "Uploaded Artist"
                var album = "Uploaded Audio"
                var duration = 0L
                var embeddedArtUri: Uri? = null
                try {
                    retriever.setDataSource(context, localUri)
                    retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE)
                        ?.takeIf { it.isNotBlank() }?.let { title = it }
                    retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST)
                        ?.takeIf { it.isNotBlank() }?.let { artist = it }
                    retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUM)
                        ?.takeIf { it.isNotBlank() }?.let { album = it }
                    retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                        ?.toLongOrNull()?.let { duration = it }
                    retriever.embeddedPicture?.let { bytes ->
                        val artFile = artworkCacheFile(localUri.toString())
                        artFile.parentFile?.mkdirs()
                        FileOutputStream(artFile).use { it.write(bytes) }
                        embeddedArtUri = Uri.fromFile(artFile)
                    }
                } catch (_: Exception) {
                } finally {
                    try {
                        retriever.release()
                    } catch (_: Exception) {
                    }
                }

                val uriString = localUri.toString()
                val stableId = stableTrackIdForUri(uriString)
                val probed = probeAudioFormat(localUri, mime, fileSize, duration)
                val effectiveDuration = duration.takeIf { it >= 1000L } ?: probed.durationMs
                val formatLabel = formatLabelFromMime(mime, displayName)
                val now = System.currentTimeMillis()

                dao.insertImportedUri(
                    ImportedUriEntity(
                        uriString = uriString,
                        title = title,
                        artist = artist,
                        album = album,
                        durationMs = effectiveDuration,
                        mimeType = mime,
                        sampleRateHz = probed.sampleRateHz,
                        bitDepth = probed.bitDepth,
                        bitrateKbps = probed.bitrateKbps,
                        channels = probed.channels,
                        fileSizeBytes = fileSize,
                        addedAt = now
                    )
                )

                val existingSaved = dao.getSavedTrackByUri(uriString)
                dao.upsertSavedTrack(
                    SavedTrackEntity(
                        uriString = uriString,
                        trackId = stableId,
                        title = title,
                        artist = artist,
                        album = album,
                        albumId = 0L,
                        albumArtUriString = embeddedArtUri?.toString() ?: existingSaved?.albumArtUriString,
                        folderPath = "Uploaded Audio",
                        folderName = "Uploaded Audio",
                        durationMs = effectiveDuration,
                        mimeType = mime,
                        formatLabel = formatLabel,
                        sampleRateHz = probed.sampleRateHz,
                        bitDepth = probed.bitDepth,
                        bitrateKbps = probed.bitrateKbps,
                        channels = probed.channels,
                        fileSizeBytes = fileSize,
                        dateAddedSec = now / 1000L,
                        isLiked = existingSaved?.isLiked ?: false,
                        isUploaded = true,
                        isDownloaded = existingSaved?.isDownloaded ?: false,
                        isRemoteStream = false,
                        streamSourceLabel = "UPLOADED",
                        updatedAt = now
                    )
                )

                uploaded.add(
                    AudioTrackItem(
                        id = stableId,
                        contentUri = localUri,
                        title = title,
                        artist = artist,
                        album = album,
                        albumId = 0L,
                        albumArtUri = embeddedArtUri,
                        folderPath = "Uploaded Audio",
                        folderName = "Uploaded Audio",
                        durationMs = effectiveDuration,
                        mimeType = mime,
                        formatLabel = formatLabel,
                        sampleRateHz = probed.sampleRateHz,
                        bitDepth = probed.bitDepth,
                        bitrateKbps = probed.bitrateKbps,
                        channels = probed.channels,
                        fileSizeBytes = fileSize,
                        dateAddedSec = now / 1000L,
                        isFavorite = existingSaved?.isLiked ?: false,
                        isRemoteStream = false,
                        streamSourceLabel = "UPLOADED",
                        isUploaded = true,
                        localFilePath = if (localUri.scheme == "file") localUri.path else null
                    )
                )
            } catch (_: Exception) {
            }
        }
        uploaded
    }

    suspend fun buildDirectTrackForUri(uri: Uri): AudioTrackItem? = withContext(Dispatchers.IO) {
        if (!canOpenUri(uri)) return@withContext null
        runCatching {
            context.contentResolver.takePersistableUriPermission(
                uri,
                android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION
            )
        }
        val mime = context.contentResolver.getType(uri) ?: "audio/*"
        var displayName = uri.lastPathSegment?.substringAfterLast('/') ?: "Audio File"
        var fileSize = 0L
        runCatching {
            context.contentResolver.query(uri, null, null, null, null)?.use { c ->
                val nameIdx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                val sizeIdx = c.getColumnIndex(OpenableColumns.SIZE)
                if (c.moveToFirst()) {
                    if (nameIdx >= 0) displayName = c.getString(nameIdx) ?: displayName
                    if (sizeIdx >= 0) fileSize = c.getLong(sizeIdx)
                }
            }
        }
        val uriString = uri.toString()
        val stableId = stableTrackIdForUri(uriString)
        val estimated = fastEstimateFormat(mime, fileSize, 0L)
        AudioTrackItem(
            id = stableId,
            contentUri = uri,
            title = cleanTrackTitle(null, displayName, uri.path),
            artist = "External Audio",
            album = "Opened File",
            albumId = 0L,
            albumArtUri = null,
            folderPath = "External Storage",
            folderName = "External Storage",
            durationMs = 0L,
            mimeType = mime,
            formatLabel = formatLabelFromMime(mime, displayName),
            sampleRateHz = estimated.sampleRateHz,
            bitDepth = estimated.bitDepth,
            bitrateKbps = estimated.bitrateKbps,
            channels = estimated.channels,
            fileSizeBytes = fileSize,
            dateAddedSec = System.currentTimeMillis() / 1000L,
            isFavorite = false,
            isRemoteStream = false,
            streamSourceLabel = "LOCAL",
            isUploaded = false,
            localFilePath = uri.takeIf { it.scheme == "file" }?.path
        )
    }

    suspend fun removeUploadedTrack(uriString: String) = withContext(Dispatchers.IO) {
        dao.deleteImportedUri(uriString)
        val saved = dao.getSavedTrackByUri(uriString)
        if (saved != null) {
            if (saved.isLiked || saved.isDownloaded) {
                dao.upsertSavedTrack(saved.copy(isUploaded = false, updatedAt = System.currentTimeMillis()))
            } else {
                dao.deleteSavedTrack(uriString)
            }
        }
        runCatching {
            val parsed = uriString.toUri()
            if (parsed.scheme == "file") {
                parsed.path?.let { File(it) }?.takeIf { it.exists() && it.parentFile?.name == "meld_uploads" }?.delete()
            }
        }
    }

    suspend fun toggleFavorite(track: AudioTrackItem): Boolean = withContext(Dispatchers.IO) {
        val nextLiked = !track.isFavorite
        if (nextLiked) {
            dao.addFavorite(FavoriteTrackEntity(track.id))
        } else {
            dao.removeFavorite(track.id)
        }
        val uriKey = track.contentUri.toString()
        val existing = dao.getSavedTrackByUri(uriKey)
        val now = System.currentTimeMillis()
        if (existing != null) {
            dao.upsertSavedTrack(
                existing.copy(
                    isLiked = nextLiked,
                    updatedAt = now
                )
            )
        } else {
            dao.upsertSavedTrack(
                SavedTrackEntity(
                    uriString = uriKey,
                    trackId = track.id,
                    title = track.title,
                    artist = track.artist,
                    album = track.album,
                    albumId = track.albumId,
                    albumArtUriString = track.albumArtUri?.toString(),
                    folderPath = track.folderPath,
                    folderName = track.folderName,
                    durationMs = track.durationMs,
                    mimeType = track.mimeType,
                    formatLabel = track.formatLabel,
                    sampleRateHz = track.sampleRateHz,
                    bitDepth = track.bitDepth,
                    bitrateKbps = track.bitrateKbps,
                    channels = track.channels,
                    fileSizeBytes = track.fileSizeBytes,
                    dateAddedSec = track.dateAddedSec,
                    isLiked = nextLiked,
                    isUploaded = track.isUploaded,
                    isDownloaded = track.isDownloaded,
                    isRemoteStream = track.isRemoteStream,
                    streamSourceLabel = track.streamSourceLabel,
                    updatedAt = now
                )
            )
        }
        nextLiked
    }

    suspend fun saveTrackToLibrary(track: AudioTrackItem) = withContext(Dispatchers.IO) {
        val uriKey = track.contentUri.toString()
        val existing = dao.getSavedTrackByUri(uriKey)
        val now = System.currentTimeMillis()
        dao.upsertSavedTrack(
            SavedTrackEntity(
                uriString = uriKey,
                trackId = track.id,
                title = track.title,
                artist = track.artist,
                album = track.album,
                albumId = track.albumId,
                albumArtUriString = track.albumArtUri?.toString() ?: existing?.albumArtUriString,
                folderPath = track.folderPath,
                folderName = track.folderName,
                durationMs = track.durationMs.takeIf { it > 0L } ?: (existing?.durationMs ?: 0L),
                mimeType = track.mimeType,
                formatLabel = track.formatLabel,
                sampleRateHz = track.sampleRateHz,
                bitDepth = track.bitDepth,
                bitrateKbps = track.bitrateKbps,
                channels = track.channels,
                fileSizeBytes = track.fileSizeBytes.takeIf { it > 0L } ?: (existing?.fileSizeBytes ?: 0L),
                dateAddedSec = track.dateAddedSec,
                isLiked = existing?.isLiked ?: track.isFavorite,
                isUploaded = existing?.isUploaded ?: track.isUploaded,
                isDownloaded = existing?.isDownloaded ?: track.isDownloaded,
                isRemoteStream = track.isRemoteStream,
                streamSourceLabel = track.streamSourceLabel ?: existing?.streamSourceLabel,
                updatedAt = now
            )
        )
    }

    suspend fun toggleSaveAlbum(album: AlbumGroup, albumTracks: List<AudioTrackItem>): Boolean = withContext(Dispatchers.IO) {
        val key = albumKey(album.title, album.artist)
        val currentlySaved = dao.getSavedAlbumsOnce().any { it.albumKey == key }
        if (currentlySaved) {
            dao.deleteSavedAlbum(key)
            false
        } else {
            dao.upsertSavedAlbum(
                SavedAlbumEntity(
                    albumKey = key,
                    title = album.title,
                    artist = album.artist,
                    artUriString = album.artUri?.toString(),
                    trackCount = album.trackCount,
                    totalDurationMs = album.totalDurationMs,
                    hasHiRes = album.hasHiRes,
                    savedAt = System.currentTimeMillis()
                )
            )
            albumTracks.forEach { saveTrackToLibrary(it) }
            true
        }
    }

    suspend fun createPlaylist(name: String): Long {
        return dao.insertPlaylist(PlaylistEntity(name = name.trim()))
    }

    suspend fun deletePlaylist(playlistId: Long) {
        dao.clearPlaylistTracks(playlistId)
        dao.deletePlaylist(playlistId)
    }

    suspend fun addTrackToPlaylist(playlistId: Long, track: AudioTrackItem) = withContext(Dispatchers.IO) {
        saveTrackToLibrary(track)
        val pos = dao.getNextPlaylistPosition(playlistId)
        dao.addTrackToPlaylist(PlaylistTrackCrossRef(playlistId, track.id, pos))
    }

    suspend fun saveQueueAsPlaylist(name: String, tracks: List<AudioTrackItem>): Long = withContext(Dispatchers.IO) {
        val clean = name.trim().ifBlank { "Meld Queue" }
        val playlistId = dao.insertPlaylist(PlaylistEntity(name = clean))
        tracks.forEachIndexed { idx, track ->
            saveTrackToLibrary(track)
            dao.addTrackToPlaylist(PlaylistTrackCrossRef(playlistId, track.id, idx))
        }
        playlistId
    }

    suspend fun removeTrackFromPlaylist(playlistId: Long, trackId: Long) {
        dao.removeTrackFromPlaylist(playlistId, trackId)
    }

    private fun copyUriToFile(src: Uri, dest: File): Boolean {
        return try {
            context.contentResolver.openInputStream(src)?.use { input ->
                dest.parentFile?.mkdirs()
                FileOutputStream(dest).use { output ->
                    val buffer = ByteArray(16 * 1024)
                    while (true) {
                        val read = input.read(buffer)
                        if (read <= 0) break
                        output.write(buffer, 0, read)
                    }
                    output.flush()
                }
            } != null
        } catch (_: Throwable) {
            false
        }
    }

    private fun artworkCacheFile(uriKey: String): File {
        val dir = File(context.filesDir, "meld_art")
        return File(dir, "art_${sha256Short(uriKey)}.jpg")
    }

    private data class ProbedFormat(
        val sampleRateHz: Int,
        val bitDepth: Int,
        val bitrateKbps: Int,
        val channels: Int,
        val durationMs: Long = 0L,
        val hasAudioTrack: Boolean = true,
        val sawAnyTrack: Boolean = false
    )

    private fun scanDirectInternalStorageFolders(
        tracks: MutableList<AudioTrackItem>,
        localEntities: MutableList<LocalMusicFileEntity>,
        seenPaths: MutableSet<String>,
        seenUris: MutableSet<String>,
        cachedByUri: Map<String, LocalMusicFileEntity>
    ) {
        val rootDirs = buildList {
            runCatching { Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS) }.getOrNull()?.let(::add)
            runCatching { Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MUSIC) }.getOrNull()?.let(::add)
            runCatching { Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PODCASTS) }.getOrNull()?.let(::add)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                runCatching { Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_AUDIOBOOKS) }.getOrNull()?.let(::add)
            }
            runCatching { Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MOVIES) }.getOrNull()?.let(::add)
            runCatching { Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOCUMENTS) }.getOrNull()?.let(::add)
            runCatching { Environment.getExternalStorageDirectory() }.getOrNull()?.let(::add)

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                runCatching {
                    val sm = context.getSystemService(Context.STORAGE_SERVICE) as? android.os.storage.StorageManager
                    sm?.storageVolumes?.forEach { vol ->
                        vol.directory?.let(::add)
                    }
                }
            }
            runCatching {
                context.getExternalFilesDirs(null).filterNotNull().forEach { appDir ->
                    // Walk up from /storage/<vol>/Android/data/<pkg>/files -> /storage/<vol>
                    appDir.parentFile?.parentFile?.parentFile?.parentFile?.let(::add)
                }
            }
        }.distinctBy { it.absolutePath }

        var deepProbesRemaining = 24

        fun walkDir(dir: File, depth: Int) {
            if (depth > 5) return
            val children = runCatching { dir.listFiles() }.getOrNull() ?: return
            for (child in children) {
                if (child.name.startsWith(".")) continue
                if (child.isDirectory) {
                    if (!isSystemUiSoundPath(child.absolutePath)) {
                        walkDir(child, depth + 1)
                    }
                } else if (child.isFile && child.canRead() && child.length() > 4096L) {
                    val absPath = child.absolutePath
                    if (isSystemUiSoundPath(absPath)) continue
                    if (!isPlayableAudioOrStoryExtension(child.name, null)) continue
                    val normPath = absPath.trim().lowercase()
                    if (seenPaths.contains(normPath)) continue
                    val fileUri = Uri.fromFile(child)
                    val uriStr = fileUri.toString()
                    if (seenUris.contains(uriStr)) continue

                    val size = child.length()
                    val ext = child.extension.lowercase()
                    val mime = when (ext) {
                        "mp4", "m4v", "f4v" -> "video/mp4"
                        "mkv", "mks" -> "video/x-matroska"
                        "mka" -> "audio/x-matroska"
                        "webm" -> "video/webm"
                        "mov", "qt" -> "video/quicktime"
                        "avi", "divx", "xvid" -> "video/x-msvideo"
                        "ts", "mts", "m2ts", "m2t" -> "video/mp2t"
                        "vob", "mpg", "mpeg", "mpe", "m1v", "m2v" -> "video/mpeg"
                        "flv" -> "video/x-flv"
                        "wmv", "asf" -> "video/x-ms-wmv"
                        "rm", "rmvb", "ram", "ra" -> "application/vnd.rn-realmedia"
                        "ogv", "ogm", "ogx" -> "video/ogg"
                        "3gp", "3g2", "3gpp", "3gpp2", "3ga" -> "audio/3gpp"
                        "flac", "fla" -> "audio/flac"
                        "wav", "wave", "bwf", "au", "snd", "voc" -> "audio/wav"
                        "aiff", "aif", "aifc" -> "audio/aiff"
                        "alac", "caf" -> "audio/alac"
                        "ogg", "oga", "spx" -> "audio/ogg"
                        "opus" -> "audio/opus"
                        "aac", "adts" -> "audio/aac"
                        "m4a", "m4b", "m4p", "m4r", "f4a", "f4b" -> "audio/mp4"
                        "ac3" -> "audio/ac3"
                        "ec3", "eac3" -> "audio/eac3"
                        "dts", "dtshd" -> "audio/vnd.dts"
                        "thd", "truehd", "mlp" -> "audio/true-hd"
                        "wv", "wvc" -> "audio/x-wavpack"
                        "ape" -> "audio/x-ape"
                        "tta" -> "audio/x-tta"
                        "tak" -> "audio/x-tak"
                        "shn" -> "audio/x-shn"
                        "mpc", "mp+", "mpp" -> "audio/x-musepack"
                        "wma", "wm" -> "audio/x-ms-wma"
                        "dsf", "dff" -> "audio/dsd"
                        "amr", "awb" -> "audio/amr"
                        "mid", "midi", "kar", "rmi", "xmf", "mxmf" -> "audio/midi"
                        else -> "audio/mpeg"
                    }
                    val cached = cachedByUri[uriStr]
                    val probed = if (cached != null && cached.fileSizeBytes == size && cached.sampleRateHz > 0) {
                        ProbedFormat(
                            sampleRateHz = cached.sampleRateHz,
                            bitDepth = cached.bitDepth,
                            bitrateKbps = cached.bitrateKbps,
                            channels = cached.channels,
                            durationMs = cached.durationMs,
                            hasAudioTrack = true,
                            sawAnyTrack = true
                        )
                    } else if (deepProbesRemaining > 0) {
                        deepProbesRemaining--
                        val deep = probeAudioFormat(fileUri, mime, size, 0L)
                        if (deep.sawAnyTrack && !deep.hasAudioTrack && mime.startsWith("video/", true)) {
                            continue
                        }
                        if (deep.sampleRateHz > 0) deep else fastEstimateFormat(mime, size, 0L)
                    } else {
                        fastEstimateFormat(mime, size, 0L)
                    }
                    val title = cleanTrackTitle(null, child.name, absPath)
                    val folderName = child.parentFile?.name?.takeIf { it.isNotBlank() } ?: "Downloads"
                    val folderPath = child.parentFile?.absolutePath ?: "Internal Storage"
                    val artist = if (folderName.contains("download", true)) {
                        "Downloaded Storage"
                    } else {
                        "Internal Storage"
                    }
                    val formatLabel = formatLabelFromMime(mime, child.name)
                    val stableId = stableTrackIdForUri(uriStr)
                    val dateAdded = child.lastModified() / 1000L

                    seenPaths.add(normPath)
                    seenUris.add(uriStr)

                    tracks.add(
                        AudioTrackItem(
                            id = stableId,
                            contentUri = fileUri,
                            title = title,
                            artist = artist,
                            album = folderName,
                            albumId = 0L,
                            albumArtUri = null,
                            folderPath = folderPath,
                            folderName = folderName,
                            durationMs = probed.durationMs,
                            mimeType = mime,
                            formatLabel = formatLabel,
                            sampleRateHz = probed.sampleRateHz,
                            bitDepth = probed.bitDepth,
                            bitrateKbps = probed.bitrateKbps,
                            channels = probed.channels,
                            fileSizeBytes = size,
                            dateAddedSec = dateAdded,
                            localFilePath = absPath
                        )
                    )
                    localEntities.add(
                        LocalMusicFileEntity(
                            path = absPath,
                            trackId = stableId,
                            contentUriString = uriStr,
                            title = title,
                            artist = artist,
                            album = folderName,
                            albumId = 0L,
                            albumArtUriString = null,
                            folderPath = folderPath,
                            folderName = folderName,
                            durationMs = probed.durationMs,
                            mimeType = mime,
                            formatLabel = formatLabel,
                            sampleRateHz = probed.sampleRateHz,
                            bitDepth = probed.bitDepth,
                            bitrateKbps = probed.bitrateKbps,
                            channels = probed.channels,
                            fileSizeBytes = size,
                            dateAddedSec = dateAdded
                        )
                    )
                }
            }
        }

        rootDirs.forEach { dir ->
            if (dir.exists() && dir.isDirectory && dir.canRead()) {
                walkDir(dir, 0)
            }
        }
    }

    private fun shouldProbeFormatDeeply(mime: String, nameOrPath: String?): Boolean {
        val lower = "$mime ${nameOrPath.orEmpty()}".lowercase()
        return lower.startsWith("video/") ||
            lower.contains("3gp") ||
            lower.contains("webm")
    }

    private fun fastEstimateFormat(mime: String, sizeBytes: Long, durationMs: Long): ProbedFormat {
        val m = mime.lowercase()
        val bitDepth = if (
            m.contains("flac") || m.contains("wav") || m.contains("alac") ||
            m.contains("aiff") || m.contains("dsd") || m.contains("wavpack") || m.contains("ape")
        ) 24 else 16
        val sampleRateHz = if (m.contains("opus") || m.contains("ac3") || m.contains("eac3") || m.contains("dts")) {
            48000
        } else {
            44100
        }
        val bitrateKbps = if (durationMs > 0L && sizeBytes > 0L) {
            ((sizeBytes * 8L) / durationMs).toInt().coerceIn(48, 12800)
        } else 320
        return ProbedFormat(
            sampleRateHz = sampleRateHz,
            bitDepth = bitDepth,
            bitrateKbps = bitrateKbps,
            channels = 2,
            durationMs = durationMs,
            hasAudioTrack = true,
            sawAnyTrack = true
        )
    }

    private fun probeAudioFormat(
        uri: Uri,
        mime: String,
        sizeBytes: Long,
        durationMs: Long
    ): ProbedFormat {
        var sampleRate = 44100
        var bitDepth = if (mime.contains("flac", true) || mime.contains("wav", true)) 24 else 16
        var channels = 2
        var probedDurationMs = durationMs
        var hasAudioTrack = false
        var sawAnyTrack = false
        var bitrateKbps = if (durationMs > 0 && sizeBytes > 0) {
            ((sizeBytes * 8L) / durationMs).toInt().coerceAtLeast(64)
        } else 320

        val extractor = MediaExtractor()
        try {
            extractor.setDataSource(context, uri, null)
            sawAnyTrack = extractor.trackCount > 0
            for (i in 0 until extractor.trackCount) {
                val format = extractor.getTrackFormat(i)
                val trackMime = format.getString(MediaFormat.KEY_MIME) ?: continue
                if (trackMime.startsWith("audio/")) {
                    hasAudioTrack = true
                    if (format.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
                        sampleRate = format.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                    }
                    if (format.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
                        channels = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                    }
                    if (probedDurationMs <= 0L && format.containsKey(MediaFormat.KEY_DURATION)) {
                        val us = format.getLong(MediaFormat.KEY_DURATION)
                        if (us > 0L) probedDurationMs = us / 1000L
                    }
                    if (format.containsKey(MediaFormat.KEY_BIT_RATE)) {
                        val bps = format.getInteger(MediaFormat.KEY_BIT_RATE)
                        if (bps > 0) bitrateKbps = bps / 1000
                    }
                    if (format.containsKey(MediaFormat.KEY_PCM_ENCODING)) {
                        bitDepth = when (format.getInteger(MediaFormat.KEY_PCM_ENCODING)) {
                            android.media.AudioFormat.ENCODING_PCM_24BIT_PACKED -> 24
                            android.media.AudioFormat.ENCODING_PCM_32BIT,
                            android.media.AudioFormat.ENCODING_PCM_FLOAT -> 32
                            android.media.AudioFormat.ENCODING_PCM_8BIT -> 8
                            else -> 16
                        }
                    } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && format.containsKey("bits-per-sample")) {
                        bitDepth = format.getInteger("bits-per-sample")
                    }
                    break
                }
            }
        } catch (_: Exception) {
        } finally {
            try {
                extractor.release()
            } catch (_: Exception) {
            }
        }
        return ProbedFormat(sampleRate, bitDepth, bitrateKbps, channels, probedDurationMs, hasAudioTrack, sawAnyTrack)
    }

    companion object {
        val SUPPORTED_MEDIA_EXTENSIONS = setOf(
            "mp3", "mp2", "mp1", "mpa", "mp4", "m4a", "m4b", "m4p", "m4r", "m4v",
            "mkv", "mka", "mks", "mov", "qt", "avi", "divx", "xvid", "webm",
            "flv", "f4v", "f4a", "f4b", "ts", "mts", "m2ts", "m2t", "vob",
            "mpg", "mpeg", "mpe", "wmv", "asf", "rm", "rmvb", "ram", "ra",
            "aac", "adts", "flac", "fla", "wav", "wave", "bwf", "ogg", "oga",
            "ogv", "ogm", "ogx", "opus", "spx", "aiff", "aif", "aifc", "alac",
            "caf", "dsf", "dff", "ac3", "ec3", "eac3", "dts", "dtshd", "thd",
            "truehd", "mlp", "wv", "wvc", "ape", "tta", "tak", "shn", "mpc",
            "mp+", "mpp", "wma", "wm", "amr", "awb", "3ga", "3gp", "3g2",
            "3gpp", "3gpp2", "mid", "midi", "kar", "rmi", "xmf", "mxmf",
            "mod", "xm", "s3m", "it", "au", "snd", "voc", "mxf"
        )

        val SUPPORTED_LOCAL_EXTENSIONS: Set<String> = SUPPORTED_MEDIA_EXTENSIONS

        fun isLocalFileUriMissing(
            uriString: String,
            fileExists: (String) -> Boolean = { path -> File(path).let { it.exists() && it.length() > 0L } }
        ): Boolean {
            val trimmed = uriString.trim()
            if (trimmed.isBlank()) return true
            if (trimmed.startsWith("file://", ignoreCase = true)) {
                val path = runCatching { URI(trimmed).path }.getOrNull()
                    ?.takeIf { it.isNotBlank() }
                    ?: trimmed.removePrefix("file://").removePrefix("file:")
                return path.isBlank() || !fileExists(path)
            }
            if (trimmed.startsWith("/")) {
                return !fileExists(trimmed)
            }
            return false
        }

        fun normalizeTrackMatchKey(value: String): String =
            value.lowercase()
                .replace(Regex("\\([^)]*\\)|\\[[^]]*\\]"), " ")
                .replace(Regex("[^a-z0-9\\p{L}\\p{N}]+"), " ")
                .trim()

        fun matchLocalTrackByMetadata(
            title: String,
            artist: String,
            candidates: List<LocalMusicFileEntity>,
            uriKeyHint: String? = null
        ): LocalMusicFileEntity? {
            if (candidates.isEmpty()) return null
            val normTitle = normalizeTrackMatchKey(title)
            val hintName = uriKeyHint
                ?.substringAfterLast('/')
                ?.substringBeforeLast('.')
                ?.let(::normalizeTrackMatchKey)
            if (!hintName.isNullOrBlank() && !hintName.startsWith("up ")) {
                candidates.firstOrNull { candidate ->
                    val cTitle = normalizeTrackMatchKey(candidate.title)
                    val cFile = normalizeTrackMatchKey(candidate.path.substringAfterLast('/').substringBeforeLast('.'))
                    cTitle == hintName || cFile == hintName
                }?.let { return it }
            }
            if (normTitle.isBlank()) return null

            val normArtist = normalizeTrackMatchKey(artist)
            val hasRealArtist = normArtist.isNotBlank() &&
                normArtist != "unknown artist" &&
                normArtist != "uploaded artist" &&
                normArtist != "artist"

            if (hasRealArtist) {
                candidates.firstOrNull { candidate ->
                    val cTitle = normalizeTrackMatchKey(candidate.title)
                    val cArtist = normalizeTrackMatchKey(candidate.artist)
                    (cTitle == normTitle || cTitle.contains(normTitle) || normTitle.contains(cTitle)) &&
                        (cArtist == normArtist || cArtist.contains(normArtist) || normArtist.contains(cArtist))
                }?.let { return it }
            }

            return candidates.firstOrNull { candidate ->
                val cTitle = normalizeTrackMatchKey(candidate.title)
                val cFile = normalizeTrackMatchKey(candidate.path.substringAfterLast('/').substringBeforeLast('.'))
                cTitle == normTitle || cFile == normTitle
            }
        }

        fun isPlayableAudioOrStoryExtension(nameOrPath: String?, mimeType: String?): Boolean {
            val ext = nameOrPath?.substringAfterLast('.', "")?.lowercase()?.trim().orEmpty()
            if (ext in SUPPORTED_MEDIA_EXTENSIONS) return true
            val mime = mimeType?.lowercase()?.trim().orEmpty()
            return mime.startsWith("audio/") ||
                mime.startsWith("video/") ||
                mime == "application/mp4" ||
                mime == "application/ogg" ||
                mime == "application/x-matroska"
        }

        fun extensionFromNameOrMime(name: String, mime: String): String {
            val fromName = name.substringAfterLast('.', "").lowercase()
            if (fromName in SUPPORTED_MEDIA_EXTENSIONS) {
                return fromName
            }
            val m = mime.lowercase()
            return when {
                m.contains("flac") -> "flac"
                m.contains("wavpack") -> "wv"
                m.contains("wav") -> "wav"
                m.contains("alac") -> "alac"
                m.contains("aiff") -> "aiff"
                m.contains("ape") -> "ape"
                m.contains("dsd") -> "dsf"
                m.contains("eac3") || m.contains("ec3") -> "eac3"
                m.contains("ac3") -> "ac3"
                m.contains("dts") -> "dts"
                m.contains("matroska") -> if (m.startsWith("audio/")) "mka" else "mkv"
                m.contains("webm") -> "webm"
                m.contains("quicktime") -> "mov"
                m.contains("x-msvideo") || m.contains("avi") -> "avi"
                m.contains("mp2t") -> "ts"
                m.contains("opus") -> "opus"
                m.contains("ogg") -> "ogg"
                m == "video/mp4" || m == "application/mp4" -> "mp4"
                m.contains("aac") -> "aac"
                m.contains("m4a") || m.contains("mp4") -> "m4a"
                m.contains("3gp") -> "3gp"
                m.contains("wma") -> "wma"
                m.contains("mpeg") -> "mp3"
                else -> "media"
            }
        }

        fun formatLabelFromMime(mime: String, nameOrPath: String): String {
            val lower = "$mime $nameOrPath".lowercase()
            return when {
                lower.contains("flac") || lower.contains(".fla") -> "FLAC"
                lower.contains("wavpack") || lower.contains(".wv") -> "WV"
                lower.contains("wav") || lower.contains("x-wav") || lower.contains(".bwf") -> "WAV"
                lower.contains("alac") -> "ALAC"
                lower.contains(".caf") -> "CAF"
                lower.contains("dsd") || lower.contains("dsf") || lower.contains("dff") -> "DSD"
                lower.contains("aiff") || lower.contains(".aif") -> "AIFF"
                lower.contains("truehd") || lower.contains("true-hd") || lower.contains(".thd") || lower.contains(".mlp") -> "TRUEHD"
                lower.contains(".mkv") || (lower.contains("x-matroska") && lower.contains("video")) -> "MKV"
                lower.contains(".mka") || lower.contains("x-matroska") -> "MKA"
                lower.contains("webm") -> "WEBM"
                lower.contains(".mov") || lower.contains(".qt") || lower.contains("quicktime") -> "MOV"
                lower.contains(".avi") || lower.contains("x-msvideo") -> "AVI"
                lower.contains(".m4v") -> "M4V"
                lower.contains(".flv") || lower.contains(".f4v") -> "FLV"
                lower.contains(".vob") -> "VOB"
                lower.contains(".mpg") || lower.contains(".m2v") -> "MPG"
                lower.contains(".wmv") || lower.contains(".asf") -> "WMV"
                lower.contains(".rmvb") || lower.contains("realmedia") -> "RMVB"
                lower.contains(".ts") || lower.contains(".m2ts") || lower.contains(".mts") || lower.contains("mp2t") -> "TS"
                lower.contains(".ape") -> "APE"
                lower.contains(".tta") -> "TTA"
                lower.contains(".tak") -> "TAK"
                lower.contains(".mpc") || lower.contains("musepack") -> "MPC"
                lower.contains("eac3") || lower.contains("ec3") -> "EAC3"
                lower.contains("ac3") -> "AC3"
                lower.contains("dts") -> "DTS"
                lower.contains("opus") -> "OPUS"
                lower.contains("vorbis") || lower.contains("ogg") || lower.contains(".oga") || lower.contains(".spx") -> "OGG"
                lower.contains(".m4b") -> "M4B"
                lower.contains(".mp4") || lower.contains("video/mp4") || lower.contains("application/mp4") -> "MP4"
                lower.contains("aac") || lower.contains("adts") || lower.contains("mp4a") || lower.contains("m4a") -> "AAC"
                lower.contains("wma") -> "WMA"
                lower.contains(".mid") || lower.contains("midi") || lower.contains("xmf") -> "MIDI"
                lower.contains("amr") || lower.contains("3gp") || lower.contains(".3ga") -> "AUDIO"
                lower.contains(".mp2") -> "MP2"
                lower.contains("mpeg") || lower.contains("mp3") -> "MP3"
                else -> "PCM"
            }
        }

        fun normalizeSearchKey(text: String): String =
            text.lowercase()
                .replace(Regex("[^a-z0-9]+"), " ")
                .trim()

        private fun cleanTrackTitle(rawTitle: String?, displayName: String?, rawPath: String?): String {
            val cleanedRaw = rawTitle?.trim()?.takeIf { it.isNotBlank() && !it.equals("<unknown>", true) }
            val fallbackName = (displayName ?: rawPath?.substringAfterLast('/'))
                ?.substringBeforeLast('.')
                ?.trim()
                ?.takeIf { it.isNotBlank() }
            return cleanedRaw ?: fallbackName ?: "Unknown Track"
        }

        private fun folderNameFromPaths(relPath: String?, rawPath: String?): String {
            val candidate = when {
                !relPath.isNullOrBlank() -> relPath.trimEnd('/').substringAfterLast('/')
                !rawPath.isNullOrBlank() -> File(rawPath).parentFile?.name
                else -> null
            }
            return candidate?.takeIf { it.isNotBlank() } ?: "Music"
        }

        private fun isSystemUiSoundPath(path: String?): Boolean {
            val p = path?.lowercase().orEmpty()
            return p.contains("/ringtones/") ||
                p.contains("/notifications/") ||
                p.contains("/alarms/") ||
                p.contains("/system/media/audio/") ||
                p.contains("/android/data") ||
                p.contains("/android/obb") ||
                p.contains("/.thumbnails") ||
                p.endsWith("/android")
        }

        fun albumKey(title: String, artist: String): String =
            "${title.trim().lowercase()}|${artist.trim().lowercase()}"

        fun stableTrackIdForUri(uriString: String): Long =
            -abs(uriString.hashCode().toLong()).coerceAtLeast(1L)

        fun sha256Short(input: String): String {
            val digest = MessageDigest.getInstance("SHA-256").digest(input.toByteArray(Charsets.UTF_8))
            return digest.take(16).joinToString("") { "%02x".format(it) }
        }
    }
}
