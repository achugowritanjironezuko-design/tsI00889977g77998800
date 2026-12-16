package com.example

import android.app.Application
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.net.Uri
import android.os.IBinder
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.database.StandaloneDatabaseProvider
import androidx.media3.datasource.cache.LeastRecentlyUsedCacheEvictor
import androidx.media3.datasource.cache.SimpleCache
import coil.ImageLoader
import coil.ImageLoaderFactory
import coil.disk.DiskCache
import coil.memory.MemoryCache
import com.example.audio.GlobalAudioEnhancerManager
import com.example.audio.ReferenceToneGenerator
import com.example.audio.UsbAudioDetectionService
import com.example.audio.UsbDacManager
import com.example.audio.UsbExtensionBridgeManager
import com.example.data.local.AppDatabase
import com.example.data.local.PreferencesRepository
import com.example.data.repository.MusicLibraryRepository
import com.example.data.repository.TrackDownloadManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

data class LiveDecodedFormat(
    val sampleRateHz: Int = 0,
    val channelCount: Int = 0,
    val bitDepth: Int = 0,
    val mimeType: String = ""
)

data class LiveHiResOutputState(
    val outputSampleRateHz: Int = 0,
    val outputBitDepthBits: Int = 0,
    val isResampling: Boolean = false,
    val isBypassed: Boolean = false,
    val isActive: Boolean = false
)

class MeldAudioApp : Application(), ImageLoaderFactory {

