package com.example

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.hardware.usb.UsbManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.NavigationRailItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.credentials.CredentialManager
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.example.auth.attemptAutoSignIn
import com.example.auth.authStateFlow
import com.example.auth.configureAppCheck
import com.example.data.model.AnimationProfile
import com.example.data.model.OutputEndpointCategory
import com.example.data.model.UiDesignStyle
import com.example.data.sync.MeldCloudSyncRepository
import com.example.ui.DisplayRefreshRateHelper
import com.example.ui.LocalMaxRefreshRateHz
import com.example.ui.navigation.MeldRoute
import com.example.ui.rememberMaxRefreshRateHz
import com.example.ui.screens.AuthScreen
import com.example.ui.screens.EngineSettingsScreen
import com.example.ui.screens.ExtensionsScreen
import com.example.ui.screens.MiniPlayerBar
import com.example.ui.screens.NowPlayingModal
import com.example.ui.screens.OsLiveEnvironmentCapsule
import com.example.ui.screens.UsbDacScreen
import com.example.ui.screens.formatKhz
import com.example.ui.theme.AppIcons
import com.example.ui.theme.AquamorphicTeal
import com.example.ui.theme.LocalUiCustomization
import com.example.ui.theme.MeldAudioTheme
import com.example.ui.theme.OsEnvironmentBackdrop
import com.example.ui.viewmodel.CloudSyncViewModel
import com.example.ui.viewmodel.MeldViewModel
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.auth.auth
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch

private data class NavItemSpec(
    val route: MeldRoute,
    val label: String,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
    val tag: String
)

private val NAV_ITEMS = listOf(
    NavItemSpec(
        route = MeldRoute.UsbDac,
        label = "USB DAC",
        selectedIcon = AppIcons.Usb,
        unselectedIcon = AppIcons.UsbOutlined,
        tag = "nav_usb_dac"
    ),
    NavItemSpec(
        route = MeldRoute.Extensions,
        label = "Extensions",
        selectedIcon = AppIcons.Extension,
        unselectedIcon = AppIcons.ExtensionOutlined,
        tag = "nav_extensions"
    ),
    NavItemSpec(
        route = MeldRoute.EngineSettings,
        label = "Engine",
        selectedIcon = AppIcons.SettingsInputComponent,
        unselectedIcon = AppIcons.SettingsInputComponentOutlined,
        tag = "nav_engine"
    )
)

class MainActivity : ComponentActivity() {

    private val incomingAudioUri = MutableStateFlow<Uri?>(null)

