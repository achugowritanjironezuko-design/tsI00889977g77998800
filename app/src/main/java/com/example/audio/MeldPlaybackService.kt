package com.example.audio

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.annotation.OptIn
import androidx.core.net.toUri
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionParameters
import androidx.media3.common.Tracks
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.ResolvingDataSource
import androidx.media3.datasource.cache.CacheDataSink
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.extractor.DefaultExtractorsFactory
import androidx.media3.session.DefaultMediaNotificationProvider
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import com.example.LiveDecodedFormat
import com.example.LiveHiResOutputState
import com.example.MainActivity
import com.example.MeldAudioApp
import com.example.R
import com.example.data.model.DacSettings
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

@OptIn(UnstableApi::class)
class MeldPlaybackService : MediaSessionService() {

    companion object {
        const val GAPLESS_PRELOAD_DURATION_US = 2_000_000L
    }

    private data class ServiceAudioConfig(
        val usbBufferPreset: com.example.data.model.UsbBufferPreset,
        val mediaVisualQuality: com.example.data.model.MediaVisualQuality,
        val gaplessPlayback: Boolean,
        val preferredOutputDeviceId: Int?,
        val bitPerfectMode: Boolean,
        val targetSampleRate: com.example.data.model.TargetSampleRate,
        val targetBitDepth: com.example.data.model.TargetBitDepth,
        val pauseOnUsbDetach: Boolean,
        val duckOnAudioFocus: Boolean
    )

    private fun DacSettings.toServiceAudioConfig(): ServiceAudioConfig = ServiceAudioConfig(
        usbBufferPreset = usbBufferPreset,
        mediaVisualQuality = mediaVisualQuality,
        gaplessPlayback = gaplessPlayback,
        preferredOutputDeviceId = preferredOutputDeviceId,
        bitPerfectMode = bitPerfectMode,
        targetSampleRate = targetSampleRate,
        targetBitDepth = targetBitDepth,
        pauseOnUsbDetach = pauseOnUsbDetach,
        duckOnAudioFocus = duckOnAudioFocus
    )

    private var mediaSession: MediaSession? = null
    private var exoPlayer: ExoPlayer? = null
    private var hiResProcessor: HiResSampleRateProcessor? = null
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private var hasAppliedDevice: Boolean = false
    private var lastAppliedDeviceId: Int? = null
    private var lastBitPerfectActive: Boolean? = null
    private var lastBitPerfectDeviceId: Int? = null
    private var lastTargetSampleRateHz: Int? = null
    private var lastTargetBitDepthBits: Int? = null
    private var lastVisualHeightPx: Int = -1
    private var hasConfiguredDspParams: Boolean = false
    private var lastRequestedRateOptionHz: Int = -1
    private var lastRequestedBitDepthOption: Int = -1
    private var lastEffectiveDspRateOptionHz: Int = -1
    private var lastEffectiveDspBitDepthOption: Int = -1
    private var lastRequestedBitPerfect: Boolean = false
    private var lastKnownHwMaxRateHz: Int = 48000
    private var lastDuckOnAudioFocus: Boolean? = null
    @Volatile
    private var runtimeRateCapHz: Int = 384000

    override fun onCreate() {
        super.onCreate()
        val app = application as MeldAudioApp

        val notificationProvider = DefaultMediaNotificationProvider.Builder(this)
            .setChannelId("meld_audio_playback")
            .setChannelName(R.string.notification_channel_name)
            .build()
            .apply {
                setSmallIcon(R.drawable.ic_notification_note)
            }
        setMediaNotificationProvider(notificationProvider)

        val playbackHttpClient = app.sharedHttpClient.newBuilder()
            .connectTimeout(1500, TimeUnit.MILLISECONDS)
            .readTimeout(4000, TimeUnit.MILLISECONDS)
            .retryOnConnectionFailure(true)
            .build()
        val httpDataSourceFactory = OkHttpDataSource.Factory(playbackHttpClient)

        val mediaCache = app.getOrCreateMediaCache()
        val localCacheDataSourceFactory = mediaCache?.let { cache ->
            CacheDataSource.Factory()
                .setCache(cache)
                .setUpstreamDataSourceFactory(httpDataSourceFactory)
                .setCacheWriteDataSinkFactory(
                    CacheDataSink.Factory()
                        .setCache(cache)
                        .setFragmentSize(1L * 1024L * 1024L)
                )
                .setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR)
        }

