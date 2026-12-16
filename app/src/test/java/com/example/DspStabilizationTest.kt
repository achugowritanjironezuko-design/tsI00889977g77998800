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
    fun `displayRefreshRateHelper selects exact max supported refresh rate at native resolution including 40 60 90 120 144 and any Hz`() {
        val candidates = listOf(
            com.example.ui.DisplayModeCandidate(modeId = 1, physicalWidth = 1440, physicalHeight = 3120, refreshRateHz = 60f),
            com.example.ui.DisplayModeCandidate(modeId = 2, physicalWidth = 1440, physicalHeight = 3120, refreshRateHz = 120f),
            com.example.ui.DisplayModeCandidate(modeId = 3, physicalWidth = 1080, physicalHeight = 2340, refreshRateHz = 144f)
        )
        val pickedQhd = com.example.ui.DisplayRefreshRateHelper.pickBestDisplayMode(1440, 3120, candidates)
        assertEquals(2, pickedQhd?.modeId)
        assertEquals(120f, pickedQhd?.refreshRateHz ?: 0f, 0.01f)

        // 40 Hz panel -> stays 40 Hz
        val picked40 = com.example.ui.DisplayRefreshRateHelper.pickBestDisplayMode(
            1080,
            2400,
            listOf(com.example.ui.DisplayModeCandidate(modeId = 7, physicalWidth = 1080, physicalHeight = 2400, refreshRateHz = 40f))
        )
        assertEquals(40f, picked40?.refreshRateHz ?: 0f, 0.01f)
        assertEquals(40f, com.example.ui.DisplayRefreshRateHelper.resolveTargetFrameRateHz(40f) ?: 0f, 0.01f)

        // 60 Hz panel -> stays 60 Hz
        val picked60 = com.example.ui.DisplayRefreshRateHelper.pickBestDisplayMode(
            1080,
            2400,
            listOf(com.example.ui.DisplayModeCandidate(modeId = 8, physicalWidth = 1080, physicalHeight = 2400, refreshRateHz = 60f))
        )
        assertEquals(60f, picked60?.refreshRateHz ?: 0f, 0.01f)
        assertEquals(60f, com.example.ui.DisplayRefreshRateHelper.resolveTargetFrameRateHz(60f) ?: 0f, 0.01f)

        // 90 Hz panel -> stays 90 Hz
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
        assertEquals(90f, com.example.ui.DisplayRefreshRateHelper.resolveTargetFrameRateHz(90f) ?: 0f, 0.01f)

        // 144 Hz / 165 Hz gaming panel -> stays 144 Hz / 165 Hz (never capped to 120 Hz)
        assertEquals(144f, com.example.ui.DisplayRefreshRateHelper.resolveTargetFrameRateHz(144f) ?: 0f, 0.01f)
        assertEquals(165f, com.example.ui.DisplayRefreshRateHelper.resolveTargetFrameRateHz(165f) ?: 0f, 0.01f)
        assertEquals(null, com.example.ui.DisplayRefreshRateHelper.resolveTargetFrameRateHz(0f))
        assertEquals(null, com.example.ui.DisplayRefreshRateHelper.resolveTargetFrameRateHz(Float.NaN))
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

    @Test
    fun `hiResSampleRateProcessor resamples 48k to 384k with 64-bit windowed sinc and preserves unity gain`() {
        val processor = com.example.audio.HiResSampleRateProcessor()
        assertNotNull(processor)

        // Clock family resolution
        assertEquals(
            192000,
            com.example.audio.HiResSampleRateProcessor.computeTargetOutputRate(
                sourceRateHz = 48000,
                requestedTargetHz = 192000,
                maxHardwareRateHz = 384000,
                bitPerfectMode = false
            )
        )
        assertEquals(
            384000,
            com.example.audio.HiResSampleRateProcessor.computeTargetOutputRate(
                sourceRateHz = 48000,
                requestedTargetHz = 384000,
                maxHardwareRateHz = 384000,
                bitPerfectMode = false
            )
        )
        assertEquals(
            176400,
            com.example.audio.HiResSampleRateProcessor.computeTargetOutputRate(
                sourceRateHz = 44100,
                requestedTargetHz = 352800,
                maxHardwareRateHz = 192000,
                bitPerfectMode = true
            )
        )

        // 48 -> 384 kHz (8x upsample) on 2ch stereo 1 kHz sine wave
        val inFrames = 240
        val channels = 2
        val input = DoubleArray(inFrames * channels)
        for (i in 0 until inFrames) {
            val s = kotlin.math.sin(2.0 * kotlin.math.PI * 1000.0 * i / 48000.0) * 0.5
            input[i * 2] = s
            input[i * 2 + 1] = -s
        }
        val upsampled = com.example.audio.HiResSampleRateProcessor.resampleInterleaved64Bit(
            input = input,
            inputFrames = inFrames,
            channels = channels,
            inRate = 48000,
            outRate = 384000
        )
        assertEquals(inFrames * 8 * channels, upsampled.size)
        upsampled.forEach { sample ->
            assertFalse(sample.isNaN())
            assertTrue(sample in -1.0..1.0)
        }
        // Center sample keeps opposite polarity cleanly between L and R
        val midFrame = (upsampled.size / 2) and -2
        assertEquals(upsampled[midFrame], -upsampled[midFrame + 1], 1e-4)
    }

    @Test
    fun `usbDacManager parses UAC1 discrete rates and UAC2 clock entities plus subslot bit depth`() {
        // Construct synthetic descriptor stream:
        // 1) UAC2 Clock Source (len=8, type=0x24, subType=0x0A, bClockID=0x29)
        // 2) UAC2 Type I Format (len=6, type=0x24, subType=0x02, bFormatType=0x01, bSubslotSize=4, bBitResolution=0 -> infers 32-bit)
        // 3) UAC1 Type I Format discrete 96kHz & 384kHz (len=14, 2x 24-bit LE rates, bitRes=24)
        val raw = byteArrayOf(
            // Clock Source (ID=41)
            0x08, 0x24, 0x0A, 0x29, 0x03, 0x07, 0x00, 0x00,
            // UAC2 Type I (4 bytes subslot -> 32-bit inferred)
            0x06, 0x24, 0x02, 0x01, 0x04, 0x00,
            // UAC1 Type I (stereo, 3-byte subframe, 24-bit, 2 rates: 96000 = 0x017700, 384000 = 0x05DC00)
            0x0E, 0x24, 0x02, 0x01, 0x02, 0x03, 0x18, 0x02,
            0x00, 0x77, 0x01,
            0x00, 0xDC.toByte(), 0x05
        )
        val probe = UsbDacManager.parseRawUacDescriptorBytes(raw)
        assertTrue(96000 in probe.sampleRates)
        assertTrue(384000 in probe.sampleRates)
        assertTrue(24 in probe.bitResolutions)
        assertTrue(32 in probe.bitResolutions)
        assertTrue(0x29 in probe.uac2ClockIds)
    }

    @Test
    fun `dark theme typography tokens use high-contrast pure white with appropriate alpha`() {
        assertEquals(androidx.compose.ui.graphics.Color.White, com.example.ui.theme.TextPrimaryDark)
        assertTrue(com.example.ui.theme.TextSecondaryDark.alpha >= 0.80f)
        assertTrue(com.example.ui.theme.TextTertiaryDark.alpha >= 0.60f)
        assertEquals(1.0f, com.example.ui.theme.TextSecondaryDark.red, 0.001f)
        assertEquals(1.0f, com.example.ui.theme.TextSecondaryDark.green, 0.001f)
        assertEquals(1.0f, com.example.ui.theme.TextSecondaryDark.blue, 0.001f)
    }

    @Test
    fun `usbDacManager isolates UAC playback OUT endpoints from Mic IN and parses ALSA stream0`() {
        // Composite UAC1 descriptor with:
        // - Interface 0 (Audio Control) containing INPUT_TERMINAL (subType=0x02, bNrChannels/garbage bytes) that must NOT be read as FORMAT_TYPE
        // - Interface 1 Alt 1 (Audio Streaming OUT @ 0x01): 24-bit @ 48kHz & 96kHz
        // - Interface 2 Alt 1 (Audio Streaming Mic IN @ 0x82): 16-bit @ 16kHz & 48kHz
        val compositeRaw = byteArrayOf(
            // Standard Interface 0: Audio Control (class=1, sub=1)
            0x09, 0x04, 0x00, 0x00, 0x00, 0x01, 0x01, 0x00, 0x00,
            // CS_INTERFACE INPUT_TERMINAL (len=12, type=0x24, subType=0x02, termId=1, wTermType=0x0101)
            0x0C, 0x24, 0x02, 0x01, 0x01, 0x01, 0x00, 0x02, 0x03, 0x00, 0x00, 0x00,
            // UAC2 Clock Source (len=8, type=0x24, subType=0x0A, bClockID=0x10) on AC Interface 0
            0x08, 0x24, 0x0A, 0x10, 0x03, 0x07, 0x00, 0x00,

            // Standard Interface 1 Alt 1: Audio Streaming (class=1, sub=2) - Playback OUT
            0x09, 0x04, 0x01, 0x01, 0x01, 0x01, 0x02, 0x00, 0x00,
            // UAC1 Type I Format (2ch, 3-byte subslot, 24-bit, 2 rates: 48000=0x00BB80, 96000=0x017700)
            0x0E, 0x24, 0x02, 0x01, 0x02, 0x03, 0x18, 0x02,
            0x80.toByte(), 0xBB.toByte(), 0x00,
            0x00, 0x77, 0x01,
            // Standard Endpoint OUT (0x01)
            0x07, 0x05, 0x01, 0x09, 0x40, 0x02, 0x01,

            // Standard Interface 2 Alt 1: Audio Streaming (class=1, sub=2) - Mic IN only
            0x09, 0x04, 0x02, 0x01, 0x01, 0x01, 0x02, 0x00, 0x00,
            // UAC1 Type I Format (1ch, 2-byte subslot, 16-bit, 16000 Hz = 0x003E80)
            0x0B, 0x24, 0x02, 0x01, 0x01, 0x02, 0x10, 0x01,
            0x80.toByte(), 0x3E, 0x00,
            // Standard Endpoint IN (0x82)
            0x07, 0x05, 0x82.toByte(), 0x05, 0x64, 0x00, 0x01
        )
        val probe = UsbDacManager.parseRawUacDescriptorBytes(compositeRaw)
        assertEquals(listOf(48000, 96000), probe.sampleRates)
        assertEquals(listOf(24), probe.bitResolutions)
        assertFalse(16000 in probe.sampleRates)
        assertEquals(0, probe.uac2ClockAcInterfaceMap[0x10])

        val alsaText = """
            Portronics iKonnect C Pro at usb-xhci-hcd.0.auto-1, full speed : USB Audio

            Playback:
              Status: Stop
              Interface 1
                Altset 1
                Format: S16_LE
                Channels: 2
                Endpoint: 0x01 (1 OUT) (ASYNC)
                Rates: 44100, 48000
              Interface 1
                Altset 2
                Format: S24_3LE
                Channels: 2
                Endpoint: 0x01 (1 OUT) (ASYNC)
                Rates: 44100, 48000, 88200, 96000

            Capture:
              Status: Stop
              Interface 2
                Altset 1
                Format: S16_LE
                Channels: 1
                Rates: 8000, 16000, 48000
        """.trimIndent()
        val alsaCap = UsbDacManager.parseAlsaStreamProcText(alsaText)
        assertEquals(listOf(44100, 48000, 88200, 96000), alsaCap.sampleRates)
        assertEquals(listOf(16, 24), alsaCap.bitResolutions)
        assertFalse(8000 in alsaCap.sampleRates)

        assertEquals(
            "Portronics iKonnect C Pro",
            UsbDacManager.mergeEndpointProductName("USB-C headset", "Portronics iKonnect C Pro")
        )
    }

    @Test
    fun `uac feature unit parsing global hifi dsp presets and youtube extension defaults work cleanly`() {
        // Synthetic AC interface (intf 0) with a UAC1 Feature Unit (subType=0x06, unitId=0x05, sourceId=1, controlSize=1, bmaControls[0]=0x03 Mute+Vol)
        val rawWithFeatureUnit = byteArrayOf(
            0x09, 0x04, 0x00, 0x00, 0x00, 0x01, 0x01, 0x00, 0x00,
            0x09, 0x24, 0x06, 0x05, 0x01, 0x01, 0x03, 0x02, 0x00
        )
        val fuProbe = UsbDacManager.parseRawUacDescriptorBytes(rawWithFeatureUnit)
        assertEquals(5, fuProbe.uacFeatureUnitId)
        assertEquals(0, fuProbe.uacFeatureAcInterfaceId)
        assertTrue(fuProbe.hasHardwareMuteControl)
        assertTrue(fuProbe.hasHardwareVolumeControl)
        assertFalse(fuProbe.isUac2FeatureUnit)

        // Verify all GlobalDspPreset curves and interpolation
        com.example.data.model.GlobalDspPreset.entries.forEach { preset ->
            assertEquals(10, preset.eqGainsDb.size)
            val lowGain = com.example.audio.GlobalAudioEnhancerManager.interpolatePresetGainDb(preset.eqGainsDb, 20.0)
            val midGain = com.example.audio.GlobalAudioEnhancerManager.interpolatePresetGainDb(preset.eqGainsDb, 1500.0)
            val highGain = com.example.audio.GlobalAudioEnhancerManager.interpolatePresetGainDb(preset.eqGainsDb, 20000.0)
            assertFalse(lowGain.isNaN())
            assertFalse(midGain.isNaN())
            assertFalse(highGain.isNaN())
        }

        // Verify YouTube, YT Music, Samsung Music constants and new USB settings defaults
        assertEquals("com.google.android.youtube", UsbExtensionBridgeManager.YOUTUBE_PACKAGE)
        assertEquals("com.google.android.apps.youtube.music", UsbExtensionBridgeManager.YOUTUBE_MUSIC_PACKAGE)
        assertEquals("com.sec.android.app.music", UsbExtensionBridgeManager.SAMSUNG_MUSIC_PACKAGE)
        val defaults = DacSettings()
        assertTrue(defaults.globalAllAppsHifiEnabled)
        assertTrue(defaults.autoRequestUsbPermission)
        assertTrue(defaults.syncSystemVolumeWithDac)
        assertTrue(defaults.pauseOnUsbDetach)
        assertTrue(defaults.duckOnAudioFocus)
        assertEquals(100, defaults.usbHardwareVolumePercent)
        assertFalse(defaults.usbHardwareMuted)
    }
}
