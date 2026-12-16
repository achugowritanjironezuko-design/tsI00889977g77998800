package com.example.audio

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.AudioPlaybackConfiguration
import android.media.audiofx.AudioEffect
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import androidx.core.net.toUri
import com.example.data.model.ActiveAudioSessionInfo
import com.example.data.model.MusicExtensionAppInfo
import com.example.data.model.RootlessJamesDspState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * Coordinates the USB Extension ecosystem:
 * 1. Bridges Android AudioEffect sessions & AudioPlaybackCapture compatibility to RootlessJamesDSP.
 * 2. Discovers Meld, Samsung Music, and all installed music apps across OEM devices.
 * 3. Observes active system audio playback configurations via [AudioManager.AudioPlaybackCallback].
 */
class UsbExtensionBridgeManager(private val context: Context) {

    companion object {
        const val ROOTLESS_JAMESDSP_PACKAGE = "me.timschneeberger.rootlessjamesdsp"
        val ROOTLESS_JAMESDSP_CANDIDATE_PACKAGES = listOf(
            "me.timschneeberger.rootlessjamesdsp",
            "me.timschneeberger.rootlessjamesdsp.debug",
            "james.dsp",
            "com.james.dsp",
            "me.timschneeb.rootlessjamesdsp"
        )
        const val ROOTLESS_JAMESDSP_RELEASES_URL =
            "https://github.com/ThePBone/RootlessJamesDSP/releases"
        const val SAMSUNG_MUSIC_PACKAGE = "com.sec.android.app.music"
        const val YOUTUBE_PACKAGE = "com.google.android.youtube"
        const val YOUTUBE_MUSIC_PACKAGE = "com.google.android.apps.youtube.music"

        private val KNOWN_MUSIC_PACKAGES = linkedMapOf(
            SAMSUNG_MUSIC_PACKAGE to ("Samsung Music" to true),
            YOUTUBE_PACKAGE to ("YouTube" to true),
            YOUTUBE_MUSIC_PACKAGE to ("YouTube Music" to true),
            "com.spotify.music" to ("Spotify" to true),
            "com.maxmpz.audioplayer" to ("Poweramp" to false),
            "com.apple.android.music" to ("Apple Music" to false),
            "com.aspiro.tidal" to ("TIDAL" to false),
            "com.qobuz.music" to ("Qobuz" to false),
            "com.neutroncode.mp" to ("Neutron Music Player" to false),
            "org.videolan.vlc" to ("VLC" to false),
            "com.foobar2000.foobar2000" to ("foobar2000" to false),
            "com.extreamsd.usbaudioplayerpro" to ("USB Audio Player PRO" to false),
            "com.hiby.music" to ("HiBy Music" to false),
            "com.fiio.music" to ("FiiO Music" to false),
            "com.bandcamp.android" to ("Bandcamp" to false),
            "com.soundcloud.android" to ("SoundCloud" to false),
            "com.amazon.mp3" to ("Amazon Music" to false),
            "deezer.android.app" to ("Deezer" to false),
            "app.revanced.android.youtube" to ("YouTube ReVanced" to false),
            "app.rvx.android.youtube" to ("YouTube RVX" to false),
            "app.revanced.android.apps.youtube.music" to ("YT Music ReVanced" to false),
            "org.schabi.newpipe" to ("NewPipe" to false),
            "com.google.android.apps.youtube.kids" to ("YouTube Kids" to false),
            "com.jio.media.jiobeats" to ("JioSaavn" to false),
            "com.gaana" to ("Gaana" to false),
            "com.bsbportal.music" to ("Wynk Music" to false),
            "com.miui.player" to ("Xiaomi Music" to false),
            "com.heytap.music" to ("HeyTap / ColorOS Music" to false),
            "com.oppo.music" to ("OPPO Music" to false),
            "com.oneplus.music" to ("OnePlus Music" to false),
            "com.sonyericsson.music" to ("Sony Music" to false),
            "com.spotify.lite" to ("Spotify Lite" to false),
            "com.mxtech.videoplayer.ad" to ("MX Player" to false),
            "com.mxtech.videoplayer.pro" to ("MX Player Pro" to false)
        )
    }