        val httpOrCachedDataSourceFactory: DataSource.Factory =
            localCacheDataSourceFactory ?: httpDataSourceFactory
        val baseDataSourceFactory = DefaultDataSource.Factory(this, httpOrCachedDataSourceFactory)
        val mediaMetaByUri = ConcurrentHashMap<String, Pair<String, String>>()

        fun rememberMediaItemHints(item: MediaItem?) {
            if (item == null) return
            val u = item.localConfiguration?.uri ?: item.requestMetadata.mediaUri ?: return
            val title = item.mediaMetadata.title?.toString()
                ?: item.requestMetadata.extras?.getString("trackTitle")
                ?: ""
            val artist = item.mediaMetadata.artist?.toString()
                ?: item.requestMetadata.extras?.getString("trackArtist")
                ?: ""
            if (title.isNotBlank() || artist.isNotBlank()) {
                mediaMetaByUri[u.toString()] = title to artist
            }
        }

        fun resolvePlayableUriBlocking(uri: Uri): Pair<Uri, Map<String, String>> {
            val uriKey = uri.toString()
            app.downloadManager.getCompletedLocalFile(uriKey)?.let { localFile ->
                return Uri.fromFile(localFile) to emptyMap()
            }
            val (titleHint, artistHint) = mediaMetaByUri[uriKey] ?: ("" to "")
            return try {
                app.resolveLocalOrStoredUriBlocking(uri, titleHint, artistHint)
            } catch (ioe: IOException) {
                throw ioe
            } catch (t: Throwable) {
                throw IOException("Audio resolution failed for $uriKey", t)
            }
        }

        val resolvingDataSourceFactory = ResolvingDataSource.Factory(baseDataSourceFactory) { dataSpec ->
            val (resolvedUri, extraHeaders) = resolvePlayableUriBlocking(dataSpec.uri)
            if (resolvedUri == dataSpec.uri && extraHeaders.isEmpty()) {
                dataSpec
            } else {
                val builder = dataSpec.buildUpon().setUri(resolvedUri)
                if (extraHeaders.isNotEmpty()) {
                    val headers = HashMap(dataSpec.httpRequestHeaders)
                    headers.putAll(extraHeaders)
                    builder.setHttpRequestHeaders(headers)
                }
                builder.build()
            }
        }

        val extractorsFactory = DefaultExtractorsFactory()
            .setConstantBitrateSeekingEnabled(true)
            .setConstantBitrateSeekingAlwaysEnabled(true)
        val mediaSourceFactory = DefaultMediaSourceFactory(resolvingDataSourceFactory, extractorsFactory)

        val processor = HiResSampleRateProcessor { outRate, outBits, isResampling, isBypassed ->
            app.liveHiResOutput.value = LiveHiResOutputState(
                outputSampleRateHz = outRate,
                outputBitDepthBits = outBits,
                isResampling = isResampling,
                isBypassed = isBypassed,
                isActive = outRate > 0
            )
        }.also { hiResProcessor = it }

        // 64-bit Blackman-Harris windowed-sinc precision processor upstream of AudioFlinger
        // (zero internal EQ/Crossfeed so RootlessJamesDSP remains clean).
        val renderersFactory = object : DefaultRenderersFactory(this) {
            override fun buildAudioSink(
                context: Context,
                enableFloatOutput: Boolean,
                enableAudioTrackPlaybackParams: Boolean
            ): AudioSink {
                return DefaultAudioSink.Builder(context)
                    .setEnableFloatOutput(true)
                    .setEnableAudioTrackPlaybackParams(enableAudioTrackPlaybackParams)
                    .setAudioProcessors(arrayOf(processor))
                    .build()
            }
        }
            .setEnableDecoderFallback(true)
            .setExtensionRendererMode(DefaultRenderersFactory.EXTENSION_RENDERER_MODE_PREFER)