    private fun handleIncomingIntent(intent: Intent?) {
        if (intent == null) return
        if (intent.action == UsbManager.ACTION_USB_DEVICE_ATTACHED) {
            runCatching {
                (application as MeldAudioApp).handleUsbAttachedIntent(intent)
                (application as MeldAudioApp).usbDacManager.refreshAll()
            }
        }
        if (intent.action == Intent.ACTION_VIEW) {
            val dataUri = intent.data
            if (dataUri != null) {
                incomingAudioUri.value = dataUri
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        configureAppCheck(this, intent)
        handleIncomingIntent(intent)
        enableEdgeToEdge()
        DisplayRefreshRateHelper.applyMaxRefreshRate(this)
        setContent {
            val viewModel: MeldViewModel = viewModel()
            val themeSettings by viewModel.themeSettings.collectAsStateWithLifecycle()
            val isThermalThrottled by viewModel.isThermalThrottled.collectAsStateWithLifecycle()
            val currentUser by Firebase.auth.authStateFlow().collectAsStateWithLifecycle(
                initialValue = Firebase.auth.currentUser
            )
            var allowGuestOffline by rememberSaveable { mutableStateOf(false) }

            val context = LocalContext.current
            val scope = rememberCoroutineScope()
            val credentialManager = remember(context) { CredentialManager.create(context) }
            val externalUri by incomingAudioUri.collectAsStateWithLifecycle()

            LaunchedEffect(themeSettings.darkTheme) {
                val barStyle = if (themeSettings.darkTheme) {
                    SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
                } else {
                    SystemBarStyle.light(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT)
                }
                runCatching { enableEdgeToEdge(statusBarStyle = barStyle, navigationBarStyle = barStyle) }
            }

            LaunchedEffect(Unit) {
                if (Firebase.auth.currentUser == null) {
                    attemptAutoSignIn(
                        context = context,
                        credentialManager = credentialManager,
                        onAuthSuccess = { allowGuestOffline = false },
                        onUnauthenticated = { },
                        scope = scope
                    )
                }
            }

            LaunchedEffect(externalUri) {
                val uri = externalUri ?: return@LaunchedEffect
                incomingAudioUri.value = null
                viewModel.handleIncomingAudioUri(uri)
            }

            val effectiveAnimProfile = if (isThermalThrottled) {
                AnimationProfile.TURBO_ZERO
            } else {
                themeSettings.animationProfile
            }

            MeldAudioTheme(
                darkTheme = themeSettings.darkTheme,
                dynamicColor = themeSettings.dynamicColor,
                uiDesignStyle = themeSettings.uiDesignStyle,
                uiAccentColor = themeSettings.uiAccentColor,
                uiIconStyle = themeSettings.uiIconStyle,
                animationProfile = effectiveAnimProfile,
                dynamicPillEnabled = themeSettings.dynamicPillEnabled,
                liquidGlassEffectsEnabled = themeSettings.liquidGlassEffectsEnabled && !isThermalThrottled,
                oneUiViewingHeaderEnabled = themeSettings.oneUiViewingHeaderEnabled,
                performanceTurboEnabled = themeSettings.performanceTurboEnabled || isThermalThrottled
            ) {
                if (currentUser == null && !allowGuestOffline) {
                    AuthScreen(
                        onAuthSuccess = { allowGuestOffline = false },
                        onContinueOffline = { allowGuestOffline = true }
                    )
                } else {
                    MeldAudioRoot(
                        viewModel = viewModel,
                        currentUser = currentUser
                    )
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        DisplayRefreshRateHelper.applyMaxRefreshRate(this)
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) {
            DisplayRefreshRateHelper.applyMaxRefreshRate(this)
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIncomingIntent(intent)
    }
}

@Composable
private fun MeldAudioRoot(
    viewModel: MeldViewModel,
    currentUser: FirebaseUser?
) {
    val context = LocalContext.current
    val hostView = LocalView.current
    val app = context.applicationContext as MeldAudioApp
    val navController = rememberNavController()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val snackbarHostState = remember { SnackbarHostState() }
    var showNowPlaying by rememberSaveable { mutableStateOf(false) }

    val maxRefreshRateHz = rememberMaxRefreshRateHz()

    LaunchedEffect(hostView, maxRefreshRateHz) {
        DisplayRefreshRateHelper.applyViewHighRefreshRate(hostView, maxRefreshRateHz)
    }

    // Strictly gate Firestore sync repository & ViewModel behind authenticated UID
    if (currentUser != null) {
        key(currentUser.uid) {
            val syncRepo = remember(currentUser.uid) { MeldCloudSyncRepository(app) }
            val cloudSyncViewModel: CloudSyncViewModel = viewModel(
                key = "cloud_sync_${currentUser.uid}",
                factory = CloudSyncViewModel.Factory(
                    syncRepo = syncRepo,
                    dao = app.database.meldDao(),
                    userId = currentUser.uid,
                    allTracksProvider = { viewModel.allTracks.value },
                    syncActions = viewModel.syncActions
                )
            )
            LaunchedEffect(cloudSyncViewModel) {
                cloudSyncViewModel.startSyncIfNeeded()
            }
            DisposableEffect(cloudSyncViewModel) {
                onDispose { cloudSyncViewModel.stopSync() }
            }
        }
    }

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
        onResult = { }
    )

    val pickFilesLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments(),
        onResult = { uris ->
            if (uris.isNotEmpty()) {
                viewModel.playExternalFiles(uris)
            }
        }
    )

    // Lightweight collectors at root: does NOT recompose root on every 260ms positionMs tick
    val currentTrack by viewModel.currentTrackSummary.collectAsStateWithLifecycle()
    val isActivelyPlaying by viewModel.isActivelyPlaying.collectAsStateWithLifecycle()
    val playbackError by viewModel.playbackError.collectAsStateWithLifecycle()
    val isThermalThrottled by viewModel.isThermalThrottled.collectAsStateWithLifecycle()

    LaunchedEffect(currentTrack) {
        if (currentTrack == null) {
            showNowPlaying = false
        }
    }

    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                viewModel.refreshExtensions()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    val backgroundServiceEnabled by viewModel.backgroundServiceEnabled.collectAsStateWithLifecycle()

    LaunchedEffect(backgroundServiceEnabled) {
        if (backgroundServiceEnabled) {
            app.ensureUsbBackgroundServiceRunning()
        } else {
            app.stopUsbBackgroundService()
        }
    }

    var askedNotificationPermission by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(isActivelyPlaying, backgroundServiceEnabled) {
        if ((isActivelyPlaying || backgroundServiceEnabled) &&
            !askedNotificationPermission &&
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
        ) {
            val hasNotif = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!hasNotif) {
                askedNotificationPermission = true
                runCatching {
                    notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                }
            }
        }
    }

    LaunchedEffect(playbackError) {
        playbackError?.let { msg ->
            snackbarHostState.showSnackbar(msg)
            viewModel.clearPlaybackError()
        }
    }

    LaunchedEffect(Unit) {
        viewModel.downloadEvent.collect { msg ->
            snackbarHostState.showSnackbar(msg)
        }
    }

    val navigateToRoute: (MeldRoute) -> Unit = remember(navController) {
        { route ->
            runCatching {
                navController.navigate(route) {
                    popUpTo(navController.graph.findStartDestination().id) {
                        saveState = true
                    }
                    launchSingleTop = true
                    restoreState = true
                }
            }
        }
    }

    val ui = LocalUiCustomization.current
    val miniPlayerHeightDp = if (currentTrack != null) 82.dp else 0.dp
    val cycleDesignStyle: () -> Unit = remember(viewModel) {
        {
            val allStyles = UiDesignStyle.entries
            val cur = viewModel.dacSettings.value.uiDesignStyle
            val next = allStyles[(allStyles.indexOf(cur) + 1) % allStyles.size]
            viewModel.setUiDesignStyle(next)
        }
    }
    val openMediaFileAction: () -> Unit = remember(pickFilesLauncher) {
        { runCatching { pickFilesLauncher.launch(arrayOf("*/*")) } }
    }
    val openUsbDacTabAction: () -> Unit = remember(navigateToRoute) {
        { navigateToRoute(MeldRoute.UsbDac) }
    }
    val openEngineSettingsAction: () -> Unit = remember(navigateToRoute) {
        { navigateToRoute(MeldRoute.EngineSettings) }
    }
    val openNowPlayingAction: () -> Unit = remember {
        { showNowPlaying = true }
    }

    CompositionLocalProvider(LocalMaxRefreshRateHz provides maxRefreshRateHz) {
    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val useRail = maxWidth >= 600.dp

        OsEnvironmentBackdrop(isThermalThrottled = isThermalThrottled)

        Scaffold(
            containerColor = Color.Transparent,
            contentWindowInsets = WindowInsets.safeDrawing,
            snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
            bottomBar = {
                if (!useRail) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .navigationBarsPadding()
                    ) {
                        if (currentTrack != null) {
                            MiniPlayerHost(
                                viewModel = viewModel,
                                onOpenNowPlaying = openNowPlayingAction
                            )
                        }
                        OsBottomNavigationDock(
                            backStackEntry = backStackEntry,
                            onNavigate = navigateToRoute
                        )
                    }
                }
            }
        ) { innerPadding ->
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) {
                if (useRail) {
                    NavigationRail(
                        containerColor = if (ui.isLiquidGlass) {
                            Color(0xFF0B111E).copy(alpha = if (ui.isDarkTheme) 0.72f else 0.80f)
                        } else {
                            MaterialTheme.colorScheme.surface
                        },
                        contentColor = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier
                            .fillMaxHeight()
                            .windowInsetsPadding(WindowInsets.safeDrawing)
                    ) {
                        val railColors = NavigationRailItemDefaults.colors(
                            selectedIconColor = ui.primaryAccent,
                            selectedTextColor = ui.primaryAccent,
                            indicatorColor = ui.primaryAccent.copy(alpha = 0.22f),
                            unselectedIconColor = if (ui.isDarkTheme) Color.White.copy(alpha = 0.80f) else MaterialTheme.colorScheme.onSurfaceVariant,
                            unselectedTextColor = if (ui.isDarkTheme) Color.White.copy(alpha = 0.80f) else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        NAV_ITEMS.forEach { item ->
                            val selected = backStackEntry?.destination?.hasRoute(item.route::class) == true
                            NavigationRailItem(
                                selected = selected,
                                onClick = { navigateToRoute(item.route) },
                                colors = railColors,
                                icon = {
                                    Icon(
                                        imageVector = if (selected) item.selectedIcon else item.unselectedIcon,
                                        contentDescription = item.label
                                    )
                                },
                                label = { Text(item.label) },
                                modifier = Modifier.testTag(item.tag)
                            )
                        }
                    }
                }

                Column(modifier = Modifier.weight(1f).fillMaxHeight()) {
                    if (ui.dynamicPillEnabled) {
                        RootEnvironmentPillHost(
                            viewModel = viewModel,
                            currentTrackTitle = currentTrack?.title,
                            isActivelyPlaying = isActivelyPlaying,
                            isThermalThrottled = isThermalThrottled,
                            activeStyle = ui.designStyle,
                            onCycleStyle = cycleDesignStyle,
                            onOpenSettings = openEngineSettingsAction
                        )
                    }

                    Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                        NavHost(
                            navController = navController,
                            startDestination = MeldRoute.UsbDac,
                            enterTransition = {
                                when (ui.animationProfile) {
                                    AnimationProfile.TURBO_ZERO -> EnterTransition.None
                                    AnimationProfile.OXYGEN_HYPER_SNAP -> slideIntoContainer(
                                        AnimatedContentTransitionScope.SlideDirection.Start,
                                        animationSpec = tween<IntOffset>(85)
                                    ) + fadeIn(tween(85))
                                    AnimationProfile.SPRING_BOUNCE -> slideIntoContainer(
                                        AnimatedContentTransitionScope.SlideDirection.Start,
                                        animationSpec = spring(
                                            dampingRatio = Spring.DampingRatioLowBouncy,
                                            stiffness = Spring.StiffnessMedium
                                        )
                                    ) + fadeIn(tween(120))
                                    AnimationProfile.FLUID_120HZ -> slideIntoContainer(
                                        AnimatedContentTransitionScope.SlideDirection.Start,
                                        animationSpec = tween<IntOffset>(105)
                                    ) + fadeIn(tween(105))
                                }
                            },
                            exitTransition = {
                                when (ui.animationProfile) {
                                    AnimationProfile.TURBO_ZERO -> ExitTransition.None
                                    AnimationProfile.OXYGEN_HYPER_SNAP -> fadeOut(tween(70))
                                    else -> fadeOut(tween(90))
                                }
                            },
                            popEnterTransition = {
                                when (ui.animationProfile) {
                                    AnimationProfile.TURBO_ZERO -> EnterTransition.None
                                    AnimationProfile.OXYGEN_HYPER_SNAP -> slideIntoContainer(
                                        AnimatedContentTransitionScope.SlideDirection.End,
                                        animationSpec = tween<IntOffset>(85)
                                    ) + fadeIn(tween(85))
                                    else -> slideIntoContainer(
                                        AnimatedContentTransitionScope.SlideDirection.End,
                                        animationSpec = tween(105)
                                    ) + fadeIn(tween(105))
                                }
                            },
                            popExitTransition = {
                                when (ui.animationProfile) {
                                    AnimationProfile.TURBO_ZERO -> ExitTransition.None
                                    AnimationProfile.OXYGEN_HYPER_SNAP -> fadeOut(tween(70))
                                    else -> fadeOut(tween(90))
                                }
                            },
                            modifier = Modifier.fillMaxSize()
                        ) {
                            composable<MeldRoute.UsbDac> {
                                val dacSettings by viewModel.dacSettings.collectAsStateWithLifecycle()
                                val endpoints by viewModel.outputEndpoints.collectAsStateWithLifecycle()
                                val usbDevices by viewModel.usbHardwareDevices.collectAsStateWithLifecycle()
                                val bitPerfectStatus by viewModel.activeBitPerfectStatus.collectAsStateWithLifecycle()
                                val usbEventLog by viewModel.usbEventLog.collectAsStateWithLifecycle()
                                val usbDetectionStatus by viewModel.usbDetectionStatus.collectAsStateWithLifecycle()
                                val signalLabState by viewModel.signalLabState.collectAsStateWithLifecycle()
                                val usbHardwareVolume by viewModel.usbHardwareVolume.collectAsStateWithLifecycle()
                                val halDiagnostics by viewModel.halDiagnostics.collectAsStateWithLifecycle()
                                UsbDacScreen(
                                    endpoints = endpoints,
                                    usbDevices = usbDevices,
                                    dacSettings = dacSettings,
                                    bitPerfectStatus = bitPerfectStatus,
                                    usbEventLog = usbEventLog,
                                    usbDetectionStatus = usbDetectionStatus,
                                    signalLabState = signalLabState,
                                    usbHardwareVolume = usbHardwareVolume,
                                    halDiagnostics = halDiagnostics,
                                    canOpenSystemEffects = viewModel.canOpenSystemEffects,
                                    canOpenSystemSoundSettings = viewModel.canOpenSystemSoundSettings,
                                    canOpenDeveloperUsbSettings = viewModel.canOpenDeveloperUsbSettings,
                                    onRefreshHardware = viewModel::refreshHardware,
                                    onSelectEndpoint = viewModel::selectOutputEndpoint,
                                    onRequestUsbPermission = viewModel::requestUsbPermission,
                                    onToggleExclusiveClaim = viewModel::toggleExclusiveUsbClaim,
                                    onSetBitPerfect = viewModel::setBitPerfectMode,
                                    onSetAllAppsUsbBridge = viewModel::setAllAppsUsbBridgeEnabled,
                                    onSetAuxHighQuality = viewModel::setAuxHighQualityMode,
                                    onSetBypassDspInBitPerfect = viewModel::setBypassDspInBitPerfect,
                                    onSetDsdOverPcm = viewModel::setDsdOverPcm,
                                    onSetGapless = viewModel::setGaplessPlayback,
                                    onSetUsbBuffer = viewModel::setUsbBufferPreset,
                                    onSetAutoRequestUsbPermission = viewModel::setAutoRequestUsbPermission,
                                    onSetSyncSystemVolumeWithDac = viewModel::setSyncSystemVolumeWithDac,
                                    onSetPauseOnUsbDetach = viewModel::setPauseOnUsbDetach,
                                    onSetDuckOnAudioFocus = viewModel::setDuckOnAudioFocus,
                                    onSetUsbHardwareVolumePercent = viewModel::setUsbHardwareVolumePercent,
                                    onSetUsbHardwareMuted = viewModel::setUsbHardwareMuted,
                                    onSetTargetSampleRate = viewModel::setTargetSampleRate,
                                    onSetTargetBitDepth = viewModel::setTargetBitDepth,
                                    onSelectLabTone = viewModel::selectLabTone,
                                    onSelectLabSampleRate = viewModel::selectLabSampleRate,
                                    onSelectLabBitDepth = viewModel::selectLabBitDepth,
                                    onToggleLabPlayback = viewModel::toggleLabPlayback,
                                    onSetBackgroundService = viewModel::setBackgroundServiceEnabled,
                                    onOpenSystemEffects = viewModel::openSystemEffects,
                                    onOpenSystemSoundSettings = viewModel::openSystemSoundSettings,
                                    onOpenDeveloperUsbSettings = viewModel::openDeveloperUsbSettings,
                                    onOpenMediaFile = openMediaFileAction,
                                    onSelectDesignStyle = viewModel::setUiDesignStyle,
                                    bottomPadding = if (useRail) miniPlayerHeightDp else 0.dp
                                )
                            }

                            composable<MeldRoute.Extensions> {
                                val dacSettings by viewModel.dacSettings.collectAsStateWithLifecycle()
                                val endpoints by viewModel.outputEndpoints.collectAsStateWithLifecycle()
                                val usbDevices by viewModel.usbHardwareDevices.collectAsStateWithLifecycle()
                                val rootlessDspState by viewModel.rootlessDspState.collectAsStateWithLifecycle()
                                val globalEnhancerState by viewModel.globalEnhancerState.collectAsStateWithLifecycle()
                                val discoveredMusicApps by viewModel.discoveredMusicApps.collectAsStateWithLifecycle()
                                val activeAudioSessions by viewModel.activeAudioSessions.collectAsStateWithLifecycle()
                                ExtensionsScreen(
                                    dacSettings = dacSettings,
                                    endpoints = endpoints,
                                    usbDevices = usbDevices,
                                    rootlessState = rootlessDspState,
                                    globalEnhancerState = globalEnhancerState,
                                    discoveredMusicApps = discoveredMusicApps,
                                    activeAudioSessions = activeAudioSessions,
                                    canOpenSystemEffects = viewModel.canOpenSystemEffects,
                                    onToggleAllAppsUsbBridge = viewModel::setAllAppsUsbBridgeEnabled,
                                    onToggleGlobalAllAppsHifi = viewModel::setGlobalAllAppsHifiEnabled,
                                    onSelectGlobalDspPreset = viewModel::setGlobalDspPreset,
                                    onSetGlobalPreampGainDb = viewModel::setGlobalPreampGainDb,
                                    onRefreshExtensions = viewModel::refreshExtensions,
                                    onOpenRootlessJamesDsp = viewModel::openRootlessJamesDsp,
                                    onDownloadRootlessJamesDsp = viewModel::openRootlessJamesDspDownload,
                                    onOpenSystemEffects = viewModel::openSystemEffects,
                                    onLaunchMusicApp = viewModel::launchMusicApp,
                                    onOpenUsbDacTab = openUsbDacTabAction,
                                    bottomPadding = if (useRail) miniPlayerHeightDp else 0.dp
                                )
                            }

                            composable<MeldRoute.EngineSettings> {
                                val dacSettings by viewModel.dacSettings.collectAsStateWithLifecycle()
                                val signalPath by viewModel.signalPathState.collectAsStateWithLifecycle()
                                val usbDetectionStatus by viewModel.usbDetectionStatus.collectAsStateWithLifecycle()
                                val activeHz = LocalMaxRefreshRateHz.current
                                EngineSettingsScreen(
                                    dacSettings = dacSettings,
                                    signalPath = signalPath,
                                    activeRefreshRateHz = activeHz,
                                    isBackgroundServiceForeground = usbDetectionStatus.isForegroundActive,
                                    isThermalThrottled = isThermalThrottled,
                                    onSetBitPerfect = viewModel::setBitPerfectMode,
                                    onSetAllAppsUsbBridge = viewModel::setAllAppsUsbBridgeEnabled,
                                    onSetGlobalAllAppsHifi = viewModel::setGlobalAllAppsHifiEnabled,
                                    onSetBypassDspInBitPerfect = viewModel::setBypassDspInBitPerfect,
                                    onSetDsdOverPcm = viewModel::setDsdOverPcm,
                                    onSetGapless = viewModel::setGaplessPlayback,
                                    onSetPauseOnUsbDetach = viewModel::setPauseOnUsbDetach,
                                    onSetDuckOnAudioFocus = viewModel::setDuckOnAudioFocus,
                                    onSetUsbBuffer = viewModel::setUsbBufferPreset,
                                    onSetMediaVisualQuality = viewModel::setMediaVisualQuality,
                                    onSetBackgroundService = viewModel::setBackgroundServiceEnabled,
                                    onSetDarkTheme = viewModel::setDarkTheme,
                                    onSetDynamicColor = viewModel::setDynamicColor,
                                    onSetUiDesignStyle = viewModel::setUiDesignStyle,
                                    onSetUiAccentColor = viewModel::setUiAccentColor,
                                    onSetUiIconStyle = viewModel::setUiIconStyle,
                                    onSetAnimationProfile = viewModel::setAnimationProfile,
                                    onSetDynamicPillEnabled = viewModel::setDynamicPillEnabled,
                                    onSetLiquidGlassEffectsEnabled = viewModel::setLiquidGlassEffectsEnabled,
                                    onSetOneUiViewingHeaderEnabled = viewModel::setOneUiViewingHeaderEnabled,
                                    onSetPerformanceTurbo = viewModel::setPerformanceTurboEnabled,
                                    onOpenSystemEffects = viewModel::openSystemEffects,
                                    bottomPadding = if (useRail) miniPlayerHeightDp else 0.dp
                                )
                            }
                        }

                        if (useRail && currentTrack != null) {
                            MiniPlayerHost(
                                viewModel = viewModel,
                                onOpenNowPlaying = openNowPlayingAction,
                                modifier = Modifier.align(Alignment.BottomCenter)
                            )
                        }
                    }
                }
            }
        }

