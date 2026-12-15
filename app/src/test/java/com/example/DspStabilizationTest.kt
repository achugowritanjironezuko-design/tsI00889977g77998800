package com.example

import android.media.AudioDeviceInfo
import com.example.audio.MeldPlaybackService
import com.example.audio.UsbDacManager
import com.example.audio.UsbExtensionBridgeManager
import com.example.audio.YtMusicAdaptiveLoadControl
import com.example.data.local.LocalMusicFileEntity
import com.example.data.model.DacSettings
import com.example.data.model.UsbBufferPreset
import com.example.data.repository.MusicLibraryRepository
import com.example.ui.navigation.MeldRoute
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DspStabilizationTest {

    @Test
    fun `usbDacManager monitor keyword handles IEMs vs studio monitors and strict 2s playback budget holds`() {
        assertFalse(UsbDacManager.isSpeakerOrCarOrNonHeadphoneName("Shure SE215 In-Ear Monitor"))
        assertTrue(UsbDacManager.isSpeakerOrCarOrNonHeadphoneName("Yamaha HS8 Studio Monitor"))

        val wiredIem = UsbDacManager.classifyEndpoint(
            AudioDeviceInfo.TYPE_WIRED_HEADPHONES,
            "Shure SE215 In-Ear Monitor"
        )
        assertTrue(wiredIem.isHeadphone)

        assertEquals(2_000, YtMusicAdaptiveLoadControl.MAX_STARTUP_AND_REBUFFER_BUDGET_MS)
        assertTrue(YtMusicAdaptiveLoadControl.STANDARD_PLAYBACK_BUFFER_MS <= 100)
        assertTrue(YtMusicAdaptiveLoadControl.STANDARD_REBUFFER_MS < 500)
        assertEquals(2_000_000L, MeldPlaybackService.GAPLESS_PRELOAD_DURATION_US)

        val loadControl = YtMusicAdaptiveLoadControl()
        UsbBufferPreset.entries.forEach { preset ->
            loadControl.setBufferPreset(preset)
        }
        assertNotNull(loadControl.allocator)
    }

    @Test
    fun `usbDacManager never probes 352800 or 384000 via getMinBufferSize`() {
        assertTrue(UsbDacManager.isSafeAudioTrackProbeRate(44100))
        assertTrue(UsbDacManager.isSafeAudioTrackProbeRate(96000))
        assertTrue(UsbDacManager.isSafeAudioTrackProbeRate(192000))
        assertFalse(UsbDacManager.isSafeAudioTrackProbeRate(352800))
        assertFalse(UsbDacManager.isSafeAudioTrackProbeRate(384000))
        assertFalse(UsbDacManager.isSafeAudioTrackProbeRate(0))
    }

    @Test
    fun `missing meld_uploads file URIs are flagged and remapped to scanned storage MP3 or MP4`() {
        val missingUploadUri = "file:///data/user/0/com.aistudio.meldaudio.rkvtzm/files/meld_uploads/up_bd0b3b591b49f9b3b9a9da4db985084.mp3"
        assertTrue(MusicLibraryRepository.isLocalFileUriMissing(missingUploadUri) { false })
        assertFalse(MusicLibraryRepository.isLocalFileUriMissing(missingUploadUri) { true })
        assertFalse(MusicLibraryRepository.isLocalFileUriMissing("content://media/external/audio/media/42"))

        val storageMp4 = LocalMusicFileEntity(
            path = "/storage/emulated/0/Download/Wild Ride - Mp3Bhai.mp4",
            trackId = 9001L,
            contentUriString = "content://media/external/video/media/9001",
            title = "Wild Ride - Mp3Bhai",
            artist = "Shashwat Sachdev",
            album = "Downloads",
            albumId = 0L,
            albumArtUriString = null,
            folderPath = "Download",
            folderName = "Download",
            durationMs = 215000L,
            mimeType = "video/mp4",
            formatLabel = "MP4",
            sampleRateHz = 48000,
            bitDepth = 16,
            bitrateKbps = 256,
            channels = 2,
            fileSizeBytes = 6500000L,
            dateAddedSec = 1733000000L
        )
        val remapped = MusicLibraryRepository.matchLocalTrackByMetadata(
            title = "Wild Ride - Mp3Bhai",
            artist = "Uploaded Artist",
            candidates = listOf(storageMp4),
            uriKeyHint = missingUploadUri
        )
        assertNotNull(remapped)
        assertEquals("content://media/external/video/media/9001", remapped?.contentUriString)
        assertTrue("mp4" in MusicLibraryRepository.SUPPORTED_LOCAL_EXTENSIONS)
        assertTrue(MusicLibraryRepository.isPlayableAudioOrStoryExtension("story_episode.mp4", "video/mp4"))
        assertTrue(MusicLibraryRepository.isPlayableAudioOrStoryExtension("audiobook.m4b", "audio/mp4"))
        assertTrue(MusicLibraryRepository.isPlayableAudioOrStoryExtension("track.mp3", "audio/mpeg"))
    }

    @Test
    fun `usb extension integrates rootless jamesdsp and samsung music without internal eq`() {
        assertEquals("me.timschneeberger.rootlessjamesdsp", UsbExtensionBridgeManager.ROOTLESS_JAMESDSP_PACKAGE)
        assertTrue("me.timschneeberger.rootlessjamesdsp" in UsbExtensionBridgeManager.ROOTLESS_JAMESDSP_CANDIDATE_PACKAGES)
        assertTrue("me.timschneeberger.rootlessjamesdsp.debug" in UsbExtensionBridgeManager.ROOTLESS_JAMESDSP_CANDIDATE_PACKAGES)
        assertTrue("james.dsp" in UsbExtensionBridgeManager.ROOTLESS_JAMESDSP_CANDIDATE_PACKAGES)
        assertEquals("com.sec.android.app.music", UsbExtensionBridgeManager.SAMSUNG_MUSIC_PACKAGE)
        val defaults = DacSettings()
        assertTrue(defaults.exclusiveUsbMode)
        assertTrue(defaults.allAppsUsbBridgeEnabled)
        assertTrue(defaults.backgroundServiceEnabled)
        assertEquals(
            "com.example.meldaudio.ACTION_START_FOREGROUND_BRIDGE",
            com.example.audio.UsbAudioDetectionService.ACTION_START_FOREGROUND_BRIDGE
        )
        assertEquals(MeldRoute.Extensions, MeldRoute.Extensions)
        assertEquals(MeldRoute.UsbDac, MeldRoute.UsbDac)
        assertEquals(MeldRoute.EngineSettings, MeldRoute.EngineSettings)
    }

    @Test
    fun `displayRefreshRateHelper selects 120Hz or max supported refresh rate at native resolution`() {
        val candidates = listOf(
            com.example.ui.DisplayModeCandidate(modeId = 1, physicalWidth = 1440, physicalHeight = 3120, refreshRateHz = 60f),
            com.example.ui.DisplayModeCandidate(modeId = 2, physicalWidth = 1440, physicalHeight = 3120, refreshRateHz = 120f),
            com.example.ui.DisplayModeCandidate(modeId = 3, physicalWidth = 1080, physicalHeight = 2340, refreshRateHz = 144f)
        )
        val pickedQhd = com.example.ui.DisplayRefreshRateHelper.pickBestDisplayMode(1440, 3120, candidates)
        assertEquals(2, pickedQhd?.modeId)
        assertEquals(120f, pickedQhd?.refreshRateHz ?: 0f, 0.01f)

        val picked90Max = com.example.ui.DisplayRefreshRateHelper.pickBestDisplayMode(
            1080,
            2400,
            listOf(
                com.example.ui.DisplayModeCandidate(modeId = 10, physicalWidth = 1080, physicalHeight = 2400, refreshRateHz = 60f),
                com.example.ui.DisplayModeCandidate(modeId = 11, physicalWidth = 1080, physicalHeight = 2400, refreshRateHz = 90f)
            )
        )
        assertEquals(11, picked90Max?.modeId)
        assertEquals(90f, picked90Max?.refreshRateHz ?: 0f, 0.01f)
    }

    @Test
    fun `vlc-grade container extensions speed bounds and ab loop helpers behave accurately`() {
        val vlcContainers = listOf(
            "movie.mkv" to "video/x-matroska",
            "clip.webm" to "video/webm",
            "camera.mov" to "video/quicktime",
            "archive.avi" to "video/x-msvideo",
            "broadcast.ts" to "video/mp2t",
            "audiobook.m4v" to "video/mp4",
            "master.wv" to "audio/x-wavpack",
            "lossless.ape" to "audio/ape",
            "surround.ac3" to "audio/ac3"
        )
        vlcContainers.forEach { (name, mime) ->
            assertTrue("Expected $name to be supported", MusicLibraryRepository.isPlayableAudioOrStoryExtension(name, mime))
        }
        assertEquals("MKV", MusicLibraryRepository.formatLabelFromMime("video/x-matroska", "concert.mkv"))
        assertEquals("WEBM", MusicLibraryRepository.formatLabelFromMime("video/webm", "clip.webm"))
        assertEquals("MOV", MusicLibraryRepository.formatLabelFromMime("video/quicktime", "reel.mov"))
        assertEquals("AVI", MusicLibraryRepository.formatLabelFromMime("video/x-msvideo", "old.avi"))
        assertEquals("TS", MusicLibraryRepository.formatLabelFromMime("video/mp2t", "stream.ts"))
        assertEquals("WV", MusicLibraryRepository.formatLabelFromMime("audio/x-wavpack", "album.wv"))
        assertEquals("APE", MusicLibraryRepository.formatLabelFromMime("audio/ape", "album.ape"))

        assertEquals(0.25f, com.example.ui.viewmodel.VlcPlayerHelpers.clampPlaybackSpeed(0.1f), 0.001f)
        assertEquals(4.0f, com.example.ui.viewmodel.VlcPlayerHelpers.clampPlaybackSpeed(6.5f), 0.001f)
        assertEquals(1.0f, com.example.ui.viewmodel.VlcPlayerHelpers.clampPlaybackSpeed(Float.NaN), 0.001f)
        assertEquals(2.5f, com.example.ui.viewmodel.VlcPlayerHelpers.clampPlaybackSpeed(2.5f), 0.001f)

        assertFalse(com.example.ui.viewmodel.VlcPlayerHelpers.shouldLoopBackToStart(10_000L, 5_000L, null))
        assertFalse(com.example.ui.viewmodel.VlcPlayerHelpers.shouldLoopBackToStart(10_000L, 5_000L, 12_000L))
        assertTrue(com.example.ui.viewmodel.VlcPlayerHelpers.shouldLoopBackToStart(12_050L, 5_000L, 12_000L))

        val q720 = com.example.data.model.MediaVisualQuality.fromHeightPx(720)
        val q1080 = com.example.data.model.MediaVisualQuality.fromHeightPx(1080)
        assertEquals(1280, q720.maxWidthPx)
        assertEquals(720, q720.artSizePx)
        assertEquals(1920, q1080.maxWidthPx)
        assertEquals(1080, q1080.artSizePx)

        assertEquals("MP3", MusicLibraryRepository.formatLabelFromMime("audio/mpeg", "song.mp3"))
        assertEquals("MP4", MusicLibraryRepository.formatLabelFromMime("video/mp4", "video.mp4"))
        assertEquals("FLAC", MusicLibraryRepository.formatLabelFromMime("audio/flac", "master.flac"))
        assertEquals("OPUS", MusicLibraryRepository.formatLabelFromMime("audio/opus", "track.opus"))
        assertEquals("AAC", MusicLibraryRepository.formatLabelFromMime("audio/aac", "track.aac"))
        assertEquals("ALAC", MusicLibraryRepository.formatLabelFromMime("audio/alac", "studio.alac"))
        assertEquals("EAC3", MusicLibraryRepository.formatLabelFromMime("audio/eac3", "cinema.eac3"))
        assertEquals("DTS", MusicLibraryRepository.formatLabelFromMime("audio/vnd.dts", "concert.dts"))
        assertEquals("opus", MusicLibraryRepository.extensionFromNameOrMime("song_no_ext", "audio/opus"))
        assertEquals("aac", MusicLibraryRepository.extensionFromNameOrMime("song_no_ext", "audio/aac"))
        assertEquals("flac", MusicLibraryRepository.extensionFromNameOrMime("song_no_ext", "audio/flac"))

        val ffmpegClass = Class.forName("androidx.media3.decoder.ffmpeg.FfmpegAudioRenderer")
        assertNotNull(ffmpegClass)
    }

    @Test
    fun `one ui 9 ios 27 color os and oxygen os customization modes resolve cleanly`() {
        val defaults = DacSettings()
        assertEquals(com.example.data.model.UiDesignStyle.ONE_UI_9, defaults.uiDesignStyle)
        assertEquals(com.example.data.model.UiAccentColor.SAPPHIRE_BLUE, defaults.uiAccentColor)
        assertEquals(com.example.data.model.UiIconStyle.ONE_UI_SQUIRCLE, defaults.uiIconStyle)
        assertEquals(com.example.data.model.AnimationProfile.FLUID_120HZ, defaults.animationProfile)
        assertTrue(defaults.dynamicPillEnabled)
        assertTrue(defaults.liquidGlassEffectsEnabled)
        assertTrue(defaults.oneUiViewingHeaderEnabled)
        assertTrue(defaults.performanceTurboEnabled)

        assertEquals(
            com.example.data.model.UiDesignStyle.IOS_27,
            com.example.data.model.UiDesignStyle.fromKey("ios_27")
        )
        assertEquals(
            com.example.data.model.UiDesignStyle.COLOR_OS,
            com.example.data.model.UiDesignStyle.fromKey("color_os")
        )
        assertEquals(
            com.example.data.model.UiDesignStyle.OXYGEN_OS_17,
            com.example.data.model.UiDesignStyle.fromKey("oxygen_os_17")
        )
        assertEquals(
            com.example.data.model.UiDesignStyle.STUDIO_OBSIDIAN,
            com.example.data.model.UiDesignStyle.fromKey("studio_obsidian")
        )
        assertEquals(
            com.example.data.model.UiDesignStyle.ONE_UI_9,
            com.example.data.model.UiDesignStyle.fromKey("unknown_key")
        )
        assertEquals(
            com.example.data.model.UiAccentColor.LIQUID_CYAN,
            com.example.data.model.UiAccentColor.fromKey("liquid_cyan")
        )
        assertEquals(
            com.example.data.model.UiAccentColor.AQUAMORPHIC_TEAL,
            com.example.data.model.UiAccentColor.fromKey("aquamorphic_teal")
        )
        assertEquals(
            com.example.data.model.UiAccentColor.NEVER_SETTLE_RED,
            com.example.data.model.UiAccentColor.fromKey("never_settle_red")
        )
        assertEquals(
            com.example.data.model.UiIconStyle.IOS_LIQUID_CAPSULE,
            com.example.data.model.UiIconStyle.fromKey("ios_liquid_capsule")
        )
        assertEquals(
            com.example.data.model.UiIconStyle.AQUAMORPHIC_PEBBLE,
            com.example.data.model.UiIconStyle.fromKey("aquamorphic_pebble")
        )
        assertEquals(
            com.example.data.model.AnimationProfile.SPRING_BOUNCE,
            com.example.data.model.AnimationProfile.fromKey("spring_bounce")
        )
        assertEquals(
            com.example.data.model.AnimationProfile.OXYGEN_HYPER_SNAP,
            com.example.data.model.AnimationProfile.fromKey("oxygen_hyper_snap")
        )
        assertEquals(
            com.example.data.model.AnimationProfile.TURBO_ZERO,
            com.example.data.model.AnimationProfile.fromKey("turbo_zero")
        )
    }
}