        val audioAttrs = AudioAttributes.Builder()
            .setUsage(C.USAGE_MEDIA)
            .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
            .build()

        val loadControl = YtMusicAdaptiveLoadControl()

        val player = ExoPlayer.Builder(this, renderersFactory)
            .setMediaSourceFactory(mediaSourceFactory)
            .setLoadControl(loadControl)
            .setAudioAttributes(audioAttrs, true)
            .setHandleAudioBecomingNoisy(true)
            .setSkipSilenceEnabled(false)
            .setSeekBackIncrementMs(10_000L)
            .setSeekForwardIncrementMs(10_000L)
            .setWakeMode(C.WAKE_MODE_NETWORK)
            .build()
            .apply {
                pauseAtEndOfMediaItems = false
                preloadConfiguration = ExoPlayer.PreloadConfiguration(GAPLESS_PRELOAD_DURATION_US)
                trackSelectionParameters = trackSelectionParameters.buildUpon()
                    .setAudioOffloadPreferences(
                        TrackSelectionParameters.AudioOffloadPreferences.Builder()
                            .setAudioOffloadMode(TrackSelectionParameters.AudioOffloadPreferences.AUDIO_OFFLOAD_MODE_DISABLED)
                            .build()
                    )
                    .build()
            }

        var lastAudioSinkRecoveryKey: String? = null