        AnimatedVisibility(
            visible = showNowPlaying && currentTrack != null,
            enter = if (ui.animationProfile == AnimationProfile.TURBO_ZERO) {
                EnterTransition.None
            } else {
                slideInVertically(initialOffsetY = { it }) + fadeIn(tween(140))
            },
            exit = if (ui.animationProfile == AnimationProfile.TURBO_ZERO) {
                ExitTransition.None
            } else {
                slideOutVertically(targetOffsetY = { it }) + fadeOut(tween(110))
            }
        ) {
            NowPlayingHost(
                viewModel = viewModel,
                onDismiss = { showNowPlaying = false }
            )
        }
    }
    }
}

@Composable
private fun OsBottomNavigationDock(
    backStackEntry: androidx.navigation.NavBackStackEntry?,
    onNavigate: (MeldRoute) -> Unit
) {
    val ui = LocalUiCustomization.current
    val isFloatingDock = ui.designStyle != UiDesignStyle.STUDIO_OBSIDIAN
    val dockShape = ui.dockShape
    val dockBg = when {
        ui.designStyle == UiDesignStyle.IOS_27 && ui.liquidGlassEffectsEnabled ->
            if (ui.isDarkTheme) Color(0xFF0B111E).copy(alpha = 0.62f) else MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.72f)
        ui.designStyle == UiDesignStyle.COLOR_OS && ui.liquidGlassEffectsEnabled ->
            MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = if (ui.isDarkTheme) 0.72f else 0.84f)
        ui.designStyle == UiDesignStyle.OXYGEN_OS_17 ->
            MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.95f)
        ui.designStyle == UiDesignStyle.ONE_UI_9 ->
            MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.94f)
        else -> MaterialTheme.colorScheme.surface
    }
    val dockBorderBrush = remember(ui.designStyle, ui.isLiquidGlass, ui.isDarkTheme, ui.primaryAccent) {
        when (ui.designStyle) {
            UiDesignStyle.IOS_27 -> Brush.linearGradient(
                colors = listOf(
                    Color.White.copy(alpha = if (ui.isDarkTheme) 0.40f else 0.90f),
                    Color.White.copy(alpha = if (ui.isDarkTheme) 0.08f else 0.25f),
                    Color.White.copy(alpha = if (ui.isDarkTheme) 0.20f else 0.58f)
                )
            )
            UiDesignStyle.COLOR_OS -> Brush.horizontalGradient(
                colors = listOf(
                    AquamorphicTeal.copy(alpha = 0.58f),
                    Color.White.copy(alpha = if (ui.isDarkTheme) 0.34f else 0.75f),
                    ui.primaryAccent.copy(alpha = 0.42f)
                )
            )
            UiDesignStyle.OXYGEN_OS_17 -> Brush.horizontalGradient(
                colors = listOf(
                    ui.primaryAccent.copy(alpha = 0.60f),
                    Color.White.copy(alpha = 0.16f)
                )
            )
            else -> Brush.horizontalGradient(
                colors = listOf(
                    ui.primaryAccent.copy(alpha = 0.28f),
                    Color.White.copy(alpha = 0.14f)
                )
            )
        }
    }
    val dockModifier = if (isFloatingDock) {
        val hPad = when (ui.designStyle) {
            UiDesignStyle.IOS_27 -> 18.dp
            UiDesignStyle.OXYGEN_OS_17 -> 12.dp
            else -> 14.dp
        }
        Modifier
            .fillMaxWidth()
            .padding(horizontal = hPad, vertical = 8.dp)
            .clip(dockShape)
            .border(
                width = if (ui.designStyle == UiDesignStyle.IOS_27 && ui.liquidGlassEffectsEnabled) 0.8.dp else 1.dp,
                brush = dockBorderBrush,
                shape = dockShape
            )
    } else {
        Modifier
            .fillMaxWidth()
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(0.dp))
    }

    Surface(
        shape = if (isFloatingDock) dockShape else RoundedCornerShape(0.dp),
        color = dockBg,
        contentColor = MaterialTheme.colorScheme.onSurface,
        tonalElevation = if (ui.designStyle == UiDesignStyle.IOS_27) 0.dp else 3.dp,
        shadowElevation = 0.dp,
        modifier = dockModifier
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically
        ) {
            NAV_ITEMS.forEach { item ->
                val selected = backStackEntry?.destination?.hasRoute(item.route::class) == true
                val activeShape = when (ui.designStyle) {
                    UiDesignStyle.IOS_27 -> CircleShape
                    UiDesignStyle.COLOR_OS -> RoundedCornerShape(
                        topStart = 20.dp,
                        topEnd = 12.dp,
                        bottomStart = 12.dp,
                        bottomEnd = 20.dp
                    )
                    UiDesignStyle.ONE_UI_9 -> RoundedCornerShape(18.dp)
                    UiDesignStyle.OXYGEN_OS_17 -> RoundedCornerShape(10.dp)
                    UiDesignStyle.STUDIO_OBSIDIAN -> RoundedCornerShape(8.dp)
                }
                val itemBg = when {
                    !selected -> Color.Transparent
                    ui.designStyle == UiDesignStyle.IOS_27 -> Color.White.copy(alpha = 0.14f)
                    ui.designStyle == UiDesignStyle.COLOR_OS -> AquamorphicTeal.copy(alpha = 0.20f)
                    ui.designStyle == UiDesignStyle.OXYGEN_OS_17 -> ui.primaryAccent.copy(alpha = 0.12f)
                    else -> ui.primaryAccent.copy(alpha = 0.16f)
                }
                val activeBorder = when {
                    selected && ui.designStyle == UiDesignStyle.IOS_27 && ui.liquidGlassEffectsEnabled ->
                        Modifier.border(0.75.dp, Color.White.copy(alpha = 0.34f), activeShape)
                    selected && ui.designStyle == UiDesignStyle.COLOR_OS ->
                        Modifier.border(1.dp, AquamorphicTeal.copy(alpha = 0.45f), activeShape)
                    else -> Modifier
                }
                val itemTint = when {
                    selected && ui.designStyle == UiDesignStyle.IOS_27 -> Color.White
                    selected && ui.designStyle == UiDesignStyle.COLOR_OS -> AquamorphicTeal
                    selected -> ui.primaryAccent
                    ui.isDarkTheme -> Color.White.copy(alpha = 0.80f)
                    else -> MaterialTheme.colorScheme.onSurfaceVariant
                }
                val onClick = remember(item.route, onNavigate) { { onNavigate(item.route) } }
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 52.dp)
                        .minimumInteractiveComponentSize()
                        .clip(activeShape)
                        .background(itemBg)
                        .then(activeBorder)
                        .clickable(onClick = onClick)
                        .padding(horizontal = 6.dp, vertical = 6.dp)
                        .testTag(item.tag),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    Icon(
                        imageVector = if (selected) item.selectedIcon else item.unselectedIcon,
                        contentDescription = item.label,
                        tint = itemTint,
                        modifier = Modifier.size(22.dp)
                    )
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = item.label,
                        style = MaterialTheme.typography.labelSmall,
                        color = itemTint,
                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (selected && ui.designStyle == UiDesignStyle.OXYGEN_OS_17) {
                        Spacer(modifier = Modifier.height(3.dp))
                        Box(
                            modifier = Modifier
                                .width(22.dp)
                                .height(3.dp)
                                .clip(CircleShape)
                                .background(ui.primaryAccent)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun RootEnvironmentPillHost(
    viewModel: MeldViewModel,
    currentTrackTitle: String?,
    isActivelyPlaying: Boolean,
    isThermalThrottled: Boolean,
    activeStyle: UiDesignStyle,
    onCycleStyle: () -> Unit,
    onOpenSettings: () -> Unit
) {
    val signalPath by viewModel.signalPathState.collectAsStateWithLifecycle()
    val usbDevices by viewModel.usbHardwareDevices.collectAsStateWithLifecycle()
    val usbDetectionStatus by viewModel.usbDetectionStatus.collectAsStateWithLifecycle()
    val signalLabState by viewModel.signalLabState.collectAsStateWithLifecycle()
    val dacSettings by viewModel.dacSettings.collectAsStateWithLifecycle()

    val isUsb = signalPath.isExclusiveUsbClaimed ||
        signalPath.outputCategory == OutputEndpointCategory.USB_DAC
    val statusText = when {
        currentTrackTitle != null -> currentTrackTitle
        usbDevices.any { it.isExclusiveClaimed } -> {
            val claimedName = usbDevices.firstOrNull { it.isExclusiveClaimed }?.productName
                ?: usbDevices.first().productName
            "$claimedName • USB Lock"
        }
        else -> signalPath.outputDeviceName
    }
    val subText = remember(
        signalPath.negotiatedBitDepthLabel,
        signalPath.negotiatedSampleRateHz,
        usbDetectionStatus.isForegroundActive,
        isThermalThrottled
    ) {
        buildString {
            append(signalPath.negotiatedBitDepthLabel)
            append(" • ")
            append(formatKhz(signalPath.negotiatedSampleRateHz))
            append(" • ")
            append(if (usbDetectionStatus.isForegroundActive) "BG Live" else "HAL Ready")
            if (isThermalThrottled) append(" • Cool Guard")
        }
    }
    OsLiveEnvironmentCapsule(
        statusLabel = statusText,
        rateLabel = subText,
        isUsbActive = isUsb,
        isPlaying = isActivelyPlaying || signalLabState.isPlaying,
        hasActiveTrack = currentTrackTitle != null,
        isBitPerfect = dacSettings.bitPerfectMode,
        activeStyle = activeStyle,
        onCycleStyle = onCycleStyle,
        onOpenSettings = onOpenSettings,
        onTogglePlayPause = viewModel::togglePlayPause,
        onToggleBitPerfect = viewModel::setBitPerfectMode
    )
}

@Composable
private fun MiniPlayerHost(
    viewModel: MeldViewModel,
    onOpenNowPlaying: () -> Unit,
    modifier: Modifier = Modifier
) {
    val playback by viewModel.playbackState.collectAsStateWithLifecycle()
    val signalPath by viewModel.signalPathState.collectAsStateWithLifecycle()
    val current = playback.currentTrack ?: return
    MiniPlayerBar(
        track = current,
        isPlaying = playback.isPlaying,
        isBuffering = playback.isBuffering,
        positionMs = playback.positionMs,
        durationMs = playback.durationMs,
        signalPath = signalPath,
        onOpenNowPlaying = onOpenNowPlaying,
        onTogglePlayPause = viewModel::togglePlayPause,
        onNext = viewModel::skipNext,
        modifier = modifier
    )
}

@Composable
private fun NowPlayingHost(
    viewModel: MeldViewModel,
    onDismiss: () -> Unit
) {
    val playback by viewModel.playbackState.collectAsStateWithLifecycle()
    val signalPath by viewModel.signalPathState.collectAsStateWithLifecycle()
    val visualQuality by viewModel.mediaVisualQuality.collectAsStateWithLifecycle()
    val downloadStates by viewModel.downloadStates.collectAsStateWithLifecycle()
    if (playback.currentTrack == null) return
    NowPlayingModal(
        playback = playback,
        signalPath = signalPath,
        downloadStates = downloadStates,
        visualQuality = visualQuality,
        onDismiss = onDismiss,
        onTogglePlayPause = viewModel::togglePlayPause,
        onNext = viewModel::skipNext,
        onPrevious = viewModel::skipPrevious,
        onSkipRelative = viewModel::skipRelative,
        onSeekTo = viewModel::seekTo,
        onToggleShuffle = viewModel::toggleShuffle,
        onCycleRepeat = viewModel::cycleRepeatMode,
        onToggleFavorite = viewModel::toggleFavorite,
        onDownloadTrack = viewModel::downloadTrack,
        onCancelDownload = viewModel::cancelDownload,
        onDeleteDownload = viewModel::deleteDownload,
        onSaveQueueAsPlaylist = viewModel::saveQueueAsPlaylist,
        onSetSpeed = viewModel::setPlaybackSpeed,
        onSetSleepTimer = viewModel::setSleepTimerMinutes,
        onJumpToQueueIndex = viewModel::jumpToQueueIndex,
        onRemoveFromQueue = viewModel::removeFromQueue,
        onAttachVideoTextureView = viewModel::attachVideoTextureView,
        onToggleVideoMode = viewModel::toggleVideoModeEnabled,
        onToggleVideoZoomFill = viewModel::toggleVideoZoomFill,
        onToggleVisualQuality = viewModel::toggleMediaVisualQuality,
        onSelectAudioTrack = viewModel::selectAudioTrackOption,
        onSetAbLoopA = viewModel::setAbLoopPointA,
        onSetAbLoopB = viewModel::setAbLoopPointB,
        onClearAbLoop = viewModel::clearAbLoop,
        onOpenEqExtension = viewModel::openRootlessJamesDsp
    )
}
