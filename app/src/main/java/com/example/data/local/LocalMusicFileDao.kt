package com.example.data.local

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface LocalMusicFileDao {

    @Query("SELECT * FROM local_music_files ORDER BY title COLLATE NOCASE ASC")
    fun getAllLocalMusicFiles(): Flow<List<LocalMusicFileEntity>>

    @Query("SELECT * FROM local_music_files ORDER BY title COLLATE NOCASE ASC")
    suspend fun getAllLocalMusicFilesOnce(): List<LocalMusicFileEntity>

    @Query("SELECT * FROM local_music_files WHERE path = :path LIMIT 1")
    suspend fun getLocalMusicFileByPath(path: String): LocalMusicFileEntity?

    @Query("SELECT * FROM local_music_files WHERE LOWER(artist) = LOWER(:artist) ORDER BY album COLLATE NOCASE ASC, title COLLATE NOCASE ASC")
    fun getLocalMusicFilesByArtist(artist: String): Flow<List<LocalMusicFileEntity>>

    @Query("SELECT * FROM local_music_files WHERE LOWER(album) = LOWER(:album) ORDER BY title COLLATE NOCASE ASC")
    fun getLocalMusicFilesByAlbum(album: String): Flow<List<LocalMusicFileEntity>>

    @Query(
        """
        SELECT * FROM local_music_files
        WHERE title LIKE '%' || :query || '%'
           OR artist LIKE '%' || :query || '%'
           OR album LIKE '%' || :query || '%'
           OR path LIKE '%' || :query || '%'
        ORDER BY title COLLATE NOCASE ASC
        """
    )
    fun searchLocalMusicFiles(query: String): Flow<List<LocalMusicFileEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertLocalMusicFile(file: LocalMusicFileEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertLocalMusicFiles(files: List<LocalMusicFileEntity>)

    @Update
    suspend fun updateLocalMusicFile(file: LocalMusicFileEntity)

    @Delete
    suspend fun deleteLocalMusicFile(file: LocalMusicFileEntity)

    @Query("DELETE FROM local_music_files WHERE path = :path")
    suspend fun deleteByPath(path: String)

    @Query("DELETE FROM local_music_files")
    suspend fun clearAll()

    @Transaction
    suspend fun replaceAll(files: List<LocalMusicFileEntity>) {
        clearAll()
        if (files.isNotEmpty()) {
            upsertLocalMusicFiles(files)
        }
    }
}
