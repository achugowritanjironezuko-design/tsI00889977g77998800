package com.example.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        PlaylistEntity::class,
        PlaylistTrackCrossRef::class,
        FavoriteTrackEntity::class,
        CustomEqPresetEntity::class,
        ImportedUriEntity::class,
        SavedTrackEntity::class,
        DownloadedTrackEntity::class,
        SavedAlbumEntity::class,
        LocalMusicFileEntity::class
    ],
    version = 3,
    exportSchema = false
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun meldDao(): MeldDao
    abstract fun localMusicFileDao(): LocalMusicFileDao

    companion object {
        @Volatile
        private var INSTANCE: AppDatabase? = null

        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `saved_tracks` (
                        `uriString` TEXT NOT NULL,
                        `trackId` INTEGER NOT NULL,
                        `title` TEXT NOT NULL,
                        `artist` TEXT NOT NULL,
                        `album` TEXT NOT NULL,
                        `albumId` INTEGER NOT NULL,
                        `albumArtUriString` TEXT,
                        `folderPath` TEXT NOT NULL,
                        `folderName` TEXT NOT NULL,
                        `durationMs` INTEGER NOT NULL,
                        `mimeType` TEXT NOT NULL,
                        `formatLabel` TEXT NOT NULL,
                        `sampleRateHz` INTEGER NOT NULL,
                        `bitDepth` INTEGER NOT NULL,
                        `bitrateKbps` INTEGER NOT NULL,
                        `channels` INTEGER NOT NULL,
                        `fileSizeBytes` INTEGER NOT NULL,
                        `dateAddedSec` INTEGER NOT NULL,
                        `isLiked` INTEGER NOT NULL,
                        `isUploaded` INTEGER NOT NULL,
                        `isDownloaded` INTEGER NOT NULL,
                        `isRemoteStream` INTEGER NOT NULL,
                        `streamSourceLabel` TEXT,
                        `updatedAt` INTEGER NOT NULL,
                        PRIMARY KEY(`uriString`)
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_saved_tracks_trackId` ON `saved_tracks` (`trackId`)")

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `downloaded_tracks` (
                        `uriString` TEXT NOT NULL,
                        `trackId` INTEGER NOT NULL,
                        `localFilePath` TEXT NOT NULL,
                        `mediaStoreUriString` TEXT,
                        `title` TEXT NOT NULL,
                        `artist` TEXT NOT NULL,
                        `album` TEXT NOT NULL,
                        `albumArtUriString` TEXT,
                        `durationMs` INTEGER NOT NULL,
                        `mimeType` TEXT NOT NULL,
                        `formatLabel` TEXT NOT NULL,
                        `sampleRateHz` INTEGER NOT NULL,
                        `bitDepth` INTEGER NOT NULL,
                        `bitrateKbps` INTEGER NOT NULL,
                        `channels` INTEGER NOT NULL,
                        `fileSizeBytes` INTEGER NOT NULL,
                        `status` TEXT NOT NULL,
                        `downloadedAt` INTEGER NOT NULL,
                        PRIMARY KEY(`uriString`)
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_downloaded_tracks_trackId` ON `downloaded_tracks` (`trackId`)")

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `saved_albums` (
                        `albumKey` TEXT NOT NULL,
                        `title` TEXT NOT NULL,
                        `artist` TEXT NOT NULL,
                        `artUriString` TEXT,
                        `trackCount` INTEGER NOT NULL,
                        `totalDurationMs` INTEGER NOT NULL,
                        `hasHiRes` INTEGER NOT NULL,
                        `savedAt` INTEGER NOT NULL,
                        PRIMARY KEY(`albumKey`)
                    )
                    """.trimIndent()
                )
            }
        }

        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `local_music_files` (
                        `path` TEXT NOT NULL,
                        `trackId` INTEGER NOT NULL,
                        `contentUriString` TEXT NOT NULL,
                        `title` TEXT NOT NULL,
                        `artist` TEXT NOT NULL,
                        `album` TEXT NOT NULL,
                        `albumId` INTEGER NOT NULL,
                        `albumArtUriString` TEXT,
                        `folderPath` TEXT NOT NULL,
                        `folderName` TEXT NOT NULL,
                        `durationMs` INTEGER NOT NULL,
                        `mimeType` TEXT NOT NULL,
                        `formatLabel` TEXT NOT NULL,
                        `sampleRateHz` INTEGER NOT NULL,
                        `bitDepth` INTEGER NOT NULL,
                        `bitrateKbps` INTEGER NOT NULL,
                        `channels` INTEGER NOT NULL,
                        `fileSizeBytes` INTEGER NOT NULL,
                        `dateAddedSec` INTEGER NOT NULL,
                        `lastScannedAt` INTEGER NOT NULL,
                        PRIMARY KEY(`path`)
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_local_music_files_trackId` ON `local_music_files` (`trackId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_local_music_files_artist` ON `local_music_files` (`artist`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_local_music_files_album` ON `local_music_files` (`album`)")
            }
        }

        fun getInstance(context: Context): AppDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    AppDatabase::class.java,
                    "meld_audio_db"
                )
                    .addMigrations(MIGRATION_1_2, MIGRATION_2_3)
                    .build()
                    .also { INSTANCE = it }
            }
        }
    }
}
