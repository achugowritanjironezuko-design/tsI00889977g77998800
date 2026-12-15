package com.example

import android.content.Context
import android.media.AudioDeviceInfo
import androidx.core.net.toUri
import androidx.room.Room
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import com.example.audio.MeldPlaybackService
import com.example.audio.UsbDacManager
import com.example.audio.UsbExtensionBridgeManager
import com.example.audio.YtMusicAdaptiveLoadControl
import com.example.data.local.AppDatabase
import com.example.data.local.LocalMusicFileDao
import com.example.data.local.LocalMusicFileEntity
import com.example.data.local.MeldDao
import com.example.data.local.PlaylistEntity
import com.example.data.local.PlaylistTrackCrossRef
import com.example.data.model.AlbumGroup
import com.example.data.model.AudioTrackItem
import com.example.data.model.DownloadStatus
import com.example.data.model.UsbBufferPreset
import com.example.data.repository.MusicLibraryRepository
import com.example.data.repository.TrackDownloadManager
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.net.ServerSocket
import kotlin.concurrent.thread

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class MeldCoreTests {

    private lateinit var context: Context
    private lateinit var db: AppDatabase
    private lateinit var dao: MeldDao
    private lateinit var localMusicFileDao: LocalMusicFileDao

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        dao = db.meldDao()
        localMusicFileDao = db.localMusicFileDao()
    }

    @After
    fun tearDown() {
        db.close()
        File(context.filesDir, "meld_downloads").deleteRecursively()
    }

    private fun sampleRemoteTrack(
        id: Long = -1001L,
        url: String = "https://example.com/audio/track.m4a",
        title: String = "Reference Tone",
        artist: String = "Studio Artist",
        album: String = "Master Album",
        mimeType: String = "audio/mp4",
        formatLabel: String = "AAC",
        sampleRateHz: Int = 44100,
        bitDepth: Int = 16,
        streamSourceLabel: String? = "OFFLINE"
    ) = AudioTrackItem(
        id = id,
        contentUri = url.toUri(),
        title = title,
        artist = artist,
        album = album,
        albumId = 0L,
        albumArtUri = null,
        folderPath = "USB Extension",
        folderName = "USB Extension",
        durationMs = 180_000L,
        mimeType = mimeType,
        formatLabel = formatLabel,
        sampleRateHz = sampleRateHz,
        bitDepth = bitDepth,
        bitrateKbps = 320,
        channels = 2,
        fileSizeBytes = 0L,
        dateAddedSec = 1_700_000_000L,
        isRemoteStream = true,
        streamSourceLabel = streamSourceLabel
    )

    @Test
    fun `audioTrackItem specSummary and liveRadio detection`() {
        val hiRes = sampleRemoteTrack(
            formatLabel = "FLAC",
            sampleRateHz = 96000,
            bitDepth = 24
        )
        assertTrue(hiRes.isHiRes)
        assertEquals("FLAC • 24bit • 96kHz", hiRes.specSummary)
        assertFalse(hiRes.isLiveRadioStream)

        val fractional = sampleRemoteTrack(
            formatLabel = "AAC",
            sampleRateHz = 44100,
            bitDepth = 16
        )
        assertFalse(fractional.isHiRes)
        assertEquals("AAC • 16bit • 44.1kHz", fractional.specSummary)

        val hlsRadio = sampleRemoteTrack(
            url = "https://radio.example.com/live/stream.m3u8",
            mimeType = "application/vnd.apple.mpegurl",
            streamSourceLabel = "FLAC RADIO"
        )
        assertTrue(hlsRadio.isLiveRadioStream)
    }

    @Test
    fun `room migration 1 to 2 creates saved_tracks downloaded_tracks and saved_albums`() {
        val dbName = "migration_test_${System.nanoTime()}.db"
        val dbFile = context.getDatabasePath(dbName)
        dbFile.parentFile?.mkdirs()

        val v1Helper = FrameworkSQLiteOpenHelperFactory().create(
            SupportSQLiteOpenHelper.Configuration.builder(context)
                .name(dbName)
                .callback(object : SupportSQLiteOpenHelper.Callback(1) {
                    override fun onCreate(db: SupportSQLiteDatabase) {
                        db.execSQL("CREATE TABLE IF NOT EXISTS `playlists` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `name` TEXT NOT NULL, `createdAt` INTEGER NOT NULL)")
                    }

                    override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
                })
                .build()
        )
        val sqliteDb = v1Helper.writableDatabase
        AppDatabase.MIGRATION_1_2.migrate(sqliteDb)

        val tables = mutableSetOf<String>()
        sqliteDb.query("SELECT name FROM sqlite_master WHERE type='table'").use { cursor ->
            while (cursor.moveToNext()) {
                tables.add(cursor.getString(0))
            }
        }
        v1Helper.close()
        dbFile.delete()

        assertTrue(tables.contains("saved_tracks"))
        assertTrue(tables.contains("downloaded_tracks"))
        assertTrue(tables.contains("saved_albums"))
    }

    @Test
    fun `trackDownloadManager rejects live radio and downloads remote audio cleanly`() = runBlocking {
        val server = ServerSocket(0)
        val port = server.localPort
        val payload = ByteArray(8192) { (it % 127).toByte() }

        val serverThread = thread(start = true) {
            try {
                server.soTimeout = 5000
                val socket = server.accept()
                socket.use { s ->
                    val reader = s.getInputStream().bufferedReader()
                    while (true) {
                        val line = reader.readLine() ?: break
                        if (line.isEmpty()) break
                    }
                    val header = (
                        "HTTP/1.1 200 OK\r\n" +
                            "Content-Type: audio/mp4\r\n" +
                            "Content-Length: ${payload.size}\r\n" +
                            "Connection: close\r\n\r\n"
                        ).toByteArray(Charsets.US_ASCII)
                    val out = s.getOutputStream()
                    out.write(header)
                    out.write(payload)
                    out.flush()
                }
            } catch (_: Throwable) {
            }
        }

        try {
            val manager = TrackDownloadManager(
                context = context,
                dao = dao,
                baseHttpClient = OkHttpClient(),
                streamResolver = { uri -> uri to emptyMap() }
            )

            val radioTrack = sampleRemoteTrack(
                id = -2001L,
                url = "https://stream.example.com/live.m3u8",
                streamSourceLabel = "FLAC RADIO"
            )
            manager.enqueueDownload(radioTrack)
            val radioState = manager.downloadStates.value[radioTrack.contentUri.toString()]
            assertNull(radioState)

            val trackUrl = "http://127.0.0.1:$port/master.m4a"
            val validTrack = sampleRemoteTrack(id = -3001L, url = trackUrl, title = "Offline Test Track")
            manager.enqueueDownload(validTrack)

            val deadline = System.currentTimeMillis() + 5000L
            var completedState = manager.downloadStates.value[trackUrl]
            while (completedState?.status != DownloadStatus.COMPLETED && System.currentTimeMillis() < deadline) {
                Thread.sleep(50L)
                completedState = manager.downloadStates.value[trackUrl]
            }

            assertNotNull(completedState)
            assertEquals(DownloadStatus.COMPLETED, completedState?.status)

            val localFile = manager.getCompletedLocalFile(trackUrl)
            assertNotNull(localFile)
            assertTrue(localFile!!.exists())
            assertEquals(payload.size.toLong(), localFile.length())

            val dlEntity = dao.getDownloadedTrackByUri(trackUrl)
            assertNotNull(dlEntity)
            assertEquals("COMPLETED", dlEntity?.status)

            val savedEntity = dao.getSavedTrackByUri(trackUrl)
            assertNotNull(savedEntity)
            assertTrue(savedEntity!!.isDownloaded)

            val plId = dao.insertPlaylist(PlaylistEntity(name = "Test Playlist"))
            dao.addTrackToPlaylist(PlaylistTrackCrossRef(plId, validTrack.id, 0))
            assertTrue(dao.isTrackInAnyPlaylist(validTrack.id))

            manager.deleteDownload(trackUrl)
            assertNull(manager.getCompletedLocalFile(trackUrl))
            assertNull(dao.getDownloadedTrackByUri(trackUrl))
            val savedAfterPlDelete = dao.getSavedTrackByUri(trackUrl)
            assertNotNull(savedAfterPlDelete)
            assertFalse(savedAfterPlDelete!!.isDownloaded)
        } finally {
            runCatching { server.close() }
            serverThread.join(1000)
        }
    }

    @Test
    fun `musicLibraryRepository persists favorites playlists and saved albums`() = runBlocking {
        val repo = MusicLibraryRepository(context, dao)
        val track = sampleRemoteTrack(id = -4001L, url = "https://example.com/song.flac", formatLabel = "FLAC")

        val liked = repo.toggleFavorite(track)
        assertTrue(liked)
        assertTrue(repo.favoriteIdsFlow.first().contains(track.id))
        assertTrue(dao.getSavedTrackByUri(track.contentUri.toString())?.isLiked == true)

        val album = AlbumGroup(
            id = 10L,
            title = track.album,
            artist = track.artist,
            artUri = null,
            trackCount = 1,
            totalDurationMs = track.durationMs,
            hasHiRes = true
        )
        assertTrue(repo.toggleSaveAlbum(album, listOf(track)))
        assertEquals(1, repo.savedAlbumsFlow.first().size)

        val plId = repo.saveQueueAsPlaylist("Audiophile Mix", listOf(track))
        val playlists = repo.playlistsFlow.first()
        assertEquals(1, playlists.size)
        assertEquals(1, playlists.first().trackCount)
        assertTrue(dao.isTrackInAnyPlaylist(track.id))

        repo.removeTrackFromPlaylist(plId, track.id)
        assertFalse(dao.isTrackInAnyPlaylist(track.id))
    }

    @Test
    fun `room migration 2 to 3 creates local_music_files table and indexes`() {
        val dbName = "migration_2_3_test_${System.nanoTime()}.db"
        val dbFile = context.getDatabasePath(dbName)
        dbFile.parentFile?.mkdirs()

        val v2Helper = FrameworkSQLiteOpenHelperFactory().create(
            SupportSQLiteOpenHelper.Configuration.builder(context)
                .name(dbName)
                .callback(object : SupportSQLiteOpenHelper.Callback(2) {
                    override fun onCreate(db: SupportSQLiteDatabase) {
                        db.execSQL("CREATE TABLE IF NOT EXISTS `playlists` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `name` TEXT NOT NULL, `createdAt` INTEGER NOT NULL)")
                    }

                    override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
                })
                .build()
        )
        val sqliteDb = v2Helper.writableDatabase
        AppDatabase.MIGRATION_2_3.migrate(sqliteDb)

        val tables = mutableSetOf<String>()
        sqliteDb.query("SELECT name FROM sqlite_master WHERE type='table'").use { cursor ->
            while (cursor.moveToNext()) {
                tables.add(cursor.getString(0))
            }
        }
        val indexes = mutableSetOf<String>()
        sqliteDb.query("SELECT name FROM sqlite_master WHERE type='index'").use { cursor ->
            while (cursor.moveToNext()) {
                indexes.add(cursor.getString(0))
            }
        }
        v2Helper.close()
        dbFile.delete()

        assertTrue(tables.contains("local_music_files"))
        assertTrue(indexes.contains("index_local_music_files_trackId"))
        assertTrue(indexes.contains("index_local_music_files_artist"))
        assertTrue(indexes.contains("index_local_music_files_album"))
    }

    @Test
    fun `localMusicFileDao supports upsert query search update replaceAll and delete`() = runBlocking {
        val fileA = LocalMusicFileEntity(
            path = "/storage/emulated/0/Music/Ambient/01_Dawn.flac",
            trackId = 101L,
            contentUriString = "content://media/external/audio/media/101",
            title = "Dawn",
            artist = "Nils Frahm",
            album = "Spaces",
            durationMs = 245_000L,
            mimeType = "audio/flac",
            formatLabel = "FLAC",
            sampleRateHz = 96000,
            bitDepth = 24
        )
        val fileB = LocalMusicFileEntity(
            path = "/storage/emulated/0/Music/Jazz/BlueInGreen.mp3",
            trackId = 102L,
            contentUriString = "content://media/external/audio/media/102",
            title = "Blue in Green",
            artist = "Miles Davis",
            album = "Kind of Blue",
            durationMs = 337_000L,
            mimeType = "audio/mpeg",
            formatLabel = "MP3"
        )

        localMusicFileDao.upsertLocalMusicFile(fileA)
        localMusicFileDao.upsertLocalMusicFile(fileB)

        val all = localMusicFileDao.getAllLocalMusicFiles().first()
        assertEquals(2, all.size)
        assertEquals("Blue in Green", all[0].title)
        assertEquals("Dawn", all[1].title)

        val fetchedByPath = localMusicFileDao.getLocalMusicFileByPath(fileA.path)
        assertNotNull(fetchedByPath)
        assertEquals(245_000L, fetchedByPath?.durationMs)
        assertEquals("Nils Frahm", fetchedByPath?.artist)
        assertEquals("Spaces", fetchedByPath?.album)

        val byArtist = localMusicFileDao.getLocalMusicFilesByArtist("nils frahm").first()
        assertEquals(1, byArtist.size)
        assertEquals(fileA.path, byArtist.first().path)

        val byAlbum = localMusicFileDao.getLocalMusicFilesByAlbum("KIND OF BLUE").first()
        assertEquals(1, byAlbum.size)
        assertEquals(fileB.path, byAlbum.first().path)

        val searchResults = localMusicFileDao.searchLocalMusicFiles("Dawn").first()
        assertEquals(1, searchResults.size)
        assertEquals("Nils Frahm", searchResults.first().artist)

        localMusicFileDao.updateLocalMusicFile(fileA.copy(durationMs = 250_000L))
        assertEquals(250_000L, localMusicFileDao.getLocalMusicFileByPath(fileA.path)?.durationMs)

        localMusicFileDao.deleteByPath(fileB.path)
        assertEquals(1, localMusicFileDao.getAllLocalMusicFilesOnce().size)

        localMusicFileDao.replaceAll(listOf(fileB))
        val afterReplace = localMusicFileDao.getAllLocalMusicFilesOnce()
        assertEquals(1, afterReplace.size)
        assertEquals(fileB.path, afterReplace.first().path)
    }

    @Test
    fun `musicLibraryRepository caches queries and deletes local music file metadata`() = runBlocking {
        val repo = MusicLibraryRepository(context, dao, localMusicFileDao)
        val localFile = LocalMusicFileEntity(
            path = "/storage/emulated/0/Music/Lossless/Horizon.wav",
            trackId = 505L,
            contentUriString = "content://media/external/audio/media/505",
            title = "Horizon",
            artist = "Max Richter",
            album = "Sleep",
            durationMs = 420_000L,
            mimeType = "audio/wav",
            formatLabel = "WAV",
            sampleRateHz = 48000,
            bitDepth = 24
        )

        repo.saveLocalMusicFile(localFile)
        val cachedTracks = repo.cachedLocalMusicFilesFlow.first()
        assertEquals(1, cachedTracks.size)
        assertEquals("Horizon", cachedTracks.first().title)
        assertEquals("Max Richter", cachedTracks.first().artist)
        assertEquals("Sleep", cachedTracks.first().album)
        assertEquals(420_000L, cachedTracks.first().durationMs)

        assertEquals(1, repo.getLocalMusicFilesByArtist("Max Richter").first().size)
        assertEquals(1, repo.getLocalMusicFilesByAlbum("Sleep").first().size)
        assertEquals(1, repo.searchLocalMusicFiles("Lossless").first().size)

        repo.deleteLocalMusicFileByPath(localFile.path)
        assertTrue(repo.cachedLocalMusicFilesFlow.first().isEmpty())
    }

    @Test
    fun `usbBufferPreset switching preserves shared allocator and strict 2s playback budget`() {
        val loadControl = YtMusicAdaptiveLoadControl()
        val initialAllocator = loadControl.allocator
        UsbBufferPreset.entries.forEach { preset ->
            loadControl.setBufferPreset(preset)
            assertEquals(initialAllocator, loadControl.allocator)
        }
        assertEquals(2_000, YtMusicAdaptiveLoadControl.MAX_STARTUP_AND_REBUFFER_BUDGET_MS)
        assertEquals(2_000_000L, MeldPlaybackService.GAPLESS_PRELOAD_DURATION_US)
    }

    @Test
    fun `usbEndpoint classifier distinguishes headphones speakers car audio and monitors`() {
        val wired = UsbDacManager.classifyEndpoint(
            AudioDeviceInfo.TYPE_WIRED_HEADPHONES,
            "Sennheiser HD 600"
        )
        assertTrue(wired.isHeadphone)

        val usbDac = UsbDacManager.classifyEndpoint(
            AudioDeviceInfo.TYPE_USB_DEVICE,
            "FiiO KA13 USB DAC"
        )
        assertTrue(usbDac.isHeadphone)

        val builtinSpeaker = UsbDacManager.classifyEndpoint(
            AudioDeviceInfo.TYPE_BUILTIN_SPEAKER,
            "Phone Speaker"
        )
        assertFalse(builtinSpeaker.isHeadphone)

        val carAudio = UsbDacManager.classifyEndpoint(
            AudioDeviceInfo.TYPE_BLUETOOTH_A2DP,
            "Toyota CarPlay Stereo"
        )
        assertFalse(carAudio.isHeadphone)

        val iem = UsbDacManager.classifyEndpoint(
            AudioDeviceInfo.TYPE_WIRED_HEADPHONES,
            "Shure SE215 In-Ear Monitor"
        )
        assertTrue(iem.isHeadphone)

        val studioMon = UsbDacManager.classifyEndpoint(
            AudioDeviceInfo.TYPE_AUX_LINE,
            "Yamaha HS8 Studio Monitor"
        )
        assertFalse(studioMon.isHeadphone)
    }

    @Test
    fun `extensionBridgeManager discovers priority partners and initializes safely`() {
        val manager = UsbExtensionBridgeManager(context)
        manager.refreshExtensionEcosystem()
        val apps = manager.discoveredMusicApps.value
        assertTrue(apps.any { it.appName.contains("Meld", ignoreCase = true) })
        assertTrue(apps.any { it.packageName == UsbExtensionBridgeManager.SAMSUNG_MUSIC_PACKAGE })
        assertEquals(UsbExtensionBridgeManager.ROOTLESS_JAMESDSP_PACKAGE, manager.rootlessState.value.packageName)
    }
}
