package com.example.audio

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.hardware.usb.UsbConstants
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbManager
import android.os.Binder
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import com.example.MainActivity
import com.example.MeldAudioApp
import com.example.R
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.util.concurrent.ConcurrentHashMap

/**
 * Foreground-capable background detection & extension service that monitors connected USB Audio
 * Class (UAC1/UAC2/UAC3) peripherals via [UsbManager], automatically requests USB Host permission
 * when unpermitted DACs are attached, keeps the All-Apps Audio HAL & RootlessJamesDSP bridge live
 * across Meld / Samsung Music / music apps, and shows active status in system background activity.
 */
class UsbAudioDetectionService : Service() {

    companion object {
        const val ACTION_SCAN_USB_AUDIO = "com.example.meldaudio.ACTION_SCAN_USB_AUDIO"
        const val ACTION_START_FOREGROUND_BRIDGE = "com.example.meldaudio.ACTION_START_FOREGROUND_BRIDGE"
        const val ACTION_STOP_FOREGROUND_BRIDGE = "com.example.meldaudio.ACTION_STOP_FOREGROUND_BRIDGE"

        private const val CHANNEL_ID = "usb_extension_background_bridge"
        private const val NOTIFICATION_ID = 4409
    }

    inner class LocalBinder : Binder() {
        fun getService(): UsbAudioDetectionService = this@UsbAudioDetectionService
    }

    private val binder = LocalBinder()
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val promptedDeviceKeys = ConcurrentHashMap.newKeySet<String>()
    private var claimJob: kotlinx.coroutines.Job? = null

    private var usbManager: UsbManager? = null
    @Volatile
    private var isInForeground: Boolean = false
    @Volatile
    private var currentTitle: String = "USB Extension Active"
    @Volatile
    private var currentStatusText: String = "Monitoring USB DACs & Audio HAL bridge for music apps"

    override fun onCreate() {
        super.onCreate()
        usbManager = getSystemService(Context.USB_SERVICE) as? UsbManager
        ensureNotificationChannel()
        val app = application as? MeldAudioApp ?: return
        val dacManager = app.usbDacManager

        updateStatusAndNotification(
            active = true,
            summary = "USB Extension Background Service active • Listening via UsbManager"
        )

        dacManager.onUsbDeviceAttachedCallback = { attachedDevice ->
            if (attachedDevice != null && isUsbAudioPeripheral(attachedDevice)) {
                promptedDeviceKeys.remove(attachedDevice.deviceName)
                handleDetectedUsbAudioDevice(attachedDevice, autoRequestPermission = true)
            } else {
                scanConnectedUsbAudioDevices(autoRequestPermission = true)
            }
        }

        dacManager.onUsbDeviceDetachedCallback = { detachedDevice ->
            promptedDeviceKeys.remove(detachedDevice.deviceName)
            claimJob?.cancel()
            serviceScope.launch {
                runCatching {
                    val remaining = findConnectedUsbAudioDevices()
                    if (remaining.isEmpty()) {
                        app.preferencesRepository.updateDacSettings {
                            it.copy(
                                exclusiveUsbMode = false,
                                preferredOutputDeviceId = null
                            )
                        }
                        currentTitle = "USB Extension Active"
                        updateStatusAndNotification(
                            active = true,
                            summary = "USB Extension active in background • No USB DAC attached"
                        )
                    } else {
                        val firstLabel = remaining.firstOrNull()?.productName ?: "USB Audio DAC"
                        currentTitle = "USB Extension • $firstLabel"
                        updateStatusAndNotification(
                            active = true,
                            summary = "${remaining.size} USB audio peripheral(s) connected"
                        )
                    }
                }
            }
        }

        dacManager.onUsbPermissionResultCallback = { device, granted ->
            if (granted) {
                enableExclusiveBitPerfectRouting(device)
            } else {
                updateStatusAndNotification(
                    active = true,
                    summary = "USB permission declined for ${device.productName ?: device.deviceName}"
                )
            }
        }

        dacManager.onManualScanRequestedCallback = {
            promptedDeviceKeys.clear()
            scanConnectedUsbAudioDevices(autoRequestPermission = true)
        }

        dacManager.startMonitoring()
        app.extensionBridgeManager.startMonitoring()
        scanConnectedUsbAudioDevices(autoRequestPermission = true)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val action = intent?.action
        if (action == ACTION_STOP_FOREGROUND_BRIDGE) {
            stopBackgroundServiceGracefully()
            return START_NOT_STICKY
        }

        enterForegroundIfNeeded()

        when (action) {
            UsbManager.ACTION_USB_DEVICE_ATTACHED,
            ACTION_SCAN_USB_AUDIO,
            ACTION_START_FOREGROUND_BRIDGE -> {
                promptedDeviceKeys.clear()
                scanConnectedUsbAudioDevices(autoRequestPermission = true)
            }
        }
        return START_STICKY
    }

    override fun onBind(intent: Intent?): IBinder = binder

    fun stopBridge() {
        stopBackgroundServiceGracefully()
    }

