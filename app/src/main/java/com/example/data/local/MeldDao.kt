package com.example.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface MeldDao {
    // Favorites
    @Query("SELECT trackId FROM favorite_tracks")
    fun getFavoriteTrackIds(): Flow<List<Long>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun addFavorite(entity: FavoriteTrackEntity)

    @Query("DELETE FROM favorite_tracks WHERE trackId = :trackId")
    suspend fun removeFavorite(trackId: Long)

    // Playlists
    @Query("SELECT * FROM playlists ORDER BY createdAt DESC")
    fun getAllPlaylists(): Flow<List<PlaylistEntity>>

    @Query("SELECT * FROM playlists ORDER BY createdAt DESC")
    suspend fun getAllPlaylistsOnce(): List<PlaylistEntity>

    @Query("SELECT * FROM playlists WHERE LOWER(name) = LOWER(:name) LIMIT 1")
    suspend fun getPlaylistByName(name: String): PlaylistEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertPlaylist(playlist: PlaylistEntity): Long

    @Query("DELETE FROM playlists WHERE id = :playlistId")
    suspend fun deletePlaylist(playlistId: Long)

    @Query("SELECT trackId FROM playlist_tracks WHERE playlistId = :playlistId ORDER BY position ASC, addedAt ASC")
    fun getTrackIdsForPlaylist(playlistId: Long): Flow<List<Long>>

    @Query("SELECT * FROM playlist_tracks")
    fun getAllPlaylistTrackCrossRefs(): Flow<List<PlaylistTrackCrossRef>>

    @Query("SELECT * FROM playlist_tracks WHERE playlistId = :playlistId ORDER BY position ASC, addedAt ASC")
    suspend fun getPlaylistTrackCrossRefsOnce(playlistId: Long): List<PlaylistTrackCrossRef>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun addTrackToPlaylist(crossRef: PlaylistTrackCrossRef)

    @Query("DELETE FROM playlist_tracks WHERE playlistId = :playlistId AND trackId = :trackId")
    suspend fun removeTrackFromPlaylist(playlistId: Long, trackId: Long)

    @Query("DELETE FROM playlist_tracks WHERE playlistId = :playlistId")
    suspend fun clearPlaylistTracks(playlistId: Long)

    @Query("SELECT COALESCE(MAX(position), -1) + 1 FROM playlist_tracks WHERE playlistId = :playlistId")
    suspend fun getNextPlaylistPosition(playlistId: Long): Int

    @Query("SELECT EXISTS(SELECT 1 FROM playlist_tracks WHERE trackId = :trackId)")
    suspend fun isTrackInAnyPlaylist(trackId: Long): Boolean

    // Custom EQ Presets
    @Query("SELECT * FROM custom_eq_presets ORDER BY createdAt DESC")
    fun getCustomEqPresets(): Flow<List<CustomEqPresetEntity>>

    @Query("SELECT * FROM custom_eq_presets ORDER BY createdAt DESC")
    suspend fun getCustomEqPresetsOnce(): List<CustomEqPresetEntity>

    @Query("SELECT * FROM custom_eq_presets WHERE LOWER(name) = LOWER(:name) LIMIT 1")
    suspend fun getCustomEqPresetByName(name: String): CustomEqPresetEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertEqPreset(preset: CustomEqPresetEntity): Long

    @Query("DELETE FROM custom_eq_presets WHERE id = :presetId")
    suspend fun deleteEqPreset(presetId: Long)

    // Imported SAF Audio URIs
    @Query("SELECT * FROM imported_uris ORDER BY addedAt DESC")
    fun getImportedUris(): Flow<List<ImportedUriEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertImportedUri(entity: ImportedUriEntity)

    @Query("DELETE FROM imported_uris WHERE uriString = :uriString")
    suspend fun deleteImportedUri(uriString: String)

    // Unified Saved Tracks (Liked / Uploaded / Downloaded / Saved Streams)
    @Query("SELECT * FROM saved_tracks ORDER BY updatedAt DESC")
    fun getSavedTracksFlow(): Flow<List<SavedTrackEntity>>

    @Query("SELECT * FROM saved_tracks ORDER BY updatedAt DESC")
    suspend fun getSavedTracksOnce(): List<SavedTrackEntity>

    @Query("SELECT * FROM saved_tracks WHERE uriString = :uriString LIMIT 1")
    suspend fun getSavedTrackByUri(uriString: String): SavedTrackEntity?

    @Query("SELECT * FROM saved_tracks WHERE trackId = :trackId LIMIT 1")
    suspend fun getSavedTrackById(trackId: Long): SavedTrackEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertSavedTrack(entity: SavedTrackEntity)

    @Query("DELETE FROM saved_tracks WHERE uriString = :uriString")
    suspend fun deleteSavedTrack(uriString: String)

    // Offline Downloaded Tracks
    @Query("SELECT * FROM downloaded_tracks ORDER BY downloadedAt DESC")
    fun getDownloadedTracksFlow(): Flow<List<DownloadedTrackEntity>>

    @Query("SELECT * FROM downloaded_tracks ORDER BY downloadedAt DESC")
    suspend fun getDownloadedTracksOnce(): List<DownloadedTrackEntity>

    @Query("SELECT * FROM downloaded_tracks WHERE uriString = :uriString LIMIT 1")
    suspend fun getDownloadedTrackByUri(uriString: String): DownloadedTrackEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertDownloadedTrack(entity: DownloadedTrackEntity)

    @Query("DELETE FROM downloaded_tracks WHERE uriString = :uriString")
    suspend fun deleteDownloadedTrack(uriString: String)

    @Query("DELETE FROM downloaded_tracks WHERE status = 'FAILED'")
    suspend fun clearFailedDownloads()

    @Query("SELECT COALESCE(SUM(fileSizeBytes), 0) FROM downloaded_tracks WHERE status = 'COMPLETED'")
    fun getTotalDownloadedBytesFlow(): Flow<Long>

    // Saved Albums
    @Query("SELECT * FROM saved_albums ORDER BY savedAt DESC")
    fun getSavedAlbumsFlow(): Flow<List<SavedAlbumEntity>>

    @Query("SELECT * FROM saved_albums ORDER BY savedAt DESC")
    suspend fun getSavedAlbumsOnce(): List<SavedAlbumEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertSavedAlbum(entity: SavedAlbumEntity)

    @Query("DELETE FROM saved_albums WHERE albumKey = :albumKey")
    suspend fun deleteSavedAlbum(albumKey: String)
}