    val database: AppDatabase by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        AppDatabase.getInstance(this)
    }
    val preferencesRepository: PreferencesRepository by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        PreferencesRepository(this)
    }
    val libraryRepository: MusicLibraryRepository by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        MusicLibraryRepository(
            context = this,
            dao = database.meldDao(),
            localMusicFileDao = database.localMusicFileDao()
        )
    }
    val downloadManager: TrackDownloadManager by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        TrackDownloadManager(
            context = this,
            dao = database.meldDao(),
            baseHttpClient = sharedHttpClient,
            streamResolver = { uri -> resolveLocalOrStoredUriBlocking(uri) }
        )
    }
    val usbDacManager: UsbDacManager by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        UsbDacManager(this)
    }
    val extensionBridgeManager: UsbExtensionBridgeManager by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        UsbExtensionBridgeManager(this)
    }
    val globalAudioEnhancerManager: GlobalAudioEnhancerManager by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        GlobalAudioEnhancerManager()
    }
    val referenceToneGenerator: ReferenceToneGenerator by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        ReferenceToneGenerator(usbDacManager)
    }
    private val appAudioScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    val sharedHttpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(5, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS)
            .retryOnConnectionFailure(true)
            .build()
    }

    val liveDecodedFormat = MutableStateFlow(LiveDecodedFormat())
    val liveHiResOutput = MutableStateFlow(LiveHiResOutputState())
    val playbackError = MutableStateFlow<String?>(null)
    val isThermalThrottled = MutableStateFlow(false)
    val isAutoRetryingStream = AtomicBoolean(false)

    @OptIn(UnstableApi::class)
    private object MediaCacheHolder {
        @Volatile
        var instance: SimpleCache? = null

        fun getOrCreate(context: Context): SimpleCache? {
            instance?.let { return it }
            return synchronized(this) {
                instance ?: runCatching {
                    val dir = File(context.cacheDir, "meld_media_cache").apply { mkdirs() }
                    val evictor = LeastRecentlyUsedCacheEvictor(64L * 1024L * 1024L)
                    val dbProvider = StandaloneDatabaseProvider(context.applicationContext)
                    SimpleCache(dir, evictor, dbProvider)
                }.getOrNull()?.also { instance = it }
            }
        }
    }

    @OptIn(UnstableApi::class)
    fun getOrCreateMediaCache(): SimpleCache? = MediaCacheHolder.getOrCreate(this)

    @Volatile
    private var usbDetectionService: UsbAudioDetectionService? = null

    private val usbDetectionConnection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, service: IBinder?) {
            val binder = service as? UsbAudioDetectionService.LocalBinder
            usbDetectionService = binder?.getService()
            usbDetectionService?.scanConnectedUsbAudioDevices(autoRequestPermission = true)
        }

        override fun onServiceDisconnected(name: ComponentName?) {
            usbDetectionService = null
        }
    }

    override fun newImageLoader(): ImageLoader {
        return ImageLoader.Builder(this)
            .allowHardware(true)
            .allowRgb565(true)
            .crossfade(80)
            .memoryCache {
                MemoryCache.Builder(this)
                    .maxSizePercent(0.18)
                    .strongReferencesEnabled(true)
                    .build()
            }
            .diskCache {
                DiskCache.Builder()
                    .directory(File(cacheDir, "coil_art_cache"))
                    .maxSizeBytes(72L * 1024L * 1024L)
                    .build()
            }
            .build()
    }

    override fun onCreate() {
        super.onCreate()
        runCatching {
            usbDacManager.startMonitoring()
            extensionBridgeManager.startMonitoring()
            bindUsbAudioDetectionService()
        }
        startGlobalAudioEnhancerSync()
        registerThermalGuard()
    }

    private data class GlobalDspConfigSlice(
        val enabled: Boolean,
        val preset: com.example.data.model.GlobalDspPreset,
        val preampDb: Float,
        val bypassedForBitPerfect: Boolean
    )

    private fun startGlobalAudioEnhancerSync() {
        appAudioScope.launch {
            preferencesRepository.dacSettings
                .map { s ->
                    GlobalDspConfigSlice(
                        enabled = s.globalAllAppsHifiEnabled,
                        preset = s.globalDspPreset,
                        preampDb = s.globalPreampGainDb,
                        bypassedForBitPerfect = s.bitPerfectMode && s.bypassDspInBitPerfect
                    )
                }
                .distinctUntilChanged()
                .collect { cfg ->
                    globalAudioEnhancerManager.applySettings(
                        enabled = cfg.enabled,
                        preset = cfg.preset,
                        preampGainDb = cfg.preampDb,
                        bypassedForBitPerfect = cfg.bypassedForBitPerfect,
                        sessionId = 0
                    )
                }
        }
    }

    private fun registerThermalGuard() {
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.Q) {
            runCatching {
                val pm = getSystemService(Context.POWER_SERVICE) as? android.os.PowerManager ?: return
                isThermalThrottled.value = pm.currentThermalStatus >= android.os.PowerManager.THERMAL_STATUS_MODERATE
                pm.addThermalStatusListener { status ->
                    isThermalThrottled.value = status >= android.os.PowerManager.THERMAL_STATUS_MODERATE
                }
            }
        }
    }

    private fun bindUsbAudioDetectionService() {
        runCatching {
            val intent = Intent(this, UsbAudioDetectionService::class.java)
            bindService(intent, usbDetectionConnection, Context.BIND_AUTO_CREATE)
        }
    }

    fun ensureUsbBackgroundServiceRunning() {
        val intent = Intent(this, UsbAudioDetectionService::class.java)
            .setAction(UsbAudioDetectionService.ACTION_START_FOREGROUND_BRIDGE)
        val started = runCatching {
            androidx.core.content.ContextCompat.startForegroundService(this, intent)
            true
        }.getOrElse {
            // Android 12–16+ ForegroundServiceStartNotAllowedException fallback: bind in-process
            bindUsbAudioDetectionService()
            false
        }
        if (started && usbDetectionService == null) {
            bindUsbAudioDetectionService()
        }
    }

    fun stopUsbBackgroundService() {
        runCatching {
            val svc = usbDetectionService
            if (svc != null) {
                svc.stopBridge()
            } else {
                stopService(Intent(this, UsbAudioDetectionService::class.java))
            }
        }
    }

    fun triggerUsbAudioScan() {
        runCatching {
            val svc = usbDetectionService
            if (svc != null) {
                svc.scanConnectedUsbAudioDevices(autoRequestPermission = true, forcePrompt = true)
            } else {
                usbDacManager.scanAndRequestUsbPermissions()
                bindUsbAudioDetectionService()
            }
        }
    }

    fun handleUsbAttachedIntent(intent: Intent?) {
        runCatching {
            usbDacManager.handleUsbAttachedIntent(intent)
            ensureUsbBackgroundServiceRunning()
            triggerUsbAudioScan()
        }
    }

    fun resolveLocalOrStoredUriBlocking(
        uri: Uri,
        titleHint: String = "",
        artistHint: String = ""
    ): Pair<Uri, Map<String, String>> {
        val uriKey = uri.toString()
        downloadManager.getCompletedLocalFile(uriKey)?.let { localFile ->
            return Uri.fromFile(localFile) to emptyMap()
        }
        if (uri.scheme.equals("file", ignoreCase = true)) {
            val localPath = uri.path
            val localFile = localPath?.let { File(it) }
            if (localFile != null && localFile.exists() && localFile.length() > 0L) {
                return uri to emptyMap()
            }
            val savedRow = runCatching { runBlocking { database.meldDao().getSavedTrackByUri(uriKey) } }.getOrNull()
            val resolvedTitle = titleHint.takeIf { it.isNotBlank() }
                ?: savedRow?.title?.takeIf { it.isNotBlank() }
                ?: uri.lastPathSegment?.substringBeforeLast('.').orEmpty()
            val resolvedArtist = artistHint.takeIf { it.isNotBlank() } ?: savedRow?.artist.orEmpty()
            val durationMs = savedRow?.durationMs ?: 0L
            val fileSizeBytes = savedRow?.fileSizeBytes ?: 0L

            if (resolvedTitle.isNotBlank()) {
                val localMatch = runCatching {
                    runBlocking {
                        libraryRepository.findMatchingLocalTrackUri(
                            title = resolvedTitle,
                            artist = resolvedArtist,
                            durationMs = durationMs,
                            fileSizeBytes = fileSizeBytes
                        )
                    }
                }.getOrNull()
                if (localMatch != null && localMatch != uri) {
                    return localMatch to emptyMap()
                }
            }
            val label = resolvedTitle.ifBlank { uri.lastPathSegment ?: "this track" }
            throw IOException("Missing local file for \"$label\" — tap Rescan or Pick MP3/MP4 Files to restore it")
        }
        return uri to emptyMap()
    }
}