    private fun stopBackgroundServiceGracefully() {
        isInForeground = false
        val app = application as? MeldAudioApp
        app?.usbDacManager?.updateDetectionServiceStatus(
            active = true,
            summary = "Foreground service paused • In-app USB monitoring active",
            foregroundActive = false
        )
        runCatching { ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE) }
        runCatching { stopSelf() }
    }

    private fun ensureNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(NotificationManager::class.java) ?: return
            if (nm.getNotificationChannel(CHANNEL_ID) == null) {
                val channel = NotificationChannel(
                    CHANNEL_ID,
                    getString(R.string.usb_bridge_channel_name),
                    NotificationManager.IMPORTANCE_LOW
                ).apply {
                    description = "Keeps USB DAC routing and system audio extension active across music apps"
                    setShowBadge(false)
                    setSound(null, null)
                    enableVibration(false)
                }
                nm.createNotificationChannel(channel)
            }
        }
    }

    private fun buildForegroundNotification(title: String, body: String): Notification {
        val openIntent = PendingIntent.getActivity(
            this,
            100,
            Intent(this, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val stopIntent = PendingIntent.getService(
            this,
            101,
            Intent(this, UsbAudioDetectionService::class.java).setAction(ACTION_STOP_FOREGROUND_BRIDGE),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification_note)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setContentIntent(openIntent)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .addAction(0, "Stop", stopIntent)
            .build()
    }

    private fun enterForegroundIfNeeded() {
        ensureNotificationChannel()
        val notification = buildForegroundNotification(currentTitle, currentStatusText)
        val hasConnectedUsbAudio = findConnectedUsbAudioDevices().isNotEmpty()
        val fgsTypes = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            if (hasConnectedUsbAudio) {
                ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE or
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK
            } else {
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK
            }
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK
        } else {
            0
        }

        val started = runCatching {
            ServiceCompat.startForeground(this, NOTIFICATION_ID, notification, fgsTypes)
            true
        }.getOrElse {
            // Fallback to mediaPlayback only if connectedDevice throws on a device/ROM (Android 14+)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                runCatching {
                    ServiceCompat.startForeground(
                        this,
                        NOTIFICATION_ID,
                        notification,
                        ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK
                    )
                    true
                }.getOrDefault(false)
            } else {
                false
            }
        }
        isInForeground = started
        (application as? MeldAudioApp)?.usbDacManager?.updateDetectionServiceStatus(
            active = true,
            summary = currentStatusText,
            foregroundActive = isInForeground
        )
    }

    private fun updateStatusAndNotification(active: Boolean, summary: String) {
        currentStatusText = summary
        (application as? MeldAudioApp)?.usbDacManager?.updateDetectionServiceStatus(
            active = active,
            summary = summary,
            foregroundActive = isInForeground
        )
        if (isInForeground) {
            runCatching {
                val nm = getSystemService(NotificationManager::class.java)
                nm?.notify(NOTIFICATION_ID, buildForegroundNotification(currentTitle, summary))
            }
        }
    }

    fun scanConnectedUsbAudioDevices(
        autoRequestPermission: Boolean = true,
        forcePrompt: Boolean = false
    ) {
        val app = application as? MeldAudioApp ?: return
        if (forcePrompt) {
            promptedDeviceKeys.clear()
        }

        serviceScope.launch {
            runCatching {
                app.usbDacManager.refreshAllSync()
                val usbDevices = findConnectedUsbAudioDevices()
                if (usbDevices.isEmpty()) {
                    currentTitle = "USB Extension Active"
                    updateStatusAndNotification(
                        active = true,
                        summary = "USB Extension running in background • Listening for USB DACs"
                    )
                    return@launch
                }

                val firstName = usbDevices.firstOrNull()?.productName?.takeIf { it.isNotBlank() } ?: "USB DAC"
                currentTitle = "USB Extension • $firstName"
                updateStatusAndNotification(
                    active = true,
                    summary = "Detected ${usbDevices.size} USB audio device(s) via UsbManager"
                )

                for (device in usbDevices) {
                    handleDetectedUsbAudioDevice(device, autoRequestPermission)
                }
            }
        }
    }

    private fun handleDetectedUsbAudioDevice(device: UsbDevice, autoRequestPermission: Boolean) {
        val app = application as? MeldAudioApp ?: return
        val dacManager = app.usbDacManager
        val manager = usbManager ?: return

        if (manager.hasPermission(device)) {
            enableExclusiveBitPerfectRouting(device)
        } else if (autoRequestPermission) {
            serviceScope.launch {
                val allowAuto = runCatching { app.preferencesRepository.dacSettings.first().autoRequestUsbPermission }
                    .getOrDefault(true)
                if (allowAuto && promptedDeviceKeys.add(device.deviceName)) {
                    updateStatusAndNotification(
                        active = true,
                        summary = "Requesting USB permission for ${device.productName ?: "USB DAC"}..."
                    )
                    dacManager.requestUsbPermission(device.deviceName)
                } else {
                    updateStatusAndNotification(
                        active = true,
                        summary = "USB DAC detected (${device.productName ?: "UAC"}) • Tap Grant USB Access to inspect UAC"
                    )
                }
            }
        }
    }

    private fun enableExclusiveBitPerfectRouting(device: UsbDevice) {
        val app = application as? MeldAudioApp ?: return
        val dacManager = app.usbDacManager

        claimJob?.cancel()
        claimJob = serviceScope.launch {
            try {
                dacManager.refreshAllSync()
                var matchedEndpoint = dacManager.selectUsbEndpointMatching(device)
                var attempts = 0
                while (matchedEndpoint == null && attempts < 4) {
                    delay(250L)
                    dacManager.refreshAllSync()
                    matchedEndpoint = dacManager.selectUsbEndpointMatching(device)
                    attempts++
                }
                val currentDac = app.preferencesRepository.dacSettings.first()
                val liveFmt = app.liveDecodedFormat.value
                val effectiveRateHz = if (currentDac.targetSampleRate.hz > 0) {
                    currentDac.targetSampleRate.hz
                } else {
                    liveFmt.sampleRateHz
                }
                val effectiveBitDepth = if (currentDac.targetBitDepth.bits > 0) {
                    currentDac.targetBitDepth.bits
                } else {
                    liveFmt.bitDepth
                }

                val useBitPerfect = !currentDac.allAppsUsbBridgeEnabled || currentDac.bitPerfectMode

                dacManager.claimExclusiveUsbAccess(
                    deviceKey = device.deviceName,
                    targetSampleRateHz = effectiveRateHz,
                    targetBitDepthBits = effectiveBitDepth,
                    enableBitPerfectMixer = useBitPerfect
                )

                if (currentDac.usbHardwareMuted) {
                    dacManager.applyUsbHardwareMute(true, currentDac.syncSystemVolumeWithDac)
                } else if (currentDac.usbHardwareVolumePercent in 0..99) {
                    dacManager.applyUsbHardwareVolumePercent(
                        percent = currentDac.usbHardwareVolumePercent,
                        syncSystemMediaVolume = currentDac.syncSystemVolumeWithDac
                    )
                }

                app.preferencesRepository.updateDacSettings { settings ->
                    settings.copy(
                        bitPerfectMode = useBitPerfect,
                        exclusiveUsbMode = true,
                        preferredOutputDeviceId = matchedEndpoint?.id ?: settings.preferredOutputDeviceId
                    )
                }

                val bitPerfectLocked = dacManager.configureBitPerfectMixer(
                    enable = useBitPerfect,
                    targetSampleRateHz = effectiveRateHz,
                    targetBitDepthBits = effectiveBitDepth
                )

                val label = device.productName?.takeIf { it.isNotBlank() } ?: "USB Audio DAC"
                currentTitle = "USB Extension • $label"
                val routeDetail = when {
                    bitPerfectLocked -> "Bit-Perfect Exclusive Routing active for $label"
                    useBitPerfect -> "Direct Exclusive USB Audio Routing active for $label"
                    else -> "Shared USB HAL + Global Hi-Fi Audio active for YT, Music & all apps ($label)"
                }
                updateStatusAndNotification(active = true, summary = routeDetail)
                dacManager.appendEventLog(routeDetail)
            } catch (ce: kotlinx.coroutines.CancellationException) {
                throw ce
            } catch (t: Throwable) {
                updateStatusAndNotification(
                    active = true,
                    summary = "USB setup deferred cleanly: ${t.localizedMessage ?: "Retry on reconnect"}"
                )
            }
        }
    }

    private fun findConnectedUsbAudioDevices(): List<UsbDevice> {
        val manager = usbManager ?: return emptyList()
        return try {
            manager.deviceList.values.filter { isUsbAudioPeripheral(it) }
        } catch (_: Throwable) {
            emptyList()
        }
    }

    private fun isUsbAudioPeripheral(device: UsbDevice): Boolean {
        if (device.deviceClass == UsbConstants.USB_CLASS_AUDIO) return true
        for (i in 0 until device.interfaceCount) {
            if (device.getInterface(i).interfaceClass == UsbConstants.USB_CLASS_AUDIO) {
                return true
            }
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
            for (c in 0 until device.configurationCount) {
                val cfg = device.getConfiguration(c)
                for (i in 0 until cfg.interfaceCount) {
                    if (cfg.getInterface(i).interfaceClass == UsbConstants.USB_CLASS_AUDIO) {
                        return true
                    }
                }
            }
        }
        return false
    }

    override fun onDestroy() {
        isInForeground = false
        val app = application as? MeldAudioApp
        app?.usbDacManager?.apply {
            onUsbDeviceAttachedCallback = null
            onUsbDeviceDetachedCallback = null
            onUsbPermissionResultCallback = null
            onManualScanRequestedCallback = null
            updateDetectionServiceStatus(
                active = false,
                summary = "USB Audio Detection Service stopped",
                foregroundActive = false
            )
        }
        serviceScope.cancel()
        super.onDestroy()
    }
}
