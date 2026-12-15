package com.example.data.local

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(tableName = "playlists")
data class PlaylistEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val createdAt: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "playlist_tracks",
    primaryKeys = ["playlistId", "trackId"],
    indices = [Index("trackId")]
)
data class PlaylistTrackCrossRef(
    val playlistId: Long,
    val trackId: Long,
    val position: Int,
    val addedAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "favorite_tracks")
data class FavoriteTrackEntity(
    @PrimaryKey val trackId: Long,
    val addedAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "custom_eq_presets")
data class CustomEqPresetEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val preampDb: Float,
    val bassBoostStrength: Int,
    val bandsSerialized: String, // comma-separated 30 floats (legacy 10 auto-interpolated)
    val createdAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "imported_uris")
data class ImportedUriEntity(
    @PrimaryKey val uriString: String,
    val title: String,
    val artist: String,
    val album: String,
    val durationMs: Long,
    val mimeType: String,
    val sampleRateHz: Int,
    val bitDepth: Int,
    val bitrateKbps: Int,
    val channels: Int,
    val fileSizeBytes: Long,
    val addedAt: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "saved_tracks",
    indices = [Index("trackId")]
)
data class SavedTrackEntity(
    @PrimaryKey val uriString: String,
    val trackId: Long,
    val title: String,
    val artist: String,
    val album: String,
    val albumId: Long = 0L,
    val albumArtUriString: String? = null,
    val folderPath: String = "Meld Library",
    val folderName: String = "Meld Library",
    val durationMs: Long = 0L,
    val mimeType: String = "audio/*",
    val formatLabel: String = "AAC",
    val sampleRateHz: Int = 44100,
    val bitDepth: Int = 16,
    val bitrateKbps: Int = 320,
    val channels: Int = 2,
    val fileSizeBytes: Long = 0L,
    val dateAddedSec: Long = System.currentTimeMillis() / 1000L,
    val isLiked: Boolean = false,
    val isUploaded: Boolean = false,
    val isDownloaded: Boolean = false,
    val isRemoteStream: Boolean = false,
    val streamSourceLabel: String? = null,
    val updatedAt: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "downloaded_tracks",
    indices = [Index("trackId")]
)
data class DownloadedTrackEntity(
    @PrimaryKey val uriString: String,
    val trackId: Long,
    val localFilePath: String,
    val mediaStoreUriString: String? = null,
    val title: String,
    val artist: String,
    val album: String,
    val albumArtUriString: String? = null,
    val durationMs: Long = 0L,
    val mimeType: String = "audio/mp4",
    val formatLabel: String = "AAC",
    val sampleRateHz: Int = 44100,
    val bitDepth: Int = 16,
    val bitrateKbps: Int = 320,
    val channels: Int = 2,
    val fileSizeBytes: Long = 0L,
    val status: String = "COMPLETED", // QUEUED, DOWNLOADING, COMPLETED, FAILED
    val downloadedAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "saved_albums")
data class SavedAlbumEntity(
    @PrimaryKey val albumKey: String,
    val title: String,
    val artist: String,
    val artUriString: String? = null,
    val trackCount: Int = 0,
    val totalDurationMs: Long = 0L,
    val hasHiRes: Boolean = false,
    val savedAt: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "local_music_files",
    indices = [
        Index("trackId"),
        Index("artist"),
        Index("album")
    ]
)
data class LocalMusicFileEntity(
    @PrimaryKey val path: String,
    val trackId: Long = 0L,
    val contentUriString: String = path,
    val title: String,
    val artist: String,
    val album: String,
    val albumId: Long = 0L,
    val albumArtUriString: String? = null,
    val folderPath: String = "Music",
    val folderName: String = "Music",
    val durationMs: Long,
    val mimeType: String = "audio/*",
    val formatLabel: String = "AAC",
    val sampleRateHz: Int = 44100,
    val bitDepth: Int = 16,
    val bitrateKbps: Int = 320,
    val channels: Int = 2,
    val fileSizeBytes: Long = 0L,
    val dateAddedSec: Long = System.currentTimeMillis() / 1000L,
    val lastScannedAt: Long = System.currentTimeMillis()
)
