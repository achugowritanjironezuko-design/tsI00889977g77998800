package com.example.data.model

import android.net.Uri
import androidx.compose.runtime.Immutable
import java.util.Locale

enum class DownloadStatus {
    NONE,
    QUEUED,
    DOWNLOADING,
    COMPLETED,
    FAILED
}

@Immutable
data class AudioTrackItem(
    val id: Long,
    val contentUri: Uri,
    val title: String,
    val artist: String,
    val album: String,
    val albumId: Long,
    val albumArtUri: Uri?,
    val folderPath: String,
    val folderName: String,
    val durationMs: Long,
    val mimeType: String,
    val formatLabel: String,
    val sampleRateHz: Int,
    val bitDepth: Int,
    val bitrateKbps: Int,
    val channels: Int,
    val fileSizeBytes: Long,
    val dateAddedSec: Long,
    val isFavorite: Boolean = false,
    val isRemoteStream: Boolean = false,
    val streamSourceLabel: String? = null,
    val isDownloaded: Boolean = false,
    val isUploaded: Boolean = false,
    val localFilePath: String? = null,
    val downloadStatus: DownloadStatus = DownloadStatus.NONE,
    val downloadProgress: Float = 0f
) {
    val isHiRes: Boolean
        get() = sampleRateHz > 48_000 || bitDepth >= 24 || formatLabel in setOf("FLAC", "WAV", "ALAC", "DSD", "AIFF")

    val specSummary: String
        get() {
            val rateStr = if (sampleRateHz > 0) {
                val khz = sampleRateHz / 1000.0
                if (khz % 1.0 == 0.0) "${khz.toInt()}kHz" else String.format(Locale.US, "%.1fkHz", khz)
            } else "44.1kHz"
            val bitStr = if (bitDepth > 0) "${bitDepth}bit" else "16bit"
            return "$formatLabel • $bitStr • $rateStr"
        }

    val isLiveRadioStream: Boolean
        get() = streamSourceLabel == "FLAC RADIO" ||
            mimeType.equals("application/vnd.apple.mpegurl", ignoreCase = true) ||
            mimeType.equals("application/x-mpegURL", ignoreCase = true) ||
            contentUri.toString().contains(".m3u8", ignoreCase = true) ||
            contentUri.toString().contains(".pls", ignoreCase = true)
}

@Immutable
data class AlbumGroup(
    val id: Long,
    val title: String,
    val artist: String,
    val artUri: Uri?,
    val trackCount: Int,
    val totalDurationMs: Long,
    val hasHiRes: Boolean,
    val isSaved: Boolean = false
)

@Immutable
data class ArtistGroup(
    val name: String,
    val trackCount: Int,
    val albumCount: Int
)

@Immutable
data class FolderGroup(
    val path: String,
    val name: String,
    val trackCount: Int,
    val hasHiRes: Boolean
)

@Immutable
data class PlaylistWithCount(
    val id: Long,
    val name: String,
    val trackCount: Int,
    val createdAt: Long
)

enum class LibraryTab(val label: String) {
    PLAYLISTS("Playlists"),
    LIKED("Liked Songs"),
    ALBUMS("Albums"),
    DOWNLOADS("Downloads"),
    UPLOADED("Uploaded"),
    ARTISTS("Artists"),
    FOLDERS("Folders"),
    TRACKS("All Songs")
}

enum class RepeatModeState {
    OFF,
    ALL,
    ONE
}