    private val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
    private val bridgeScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    @Volatile
    private var refreshJob: Job? = null

    private val _rootlessState = MutableStateFlow(RootlessJamesDspState())
    val rootlessState: StateFlow<RootlessJamesDspState> = _rootlessState.asStateFlow()

    private val _discoveredMusicApps = MutableStateFlow<List<MusicExtensionAppInfo>>(emptyList())
    val discoveredMusicApps: StateFlow<List<MusicExtensionAppInfo>> = _discoveredMusicApps.asStateFlow()

    private val _activeAudioSessions = MutableStateFlow<List<ActiveAudioSessionInfo>>(emptyList())
    val activeAudioSessions: StateFlow<List<ActiveAudioSessionInfo>> = _activeAudioSessions.asStateFlow()

    @Volatile
    private var currentAudioSessionId: Int = 0
    @Volatile
    private var resolvedRootlessPackage: String = ROOTLESS_JAMESDSP_PACKAGE
    private var playbackCallbackRegistered = false

    private val playbackCallback: AudioManager.AudioPlaybackCallback? =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            object : AudioManager.AudioPlaybackCallback() {
                override fun onPlaybackConfigChanged(configs: MutableList<AudioPlaybackConfiguration>?) {
                    updateActivePlaybackSessions(configs.orEmpty())
                }
            }
        } else {
            null
        }

    fun startMonitoring() {
        refreshExtensionEcosystemAsync()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && !playbackCallbackRegistered) {
            val cb = playbackCallback ?: return
            runCatching {
                audioManager?.registerAudioPlaybackCallback(cb, Handler(Looper.getMainLooper()))
                playbackCallbackRegistered = true
                updateActivePlaybackSessions(audioManager?.activePlaybackConfigurations.orEmpty())
            }
        }
    }

    fun stopMonitoring() {
        refreshJob?.cancel()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && playbackCallbackRegistered) {
            val cb = playbackCallback
            if (cb != null) {
                runCatching { audioManager?.unregisterAudioPlaybackCallback(cb) }
            }
            playbackCallbackRegistered = false
        }
    }

    /**
     * Deterministic synchronous refresh used by tests and worker threads.
     */
    fun refreshExtensionEcosystem() {
        runCatching { refreshRootlessJamesDspStatus() }
        runCatching { refreshInstalledMusicApps() }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            runCatching {
                updateActivePlaybackSessions(audioManager?.activePlaybackConfigurations.orEmpty())
            }
        }
    }

    /**
     * Non-blocking single-flight background refresh for UI & lifecycle callbacks.
     */
    fun refreshExtensionEcosystemAsync(force: Boolean = false) {
        if (!force && refreshJob?.isActive == true) return
        refreshJob?.cancel()
        refreshJob = bridgeScope.launch {
            refreshExtensionEcosystem()
        }
    }

    private fun getPackageInfoCompat(pm: PackageManager, packageName: String) =
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.getPackageInfo(packageName, PackageManager.PackageInfoFlags.of(0))
            } else {
                @Suppress("DEPRECATION")
                pm.getPackageInfo(packageName, 0)
            }
        }.getOrNull()

    private fun discoverJamesDspViaIntents(pm: PackageManager): String? {
        val effectPanelIntent = Intent(AudioEffect.ACTION_DISPLAY_AUDIO_EFFECT_CONTROL_PANEL)
        val activities = runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.queryIntentActivities(
                    effectPanelIntent,
                    PackageManager.ResolveInfoFlags.of(PackageManager.MATCH_ALL.toLong())
                )
            } else {
                @Suppress("DEPRECATION")
                pm.queryIntentActivities(effectPanelIntent, 0)
            }
        }.getOrDefault(emptyList())

        val matchedActivityPkg = activities.firstOrNull { info ->
            val pkg = info.activityInfo?.packageName.orEmpty()
            val lbl = runCatching { info.loadLabel(pm).toString() }.getOrDefault("")
            pkg != context.packageName && (
                pkg.contains("jamesdsp", ignoreCase = true) ||
                    lbl.contains("jamesdsp", ignoreCase = true) ||
                    lbl.contains("james dsp", ignoreCase = true)
                )
        }?.activityInfo?.packageName
        if (!matchedActivityPkg.isNullOrBlank()) return matchedActivityPkg

        val sessionIntent = Intent(AudioEffect.ACTION_OPEN_AUDIO_EFFECT_CONTROL_SESSION)
        val receivers = runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.queryBroadcastReceivers(
                    sessionIntent,
                    PackageManager.ResolveInfoFlags.of(PackageManager.MATCH_ALL.toLong())
                )
            } else {
                @Suppress("DEPRECATION")
                pm.queryBroadcastReceivers(sessionIntent, 0)
            }
        }.getOrDefault(emptyList())

        return receivers.firstOrNull { info ->
            val pkg = info.activityInfo?.packageName.orEmpty()
            val lbl = runCatching { info.loadLabel(pm).toString() }.getOrDefault("")
            pkg != context.packageName && (
                pkg.contains("jamesdsp", ignoreCase = true) ||
                    lbl.contains("jamesdsp", ignoreCase = true) ||
                    lbl.contains("james dsp", ignoreCase = true)
                )
        }?.activityInfo?.packageName
    }

    fun refreshRootlessJamesDspStatus() {
        val pm = context.packageManager
        var detectedPkg: String? = null
        var pkgInfo: android.content.pm.PackageInfo? = null

        for (candidate in ROOTLESS_JAMESDSP_CANDIDATE_PACKAGES) {
            val info = getPackageInfoCompat(pm, candidate)
            if (info != null) {
                detectedPkg = candidate
                pkgInfo = info
                break
            }
        }

        if (pkgInfo == null) {
            val fallbackPkg = discoverJamesDspViaIntents(pm)
            if (!fallbackPkg.isNullOrBlank()) {
                detectedPkg = fallbackPkg
                pkgInfo = getPackageInfoCompat(pm, fallbackPkg)
            }
        }

        val installed = pkgInfo != null || !detectedPkg.isNullOrBlank()
        val effectivePkg = detectedPkg ?: ROOTLESS_JAMESDSP_PACKAGE
        resolvedRootlessPackage = effectivePkg
        val versionName = pkgInfo?.versionName
        val summary = if (installed) {
            "RootlessJamesDSP v${versionName ?: "installed"} ready • EQ & Crossfeed active system-wide"
        } else {
            "RootlessJamesDSP not installed — tap Get Extension or use Android System Effects"
        }

        _rootlessState.value = _rootlessState.value.copy(
            packageName = effectivePkg,
            isInstalled = installed,
            versionName = versionName,
            activeAudioSessionId = currentAudioSessionId,
            playbackCaptureAllowed = true,
            statusSummary = summary
        )
    }

    fun onPlaybackAudioSessionChanged(sessionId: Int) {
        if (sessionId <= 0 || sessionId == currentAudioSessionId) return
        val previous = currentAudioSessionId
        if (previous > 0) {
            broadcastAudioEffectControlSession(previous, open = false)
        }
        currentAudioSessionId = sessionId
        broadcastAudioEffectControlSession(sessionId, open = true)
        _rootlessState.value = _rootlessState.value.copy(
            activeAudioSessionId = sessionId,
            sessionBroadcastSent = true
        )
    }

    fun closeCurrentAudioSession() {
        val prev = currentAudioSessionId
        if (prev > 0) {
            broadcastAudioEffectControlSession(prev, open = false)
            currentAudioSessionId = 0
            _rootlessState.value = _rootlessState.value.copy(
                activeAudioSessionId = 0,
                sessionBroadcastSent = false
            )
        }
    }

    private fun broadcastAudioEffectControlSession(sessionId: Int, open: Boolean) {
        if (sessionId <= 0) return
        val action = if (open) {
            AudioEffect.ACTION_OPEN_AUDIO_EFFECT_CONTROL_SESSION
        } else {
            AudioEffect.ACTION_CLOSE_AUDIO_EFFECT_CONTROL_SESSION
        }
        runCatching {
            val intent = Intent(action).apply {
                putExtra(AudioEffect.EXTRA_AUDIO_SESSION, sessionId)
                putExtra(AudioEffect.EXTRA_PACKAGE_NAME, context.packageName)
                putExtra(AudioEffect.EXTRA_CONTENT_TYPE, AudioEffect.CONTENT_TYPE_MUSIC)
            }
            context.sendBroadcast(intent)
        }
    }

    fun openRootlessJamesDsp(): Boolean {
        refreshRootlessJamesDspStatus()
        val pm = context.packageManager
        val candidates = (listOf(resolvedRootlessPackage) + ROOTLESS_JAMESDSP_CANDIDATE_PACKAGES).distinct()
        for (pkg in candidates) {
            val launchIntent = pm.getLaunchIntentForPackage(pkg)
            if (launchIntent != null) {
                launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                val launched = runCatching {
                    context.startActivity(launchIntent)
                    true
                }.getOrDefault(false)
                if (launched) return true
            }
        }
        if (_rootlessState.value.isInstalled) {
            val panelIntent = Intent(AudioEffect.ACTION_DISPLAY_AUDIO_EFFECT_CONTROL_PANEL).apply {
                setPackage(resolvedRootlessPackage)
                putExtra(AudioEffect.EXTRA_PACKAGE_NAME, context.packageName)
                putExtra(AudioEffect.EXTRA_CONTENT_TYPE, AudioEffect.CONTENT_TYPE_MUSIC)
                if (currentAudioSessionId > 0) {
                    putExtra(AudioEffect.EXTRA_AUDIO_SESSION, currentAudioSessionId)
                }
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            if (runCatching { context.startActivity(panelIntent); true }.getOrDefault(false)) {
                return true
            }
        }
        return openRootlessJamesDspDownloadPage()
    }

    fun openRootlessJamesDspDownloadPage(): Boolean {
        val intent = Intent(Intent.ACTION_VIEW, ROOTLESS_JAMESDSP_RELEASES_URL.toUri()).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return runCatching {
            context.startActivity(intent)
            true
        }.getOrDefault(false)
    }

    private fun buildSystemEffectsIntent(): Intent {
        return Intent(AudioEffect.ACTION_DISPLAY_AUDIO_EFFECT_CONTROL_PANEL).apply {
            putExtra(AudioEffect.EXTRA_PACKAGE_NAME, context.packageName)
            putExtra(AudioEffect.EXTRA_CONTENT_TYPE, AudioEffect.CONTENT_TYPE_MUSIC)
            if (currentAudioSessionId > 0) {
                putExtra(AudioEffect.EXTRA_AUDIO_SESSION, currentAudioSessionId)
            }
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    }

    fun canOpenSystemAudioEffectsPanel(): Boolean {
        return runCatching {
            buildSystemEffectsIntent().resolveActivity(context.packageManager) != null
        }.getOrDefault(false)
    }

    fun openSystemAudioEffectsPanel(): Boolean {
        return runCatching {
            context.startActivity(buildSystemEffectsIntent())
            true
        }.getOrDefault(false)
    }

    fun canOpenSystemSoundSettings(): Boolean {
        val intent = Intent(android.provider.Settings.ACTION_SOUND_SETTINGS)
        return runCatching { intent.resolveActivity(context.packageManager) != null }.getOrDefault(false)
    }

    fun openSystemSoundSettings(): Boolean {
        val intent = Intent(android.provider.Settings.ACTION_SOUND_SETTINGS).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return runCatching {
            context.startActivity(intent)
            true
        }.getOrDefault(false)
    }

    fun canOpenDeveloperUsbSettings(): Boolean {
        val intent = Intent(android.provider.Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS)
        return runCatching { intent.resolveActivity(context.packageManager) != null }.getOrDefault(false)
    }

    fun openDeveloperUsbSettings(): Boolean {
        val intent = Intent(android.provider.Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return runCatching {
            context.startActivity(intent)
            true
        }.getOrDefault(false)
    }

    fun launchMusicApp(packageName: String): Boolean {
        val launchIntent = context.packageManager.getLaunchIntentForPackage(packageName) ?: return false
        launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return runCatching {
            context.startActivity(launchIntent)
            true
        }.getOrDefault(false)
    }

    fun refreshInstalledMusicApps() {
        val pm = context.packageManager
        val found = linkedMapOf<String, MusicExtensionAppInfo>()

        fun inspectAndAdd(packageName: String, explicitName: String? = null, partnerOverride: Boolean? = null) {
            if (packageName == context.packageName ||
                packageName == resolvedRootlessPackage ||
                ROOTLESS_JAMESDSP_CANDIDATE_PACKAGES.contains(packageName) ||
                packageName.contains("jamesdsp", ignoreCase = true)
            ) return
            val appInfo = runCatching {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    pm.getApplicationInfo(packageName, PackageManager.ApplicationInfoFlags.of(0))
                } else {
                    @Suppress("DEPRECATION")
                    pm.getApplicationInfo(packageName, 0)
                }
            }.getOrNull() ?: return

            val label = explicitName ?: pm.getApplicationLabel(appInfo).toString().ifBlank { packageName }
            val isMeld = packageName.contains("meld", ignoreCase = true) ||
                label.contains("meld", ignoreCase = true)
            val isSamsungMusic = packageName == SAMSUNG_MUSIC_PACKAGE
            val isYoutubeFamily = packageName == YOUTUBE_PACKAGE ||
                packageName == YOUTUBE_MUSIC_PACKAGE ||
                packageName == "com.google.android.apps.youtube.kids" ||
                packageName.contains("youtube", ignoreCase = true)
            val isPriority = partnerOverride ?: (isMeld || isSamsungMusic || isYoutubeFamily || packageName == "com.spotify.music")
            val role = when {
                isMeld -> "Primary Meld Partner"
                isSamsungMusic -> "Samsung Music Partner"
                packageName == YOUTUBE_PACKAGE -> "YouTube Audio & Video"
                packageName == YOUTUBE_MUSIC_PACKAGE -> "YouTube Music Streaming"
                packageName == "com.spotify.music" -> "Spotify Streaming"
                else -> "Music & Media App • Global USB Hi-Fi"
            }
            val note = when {
                isMeld -> "USB DAC + Global Hi-Fi DSP & RootlessJamesDSP Ready"
                isSamsungMusic -> "Shared USB HAL Routing + Global Hi-Fi EQ Ready"
                isYoutubeFamily -> "Global Hi-Fi EQ/Clarity + Shared USB DAC Routing Active"
                else -> "Receives USB DAC Output & System-Wide Hi-Fi Processing"
            }

            found[packageName] = MusicExtensionAppInfo(
                packageName = packageName,
                appName = label,
                isInstalled = true,
                roleLabel = role,
                isPriorityPartner = isPriority,
                usbRoutingNote = note
            )
        }

        val discoveryIntents = listOf(
            Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_APP_MUSIC),
            Intent(Intent.ACTION_VIEW).setDataAndType("content://media/external/audio/media/1".toUri(), "audio/*"),
            Intent(MediaStore.INTENT_ACTION_MEDIA_PLAY_FROM_SEARCH)
        )

        discoveryIntents.forEach { queryIntent ->
            val resolveInfos = runCatching {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    pm.queryIntentActivities(queryIntent, PackageManager.ResolveInfoFlags.of(PackageManager.MATCH_ALL.toLong()))
                } else {
                    @Suppress("DEPRECATION")
                    pm.queryIntentActivities(queryIntent, 0)
                }
            }.getOrDefault(emptyList())

            resolveInfos.forEach { info ->
                val pkg = info.activityInfo?.packageName ?: return@forEach
                val resolvedLabel = info.loadLabel(pm).toString().takeIf { it.isNotBlank() }
                inspectAndAdd(pkg, resolvedLabel)
            }
        }

        KNOWN_MUSIC_PACKAGES.forEach { (pkg, meta) ->
            val (friendlyName, partner) = meta
            if (!found.containsKey(pkg)) {
                val appInfo = runCatching {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        pm.getApplicationInfo(pkg, PackageManager.ApplicationInfoFlags.of(0))
                    } else {
                        @Suppress("DEPRECATION")
                        pm.getApplicationInfo(pkg, 0)
                    }
                }.getOrNull()
                if (appInfo != null) {
                    inspectAndAdd(pkg, friendlyName, partner)
                } else if (pkg == SAMSUNG_MUSIC_PACKAGE || pkg == YOUTUBE_PACKAGE || pkg == YOUTUBE_MUSIC_PACKAGE) {
                    val roleLbl = when (pkg) {
                        YOUTUBE_PACKAGE -> "YouTube Audio & Video"
                        YOUTUBE_MUSIC_PACKAGE -> "YouTube Music Streaming"
                        else -> "Samsung Music Partner"
                    }
                    found[pkg] = MusicExtensionAppInfo(
                        packageName = pkg,
                        appName = friendlyName,
                        isInstalled = false,
                        roleLabel = roleLbl,
                        isPriorityPartner = true,
                        usbRoutingNote = "Supported via Shared USB HAL & Global Hi-Fi DSP"
                    )
                }
            }
        }

        val hasInstalledMeld = found.values.any {
            it.isInstalled && (it.packageName.contains("meld", true) || it.appName.contains("meld", true))
        }
        val list = found.values.toMutableList()
        if (!hasInstalledMeld) {
            list.add(
                0,
                MusicExtensionAppInfo(
                    packageName = "app.meld.music",
                    appName = "Meld Music App",
                    isInstalled = false,
                    roleLabel = "Primary Meld Partner",
                    isPriorityPartner = true,
                    usbRoutingNote = "Open USB Extension from Meld or route via System USB HAL"
                )
            )
        }

        _discoveredMusicApps.value = list.sortedWith(
            compareByDescending<MusicExtensionAppInfo> { it.isPriorityPartner }
                .thenByDescending { it.isInstalled }
                .thenBy { it.appName.lowercase() }
        )
    }

    private fun updateActivePlaybackSessions(configs: List<AudioPlaybackConfiguration>) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) {
            _activeAudioSessions.value = emptyList()
            return
        }
        val mapped = configs.mapIndexed { idx, cfg ->
            val attrs = cfg.audioAttributes
            val usageLabel = when (attrs.usage) {
                AudioAttributes.USAGE_MEDIA -> "Media / Music"
                AudioAttributes.USAGE_GAME -> "Game Audio"
                AudioAttributes.USAGE_VOICE_COMMUNICATION -> "Voice Call"
                AudioAttributes.USAGE_ASSISTANT -> "Assistant"
                else -> "System Audio #${attrs.usage}"
            }
            val contentLabel = when (attrs.contentType) {
                AudioAttributes.CONTENT_TYPE_MUSIC -> "Music Stream"
                AudioAttributes.CONTENT_TYPE_SPEECH -> "Podcast / Story"
                AudioAttributes.CONTENT_TYPE_MOVIE -> "Video / MP4 Audio"
                else -> "PCM Stream"
            }
            @Suppress("DEPRECATION")
            val routedDeviceName = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                runCatching { cfg.audioDeviceInfo?.productName?.toString()?.takeIf { it.isNotBlank() } }
                    .getOrNull()
            } else {
                null
            }
            val routeSuffix = routedDeviceName?.let { " → $it" }.orEmpty()
            val isMediaActive = attrs.usage == AudioAttributes.USAGE_MEDIA
            ActiveAudioSessionInfo(
                usageLabel = usageLabel,
                contentTypeLabel = contentLabel,
                clientUid = idx + 1,
                isActive = isMediaActive,
                summary = "$usageLabel • $contentLabel$routeSuffix (USB HAL & RootlessJamesDSP capture eligible)"
            )
        }
        _activeAudioSessions.value = mapped
    }
}