        player.addListener(object : Player.Listener {
            override fun onAudioSessionIdChanged(audioSessionId: Int) {
                app.extensionBridgeManager.onPlaybackAudioSessionChanged(audioSessionId)
                serviceScope.launch {
                    applyEngineSettings(player, app, loadControl)
                }
            }

            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                rememberMediaItemHints(mediaItem)
                app.playbackError.value = null
                if (reason == Player.MEDIA_ITEM_TRANSITION_REASON_PLAYLIST_CHANGED) {
                    lastAudioSinkRecoveryKey = null
                }
                serviceScope.launch {
                    applyEngineSettings(player, app, loadControl)
                }
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                if (playbackState == Player.STATE_READY) {
                    app.isAutoRetryingStream.set(false)
                    app.playbackError.value = null
                    if (player.audioSessionId > 0) {
                        app.extensionBridgeManager.onPlaybackAudioSessionChanged(player.audioSessionId)
                    }
                }
            }

            override fun onTracksChanged(tracks: Tracks) {
                val audioFormat = tracks.groups
                    .firstOrNull { it.type == C.TRACK_TYPE_AUDIO && it.isSelected }
                    ?.let { group ->
                        val selectedIdx = (0 until group.length).firstOrNull { group.isTrackSelected(it) } ?: 0
                        if (group.length > 0) group.getTrackFormat(selectedIdx) else null
                    }
                if (audioFormat != null) {
                    val mimeLower = (audioFormat.sampleMimeType ?: "").lowercase()
                    val codecLower = (audioFormat.codecs ?: "").lowercase()
                    val isLosslessCodec = mimeLower.contains("flac") ||
                        mimeLower.contains("alac") ||
                        codecLower.contains("alac") ||
                        mimeLower.contains("truehd") ||
                        mimeLower.contains("mlp") ||
                        mimeLower.contains("wavpack")
                    val bitDepth = when (audioFormat.pcmEncoding) {
                        C.ENCODING_PCM_24BIT -> 24
                        C.ENCODING_PCM_32BIT, C.ENCODING_PCM_FLOAT -> 32
                        C.ENCODING_PCM_8BIT -> 8
                        else -> if (isLosslessCodec) 24 else 16
                    }
                    app.liveDecodedFormat.value = LiveDecodedFormat(
                        sampleRateHz = audioFormat.sampleRate.takeIf { it > 0 } ?: 44100,
                        channelCount = audioFormat.channelCount.takeIf { it > 0 } ?: 2,
                        bitDepth = bitDepth,
                        mimeType = audioFormat.sampleMimeType ?: "audio/*"
                    )
                }
            }

            override fun onPlayerError(error: PlaybackException) {
                val curUri = runCatching {
                    player.currentMediaItem?.localConfiguration?.uri
                        ?: player.currentMediaItem?.requestMetadata?.mediaUri
                }.getOrNull()
                val curKey = curUri?.toString()
                val idx = player.currentMediaItemIndex
                val attemptKey = "${curKey ?: "unknown"}_$idx"

                val isAudioSinkError =
                    error.errorCode == PlaybackException.ERROR_CODE_AUDIO_TRACK_INIT_FAILED ||
                        error.errorCode == PlaybackException.ERROR_CODE_AUDIO_TRACK_WRITE_FAILED

                val isRecoverableCodecOrSinkError =
                    isAudioSinkError ||
                        error.errorCode == PlaybackException.ERROR_CODE_DECODER_INIT_FAILED ||
                        error.errorCode == PlaybackException.ERROR_CODE_DECODING_FAILED ||
                        error.errorCode == PlaybackException.ERROR_CODE_DECODING_FORMAT_EXCEEDS_CAPABILITIES

                // Step down sample rate cap cleanly if hardware rejects ultra-high (352.8k/384k) AudioTrack
                val steppedRateKey = if (isAudioSinkError && runtimeRateCapHz > 48000) {
                    val nextCap = when {
                        runtimeRateCapHz > 192000 -> 192000
                        runtimeRateCapHz > 96000 -> 96000
                        else -> 48000
                    }
                    runtimeRateCapHz = nextCap
                    hiResProcessor?.updateParameters(
                        targetSampleRateHz = lastRequestedRateOptionHz.coerceAtMost(nextCap),
                        targetBitDepthBits = lastRequestedBitDepthOption,
                        bitPerfectMode = false,
                        maxHardwareRateHz = nextCap
                    )
                    "${attemptKey}_cap_$nextCap"
                } else {
                    attemptKey
                }

                if (isRecoverableCodecOrSinkError &&
                    lastAudioSinkRecoveryKey != steppedRateKey &&
                    idx in 0 until player.mediaItemCount
                ) {
                    lastAudioSinkRecoveryKey = steppedRateKey
                    val resumePos = player.currentPosition.coerceAtLeast(0L)
                    runCatching { app.usbDacManager.clearBitPerfectMixer() }
                    runCatching { player.setPreferredAudioDevice(null) }
                    lastBitPerfectActive = false
                    lastBitPerfectDeviceId = null
                    lastAppliedDeviceId = null
                    hasAppliedDevice = true
                    app.isAutoRetryingStream.set(true)
                    app.playbackError.value = null
                    runCatching {
                        player.seekTo(idx, resumePos)
                        player.prepare()
                        player.play()
                    }.onFailure {
                        app.isAutoRetryingStream.set(false)
                    }
                    return
                }

                app.isAutoRetryingStream.set(false)
                val rawCause = error.cause?.localizedMessage?.takeIf { it.isNotBlank() }
                    ?: error.localizedMessage
                    ?: "Playback error (${error.errorCodeName})"
                val friendly = if (rawCause.contains("ENOENT", ignoreCase = true) ||
                    error.cause is java.io.FileNotFoundException
                ) {
                    val title = mediaMetaByUri[curKey.orEmpty()]?.first?.takeIf { it.isNotBlank() }
                        ?: curUri?.lastPathSegment
                        ?: "this track"
                    "Media file not found for \"$title\" — tap Rescan or Pick Media Files to locate it."
                } else {
                    rawCause
                }
                app.playbackError.value = friendly
            }
        })

        val sessionCallback = object : MediaSession.Callback {
            override fun onAddMediaItems(
                mediaSession: MediaSession,
                controller: MediaSession.ControllerInfo,
                mediaItems: MutableList<MediaItem>
            ): ListenableFuture<MutableList<MediaItem>> {
                val resolved = mediaItems.map { item ->
                    rememberMediaItemHints(item)
                    if (item.localConfiguration != null) {
                        item
                    } else {
                        val restoredUri = item.requestMetadata.mediaUri
                            ?: item.requestMetadata.extras?.getString("streamUri")?.toUri()
                            ?: item.mediaId.takeIf { it.contains("://") }?.toUri()
                        val restoredMime = item.requestMetadata.extras?.getString("streamMimeType")
                        if (restoredUri != null) {
                            item.buildUpon()
                                .setUri(restoredUri)
                                .apply {
                                    if (!restoredMime.isNullOrBlank()) setMimeType(restoredMime)
                                }
                                .build()
                                .also { rememberMediaItemHints(it) }
                        } else {
                            item
                        }
                    }
                }.toMutableList()
                return Futures.immediateFuture(resolved)
            }
        }

        val sessionActivityIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        mediaSession = MediaSession.Builder(this, player)
            .setSessionActivity(sessionActivityIntent)
            .setCallback(sessionCallback)
            .build()

        exoPlayer = player

        serviceScope.launch {
            combine(
                app.preferencesRepository.dacSettings
                    .map { it.toServiceAudioConfig() }
                    .distinctUntilChanged(),
                app.usbDacManager.outputEndpoints,
                app.liveDecodedFormat,
                app.usbDacManager.routeEpoch
            ) { audioCfg, _, _, _ ->
                audioCfg
            }.collect { audioCfg ->
                applyAudioConfig(player, app, loadControl, audioCfg)
            }
        }
    }

    private suspend fun applyEngineSettings(
        player: ExoPlayer,
        app: MeldAudioApp,
        loadControl: YtMusicAdaptiveLoadControl
    ) {
        val cfg = app.preferencesRepository.dacSettings.first().toServiceAudioConfig()
        applyAudioConfig(player, app, loadControl, cfg)
    }

    private fun applyAudioConfig(
        player: ExoPlayer,
        app: MeldAudioApp,
        loadControl: YtMusicAdaptiveLoadControl,
        dac: ServiceAudioConfig
    ) {
        try {
            loadControl.setBufferPreset(dac.usbBufferPreset)
            player.pauseAtEndOfMediaItems = false
            player.skipSilenceEnabled = false
            player.setHandleAudioBecomingNoisy(dac.pauseOnUsbDetach)
            if (lastDuckOnAudioFocus != dac.duckOnAudioFocus) {
                lastDuckOnAudioFocus = dac.duckOnAudioFocus
                val attrs = AudioAttributes.Builder()
                    .setUsage(C.USAGE_MEDIA)
                    .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
                    .build()
                player.setAudioAttributes(attrs, dac.duckOnAudioFocus)
            }

            if (lastVisualHeightPx != dac.mediaVisualQuality.heightPx) {
                lastVisualHeightPx = dac.mediaVisualQuality.heightPx
                player.trackSelectionParameters = player.trackSelectionParameters
                    .buildUpon()
                    .setMaxVideoSize(dac.mediaVisualQuality.maxWidthPx, dac.mediaVisualQuality.heightPx)
                    .setMaxVideoFrameRate(120)
                    .build()
            }

            val desiredPreloadUs = if (dac.gaplessPlayback) {
                GAPLESS_PRELOAD_DURATION_US
            } else {
                C.TIME_UNSET
            }
            if (player.preloadConfiguration.targetPreloadDurationUs != desiredPreloadUs) {
                player.preloadConfiguration = if (dac.gaplessPlayback) {
                    ExoPlayer.PreloadConfiguration(GAPLESS_PRELOAD_DURATION_US)
                } else {
                    ExoPlayer.PreloadConfiguration.DEFAULT
                }
            }

            app.usbDacManager.syncPreferredDevice(dac.preferredOutputDeviceId)
            val activeIds = app.usbDacManager.outputEndpoints.value.map { it.deviceId }.toSet()
            val selectedDevice = if (app.usbDacManager.isExplicitlyRoutedToExternalHardware()) {
                app.usbDacManager.getSelectedAudioDeviceInfo()?.takeIf { dev ->
                    activeIds.isEmpty() || activeIds.contains(dev.id)
                }
            } else {
                null
            }

            val selectedDeviceId = selectedDevice?.id
            if (!hasAppliedDevice || lastAppliedDeviceId != selectedDeviceId) {
                if (lastAppliedDeviceId != selectedDeviceId) {
                    // New output hardware detected: lift any prior software step-down ceiling
                    runtimeRateCapHz = 384000
                }
                val routedOk = runCatching {
                    player.setPreferredAudioDevice(selectedDevice)
                }.isSuccess
                if (!routedOk && selectedDevice != null) {
                    runCatching { player.setPreferredAudioDevice(null) }
                    lastAppliedDeviceId = null
                } else {
                    lastAppliedDeviceId = selectedDeviceId
                }
                hasAppliedDevice = true
            }

            val bitPerfectActive = dac.bitPerfectMode
            val liveFmt = app.liveDecodedFormat.value
            val hwMaxRate = app.usbDacManager.getMaxHardwareSampleRateHz()
            if (hwMaxRate > lastKnownHwMaxRateHz) {
                // Hardware capability upgraded (e.g., USB Host UAC probe unlocked 96k/192k)
                runtimeRateCapHz = 384000
            }
            lastKnownHwMaxRateHz = hwMaxRate

            val dspMaxCap = if (bitPerfectActive) {
                hwMaxRate.coerceAtMost(runtimeRateCapHz)
            } else {
                // Allow software DSP upsampling up to user's chosen 48..384 kHz target (bounded only by runtime fallback cap)
                maxOf(hwMaxRate, dac.targetSampleRate.hz.takeIf { it > 0 } ?: hwMaxRate).coerceAtMost(runtimeRateCapHz)
            }

            val targetHz = if (dac.targetSampleRate.hz > 0) {
                dac.targetSampleRate.hz.coerceAtMost(dspMaxCap)
            } else {
                liveFmt.sampleRateHz.takeIf { it > 0 } ?: 44100
            }
            val targetBits = if (dac.targetBitDepth.bits > 0) {
                dac.targetBitDepth.bits
            } else {
                liveFmt.bitDepth
            }

            // Lock Bit-Perfect mixer FIRST so we know exact HAL-locked sample rate & PCM bit depth
            val currentUsbDeviceId = app.usbDacManager.getSelectedAudioDeviceInfo()?.id
            if (bitPerfectActive) {
                if (player.playbackParameters != PlaybackParameters.DEFAULT) {
                    player.playbackParameters = PlaybackParameters.DEFAULT
                }
                if (player.volume != 1.0f) {
                    player.volume = 1.0f
                }
                if (lastBitPerfectActive != true ||
                    lastBitPerfectDeviceId != currentUsbDeviceId ||
                    lastTargetSampleRateHz != targetHz ||
                    lastTargetBitDepthBits != targetBits
                ) {
                    app.usbDacManager.configureBitPerfectMixer(
                        enable = true,
                        targetSampleRateHz = targetHz,
                        targetBitDepthBits = targetBits
                    )
                    lastBitPerfectActive = true
                    lastBitPerfectDeviceId = currentUsbDeviceId
                    lastTargetSampleRateHz = targetHz
                    lastTargetBitDepthBits = targetBits
                }
            } else if (lastBitPerfectActive != false) {
                app.usbDacManager.clearBitPerfectMixer()
                lastBitPerfectActive = false
                lastBitPerfectDeviceId = null
                lastTargetSampleRateHz = null
                lastTargetBitDepthBits = null
            }

            val bpRate = if (bitPerfectActive) app.usbDacManager.getActiveBitPerfectRateHz() else 0
            val bpBits = if (bitPerfectActive) app.usbDacManager.getActiveBitPerfectBitDepthBits() else 0
            val selectedEndpoint = app.usbDacManager.outputEndpoints.value.firstOrNull { it.isSelected }

            // Per Android AudioMixerAttributes spec: AudioTrack must match locked Bit-Perfect rate & encoding
            val effectiveTargetRateOption = if (dac.targetSampleRate.hz > 0) {
                dac.targetSampleRate.hz
            } else if (bitPerfectActive && bpRate > 0 && liveFmt.sampleRateHz > 0 &&
                bpRate != liveFmt.sampleRateHz &&
                selectedEndpoint?.bitPerfectMixerRates?.contains(liveFmt.sampleRateHz) != true
            ) {
                bpRate
            } else {
                dac.targetSampleRate.hz
            }

            val effectiveBitDepthOption = if (dac.targetBitDepth.bits > 0) {
                dac.targetBitDepth.bits
            } else if (bitPerfectActive && bpBits > 0) {
                bpBits
            } else {
                dac.targetBitDepth.bits
            }

            if (lastRequestedRateOptionHz != dac.targetSampleRate.hz) {
                // User intentionally picked a new rate: lift temporary fallback cap to retry cleanly
                runtimeRateCapHz = 384000
            }
            val effectiveMaxCap = if (lastRequestedRateOptionHz != dac.targetSampleRate.hz) {
                if (bitPerfectActive) hwMaxRate else maxOf(hwMaxRate, dac.targetSampleRate.hz.takeIf { it > 0 } ?: hwMaxRate)
            } else {
                dspMaxCap
            }

            hiResProcessor?.updateParameters(
                targetSampleRateHz = effectiveTargetRateOption,
                targetBitDepthBits = effectiveBitDepthOption,
                bitPerfectMode = bitPerfectActive,
                maxHardwareRateHz = effectiveMaxCap
            )

            // Re-configure AudioSink format immediately when rate, bit depth, or bit-perfect alignment changes mid-playback
            val userDspSettingChanged = hasConfiguredDspParams && (
                lastRequestedRateOptionHz != dac.targetSampleRate.hz ||
                    lastRequestedBitDepthOption != dac.targetBitDepth.bits ||
                    lastEffectiveDspRateOptionHz != effectiveTargetRateOption ||
                    lastEffectiveDspBitDepthOption != effectiveBitDepthOption ||
                    lastRequestedBitPerfect != bitPerfectActive
                )
            lastRequestedRateOptionHz = dac.targetSampleRate.hz
            lastRequestedBitDepthOption = dac.targetBitDepth.bits
            lastEffectiveDspRateOptionHz = effectiveTargetRateOption
            lastEffectiveDspBitDepthOption = effectiveBitDepthOption
            lastRequestedBitPerfect = bitPerfectActive
            hasConfiguredDspParams = true

            if (userDspSettingChanged &&
                player.mediaItemCount > 0 &&
                (player.playbackState == Player.STATE_READY || player.playbackState == Player.STATE_BUFFERING)
            ) {
                val resumePos = player.currentPosition.coerceAtLeast(0L)
                val curIdx = player.currentMediaItemIndex
                val wasPlayWhenReady = player.playWhenReady
                if (curIdx in 0 until player.mediaItemCount) {
                    player.stop()
                    player.seekTo(curIdx, resumePos)
                    player.prepare()
                    player.playWhenReady = wasPlayWhenReady
                }
            }
        } catch (_: Throwable) {
        }
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? {
        return mediaSession
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        val player = mediaSession?.player
        if (player == null || !player.playWhenReady || player.mediaItemCount == 0) {
            stopSelf()
        }
    }

    override fun onDestroy() {
        serviceScope.cancel()
        runCatching {
            (application as? MeldAudioApp)?.extensionBridgeManager?.closeCurrentAudioSession()
        }
        mediaSession?.run {
            try {
                player.release()
            } catch (_: Throwable) {
            }
            try {
                release()
            } catch (_: Throwable) {
            }
            mediaSession = null
        }
        exoPlayer = null
        super.onDestroy()
    }
}
